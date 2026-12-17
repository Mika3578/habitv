package com.dabi.habitv.core.fs;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.dabi.habitv.api.plugin.exception.TechnicalException;

/**
 * Ownership marker for one publication attempt. The work id is registered as
 * live before any staging file is created, and cleared when the attempt ends.
 * Cleanup may delete the staging files only when this lease is no longer live.
 */
final class PublicationLease {

	static final String OWNER_SUFFIX = ".habitv-owner";

	private static final ConcurrentHashMap<String, Boolean> LIVE = new ConcurrentHashMap<String, Boolean>();

	private final String workId;

	private final File destination;

	private final File ownerFile;

	private final File partial;

	private final File emptyClaim;

	private PublicationLease(final String workId, final File destination, final File ownerFile,
			final File partial, final File emptyClaim) {
		this.workId = workId;
		this.destination = destination;
		this.ownerFile = ownerFile;
		this.partial = partial;
		this.emptyClaim = emptyClaim;
	}

	/**
	 * Register liveness first, then write the owner marker. Staging files are
	 * not created here.
	 */
	static PublicationLease open(final File destination) {
		if (destination == null) {
			throw new TechnicalException("Destination is required");
		}
		final String workId = UUID.randomUUID().toString();
		LIVE.put(workId, Boolean.TRUE);
		final File parent = destination.getParentFile();
		final File ownerFile = sibling(parent, workId, OWNER_SUFFIX);
		final File partial = sibling(parent, workId, FinishedMediaPublisher.PARTIAL_SUFFIX);
		final File emptyClaim = sibling(parent, workId, FinishedMediaPublisher.EMPTY_CLAIM_SUFFIX);
		try {
			final String body = "workId=" + workId + "\n" + "destination="
					+ destination.getAbsolutePath() + "\n";
			Files.write(ownerFile.toPath(), body.getBytes(StandardCharsets.UTF_8));
		} catch (IOException e) {
			LIVE.remove(workId);
			throw new TechnicalException("Cannot record publication ownership for "
					+ destination.getAbsolutePath(), e);
		}
		return new PublicationLease(workId, destination, ownerFile, partial, emptyClaim);
	}

	File partial() {
		return partial;
	}

	File emptyClaim() {
		return emptyClaim;
	}

	void close() {
		LIVE.remove(workId);
		final boolean stagingLeft = partial.exists() || emptyClaim.exists();
		if (!stagingLeft && ownerFile.exists() && !ownerFile.delete()) {
			// Marker left behind is not live; a later cleanup of this
			// destination may remove it.
		}
	}

	static boolean isLive(final String workId) {
		return workId != null && LIVE.containsKey(workId);
	}

	static File sibling(final File parent, final String workId, final String suffix) {
		final String name = workId + suffix;
		return parent == null ? new File(name) : new File(parent, name);
	}

	static String workIdOf(final File ownerFile) {
		return lineValue(ownerFile, "workId=");
	}

	static String destinationOf(final File ownerFile) {
		return lineValue(ownerFile, "destination=");
	}

	private static String lineValue(final File ownerFile, final String prefix) {
		if (ownerFile == null || !ownerFile.isFile()) {
			return null;
		}
		final String text;
		try {
			text = new String(Files.readAllBytes(ownerFile.toPath()), StandardCharsets.UTF_8);
		} catch (IOException e) {
			return null;
		}
		final String[] lines = text.split("\n");
		for (int i = 0; i < lines.length; i++) {
			final String line = lines[i].replace("\r", "");
			if (line.startsWith(prefix)) {
				return line.substring(prefix.length());
			}
		}
		return null;
	}
}
