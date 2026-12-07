package com.dabi.habitv.plugin.youtube;

import java.io.File;
import java.io.FilenameFilter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import com.dabi.habitv.api.plugin.exception.DownloadFailedException;

/**
 * Detects unfinished DASH/HLS downloads that left video and audio as separate
 * files instead of one muxed media file.
 */
public final class YtDlpMuxValidation {

	static final String MUX_FAILED_MESSAGE = "Download finished without a muxed media file."
			+ " Video and audio remain separate; configure ffmpeg and retry.";

	private static final List<String> AUDIO_EXTENSIONS = Collections.unmodifiableList(Arrays.asList(
			".m4a", ".aac", ".opus", ".ogg", ".mp3", ".wma"));

	private static final List<String> MERGE_CONTAINER_EXTENSIONS = Collections.unmodifiableList(Arrays.asList(
			".mp4", ".mkv", ".webm", ".mov"));

	private YtDlpMuxValidation() {
	}

	/**
	 * Fail when the expected output is missing or companion audio sidecars remain
	 * next to it after a yt-dlp run that requested merge.
	 */
	public static void assertMuxedOutput(final String downloadOutput) throws DownloadFailedException {
		if (downloadOutput == null || downloadOutput.trim().isEmpty()) {
			throw new DownloadFailedException(MUX_FAILED_MESSAGE);
		}
		final File output = resolveMuxedOutputFile(downloadOutput);
		final List<File> sidecars = findAudioSidecars(output);
		if (!sidecars.isEmpty()) {
			throw new DownloadFailedException(MUX_FAILED_MESSAGE + " Leftover: " + sidecars.get(0).getName());
		}
		if (!isNonEmptyFile(output)) {
			throw new DownloadFailedException(MUX_FAILED_MESSAGE);
		}
	}

	/**
	 * yt-dlp may append the merge container extension when the output template
	 * already ends with a dotted segment (for example {@code episode.mp4.tmp}
	 * becomes {@code episode.mp4.tmp.mp4}).
	 */
	static File resolveMuxedOutputFile(final String downloadOutput) {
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

	private static boolean isNonEmptyFile(final File file) {
		return file.isFile() && file.length() > 0L;
	}

	static List<File> findAudioSidecars(final File output) {
		final List<File> found = new ArrayList<File>();
		if (output == null) {
			return found;
		}
		final File parent = output.getParentFile();
		if (parent == null || !parent.isDirectory()) {
			return found;
		}
		final String baseName = stripExtension(output.getName());
		if (baseName.isEmpty()) {
			return found;
		}
		final File[] matches = parent.listFiles(new FilenameFilter() {
			@Override
			public boolean accept(final File dir, final String name) {
				if (name == null || name.equals(output.getName())) {
					return false;
				}
				final String lower = name.toLowerCase(Locale.ROOT);
				if (!hasAudioExtension(lower)) {
					return false;
				}
				return name.startsWith(baseName);
			}
		});
		if (matches != null) {
			found.addAll(Arrays.asList(matches));
		}
		return found;
	}

	private static boolean hasAudioExtension(final String lowerName) {
		for (final String ext : AUDIO_EXTENSIONS) {
			if (lowerName.endsWith(ext)) {
				return true;
			}
		}
		return false;
	}

	private static String stripExtension(final String name) {
		final int dot = name.lastIndexOf('.');
		if (dot <= 0) {
			return name;
		}
		return name.substring(0, dot);
	}
}
