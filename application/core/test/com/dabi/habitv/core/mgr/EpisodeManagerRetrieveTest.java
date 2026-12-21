package com.dabi.habitv.core.mgr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.holder.DownloaderPluginHolder;
import com.dabi.habitv.api.plugin.holder.ExporterPluginHolder;
import com.dabi.habitv.api.plugin.holder.ProviderPluginHolder;
import com.dabi.habitv.core.event.EpisodeStateEnum;
import com.dabi.habitv.core.event.SearchStateEnum;
import com.dabi.habitv.core.task.EpisodeIdentity;
import com.dabi.habitv.core.task.RetrieveTask;
import com.dabi.habitv.core.task.TaskState;

public class EpisodeManagerRetrieveTest {

	@Rule
	public final TemporaryFolder directory = new TemporaryFolder();

	private final LinkedBlockingQueue<SearchStateEnum> completions = new LinkedBlockingQueue<>();
	private EpisodeManager manager;

	@Before
	public void setUp() {
		final String path = directory.getRoot().getAbsolutePath();
		manager = new EpisodeManager(
				new DownloaderPluginHolder("cmd", Map.of(), Map.of(), path, path, path, path),
				new ExporterPluginHolder(Map.of(), List.of()), new ProviderPluginHolder(Map.of()),
				Map.of("retreive", 1), null, 1, path);
		manager.getSearchPublisher().attach(event -> {
			if (event.getState() == SearchStateEnum.ALL_RETREIVE_DONE) {
				completions.add(event.getState());
			}
		});
	}

	@After
	public void tearDown() {
		manager.forceEnd();
	}

	@Test
	public void admitsIdenticalIdsFromDifferentProviders() throws Exception {
		assertBothAdmitted(episode("first", "id", "title"), episode("second", "id", "title"));
	}

	@Test
	public void admitsDistinctIdsWithEqualHashes() throws Exception {
		final EpisodeDTO first = episode("provider", "Aa", "first");
		final EpisodeDTO second = episode("provider", "BB", "second");
		assertNotEquals(first.getId(), second.getId());
		assertEquals(first.hashCode(), second.hashCode());
		assertBothAdmitted(first, second);
	}

	@Test
	public void simultaneousSubmissionsAdmitOneTaskForTheSameIdentity() throws Exception {
		final HeldRetrieve first = new HeldRetrieve(episode("provider", "id", "title"), false);
		final HeldRetrieve second = new HeldRetrieve(episode("provider", "id", "renamed"), false);
		final ExecutorService callers = Executors.newFixedThreadPool(2);
		final CountDownLatch ready = new CountDownLatch(2);
		final CountDownLatch submit = new CountDownLatch(1);
		try {
			final var firstResult = callers.submit(() -> addTogether(first, ready, submit));
			final var secondResult = callers.submit(() -> addTogether(second, ready, submit));
			await(ready);
			submit.countDown();
			final TaskState firstState = firstResult.get(5, TimeUnit.SECONDS);
			final TaskState secondState = secondResult.get(5, TimeUnit.SECONDS);
			assertEquals(Set.of(TaskState.ADDED, TaskState.ALREADY_ADD), Set.copyOf(List.of(firstState, secondState)));
			await((firstState == TaskState.ADDED ? first : second).started);
		} finally {
			first.finish.release();
			second.finish.release();
			callers.shutdownNow();
		}
		awaitAllDone();
	}

	@Test
	public void canceledQueuedTaskCanBeResubmittedWithoutRunningTheOldTask() throws Exception {
		final HeldRetrieve blocker = new HeldRetrieve(episode("provider", "blocker", "blocker"), false);
		final EpisodeDTO episode = episode("provider", "id", "title");
		final HeldRetrieve queued = new HeldRetrieve(episode, false);
		final HeldRetrieve retry = new HeldRetrieve(episode, false);
		try {
			assertAdded(blocker);
			await(blocker.started);
			assertAdded(queued);
			manager.cancelTask(episode("provider", "id", "renamed"));
			assertAdded(retry);
			blocker.finish.release();
			await(retry.started);
			assertEquals(1L, queued.started.getCount());
		} finally {
			blocker.finish.release();
			queued.finish.release();
			retry.finish.release();
		}
		awaitAllDone();
	}

	@Test
	public void canceledRunningTaskReleasesItsIdentityAfterCleanup() throws Exception {
		final EpisodeDTO episode = episode("provider", "id", "title");
		final HeldRetrieve canceled = new HeldRetrieve(episode, true);
		final HeldRetrieve retry = new HeldRetrieve(episode, false);
		try {
			assertAdded(canceled);
			await(canceled.started);
			manager.cancelTask(episode);
			assertEquals(TaskState.ALREADY_ADD, manager.addRetreiveTask(retry).getState());
			canceled.finish.release();
			awaitAllDone();
			assertEquals(Map.of(), retryCounts());
			assertAdded(retry);
			await(retry.started);
		} finally {
			canceled.finish.release();
			retry.finish.release();
		}
		awaitAllDone();
	}

	@Test
	public void stoppedSubscriberCanResubmitTheSameIdentity() throws Exception {
		final EpisodeDTO episode = episode("provider", "id", "title");
		final HeldRetrieve first = new HeldRetrieve(episode, false);
		final HeldRetrieve retry = new HeldRetrieve(episode, false);
		final AtomicBoolean retryOnStop = new AtomicBoolean(true);
		manager.getRetreivePublisher().attach(event -> {
			if (event.getState() == EpisodeStateEnum.STOPPED && retryOnStop.getAndSet(false)) {
				assertAdded(retry);
			}
		});
		try {
			assertAdded(first);
			await(first.started);
			manager.cancelTask(episode);
			first.finish.release();
			await(retry.started);
		} finally {
			first.finish.release();
			retry.finish.release();
		}
		awaitAllDone();
	}

	@Test
	public void cancellationFromQueueNotificationPreventsTheTaskFromRunning() throws Exception {
		final EpisodeDTO episode = episode("provider", "id", "title");
		final AtomicBoolean cancelNext = new AtomicBoolean(true);
		final List<EpisodeStateEnum> observed = new ArrayList<>();
		manager.getRetreivePublisher().attach(event -> {
			if (event.getState() == EpisodeStateEnum.TO_DOWNLOAD && cancelNext.getAndSet(false)) {
				manager.cancelTask(event.getEpisode());
			}
		});
		manager.getRetreivePublisher().attach(event -> observed.add(event.getState()));
		final HeldRetrieve canceled = new HeldRetrieve(episode, true);
		canceled.finish.release();
		assertAdded(canceled);
		awaitAllDone();
		assertEquals(List.of(EpisodeStateEnum.TO_DOWNLOAD, EpisodeStateEnum.STOPPED), observed);
		assertEquals(1L, canceled.started.getCount());
		assertEquals(Map.of(), retryCounts());
		finishAttempt(episode, false);
	}

	@Test
	public void retriesShareCountsAcrossTitleChangesAndKeepProvidersSeparate() throws Exception {
		final EpisodeDTO first = episode("first", "id", "original");
		final EpisodeDTO renamed = episode("first", "id", "renamed");
		final EpisodeDTO second = episode("second", "id", "original");
		final EpisodeIdentity firstKey = EpisodeIdentity.fromEpisode(first);
		final EpisodeIdentity secondKey = EpisodeIdentity.fromEpisode(second);

		finishAttempt(first, true);
		finishAttempt(second, true);
		finishAttempt(renamed, true);
		assertEquals(Map.of(firstKey, 2, secondKey, 1), retryCounts());

		finishAttempt(renamed, false);
		assertEquals(Map.of(secondKey, 1), retryCounts());
	}

	private void assertBothAdmitted(final EpisodeDTO first, final EpisodeDTO second) throws Exception {
		final HeldRetrieve firstTask = new HeldRetrieve(first, false);
		final HeldRetrieve secondTask = new HeldRetrieve(second, false);
		try {
			assertAdded(firstTask);
			await(firstTask.started);
			assertAdded(secondTask);
		} finally {
			firstTask.finish.release();
			secondTask.finish.release();
		}
		await(secondTask.started);
		awaitAllDone();
	}

	private TaskState addTogether(final HeldRetrieve task, final CountDownLatch ready,
			final CountDownLatch submit) throws InterruptedException {
		ready.countDown();
		await(submit);
		return manager.addRetreiveTask(task).getState();
	}

	private void finishAttempt(final EpisodeDTO episode, final boolean failed) throws Exception {
		final HeldRetrieve task = new HeldRetrieve(episode, failed);
		task.finish.release();
		assertAdded(task);
		awaitAllDone();
	}

	private void assertAdded(final HeldRetrieve task) {
		assertEquals(TaskState.ADDED, manager.addRetreiveTask(task).getState());
	}

	private void awaitAllDone() throws InterruptedException {
		assertEquals(SearchStateEnum.ALL_RETREIVE_DONE, completions.poll(5, TimeUnit.SECONDS));
	}

	private Map<?, ?> retryCounts() throws ReflectiveOperationException {
		// Read in-memory counts without exercising the persistent error index.
		final Field field = EpisodeManager.class.getDeclaredField("downloadAttempts");
		field.setAccessible(true);
		synchronized (manager) {
			return Map.copyOf((Map<?, ?>) field.get(manager));
		}
	}

	private static void await(final CountDownLatch latch) throws InterruptedException {
		assertTrue("Timed out waiting for retrieve test signal", latch.await(5, TimeUnit.SECONDS));
	}

	private static EpisodeDTO episode(final String provider, final String id, final String title) {
		return new EpisodeDTO(new CategoryDTO(provider, "category", "category-id", "mp4"), title, id);
	}

	private final class HeldRetrieve extends RetrieveTask {
		private final CountDownLatch started = new CountDownLatch(1);
		private final Semaphore finish = new Semaphore(0);
		private final boolean failed;

		HeldRetrieve(final EpisodeDTO episode, final boolean failed) {
			super(episode, manager.getRetreivePublisher(), manager, null, null, null, null, true);
			this.failed = failed;
		}

		@Override
		protected Object doCall() {
			started.countDown();
			try {
				assertTrue("Timed out waiting to finish retrieve", finish.tryAcquire(10, TimeUnit.SECONDS));
			} catch (final InterruptedException e) {
				// Let the test assert the reservation while cancellation is unwinding.
				finish.acquireUninterruptibly();
				Thread.currentThread().interrupt();
			}
			if (failed) {
				throw new IllegalStateException("Retrieve failed for test");
			}
			return null;
		}
	}
}
