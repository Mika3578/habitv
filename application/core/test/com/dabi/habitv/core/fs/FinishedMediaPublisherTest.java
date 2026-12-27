package com.dabi.habitv.core.fs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.FileAlreadyExistsException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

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
	}

	@Test
	public void preservesEmptyDestination() throws Exception {
		final File source = temporaryFolder.newFile("replace-empty-local.mp4");
		Files.write(source.toPath(), "new-content".getBytes(StandardCharsets.UTF_8));
		final File destination = temporaryFolder.newFile("empty-dest.mp4");
		Files.write(destination.toPath(), new byte[0]);

		try {
			FinishedMediaPublisher.publish(source, destination);
			fail("empty destination may belong to another writer");
		} catch (TechnicalException expected) {
			assertTrue(expected.getMessage().contains("already exists"));
		}
		assertEquals(0L, Files.size(destination.toPath()));
		assertTrue(source.exists());
	}

	@Test
	public void concurrentPublicationOnlyOneWins() throws Exception {
		final File destDir = temporaryFolder.newFolder("concurrent");
		final File destination = new File(destDir, "episode.mp4");
		final File firstSource = new File(temporaryFolder.getRoot(), "first.mp4");
		final File secondSource = new File(temporaryFolder.getRoot(), "second.mp4");
		Files.write(firstSource.toPath(), "first-writer".getBytes(StandardCharsets.UTF_8));
		Files.write(secondSource.toPath(), "second-writer".getBytes(StandardCharsets.UTF_8));

		var ready = new CyclicBarrier(2);
		Runnable beforeLink = () -> {
			try {
				ready.await(5, TimeUnit.SECONDS);
			} catch (Exception e) {
				throw new AssertionError("Publishers did not reach the link step together", e);
			}
		};
		var workers = Executors.newFixedThreadPool(2, Thread.ofPlatform().daemon().factory());
		try {
			var first = workers.submit(() -> tryPublish(firstSource, destination, beforeLink));
			var second = workers.submit(() -> tryPublish(secondSource, destination, beforeLink));
			boolean firstWon = first.get(10, TimeUnit.SECONDS);
			boolean secondWon = second.get(10, TimeUnit.SECONDS);
			assertTrue(firstWon != secondWon);
			assertEquals(firstWon ? "first-writer" : "second-writer", Files.readString(destination.toPath()));
			File loser = firstWon ? secondSource : firstSource;
			assertEquals(firstWon ? "second-writer" : "first-writer", Files.readString(loser.toPath()));
			assertFalse((firstWon ? firstSource : secondSource).exists());
		} finally {
			workers.shutdownNow();
			assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
		}
	}

	private static boolean tryPublish(File source, File destination, Runnable beforeLink) throws Exception {
		try {
			FinishedMediaPublisher.publishFile(source.toPath(), destination.toPath(), beforeLink);
			return true;
		} catch (FileAlreadyExistsException expected) {
			return false;
		}
	}
}
