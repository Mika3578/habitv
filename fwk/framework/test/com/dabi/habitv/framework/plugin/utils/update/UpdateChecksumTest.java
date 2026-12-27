package com.dabi.habitv.framework.plugin.utils.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class UpdateChecksumTest {

	@Rule
	public TemporaryFolder temporaryFolder = new TemporaryFolder();

	@Test
	public void missingChecksumCannotMatch() throws Exception {
		final Path file = temporaryFolder.newFile("artifact.bin").toPath();
		Files.write(file, "payload".getBytes(StandardCharsets.UTF_8));
		assertFalse(UpdateChecksum.matches(file, null));
		assertFalse(UpdateChecksum.matches(file, "   "));
		assertFalse(UpdateChecksum.matches(file, "sha256:"));
		assertNull(UpdateChecksum.normalizeExpected(null));
		assertNull(UpdateChecksum.normalizeExpected("sha256:"));
	}

	@Test
	public void acceptsPlainAndPrefixedSha256() throws Exception {
		final Path file = temporaryFolder.newFile("artifact.bin").toPath();
		Files.write(file, "payload".getBytes(StandardCharsets.UTF_8));
		final String digest = UpdateChecksum.sha256Hex(file);
		assertTrue(UpdateChecksum.matches(file, digest));
		assertTrue(UpdateChecksum.matches(file, "SHA256:" + digest.toUpperCase()));
		assertEquals(digest, UpdateChecksum.normalizeExpected("sha256:" + digest));
	}

	@Test
	public void mismatchReturnsFalse() throws Exception {
		final Path file = temporaryFolder.newFile("artifact.bin").toPath();
		Files.write(file, "payload".getBytes(StandardCharsets.UTF_8));
		assertFalse(UpdateChecksum.matches(file,
				"0000000000000000000000000000000000000000000000000000000000000000"));
	}
}
