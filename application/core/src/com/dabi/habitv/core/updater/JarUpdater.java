package com.dabi.habitv.core.updater;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

import org.apache.log4j.Logger;

import com.dabi.habitv.api.plugin.exception.TechnicalException;
import com.dabi.habitv.api.plugin.pub.Publisher;
import com.dabi.habitv.core.event.UpdatePluginEvent;
import com.dabi.habitv.core.event.UpdatePluginStateEnum;
import com.dabi.habitv.core.plugin.PluginJarNames;
import com.dabi.habitv.framework.plugin.utils.update.FindArtifactUtils.ArtifactVersion;
import com.dabi.habitv.framework.plugin.utils.update.Updater;

public class JarUpdater extends Updater {

	private static final String JAR = "jar";

	private static final Logger LOG = Logger.getLogger(JarUpdater.class);

	private final Publisher<UpdatePluginEvent> updatePublisher;

	public JarUpdater(final String currentDir, final String groupId, final String coreVersion, final boolean autoriseSnapshot,
			final Publisher<UpdatePluginEvent> updatePublisher) {
		super(currentDir, groupId, coreVersion, autoriseSnapshot);
		this.updatePublisher = updatePublisher;
	}

	@Override
	protected String getCurrentVersion(final File currentFile) {
		try (JarFile jar = new JarFile(currentFile)) {
			return installedVersion(jar);
		} catch (final IOException e) {
			throw new TechnicalException(e);
		}
	}

	private static String installedVersion(JarFile jar) throws IOException {
		Manifest manifest = jar.getManifest();
		return manifest == null ? null : manifest.getMainAttributes().getValue(Attributes.Name.IMPLEMENTATION_VERSION);
	}

	@Override
	protected String getLocalExtension() {
		return JAR;
	}

	@Override
	protected String getServerExtension() {
		return JAR;
	}

	@Override
	protected boolean performUpdate(final File current, final ArtifactVersion artifactVersion) {
		// Even a readable canonical JAR can fail to instantiate. Protect its active fallback.
		File[] candidates = current.getParentFile().listFiles(file ->
				!file.equals(current) && PluginJarNames.canonicalFile(file).equals(current));
		if (candidates == null) {
			LOG.warn("Cannot inspect installed plugin versions. Skipping update.");
			return false;
		}
		for (File file : candidates) {
			// The loader can use a linked plugin. Never shadow it or follow its target here.
			if (Files.isSymbolicLink(file.toPath())) {
				LOG.warn("Keeping linked versioned plugin.");
				return false;
			}
			if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
				continue;
			}
			try (JarFile jar = new JarFile(file)) {
				if (!shouldUpdate(installedVersion(jar), artifactVersion.getVersion())) {
					return false;
				}
			} catch (IOException e) {
				LOG.warn("Ignoring unreadable versioned plugin during update check.");
			}
		}
		return true;
	}

	@Override
	protected void onUpdate(final File current, final ArtifactVersion artifactNewVersion) {
		LOG.info("Update of plugin " + artifactNewVersion.getArtifactId() + " version " + artifactNewVersion.getVersion());
		updatePublisher.addNews(new UpdatePluginEvent(artifactNewVersion.getArtifactId(), artifactNewVersion.getVersion(), UpdatePluginStateEnum.DOWNLOADING));
	}

	@Override
	protected void onUpdateDone(final File current, final ArtifactVersion artifactNewVersion) {
		LOG.info("Update of plugin " + artifactNewVersion.getArtifactId() + " version " + artifactNewVersion.getVersion() + " done");
		updatePublisher.addNews(new UpdatePluginEvent(artifactNewVersion.getArtifactId(), artifactNewVersion.getVersion(), UpdatePluginStateEnum.DONE));

	}

	@Override
	protected void onUpdateError(final File current, final ArtifactVersion artifactNewVersion) {
		LOG.error("Error while updating plugin " + artifactNewVersion.getArtifactId() + " version " + artifactNewVersion.getVersion());
		updatePublisher.addNews(new UpdatePluginEvent(artifactNewVersion.getArtifactId(), artifactNewVersion.getVersion(), UpdatePluginStateEnum.ERROR));
	}

	@Override
	protected void onChecking(final String fileToUpdate) {
		updatePublisher.addNews(new UpdatePluginEvent(fileToUpdate, null, UpdatePluginStateEnum.CHECKING));
	}

	@Override
	protected boolean deleteFiles() {
		// The remote list describes available updates, not ownership of local files.
		return false;
	}

}
