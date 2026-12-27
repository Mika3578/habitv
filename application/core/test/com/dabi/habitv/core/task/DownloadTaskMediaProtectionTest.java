package com.dabi.habitv.core.task;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.dabi.habitv.api.plugin.api.PluginProviderDownloaderInterface;
import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.DownloadParamDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.exception.DownloadFailedException;
import com.dabi.habitv.api.plugin.exception.TechnicalException;
import com.dabi.habitv.api.plugin.holder.DownloaderPluginHolder;
import com.dabi.habitv.api.plugin.holder.ProcessHolder;
import com.dabi.habitv.api.plugin.pub.Publisher;
import com.dabi.habitv.core.dao.DownloadedDAO;
import com.dabi.habitv.core.event.RetreiveEvent;

public class DownloadTaskMediaProtectionTest {

	@Rule
	public TemporaryFolder temporaryFolder = new TemporaryFolder();

	@Test
	public void failedPublicationDoesNotDeleteDestination() throws Exception {
		final File destDir = temporaryFolder.newFolder("work-out");
		final AtomicBoolean indexed = new AtomicBoolean(false);
		final AtomicReference<File> writtenTmp = new AtomicReference<File>();
		final DownloadTask task = buildTask(destDir.getAbsolutePath() + File.separator
				+ "#EPISODE_NAME§20#_#CHANNEL_NAME#_#TVSHOW_NAME#_#EXTENSION#",
				new DownloadBehavior() {
					@Override
					public void writeOutput(final DownloadParamDTO downloadParam)
							throws IOException {
						final File tmp = new File(downloadParam.getDownloadOutput());
						Files.write(tmp.toPath(),
								"new-download".getBytes(StandardCharsets.UTF_8));
						writtenTmp.set(tmp);
						final File finalName = new File(destDir, "episode1234567890123_channel_category_mp4");
						Files.write(finalName.toPath(),
								"race-winner".getBytes(StandardCharsets.UTF_8));
					}
				}, indexed);

		task.addedTo("download", null);
		try {
			task.call();
			fail("expected TaskFailedException from refused overwrite");
		} catch (TaskFailedException expected) {
			Throwable cause = expected.getCause();
			boolean sawTechnical = false;
			while (cause != null) {
				if (cause instanceof TechnicalException) {
					sawTechnical = true;
					assertTrue(cause.getMessage().contains("already exists"));
					break;
				}
				cause = cause.getCause();
			}
			assertTrue(sawTechnical);
		}

		final File finalFile = new File(destDir,
				"episode1234567890123_channel_category_mp4");
		assertEquals("race-winner",
				new String(Files.readAllBytes(finalFile.toPath()), StandardCharsets.UTF_8));
		assertTrue("source retained after refused publish",
				writtenTmp.get() != null && writtenTmp.get().exists());
		assertFalse(indexed.get());
	}

	private interface DownloadBehavior {
		void writeOutput(DownloadParamDTO downloadParam) throws IOException;
	}

	private DownloadTask buildTask(final String outputPattern,
			final DownloadBehavior behavior, final AtomicBoolean indexed) {
		final CategoryDTO category = new CategoryDTO("channel", "category",
				"identifier", "mp4");
		final EpisodeDTO episode = new EpisodeDTO(category,
				"episode1234567890123456789012345678901234567890123456789",
				"videoUrl");
		final PluginProviderDownloaderInterface provider = new PluginProviderDownloaderInterface() {
			private DownloadParamDTO downloadParam;

			private final ProcessHolder processHolder = new ProcessHolder() {
				private String progression = "0";

				@Override
				public void stop() {
				}

				@Override
				public String getProgression() {
					return progression;
				}

				@Override
				public void start() {
					try {
						behavior.writeOutput(downloadParam);
						progression = "100";
					} catch (IOException e) {
						throw new TechnicalException(e);
					}
				}
			};

			@Override
			public String getName() {
				return "provider";
			}

			@Override
			public Set<EpisodeDTO> findEpisode(final CategoryDTO category) {
				return null;
			}

			@Override
			public Set<CategoryDTO> findCategory() {
				return null;
			}

			@Override
			public ProcessHolder download(final DownloadParamDTO downloadParam,
					final DownloaderPluginHolder downloaders)
					throws DownloadFailedException {
				this.downloadParam = downloadParam;
				return processHolder;
			}

			@Override
			public DownloadableState canDownload(final String downloadInput) {
				return DownloadableState.IMPOSSIBLE;
			}
		};

		final DownloaderPluginHolder downloader = new DownloaderPluginHolder(
				null, null, null, outputPattern, "indexDir", "bin", "plugins");
		final Publisher<RetreiveEvent> publisher = new Publisher<RetreiveEvent>();
		final DownloadedDAO downloadedDAO = new DownloadedDAO(category,
				temporaryFolder.getRoot().getAbsolutePath()) {
			@Override
			public void addDownloadedFiles(final boolean manual,
					final EpisodeDTO... episodes) {
				indexed.set(true);
			}
		};
		return new DownloadTask(episode, provider, downloader, publisher,
				downloadedDAO, false);
	}
}
