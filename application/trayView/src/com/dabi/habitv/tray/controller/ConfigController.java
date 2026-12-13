package com.dabi.habitv.tray.controller;

import javafx.scene.Node;

import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.collections.FXCollections;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import com.dabi.habitv.api.plugin.holder.HelperVideoQuality;
import com.dabi.habitv.api.plugin.holder.YtDlpDownloadSettings;
import com.dabi.habitv.core.config.Tf1PlusReplayHelperValues;
import com.dabi.habitv.core.config.UserConfig;
import com.dabi.habitv.core.config.YoutubeApiKeyConfig;
import com.dabi.habitv.tray.Popin;

public class ConfigController extends BaseController {

	private TextField downloadOuput;

	private TextField nbrMaxAttempts;

	private TextField daemonCheckTimeSec;

	private CheckBox autoUpdate;

	private TextField youtubeApiKey;

	private TextField tf1plusEmail;

	private PasswordField tf1plusPassword;

	private TextField tf1plusDevicePath;

	private TextField tf1plusNM3u8dlRe;

	private TextField maxConcurrentDownloads;

	private CheckBox embedSubtitles;

	private ComboBox<String> helperVideoQuality;

	private ComboBox<String> ytdlpQualityProfile;

	private TextField ytdlpCustomFormat;

	private TextField ytdlpCookiesFromBrowser;

	private TextField ytdlpSubtitleLanguages;

	private CheckBox ytdlpWriteSubtitles;

	private TextField ytdlpExpertArgs;

	private static final String[] HELPER_QUALITY_LABELS = new String[] {
			"Meilleure qualité (défaut)", "1080p maximum", "720p", "480p" };

	private static final String[] YTDLP_QUALITY_LABELS = new String[] {
			"Meilleure qualité (défaut)", "1080p maximum", "720p", "Audio seul",
			"Format personnalisé" };

	public ConfigController(TextField downloadOuput, TextField nbrMaxAttempts,
			TextField daemonCheckTimeSec, CheckBox autoUpdate,
			TextField youtubeApiKey, TextField tf1plusEmail, PasswordField tf1plusPassword,
			TextField tf1plusDevicePath, TextField tf1plusNM3u8dlRe,
			TextField maxConcurrentDownloads, CheckBox embedSubtitles,
			ComboBox<String> helperVideoQuality, ComboBox<String> ytdlpQualityProfile,
			TextField ytdlpCustomFormat, TextField ytdlpCookiesFromBrowser,
			TextField ytdlpSubtitleLanguages, CheckBox ytdlpWriteSubtitles,
			TextField ytdlpExpertArgs) {
		super();
		this.downloadOuput = downloadOuput;
		this.nbrMaxAttempts = nbrMaxAttempts;
		this.daemonCheckTimeSec = daemonCheckTimeSec;
		this.autoUpdate = autoUpdate;
		this.youtubeApiKey = youtubeApiKey;
		this.tf1plusEmail = tf1plusEmail;
		this.tf1plusPassword = tf1plusPassword;
		this.tf1plusDevicePath = tf1plusDevicePath;
		this.tf1plusNM3u8dlRe = tf1plusNM3u8dlRe;
		this.maxConcurrentDownloads = maxConcurrentDownloads;
		this.embedSubtitles = embedSubtitles;
		this.helperVideoQuality = helperVideoQuality;
		this.ytdlpQualityProfile = ytdlpQualityProfile;
		this.ytdlpCustomFormat = ytdlpCustomFormat;
		this.ytdlpCookiesFromBrowser = ytdlpCookiesFromBrowser;
		this.ytdlpSubtitleLanguages = ytdlpSubtitleLanguages;
		this.ytdlpWriteSubtitles = ytdlpWriteSubtitles;
		this.ytdlpExpertArgs = ytdlpExpertArgs;
	}

	public void init() {
		helperVideoQuality.setItems(FXCollections.observableArrayList(HELPER_QUALITY_LABELS));
		ytdlpQualityProfile.setItems(FXCollections.observableArrayList(YTDLP_QUALITY_LABELS));
		loadConfig();
		addButtonActions();
		addTooltips();
	}

	private void addTooltips() {
		final Tooltip downloadOutputTooltip = new Tooltip(buildDownloadOutputTokenHelp());
		downloadOutputTooltip.setMaxWidth(520);
		downloadOuput.setTooltip(downloadOutputTooltip);

		nbrMaxAttempts
				.setTooltip(new Tooltip(
						"Nombre de tentatives de téléchargement d'un épisode avant d'arrêter de retenter."));
		daemonCheckTimeSec
				.setTooltip(new Tooltip(
						"Période de temps entre 2 recherches automatiques de téléchargement."));
		autoUpdate.setTooltip(new Tooltip(
				"si coché habiTv se mettra à jour automatiquement."));
		youtubeApiKey.setTooltip(new Tooltip(
				"Clé API YouTube Data v3. Laissez vide pour utiliser la variable d'environnement ou l'option Java."));
		tf1plusEmail.setTooltip(new Tooltip(
				"Compte TF1+ pour le replay premium. Enregistré dans configuration.xml (comme la clé YouTube)."));
		tf1plusPassword.setTooltip(new Tooltip(
				"Mot de passe TF1+. Enregistré localement dans configuration.xml ; ne pas partager ce fichier."));
		tf1plusDevicePath.setTooltip(new Tooltip(
				"Chemin absolu vers le fichier device local requis pour le replay TF1+ protégé (fichier .wvd ou équivalent)."));
		tf1plusNM3u8dlRe.setTooltip(new Tooltip(
				"Chemin vers N_m3u8DL-RE.exe pour télécharger les flux DASH TF1+ protégés. Alternative : MediaFlow dans configuration.xml."));
		maxConcurrentDownloads.setTooltip(new Tooltip(
				"Nombre maximum de téléchargements d'épisodes exécutés en même temps (minimum 1)."));
		embedSubtitles.setTooltip(new Tooltip(
				"Intègre les sous-titres dans la vidéo téléchargée lorsqu'ils sont disponibles. Nécessite ffmpeg via le post-traitement yt-dlp."));
		helperVideoQuality.setTooltip(new Tooltip(
				"Qualité source pour les helpers locaux. Choisit une piste plus légère au téléchargement, sans réencodage."));
		ytdlpQualityProfile.setTooltip(new Tooltip(
				"Profil de qualité yt-dlp pour les téléchargements vidéo (plugin youtube / yt-dlp)."));
		ytdlpCustomFormat.setTooltip(new Tooltip(
				"Chaîne -f yt-dlp utilisée quand le profil est « Format personnalisé »."));
		ytdlpCookiesFromBrowser.setTooltip(new Tooltip(
				"Optionnel. Exemple : firefox ou chrome:Default. Laissez vide pour désactiver. HabiTV n'enregistre pas de cookies bruts."));
		ytdlpSubtitleLanguages.setTooltip(new Tooltip(
				"Liste de langues yt-dlp (--sub-langs) pour l'intégration ou l'écriture de sous-titres."));
		ytdlpWriteSubtitles.setTooltip(new Tooltip(
				"Écrit des fichiers de sous-titres séparés (--write-subs). Les sous-titres auto-générés restent désactivés."));
		ytdlpExpertArgs.setTooltip(new Tooltip(
				"Arguments yt-dlp supplémentaires (section avancée). Peuvent contenir des secrets : évitez de partager les journaux."));
	}

	/**
	 * Help text for {@code downloadOuput} tokens (legacy + semantic + MEDIA_SERVER).
	 */
	static String buildDownloadOutputTokenHelp() {
		return "Modèle de stockage des téléchargements. Tokens supportés :\n"
				+ "\n"
				+ "Profil MEDIA_SERVER (défaut nouvelles configs, Plex/Jellyfin/Kodi) :\n"
				+ "#MEDIA_SERVER_PATH# : chemin relatif complet (dossiers + fichier)\n"
				+ "  Défaut : {user.home}/Downloads/#MEDIA_SERVER_PATH#\n"
				+ "\n"
				+ "Métadonnées sémantiques (si le fournisseur les fournit) :\n"
				+ "#SERIES_NAME# / #SHOW_NAME# : titre de série / émission\n"
				+ "#EPISODE_TITLE# : titre d'épisode (normalisé)\n"
				+ "#SEASON_NUMBER# : numéro de saison\n"
				+ "#EPISODE_NUMBER# : numéro d'épisode TV\n"
				+ "#SEASON_EPISODE# : S01E03 (seulement si saison ET épisode connus)\n"
				+ "#AIR_DATE# / #EPISODE_DATE# : date de diffusion (défaut yyyy-MM-dd)\n"
				+ "#AIR_DATE§yyyyMMdd# : même date avec format personnalisé après §\n"
				+ "\n"
				+ "Tokens historiques (compatibilité) :\n"
				+ "#EPISODE# / #EPISODE_NAME# : nom d'épisode (affichage fournisseur)\n"
				+ "#EPISODE_UNTOUCHED# : nom d'épisode sans sanitization\n"
				+ "#CHANNEL# / #PLUGIN# / #PROVIDER# : nom du fournisseur\n"
				+ "#CATEGORY# / #TVSHOW_NAME# : nom de la catégorie Habitv\n"
				+ "#EXTENSION# : extension du fichier\n"
				+ "#NUM# : compteur legacy (pas le numéro d'épisode TV)\n"
				+ "#DATE§pattern# / #DATETIME§pattern# : date de téléchargement (pas la diffusion); §pattern obligatoire (ex. #DATE§yyyyMMdd#)\n"
				+ "\n"
				+ "Options communes :\n"
				+ "§longueur (ex. #EPISODE§40#) : tronque les tokens texte qui acceptent une longueur.\n"
				+ "§format (ex. #AIR_DATE§yyyyMMdd#, #DATE§yyyyMMdd#) : format pour les tokens de date.\n"
				+ "Suffixe _CUT (ex. #EPISODE_NAME_CUT#) : tronque à fileNameCutSize.\n"
				+ "§ n'est pas toujours une longueur : son sens dépend du token.";
	}

	private void loadConfig() {
		UserConfig userConfig = getController().loadUserConfig();
		downloadOuput.setText(userConfig.getDownloadOuput());
		nbrMaxAttempts.setText(String.valueOf(userConfig.getMaxAttempts()));
		daemonCheckTimeSec.setText(String.valueOf(userConfig
				.getDemonCheckTime()));
		autoUpdate.setSelected(userConfig.updateOnStartup());
		youtubeApiKey.setText(userConfig.getYoutubeApiKey());
		tf1plusEmail.setText(userConfig.getTf1PlusEmail());
		tf1plusPassword.setText(userConfig.getTf1PlusPassword());
		tf1plusDevicePath.setText(userConfig.getTf1PlusDevicePath());
		tf1plusNM3u8dlRe.setText(userConfig.getTf1PlusNM3u8dlRe());
		maxConcurrentDownloads.setText(String.valueOf(Math.max(1,
				userConfig.getMaxConcurrentDownloads())));
		embedSubtitles.setSelected(userConfig.getEmbedSubtitles());
		helperVideoQuality.getSelectionModel().select(
				helperQualityLabelForProfile(userConfig.getHelperVideoQuality()));
		final YtDlpDownloadSettings ytDlp = userConfig.getYtDlpDownloadSettings();
		ytdlpQualityProfile.getSelectionModel().select(
				qualityLabelForProfile(ytDlp.getQualityProfile()));
		ytdlpCustomFormat.setText(ytDlp.getCustomFormat() == null ? "" : ytDlp.getCustomFormat());
		ytdlpCookiesFromBrowser.setText(ytDlp.getCookiesFromBrowser() == null ? ""
				: ytDlp.getCookiesFromBrowser());
		ytdlpSubtitleLanguages.setText(ytDlp.getSubtitleLanguages());
		ytdlpWriteSubtitles.setSelected(ytDlp.isWriteSubtitles());
		ytdlpExpertArgs.setText(ytDlp.getExpertArgs() == null ? "" : ytDlp.getExpertArgs());
		updateYtDlpCustomFormatDisabled();
	}

	private void addButtonActions() {

		final Runnable saveDlOupput = new Runnable() {

			@Override
			public void run() {
				UserConfig userConfig = getController().loadUserConfig();
				if (!userConfig.getDownloadOuput().equals(
						downloadOuput.getText())) {
					userConfig.setDownloadOuput(downloadOuput.getText());
					saveConfig(userConfig);
				}
			}

		};

		triggersave(downloadOuput, saveDlOupput);

		Runnable saveMaxAttemps = new Runnable() {

			@Override
			public void run() {
				UserConfig userConfig = getController().loadUserConfig();
				final Integer currentValue = userConfig.getMaxAttempts();
				final Integer maxAttempts = parsePositiveInteger(nbrMaxAttempts.getText());
				if (maxAttempts == null) {
					nbrMaxAttempts.setText(String.valueOf(currentValue));
					new Popin().show("Configuration invalide",
							"Le nombre maximum de tentatives doit être un entier supérieur ou égal à 1.");
					return;
				}
				nbrMaxAttempts.setText(String.valueOf(maxAttempts.intValue()));
				if (!currentValue.equals(maxAttempts)) {
					userConfig.setMaxAttempts(maxAttempts);
					saveConfig(userConfig);
				}
			}
		};

		triggersave(nbrMaxAttempts, saveMaxAttemps);

		Runnable saveDaemonCheck = new Runnable() {

			@Override
			public void run() {
				UserConfig userConfig = getController().loadUserConfig();
				final Integer currentValue = userConfig.getDemonCheckTime();
				final Integer demonCheckTime = parsePositiveInteger(daemonCheckTimeSec.getText());
				if (demonCheckTime == null) {
					daemonCheckTimeSec.setText(String.valueOf(currentValue));
					new Popin().show("Configuration invalide",
							"La période entre deux recherches doit être un entier supérieur ou égal à 1.");
					return;
				}
				daemonCheckTimeSec.setText(String.valueOf(demonCheckTime.intValue()));
				if (!currentValue.equals(demonCheckTime)) {
					userConfig.setDemonCheckTime(demonCheckTime);
					saveConfig(userConfig);
				}
			}
		};
		triggersave(daemonCheckTimeSec, saveDaemonCheck);

		Runnable saveYoutubeApiKey = new Runnable() {

			@Override
			public void run() {
				UserConfig userConfig = getController().loadUserConfig();
				String currentValue = userConfig.getYoutubeApiKey();
				String newValue = YoutubeApiKeyConfig.sanitizePlainConfigValue(normalize(youtubeApiKey.getText()));
				if (currentValue == null ? newValue != null
						: !currentValue.equals(newValue)) {
					userConfig.setYoutubeApiKey(newValue);
					saveConfig(userConfig);
				}
			}
		};
		triggersave(youtubeApiKey, saveYoutubeApiKey);

		Runnable saveTf1plusEmail = new Runnable() {

			@Override
			public void run() {
				UserConfig userConfig = getController().loadUserConfig();
				String currentValue = userConfig.getTf1PlusEmail();
				String newValue = Tf1PlusReplayHelperValues.sanitizePlainValue(normalize(tf1plusEmail.getText()));
				if (currentValue == null ? newValue != null : !currentValue.equals(newValue)) {
					userConfig.setTf1PlusEmail(newValue);
					saveConfig(userConfig);
				}
			}
		};
		triggersave(tf1plusEmail, saveTf1plusEmail);

		Runnable saveTf1plusPassword = new Runnable() {

			@Override
			public void run() {
				UserConfig userConfig = getController().loadUserConfig();
				String currentValue = userConfig.getTf1PlusPassword();
				String newValue = Tf1PlusReplayHelperValues.sanitizePlainValue(normalize(tf1plusPassword.getText()));
				if (currentValue == null ? newValue != null : !currentValue.equals(newValue)) {
					userConfig.setTf1PlusPassword(newValue);
					saveConfig(userConfig);
				}
			}
		};
		triggersave(tf1plusPassword, saveTf1plusPassword);

		Runnable saveTf1plusDevicePath = new Runnable() {

			@Override
			public void run() {
				UserConfig userConfig = getController().loadUserConfig();
				String currentValue = userConfig.getTf1PlusDevicePath();
				String newValue = Tf1PlusReplayHelperValues.sanitizePlainValue(normalize(tf1plusDevicePath.getText()));
				if (currentValue == null ? newValue != null : !currentValue.equals(newValue)) {
					userConfig.setTf1PlusDevicePath(newValue);
					saveConfig(userConfig);
				}
			}
		};
		triggersave(tf1plusDevicePath, saveTf1plusDevicePath);

		Runnable saveTf1plusNM3u8dlRe = new Runnable() {

			@Override
			public void run() {
				UserConfig userConfig = getController().loadUserConfig();
				String currentValue = userConfig.getTf1PlusNM3u8dlRe();
				String newValue = Tf1PlusReplayHelperValues.sanitizePlainValue(normalize(tf1plusNM3u8dlRe.getText()));
				if (currentValue == null ? newValue != null : !currentValue.equals(newValue)) {
					userConfig.setTf1PlusNM3u8dlRe(newValue);
					saveConfig(userConfig);
				}
			}
		};
		triggersave(tf1plusNM3u8dlRe, saveTf1plusNM3u8dlRe);

		Runnable saveMaxConcurrent = new Runnable() {

			@Override
			public void run() {
				UserConfig userConfig = getController().loadUserConfig();
				final int currentValue = Math.max(1, userConfig.getMaxConcurrentDownloads());
				final Integer newValue = parsePositiveInteger(maxConcurrentDownloads.getText());
				if (newValue == null) {
					maxConcurrentDownloads.setText(String.valueOf(currentValue));
					new Popin().show("Configuration invalide",
							"Le nombre maximum de téléchargements simultanés doit être un entier supérieur ou égal à 1.");
					return;
				}
				maxConcurrentDownloads.setText(String.valueOf(newValue.intValue()));
				if (userConfig.getMaxConcurrentDownloads() != newValue.intValue()) {
					userConfig.setMaxConcurrentDownloads(newValue);
					saveConfig(userConfig);
				}
			}
		};
		triggersave(maxConcurrentDownloads, saveMaxConcurrent);

		autoUpdate.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent arg0) {
				UserConfig userConfig = getController().loadUserConfig();
				userConfig.setUpdateOnStartup(autoUpdate.isSelected());
				saveConfig(userConfig);
			}
		});

		embedSubtitles.setOnAction(new EventHandler<ActionEvent>() {

			@Override
			public void handle(ActionEvent arg0) {
				UserConfig userConfig = getController().loadUserConfig();
				userConfig.setEmbedSubtitles(embedSubtitles.isSelected());
				if (embedSubtitles.isSelected()) {
					ytdlpWriteSubtitles.setSelected(false);
				}
				saveConfig(userConfig);
				saveYtDlpSettingsIfChanged();
			}
		});

		final Runnable saveYtDlpSettings = new Runnable() {
			@Override
			public void run() {
				saveYtDlpSettingsIfChanged();
			}
		};
		triggersave(ytdlpCustomFormat, saveYtDlpSettings);
		triggersave(ytdlpCookiesFromBrowser, saveYtDlpSettings);
		triggersave(ytdlpSubtitleLanguages, saveYtDlpSettings);
		triggersave(ytdlpExpertArgs, saveYtDlpSettings);

		helperVideoQuality.setOnAction(new EventHandler<ActionEvent>() {
			@Override
			public void handle(ActionEvent event) {
				saveHelperVideoQualityIfChanged();
			}
		});

		ytdlpQualityProfile.setOnAction(new EventHandler<ActionEvent>() {
			@Override
			public void handle(ActionEvent event) {
				updateYtDlpCustomFormatDisabled();
				saveYtDlpSettingsIfChanged();
			}
		});

		ytdlpWriteSubtitles.setOnAction(new EventHandler<ActionEvent>() {
			@Override
			public void handle(ActionEvent event) {
				if (ytdlpWriteSubtitles.isSelected()) {
					embedSubtitles.setSelected(false);
				}
				saveYtDlpSettingsIfChanged();
			}
		});
	}

	private void saveHelperVideoQualityIfChanged() {
		final UserConfig userConfig = getController().loadUserConfig();
		final String updated = helperQualityProfileForLabel(helperVideoQuality.getSelectionModel()
				.getSelectedItem());
		if (!updated.equals(userConfig.getHelperVideoQuality())) {
			userConfig.setHelperVideoQuality(updated);
			saveConfig(userConfig);
		}
	}

	private void saveYtDlpSettingsIfChanged() {
		final UserConfig userConfig = getController().loadUserConfig();
		final YtDlpDownloadSettings updated = readYtDlpSettingsFromUi();
		final YtDlpDownloadSettings current = userConfig.getYtDlpDownloadSettings();
		if (!settingsEqual(current, updated)) {
			userConfig.setYtDlpDownloadSettings(updated);
			saveConfig(userConfig);
		}
	}

	private YtDlpDownloadSettings readYtDlpSettingsFromUi() {
		final String profile = qualityProfileForLabel(ytdlpQualityProfile.getSelectionModel()
				.getSelectedItem());
		final String customFormat = normalize(ytdlpCustomFormat.getText());
		return new YtDlpDownloadSettings(profile, customFormat,
				normalize(ytdlpCookiesFromBrowser.getText()),
				normalize(ytdlpSubtitleLanguages.getText()) == null
						? YtDlpDownloadSettings.DEFAULT_SUBTITLE_LANGUAGES
						: ytdlpSubtitleLanguages.getText().trim(),
				ytdlpWriteSubtitles.isSelected(), normalize(ytdlpExpertArgs.getText()));
	}

	private void updateYtDlpCustomFormatDisabled() {
		final boolean custom = YtDlpDownloadSettings.QUALITY_CUSTOM
				.equals(qualityProfileForLabel(ytdlpQualityProfile.getSelectionModel().getSelectedItem()));
		ytdlpCustomFormat.setDisable(!custom);
	}

	private static boolean settingsEqual(final YtDlpDownloadSettings left,
			final YtDlpDownloadSettings right) {
		return left.getQualityProfile().equals(right.getQualityProfile())
				&& nullSafeEquals(left.getCustomFormat(), right.getCustomFormat())
				&& nullSafeEquals(left.getCookiesFromBrowser(), right.getCookiesFromBrowser())
				&& left.getSubtitleLanguages().equals(right.getSubtitleLanguages())
				&& left.isWriteSubtitles() == right.isWriteSubtitles()
				&& nullSafeEquals(left.getExpertArgs(), right.getExpertArgs());
	}

	private static boolean nullSafeEquals(final String left, final String right) {
		return left == null ? right == null : left.equals(right);
	}

	private static String helperQualityProfileForLabel(final String label) {
		if (label == null) {
			return HelperVideoQuality.BEST;
		}
		for (int i = 0; i < HELPER_QUALITY_LABELS.length; i++) {
			if (HELPER_QUALITY_LABELS[i].equals(label)) {
				switch (i) {
				case 1:
					return HelperVideoQuality.MAX_1080P;
				case 2:
					return HelperVideoQuality.P720;
				case 3:
					return HelperVideoQuality.P480;
				default:
					return HelperVideoQuality.BEST;
				}
			}
		}
		return HelperVideoQuality.BEST;
	}

	private static String helperQualityLabelForProfile(final String profile) {
		final String normalized = HelperVideoQuality.normalize(profile);
		if (HelperVideoQuality.MAX_1080P.equals(normalized)) {
			return HELPER_QUALITY_LABELS[1];
		}
		if (HelperVideoQuality.P720.equals(normalized)) {
			return HELPER_QUALITY_LABELS[2];
		}
		if (HelperVideoQuality.P480.equals(normalized)) {
			return HELPER_QUALITY_LABELS[3];
		}
		return HELPER_QUALITY_LABELS[0];
	}

	private static String qualityProfileForLabel(final String label) {
		if (label == null) {
			return YtDlpDownloadSettings.QUALITY_BEST;
		}
		for (int i = 0; i < YTDLP_QUALITY_LABELS.length; i++) {
			if (YTDLP_QUALITY_LABELS[i].equals(label)) {
				switch (i) {
				case 1:
					return YtDlpDownloadSettings.QUALITY_MAX_1080P;
				case 2:
					return YtDlpDownloadSettings.QUALITY_720P;
				case 3:
					return YtDlpDownloadSettings.QUALITY_AUDIO_ONLY;
				case 4:
					return YtDlpDownloadSettings.QUALITY_CUSTOM;
				default:
					return YtDlpDownloadSettings.QUALITY_BEST;
				}
			}
		}
		return YtDlpDownloadSettings.QUALITY_BEST;
	}

	private static String qualityLabelForProfile(final String profile) {
		final String normalized = YtDlpDownloadSettings.normalizeQualityProfile(profile);
		if (YtDlpDownloadSettings.QUALITY_MAX_1080P.equals(normalized)) {
			return YTDLP_QUALITY_LABELS[1];
		}
		if (YtDlpDownloadSettings.QUALITY_720P.equals(normalized)) {
			return YTDLP_QUALITY_LABELS[2];
		}
		if (YtDlpDownloadSettings.QUALITY_AUDIO_ONLY.equals(normalized)) {
			return YTDLP_QUALITY_LABELS[3];
		}
		if (YtDlpDownloadSettings.QUALITY_CUSTOM.equals(normalized)) {
			return YTDLP_QUALITY_LABELS[4];
		}
		return YTDLP_QUALITY_LABELS[0];
	}

	private void triggersave(final Node eventTarget, final Runnable toExecute) {
		eventTarget.focusedProperty().addListener(
				new ChangeListener<Boolean>() {

					@Override
					public void changed(
							ObservableValue<? extends Boolean> arg0,
							Boolean arg1, Boolean focus) {
						if (!focus) {
							planTaskIfNot(toExecute);
						}
					}
				});
	}

	private void saveConfig(UserConfig userConfig) {
		getController().saveConfig(userConfig);
		new Popin()
				.show("Configuration sauvegardée",
						"La configuration a été sauvegardée.\n"
								+ "Les réglages TF1+ (identifiants, device, N_m3u8DL-RE) sont pris en compte immédiatement.\n"
								+ "Les autres réglages peuvent nécessiter un redémarrage de l'application.");
	}

	private String normalize(String value) {
		if (value == null) {
			return null;
		}
		String trimmed = value.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

	private Integer parsePositiveInteger(String value) {
		try {
			final int parsed = Integer.parseInt(value == null ? "" : value.trim());
			return parsed < 1 ? Integer.valueOf(1) : Integer.valueOf(parsed);
		} catch (NumberFormatException e) {
			return null;
		}
	}
}
