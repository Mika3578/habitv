package com.dabi.habitv.framework.plugin.utils;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import com.dabi.habitv.api.plugin.exception.TechnicalException;

/** Exact command outputs shared by download publication and yt-dlp mux validation. */
public final class DownloadOutputResolver {
	public static final String TMP_SUFFIX = ".tmp";
	private static final List<String> VIDEO_SUFFIXES = List.of("", ".mp4", ".mkv", ".webm", ".mov");
	private static final List<String> AUDIO_SUFFIXES = List.of(".mp3", ".m4a", ".aac", ".opus", ".ogg", ".flac", ".wav",
			".wma");

	private DownloadOutputResolver() {
	}

	public static String workPath(String destination) {
		return destination + "." + UUID.randomUUID() + TMP_SUFFIX;
	}

	public static File resolveActualDownloadOutput(String expected) {
		return resolve(expected, Stream.concat(VIDEO_SUFFIXES.stream(), AUDIO_SUFFIXES.stream()).toList());
	}

	/** Ignore audio-only outputs when a muxed video is required. */
	public static File resolveMuxedOutput(String expected) {
		return resolve(expected, VIDEO_SUFFIXES);
	}

	private static File resolve(String expected, List<String> suffixes) {
		File result = null;
		for (String suffix : suffixes) {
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
