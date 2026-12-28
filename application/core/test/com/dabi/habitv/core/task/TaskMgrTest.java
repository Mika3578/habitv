package com.dabi.habitv.core.task;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.exception.TechnicalException;

public class TaskMgrTest {

	private TaskMgr<AbstractTask<Object>, Object> taskMgr;

	private int test1 = 0;

	private int test2 = 0;

	private boolean allTreatmentDone;


	@Test(timeout = 10000)
	public void shutdownReleasesQueuedResults() throws Exception {
		taskMgr = new TaskMgr<>(1, new TaskMgrListener() {
			public void onAllTreatmentDone() { }
			public void onFailed(Throwable failure) { }
		}, null);
		final HeldTask active = new HeldTask();
		final HeldTask queued = new HeldTask();
		try {
			taskMgr.addTask("active", active);
			taskMgr.addTask("waiting", queued);
			taskMgr.shutdownNow();
			assertTrue("Queued result still pending after shutdown", queued.getFuture().isCancelled());
			assertFalse(taskMgr.hasQueuedOrActiveTask("waiting"));
		} finally {
			active.release.countDown();
			queued.release.countDown();
			taskMgr.shutdownNow();
		}
	}

	@BeforeClass
	public static void setUpBeforeClass() throws Exception {
	}

	@AfterClass
	public static void tearDownAfterClass() throws Exception {
	}

	@Before
	public void setUp() throws Exception {
	}

	@After
	public void tearDown() throws Exception {
	}

	private void buildSimultaneousTask(final int taskNb, final String cat, final String cat2, final boolean shutdown) {
		final Map<String, Integer> poolsSize = new HashMap<String, Integer>();
		poolsSize.put(cat, 1);
		if (cat != null && !cat.equals(cat2)) {
			poolsSize.put(cat2, 2);
		}
		taskMgr = new TaskMgr<AbstractTask<Object>, Object>(taskNb, new TaskMgrListener() {

			@Override
			public void onAllTreatmentDone() {
				allTreatmentDone = true;
			}

			@Override
			public void onFailed(final Throwable throwable) {
				allTreatmentDone = false;
			}
		}, poolsSize) {
		};
		AbstractTask<Object> task = new AbstractTaskForTest() {

			@Override
			protected Object doCall() {
				test2 = 0;
				try {
					Thread.sleep(500);
				} catch (final InterruptedException e) {
					fail();
				}
				if (test2 == 0) {
					test1++;
				} else {
					test1 = -1;
				}
				return null;
			}

			@Override
			protected void failed(final Throwable e) {
				taskMgr.shutdownNow();
				throw new TechnicalException(e);
			}

			@Override
			public String toString() {
				return "task1";
			}

			@Override
			protected void canceled() {
				
			}

		};
		if (cat == null) {
			taskMgr.addTask(task, task);
		} else {
			taskMgr.addTask(task, task, cat);
		}
		task = new AbstractTaskForTest() {

			@Override
			protected Object doCall() {
				try {
					Thread.sleep(100);
				} catch (final InterruptedException e) {
					fail();
				}
				test2++;
				return null;
			}

			@Override
			protected void failed(final Throwable e) {
				taskMgr.shutdownNow();
				throw new TechnicalException(e);
			}

			@Override
			public String toString() {
				return "task2";
			}

		};
		if (cat2 == null) {
			taskMgr.addTask(task, task);
		} else {
			taskMgr.addTask(task, task, cat2);
		}
		if (shutdown) {
			taskMgr.shutdown(1000);
		}
	}

	@Test
	public final void canRunSimultaneusAsyncTask() {
		buildSimultaneousTask(2, null, null, true);
		assertEquals(1, test2);
		assertEquals(-1, test1);
	}

	@Test
	public final void canRunOnly1TaskSimulta() {
		buildSimultaneousTask(1, null, null, true);
		assertEquals(1, test2);
		assertEquals(1, test1);
	}

	@Test
	public final void canRunOnly1TaskSimultaOnSameCategort() {
		buildSimultaneousTask(1, "cat", "cat", true);
		assertEquals(1, test2);
		assertEquals(1, test1);
	}

	@Test
	public final void canRunSimultaneusAsyncTaskOnDifferentThreadPoolExecutor() {
		// 2 differents category for 2 PoolExecutor
		buildSimultaneousTask(1, "1", "2", true);
		assertEquals(1, test2);
		assertEquals(-1, test1);
	}

	@Test
	public final void stopOnTechnicalError() throws Exception {
		final CountDownLatch siblingRunning = new CountDownLatch(1);
		final CountDownLatch interrupted = new CountDownLatch(1);
		taskMgr = new TaskMgr<>(2, countingListener(), null);
		try {
			taskMgr.addTask("failure", new AbstractTaskForTest() {
				@Override
				protected Object doCall() throws InterruptedException {
					assertTrue(siblingRunning.await(5, TimeUnit.SECONDS));
					throw new TechnicalException("error");
				}

				@Override
				protected void failed(Throwable error) {
					taskMgr.shutdownNow();
				}

				@Override
				public String toString() { return "failure"; }
			});
			taskMgr.addTask("sibling", new AbstractTaskForTest() {
				@Override
				protected Object doCall() {
					siblingRunning.countDown();
					try {
						new CountDownLatch(1).await(10, TimeUnit.SECONDS);
					} catch (InterruptedException stopped) {
						interrupted.countDown();
					}
					return null;
				}

				@Override
				protected void failed(Throwable error) {
					throw new AssertionError(error);
				}

				@Override
				public String toString() { return "sibling"; }
			});
			assertTrue(interrupted.await(5, TimeUnit.SECONDS));
		} finally {
			taskMgr.shutdownNow();
		}
	}

	@Test
	public final void enforcesMaxConcurrentDownloadsOfOne() throws Exception {
		assertDownloadLimit(1);
	}

	@Test
	public final void enforcesMaxConcurrentDownloadsOfTwo() throws Exception {
		assertDownloadLimit(2);
	}

	private void assertDownloadLimit(int limit) throws Exception {
		taskMgr = new TaskMgr<>(limit, countingListener(), null);
		var workers = new java.util.ArrayList<AbstractTask<Object>>();
		var running = new CountDownLatch(limit);
		var release = new CountDownLatch(1);
		var queued = new CountDownLatch(1);
		try {
			for (int i = 0; i < limit; i++) {
				var task = buildLatchTask("running-" + i, running, release);
				workers.add(task);
				taskMgr.addTask(task, task);
			}
			assertTrue(running.await(5, TimeUnit.SECONDS));
			var next = buildLatchTask("queued", queued, release);
			taskMgr.addTask(next, next);
			assertFalse(queued.await(150, TimeUnit.MILLISECONDS));
			assertEquals(limit, taskMgr.getActiveTaskCount());
			assertEquals(limit + 1, taskMgr.getQueuedOrActiveTaskCount());
			release.countDown();
			assertTrue(queued.await(5, TimeUnit.SECONDS));
			next.getFuture().get(5, TimeUnit.SECONDS);
			for (var worker : workers) {
				worker.getFuture().get(5, TimeUnit.SECONDS);
			}
		} finally {
			release.countDown();
			taskMgr.shutdownNow();
			taskMgr.shutdown(5000);
		}
	}

	private boolean waitForCondition(final Callable<Boolean> condition,
			final long timeoutMillis) {
		final long end = System.currentTimeMillis() + timeoutMillis;
		while (System.currentTimeMillis() < end) {
			try {
				if (Boolean.TRUE.equals(condition.call())) {
					return true;
				}
				Thread.sleep(25);
			} catch (final InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new AssertionError("Interrupted while waiting for condition", e);
			} catch (final Exception e) {
				throw new AssertionError("Failed while waiting for condition", e);
			}
		}
		return false;
	}

	private AbstractTask<Object> buildSleepTask(final String name, final long sleepMs) {
		return new AbstractTaskForTest() {

			@Override
			protected Object doCall() {
				try {
					Thread.sleep(sleepMs);
				} catch (final InterruptedException e) {
					fail();
				}
				return null;
			}

			@Override
			protected void failed(final Throwable e) {
				throw new TechnicalException(e);
			}

			@Override
			public String toString() {
				return name;
			}
		};
	}

	@Test
	public final void queuedOrActiveCountExcludesFinishedTasks() {
		taskMgr = new TaskMgr<AbstractTask<Object>, Object>(1, new TaskMgrListener() {

			@Override
			public void onAllTreatmentDone() {
				allTreatmentDone = true;
			}

			@Override
			public void onFailed(final Throwable throwable) {
				allTreatmentDone = false;
			}
		}, null);
		final AbstractTask<Object> task = buildSleepTask("done-task", 50);
		taskMgr.addTask(task, task);
		assertTrue(waitForCondition(new Callable<Boolean>() {
			@Override
			public Boolean call() {
				return taskMgr.getQueuedOrActiveTaskCount() >= 1;
			}
		}, 1000));
		taskMgr.shutdown(2000);
		assertTrue(waitForCondition(new Callable<Boolean>() {
			@Override
			public Boolean call() {
				return taskMgr.getQueuedOrActiveTaskCount() == 0;
			}
		}, 2000));
	}

	@Test
	public final void indicateWhenAllTreatmentAreDone() {
		buildSimultaneousTask(2, null, null, false);
		assertFalse(allTreatmentDone);
		assertTrue(waitForAllTreatmentDone(3000));
		taskMgr.shutdown(0);
	}

	private boolean waitForAllTreatmentDone(final long timeoutMs) {
		final long deadline = System.currentTimeMillis() + timeoutMs;
		while (!allTreatmentDone && System.currentTimeMillis() < deadline) {
			try {
				Thread.sleep(25);
			} catch (final InterruptedException e) {
				fail();
			}
		}
		return allTreatmentDone;
	}

	private AbstractTask<Object> buildLatchTask(final String name, final CountDownLatch entered,
			final CountDownLatch release) {
		return new AbstractTaskForTest() {

			@Override
			protected Object doCall() {
				entered.countDown();
				try {
					release.await();
				} catch (final InterruptedException e) {
					Thread.currentThread().interrupt();
					fail();
				}
				return null;
			}

			@Override
			protected void failed(final Throwable e) {
				throw new TechnicalException(e);
			}

			@Override
			public String toString() {
				return name;
			}
		};
	}

	private TaskMgrListener countingListener() {
		return new TaskMgrListener() {

			@Override
			public void onAllTreatmentDone() {
				allTreatmentDone = true;
			}

			@Override
			public void onFailed(final Throwable throwable) {
				allTreatmentDone = false;
			}
		};
	}

	@Test
	public final void hasQueuedOrActiveTaskUsesEpisodeIdentity() throws Exception {
		taskMgr = new TaskMgr<AbstractTask<Object>, Object>(1, countingListener(), null);
		// Same category id / episode id, distinct DTO instances (object identity differs).
		final CategoryDTO category = new CategoryDTO("plugin", "show", "show-id", "mp4");
		final EpisodeDTO first = new EpisodeDTO(category, "episode", "shared-id");
		final EpisodeDTO equalOtherInstance = new EpisodeDTO(
				new CategoryDTO("plugin", "show", "show-id", "mp4"), "episode", "shared-id");
		// Same episode id on another plugin must not match (Identity is provider-scoped;
		// EpisodeDTO.equals would still match on id alone).
		final EpisodeDTO otherPlugin = new EpisodeDTO(
				new CategoryDTO("other-plugin", "show", "show-id", "mp4"), "episode", "shared-id");
		assertTrue(first.equals(equalOtherInstance));
		assertTrue(first.equals(otherPlugin));
		assertEquals(EpisodeIdentity.fromEpisode(first),
				EpisodeIdentity.fromEpisode(equalOtherInstance));
		assertFalse(EpisodeIdentity.fromEpisode(first)
				.equals(EpisodeIdentity.fromEpisode(otherPlugin)));
		final CountDownLatch entered = new CountDownLatch(1);
		final CountDownLatch release = new CountDownLatch(1);
		final AbstractTask<Object> task = buildLatchTask("identity-task", entered, release);
		try {
			taskMgr.addTask(first, task);
			assertTrue(entered.await(5, TimeUnit.SECONDS));
			assertTrue(taskMgr.hasQueuedOrActiveTask(equalOtherInstance));
			assertFalse(taskMgr.hasQueuedOrActiveTask(otherPlugin));
			assertEquals(EpisodeIdentity.fromEpisode(first),
					TaskMgr.resolveTaskKey(equalOtherInstance));
		} finally {
			release.countDown();
			taskMgr.shutdownNow();
		}
	}

	@Test
	public final void cancelTaskUsesEpisodeIdentity() throws Exception {
		taskMgr = new TaskMgr<AbstractTask<Object>, Object>(1, countingListener(), null);
		final CategoryDTO category = new CategoryDTO("plugin", "show", "show-id", "mp4");
		final EpisodeDTO first = new EpisodeDTO(category, "episode", "shared-id-2");
		final EpisodeDTO equalOtherInstance = new EpisodeDTO(
				new CategoryDTO("plugin", "show", "show-id", "mp4"), "episode", "shared-id-2");
		final CountDownLatch entered = new CountDownLatch(1);
		final CountDownLatch release = new CountDownLatch(1);
		final AbstractTask<Object> task = buildLatchTask("cancel-identity-task", entered, release);
		try {
			taskMgr.addTask(first, task);
			assertTrue(entered.await(5, TimeUnit.SECONDS));
			taskMgr.cancelTask(equalOtherInstance);
			assertTrue(waitForCondition(new Callable<Boolean>() {
				@Override
				public Boolean call() {
					return !taskMgr.hasQueuedOrActiveTask(first);
				}
			}, 2000));
		} finally {
			release.countDown();
			taskMgr.shutdownNow();
		}
	}

	@Test
	public final void addTaskSkipsDuplicateEpisodeIdentityWhileActive() throws Exception {
		taskMgr = new TaskMgr<AbstractTask<Object>, Object>(1, countingListener(), null);
		final CategoryDTO category = new CategoryDTO("plugin", "show", "show-id", "mp4");
		final EpisodeDTO first = new EpisodeDTO(category, "episode", "shared-id-3");
		final EpisodeDTO equalOtherInstance = new EpisodeDTO(
				new CategoryDTO("plugin", "show", "show-id", "mp4"), "episode", "shared-id-3");
		final EpisodeDTO otherCategory = new EpisodeDTO(
				new CategoryDTO("plugin", "show", "other-show-id", "mp4"), "episode", "shared-id-3");
		assertTrue(first.equals(otherCategory));
		assertFalse(EpisodeIdentity.fromEpisode(first)
				.equals(EpisodeIdentity.fromEpisode(otherCategory)));
		final CountDownLatch entered = new CountDownLatch(1);
		final CountDownLatch release = new CountDownLatch(1);
		final AtomicInteger runCount = new AtomicInteger();
		final AbstractTask<Object> firstTask = new AbstractTaskForTest() {
			@Override
			protected Object doCall() {
				runCount.incrementAndGet();
				entered.countDown();
				try {
					release.await();
				} catch (final InterruptedException e) {
					Thread.currentThread().interrupt();
					fail();
				}
				return null;
			}

			@Override
			protected void failed(final Throwable e) {
				throw new TechnicalException(e);
			}

			@Override
			public String toString() {
				return "first-identity-task";
			}
		};
		final AtomicInteger secondStarted = new AtomicInteger();
		final AbstractTask<Object> secondTask = new AbstractTaskForTest() {
			@Override
			protected Object doCall() {
				secondStarted.incrementAndGet();
				return null;
			}

			@Override
			protected void failed(final Throwable e) {
				throw new TechnicalException(e);
			}

			@Override
			public String toString() {
				return "duplicate-identity-task";
			}
		};
		final AtomicInteger otherCategoryStarted = new AtomicInteger();
		final AbstractTask<Object> otherCategoryTask = new AbstractTaskForTest() {
			@Override
			protected Object doCall() {
				otherCategoryStarted.incrementAndGet();
				return null;
			}

			@Override
			protected void failed(final Throwable e) {
				throw new TechnicalException(e);
			}

			@Override
			public String toString() {
				return "other-category-task";
			}
		};
		try {
			taskMgr.addTask(first, firstTask);
			assertTrue(entered.await(5, TimeUnit.SECONDS));
			assertFalse(taskMgr.addTask(equalOtherInstance, secondTask));
			assertEquals(1, runCount.get());
			assertEquals(0, secondStarted.get());
			assertTrue(taskMgr.hasQueuedOrActiveTask(equalOtherInstance));
			assertTrue(secondTask.isQueuedOrActive());
			assertTrue(taskMgr.addTask(otherCategory, otherCategoryTask));
			assertTrue(taskMgr.hasQueuedOrActiveTask(otherCategory));
			release.countDown();
			assertTrue(waitForCondition(new Callable<Boolean>() {
				@Override
				public Boolean call() {
					return otherCategoryStarted.get() == 1;
				}
			}, 2000));
			assertEquals(0, secondStarted.get());
			assertEquals(1, otherCategoryStarted.get());
		} finally {
			release.countDown();
			taskMgr.shutdownNow();
		}
	}


	@Test
	public void rejectedSubmissionIsNotKept() throws Exception {
		final TaskMgr<AbstractTask<Object>, Object> mgr = managerForTest();
		final HeldTask first = new HeldTask();
		first.release.countDown();
		mgr.addTask("first", first);
		first.getResult();
		mgr.shutdownNow();
		try {
			mgr.addTask("second", new HeldTask());
			fail("expected a rejected submission");
		} catch (final java.util.concurrent.RejectedExecutionException expected) {
			assertFalse(mgr.hasQueuedOrActiveTask("second"));
		}
	}

	@Test
	public void duplicateFinishesWithTheTaskItShares() throws Exception {
		final TaskMgr<AbstractTask<Object>, Object> mgr = managerForTest();
		final HeldTask original = new HeldTask();
		final HeldTask duplicate = new HeldTask();
		try {
			assertTrue(mgr.addTask("key", original));
			assertFalse(mgr.addTask("key", duplicate));
			assertFalse(duplicate.isFinished());
			original.release.countDown();
			duplicate.getResult();
			assertTrue(duplicate.isFinished());
		} finally {
			original.release.countDown();
			mgr.shutdownNow();
		}
	}

	private static TaskMgr<AbstractTask<Object>, Object> managerForTest() {
		return new TaskMgr<AbstractTask<Object>, Object>(1, new TaskMgrListener() {
			@Override
			public void onAllTreatmentDone() {
			}

			@Override
			public void onFailed(final Throwable throwable) {
			}
		}, null);
	}

	private static final class HeldTask extends AbstractTaskForTest {
		private final CountDownLatch release = new CountDownLatch(1);

		@Override
		protected Object doCall() throws Exception {
			release.await();
			return null;
		}

		@Override
		protected void failed(final Throwable e) {
		}

		@Override
		public String toString() {
			return "held";
		}
	}
}