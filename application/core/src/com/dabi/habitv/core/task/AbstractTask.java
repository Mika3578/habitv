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

	private volatile Future<R> future;

	private Thread worker;
	private boolean committed;

	private volatile boolean running = false;

	private volatile boolean canceled = false;

	private volatile boolean startedCall = false;

	private volatile boolean executed = false;

	@Override
	public final R call() { // NO_UCD (test only)
		synchronized (this) {
			if (canceled) {
				return null;
			}
			worker = Thread.currentThread();
			running = true;
			startedCall = true;
		}
		try {
			started();
			Thread.currentThread().setName(toString());
			final R result = doCall();
			if (!commitOutcome()) {
				return null;
			}
			if (listener != null) {
				listener.onTaskEnded();
			}
			ended();
			return result;
		} catch (final Throwable e) {
			if (!commitOutcome()) {
				return null;
			}
			if (listener != null) {
				listener.onTaskFailed(e);
			}
			failed(e);
			throw new TaskFailedException(e);
		} finally {
			try {
				synchronized (this) {
					worker = null;
					running = false;
				}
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

	// Once publication starts, a late stop cannot rewrite the outcome.
	private synchronized boolean commitOutcome() {
		committed = !canceled;
		return committed;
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

	final void markExecuted() {
		executed = true;
	}

	final Future<R> getFuture() {
		return future;
	}

	void waitEndOfTreatment() {
		// Interrupting the retrieve must not detach a still-running child.
		boolean interrupted = false;
		try {
			while (future != null) {
				try {
					future.get();
					return;
				} catch (InterruptedException e) {
					interrupted = true;
				}
			}
		} catch (ExecutionException e) {
			throw new TechnicalException(e);
		} finally {
			if (interrupted) {
				Thread.currentThread().interrupt();
			}
		}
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
		if (future == null) {
			return false;
		}
		if (!executed && !startedCall) {
			return false;
		}
		return future.isDone() || (canceled && !running);
	}

	public boolean isQueuedOrActive() {
		return future != null && !isFinished();
	}

	public final boolean isCanceled() {
		return canceled;
	}

	public synchronized void cancel() {
		if (committed || canceled) {
			return;
		}
		canceled = true;
		if (worker != null) {
			// Future.cancel(true) completes the Future before call() exits.
			worker.interrupt();
		} else if (future != null) {
			future.cancel(false);
		}
	}

}
