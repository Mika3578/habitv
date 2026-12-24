package com.dabi.habitv.tray.model;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

import com.dabi.habitv.core.task.EpisodeIdentity;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.holder.ProcessHolder;
import com.dabi.habitv.core.event.EpisodeStateEnum;

public class ProgressionModel {

	private static final int MAX_SIZE = 100;
	private final Map<EpisodeIdentity, ActionProgress> actions = new LinkedHashMap<>();

	public synchronized void updateActionProgress(final EpisodeDTO episode,
			final EpisodeStateEnum state, final String info,
			final ProcessHolder processHolder) {
		if (state == EpisodeStateEnum.DISCARDED) {
			actions.remove(EpisodeIdentity.fromEpisode(episode));
			return;
		}
		ActionProgress actionInProgress = getAction(episode);
		if (actionInProgress == null) {
			actionInProgress = new ActionProgress(episode, state, info,
					processHolder);
			actions.put(actionInProgress.getIdentity(), actionInProgress);
			if (actions.size() > MAX_SIZE) {
				clear();
			}
		} else {
			actionInProgress.updateEpisode(episode);
			actionInProgress.setState(state);
			actionInProgress.setProcessHolder(processHolder);
			actionInProgress.setInfo(info);
		}
	}

	public synchronized ActionProgress getAction(final EpisodeDTO episode) {
		return actions.get(EpisodeIdentity.fromEpisode(episode));
	}

	public synchronized Collection<ActionProgress> getEpisodeName2ActionProgress() {
		final var snapshot = new ArrayList<>(actions.values());
		snapshot.sort(null);
		return snapshot;
	}

	public boolean isAllActionDone() {
		boolean ret = true;
		for (final ActionProgress actionProgress : getEpisodeName2ActionProgress()) {
			if (!isActionDone(actionProgress)) {
				ret = false;
				break;
			}
		}
		return ret;
	}

	private boolean isActionDone(final ActionProgress actionProgress) {
		final EpisodeStateEnum state = actionProgress.getState();
		return state != null && state.isDone();
	}

	public synchronized boolean removeInactive(ActionProgress row) {
		if (actions.get(row.getIdentity()) != row || row.getState().isInProgress()) {
			return false;
		}
		actions.remove(row.getIdentity());
		return true;
	}

	public synchronized void clear() {
		actions.values().removeIf(row -> row.getState() == EpisodeStateEnum.READY);
	}
}
