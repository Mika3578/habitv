package com.dabi.habitv.core.fs;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

import org.apache.log4j.Logger;

import com.dabi.habitv.api.plugin.exception.TechnicalException;

/**
 * Publishes a finished download product to the final destination without
 * deleting or silently overwriting an existing nonempty media file. Supports
 * same-filesystem rename/hard-link and cross-filesystem exclusive copy.
 * Replacement of valid media requires the caller to remove the destination
 * first (explicit user intent).
 */
public final class FinishedMediaPublisher {

	public static final String PARTIAL_SUFFIX = ".habitv-partial";

	static final String EMPTY_CLAIM_SUFFIX = ".habitv-empty-claim";

	/** Test hook: throw after the staging partial exists and before commit. */
	static volatile boolean failBeforeCommit;

	/** Test hook: throw inside {@link #exclusiveCopy} after CREATE_NEW. */
	static volatile boolean failAfterCreateNew;

	/** Test hook: counted down once the staging partial is ready. */
	public static volatile CountDownLatch partialStaged;

	/** Test hook: publish waits on this latch while the staging partial is live. */
	public static volatile CountDownLatch pauseAfterPartialStaged;

	private static final Logger LOG = Logger.getLogger(FinishedMediaPublisher.class);

	private FinishedMediaPublisher() {
	}

	/**
	 * Publish {@code source} to {@code destination}. Never deletes a nonempty
	 * destination. On failure the source file is retained and the destination
	 * is left unchanged (except cleared empty stubs that were claimed).
	 */
	public static void publish(final File source, final File destination) {
		if (source == null || destination == null) {
			throw new TechnicalException("Source file and destination are required");
		}
		if (!source.isFile() || source.length() <= 0L) {
			throw new TechnicalException("Finished media missing or empty: "
					+ source.getAbsolutePath());
		}

		ensureParentDirectory(destination);
		refuseNonEmptyDestination(destination, source);
		claimEmptyDestination(destination, source);

		final PublicationLease lease = PublicationLease.open(destination);
		final File partial = lease.partial();
		final long sourceSize = source.length();
		try {
			Files.copy(source.toPath(), partial.toPath());
			if (partial.length() != sourceSize) {
				deleteQuietly(partial);
				throw new TechnicalException("Copy size mismatch for "
						+ destination.getAbsolutePath() + " (source " + sourceSize
						+ " bytes, copied " + partial.length()
						+ " bytes). Source kept at " + source.getAbsolutePath());
			}
			awaitTestPause();
			if (failBeforeCommit) {
				deleteQuietly(partial);
				throw new TechnicalException("Injected publish failure before commit. Source kept at "
						+ source.getAbsolutePath());
			}
			commitIntoPlace(partial, destination, source);
		} catch (TechnicalException e) {
			throw e;
		} catch (IOException e) {
			deleteQuietly(partial);
			throw new TechnicalException("Failed to publish finished file to "
					+ destination.getAbsolutePath() + ". Source kept at "
					+ source.getAbsolutePath(), e);
		} finally {
			lease.close();
		}

		if (!source.delete()) {
			LOG.warn("Published to " + destination.getAbsolutePath()
					+ " but could not delete source "
					+ source.getAbsolutePath()
					+ "; source retained for cleanup");
		}
	}

	/**
	 * UUID-only basename in the destination directory so long episode names
	 * cannot push the partial past filesystem name-length limits.
	 */
	static File newOwnedPartial(final File destination) {
		final File parent = destination.getParentFile();
		final String name = UUID.randomUUID().toString() + PARTIAL_SUFFIX;
		return parent == null ? new File(name) : new File(parent, name);
	}

	/**
	 * Take ownership of an empty destination stub by renaming it aside. If the
	 * claimed file is nonempty (another writer won the race), restore it and
	 * refuse. Does not delete the destination based on a prior length check
	 * alone.
	 */
	static void claimEmptyDestination(final File destination, final File source) {
		if (!destination.exists()) {
			return;
		}
		final PublicationLease lease = PublicationLease.open(destination);
		final File claim = lease.emptyClaim();
		try {
			try {
				Files.move(destination.toPath(), claim.toPath());
			} catch (IOException e) {
				throw new TechnicalException("Cannot claim empty destination: "
						+ destination.getAbsolutePath() + ". Source kept at "
						+ source.getAbsolutePath(), e);
			}
			if (claim.length() > 0L) {
				try {
					Files.move(claim.toPath(), destination.toPath());
				} catch (IOException restoreFailed) {
					throw new TechnicalException("Destination conflict at "
							+ destination.getAbsolutePath()
							+ " and failed to restore claimed file "
							+ claim.getAbsolutePath() + ". Source kept at "
							+ source.getAbsolutePath(), restoreFailed);
				}
				throw destinationExists(destination, source, null);
			}
			if (!claim.delete()) {
				LOG.warn("Claimed empty destination at " + destination.getAbsolutePath()
						+ " but could not delete claim file " + claim.getAbsolutePath()
						+ "; claim retained for cleanup");
			}
		} finally {
			lease.close();
		}
	}

	static File newEmptyClaim(final File destination) {
		final File parent = destination.getParentFile();
		final String name = UUID.randomUUID().toString() + EMPTY_CLAIM_SUFFIX;
		return parent == null ? new File(name) : new File(parent, name);
	}

	private static void ensureParentDirectory(final File destination) {
		final File parent = destination.getParentFile();
		if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.exists()) {
			throw new TechnicalException("Cannot create destination directory: "
					+ parent.getAbsolutePath());
		}
	}

	private static void refuseNonEmptyDestination(final File destination,
			final File source) {
		if (destination.exists() && destination.length() > 0L) {
			throw destinationExists(destination, source, null);
		}
	}

	/**
	 * Commit {@code partial} to {@code destination} without replacing an
	 * existing destination. Prefer hard-link (atomic, fails if destination
	 * exists); fall back to exclusive create ({@code CREATE_NEW}) + copy for
	 * cross-filesystem publication.
	 */
	private static void commitIntoPlace(final File partial, final File destination,
			final File source) throws IOException {
		try {
			Files.createLink(destination.toPath(), partial.toPath());
			deletePartialAfterCommit(partial, destination);
			return;
		} catch (FileAlreadyExistsException e) {
			deleteQuietly(partial);
			throw destinationExists(destination, source, e);
		} catch (UnsupportedOperationException | IOException linkUnavailable) {
			// Cross-device publish or filesystem without hard links.
		}

		try {
			exclusiveCopy(partial, destination);
			deletePartialAfterCommit(partial, destination);
		} catch (FileAlreadyExistsException e) {
			deleteQuietly(partial);
			throw destinationExists(destination, source, e);
		}
	}

	/**
	 * Exclusive create of {@code destination} then copy bytes from
	 * {@code partial}. {@code CREATE_NEW} fails atomically if the destination
	 * already exists.
	 */
	static void exclusiveCopy(final File partial, final File destination)
			throws IOException {
		final OutputStream out = Files.newOutputStream(destination.toPath(),
				StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
		try {
			if (failAfterCreateNew) {
				throw new IOException("Injected failure after CREATE_NEW");
			}
			Files.copy(partial.toPath(), out);
			out.close();
		} catch (IOException e) {
			try {
				out.close();
			} catch (IOException ignored) {
				// prefer original failure
			}
			deleteQuietly(destination);
			throw e;
		}
	}

	private static void deletePartialAfterCommit(final File partial,
			final File destination) {
		if (partial == null || !partial.exists()) {
			return;
		}
		if (!partial.delete()) {
			LOG.warn("Published to " + destination.getAbsolutePath()
					+ " but could not delete partial file "
					+ partial.getAbsolutePath()
					+ "; partial retained for cleanup");
		}
	}

	private static TechnicalException destinationExists(final File destination,
			final File source, final Throwable cause) {
		return new TechnicalException("Destination already exists: "
				+ destination.getAbsolutePath()
				+ ". Refusing to overwrite. Source kept at "
				+ source.getAbsolutePath(), cause);
	}

	private static void deleteQuietly(final File file) {
		if (file != null && file.exists()) {
			file.delete();
		}
	}

	private static void awaitTestPause() {
		final CountDownLatch staged = partialStaged;
		final CountDownLatch pause = pauseAfterPartialStaged;
		if (staged == null || staged.getCount() <= 0L) {
			return;
		}
		staged.countDown();
		if (pause != null) {
			try {
				pause.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new TechnicalException("Publication pause interrupted", e);
			}
		}
	}
}
