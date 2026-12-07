package com.dabi.habitv.core.plugin.fixture;

import com.dabi.habitv.framework.plugin.utils.ConfiguredScriptCmdExecutor;

/**
 * JAR fixture subclass used to verify plugin class loaders can resolve
 * {@link ConfiguredScriptCmdExecutor} from the application classpath.
 */
public final class DummyConfiguredScriptHelper extends ConfiguredScriptCmdExecutor {

	public DummyConfiguredScriptHelper() {
		super("", new String[] { "true" }, 1000L);
	}
}