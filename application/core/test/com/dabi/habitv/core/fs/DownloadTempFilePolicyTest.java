package com.dabi.habitv.core.fs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.dabi.habitv.core.fs.DownloadTempFilePolicy.TempRole;
import com.dabi.habitv.framework.plugin.utils.DownloadOutputResolver;

public class DownloadTempFilePolicyTest {

	@Rule
	public TemporaryFolder temporaryFolder = new TemporaryFolder();

	@Test
	public void classifiesResumableCompletedUnpublishedFailedMuxAndUnrelated()
			throws Exception {
		final File dir = temporaryFolder.newFolder("media");
		final File destination = new File(dir, "episode.mp4");
		final String finalPath = destination.getAbsolutePath();

		final File resumable = new File(dir, "episode.mp4.tmp");
		Files.write(resumable.toPath(), "partial".getBytes(StandardCharsets.UTF_8));
		assertEquals(TempRole.RESUMABLE,
				DownloadTempFilePolicy.classify(resumable, finalPath, null));

		final File muxed = new File(dir, "episode.mp4.tmp.mp4");
		Files.write(muxed.toPath(), "muxed".getBytes(StandardCharsets.UTF_8));
		assertEquals(TempRole.COMPLETED_BUT_UNPUBLISHED,
				DownloadTempFilePolicy.classify(muxed, finalPath, null));

		final File fragment = new File(dir, "episode.mp4.tmp.f136.mp4");
		Files.write(fragment.toPath(), "vid".getBytes(StandardCharsets.UTF_8));
		assertEquals(TempRole.FAILED_MUX_OUTPUT,
				DownloadTempFilePolicy.classify(fragment, finalPath, null));

		final File emptyWork = new File(dir, "show2.mp4.tmp");
		emptyWork.createNewFile();
		assertEquals(TempRole.ABANDONED_APPLICATION_OWNED,
				DownloadTempFilePolicy.classify(emptyWork,
						new File(dir, "show2.mp4").getAbsolutePath(), null));

		final File unrelated = new File(dir, "vacation.mp4");
		Files.write(unrelated.toPath(), "mine".getBytes(StandardCharsets.UTF_8));
		assertEquals(TempRole.UNRELATED,
				DownloadTempFilePolicy.classify(unrelated, finalPath, null));

		final File lookalike = new File(dir, "episode.mp4-extra.tmp");
		Files.write(lookalike.toPath(), "not-this-episode".getBytes(StandardCharsets.UTF_8));
		assertEquals(TempRole.UNRELATED,
				DownloadTempFilePolicy.classify(lookalike, finalPath, null));

		final File unmarkedPartial = new File(dir, "uuid.habitv-partial");
		Files.write(unmarkedPartial.toPath(), "unmarked".getBytes(StandardCharsets.UTF_8));
		assertEquals(TempRole.UNRELATED,
				DownloadTempFilePolicy.classify(unmarkedPartial, finalPath, null));

		assertEquals(TempRole.ACTIVE,
				DownloadTempFilePolicy.classify(resumable, finalPath, resumable));
	}

	@Test
	public void cleanAbandonedRemovesDebrisKeepsResumableAndUnrelated() throws Exception {
		final File dir = temporaryFolder.newFolder("clean");
		final File destination = new File(dir, "episode.mp4");
		final String finalPath = destination.getAbsolutePath();

		final File resumable = new File(dir, "episode.mp4.tmp");
		Files.write(resumable.toPath(), "keep-partial".getBytes(StandardCharsets.UTF_8));
		final File fragment = new File(dir, "episode.mp4.tmp.f140.m4a");
		Files.write(fragment.toPath(), "audio".getBytes(StandardCharsets.UTF_8));
		final File unmarkedPartial = new File(dir, "uuid.habitv-partial");
		Files.write(unmarkedPartial.toPath(), "unmarked-staging".getBytes(StandardCharsets.UTF_8));
		final File unrelated = new File(dir, "notes.tmp");
		Files.write(unrelated.toPath(), "user".getBytes(StandardCharsets.UTF_8));
		final File lookalike = new File(dir, "episode.mp4-extra.tmp");
		Files.write(lookalike.toPath(), "lookalike".getBytes(StandardCharsets.UTF_8));
		final File otherPart = new File(dir, "other-show.part");
		Files.write(otherPart.toPath(), "foreign-part".getBytes(StandardCharsets.UTF_8));

		final PublicationLease dead = PublicationLease.open(destination);
		Files.write(dead.partial().toPath(), "dead-staging".getBytes(StandardCharsets.UTF_8));
		dead.close();

		final int deleted = DownloadTempFilePolicy.cleanAbandonedApplicationOwned(finalPath);
		assertEquals(3, deleted);
		assertEquals("keep-partial",
				new String(Files.readAllBytes(resumable.toPath()), StandardCharsets.UTF_8));
		assertFalse(fragment.exists());
		assertFalse(dead.partial().exists());
		assertEquals("unmarked-staging",
				new String(Files.readAllBytes(unmarkedPartial.toPath()), StandardCharsets.UTF_8));
		assertEquals("user",
				new String(Files.readAllBytes(unrelated.toPath()), StandardCharsets.UTF_8));
		assertEquals("lookalike",
				new String(Files.readAllBytes(lookalike.toPath()), StandardCharsets.UTF_8));
		assertEquals("foreign-part",
				new String(Files.readAllBytes(otherPart.toPath()), StandardCharsets.UTF_8));
	}

	@Test
	public void cleanupLeavesLiveStagingOfAnotherTaskUntouched() throws Exception {
		final File dir = temporaryFolder.newFolder("shared");
		final File destinationA = new File(dir, "episode-a.mp4");
		final File destinationB = new File(dir, "episode-b.mp4");
		final PublicationLease live = PublicationLease.open(destinationA);
		try {
			Files.write(live.partial().toPath(), "staging-a".getBytes(StandardCharsets.UTF_8));
			final int deleted = DownloadTempFilePolicy
					.cleanAbandonedApplicationOwned(destinationB.getAbsolutePath());
			assertEquals(0, deleted);
			assertTrue(live.partial().isFile());
			assertEquals("staging-a",
					new String(Files.readAllBytes(live.partial().toPath()), StandardCharsets.UTF_8));
			final int sameDestination = DownloadTempFilePolicy
					.cleanAbandonedApplicationOwned(destinationA.getAbsolutePath());
			assertEquals(0, sameDestination);
			assertEquals("staging-a",
					new String(Files.readAllBytes(live.partial().toPath()), StandardCharsets.UTF_8));
		} finally {
			live.close();
			live.partial().delete();
		}
	}

	@Test
	public void findResumableAndCompletedUnpublished() throws Exception {
		final File dir = temporaryFolder.newFolder("find");
		final File destination = new File(dir, "episode.mp4");
		final String finalPath = destination.getAbsolutePath();

		assertNull(DownloadTempFilePolicy.findResumablePartial(finalPath));
		final File resumable = new File(dir,
				destination.getName() + DownloadOutputResolver.TMP_SUFFIX);
		Files.write(resumable.toPath(), "p".getBytes(StandardCharsets.UTF_8));
		assertEquals(resumable, DownloadTempFilePolicy.findResumablePartial(finalPath));

		final File muxed = new File(dir, destination.getName() + ".tmp.mp4");
		Files.write(muxed.toPath(), "done".getBytes(StandardCharsets.UTF_8));
		assertEquals(muxed, DownloadTempFilePolicy.findCompletedButUnpublished(finalPath));
	}
}
