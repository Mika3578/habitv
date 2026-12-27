package com.dabi.habitv.core.fs;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

import org.apache.log4j.Logger;

import com.dabi.habitv.api.plugin.exception.TechnicalException;

/** Publish an isolated same-volume product without replacing any destination. */
public final class FinishedMediaPublisher {

	private static final Logger LOG = Logger.getLogger(FinishedMediaPublisher.class);

	private FinishedMediaPublisher() {
	}

	public static void publish(final File source, final File destination) {
		if (source == null || destination == null
				|| !Files.isRegularFile(source.toPath(), LinkOption.NOFOLLOW_LINKS) || source.length() <= 0L) {
			throw new TechnicalException("Finished media missing or empty: " + source);
		}
		try {
			publishFile(source.toPath(), destination.toPath());
		} catch (FileAlreadyExistsException e) {
			throw new TechnicalException("Destination already exists: " + destination
					+ ". Source kept at " + source.getAbsolutePath(), e);
		} catch (IOException e) {
			throw new TechnicalException("Cannot safely publish " + destination
					+ ". Source kept at " + source.getAbsolutePath(), e);
		}
	}

	public static void publishFile(Path source, Path destination) throws IOException {
		publishFile(source, destination, () -> {});
	}

	static void publishFile(Path source, Path destination, Runnable beforeLink) throws IOException {
		Files.createDirectories(destination.toAbsolutePath().getParent());
		// Exclusive creation makes the complete file visible without replacing a concurrent winner.
		try {
			beforeLink.run();
			Files.createLink(destination, source);
		} catch (UnsupportedOperationException e) {
			throw new IOException("Hard links are unavailable for this destination", e);
		}
		try {
			Files.delete(source);
		} catch (IOException | SecurityException e) {
			LOG.warn("Retained work file after publication: " + source, e);
		}
	}
}
