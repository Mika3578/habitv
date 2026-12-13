package com.dabi.habitv.api.plugin.holder;

import java.util.Map;

import com.dabi.habitv.api.plugin.api.PluginDownloaderInterface;

public final class DownloaderPluginHolder extends AbstractPluginHolder<PluginDownloaderInterface> {

	private final Map<String, String> downloaderName2BinPath;

	private final String downloadOutput;

	private final String indexDir;

	private final String cmdProcessor;

	private final String binDir;

	private final String pluginDir;

	private final boolean embedSubtitles;

	private final YtDlpDownloadSettings ytDlpDownloadSettings;

	private final String localWorkingDirectory;

	public DownloaderPluginHolder(final String cmdProcessor, final Map<String, PluginDownloaderInterface> downloaderName2downloader,
			final Map<String, String> downloaderName2BinPath, final String downloadOutputDir, final String indexDir, final String binDir, final String pluginDir) {
		this(cmdProcessor, downloaderName2downloader, downloaderName2BinPath,
				downloadOutputDir, indexDir, binDir, pluginDir, false,
				YtDlpDownloadSettings.defaults(), null);
	}

	public DownloaderPluginHolder(final String cmdProcessor, final Map<String, PluginDownloaderInterface> downloaderName2downloader,
			final Map<String, String> downloaderName2BinPath, final String downloadOutputDir, final String indexDir, final String binDir, final String pluginDir,
			final boolean embedSubtitles) {
		this(cmdProcessor, downloaderName2downloader, downloaderName2BinPath,
				downloadOutputDir, indexDir, binDir, pluginDir, embedSubtitles,
				YtDlpDownloadSettings.defaults(), null);
	}

	public DownloaderPluginHolder(final String cmdProcessor, final Map<String, PluginDownloaderInterface> downloaderName2downloader,
			final Map<String, String> downloaderName2BinPath, final String downloadOutputDir, final String indexDir, final String binDir, final String pluginDir,
			final boolean embedSubtitles, final YtDlpDownloadSettings ytDlpDownloadSettings) {
		this(cmdProcessor, downloaderName2downloader, downloaderName2BinPath,
				downloadOutputDir, indexDir, binDir, pluginDir, embedSubtitles,
				ytDlpDownloadSettings, null);
	}

	public DownloaderPluginHolder(final String cmdProcessor, final Map<String, PluginDownloaderInterface> downloaderName2downloader,
			final Map<String, String> downloaderName2BinPath, final String downloadOutputDir, final String indexDir, final String binDir, final String pluginDir,
			final boolean embedSubtitles, final YtDlpDownloadSettings ytDlpDownloadSettings,
			final String localWorkingDirectory) {
		super(downloaderName2downloader);
		this.cmdProcessor = cmdProcessor;
		this.downloaderName2BinPath = downloaderName2BinPath;
		this.downloadOutput = downloadOutputDir;
		this.indexDir = indexDir;
		this.binDir = binDir;
		this.pluginDir = pluginDir;
		this.embedSubtitles = embedSubtitles;
		this.ytDlpDownloadSettings = ytDlpDownloadSettings == null ? YtDlpDownloadSettings.defaults()
				: ytDlpDownloadSettings;
		this.localWorkingDirectory = normalizeOptionalPath(localWorkingDirectory);
	}

	private static String normalizeOptionalPath(final String path) {
		if (path == null) {
			return null;
		}
		final String trimmed = path.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

	public String getBinPath(final String downloaderName) {
		return downloaderName2BinPath == null ? null : downloaderName2BinPath.get(downloaderName);
	}

	public String getDownloadOutput() {
		return downloadOutput;
	}

	public String getIndexDir() {
		return indexDir;
	}

	public String getCmdProcessor() {
		return cmdProcessor;
	}

	public String getBinDir() {
		return binDir;
	}

	public String getPluginDir() {
		return pluginDir;
	}

	public boolean isEmbedSubtitlesEnabled() {
		return embedSubtitles;
	}

	public YtDlpDownloadSettings getYtDlpDownloadSettings() {
		return ytDlpDownloadSettings;
	}

	/**
	 * Optional local working directory; {@code null} when disabled.
	 */
	public String getLocalWorkingDirectory() {
		return localWorkingDirectory;
	}

}
