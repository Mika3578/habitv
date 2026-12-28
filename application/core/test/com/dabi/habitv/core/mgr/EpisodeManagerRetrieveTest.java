package com.dabi.habitv.core.mgr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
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

import com.dabi.habitv.api.plugin.api.PluginExporterInterface;
import com.dabi.habitv.api.plugin.api.PluginProviderDownloaderInterface;
import com.dabi.habitv.api.plugin.dto.DownloadParamDTO;
import com.dabi.habitv.api.plugin.dto.ExportDTO;
import com.dabi.habitv.api.plugin.holder.ProcessHolder;
import com.dabi.habitv.core.dao.DownloadedDAO;
import com.dabi.habitv.core.dao.EpisodeExportState;
import com.dabi.habitv.core.task.MockProcessHolder;
import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.holder.DownloaderPluginHolder;
import com.dabi.habitv.api.plugin.holder.ExporterPluginHolder;
import com.dabi.habitv.api.plugin.holder.ProviderPluginHolder;
import com.dabi.habitv.core.event.EpisodeStateEnum;
import com.dabi.habitv.core.event.SearchStateEnum;
import com.dabi.habitv.core.task.EnqueueSkipReason;
import com.dabi.habitv.core.task.EpisodeIdentity;
import com.dabi.habitv.core.task.RetrieveTask;
import com.dabi.habitv.core.task.TaskState;
import com.dabi.habitv.core.task.TaskAdder;
import com.dabi.habitv.core.task.TaskAdResult;
import com.dabi.habitv.core.task.ExportTask;
import com.dabi.habitv.core.task.DownloadTask;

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
	public void restartRecognizesCompletedIdentityAfterDisplayNamesChange() {
		var before = episode("provider", "saved-id", "original | title");
		var dir = directory.getRoot().getAbsolutePath();
		new DownloadedDAO(before.getCategory(), dir).addDownloadedFiles(false, before);
		manager.forceEnd();
		setUp();
		var renamed = new EpisodeDTO(new CategoryDTO("provider", "renamed", "category-id", "mp4"),
				"new title", "saved-id");
		var index = new DownloadedDAO(renamed.getCategory(), dir);
		assertTrue(DownloadedDAO.containsEpisode(index.findDownloadedFiles(), renamed));
		assertTrue(index.isIndexCreated());
		assertEquals(EnqueueSkipReason.ALREADY_DOWNLOADED, manager.enqueueEpisodesForDownload(List.of(renamed))
				.getResults().getFirst().getSkipReason());
	}

	@Test
	public void automaticReservationRechecksHistoryAfterProviderLookup() {
		var item = episode("provider", "saved-id", "new title");
		var dao = new DownloadedDAO(item.getCategory(), directory.getRoot().getAbsolutePath());
		assertTrue(dao.findDownloadedFiles().isEmpty());
		var pending = new RetrieveTask(item, manager.getRetreivePublisher(), manager, null, null, null, dao, false);
		new DownloadedDAO(item.getCategory(), directory.getRoot().getAbsolutePath())
				.addDownloadedFiles(false, episode("provider", "saved-id", "old title"));
		assertEquals(TaskState.ALREADY_ADD, manager.addRetreiveTask(pending).getState());
	}

	@Test
	public void refreshRestoresOnePausedRowWithoutLaunchingAWorker() throws Exception {
		var item = episode("provider", "paused-id", "title");
		var store = new com.dabi.habitv.core.task.PausedTransfers(directory.getRoot().getAbsolutePath());
		var identity = com.dabi.habitv.core.task.EpisodeIdentity.fromEpisode(item);
		store.save(identity, new com.dabi.habitv.core.task.DownloadWork());
		var states = new CopyOnWriteArrayList<EpisodeStateEnum>();
		manager.getRetreivePublisher().attach(event -> states.add(event.getState()));
		assertTrue(manager.restorePaused(item));
		assertTrue(manager.restorePaused(item));
		assertEquals(EnqueueSkipReason.ALREADY_PAUSED, skipReason(item, false));
		assertEquals(List.of(EpisodeStateEnum.STOPPED), states);
		assertTrue(manager.discardPaused(item));
		assertFalse(store.contains(identity));
	}

	@Test
	public void acceptedResumeConsumesPauseBeforeFailure() throws Exception {
		var item = episode("provider", "paused-id", "title");
		var store = new com.dabi.habitv.core.task.PausedTransfers(directory.getRoot().getAbsolutePath());
		var identity = com.dabi.habitv.core.task.EpisodeIdentity.fromEpisode(item);
		store.save(identity, new com.dabi.habitv.core.task.DownloadWork());
		var task = new HeldRetrieve(item, true);
		try {
			assertAdded(task);
			await(task.started);
			assertFalse(store.contains(identity));
		} finally {
			task.finish.release();
		}
		awaitAllDone();
		assertFalse(store.contains(identity));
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
	public void lateIdleCallbackCannotCompleteTheNextDownload() throws Exception {
		var item = episode("provider", "id", "title");
		finishAttempt(item, false);
		// A second worker observed the same empty queue before the first callback ran.
		manager.publishRetrieveDoneIfIdle();
		assertTrue(completions.isEmpty());
		var next = new HeldRetrieve(item, false);
		try {
			assertAdded(next);
			await(next.started);
			manager.publishRetrieveDoneIfIdle();
			assertTrue(completions.isEmpty());
		} finally {
			next.finish.release();
		}
		awaitAllDone();
	}

	@Test
	public void batchKeepsPausedWorkAndReportsEachDuplicateOnce() throws Exception {
		var blocker = new HeldRetrieve(episode("provider", "blocker", "blocker"), false);
		var item = episode("provider", "id", "title");
		var renamed = episode("provider", "id", "renamed");
		var downloaded = episode("provider", "done", "other");
		manager.setDownloaded(downloaded);
		try {
			assertAdded(blocker);
			await(blocker.started);
			var result = manager.enqueueEpisodesForDownload(List.of(item, renamed, downloaded));
			assertEquals(1, result.getAddedCount());
			assertEquals(EnqueueSkipReason.DUPLICATE_IN_BATCH, result.getResults().get(1).getSkipReason());
			assertEquals(EnqueueSkipReason.ALREADY_DOWNLOADED, result.getResults().get(2).getSkipReason());
			assertEquals(EnqueueSkipReason.ALREADY_QUEUED,
					manager.enqueueEpisodesForDownload(List.of(renamed)).getResults().getFirst().getSkipReason());
			manager.cancelTask(item);
			assertEquals(EnqueueSkipReason.ALREADY_PAUSED,
					manager.enqueueEpisodesForDownload(List.of(renamed)).getResults().getFirst().getSkipReason());
			assertEquals(EnqueueSkipReason.ALREADY_PAUSED,
					manager.enqueueIndexedEpisode(renamed).getResults().getFirst().getSkipReason());
			assertTrue(manager.discardPaused(renamed));
			assertEquals(1, manager.enqueueIndexedEpisode(downloaded).getAddedCount());
			assertEquals(EnqueueSkipReason.ALREADY_QUEUED,
					manager.enqueueIndexedEpisode(downloaded).getResults().getFirst().getSkipReason());
			assertTrue(manager.cancelAndDiscard(downloaded));
			assertTrue(DownloadedDAO.containsEpisode(manager.findDownloadedEpisodes(downloaded.getCategory()), downloaded));
		} finally {
			blocker.finish.release();
		}
		awaitAllDone();
	}

	@Test
	public void discardFromQueueNotificationDoesNotStartOrPauseTheTask() throws Exception {
		var item = episode("provider", "id", "title");
		var events = new CopyOnWriteArrayList<EpisodeStateEnum>();
		manager.getRetreivePublisher().attach(event -> {
			events.add(event.getState());
			if (event.getState() == EpisodeStateEnum.TO_DOWNLOAD) {
				assertTrue(manager.cancelAndDiscard(item));
			}
		});
		var task = new HeldRetrieve(item, false);
		assertAdded(task);
		awaitAllDone();
		assertEquals(List.of(EpisodeStateEnum.TO_DOWNLOAD, EpisodeStateEnum.DISCARDED), events);
		assertEquals(1L, task.started.getCount());
		assertFalse(manager.discardPaused(item));
	}

	@Test
	public void discardDuringPauseReplacesThePause() throws Exception {
		var item = episode("provider", "id", "title");
		var events = new CopyOnWriteArrayList<EpisodeStateEnum>();
		manager.getRetreivePublisher().attach(event -> events.add(event.getState()));
		var task = new HeldRetrieve(item, false);
		try {
			assertAdded(task);
			await(task.started);
			manager.cancelTask(item);
			assertTrue(manager.cancelAndDiscard(item));
			assertFalse(manager.cancelAndDiscard(item));
			// A later pause request must not undo the confirmed discard.
			manager.cancelTask(item);
			assertEquals(List.of(EpisodeStateEnum.TO_DOWNLOAD), events);
		} finally {
			task.finish.release();
		}
		awaitAllDone();
		assertEquals(List.of(EpisodeStateEnum.TO_DOWNLOAD, EpisodeStateEnum.DISCARDED), events);
		assertFalse(manager.discardPaused(item));
		// The request belongs to the old attempt only.
		var next = new HeldRetrieve(item, false);
		assertAdded(next);
		await(next.started);
		manager.cancelTask(item);
		next.finish.release();
		awaitAllDone();
		assertEquals(EpisodeStateEnum.STOPPED, events.getLast());
	}

	@Test
	public void markingDownloadedDiscardsPausedAndActiveAttempts() throws Exception {
		var item = episode("provider", "id", "title");
		var events = new CopyOnWriteArrayList<EpisodeStateEnum>();
		manager.getRetreivePublisher().attach(event -> events.add(event.getState()));
		var task = new HeldRetrieve(item, false);
		try {
			assertAdded(task);
			await(task.started);
			manager.setDownloaded(item);
			assertTrue(events.contains(EpisodeStateEnum.INDEXED));
		} finally {
			task.finish.release();
		}
		awaitAllDone();
		assertTrue(events.contains(EpisodeStateEnum.DISCARDED));
		assertFalse(events.contains(EpisodeStateEnum.STOPPED));
		assertFalse(manager.discardPaused(item));
		assertEquals(EnqueueSkipReason.ALREADY_DOWNLOADED, skipReason(item, false));
	}

	@Test
	public void discardFollowsTheStateReachedWhileConfirming() throws Exception {
		var paused = episode("provider", "paused", "paused");
		var task = new HeldRetrieve(paused, false);
		assertAdded(task);
		await(task.started);
		manager.cancelTask(paused);
		task.finish.release();
		awaitAllDone();
		assertTrue(manager.cancelAndDiscard(paused));
		assertFalse(manager.discardPaused(paused));

		var failed = episode("provider", "failed", "failed");
		finishAttempt(failed, true);
		assertTrue(manager.cancelAndDiscard(failed));
		assertTrue(retryCounts().isEmpty());

		var done = episode("provider", "done", "done");
		finishAttempt(done, false);
		assertFalse(manager.cancelAndDiscard(done));
	}

	@Test
	public void existingVideoIsReportedBeforeAnyDownload() throws Exception {
		String path = directory.getRoot().getAbsolutePath();
		manager = new EpisodeManager(new DownloaderPluginHolder("", Map.of(), Map.of(),
				path + "/#EPISODE_NAME#.mp4", path, path, path), new ExporterPluginHolder(Map.of(), List.of()),
				new ProviderPluginHolder(Map.of()), Map.of(), null, 1, path);
		var events = new CopyOnWriteArrayList<EpisodeStateEnum>();
		manager.getRetreivePublisher().attach(event -> events.add(event.getState()));
		var item = episode("provider", "id", "title");
		Path video = Files.writeString(Path.of(path, "title.mp4"), "keep");
		var automatic = new RetrieveTask(item, manager.getRetreivePublisher(), manager, null, null, null,
				new DownloadedDAO(item.getCategory(), path), false);
		assertEquals(TaskState.ALREADY_ADD, manager.addRetreiveTask(automatic).getState());
		assertTrue(events.isEmpty());
		assertFalse(manager.findDownloadedEpisodes(item.getCategory()).contains(DownloadedDAO.buildEpisodeKey(item)));
		assertEquals(EnqueueSkipReason.DESTINATION_EXISTS, skipReason(item, false));
		manager.setDownloaded(item);
		assertEquals(EnqueueSkipReason.DESTINATION_EXISTS, skipReason(item, false));
		assertEquals(EnqueueSkipReason.DESTINATION_EXISTS, skipReason(item, true));
		assertEquals(List.of(EpisodeStateEnum.INDEXED), events);
		assertEquals("keep", Files.readString(video));
		// Without the file, the index still asks for confirmation.
		Files.delete(video);
		assertEquals(EnqueueSkipReason.ALREADY_DOWNLOADED, skipReason(item, false));
	}

	@Test
	public void delimitedIdDoesNotShadowItsPrefix() {
		var before = episode("provider", "first|second", "old");
		var dao = new DownloadedDAO(before.getCategory(), directory.getRoot().getAbsolutePath());
		dao.addDownloadedFiles(false, before);
		var history = dao.findDownloadedFiles();
		assertTrue(DownloadedDAO.containsEpisode(history, episode("provider", "first|second", "new")));
		assertFalse(DownloadedDAO.containsEpisode(history, episode("provider", "first", "new")));
	}

	@Test
	public void existingVideoDoesNotBlockItsPendingExport() throws Exception {
		String path = directory.getRoot().getAbsolutePath();
		var item = episode("provider", "id", "title");
		var calls = new java.util.concurrent.atomic.AtomicInteger();
		var plugin = new PluginExporterInterface() {
			public String getName() { return "test"; }
			public ProcessHolder export(String processor, String cmd) {
				if (calls.incrementAndGet() == 1) {
					throw new IllegalStateException("export failed");
				}
				return new MockProcessHolder();
			}
		};
		var export = new ExportDTO(null, null, "test", "output", "", "command", List.of());
		manager = new EpisodeManager(new DownloaderPluginHolder("", Map.of(), Map.of(),
				path + "/#EPISODE_NAME#.mp4", path, path, path),
				new ExporterPluginHolder(Map.of("test", plugin), List.of(export)),
				new ProviderPluginHolder(Map.of()), Map.of(), null, 1, path);
		manager.getSearchPublisher().attach(event -> {
			if (event.getState() == SearchStateEnum.ALL_RETREIVE_DONE) {
				completions.add(event.getState());
			}
		});
		Files.writeString(Path.of(path, "title.mp4"), "keep");
		manager.setDownloaded(item);
		manager.restart(item, true);
		awaitAllDone();
		assertEquals(EnqueueSkipReason.ALREADY_DOWNLOADED, skipReason(item, false));
		assertEquals(1, manager.enqueueIndexedEpisode(item).getAddedCount());
		awaitAllDone();
		assertEquals(2, calls.get());
	}

	private EnqueueSkipReason skipReason(EpisodeDTO item, boolean includeIndexed) {
		var result = includeIndexed ? manager.enqueueIndexedEpisode(item)
				: manager.enqueueEpisodesForDownload(List.of(item));
		return result.getResults().getFirst().getSkipReason();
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

	@Test
	public void onlyManualResumeOrDiscardReleasesPauseForRefresh() throws Exception {
		final EpisodeDTO item = episode("provider", "id", "title");
		final HeldRetrieve owner = new HeldRetrieve(item, false);
		try {
			assertAdded(owner);
			await(owner.started);
			assertFalse(manager.discardPaused(item));
			manager.cancelTask(item);
			assertFalse(manager.discardPaused(item));
		} finally {
			owner.finish.release();
		}
		awaitAllDone();
		final RetrieveTask refresh = new RetrieveTask(item, manager.getRetreivePublisher(), manager,
				null, null, null, null, false);
		assertEquals(TaskState.ALREADY_ADD, manager.addRetreiveTask(refresh).getState());
		assertFalse(manager.discardPaused(episode("other", "id", "title")));
		assertTrue(manager.discardPaused(episode("provider", "id", "renamed")));
		assertFalse(manager.discardPaused(item));
		finishAttempt(item, false);
	}

	@Test
	public void canceledOwnerRejectsBothChildAdmissionsBeforeReservationRelease() throws Exception {
		final EpisodeDTO item = episode("provider", "id", "title");
		final HeldRetrieve owner = new HeldRetrieve(item, false);
		final var publisher = manager.getRetreivePublisher();
		final DownloadTask download = new DownloadTask(item, null, null, publisher, null, true);
		final ExportTask export = new ExportTask(item, null, null, publisher, 0);
		try {
			assertAdded(owner);
			await(owner.started);
			manager.cancelTask(item);
			assertEquals(TaskState.ALREADY_ADD, manager.addDownloadTask(download, "provider").getState());
			assertEquals(TaskState.ALREADY_ADD, manager.addExportTask(export, "test").getState());
			assertTrue(download.isCanceled());
			assertTrue(export.isCanceled());
			assertFalse(manager.hasExportToResume());
		} finally {
			owner.finish.release();
		}
		awaitAllDone();
		assertEquals(Map.of(), retryCounts());
	}

	@Test
	public void cancelQueuedAndActiveDownloadsWithoutPublishingThenRestart() throws Exception {
		stopDownloads(false);
	}

	@Test
	public void discardQueuedAndActiveDownloadsWaitsForExitAndPreservesOtherFiles() throws Exception {
		stopDownloads(true);
	}

	private void stopDownloads(boolean discard) throws Exception {
		final String path = directory.getRoot().getAbsolutePath();
		final EpisodeDTO first = episode("provider", "first", "one");
		final EpisodeDTO second = episode("provider", "second", "two");
		final Path personal = Files.writeString(Path.of(path, "personal.mp4"), "keep");
		final var outputs = new CopyOnWriteArrayList<Path>();
		final CountDownLatch active = new CountDownLatch(1);
		final CountDownLatch queued = new CountDownLatch(1);
		final CountDownLatch stopped = new CountDownLatch(1);
		final Semaphore release = new Semaphore(0);
		final AtomicBoolean initial = new AtomicBoolean(true);
		final LinkedBlockingQueue<EpisodeStateEnum> events = new LinkedBlockingQueue<>();
		final PluginProviderDownloaderInterface plugin = new PluginProviderDownloaderInterface() {
			public String getName() { return "provider"; }
			public Set<CategoryDTO> findCategory() { return Set.of(); }
			public Set<EpisodeDTO> findEpisode(CategoryDTO category) { return Set.of(); }
			public DownloadableState canDownload(String input) { return DownloadableState.IMPOSSIBLE; }
			public ProcessHolder download(DownloadParamDTO param, DownloaderPluginHolder plugins) {
				return new MockProcessHolder() {
					public void start() {
						try {
							outputs.add(Files.write(Path.of(param.getDownloadOutput()), new byte[] {1}));
						} catch (IOException e) {
							throw new UncheckedIOException(e);
						}
						if (initial.getAndSet(false)) {
							active.countDown();
							release.acquireUninterruptibly();
						}
					}
					public void stop() { stopped.countDown(); }
				};
			}
		};
		manager = new EpisodeManager(new DownloaderPluginHolder("", Map.of(), Map.of(),
				path + "/#EPISODE_NAME#.mp4", path, path, path), new ExporterPluginHolder(Map.of(), List.of()),
				new ProviderPluginHolder(Map.of("provider", plugin)), Map.of("retreive", 2), null, 1, path);
		manager.getRetreivePublisher().attach(event -> events.add(event.getState()));
		manager.getSearchPublisher().attach(event -> {
			if (event.getState() == SearchStateEnum.ALL_RETREIVE_DONE) {
				completions.add(event.getState());
			}
		});
		try {
			manager.restart(first, false);
			await(active);
			final TaskAdder observeAdmission = new TaskAdder() {
				public TaskAdResult addDownloadTask(DownloadTask child, String channel) {
					final TaskAdResult result = manager.addDownloadTask(child, channel);
					queued.countDown();
					return result;
				}

				public TaskAdResult addExportTask(ExportTask child, String category) {
					throw new AssertionError("Unexpected export");
				}

				public TaskAdResult addRetreiveTask(RetrieveTask task) {
					throw new AssertionError("Unexpected retrieve");
				}
			};
			manager.addRetreiveTask(new RetrieveTask(second, manager.getRetreivePublisher(), observeAdmission,
					new ExporterPluginHolder(Map.of(), List.of()), plugin,
					new DownloaderPluginHolder("", Map.of(), Map.of(), path + "/two.mp4", path, path, path),
					new DownloadedDAO(second.getCategory(), path), true));
			await(queued);
			var duplicates = manager.enqueueEpisodesForDownload(List.of(first, second));
			assertEquals(EnqueueSkipReason.ALREADY_DOWNLOADING, duplicates.getResults().getFirst().getSkipReason());
			assertEquals(EnqueueSkipReason.ALREADY_QUEUED, duplicates.getResults().getLast().getSkipReason());
			if (discard) {
				assertTrue(manager.cancelAndDiscard(second));
				assertTrue(manager.cancelAndDiscard(first));
				assertFalse(manager.cancelAndDiscard(first));
			} else {
				manager.cancelTask(second);
				manager.cancelTask(first);
			}
			await(stopped);
			assertTrue(Files.exists(outputs.getFirst()));
			manager.restart(first, false);
			assertEquals(2, Collections.frequency(events, EpisodeStateEnum.TO_DOWNLOAD));
		} finally {
			release.release();
		}
		awaitAllDone();
		assertEquals(2, Collections.frequency(events, discard ? EpisodeStateEnum.DISCARDED : EpisodeStateEnum.STOPPED));
		if (discard) {
			assertEquals(0, Collections.frequency(events, EpisodeStateEnum.STOPPED));
		}
		assertEquals(!discard, Files.exists(outputs.getFirst()));
		assertEquals("keep", Files.readString(personal));
		if (discard) {
			assertFalse(manager.discardPaused(first));
			assertFalse(manager.discardPaused(second));
		}
		assertEquals(1, Collections.frequency(events, EpisodeStateEnum.DOWNLOAD_STARTING));
		assertEquals(5, events.size());
		assertTrue(manager.findDownloadedEpisodes(first.getCategory()).isEmpty());
		assertFalse(Files.exists(Path.of(path, "one.mp4")));
		assertEquals(Map.of(), retryCounts());
		manager.restart(first, false);
		awaitAllDone();
		assertTrue(events.contains(EpisodeStateEnum.READY));
		assertTrue(Files.isRegularFile(Path.of(path, "one.mp4")));
	}

	@Test
	public void cancelWhilePreparingNeverStartsLateHolder() throws Exception {
		cancelExport(true);
	}

	@Test
	public void activeStopWaitsForChildCleanupAndAllowsRestart() throws Exception {
		cancelExport(false);
	}

	private void cancelExport(boolean preparing) throws Exception {
		final EpisodeDTO item = episode("provider", "id", "title");
		final CountDownLatch entered = new CountDownLatch(1);
		final Semaphore release = new Semaphore(0);
		final AtomicBoolean started = new AtomicBoolean();
		final CountDownLatch stopped = new CountDownLatch(1);
		final List<EpisodeStateEnum> events = new CopyOnWriteArrayList<>();
		manager.getRetreivePublisher().attach(event -> events.add(event.getState()));
		final PluginExporterInterface plugin = new PluginExporterInterface() {
			public String getName() { return "test"; }
			public ProcessHolder export(String processor, String cmd) {
				if (preparing) {
					entered.countDown();
					release.acquireUninterruptibly();
				}
				return new MockProcessHolder() {
					public void start() {
						started.set(true);
						entered.countDown();
						if (!preparing) {
							release.acquireUninterruptibly();
						}
					}
					public void stop() { stopped.countDown(); }
				};
			}
		};
		final ExportDTO step = new ExportDTO(null, null, "test", "output", "", "test", List.of());
		final var exporter = new ExporterPluginHolder(Map.of("test", plugin), List.of(step, step));
		final RetrieveTask task = new RetrieveTask(item, manager.getRetreivePublisher(), manager,
				exporter, null, null, null, true);
		task.setEpisodeExportState(new EpisodeExportState(item, 0));
		try {
			assertEquals(TaskState.ADDED, manager.addRetreiveTask(task).getState());
			await(entered);
			manager.cancelTask(item);
			manager.cancelTask(item);
			if (!preparing) {
				await(stopped);
			}
			assertTrue(task.isRunning());
			assertEquals(TaskState.ALREADY_ADD, manager.addRetreiveTask(new HeldRetrieve(item, false)).getState());
			assertFalse(events.contains(EpisodeStateEnum.STOPPED));
		} finally {
			release.release();
		}
		awaitAllDone();
		assertEquals(!preparing, started.get());
		await(stopped);
		assertEquals(preparing ? List.of(EpisodeStateEnum.TO_EXPORT, EpisodeStateEnum.TO_EXPORT, EpisodeStateEnum.STOPPED)
				: List.of(EpisodeStateEnum.TO_EXPORT, EpisodeStateEnum.TO_EXPORT, EpisodeStateEnum.EXPORT_STARTING,
						EpisodeStateEnum.STOPPED), events);
		assertEquals(Map.of(), retryCounts());
		assertTrue(manager.hasExportToResume());
		// A different export plan must not inherit the interrupted step.
		var rejected = new java.util.concurrent.LinkedBlockingQueue<String>();
		manager.getRetreivePublisher().attach(event -> {
			if (event.getState() == EpisodeStateEnum.STOPPED) {
				rejected.add(String.valueOf(event.getOperation()));
			}
		});
		assertEquals(TaskState.ALREADY_ADD, manager.addRetreiveTask(new HeldRetrieve(item, false)).getState());
		assertEquals("export-mismatch", rejected.poll(2, TimeUnit.SECONDS));
		assertTrue(manager.hasExportToResume());
		var retry = new HeldRetrieve(item, false, exporter);
		retry.finish.release();
		assertAdded(retry);
		awaitAllDone();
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

	@Test
	public void invalidEpisodeLeavesQueueAndCanBeDiscarded() throws Exception {
		final var item = episode("provider", "", "title");
		final List<EpisodeStateEnum> observed = new ArrayList<>();
		manager.getRetreivePublisher().attach(event -> observed.add(event.getState()));
		final var task = new RetrieveTask(item, manager.getRetreivePublisher(), manager,
				null, null, null, null, true);
		assertEquals(TaskState.ADDED, manager.addRetreiveTask(task).getState());
		awaitAllDone();
		assertEquals(List.of(EpisodeStateEnum.TO_DOWNLOAD, EpisodeStateEnum.DOWNLOAD_FAILED), observed);
		assertTrue(manager.discardPaused(item));
		assertTrue(retryCounts().isEmpty());
	}

	@Test
	public void discardFailureBeforeFirstByteClearsRetryCount() throws Exception {
		EpisodeDTO item = episode("provider", "id", "title");
		finishAttempt(item, true);
		assertFalse(retryCounts().isEmpty());
		assertTrue(manager.discardPaused(item));
		assertTrue(retryCounts().isEmpty());
		assertFalse(manager.discardPaused(item));
		finishAttempt(item, false);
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
			this(episode, failed, null);
		}

		HeldRetrieve(final EpisodeDTO episode, final boolean failed, ExporterPluginHolder exporter) {
			super(episode, manager.getRetreivePublisher(), manager, exporter, null, null, null, true);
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

	@Test
	public void pausedNestedExportResumesOnlyTheInterruptedCommand() throws Exception {
		var item = episode("provider", "id", "title");
		var entered = new CountDownLatch(1);
		var blocking = new AtomicBoolean(true);
		var calls = new CopyOnWriteArrayList<String>();
		var releaseStop = new Semaphore(0);
		var stopping = new CountDownLatch(1);
		var plugin = new PluginExporterInterface() {
			public String getName() { return "test"; }
			public ProcessHolder export(String processor, String cmd) {
				return new MockProcessHolder() {
					public void start() {
						calls.add(cmd);
						if (cmd.equals("child") && blocking.getAndSet(false)) {
							entered.countDown();
							try {
								stopping.await();
							} catch (InterruptedException expected) {
								Thread.currentThread().interrupt();
							}
						}
					}
					public void stop() {
						stopping.countDown();
						releaseStop.acquireUninterruptibly();
					}
				};
			}
		};
		ExportDTO child = new ExportDTO(null, null, "test", "output", "", "child", List.of());
		ExportDTO parent = new ExportDTO(null, null, "test", "output", "", "parent", List.of(child));
		var exporter = new ExporterPluginHolder(Map.of("test", plugin), List.of(parent));
		var owner = new RetrieveTask(item, manager.getRetreivePublisher(), manager, exporter, null, null, null, true);
		owner.setEpisodeExportState(new EpisodeExportState(item, 0));
		assertEquals(TaskState.ADDED, manager.addRetreiveTask(owner).getState());
		try {
			await(entered);
			var cancel = java.util.concurrent.CompletableFuture.runAsync(() -> manager.cancelTask(item));
			await(stopping);
			cancel.get(2, TimeUnit.SECONDS);
			assertEquals(TaskState.ALREADY_ADD, manager.addRetreiveTask(new HeldRetrieve(item, false)).getState());
		} finally {
			releaseStop.release();
		}
		awaitAllDone();
		assertEquals(List.of(0, 0), owner.getWork().exportPath());
		var next = new RetrieveTask(item, manager.getRetreivePublisher(), manager, exporter, null, null, null, true);
		assertEquals(TaskState.ADDED, manager.addRetreiveTask(next).getState());
		awaitAllDone();
		assertEquals(List.of("parent", "child", "child"), calls);
		assertFalse(manager.hasExportToResume());
	}

	@Test
	public void resumedNestedExportHonorsItsParentCondition() throws Exception {
		var item = episode("provider", "id", "title");
		var calls = new CopyOnWriteArrayList<String>();
		var plugin = new PluginExporterInterface() {
			public String getName() { return "test"; }
			public ProcessHolder export(String processor, String cmd) {
				calls.add(cmd);
				return new MockProcessHolder();
			}
		};
		var child = new ExportDTO(null, null, "test", "output", "", "child", List.of());
		var parent = new ExportDTO("#EPISODE_NAME#", "other", "test", "output", "", "parent", List.of(child));
		var next = new ExportDTO(null, null, "test", "output", "", "next", List.of());
		var exporter = new ExporterPluginHolder(Map.of("test", plugin), List.of(parent, next));
		var step = new EpisodeExportState(item, List.of(0, 0));
		new com.dabi.habitv.core.dao.ExportDAO(directory.getRoot().getAbsolutePath()).addExportStep(step);
		var task = new RetrieveTask(item, manager.getRetreivePublisher(), manager, exporter, null, null, null, true);
		task.setEpisodeExportState(step);
		assertEquals(TaskState.ADDED, manager.addRetreiveTask(task).getState());
		awaitAllDone();
		assertEquals(List.of("next"), calls);
		assertFalse(manager.hasExportToResume());
	}

	@Test
	public void pausingAQueuedExportKeepsItsCheckpoint() throws Exception {
		var item = episode("provider", "id", "title");
		var calls = new java.util.concurrent.atomic.AtomicInteger();
		var plugin = new PluginExporterInterface() {
			public String getName() { return "test"; }
			public ProcessHolder export(String processor, String cmd) {
				calls.incrementAndGet();
				return new MockProcessHolder();
			}
		};
		var export = new ExportDTO(null, null, "test", "output", "", "command", List.of());
		var exporter = new ExporterPluginHolder(Map.of("test", plugin), List.of(export));
		var task = new RetrieveTask(item, manager.getRetreivePublisher(), manager, exporter, null, null, null, true);
		task.setEpisodeExportState(new EpisodeExportState(item, 0));
		manager.getRetreivePublisher().attach(event -> {
			// The retrieve is running: this is the export's own queue notification.
			if (event.getState() == EpisodeStateEnum.TO_EXPORT && task.isRunning()) {
				manager.cancelTask(item);
			}
		});
		assertEquals(TaskState.ADDED, manager.addRetreiveTask(task).getState());
		awaitAllDone();
		assertEquals(0, calls.get());
		assertTrue(manager.hasExportToResume());
		assertTrue(manager.cancelAndDiscard(item));
		assertFalse(manager.hasExportToResume());
	}

	@Test
	public void discardDuringExportRetryPreventsTheExport() throws Exception {
		String path = directory.getRoot().getAbsolutePath();
		var item = episode("provider", "id", "title");
		var calls = new java.util.concurrent.atomic.AtomicInteger();
		var stopped = new CountDownLatch(1);
		var plugin = new PluginExporterInterface() {
			public String getName() { return "test"; }
			public ProcessHolder export(String processor, String cmd) {
				if (calls.incrementAndGet() == 1) {
					throw new IllegalStateException("export failed");
				}
				return new MockProcessHolder() {
					public void start() {
						try {
							stopped.await(2, TimeUnit.SECONDS);
						} catch (InterruptedException expected) {
							Thread.currentThread().interrupt();
						}
					}
					public void stop() { stopped.countDown(); }
				};
			}
		};
		var provider = new PluginProviderDownloaderInterface() {
			public String getName() { return "provider"; }
			public Set<CategoryDTO> findCategory() { return Set.of(); }
			public Set<EpisodeDTO> findEpisode(CategoryDTO c) { return Set.of(); }
			public DownloadableState canDownload(String input) { return DownloadableState.IMPOSSIBLE; }
			public ProcessHolder download(DownloadParamDTO param, DownloaderPluginHolder plugins) {
				throw new AssertionError("export only");
			}
		};
		var export = new ExportDTO(null, null, "test", "output", "", "command", List.of());
		manager = new EpisodeManager(new DownloaderPluginHolder("", Map.of(), Map.of(), path, path, path, path),
				new ExporterPluginHolder(Map.of("test", plugin), List.of(export)),
				new ProviderPluginHolder(Map.of("provider", provider)), Map.of(), null, 1, path);
		var events = new CopyOnWriteArrayList<EpisodeStateEnum>();
		manager.getRetreivePublisher().attach(event -> events.add(event.getState()));
		var discard = new Thread(() -> manager.cancelAndDiscard(item));
		manager.getSearchPublisher().attach(event -> {
			if (event.getState() == SearchStateEnum.ALL_RETREIVE_DONE) {
				completions.add(event.getState());
			} else if (event.getState() == SearchStateEnum.RESUME_EXPORT) {
				discard.start();
				try {
					discard.join(300);
				} catch (InterruptedException e) {
					throw new IllegalStateException(e);
				}
			}
		});
		manager.restart(item, true);
		awaitAllDone();
		manager.reTryExport(null);
		discard.join();
		awaitAllDone();
		assertEquals(EpisodeStateEnum.DISCARDED, events.getLast());
		assertFalse(events.contains(EpisodeStateEnum.READY));
		assertFalse(manager.hasExportToResume());
	}

	@Test
	public void sameIdExportsFromIndependentProvidersSurviveReload() {
		String root = directory.getRoot().getAbsolutePath();
		var dao = new com.dabi.habitv.core.dao.ExportDAO(root);
		var first = new EpisodeExportState(episode("first", "id", "title"), 1);
		var second = new EpisodeExportState(episode("second", "id", "title"), 1);
		dao.addExportStep(first);
		dao.addExportStep(second);
		dao.removeExportStep(first);
		assertEquals(List.of(second), List.copyOf(new com.dabi.habitv.core.dao.ExportDAO(root).loadExportStep()));
	}

	@Test
	public void failedTransferSurvivesPreflightFailureAndRetryOrDiscard() throws Exception {
		String path = directory.getRoot().getAbsolutePath();
		var item = episode("provider", "first", "one");
		var outputs = new CopyOnWriteArrayList<String>();
		var plugin = new PluginProviderDownloaderInterface() {
			public String getName() { return "provider"; }
			public Set<CategoryDTO> findCategory() { return Set.of(); }
			public Set<EpisodeDTO> findEpisode(CategoryDTO c) { return Set.of(); }
			public DownloadableState canDownload(String input) { return DownloadableState.IMPOSSIBLE; }
			public ProcessHolder download(DownloadParamDTO param, DownloaderPluginHolder plugins) {
				String output = param.getDownloadOutput();
				outputs.add(output);
				if (outputs.size() == 2) {
					throw new IllegalStateException("preflight offline");
				}
				class HttpTransfer extends MockProcessHolder implements com.dabi.habitv.api.plugin.holder.ResumableProcess {
					long offset;
					// Reject the third attempt before start. The next one must reuse the same bytes.
					public boolean usesPartFiles() { return outputs.size() != 3; }
					public boolean allowsResume() { return true; }
					public void resumeFrom(int fragments, long bytes) { offset = bytes; }
					public void start() {
						try {
							Path partial = Path.of(output + ".part");
							if (outputs.size() == 4 && offset == 5) {
								Files.move(partial, Path.of(output));
								return;
							}
							Files.writeString(partial, "saved");
							throw new IllegalStateException("network disconnected");
						} catch (IOException e) {
							throw new UncheckedIOException(e);
						}
					}
				}
				return new HttpTransfer();
			}
		};
		manager = new EpisodeManager(new DownloaderPluginHolder("", Map.of(), Map.of(),
				path + "/#EPISODE_NAME#.mp4", path, path, path), new ExporterPluginHolder(Map.of(), List.of()),
				new ProviderPluginHolder(Map.of("provider", plugin)), Map.of(), null, 1, path);
		manager.getSearchPublisher().attach(event -> {
			if (event.getState() == SearchStateEnum.ALL_RETREIVE_DONE) {
				completions.add(event.getState());
			}
		});
		for (int i = 0; i < 4; i++) {
			manager.restart(item, false);
			awaitAllDone();
		}
		assertEquals(4, outputs.size());
		assertEquals(1, outputs.stream().distinct().count());
		assertEquals("saved", Files.readString(Path.of(path, "one.mp4")));
		var other = episode("provider", "second", "two");
		manager.restart(other, false);
		awaitAllDone();
		Path partial = Path.of(outputs.getLast() + ".part");
		assertTrue(Files.exists(partial));
		assertTrue(manager.discardPaused(other));
		assertFalse(Files.exists(partial));
	}
}
