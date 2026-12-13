package com.dabi.habitv.core.fs;

import java.io.File;

import com.dabi.habitv.api.plugin.exception.TechnicalException;

/**
 * Preflight free-space gate for a directory (typically the local working
 * directory). Episode size is unknown before download, so a fixed minimum is
 * used as a safe default.
 */
public final class DiskSpaceCheck {

	/** Default minimum free space required before starting a download. */
	public static final long DEFAULT_MIN_FREE_BYTES = 500L * 1024L * 1024L;

	private DiskSpaceCheck() {
	}

	public static void requireUsableSpace(final File directory) {
		requireUsableSpace(directory, DEFAULT_MIN_FREE_BYTES);
	}

	public static void requireUsableSpace(final File directory, final long minFreeBytes) {
		if (directory == null) {
			throw new TechnicalException("Working directory is required for free-space check");
		}
		if (!directory.exists() && !directory.mkdirs() && !directory.exists()) {
			throw new TechnicalException("Cannot create working directory: "
					+ directory.getAbsolutePath());
		}
		final long usable = directory.getUsableSpace();
		if (usable < minFreeBytes) {
			throw new TechnicalException("Insufficient free space in working directory "
					+ directory.getAbsolutePath() + ": " + usable
					+ " bytes available, need at least " + minFreeBytes + " bytes");
		}
	}
}
