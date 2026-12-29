package com.dabi.habitv.plugin.youtube;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Date;
import java.util.Map;

import org.apache.log4j.Logger;

import com.dabi.habitv.api.plugin.exception.ExecutorFailedException;
import com.dabi.habitv.api.plugin.exception.ExecutorOutputSanitizer;
import com.dabi.habitv.framework.plugin.utils.CmdExecutor;

/**
 * Detects yt-dlp PyInstaller bootstrap failures and runs a lightweight
 * {@code --version} preflight before real download commands.
 */
public final class YtDlpRuntimeDiagnostics {

	private static final Logger LOG = Logger.getLogger(YtDlpRuntimeDiagnostics.class);

	static final String USER_MESSAGE_PREFIX = "yt-dlp failed before the download started";
	private static final int YT_DLP_PREFLIGHT_TIMEOUT_SECONDS = 10;
	private static final long YT_DLP_PREFLIGHT_TIMEOUT_MILLIS = YT_DLP_PREFLIGHT_TIMEOUT_SECONDS * 1000L;
	private static final int OUTPUT_SNIPPET_MAX_LENGTH = 300;

	private static final String[] PYINSTALLER_SIGNATURES = { "[PYI-", "Failed to extract", "Cryptodome", "_MEI" };

	private static final java.util.regex.Pattern YT_DLP_RELEASE_DATE = java.util.regex.Pattern
			.compile("(20\\d{2})[.](\\d{1,2})[.](\\d{1,2})");

	private static boolean preflightEnabled = true;

	private static Long preflightTimeoutMillisForTests;

	private YtDlpRuntimeDiagnostics() {
	}

	static void setPreflightEnabled(final boolean enabled) {
		preflightEnabled = enabled;
	}

	static void setPreflightTimeoutMillisForTests(final Long timeoutMillis) {
		preflightTimeoutMillisForTests = timeoutMillis;
	}

	static boolean isPreflightEnabled() {
		return preflightEnabled;
	}

	public static boolean isBootstrapExtractionFailure(final String output) {
		if (output == null || output.isEmpty()) {
			return false;
		}
		for (final String signature : PYINSTALLER_SIGNATURES) {
			if (output.contains(signature)) {
				return true;
			}
		}
		return false;
	}

	public static String buildBootstrapFailureUserMessage(final String executablePath) {
		final StringBuilder message = new StringBuilder(USER_MESSAGE_PREFIX);
		message.append(". The yt-dlp binary could not start (PyInstaller extraction failure).");
		message.append(" Likely causes: corrupted yt-dlp.exe, antivirus blocking temp extraction,");
		message.append(" full TEMP or system drive, or bad permissions on the temp directory.");
		message.append(" Recovery: stop Habitv, clear TEMP _MEI folders, replace yt-dlp.exe");
		if (executablePath != null && !executablePath.isEmpty()) {
			message.append(" (current path: ").append(executablePath).append(')');
		}
		message.append(", then run yt-dlp.exe --version outside Habitv before retrying downloads.");
		return message.toString();
	}

	static File computeYtDlpTempDir(final String binDir) {
		File home = new File(binDir);
		if (home.getName().equalsIgnoreCase("bin")) {
			final File parent = home.getParentFile();
			if (parent != null) {
				home = parent;
			}
		}
		return new File(home, "tmp" + File.separator + "yt-dlp");
	}

	public static File resolveYtDlpTempDir(final String binDir) {
		final File tempDir = computeYtDlpTempDir(binDir);
		if (!tempDir.exists() && !tempDir.mkdirs()) {
			LOG.warn("Could not create yt-dlp temp directory: " + tempDir.getAbsolutePath());
		}
		return tempDir;
	}

	public static Map<String, String> buildYtDlpEnvironment(final String binDir) {
		final File tempDir = resolveYtDlpTempDir(binDir);
		return tempEnvironment(tempDir.getAbsolutePath());
	}

	/** Unix reads TMPDIR first; Windows reads TEMP and TMP. */
	static Map<String, String> tempEnvironment(final String tempPath) {
		return Map.of("TMPDIR", tempPath, "TEMP", tempPath, "TMP", tempPath);
	}

	/** Only remove PyInstaller extractions inside this invocation's private directory. */
	static void cleanupRuntimeTemp(Path directory) {
		if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
			return;
		}
		try {
			try (var children = Files.newDirectoryStream(directory, "_MEI*")) {
				for (Path extraction : children) {
					if (!Files.isDirectory(extraction, LinkOption.NOFOLLOW_LINKS)) {
						continue;
					}
					try (var paths = Files.walk(extraction)) {
						for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
							deleteExtractedFile(path);
						}
					}
				}
			}
			Files.deleteIfExists(directory);
		} catch (IOException | SecurityException e) {
			LOG.warn("Could not clean yt-dlp runtime directory", e);
		}
	}

	// Windows may briefly retain a loaded .pyd after the process has exited,
	// reported as a denied access or as a plain sharing violation.
	private static void deleteExtractedFile(Path path) throws IOException {
		boolean interrupted = Thread.interrupted();
		try {
			for (int attempt = 0; ; attempt++) {
				try {
					Files.deleteIfExists(path);
					return;
				} catch (FileSystemException locked) {
					if (attempt == 5) {
						throw locked;
					}
					try {
						Thread.sleep(40L << attempt);
					} catch (InterruptedException e) {
						interrupted = true;
					}
				}
			}
		} finally {
			if (interrupted) {
				Thread.currentThread().interrupt();
			}
		}
	}

	public static void logExecutableDiagnostics(final String executablePath, final String binDir) {
		LOG.info("yt-dlp executable path: " + executablePath);
		final File executable = new File(executablePath);
		LOG.info("yt-dlp executable exists: " + executable.exists());
		if (executable.exists()) {
			LOG.info("yt-dlp executable size bytes: " + executable.length());
			LOG.info("yt-dlp executable last modified: " + new Date(executable.lastModified()));
		}
		final String tempPath = computeYtDlpTempDir(binDir).getAbsolutePath();
		LOG.info("yt-dlp process TEMP: " + tempPath);
		LOG.info("yt-dlp process TMP: " + tempPath);
	}

	private static long preflightTimeoutMillis() {
		if (preflightTimeoutMillisForTests != null) {
			return preflightTimeoutMillisForTests.longValue();
		}
		return YT_DLP_PREFLIGHT_TIMEOUT_MILLIS;
	}

	static long preflightHungProcessTimeoutMillis() {
		return preflightTimeoutMillis();
	}

	static String extractYtDlpVersionLine(final String mergedOutput) {
		if (mergedOutput == null || mergedOutput.trim().isEmpty()) {
			return "";
		}
		final String[] lines = mergedOutput.split("\\R");
		for (final String line : lines) {
			final String trimmed = line.trim();
			if (trimmed.isEmpty()) {
				continue;
			}
			if (trimmed.toLowerCase().contains("youtube-dl")) {
				continue;
			}
			if (isYtDlpReleaseVersionLine(trimmed)) {
				return trimmed;
			}
		}
		return "";
	}

	public static boolean supportsProgressTemplate(final String versionOutput) {
		final String line = extractYtDlpVersionLine(versionOutput);
		if (line.isEmpty()) {
			return false;
		}
		return parseYtDlpReleaseDate(line) >= 20231013;
	}

	static boolean isYtDlpReleaseVersionLine(final String versionLine) {
		return versionLine != null && YT_DLP_RELEASE_DATE.matcher(versionLine).lookingAt();
	}

	static int parseYtDlpReleaseDate(final String versionLine) {
		if (versionLine == null) {
			return 0;
		}
		final java.util.regex.Matcher matcher = YT_DLP_RELEASE_DATE.matcher(versionLine);
		if (!matcher.find()) {
			return 0;
		}
		try {
			final int year = Integer.parseInt(matcher.group(1));
			final int month = Integer.parseInt(matcher.group(2));
			final int day = Integer.parseInt(matcher.group(3));
			return year * 10000 + month * 100 + day;
		} catch (final NumberFormatException e) {
			return 0;
		}
	}

	static CmdExecutor createPreflightVersionExecutor(final String cmdProcessor, final String versionCmd,
			final String binDir) {
		final Map<String, String> env = buildYtDlpEnvironment(binDir);
		final long preflightTimeoutMillis = preflightTimeoutMillis();
		return new CmdExecutor(cmdProcessor, versionCmd, preflightTimeoutMillis) {
			@Override
			protected long getHungProcessTime() {
				return preflightTimeoutMillis;
			}

			@Override
			protected Map<String, String> getProcessEnvironment() {
				return env;
			}

			@Override
			protected boolean isSuccess(final String fullOutput) {
				return true;
			}
		};
	}

	public static void runPreflight(final String cmdProcessor, final String executablePath, final String binDir) {
		preflightVersionOutput(cmdProcessor, executablePath, binDir);
	}

	public static String preflightVersionOutput(final String cmdProcessor, final String executablePath,
			final String binDir) {
		if (!preflightEnabled) {
			return "";
		}
		logExecutableDiagnostics(executablePath, binDir);
		final String versionCmd = executablePath + " --version";
		LOG.info("yt-dlp preflight command: " + ExecutorOutputSanitizer.sanitizeCommand(versionCmd));
		final CmdExecutor versionExecutor = createPreflightVersionExecutor(cmdProcessor, versionCmd, binDir);
		final long startedAt = System.currentTimeMillis();
		try {
			versionExecutor.start();
		} catch (final ExecutorFailedException e) {
			logPreflightOutcome(startedAt, e.getFullOuput());
			throw asBootstrapFailureIfNeeded(versionCmd, e.getFullOuput(), executablePath, e);
		}
		final String fullOutput = versionExecutor.getFullOutput();
		logPreflightOutcome(startedAt, fullOutput);
		if (isBootstrapExtractionFailure(fullOutput)) {
			throw new ExecutorFailedException(versionCmd, fullOutput,
					buildBootstrapFailureUserMessage(executablePath), null);
		}
		final String versionLine = extractYtDlpVersionLine(fullOutput);
		LOG.info("yt-dlp version: " + versionLine);
		return versionLine;
	}

	static ExecutorFailedException asBootstrapFailureIfNeeded(final String cmd, final String fullOutput,
			final String executablePath, final ExecutorFailedException cause) {
		if (isBootstrapExtractionFailure(fullOutput)
				|| (cause != null && isBootstrapExtractionFailure(cause.getLastLine()))) {
			return new ExecutorFailedException(cmd, fullOutput, buildBootstrapFailureUserMessage(executablePath), cause);
		}
		return cause;
	}

	private static void logPreflightOutcome(final long startedAt, final String fullOutput) {
		final long elapsedMs = System.currentTimeMillis() - startedAt;
		LOG.info("yt-dlp preflight elapsed ms: " + elapsedMs);
		final String snippet = buildOutputSnippet(fullOutput);
		if (snippet != null) {
			LOG.info("yt-dlp preflight output snippet: " + snippet);
		}
	}

	private static String buildOutputSnippet(final String fullOutput) {
		if (fullOutput == null) {
			return null;
		}
		final String compact = fullOutput.replace('\r', ' ').replace('\n', ' ').trim();
		if (compact.isEmpty()) {
			return null;
		}
		if (compact.length() <= OUTPUT_SNIPPET_MAX_LENGTH) {
			return compact;
		}
		return compact.substring(0, OUTPUT_SNIPPET_MAX_LENGTH) + "...";
	}
}
