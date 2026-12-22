package com.dabi.habitv.framework.plugin.utils;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.List;
import java.util.UUID;

import com.dabi.habitv.api.plugin.exception.TechnicalException;

/** Exact command outputs shared by download publication and yt-dlp mux validation. */
public final class DownloadOutputResolver {
	public static final String TMP_SUFFIX = ".tmp";
	private static final List<String> SUFFIXES = List.of("", ".mp4", ".mkv", ".webm", ".mov", ".mp3");

	private DownloadOutputResolver() {
	}

	public static String workPath(String destination) {
		return destination + "." + UUID.randomUUID() + TMP_SUFFIX;
	}

	public static File resolveActualDownloadOutput(String expected) {
		File result = null;
		for (String suffix : SUFFIXES) {
			final File candidate = new File(expected + suffix);
			if (Files.isRegularFile(candidate.toPath(), LinkOption.NOFOLLOW_LINKS) && candidate.length() > 0) {
				if (result != null) {
					throw new TechnicalException("Ambiguous download output");
				}
				result = candidate;
			}
		}
		return result;
	}
}
