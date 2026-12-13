package com.dabi.habitv.core.fs;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

import org.apache.log4j.Logger;

import com.dabi.habitv.api.plugin.exception.TechnicalException;

/**
 * Publishes a finished local media file to a final destination (often a network
 * share): copy to a publication-owned partial name, verify size, exclusive
 * commit into place, then delete the local file. On copy failure the local file
 * is kept.
 */
public final class FinishedMediaPublisher {

	public static final String PARTIAL_SUFFIX = ".habitv-partial";

	static final String EMPTY_CLAIM_SUFFIX = ".habitv-empty-claim";

	private static final Logger LOG = Logger.getLogger(FinishedMediaPublisher.class);

	private FinishedMediaPublisher() {
	}

	public static void publish(final File localFinished, final File destination) {
		if (localFinished == null || destination == null) {
			throw new TechnicalException("Local file and destination are required");
		}
		if (!localFinished.isFile() || localFinished.length() <= 0L) {
			throw new TechnicalException("Local finished file missing or empty: "
					+ localFinished.getAbsolutePath());
		}

		ensureParentDirectory(destination);
		refuseNonEmptyDestination(destination, localFinished);
		claimEmptyDestination(destination, localFinished);

		final File partial = newOwnedPartial(destination);
		final long localSize = localFinished.length();
		try {
			Files.copy(localFinished.toPath(), partial.toPath());
			if (partial.length() != localSize) {
				deleteQuietly(partial);
				throw new TechnicalException("Copy size mismatch for "
						+ destination.getAbsolutePath() + " (local " + localSize
						+ " bytes, copied " + partial.length()
						+ " bytes). Local file kept at "
						+ localFinished.getAbsolutePath());
			}
			commitIntoPlace(partial, destination, localFinished);
		} catch (TechnicalException e) {
			throw e;
		} catch (IOException e) {
			deleteQuietly(partial);
			throw new TechnicalException("Failed to copy finished file to "
					+ destination.getAbsolutePath() + ". Local file kept at "
					+ localFinished.getAbsolutePath(), e);
		}

		if (!localFinished.delete()) {
			// Destination already committed; keep the download successful and
			// report the retained local file for separate cleanup.
			LOG.warn("Published to " + destination.getAbsolutePath()
					+ " but could not delete local file "
					+ localFinished.getAbsolutePath()
					+ "; local copy retained for cleanup");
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
	 * refuse. Does not delete the destination path based on a prior length
	 * check alone.
	 */
	static void claimEmptyDestination(final File destination, final File localFinished) {
		if (!destination.exists()) {
			return;
		}
		final File claim = newEmptyClaim(destination);
		try {
			Files.move(destination.toPath(), claim.toPath());
		} catch (IOException e) {
			throw new TechnicalException("Cannot claim empty destination: "
					+ destination.getAbsolutePath() + ". Local file kept at "
					+ localFinished.getAbsolutePath(), e);
		}
		if (claim.length() > 0L) {
			try {
				Files.move(claim.toPath(), destination.toPath());
			} catch (IOException restoreFailed) {
				throw new TechnicalException("Destination conflict at "
						+ destination.getAbsolutePath()
						+ " and failed to restore claimed file "
						+ claim.getAbsolutePath() + ". Local file kept at "
						+ localFinished.getAbsolutePath(), restoreFailed);
			}
			throw destinationExists(destination, localFinished, null);
		}
		if (!claim.delete()) {
			LOG.warn("Claimed empty destination at " + destination.getAbsolutePath()
					+ " but could not delete claim file " + claim.getAbsolutePath()
					+ "; claim retained for cleanup");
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
			final File localFinished) {
		if (destination.exists() && destination.length() > 0L) {
			throw destinationExists(destination, localFinished, null);
		}
	}

	/**
	 * Commit {@code partial} to {@code destination} without replacing an
	 * existing destination. Prefer hard-link (atomic, fails if destination
	 * exists); fall back to exclusive create ({@code CREATE_NEW}) + copy.
	 * Partial cleanup after a successful destination commit is non-fatal.
	 */
	private static void commitIntoPlace(final File partial, final File destination,
			final File localFinished) throws IOException {
		try {
			Files.createLink(destination.toPath(), partial.toPath());
			deletePartialAfterCommit(partial, destination);
			return;
		} catch (FileAlreadyExistsException e) {
			deleteQuietly(partial);
			throw destinationExists(destination, localFinished, e);
		} catch (UnsupportedOperationException | IOException linkUnavailable) {
			// Cross-device publish or filesystem without hard links.
		}

		try {
			exclusiveCopy(partial, destination);
			deletePartialAfterCommit(partial, destination);
		} catch (FileAlreadyExistsException e) {
			deleteQuietly(partial);
			throw destinationExists(destination, localFinished, e);
		}
	}

	/**
	 * Exclusive create of {@code destination} then copy bytes from
	 * {@code partial}. {@code CREATE_NEW} fails atomically if the destination
	 * already exists (closes the Windows {@code Files.copy} race). Close is
	 * inside the cleanup-protected path so a failing close cannot leave a
	 * nonempty destination that blocks recovery.
	 */
	static void exclusiveCopy(final File partial, final File destination)
			throws IOException {
		final OutputStream out = Files.newOutputStream(destination.toPath(),
				StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
		try {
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
			final File localFinished, final Throwable cause) {
		return new TechnicalException("Destination already exists: "
				+ destination.getAbsolutePath()
				+ ". Refusing to overwrite. Local file kept at "
				+ localFinished.getAbsolutePath(), cause);
	}

	private static void deleteQuietly(final File file) {
		if (file != null && file.exists()) {
			file.delete();
		}
	}
}
