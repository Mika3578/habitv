package com.dabi.habitv.core.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.dabi.habitv.api.plugin.api.PluginBaseInterface;
import com.dabi.habitv.api.plugin.api.PluginExporterInterface;
import com.dabi.habitv.api.plugin.holder.ProcessHolder;
import com.dabi.habitv.core.plugin.fixture.DummyConfiguredScriptHelper;
import com.dabi.habitv.core.plugin.fixture.DummyExporterPlugin;
import com.dabi.habitv.framework.plugin.utils.ConfiguredScriptCmdExecutor;

public class PluginsLoaderTest {

	@Rule
	public TemporaryFolder temporaryFolder = new TemporaryFolder();

	public static class OlderExporter implements PluginExporterInterface {
		@Override
		public String getName() {
			return "older";
		}

		@Override
		public ProcessHolder export(final String command, final String args) {
			throw new UnsupportedOperationException();
		}
	}

	public static final class ResourceExporter extends OlderExporter
			implements com.dabi.habitv.api.plugin.api.PluginClassLoaderInterface {
		private ClassLoader loader;

		@Override
		public void setClassLoader(ClassLoader loader) {
			this.loader = loader;
		}

		String readMarker() throws IOException {
			try (InputStream stream = loader.getResourceAsStream("fixture-marker.txt")) {
				return stream == null ? null : new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
			}
		}
	}

	@Test
	public void pluginResourcesRemainReadableUntilReload() throws Exception {
		File jar = writeClassJar("resource.jar", ResourceExporter.class);
		try (var factory = new PluginFactory(jar.getParent())) {
			var first = (ResourceExporter) factory.loadPlugins(PluginExporterInterface.class).get("older");
			assertEquals("fixture", first.readMarker());
			factory.init();
			org.junit.Assert.assertNull(first.readMarker());
			var next = (ResourceExporter) factory.loadPlugins(PluginExporterInterface.class).get("older");
			assertEquals("fixture", next.readMarker());
		}
		java.nio.file.Files.move(jar.toPath(), jar.toPath().resolveSibling("released.jar"));
	}

	public static final class BrokenExporter extends OlderExporter {
		public BrokenExporter() {
			throw new IllegalStateException("constructor failed");
		}
	}

	@Test
	public void newestWorkingFallbackWinsAfterConstructorFailure() throws Exception {
		final File broken = writeClassJar("sample.jar", BrokenExporter.class);
		final File old = writeClassJar("sample-4.1.9.jar", OlderExporter.class);
		final File latest = writeFixturePluginJar("sample-4.1.10.jar");
		for (File[] files : List.of(new File[] { broken, old, latest }, new File[] { latest, old, broken },
				new File[] { old, latest }, new File[] { latest, old })) {
			final List<PluginBaseInterface> plugins = load(files);
			assertEquals(1, plugins.size());
			assertEquals(DummyExporterPlugin.NAME, plugins.get(0).getName());
		}
	}

	@Test
	public void canonicalPluginTakesPriorityInEitherDirectoryOrder() throws Exception {
		final File canonical = writeFixturePluginJar("sample.jar");
		final File old = writeClassJar("sample-4.1.0-SNAPSHOT.jar", OlderExporter.class);
		final File dated = writeClassJar("sample-4.1.0-20260530.144853-2.jar", OlderExporter.class);
		for (File[] files : List.of(new File[] { canonical, old, dated }, new File[] { dated, old, canonical })) {
			final List<PluginBaseInterface> plugins = load(files);
			assertEquals(1, plugins.size());
			assertEquals(DummyExporterPlugin.NAME, plugins.get(0).getName());
		}
		assertTrue(old.exists());
	}

	@Test
	public void unreadableCanonicalPluginKeepsVersionedFallback() throws Exception {
		final File canonical = temporaryFolder.newFile("sample.jar");
		final File old = writeFixturePluginJar("sample-4.1.jar");
		final List<PluginBaseInterface> plugins = load(new File[] { old, canonical });
		assertEquals(1, plugins.size());
		assertEquals(DummyExporterPlugin.NAME, plugins.get(0).getName());
	}

	@Test
	public void missingIntermediatePathDoesNotSkipLaterPlugins() throws Exception {
		final File missing = new File(temporaryFolder.getRoot(), "missing-plugin.jar");
		final File goodJar = writeFixturePluginJar("good-plugin.jar");

		final List<PluginBaseInterface> plugins = load(
				new File[] { missing, goodJar });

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

		final List<PluginBaseInterface> plugins = load(
				new File[] { corruptJar, goodJar });

		assertEquals(1, plugins.size());
		assertEquals(DummyExporterPlugin.NAME, plugins.get(0).getName());
	}

	@Test
	public void pluginJarCanLoadClassesExtendingConfiguredScriptExecutor() throws Exception {
		final File jar = writeConfiguredScriptHelperJar("configured-script-helper.jar");
		try (URLClassLoader loader = new URLClassLoader(new URL[] { jar.toURI().toURL() },
				PluginsLoaderTest.class.getClassLoader())) {
			final Class<?> loaded = Class.forName(DummyConfiguredScriptHelper.class.getName(), true, loader);
			assertTrue(ConfiguredScriptCmdExecutor.class.isAssignableFrom(loaded));
		}
	}

	@Test
	public void allFailuresStillReturnEmptyListWithoutThrowing() throws Exception {
		final File missing = new File(temporaryFolder.getRoot(), "gone.jar");
		final File corruptJar = temporaryFolder.newFile("broken.jar");
		try (FileOutputStream out = new FileOutputStream(corruptJar)) {
			out.write("not-a-jar".getBytes("UTF-8"));
		}

		final List<PluginBaseInterface> plugins = load(
				new File[] { missing, corruptJar });

		assertTrue(plugins.isEmpty());
	}

	private List<PluginBaseInterface> load(File[] files) {
		try (var loader = new PluginsLoader(files)) {
			return loader.loadAllPlugins();
		}
	}

	private File writeConfiguredScriptHelperJar(final String fileName) throws IOException {
		return writeClassJar(fileName, DummyConfiguredScriptHelper.class);
	}

	private File writeFixturePluginJar(final String fileName) throws IOException {
		return writeClassJar(fileName, DummyExporterPlugin.class);
	}

	private File writeClassJar(final String fileName, final Class<?> clazz) throws IOException {
		final File jarFile = temporaryFolder.newFile(fileName);
		final String entryName = clazz.getName().replace('.', '/') + ".class";
		final String resource = "/" + entryName;
		try (InputStream classBytes = PluginsLoaderTest.class.getResourceAsStream(resource);
				JarOutputStream jarOut = new JarOutputStream(new FileOutputStream(jarFile))) {
			if (classBytes == null) {
				throw new IOException("Missing fixture class resource: " + resource);
			}
			jarOut.putNextEntry(new JarEntry(entryName));
			final byte[] buffer = new byte[4096];
			int read;
			while ((read = classBytes.read(buffer)) >= 0) {
				jarOut.write(buffer, 0, read);
			}
			jarOut.closeEntry();
			jarOut.putNextEntry(new JarEntry("fixture-marker.txt"));
			jarOut.write("fixture".getBytes(java.nio.charset.StandardCharsets.UTF_8));
			jarOut.closeEntry();
		}
		return jarFile;
	}
}
