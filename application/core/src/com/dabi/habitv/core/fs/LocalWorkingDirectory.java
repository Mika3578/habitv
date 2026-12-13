package com.dabi.habitv.core.fs;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Optional local working directory for download and merge intermediates.
 * Disabled when the configured path is null or blank.
 */
public final class LocalWorkingDirectory {

	/** In-progress download / merge under the work root. */
	public static final String WORK_TEMP_SUFFIX = ".tmp";

	/**
	 * Marker that a work file finished downloading and is safe to publish /
	 * retry. Incomplete downloads must not use this suffix.
	 */
	public static final String WORK_COMPLETED_SUFFIX = ".habitv-finished";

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
	 * {@code workDirRoot}, preserving a relative mirror (including Windows drive
	 * letter) so concurrent downloads and different volumes do not collide.
	 */
	public static File resolveWorkTempFile(final String workDirRoot, final String finalAbsolutePath) {
		final String root = normalize(workDirRoot);
		if (root == null) {
			throw new IllegalArgumentException("workDirRoot is required");
		}
		if (finalAbsolutePath == null || finalAbsolutePath.trim().isEmpty()) {
			throw new IllegalArgumentException("finalAbsolutePath is required");
		}
		return new File(root,
				toRelativeMirror(normalizeAbsolutePath(finalAbsolutePath)) + WORK_TEMP_SUFFIX);
	}

	/**
	 * Completed local recovery copy for the same destination mirror as
	 * {@link #resolveWorkTempFile(String, String)}.
	 */
	public static File resolveWorkCompletedFile(final String workDirRoot,
			final String finalAbsolutePath) {
		final String root = normalize(workDirRoot);
		if (root == null) {
			throw new IllegalArgumentException("workDirRoot is required");
		}
		if (finalAbsolutePath == null || finalAbsolutePath.trim().isEmpty()) {
			throw new IllegalArgumentException("finalAbsolutePath is required");
		}
		return new File(root, toRelativeMirror(normalizeAbsolutePath(finalAbsolutePath))
				+ WORK_COMPLETED_SUFFIX);
	}

	/**
	 * Resolve {@code ..} / {@code .} segments so mirrored work paths stay under
	 * a real parent directory {@code mkdirs()} can create.
	 */
	static String normalizeAbsolutePath(final String absolutePath) {
		final String withSlashes = absolutePath.replace('\\', '/');
		// Windows drive paths must not be host-canonicalized on non-Windows JVMs
		// (they would be treated as relative and prefixed with the user.dir).
		if (withSlashes.length() >= 2 && withSlashes.charAt(1) == ':') {
			return collapseDotSegments(withSlashes);
		}
		final File absolute = new File(absolutePath);
		try {
			return absolute.getCanonicalPath();
		} catch (IOException e) {
			return collapseDotSegments(absolute.getAbsolutePath());
		}
	}

	static String toRelativeMirror(final String absolutePath) {
		String normalized = absolutePath.replace('\\', '/');
		String driveToken = null;
		if (normalized.length() >= 2 && normalized.charAt(1) == ':') {
			// Keep volume identity so C:\media\x and D:\media\x do not share a
			// recovery key under the work root.
			driveToken = String.valueOf(normalized.charAt(0));
			normalized = normalized.substring(2);
		}
		while (normalized.startsWith("/")) {
			normalized = normalized.substring(1);
		}
		if (driveToken != null) {
			normalized = driveToken + (normalized.isEmpty() ? "" : "/" + normalized);
		}
		if (normalized.isEmpty()) {
			throw new IllegalArgumentException("Cannot mirror empty path");
		}
		return normalized;
	}

	static String collapseDotSegments(final String absolutePath) {
		final String raw = absolutePath.replace('\\', '/');
		final List<String> stack = new ArrayList<String>();
		boolean absoluteUnix = raw.startsWith("/");
		String drive = null;
		String body = raw;
		if (body.length() >= 2 && body.charAt(1) == ':') {
			drive = body.substring(0, 2);
			body = body.substring(2);
			if (body.startsWith("/")) {
				body = body.substring(1);
				absoluteUnix = true;
			}
		} else if (absoluteUnix) {
			body = body.substring(1);
		}
		for (final String part : body.split("/")) {
			if (part.isEmpty() || ".".equals(part)) {
				continue;
			}
			if ("..".equals(part)) {
				if (!stack.isEmpty()) {
					stack.remove(stack.size() - 1);
				}
				continue;
			}
			stack.add(part);
		}
		final StringBuilder out = new StringBuilder();
		if (drive != null) {
			out.append(drive);
		}
		if (absoluteUnix || drive != null) {
			out.append('/');
		}
		for (int i = 0; i < stack.size(); i++) {
			if (i > 0) {
				out.append('/');
			}
			out.append(stack.get(i));
		}
		return out.toString().replace('/', File.separatorChar);
	}
}
