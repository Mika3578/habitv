package com.dabi.habitv;

import java.awt.GraphicsEnvironment;
import java.io.File;
import java.io.IOException;
import java.lang.module.ModuleFinder;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JOptionPane;

import com.dabi.habitv.console.ConsoleLauncher;
import com.dabi.habitv.tray.HabiTvViewRunner;
import com.dabi.habitv.utils.LogUtils;

public class HabitvLauncher {

	static final String BOOTSTRAP_FLAG = "habitv.bootstrapped";

	static final String JAVAFX_MODULES = "javafx.controls,javafx.fxml,javafx.graphics,javafx.base";

	static final String JAVAFX_DIR_NAME = "javafx";

	public static void main(final String[] args) throws Exception {
		LogUtils.updateLog4jConfiguration();

		if (isGuiMode(args)) {
			startGui(args);
		} else {
			ConsoleLauncher.main(args);
		}
	}

	static boolean isGuiMode(final String[] args) {
		return args == null || args.length == 0;
	}

	static void startGui(final String[] args) throws Exception {
		if (isJavaFxAvailable()) {
			HabiTvViewRunner.main(args);
			return;
		}
		if (Boolean.getBoolean(BOOTSTRAP_FLAG)) {
			fail("JavaFX runtime is missing.");
			return;
		}
		final File javafxDir = findJavaFxDirectory(getApplicationDirectory());
		final boolean bundledModules = hasBundledJavaFxModules();
		if (javafxDir == null && !bundledModules) {
			fail("JavaFX runtime is missing.");
			return;
		}
		relaunchGui(javafxDir, args);
	}

	static boolean isJavaFxAvailable() {
		try {
			Class.forName("javafx.application.Application");
			return true;
		} catch (final ClassNotFoundException e) {
			return false;
		}
	}

	static boolean hasBundledJavaFxModules() {
		return ModuleFinder.ofSystem().find("javafx.controls").isPresent();
	}

	static File findJavaFxDirectory(final File applicationDirectory) {
		if (applicationDirectory == null) {
			return null;
		}
		final File javafxDir = new File(applicationDirectory, JAVAFX_DIR_NAME);
		if (!javafxDir.isDirectory()) {
			return null;
		}
		final File[] files = javafxDir.listFiles();
		if (files == null) {
			return null;
		}
		for (final File file : files) {
			final String name = file.getName();
			if (file.isFile() && (name.startsWith("javafx-") || name.startsWith("javafx.")) && name.endsWith(".jar")) {
				return javafxDir;
			}
		}
		return null;
	}

	static File getApplicationDirectory() {
		try {
			final File location = new File(HabitvLauncher.class.getProtectionDomain().getCodeSource().getLocation()
					.toURI());
			return location.isFile() ? location.getParentFile() : location;
		} catch (final URISyntaxException e) {
			return new File(".").getAbsoluteFile();
		}
	}

	static List<String> buildRelaunchCommand(final File launcher, final File javafxDir, final File applicationJar,
			final String[] args) {
		final List<String> command = new ArrayList<String>();
		command.add(launcher.getAbsolutePath());
		command.add("-D" + BOOTSTRAP_FLAG + "=true");
		for (String key : List.of("user.home", "habitv.update.enabled", "habitv.update.url",
				"habitv.update.autoriseSnapshot", "habitv.version")) {
			String value = System.getProperty(key);
			if (value != null) {
				command.add("-D" + key + "=" + value);
			}
		}
		if (javafxDir != null) {
			command.add("-p");
			command.add(javafxDir.getAbsolutePath());
		}
		command.add("--add-modules");
		command.add(JAVAFX_MODULES);
		command.add("-jar");
		command.add(applicationJar.getAbsolutePath());
		if (args != null) {
			for (final String arg : args) {
				command.add(arg);
			}
		}
		return command;
	}

	private static void relaunchGui(final File javafxDir, final String[] args)
			throws IOException, URISyntaxException, InterruptedException {
		final File applicationJar = new File(HabitvLauncher.class.getProtectionDomain().getCodeSource().getLocation()
				.toURI());
		if (!applicationJar.isFile()) {
			fail("JavaFX runtime is missing.");
			return;
		}
		final File launcher = findJavaLauncher();
		final List<String> command = buildRelaunchCommand(launcher, javafxDir, applicationJar, args);
		final int exitCode = runRelaunch(command, null);
		if (exitCode != 0) {
			System.exit(exitCode);
		}
	}

	static int runRelaunch(final List<String> command, final File workingDirectory)
			throws IOException, InterruptedException {
		final ProcessBuilder processBuilder = new ProcessBuilder(command);
		final String apiKey = System.getProperty("habitv.youtube.apiKey");
		if (apiKey != null && !apiKey.isBlank()) {
			processBuilder.environment().put("HABITV_YOUTUBE_API_KEY", apiKey);
		}
		if (workingDirectory != null) {
			processBuilder.directory(workingDirectory);
		}
		processBuilder.inheritIO();
		return processBuilder.start().waitFor();
	}

	static File findJavaLauncher() {
		final File bin = new File(System.getProperty("java.home"), "bin");
		final boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
		if (windows) {
			final File javaw = new File(bin, "javaw.exe");
			if (javaw.isFile()) {
				return javaw;
			}
			return new File(bin, "java.exe");
		}
		return new File(bin, "java");
	}

	private static void fail(final String message) {
		System.err.println(message);
		if (!GraphicsEnvironment.isHeadless()) {
			JOptionPane.showMessageDialog(null, message, "habiTv", JOptionPane.ERROR_MESSAGE);
		}
		throw new IllegalStateException(message);
	}

}
