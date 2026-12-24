package com.dabi.habitv.tray.model;

import static org.junit.Assert.*;

import org.junit.Test;

import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.core.event.EpisodeStateEnum;

public class ProgressionModelIdentityTest {
	@Test
	public void clearKeepsRecoverableWorkAndDiscardRemovesOnlyTheMatchingRow() {
		var model = new ProgressionModel();
		var category = new CategoryDTO("provider", "show", "category", "mp4");
		var active = new EpisodeDTO(category, "title", "first");
		var failed = new EpisodeDTO(category, "title", "second");
		var done = new EpisodeDTO(category, "title", "third");
		model.updateActionProgress(active, EpisodeStateEnum.DOWNLOAD_STARTING, "", null);
		model.updateActionProgress(failed, EpisodeStateEnum.DOWNLOAD_FAILED, "", null);
		model.updateActionProgress(done, EpisodeStateEnum.READY, "", null);
		model.clear();
		assertNull(model.getAction(done));
		assertNotNull(model.getAction(active));
		model.updateActionProgress(new EpisodeDTO(category, "new", "first"), EpisodeStateEnum.DISCARDED, "", null);
		assertNull(model.getAction(active));
		assertNotNull(model.getAction(failed));
	}


	@Test
	public void failedEpisodesWithMissingTitlesRemainVisibleAndRemovable() {
		final var model = new ProgressionModel();
		final var category = new CategoryDTO("provider", "show", "category", "mp4");
		final var unnamed = new EpisodeDTO(category, null, "first");
		final var named = new EpisodeDTO(category, "title", "second");
		model.updateActionProgress(unnamed, EpisodeStateEnum.DOWNLOAD_FAILED, "", null);
		model.updateActionProgress(named, EpisodeStateEnum.DOWNLOAD_FAILED, "", null);
		final var rows = model.getEpisodeName2ActionProgress();
		assertEquals(2, rows.size());
		assertSame(named, rows.iterator().next().getEpisode());
		assertTrue(model.removeInactive(model.getAction(unnamed)));
		assertNotNull(model.getAction(named));
	}

	@Test
	public void sameIdAcrossProvidersAndRenamedExportRemainIndependent() {
		final ProgressionModel model = new ProgressionModel();
		final var category = new CategoryDTO("first", "show", "category", "mp4");
		final var first = new EpisodeDTO(category, "title", "id");
		final var renamed = new EpisodeDTO(category, "new", "id");
		final var second = new EpisodeDTO(new CategoryDTO("second", "show", "category", "mp4"), "title", "id");
		model.updateActionProgress(first, EpisodeStateEnum.TO_DOWNLOAD, "", null);
		model.updateActionProgress(second, EpisodeStateEnum.TO_DOWNLOAD, "", null);
		model.updateActionProgress(renamed, EpisodeStateEnum.TO_EXPORT, "", null);
		model.updateActionProgress(renamed, EpisodeStateEnum.STOPPED, "", null);
		assertEquals(2, model.getEpisodeName2ActionProgress().size());
		assertSame(model.getAction(first), model.getAction(renamed));
		assertSame(renamed, model.getAction(first).getEpisode());
		assertTrue(model.getAction(first).restartExportOnly());
		assertEquals(EpisodeStateEnum.TO_DOWNLOAD, model.getAction(second).getState());
		model.clear();
		assertNotNull(model.getAction(first));
		assertFalse(model.removeInactive(model.getAction(second)));
		assertTrue(model.removeInactive(model.getAction(first)));
		assertNull(model.getAction(first));
		assertNotNull(model.getAction(second));
	}
}
