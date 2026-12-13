package com.dabi.habitv.core.dao;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.util.Set;

import org.junit.After;
import org.junit.Test;

import com.dabi.habitv.api.plugin.exception.TechnicalException;

public class DlErrorDAOTest {

	private File tempDir;
	private File errorFile;

	@After
	public void tearDown() {
		if (errorFile != null && errorFile.exists()) {
			assertTrue(errorFile.delete());
		}
		if (tempDir != null && tempDir.exists()) {
			assertTrue(tempDir.delete());
		}
	}

	@Test
	public void findDownloadedErrorFilesReturnsEmptyWhenMissing() {
		final DlErrorDAO dao = newDao();
		assertTrue(!errorFile.exists());
		final Set<String> errors = dao.findDownloadedErrorFiles();
		assertTrue(errors.isEmpty());
		assertTrue(!errorFile.exists());
	}

	@Test
	public void ensureErrorFileCreatesEmptyIndexWhenMissing() throws IOException {
		final DlErrorDAO dao = newDao();
		assertTrue(!errorFile.exists());
		dao.ensureErrorFile();
		assertTrue(errorFile.isFile());
		assertEquals(0L, errorFile.length());
		assertTrue(dao.findDownloadedErrorFiles().isEmpty());
	}

	@Test
	public void ensureErrorFileLeavesExistingIndexUnchanged() throws IOException {
		final DlErrorDAO dao = newDao();
		dao.addDownloadErrorFiles("episode-one");
		assertTrue(errorFile.isFile());
		final long lengthBefore = errorFile.length();
		dao.ensureErrorFile();
		assertEquals(lengthBefore, errorFile.length());
		assertTrue(dao.findDownloadedErrorFiles().contains("episode-one"));
	}

	@Test(expected = TechnicalException.class)
	public void ensureErrorFileFailsWhenParentIsNotDirectory() throws IOException {
		tempDir = File.createTempFile("habitv-dl-error-parent-", ".tmp");
		errorFile = new File(tempDir, "dlError.index");
		new DlErrorDAO(errorFile.getPath()).ensureErrorFile();
	}

	private DlErrorDAO newDao() {
		tempDir = new File(System.getProperty("java.io.tmpdir"),
				"habitv-dl-error-" + System.nanoTime());
		assertTrue(tempDir.mkdirs());
		errorFile = new File(tempDir, "dlError.index");
		return new DlErrorDAO(errorFile.getPath());
	}
}
