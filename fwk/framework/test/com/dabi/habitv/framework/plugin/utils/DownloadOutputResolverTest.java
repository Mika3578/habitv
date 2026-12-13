package com.dabi.habitv.framework.plugin.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.dabi.habitv.framework.plugin.utils.DownloadOutputResolver.MediaFileKind;

public class DownloadOutputResolverTest {

	@Rule
	public TemporaryFolder temporaryFolder = new TemporaryFolder();

	@Test
	public void classifyDestinationDistinguishesKinds() throws Exception {
		final File missing = new File(temporaryFolder.getRoot(), "missing.mp4");
		assertEquals(MediaFileKind.MISSING, DownloadOutputResolver.classifyDestination(missing));

		final File empty = temporaryFolder.newFile("empty.mp4");
		assertEquals(MediaFileKind.INVALID, DownloadOutputResolver.classifyDestination(empty));

		final File completed = temporaryFolder.newFile("done.mp4");
		writeBytes(completed, new byte[] { 1, 2, 3 });
		assertEquals(MediaFileKind.COMPLETED, DownloadOutputResolver.classifyDestination(completed));

		final File dir = temporaryFolder.newFolder("not-a-file");
		assertEquals(MediaFileKind.UNRELATED, DownloadOutputResolver.classifyDestination(dir));
	}

	@Test
	public void resolveActualDownloadOutputAcceptsMuxedTempSuffix() throws Exception {
		final File expected = new File(temporaryFolder.getRoot(),
				"episode1234567890123_channel_category.mp4.tmp");
		final File muxed = new File(temporaryFolder.getRoot(),
				"episode1234567890123_channel_category.mp4.tmp.mp4");
		writeBytes(muxed, new byte[] { 1, 2, 3 });
		assertEquals(muxed,
				DownloadOutputResolver.resolveActualDownloadOutput(expected.getAbsolutePath()));
	}

	@Test
	public void findDownloadResultPrefersExactTmpThenMuxedSuffix() throws Exception {
		final File finalPath = new File(temporaryFolder.getRoot(), "show.mp4");
		final File exactTmp = new File(temporaryFolder.getRoot(), "show.mp4.tmp");
		writeBytes(exactTmp, new byte[] { 9 });
		assertEquals(exactTmp,
				DownloadOutputResolver.findDownloadResultForFinalPath(finalPath.getAbsolutePath()));

		assertTrue(exactTmp.delete());
		final File muxed = new File(temporaryFolder.getRoot(), "show.mp4.tmp.mp4");
		writeBytes(muxed, new byte[] { 8, 7 });
		assertEquals(muxed,
				DownloadOutputResolver.findDownloadResultForFinalPath(finalPath.getAbsolutePath()));
	}

	@Test
	public void findAlternateIncompleteReturnsNullWhenListingMissing() {
		final File missingDir = new File(temporaryFolder.getRoot(), "no-such-dir/out.mp4");
		assertNull(DownloadOutputResolver.findAlternateIncompleteInDirectory(
				missingDir.getAbsolutePath()));
	}

	@Test
	public void findAlternateIncompleteIgnoresUnrelatedAndEmpty() throws Exception {
		final File finalPath = new File(temporaryFolder.getRoot(), "episode.mp4");
		writeBytes(new File(temporaryFolder.getRoot(), "other-show.mp4.tmp"), new byte[] { 1 });
		final File emptyTmp = new File(temporaryFolder.getRoot(), "episode.mp4.tmp");
		emptyTmp.createNewFile();
		assertNull(DownloadOutputResolver.findAlternateIncompleteInDirectory(
				finalPath.getAbsolutePath()));

		final File muxed = new File(temporaryFolder.getRoot(), "episode.mp4.tmp.mkv");
		writeBytes(muxed, new byte[] { 2, 3 });
		assertEquals(muxed, DownloadOutputResolver.findAlternateIncompleteInDirectory(
				finalPath.getAbsolutePath()));
	}

	@Test
	public void resolveActualDownloadOutputNullSafe() {
		assertNull(DownloadOutputResolver.resolveActualDownloadOutput(null));
		assertNull(DownloadOutputResolver.resolveActualDownloadOutput("  "));
		assertNull(DownloadOutputResolver.findDownloadResultForFinalPath(null));
	}

	private static void writeBytes(final File file, final byte[] bytes) throws Exception {
		try (FileOutputStream out = new FileOutputStream(file)) {
			out.write(bytes);
		}
	}
}
