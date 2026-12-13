package com.dabi.habitv.core.fs;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;

import org.apache.log4j.Logger;

import com.dabi.habitv.api.plugin.exception.TechnicalException;

/**
 * Publishes a finished local media file to a final destination (often a network
 * share): copy to a partial name, verify size, exclusive commit into place,
 * then delete the local file. On copy failure the local file is kept.
 */
public final class FinishedMediaPublisher {

	public static final String PARTIAL_SUFFIX = ".habitv-partial";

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

		if (destination.exists() && destination.length() == 0L) {
			if (!destination.delete()) {
				throw new TechnicalException("Cannot remove empty destination file: "
						+ destination.getAbsolutePath() + ". Local file kept at "
						+ localFinished.getAbsolutePath());
			}
		}

		final File partial = new File(destination.getAbsolutePath() + PARTIAL_SUFFIX);
		final long localSize = localFinished.length();
		try {
			Files.copy(localFinished.toPath(), partial.toPath(),
					java.nio.file.StandardCopyOption.REPLACE_EXISTING);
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
			throw new TechnicalException("Destination already exists: "
					+ destination.getAbsolutePath()
					+ ". Refusing to overwrite. Local file kept at "
					+ localFinished.getAbsolutePath());
		}
	}

	/**
	 * Commit {@code partial} to {@code destination} without replacing an
	 * existing destination. Prefer hard-link (atomic, fails if destination
	 * exists); fall back to a no-clobber copy when links are unavailable.
	 */
	private static void commitIntoPlace(final File partial, final File destination,
			final File localFinished) throws IOException {
		try {
			Files.createLink(destination.toPath(), partial.toPath());
			Files.delete(partial.toPath());
			return;
		} catch (FileAlreadyExistsException e) {
			deleteQuietly(partial);
			throw destinationExists(destination, localFinished, e);
		} catch (UnsupportedOperationException | IOException linkUnavailable) {
			// Cross-device publish or filesystem without hard links.
		}

		try {
			// No REPLACE_EXISTING: fail if another writer created the destination.
			Files.copy(partial.toPath(), destination.toPath());
			Files.delete(partial.toPath());
		} catch (FileAlreadyExistsException e) {
			deleteQuietly(partial);
			throw destinationExists(destination, localFinished, e);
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
