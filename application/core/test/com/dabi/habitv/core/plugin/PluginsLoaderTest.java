package com.dabi.habitv.core.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.dabi.habitv.api.plugin.api.PluginBaseInterface;
import com.dabi.habitv.core.plugin.fixture.DummyExporterPlugin;

public class PluginsLoaderTest {

	private static final String FIXTURE_CLASS_RESOURCE = "/"
			+ DummyExporterPlugin.class.getName().replace('.', '/') + ".class";

	@Rule
	public TemporaryFolder temporaryFolder = new TemporaryFolder();

	@Test
	public void missingIntermediatePathDoesNotSkipLaterPlugins() throws Exception {
		final File missing = new File(temporaryFolder.getRoot(), "missing-plugin.jar");
		final File goodJar = writeFixturePluginJar("good-plugin.jar");

		final List<PluginBaseInterface> plugins = new PluginsLoader(
				new File[] { missing, goodJar }).loadAllPlugins();

		assertEquals(1, plugins.size());
		assertEquals(DummyExporterPlugin.NAME, plugins.get(0).getName());
	}

	@Test
	public void corruptJarDoesNotPreventLaterPluginsFromLoading() throws Exception {
		final File corruptJar = temporaryFolder.newFile("corrupt-plugin.jar");
		try (FileOutputStream out = new FileOutputStream(corruptJar)) {
			out.write(new byte[] { 0x00, 0x01, 0x02, 0x03, 0x04 });
		}
		final File goodJar = writeFixturePluginJar("good-after-corrupt.jar");

		final List<PluginBaseInterface> plugins = new PluginsLoader(
				new File[] { corruptJar, goodJar }).loadAllPlugins();

		assertEquals(1, plugins.size());
		assertEquals(DummyExporterPlugin.NAME, plugins.get(0).getName());
	}

	@Test
	public void allFailuresStillReturnEmptyListWithoutThrowing() throws Exception {
		final File missing = new File(temporaryFolder.getRoot(), "gone.jar");
		final File corruptJar = temporaryFolder.newFile("broken.jar");
		try (FileOutputStream out = new FileOutputStream(corruptJar)) {
			out.write("not-a-jar".getBytes("UTF-8"));
		}

		final List<PluginBaseInterface> plugins = new PluginsLoader(
				new File[] { missing, corruptJar }).loadAllPlugins();

		assertTrue(plugins.isEmpty());
	}

	private File writeFixturePluginJar(final String fileName) throws IOException {
		final File jarFile = temporaryFolder.newFile(fileName);
		final String entryName = DummyExporterPlugin.class.getName().replace('.', '/')
				+ ".class";
		try (InputStream classBytes = PluginsLoaderTest.class
				.getResourceAsStream(FIXTURE_CLASS_RESOURCE);
				JarOutputStream jarOut = new JarOutputStream(new FileOutputStream(jarFile))) {
			if (classBytes == null) {
				throw new IOException("Missing fixture class resource: " + FIXTURE_CLASS_RESOURCE);
			}
			jarOut.putNextEntry(new JarEntry(entryName));
			final byte[] buffer = new byte[4096];
			int read;
			while ((read = classBytes.read(buffer)) >= 0) {
				jarOut.write(buffer, 0, read);
			}
			jarOut.closeEntry();
		}
		return jarFile;
	}
}
