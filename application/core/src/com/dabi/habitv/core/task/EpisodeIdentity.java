package com.dabi.habitv.core.task;

import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;

/**
 * Provider-scoped episode identity for in-memory queue and batch dedup.
 * Uses category id (not display name). Episode id, when present on both sides,
 * ignores title changes; missing id falls back to episode name within the
 * category. Cross-provider ids never merge.
 */
public final class EpisodeIdentity {

	private final String plugin;
	private final String categoryId;
	private final String episodeId;
	private final String episodeName;

	public EpisodeIdentity(final String plugin, final String categoryId,
			final String episodeId, final String episodeName) {
		this.plugin = plugin;
		this.categoryId = categoryId;
		this.episodeId = episodeId;
		this.episodeName = episodeName;
	}

	public static EpisodeIdentity fromEpisode(final EpisodeDTO episode) {
		if (episode == null) {
			return null;
		}
		final CategoryDTO category = episode.getCategory();
		final String plugin = category == null ? null : category.getPlugin();
		final String categoryId = category == null ? null : category.getId();
		return new EpisodeIdentity(plugin, categoryId, episode.getId(),
				episode.getName());
	}

	public String getPlugin() {
		return plugin;
	}

	public String getCategoryId() {
		return categoryId;
	}

	public String getEpisodeId() {
		return episodeId;
	}

	public String getEpisodeName() {
		return episodeName;
	}

	public boolean matchesEpisode(final EpisodeDTO episode) {
		if (episode == null) {
			return false;
		}
		return equals(fromEpisode(episode));
	}

	@Override
	public boolean equals(final Object obj) {
		if (!(obj instanceof EpisodeIdentity)) {
			return false;
		}
		final EpisodeIdentity other = (EpisodeIdentity) obj;
		if (!safeEquals(plugin, other.plugin)
				|| !safeEquals(categoryId, other.categoryId)) {
			return false;
		}
		if (hasText(episodeId) && hasText(other.episodeId)) {
			return episodeId.equals(other.episodeId);
		}
		if (hasText(episodeId) || hasText(other.episodeId)) {
			return false;
		}
		return safeEquals(episodeName, other.episodeName);
	}

	@Override
	public int hashCode() {
		int hash = 17;
		hash = 31 * hash + safeHash(plugin);
		hash = 31 * hash + safeHash(categoryId);
		if (hasText(episodeId)) {
			hash = 31 * hash + episodeId.hashCode();
		} else {
			hash = 31 * hash + safeHash(episodeName);
		}
		return hash;
	}

	boolean hasEpisodeId() {
		return hasText(episodeId);
	}

	private static boolean hasText(final String value) {
		return value != null && !value.isEmpty();
	}

	private static boolean safeEquals(final String left, final String right) {
		if (left == null) {
			return right == null;
		}
		return left.equals(right);
	}

	private static int safeHash(final String value) {
		return value == null ? 0 : value.hashCode();
	}
}