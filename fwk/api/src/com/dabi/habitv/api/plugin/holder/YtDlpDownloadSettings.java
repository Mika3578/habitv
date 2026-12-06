package com.dabi.habitv.api.plugin.holder;

/**
 * User-facing yt-dlp options shared by the youtube tool plugin (global config).
 */
public final class YtDlpDownloadSettings {

	public static final String QUALITY_BEST = "best";
	public static final String QUALITY_MAX_1080P = "max-1080p";
	public static final String QUALITY_720P = "720p";
	public static final String QUALITY_AUDIO_ONLY = "audio-only";
	public static final String QUALITY_CUSTOM = "custom";

	public static final String DEFAULT_SUBTITLE_LANGUAGES = "fr.*,fr,en.*,en,-live_chat";

	private static final YtDlpDownloadSettings DEFAULTS = new YtDlpDownloadSettings(QUALITY_BEST, null,
			null, DEFAULT_SUBTITLE_LANGUAGES, false, null);

	private final String qualityProfile;
	private final String customFormat;
	private final String cookiesFromBrowser;
	private final String subtitleLanguages;
	private final boolean writeSubtitles;
	private final String expertArgs;

	public YtDlpDownloadSettings(final String qualityProfile, final String customFormat,
			final String cookiesFromBrowser, final String subtitleLanguages, final boolean writeSubtitles,
			final String expertArgs) {
		this.qualityProfile = normalizeQualityProfile(qualityProfile);
		this.customFormat = emptyToNull(customFormat);
		this.cookiesFromBrowser = emptyToNull(cookiesFromBrowser);
		this.subtitleLanguages = emptyToNull(subtitleLanguages) == null ? DEFAULT_SUBTITLE_LANGUAGES
				: subtitleLanguages.trim();
		this.writeSubtitles = writeSubtitles;
		this.expertArgs = emptyToNull(expertArgs);
	}

	public static YtDlpDownloadSettings defaults() {
		return DEFAULTS;
	}

	public String getQualityProfile() {
		return qualityProfile;
	}

	public String getCustomFormat() {
		return customFormat;
	}

	public String getCookiesFromBrowser() {
		return cookiesFromBrowser;
	}

	public String getSubtitleLanguages() {
		return subtitleLanguages;
	}

	public boolean isWriteSubtitles() {
		return writeSubtitles;
	}

	public String getExpertArgs() {
		return expertArgs;
	}

	public static String normalizeQualityProfile(final String candidate) {
		if (candidate == null) {
			return QUALITY_BEST;
		}
		final String trimmed = candidate.trim().toLowerCase();
		if (QUALITY_BEST.equals(trimmed) || QUALITY_MAX_1080P.equals(trimmed) || QUALITY_720P.equals(trimmed)
				|| QUALITY_AUDIO_ONLY.equals(trimmed) || QUALITY_CUSTOM.equals(trimmed)) {
			return trimmed;
		}
		return QUALITY_BEST;
	}

	private static String emptyToNull(final String value) {
		if (value == null) {
			return null;
		}
		final String trimmed = value.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}
}