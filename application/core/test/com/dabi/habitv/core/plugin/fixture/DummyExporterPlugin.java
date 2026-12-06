package com.dabi.habitv.core.plugin.fixture;

import com.dabi.habitv.api.plugin.api.PluginExporterInterface;
import com.dabi.habitv.api.plugin.exception.ExportFailedException;
import com.dabi.habitv.api.plugin.holder.ProcessHolder;

/**
 * Minimal plugin used only as a JAR fixture for {@code PluginsLoader} tests.
 */
public final class DummyExporterPlugin implements PluginExporterInterface {

	public static final String NAME = "dummy-exporter-fixture";

	@Override
	public String getName() {
		return NAME;
	}

	@Override
	public ProcessHolder export(final String cmdProcessor, final String cmd)
			throws ExportFailedException {
		throw new ExportFailedException(new UnsupportedOperationException(
				"fixture plugin does not export"));
	}
}
