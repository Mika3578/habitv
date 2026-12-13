package com.dabi.habitv.core.fs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.dabi.habitv.api.plugin.exception.TechnicalException;

public class FinishedMediaPublisherTest {

	@Rule
	public TemporaryFolder temporaryFolder = new TemporaryFolder();

	@Test
	public void publishesThenDeletesLocal() throws Exception {
		final File local = temporaryFolder.newFile("local.mp4");
		Files.write(local.toPath(), "finished-bytes".getBytes(StandardCharsets.UTF_8));
		final File destDir = temporaryFolder.newFolder("nas");
		final File destination = new File(destDir, "show/ep.mp4");

		FinishedMediaPublisher.publish(local, destination);

		assertTrue(destination.isFile());
		assertEquals("finished-bytes",
				new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
		assertFalse(local.exists());
		assertNoLeftoverPartials(destination.getParentFile());
	}

	@Test
	public void refusesNonEmptyDestinationAndKeepsLocal() throws Exception {
		final File local = temporaryFolder.newFile("keep-local.mp4");
		Files.write(local.toPath(), "local-content".getBytes(StandardCharsets.UTF_8));
		final File destination = temporaryFolder.newFile("existing.mp4");
		Files.write(destination.toPath(), "already-there".getBytes(StandardCharsets.UTF_8));

		try {
			FinishedMediaPublisher.publish(local, destination);
			fail("expected TechnicalException");
		} catch (TechnicalException expected) {
			assertTrue(expected.getMessage().contains("already exists"));
			assertTrue(expected.getMessage().contains(local.getAbsolutePath()));
		}
		assertTrue(local.exists());
		assertEquals("already-there",
				new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
	}

	@Test
	public void replacesEmptyDestination() throws Exception {
		final File local = temporaryFolder.newFile("replace-empty-local.mp4");
		Files.write(local.toPath(), "new-content".getBytes(StandardCharsets.UTF_8));
		final File destination = temporaryFolder.newFile("empty-dest.mp4");
		Files.write(destination.toPath(), new byte[0]);

		FinishedMediaPublisher.publish(local, destination);

		assertEquals("new-content",
				new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
		assertFalse(local.exists());
	}

	@Test
	public void keepsLocalWhenSourceMissing() throws Exception {
		final File missing = new File(temporaryFolder.getRoot(), "missing.mp4");
		final File destination = new File(temporaryFolder.getRoot(), "out.mp4");
		try {
			FinishedMediaPublisher.publish(missing, destination);
			fail("expected TechnicalException");
		} catch (TechnicalException expected) {
			assertTrue(expected.getMessage().contains("missing or empty"));
		}
		assertFalse(destination.exists());
	}

	@Test
	public void publishSucceedsWhenLocalDeleteFails() throws Exception {
		final File realLocal = temporaryFolder.newFile("local-keep.mp4");
		Files.write(realLocal.toPath(), "finished-bytes".getBytes(StandardCharsets.UTF_8));
		final File local = new File(realLocal.getAbsolutePath()) {
			@Override
			public boolean delete() {
				return false;
			}
		};
		final File destDir = temporaryFolder.newFolder("nas-ro");
		final File destination = new File(destDir, "show/ep.mp4");
		FinishedMediaPublisher.publish(local, destination);
		assertTrue(destination.isFile());
		assertEquals("finished-bytes",
				new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
		assertTrue("local retained when delete blocked", local.exists());
	}

	@Test
	public void exclusiveCopyFailsWhenDestinationExists() throws Exception {
		final File partial = temporaryFolder.newFile("partial.mp4");
		Files.write(partial.toPath(), "new".getBytes(StandardCharsets.UTF_8));
		final File destination = temporaryFolder.newFile("dest-exists.mp4");
		Files.write(destination.toPath(), "old".getBytes(StandardCharsets.UTF_8));
		try {
			FinishedMediaPublisher.exclusiveCopy(partial, destination);
			fail("expected FileAlreadyExistsException");
		} catch (java.nio.file.FileAlreadyExistsException expected) {
			// CREATE_NEW must not clobber
		}
		assertEquals("old",
				new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
	}

	@Test
	public void ownedPartialsAreDistinctPerPublication() {
		final File destination = new File(temporaryFolder.getRoot(), "show/ep.mp4");
		final File first = FinishedMediaPublisher.newOwnedPartial(destination);
		final File second = FinishedMediaPublisher.newOwnedPartial(destination);
		assertFalse(first.equals(second));
		assertTrue(first.getName().endsWith(FinishedMediaPublisher.PARTIAL_SUFFIX));
		assertTrue(second.getName().endsWith(FinishedMediaPublisher.PARTIAL_SUFFIX));
		assertFalse(first.getName().contains(destination.getName()));
		assertEquals(destination.getParentFile(), first.getParentFile());
		// UUID (36) + suffix keeps basename well under common 255 limits
		assertTrue(first.getName().length() < 64);
	}

	@Test
	public void claimEmptyDestinationClearsEmptyStub() throws Exception {
		final File local = temporaryFolder.newFile("claim-local.mp4");
		Files.write(local.toPath(), "payload".getBytes(StandardCharsets.UTF_8));
		final File destination = temporaryFolder.newFile("empty-claim.mp4");
		Files.write(destination.toPath(), new byte[0]);

		FinishedMediaPublisher.claimEmptyDestination(destination, local);

		assertFalse(destination.exists());
		assertTrue(local.exists());
	}

	@Test
	public void claimEmptyDestinationRestoresNonEmptyAndRefuses() throws Exception {
		final File local = temporaryFolder.newFile("claim-keep.mp4");
		Files.write(local.toPath(), "mine".getBytes(StandardCharsets.UTF_8));
		final File destination = temporaryFolder.newFile("foreign.mp4");
		Files.write(destination.toPath(), "foreign-bytes".getBytes(StandardCharsets.UTF_8));

		try {
			FinishedMediaPublisher.claimEmptyDestination(destination, local);
			fail("expected TechnicalException");
		} catch (TechnicalException expected) {
			assertTrue(expected.getMessage().contains("already exists"));
			assertTrue(expected.getMessage().contains(local.getAbsolutePath()));
		}
		assertEquals("foreign-bytes",
				new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
		assertTrue(local.exists());
	}

	private static void assertNoLeftoverPartials(final File directory) {
		if (directory == null || !directory.isDirectory()) {
			return;
		}
		final File[] children = directory.listFiles();
		if (children == null) {
			return;
		}
		for (final File child : children) {
			assertFalse("leftover partial: " + child.getName(),
					child.getName().endsWith(FinishedMediaPublisher.PARTIAL_SUFFIX));
		}
	}
}
