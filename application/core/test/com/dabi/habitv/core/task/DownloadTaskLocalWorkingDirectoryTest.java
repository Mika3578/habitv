package com.dabi.habitv.core.task;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Set;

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
import com.dabi.habitv.api.plugin.holder.YtDlpDownloadSettings;
import com.dabi.habitv.api.plugin.pub.Publisher;
import com.dabi.habitv.core.dao.DownloadedDAO;
import com.dabi.habitv.core.event.RetreiveEvent;
import com.dabi.habitv.core.fs.FinishedMediaPublisher;

public class DownloadTaskLocalWorkingDirectoryTest {

	@Rule
	public TemporaryFolder temporaryFolder = new TemporaryFolder();

	@Test
	public void downloadsInWorkDirThenPublishesToDestination() throws Exception {
		final File workRoot = temporaryFolder.newFolder("work");
		final File destRoot = temporaryFolder.newFolder("dest");
		final String destTemplate = new File(destRoot, "#EPISODE_NAME#.mp4").getAbsolutePath();
		final CategoryDTO category = new CategoryDTO("channel", "category", "id", "mp4");
		final EpisodeDTO episode = new EpisodeDTO(category, "epOne", "http://example/video");

		final PluginProviderDownloaderInterface provider = providerWritingPayload("payload-bytes");
		final DownloaderPluginHolder holders = new DownloaderPluginHolder(null, null, null,
				destTemplate, "indexDir", "bin", "plugins", false,
				YtDlpDownloadSettings.defaults(), workRoot.getAbsolutePath());
		final DownloadTask task = new DownloadTask(episode, provider, holders,
				new Publisher<RetreiveEvent>(), new DownloadedDAO(category, ".") {
					@Override
					public void addDownloadedFiles(final boolean manual,
							final EpisodeDTO... episodes) {
						// no-op
					}
				}, false);

		task.addedTo("download", null);
		task.call();

		final File published = new File(destRoot, "epOne.mp4");
		assertTrue(published.isFile());
		assertEquals("payload-bytes",
				new String(Files.readAllBytes(published.toPath()), StandardCharsets.UTF_8));
		assertFalse(new File(published.getAbsolutePath()
				+ FinishedMediaPublisher.PARTIAL_SUFFIX).exists());
	}

	@Test
	public void keepsLocalWhenDestinationAlreadyExists() throws Exception {
		final File workRoot = temporaryFolder.newFolder("work-keep");
		final File destRoot = temporaryFolder.newFolder("dest-keep");
		final File existing = new File(destRoot, "epTwo.mp4");
		Files.write(existing.toPath(), "existing".getBytes(StandardCharsets.UTF_8));

		final String destTemplate = new File(destRoot, "#EPISODE_NAME#.mp4").getAbsolutePath();
		final CategoryDTO category = new CategoryDTO("channel", "category", "id", "mp4");
		final EpisodeDTO episode = new EpisodeDTO(category, "epTwo", "http://example/video");

		final PluginProviderDownloaderInterface provider = providerWritingPayload("new-bytes");
		final DownloaderPluginHolder holders = new DownloaderPluginHolder(null, null, null,
				destTemplate, "indexDir", "bin", "plugins", false,
				YtDlpDownloadSettings.defaults(), workRoot.getAbsolutePath());
		final DownloadTask task = new DownloadTask(episode, provider, holders,
				new Publisher<RetreiveEvent>(), new DownloadedDAO(category, ".") {
					@Override
					public void addDownloadedFiles(final boolean manual,
							final EpisodeDTO... episodes) {
						// no-op
					}
				}, false);

		task.addedTo("download", null);
		try {
			task.call();
			fail("expected failure when destination exists");
		} catch (TaskFailedException expected) {
			Throwable cause = expected.getCause();
			while (cause != null && !(cause instanceof TechnicalException)) {
				cause = cause.getCause();
			}
			assertTrue(cause instanceof TechnicalException);
			assertTrue(cause.getMessage().contains("already exists"));
		}
		assertEquals("existing",
				new String(Files.readAllBytes(existing.toPath()), StandardCharsets.UTF_8));
	}

	@Test
	public void retriesPublicationOfRetainedCompletedWorkFile() throws Exception {
		final File workRoot = temporaryFolder.newFolder("work-retry");
		final File destRoot = temporaryFolder.newFolder("dest-retry");
		final String destTemplate = new File(destRoot, "#EPISODE_NAME#.mp4").getAbsolutePath();
		final File destination = new File(destRoot, "epRetry.mp4");
		final CategoryDTO category = new CategoryDTO("channel", "category", "id", "mp4");
		final EpisodeDTO episode = new EpisodeDTO(category, "epRetry", "http://example/video");

		final File workCompleted = com.dabi.habitv.core.fs.LocalWorkingDirectory
				.resolveWorkCompletedFile(workRoot.getAbsolutePath(),
						destination.getAbsolutePath(), episode);
		assertTrue(workCompleted.getParentFile().mkdirs()
				|| workCompleted.getParentFile().isDirectory());
		Files.write(workCompleted.toPath(), "retained-bytes".getBytes(StandardCharsets.UTF_8));

		final int[] downloadCalls = new int[] { 0 };
		final PluginProviderDownloaderInterface provider = new PluginProviderDownloaderInterface() {
			@Override
			public String getName() {
				return "provider";
			}

			@Override
			public Set<EpisodeDTO> findEpisode(final CategoryDTO categoryDto) {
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
				downloadCalls[0]++;
				return providerWritingPayload("should-not-run").download(downloadParam,
						downloaders);
			}

			@Override
			public DownloadableState canDownload(final String downloadInput) {
				return DownloadableState.IMPOSSIBLE;
			}
		};
		final DownloaderPluginHolder holders = new DownloaderPluginHolder(null, null, null,
				destTemplate, "indexDir", "bin", "plugins", false,
				YtDlpDownloadSettings.defaults(), workRoot.getAbsolutePath());
		final DownloadTask task = new DownloadTask(episode, provider, holders,
				new Publisher<RetreiveEvent>(), new DownloadedDAO(category, ".") {
					@Override
					public void addDownloadedFiles(final boolean manual,
							final EpisodeDTO... episodes) {
						// no-op
					}
				}, false);

		task.addedTo("download", null);
		task.call();

		assertEquals(0, downloadCalls[0]);
		assertTrue(destination.isFile());
		assertEquals("retained-bytes",
				new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
		assertFalse(workCompleted.exists());
	}

	@Test
	public void keepsRetainedCompletedFileWhenRetryPublishFails() throws Exception {
		final File workRoot = temporaryFolder.newFolder("work-keep-retry");
		// Parent path blocked by an ordinary file so mkdirs fails on every OS
		// (avoids setWritable(false) on directories, which is unreliable on Windows).
		final File blockedParent = temporaryFolder.newFile("blocked-parent");
		final File destination = new File(blockedParent, "subdir/epKeep.mp4");
		final String destTemplate = destination.getAbsolutePath().replace("epKeep",
				"#EPISODE_NAME#");

		final CategoryDTO category = new CategoryDTO("channel", "category", "id", "mp4");
		final EpisodeDTO episode = new EpisodeDTO(category, "epKeep", "http://example/video");

		final File workCompleted = com.dabi.habitv.core.fs.LocalWorkingDirectory
				.resolveWorkCompletedFile(workRoot.getAbsolutePath(),
						destination.getAbsolutePath(), episode);
		assertTrue(workCompleted.getParentFile().mkdirs()
				|| workCompleted.getParentFile().isDirectory());
		Files.write(workCompleted.toPath(), "retained-keep".getBytes(StandardCharsets.UTF_8));

		final int[] downloadCalls = new int[] { 0 };
		final PluginProviderDownloaderInterface provider = new PluginProviderDownloaderInterface() {
			@Override
			public String getName() {
				return "provider";
			}

			@Override
			public Set<EpisodeDTO> findEpisode(final CategoryDTO categoryDto) {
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
				downloadCalls[0]++;
				return providerWritingPayload("should-not-run").download(downloadParam,
						downloaders);
			}

			@Override
			public DownloadableState canDownload(final String downloadInput) {
				return DownloadableState.IMPOSSIBLE;
			}
		};
		final DownloaderPluginHolder holders = new DownloaderPluginHolder(null, null, null,
				destTemplate, "indexDir", "bin", "plugins", false,
				YtDlpDownloadSettings.defaults(), workRoot.getAbsolutePath());
		final DownloadTask task = new DownloadTask(episode, provider, holders,
				new Publisher<RetreiveEvent>(), new DownloadedDAO(category, ".") {
					@Override
					public void addDownloadedFiles(final boolean manual,
							final EpisodeDTO... episodes) {
						// no-op
					}
				}, false);

		task.addedTo("download", null);
		try {
			task.call();
			fail("expected failure when destination directory cannot be created");
		} catch (TaskFailedException expected) {
			Throwable cause = expected.getCause();
			while (cause != null && !(cause instanceof TechnicalException)) {
				cause = cause.getCause();
			}
			assertTrue(cause instanceof TechnicalException);
			assertTrue(cause.getMessage(),
					cause.getMessage().contains("Cannot create destination directory"));
		}
		assertEquals(0, downloadCalls[0]);
		assertTrue("retained completed file must not be cleared", workCompleted.isFile());
		assertEquals("retained-keep",
				new String(Files.readAllBytes(workCompleted.toPath()), StandardCharsets.UTF_8));
	}

	@Test
	public void clearsIncompleteNonEmptyTempInsteadOfPublishingIt() throws Exception {
		final File workRoot = temporaryFolder.newFolder("work-incomplete");
		final File destRoot = temporaryFolder.newFolder("dest-incomplete");
		final String destTemplate = new File(destRoot, "#EPISODE_NAME#.mp4").getAbsolutePath();
		final File destination = new File(destRoot, "epIncomplete.mp4");
		final CategoryDTO category = new CategoryDTO("channel", "category", "id", "mp4");
		final EpisodeDTO episode = new EpisodeDTO(category, "epIncomplete",
				"http://example/video");

		final File workTemp = com.dabi.habitv.core.fs.LocalWorkingDirectory.resolveWorkTempFile(
				workRoot.getAbsolutePath(), destination.getAbsolutePath(), episode);
		assertTrue(workTemp.getParentFile().mkdirs() || workTemp.getParentFile().isDirectory());
		Files.write(workTemp.toPath(), "incomplete-garbage".getBytes(StandardCharsets.UTF_8));

		final PluginProviderDownloaderInterface provider = providerWritingPayload("fresh-bytes");
		final DownloaderPluginHolder holders = new DownloaderPluginHolder(null, null, null,
				destTemplate, "indexDir", "bin", "plugins", false,
				YtDlpDownloadSettings.defaults(), workRoot.getAbsolutePath());
		final DownloadTask task = new DownloadTask(episode, provider, holders,
				new Publisher<RetreiveEvent>(), new DownloadedDAO(category, ".") {
					@Override
					public void addDownloadedFiles(final boolean manual,
							final EpisodeDTO... episodes) {
						// no-op
					}
				}, false);

		task.addedTo("download", null);
		task.call();

		assertTrue(destination.isFile());
		assertEquals("fresh-bytes",
				new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
		assertFalse(workTemp.exists());
		assertFalse(com.dabi.habitv.core.fs.LocalWorkingDirectory
				.resolveWorkCompletedFile(workRoot.getAbsolutePath(),
						destination.getAbsolutePath(), episode)
				.exists());
	}

	@Test
	public void doesNotPublishOtherEpisodeRetainedFileForSameDestination() throws Exception {
		final File workRoot = temporaryFolder.newFolder("work-scope");
		final File destRoot = temporaryFolder.newFolder("dest-scope");
		final String destTemplate = new File(destRoot, "news.mp4").getAbsolutePath();
		final File destination = new File(destRoot, "news.mp4");

		final CategoryDTO catA = new CategoryDTO("plugin", "catA", "idA", "mp4");
		final CategoryDTO catB = new CategoryDTO("plugin", "catB", "idB", "mp4");
		final EpisodeDTO episodeA = new EpisodeDTO(catA, "news", "http://example/a");
		final EpisodeDTO episodeB = new EpisodeDTO(catB, "news", "http://example/b");

		final File retainedA = com.dabi.habitv.core.fs.LocalWorkingDirectory
				.resolveWorkCompletedFile(workRoot.getAbsolutePath(),
						destination.getAbsolutePath(), episodeA);
		assertTrue(retainedA.getParentFile().mkdirs() || retainedA.getParentFile().isDirectory());
		Files.write(retainedA.toPath(), "bytes-from-A".getBytes(StandardCharsets.UTF_8));

		final int[] downloadCalls = new int[] { 0 };
		final PluginProviderDownloaderInterface provider = new PluginProviderDownloaderInterface() {
			@Override
			public String getName() {
				return "provider";
			}

			@Override
			public Set<EpisodeDTO> findEpisode(final CategoryDTO categoryDto) {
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
				downloadCalls[0]++;
				return providerWritingPayload("bytes-from-B").download(downloadParam,
						downloaders);
			}

			@Override
			public DownloadableState canDownload(final String downloadInput) {
				return DownloadableState.IMPOSSIBLE;
			}
		};
		final DownloaderPluginHolder holders = new DownloaderPluginHolder(null, null, null,
				destTemplate, "indexDir", "bin", "plugins", false,
				YtDlpDownloadSettings.defaults(), workRoot.getAbsolutePath());
		final DownloadTask task = new DownloadTask(episodeB, provider, holders,
				new Publisher<RetreiveEvent>(), new DownloadedDAO(catB, ".") {
					@Override
					public void addDownloadedFiles(final boolean manual,
							final EpisodeDTO... episodes) {
						// no-op
					}
				}, false);

		task.addedTo("download", null);
		task.call();

		assertEquals(1, downloadCalls[0]);
		assertTrue(destination.isFile());
		assertEquals("bytes-from-B",
				new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
		assertTrue(retainedA.isFile());
		assertEquals("bytes-from-A",
				new String(Files.readAllBytes(retainedA.toPath()), StandardCharsets.UTF_8));
	}

	private static PluginProviderDownloaderInterface providerWritingPayload(
			final String payload) {
		return new PluginProviderDownloaderInterface() {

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
				final MockProcessHolder processHolder = new MockProcessHolder() {
					@Override
					public void start() {
						try (FileOutputStream out = new FileOutputStream(
								downloadParam.getDownloadOutput())) {
							out.write(payload.getBytes(StandardCharsets.UTF_8));
						} catch (IOException e) {
							throw new TechnicalException(e);
						}
					}
				};
				return processHolder;
			}

			@Override
			public DownloadableState canDownload(final String downloadInput) {
				return DownloadableState.IMPOSSIBLE;
			}
		};
	}
}