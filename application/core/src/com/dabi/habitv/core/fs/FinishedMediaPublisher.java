package com.dabi.habitv.core.fs;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

import com.dabi.habitv.api.plugin.exception.TechnicalException;

/**
 * Publishes a finished local media file to a final destination (often a network
 * share): copy to a partial name, verify size, atomic rename, then delete the
 * local file. On copy failure the local file is kept.
 */
public final class FinishedMediaPublisher {

	public static final String PARTIAL_SUFFIX = ".habitv-partial";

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
					StandardCopyOption.REPLACE_EXISTING);
			if (partial.length() != localSize) {
				deleteQuietly(partial);
				throw new TechnicalException("Copy size mismatch for "
						+ destination.getAbsolutePath() + " (local " + localSize
						+ " bytes, copied " + partial.length()
						+ " bytes). Local file kept at "
						+ localFinished.getAbsolutePath());
			}
			moveIntoPlace(partial, destination);
		} catch (TechnicalException e) {
			throw e;
		} catch (IOException e) {
			deleteQuietly(partial);
			throw new TechnicalException("Failed to copy finished file to "
					+ destination.getAbsolutePath() + ". Local file kept at "
					+ localFinished.getAbsolutePath(), e);
		}

		if (!localFinished.delete()) {
			throw new TechnicalException("Published to " + destination.getAbsolutePath()
					+ " but could not delete local file "
					+ localFinished.getAbsolutePath());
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

	private static void moveIntoPlace(final File partial, final File destination)
			throws IOException {
		try {
			Files.move(partial.toPath(), destination.toPath(),
					StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(partial.toPath(), destination.toPath(),
					StandardCopyOption.REPLACE_EXISTING);
		}
	}

	private static void deleteQuietly(final File file) {
		if (file != null && file.exists()) {
			file.delete();
		}
	}
}
