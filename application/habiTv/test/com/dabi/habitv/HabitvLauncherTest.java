package com.dabi.habitv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.util.List;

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
		assertTrue(new File(javafxDir, "javafx-base-21-win.jar").createNewFile());
		assertEquals(javafxDir, HabitvLauncher.findJavaFxDirectory(temporaryFolder.getRoot()));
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

}
