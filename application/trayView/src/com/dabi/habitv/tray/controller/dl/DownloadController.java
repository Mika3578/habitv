package com.dabi.habitv.tray.controller.dl;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

import javafx.application.Platform;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.Event;
import javafx.event.EventHandler;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;

import com.dabi.habitv.core.task.EpisodeIdentity;
import com.dabi.habitv.api.plugin.exception.ExecutorStoppedException;
import com.dabi.habitv.api.plugin.exception.TechnicalException;
import com.dabi.habitv.api.plugin.pub.UpdatablePluginEvent;
import com.dabi.habitv.core.event.EpisodeStateEnum;
import com.dabi.habitv.core.event.RetreiveEvent;
import com.dabi.habitv.core.event.SearchCategoryEvent;
import com.dabi.habitv.core.event.SearchEvent;
import com.dabi.habitv.core.event.UpdatePluginEvent;
import com.dabi.habitv.tray.controller.BaseController;
import com.dabi.habitv.tray.model.ActionProgress;
import com.dabi.habitv.tray.subscriber.CoreSubscriber;
import com.dabi.habitv.tray.utils.FxBackgroundRunner;
import com.dabi.habitv.tray.utils.TableColumnAutoSize;

public class DownloadController extends BaseController implements
		CoreSubscriber {

	private Button searchButton;

	private Button clearButton;

	private Button retryExportButton;

	private TableView<ActionProgress> downloadTable;

	private Button downloadDirButton;

	private Button indexButton;

	private Button errorBUtton;

	private ProgressIndicator mainProgress;

	private Button openLogButton;

	private TableColumn<ActionProgress, String> pluginColumn;

	private TableColumn<ActionProgress, String> categoryColumn;

	private TableColumn<ActionProgress, String> episodeColumn;

	private EtatColumn etatColumn;

	@SuppressWarnings("unchecked")
	public DownloadController(ProgressIndicator mainProgress,
			Button searchButton, Button clearButton, Button retryExportButton,
			final TableView<ActionProgress> downloadTable,
			Button downloadDirButton, Button indexButton, Button errorBUtton,
			Button openLogButton) {
		super();
		this.mainProgress = mainProgress;
		this.searchButton = searchButton;
		this.clearButton = clearButton;
		this.retryExportButton = retryExportButton;
		this.downloadTable = downloadTable;
		this.downloadDirButton = downloadDirButton;
		this.indexButton = indexButton;
		this.errorBUtton = errorBUtton;
		this.openLogButton = openLogButton;
		runCheckProgressThread();

		pluginColumn = new PluginColumn();
		categoryColumn = new CategoryColumn();
		episodeColumn = new EpisodeColumn();
		etatColumn = new EtatColumn(getController());

		this.downloadTable.getColumns().clear();

		this.downloadTable.setOnContextMenuRequested(new EventHandler<Event>() {

			@Override
			public void handle(Event event) {
				buildMenuItem(downloadTable.getSelectionModel()
						.getSelectedItems());
			}
		});
		this.downloadTable.getColumns().addAll(pluginColumn, categoryColumn,
				episodeColumn, etatColumn);

		this.downloadTable.setContextMenu(new ContextMenu());
	}

	void buildMenuItem(final ObservableList<ActionProgress> actionProgressList) {
		ContextMenu contextMenu = this.downloadTable.getContextMenu();
		contextMenu.getItems().clear();
		if (ActionProgress.isInProgress(actionProgressList)) {
			MenuItem menuItemStop = new MenuItem("Mettre en pause");
			menuItemStop.setOnAction(new EventHandler<ActionEvent>() {

				@Override
				public void handle(ActionEvent event) {
					for (ActionProgress actionProgress : actionProgressList) {
						if (!actionProgress.getState().isInProgress()) {
							continue;
						}
						getController().cancel(actionProgress.getEpisode());
					}
				}
			});
			contextMenu.getItems().add(menuItemStop);
			MenuItem menuItemStopAndSetAsDL = new MenuItem(
					"Arrêter et marquer comme téléchargé");
			menuItemStopAndSetAsDL.setOnAction(new EventHandler<ActionEvent>() {

				@Override
				public void handle(ActionEvent event) {
					for (ActionProgress actionProgress : java.util.List.copyOf(actionProgressList)) {
						if (!actionProgress.getState().isInProgress()) {
							continue;
						}
						getController().setDownloaded(
								actionProgress.getEpisode());
					}
				}
			});
			contextMenu.getItems().add(menuItemStopAndSetAsDL);
		}
		MenuItem menuItemOpenIndex = new MenuItem("Ouvrir l'index");
		menuItemOpenIndex.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent event) {
				for (ActionProgress actionProgress : actionProgressList) {
					getController().openIndex(
							actionProgress.getEpisode().getCategory());
				}
			}
		});
		contextMenu.getItems().add(menuItemOpenIndex);

		final var paused = actionProgressList.stream()
				.filter(row -> row.getState() == EpisodeStateEnum.STOPPED && !"unverified".equals(row.getInfo())).toList();
		if (!paused.isEmpty()) {
			MenuItem resume = new MenuItem("Reprendre");
			resume.setOnAction(event -> {
				for (ActionProgress row : paused) {
					if (row.getState() == EpisodeStateEnum.STOPPED) {
						getController().restart(row.getEpisode(), row.restartExportOnly());
					}
				}
			});
			contextMenu.getItems().add(resume);
		}
		if (actionProgressList.size() == 1) {
			final ActionProgress row = actionProgressList.get(0);
			final boolean active = row.getState().isInProgress();
			if (active || row.getState() == EpisodeStateEnum.STOPPED || row.getState().hasFailed()) {
				MenuItem discard = new MenuItem(active ? "Annuler ce téléchargement…" : "Supprimer ce téléchargement…");
				discard.setOnAction(event -> confirmDiscard(row, active));
				contextMenu.getItems().add(discard);
			}
			if (row.getState() == EpisodeStateEnum.READY) {
				MenuItem remove = new MenuItem("Retirer de la liste");
				remove.setOnAction(event -> {
					if (row.getState() == EpisodeStateEnum.READY) {
						getModel().getProgressionModel().removeInactive(row);
						updateDownloadPanel();
					}
				});
				contextMenu.getItems().add(remove);
			}
		}

		if (ActionProgress.hasFailed(actionProgressList)) {
			MenuItem menuItemReStart = new MenuItem("Relancer");
			menuItemReStart.setOnAction(new EventHandler<ActionEvent>() {

				@Override
				public void handle(ActionEvent event) {
					for (ActionProgress actionProgress : actionProgressList) {
						if (actionProgress.getState().hasFailed()) {
							getController().restart(actionProgress.getEpisode(), actionProgress.restartExportOnly());
						}
					}
				}
			});
			contextMenu.getItems().add(menuItemReStart);
		}
		downloadTable.setContextMenu(contextMenu);
	}

	private void confirmDiscard(ActionProgress row, boolean active) {
		final Alert dialog = new Alert(Alert.AlertType.CONFIRMATION,
				"Les fichiers temporaires de cet épisode et sa reprise seront supprimés. "
				+ "La vidéo terminée et l’historique seront conservés.", ButtonType.CANCEL, ButtonType.OK);
		dialog.initOwner(getStage());
		dialog.setTitle(active ? "Annuler le téléchargement" : "Supprimer le téléchargement");
		dialog.setHeaderText(row.getEpisode().getName());
		if (dialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK
				|| getModel().getProgressionModel().getAction(row.getEpisode()) != row) {
			return;
		}
		FxBackgroundRunner.enqueueAction(() -> {
			try {
				if (!getModel().cancelAndDiscard(row.getEpisode())) {
					Platform.runLater(() -> new com.dabi.habitv.tray.Popin().show("File de téléchargement",
							"Rien n’a été supprimé. Ce téléchargement est déjà terminé ou en cours d’annulation."));
				}
			} catch (RuntimeException e) {
				Platform.runLater(() -> com.dabi.habitv.tray.Popin.error(
						"Suppression incomplète. Vérifiez les fichiers temporaires."));
			}
		});
	}

	public void init() {
		downloadTable.getItems().clear();
		addTooltip();
		updateDownloadPanel();
		addDownloadActions();
		addExportActions();
		addFilesAndFoldersActions();
	}

	private void runCheckProgressThread() {
		new Thread(new Runnable() {

			@Override
			public void run() {
				while (true) {
					try {
						Thread.sleep(1000);
						Platform.runLater(new Runnable() {

							@Override
							public void run() {
								updateDownloadPanel();
							}
						});
					} catch (final InterruptedException e) {
						throw new TechnicalException(e);
					}
				}
			}
		}).start();
	}

	private void addTooltip() {
		this.searchButton.setTooltip(new Tooltip(
				"Rechercher des épisodes à télécharger."));
		this.clearButton.setTooltip(new Tooltip(
				"Vider la liste des téléchargements terminés."));
		this.retryExportButton.setTooltip(new Tooltip(
				"Retenter les exports précédemment échoués."));
		this.downloadDirButton.setTooltip(new Tooltip(
				"Ouvrir le répertoire de téléchargement."));
		this.indexButton
				.setTooltip(new Tooltip(
						"Ouvrir le répertoire contenant les index des épisodes marqués comme déjà téléchargés."));
		this.errorBUtton
				.setTooltip(new Tooltip(
						"Ouvrir le fichier contenant les téléchargements notés en erreur qui ne seront pas retentés."));
	}

	private void addFilesAndFoldersActions() {
		downloadDirButton.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent event) {
				getController().openDownloadDir();
			}
		});

		indexButton.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent event) {
				getController().openIndexDir();
			}
		});

		errorBUtton.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent event) {
				getController().openErrorFile();
			}
		});
	}

	private void addExportActions() {
		retryExportButton.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent event) {
				getController().reDoExport();
			}
		});
		retryExportButton.setVisible(getController().hasExportToResume());

		// clearExportButton.setOnAction(new EventHandler<ActionEvent>() {
		//
		// @Override
		// public void handle(ActionEvent event) {
		// getController().clearExport();
		// }
		// });
		// clearExportButton.setVisible(false);
	}

	private void addDownloadActions() {
		searchButton.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent event) {
				searchButton.setDisable(true);
				FxBackgroundRunner.start(new Runnable() {

					@Override
					public void run() {
						try {
							getController().start();
						} catch (final RuntimeException e) {
							Platform.runLater(new Runnable() {

								@Override
								public void run() {
									searchButton.setDisable(false);
								}
							});
							throw e;
						}
					}

				});
			}
		});

		clearButton.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent event) {
				getController().clear();
				updateDownloadPanel();
			}
		});

		openLogButton.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent event) {
				getController().openLogFile();
			}
		});
	}

	private void updateDownloadPanel() {
		Set<EpisodeIdentity> existingEpId = new HashSet<>();
		for (ActionProgress actionProgress : getModel().getProgressionModel()
				.getEpisodeName2ActionProgress()) {
			final int index = downloadTable.getItems().indexOf(actionProgress);
			if (index < 0) {
				downloadTable.getItems().add(actionProgress);
			} else {
				// Clear and requeue can occur between two JavaFX pulses.
				if (downloadTable.getItems().get(index) != actionProgress) {
					downloadTable.getItems().set(index, actionProgress);
				}
				etatColumn.buildOrUpdateDownloadBox(actionProgress);
			}
			existingEpId.add(actionProgress.getIdentity());
		}

		Iterator<ActionProgress> it = downloadTable.getItems().iterator();
		while (it.hasNext()) {
			ActionProgress actionProgress = it.next();
			if (!existingEpId.contains(actionProgress.getIdentity())) {
				etatColumn.removeDownloadBox(actionProgress.getIdentity());
				it.remove();
			}
		}
		fitDownloadColumnsToContent();
	}

	private void fitDownloadColumnsToContent() {
		double maxPlugin = 0.0d;
		double maxCategory = 0.0d;
		double maxEpisode = 0.0d;
		for (ActionProgress actionProgress : downloadTable.getItems()) {
			if (actionProgress == null || actionProgress.getEpisode() == null) {
				continue;
			}
			if (actionProgress.getEpisode().getCategory() != null) {
				maxPlugin = Math.max(maxPlugin, TableColumnAutoSize
						.textWidth(actionProgress.getEpisode().getCategory().getPlugin()));
				maxCategory = Math.max(maxCategory, TableColumnAutoSize
						.textWidth(actionProgress.getEpisode().getCategory().getName()));
			}
			maxEpisode = Math.max(maxEpisode,
					TableColumnAutoSize.textWidth(actionProgress.getEpisode().getName()));
		}
		TableColumnAutoSize.applyFixed(pluginColumn, maxPlugin);
		TableColumnAutoSize.applyFixed(categoryColumn, maxCategory);
		TableColumnAutoSize.applyFlexible(episodeColumn, maxEpisode, 120.0d);
		// Progress bar + percent label need a stable minimum; keep it flexible.
		TableColumnAutoSize.applyFlexible(etatColumn, 180.0d, 160.0d);
	}

	@Override
	public void update(final RetreiveEvent event) {
		Platform.runLater(new Runnable() {

			@Override
			public void run() {
				if (event.getState() == EpisodeStateEnum.STOPPED && event.getException() != null
						&& !(event.getException() instanceof ExecutorStoppedException)
						&& !"download".equals(event.getOperation())) {
					com.dabi.habitv.tray.Popin.error("pause-save-failed".equals(event.getOperation())
							? "Pause non enregistrée pour le prochain démarrage."
							: "Suppression incomplète. Vérifiez les fichiers temporaires.");
				}
				if (event.getState() == EpisodeStateEnum.EXPORT_FAILED) {
					retryExportButton.setVisible(true);
				}
				updateDownloadPanel();
			}

		});
	}

	@Override
	public void update(UpdatePluginEvent event) {

	}

	@Override
	public void update(UpdatablePluginEvent event) {

	}

	private int searchCount;

	private int searchSize;

	@Override
	public void update(final SearchEvent event) {
		Platform.runLater(new Runnable() {

			@Override
			public void run() {
				switch (event.getState()) {
				case STARTING:
					searchButton.setDisable(true);
					searchCount = 0;
					searchSize = Integer.parseInt(event.getInfo());
					mainProgress.setProgress((double) searchCount / searchSize);
					break;
				case DONE:
					searchCount++;
					mainProgress.setProgress((double) searchCount / searchSize);
					break;
				case ALL_SEARCH_DONE:
					searchButton.setDisable(false);
					mainProgress.setProgress(1);
					break;
				case ERROR:
					// Provider/category ERROR can arrive while search continues;
					// only cycle-level ERROR (no channel) should unlock the button.
					if (event.getChannel() == null) {
						searchButton.setDisable(false);
					}
					break;
				default:
					break;
				}
			}

		});
	}

	@Override
	public void update(SearchCategoryEvent event) {

	}
}
