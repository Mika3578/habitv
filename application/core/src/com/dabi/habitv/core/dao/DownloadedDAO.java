package com.dabi.habitv.core.dao;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

import org.apache.log4j.Logger;

import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.exception.TechnicalException;
import com.dabi.habitv.core.config.HabitTvConf;
import com.dabi.habitv.utils.FileUtils;

public class DownloadedDAO {

	private static final Logger LOG = Logger.getLogger(DownloadedDAO.class);
	private static final String EPISODE_KEY_PREFIX = "episode-key|";

	private final String indexDir;

	private boolean indexExist;

	private boolean manualIndexExist;

	private CategoryDTO category;

	public DownloadedDAO(final CategoryDTO category, final String indexDir) {
		super();
		if (category == null) {
			throw new TechnicalException(
					"Cannot build downloaded index without a category");
		}
		if (indexDir == null || indexDir.trim().isEmpty()) {
			throw new TechnicalException("Cannot build downloaded index without an index directory");
		}
		this.indexDir = indexDir;
		this.category = category;
		final File indexDirectory = new File(indexDir);
		if (indexDirectory.exists()) {
			indexExist = new File(getFileIndex()).exists();
			manualIndexExist = new File(getManualFileIndex()).exists();
		} else {
			indexExist = false;
			manualIndexExist = false;
			if (!indexDirectory.mkdir()) {
				throw new TechnicalException("Folder can't be created"
						+ indexDirectory.getAbsolutePath());
			}
		}
	}

	private String getFileIndex() {
		return getFileIndex(indexDir, category);
	}

	public static String getFileIndex(String indexDir, CategoryDTO category) {
		return indexDir + "/" + buildIndexFileName(category, ".index");
	}

	private String getManualFileIndex() {
		return indexDir + "/" + buildIndexFileName(category, "_manual.index");
	}

	private String getLegacyFileIndex() {
		return indexDir + "/" + buildLegacyIndexFileName(".index");
	}

	private String getLegacyManualFileIndex() {
		return indexDir + "/" + buildLegacyIndexFileName("_manual.index");
	}

	private String buildLegacyIndexFileName(final String suffix) {
		return FileUtils.sanitizeFilename(category.getPlugin() + "_"
				+ category.getName() + suffix);
	}

	private static String buildIndexFileName(final CategoryDTO category,
			final String suffix) {
		final String plugin = category.getPlugin();
		final String name = category.getName();
		final String id = category.getId();
		final String categoryIdentity = plugin + "|" + id;
		final String identityHash = Integer
				.toHexString(categoryIdentity.hashCode());
		return FileUtils
				.sanitizeFilename(plugin + "_" + name + "_" + identityHash + suffix);
	}

	public Set<String> findDownloadedFiles() {
		Set<String> dlFiles = readFile(getFileIndex());
		dlFiles.addAll(readFile(getLegacyFileIndex()));
		dlFiles.addAll(readFile(getManualFileIndex()));
		dlFiles.addAll(readFile(getLegacyManualFileIndex()));
		// A category can be renamed while retaining the same provider ID.
		// Only import scoped keys, never bare titles from a different index.
		final String scope = EPISODE_KEY_PREFIX + normalize(category.getPlugin()) + "|" + normalize(category.getId()) + "|";
		final String suffix = "_" + Integer.toHexString((category.getPlugin() + "|" + category.getId()).hashCode());
		final File[] others = new File(indexDir).listFiles((dir, name) ->
				name.endsWith(suffix + ".index") || name.endsWith(suffix + "_manual.index"));
		if (others != null) {
			for (File file : others) {
				if (file.isFile() && !java.nio.file.Files.isSymbolicLink(file.toPath())
						&& !file.equals(new File(getFileIndex())) && !file.equals(new File(getManualFileIndex()))) {
					for (String key : readFile(file.getPath())) {
						if (key.startsWith(scope) || key.startsWith(stableKey(normalize(category.getPlugin()),
								normalize(category.getId()), ""))) {
							dlFiles.add(key);
							if (file.getName().endsWith(suffix + ".index")) {
								indexExist = true;
							}
						}
					}
				}
			}
		}
		// Keep the historical on-disk format readable by older clients.
		Set<String> identities = new LinkedHashSet<>();
		for (String key : dlFiles) {
			if (key.startsWith(scope)) {
				// Ambiguous pre-existing records are safe only for exact matching.
				int delimiter = key.indexOf('|', scope.length());
				if (delimiter > scope.length() && delimiter == key.lastIndexOf('|')) {
					identities.add(stableKey(normalize(category.getPlugin()), normalize(category.getId()),
							key.substring(scope.length(), delimiter)));
				}
			}
		}
		dlFiles.addAll(identities);
		return dlFiles;
	}

	private static String stableKey(String plugin, String categoryId, String id) {
		return "episode-id|" + plugin + "|" + categoryId + "|" + id;
	}

	public static String buildEpisodeKey(final EpisodeDTO episode) {
		if (episode == null || episode.getCategory() == null) {
			return null;
		}
		final CategoryDTO category = episode.getCategory();
		return EPISODE_KEY_PREFIX + normalize(category.getPlugin()) + "|"
				+ normalize(category.getId()) + "|" + normalize(episode.getId())
				+ "|" + normalize(episode.getName());
	}

	public static boolean containsEpisode(final Set<String> downloadedEntries,
			final EpisodeDTO episode) {
		final String episodeKey = buildEpisodeKey(episode);
		if (episodeKey == null || downloadedEntries == null) {
			return false;
		}
		if (downloadedEntries.contains(episodeKey)) {
			return true;
		}
		String id = normalize(episode.getId());
		return !id.isBlank() && downloadedEntries.contains(stableKey(normalize(episode.getCategory().getPlugin()),
				normalize(episode.getCategory().getId()), id));
	}

	public static boolean containsEpisodeOrLegacyName(
			final Set<String> downloadedEntries, final EpisodeDTO episode) {
		if (containsEpisode(downloadedEntries, episode)) {
			return true;
		}
		return downloadedEntries != null && episode != null
				&& downloadedEntries.contains(episode.getName());
	}

	private Set<String> readFile(String file) {
		BufferedReader lecteurAvecBuffer = null;
		String ligne;

		final Set<String> fileList = new LinkedHashSet<>();
		try {

			lecteurAvecBuffer = new BufferedReader(new InputStreamReader(
					new FileInputStream(file), HabitTvConf.ENCODING));
			while ((ligne = lecteurAvecBuffer.readLine()) != null) {
				fileList.add(ligne);
			}
		} catch (final FileNotFoundException exc) {
			// will return empty
			LOG.debug("", exc);
		} catch (final IOException e) {
			throw new TechnicalException(e);
		} finally {
			if (lecteurAvecBuffer != null) {
				try {
					lecteurAvecBuffer.close();
				} catch (final IOException e) {
					throw new TechnicalException(e);
				}
			}
		}
		return fileList;
	}

	public synchronized void addDownloadedFiles(boolean manual,
			final EpisodeDTO... episodes) {
		String file;
		if (manual) {
			if (isIndexCreated()) {
				file = getFileIndex();
			} else {
				file = getManualFileIndex();
			}
		} else {
			if (!isIndexCreated() && isManualIndexCreated()) {
				addToFile(getFileIndex(), readFile(getManualFileIndex()));
				initManualIndex();
			}
			file = getFileIndex();
		}
		addToFile(file, episodes);
	}

	private void addToFile(String file, final EpisodeDTO... episodes) {
		Collection<String> toAddList = convertEpisodesToNameList(episodes);
		addToFile(file, toAddList);
	}

	private void addToFile(String file, Collection<String> toAddList) {
		PrintWriter writer;
		try {
			writer = new PrintWriter(new OutputStreamWriter(
					new FileOutputStream(file, true), HabitTvConf.ENCODING));
			for (final String toAdd : toAddList) {
				writer.println(toAdd);
			}
			writer.close();
			if (writer.checkError()) {
				throw new TechnicalException("Unable to persist episode history");
			}
		} catch (final IOException e) {
			throw new TechnicalException(e);
		}
	}

	private Collection<String> convertEpisodesToNameList(
			final EpisodeDTO... episodes) {
		Collection<String> toAddList = new ArrayList<>(episodes.length);
		for (EpisodeDTO episodeDTO : episodes) {
			final String episodeKey = buildEpisodeKey(episodeDTO);
			if (episodeKey != null) {
				toAddList.add(episodeKey);
				// Retain the old record and add an unambiguous ID for delimited fields.
				String id = normalize(episodeDTO.getId());
				if (!id.isBlank() && (id.contains("|") || normalize(episodeDTO.getName()).contains("|"))) {
					toAddList.add(stableKey(normalize(category.getPlugin()), normalize(category.getId()), id));
				}
			}
		}
		return toAddList;
	}

	private static String normalize(final String value) {
		return value == null ? "" : value.replace('\n', ' ').replace('\r', ' ')
				.trim();
	}

	public boolean isIndexCreated() {
		return indexExist;
	}

	public boolean isManualIndexCreated() {
		return manualIndexExist;
	}

	void initIndex() {
		final String fileIndex = getFileIndex();
		(new File(fileIndex)).delete();
		(new File(getLegacyFileIndex())).delete();
		LOG.info("réinitialisation de l'index " + fileIndex);
		indexExist = false;
	}

	void initManualIndex() {
		final String fileIndex = getManualFileIndex();
		(new File(fileIndex)).delete();
		(new File(getLegacyManualFileIndex())).delete();
		LOG.info("réinitialisation de l'index " + fileIndex);
		manualIndexExist = false;
	}
}
