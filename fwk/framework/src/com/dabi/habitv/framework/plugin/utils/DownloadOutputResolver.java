package com.dabi.habitv.framework.plugin.utils;

import java.io.File;
import java.io.FilenameFilter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Shared resolution of temporary and final download media paths across yt-dlp,
 * FFmpeg, mux validation, and core publication. Handles the yt-dlp merge case
 * where {@code episode.mp4.tmp} becomes {@code episode.mp4.tmp.mp4}.
 */
public final class DownloadOutputResolver {

	public static final String TMP_SUFFIX = ".tmp";

	private static final List<String> MERGE_CONTAINER_EXTENSIONS = Collections
			.unmodifiableList(Arrays.asList(".mp4", ".mkv", ".webm", ".mov"));

	/**
	 * Kind of file found at a destination or work path.
	 */
	public enum MediaFileKind {
		/** Path does not exist. */
		MISSING,
		/** Exists but empty (invalid stub). */
		INVALID,
		/** Non-empty final media at the destination name. */
		COMPLETED,
		/** Non-empty incomplete work product ({@code .tmp} / muxed temp). */
		INCOMPLETE,
		/** Present file that is not a recognized product for this destination. */
		UNRELATED
	}

	private DownloadOutputResolver() {
	}

	/**
	 * Classify the final destination path before download or publication.
	 */
	public static MediaFileKind classifyDestination(final File destination) {
		if (destination == null || !destination.exists()) {
			return MediaFileKind.MISSING;
		}
		if (!destination.isFile()) {
			return MediaFileKind.UNRELATED;
		}
		if (destination.length() <= 0L) {
			return MediaFileKind.INVALID;
		}
		return MediaFileKind.COMPLETED;
	}

	/**
	 * Classify a candidate work file for an expected download output path
	 * (typically ending with {@code .tmp}).
	 */
	public static MediaFileKind classifyWorkFile(final File workFile) {
		if (workFile == null || !workFile.exists()) {
			return MediaFileKind.MISSING;
		}
		if (!workFile.isFile()) {
			return MediaFileKind.UNRELATED;
		}
		if (workFile.length() <= 0L) {
			return MediaFileKind.INVALID;
		}
		final String name = workFile.getName().toLowerCase(Locale.ROOT);
		if (name.contains(TMP_SUFFIX) || endsWithMergeExtension(name)) {
			return MediaFileKind.INCOMPLETE;
		}
		return MediaFileKind.UNRELATED;
	}

	/**
	 * Resolve the file actually written for an expected downloader output path.
	 * Prefers the exact path, then yt-dlp merge suffixes
	 * ({@code expected + .mp4}, …). Returns {@code expected} when nothing
	 * nonempty is found (may be missing).
	 */
	public static File resolveActualDownloadOutput(final String downloadOutput) {
		if (downloadOutput == null || downloadOutput.trim().isEmpty()) {
			return null;
		}
		final File expected = new File(downloadOutput);
		if (isNonEmptyFile(expected)) {
			return expected;
		}
		for (final String extension : MERGE_CONTAINER_EXTENSIONS) {
			final File candidate = new File(downloadOutput + extension);
			if (isNonEmptyFile(candidate)) {
				return candidate;
			}
		}
		return expected;
	}

	/**
	 * Locate a finished download product for a final media path. Order:
	 * {@code final + .tmp}, muxed suffixes on that temp path, then a null-safe
	 * directory scan for matching incomplete products. Returns {@code null}
	 * when no nonempty candidate exists.
	 */
	public static File findDownloadResultForFinalPath(final String finalOutputFilename) {
		if (finalOutputFilename == null || finalOutputFilename.trim().isEmpty()) {
			return null;
		}
		final String expectedTmp = finalOutputFilename + TMP_SUFFIX;
		final File resolved = resolveActualDownloadOutput(expectedTmp);
		if (isNonEmptyFile(resolved)) {
			return resolved;
		}
		return findAlternateIncompleteInDirectory(finalOutputFilename);
	}

	/**
	 * Null-safe discovery of an incomplete download product next to
	 * {@code outputFilename}. Never throws on a missing directory listing.
	 */
	public static File findAlternateIncompleteInDirectory(final String outputFilename) {
		if (outputFilename == null || outputFilename.trim().isEmpty()) {
			return null;
		}
		final File output = new File(outputFilename);
		final File dir = output.getParentFile();
		if (dir == null || !dir.isDirectory()) {
			return null;
		}
		final String baseName = output.getName();
		final int lastDot = baseName.lastIndexOf('.');
		final String stem = lastDot > 0 ? baseName.substring(0, lastDot) : baseName;
		if (stem.isEmpty()) {
			return null;
		}

		final File[] matchingFiles = dir.listFiles(new FilenameFilter() {
			@Override
			public boolean accept(final File directory, final String fileName) {
				if (fileName == null || !fileName.contains(stem)) {
					return false;
				}
				final String lower = fileName.toLowerCase(Locale.ROOT);
				return lower.contains(TMP_SUFFIX) || lower.endsWith(".mp3");
			}
		});
		if (matchingFiles == null || matchingFiles.length == 0) {
			return null;
		}

		final List<File> nonempty = new ArrayList<File>();
		for (final File match : matchingFiles) {
			if (isNonEmptyFile(match)) {
				nonempty.add(match);
			}
		}
		if (nonempty.isEmpty()) {
			return null;
		}
		// Prefer muxed merge products, then plain .tmp, then anything else.
		for (final File candidate : nonempty) {
			final String lower = candidate.getName().toLowerCase(Locale.ROOT);
			if (lower.contains(TMP_SUFFIX) && endsWithMergeExtension(lower)) {
				return candidate;
			}
		}
		for (final File candidate : nonempty) {
			if (candidate.getName().toLowerCase(Locale.ROOT).endsWith(TMP_SUFFIX)) {
				return candidate;
			}
		}
		return nonempty.get(0);
	}

	public static boolean isNonEmptyFile(final File file) {
		return file != null && file.isFile() && file.length() > 0L;
	}

	public static List<String> mergeContainerExtensions() {
		return MERGE_CONTAINER_EXTENSIONS;
	}

	private static boolean endsWithMergeExtension(final String lowerName) {
		for (final String extension : MERGE_CONTAINER_EXTENSIONS) {
			if (lowerName.endsWith(extension)) {
				return true;
			}
		}
		return false;
	}
}
