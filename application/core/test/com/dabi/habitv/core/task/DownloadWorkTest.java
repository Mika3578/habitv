package com.dabi.habitv.core.task;

import static org.junit.Assert.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.dabi.habitv.api.plugin.holder.ResumableProcess;

public class DownloadWorkTest {
	@Rule public final TemporaryFolder temp = new TemporaryFolder();
	private final DownloadWork work = new DownloadWork();

	private static class Transfer extends MockProcessHolder implements ResumableProcess {
		boolean part;
		int index;
		long bytes;

		Transfer(boolean part) { this.part = part; }
		public boolean usesPartFiles() { return part; }
		public boolean enablePartFilesForResume() { part = true; return true; }
		public boolean allowsResume() { return true; }
		public void resumeFrom(int fragments, long size) {
			index = fragments;
			bytes = size;
		}
	}

	private String target() {
		return temp.getRoot().toPath().resolve("show.mp4").toString();
	}

	private String pause(boolean part, String index) throws Exception {
		String output = work.prepare(target(), Map.of());
		Files.writeString(Path.of(output + (part ? ".part" : "")), "data");
		Files.writeString(Path.of(output + ".ytdl"),
				"{\"downloader\":{\"current_fragment\":{\"index\":" + index + "}}}");
		work.capture(new Transfer(part));
		return output;
	}

	@Test
	public void pauseDuringExportHidesTransferCheckpoint() throws Exception {
		pause(true, "4");
		assertEquals("fragments:4", work.pauseInfo());
		work.exportAt(List.of(0));
		assertEquals("", work.pauseInfo());
	}

	@Test
	public void resumeBothModesAtTheLastCompletedFragment() throws Exception {
		for (boolean part : new boolean[] {true, false}) {
			final String output = pause(part, "4");
			assertEquals(output, work.prepare(target(), Map.of()));
			Transfer next = new Transfer(part);
			work.configure(next);
			assertEquals(4, next.index);
			assertEquals(4, next.bytes);
			assertEquals("fragments:4", work.pauseInfo());
			work.discard();
		}
	}

	@Test
	public void consumedFragmentDoesNotInvalidateSecondPause() throws Exception {
		for (boolean part : new boolean[] {true, false}) {
			String output = pause(part, "4");
			Path data = Path.of(output + (part ? ".part" : ""));
			Path piece = Files.writeString(Path.of(data + "-Frag5.part"), "partial");
			work.capture(new Transfer(part));
			assertEquals(output, work.prepare(target(), Map.of()));
			Files.delete(piece);
			Files.writeString(data, "more data");
			Files.writeString(Path.of(output + ".ytdl"), "{\"downloader\":{\"current_fragment\":{\"index\":7}}}");
			work.capture(new Transfer(part));
			assertEquals(output, work.prepare(target(), Map.of()));
			assertEquals("fragments:7", work.pauseInfo());
			work.discard();
		}
	}

	@Test
	public void noPartWithoutValidStateIsNeverPublishedAsACompletedFile() throws Exception {
		String output = pause(false, "0");
		assertNotEquals(output, work.prepare(target(), Map.of()));
		assertEquals("data", Files.readString(Path.of(output)));
	}

	@Test
	public void changedSettingsAndModesCannotAppendToExistingData() throws Exception {
		String output = pause(false, "2");
		assertThrows(IOException.class, () -> work.configure(new Transfer(true)));
		assertNotEquals(output, work.prepare(target(), Map.of("format", "other")));
		assertTrue(Files.exists(Path.of(output)));
	}

	@Test
	public void discardOnlyDeletesRecordedFilesAndFragments() throws Exception {
		String output = pause(true, "2");
		Path fragment = Files.writeString(Path.of(output + ".part-Frag3.part"), "piece");
		Path similar = Files.writeString(Path.of(output + ".part.user"), "mine");
		Path neighbor = Files.writeString(Path.of(target() + ".tmp"), "other");
		Path finalFile = Files.writeString(Path.of(target()), "final");
		work.capture(new Transfer(true));
		Path late = Files.writeString(Path.of(output + ".part-Frag9"), "late");
		work.discard();
		assertFalse(Files.exists(fragment));
		assertFalse(Files.exists(Path.of(output + ".part")));
		assertFalse(Files.exists(Path.of(output + ".ytdl")));
		assertEquals("mine", Files.readString(similar));
		assertEquals("other", Files.readString(neighbor));
		assertEquals("late", Files.readString(late));
		assertEquals("final", Files.readString(finalFile));
	}

	@Test
	public void externalReplacementPreventsCleanupAndReuse() throws Exception {
		String output = pause(false, "2");
		Files.writeString(Path.of(output), "replaced");
		assertThrows(IOException.class, work::discard);
		assertTrue(Files.exists(Path.of(output + ".ytdl")));
		assertNotEquals(output, work.prepare(target(), Map.of()));
	}

	@Test
	public void cleanupAfterRestartLeavesCurrentAttemptAlone() throws Exception {
		String first = pause(false, "0");
		String second = pause(false, "3");
		work.cleanupAfterSuccess();
		assertFalse(Files.exists(Path.of(first)));
		assertFalse(Files.exists(Path.of(first + ".ytdl")));
		assertEquals(second, work.prepare(target(), Map.of()));
		assertEquals("data", Files.readString(Path.of(second)));
	}

	@Test
	public void splitHlsResumesEachTrackAndDiscardsBoth() throws Exception {
		for (boolean part : new boolean[] {true, false}) {
			String template = work.prepare(target(), Map.of());
			String video = template + ".fhls-3548.mp4";
			String audio = template + ".fdash-audio_fre=192000.m4a";
			Transfer transfer = new Transfer(part);
			for (String track : new String[] {video, audio}) {
				Path data = Files.writeString(Path.of(track + (part ? ".part" : "")), "data");
				Path state = Files.writeString(Path.of(track + ".ytdl"),
						"{\"downloader\":{\"current_fragment\":{\"index\":3}}}");
				Path fragment = Files.writeString(Path.of(data + "-Frag4" + (part ? ".part" : "")), "piece");
				work.capture(transfer);
				assertEquals(template, work.prepare(target(), Map.of()));
				work.configure(transfer);
				assertEquals(3, transfer.index);
				if (track.equals(video)) {
					Files.delete(state);
					Files.delete(fragment);
					if (part) {
						Files.move(data, Path.of(video));
					}
				} else {
					assertTrue(transfer.usesPartFiles());
					assertTrue(Files.exists(Path.of(track + ".part")));
					assertEquals("piece", Files.readString(Path.of(track + ".part-Frag4.part")));
					Transfer next = new Transfer(part);
					work.capture(transfer);
					assertEquals(template, work.prepare(target(), Map.of()));
					work.configure(next);
					assertTrue(next.usesPartFiles());
					work.discard();
					assertFalse(Files.exists(Path.of(track + ".part")));
					assertFalse(Files.exists(data));
					assertFalse(Files.exists(fragment));
					assertFalse(Files.exists(state));
					assertFalse(Files.exists(Path.of(video)));
				}
			}
		}
	}

	@Test
	public void multipleCheckpointsDoNotSelectAnArbitraryTrack() throws Exception {
		String template = pause(false, "3");
		Files.copy(Path.of(template + ".ytdl"), Path.of(template + ".fhls-3548.mp4.ytdl"));
		work.capture(new Transfer(false));
		assertNotEquals(template, work.prepare(target(), Map.of()));
	}

	@Test
	public void checkpointedFragmentLeftByStopIsRemovedAfterSuccess() throws Exception {
		String output = pause(false, "3");
		Path fragment = Files.writeString(Path.of(output + "-Frag3"), "saved");
		work.capture(new Transfer(false));
		assertEquals(output, work.prepare(target(), Map.of()));
		work.cleanupAfterSuccess();
		assertFalse(Files.exists(fragment));
	}

	@Test
	public void respectsExplicitKeepFragmentsOnSuccess() throws Exception {
		String output = pause(false, "3");
		Path fragment = Files.writeString(Path.of(output + "-Frag3"), "saved");
		work.capture(new Transfer(false) {
			@Override
			public boolean keepsFragments() {
				return true;
			}
		});
		work.cleanupAfterSuccess();
		assertTrue(Files.exists(fragment));
	}

	@Test
	public void splitHttpPartialWithoutJournalIsResumedOnlyIfUnambiguous() throws Exception {
		String output = work.prepare(target(), Map.of());
		Files.writeString(Path.of(output + ".f137.mp4"), "video");
		Files.writeString(Path.of(output + ".f140.m4a.part"), "audio");
		Transfer transfer = new Transfer(true);
		work.capture(transfer);
		assertEquals(output, work.prepare(target(), Map.of()));
		work.configure(transfer);
		assertEquals(5, transfer.bytes);
		Files.writeString(Path.of(output + ".f141.m4a.part"), "another");
		work.capture(transfer);
		assertNotEquals(output, work.prepare(target(), Map.of()));
	}

	@Test
	public void lockedEmptyStubDoesNotHideSplitPartial() throws Exception {
		org.junit.Assume.assumeTrue(java.io.File.separatorChar == '\\');
		String output = work.prepare(target(), Map.of());
		Path stub = Files.createFile(Path.of(output));
		Files.writeString(Path.of(output + ".f137.mp4"), "video");
		Files.writeString(Path.of(output + ".f140.m4a.part"), "audio");
		try (var channel = java.nio.channels.FileChannel.open(stub, java.nio.file.StandardOpenOption.READ,
				com.sun.nio.file.ExtendedOpenOption.NOSHARE_DELETE)) {
			work.capture(new Transfer(true));
			assertTrue(Files.exists(stub));
			assertEquals(output, work.prepare(target(), Map.of()));
			Transfer transfer = new Transfer(true);
			work.configure(transfer);
			assertEquals(5, transfer.bytes);
		}
		Files.delete(stub);
		assertEquals(output, work.prepare(target(), Map.of()));
		Files.writeString(stub, "replacement");
		assertNotEquals(output, work.prepare(target(), Map.of()));
		assertEquals("replacement", Files.readString(stub));
	}

	@Test
	public void stoppedAttemptDropsEmptyDebrisWithoutTouchingOtherWork() throws Exception {
		String output = work.prepare(target(), Map.of());
		String active = new DownloadWork().prepare(target(), Map.of());
		Path live = Files.createFile(Path.of(active));
		Path foreign = Files.createFile(Path.of(target() + ".tmp"));
		Path empty = Files.createFile(Path.of(output));
		Path mux = Files.createFile(Path.of(output + ".temp.mp4"));
		Path other = Files.createFile(Path.of(output + ".notes"));
		Path partial = Files.writeString(Path.of(output + ".part"), "saved");
		Path complete = Files.writeString(Path.of(output + ".mp4"), "unpublished");
		Path destination = Files.writeString(Path.of(target()), "keep");
		work.capture(new Transfer(true));
		assertFalse(Files.exists(empty));
		assertFalse(Files.exists(mux));
		for (var kept : List.of(live, foreign, other)) {
			assertTrue(Files.exists(kept));
		}
		assertEquals("unpublished", Files.readString(complete));
		assertEquals("keep", Files.readString(destination));
		assertEquals("saved", Files.readString(partial));
		assertEquals(output, work.prepare(target(), Map.of()));
	}

	@Test
	public void emptyNoPartTrackAndNonemptyMuxSurviveStop() throws Exception {
		String output = work.prepare(target(), Map.of());
		Path data = Files.createFile(Path.of(output));
		Path journal = Files.writeString(Path.of(output + ".ytdl"), "{}");
		Path mux = Files.writeString(Path.of(output + ".temp.mkv"), "only copy");
		work.capture(new Transfer(false));
		assertTrue(Files.exists(data));
		assertTrue(Files.exists(journal));
		assertEquals("only copy", Files.readString(mux));
	}

	@Test
	public void discardIncludesOwnedMuxAndSubtitleFilesOnly() throws Exception {
		String output = pause(true, "2");
		var mux = Files.writeString(Path.of(output + ".temp.mp4"), "mux");
		var text = Files.writeString(Path.of(output + ".fr.vtt.part"), "text");
		var other = Files.writeString(Path.of(output + ".fr.notes"), "other");
		work.capture(new Transfer(true));
		work.discard();
		assertFalse(Files.exists(mux));
		assertFalse(Files.exists(text));
		assertTrue(Files.exists(other));
	}

	@Test
	public void subtitlesFollowMediaWithoutReplacingAnExistingFile() throws Exception {
		String output = work.prepare(target(), Map.of());
		var text = Files.writeString(Path.of(output + ".fr.srt"), "text");
		work.publishSubtitles();
		assertFalse(Files.exists(text));
		assertEquals("text", Files.readString(Path.of(target()).resolveSibling("show.fr.srt")));
		Files.writeString(text, "new");
		Files.writeString(Path.of(output + ".en.vtt"), "second");
		assertThrows(java.nio.file.FileAlreadyExistsException.class, work::publishSubtitles);
		assertEquals("second", Files.readString(Path.of(target()).resolveSibling("show.en.vtt")));
		assertEquals("text", Files.readString(Path.of(target()).resolveSibling("show.fr.srt")));
	}

	@Test
	public void outageMayCreateEmptyAudioJournalAfterVideoFailure() throws Exception {
		for (boolean part : new boolean[] {true, false}) {
			String output = work.prepare(target(), Map.of());
			String video = output + ".fhls-3548.mp4";
			String audio = output + ".fdash-audio_fre=192000.m4a";
			Files.writeString(Path.of(video + (part ? ".part" : "")), "video");
			Files.writeString(Path.of(video + ".ytdl"), "{\"downloader\":{\"current_fragment\":{\"index\":6}}}");
			Files.writeString(Path.of(audio + (part ? ".part" : "")), "");
			Files.writeString(Path.of(audio + ".ytdl"), "{\"downloader\":{\"current_fragment\":{\"index\":0}}}");
			work.capture(new Transfer(part));
			assertEquals("fragments:6", work.pauseInfo());
			assertEquals(output, work.prepare(target(), Map.of()));
			work.discard();
			assertFalse(Files.exists(Path.of(audio + ".ytdl")));
		}
	}

	@Test
	public void unexpectedOutputAfterPauseIsNeitherPublishedNorDiscarded() throws Exception {
		String original = pause(true, "3");
		Path foreign = Files.writeString(Path.of(original), "foreign");
		assertNotEquals(original, work.prepare(target(), Map.of()));
		work.discard();
		assertEquals("foreign", Files.readString(foreign));
	}
}
