package com.dabi.habitv.core.fs;

import java.io.File;

/**
 * Optional local working directory for download and merge intermediates.
 * Disabled when the configured path is null or blank.
 */
public final class LocalWorkingDirectory {

	private LocalWorkingDirectory() {
	}

	public static boolean isEnabled(final String configuredPath) {
		return normalize(configuredPath) != null;
	}

	public static String normalize(final String configuredPath) {
		if (configuredPath == null) {
			return null;
		}
		final String trimmed = configuredPath.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

	/**
	 * Maps a final absolute destination path to a temporary work file under
	 * {@code workDirRoot}, preserving a drive-free relative mirror so concurrent
	 * downloads do not collide on basename alone.
	 */
	public static File resolveWorkTempFile(final String workDirRoot, final String finalAbsolutePath) {
		final String root = normalize(workDirRoot);
		if (root == null) {
			throw new IllegalArgumentException("workDirRoot is required");
		}
		if (finalAbsolutePath == null || finalAbsolutePath.trim().isEmpty()) {
			throw new IllegalArgumentException("finalAbsolutePath is required");
		}
		return new File(root, toRelativeMirror(finalAbsolutePath) + ".tmp");
	}

	static String toRelativeMirror(final String absolutePath) {
		String normalized = absolutePath.replace('\\', '/');
		if (normalized.length() >= 2 && normalized.charAt(1) == ':') {
			normalized = normalized.substring(2);
		}
		while (normalized.startsWith("/")) {
			normalized = normalized.substring(1);
		}
		if (normalized.isEmpty()) {
			throw new IllegalArgumentException("Cannot mirror empty path");
		}
		return normalized;
	}
}
