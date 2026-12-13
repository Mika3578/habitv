package com.dabi.habitv.core.fs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;

public class LocalWorkingDirectoryTest {

	@Rule
	public TemporaryFolder temporaryFolder = new TemporaryFolder();

	@Test
	public void disabledWhenBlank() {
		assertFalse(LocalWorkingDirectory.isEnabled(null));
		assertFalse(LocalWorkingDirectory.isEnabled(""));
		assertFalse(LocalWorkingDirectory.isEnabled("   "));
		assertNull(LocalWorkingDirectory.normalize("  "));
	}

	@Test
	public void enabledWhenPathSet() {
		assertTrue(LocalWorkingDirectory.isEnabled("/tmp/habitv-work"));
		assertEquals("/tmp/habitv-work", LocalWorkingDirectory.normalize(" /tmp/habitv-work "));
	}

	@Test
	public void mirrorsAbsolutePathUnderWorkRoot() throws Exception {
		final File workRoot = temporaryFolder.newFolder("work");
		final File resolved = LocalWorkingDirectory.resolveWorkTempFile(
				workRoot.getAbsolutePath(), "E:/downloads/Habitv_videos/show/ep.mp4",
				"plugin/cat/ep-id");
		assertEquals(new File(workRoot,
				"plugin/cat/ep-id/E/downloads/Habitv_videos/show/ep.mp4.tmp"), resolved);
	}

	@Test
	public void distinctVolumesProduceDistinctWorkKeys() throws Exception {
		final File workRoot = temporaryFolder.newFolder("work-volumes");
		final File fromC = LocalWorkingDirectory.resolveWorkCompletedFile(
				workRoot.getAbsolutePath(), "C:/media/news.mp4", "plugin/cat/ep");
		final File fromD = LocalWorkingDirectory.resolveWorkCompletedFile(
				workRoot.getAbsolutePath(), "D:/media/news.mp4", "plugin/cat/ep");
		assertEquals(new File(workRoot, "plugin/cat/ep/C/media/news.mp4.habitv-finished"),
				fromC);
		assertEquals(new File(workRoot, "plugin/cat/ep/D/media/news.mp4.habitv-finished"),
				fromD);
		assertFalse(fromC.equals(fromD));
	}

	@Test
	public void distinctEpisodesProduceDistinctWorkKeysForSameDestination() throws Exception {
		final File workRoot = temporaryFolder.newFolder("work-episodes");
		final CategoryDTO catA = new CategoryDTO("plugin", "newsA", "idA", "mp4");
		final CategoryDTO catB = new CategoryDTO("plugin", "newsB", "idB", "mp4");
		final EpisodeDTO episodeA = new EpisodeDTO(catA, "news", "http://example/a");
		final EpisodeDTO episodeB = new EpisodeDTO(catB, "news", "http://example/b");
		final String dest = "/videos/news.mp4";
		final File fromA = LocalWorkingDirectory.resolveWorkCompletedFile(
				workRoot.getAbsolutePath(), dest, episodeA);
		final File fromB = LocalWorkingDirectory.resolveWorkCompletedFile(
				workRoot.getAbsolutePath(), dest, episodeB);
		assertFalse(fromA.equals(fromB));
		assertTrue(fromA.getPath().contains("newsA"));
		assertTrue(fromB.getPath().contains("newsB"));
	}

	@Test
	public void mirrorsUnixAbsolutePath() throws Exception {
		final File workRoot = temporaryFolder.newFolder("work-unix");
		final File resolved = LocalWorkingDirectory.resolveWorkTempFile(
				workRoot.getAbsolutePath(), "/home/user/Downloads/show/ep.mp4",
				"plugin/cat/ep");
		assertEquals(new File(workRoot, "plugin/cat/ep/home/user/Downloads/show/ep.mp4.tmp"),
				resolved);
	}

	@Test
	public void completedMarkerDistinctFromTemp() throws Exception {
		final File workRoot = temporaryFolder.newFolder("work-completed");
		final String dest = "/videos/show/ep.mp4";
		final File temp = LocalWorkingDirectory.resolveWorkTempFile(
				workRoot.getAbsolutePath(), dest, "plugin/cat/ep");
		final File completed = LocalWorkingDirectory.resolveWorkCompletedFile(
				workRoot.getAbsolutePath(), dest, "plugin/cat/ep");
		assertTrue(temp.getName().endsWith(LocalWorkingDirectory.WORK_TEMP_SUFFIX));
		assertTrue(completed.getName().endsWith(LocalWorkingDirectory.WORK_COMPLETED_SUFFIX));
		assertFalse(temp.equals(completed));
	}

	@Test
	public void normalizesDotDotBeforeMirroring() throws Exception {
		final File workRoot = temporaryFolder.newFolder("work-dotdot");
		final File appDir = temporaryFolder.newFolder("srv", "app");
		final String relativeTemplate = new File(appDir, "../media/ep.mp4").getAbsolutePath();
		final File resolved = LocalWorkingDirectory.resolveWorkTempFile(
				workRoot.getAbsolutePath(), relativeTemplate, "plugin/cat/ep");
		final File parent = resolved.getParentFile();
		assertTrue(parent.mkdirs() || parent.isDirectory());
		assertTrue(resolved.createNewFile() || resolved.isFile());
		assertFalse(resolved.getPath().contains(".." + File.separator));
		assertTrue(resolved.getName().endsWith(".tmp"));
	}
}