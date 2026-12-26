package com.dabi.habitv.core.dao;

import java.io.Serializable;
import java.util.List;
import java.util.Objects;

import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.core.task.EpisodeIdentity;

public class EpisodeExportState implements Serializable {

	private static final long serialVersionUID = -2893666909826680016L;

	private final EpisodeDTO episode;

	private final Integer state;
	private final List<Integer> path;

	public EpisodeExportState(EpisodeDTO episode, Integer state) {
		this(episode, List.of(state));
	}

	public EpisodeExportState(EpisodeDTO episode, List<Integer> path) {
		this.episode = episode;
		this.path = List.copyOf(path);
		this.state = this.path.getFirst();
	}

	public List<Integer> getPath() {
		// Older export.index entries only persisted the top-level rank.
		return path == null ? List.of(state) : path;
	}

	public EpisodeDTO getEpisode() {
		return episode;
	}

	public Integer getState() {
		return state;
	}

	@Override
	public boolean equals(Object arg0) {
		return arg0 instanceof EpisodeExportState other
				&& EpisodeIdentity.fromEpisode(episode).matchesEpisode(other.episode)
				&& getPath().equals(other.getPath());
	}

	@Override
	public int hashCode() {
		return Objects.hash(EpisodeIdentity.fromEpisode(episode), getPath());
	}

}
