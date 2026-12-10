package com.dabi.habitv.api.plugin.holder;

/**
 * Shared video quality profile for local helpers.
 * Selects a lower source track at download time (no re-encode).
 */
public final class HelperVideoQuality {

	public static final String BEST = "best";
	public static final String MAX_1080P = "max-1080p";
	public static final String P720 = "720p";
	public static final String P480 = "480p";

	public static final String PROPERTY = "habitv.helper.videoQuality";
	public static final String ENV = "HABITV_HELPER_QUALITY";

	private HelperVideoQuality() {
	}

	public static String normalize(final String candidate) {
		if (candidate == null) {
			return BEST;
		}
		final String trimmed = candidate.trim().toLowerCase();
		if (BEST.equals(trimmed) || MAX_1080P.equals(trimmed) || P720.equals(trimmed)
				|| P480.equals(trimmed)) {
			return trimmed;
		}
		return BEST;
	}

	public static String resolveConfigured() {
		return normalize(firstNonEmpty(System.getenv(ENV), System.getProperty(PROPERTY)));
	}

	public static void applyConfiguredProfile(final String profile) {
		final String normalized = normalize(profile);
		if (BEST.equals(normalized)) {
			System.clearProperty(PROPERTY);
		} else {
			System.setProperty(PROPERTY, normalized);
		}
	}

	private static String firstNonEmpty(final String... values) {
		if (values == null) {
			return null;
		}
		for (final String value : values) {
			if (value != null && !value.trim().isEmpty()) {
				return value.trim();
			}
		}
		return null;
	}
}
