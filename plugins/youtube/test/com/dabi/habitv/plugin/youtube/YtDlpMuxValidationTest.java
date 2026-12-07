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
	public void assertMuxedOutputAcceptsYtDlpAppendedMp4Suffix() throws Exception {
		final File expected = new File(temporaryFolder.getRoot(), "episode.mp4.tmp");
		final File written = new File(temporaryFolder.getRoot(), "episode.mp4.tmp.mp4");
		writeBytes(written, new byte[] { 1, 2, 3, 4 });
		YtDlpMuxValidation.assertMuxedOutput(expected.getAbsolutePath());
		assertEquals(written.getAbsolutePath(),
				YtDlpMuxValidation.resolveMuxedOutputFile(expected).getAbsolutePath());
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
