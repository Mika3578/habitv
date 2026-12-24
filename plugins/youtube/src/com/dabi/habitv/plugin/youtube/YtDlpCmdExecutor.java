package com.dabi.habitv.plugin.youtube;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.apache.log4j.Logger;

import com.dabi.habitv.api.plugin.exception.ExecutorFailedException;
import com.dabi.habitv.api.plugin.holder.DownloadProgressSnapshot;
import com.dabi.habitv.api.plugin.holder.DownloadStage;
import com.dabi.habitv.api.plugin.holder.ResumableProcess;
import com.dabi.habitv.framework.FrameworkConf;
import com.dabi.habitv.framework.plugin.utils.CmdExecutor;

/**
 * Runs yt-dlp (or a user-configured compatible binary) and parses download progress
 * from stdout/stderr into a {@link DownloadProgressSnapshot}.
 */
public class YtDlpCmdExecutor extends CmdExecutor implements ResumableProcess {
	private static final String TOTAL_FRAGMENTS = "Total fragments: ";
	private static final Logger LOG = Logger.getLogger(YtDlpCmdExecutor.class);
	private final boolean keepFragments;
	private Path runtimeTemp;
	private final boolean partFiles;
	private boolean resumeWithParts;
	private final boolean resumeAllowed;
	private volatile int resumedFragments;
	private volatile long resumedBytes;
	private volatile int totalFragments;
	private volatile boolean restarted;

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
		final var args = splitCommandLine(cmd);
		keepFragments = args.contains("--keep-fragments");
		partFiles = args.lastIndexOf("--part") >= args.lastIndexOf("--no-part");
		resumeAllowed = !args.contains("--no-continue") && !args.contains("--force-overwrites")
				&& !args.contains("--no-overwrites") && !args.contains("-w");
	}

	@Override
	public boolean keepsFragments() {
		return keepFragments;
	}

	@Override
	public boolean usesPartFiles() {
		return partFiles || resumeWithParts;
	}

	@Override
	public boolean enablePartFilesForResume() {
		resumeWithParts = true;
		return true;
	}

	@Override
	protected String commandForLaunch() {
		return super.commandForLaunch() + (resumeWithParts ? " --part" : "");
	}

	@Override
	public boolean allowsResume() {
		return resumeAllowed;
	}

	@Override
	public void resumeFrom(int fragments, long bytes) {
		resumedFragments = fragments;
		resumedBytes = bytes;
	}

	@Override
	public void start() {
		totalFragments = 0;
		restarted = false;
		progressSnapshot = null;
		lastProgressActivityToken = null;
		try {
			super.start();
		} finally {
			if (runtimeTemp != null) {
				YtDlpRuntimeDiagnostics.cleanupRuntimeTemp(runtimeTemp);
				runtimeTemp = null;
			}
		}
	}

	@Override
	protected Map<String, String> getProcessEnvironment() {
		if (binDir == null) {
			return null;
		}
		try {
			Path base = YtDlpRuntimeDiagnostics.resolveYtDlpTempDir(binDir).toPath();
			runtimeTemp = Files.createTempDirectory(base, "run-").toAbsolutePath();
			return Map.of("TEMP", runtimeTemp.toString(), "TMP", runtimeTemp.toString());
		} catch (IOException e) {
			LOG.warn("Could not isolate yt-dlp temporary directory", e);
			return YtDlpRuntimeDiagnostics.buildYtDlpEnvironment(binDir);
		}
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
			if (line != null && line.contains(TOTAL_FRAGMENTS)) {
				final String count = line.substring(line.indexOf(TOTAL_FRAGMENTS) + TOTAL_FRAGMENTS.length()).trim().split(" ", 2)[0];
				try {
					totalFragments = Integer.parseInt(count);
				} catch (NumberFormatException ignored) {
					totalFragments = 0;
				}
			}
			if (line != null && (line.contains("Restarting from the beginning") || line.contains("Unable to resume"))) {
				restarted = true;
			}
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
			if ((resumedBytes > 0 || restarted) && (snapshot == null
					|| snapshot.getStage() == DownloadStage.PREPARING || snapshot.getStage() == DownloadStage.DOWNLOADING)) {
				final String detail = restarted ? "restart" : "resume:" + resumedFragments;
				if (snapshot == null || snapshot.isIndeterminate()) {
					final Double ratio = totalFragments > 0 && resumedFragments <= totalFragments
							&& !restarted ? (double) resumedFragments / totalFragments : null;
					return DownloadProgressSnapshot.of(DownloadStage.DOWNLOADING, ratio, restarted ? 0L : resumedBytes,
							null, null, null, detail);
				}
				return snapshot.withDetail(detail);
			}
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

}
