package com.dabi.habitv.plugin.youtube;

import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.dabi.habitv.api.plugin.api.PluginDownloaderInterface;
import com.dabi.habitv.api.plugin.dto.DownloadParamDTO;
import com.dabi.habitv.api.plugin.exception.DownloadFailedException;
import com.dabi.habitv.api.plugin.exception.ExecutorFailedException;
import com.dabi.habitv.api.plugin.holder.DownloaderPluginHolder;
import com.dabi.habitv.api.plugin.holder.ProcessHolder;
import com.dabi.habitv.framework.FrameworkConf;
import com.dabi.habitv.framework.plugin.api.update.BaseUpdatablePlugin;
import com.dabi.habitv.framework.plugin.utils.OSUtils;

public class YoutubePluginDownloader extends BaseUpdatablePlugin implements PluginDownloaderInterface {

	private static final Pattern VERSION_PATTERN = Pattern.compile("([\\-0-9A-Za-z.-]*)");

	static final String FFMPEG_MISSING_MESSAGE = "ffmpeg is required for merge or embed post-processing but was not found."
			+ " Configure a valid ffmpeg path in configuration.xml.";

	@Override
	public String getName() {
		return YoutubeConf.NAME;
	}

	@Override
	public ProcessHolder download(final DownloadParamDTO downloadParam, final DownloaderPluginHolder downloaders) throws DownloadFailedException {
		final String binParam = getBinParam(downloaders);
		String cmd = binParam + " ";
		final String cmdParam = downloadParam.getParam(FrameworkConf.PARAMETER_ARGS);
		String builtInDump = null;
		if (cmdParam == null) {
			// For video downloads, audio quality is controlled by yt-dlp format selection.
			// --audio-quality is intentionally not used here because it only applies to
			// audio extraction/conversion with -x.
			// Subtitle embedding is opt-in because default downloads should stay video/audio only and must not leave subtitle sidecar files.
			// Auto-generated subtitles are intentionally not enabled here; they should be added later as a separate advanced option.
			builtInDump = YoutubeConf.DUMP_CMD;
			if (isEmbedSubtitlesEnabled(downloadParam)) {
				builtInDump += YoutubeConf.DUMP_CMD_EMBED_SUBS;
			}
		} else if (YoutubeConf.DUMP_CMD_MP3.equals(cmdParam)) {
			builtInDump = YoutubeConf.DUMP_CMD_MP3;
		} else {
			cmd += cmdParam;
		}

		try {
			final String versionOutput = YtDlpRuntimeDiagnostics.preflightVersionOutput(downloaders.getCmdProcessor(),
					binParam, downloaders.getBinDir());
			if (builtInDump != null) {
				cmd += YoutubeConf.augmentBuiltInDumpCommand(builtInDump, versionOutput);
			}
			final String ffmpegLocation = resolveFfmpegLocation(downloaders, builtInDump != null);
			if (ffmpegLocation != null) {
				cmd += " --ffmpeg-location \"" + ffmpegLocation + "\"";
			}
			cmd = cmd.replaceFirst(FrameworkConf.DOWNLOAD_INPUT,
					Matcher.quoteReplacement(downloadParam.getDownloadInput()));
			cmd = cmd.replaceFirst(FrameworkConf.DOWNLOAD_DESTINATION,
					Matcher.quoteReplacement(downloadParam.getDownloadOutput()));
			final String downloadOutput = downloadParam.getDownloadOutput();
			final boolean validateMux = builtInDump != null && builtInDump.contains("--merge-output-format");
			if (validateMux) {
				return new YtDlpCmdExecutor(downloaders.getCmdProcessor(), cmd, binParam, downloaders.getBinDir()) {
					@Override
					public void start() {
						super.start();
						YtDlpMuxValidation.assertMuxedOutput(downloadOutput);
					}
				};
			}
			return new YtDlpCmdExecutor(downloaders.getCmdProcessor(), cmd, binParam, downloaders.getBinDir());
		} catch (final ExecutorFailedException e) {
			throw new DownloadFailedException(e);
		}
	}

	/**
	 * Prefer the configured ffmpeg downloader path, then a present default Windows
	 * bin layout. Unconfigured installs keep yt-dlp PATH lookup. Absolute
	 * configured paths that are missing fail before launch when post-processing is
	 * required.
	 */
	static String resolveFfmpegLocation(final DownloaderPluginHolder downloaders, final boolean required)
			throws DownloadFailedException {
		final String configured = readConfiguredFfmpeg(downloaders);
		String resolved = configured;
		if (resolved == null && OSUtils.isWindows() && downloaders.getBinDir() != null) {
			final File defaultWindows = new File(downloaders.getBinDir(), "ffmpeg.exe");
			if (defaultWindows.isFile()) {
				resolved = defaultWindows.getPath();
			}
		}
		if (resolved == null) {
			return null;
		}
		final File ffmpegFile = new File(resolved);
		if (ffmpegFile.isAbsolute() && !ffmpegFile.isFile()) {
			if (required) {
				throw new DownloadFailedException(FFMPEG_MISSING_MESSAGE + " Missing file: " + resolved);
			}
			return null;
		}
		return resolved;
	}

	private static String readConfiguredFfmpeg(final DownloaderPluginHolder downloaders) {
		String configured = downloaders.getBinPath(FrameworkConf.FFMPEG);
		if (configured == null) {
			return null;
		}
		configured = configured.trim();
		return configured.isEmpty() ? null : configured;
	}


	@Override
	protected String getLinuxDefaultBuildPath() {
		return YoutubeConf.DEFAULT_LINUX_BIN_PATH;
	}

	@Override
	protected String getWindowsDefaultExe() {
		return YoutubeConf.DEFAULT_WINDOWS_EXE;
	}

	@Override
	protected Pattern getVersionPattern() {
		return VERSION_PATTERN;
	}

	@Override
	protected String getVersionParam() {
		return " --version";
	}

	@Override
	protected String[] getFilesToUpdate() {
		return new String[] { "yt-dlp" };
	}

	@Override
	public DownloadableState canDownload(final String downloadInput) {
		if (!downloadInput.startsWith("mp3:") && ( downloadInput.contains("youtube.") || downloadInput.contains("youtu.be") || downloadInput.contains("dailymotion.") || downloadInput.contains("vimeo.")
		        || downloadInput.contains("dailymotion.") || downloadInput.contains("tf1.") || downloadInput.contains("wat.tv")
		        || downloadInput.contains("clubic.") || downloadInput.contains("6play.")
		        || downloadInput.contains("france.tv"))) {
			return DownloadableState.SPECIFIC;
		} else {
			return DownloadableState.IMPOSSIBLE;
		}
	}

	private boolean isEmbedSubtitlesEnabled(final DownloadParamDTO downloadParam) {
		return Boolean.parseBoolean(downloadParam
				.getParam(FrameworkConf.PARAMETER_EMBED_SUBTITLES));
	}

}
