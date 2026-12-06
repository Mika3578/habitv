package com.dabi.habitv.framework.plugin.utils.update;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * Verifies optional update-manifest checksums.
 * <p>
 * Publishers should set the optional manifest field to a SHA-256 hex digest of
 * the artifact bytes (64 lowercase or uppercase hex characters). A
 * {@code sha256:} prefix is accepted for clarity.
 */
public final class UpdateChecksum {

	private static final String SHA256_PREFIX = "sha256:";

	private UpdateChecksum() {
	}

	/**
	 * @return {@code true} when {@code expectedChecksum} is null/blank (best-effort
	 *         mode) or matches the SHA-256 digest of {@code file}
	 */
	public static boolean matches(final Path file, final String expectedChecksum) throws IOException {
		final String normalizedExpected = normalizeExpected(expectedChecksum);
		if (normalizedExpected == null) {
			return true;
		}
		final String actual = sha256Hex(file);
		return normalizedExpected.equalsIgnoreCase(actual);
	}

	static String normalizeExpected(final String expectedChecksum) {
		if (expectedChecksum == null) {
			return null;
		}
		String trimmed = expectedChecksum.trim();
		if (trimmed.isEmpty()) {
			return null;
		}
		if (trimmed.regionMatches(true, 0, SHA256_PREFIX, 0, SHA256_PREFIX.length())) {
			trimmed = trimmed.substring(SHA256_PREFIX.length()).trim();
		}
		if (trimmed.isEmpty()) {
			return null;
		}
		return trimmed.toLowerCase(Locale.ROOT);
	}

	static String sha256Hex(final Path file) throws IOException {
		final MessageDigest digest;
		try {
			digest = MessageDigest.getInstance("SHA-256");
		} catch (final NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 MessageDigest unavailable", e);
		}
		try (InputStream in = Files.newInputStream(file)) {
			final byte[] buffer = new byte[8192];
			int read;
			while ((read = in.read(buffer)) >= 0) {
				digest.update(buffer, 0, read);
			}
		}
		return toHex(digest.digest());
	}

	private static String toHex(final byte[] bytes) {
		final StringBuilder hex = new StringBuilder(bytes.length * 2);
		for (final byte value : bytes) {
			hex.append(String.format(Locale.ROOT, "%02x", value));
		}
		return hex.toString();
	}
}
