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
 * or indiscriminate {@code *.tmp}/{@code *.part} globs. Publication staging
 * files are removed only when their ownership marker names this destination
 * and the owning attempt is no longer live.
 */
public final class DownloadTempFilePolicy {

	private static final Logger LOG = Logger.getLogger(DownloadTempFilePolicy.class);

	private static final Pattern AUDIO_SIDECAR = Pattern.compile(
			".*\\.(m4a|aac|opus|ogg|mp3|wma)$", Pattern.CASE_INSENSITIVE);

	/**
	 * Role of a file relative to a Habitv download for one destination.
	 */
	public enum TempRole {
		/** Path does not exist. */
		MISSING,
		/** Live download or publication currently using this path. */
		ACTIVE,
		/** Non-empty expected work temp that may be resumed. */
		RESUMABLE,
		/** Finished mux/download product not yet published to the final name. */
		COMPLETED_BUT_UNPUBLISHED,
		/** Split-stream or leftover mux debris owned by the application. */
		FAILED_MUX_OUTPUT,
		/** Empty exact work stub or a dead publication lease for this destination. */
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

		final TempRole staging = classifyPublicationStaging(file, finalFile);
		if (staging != null) {
			return staging;
		}

		final String name = file.getName();
		final String expectedTmpName = finalFile.getName() + DownloadOutputResolver.TMP_SUFFIX;
		if (!sameParent(file, finalFile) || !matchesExactWorkName(name, finalFile.getName())) {
			return TempRole.UNRELATED;
		}

		if (file.length() <= 0L) {
			if (name.equals(expectedTmpName) || isFailedMuxDebris(name, expectedTmpName)) {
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

		if (name.equals(expectedTmpName)) {
			return TempRole.RESUMABLE;
		}

		return TempRole.UNRELATED;
	}

	/**
	 * Delete only abandoned application-owned files and failed mux debris for
	 * {@code finalOutputPath}. Resumable partials, unpublished completed
	 * products, live publication staging, the destination, and unrelated files
	 * are kept.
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
				deleted += deleteIfPresent(candidate);
			}
		}
		deleted += deleteDeadPublicationStaging(finalOutputPath);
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
				return name != null && matchesExactWorkName(name, finalFile.getName());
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

	/**
	 * Staging files whose owner marker names this destination and whose lease
	 * is not live. Files without a marker, or owned by a live attempt, or owned
	 * by another destination, are left untouched.
	 */
	private static int deleteDeadPublicationStaging(final String finalOutputPath) {
		final File finalFile = new File(finalOutputPath);
		final File dir = finalFile.getParentFile();
		if (dir == null || !dir.isDirectory()) {
			return 0;
		}
		final String expectedDestination = finalFile.getAbsolutePath();
		final File[] owners = dir.listFiles(new FilenameFilter() {
			@Override
			public boolean accept(final File directory, final String name) {
				return name != null && name.endsWith(PublicationLease.OWNER_SUFFIX);
			}
		});
		if (owners == null) {
			return 0;
		}
		int deleted = 0;
		for (final File owner : owners) {
			final String workId = PublicationLease.workIdOf(owner);
			final String destination = PublicationLease.destinationOf(owner);
			if (workId == null || destination == null) {
				continue;
			}
			if (!expectedDestination.equals(destination)) {
				continue;
			}
			if (PublicationLease.isLive(workId)) {
				continue;
			}
			deleted += deleteIfPresent(PublicationLease.sibling(dir, workId,
					FinishedMediaPublisher.PARTIAL_SUFFIX));
			deleted += deleteIfPresent(PublicationLease.sibling(dir, workId,
					FinishedMediaPublisher.EMPTY_CLAIM_SUFFIX));
			deleted += deleteIfPresent(owner);
		}
		return deleted;
	}

	/**
	 * {@code null} when {@code file} is not a publication staging name.
	 */
	private static TempRole classifyPublicationStaging(final File file, final File finalFile) {
		final String name = file.getName();
		final String workId = stagingWorkId(name);
		if (workId == null) {
			return null;
		}
		if (PublicationLease.isLive(workId)) {
			return TempRole.ACTIVE;
		}
		final File parent = file.getParentFile();
		final File owner = parent == null ? new File(workId + PublicationLease.OWNER_SUFFIX)
				: new File(parent, workId + PublicationLease.OWNER_SUFFIX);
		final String destination = PublicationLease.destinationOf(owner);
		if (destination == null || !destination.equals(finalFile.getAbsolutePath())) {
			return TempRole.UNRELATED;
		}
		return TempRole.ABANDONED_APPLICATION_OWNED;
	}

	private static String stagingWorkId(final String name) {
		if (name.endsWith(FinishedMediaPublisher.PARTIAL_SUFFIX)) {
			return name.substring(0, name.length() - FinishedMediaPublisher.PARTIAL_SUFFIX.length());
		}
		if (name.endsWith(FinishedMediaPublisher.EMPTY_CLAIM_SUFFIX)) {
			return name.substring(0, name.length() - FinishedMediaPublisher.EMPTY_CLAIM_SUFFIX.length());
		}
		return null;
	}

	private static boolean isCompletedUnpublished(final String name, final String expectedTmpName) {
		if (!name.startsWith(expectedTmpName + ".")) {
			return false;
		}
		final String lower = name.toLowerCase(Locale.ROOT);
		return endsWithMergeContainer(lower) && !isFormatFragment(name, expectedTmpName);
	}

	private static boolean isFailedMuxDebris(final String name, final String expectedTmpName) {
		if (!name.startsWith(expectedTmpName + ".")) {
			return false;
		}
		if (isFormatFragment(name, expectedTmpName)) {
			return true;
		}
		final String lower = name.toLowerCase(Locale.ROOT);
		return AUDIO_SIDECAR.matcher(lower).matches();
	}

	private static boolean isFormatFragment(final String name, final String expectedTmpName) {
		final String pattern = Pattern.quote(expectedTmpName) + "\\.f\\d+\\.[A-Za-z0-9]+";
		return name.matches(pattern);
	}

	/**
	 * Exact download identity: {@code finalName.tmp} or {@code finalName.tmp.*}.
	 * A longer or shorter stem is a different file.
	 */
	private static boolean matchesExactWorkName(final String fileName, final String finalName) {
		final String expectedTmp = finalName + DownloadOutputResolver.TMP_SUFFIX;
		return fileName.equals(expectedTmp) || fileName.startsWith(expectedTmp + ".");
	}

	private static boolean endsWithMergeContainer(final String lowerName) {
		for (final String extension : DownloadOutputResolver.mergeContainerExtensions()) {
			if (lowerName.endsWith(extension)) {
				return true;
			}
		}
		return false;
	}

	private static int deleteIfPresent(final File file) {
		if (file == null || !file.exists()) {
			return 0;
		}
		if (file.delete()) {
			LOG.info("Removed abandoned download work file " + file.getAbsolutePath());
			return 1;
		}
		LOG.warn("Could not delete abandoned download work file " + file.getAbsolutePath());
		return 0;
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
