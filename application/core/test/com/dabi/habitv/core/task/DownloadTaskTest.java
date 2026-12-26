package com.dabi.habitv.core.task;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Set;

import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import com.dabi.habitv.api.plugin.api.PluginProviderDownloaderInterface;
import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.DownloadParamDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.exception.DownloadFailedException;
import com.dabi.habitv.api.plugin.exception.ExecutorFailedException;
import com.dabi.habitv.api.plugin.exception.TechnicalException;
import com.dabi.habitv.api.plugin.holder.DownloaderPluginHolder;
import com.dabi.habitv.api.plugin.holder.ProcessHolder;
import com.dabi.habitv.api.plugin.pub.Publisher;
import com.dabi.habitv.api.plugin.pub.Subscriber;
import com.dabi.habitv.core.dao.DownloadedDAO;
import com.dabi.habitv.core.event.EpisodeStateEnum;
import com.dabi.habitv.core.event.RetreiveEvent;
import com.dabi.habitv.framework.plugin.utils.DownloadOutputResolver;

public class DownloadTaskTest {

	@Rule
	public final TemporaryFolder directory = new TemporaryFolder();

	private DownloadTask task;

	private boolean downloaded = false;

	@BeforeClass
	public static void setUpBeforeClass() throws Exception {
	}

	@AfterClass
	public static void tearDownAfterClass() throws Exception {
	}

	@Before
	public void setUp() throws Exception {
	}

	@After
	public void tearDown() throws Exception {
	}

	final ExecutorFailedException executorFailedException = new ExecutorFailedException(
			"cmd", "fullOuput", "lastline", null);
	final DownloadFailedException downloadFailedException = new DownloadFailedException(
			executorFailedException);

	public void init(final boolean toFail) {
		final CategoryDTO category = new CategoryDTO("channel", "category",
				"identifier", "extension");
		final EpisodeDTO episode = new EpisodeDTO(category,
				"episode1234567890123456789012345678901234567890123456789",
				"videoUrl");
		final PluginProviderDownloaderInterface provider = new PluginProviderDownloaderInterface() {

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

			MockProcessHolder processHolder = new MockProcessHolder() {
				@Override
				public void start() {
					try (FileOutputStream fileOutputStream = new FileOutputStream(
							downloadParam.getDownloadOutput())) {
						fileOutputStream.write(1);
					} catch (IOException e1) {
						throw new TechnicalException(e1);
					}

					processHolder.setProgression("0");

					try {
						Thread.sleep(10);
					} catch (final InterruptedException e) {
						fail(e.getMessage());
					}

					processHolder.setProgression("50");

					if (toFail) {
						throw downloadFailedException;
					}

					try {
						Thread.sleep(10);
					} catch (final InterruptedException e) {
						fail(e.getMessage());
					}

					processHolder.setProgression("100");
				}
			};
			private DownloadParamDTO downloadParam;

			@Override
			public ProcessHolder download(final DownloadParamDTO downloadParam,
					final DownloaderPluginHolder downloadersr)
					throws DownloadFailedException {
				this.downloadParam = downloadParam;
				assertTrue(new File(downloadParam.getDownloadOutput()).getName()
						.matches("episode1234567890123_channel_category_extension[.][a-f0-9-]+[.]tmp"));

				return processHolder;
			}

			@Override
			public DownloadableState canDownload(final String downloadInput) {
				return DownloadableState.IMPOSSIBLE;
			}
		};
		final DownloaderPluginHolder downloader = new DownloaderPluginHolder(
				null, null, null,
				directory.getRoot().getAbsolutePath() + "/#EPISODE_NAME§20#_#CHANNEL_NAME#_#TVSHOW_NAME#_#EXTENSION#",
				"indexDir", "bin", "plugins");
		final Publisher<RetreiveEvent> publisher = new Publisher<>();
		final Subscriber<RetreiveEvent> subscriber = new Subscriber<RetreiveEvent>() {

			private int i = 0;

			@Override
			public void update(final RetreiveEvent event) {
				switch (i) {
				case 0:
					assertEquals(new RetreiveEvent(episode,
							EpisodeStateEnum.DOWNLOAD_STARTING), event);
					break;
				case 1:
					if (toFail) {
						assertEquals(episode, event.getEpisode());
						assertEquals(EpisodeStateEnum.DOWNLOAD_FAILED, event.getState());
						assertEquals("download", event.getOperation());
						assertNotNull(event.getException());
						assertEquals("lastline", event.getException().getMessage());
					} else {
						assertEquals(new RetreiveEvent(episode,
								EpisodeStateEnum.DOWNLOADED), event);
					}
					break;
				case 2:
					assertEquals(new RetreiveEvent(episode,
							EpisodeStateEnum.DOWNLOADED), event);
					break;
				default:
					fail("unexpected event" + event);
					break;
				}
				i++;
			}
		};
		publisher.attach(subscriber);
		final DownloadedDAO downloadedDAO = new DownloadedDAO(category, ".") {

			@Override
			public void addDownloadedFiles(final boolean manual,
					final EpisodeDTO... episodes) {
				downloaded = true;
			}

		};
		task = new DownloadTask(episode, provider, downloader, publisher,
				downloadedDAO, false);
		assertTrue(task.equals(task));
		assertEquals(task.hashCode(), task.hashCode());
	}

	@Test
	public final void testDownloadTaskSuccess() {
		init(false);
		task.addedTo("download", null);
		task.call();
		assertTrue(downloaded);
	}

	@Test(expected = TaskFailedException.class)
	public final void testDownloadTaskFailed() {
		init(true);
		task.addedTo("download", null);
		task.call();
		assertFalse(downloaded);
	}

	@Test
	public void retryPreservesPartialAndIgnoresUnrelatedFiles() throws IOException {
		final var destination = directory.getRoot().toPath().resolve("show.mp4");
		final var partial = Files.writeString(destination.resolveSibling("show.mp4.tmp"), "partial");
		Files.writeString(destination.resolveSibling("show.mp4.tmp.part"), "other");
		final String retry = DownloadOutputResolver.workPath(destination.toString());
		assertFalse(retry.equals(partial.toString()));
		org.junit.Assert.assertNull(DownloadOutputResolver.resolveActualDownloadOutput(retry));
		final File mux = new File(retry + ".mp4");
		Files.writeString(mux.toPath(), "finished");
		assertEquals(mux, DownloadOutputResolver.resolveActualDownloadOutput(retry));
		assertEquals("partial", Files.readString(partial));
	}

	@Test
	public void extractedAudioIsAFinishedDownload() throws IOException {
		for (String extension : java.util.List.of(".mp3", ".m4a", ".aac", ".opus", ".ogg", ".flac", ".wav", ".wma")) {
			final String work = DownloadOutputResolver.workPath(directory.getRoot().toPath().resolve("show").toString());
			final File audio = new File(work + extension);
			Files.writeString(audio.toPath(), "audio");
			assertEquals(audio, DownloadOutputResolver.resolveActualDownloadOutput(work));
		}
	}
}
