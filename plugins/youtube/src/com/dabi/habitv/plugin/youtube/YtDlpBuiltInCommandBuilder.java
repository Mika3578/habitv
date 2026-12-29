package com.dabi.habitv.plugin.youtube;

import com.dabi.habitv.api.plugin.dto.DownloadParamDTO;
import com.dabi.habitv.api.plugin.holder.YtDlpDownloadSettings;
import com.dabi.habitv.framework.FrameworkConf;

/**
 * Builds built-in yt-dlp argument tails (placeholders {@link FrameworkConf#DOWNLOAD_INPUT}
 * and {@link FrameworkConf#DOWNLOAD_DESTINATION} unresolved).
 */
public final class YtDlpBuiltInCommandBuilder {

	static final String FORMAT_BEST = "bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/bv*+ba/b";
	static final String FORMAT_MAX_1080P = "bv*[ext=mp4][height<=1080]+ba[ext=m4a]/b[ext=mp4][height<=1080]/bv*[height<=1080]+ba/b";
	static final String FORMAT_720P = "bv*[ext=mp4][height<=720]+ba[ext=m4a]/b[ext=mp4][height<=720]/bv*[height<=720]+ba/b";
	static final String FORMAT_AUDIO_ONLY = "ba/b";

	private static final String VIDEO_PREFIX = " \"" + FrameworkConf.DOWNLOAD_INPUT + "\" -o \""
			+ FrameworkConf.DOWNLOAD_DESTINATION + "\"";
	private static final String BASE_SUFFIX = " --newline --no-check-certificate";
	private static final String MERGE_MP4 = " --merge-output-format mp4";

	private YtDlpBuiltInCommandBuilder() {
	}

	public static String buildBuiltInVideoCommand(final DownloadParamDTO downloadParam) {
		final ResolvedOptions options = ResolvedOptions.from(downloadParam);
		final StringBuilder cmd = new StringBuilder(VIDEO_PREFIX);
		if (YtDlpDownloadSettings.QUALITY_AUDIO_ONLY.equals(options.qualityProfile)) {
			cmd.append(" -f \"").append(FORMAT_AUDIO_ONLY).append('"');
		} else {
			cmd.append(" -f \"").append(resolveFormatSelector(options)).append('"');
			cmd.append(MERGE_MP4);
		}
		// Preserve the checkpoint instead of silently publishing a gap.
		cmd.append(" --abort-on-unavailable-fragments");
		cmd.append(BASE_SUFFIX);
		appendCookies(cmd, options.cookiesFromBrowser);
		appendSubtitles(cmd, options);
		appendExpertArgs(cmd, options.expertArgs);
		return cmd.toString();
	}

	static String resolveFormatSelector(final ResolvedOptions options) {
		if (YtDlpDownloadSettings.QUALITY_CUSTOM.equals(options.qualityProfile)) {
			if (options.customFormat != null) {
				return options.customFormat;
			}
			return FORMAT_BEST;
		}
		if (YtDlpDownloadSettings.QUALITY_MAX_1080P.equals(options.qualityProfile)) {
			return FORMAT_MAX_1080P;
		}
		if (YtDlpDownloadSettings.QUALITY_720P.equals(options.qualityProfile)) {
			return FORMAT_720P;
		}
		return FORMAT_BEST;
	}

	private static void appendCookies(final StringBuilder cmd, final String cookiesFromBrowser) {
		if (cookiesFromBrowser == null) {
			return;
		}
		cmd.append(" --cookies-from-browser \"").append(escapeEmbeddedQuotes(cookiesFromBrowser)).append('"');
	}

	private static void appendSubtitles(final StringBuilder cmd, final ResolvedOptions options) {
		if (options.embedSubtitles) {
			cmd.append(" --embed-subs --sub-langs \"").append(escapeEmbeddedQuotes(options.subtitleLanguages))
					.append("\" --sub-format \"srt/vtt/best\"");
			return;
		}
		if (options.writeSubtitles) {
			cmd.append(" --write-subs --sub-langs \"").append(escapeEmbeddedQuotes(options.subtitleLanguages))
					.append("\" --sub-format \"srt/vtt/best\"");
		}
	}

	private static void appendExpertArgs(final StringBuilder cmd, final String expertArgs) {
		if (expertArgs == null) {
			return;
		}
		if (!expertArgs.startsWith(" ")) {
			cmd.append(' ');
		}
		cmd.append(expertArgs.trim());
	}

	static String escapeEmbeddedQuotes(final String value) {
		return value.replace("\"", "\\\"");
	}

	static final class ResolvedOptions {
		final String qualityProfile;
		final String customFormat;
		final String cookiesFromBrowser;
		final String subtitleLanguages;
		final boolean embedSubtitles;
		final boolean writeSubtitles;
		final String expertArgs;

		ResolvedOptions(final String qualityProfile, final String customFormat, final String cookiesFromBrowser,
				final String subtitleLanguages, final boolean embedSubtitles, final boolean writeSubtitles,
				final String expertArgs) {
			this.qualityProfile = YtDlpDownloadSettings.normalizeQualityProfile(qualityProfile);
			this.customFormat = emptyToNull(customFormat);
			this.cookiesFromBrowser = emptyToNull(cookiesFromBrowser);
			this.subtitleLanguages = emptyToNull(subtitleLanguages) == null
					? YtDlpDownloadSettings.DEFAULT_SUBTITLE_LANGUAGES
					: subtitleLanguages.trim();
			this.embedSubtitles = embedSubtitles;
			this.writeSubtitles = writeSubtitles && !embedSubtitles;
			this.expertArgs = emptyToNull(expertArgs);
		}

		static ResolvedOptions from(final DownloadParamDTO downloadParam) {
			return new ResolvedOptions(
					downloadParam.getParam(FrameworkConf.PARAMETER_YTDLP_QUALITY_PROFILE),
					downloadParam.getParam(FrameworkConf.PARAMETER_YTDLP_CUSTOM_FORMAT),
					downloadParam.getParam(FrameworkConf.PARAMETER_YTDLP_COOKIES_FROM_BROWSER),
					downloadParam.getParam(FrameworkConf.PARAMETER_YTDLP_SUBTITLE_LANGUAGES),
					Boolean.parseBoolean(downloadParam.getParam(FrameworkConf.PARAMETER_EMBED_SUBTITLES)),
					Boolean.parseBoolean(downloadParam.getParam(FrameworkConf.PARAMETER_YTDLP_WRITE_SUBTITLES)),
					downloadParam.getParam(FrameworkConf.PARAMETER_YTDLP_EXPERT_ARGS));
		}

		private static String emptyToNull(final String value) {
			if (value == null) {
				return null;
			}
			final String trimmed = value.trim();
			return trimmed.isEmpty() ? null : trimmed;
		}
	}
}