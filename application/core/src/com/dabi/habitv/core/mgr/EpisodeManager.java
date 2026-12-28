package com.dabi.habitv.core.mgr;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.log4j.Logger;

import com.dabi.habitv.api.plugin.api.PluginProviderInterface;
import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.exception.InvalidEpisodeException;
import com.dabi.habitv.api.plugin.exception.TechnicalException;
import com.dabi.habitv.api.plugin.holder.DownloaderPluginHolder;
import com.dabi.habitv.api.plugin.holder.ExporterPluginHolder;
import com.dabi.habitv.api.plugin.holder.ProviderPluginHolder;
import com.dabi.habitv.api.plugin.pub.Publisher;
import com.dabi.habitv.core.dao.DlErrorDAO;
import com.dabi.habitv.core.dao.DownloadedDAO;
import com.dabi.habitv.core.dao.EpisodeExportState;
import com.dabi.habitv.core.dao.ExportDAO;
import com.dabi.habitv.core.event.EpisodeStateEnum;
import com.dabi.habitv.core.event.RetreiveEvent;
import com.dabi.habitv.core.event.SearchEvent;
import com.dabi.habitv.core.event.SearchStateEnum;
import com.dabi.habitv.core.metadata.MediaNamingService;
import com.dabi.habitv.core.task.BatchEnqueueResult;
import com.dabi.habitv.core.task.DownloadTask;
import com.dabi.habitv.core.task.DownloadWork;
import com.dabi.habitv.core.task.PausedTransfers;
import com.dabi.habitv.core.task.EnqueueSkipReason;
import com.dabi.habitv.core.task.EpisodeDuplicateDetector;
import com.dabi.habitv.core.task.EpisodeEnqueueResult;
import com.dabi.habitv.core.task.EpisodeIdentity;
import com.dabi.habitv.core.task.ExportTask;
import com.dabi.habitv.core.task.RetrieveTask;
import com.dabi.habitv.core.task.SearchTask;
import com.dabi.habitv.core.task.TaskAdResult;
import com.dabi.habitv.core.task.TaskAdder;
import com.dabi.habitv.core.task.TaskListener;
import com.dabi.habitv.core.task.TaskMgr;
import com.dabi.habitv.core.task.TaskMgrListener;
import com.dabi.habitv.core.task.TaskState;
import com.dabi.habitv.core.task.TaskTypeEnum;
import com.dabi.habitv.framework.plugin.utils.DownloadFailureDiagnostics;

public final class EpisodeManager extends AbstractManager implements TaskAdder {

	private static final Logger LOG = Logger.getLogger(EpisodeManager.class);

	private static final String DOWNLOAD_POOL_CATEGORY = "default";

	private final TaskMgr<RetrieveTask, Object> retreiveMgr;

	private final TaskMgr<DownloadTask, Object> downloadMgr;

	private final TaskMgr<ExportTask, Object> exportMgr;

	private final TaskMgr<SearchTask, Object> searchMgr;

	private final DownloaderPluginHolder downloader;
	private final PausedTransfers checkpoints;

	private final ExporterPluginHolder exporter;

	private final Publisher<RetreiveEvent> retreivePublisher;

	private final Publisher<SearchEvent> searchPublisher;

	// Guard retrieve reservations and retry counts with the EpisodeManager monitor.
	private final Map<EpisodeIdentity, RetrieveTask> runningRetreiveTasks = new HashMap<>();

	private final Set<EpisodeIdentity> discardOnStop = new HashSet<>();

	private final Map<EpisodeIdentity, DownloadWork> paused = new HashMap<>();

	private final Map<EpisodeIdentity, DownloadWork> failedWork = new HashMap<>();

	private final Map<EpisodeIdentity, Integer> downloadAttempts = new HashMap<>();

	private final ExportDAO exportDAO;

	private final Integer maxAttempts;

	/**
	 * True from enqueue/STARTING until {@link SearchStateEnum#ALL_SEARCH_DONE}.
	 * Closes the gap between the last search Future completing and the UI event.
	 */
	private boolean searchCycleActive;

	// Multiple workers can observe the same transition to an empty queue.
	private boolean retrieveCycleActive;

	/**
	 * At most one coalesced refresh retained while a search cycle is active.
	 * Latest overlapping request wins; drained after ALL_SEARCH_DONE.
	 */
	private Map<String, CategoryDTO> pendingRefreshCategories;

	EpisodeManager(final DownloaderPluginHolder downloader, final ExporterPluginHolder exporter,
			final ProviderPluginHolder providerPluginHolder, final Map<String, Integer> taskName2PoolSize,
			final Integer maxAttempts, final int maxConcurrentDownloads, String appDir) {
		super(providerPluginHolder);
		exportDAO = new ExportDAO(appDir);
		// task mgrs
		retreiveMgr = new TaskMgr<RetrieveTask, Object>(TaskTypeEnum.retreive.getPoolSize(taskName2PoolSize),
				buildRetreiveTaskMgrListener(), taskName2PoolSize);
		downloadMgr = new TaskMgr<DownloadTask, Object>(maxConcurrentDownloads,
				buildDownloadTaskMgrListener(), Collections.<String, Integer> emptyMap());
		exportMgr = new TaskMgr<ExportTask, Object>(TaskTypeEnum.export.getPoolSize(taskName2PoolSize), buildExportTaskMgrListener(),
				taskName2PoolSize);
		searchMgr = new TaskMgr<SearchTask, Object>(TaskTypeEnum.search.getPoolSize(taskName2PoolSize), buildSearchTaskMgrListener(),
				taskName2PoolSize);
		// publisher
		retreivePublisher = new Publisher<>();
		searchPublisher = new Publisher<>();
		this.downloader = downloader;
		this.checkpoints = new PausedTransfers(appDir);
		this.exporter = exporter;
		this.maxAttempts = maxAttempts;
	}

	synchronized void retreiveEpisode(final Map<String, CategoryDTO> categoriesToGrab) {
		Collection<PluginProviderInterface> providerPlugins = getProviderPluginHolder().getPlugins();
		boolean overlap = searchCycleActive;
		final List<PluginProviderInterface> providersToSearch = new ArrayList<>();
		final List<Set<CategoryDTO>> categoriesToSearch = new ArrayList<>();
		final List<String> emptyProviderNames = new ArrayList<>();
		for (final PluginProviderInterface provider : providerPlugins) {
			CategoryDTO categoryPlugin = categoriesToGrab.get(provider.getName());
			if (categoryPlugin != null) {
				final Set<CategoryDTO> categories = categoryPlugin.getSubCategories();
				if (categories != null && !categories.isEmpty()) {
					final String providerKey = provider.getName();
					if (searchMgr.hasQueuedOrActiveTask(providerKey)) {
						overlap = true;
						break;
					}
					providersToSearch.add(provider);
					categoriesToSearch.add(categories);
				} else {
					emptyProviderNames.add(provider.getName());
				}
			}
		}
		if (overlap) {
			LOG.info("Deferring overlapping refresh until the active search cycle finishes");
			pendingRefreshCategories = new HashMap<String, CategoryDTO>(categoriesToGrab);
			return;
		}
		if (!providersToSearch.isEmpty()) {
			searchCycleActive = true;
			searchPublisher.addNews(new SearchEvent(SearchStateEnum.STARTING,
					String.valueOf(providersToSearch.size() + emptyProviderNames.size())));
			for (final String emptyProvider : emptyProviderNames) {
				searchPublisher.addNews(new SearchEvent(emptyProvider, SearchStateEnum.DONE));
			}
			for (int i = 0; i < providersToSearch.size(); i++) {
				final PluginProviderInterface provider = providersToSearch.get(i);
				searchMgr.addTask(provider.getName(),
						new SearchTask(provider, categoriesToSearch.get(i), this, searchPublisher,
								retreivePublisher, downloader, exporter));
			}
		} else {
			if (!emptyProviderNames.isEmpty()) {
				searchPublisher.addNews(new SearchEvent(SearchStateEnum.STARTING,
						String.valueOf(emptyProviderNames.size())));
				for (final String emptyProvider : emptyProviderNames) {
					searchPublisher.addNews(new SearchEvent(emptyProvider, SearchStateEnum.DONE));
				}
			}
			searchPublisher.addNews(new SearchEvent(SearchStateEnum.ALL_SEARCH_DONE));
		}
	}

	private TaskMgrListener buildExportTaskMgrListener() {
		return new TaskMgrListener() {

			@Override
			public void onFailed(final Throwable throwable) {
				searchPublisher.addNews(new SearchEvent(SearchStateEnum.ERROR, throwable));
			}

			@Override
			public void onAllTreatmentDone() {

			}
		};
	}

	private TaskMgrListener buildDownloadTaskMgrListener() {
		return new TaskMgrListener() {

			@Override
			public void onFailed(final Throwable throwable) {
				searchPublisher.addNews(new SearchEvent(SearchStateEnum.ERROR, throwable));
			}

			@Override
			public void onAllTreatmentDone() {

			}
		};
	}

	private TaskMgrListener buildRetreiveTaskMgrListener() {
		return new TaskMgrListener() {

			@Override
			public void onFailed(final Throwable throwable) {
				searchPublisher.addNews(new SearchEvent(SearchStateEnum.ERROR, throwable));
			}

			@Override
			public void onAllTreatmentDone() {
				publishRetrieveDoneIfIdle();
			}
		};
	}

	synchronized void publishRetrieveDoneIfIdle() {
		// Recheck after TaskMgr releases its monitor in case another task was admitted.
		if (retrieveCycleActive && runningRetreiveTasks.isEmpty() && retreiveMgr.getQueuedOrActiveTaskCount() == 0) {
			retrieveCycleActive = false;
			searchPublisher.addNews(new SearchEvent(SearchStateEnum.ALL_RETREIVE_DONE));
		}
	}

	private TaskMgrListener buildSearchTaskMgrListener() {
		return new TaskMgrListener() {

			@Override
			public void onFailed(final Throwable throwable) {

			}

			@Override
			public void onAllTreatmentDone() {
				synchronized (EpisodeManager.this) {
					// Re-check under EpisodeManager then TaskMgr (safe lock
					// order) so ALL_SEARCH_DONE is not published if addTask
					// won the gap after TaskMgr released its monitor.
					if (!searchCycleActive || searchMgr.getQueuedOrActiveTaskCount() > 0) {
						return;
					}
					searchCycleActive = false;
					searchPublisher.addNews(new SearchEvent(SearchStateEnum.ALL_SEARCH_DONE));
					final Map<String, CategoryDTO> pending = pendingRefreshCategories;
					pendingRefreshCategories = null;
					if (pending != null) {
						LOG.info("Running coalesced pending refresh");
						// Reentrant: keep EpisodeManager locked so a concurrent
						// manual refresh cannot overwrite pending with a stale
						// snapshot while we start the coalesced cycle.
						retreiveEpisode(pending);
					}
				}
			}
		};
	}

	@Override
	public synchronized TaskAdResult addDownloadTask(final DownloadTask downloadTask, final String channel) {
		if (!canSubmitChild(downloadTask.getEpisode())) {
			downloadTask.cancel();
			return new TaskAdResult(TaskState.ALREADY_ADD);
		}
		if (!downloadMgr.addTask(downloadTask.getEpisode(), downloadTask, DOWNLOAD_POOL_CATEGORY)) {
			return new TaskAdResult(TaskState.ALREADY_ADD);
		}
		return new TaskAdResult(TaskState.ADDED);
	}

	public BatchEnqueueResult enqueueEpisodesForDownload(final Collection<EpisodeDTO> episodes) {
		return enqueueEpisodesForDownload(episodes, false);
	}

	/** The first category scan also indexes episodes that were never transferred. */
	public BatchEnqueueResult enqueueIndexedEpisode(EpisodeDTO episode) {
		return enqueueEpisodesForDownload(List.of(episode), true);
	}

	private synchronized BatchEnqueueResult enqueueEpisodesForDownload(
			final Collection<EpisodeDTO> episodes, boolean includeIndexed) {
		final List<EpisodeEnqueueResult> results = new ArrayList<>();
		if (episodes == null || episodes.isEmpty()) {
			return new BatchEnqueueResult(results);
		}
		final Map<String, Set<String>> downloadedEpisodesByCategory = new HashMap<>();
		final EpisodeDuplicateDetector duplicateDetector = new EpisodeDuplicateDetector();
		for (final EpisodeDTO episode : episodes) {
			if (episode == null || episode.getCategory() == null) {
				continue;
			}
			final boolean onHold = restorePaused(episode);
			EnqueueSkipReason skipReason = duplicateDetector.detectSkipReason(
					episode, !includeIndexed && !onHold && isAlreadyDownloaded(episode, downloadedEpisodesByCategory),
					isRetrieveQueued(episode), isDownloadActive(episode));
			if (skipReason == null && onHold) {
				skipReason = EnqueueSkipReason.ALREADY_PAUSED;
			}
			// Report the file before offering to download an indexed episode again.
			if ((skipReason == null || skipReason == EnqueueSkipReason.ALREADY_DOWNLOADED)
					&& destinationBlocksDownload(episode)) {
				skipReason = EnqueueSkipReason.DESTINATION_EXISTS;
			}
			if (skipReason != null) {
				LOG.info("Duplicate skipped for " + episode + ": " + skipReason);
				results.add(new EpisodeEnqueueResult(episode, TaskState.ALREADY_ADD,
						skipReason));
				continue;
			}
			LOG.info("Episode queued for download: " + episode);
			restart(episode, false);
			results.add(new EpisodeEnqueueResult(episode, TaskState.ADDED, null));
		}
		return new BatchEnqueueResult(results);
	}

	private boolean destinationBlocksDownload(final EpisodeDTO episode) {
		final DownloadWork failed = failedWork.get(EpisodeIdentity.fromEpisode(episode));
		if (failed != null && failed.exportPath() != null) {
			// Only the export remains, and it needs the finished file.
			return false;
		}
		try {
			return new File(MediaNamingService.resolveOutputPath(downloader.getDownloadOutput(), episode)).isFile();
		} catch (RuntimeException e) {
			// Let the download report invalid episode metadata.
			LOG.debug("Could not resolve the destination of " + episode, e);
			return false;
		}
	}

	private boolean isAlreadyDownloaded(final EpisodeDTO episode,
			final Map<String, Set<String>> downloadedEpisodesByCategory) {
		final String categoryKey = getCategoryKey(episode.getCategory());
		Set<String> downloadedEpisodes = downloadedEpisodesByCategory.get(categoryKey);
		if (downloadedEpisodes == null) {
			final DownloadedDAO dlDAO = new DownloadedDAO(episode.getCategory(),
					downloader.getIndexDir());
			downloadedEpisodes = dlDAO.findDownloadedFiles();
			downloadedEpisodesByCategory.put(categoryKey, downloadedEpisodes);
		}
		return DownloadedDAO.containsEpisodeOrLegacyName(downloadedEpisodes,
				episode);
	}

	private String getCategoryKey(final CategoryDTO category) {
		return category.getPlugin() + "#" + category.getId();
	}

	private boolean isRetrieveQueued(final EpisodeDTO episode) {
		final EpisodeIdentity identity = EpisodeIdentity.fromEpisode(episode);
		return runningRetreiveTasks.containsKey(identity)
				|| retreiveMgr.hasQueuedOrActiveTask(identity);
	}

	private boolean isDownloadActive(final EpisodeDTO episode) {
		return downloadMgr.hasRunningTask(episode);
	}

	@Override
	public synchronized TaskAdResult addRetreiveTask(final RetrieveTask retreiveTask) {
		final EpisodeDTO episode = retreiveTask.getEpisode();
		final EpisodeIdentity identity = EpisodeIdentity.fromEpisode(episode);
		restorePaused(episode);
		DownloadWork held = paused.get(identity);
		if (held != null && held.exportPath() != null && (retreiveTask.isManual() || retreiveTask.exportOnly())
				&& !matchesPausedExport(retreiveTask, held)) {
			// The held export remains valid. Allow a retry after the plan or destination is corrected.
			retreivePublisher.addNews(new RetreiveEvent(episode, EpisodeStateEnum.STOPPED, "export-mismatch"));
			return new TaskAdResult(TaskState.ALREADY_ADD);
		}
		if (held != null && ("unverified".equals(held.pauseInfo())
				|| (retreiveTask.exportOnly() && held.exportPath() == null))) {
			return new TaskAdResult(TaskState.ALREADY_ADD);
		}
		// Provider searches can outlive a transfer. Recheck history under the
		// same lock that releases and acquires queue reservations.
		if (!retreiveTask.isManual() && !retreiveTask.exportOnly()) {
			if (destinationBlocksDownload(episode)) {
				LOG.info("Automatic download skipped because the destination exists: " + episode);
				return new TaskAdResult(TaskState.ALREADY_ADD);
			}
			if (isAlreadyDownloaded(episode, new HashMap<>())) {
				return new TaskAdResult(TaskState.ALREADY_ADD);
			}
		}
		if ((!retreiveTask.isManual() && !retreiveTask.exportOnly() && paused.containsKey(identity))
				|| runningRetreiveTasks.putIfAbsent(identity, retreiveTask) != null) {
			return new TaskAdResult(TaskState.ALREADY_ADD);
		}

		final boolean wasPaused = paused.containsKey(identity);
		final DownloadWork previous = wasPaused ? paused.remove(identity) : failedWork.remove(identity);
		final boolean deferred = wasPaused && previous != null && previous.needsResumeValidation();
		boolean submitted = false;
		try {
			if (previous != null) {
				if (deferred) {
					previous.onResumeAccepted(() -> forgetCheckpoint(identity));
				}
				retreiveTask.resume(previous);
			}
			retreiveTask.setListener(new TaskListener() {

				@Override
				public void onTaskEnded() {
					recordRetrieveResult(identity, retreiveTask, false);
					if (retreiveTask.exportOnly()) {
						// A checkpoint skipped by its condition must not be retried forever.
						exportDAO.removeEpisode(identity);
					}
				}

				@Override
				public void onTaskFailed(Throwable failure) {
					if (recordRetrieveResult(identity, retreiveTask, true)) {
						new DlErrorDAO().addDownloadErrorFiles(episode.getFullNameNoNum());
						retreivePublisher.addNews(new RetreiveEvent(episode, EpisodeStateEnum.TO_MANY_FAILED));
					} else if (failure instanceof InvalidEpisodeException) {
						// Validation failed before a download task could report its outcome.
						retreivePublisher.addNews(new RetreiveEvent(episode, EpisodeStateEnum.DOWNLOAD_FAILED,
								DownloadFailureDiagnostics.toUserFacingFailure(failure, episode), "download"));
					}
				}

				@Override
				public void onTaskFinished() {
					synchronized (EpisodeManager.this) {
						runningRetreiveTasks.remove(identity, retreiveTask);
						if (retreiveTask.isCanceled()) {
							publishStoppedRetrieve(retreiveTask);
						}
					}
				}
			});
			submitted = retreiveMgr.addTask(identity, retreiveTask);
			if (submitted) {
				// A later export failure must not restore the already consumed pause.
				// Cancellation will publish a fresh checkpoint under this same lock.
				if (wasPaused && !deferred) {
					forgetCheckpoint(identity);
				}
				retrieveCycleActive = true;
			}
			return new TaskAdResult(submitted ? TaskState.ADDED : TaskState.ALREADY_ADD);
		} finally {
			if (!submitted || (retreiveTask.isCanceled() && !retreiveTask.isRunning())) {
				runningRetreiveTasks.remove(identity, retreiveTask);
				if (!submitted && previous != null) {
					(wasPaused ? paused : failedWork).put(identity, previous);
				}
				if (submitted) {
					publishStoppedRetrieve(retreiveTask);
					publishRetrieveDoneIfIdle();
				}
			}
		}
	}

	private synchronized boolean recordRetrieveResult(final EpisodeIdentity identity,
			final RetrieveTask retreiveTask, final boolean failed) {
		if (runningRetreiveTasks.get(identity) != retreiveTask || retreiveTask.isCanceled()) {
			return false;
		}
		if (failed) {
			// A failure before the first byte must still be discardable.
			failedWork.put(identity, retreiveTask.getWork());
			final int attempts = downloadAttempts.getOrDefault(identity, 0) + 1;
			if (!tooManyAttempts(attempts)) {
				downloadAttempts.put(identity, attempts);
				return false;
			}
		}
		if (!failed) {
			forgetCheckpoint(identity);
		}
		downloadAttempts.remove(identity);
		return failed;
	}

	private boolean tooManyAttempts(final Integer attempts) {
		return maxAttempts != null && attempts >= maxAttempts;
	}

	private boolean canSubmitChild(EpisodeDTO episode) {
		final RetrieveTask owner = runningRetreiveTasks.get(EpisodeIdentity.fromEpisode(episode));
		return owner != null && !owner.isCanceled();
	}

	@Override
	public synchronized TaskAdResult addExportTask(final ExportTask exportTask, final String category) {
		if (!canSubmitChild(exportTask.getEpisode())) {
			exportTask.cancel();
			return new TaskAdResult(TaskState.ALREADY_ADD);
		}
		final EpisodeExportState episodeExportState = new EpisodeExportState(exportTask.getEpisode(), exportTask.getPath());
		exportDAO.addExportStep(episodeExportState);
		exportTask.setListener(new TaskListener() {

			@Override
			public void onTaskEnded() {
				exportDAO.removeExportStep(episodeExportState);
			}

			@Override
			public void onTaskFailed(Throwable failure) {

			}
		});
		if (!exportMgr.addTask(exportTask.getEpisode(), exportTask, category)) {
			return new TaskAdResult(TaskState.ALREADY_ADD);
		}
		// A paused export keeps its checkpoint. Only a discard removes it.
		return new TaskAdResult(TaskState.ADDED);
	}

	public Publisher<RetreiveEvent> getRetreivePublisher() {
		return retreivePublisher;
	}

	public Publisher<SearchEvent> getSearchPublisher() {
		return searchPublisher;
	}

	synchronized void forceEnd() {
		pendingRefreshCategories = null;
		searchCycleActive = false;
		for (RetrieveTask task : List.copyOf(runningRetreiveTasks.values())) {
			cancelTask(task.getEpisode());
		}
		exportMgr.shutdownNow();
		downloadMgr.shutdownNow();
		downloadAttempts.clear();
		retreiveMgr.shutdownNow();
		searchMgr.shutdownNow();
	}

	void reTryExport() {
		reTryExport(null);
	}

	// A discard must not slip between loading the checkpoints and queuing them.
	public synchronized void reTryExport(List<String> pluginList) {
		Collection<EpisodeExportState> exportSteps = exportDAO.loadExportStep();
		if (!exportSteps.isEmpty()) {
			getSearchPublisher().addNews(new SearchEvent(SearchStateEnum.RESUME_EXPORT));
		}
		for (final EpisodeExportState episodeExportState : exportSteps) {
			if (!exportDAO.contains(episodeExportState)) {
				continue;
			}
			final String channel = episodeExportState.getEpisode().getCategory().getPlugin();

			if (pluginList == null || pluginList.isEmpty() || pluginList.contains(channel)) {
				final DownloadedDAO dlDAO = new DownloadedDAO(episodeExportState.getEpisode().getCategory(), downloader.getIndexDir());
				final RetrieveTask retreiveTask = new RetrieveTask(episodeExportState.getEpisode(), retreivePublisher, this, exporter,
						getProviderPluginHolder().getPlugin(channel), downloader, dlDAO, false);
				retreiveTask.setEpisodeExportState(episodeExportState);
				addRetreiveTask(retreiveTask);
			}
		}
	}

	public boolean hasExportToResume() {
		return !exportDAO.loadExportStep().isEmpty();
	}

	public void clearExport() {
		exportDAO.init();
	}

	public synchronized void setDownloaded(EpisodeDTO episode) {
		if (episode == null || episode.getCategory() == null) {
			return;
		}
		// Marking complete must drop any in-flight or paused attempt so Resume
		// cannot restart a transfer that is already indexed.
		cancelAndDiscard(episode);
		final DownloadedDAO dlDAO = new DownloadedDAO(episode.getCategory(), downloader.getIndexDir());
		dlDAO.addDownloadedFiles(true, episode);
		getRetreivePublisher().addNews(new RetreiveEvent(episode, EpisodeStateEnum.INDEXED));
	}

	public void restart(EpisodeDTO episode, boolean exportOnly) {
		if (episode != null) {
			if (episode.getCategory() == null) {
				LOG.warn("Restart refused for episode without category: " + episode.getName());
				throw new TechnicalException("Cannot restart an episode without a category");
			}
			final DownloadedDAO dlDAO = new DownloadedDAO(episode.getCategory(), downloader.getIndexDir());
			final RetrieveTask retreiveTask = new RetrieveTask(episode, retreivePublisher, this, exporter, getProviderPluginHolder()
					.getPlugin(episode.getCategory().getPlugin(), (PluginProviderInterface) null), downloader, dlDAO, true);
			if (exportOnly) {
				retreiveTask.setEpisodeExportState(new EpisodeExportState(episode, 0));
			}
			addRetreiveTask(retreiveTask);
		}
	}

	public Set<EpisodeDTO> findEpisodeByCategory(CategoryDTO category) {
		if (category == null || category.getPlugin() == null) {
			return Collections.emptySet();
		}
		if (category.isTemplate()) {
			LOG.info("Skipping episode lookup for template category: " + category.getName()
					+ " (plugin=" + category.getPlugin() + ")");
			return Collections.emptySet();
		}
		if (!category.isDownloadable()) {
			LOG.info("Skipping episode lookup for non-downloadable category: " + category.getName()
					+ " (plugin=" + category.getPlugin() + ")");
			return Collections.emptySet();
		}
		Set<EpisodeDTO> episodes = getProviderPluginHolder().getPlugin(category.getPlugin()).findEpisode(category);
		if (episodes != null) {
			// Match SearchTask before resolving a target that contains #NUM#.
			int index = 0;
			for (EpisodeDTO episode : episodes) {
				if (episode != null) {
					episode.setNum(index);
					restorePaused(episode);
				}
				index++;
			}
		}
		return episodes;
	}

	@Override
	public synchronized boolean restorePaused(EpisodeDTO episode) {
		if (episode == null || episode.getCategory() == null) {
			return false;
		}
		var identity = EpisodeIdentity.fromEpisode(episode);
		if (paused.containsKey(identity)) {
			return true;
		}
		if (runningRetreiveTasks.containsKey(identity) || failedWork.containsKey(identity)) {
			return false;
		}
		DownloadWork work;
		try {
			if (!checkpoints.contains(identity)) {
				return false;
			}
			String target = MediaNamingService.resolveOutputPath(downloader.getDownloadOutput(), episode);
			work = checkpoints.load(identity, target, exporter.getExporterList());
		} catch (java.io.IOException | RuntimeException e) {
			LOG.warn("Cannot verify paused files. Automatic download suppressed.");
			work = DownloadWork.unverified();
		}
		paused.put(identity, work);
		retreivePublisher.addNews(new RetreiveEvent(episode, EpisodeStateEnum.STOPPED, work.pauseInfo()));
		return true;
	}

	private boolean matchesPausedExport(RetrieveTask task, DownloadWork work) {
		try {
			String target = MediaNamingService.resolveOutputPath(downloader.getDownloadOutput(), task.getEpisode());
			return work.matchesExport(target, task.exportPlan());
		} catch (java.io.IOException | RuntimeException e) {
			LOG.warn("Cannot verify paused export. Retry suppressed.");
			return false;
		}
	}

	private void forgetCheckpoint(EpisodeIdentity identity) {
		try {
			checkpoints.forget(identity);
		} catch (java.io.IOException e) {
			LOG.warn("Could not clear paused transfer record", e);
		}
	}

	public Set<String> findDownloadedEpisodes(CategoryDTO category) {
		final DownloadedDAO dlDAO = new DownloadedDAO(category, downloader.getIndexDir());
		return dlDAO.findDownloadedFiles();
	}

	public void cancelTask(EpisodeDTO episode) {
		stopTask(episode, false);
	}

	/**
	 * Discard an active, paused or failed attempt. Active work is discarded only
	 * after its children have exited.
	 *
	 * @return false if there is nothing left to discard
	 */
	public synchronized boolean cancelAndDiscard(EpisodeDTO episode) {
		return stopTask(episode, true) || discardPaused(episode);
	}

	private synchronized boolean stopTask(EpisodeDTO episode, boolean discard) {
		final EpisodeIdentity identity = EpisodeIdentity.fromEpisode(episode);
		final RetrieveTask task = runningRetreiveTasks.get(identity);
		if (task == null) {
			return false;
		}
		if (task.isCanceled()) {
			// A pause is still draining. Its final publication honors the discard.
			return discard && discardOnStop.add(identity);
		}

		synchronized (task) {
			final boolean running = task.isRunning();
			task.cancel();
			if (!task.isCanceled()) {
				return false;
			}
			if (discard) {
				discardOnStop.add(identity);
			}
			downloadMgr.cancelTask(identity);
			exportMgr.cancelTask(identity);
			// A synchronous TO_DOWNLOAD cancellation is finalized by submission.
			// A running retrieve drains its child before releasing the identity.
			if (running || !task.isFinished()) {
				return true;
			}
		}
		runningRetreiveTasks.remove(identity, task);
		publishStoppedRetrieve(task);
		return true;
	}

	public synchronized boolean discardPaused(EpisodeDTO episode) {
		final EpisodeIdentity identity = EpisodeIdentity.fromEpisode(episode);
		final DownloadWork work = paused.getOrDefault(identity, failedWork.get(identity));
		if (work == null || runningRetreiveTasks.containsKey(identity)) {
			return false;
		}
		discardWork(identity, work);
		retreivePublisher.addNews(new RetreiveEvent(episode, EpisodeStateEnum.DISCARDED));
		return true;
	}

	private void discardWork(EpisodeIdentity identity, DownloadWork work) {
		try {
			work.discard();
			checkpoints.forget(identity);
		} catch (java.io.IOException e) {
			throw new TechnicalException(e);
		}
		exportDAO.removeEpisode(identity);
		paused.remove(identity);
		failedWork.remove(identity);
		downloadAttempts.remove(identity);
	}

	private void publishStoppedRetrieve(final RetrieveTask task) {
		if (!task.claimStopPublication()) {
			return;
		}
		final EpisodeDTO episode = task.getEpisode();
		final EpisodeIdentity identity = EpisodeIdentity.fromEpisode(episode);
		final DownloadWork work = task.getWork();
		paused.put(identity, work);
		if (discardOnStop.remove(identity)) {
			try {
				discardWork(identity, work);
			} catch (RuntimeException failure) {
				LOG.warn("Could not discard interrupted transfer", failure);
				retreivePublisher.addNews(new RetreiveEvent(episode, EpisodeStateEnum.STOPPED, failure, work.pauseInfo()));
				return;
			}
			retreivePublisher.addNews(new RetreiveEvent(episode, EpisodeStateEnum.DISCARDED));
			return;
		}
		try {
			if (work.exportPath() == null) {
				checkpoints.save(identity, work);
			} else {
				String target = MediaNamingService.resolveOutputPath(downloader.getDownloadOutput(), episode);
				checkpoints.save(identity, work, target, task.exportPlan());
			}
		} catch (java.io.IOException e) {
			LOG.warn("Could not save pause for next launch", e);
			retreivePublisher.addNews(new RetreiveEvent(episode, EpisodeStateEnum.STOPPED, e, "pause-save-failed"));
			return;
		}
		retreivePublisher.addNews(new RetreiveEvent(episode, EpisodeStateEnum.STOPPED, work.pauseInfo()));
	}
}
