package com.dabi.habitv.core.task;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import com.dabi.habitv.api.plugin.api.PluginDownloaderInterface;
import com.dabi.habitv.api.plugin.api.PluginProviderInterface;
import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.DownloadParamDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.exception.DownloadFailedException;
import com.dabi.habitv.api.plugin.exception.ExecutorStoppedException;
import com.dabi.habitv.api.plugin.exception.TechnicalException;
import com.dabi.habitv.api.plugin.holder.DownloaderPluginHolder;
import com.dabi.habitv.api.plugin.holder.YtDlpDownloadSettings;
import com.dabi.habitv.api.plugin.holder.ProcessHolder;
import com.dabi.habitv.api.plugin.pub.Publisher;
import com.dabi.habitv.core.dao.DownloadedDAO;
import com.dabi.habitv.core.event.EpisodeStateEnum;
import com.dabi.habitv.core.event.RetreiveEvent;
import com.dabi.habitv.core.metadata.MediaNamingService;
import com.dabi.habitv.framework.FrameworkConf;
import com.dabi.habitv.framework.plugin.utils.DownloadFailureDiagnostics;
import com.dabi.habitv.framework.plugin.utils.DownloadOutputResolver;
import com.dabi.habitv.framework.plugin.utils.DownloadUtils;

public class DownloadTask extends AbstractEpisodeTask {

	private final PluginProviderInterface provider;

	private final DownloaderPluginHolder downloaders;

	private final Publisher<RetreiveEvent> publisher;

	private final DownloadedDAO downloadedDAO;

	private boolean manual;

	private DownloadWork work = new DownloadWork();
	private ProcessHolder holder;

	void setWork(DownloadWork work) {
		this.work = work;
	}

	private File outputFile;
	private File finished;

	public DownloadTask(final EpisodeDTO episode,
			final PluginProviderInterface provider,
			final DownloaderPluginHolder downloaders,
			final Publisher<RetreiveEvent> publisher,
			final DownloadedDAO downloadedDAO, boolean manual) {
		super(episode);
		this.provider = provider;
		this.downloaders = downloaders;
		this.publisher = publisher;
		this.downloadedDAO = downloadedDAO;
		this.manual = manual;
	}

	@Override
	protected void adding() {
		LOG.info("Waiting for download of " + getEpisode());
	}

	@Override
	protected void failed(final Throwable e) {
		captureInterruptedWork();
		final String providerName = provider == null ? "unknown" : provider.getName();
		LOG.error(DownloadFailureDiagnostics.formatLogLine(getEpisode(), providerName, e));
		if (LOG.isDebugEnabled()) {
			LOG.debug("Download failure detail for " + getEpisode(), e);
		}
		if (e instanceof ExecutorStoppedException || isCanceled()) {
			publisher.addNews(new RetreiveEvent(getEpisode(),
					EpisodeStateEnum.STOPPED, e, "download"));
		} else {
			publisher.addNews(new RetreiveEvent(getEpisode(), EpisodeStateEnum.DOWNLOAD_FAILED,
					DownloadFailureDiagnostics.toUserFacingFailure(e, getEpisode()), "download"));
		}
	}

	@Override
	protected void ended() {
		if (finished != null) {
			try {
				Files.move(finished.toPath(), outputFile.toPath());
			} catch (IOException e) {
				throw new TechnicalException(e);
			}
		}
		LOG.info("Download of " + getEpisode() + " done");
		downloadedDAO.addDownloadedFiles(manual, getEpisode());
		work.exportAt(java.util.List.of(0));
		try {
			work.publishSubtitles();
		} catch (IOException | SecurityException e) {
			LOG.warn("Subtitle retained at its work path", e);
		}
		try {
			work.cleanupAfterSuccess();
		} catch (IOException | SecurityException e) {
			LOG.warn("Could not clean up previous download attempt", e);
		}
		publisher.addNews(new RetreiveEvent(getEpisode(),
				EpisodeStateEnum.DOWNLOADED));
	}

	@Override
	protected void started() {
		LOG.info("Download started for " + getEpisode());
	}

	@Override
	protected void canceled() {
		captureInterruptedWork();
		LOG.info("Cancel of " + getEpisode() + " done");
	}

	private void captureInterruptedWork() {
		if (holder != null && work.exportPath() == null) {
			try {
				work.capture(holder);
			} catch (IOException e) {
				LOG.warn("Could not validate interrupted transfer", e);
			}
		}
	}

	@Override
	protected Object doCall() throws DownloadFailedException {
		final String outputFilename = MediaNamingService.resolveOutputPath(
				downloaders.getDownloadOutput(), getEpisode());
		outputFile = new File(outputFilename);
		// create download dir if doesn't exist (nested MEDIA_SERVER paths need mkdirs)
		if (outputFile.getParentFile() != null
				&& !outputFile.getParentFile().exists()) {
			outputFile.getParentFile().mkdirs();
		}
		if (outputFile.exists()) {
			throw new TechnicalException("Download destination already exists: " + outputFile);
		}
		if (isCanceled()) {
			return null;
		}
		final String outputTmpFileName;
		final DownloadParamDTO snapshot = buildDownloadParam(outputFilename);
		try {
			outputTmpFileName = work.prepare(outputFilename, snapshot.getParams());
		} catch (IOException e) {
			throw new TechnicalException(e);
		}
		download(outputTmpFileName, snapshot);
		if (!isCanceled()) {
			finished = DownloadOutputResolver.resolveActualDownloadOutput(outputTmpFileName);
			if (finished == null || Files.exists(java.nio.file.Path.of(outputTmpFileName + ".ytdl"))) {
				throw new TechnicalException("Download output missing");
			}
		}
		return null;
	}

	private void download(final String outputTmpFileName, final DownloadParamDTO snapshot)
			throws DownloadFailedException {
		final DownloadParamDTO downloadParam = new DownloadParamDTO(snapshot.getDownloadInput(),
				outputTmpFileName, snapshot.getExtension());
		downloadParam.getParams().putAll(snapshot.getParams());

		final PluginDownloaderInterface downloader;
		if (PluginDownloaderInterface.class.isInstance(provider)) {
			downloader = (PluginDownloaderInterface) provider;
		} else {
			downloader = DownloadUtils
					.getDownloader(downloadParam, downloaders);
		}
		final ProcessHolder candidate = downloader.download(downloadParam, downloaders);
		try {
			work.configure(candidate);
			// A rejected mode must not replace the previous resume inventory on failure.
			holder = candidate;
		} catch (IOException e) {
			throw new TechnicalException(e);
		}
		runProcess(holder, () -> publisher.addNews(new RetreiveEvent(getEpisode(),
				EpisodeStateEnum.DOWNLOAD_STARTING, holder)));
	}

	private DownloadParamDTO buildDownloadParam(final String outputTmpFileName) {
		final CategoryDTO category = getEpisode().getCategory();
		final DownloadParamDTO downloadParam = new DownloadParamDTO(
				getEpisode().getId(), outputTmpFileName,
				category.getExtension());
		downloadParam.getParams().putAll(category.getParameters());
		if (downloaders.isEmbedSubtitlesEnabled()) {
			downloadParam.addParam(FrameworkConf.PARAMETER_EMBED_SUBTITLES,
					Boolean.TRUE.toString());
		}
		applyYtDlpDownloadSettings(downloadParam, downloaders.getYtDlpDownloadSettings());
		return downloadParam;
	}

	private static void applyYtDlpDownloadSettings(final DownloadParamDTO downloadParam,
			final YtDlpDownloadSettings settings) {
		if (settings == null) {
			return;
		}
		downloadParam.addParam(FrameworkConf.PARAMETER_YTDLP_QUALITY_PROFILE,
				settings.getQualityProfile());
		if (settings.getCustomFormat() != null) {
			downloadParam.addParam(FrameworkConf.PARAMETER_YTDLP_CUSTOM_FORMAT,
					settings.getCustomFormat());
		}
		if (settings.getCookiesFromBrowser() != null) {
			downloadParam.addParam(FrameworkConf.PARAMETER_YTDLP_COOKIES_FROM_BROWSER,
					settings.getCookiesFromBrowser());
		}
		downloadParam.addParam(FrameworkConf.PARAMETER_YTDLP_SUBTITLE_LANGUAGES,
				settings.getSubtitleLanguages());
		if (settings.isWriteSubtitles()) {
			downloadParam.addParam(FrameworkConf.PARAMETER_YTDLP_WRITE_SUBTITLES,
					Boolean.TRUE.toString());
		}
		if (settings.getExpertArgs() != null) {
			downloadParam.addParam(FrameworkConf.PARAMETER_YTDLP_EXPERT_ARGS,
					settings.getExpertArgs());
		}
	}

	@Override
	public int hashCode() {
		return getEpisode().hashCode() + downloaders.hashCode();
	}

	@Override
	public boolean equals(final Object obj) {
		boolean ret;
		if (obj instanceof DownloadTask) {
			final DownloadTask downloadTask = (DownloadTask) obj;
			ret = getEpisode().equals(downloadTask.getEpisode());
			if (getCategory() != null) {
				ret = ret && getCategory().equals(downloadTask.getCategory());
			}
		} else {
			ret = false;
		}
		return ret;
	}

	@Override
	public String toString() {
		return "DL" + getEpisode() + " "
				+ (provider == null ? "no provider" : provider.getName()) + " "
				+ downloaders.getDownloadOutput();
	}

}
