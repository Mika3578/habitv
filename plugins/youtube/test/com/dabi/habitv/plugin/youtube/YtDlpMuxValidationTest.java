package com.dabi.habitv.plugin.youtube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.dabi.habitv.api.plugin.exception.DownloadFailedException;

public class YtDlpMuxValidationTest {

	@Rule
	public TemporaryFolder temporaryFolder = new TemporaryFolder();

	@Test
	public void assertMuxedOutputAcceptsSingleMediaFile() throws Exception {
		final File output = temporaryFolder.newFile("episode.mp4");
		writeBytes(output, new byte[] { 1, 2, 3 });
		YtDlpMuxValidation.assertMuxedOutput(output.getAbsolutePath());
	}

	@Test
	public void assertMuxedOutputAcceptsYtDlpMergeSuffixOnTempPath() throws Exception {
		final File expectedPath = new File(temporaryFolder.getRoot(), "episode1234567890123_channel_category.mp4.tmp");
		final File muxed = new File(temporaryFolder.getRoot(), "episode1234567890123_channel_category.mp4.tmp.mp4");
		writeBytes(muxed, new byte[] { 1, 2, 3 });
		YtDlpMuxValidation.assertMuxedOutput(expectedPath.getAbsolutePath());
		assertEquals(muxed, YtDlpMuxValidation.resolveMuxedOutputFile(expectedPath.getAbsolutePath()));
	}

	@Test
	public void assertMuxedOutputFailsWhenOnlySplitStreamsRemain() throws Exception {
		final File expectedPath = new File(temporaryFolder.getRoot(), "episode.mp4.tmp");
		writeBytes(new File(temporaryFolder.getRoot(), "episode.mp4.tmp.f136.mp4"), new byte[] { 1 });
		writeBytes(new File(temporaryFolder.getRoot(), "episode.mp4.tmp.f140.m4a"), new byte[] { 2 });
		try {
			YtDlpMuxValidation.assertMuxedOutput(expectedPath.getAbsolutePath());
			fail("expected DownloadFailedException");
		} catch (final DownloadFailedException expected) {
			assertTrue(expected.getMessage().contains("episode.mp4.tmp.f140.m4a"));
		}
	}

	@Test
	public void assertMuxedOutputFailsWhenAudioSidecarRemains() throws Exception {
		final File output = temporaryFolder.newFile("episode.mp4");
		writeBytes(output, new byte[] { 1, 2, 3 });
		final File sidecar = new File(temporaryFolder.getRoot(), "episode.f140.m4a");
		writeBytes(sidecar, new byte[] { 4, 5 });
		try {
			YtDlpMuxValidation.assertMuxedOutput(output.getAbsolutePath());
			fail("expected DownloadFailedException");
		} catch (final DownloadFailedException expected) {
			assertTrue(expected.getMessage().contains("ffmpeg"));
			assertTrue(expected.getMessage().contains("episode.f140.m4a"));
		}
	}

	@Test
	public void assertMuxedOutputRejectsAnAudioOnlyResult() throws Exception {
		final File expectedPath = new File(temporaryFolder.getRoot(), "episode.mp4.tmp");
		for (final String suffix : List.of(".mp3", ".flac")) {
			final File audio = new File(expectedPath.getPath() + suffix);
			writeBytes(audio, new byte[] { 1 });
			try {
				YtDlpMuxValidation.assertMuxedOutput(expectedPath.getAbsolutePath());
				fail("expected DownloadFailedException");
			} catch (final DownloadFailedException expected) {
				assertTrue(expected.getMessage().contains("muxed"));
			}
			assertTrue(audio.delete());
		}
	}

	@Test
	public void findAudioSidecarsCoversEveryAudioFormat() throws Exception {
		final File output = temporaryFolder.newFile("episode.mp4");
		for (final String suffix : List.of(".mp3", ".m4a", ".aac", ".opus", ".ogg", ".flac", ".wav", ".wma")) {
			final File sidecar = new File(temporaryFolder.getRoot(), "episode.f140" + suffix);
			writeBytes(sidecar, new byte[] { 1 });
			assertEquals(List.of(sidecar), YtDlpMuxValidation.findAudioSidecars(output));
			assertTrue(sidecar.delete());
		}
	}

	@Test
	public void findAudioSidecarsIgnoresUnrelatedAudioFiles() throws Exception {
		final File output = temporaryFolder.newFile("episode.mp4");
		writeBytes(output, new byte[] { 1 });
		writeBytes(new File(temporaryFolder.getRoot(), "other.m4a"), new byte[] { 2 });
		final List<File> sidecars = YtDlpMuxValidation.findAudioSidecars(output);
		assertEquals(0, sidecars.size());
	}

	private static void writeBytes(final File file, final byte[] bytes) throws Exception {
		try (FileOutputStream out = new FileOutputStream(file)) {
			out.write(bytes);
		}
	}
}
