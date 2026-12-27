package com.dabi.habitv.tray.controller;

import java.awt.Desktop;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import com.dabi.habitv.core.task.BatchEnqueueResult;

import org.apache.log4j.Logger;

import javafx.application.Platform;
import javafx.event.EventHandler;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;

import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.exception.TechnicalException;
import com.dabi.habitv.api.plugin.pub.UpdatablePluginEvent;
import com.dabi.habitv.core.config.UserConfig;
import com.dabi.habitv.core.dao.DownloadedDAO;
import com.dabi.habitv.core.event.EpisodeStateEnum;
import com.dabi.habitv.core.event.RetreiveEvent;
import com.dabi.habitv.core.event.SearchCategoryEvent;
import com.dabi.habitv.core.event.SearchEvent;
import com.dabi.habitv.core.event.UpdatePluginEvent;
import com.dabi.habitv.framework.FrameworkConf;
import com.dabi.habitv.framework.plugin.utils.ProcessingThreads;
import com.dabi.habitv.tray.Popin;
import com.dabi.habitv.tray.model.HabitTvViewManager;
import com.dabi.habitv.tray.subscriber.CoreSubscriber;
import com.dabi.habitv.utils.DirUtils;

public class ViewController implements CoreSubscriber {

	private static final Logger LOG = Logger.getLogger(ViewController.class);

	private final HabitTvViewManager habitvViewManager;
	private Stage primaryStage;

	public ViewController(final HabitTvViewManager habitvViewManager,
			Stage primaryStage) {
		this.habitvViewManager = habitvViewManager;
		this.primaryStage = primaryStage;
	}

	public final HabitTvViewManager getManager() {
		return habitvViewManager;
	}

	public void start() {
		getManager().startDownloadCheck();
	}

	public void startDownloadCheckDemon() {
		getManager().startDownloadCheckDemon();
	}

	@Override
	public void update(final SearchEvent event) {
		switch (event.getState()) {
		case ALL_RETREIVE_DONE:

			break;
		case ALL_SEARCH_DONE:

			break;
		case BUILD_INDEX:

			break;
		case CHECKING_EPISODES:

			break;
		case DONE:

			break;
		case ERROR:

			break;
		case IDLE:

			break;
		default:
			break;
		}
	}

	@Override
	public void update(final RetreiveEvent event) {
		switch (event.getState()) {
		case BUILD_INDEX:

			break;
		case DOWNLOAD_FAILED:
			getManager().getProgressionModel().updateActionProgress(
					event.getEpisode(), EpisodeStateEnum.DOWNLOAD_FAILED,
					event.getException().getMessage(), null);
			break;
		case DOWNLOADED:
			getManager().getProgressionModel().updateActionProgress(
					event.getEpisode(), EpisodeStateEnum.DOWNLOADED, "", null);
			break;
		case DOWNLOAD_STARTING:
			getManager().getProgressionModel().updateActionProgress(
					event.getEpisode(), EpisodeStateEnum.DOWNLOAD_STARTING, "",
					event.getProcessHolder());
			break;
		case EXPORT_FAILED:
			getManager().getProgressionModel().updateActionProgress(
					event.getEpisode(), EpisodeStateEnum.EXPORT_FAILED,
					event.getOperation(), null);
			break;
		case EXPORT_STARTING:
			getManager().getProgressionModel().updateActionProgress(
					event.getEpisode(), EpisodeStateEnum.EXPORT_STARTING,
					event.getOperation(), event.getProcessHolder());
			break;
		case FAILED:

			break;
		case READY:
			getManager().getProgressionModel().updateActionProgress(
					event.getEpisode(), EpisodeStateEnum.READY, "", null);
			break;
		case TO_DOWNLOAD:
			getManager().getProgressionModel().updateActionProgress(
					event.getEpisode(), EpisodeStateEnum.TO_DOWNLOAD, "", null);
			break;
		case TO_EXPORT:
			getManager().getProgressionModel().updateActionProgress(
					event.getEpisode(), event.getState(), "", null);
			break;
		case DISCARDED:
		case STOPPED:
			getManager().getProgressionModel().updateActionProgress(
					event.getEpisode(), event.getState(), event.getOperation(), null);
			break;
		case TO_MANY_FAILED:
			getManager().getProgressionModel().updateActionProgress(
					event.getEpisode(), EpisodeStateEnum.TO_MANY_FAILED, "",
					null);
			break;
		default:
			break;
		}
	}

	@Override
	public void update(final SearchCategoryEvent event) {
		switch (event.getState()) {
		case BUILDING_CATEGORIES:
			break;
		case DONE:

			break;
		case ERROR:

			break;
		case IDLE:

			break;
		default:
			break;
		}
	}

	public void stop() {
		getManager().forceEnd();
		ProcessingThreads.killAllProcessing();
		System.exit(0);
	}

	public void clear() {
		getManager().clear();
	}

	public Map<String, CategoryDTO> loadCategories() {
		return getManager().loadCategories();
	}

	public void reDoExport() {
		runQueueAction(() -> getManager().reDoExport());
	}

	private void runQueueAction(Runnable action) {
		com.dabi.habitv.tray.utils.FxBackgroundRunner.start(() -> {
			try {
				action.run();
			} catch (Exception e) {
				LOG.error("Queue action failed", e);
				Platform.runLater(() -> Popin.error(e.getMessage()));
			}
		});
	}

	public boolean hasExportToResume() {
		return getManager().hasExportToResume();
	}

	public void clearExport() {
		getManager().clearExport();
	}

	public void update() {
		getManager().update();
	}

	@Override
	public void update(final UpdatePluginEvent event) {
	}

	@Override
	public void update(UpdatablePluginEvent event) {

	}

	public void openErrorFile() {
		open(FrameworkConf.ERROR_FILE);
	}

	public void openIndexDir() {
		final UserConfig config = getManager().getUserConfig();
		open(config.getIndexDir());
	}

	private static void open(final String toOpen) {
		try {
			final String canonicalPath = new File(toOpen).getCanonicalPath();
			if (!Desktop.isDesktopSupported()) {
				return;
			}
			final Desktop desktop = Desktop.getDesktop();

			File file = new File(canonicalPath);
			if (file.exists()) {
				if (file.isFile()) {
					try {
						desktop.open(file);
					} catch (Exception e) {
						ProcessBuilder pb = new ProcessBuilder("Notepad.exe",
								canonicalPath);
						pb.start();
					}
				} else {
					desktop.open(file);
				}
			} else {
				(new Popin()).show("Fichier inexistant", toOpen
						+ " n'existe pas ");
			}

		} catch (final IOException e) {
			throw new TechnicalException(e);
		}
	}

	public void openDownloadDir() {
		final UserConfig config = getManager().getUserConfig();
		open(config.getDownloadOuput().substring(0,
				config.getDownloadOuput().indexOf("#"))); //$NON-NLS-1$
	}

	public void updateGrabconfig(Map<String, CategoryDTO> channels) {
		try {
			getManager().updateGrabconfig(channels);
		} catch (Exception e) {
			LOG.error("", e);
			Popin.error(e.getMessage());
		}
	}

	public UserConfig loadUserConfig() {
		try {
			return getManager().getUserConfig();
		} catch (Exception e) {
			LOG.error("", e);
			Popin.fatalError(e.getMessage());
			return null;
		}
	}

	public void saveConfig(UserConfig userConfig) {
		try {
			getManager().saveConfig(userConfig);
		} catch (Exception e) {
			LOG.error("", e);
			Popin.error(e.getMessage());
		}
	}

	public void openMainView(final EventHandler<WindowEvent> eventHandler) {
		Platform.runLater(new Runnable() {
			public void run() {
				primaryStage.show();
				primaryStage.setOnHiding(eventHandler);
				primaryStage.setOnCloseRequest(eventHandler);
				primaryStage.toFront();
			}
		});
	}

	public void setDownloaded(EpisodeDTO episode) {
		final Alert dialog = new Alert(Alert.AlertType.CONFIRMATION,
				"Cet épisode sera marqué comme téléchargé. Tout transfert en cours sera annulé "
				+ "et les fichiers de reprise seront supprimés. La vidéo terminée sera conservée.",
				ButtonType.CANCEL, ButtonType.OK);
		dialog.initOwner(primaryStage);
		dialog.setTitle("Marquer comme téléchargé");
		dialog.setHeaderText(episode.getName());
		if (dialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
			return;
		}
		com.dabi.habitv.tray.utils.FxBackgroundRunner.start(() -> {
			try {
				getManager().setDownloaded(episode);
			} catch (Exception e) {
				LOG.error("", e);
				Platform.runLater(() -> Popin.error(e.getMessage()));
			}
		});
	}

	public void openIndex(CategoryDTO category) {
		final UserConfig config = getManager().getUserConfig();
		open(DownloadedDAO.getFileIndex(config.getIndexDir(), category));
	}

	public void restart(EpisodeDTO episode, boolean exportOnly) {
		runQueueAction(() -> getManager().restart(episode, exportOnly));
	}

	public Collection<EpisodeDTO> findEpisodeByCategory(CategoryDTO category) {
		try {
			return getManager().findEpisodeByCategory(category);
		} catch (Exception e) {
			LOG.error("", e);
			Popin.error(e.getMessage());
			return Collections.emptyList();
		}
	}

	public BatchEnqueueResult downloadSelectedEpisodes(final List<EpisodeDTO> episodes) {
		if (episodes == null || episodes.isEmpty()) {
			Popin.error("Sélectionnez au moins un épisode à télécharger.");
			return null;
		}
		try {
			return getManager()
					.enqueueEpisodesForDownload(episodes);
		} catch (Exception e) {
			LOG.error("", e);
			Popin.error(e.getMessage());
			return null;
		}
	}

	public void openLogFile() {
		open(DirUtils.getLogFile());
	}

	public void copyUrl(EpisodeDTO episode) {
		Toolkit.getDefaultToolkit().getSystemClipboard()
				.setContents(new StringSelection(episode.getId()), null);
	}

	public void openInBrowser(final EpisodeDTO episodeDTO) {
		if (episodeDTO != null) {
			openInBrowser(episodeDTO.getId());
		}
	}

	public void openInBrowser(final String url) {
		if (url == null || url.trim().isEmpty()) {
			return;
		}
		try {
			Desktop.getDesktop().browse(new URI(url.trim()));
		} catch (Exception e) {
			LOG.error("", e);
			Popin.error(e.getMessage());
		}
	}

	public void cancel(EpisodeDTO episode) {
		runQueueAction(() -> getManager().cancel(episode));
	}
}
