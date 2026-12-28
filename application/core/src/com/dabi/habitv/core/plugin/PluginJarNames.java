package com.dabi.habitv.core.plugin;

import java.io.File;
import java.util.regex.Pattern;

/** Keep loader priority and update checks in agreement for Maven file names. */
public final class PluginJarNames {

	private static final Pattern VERSIONED = Pattern.compile(
			"^(.+?)-[0-9]+(?:\\.[0-9]+)+(?:-SNAPSHOT|-[0-9]{8}\\.[0-9]{6}-[0-9]+)?\\.jar$");

	private PluginJarNames() {
	}

	static boolean isVersioned(File file) {
		return VERSIONED.matcher(file.getName()).matches();
	}

	public static File canonicalFile(File file) {
		var match = VERSIONED.matcher(file.getName());
		return match.matches() ? new File(file.getParentFile(), match.group(1) + ".jar") : file;
	}
}
