package com.dabi.habitv.core.task;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import com.fasterxml.jackson.databind.ObjectMapper;

/** Match fresh provider metadata. Never serialize episode URLs, credentials or command lines. */
public final class PausedTransfers {
	private static final ObjectMapper JSON = new ObjectMapper();
	private final Path directory;

	public PausedTransfers(String indexDir) {
		directory = Path.of(indexDir, ".habitv-paused");
	}

	static String digest(Object value) throws IOException {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(JSON.writeValueAsBytes(value)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	static String contentDigest(Path file) throws IOException {
		try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			new java.security.DigestInputStream(input, digest).transferTo(java.io.OutputStream.nullOutputStream());
			return HexFormat.of().formatHex(digest.digest());
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private Path file(EpisodeIdentity episode) throws IOException {
		if (Files.isSymbolicLink(directory)) {
			throw new IOException("Invalid pause directory");
		}
		String id = episode.getEpisodeId();
		String name = id == null || id.isBlank() ? episode.getEpisodeName() : null;
		return directory.resolve(digest(new String[]{episode.getPlugin(), episode.getCategoryId(), id, name}) + ".json");
	}

	public void save(EpisodeIdentity episode, DownloadWork work) throws IOException {
		DownloadWork.Checkpoint state = work.checkpoint();
		Path path = file(episode);
		Files.createDirectories(directory);
		Path temp = Files.createTempFile(directory, "pause-", ".pending");
		try {
			Files.write(temp, JSON.writeValueAsBytes(state), StandardOpenOption.WRITE, StandardOpenOption.SYNC);
			Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		} finally {
			Files.deleteIfExists(temp);
		}
	}

	public boolean contains(EpisodeIdentity episode) throws IOException {
		return Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)
				&& Files.isRegularFile(file(episode), LinkOption.NOFOLLOW_LINKS);
	}

	public DownloadWork load(EpisodeIdentity episode, String target) throws IOException {
		Path path = file(episode);
		if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > 4096) {
			throw new IOException("Invalid pause record");
		}
		return DownloadWork.restore(target, JSON.readValue(Files.readAllBytes(path), DownloadWork.Checkpoint.class));
	}

	public void forget(EpisodeIdentity episode) throws IOException {
		if (contains(episode)) {
			Files.deleteIfExists(file(episode));
		}
	}
}
