package com.dabi.habitv.tray.controller.todl;

import static org.junit.Assert.assertEquals;

import java.util.Set;

import org.junit.Test;

import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.core.dao.DownloadedDAO;
import com.dabi.habitv.core.event.EpisodeStateEnum;

public class EpisodeDownloadStatusResolverTest {
	@Test
	public void currentAttemptTakesPrecedenceOverHistory() {
		var episode = new EpisodeDTO(new CategoryDTO("channel", "show", "category", "mp4"), "title", "id");
		var history = Set.of(DownloadedDAO.buildEpisodeKey(episode));
		assertEquals("En file", EpisodeDownloadStatusResolver.resolve(episode, history, EpisodeStateEnum.TO_DOWNLOAD));
		assertEquals("Téléchargement", EpisodeDownloadStatusResolver.resolve(episode, history,
				EpisodeStateEnum.DOWNLOAD_STARTING));
		assertEquals("Téléchargé", EpisodeDownloadStatusResolver.resolve(episode, history, null));
	}
}
