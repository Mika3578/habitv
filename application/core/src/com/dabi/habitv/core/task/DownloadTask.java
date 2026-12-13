package com.dabi.habitv.core.task;

import java.io.File;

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
import com.dabi.habitv.core.fs.FinishedMediaPublisher;
import com.dabi.habitv.core.metadata.MediaNamingService;
import com.dabi.habitv.framework.FrameworkConf;
import com.dabi.habitv.framework.plugin.utils.DownloadFailureDiagnostics;
import com.dabi.habitv.framework.plugin.utils.DownloadOutputResolver;
import com.dabi.habitv.framework.plugin.utils.DownloadOutputResolver.MediaFileKind;
import com.dabi.habitv.framework.plugin.utils.DownloadUtils;

public class DownloadTask extends AbstractEpisodeTask {

	private final PluginProviderInterface provider;

	private final DownloaderPluginHolder downloaders;

	private final Publisher<RetreiveEvent> publisher;

	private final DownloadedDAO downloadedDAO;

	private boolean manual;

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
		final String providerName = provider == null ? "unknown" : provider.getName();
		LOG.error(DownloadFailureDiagnostics.formatLogLine(getEpisode(), providerName, e));
		if (LOG.isDebugEnabled()) {
			LOG.debug("Download failure detail for " + getEpisode(), e);
		}
		if (e instanceof ExecutorStoppedException) {
			publisher.addNews(new RetreiveEvent(getEpisode(),
					EpisodeStateEnum.STOPPED, e, "download"));
		} else {
			publisher.addNews(new RetreiveEvent(getEpisode(), EpisodeStateEnum.DOWNLOAD_FAILED,
					DownloadFailureDiagnostics.toUserFacingFailure(e, getEpisode()), "download"));
		}
	}

	@Override
	protected void ended() {
		LOG.info("Download of " + getEpisode() + " done");
		downloadedDAO.addDownloadedFiles(manual, getEpisode());
		publisher.addNews(new RetreiveEvent(getEpisode(),
				EpisodeStateEnum.DOWNLOADED));
	}

	@Override
	protected void started() {
		LOG.info("Download started for " + getEpisode());
	}

	@Override
	protected void canceled() {
		LOG.info("Cancel of " + getEpisode() + " done");
		publisher.addNews(new RetreiveEvent(getEpisode(),
				EpisodeStateEnum.STOPPED));
	}

	@Override
	protected Object doCall() throws DownloadFailedException {
		final String outputFilename = MediaNamingService.resolveOutputPath(
				downloaders.getDownloadOutput(), getEpisode());
		final File outputFile = new File(outputFilename);
		ensureParentDirectory(outputFile);

		final MediaFileKind destinationKind = DownloadOutputResolver
				.classifyDestination(outputFile);
		if (destinationKind == MediaFileKind.COMPLETED) {
			// Existing valid media is never deleted or overwritten by default.
			// Replacing it requires explicit user removal of the destination.
			LOG.info("Existing media preserved at " + outputFile.getAbsolutePath()
					+ " for " + getEpisode());
			return null;
		}

		clearIncompleteWorkProducts(outputFilename);
		final String outputTmpFileName = outputFilename + DownloadOutputResolver.TMP_SUFFIX;
		download(outputTmpFileName);

		final File finished = DownloadOutputResolver
				.findDownloadResultForFinalPath(outputFilename);
		if (finished == null) {
			throw new TechnicalException("Download finished file missing for "
					+ outputFilename);
		}
		FinishedMediaPublisher.publish(finished, outputFile);
		return null;
	}

	/**
	 * Clear only incomplete / invalid work products for this episode. Never
	 * touches a completed destination or unrelated files.
	 */
	private static void clearIncompleteWorkProducts(final String outputFilename) {
		final File expectedTmp = new File(outputFilename + DownloadOutputResolver.TMP_SUFFIX);
		deleteIfIncompleteOrInvalid(expectedTmp);
		for (final String extension : DownloadOutputResolver.mergeContainerExtensions()) {
			deleteIfIncompleteOrInvalid(new File(expectedTmp.getPath() + extension));
		}
		final File alternate = DownloadOutputResolver
				.findAlternateIncompleteInDirectory(outputFilename);
		deleteIfIncompleteOrInvalid(alternate);
	}

	private static void deleteIfIncompleteOrInvalid(final File file) {
		if (file == null || !file.exists()) {
			return;
		}
		final MediaFileKind kind = DownloadOutputResolver.classifyWorkFile(file);
		if (kind == MediaFileKind.INCOMPLETE || kind == MediaFileKind.INVALID) {
			if (!file.delete()) {
				throw new TechnicalException("can't delete incomplete file "
						+ file.getAbsolutePath());
			}
		}
	}

	private static void ensureParentDirectory(final File outputFile) {
		if (outputFile.getParentFile() != null
				&& !outputFile.getParentFile().exists()) {
			outputFile.getParentFile().mkdirs();
		}
	}

	/**
	 * Null-safe discovery of an incomplete download product. Delegates to
	 * {@link DownloadOutputResolver}; retained for callers/tests that still
	 * reference this entry point.
	 */
	static File findFileWithoutExtension(final String outputFilename) {
		return DownloadOutputResolver.findAlternateIncompleteInDirectory(outputFilename);
	}

	private ProcessHolder download(final String outputTmpFileName)
			throws DownloadFailedException {
		final DownloadParamDTO downloadParam = buildDownloadParam(outputTmpFileName);

		final PluginDownloaderInterface downloader;
		if (PluginDownloaderInterface.class.isInstance(provider)) {
			downloader = (PluginDownloaderInterface) provider;
		} else {
			downloader = DownloadUtils
					.getDownloader(downloadParam, downloaders);
		}
		ProcessHolder downloadProcessHolder = downloader.download(
				downloadParam, downloaders);
		publisher.addNews(new RetreiveEvent(getEpisode(),
				EpisodeStateEnum.DOWNLOAD_STARTING, downloadProcessHolder));
		downloadProcessHolder.start();
		return downloadProcessHolder;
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
