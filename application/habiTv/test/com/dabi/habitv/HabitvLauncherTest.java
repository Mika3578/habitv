package com.dabi.habitv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.lang.module.ModuleFinder;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class HabitvLauncherTest {

	@Rule
	public TemporaryFolder temporaryFolder = new TemporaryFolder();

	@Test
	public void nullArgsSelectsGuiMode() {
		assertTrue(HabitvLauncher.isGuiMode(null));
	}

	@Test
	public void emptyArgsSelectsGuiMode() {
		assertTrue(HabitvLauncher.isGuiMode(new String[0]));
	}

	@Test
	public void nonEmptyArgsSelectsCliMode() {
		assertFalse(HabitvLauncher.isGuiMode(new String[]{"--help"}));
	}

	@Test
	public void multipleArgsSelectsCliMode() {
		assertFalse(HabitvLauncher.isGuiMode(new String[]{"--daemon", "--output", "/tmp"}));
	}

	@Test
	public void findJavaFxDirectoryReturnsNullWhenMissing() {
		assertNull(HabitvLauncher.findJavaFxDirectory(temporaryFolder.getRoot()));
	}

	@Test
	public void findJavaFxDirectoryIgnoresEmptyDirectory() throws IOException {
		temporaryFolder.newFolder(HabitvLauncher.JAVAFX_DIR_NAME);
		assertNull(HabitvLauncher.findJavaFxDirectory(temporaryFolder.getRoot()));
	}

	@Test
	public void findJavaFxDirectoryDetectsOpenJfxJars() throws IOException {
		final File javafxDir = temporaryFolder.newFolder(HabitvLauncher.JAVAFX_DIR_NAME);
		createOpenJfxJars(javafxDir, "win");
		assertEquals(javafxDir, HabitvLauncher.findJavaFxDirectory(temporaryFolder.getRoot()));
	}

	@Test
	public void findJavaFxDirectoryDetectsSdkJars() throws IOException {
		final File javafxDir = temporaryFolder.newFolder(HabitvLauncher.JAVAFX_DIR_NAME);
		createSdkJavaFxJars(javafxDir);
		assertEquals(javafxDir, HabitvLauncher.findJavaFxDirectory(temporaryFolder.getRoot()));
	}

	@Test
	public void findJavaFxDirectoryRejectsPartialModuleSet() throws IOException {
		final File javafxDir = temporaryFolder.newFolder(HabitvLauncher.JAVAFX_DIR_NAME);
		assertTrue(new File(javafxDir, "javafx-base-21-win.jar").createNewFile());
		assertNull(HabitvLauncher.findJavaFxDirectory(temporaryFolder.getRoot()));
	}

	@Test
	public void missingJavaFxFailsHeadlessLaunch() throws Exception {
		final File bin = new File(System.getProperty("java.home"), "bin");
		final String java = new File(bin, File.separatorChar == '\\' ? "java.exe" : "java").getAbsolutePath();
		final String classpath = Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
				.filter(path -> !new File(path).getName().startsWith("javafx-"))
				.collect(Collectors.joining(File.pathSeparator));
		final Process process = new ProcessBuilder(java, "--limit-modules", "java.se,jdk.unsupported",
				"-Djava.awt.headless=true", "-Dhabitv.bootstrapped=true", "-cp", classpath,
				HabitvLauncher.class.getName()).redirectErrorStream(true).start();
		final String output = new String(process.getInputStream().readAllBytes());
		assertTrue(output, process.waitFor() != 0);
		assertTrue(output, output.contains("JavaFX runtime is missing."));
	}

	@Test
	public void relaunchCommandAddsModulePathWhenJavaFxDirectoryExists() {
		final File launcher = new File("javaw");
		final File javafxDir = new File("javafx");
		final File applicationJar = new File("habitv.jar");
		final List<String> command = HabitvLauncher.buildRelaunchCommand(launcher, javafxDir, applicationJar,
				new String[0]);
		assertEquals(launcher.getAbsolutePath(), command.get(0));
		assertTrue(command.contains("-D" + HabitvLauncher.BOOTSTRAP_FLAG + "=true"));
		assertTrue(command.contains("-p"));
		assertTrue(command.contains(javafxDir.getAbsolutePath()));
		assertTrue(command.contains("--add-modules"));
		assertTrue(command.contains(HabitvLauncher.JAVAFX_MODULES));
		assertTrue(command.contains("-jar"));
		assertTrue(command.contains(applicationJar.getAbsolutePath()));
	}

	@Test
	public void relaunchCommandOmitsModulePathWhenUsingBundledJavaFx() {
		final File launcher = new File("javaw");
		final File applicationJar = new File("habitv.jar");
		final List<String> command = HabitvLauncher.buildRelaunchCommand(launcher, null, applicationJar, new String[0]);
		assertFalse(command.contains("-p"));
		assertTrue(command.contains("--add-modules"));
	}

	@Test
	public void applicationDirectoryCanBeResolved() {
		assertNotNull(HabitvLauncher.getApplicationDirectory());
	}

	@Test
	public void bundledJavaFxDetectionUsesObservableSystemModules() {
		final ModuleFinder finder = ModuleFinder.ofSystem();
		boolean expected = true;
		for (final String module : HabitvLauncher.JAVAFX_MODULES.split(",")) {
			if (!finder.find(module).isPresent()) {
				expected = false;
				break;
			}
		}
		assertEquals(expected, HabitvLauncher.hasBundledJavaFxModules());
	}

	@Test
	public void relaunchRetainsProfileAndUpdateOptOut() {
		final String previous = System.getProperty("habitv.update.enabled");
		try {
			System.setProperty("habitv.update.enabled", "false");
			List<String> command = HabitvLauncher.buildRelaunchCommand(new File("java"), null,
					new File("habitv.jar"), new String[0]);
			assertTrue(command.contains("-Dhabitv.update.enabled=false"));
			assertTrue(command.contains("-Duser.home=" + System.getProperty("user.home")));
		} finally {
			if (previous == null) {
				System.clearProperty("habitv.update.enabled");
			} else {
				System.setProperty("habitv.update.enabled", previous);
			}
		}
	}

	@Test
	public void relaunchWaitsForChildAndReturnsExitCode() throws Exception {
		// javaw displays a modal error dialog on an invalid option.
		final File bin = new File(System.getProperty("java.home"), "bin");
		final String java = new File(bin, File.separatorChar == '\\' ? "java.exe" : "java").getAbsolutePath();
		assertEquals(0, HabitvLauncher.runRelaunch(Arrays.asList(java, "-version"), null));
		assertTrue(HabitvLauncher.runRelaunch(Arrays.asList(java, "-notARealFlag"), null) != 0);
		assertEquals(0, HabitvLauncher.runRelaunch(List.of(java, "-cp", System.getProperty("java.class.path"),
				KeyReader.class.getName()), "fixture-value"));
	}

	private static void createOpenJfxJars(final File javafxDir, final String classifier) throws IOException {
		for (final String module : HabitvLauncher.JAVAFX_MODULES.split(",")) {
			assertTrue(new File(javafxDir, module.replace('.', '-') + "-21-" + classifier + ".jar").createNewFile());
		}
	}

	private static void createSdkJavaFxJars(final File javafxDir) throws IOException {
		for (final String module : HabitvLauncher.JAVAFX_MODULES.split(",")) {
			assertTrue(new File(javafxDir, module + ".jar").createNewFile());
		}
	}

	public static class KeyReader {
		public static void main(String[] args) throws IOException {
			assertTrue(Boolean.getBoolean(HabitvLauncher.KEY_PIPE_FLAG));
			assertEquals("fixture-value", new java.io.DataInputStream(System.in).readUTF());
			assertFalse("fixture-value".equals(System.getenv("HABITV_YOUTUBE_API_KEY")));
			assertFalse(ProcessHandle.current().info().commandLine().orElseThrow().contains("fixture-value"));
		}
	}

}
