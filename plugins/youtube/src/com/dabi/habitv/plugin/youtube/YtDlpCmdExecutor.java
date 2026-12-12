package com.dabi.habitv.plugin.youtube;

import java.util.Map;

import com.dabi.habitv.api.plugin.exception.ExecutorFailedException;
import com.dabi.habitv.api.plugin.holder.DownloadProgressSnapshot;
import com.dabi.habitv.api.plugin.holder.DownloadStage;
import com.dabi.habitv.framework.FrameworkConf;
import com.dabi.habitv.framework.plugin.utils.CmdExecutor;

/**
 * Runs yt-dlp (or a user-configured compatible binary) and parses download progress
 * from stdout/stderr into a {@link DownloadProgressSnapshot}.
 */
public class YtDlpCmdExecutor extends CmdExecutor {

	private final String executablePath;

	private final String binDir;

	private volatile DownloadProgressSnapshot progressSnapshot;

	private String lastProgressActivityToken;

	public YtDlpCmdExecutor(final String cmdProcessor, final String cmd) {
		this(cmdProcessor, cmd, null, null);
	}

	public YtDlpCmdExecutor(final String cmdProcessor, final String cmd, final String executablePath,
			final String binDir) {
		super(cmdProcessor, cmd, YoutubeConf.MAX_HUNG_TIME);
		this.executablePath = executablePath;
		this.binDir = binDir;
	}

	@Override
	public void start() {
		progressSnapshot = null;
		lastProgressActivityToken = null;
		super.start();
	}

	@Override
	protected Map<String, String> getProcessEnvironment() {
		if (binDir == null) {
			return null;
		}
		return YtDlpRuntimeDiagnostics.buildYtDlpEnvironment(binDir);
	}

	@Override
	protected ExecutorFailedException buildFailureException(final String failedCmd, final String fullOutput,
			final String lastLine, final Throwable cause) {
		final String pathForMessage = executablePath != null ? executablePath : failedCmd;
		if (YtDlpRuntimeDiagnostics.isBootstrapExtractionFailure(fullOutput)
				|| YtDlpRuntimeDiagnostics.isBootstrapExtractionFailure(lastLine)) {
			return new ExecutorFailedException(failedCmd, fullOutput,
					YtDlpRuntimeDiagnostics.buildBootstrapFailureUserMessage(pathForMessage), cause);
		}
		return super.buildFailureException(failedCmd, fullOutput, lastLine, cause);
	}

	@Override
	protected String handleProgression(final String line) {
		synchronized (getProgressLock()) {
			final DownloadProgressSnapshot previous = progressSnapshot;
			final DownloadProgressSnapshot parsed = YtDlpProgressParser.parse(line, previous);
			if (parsed == null) {
				return null;
			}
			progressSnapshot = parsed;
			final String progression = YtDlpProgressParser.toProgressionString(parsed);
			lastProgressActivityToken = YtDlpProgressParser.toActivityToken(parsed, line);
			if (progression != null) {
				return progression;
			}
			// Stage-only token so hung detection still sees activity without a UI percentage.
			return "stage:" + parsed.getStage().name();
		}
	}

	@Override
	protected String progressionActivityTokenFor(final String line, final String progressionResult) {
		if (lastProgressActivityToken != null) {
			return lastProgressActivityToken;
		}
		return progressionResult;
	}

	@Override
	public String getProgression() {
		final DownloadProgressSnapshot snapshot = progressSnapshot;
		if (snapshot != null) {
			if (snapshot.isIndeterminate() || snapshot.getStage().isPostProcessing()) {
				return null;
			}
			return YtDlpProgressParser.toProgressionString(snapshot);
		}
		return super.getProgression();
	}

	@Override
	public DownloadProgressSnapshot getProgressSnapshot() {
		synchronized (getProgressLock()) {
			final DownloadProgressSnapshot snapshot = progressSnapshot;
			if (snapshot != null) {
				return snapshot;
			}
			final String progression = super.getProgression();
			if (progression != null && progression.startsWith("stage:")) {
				return DownloadProgressSnapshot.indeterminate(DownloadStage.POST_PROCESSING, null);
			}
			return DownloadProgressSnapshot.fromProgressionString(progression);
		}
	}

	@Override
	protected boolean isSuccess(final String fullOutput) {
		return true;
	}

	@Override
	protected long getHungProcessTime() {
		return FrameworkConf.HUNG_PROCESS_TIME;
	}

	/**
	 * yt-dlp/ffmpeg post-processing often emits a single status line then stays
	 * quiet for minutes while remuxing. Treating that silence as hung aborts
	 * otherwise successful downloads.
	 */
	@Override
	protected boolean allowSilentOutput() {
		synchronized (getProgressLock()) {
			final DownloadProgressSnapshot snapshot = progressSnapshot;
			return snapshot != null && snapshot.getStage() != null && snapshot.getStage().isPostProcessing();
		}
	}

}
