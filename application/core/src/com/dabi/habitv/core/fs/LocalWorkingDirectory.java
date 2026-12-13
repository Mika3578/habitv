package com.dabi.habitv.core.fs;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;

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

	private static final int MAX_SCOPE_SEGMENT_LENGTH = 96;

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
	 * Stable filesystem-safe scope for one episode (plugin / category / id) so
	 * distinct episodes that share a destination template path do not share
	 * work or recovery files.
	 */
	public static String episodeScopeKey(final EpisodeDTO episode) {
		if (episode == null) {
			throw new IllegalArgumentException("episode is required");
		}
		final CategoryDTO category = episode.getCategory();
		final String plugin = category == null ? "" : emptyToBlank(category.getPlugin());
		final String categoryName = category == null ? "" : emptyToBlank(category.getName());
		String identity = emptyToBlank(episode.getId());
		if (identity.isEmpty()) {
			identity = emptyToBlank(episode.getName());
		}
		return sanitizeScopeSegment(plugin) + "/" + sanitizeScopeSegment(categoryName) + "/"
				+ sanitizeScopeSegment(identity);
	}

	/**
	 * Maps a final absolute destination path to a temporary work file under
	 * {@code workDirRoot}, scoped by episode and preserving a relative mirror
	 * (including Windows drive letter).
	 */
	public static File resolveWorkTempFile(final String workDirRoot,
			final String finalAbsolutePath, final EpisodeDTO episode) {
		return resolveWorkTempFile(workDirRoot, finalAbsolutePath, episodeScopeKey(episode));
	}

	public static File resolveWorkTempFile(final String workDirRoot,
			final String finalAbsolutePath, final String episodeScope) {
		return resolveWorkFile(workDirRoot, finalAbsolutePath, episodeScope, WORK_TEMP_SUFFIX);
	}

	/**
	 * Completed local recovery copy for the same episode + destination mirror as
	 * {@link #resolveWorkTempFile(String, String, EpisodeDTO)}.
	 */
	public static File resolveWorkCompletedFile(final String workDirRoot,
			final String finalAbsolutePath, final EpisodeDTO episode) {
		return resolveWorkCompletedFile(workDirRoot, finalAbsolutePath,
				episodeScopeKey(episode));
	}

	public static File resolveWorkCompletedFile(final String workDirRoot,
			final String finalAbsolutePath, final String episodeScope) {
		return resolveWorkFile(workDirRoot, finalAbsolutePath, episodeScope,
				WORK_COMPLETED_SUFFIX);
	}

	private static File resolveWorkFile(final String workDirRoot,
			final String finalAbsolutePath, final String episodeScope, final String suffix) {
		final String root = normalize(workDirRoot);
		if (root == null) {
			throw new IllegalArgumentException("workDirRoot is required");
		}
		if (finalAbsolutePath == null || finalAbsolutePath.trim().isEmpty()) {
			throw new IllegalArgumentException("finalAbsolutePath is required");
		}
		final String scope = normalizeEpisodeScope(episodeScope);
		return new File(root, scope + "/"
				+ toRelativeMirror(normalizeAbsolutePath(finalAbsolutePath)) + suffix);
	}

	static String normalizeEpisodeScope(final String episodeScope) {
		if (episodeScope == null || episodeScope.trim().isEmpty()) {
			throw new IllegalArgumentException("episodeScope is required");
		}
		return episodeScope.replace('\\', '/').replaceAll("^/+", "").replaceAll("/+$", "");
	}

	static String sanitizeScopeSegment(final String raw) {
		final String value = emptyToBlank(raw);
		if (value.isEmpty()) {
			return "_";
		}
		final StringBuilder out = new StringBuilder(value.length());
		for (int i = 0; i < value.length(); i++) {
			final char c = value.charAt(i);
			if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
					|| c == '.' || c == '_' || c == '-') {
				out.append(c);
			} else {
				out.append('_');
			}
		}
		String sanitized = out.toString();
		while (sanitized.contains("__")) {
			sanitized = sanitized.replace("__", "_");
		}
		if (sanitized.length() <= MAX_SCOPE_SEGMENT_LENGTH) {
			return sanitized;
		}
		return sanitized.substring(0, 40) + "_" + shortDigest(value);
	}

	private static String shortDigest(final String value) {
		try {
			final MessageDigest digest = MessageDigest.getInstance("SHA-1");
			final byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
			final StringBuilder hex = new StringBuilder(16);
			for (int i = 0; i < 8; i++) {
				hex.append(String.format("%02x", hash[i] & 0xff));
			}
			return hex.toString();
		} catch (NoSuchAlgorithmException e) {
			return Integer.toHexString(value.hashCode());
		}
	}

	private static String emptyToBlank(final String value) {
		return value == null ? "" : value.trim();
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