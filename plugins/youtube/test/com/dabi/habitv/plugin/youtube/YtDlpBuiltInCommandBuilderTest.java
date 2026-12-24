package com.dabi.habitv.plugin.youtube;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.dabi.habitv.api.plugin.dto.DownloadParamDTO;
import com.dabi.habitv.api.plugin.holder.YtDlpDownloadSettings;
import com.dabi.habitv.framework.FrameworkConf;

public class YtDlpBuiltInCommandBuilderTest {

	@Test
	public void bestProfileMatchesLegacyDefaultFormat() {
		final String cmd = YtDlpBuiltInCommandBuilder.buildBuiltInVideoCommand(emptyParam());
		assertTrue(cmd.contains("-f \"" + YtDlpBuiltInCommandBuilder.FORMAT_BEST + "\""));
		assertTrue(cmd.contains("--merge-output-format mp4"));
		assertFalse(cmd.contains("--cookies-from-browser"));
		assertFalse(cmd.contains("--embed-subs"));
		assertFalse(cmd.contains("--write-subs"));
		assertFalse(cmd.contains("--write-auto-subs"));
	}

	@Test
	public void max1080pProfileMapsToHeightCapFormat() {
		final DownloadParamDTO param = emptyParam();
		param.addParam(FrameworkConf.PARAMETER_YTDLP_QUALITY_PROFILE,
				YtDlpDownloadSettings.QUALITY_MAX_1080P);
		final String cmd = YtDlpBuiltInCommandBuilder.buildBuiltInVideoCommand(param);
		assertTrue(cmd.contains("-f \"" + YtDlpBuiltInCommandBuilder.FORMAT_MAX_1080P + "\""));
	}

	@Test
	public void p720ProfileMapsToHeightCapFormat() {
		final DownloadParamDTO param = emptyParam();
		param.addParam(FrameworkConf.PARAMETER_YTDLP_QUALITY_PROFILE, YtDlpDownloadSettings.QUALITY_720P);
		final String cmd = YtDlpBuiltInCommandBuilder.buildBuiltInVideoCommand(param);
		assertTrue(cmd.contains("-f \"" + YtDlpBuiltInCommandBuilder.FORMAT_720P + "\""));
	}

	@Test
	public void audioOnlyProfileSkipsVideoMerge() {
		final DownloadParamDTO param = emptyParam();
		param.addParam(FrameworkConf.PARAMETER_YTDLP_QUALITY_PROFILE,
				YtDlpDownloadSettings.QUALITY_AUDIO_ONLY);
		final String cmd = YtDlpBuiltInCommandBuilder.buildBuiltInVideoCommand(param);
		assertTrue(cmd.contains("-f \"" + YtDlpBuiltInCommandBuilder.FORMAT_AUDIO_ONLY + "\""));
		assertTrue(cmd.contains("--abort-on-unavailable-fragments"));
		assertFalse(cmd.contains("--merge-output-format mp4"));
	}

	@Test
	public void customProfileUsesConfiguredFormatString() {
		final DownloadParamDTO param = emptyParam();
		param.addParam(FrameworkConf.PARAMETER_YTDLP_QUALITY_PROFILE, YtDlpDownloadSettings.QUALITY_CUSTOM);
		param.addParam(FrameworkConf.PARAMETER_YTDLP_CUSTOM_FORMAT, "bestvideo+bestaudio");
		final String cmd = YtDlpBuiltInCommandBuilder.buildBuiltInVideoCommand(param);
		assertTrue(cmd.contains("-f \"bestvideo+bestaudio\""));
	}

	@Test
	public void cookiesFromBrowserOptInAppendsFlag() {
		final DownloadParamDTO param = emptyParam();
		param.addParam(FrameworkConf.PARAMETER_YTDLP_COOKIES_FROM_BROWSER, "firefox:default");
		final String cmd = YtDlpBuiltInCommandBuilder.buildBuiltInVideoCommand(param);
		assertTrue(cmd.contains("--cookies-from-browser \"firefox:default\""));
	}

	@Test
	public void embedSubtitlesAppendsEmbedFlagsWithoutAutoSubs() {
		final DownloadParamDTO param = emptyParam();
		param.addParam(FrameworkConf.PARAMETER_EMBED_SUBTITLES, "true");
		final String cmd = YtDlpBuiltInCommandBuilder.buildBuiltInVideoCommand(param);
		assertTrue(cmd.contains("--embed-subs"));
		assertTrue(cmd.contains("--sub-langs \"" + YtDlpDownloadSettings.DEFAULT_SUBTITLE_LANGUAGES + "\""));
		assertFalse(cmd.contains("--write-subs"));
		assertFalse(cmd.contains("--write-auto-subs"));
	}

	@Test
	public void writeSubtitlesAppendsWriteSubsWithoutAutoSubs() {
		final DownloadParamDTO param = emptyParam();
		param.addParam(FrameworkConf.PARAMETER_YTDLP_WRITE_SUBTITLES, "true");
		final String cmd = YtDlpBuiltInCommandBuilder.buildBuiltInVideoCommand(param);
		assertTrue(cmd.contains("--write-subs"));
		assertFalse(cmd.contains("--embed-subs"));
		assertFalse(cmd.contains("--write-auto-subs"));
	}

	@Test
	public void embedSubtitlesTakePriorityOverWriteSubtitles() {
		final DownloadParamDTO param = emptyParam();
		param.addParam(FrameworkConf.PARAMETER_EMBED_SUBTITLES, "true");
		param.addParam(FrameworkConf.PARAMETER_YTDLP_WRITE_SUBTITLES, "true");
		final String cmd = YtDlpBuiltInCommandBuilder.buildBuiltInVideoCommand(param);
		assertTrue(cmd.contains("--embed-subs"));
		assertFalse(cmd.contains("--write-subs"));
	}

	@Test
	public void customSubtitleLanguagesAreForwarded() {
		final DownloadParamDTO param = emptyParam();
		param.addParam(FrameworkConf.PARAMETER_EMBED_SUBTITLES, "true");
		param.addParam(FrameworkConf.PARAMETER_YTDLP_SUBTITLE_LANGUAGES, "en,fr");
		final String cmd = YtDlpBuiltInCommandBuilder.buildBuiltInVideoCommand(param);
		assertTrue(cmd.contains("--sub-langs \"en,fr\""));
	}

	@Test
	public void expertArgsAppendToBuiltInCommand() {
		final DownloadParamDTO param = emptyParam();
		param.addParam(FrameworkConf.PARAMETER_YTDLP_EXPERT_ARGS, "--geo-bypass");
		final String cmd = YtDlpBuiltInCommandBuilder.buildBuiltInVideoCommand(param);
		assertTrue(cmd.endsWith("--geo-bypass") || cmd.contains(" --geo-bypass"));
	}

	private static DownloadParamDTO emptyParam() {
		return new DownloadParamDTO("https://example.test/v", "/tmp/out.mp4", "mp4");
	}
}