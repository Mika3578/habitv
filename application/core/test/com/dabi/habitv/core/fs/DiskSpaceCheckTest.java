package com.dabi.habitv.core.fs;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.dabi.habitv.api.plugin.exception.TechnicalException;

public class DiskSpaceCheckTest {

	@Rule
	public TemporaryFolder temporaryFolder = new TemporaryFolder();

	@Test
	public void passesWhenEnoughSpace() throws Exception {
		final File dir = temporaryFolder.newFolder("space-ok");
		DiskSpaceCheck.requireUsableSpace(dir, 1L);
	}

	@Test
	public void createsMissingDirectory() throws Exception {
		final File dir = new File(temporaryFolder.getRoot(), "missing-space-dir");
		DiskSpaceCheck.requireUsableSpace(dir, 1L);
		assertTrue(dir.isDirectory());
	}

	@Test
	public void failsWhenThresholdTooHigh() throws Exception {
		final File dir = temporaryFolder.newFolder("space-fail");
		final long huge = dir.getUsableSpace() + 1024L * 1024L * 1024L;
		try {
			DiskSpaceCheck.requireUsableSpace(dir, huge);
			fail("expected TechnicalException");
		} catch (TechnicalException expected) {
			assertTrue(expected.getMessage().contains("Insufficient free space"));
			assertTrue(expected.getMessage().contains(dir.getAbsolutePath()));
		}
	}
}
