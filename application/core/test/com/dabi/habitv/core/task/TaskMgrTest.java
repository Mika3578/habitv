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

	private void buildSimultaneousTaskWithError(final int taskNb, final String cat, final String cat2) {
		taskMgr = new TaskMgr<AbstractTask<Object>, Object>(taskNb, new TaskMgrListener() {

			@Override
			public void onAllTreatmentDone() {
				allTreatmentDone = true;
			}

			@Override
			public void onFailed(final Throwable throwable) {
				allTreatmentDone = false;
			}

		}, null) {
		};
		AbstractTask<Object> task = new AbstractTaskForTest() {

			@Override
			protected Object doCall() {
				throw new TechnicalException("error");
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
		taskMgr.shutdown(1000);
	}

	@Test
	public final void stopOnTechnicalError() {
		buildSimultaneousTaskWithError(2, null, null);
		assertEquals(0, test2);
		assertEquals(0, test1);
	}

	@Test
	public final void enforcesMaxConcurrentDownloadsOfOne() {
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
		taskMgr.addTask(buildSleepTask("t1", 500), buildSleepTask("t1", 500));
		taskMgr.addTask(buildSleepTask("t2", 500), buildSleepTask("t2", 500));
		assertTrue(waitForCondition(new Callable<Boolean>() {
			@Override
			public Boolean call() {
				return taskMgr.getActiveTaskCount() == 1
						&& taskMgr.getQueuedOrActiveTaskCount() >= 2;
			}
		}, 1000));
		assertEquals(1, taskMgr.getActiveTaskCount());
		assertTrue(taskMgr.getQueuedOrActiveTaskCount() >= 2);
		taskMgr.shutdown(2000);
	}

	@Test
	public final void enforcesMaxConcurrentDownloadsOfTwo() {
		taskMgr = new TaskMgr<AbstractTask<Object>, Object>(2, new TaskMgrListener() {

			@Override
			public void onAllTreatmentDone() {
				allTreatmentDone = true;
			}

			@Override
			public void onFailed(final Throwable throwable) {
				allTreatmentDone = false;
			}
		}, null);
		for (int i = 0; i < 3; i++) {
			final AbstractTask<Object> task = buildSleepTask("task" + i, 400);
			taskMgr.addTask(task, task);
		}
		assertTrue(waitForCondition(new Callable<Boolean>() {
			@Override
			public Boolean call() {
				return taskMgr.getActiveTaskCount() <= 2
						&& taskMgr.getQueuedOrActiveTaskCount() >= 2;
			}
		}, 1000));
		assertTrue(taskMgr.getQueuedOrActiveTaskCount() >= 2);
		taskMgr.shutdown(2000);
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

}