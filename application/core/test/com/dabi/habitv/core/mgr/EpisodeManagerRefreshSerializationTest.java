package com.dabi.habitv.core.mgr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Test;

import com.dabi.habitv.api.plugin.api.PluginProviderInterface;
import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.holder.DownloaderPluginHolder;
import com.dabi.habitv.api.plugin.holder.ExporterPluginHolder;
import com.dabi.habitv.api.plugin.holder.ProviderPluginHolder;

/**
 * Overlapping refresh cycles must not start a second SearchTask for the same
 * provider while one is still queued or active.
 */
public class EpisodeManagerRefreshSerializationTest {

	private static final String PROVIDER = "test-provider";

	private EpisodeManager episodeManager;

	@After
	public void tearDown() {
		if (episodeManager != null) {
			episodeManager.forceEnd();
		}
	}

	@Test
	public void retreiveEpisodeSkipsOverlappingProviderSearch() throws Exception {
		final CountDownLatch enteredFindEpisode = new CountDownLatch(1);
		final CountDownLatch releaseFindEpisode = new CountDownLatch(1);
		final AtomicInteger findEpisodeCalls = new AtomicInteger();

		final PluginProviderInterface provider = new PluginProviderInterface() {
			@Override
			public String getName() {
				return PROVIDER;
			}

			@Override
			public Set<EpisodeDTO> findEpisode(final CategoryDTO category) {
				findEpisodeCalls.incrementAndGet();
				enteredFindEpisode.countDown();
				try {
					assertTrue(releaseFindEpisode.await(5, TimeUnit.SECONDS));
				} catch (final InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new AssertionError("Interrupted while holding search", e);
				}
				return Collections.emptySet();
			}

			@Override
			public Set<CategoryDTO> findCategory() {
				return Collections.emptySet();
			}
		};

		final String indexDir = new File("target/test-refresh-serialization-index").getAbsolutePath();
		final HashMap<String, PluginProviderInterface> providers = new HashMap<>();
		providers.put(PROVIDER, provider);
		episodeManager = new EpisodeManager(
				new DownloaderPluginHolder("cmd", Collections.emptyMap(), Collections.emptyMap(),
						"target/test-refresh-out", indexDir, "bin", "plugins"),
				new ExporterPluginHolder(Collections.emptyMap(), Collections.emptyList()),
				new ProviderPluginHolder(providers), Collections.emptyMap(), null, 1,
				"target/test-refresh-app");

		final Map<String, CategoryDTO> categoriesToGrab = buildCategoriesToGrab();
		episodeManager.retreiveEpisode(categoriesToGrab);
		assertTrue("first refresh should reach provider findEpisode",
				enteredFindEpisode.await(5, TimeUnit.SECONDS));
		assertEquals(1, findEpisodeCalls.get());

		episodeManager.retreiveEpisode(categoriesToGrab);
		Thread.sleep(200);
		assertEquals("overlapping refresh must not start a second search", 1,
				findEpisodeCalls.get());

		releaseFindEpisode.countDown();
		Thread.sleep(100);
	}

	private static Map<String, CategoryDTO> buildCategoriesToGrab() {
		final CategoryDTO root = new CategoryDTO(PROVIDER, "root", "root", "mp4");
		final CategoryDTO selected = new CategoryDTO(PROVIDER, "show", "show-id", "mp4");
		selected.setDownloadable(true);
		selected.setSelected(true);
		root.addSubCategory(selected);
		final Map<String, CategoryDTO> categoriesToGrab = new HashMap<>();
		categoriesToGrab.put(PROVIDER, root);
		return categoriesToGrab;
	}
}
