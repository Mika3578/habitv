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
import java.util.HashSet;
import java.util.Set;

import org.apache.log4j.Logger;

import com.dabi.habitv.api.plugin.exception.TechnicalException;
import com.dabi.habitv.core.config.HabitTvConf;
import com.dabi.habitv.framework.FrameworkConf;

public class DlErrorDAO {

	private static final Logger LOG = Logger.getLogger(DlErrorDAO.class);

	private final String errorFile;

	public DlErrorDAO() {
		this(FrameworkConf.ERROR_FILE);
	}

	DlErrorDAO(final String errorFile) {
		super();
		this.errorFile = errorFile;
	}

	private String getErrorFile() {
		return errorFile;
	}

	public void ensureErrorFile() {
		final File file = new File(getErrorFile());
		if (file.exists()) {
			return;
		}
		try {
			final File parent = file.getParentFile();
			if (parent != null && !parent.exists() && !parent.mkdirs()) {
				throw new TechnicalException("Cannot create error index directory "
						+ parent.getAbsolutePath());
			}
			if (!file.createNewFile() && !file.exists()) {
				throw new TechnicalException("Cannot create error index "
						+ file.getAbsolutePath());
			}
		} catch (final IOException e) {
			throw new TechnicalException(e);
		}
	}

	public Set<String> findDownloadedErrorFiles() {

		BufferedReader lecteurAvecBuffer = null;
		String ligne;

		final Set<String> fileList = new HashSet<>();
		try {

			lecteurAvecBuffer = new BufferedReader(new InputStreamReader(
					new FileInputStream(getErrorFile()), HabitTvConf.ENCODING));
			while ((ligne = lecteurAvecBuffer.readLine()) != null) {
				fileList.add(ligne);
			}
		} catch (final FileNotFoundException exc) {
			// will return null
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

	public synchronized void addDownloadErrorFiles(final String... files) {
		PrintWriter writer;
		try {
			writer = new PrintWriter(new OutputStreamWriter(
					new FileOutputStream(getErrorFile(), true),
					HabitTvConf.ENCODING));
			Set<String> downloadedErrorFiles = findDownloadedErrorFiles();
			for (final String file : files) {
				if (!downloadedErrorFiles.contains(file)) {
					writer.println(file);
				}
			}
			writer.close();
		} catch (final IOException e) {
			throw new TechnicalException(e);
		}
	}
}
