package com.dabi.habitv.core.task;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Map.Entry;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.apache.log4j.Logger;

import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.exception.TechnicalException;

public class TaskMgr<T extends AbstractTask<R>, R> {

	private static final Logger LOG = Logger.getLogger(TaskMgr.class);

	private static final int DEFAULT_KEEP_ALIVE_TIME_SEC = 10;

	private static final String DEFAULT = "default";

	private final Map<String, ExecutorService> category2ExecutorService = new HashMap<String, ExecutorService>();

	private final TaskMgrListener taskMgrListener;

	private final int defaultPoolSize;

	private final Map<String, Integer> category2PoolSize;

	private final Map<Object, T> object2Task = new HashMap<>();

	public TaskMgr(final int defaultPoolSize, final TaskMgrListener taskMgrListener, final Map<String, Integer> category2PoolSize) {
		super();
		this.defaultPoolSize = defaultPoolSize;
		this.taskMgrListener = taskMgrListener;
		this.category2PoolSize = category2PoolSize;
	}

	public boolean addTask(final Object object, final T task) {
		return addTask(object, task, DEFAULT);
	}

	/**
	 * Canonical map key so equal episode instances share one queue entry.
	 */
	static Object resolveTaskKey(final Object object) {
		if (object instanceof EpisodeDTO) {
			return EpisodeIdentity.fromEpisode((EpisodeDTO) object);
		}
		return object;
	}

	/**
	 * @return true if {@code task} was submitted; false if an equivalent task is
	 *         already queued or active (caller still gets that future via
	 *         {@link AbstractTask#getResult()})
	 */
	public synchronized boolean addTask(final Object object, final T task, final String category) {
		final Object key = resolveTaskKey(object);
		final T existing = object2Task.get(key);
		if (existing != null && (existing.getFuture() == null || existing.isQueuedOrActive())) {
			LOG.info("Skipping duplicate task for " + object + " because an equivalent task is already queued or active");
			final String shareCategory = existing.getCategory() != null ? existing.getCategory() : category;
			task.addedTo(shareCategory, existing.getFuture());
			// A duplicate finishes with the future it shares.
			task.markExecuted();
			return false;
		}
		ExecutorService executorService = category2ExecutorService.get(category);
		if (executorService == null) {
			executorService = initExecutor(category);
			category2ExecutorService.put(category, executorService);
		}
		final ThreadPoolExecutor pool = (ThreadPoolExecutor) executorService;
		if (pool.getActiveCount() >= pool.getMaximumPoolSize()) {
			LOG.info("Queue waiting for " + task + " because concurrency limit "
					+ pool.getMaximumPoolSize() + " was reached on pool "
					+ category);
		}
		final var future = new java.util.concurrent.FutureTask<R>(task);
		task.addedTo(category, future);
		// Publish the future before adding() so a reentrant duplicate can wait.
		object2Task.put(key, task);
		try {
			task.adding();
			if (task.isCanceled()) {
				future.cancel(false);
				object2Task.remove(key, task);
				return true;
			}
			task.markExecuted();
			executorService.execute(future);
			return true;
		} catch (RuntimeException e) {
			// Also covers a pool that was shut down before the submission.
			object2Task.remove(key, task);
			future.cancel(false);
			throw e;
		}
	}

	public synchronized boolean hasQueuedOrActiveTask(final Object object) {
		final T task = object2Task.get(resolveTaskKey(object));
		return task != null && task.isQueuedOrActive();
	}

	public synchronized boolean hasRunningTask(final Object object) {
		final T task = object2Task.get(resolveTaskKey(object));
		return task != null && task.isRunning();
	}

	public synchronized int getActiveTaskCount() {
		int active = 0;
		for (final T task : object2Task.values()) {
			if (task.isRunning()) {
				active++;
			}
		}
		return active;
	}

	public synchronized int getQueuedOrActiveTaskCount() {
		int queuedOrActive = 0;
		for (final T task : object2Task.values()) {
			if (task.isQueuedOrActive()) {
				queuedOrActive++;
			}
		}
		return queuedOrActive;
	}

	private ExecutorService initExecutor(final String category) {
		final int poolSize = findPoolSizeByCategory(category);
		final ThreadPoolExecutor threadPoolExecutor = new ThreadPoolExecutor(poolSize, poolSize, DEFAULT_KEEP_ALIVE_TIME_SEC, TimeUnit.SECONDS,
		        new LinkedBlockingQueue<Runnable>()) {

			@Override
			public void afterExecute(final Runnable r, final Throwable t) {
				super.afterExecute(r, t);
				final boolean allDone;
				synchronized (TaskMgr.this) {
					Iterator<Entry<Object, T>> it = object2Task.entrySet().iterator();
					while (it.hasNext()) {
						if (it.next().getValue().isFinished()) {
							it.remove();
						}
					}
					// Snapshot under the monitor; listeners must re-check after
					// we release (they may take EpisodeManager first).
					allDone = getQueuedOrActiveTaskCount() == 0;
				}
				// Invoke outside the TaskMgr monitor to avoid lock-order
				// deadlock with EpisodeManager -> TaskMgr callers.
				if (allDone) {
					taskMgrListener.onAllTreatmentDone();
				}
			}
		};
		threadPoolExecutor.allowCoreThreadTimeOut(true);
		return threadPoolExecutor;
	}

	private int findPoolSizeByCategory(final String category) {
		Integer ret;
		if (DEFAULT.equals(category) || category2PoolSize == null || !category2PoolSize.containsKey(category)) {
			ret = defaultPoolSize;
		} else {
			ret = category2PoolSize.get(category);
		}
		return ret;
	}

	void shutdown(final int timeoutMs) {
		for (final ExecutorService executorService : category2ExecutorService.values()) {
			try {
				executorService.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS);
			} catch (final InterruptedException e) {
				throw new TechnicalException(e);
			}
		}
	}

	public void shutdownNow() {
		for (final ExecutorService executorService : category2ExecutorService.values()) {
			// Drained tasks will never run, so release callers waiting for their results.
			for (Runnable pending : executorService.shutdownNow()) {
				if (pending instanceof java.util.concurrent.Future<?> future) {
					future.cancel(false);
				}
			}
		}
	}

	public synchronized void cancelTask(Object object) {
		T task = object2Task.get(resolveTaskKey(object));
		if (task != null) {
			task.cancel();
		}

	}
}