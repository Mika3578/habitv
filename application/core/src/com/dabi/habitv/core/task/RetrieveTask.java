package com.dabi.habitv.core.task;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;

import com.dabi.habitv.api.plugin.api.PluginExporterInterface;
import com.dabi.habitv.api.plugin.api.PluginProviderInterface;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.dto.ExportDTO;
import com.dabi.habitv.api.plugin.exception.InvalidEpisodeException;
import com.dabi.habitv.api.plugin.exception.TechnicalException;
import com.dabi.habitv.api.plugin.holder.DownloaderPluginHolder;
import com.dabi.habitv.api.plugin.holder.ExporterPluginHolder;
import com.dabi.habitv.api.plugin.pub.Publisher;
import com.dabi.habitv.core.config.HabitTvConf;
import com.dabi.habitv.core.dao.DownloadedDAO;
import com.dabi.habitv.core.dao.EpisodeExportState;
import com.dabi.habitv.core.event.EpisodeStateEnum;
import com.dabi.habitv.core.event.RetreiveEvent;
import com.dabi.habitv.core.token.TokenReplacer;

public class RetrieveTask extends AbstractEpisodeTask {

	private final Publisher<RetreiveEvent> retreivePublisher;

	private final TaskAdder taskAdder;

	private final ExporterPluginHolder exporter;

	private final PluginProviderInterface provider;

	private final DownloaderPluginHolder downloaders;

	private final DownloadedDAO downloadDAO;

	private EpisodeExportState episodeExportState;

	private final boolean manual;

	private volatile boolean stoppedPublished;
	private DownloadWork work = new DownloadWork();

	public DownloadWork getWork() {
		return work;
	}

	public void resume(DownloadWork previous) {
		work = previous;
		if (work.exportPath() != null) {
			episodeExportState = new EpisodeExportState(getEpisode(), work.exportPath());
		}
	}

	public boolean isManual() {
		return manual;
	}

	public RetrieveTask(final EpisodeDTO episode,
			final Publisher<RetreiveEvent> publisher,
			final TaskAdder taskAdder, final ExporterPluginHolder exporter,
			final PluginProviderInterface provider,
			final DownloaderPluginHolder downloaders,
			final DownloadedDAO downloadDAO, boolean manual) {
		super(episode);
		this.retreivePublisher = publisher;
		this.taskAdder = taskAdder;
		this.exporter = exporter;
		this.provider = provider;
		this.downloadDAO = downloadDAO;
		this.downloaders = downloaders;
		this.episodeExportState = null;
		this.manual = manual;
	}

	@Override
	protected void adding() {
		LOG.info("Episode to retreive " + getEpisode());
		retreivePublisher.addNews(new RetreiveEvent(getEpisode(),
				exportOnly() ? EpisodeStateEnum.TO_EXPORT : EpisodeStateEnum.TO_DOWNLOAD));
	}

	@Override
	protected void failed(final Throwable e) {
		LOG.error("Episode failed to retreive " + getEpisode(), e);
	}

	@Override
	protected void ended() {
		if (!isCanceled()) {
			LOG.error("Episode is ready " + getEpisode());
			retreivePublisher.addNews(new RetreiveEvent(getEpisode(),
					EpisodeStateEnum.READY));
		}
	}

	@Override
	protected void started() {

	}

	@Override
	protected Object doCall() throws InterruptedException, ExecutionException {
		if (isCanceled()) {
			return null;
		}
		if (!exportOnly()) {
			check();
			download();
		}
		if (!isCanceled()) {
			export(exporter.getExporterList(), List.of(), episodeExportState == null ? List.of() : episodeExportState.getPath());
		}
		return null;
	}

	private boolean exportOnly() {
		return episodeExportState != null;
	}

	private void export(List<ExportDTO> exports, List<Integer> parent, List<Integer> resume) {
		int first = resume.isEmpty() ? 0 : resume.getFirst();
		for (int i = first; i < exports.size() && !isCanceled(); i++) {
			ExportDTO export = exports.get(i);
			var path = new ArrayList<>(parent);
			path.add(i);
			boolean descend = i == first && resume.size() > 1;
			if (!descend) {
				if (!validCondition(export, getEpisode())) {
					continue;
				}
				work.exportAt(path);
				PluginExporterInterface plugin = exporter.getPlugin(export.getName(), HabitTvConf.DEFAULT_EXPORTER);
				ExportTask task = new ExportTask(getEpisode(), export, plugin, retreivePublisher, path);
				taskAdder.addExportTask(task, export.getName());
				task.waitEndOfTreatment();
				if (task.isCanceled()) {
					return;
				}
			}
			if (!export.getExporter().isEmpty()) {
				var child = descend ? resume.subList(1, resume.size()) : List.of(0);
				var next = new ArrayList<>(path);
				next.addAll(child);
				work.exportAt(next);
				export(export.getExporter(), path, child);
				if (isCanceled()) {
					return;
				}
			}
			path.set(path.size() - 1, i + 1);
			work.exportAt(path);
		}
	}

	private boolean validCondition(final ExportDTO export,
			final EpisodeDTO episode) {
		boolean ret = true;
		if (export.getConditionReference() != null) {
			final String reference = export.getConditionReference();
			final String actualString = TokenReplacer.replaceAll(reference,
					episode);
			ret = actualString.matches(export.getConditionPattern());
		}
		return ret;
	}

	private void download() {
		if (isCanceled()) {
			return;
		}
		final DownloadTask downloadTask = new DownloadTask(getEpisode(),
				provider, downloaders, retreivePublisher, downloadDAO, manual);
		downloadTask.setWork(work);
		taskAdder.addDownloadTask(downloadTask, getEpisode().getCategory()
				.getPlugin());
		downloadTask.waitEndOfTreatment();
	}

	private void check() {
		try {
			getEpisode().check();
		} catch (final InvalidEpisodeException e) {
			throw new TechnicalException(e);
		}
	}

	@Override
	public String toString() {
		return "Retreiving" + getEpisode().toString();
	}

	public void setEpisodeExportState(
			final EpisodeExportState episodeExportState) {
		this.episodeExportState = episodeExportState;
		work.exportAt(episodeExportState.getPath());
	}

	@Override
	protected void canceled() {
		publishStopped();
	}

	public void publishStopped() {
		synchronized (this) {
			if (stoppedPublished) {
				return;
			}
			stoppedPublished = true;
		}
		retreivePublisher.addNews(new RetreiveEvent(getEpisode(),
				EpisodeStateEnum.STOPPED, work.pauseInfo()));
	}
}
