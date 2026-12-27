package com.dabi.habitv.tray.model;

import java.util.Collection;
import java.util.Comparator;

import com.dabi.habitv.core.task.EpisodeIdentity;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.holder.ProcessHolder;
import com.dabi.habitv.core.event.EpisodeStateEnum;

public class ActionProgress implements Comparable<ActionProgress> {
	// Failed validation can leave a row without an episode title.
	private static final Comparator<EpisodeDTO> EPISODE_ORDER = Comparator
			.comparing(EpisodeDTO::getCategory, Comparator.nullsLast(Comparator.reverseOrder()))
			.thenComparing(EpisodeDTO::getName, Comparator.nullsLast(Comparator.reverseOrder()));

	private volatile EpisodeStateEnum state;
	private final EpisodeIdentity identity;
	private volatile boolean exportOnly;
	private volatile EpisodeDTO episode;
	private volatile ProcessHolder processHolder;
	private volatile String info;

	public ActionProgress(final EpisodeDTO episode,
			final EpisodeStateEnum state, final String info,
			final ProcessHolder processHolder) {
		super();
		identity = EpisodeIdentity.fromEpisode(episode);
		setState(state);
		this.episode = episode;
		this.processHolder = processHolder;
		this.info = info;
	}

	public EpisodeDTO getEpisode() {
		return episode;
	}

	void updateEpisode(EpisodeDTO current) {
		episode = current;
	}

	public EpisodeStateEnum getState() {
		return state;
	}

	public void setState(final EpisodeStateEnum state) {
		if (state != EpisodeStateEnum.STOPPED && state != EpisodeStateEnum.TO_MANY_FAILED) {
			exportOnly = state != null && state != EpisodeStateEnum.TO_DOWNLOAD
					&& (state.isExport() || state == EpisodeStateEnum.DOWNLOADED);
		}
		this.state = state;
	}

	public boolean restartExportOnly() {
		return exportOnly;
	}

	public EpisodeIdentity getIdentity() {
		return identity;
	}

	public String getProgress() {
		return processHolder == null ? null : processHolder.getProgression();
	}

	@Override
	public int compareTo(final ActionProgress o) {
		int ret = state.compareTo(o.state);
		if (ret == 0) {
			ret = EPISODE_ORDER.compare(episode, o.episode);
		}
		return ret;
	}

	@Override
	public boolean equals(final Object obj) {
		boolean ret = false;
		if (obj instanceof ActionProgress) {
			ret = identity.equals(((ActionProgress) obj).identity);
		}
		return ret;
	}

	@Override
	public int hashCode() {
		return identity.hashCode();
	}

	@Override
	public String toString() {
		return getEpisode().toString() + " " + getState();
	}

	public void setProcessHolder(ProcessHolder processHolder) {
		this.processHolder = processHolder;
	}

	public ProcessHolder getProcessHolder() {
		return processHolder;
	}

	public String getInfo() {
		return info;
	}

	public void setInfo(String info) {
		this.info = info;
	}

	public static boolean isInProgress(
			Collection<ActionProgress> actionProgressList) {
		for (ActionProgress actionProgress : actionProgressList) {
			if (actionProgress.getState().isInProgress()) {
				return true;
			}
		}
		return false;
	}

	public static boolean hasFailed(
			Collection<ActionProgress> actionProgressList) {
		for (ActionProgress actionProgress : actionProgressList) {
			if (actionProgress.getState().hasFailed()) {
				return true;
			}
		}
		return false;
	}

}
