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
import java.util.List;

import com.dabi.habitv.api.plugin.dto.ExportDTO;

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
		String id = episode.hasEpisodeId() ? episode.getEpisodeId() : null;
		String name = id == null ? episode.getEpisodeName() : null;
		return directory.resolve(digest(new String[]{episode.getPlugin(), episode.getCategoryId(), id, name}) + ".json");
	}

	public void save(EpisodeIdentity episode, DownloadWork work) throws IOException {
		save(episode, work, null, List.of());
	}

	public void save(EpisodeIdentity episode, DownloadWork work, String target, List<ExportDTO> plan) throws IOException {
		DownloadWork.Checkpoint state = work.checkpoint();
		if (state.export() != null) {
			if (target == null) {
				throw new IOException("Missing export target");
			}
			work.bindExport(target, plan);
			state = new DownloadWork.Checkpoint(digest(target), "export", digest(plan), null,
					false, false, null, 0, 0, state.export(), null);
		}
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
		return load(episode, target, List.of());
	}

	public DownloadWork load(EpisodeIdentity episode, String target, List<ExportDTO> plan) throws IOException {
		Path path = file(episode);
		if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > 4096) {
			throw new IOException("Invalid pause record");
		}
		var state = JSON.readValue(Files.readAllBytes(path), DownloadWork.Checkpoint.class);
		if (state.export() != null || "export".equals(state.token())) {
			if (!"export".equals(state.token()) || state.export() == null || state.export().isEmpty()
					|| !digest(target).equals(state.target()) || !digest(plan).equals(state.settings())) {
				throw new IOException("Export destination or steps changed");
			}
			for (int depth = 0; depth < state.export().size(); depth++) {
				Integer index = state.export().get(depth);
				// The last cursor may point just past the final completed command.
				if (index == null || index < 0 || plan == null || index > plan.size()
						|| (index == plan.size() && depth + 1 < state.export().size())) {
					throw new IOException("Invalid export position");
				}
				if (depth + 1 < state.export().size()) {
					plan = plan.get(index).getExporter();
				}
			}
		}
		return DownloadWork.restore(target, state);
	}

	public void forget(EpisodeIdentity episode) throws IOException {
		if (contains(episode)) {
			Files.deleteIfExists(file(episode));
		}
	}
}
