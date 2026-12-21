package com.dabi.habitv.core.task;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

import org.apache.log4j.Logger;

import com.dabi.habitv.api.plugin.exception.TechnicalException;

abstract class AbstractTask<R> implements Callable<R> {

	protected static final Logger LOG = Logger.getLogger(AbstractTask.class);

	private String category = null;

	private TaskListener listener;

	private Future<R> future;

	private volatile boolean running = false;

	private volatile boolean canceled = false;

	@Override
	public final R call() { // NO_UCD (test only)
		synchronized (this) {
			if (!canceled) {
				running = true;
			}
		}
		if (!running) {
			try {
				if (listener != null) {
					listener.onTaskFinished();
				}
			} finally {
				canceled();
			}
			return null;
		}
		try {
			started();
			Thread.currentThread().setName(toString());
			final R result = doCall();
			if (listener != null) {
				listener.onTaskEnded();
			}
			ended();
			return result;
		} catch (final Throwable e) {
			if (listener != null) {
				listener.onTaskFailed();
			}
			failed(e);
			throw new TaskFailedException(e);
		} finally {
			try {
				running = false;
				if (listener != null) {
					listener.onTaskFinished();
				}
			} finally {
				if (canceled) {
					canceled();
				}
			}
		}
	}

	protected abstract void adding();// appelé avant le démarrage du thread

	protected abstract void failed(Throwable e);

	protected abstract void ended();
	
	protected abstract void canceled();

	protected abstract void started();

	protected abstract R doCall() throws Exception;

	final synchronized void addedTo(final String category, final Future<R> future) {
		this.category = category;
		this.future = future;
	}

	final Future<R> getFuture() {
		return future;
	}

	void waitEndOfTreatment() {
		getResult();
	}

	public R getResult() {
		try {
			return future == null ? null : future.get();
		} catch (InterruptedException | ExecutionException e) {
			throw new TechnicalException(e);
		}
	}

	public final String getCategory() {
		return category;
	}

	public void setListener(final TaskListener listener) {
		this.listener = listener;
	}

	@Override
	public abstract String toString();

	public boolean isRunning() {
		return running;
	}

	public boolean isFinished() {
		return future != null && future.isDone();
	}

	public boolean isQueuedOrActive() {
		return future != null && !future.isDone();
	}

	public final boolean isCanceled() {
		return canceled;
	}

	public synchronized void cancel() {
		canceled = true;
		if (future != null) {
			future.cancel(true);
		}
	}

}
