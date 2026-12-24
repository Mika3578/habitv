package com.dabi.habitv.framework.plugin.utils;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.ProcessHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.apache.log4j.Logger;

import com.dabi.habitv.api.plugin.exception.ExecutorFailedException;
import com.dabi.habitv.api.plugin.exception.ExecutorOutputSanitizer;
import com.dabi.habitv.api.plugin.exception.ExecutorStoppedException;
import com.dabi.habitv.api.plugin.exception.TechnicalException;
import com.dabi.habitv.api.plugin.holder.ProcessHolder;
import com.dabi.habitv.framework.FrameworkConf;
import com.dabi.habitv.framework.plugin.exception.HungProcessException;

public class CmdExecutor implements ProcessHolder {

	private static final Logger LOG = Logger.getLogger(CmdExecutor.class);

	protected static final int PERCENTAGE = 100;

	private String fullOutput = null;

	private final String cmdProcessor;

	private static final String CMD_TOKEN = "#CMD#";

	private final long maxHungTime;

	private volatile boolean hungThread;

	private volatile boolean ended = false;

	private volatile Process process;
	private volatile boolean stopped = false;
	private final String cmd;
	private String lastOutputLine = null;
	private String progression;

	private String progressionActivityToken;

	private long progressionLastLogSampleTime;

	private long progressionLastActivityChangeTime;

	private final Object progressLock = new Object();

	private Thread killThread;
	private Thread runner;

	public CmdExecutor(final String cmdProcessor, final String cmd, final long maxHungTime) {
		super();
		this.cmd = cmd;
		this.cmdProcessor = cmdProcessor;
		this.maxHungTime = maxHungTime;
		this.hungThread = false;
	}

	@Override
	public synchronized void stop() {
		stopped = true;
		ended = true;
		// The worker owns process-tree termination in finally. Never wait here
		// with this monitor held, even when the OS refuses termination.
		if (runner != null) {
			runner.interrupt();
		}
	}

	public String getProgression() {
		return progression;
	}

	public void start() {
		if (stopped) {
			throw new ExecutorStoppedException(cmd);
		}
		init();
		final StringBuffer fullOutput = new StringBuffer();

		try {
			synchronized (this) {
				if (stopped) {
					throw new ExecutorStoppedException(cmd);
				}
				runner = Thread.currentThread();
			}
			process = buildProcess();

			ProcessingThreads.addProcessing(process);
			if (stopped) {
				throw new ExecutorStoppedException(cmd);
			}
			// consume standard output in a thread
			final Thread outputThread = treatCmdOutput(process.getInputStream(), fullOutput);
			outputThread.start();

			// consume error output in a thread
			final Thread errorThread = treatCmdOutput(process.getErrorStream(), fullOutput);
			errorThread.start();

			if (getHungProcessTime() != -1) {
				killThread = buildKillerThread(fullOutput, process);
				killThread.start();
			}
			// wait for both thread
			errorThread.join();
			outputThread.join();
			ended = true;
			if (hungThread) {
				destroyCurrentProcess();
				throw new HungProcessException(cmd, fullOutput.toString(), lastOutputLine, maxHungTime);
			} else {
				process.waitFor();
			}
		} catch (final InterruptedException e) {
			Thread.currentThread().interrupt();
			if (stopped) {
				throw new ExecutorStoppedException(cmd);
			}
			throw new ExecutorFailedException(cmd, fullOutput.toString(), lastOutputLine, e);
		} finally {
			synchronized (this) {
				runner = null;
			}
			ended = true;
			if (killThread != null) {
				killThread.interrupt();
			}
			if (process != null) {
				if (stopped || process.isAlive()) {
					destroyCurrentProcess();
				}
				ProcessingThreads.removeProcessing(process);
			}
		}

		if (stopped) {
			throw new ExecutorStoppedException(cmd);
		}

		if (process.exitValue() != 0 || (getLastOutputLine() != null && !isSuccess(fullOutput.toString()))) {
			throw buildFailureException(cmd, fullOutput.toString(), lastOutputLine, null);
		}
		this.fullOutput = fullOutput.toString();
	}

	private void destroyCurrentProcess() {
		final Process current = process;
		if (current != null) {
			destroyProcessTree(current, true);
		}
	}

	static void destroyProcessTree(final Process process) {
		destroyProcessTree(process, false);
	}

	private static void destroyProcessTree(final Process process, boolean drain) {
		if (process == null) {
			return;
		}
		try {
			final ProcessHandle handle = process.toHandle();
			// Snapshot before the launcher exits and its children are reparented.
			final List<ProcessHandle> children = handle.descendants().toList();
			// Stop the launcher first so it cannot retry a terminated child.
			if (!handle.destroyForcibly() && handle.isAlive()) {
				LOG.warn("Could not terminate launcher " + handle.pid());
			}
			for (ProcessHandle child : children.reversed()) {
				if (!child.destroyForcibly() && child.isAlive()) {
					LOG.warn("Could not terminate child " + child.pid());
				}
			}
			// Global shutdown must signal every tree without waiting behind
			// a resistant process. The owning worker drains on cancellation.
			if (!drain) {
				return;
			}
			final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
			for (ProcessHandle child : children.reversed()) {
				// An orphaned zombie can retain its PID until the container init reaps it.
				awaitExit(child, deadline, () -> child.isAlive() && !isZombie(child));
			}
			// The JVM reaps our direct child. Wait for Process to record its exit
			// even when the OS has already released the PID.
			awaitExit(handle, deadline, process::isAlive);
		} catch (final UnsupportedOperationException e) {
			process.destroy();
		}
	}

	private static void awaitExit(ProcessHandle handle, long deadline, BooleanSupplier alive) {
		boolean interrupted = Thread.interrupted();
		boolean retried = false;
		try {
			while (alive.getAsBoolean()) {
				if (!retried && System.nanoTime() >= deadline) {
					LOG.warn("Termination deadline exceeded for process " + handle.pid()
							+ ". Keeping the episode reserved until exit.");
					handle.destroyForcibly();
					retried = true;
				}
				try {
					Thread.sleep(50);
				} catch (InterruptedException e) {
					interrupted = true;
				}
			}
		} finally {
			if (interrupted) {
				Thread.currentThread().interrupt();
			}
		}
	}

	private static boolean isZombie(ProcessHandle handle) {
		if (!"Linux".equals(System.getProperty("os.name"))) {
			return false;
		}
		try {
			String stat = Files.readString(Path.of("/proc", Long.toString(handle.pid()), "stat"));
			// The command in parentheses can contain spaces and closing brackets.
			int end = stat.lastIndexOf(')');
			return end > 0 && stat.startsWith(" Z ", end + 1);
		} catch (IOException | SecurityException ignored) {
			// Without positive evidence of exit, keep the episode reserved.
			return false;
		}
	}

	private void init() {
		fullOutput = null;
		hungThread = false;
		ended = false;
		process = null;
		lastOutputLine = null;
		progression = null;
		progressionActivityToken = null;
		progressionLastLogSampleTime = 0L;
		progressionLastActivityChangeTime = 0L;

	}

	private Thread buildKillerThread(final StringBuffer fullOutput, final Process process) {
		final Thread tread = new Thread() {
			@Override
			public void run() {
				setName("KillerThread" + cmd);

				String oldOutPut = fullOutput.toString();
				String newOutPut = fullOutput.toString();
				while (!hungThread && !ended) {
					try {
						Thread.sleep(getHungProcessTime());
					} catch (final InterruptedException e) {
						return;
					}
					if (ended || stopped || process != CmdExecutor.this.process) {
						return;
					}
					newOutPut = fullOutput.toString();
					if (oldOutPut != null && oldOutPut.equals(newOutPut)) {
						hungThread = true;
						destroyCurrentProcess();
					} else {
						oldOutPut = fullOutput.toString();
					}
				}
			}
		};
		return tread;
	}

	protected long getHungProcessTime() {
		return -1;
	}

	protected Map<String, String> getProcessEnvironment() {
		return null;
	}

	protected ExecutorFailedException buildFailureException(final String failedCmd, final String fullOutput,
			final String lastLine, final Throwable cause) {
		return new ExecutorFailedException(failedCmd, fullOutput, lastLine, cause);
	}

	protected String commandForLaunch() {
		return cmd;
	}

	protected Process buildProcess() throws ExecutorFailedException {
		try {
			final String command = commandForLaunch();
			final Map<String, String> envOverrides = getProcessEnvironment();
			final List<String> argv;
			if (cmdProcessor == null || cmdProcessor.isEmpty()) {
				argv = splitCommandLine(command);
				if (LOG.isDebugEnabled()) {
					LOG.debug("cmd : " + ExecutorOutputSanitizer.sanitizeCommand(argv.toString()));
				}
			} else {
				final String[] cmdArgs = cmdProcessor.split(" ");
				for (int i = 0; i < cmdArgs.length; i++) {
					if (cmdArgs[i].contains(CMD_TOKEN)) {
						cmdArgs[i] = cmdArgs[i].replace(CMD_TOKEN, command);
					}
				}
				argv = Arrays.asList(cmdArgs);
				if (LOG.isDebugEnabled()) {
					LOG.debug("cmd : " + ExecutorOutputSanitizer.sanitizeCommand(argv.toString()));
				}
			}
			return startProcess(argv, envOverrides);
		} catch (final IOException e) {
			throw new ExecutorFailedException(cmd, e.getMessage(), e.getMessage(), e);
		}
	}

	/**
	 * Split a command string into argv tokens without invoking a shell.
	 * Supports double- and single-quoted arguments so URLs and paths with
	 * spaces or shell metacharacters stay as single tokens.
	 */
	protected static List<String> splitCommandLine(final String command) {
		if (command == null || command.trim().isEmpty()) {
			return Collections.emptyList();
		}
		final List<String> tokens = new ArrayList<String>();
		final StringBuilder current = new StringBuilder();
		boolean inDouble = false;
		boolean inSingle = false;
		for (int i = 0; i < command.length(); i++) {
			final char c = command.charAt(i);
			if (inDouble) {
				if (c == '\\' && i + 1 < command.length()) {
					current.append(command.charAt(++i));
				} else if (c == '"') {
					inDouble = false;
				} else {
					current.append(c);
				}
			} else if (inSingle) {
				if (c == '\'') {
					inSingle = false;
				} else {
					current.append(c);
				}
			} else if (c == '"') {
				inDouble = true;
			} else if (c == '\'') {
				inSingle = true;
			} else if (Character.isWhitespace(c)) {
				if (current.length() > 0) {
					tokens.add(current.toString());
					current.setLength(0);
				}
			} else {
				current.append(c);
			}
		}
		if (current.length() > 0) {
			tokens.add(current.toString());
		}
		return tokens;
	}

	private static Process startProcess(final List<String> argv, final Map<String, String> envOverrides)
			throws IOException {
		if (argv == null || argv.isEmpty()) {
			throw new IOException("Empty command");
		}
		final ProcessBuilder processBuilder = new ProcessBuilder(argv);
		if (envOverrides != null && !envOverrides.isEmpty()) {
			processBuilder.environment().putAll(envOverrides);
		}
		return processBuilder.start();
	}

	private Thread treatCmdOutput(final InputStream inputStream, final StringBuffer fullOutput) {
		final Thread tread = new Thread() {
			@Override
			public void run() {
				setName("ThreadOut" + cmd);
				try {
					final BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream));
					String line = "";
					try {
						while ((line = reader.readLine()) != null && !hungThread) {
							fullOutput.append(line);
							fullOutput.append("\n");
							lastOutputLine = line;
							synchronized (getProgressLock()) {
								final String lastActivity = progressionActivityToken;
								String newProgression = handleProgression(line);
								if (newProgression != null) {
									progression = newProgression;
									final String newActivity = progressionActivityTokenFor(line, newProgression);
									LOG.debug(line);
									final long now = System.currentTimeMillis();
									if (progression != null
											&& (now - progressionLastLogSampleTime) > FrameworkConf.TIME_BETWEEN_LOG) {
										hungThread = isProgressionStalled(lastActivity, newActivity, now,
												progressionLastActivityChangeTime, maxHungTime);
										if (hungThread) {
											destroyCurrentProcess();
										}
										progressionLastLogSampleTime = now;
									}
									if (lastActivity == null || !newActivity.equals(lastActivity)) {
										progressionLastActivityChangeTime = now;
									}
									progressionActivityToken = newActivity;
								}
							}
						}
					} finally {
						reader.close();
					}
				} catch (final IOException ioe) {
					if (hungThread || stopped) {
						return;
					}
					throw new TechnicalException(ioe);
				}
			}
		};
		return tread;
	}

	static boolean isProgressionStalled(final String lastActivity, final String currentActivity, final long now,
			final long lastTime, final long maxHungTime) {
		LOG.debug("lastActivity" + lastActivity);
		LOG.debug("currentActivity" + currentActivity);
		LOG.debug("now" + now);
		LOG.debug("lastTime" + lastTime);
		LOG.debug("maxHungTime" + maxHungTime);
		// Negative timeout disables progression stall (same sentinel as getHungProcessTime()).
		if (maxHungTime < 0L) {
			return false;
		}
		return lastActivity != null && currentActivity != null && currentActivity.equals(lastActivity)
				&& (now - lastTime) > maxHungTime;
	}

	protected String progressionActivityTokenFor(final String line, final String progressionResult) {
		return progressionResult;
	}

	protected String getLastOutputLine() {
		return lastOutputLine;
	}

	protected boolean isSuccess(final String fullOutput) {
		return true;
	}

	protected Object getProgressLock() {
		return progressLock;
	}

	protected String handleProgression(final String line) {
		return null;
	}

	public String getFullOutput() {
		return fullOutput;
	}

}
