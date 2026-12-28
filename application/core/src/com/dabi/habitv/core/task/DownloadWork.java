package com.dabi.habitv.core.task;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import com.dabi.habitv.api.plugin.holder.ProcessHolder;
import com.dabi.habitv.api.plugin.holder.ResumableProcess;
import com.dabi.habitv.framework.plugin.utils.DownloadOutputResolver;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Owned by one episode reservation. Access only before launch or after process exit. */
public final class DownloadWork {
	private static final ObjectMapper JSON = new ObjectMapper();
	private static final String STREAM = "[.]f[\\p{L}\\p{N}_=-]+";
	private static final String EXTENSION = "[.](?:mp4|m4a|mkv|mov|webm|mp3|opus|aac|ogg|flac|wav|wma)";
	private static final Pattern SUBTITLE = Pattern.compile(
			"[.]tmp(?:[.][\\p{L}\\p{N}_-]+)?[.](?:srt|vtt|ass|ttml|lrc|srv[123]|json3)");
	private static final Pattern MUX = Pattern.compile("[.]tmp[.]temp" + EXTENSION);
	private static final Pattern PRODUCT = Pattern.compile(
			"(?:" + STREAM + ")?[.]tmp(?:" + STREAM + ")?(?:" + EXTENSION + ")?"
			+ "(?:[.]part|[.]ytdl|(?:[.]part)?-Frag\\d+(?:[.]part)?)?");

	record Stamp(long size, FileTime modified, Object key, String content) {
		void deleteVerified(Path file) throws IOException {
			// A later entry in the batch may have taken a long time to hash.
			// Recheck this path immediately before removal, without following links.
			var current = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
			if (!current.isRegularFile() || size != current.size() || !modified.equals(current.lastModifiedTime())
					|| (key == null ? !equals(read(file)) : !key.equals(current.fileKey()))) {
				throw new IOException("Temporary file changed since pause");
			}
			Files.delete(file);
		}

		static Stamp read(Path file) throws IOException {
			var attrs = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
			if (!attrs.isRegularFile()) {
				throw new IOException("Unexpected temporary file type");
			}
			return new Stamp(attrs.size(), attrs.lastModifiedTime(), attrs.fileKey(), PausedTransfers.contentDigest(file));
		}
	}

	private final Map<Path, Stamp> owned = new HashMap<>();
	private final Map<Path, Stamp> superseded = new HashMap<>();
	private String destination;
	private String output;
	private Map<String, String> settings;
	private boolean partFiles;
	private boolean keepFragments;
	private Path splitTrack;
	private boolean resumable;
	private int fragments;
	private long bytes;
	private List<Integer> exportPath;
	private String restoredSettings;
	private Runnable resumeAccepted;

	public boolean needsResumeValidation() {
		return resumable && exportPath == null;
	}

	public void onResumeAccepted(Runnable action) {
		resumeAccepted = action;
	}
	private String exportTarget;
	private String exportPlan;

	void bindExport(String target, Object plan) throws IOException {
		exportTarget = PausedTransfers.digest(target);
		exportPlan = PausedTransfers.digest(plan);
	}

	public boolean matchesExport(String target, Object plan) throws IOException {
		return PausedTransfers.digest(target).equals(exportTarget) && PausedTransfers.digest(plan).equals(exportPlan);
	}

	public static DownloadWork unverified() {
		DownloadWork work = new DownloadWork();
		work.restoredSettings = "";
		return work;
	}

	void exportAt(List<Integer> path) {
		exportPath = List.copyOf(path);
	}

	public List<Integer> exportPath() {
		return exportPath;
	}

	String prepare(String target, Map<String, String> parameters) throws IOException {
		if (restoredSettings != null) {
			if (!target.equals(destination) || !restoredSettings.equals(PausedTransfers.digest(new java.util.TreeMap<>(parameters)))
					|| !resumable || !unchanged()) {
				throw new IOException("Paused transfer changed. Remove it before starting a new download.");
			}
			settings = new HashMap<>(parameters);
			restoredSettings = null;
		}
		if (target.equals(destination) && parameters.equals(settings) && resumable && unchanged()) {
			return output;
		}
		superseded.putAll(owned);
		owned.clear();
		destination = target;
		settings = new HashMap<>(parameters);
		resumable = false;
		splitTrack = null;
		fragments = 0;
		bytes = 0;
		// Isolate all generated artifacts, including split streams and fragment files.
		output = DownloadOutputResolver.workPath(target);
		return output;
	}

	void configure(ProcessHolder holder) throws IOException {
		if (resumable) {
			if (!(holder instanceof ResumableProcess process) || !process.allowsResume()
					|| (splitTrack == null && process.usesPartFiles() != partFiles)) {
				throw new IOException("The download mode changed. Remove the paused transfer before restarting.");
			}
			// With --no-part yt-dlp re-fetches even a completed sibling. Mark only
			// the incomplete track as partial before resuming the split download.
			if (splitTrack != null) {
				if (!process.usesPartFiles() && !process.enablePartFilesForResume()) {
					throw new IOException("Cannot safely resume a split download");
				}
				if (!partFiles) {
					Path partial = Path.of(splitTrack + ".part");
					Files.move(splitTrack, partial);
					owned.put(partial, owned.remove(splitTrack));
					partFiles = true;
					// The next fragment can already be partially received. Move
					// it to the new downloader's partial filename, never mark it complete.
					String suffix = "-Frag" + (fragments + 1);
					Path next = Path.of(splitTrack + suffix);
					Path nextPartial = Path.of(partial + suffix + ".part");
					if (owned.containsKey(next) && !keepFragments && !Files.exists(nextPartial)) {
						Files.move(next, nextPartial);
						owned.put(nextPartial, owned.remove(next));
					}
				}
			}
			process.resumeFrom(fragments, bytes);
		}
		if (resumeAccepted != null) {
			resumeAccepted.run();
			resumeAccepted = null;
		}
	}

	void capture(ProcessHolder holder) throws IOException {
		resumable = false;
		splitTrack = null;
		fragments = 0;
		bytes = 0;
		final Path work = Path.of(output).toAbsolutePath();
		Map<Path, Stamp> snapshot = inventory(work);
		try {
			cleanStoppedAttempt(work, snapshot);
		} catch (IOException cleanupFailure) {
			// A locked empty file must not invalidate an unrelated checkpoint.
			// Recheck ownership without adopting changed or newly created files.
			snapshot.keySet().removeIf(path -> Files.notExists(path, LinkOption.NOFOLLOW_LINKS));
			if (!snapshot.equals(inventory(work))) {
				throw cleanupFailure;
			}
		}
		owned.clear();
		owned.putAll(snapshot);
		if (!(holder instanceof ResumableProcess process) || !process.allowsResume()) {
			return;
		}
		partFiles = process.usesPartFiles();
		keepFragments = process.keepsFragments();
		// A split HLS download checkpoints the current video or audio track.
		// Reuse the output template so yt-dlp can also find a finished sibling.
		final List<Path> checkpoints = new ArrayList<>();
		for (Path file : owned.keySet()) {
			if (!file.toString().endsWith(".ytdl")) {
				continue;
			}
			// After a transport error yt-dlp may still initialize the next
			// stream. Ignore only a verified empty track with a zero journal.
			Path track = journalTrack(file);
			Stamp data = owned.get(partFiles ? Path.of(track + ".part") : track);
			if (data != null && data.size() == 0 && fragmentIndex(file) == 0) {
				continue;
			}
			checkpoints.add(file);
		}
		if (checkpoints.size() > 1) {
			return;
		}
		final Path state;
		if (checkpoints.isEmpty()) {
			Path partial = singleHttpPartial(work, owned);
			if (!partFiles || partial == null) {
				return;
			}
			state = Path.of(partialTrack(partial) + ".ytdl");
		} else {
			state = checkpoints.getFirst();
		}
		final Path track = journalTrack(state);
		if (!track.equals(work) && ((owned.containsKey(work) && !isEmptyStub(work, owned))
				|| owned.containsKey(Path.of(work + ".mp4")))) {
			return;
		}
		final Path data = partFiles ? Path.of(track + ".part") : track;
		final Stamp partial = owned.get(data);
		if (partial == null || partial.size() == 0 || (partFiles && owned.containsKey(track))) {
			return;
		}
		if (owned.containsKey(state)) {
			int saved = fragmentIndex(state);
			if (saved <= 0) {
				return;
			}
			fragments = saved;
		} else if (!partFiles) {
			// A bare work file may be an abandoned mux. Never publish it as a download.
			return;
		}
		if (!track.equals(work) && owned.keySet().stream().anyMatch(path ->
				!path.equals(track) && path.toString().startsWith(work + ".f")
						&& path.toString().matches(".*" + EXTENSION) && owned.get(path).size() > 0)) {
			splitTrack = track;
		}
		bytes = partial.size();
		resumable = true;
	}

	// Progressive HTTP has no journal. Ignore fragments and subtitle parts.
	private static Path singleHttpPartial(Path work, Map<Path, Stamp> files) {
		String prefix = workPrefix(work);
		var matches = files.keySet().stream().filter(path -> {
			String suffix = path.getFileName().toString().substring(prefix.length());
			return suffix.endsWith(".part") && !suffix.contains("-Frag") && PRODUCT.matcher(suffix).matches();
		}).limit(2).toList();
		return matches.size() == 1 ? matches.getFirst() : null;
	}

	private static Path partialTrack(Path partial) {
		String name = partial.toString();
		return Path.of(name.substring(0, name.length() - ".part".length()));
	}

	private static Path journalTrack(Path state) {
		String name = state.toString();
		return Path.of(name.substring(0, name.length() - ".ytdl".length()));
	}

	private int fragmentIndex(Path state) throws IOException {
		if (owned.get(state).size() > 65536) {
			return -1;
		}
		var root = JSON.readTree(state.toFile());
		if (root == null) {
			return -1;
		}
		var index = root.path("downloader").path("current_fragment").path("index");
		return index.isIntegralNumber() && index.canConvertToInt() ? index.intValue() : -1;
	}

	private static String workPrefix(Path work) {
		String name = work.getFileName().toString();
		return name.substring(0, name.length() - DownloadOutputResolver.TMP_SUFFIX.length());
	}

	private static Map<Path, Stamp> inventory(Path work) throws IOException {
		String prefix = workPrefix(work);
		Map<Path, Stamp> snapshot = new HashMap<>();
		try (var files = Files.newDirectoryStream(work.getParent(),
				path -> path.getFileName().toString().startsWith(prefix))) {
			for (Path file : files) {
				String base = file.getFileName().toString();
				String suffix = base.substring(prefix.length());
				if (PRODUCT.matcher(suffix).matches() || MUX.matcher(suffix).matches()
						|| SUBTITLE.matcher(suffix).matches()
						|| (suffix.endsWith(".part") && SUBTITLE.matcher(suffix.substring(0, suffix.length() - 5)).matches())) {
					snapshot.put(file, Stamp.read(file));
				}
			}
		}
		return snapshot;
	}

	// Only after process exit. Never scan legacy names or another attempt's UUID.
	private static void cleanStoppedAttempt(Path work, Map<Path, Stamp> snapshot) throws IOException {
		String prefix = workPrefix(work);
		Map<Path, Stamp> debris = new HashMap<>();
		for (var entry : snapshot.entrySet()) {
			Path file = entry.getKey();
			String suffix = file.getFileName().toString().substring(prefix.length());
			// A nonempty product may be the only copy left after a failed publish.
			// A bare work file with a journal may still belong to a no-part transfer.
			boolean emptyStub = file.equals(work) && isEmptyStub(work, snapshot);
			if (entry.getValue().size() == 0 && (emptyStub || MUX.matcher(suffix).matches())) {
				debris.put(file, entry.getValue());
			}
		}
		deleteUnchanged(debris);
		snapshot.keySet().removeAll(debris.keySet());
	}

	private static boolean isEmptyStub(Path work, Map<Path, Stamp> files) {
		Stamp stamp = files.get(work);
		return stamp != null && stamp.size() == 0 && !files.containsKey(Path.of(work + ".ytdl"));
	}

	private boolean unchanged() throws IOException {
		// An unexpected new output could cause yt-dlp to skip the transfer.
		// Compare without adopting any files added after the pause.
		Path work = Path.of(output).toAbsolutePath();
		var current = inventory(work);
		// A locked empty stub can disappear once the original handle closes.
		// Keep comparing its stamp while present. Never adopt a replacement.
		if (isEmptyStub(work, owned) && !current.containsKey(work) && Files.notExists(work, LinkOption.NOFOLLOW_LINKS)) {
			owned.remove(work);
		}
		return owned.equals(current);
	}

	record Checkpoint(String target, String token, String settings, String inventory, boolean parts,
			boolean keep, String split, int fragments, long bytes, List<Integer> export, String inventoryWithoutStub) { }

	private static String fingerprint(Map<Path, Stamp> files) throws IOException {
		var entries = new java.util.TreeMap<String, String>();
		for (var entry : files.entrySet()) {
			entries.put(entry.getKey().getFileName().toString(), entry.getValue().toString());
		}
		return PausedTransfers.digest(entries);
	}

	Checkpoint checkpoint() throws IOException {
		if (output == null || !resumable || exportPath != null || !unchanged()) {
			// A paused item is still on hold even if no fragment can be reused.
			String hold = output == null && restoredSettings == null && exportPath == null ? "queued" : "unverified";
			return new Checkpoint(null, hold, null, null, false, false, null, 0, 0, exportPath, null);
		}
		String token = output.substring(destination.length() + 1,
				output.length() - DownloadOutputResolver.TMP_SUFFIX.length());
		// A locked empty stub may disappear after shutdown. All other stamps must still match.
		Path base = Path.of(output).toAbsolutePath();
		String withoutStub = null;
		if (isEmptyStub(base, owned)) {
			var remaining = new HashMap<>(owned);
			remaining.remove(base);
			withoutStub = fingerprint(remaining);
		}
		return new Checkpoint(PausedTransfers.digest(destination), token,
				restoredSettings != null ? restoredSettings : PausedTransfers.digest(new java.util.TreeMap<>(settings)),
				fingerprint(owned), partFiles, keepFragments,
				splitTrack == null ? null : PausedTransfers.digest(splitTrack.toString()), fragments, bytes, null, withoutStub);
	}

	static DownloadWork restore(String target, Checkpoint state) throws IOException {
		if (state.export() != null) {
			DownloadWork work = new DownloadWork();
			work.exportAt(state.export());
			work.exportTarget = state.target();
			work.exportPlan = state.settings();
			return work;
		}
		if ("queued".equals(state.token())) {
			return new DownloadWork();
		}
		if ("unverified".equals(state.token())) {
			return unverified();
		}
		if (!PausedTransfers.digest(target).equals(state.target()) || state.token() == null
				|| !java.util.UUID.fromString(state.token()).toString().equals(state.token())
				|| state.settings() == null || state.bytes() <= 0 || state.fragments() < 0) {
			throw new IOException("Paused download no longer matches destination");
		}
		DownloadWork work = new DownloadWork();
		work.destination = target;
		work.output = target + "." + state.token() + DownloadOutputResolver.TMP_SUFFIX;
		Path base = Path.of(work.output).toAbsolutePath();
		var files = inventory(base);
		String actual = fingerprint(files);
		boolean stubRemoved = actual.equals(state.inventoryWithoutStub()) && !files.containsKey(base)
				&& Files.notExists(base, LinkOption.NOFOLLOW_LINKS);
		if (files.isEmpty() || (!actual.equals(state.inventory()) && !stubRemoved)) {
			throw new IOException("Paused download files changed");
		}
		work.owned.putAll(files);
		if (state.split() != null) {
			if (state.parts() && state.fragments() == 0) {
				Path partial = singleHttpPartial(Path.of(work.output), files);
				if (partial != null && files.get(partial).size() == state.bytes()) {
					Path track = partialTrack(partial);
					if (PausedTransfers.digest(track.toString()).equals(state.split())) {
						work.splitTrack = track;
					}
				}
			} else {
				for (Path path : files.keySet()) {
					if (path.toString().endsWith(".ytdl")) {
						Path track = journalTrack(path);
						if (PausedTransfers.digest(track.toString()).equals(state.split())) {
							work.splitTrack = track;
						}
					}
				}
			}
			if (work.splitTrack == null) {
				throw new IOException("Paused stream not found");
			}
		}
		work.restoredSettings = state.settings();
		work.partFiles = state.parts();
		work.keepFragments = state.keep();
		work.bytes = state.bytes();
		work.fragments = state.fragments();
		work.resumable = true;
		return work;
	}

	public String pauseInfo() {
		if ("".equals(restoredSettings)) {
			return "unverified";
		}
		if (exportPath != null) {
			return "";
		}
		if (fragments > 0) {
			return "fragments:" + fragments;
		}
		return resumable ? "bytes:" + bytes : owned.isEmpty() ? "" : "restart";
	}

	void publishSubtitles() throws IOException {
		if (output == null) {
			return;
		}
		Path work = Path.of(output).toAbsolutePath();
		Path media = Path.of(destination).toAbsolutePath();
		String name = work.getFileName().toString();
		String prefix = workPrefix(work);
		String stem = media.getFileName().toString();
		int dot = stem.lastIndexOf('.');
		if (dot > 0) {
			stem = stem.substring(0, dot);
		}
		IOException failure = null;
		try (var children = Files.newDirectoryStream(work.getParent())) {
			for (Path file : children) {
				String source = file.getFileName().toString();
				if (source.startsWith(name) && SUBTITLE.matcher(source.substring(prefix.length())).matches()
						&& Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
					// Never overwrite an existing personal subtitle.
					try {
						com.dabi.habitv.core.fs.FinishedMediaPublisher.publishFile(file,
								media.resolveSibling(stem + source.substring(name.length())));
					} catch (IOException e) {
						if (failure == null) {
							failure = e;
						} else {
							failure.addSuppressed(e);
						}
					}
				}
			}
		}
		if (failure != null) {
			throw failure;
		}
	}

	void cleanupAfterSuccess() throws IOException {
		// A stop can occur between checkpointing a fragment and deleting it.
		// yt-dlp skips that fragment on resume, leaving the old file behind.
		if (!keepFragments) {
			owned.forEach((path, stamp) -> {
				if (path.getFileName().toString().matches(".*-Frag[0-9]+(?:[.]part)?")) {
					superseded.put(path, stamp);
				}
			});
		}
		deleteUnchanged(superseded);
		superseded.clear();
	}

	public void discard() throws IOException {
		var all = new HashMap<>(superseded);
		all.putAll(owned);
		deleteUnchanged(all);
		superseded.clear();
		owned.clear();
		resumable = false;
	}

	private static void deleteUnchanged(Map<Path, Stamp> files) throws IOException {
		final List<Path> present = new ArrayList<>();
		for (var entry : files.entrySet()) {
			final Path file = entry.getKey();
			if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
				if (!entry.getValue().equals(Stamp.read(file))) {
					throw new IOException("Temporary file changed since pause");
				}
				present.add(file);
			}
		}
		for (Path file : present) {
			files.get(file).deleteVerified(file);
		}
	}
}
