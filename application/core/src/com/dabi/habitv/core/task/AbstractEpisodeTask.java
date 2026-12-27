package com.dabi.habitv.core.task;

import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.holder.ProcessHolder;

abstract class AbstractEpisodeTask extends AbstractTask<Object> {

	private final EpisodeDTO episode;
	private ProcessHolder process;
	private Thread stopping;

	AbstractEpisodeTask(final EpisodeDTO episode) {
		this.episode = episode;
	}

	public EpisodeDTO getEpisode() {
		return episode;
	}

	protected final void runProcess(ProcessHolder holder, Runnable starting) {
		synchronized (this) {
			if (!isCanceled()) {
				process = holder;
			}
		}
		if (process == null) {
			holder.stop();
			return;
		}
		try {
			starting.run();
			final boolean start;
			synchronized (this) {
				start = !isCanceled();
			}
			if (start) {
				holder.start();
			}
			synchronized (this) {
				if (isCanceled() && stopping == null) {
					holder.stop();
				}
			}
		} finally {
			final Thread termination;
			synchronized (this) {
				process = null;
				termination = stopping;
			}
			// Drain stop on the worker, never under a queue or UI lock.
			if (termination != null) {
				boolean interrupted = false;
				while (termination.isAlive()) {
					try {
						termination.join(2000);
					} catch (InterruptedException e) {
						interrupted = true;
					}
				}
				if (interrupted) {
					Thread.currentThread().interrupt();
				}
			}
		}
	}

	@Override
	public synchronized void cancel() {
		if (!isCanceled()) {
			super.cancel();
			if (isCanceled() && process != null) {
				stopping = Thread.startVirtualThread(process::stop);
			}
		}
	}
}
