package com.dabi.habitv.core.plugin;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Enumeration;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import org.apache.log4j.Logger;

import com.dabi.habitv.api.plugin.api.PluginBaseInterface;
import com.dabi.habitv.api.plugin.api.PluginClassLoaderInterface;
import com.dabi.habitv.framework.plugin.utils.AlphanumComparator;

class PluginsLoader implements AutoCloseable {

	private final List<URLClassLoader> activeLoaders = new ArrayList<>();

	private static final Logger LOG = Logger.getLogger(PluginsLoader.class);

	private static final String JAR_EXTENSION = ".jar";

	private static final String CLASS_EXTENSION = ".class";

	private static final int CLASS_EXTENSION_SIZE = CLASS_EXTENSION.length();

	private final List<File> files;

	private final List<String> loadFailures;

	PluginsLoader(final File[] files) {
		this.files = files == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(files));
		// Try canonical names first so failed installs still have a versioned fallback.
		this.files.sort(Comparator.comparing((File file) -> PluginJarNames.isVersioned(file))
				.thenComparing(File::getName, AlphanumComparator.INSTANCE.reversed()));
		this.loadFailures = new ArrayList<>();
	}

	List<PluginBaseInterface> loadAllPlugins() {

		final List<PluginBaseInterface> tmpPlugins = new ArrayList<>();
		final Set<File> loaded = new HashSet<>();
		for (final File file : files) {
			final File canonical = PluginJarNames.canonicalFile(file);
			if (loaded.contains(canonical)) {
				continue;
			}
			if (!file.exists()) {
				final String message = "Plugin path missing, skipping: " + file.getAbsolutePath();
				LOG.warn(message);
				loadFailures.add(message);
				continue;
			}
			if (loadPluginJar(file, tmpPlugins)) {
				loaded.add(canonical);
			}
		}
		logAggregatedFailures();
		return tmpPlugins;
	}

	private void instantiate(final List<Plugin> candidates, final List<PluginBaseInterface> tmpPlugins) {
		for (final Plugin plugin : candidates) {
			final String pluginClassName = plugin.getClassPluginProvider().getName();
			try {
				final PluginBaseInterface pluginProviderInterface = plugin
						.getClassPluginProvider().getDeclaredConstructor().newInstance();
				if (PluginClassLoaderInterface.class
						.isInstance(pluginProviderInterface)) {
					((PluginClassLoaderInterface) pluginProviderInterface)
							.setClassLoader(plugin.getClassLoaders());
				}
				tmpPlugins.add(pluginProviderInterface);
			} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
				recordFailure("Failed to instantiate plugin class " + pluginClassName, e);
			}
		}

	}

	private boolean loadPluginJar(File file, List<PluginBaseInterface> plugins) {
		if (!file.getName().endsWith(JAR_EXTENSION)) {
			return false;
		}
		try (JarFile jar = new JarFile(file)) {
			URLClassLoader loader = new URLClassLoader(new URL[] { file.toURI().toURL() }, getClass().getClassLoader());
			boolean active = false;
			try {
				List<Plugin> candidates = new ArrayList<>();
				Enumeration<JarEntry> entries = jar.entries();
				while (entries.hasMoreElements()) {
					String name = entries.nextElement().getName();
					if (!name.endsWith(CLASS_EXTENSION) || name.length() <= CLASS_EXTENSION_SIZE) {
						continue;
					}
					String className = name.substring(0, name.length() - CLASS_EXTENSION_SIZE).replace('/', '.');
					Class<PluginBaseInterface> type = getClass(className, loader);
					if (type != null && getInterfaces(type).stream().anyMatch(this::isPlugin)) {
						candidates.add(new Plugin(type, loader));
					}
				}
				int before = plugins.size();
				instantiate(candidates, plugins);
				active = plugins.size() > before;
				if (active) {
					activeLoaders.add(loader);
				}
				return active;
			} finally {
				if (!active) {
					loader.close();
				}
			}
		} catch (IOException e) {
			recordFailure("Failed to load plugin JAR " + file.getName(), e);
			return false;
		}
	}

	@Override
	public void close() {
		for (URLClassLoader loader : activeLoaders) {
			try {
				loader.close();
			} catch (IOException e) {
				LOG.warn("Could not close plugin class loader", e);
			}
		}
		activeLoaders.clear();
	}

	private boolean isPlugin(final Class<?> clazz) {
		for (Class<?> interfaceClass : clazz.getInterfaces()) {
			if (PluginBaseInterface.class.getName().equals(
					interfaceClass.getName())
					|| isPlugin(interfaceClass)) {
				return true;
			}
		}
		return false;
//		return PluginBaseInterface.class.isAssignableFrom(clazz);
	}

	private List<Class<?>> getInterfaces(
			final Class<PluginBaseInterface> tmpClass) {
		final List<Class<?>> interfaces = new LinkedList<>();
		addInterfaces(tmpClass, interfaces);
		return interfaces;
	}

	private void addInterfaces(final Class<?> tmpClass,
			final List<Class<?>> interfaces) {
		interfaces.addAll(Arrays.asList(tmpClass.getInterfaces()));
		if (tmpClass.getGenericSuperclass() != null) {
			addInterfaces(tmpClass.getSuperclass(), interfaces);
		}
	}

	private Class<PluginBaseInterface> getClass(final String tmp,
			final ClassLoader loader) {
		try {
			@SuppressWarnings("unchecked")
			final Class<PluginBaseInterface> forName = (Class<PluginBaseInterface>) Class
					.forName(tmp, true, loader);
			return forName;
		} catch (final ClassNotFoundException e) {
			LOG.warn("Skipping missing class " + tmp + " while loading plugins", e);
			return null;
		} catch (final LinkageError e) {
			LOG.warn("Skipping unloadable class " + tmp + " while loading plugins", e);
			return null;
		}
	}

	private void recordFailure(final String message, final Throwable cause) {
		LOG.warn(message, cause);
		loadFailures.add(message);
	}

	private void logAggregatedFailures() {
		if (loadFailures.isEmpty()) {
			return;
		}
		final StringBuilder summary = new StringBuilder();
		summary.append("Plugin loading completed with ")
				.append(loadFailures.size())
				.append(" warning(s):");
		for (final String failure : loadFailures) {
			summary.append(" [").append(failure).append(']');
		}
		LOG.warn(summary.toString());
	}

}
