package com.dabi.habitv.core.plugin;

import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.log4j.Logger;

import com.dabi.habitv.api.plugin.api.PluginBaseInterface;
import com.dabi.habitv.api.plugin.api.PluginClassLoaderInterface;
import com.dabi.habitv.framework.plugin.utils.AlphanumComparator;

class PluginsLoader {

	private static final Logger LOG = Logger.getLogger(PluginsLoader.class);

	private static final String JAR_EXTENSION = ".jar";

	private static final String CLASS_EXTENSION = ".class";

	private static final int CLASS_EXTENSION_SIZE = CLASS_EXTENSION.length();

	private final List<File> files;

	private static final Pattern VERSIONED = Pattern.compile(
			"^(.+?)-[0-9]+(?:\\.[0-9]+)+(?:-SNAPSHOT|-[0-9]{8}\\.[0-9]{6}-[0-9]+)?\\.jar$");

	private final List<String> loadFailures;

	PluginsLoader(final File[] files) {
		this.files = files == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(files));
		// Try canonical names first so failed installs still have a versioned fallback.
		this.files.sort(Comparator.comparing((File file) -> VERSIONED.matcher(file.getName()).matches())
				.thenComparing(File::getName, AlphanumComparator.INSTANCE.reversed()));
		this.loadFailures = new ArrayList<>();
	}

	List<PluginBaseInterface> loadAllPlugins() {

		final List<PluginBaseInterface> tmpPlugins = new ArrayList<>();
		final Set<File> loaded = new HashSet<>();
		for (final File file : files) {
			final Matcher versioned = VERSIONED.matcher(file.getName());
			final File canonical = versioned.matches()
					? new File(file.getParentFile(), versioned.group(1) + JAR_EXTENSION) : file;
			if (loaded.contains(canonical)) {
				continue;
			}
			if (!file.exists()) {
				final String message = "Plugin path missing, skipping: " + file.getAbsolutePath();
				LOG.warn(message);
				loadFailures.add(message);
				continue;
			}
			final List<Plugin> candidates = new ArrayList<>();
			findAllPlugins(file, candidates);
			final int before = tmpPlugins.size();
			instantiate(candidates, tmpPlugins);
			if (tmpPlugins.size() > before) {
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

	private void findAllPlugins(final File file, final List<Plugin> candidates) {
		if (!file.getName().endsWith(JAR_EXTENSION)) {
			return;
		}
		// Pour la comparaison de chaines
		String tmp = "";
		// Pour le contenu de l'archive jar
		Enumeration<JarEntry> enumeration;
		// Pour déterminer quels sont les interfaces implémentées
		Class<PluginBaseInterface> tmpClass = null;

		final URL url;
		try {
			url = getFileUrl(file);
		} catch (final MalformedURLException e) {
			recordFailure("Invalid plugin JAR URL for " + file.getAbsolutePath(), e);
			return;
		}
		// On créer un nouveau URLClassLoader pour charger le jar qui se
		// trouve ne dehors du CLASSPATH
		try (URLClassLoader loader = new URLClassLoader(new URL[] { url }, this.getClass().getClassLoader())) {
			// On charge le jar en mémoire
			try (final JarFile jar = new JarFile(file.getAbsolutePath())) {

				// On récupére le contenu du jar
				enumeration = jar.entries();

				while (enumeration.hasMoreElements()) {

					final JarEntry nextElement = enumeration.nextElement();
					tmp = nextElement.toString();

					// On vérifie que le fichier courant est un .class (et
					// pas
					// un
					// fichier d'informations du jar )
					if (tmp.length() > CLASS_EXTENSION_SIZE
							&& tmp.substring(
									tmp.length() - CLASS_EXTENSION_SIZE)
									.compareTo(CLASS_EXTENSION) == 0) {
						tmpClass = getClass(
								tmp.substring(0,
										tmp.length() - CLASS_EXTENSION_SIZE)
										.replaceAll("/", "."), loader);
						if (tmpClass == null) {
							continue;
						}
						final List<Class<?>> interfaces = getInterfaces(tmpClass);
						for (final Class<?> interfaceClass : interfaces) {
							// Une classe ne doit pas appartenir à deux
							// catégories
							// de plugins différents.
							// Si tel est le cas on ne la place que dans la
							// catégorie de la première interface correct
							// trouvée
							if (isPlugin(interfaceClass)) {
								candidates.add(new Plugin(tmpClass,
										loader));
							}
						}

					}
				}
			} catch (final IOException e) {
				recordFailure("Failed to read plugin JAR " + file.getAbsolutePath(), e);
			}
		} catch (final IOException e) {
			recordFailure("Failed to open plugin JAR " + file.getAbsolutePath(), e);
		}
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

	private static URL getFileUrl(final File file) throws MalformedURLException {
		return file.toURI().toURL();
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
