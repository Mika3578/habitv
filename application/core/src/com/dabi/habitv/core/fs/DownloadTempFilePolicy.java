package com.dabi.habitv.core.fs;

import java.io.File;
import java.io.FilenameFilter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.apache.log4j.Logger;

import com.dabi.habitv.framework.plugin.utils.DownloadOutputResolver;

/**
 * Classifies and selectively cleans download work products for one final media
 * path. Never performs a startup sweep and never deletes unrelated user files
 * or indiscriminate {@code *.tmp}/{@code *.part} globs.
 */
public final class DownloadTempFilePolicy {

	private static final Logger LOG = Logger.getLogger(DownloadTempFilePolicy.class);

	private static final Pattern YTDLP_FORMAT_FRAGMENT = Pattern
			.compile(".*\\.tmp\\.f\\d+\\.[A-Za-z0-9]+$", Pattern.CASE_INSENSITIVE);

	private static final Pattern AUDIO_SIDECAR = Pattern.compile(
			".*\\.(m4a|aac|opus|ogg|mp3|wma)$", Pattern.CASE_INSENSITIVE);

	/**
	 * Role of a file relative to a Habitv download for one destination.
	 */
	public enum TempRole {
		/** Path does not exist. */
		MISSING,
		/** Live download currently writing this path (caller-supplied). */
		ACTIVE,
		/** Non-empty expected work temp that may be resumed. */
		RESUMABLE,
		/** Finished mux/download product not yet published to the final name. */
		COMPLETED_BUT_UNPUBLISHED,
		/** Split-stream or leftover mux debris owned by the application. */
		FAILED_MUX_OUTPUT,
		/** Empty stubs, publication partials, or other abandoned app files. */
		ABANDONED_APPLICATION_OWNED,
		/** User or foreign file; must not be deleted. */
		UNRELATED
	}

	private DownloadTempFilePolicy() {
	}

	/**
	 * Classify {@code file} for the episode whose final path is
	 * {@code finalOutputPath}. Pass {@code activeWorkFile} when a download is
	 * in progress so that path is reported as {@link TempRole#ACTIVE}.
	 */
	public static TempRole classify(final File file, final String finalOutputPath,
			final File activeWorkFile) {
		if (file == null || !file.exists()) {
			return TempRole.MISSING;
		}
		if (!file.isFile()) {
			return TempRole.UNRELATED;
		}
		if (finalOutputPath == null || finalOutputPath.trim().isEmpty()) {
			return TempRole.UNRELATED;
		}
		if (activeWorkFile != null && filesEqual(file, activeWorkFile)) {
			return TempRole.ACTIVE;
		}

		final File finalFile = new File(finalOutputPath);
		if (filesEqual(file, finalFile)) {
			return TempRole.UNRELATED;
		}

		final String name = file.getName();
		final String lower = name.toLowerCase(Locale.ROOT);
		if (lower.endsWith(FinishedMediaPublisher.PARTIAL_SUFFIX)
				|| lower.endsWith(".habitv-empty-claim")) {
			return TempRole.ABANDONED_APPLICATION_OWNED;
		}

		final String expectedTmpName = finalFile.getName() + DownloadOutputResolver.TMP_SUFFIX;
		final boolean sameDirectory = sameParent(file, finalFile);
		if (!sameDirectory || !belongsToEpisodeStem(name, finalFile.getName())) {
			return TempRole.UNRELATED;
		}

		if (file.length() <= 0L) {
			if (name.equals(expectedTmpName) || lower.contains(DownloadOutputResolver.TMP_SUFFIX)
					|| lower.endsWith(FinishedMediaPublisher.PARTIAL_SUFFIX)) {
				return TempRole.ABANDONED_APPLICATION_OWNED;
			}
			return TempRole.UNRELATED;
		}

		if (isFailedMuxDebris(name, expectedTmpName)) {
			return TempRole.FAILED_MUX_OUTPUT;
		}

		if (isCompletedUnpublished(name, expectedTmpName)) {
			return TempRole.COMPLETED_BUT_UNPUBLISHED;
		}

		if (name.equals(expectedTmpName) || lower.endsWith(".part")) {
			return TempRole.RESUMABLE;
		}

		if (lower.contains(DownloadOutputResolver.TMP_SUFFIX)) {
			return TempRole.RESUMABLE;
		}

		return TempRole.UNRELATED;
	}

	/**
	 * Delete only abandoned application-owned files and failed mux debris for
	 * {@code finalOutputPath}. Resumable partials, unpublished completed
	 * products, the destination, and unrelated files are kept.
	 *
	 * @return number of deleted files
	 */
	public static int cleanAbandonedApplicationOwned(final String finalOutputPath) {
		return cleanAbandonedApplicationOwned(finalOutputPath, null);
	}

	/**
	 * Same as {@link #cleanAbandonedApplicationOwned(String)} but never deletes
	 * {@code activeWorkFile} while a download is live.
	 */
	public static int cleanAbandonedApplicationOwned(final String finalOutputPath,
			final File activeWorkFile) {
		int deleted = 0;
		for (final File candidate : listCandidates(finalOutputPath)) {
			final TempRole role = classify(candidate, finalOutputPath, activeWorkFile);
			if (role == TempRole.ABANDONED_APPLICATION_OWNED
					|| role == TempRole.FAILED_MUX_OUTPUT) {
				if (candidate.delete()) {
					deleted++;
					LOG.info("Removed abandoned download work file "
							+ candidate.getAbsolutePath());
				} else {
					LOG.warn("Could not delete abandoned download work file "
							+ candidate.getAbsolutePath());
				}
			}
		}
		return deleted;
	}

	/**
	 * Expected resumable work path ({@code final + .tmp}) when nonempty.
	 */
	public static File findResumablePartial(final String finalOutputPath) {
		if (finalOutputPath == null || finalOutputPath.trim().isEmpty()) {
			return null;
		}
		final File expectedTmp = new File(finalOutputPath + DownloadOutputResolver.TMP_SUFFIX);
		if (classify(expectedTmp, finalOutputPath, null) == TempRole.RESUMABLE) {
			return expectedTmp;
		}
		return null;
	}

	/**
	 * Nonempty finished mux/download product ready to publish (for example
	 * {@code .tmp.mp4}), excluding a plain resumable {@code .tmp}.
	 */
	public static File findCompletedButUnpublished(final String finalOutputPath) {
		for (final File candidate : listCandidates(finalOutputPath)) {
			if (classify(candidate, finalOutputPath, null) == TempRole.COMPLETED_BUT_UNPUBLISHED) {
				return candidate;
			}
		}
		return null;
	}

	static List<File> listCandidates(final String finalOutputPath) {
		if (finalOutputPath == null || finalOutputPath.trim().isEmpty()) {
			return Collections.emptyList();
		}
		final File finalFile = new File(finalOutputPath);
		final File dir = finalFile.getParentFile();
		if (dir == null || !dir.isDirectory()) {
			return Collections.emptyList();
		}
		final File[] children = dir.listFiles(new FilenameFilter() {
			@Override
			public boolean accept(final File directory, final String name) {
				if (name == null) {
					return false;
				}
				final String lower = name.toLowerCase(Locale.ROOT);
				if (lower.endsWith(FinishedMediaPublisher.PARTIAL_SUFFIX)
						|| lower.endsWith(".habitv-empty-claim")) {
					// Publication helpers use UUID basenames in the destination directory.
					return true;
				}
				return belongsToEpisodeStem(name, finalFile.getName());
			}
		});
		if (children == null || children.length == 0) {
			return Collections.emptyList();
		}
		final List<File> out = new ArrayList<File>();
		for (final File child : children) {
			if (!filesEqual(child, finalFile)) {
				out.add(child);
			}
		}
		return out;
	}

	private static boolean isCompletedUnpublished(final String name,
			final String expectedTmpName) {
		final String lower = name.toLowerCase(Locale.ROOT);
		if (!lower.startsWith(expectedTmpName.toLowerCase(Locale.ROOT))) {
			return false;
		}
		if (name.equals(expectedTmpName)) {
			return false;
		}
		return endsWithMergeContainer(lower) && !YTDLP_FORMAT_FRAGMENT.matcher(name).matches();
	}

	private static boolean isFailedMuxDebris(final String name, final String expectedTmpName) {
		final String lower = name.toLowerCase(Locale.ROOT);
		final String expectedLower = expectedTmpName.toLowerCase(Locale.ROOT);
		if (!lower.startsWith(expectedLower) && !belongsToEpisodeStem(name,
				expectedTmpName.endsWith(DownloadOutputResolver.TMP_SUFFIX)
						? expectedTmpName.substring(0,
								expectedTmpName.length() - DownloadOutputResolver.TMP_SUFFIX.length())
						: expectedTmpName)) {
			return false;
		}
		if (YTDLP_FORMAT_FRAGMENT.matcher(name).matches()) {
			return true;
		}
		if (AUDIO_SIDECAR.matcher(name).matches() && lower.contains(DownloadOutputResolver.TMP_SUFFIX)) {
			return true;
		}
		return false;
	}

	private static boolean belongsToEpisodeStem(final String fileName, final String finalName) {
		final String stem = stemOf(finalName);
		return stem.length() > 0 && fileName.contains(stem);
	}

	private static String stemOf(final String finalName) {
		final int lastDot = finalName.lastIndexOf('.');
		return lastDot > 0 ? finalName.substring(0, lastDot) : finalName;
	}

	private static boolean endsWithMergeContainer(final String lowerName) {
		for (final String extension : DownloadOutputResolver.mergeContainerExtensions()) {
			if (lowerName.endsWith(extension)) {
				return true;
			}
		}
		return false;
	}

	private static boolean sameParent(final File a, final File b) {
		final File pa = a.getParentFile();
		final File pb = b.getParentFile();
		if (pa == null || pb == null) {
			return pa == null && pb == null;
		}
		return pa.getAbsolutePath().equals(pb.getAbsolutePath());
	}

	private static boolean filesEqual(final File a, final File b) {
		if (a == null || b == null) {
			return false;
		}
		return a.getAbsolutePath().equals(b.getAbsolutePath());
	}
}
