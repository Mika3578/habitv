package com.dabi.habitv.tray.controller.todl;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.TreeMap;

import org.apache.log4j.Logger;

import com.dabi.habitv.core.task.BatchEnqueueResult;
import com.dabi.habitv.core.task.EnqueueSkipReason;
import com.dabi.habitv.core.task.EpisodeEnqueueResult;
import com.dabi.habitv.core.event.EpisodeStateEnum;
import com.dabi.habitv.core.task.EpisodeMetadataFormatting;

import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.dto.StatusEnum;
import com.dabi.habitv.api.plugin.pub.UpdatablePluginEvent;
import com.dabi.habitv.core.dao.DownloadedDAO;
import com.dabi.habitv.core.event.RetreiveEvent;
import com.dabi.habitv.core.event.SearchCategoryEvent;
import com.dabi.habitv.core.event.SearchEvent;
import com.dabi.habitv.core.event.UpdatePluginEvent;
import com.dabi.habitv.framework.FrameworkConf;
import com.dabi.habitv.framework.plugin.tpl.TemplateUtils;
import com.dabi.habitv.framework.plugin.utils.DownloadUtils;
import com.dabi.habitv.framework.plugin.utils.RetrieverUtils;
import com.dabi.habitv.tray.Popin;
import com.dabi.habitv.tray.PopinController.ButtonHandler;
import com.dabi.habitv.tray.controller.BaseController;
import com.dabi.habitv.tray.controller.todl.CategoryTreeItem.SelectionChangeHandler;
import com.dabi.habitv.tray.subscriber.CoreSubscriber;
import com.dabi.habitv.tray.utils.FxBackgroundRunner;
import com.dabi.habitv.tray.utils.TableColumnAutoSize;
import com.dabi.habitv.utils.FilterUtils;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckBoxTreeItem;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.util.Callback;
import javafx.util.StringConverter;

public class ToDownloadController extends BaseController implements CoreSubscriber {
	private static final Logger LOG = Logger.getLogger(ToDownloadController.class);

	private Button refreshCategoryButton;

	private Button cleanCategoryButton;

	private TreeView<CategoryDTO> toDLTree;

	private Map<String, CategoryDTO> plugins;

	private Label indicationText;

	private ProgressIndicator searchCategoryProgress;

	private Label searchCategoryStatus;

	private Label episodeSelectionHint;

	private TableColumn<EpisodeDTO, String> nameColumn;

	private TableColumn<EpisodeDTO, Date> dateColumn;

	private TableColumn<EpisodeDTO, Long> durationColumn;

	private TableColumn<EpisodeDTO, Long> sizeColumn;

	private TableColumn<EpisodeDTO, String> statusColumn;

	private TableColumn<EpisodeDTO, Void> programColumn;

	private TableColumn<EpisodeDTO, Void> actionColumn;

	private static final String PLACEHOLDER_SELECT_CATEGORY =
			"Sélectionnez une catégorie cochable dans l'arbre pour afficher ses épisodes.";

	private static final String PLACEHOLDER_NO_EPISODE =
			"Aucun épisode disponible pour cette catégorie.";

	private static final String PLACEHOLDER_NO_MATCH =
			"Aucun épisode ne correspond au filtre.";

	private TableView<EpisodeDTO> episodeTableView;

	private Button downloadSelectedButton;

	private Button selectAllEpisodesButton;

	private Button clearSelectionButton;

	private TextField episodeFilter;

	private Collection<EpisodeDTO> currentEpisodes;

	/** Incremented on the FX thread each time the episode list source changes. */
	private int episodeLoadGeneration;
	private boolean categoryMaintenanceInProgress;

	private TextField categoryFilter;
	private boolean showAllLevels;

	private Set<String> downloadedEpisodes;

	private volatile boolean enqueueInProgress;

	private ChoiceBox<IncludeExcludeEnum> filterTypeChoice;

	private HBox currentFilterVBox;

	private Button addFilterButton;

	private CheckBox applySavedFilters;

	public ToDownloadController(ProgressIndicator searchCategoryProgress, Label searchCategoryStatus,
	        Button refreshCategoryButton, Button cleanCategoryButton,
	        TreeView<CategoryDTO> toDLTree, Label indicationTextFlow, TableView<EpisodeDTO> episodeTableView,
	        Button downloadSelectedButton, Button selectAllEpisodesButton, Button clearSelectionButton,
	        Label episodeSelectionHint, TextField episodeFilter, TextField categoryFilter, CheckBox applySavedFilters,
	        ChoiceBox<IncludeExcludeEnum> filterTypeChoice, Button addFilterButton, HBox currentFilterVBox) {
		super();
		this.refreshCategoryButton = refreshCategoryButton;
		this.cleanCategoryButton = cleanCategoryButton;
		this.toDLTree = toDLTree;
		this.indicationText = indicationTextFlow;
		this.searchCategoryProgress = searchCategoryProgress;
		this.searchCategoryStatus = searchCategoryStatus;
		this.episodeSelectionHint = episodeSelectionHint;
		this.episodeTableView = episodeTableView;
		this.downloadSelectedButton = downloadSelectedButton;
		this.selectAllEpisodesButton = selectAllEpisodesButton;
		this.clearSelectionButton = clearSelectionButton;
		this.episodeFilter = episodeFilter;
		this.categoryFilter = categoryFilter;
		this.filterTypeChoice = filterTypeChoice;
		this.applySavedFilters = applySavedFilters;
		this.addFilterButton = addFilterButton;
		this.currentFilterVBox = currentFilterVBox;
		this.currentFilterVBox.setVisible(false);
		final TreeView<CategoryDTO> toDLTree2 = toDLTree;

		addSpaceHandler(toDLTree, toDLTree2);
		initContextOp(toDLTree);
	}

	@Override
	protected void init() {
		setSearchProgressVisible(false);
		searchCategoryStatus.setText("");
		loadTree();
		initEpisodeTable();
		addButtonsActions();
		addTooltips();
		initFilters();
		initIncludeExcludeFilterHandler();
	}

	private void initEpisodeTable() {
		episodeTableView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
		episodeTableView.getColumns().clear();
		nameColumn = buildNameColumn();
		episodeTableView.getColumns().add(nameColumn);
		dateColumn = buildDateColumn();
		durationColumn = buildDurationColumn();
		sizeColumn = buildSizeColumn();
		episodeTableView.getColumns().add(dateColumn);
		episodeTableView.getColumns().add(durationColumn);
		episodeTableView.getColumns().add(sizeColumn);
		episodeTableView.setPlaceholder(new Label(PLACEHOLDER_SELECT_CATEGORY));
		statusColumn = buildStatusColumn();
		programColumn = buildProgramLinkColumn();
		actionColumn = buildQuickDownloadColumn();
		episodeTableView.getColumns().add(statusColumn);
		episodeTableView.getColumns().add(programColumn);
		episodeTableView.getColumns().add(actionColumn);
		updateMetadataColumnsVisibility();
		fitEpisodeColumnsToContent();
		episodeTableView.setRowFactory(tv -> new TableRow<EpisodeDTO>() {
			@Override
			protected void updateItem(EpisodeDTO episode, boolean empty) {
				super.updateItem(episode, empty);
				if (empty || episode == null) {
					setStyle("");
				} else if (downloadedEpisodes != null
						&& DownloadedDAO.containsEpisodeOrLegacyName(downloadedEpisodes,
								episode)) {
					setStyle("-fx-text-fill: gray;");
				} else if (isSelected()) {
					setStyle("-fx-background-color: -fx-selection-bar;");
				} else {
					setStyle("");
				}
			}
		});
		episodeTableView.getSelectionModel().getSelectedItems().addListener(
				(javafx.collections.ListChangeListener.Change<? extends EpisodeDTO> change) -> {
					updateDownloadSelectionUi();
				});
		downloadSelectedButton.setOnAction(new EventHandler<ActionEvent>() {
			@Override
			public void handle(ActionEvent event) {
				downloadSelectedEpisodesAsync();
			}
		});
		selectAllEpisodesButton.setOnAction(new EventHandler<ActionEvent>() {
			@Override
			public void handle(ActionEvent event) {
				episodeTableView.getSelectionModel().selectAll();
				updateDownloadSelectionUi();
			}
		});
		clearSelectionButton.setOnAction(new EventHandler<ActionEvent>() {
			@Override
			public void handle(ActionEvent event) {
				episodeTableView.getSelectionModel().clearSelection();
				updateDownloadSelectionUi();
			}
		});
		episodeTableView.setOnKeyPressed(new EventHandler<KeyEvent>() {
			@Override
			public void handle(KeyEvent event) {
				if (event.isControlDown() && event.getCode() == KeyCode.A) {
					episodeTableView.getSelectionModel().selectAll();
					updateDownloadSelectionUi();
					event.consume();
				} else if (event.getCode() == KeyCode.ESCAPE) {
					episodeTableView.getSelectionModel().clearSelection();
					updateDownloadSelectionUi();
					event.consume();
				} else if (event.getCode() == KeyCode.ENTER) {
					downloadSelectedEpisodesAsync();
					event.consume();
				}
			}
		});
		episodeTableView.setContextMenu(buildEpisodeContextMenu());
		episodeTableView.getSelectionModel().selectedItemProperty()
				.addListener(new ChangeListener<EpisodeDTO>() {
					@Override
					public void changed(ObservableValue<? extends EpisodeDTO> observable,
							EpisodeDTO oldValue, EpisodeDTO newValue) {
						if (ouvrirUrl != null) {
							ouvrirUrl.setDisable(!isHttpUrl(newValue));
						}
					}
				});
		updateDownloadSelectionUi();
	}

	private void setManualDownloadControlsDisabled(final boolean disabled) {
		downloadSelectedButton.setDisable(disabled);
		selectAllEpisodesButton.setDisable(disabled);
		clearSelectionButton.setDisable(disabled);
	}

	private void updateDownloadSelectionUi() {
		final int selectedCount = episodeTableView.getSelectionModel().getSelectedItems()
				.size();
		int actionableSelectedCount = 0;
		for (EpisodeDTO episode : episodeTableView.getSelectionModel().getSelectedItems()) {
			if (EpisodeRows.isActionable(episode)) {
				actionableSelectedCount++;
			}
		}
		downloadSelectedButton
				.setText(actionableSelectedCount > 0
						? "Télécharger la sélection (" + actionableSelectedCount + ")"
						: "Télécharger la sélection");
		final int itemCount = episodeTableView.getItems() == null ? 0
				: episodeTableView.getItems().size();
		episodeSelectionHint.setText(selectionHint(itemCount, selectedCount,
				actionableSelectedCount));
		if (enqueueInProgress) {
			setManualDownloadControlsDisabled(true);
			return;
		}
		downloadSelectedButton.setDisable(actionableSelectedCount == 0);
		clearSelectionButton.setDisable(selectedCount == 0);
		selectAllEpisodesButton.setDisable(selectedCount == itemCount || !hasActionableItem());
	}

	/** Explains why the manual download buttons are disabled (disabled controls show no tooltip). */
	private String selectionHint(final int itemCount, final int selectedCount,
			final int actionableSelectedCount) {
		if (enqueueInProgress) {
			return "Ajout à la file en cours…";
		}
		if (itemCount == 0 || !hasActionableItem()) {
			return "";
		}
		if (selectedCount == 0) {
			return "Sélectionnez un ou plusieurs épisodes à télécharger.";
		}
		if (actionableSelectedCount == 0) {
			return "La sélection ne contient aucun épisode téléchargeable.";
		}
		return "";
	}

	private boolean hasActionableItem() {
		for (EpisodeDTO episode : episodeTableView.getItems()) {
			if (EpisodeRows.isActionable(episode)) {
				return true;
			}
		}
		return false;
	}

	private TableColumn<EpisodeDTO, String> buildNameColumn() {
		final TableColumn<EpisodeDTO, String> column = new TableColumn<>("Épisode");
		column.setCellValueFactory(features -> new ReadOnlyObjectWrapper<>(
				features.getValue() == null ? "" : features.getValue().getName()));
		column.setCellFactory(col -> new TableCell<EpisodeDTO, String>() {
			@Override
			protected void updateItem(final String item, final boolean empty) {
				super.updateItem(item, empty);
				final String text = empty || item == null ? "" : item;
				setText(text);
				setTooltip(text.isEmpty() ? null : new Tooltip(text));
			}
		});
		column.setComparator(nullsFirst(String.CASE_INSENSITIVE_ORDER));
		column.setSortable(true);
		return column;
	}

	private TableColumn<EpisodeDTO, Date> buildDateColumn() {
		final TableColumn<EpisodeDTO, Date> column = new TableColumn<>("Date");
		column.setCellValueFactory(features -> new ReadOnlyObjectWrapper<>(
				features.getValue() == null ? null : features.getValue().getEpisodeDate()));
		column.setCellFactory(col -> new TableCell<EpisodeDTO, Date>() {
			@Override
			protected void updateItem(final Date item, final boolean empty) {
				super.updateItem(item, empty);
				setText(empty ? "" : EpisodeMetadataFormatting.formatDate(item));
			}
		});
		column.setComparator(nullsFirst(Comparator.<Date>naturalOrder()));
		column.setSortable(true);
		return column;
	}

	private TableColumn<EpisodeDTO, Long> buildDurationColumn() {
		return buildLongColumn("Durée", episode -> episode.getDurationSeconds(),
				EpisodeMetadataFormatting::formatDuration);
	}

	private TableColumn<EpisodeDTO, Long> buildSizeColumn() {
		return buildLongColumn("Taille", episode -> episode.getSizeBytes(),
				EpisodeMetadataFormatting::formatSize);
	}

	private TableColumn<EpisodeDTO, Long> buildLongColumn(final String title,
			final java.util.function.Function<EpisodeDTO, Long> extractor,
			final java.util.function.Function<Long, String> formatter) {
		final TableColumn<EpisodeDTO, Long> column = new TableColumn<>(title);
		column.setCellValueFactory(features -> new ReadOnlyObjectWrapper<>(
				features.getValue() == null ? null : extractor.apply(features.getValue())));
		column.setCellFactory(col -> new TableCell<EpisodeDTO, Long>() {
			@Override
			protected void updateItem(final Long item, final boolean empty) {
				super.updateItem(item, empty);
				setText(empty ? "" : formatter.apply(item));
			}
		});
		column.setComparator(nullsFirst(Comparator.<Long>naturalOrder()));
		column.setSortable(true);
		return column;
	}

	private static <T> Comparator<T> nullsFirst(final Comparator<T> base) {
		return (left, right) -> {
			if (left == null && right == null) {
				return 0;
			}
			if (left == null) {
				return -1;
			}
			if (right == null) {
				return 1;
			}
			return base.compare(left, right);
		};
	}

	private TableColumn<EpisodeDTO, String> buildStatusColumn() {
		final TableColumn<EpisodeDTO, String> column = new TableColumn<>("Statut");
		column.setCellValueFactory(features -> {
			final EpisodeDTO episode = features.getValue();
			final var row = getModel().getProgressionModel().getAction(episode);
			final String status = EpisodeDownloadStatusResolver.resolve(episode,
					downloadedEpisodes, row == null ? null : row.getState());
			return new javafx.beans.property.SimpleStringProperty(status);
		});
		column.setSortable(false);
		return column;
	}

	private TableColumn<EpisodeDTO, Void> buildProgramLinkColumn() {
		final TableColumn<EpisodeDTO, Void> column = new TableColumn<>("Programme");
		column.setSortable(false);
		column.setCellFactory(col -> new ProgramLinkTableCell());
		return column;
	}

	private TableColumn<EpisodeDTO, Void> buildQuickDownloadColumn() {
		final TableColumn<EpisodeDTO, Void> column = new TableColumn<>("Action");
		column.setSortable(false);
		column.setCellFactory(col -> new TableCell<EpisodeDTO, Void>() {
			private final Button actionButton = new Button("Télécharger");
			{
				actionButton.setOnAction(new EventHandler<ActionEvent>() {
					@Override
					public void handle(ActionEvent event) {
						final EpisodeDTO episode = episodeAtRow();
						if (EpisodeRows.isActionable(episode)) {
							downloadEpisodeAsync(episode, false);
						}
					}
				});
			}

			@Override
			protected void updateItem(Void item, boolean empty) {
				super.updateItem(item, empty);
				setGraphic(empty || !EpisodeRows.isActionable(episodeAtRow()) ? null : actionButton);
			}

			private EpisodeDTO episodeAtRow() {
				final TableRow<?> row = getTableRow();
				if (row == null) {
					return null;
				}
				final Object rowItem = row.getItem();
				return rowItem instanceof EpisodeDTO ? (EpisodeDTO) rowItem : null;
			}
		});
		return column;
	}

	private final class ProgramLinkTableCell extends TableCell<EpisodeDTO, Void> {

		private final Hyperlink link = new Hyperlink();

		private ProgramLinkTableCell() {
			link.setOnAction(event -> {
				final String url = programPageUrl(episodeAtRow());
				if (url != null) {
					getController().openInBrowser(url);
				}
			});
		}

		@Override
		protected void updateItem(final Void item, final boolean empty) {
			super.updateItem(item, empty);
			if (empty) {
				setGraphic(null);
				return;
			}
			final EpisodeDTO episode = episodeAtRow();
			if (episode == null) {
				setGraphic(null);
				return;
			}
			final String url = programPageUrl(episode);
			final String label = formatProgramLinkLabel(episode);
			if (url == null) {
				setGraphic(new Label(label));
			} else {
				// Default hyperlink colour equals the selection bar: switch to the
				// row text colour when the row is selected so the link stays readable.
				link.setStyle("-fx-text-fill: ladder(-fx-text-background-color, "
						+ "-fx-accent 49%, -fx-text-background-color 50%);");
				link.setText(label);
				setGraphic(link);
			}
		}

		private String programPageUrl(final EpisodeDTO episode) {
			return EpisodeMetadataFormatting.programPageUrl(episode);
		}

		private String formatProgramLinkLabel(final EpisodeDTO episode) {
			return EpisodeMetadataFormatting.formatProgramLinkLabel(episode);
		}

		private EpisodeDTO episodeAtRow() {
			final TableRow<?> row = getTableRow();
			if (row == null) {
				return null;
			}
			final Object rowItem = row.getItem();
			return rowItem instanceof EpisodeDTO ? (EpisodeDTO) rowItem : null;
		}
	}

	private void initIncludeExcludeFilterHandler() {
		applySavedFilters.setSelected(true);

		filterTypeChoice.getItems().addAll(IncludeExcludeEnum.values());
		filterTypeChoice.setValue(IncludeExcludeEnum.INCLUDE);

		filterTypeChoice.getSelectionModel().selectedItemProperty().addListener(new ChangeListener<IncludeExcludeEnum>() {

			@Override
			public void changed(ObservableValue<? extends IncludeExcludeEnum> observable, IncludeExcludeEnum oldValue, IncludeExcludeEnum newValue) {
				filterEpisodeListView(episodeFilter.getText());
			}
		});

		addFilterButton.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent event) {
				if (toDLTree.getSelectionModel().getSelectedItem() != null) {
					final String pattern = toRegExp(episodeFilter.getText());
					try {
						java.util.regex.Pattern.compile(pattern);
					} catch (java.util.regex.PatternSyntaxException invalid) {
						showInvalidFilter();
						return;
					}
					CategoryDTO category = toDLTree.getSelectionModel().getSelectedItem().getValue();
					if (filterTypeChoice.getValue() == IncludeExcludeEnum.INCLUDE) {
						category.getInclude().add(pattern);
					} else {
						category.getExclude().add(pattern);
					}
					episodeFilter.clear();
					saveTree();
					fillIncludeExcludePatterns(category);
					fillEpisodeList(category);
				}
			}

		});
		currentFilterVBox.setVisible(false);
	}

	private String toRegExp(String text) {
		return ".*" + text + ".*";
	}

	private void addSpaceHandler(TreeView<CategoryDTO> toDLTree, final TreeView<CategoryDTO> toDLTree2) {
		toDLTree.addEventHandler(KeyEvent.KEY_PRESSED, new EventHandler<KeyEvent>() {

			@Override
			public void handle(KeyEvent event) {
				if (event.getCode() == KeyCode.SPACE) {
					TreeItem<CategoryDTO> selectedItem = toDLTree2.getSelectionModel().getSelectedItem();
					CategoryTreeItem CategoryTreeItem = (CategoryTreeItem) selectedItem;
					CategoryTreeItem.setSelected(!CategoryTreeItem.isSelected());
				}
			}
		});
	}

	private void initContextOp(TreeView<CategoryDTO> toDLTree) {
		toDLTree.getSelectionModel().selectedItemProperty().addListener(new ChangeListener<TreeItem<CategoryDTO>>() {

			@Override
			public void changed(ObservableValue<? extends TreeItem<CategoryDTO>> arg0, TreeItem<CategoryDTO> oldValue,
		            TreeItem<CategoryDTO> newValue) {
				if (newValue != null) {
					buildContextMenu(newValue);
					CategoryDTO category = newValue.getValue();
					if (category.isDownloadable()) {
						fillEpisodeList(category);
						fillIncludeExcludePatterns(category);
					} else {
						emptyEpisodeList();
						currentFilterVBox.setVisible(false);
					}
				} else {
					emptyEpisodeList();
					currentFilterVBox.setVisible(false);
				}
				episodeFilter.clear();
			}

		});
	}

	private void fillIncludeExcludePatterns(CategoryDTO category) {
		final Pane reCallVBox = (Pane) currentFilterVBox.getChildren().get(2);
		reCallVBox.getChildren().clear();
		fillPatterns(category, reCallVBox, category.getInclude(), true);
		fillPatterns(category, reCallVBox, category.getExclude(), false);

		currentFilterVBox.setVisible(!category.getInclude().isEmpty() || !category.getExclude().isEmpty());
	}

	private void fillPatterns(final CategoryDTO category, final Pane reCallVBox, List<String> patterns, boolean include) {
		for (String pattern : patterns) {
			final IncludeExcludeReCall includeExcludeBox = new IncludeExcludeReCall(category, pattern, include);
			EventHandler<ActionEvent> deleteHandler = new EventHandler<ActionEvent>() {

				@Override
				public void handle(ActionEvent event) {
					reCallVBox.getChildren().remove(includeExcludeBox);
					fillEpisodeList(category);
					saveTree();
				}
			};
			includeExcludeBox.setOnAction(deleteHandler);
			reCallVBox.getChildren().add(includeExcludeBox);
		}
	}

	private void emptyEpisodeList() {
		ObservableList<EpisodeDTO> obsEp = FXCollections.observableArrayList();
		episodeLoadGeneration++;
		currentEpisodes = null;
		episodeTableView.setPlaceholder(new Label(PLACEHOLDER_SELECT_CATEGORY));
		episodeTableView.setItems(obsEp);
		updateMetadataColumnsVisibility();
		fitEpisodeColumnsToContent();
		updateDownloadSelectionUi();
	}

	private void buildContextMenu(final TreeItem<CategoryDTO> treeItem) {
		final CategoryDTO category = treeItem.getValue();
		ContextMenu contextMenu = new ContextMenu();
		if (category.isTemplate()) {
			MenuItem ajoutMenu = new MenuItem("Ajouter une catégorie " + category.getName());
			ajoutMenu.setOnAction(new EventHandler<ActionEvent>() {

				@Override
				public void handle(ActionEvent event) {
					formulaireAjout(treeItem, category);
				}

			});
			contextMenu.getItems().add(ajoutMenu);
		}

		if (treeItem.getParent() != null) {
			MenuItem indexMenu = new MenuItem("Ouvrir l'index");
			indexMenu.setOnAction(new EventHandler<ActionEvent>() {

				@Override
				public void handle(ActionEvent event) {
					getController().openIndex(category);
				}
			});
			contextMenu.getItems().add(indexMenu);

			MenuItem supprimerMenu = new MenuItem("Supprimer");
			supprimerMenu.setOnAction(new EventHandler<ActionEvent>() {

				@Override
				public void handle(ActionEvent event) {
					category.setDeleted(true);
					planTaskIfNot(new Runnable() {

				        @Override
				        public void run() {
					        saveTree();
				        }
			        });
					toDLTree.getSelectionModel().getSelectedItem().getParent().getChildren().remove(toDLTree.getSelectionModel().getSelectedItem());
				}
			});
			contextMenu.getItems().add(supprimerMenu);

			final MenuItem figerMenu = new MenuItem(category.getState() == StatusEnum.USER ? "Défiger" : "Figer");
			figerMenu.setOnAction(new EventHandler<ActionEvent>() {

				@Override
				public void handle(ActionEvent event) {
					if (category.getState() == StatusEnum.USER) {
						category.setState(StatusEnum.EXIST);
						figerMenu.setText("Figer");
					} else {
						category.setState(StatusEnum.USER);
						figerMenu.setText("Défiger");
					}
					planTaskIfNot(new Runnable() {

				        @Override
				        public void run() {
					        saveTree();
				        }
			        });
				}
			});
			contextMenu.getItems().add(figerMenu);
		}

		MenuItem levels = new MenuItem(showAllLevels ? "Regrouper les niveaux uniques" : "Afficher tous les niveaux");
		levels.setDisable(plugins == null || !categoryFilter.getText().isEmpty());
		levels.setOnAction(event -> {
			showAllLevels = !showAllLevels;
			toDLTree.getSelectionModel().clearSelection();
			toDLTree.setContextMenu(null);
			filterTree(categoryFilter.getText());
			toDLTree.getRoot().getChildren().forEach(plugin -> plugin.setExpanded(true));
		});
		contextMenu.getItems().add(levels);
		toDLTree.setContextMenu(contextMenu);
	}

	private void formulaireAjout(final TreeItem<CategoryDTO> treeItem, final CategoryDTO templateCategory) {
		final CategoryForm categoryForm = new CategoryForm(templateCategory);
		Double width = categoryForm.getAdvisedWidth();
		Double height = categoryForm.getAdvisedHeight();
		final Popin popin = width == null || height == null ? new Popin() : new Popin(width, height);
		popin.show("Ajout d'une catégorie " + templateCategory.getName(), categoryForm).setOkButtonHandler(new ButtonHandler() {

			@Override
			public void onAction() {
				CategoryDTO newCategory = buildCategoryFromTemplate(templateCategory, categoryForm.getValues());
				templateCategory.addSubCategory(newCategory);

				addCategoryToTree((CategoryTreeItem) treeItem, newCategory);
				saveTree();
			}

		});
	}

	private CategoryDTO buildCategoryFromTemplate(CategoryDTO templateCategory, Map<String, String> values) {
		CategoryDTO categoryDTO;
		if (templateCategory.getId().contains(TemplateUtils.TEMPLATE_ID_COMMENT_SEP)) {
			categoryDTO = buildCategoryFromTemplateV3(templateCategory, values);
		} else {
			categoryDTO = buildCategoryFromTemplateV2(templateCategory, values.get("ID"));
		}
		return categoryDTO;
	}

	private CategoryDTO buildCategoryFromTemplateV3(CategoryDTO templateCategory, Map<String, String> values) {
		CategoryDTO categoryDTO = new CategoryDTO(templateCategory.getPlugin(), findNameById(values.get("ID"), values.get("NAME")),
		        TemplateUtils.buildIdValues(values), FrameworkConf.MP4);
		categoryDTO.setState(StatusEnum.USER);
		categoryDTO.setDownloadable(true);
		return categoryDTO;
	}

	private CategoryDTO buildCategoryFromTemplateV2(CategoryDTO templateCategory, String text) {
		String id = templateCategory.getId().split("!!")[0].replace("§ID§", text);
		CategoryDTO categoryDTO = new CategoryDTO(templateCategory.getPlugin(), findNameById(id, text), id, FrameworkConf.MP4);
		categoryDTO.setState(StatusEnum.USER);
		categoryDTO.setDownloadable(true);
		return categoryDTO;
	}

	private String findNameById(String id, String defaultName) {
		if (defaultName != null && !defaultName.trim().isEmpty()) {
			return defaultName;
		}
		if (id == null) {
			return defaultName;
		}
		if (DownloadUtils.isHttpUrl(id)) {
			String name = RetrieverUtils.getTitleByUrl(id);
			return name == null || name.trim().isEmpty() ? id : name;
		}
		File file = new File(id);
		return file.exists() ? file.getName() : id;
	}

	private void fillEpisodeList(final CategoryDTO category) {
		// Invalidate older callbacks even if the local download index cannot be read.
		final int loadGeneration = ++episodeLoadGeneration;
		currentEpisodes = null;
		downloadedEpisodes = new HashSet<>();
		updateMetadataColumnsVisibility();
		ObservableList<EpisodeDTO> obsEp = FXCollections.observableArrayList();
		obsEp.addAll(Arrays.asList(new EpisodeDTO(null, "Chargement...", "")));

		episodeTableView.setItems(obsEp);
		updateDownloadSelectionUi();
		try {
			final Set<String> resolvedDownloads = getController().getManager()
					.findDownloadedEpisodes(category);
			if (resolvedDownloads != null) {
				downloadedEpisodes.addAll(resolvedDownloads);
			}
		} catch (RuntimeException failure) {
			LOG.warn("Could not read episode history", failure);
			emptyEpisodeList();
			episodeTableView.setPlaceholder(new Label("Impossible de lire l’historique des téléchargements."));
			return;
		}

		new Thread(new Runnable() {

			@Override
			public void run() {
				final Collection<EpisodeDTO> loaded = getController().findEpisodeByCategory(category);
				Platform.runLater(new Runnable() {

			        @Override
			        public void run() {
				        // Ignore a load that a newer category selection superseded.
				        if (loadGeneration != episodeLoadGeneration) {
					        return;
				        }
				        currentEpisodes = loaded == null
						        ? java.util.Collections.<EpisodeDTO> emptyList() : loaded;
				        filterEpisodeListView(episodeFilter.getText());
			        }
		        });
			}

		}).start();

	}

	private void initEpisodeItems(final Collection<EpisodeDTO> episodes) {
		ObservableList<EpisodeDTO> obsEp = FXCollections.observableArrayList();
		obsEp.addAll(episodes);
		updateEpisodePlaceholder(episodes);
		updateMetadataColumnsVisibility();
		episodeTableView.setItems(obsEp);
		fitEpisodeColumnsToContent();
		episodeTableView.getSelectionModel().clearSelection();
		updateDownloadSelectionUi();
		episodeTableView.refresh();
	}

	private void downloadEpisodeAsync(EpisodeDTO episode, boolean includeIndexed) {
		FxBackgroundRunner.start(() -> {
			try {
				var result = includeIndexed ? getModel().enqueueIndexedEpisode(episode)
						: getModel().enqueueEpisodesForDownload(List.of(episode));
				if (result.getSkippedCount() > 0) {
					Platform.runLater(() -> showSkippedEpisode(episode, result));
				}
			} catch (RuntimeException e) {
				Platform.runLater(() -> Popin.error(e.getMessage()));
			}
		});
	}

	private void showSkippedEpisode(EpisodeDTO episode, BatchEnqueueResult result) {
		final EnqueueSkipReason reason = result.getResults().getFirst().getSkipReason();
		if (reason == EnqueueSkipReason.DESTINATION_EXISTS) {
			new Popin().show("Vidéo déjà présente", episode.getName()
					+ "\n\nLa vidéo existe déjà dans le dossier de téléchargement."
					+ "\nDéplacez-la ou renommez-la pour la télécharger à nouveau.");
			return;
		}
		if (reason != EnqueueSkipReason.ALREADY_DOWNLOADED) {
			new Popin().show("File de téléchargement", buildBatchQueueSummary(result));
			return;
		}
		Alert dialog = new Alert(Alert.AlertType.CONFIRMATION,
				"Cet épisode figure déjà dans l’index. Le télécharger quand même ?",
				ButtonType.CANCEL, ButtonType.OK);
		dialog.initOwner(getStage());
		dialog.setTitle("Épisode déjà indexé");
		dialog.setHeaderText(episode.getName());
		if (dialog.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
			downloadEpisodeAsync(episode, true);
		}
	}

	private void downloadSelectedEpisodesAsync() {
		if (enqueueInProgress) {
			return;
		}
		final List<EpisodeDTO> selectedEpisodes = new ArrayList<>();
		for (EpisodeDTO episode : episodeTableView.getSelectionModel().getSelectedItems()) {
			if (EpisodeRows.isActionable(episode)) {
				selectedEpisodes.add(episode);
			}
		}
		if (selectedEpisodes.isEmpty()) {
			updateDownloadSelectionUi();
			return;
		}
		enqueueInProgress = true;
		setManualDownloadControlsDisabled(true);
		updateDownloadSelectionUi();
		new Thread(new Runnable() {
			@Override
			public void run() {
				BatchEnqueueResult result = null;
				try {
					result = getController().downloadSelectedEpisodes(selectedEpisodes);
				} finally {
					final BatchEnqueueResult finalResult = result;
					Platform.runLater(new Runnable() {
						@Override
						public void run() {
							enqueueInProgress = false;
							updateDownloadSelectionUi();
							if (finalResult != null) {
								new Popin().show("File de téléchargement",
										buildBatchQueueSummary(finalResult));
							}
						}
					});
				}
			}
		}).start();
	}

	private String buildBatchQueueSummary(final BatchEnqueueResult result) {
		final StringBuilder summary = new StringBuilder();
		summary.append("Ajoutés : ").append(result.getAddedCount()).append('\n');
		summary.append("Ignorés : ").append(result.getSkippedCount());
		final Map<EnqueueSkipReason, Integer> skipCounts = new HashMap<>();
		for (EpisodeEnqueueResult item : result.getResults()) {
			if (item.getSkipReason() != null) {
				final Integer currentCount = skipCounts.get(item.getSkipReason());
				skipCounts.put(item.getSkipReason(),
						currentCount == null ? 1 : currentCount + 1);
			}
		}
		if (!skipCounts.isEmpty()) {
			summary.append("\n\nDétails des éléments ignorés :");
			appendReason(summary, "déjà téléchargés",
					skipCounts.get(EnqueueSkipReason.ALREADY_DOWNLOADED));
			appendReason(summary, "vidéo déjà présente dans le dossier de téléchargement",
					skipCounts.get(EnqueueSkipReason.DESTINATION_EXISTS));
			appendReason(summary, "en pause (utilisez « Reprendre » dans les téléchargements)",
					skipCounts.get(EnqueueSkipReason.ALREADY_PAUSED));
			appendReason(summary, "déjà en file",
					skipCounts.get(EnqueueSkipReason.ALREADY_QUEUED));
			appendReason(summary, "téléchargement en cours",
					skipCounts.get(EnqueueSkipReason.ALREADY_DOWNLOADING));
			appendReason(summary, "doublons dans la sélection",
					skipCounts.get(EnqueueSkipReason.DUPLICATE_IN_BATCH));
		}
		return summary.toString();
	}

	private void appendReason(final StringBuilder summary, final String reason,
			final Integer count) {
		if (count != null && count > 0) {
			summary.append("\n- ").append(reason).append(": ").append(count);
		}
	}

	MenuItem ouvrirUrl = new MenuItem("Ouvrir dans le navigateur");

	private ContextMenu buildEpisodeContextMenu() {
		ContextMenu contextMenu = new ContextMenu();
		MenuItem telecharger = new MenuItem("Télécharger");
		telecharger.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent event) {
				final EpisodeDTO episode = episodeTableView.getSelectionModel().getSelectedItem();
				if (EpisodeRows.isActionable(episode)) {
					downloadEpisodeAsync(episode, false);
				}
			}
		});
		contextMenu.getItems().add(telecharger);

		MenuItem urlCopie = new MenuItem("Copier l'URL/Id");
		urlCopie.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent event) {
				getController().copyUrl(episodeTableView.getSelectionModel().getSelectedItem());
			}
		});
		contextMenu.getItems().add(urlCopie);

		ouvrirUrl.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent event) {
				getController().openInBrowser(episodeTableView.getSelectionModel().getSelectedItem());
			}
		});
		contextMenu.setOnShowing(event -> ouvrirUrl
				.setDisable(!isHttpUrl(episodeTableView.getSelectionModel().getSelectedItem())));
		contextMenu.getItems().add(ouvrirUrl);

		MenuItem marquerTelecharger = new MenuItem("Marquer comme téléchargé");
		marquerTelecharger.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent event) {
				EpisodeDTO episode = episodeTableView.getSelectionModel().getSelectedItem();
				if (!EpisodeRows.isActionable(episode)) {
					return;
				}
				if (!getController().setDownloaded(episode)) {
					return;
				}
				final String episodeKey = DownloadedDAO.buildEpisodeKey(episode);
				if (episodeKey != null) {
					downloadedEpisodes.add(episodeKey);
				}
				filterEpisodeListView(episodeFilter.getText());
			}
		});

		contextMenu.getItems().add(marquerTelecharger);

		return contextMenu;
	}

	private void initFilters() {
		applySavedFilters.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent event) {
				filterEpisodeListView(episodeFilter.getText());
			}
		});

		episodeFilter.setOnKeyReleased(new EventHandler<KeyEvent>() {

			@Override
			public void handle(KeyEvent event) {
				filterEpisodeListView(episodeFilter.getText());
			}
		});

		categoryFilter.setOnKeyReleased(new EventHandler<KeyEvent>() {

			@Override
			public void handle(KeyEvent event) {
				filterTree(categoryFilter.getText());
			}

		});
	}

	private void filterTree(String text) {
		categoriesToHide.clear();
		String textUpper = text.toUpperCase();
		filterCategories(plugins, textUpper);
		loadTree(plugins);

		if (!text.isEmpty()) {
			expandAll(toDLTree.getRoot().getChildren());
		}
	}

	private void expandAll(Collection<TreeItem<CategoryDTO>> observableList) {
		for (TreeItem<CategoryDTO> treeItem : observableList) {
			treeItem.setExpanded(true);
			expandAll(treeItem.getChildren());
		}
	}

	private void filterCategories(Map<String, CategoryDTO> plugins, String textUpper) {
		for (Entry<String, CategoryDTO> pluginEntry : plugins.entrySet()) {
			if (!categoryPassFilter(pluginEntry.getValue(), textUpper)) {
				categoriesToHide.add(pluginEntry.getValue());
			}
		}

	}

	private final Set<CategoryDTO> categoriesToHide = new HashSet<>();

	private boolean categoryPassFilter(CategoryDTO category, String textUpper) {

		boolean passFilter = category.getName().toUpperCase().contains(textUpper);
		boolean hasChildrenToShow = categoriesPassFilter(category.getSubCategories(), textUpper);
		boolean show = passFilter || hasChildrenToShow;

		if (!show) {
			categoriesToHide.add(category);
		}

		return show;
	}

	private boolean categoriesPassFilter(Set<CategoryDTO> subCategories, String textUpper) {
		boolean catToShow = false;
		if (subCategories != null) {
			for (CategoryDTO categoryDTO : subCategories) {
				catToShow = categoryPassFilter(categoryDTO, textUpper) || catToShow;
			}
		}
		return catToShow;
	}

	private void updateEpisodePlaceholder(final Collection<EpisodeDTO> shownEpisodes) {
		final String text;
		if (currentEpisodes == null) {
			text = PLACEHOLDER_SELECT_CATEGORY;
		} else if (currentEpisodes.isEmpty()) {
			text = PLACEHOLDER_NO_EPISODE;
		} else if (shownEpisodes == null || shownEpisodes.isEmpty()) {
			text = PLACEHOLDER_NO_MATCH;
		} else {
			return;
		}
		episodeTableView.setPlaceholder(new Label(text));
	}

	/**
	 * Hides the date, duration and size columns when no episode of the current
	 * category provides that metadata, so the episode title gets the space.
	 */
	private void updateMetadataColumnsVisibility() {
		boolean hasDate = false;
		boolean hasDuration = false;
		boolean hasSize = false;
		if (currentEpisodes != null) {
			for (EpisodeDTO episode : currentEpisodes) {
				if (episode == null) {
					continue;
				}
				hasDate |= episode.getEpisodeDate() != null;
				hasDuration |= episode.getDurationSeconds() != null;
				hasSize |= episode.getSizeBytes() != null;
			}
		}
		dateColumn.setVisible(hasDate);
		durationColumn.setVisible(hasDuration);
		sizeColumn.setVisible(hasSize);
	}

	/**
	 * Sizes compact columns to their header/content and leaves the episode
	 * column flexible so it absorbs remaining table width.
	 */
	private void fitEpisodeColumnsToContent() {
		double maxName = 0.0d;
		double maxDate = 0.0d;
		double maxDuration = 0.0d;
		double maxSize = 0.0d;
		double maxStatus = 0.0d;
		double maxProgram = 0.0d;
		final ObservableList<EpisodeDTO> items = episodeTableView.getItems();
		if (items != null) {
			for (EpisodeDTO episode : items) {
				if (episode == null) {
					continue;
				}
				maxName = Math.max(maxName, TableColumnAutoSize.textWidth(episode.getName()));
				if (dateColumn.isVisible()) {
					maxDate = Math.max(maxDate, TableColumnAutoSize
							.textWidth(EpisodeMetadataFormatting.formatDate(episode.getEpisodeDate())));
				}
				if (durationColumn.isVisible()) {
					maxDuration = Math.max(maxDuration, TableColumnAutoSize.textWidth(
							EpisodeMetadataFormatting.formatDuration(episode.getDurationSeconds())));
				}
				if (sizeColumn.isVisible()) {
					maxSize = Math.max(maxSize, TableColumnAutoSize
							.textWidth(EpisodeMetadataFormatting.formatSize(episode.getSizeBytes())));
				}
				final var row = getModel().getProgressionModel().getAction(episode);
				maxStatus = Math.max(maxStatus, TableColumnAutoSize.textWidth(
						EpisodeDownloadStatusResolver.resolve(episode, downloadedEpisodes,
								row == null ? null : row.getState())));
				maxProgram = Math.max(maxProgram, TableColumnAutoSize
						.textWidth(EpisodeMetadataFormatting.formatProgramLinkLabel(episode)));
			}
		}
		// Keep room for the longest live status label even when none is shown yet.
		maxStatus = Math.max(maxStatus, TableColumnAutoSize.textWidth("Téléchargement"));
		TableColumnAutoSize.applyFlexible(nameColumn, maxName, 120.0d);
		if (dateColumn.isVisible()) {
			TableColumnAutoSize.applyFixed(dateColumn, maxDate);
		}
		if (durationColumn.isVisible()) {
			TableColumnAutoSize.applyFixed(durationColumn, maxDuration);
		}
		if (sizeColumn.isVisible()) {
			TableColumnAutoSize.applyFixed(sizeColumn, maxSize);
		}
		TableColumnAutoSize.applyFixed(statusColumn, maxStatus);
		TableColumnAutoSize.applyFixed(programColumn, maxProgram);
		// Button label plus horizontal padding around the control.
		TableColumnAutoSize.applyFixed(actionColumn,
				TableColumnAutoSize.textWidth("Télécharger") + 36.0d);
	}

	private void filterEpisodeListView(String text) {
		if (currentEpisodes == null) {
			return;
		}
		try {
			initEpisodeItems(filterEpisodeList(text, this.filterTypeChoice.getValue().isInclude()));
		} catch (java.util.regex.PatternSyntaxException invalid) {
			showInvalidFilter();
		}
	}

	private void showInvalidFilter() {
		initEpisodeItems(java.util.Collections.emptyList());
		episodeTableView.setPlaceholder(new Label("Filtre invalide. Vérifiez l’expression régulière."));
	}

	private Collection<EpisodeDTO> filterEpisodeList(String text, boolean include) {
		Collection<EpisodeDTO> filteredList = new LinkedList<>();
		if (currentEpisodes != null) {
			for (EpisodeDTO episodeDTO : currentEpisodes) {
				List<String> includeList = new ArrayList<>();
				List<String> excludeList = new ArrayList<>();
				if (applySavedFilters.isSelected()) {
					includeList.addAll(episodeDTO.getCategory().getInclude());
					excludeList.addAll(episodeDTO.getCategory().getExclude());
				}
				if (!text.isEmpty()) {
					if (include) {
						includeList.add(text);
					} else {
						excludeList.add(text);
					}
				}

				if (FilterUtils.filterByIncludeExcludeAndDownloaded(episodeDTO, includeList, excludeList)) {
					filteredList.add(episodeDTO);
				}
			}
		}

		return filteredList;
	}

	private void addTooltips() {
		refreshCategoryButton.setTooltip(new Tooltip("Rafraichir l'arbre des catégories."));
		cleanCategoryButton.setTooltip(new Tooltip("Enlever les catégories périmées."));
		indicationText.setText("Cochez des catégories pour les téléchargements automatiques. "
				+ "Sélectionnez un ou plusieurs épisodes puis utilisez « Télécharger la sélection » "
				+ "ou le menu contextuel. * = nouveau ou modifié depuis la dernière mise à jour.");
		downloadSelectedButton.setTooltip(new Tooltip(
				"Ajoute tous les épisodes sélectionnés dans la file (en ignorant les doublons)."));
	}

	private static boolean isHttpUrl(final EpisodeDTO episode) {
		return episode != null && episode.getId() != null
				&& DownloadUtils.isHttpUrl(episode.getId());
	}

	private void setCategoryMaintenanceButtonsDisabled(final boolean disabled) {
		categoryMaintenanceInProgress = disabled;
		refreshCategoryButton.setDisable(disabled);
		cleanCategoryButton.setDisable(disabled);
	}

	private void addButtonsActions() {
		refreshCategoryButton.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent event) {
				setCategoryMaintenanceButtonsDisabled(true);
				FxBackgroundRunner.start(new Runnable() {

			        @Override
			        public void run() {
				        Map<String, CategoryDTO> loaded = null;
				        try {
					        getController().getManager().updateGrabConfig();
					        loaded = new TreeMap<>(getController().loadCategories());
				        } finally {
					        final Map<String, CategoryDTO> toDisplay = loaded;
					        Platform.runLater(new Runnable() {

				                @Override
				                public void run() {
					                try {
						                if (toDisplay != null) {
							                plugins = toDisplay;
							                loadTree(plugins);
						                }
					                } finally {
						                setCategoryMaintenanceButtonsDisabled(false);
					                }
				                }
			                });
				        }
			        }
		        });
			}
		});
		cleanCategoryButton.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent event) {
				setCategoryMaintenanceButtonsDisabled(true);
				FxBackgroundRunner.start(new Runnable() {

					@Override
					public void run() {
						Map<String, CategoryDTO> loaded = null;
						try {
							getController().getManager().cleanCategories();
							loaded = new TreeMap<>(getController().loadCategories());
						} finally {
							final Map<String, CategoryDTO> toDisplay = loaded;
							Platform.runLater(new Runnable() {

								@Override
								public void run() {
									try {
										if (toDisplay != null) {
											plugins = toDisplay;
											loadTree(plugins);
										}
									} finally {
										setCategoryMaintenanceButtonsDisabled(false);
									}
								}
							});
						}
					}
				});
			}
		});
	}

	private void loadTree() {
		plugins = new TreeMap<>(getController().loadCategories());
		loadTree(plugins);
	}

	private void loadTree(Map<String, CategoryDTO> pluginsToDisplay) {
		TreeItem<CategoryDTO> root = new CategoryTreeItem(new CategoryDTO(null, "Chaines", "root", null));
		toDLTree.setRoot(root);
		toDLTree.setShowRoot(false);
		toDLTree.setCellFactory(forTreeView());
		for (CategoryDTO plugin : pluginsToDisplay.values()) {
			if (!categoriesToHide.contains(plugin)) {
				TreeItem<CategoryDTO> channelTreeItem = buildCategoryTreeItem(plugin);
				root.getChildren().add(channelTreeItem);
				addCategoriesToTree(channelTreeItem, plugin.getSubCategories());
			}
		}
	}

	private void addCategoriesToTree(TreeItem<CategoryDTO> treeItem, Collection<CategoryDTO> categories) {
		var children = showAllLevels || !categoryFilter.getText().isEmpty()
				? CategoryTreeCompaction.visibleCategories(categories, categoriesToHide::contains)
				: CategoryTreeCompaction.compactedChildren(categories, categoriesToHide::contains);
		for (CategoryDTO category : children) {
			addCategoryToTree(treeItem, category);
		}
	}

	private void addCategoryToTree(TreeItem<CategoryDTO> treeItem, CategoryDTO category) {
		if (!category.isDeleted() && !categoriesToHide.contains(category)) {
			final TreeItem<CategoryDTO> categoryTreeItem = buildCategoryTreeItem(category);
			treeItem.getChildren().add(categoryTreeItem);
			if (category.getSubCategories() != null && !category.getSubCategories().isEmpty()) {
				addCategoriesToTree(categoryTreeItem, category.getSubCategories());
			}
		}
	}

	private TreeItem<CategoryDTO> buildCategoryTreeItem(CategoryDTO category) {
		final CategoryTreeItem categoryTreeItem = new CategoryTreeItem(category);
		categoryTreeItem.setSelectionChangeHandler(new SelectionChangeHandler() {

			@Override
			public void onSelectionChange(CategoryTreeItem categoryTreeItem) {
				planTaskIfNot(new Runnable() {

			        @Override
			        public void run() {
				        saveTree();
			        }

		        });

			}
		});
		return categoryTreeItem;
	}

	private void saveTree() {
		if (plugins != null) {
			getController().getManager().saveGrabConfig(plugins);
		}
	}

	@Override
	public void update(UpdatePluginEvent event) {
	}

	@Override
	public void update(UpdatablePluginEvent event) {
	}

	@Override
	public void update(SearchEvent event) {
	}

	@Override
	public void update(final RetreiveEvent event) {
		if (event == null || event.getEpisode() == null) {
			return;
		}
		Platform.runLater(new Runnable() {
			@Override
			public void run() {
				if (event.getState() == EpisodeStateEnum.INDEXED
						|| event.getState() == EpisodeStateEnum.DOWNLOADED
						|| event.getState() == EpisodeStateEnum.READY) {
					if (downloadedEpisodes != null) {
						final String episodeKey = DownloadedDAO
								.buildEpisodeKey(event.getEpisode());
						if (episodeKey != null) {
							downloadedEpisodes.add(episodeKey);
						}
					}
				}
				if (episodeTableView != null) {
					episodeTableView.refresh();
				}
			}
		});
	}

	private int searchCount;
	private int searchSize;

	@Override
	public void update(final SearchCategoryEvent event) {
		Platform.runLater(new Runnable() {

			@Override
			public void run() {
				switch (event.getState()) {
				case STARTING:
					refreshCategoryButton.setDisable(true);
					searchCount = 0;
					searchSize = Integer.parseInt(event.getInfo());
					searchCategoryProgress.setProgress(searchProgress());
					setSearchProgressVisible(true);
					searchCategoryStatus.setText(searchStatusText());
					break;
				case CATEGORIES_BUILT:
					searchCount++;
					searchCategoryProgress.setProgress(searchProgress());
					searchCategoryStatus.setText(searchStatusText());
					break;
				case ALL_DONE:
					if (!categoryMaintenanceInProgress) {
						refreshCategoryButton.setDisable(false);
					}
					searchCategoryProgress.setProgress(1);
					setSearchProgressVisible(false);
					searchCategoryStatus.setText("Recherche terminée ("
							+ new SimpleDateFormat("HH:mm").format(new Date()) + ")");
					break;
				default:
					break;
				}
			}

		});
	}

	private double searchProgress() {
		return searchSize <= 0 ? ProgressIndicator.INDETERMINATE_PROGRESS
				: Math.min(1d, (double) searchCount / searchSize);
	}

	private String searchStatusText() {
		return "Recherche des catégories… " + Math.min(searchCount, Math.max(searchSize, 0))
				+ "/" + Math.max(searchSize, 0);
	}

	private void setSearchProgressVisible(final boolean visible) {
		searchCategoryProgress.setVisible(visible);
		searchCategoryProgress.setManaged(visible);
	}

	private static final StringConverter<TreeItem<CategoryDTO>> STR_CONVERTER = new StringConverter<TreeItem<CategoryDTO>>() {
		@Override
		public String toString(TreeItem<CategoryDTO> treeItem) {
			return (treeItem == null || treeItem.getValue() == null) ? ""
					: treeItem.getValue().getName();
		}

		@Override
		public TreeItem<CategoryDTO> fromString(String string) {
			return new TreeItem<CategoryDTO>();
		}
	};

	private static Callback<TreeView<CategoryDTO>, TreeCell<CategoryDTO>> forTreeView(
	        final Callback<TreeItem<CategoryDTO>, ObservableValue<Boolean>> getSelectedProperty) {
		return new Callback<TreeView<CategoryDTO>, TreeCell<CategoryDTO>>() {
			@Override
			public TreeCell<CategoryDTO> call(TreeView<CategoryDTO> list) {
				return new MyCheckBoxTreeCell<CategoryDTO>(STR_CONVERTER) {

			        @Override
			        protected boolean showCheckBox(CategoryDTO item) {
				        return item.isDownloadable();
			        }

			        @Override
			        protected boolean isDeleted(CategoryDTO item) {
				        return item.getState() == StatusEnum.DELETED;
			        }

			        @Override
			        protected boolean isBold(CategoryDTO item) {
				        return item.isSelected() || item.hasSelectedSubCategory();
			        }

			        @Override
			        protected boolean isNew(CategoryDTO item) {
				        return item.getState() == StatusEnum.NEW || item.hasSubCategoryWithState(StatusEnum.NEW);
			        }

			        @Override
			        protected boolean isFailed(CategoryDTO item) {
				        return item.getState() == StatusEnum.DELETED;
			        }

		        };
			}
		};
	}

	public static Callback<TreeView<CategoryDTO>, TreeCell<CategoryDTO>> forTreeView() {
		Callback<TreeItem<CategoryDTO>, ObservableValue<Boolean>> getSelectedProperty = new Callback<TreeItem<CategoryDTO>, ObservableValue<Boolean>>() {
			@Override
			public ObservableValue<Boolean> call(TreeItem<CategoryDTO> item) {
				if (item instanceof CheckBoxTreeItem) {
					return ((CheckBoxTreeItem<CategoryDTO>) item).selectedProperty();
				}
				return null;
			}
		};
		return forTreeView(getSelectedProperty);
	}
}
