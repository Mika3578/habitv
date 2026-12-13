package com.dabi.habitv.core.task;

import java.io.File;
import java.io.FilenameFilter;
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
import com.dabi.habitv.core.fs.DiskSpaceCheck;
import com.dabi.habitv.core.fs.FinishedMediaPublisher;
import com.dabi.habitv.core.fs.LocalWorkingDirectory;
import com.dabi.habitv.core.metadata.MediaNamingService;
import com.dabi.habitv.framework.FrameworkConf;
import com.dabi.habitv.framework.plugin.utils.DownloadFailureDiagnostics;
import com.dabi.habitv.framework.plugin.utils.DownloadUtils;

public class DownloadTask extends AbstractEpisodeTask {

	private static final String TMP = ".tmp";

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
		final String workDir = downloaders.getLocalWorkingDirectory();
		if (LocalWorkingDirectory.isEnabled(workDir)) {
			downloadViaLocalWorkingDirectory(workDir, outputFilename);
		} else {
			downloadDirectlyToOutput(outputFilename);
		}
		return null;
	}

	/**
	 * Legacy path: download and merge write under the final output directory.
	 */
	private void downloadDirectlyToOutput(final String outputFilename)
			throws DownloadFailedException {
		final String outputTmpFileName = outputFilename + TMP;
		final File outputFile = new File(outputFilename);
		if (outputFile.getParentFile() != null
				&& !outputFile.getParentFile().exists()) {
			outputFile.getParentFile().mkdirs();
		}
		if (outputFile.exists()) {
			if (!outputFile.delete()) {
				throw new TechnicalException("can't delete file "
						+ outputFile.getAbsolutePath());
			}
		}
		download(outputTmpFileName);
		File file = new File(outputTmpFileName);
		if (!file.exists()) {
			file = findFileWithoutExtension(outputFilename);
		}
		try {
			Files.move(file.toPath(), new File(outputFilename).toPath());
		} catch (IOException e) {
			throw new TechnicalException(e);
		}
	}

	/**
	 * Optional path: download/merge in a local working directory, then publish
	 * only the finished file to the final destination.
	 */
	private void downloadViaLocalWorkingDirectory(final String workDir,
			final String outputFilename) throws DownloadFailedException {
		final File workRoot = new File(workDir);
		final String destinationAbsolute = new File(outputFilename).getAbsolutePath();
		final EpisodeDTO episode = getEpisode();
		final File workCompletedFile = LocalWorkingDirectory.resolveWorkCompletedFile(workDir,
				destinationAbsolute, episode);
		final File destination = new File(outputFilename);
		// Publication-only recovery needs no new download space.
		if (retryPublishRetainedCompleted(workCompletedFile, destination)) {
			return;
		}

		DiskSpaceCheck.requireUsableSpace(workRoot);

		final File workTempFile = LocalWorkingDirectory.resolveWorkTempFile(workDir,
				destinationAbsolute, episode);
		final File workParent = workTempFile.getParentFile();
		if (workParent != null && !workParent.exists() && !workParent.mkdirs()
				&& !workParent.exists()) {
			throw new TechnicalException("Cannot create working directory: "
					+ workParent.getAbsolutePath());
		}
		clearIncompleteWorkFile(workTempFile);

		download(workTempFile.getAbsolutePath());
		File finished = workTempFile;
		if (!finished.exists()) {
			finished = findFileWithoutExtension(workTempFile.getAbsolutePath());
		}
		if (finished == null || !finished.exists()) {
			throw new TechnicalException("Working download finished file missing under "
					+ workTempFile.getAbsolutePath());
		}
		final File completed = markWorkFileCompleted(finished, workCompletedFile);
		FinishedMediaPublisher.publish(completed, destination);
	}

	/**
	 * If a previous attempt left a completed local recovery copy (distinct
	 * {@link LocalWorkingDirectory#WORK_COMPLETED_SUFFIX} marker), retry
	 * publication instead of discarding it.
	 *
	 * @return {@code true} when publication succeeded and the download is done
	 */
	private static boolean retryPublishRetainedCompleted(final File workCompletedFile,
			final File destination) {
		if (!workCompletedFile.isFile() || workCompletedFile.length() <= 0L) {
			return false;
		}
		// Completed recovery copy: any TechnicalException must propagate so
		// incomplete .tmp cleanup never deletes it.
		FinishedMediaPublisher.publish(workCompletedFile, destination);
		return true;
	}

	/**
	 * Promote a finished download to the completed recovery name before
	 * publish so incomplete nonempty {@code .tmp} files are never treated as
	 * publishable on the next attempt.
	 */
	static File markWorkFileCompleted(final File finished, final File workCompletedFile) {
		if (finished.equals(workCompletedFile)) {
			return workCompletedFile;
		}
		if (workCompletedFile.exists() && !workCompletedFile.delete()) {
			throw new TechnicalException("Cannot replace previous completed work file: "
					+ workCompletedFile.getAbsolutePath());
		}
		try {
			Files.move(finished.toPath(), workCompletedFile.toPath());
		} catch (IOException e) {
			throw new TechnicalException("Cannot mark working download as completed: "
					+ workCompletedFile.getAbsolutePath(), e);
		}
		return workCompletedFile;
	}

	private static void clearIncompleteWorkFile(final File workTempFile) {
		if (workTempFile.exists() && !workTempFile.delete()) {
			throw new TechnicalException("Cannot clear previous working file: "
					+ workTempFile.getAbsolutePath());
		}
	}

	static File findFileWithoutExtension(String outputFilename) {
		int lastIndexOfSlash = outputFilename.lastIndexOf("/");
		String folder = outputFilename.substring(
				0,
				lastIndexOfSlash > 0 ? lastIndexOfSlash : outputFilename
						.lastIndexOf("\\"));
		File dir = new File(folder);

		String fileNameNoFolder = outputFilename.replace(folder, "");
		String fileName = fileNameNoFolder.substring(1,fileNameNoFolder.length());
		final String outputFilenameNoExtension = fileName.substring(0,
				fileName.lastIndexOf("."));

		File[] matchingFiles = dir.listFiles(new FilenameFilter() {
			public boolean accept(File dir, String fileName) {
				return fileName.contains(outputFilenameNoExtension) && (fileName.contains(TMP) || fileName.contains(".mp3"));
			}
		});
		return matchingFiles.length < 1 ? null : matchingFiles[0];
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