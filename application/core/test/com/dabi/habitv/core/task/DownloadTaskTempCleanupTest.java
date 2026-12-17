package com.dabi.habitv.core.task;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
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
import com.dabi.habitv.core.event.EpisodeStateEnum;
import com.dabi.habitv.core.event.RetreiveEvent;
import com.dabi.habitv.core.fs.FinishedMediaPublisher;
import com.dabi.habitv.framework.plugin.utils.DownloadOutputResolver;

public class DownloadTaskTempCleanupTest {

	@Rule
	public TemporaryFolder temporaryFolder = new TemporaryFolder();

	@Test
	public void cancelPreservesResumablePartialAndDoesNotIndex() throws Exception {
		final File destDir = temporaryFolder.newFolder("cancel");
		final AtomicBoolean indexed = new AtomicBoolean(false);
		final AtomicReference<EpisodeStateEnum> lastState = new AtomicReference<EpisodeStateEnum>();
		final CountDownLatch startedDownload = new CountDownLatch(1);
		final CountDownLatch allowFinish = new CountDownLatch(1);
		final AtomicReference<File> writtenTmp = new AtomicReference<File>();

		final DownloadTask task = buildTask(destDir, indexed, lastState, new DownloadBehavior() {
			@Override
			public void writeOutput(final DownloadParamDTO downloadParam) throws IOException {
				final File tmp = new File(downloadParam.getDownloadOutput());
				Files.write(tmp.toPath(), "resumable-bytes".getBytes(StandardCharsets.UTF_8));
				writtenTmp.set(tmp);
				startedDownload.countDown();
				try {
					assertTrue(allowFinish.await(5, TimeUnit.SECONDS));
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new TechnicalException(e);
				}
			}
		});

		final Thread runner = new Thread(new Runnable() {
			@Override
			public void run() {
				task.addedTo("download", null);
				task.call();
			}
		}, "dl-cancel");
		runner.start();
		assertTrue(startedDownload.await(5, TimeUnit.SECONDS));
		task.cancel();
		allowFinish.countDown();
		runner.join(5000);

		assertFalse("cancelled download must not be indexed", indexed.get());
		assertEquals(EpisodeStateEnum.STOPPED, lastState.get());
		assertTrue("resumable partial preserved",
				writtenTmp.get() != null && writtenTmp.get().exists());
		assertEquals("resumable-bytes",
				new String(Files.readAllBytes(writtenTmp.get().toPath()), StandardCharsets.UTF_8));
		final File finalFile = new File(destDir, episodeFileName());
		assertFalse(finalFile.exists());
	}

	@Test
	public void retryPreservesResumablePartialThenPublishes() throws Exception {
		final File destDir = temporaryFolder.newFolder("retry");
		final File resumable = new File(destDir, episodeFileName() + DownloadOutputResolver.TMP_SUFFIX);
		Files.write(resumable.toPath(), "already-partial".getBytes(StandardCharsets.UTF_8));

		final AtomicBoolean indexed = new AtomicBoolean(false);
		final AtomicInteger downloadCalls = new AtomicInteger();
		final AtomicReference<String> seenTmpContent = new AtomicReference<String>();

		final DownloadTask task = buildTask(destDir, indexed, null, new DownloadBehavior() {
			@Override
			public void writeOutput(final DownloadParamDTO downloadParam) throws IOException {
				downloadCalls.incrementAndGet();
				final File tmp = new File(downloadParam.getDownloadOutput());
				assertTrue("resumable temp must still exist at download start", tmp.exists());
				seenTmpContent.set(new String(Files.readAllBytes(tmp.toPath()), StandardCharsets.UTF_8));
				Files.write(tmp.toPath(), "finished".getBytes(StandardCharsets.UTF_8));
			}
		});

		task.addedTo("download", null);
		task.call();

		assertEquals(1, downloadCalls.get());
		assertEquals("already-partial", seenTmpContent.get());
		assertTrue(indexed.get());
		final File finalFile = new File(destDir, episodeFileName());
		assertTrue(finalFile.isFile());
		assertEquals("finished",
				new String(Files.readAllBytes(finalFile.toPath()), StandardCharsets.UTF_8));
		assertFalse(resumable.exists());
	}

	@Test
	public void orphanCleanupRemovesAbandonedKeepsUnrelated() throws Exception {
		final File destDir = temporaryFolder.newFolder("orphan");
		final File fragment = new File(destDir, episodeFileName() + ".tmp.f136.mp4");
		Files.write(fragment.toPath(), "frag".getBytes(StandardCharsets.UTF_8));
		final File emptyClaim = new File(destDir, "dead.habitv-empty-claim");
		emptyClaim.createNewFile();
		final File owner = new File(destDir, "dead.habitv-owner");
		final String destination = new File(destDir, episodeFileName()).getAbsolutePath();
		Files.write(owner.toPath(),
				("workId=dead\ndestination=" + destination + "\n").getBytes(StandardCharsets.UTF_8));
		final File unmarkedClaim = new File(destDir, "live-other.habitv-empty-claim");
		Files.write(unmarkedClaim.toPath(), "not-proven".getBytes(StandardCharsets.UTF_8));
		final File unrelated = new File(destDir, "family-video.mp4.tmp");
		Files.write(unrelated.toPath(), "user-owned".getBytes(StandardCharsets.UTF_8));

		final AtomicBoolean indexed = new AtomicBoolean(false);
		final DownloadTask task = buildTask(destDir, indexed, null, new DownloadBehavior() {
			@Override
			public void writeOutput(final DownloadParamDTO downloadParam) throws IOException {
				Files.write(new File(downloadParam.getDownloadOutput()).toPath(),
						"ok".getBytes(StandardCharsets.UTF_8));
			}
		});

		task.addedTo("download", null);
		task.call();

		assertTrue(indexed.get());
		assertFalse(fragment.exists());
		assertFalse(emptyClaim.exists());
		assertFalse(owner.exists());
		assertEquals("not-proven",
				new String(Files.readAllBytes(unmarkedClaim.toPath()), StandardCharsets.UTF_8));
		assertEquals("user-owned",
				new String(Files.readAllBytes(unrelated.toPath()), StandardCharsets.UTF_8));
		assertEquals("ok", new String(Files.readAllBytes(
				new File(destDir, episodeFileName()).toPath()), StandardCharsets.UTF_8));
	}

	@Test
	public void cancelCleansAbandonedMuxDebrisOnly() throws Exception {
		final File destDir = temporaryFolder.newFolder("cancel-debris");
		final File debris = new File(destDir, episodeFileName() + ".tmp.f140.m4a");
		Files.write(debris.toPath(), "sidecar".getBytes(StandardCharsets.UTF_8));
		final File unrelatedPart = new File(destDir, "other-show.part");
		Files.write(unrelatedPart.toPath(), "keep".getBytes(StandardCharsets.UTF_8));

		final AtomicBoolean indexed = new AtomicBoolean(false);
		final CountDownLatch startedDownload = new CountDownLatch(1);
		final CountDownLatch allowFinish = new CountDownLatch(1);
		final AtomicReference<File> writtenTmp = new AtomicReference<File>();

		final DownloadTask task = buildTask(destDir, indexed, null, new DownloadBehavior() {
			@Override
			public void writeOutput(final DownloadParamDTO downloadParam) throws IOException {
				final File tmp = new File(downloadParam.getDownloadOutput());
				Files.write(tmp.toPath(), "partial".getBytes(StandardCharsets.UTF_8));
				writtenTmp.set(tmp);
				startedDownload.countDown();
				try {
					assertTrue(allowFinish.await(5, TimeUnit.SECONDS));
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new TechnicalException(e);
				}
			}
		});

		final Thread runner = new Thread(new Runnable() {
			@Override
			public void run() {
				task.addedTo("download", null);
				task.call();
			}
		});
		runner.start();
		assertTrue(startedDownload.await(5, TimeUnit.SECONDS));
		task.cancel();
		allowFinish.countDown();
		runner.join(5000);

		assertFalse(indexed.get());
		assertTrue(writtenTmp.get().exists());
		assertFalse("failed mux debris cleaned on cancel", debris.exists());
		assertTrue(unrelatedPart.exists());
	}

	@Test
	public void secondTaskCleanupLeavesFirstTaskStagingFileUntouched() throws Exception {
		final File destDir = temporaryFolder.newFolder("concurrent-tasks");
		final AtomicBoolean indexedA = new AtomicBoolean(false);
		final AtomicBoolean indexedB = new AtomicBoolean(false);
		FinishedMediaPublisher.partialStaged = new CountDownLatch(1);
		FinishedMediaPublisher.pauseAfterPartialStaged = new CountDownLatch(1);
		try {
			final DownloadTask taskA = buildTask(destDir, indexedA, null,
					"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", new DownloadBehavior() {
						@Override
						public void writeOutput(final DownloadParamDTO downloadParam)
								throws IOException {
							Files.write(new File(downloadParam.getDownloadOutput()).toPath(),
									"staging-a".getBytes(StandardCharsets.UTF_8));
						}
					});
			final Thread runner = new Thread(new Runnable() {
				@Override
				public void run() {
					taskA.addedTo("download", null);
					taskA.call();
				}
			}, "publish-a");
			runner.start();
			assertTrue(FinishedMediaPublisher.partialStaged.await(5, TimeUnit.SECONDS));
			final File staging = findStaging(destDir);
			assertEquals("staging-a",
					new String(Files.readAllBytes(staging.toPath()), StandardCharsets.UTF_8));

			final DownloadTask taskB = buildTask(destDir, indexedB, null,
					"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", new DownloadBehavior() {
						@Override
						public void writeOutput(final DownloadParamDTO downloadParam)
								throws IOException {
							Files.write(new File(downloadParam.getDownloadOutput()).toPath(),
									"finished-b".getBytes(StandardCharsets.UTF_8));
						}
					});
			taskB.addedTo("download", null);
			taskB.call();

			assertTrue(staging.isFile());
			assertEquals("staging-a",
					new String(Files.readAllBytes(staging.toPath()), StandardCharsets.UTF_8));
			assertTrue(indexedB.get());
			assertFalse(indexedA.get());
			assertEquals("finished-b", new String(Files.readAllBytes(new File(destDir,
					"bbbbbbbbbbbbbbbbbbbb_channel_category_mp4").toPath()),
					StandardCharsets.UTF_8));

			FinishedMediaPublisher.pauseAfterPartialStaged.countDown();
			runner.join(5000);
			assertTrue(indexedA.get());
			assertEquals("staging-a", new String(Files.readAllBytes(new File(destDir,
					"aaaaaaaaaaaaaaaaaaaa_channel_category_mp4").toPath()),
					StandardCharsets.UTF_8));
			assertFalse(staging.exists());
		} finally {
			if (FinishedMediaPublisher.pauseAfterPartialStaged != null) {
				FinishedMediaPublisher.pauseAfterPartialStaged.countDown();
			}
			FinishedMediaPublisher.partialStaged = null;
			FinishedMediaPublisher.pauseAfterPartialStaged = null;
		}
	}

	private static File findStaging(final File dir) {
		final File[] files = dir.listFiles();
		assertTrue(files != null);
		File staging = null;
		for (final File file : files) {
			if (file.getName().endsWith(FinishedMediaPublisher.PARTIAL_SUFFIX)) {
				assertTrue(staging == null);
				staging = file;
			}
		}
		assertTrue(staging != null && staging.isFile());
		return staging;
	}

	private static String episodeFileName() {
		return "episode1234567890123_channel_category_mp4";
	}

	private interface DownloadBehavior {
		void writeOutput(DownloadParamDTO downloadParam) throws IOException;
	}

	private DownloadTask buildTask(final File destDir, final AtomicBoolean indexed,
			final AtomicReference<EpisodeStateEnum> lastState,
			final DownloadBehavior behavior) {
		return buildTask(destDir, indexed, lastState,
				"episode1234567890123456789012345678901234567890123456789", behavior);
	}

	private DownloadTask buildTask(final File destDir, final AtomicBoolean indexed,
			final AtomicReference<EpisodeStateEnum> lastState, final String episodeId,
			final DownloadBehavior behavior) {
		final CategoryDTO category = new CategoryDTO("channel", "category",
				"identifier", "mp4");
		final EpisodeDTO episode = new EpisodeDTO(category, episodeId, "videoUrl");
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

		final String outputPattern = destDir.getAbsolutePath() + File.separator
				+ "#EPISODE_NAME§20#_#CHANNEL_NAME#_#TVSHOW_NAME#_#EXTENSION#";
		final DownloaderPluginHolder downloader = new DownloaderPluginHolder(
				null, null, null, outputPattern, "indexDir", "bin", "plugins");
		final Publisher<RetreiveEvent> publisher = new Publisher<RetreiveEvent>();
		publisher.attach(new com.dabi.habitv.api.plugin.pub.Subscriber<RetreiveEvent>() {
			@Override
			public void update(final RetreiveEvent event) {
				if (lastState != null) {
					lastState.set(event.getState());
				}
			}
		});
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
