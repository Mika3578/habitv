package com.dabi.habitv;

import java.awt.GraphicsEnvironment;
import java.io.DataInputStream;
import java.io.DataOutputStream;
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

	static final String KEY_PIPE_FLAG = "habitv.bootstrap.readKey";

	static final String KEY_PROPERTY = "habitv.youtube.apiKey";

	static final String JAVAFX_MODULES = "javafx.controls,javafx.fxml,javafx.graphics,javafx.base";

	static final String JAVAFX_DIR_NAME = "javafx";

	public static void main(final String[] args) throws Exception {
		if (isGuiMode(args)) {
			if (Boolean.getBoolean(BOOTSTRAP_FLAG) && Boolean.getBoolean(KEY_PIPE_FLAG)) {
				System.setProperty(KEY_PROPERTY, new DataInputStream(System.in).readUTF());
			}
			startGui(args);
		} else {
			LogUtils.updateLog4jConfiguration();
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
		final ModuleFinder finder = ModuleFinder.ofSystem();
		for (final String module : JAVAFX_MODULES.split(",")) {
			if (!finder.find(module).isPresent()) {
				return false;
			}
		}
		return true;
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
		for (final String module : JAVAFX_MODULES.split(",")) {
			if (!hasJavaFxModuleJar(files, module)) {
				return null;
			}
		}
		return javafxDir;
	}

	static boolean hasJavaFxModuleJar(final File[] files, final String module) {
		final String sdkName = module + ".jar";
		final String mavenPrefix = module.replace('.', '-') + "-";
		for (final File file : files) {
			final String name = file.getName();
			if (file.isFile() && name.endsWith(".jar")
					&& (name.equals(sdkName) || name.startsWith(mavenPrefix))) {
				return true;
			}
		}
		return false;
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
		final int exitCode = runRelaunch(command, System.getProperty(KEY_PROPERTY));
		if (exitCode != 0) {
			System.exit(exitCode);
		}
	}

	static int runRelaunch(final List<String> command, final String apiKey)
			throws IOException, InterruptedException {
		final ProcessBuilder processBuilder = new ProcessBuilder(command);
		processBuilder.inheritIO();
		if (apiKey == null || apiKey.isBlank()) {
			return processBuilder.start().waitFor();
		}
		// Avoid exposing a JVM property in the child command or descendant environments.
		final List<String> withPipe = new ArrayList<>(command);
		withPipe.add(1, "-D" + KEY_PIPE_FLAG + "=true");
		final Process child = processBuilder.command(withPipe).redirectInput(ProcessBuilder.Redirect.PIPE).start();
		try (DataOutputStream pipe = new DataOutputStream(child.getOutputStream())) {
			pipe.writeUTF(apiKey);
		}
		return child.waitFor();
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
