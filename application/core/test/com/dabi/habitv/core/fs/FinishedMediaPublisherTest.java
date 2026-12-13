package com.dabi.habitv.core.fs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.dabi.habitv.api.plugin.exception.TechnicalException;

public class FinishedMediaPublisherTest {

	@Rule
	public TemporaryFolder temporaryFolder = new TemporaryFolder();

	@Test
	public void publishesThenDeletesSource() throws Exception {
		final File source = temporaryFolder.newFile("local.mp4");
		Files.write(source.toPath(), "finished-bytes".getBytes(StandardCharsets.UTF_8));
		final File destDir = temporaryFolder.newFolder("nas");
		final File destination = new File(destDir, "show/ep.mp4");

		FinishedMediaPublisher.publish(source, destination);

		assertTrue(destination.isFile());
		assertEquals("finished-bytes",
				new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
		assertFalse(source.exists());
		assertNoLeftoverPartials(destination.getParentFile());
	}

	@Test
	public void refusesNonEmptyDestinationAndKeepsSource() throws Exception {
		final File source = temporaryFolder.newFile("keep-local.mp4");
		Files.write(source.toPath(), "local-content".getBytes(StandardCharsets.UTF_8));
		final File destination = temporaryFolder.newFile("existing.mp4");
		Files.write(destination.toPath(), "already-there".getBytes(StandardCharsets.UTF_8));

		try {
			FinishedMediaPublisher.publish(source, destination);
			fail("expected TechnicalException");
		} catch (TechnicalException expected) {
			assertTrue(expected.getMessage().contains("already exists"));
			assertTrue(expected.getMessage().contains(source.getAbsolutePath()));
		}
		assertTrue(source.exists());
		assertEquals("already-there",
				new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
	}

	@Test
	public void failedPublicationDoesNotDeleteDestination() throws Exception {
		final File destination = temporaryFolder.newFile("keep-dest.mp4");
		Files.write(destination.toPath(), "user-media".getBytes(StandardCharsets.UTF_8));
		final File missingSource = new File(temporaryFolder.getRoot(), "missing-source.mp4");

		try {
			FinishedMediaPublisher.publish(missingSource, destination);
			fail("expected TechnicalException");
		} catch (TechnicalException expected) {
			assertTrue(expected.getMessage().contains("missing or empty"));
		}
		assertEquals("user-media",
				new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
		assertFalse(missingSource.exists());
	}

	@Test
	public void failureBeforeCommitLeavesDestinationAbsentAndKeepsSource() throws Exception {
		final File source = temporaryFolder.newFile("source-keep.mp4");
		Files.write(source.toPath(), "source-bytes".getBytes(StandardCharsets.UTF_8));
		final File destination = new File(temporaryFolder.getRoot(), "not-yet.mp4");
		FinishedMediaPublisher.failBeforeCommit = true;
		try {
			FinishedMediaPublisher.publish(source, destination);
			fail("expected TechnicalException");
		} catch (TechnicalException expected) {
			assertTrue(expected.getMessage().contains("Injected publish failure"));
		} finally {
			FinishedMediaPublisher.failBeforeCommit = false;
		}
		assertFalse(destination.exists());
		assertEquals("source-bytes",
				new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8));
	}

	@Test
	public void createNewFailureDeletesIncompleteDestination() throws Exception {
		final File partial = temporaryFolder.newFile("partial-keep.mp4");
		Files.write(partial.toPath(), "partial-bytes".getBytes(StandardCharsets.UTF_8));
		final File destination = new File(temporaryFolder.getRoot(), "created-then-failed.mp4");
		FinishedMediaPublisher.failAfterCreateNew = true;
		try {
			FinishedMediaPublisher.exclusiveCopy(partial, destination);
			fail("expected IOException");
		} catch (java.io.IOException expected) {
			assertTrue(expected.getMessage().contains("CREATE_NEW"));
		} finally {
			FinishedMediaPublisher.failAfterCreateNew = false;
		}
		assertFalse(destination.exists());
		assertEquals("partial-bytes",
				new String(Files.readAllBytes(partial.toPath()), StandardCharsets.UTF_8));
	}

	@Test
	public void replacesEmptyDestination() throws Exception {
		final File source = temporaryFolder.newFile("replace-empty-local.mp4");
		Files.write(source.toPath(), "new-content".getBytes(StandardCharsets.UTF_8));
		final File destination = temporaryFolder.newFile("empty-dest.mp4");
		Files.write(destination.toPath(), new byte[0]);

		FinishedMediaPublisher.publish(source, destination);

		assertEquals("new-content",
				new String(Files.readAllBytes(destination.toPath()), StandardCharsets.UTF_8));
		assertFalse(source.exists());
	}

	@Test
	public void concurrentPublicationOnlyOneWins() throws Exception {
		final File destDir = temporaryFolder.newFolder("concurrent");
		final File destination = new File(destDir, "episode.mp4");
		final File firstSource = new File(temporaryFolder.getRoot(), "first.mp4");
		final File secondSource = new File(temporaryFolder.getRoot(), "second.mp4");
		Files.write(firstSource.toPath(), "first-writer".getBytes(StandardCharsets.UTF_8));
		Files.write(secondSource.toPath(), "second-writer".getBytes(StandardCharsets.UTF_8));

		final CountDownLatch start = new CountDownLatch(1);
		final CountDownLatch done = new CountDownLatch(2);
		final AtomicInteger successes = new AtomicInteger();
		final AtomicInteger refusals = new AtomicInteger();
		final AtomicReference<Throwable> unexpected = new AtomicReference<Throwable>();

		final Runnable first = new Runnable() {
			@Override
			public void run() {
				awaitStart(start);
				try {
					FinishedMediaPublisher.publish(firstSource, destination);
					successes.incrementAndGet();
				} catch (TechnicalException e) {
					if (e.getMessage() != null && e.getMessage().contains("already exists")) {
						refusals.incrementAndGet();
					} else {
						unexpected.compareAndSet(null, e);
					}
				} catch (Throwable t) {
					unexpected.compareAndSet(null, t);
				} finally {
					done.countDown();
				}
			}
		};
		final Runnable second = new Runnable() {
			@Override
			public void run() {
				awaitStart(start);
				try {
					FinishedMediaPublisher.publish(secondSource, destination);
					successes.incrementAndGet();
				} catch (TechnicalException e) {
					if (e.getMessage() != null && e.getMessage().contains("already exists")) {
						refusals.incrementAndGet();
					} else {
						unexpected.compareAndSet(null, e);
					}
				} catch (Throwable t) {
					unexpected.compareAndSet(null, t);
				} finally {
					done.countDown();
				}
			}
		};

		final Thread t1 = new Thread(first, "publish-1");
		final Thread t2 = new Thread(second, "publish-2");
		t1.start();
		t2.start();
		start.countDown();
		done.await();

		if (unexpected.get() != null) {
			fail("unexpected failure: " + unexpected.get());
		}
		assertEquals(1, successes.get());
		assertEquals(1, refusals.get());
		assertTrue(destination.isFile());
		final String content = new String(Files.readAllBytes(destination.toPath()),
				StandardCharsets.UTF_8);
		assertTrue(content.equals("first-writer") || content.equals("second-writer"));
		assertTrue("losing source retained", firstSource.exists() || secondSource.exists());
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

	private static void awaitStart(final CountDownLatch start) {
		try {
			start.await();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new RuntimeException(e);
		}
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
