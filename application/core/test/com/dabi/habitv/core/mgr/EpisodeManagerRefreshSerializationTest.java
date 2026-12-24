package com.dabi.habitv.core.mgr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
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
import com.dabi.habitv.api.plugin.pub.Subscriber;
import com.dabi.habitv.core.event.SearchEvent;
import com.dabi.habitv.core.event.SearchStateEnum;

/**
 * Overlapping refresh cycles must not start a second SearchTask while a search
 * cycle is active; one pending refresh is coalesced after ALL_SEARCH_DONE.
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
		final CountDownLatch firstSearchTaskDone = new CountDownLatch(1);
		final CountDownLatch secondFindEpisode = new CountDownLatch(1);
		final AtomicInteger findEpisodeCalls = new AtomicInteger();

		final PluginProviderInterface provider = new PluginProviderInterface() {
			@Override
			public String getName() {
				return PROVIDER;
			}

			@Override
			public Set<EpisodeDTO> findEpisode(final CategoryDTO category) {
				final int call = findEpisodeCalls.incrementAndGet();
				if (call == 1) {
					enteredFindEpisode.countDown();
					try {
						releaseFindEpisode.await();
					} catch (final InterruptedException e) {
						Thread.currentThread().interrupt();
						throw new AssertionError("Interrupted while holding search", e);
					}
				} else {
					secondFindEpisode.countDown();
				}
				return Collections.emptySet();
			}

			@Override
			public Set<CategoryDTO> findCategory() {
				return Collections.emptySet();
			}
		};

		episodeManager = buildEpisodeManager(provider, "target/test-refresh-serialization-index");
		final List<SearchStateEnum> searchStates = new ArrayList<>();
		episodeManager.getSearchPublisher().attach(new Subscriber<SearchEvent>() {
			@Override
			public void update(final SearchEvent event) {
				searchStates.add(event.getState());
				if (event.getState() == SearchStateEnum.ALL_SEARCH_DONE
						&& findEpisodeCalls.get() >= 1) {
					firstSearchTaskDone.countDown();
				}
			}
		});
		final Map<String, CategoryDTO> categoriesToGrab = buildCategoriesToGrab();
		episodeManager.retreiveEpisode(categoriesToGrab);
		try {
			assertTrue("first refresh should reach provider findEpisode",
					enteredFindEpisode.await(5, TimeUnit.SECONDS));
			assertEquals(1, findEpisodeCalls.get());
			assertTrue(searchStates.contains(SearchStateEnum.STARTING));
			final int startingBeforeOverlap = countStates(searchStates, SearchStateEnum.STARTING);

			episodeManager.retreiveEpisode(categoriesToGrab);
			assertEquals("overlapping refresh must not enqueue a second search yet", 1,
					findEpisodeCalls.get());
			assertFalse("second SearchTask must not reach findEpisode while first is active",
					secondFindEpisode.await(200, TimeUnit.MILLISECONDS));
			assertEquals(1, findEpisodeCalls.get());
			assertEquals("full skip must not publish another STARTING", startingBeforeOverlap,
					countStates(searchStates, SearchStateEnum.STARTING));
			assertFalse(searchStates.contains(SearchStateEnum.ALL_SEARCH_DONE));
		} finally {
			releaseFindEpisode.countDown();
		}
		assertTrue("first SearchTask should complete after release",
				firstSearchTaskDone.await(5, TimeUnit.SECONDS));
		assertTrue("coalesced pending refresh must run after ALL_SEARCH_DONE",
				secondFindEpisode.await(5, TimeUnit.SECONDS));
		assertEquals(2, findEpisodeCalls.get());
	}

	private static int countStates(final List<SearchStateEnum> states, final SearchStateEnum wanted) {
		int count = 0;
		for (final SearchStateEnum state : states) {
			if (state == wanted) {
				count++;
			}
		}
		return count;
	}

	@Test
	public void retreiveEpisodeAllowsRefreshAfterSearchCompletes() throws Exception {
		final CountDownLatch firstFindEpisode = new CountDownLatch(1);
		final CountDownLatch firstSearchTaskDone = new CountDownLatch(1);
		final CountDownLatch secondFindEpisode = new CountDownLatch(1);
		final AtomicInteger findEpisodeCalls = new AtomicInteger();
		final PluginProviderInterface provider = new PluginProviderInterface() {
			@Override
			public String getName() {
				return PROVIDER;
			}

			@Override
			public Set<EpisodeDTO> findEpisode(final CategoryDTO category) {
				final int call = findEpisodeCalls.incrementAndGet();
				if (call == 1) {
					firstFindEpisode.countDown();
				} else {
					secondFindEpisode.countDown();
				}
				return Collections.emptySet();
			}

			@Override
			public Set<CategoryDTO> findCategory() {
				return Collections.emptySet();
			}
		};

		episodeManager = buildEpisodeManager(provider, "target/test-refresh-serialization-index-2");
		episodeManager.getSearchPublisher().attach(new Subscriber<SearchEvent>() {
			@Override
			public void update(final SearchEvent event) {
				if (event.getState() == SearchStateEnum.ALL_SEARCH_DONE
						&& findEpisodeCalls.get() == 1) {
					firstSearchTaskDone.countDown();
				}
			}
		});
		final Map<String, CategoryDTO> categoriesToGrab = buildCategoriesToGrab();
		episodeManager.retreiveEpisode(categoriesToGrab);
		assertTrue("first refresh should call findEpisode",
				firstFindEpisode.await(5, TimeUnit.SECONDS));
		assertTrue("first SearchTask should complete",
				firstSearchTaskDone.await(5, TimeUnit.SECONDS));

		episodeManager.retreiveEpisode(categoriesToGrab);
		assertTrue("a later refresh must be allowed after the first search finishes",
				secondFindEpisode.await(5, TimeUnit.SECONDS));
		assertEquals(2, findEpisodeCalls.get());
	}

	private static EpisodeManager buildEpisodeManager(final PluginProviderInterface provider,
			final String indexDirRel) {
		final String indexDir = new File(indexDirRel).getAbsolutePath();
		final HashMap<String, PluginProviderInterface> providers = new HashMap<>();
		providers.put(PROVIDER, provider);
		return new EpisodeManager(
				new DownloaderPluginHolder("cmd", Collections.emptyMap(), Collections.emptyMap(),
						indexDirRel + "-out", indexDir, "bin", "plugins"),
				new ExporterPluginHolder(Collections.emptyMap(), Collections.emptyList()),
				new ProviderPluginHolder(providers), Collections.emptyMap(), null, 1,
				indexDirRel + "-app");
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

	@Test
	public void lateSecondCompletionDoesNotPublishTwice() throws Exception {
		var providers = new HashMap<String, PluginProviderInterface>();
		episodeManager = new EpisodeManager(
				new DownloaderPluginHolder("cmd", Collections.emptyMap(), Collections.emptyMap(),
						"out", "index", "bin", "plugins"),
				new ExporterPluginHolder(Collections.emptyMap(), Collections.emptyList()),
				new ProviderPluginHolder(providers), Collections.emptyMap(), null, 2, "target/test-refresh-app");
		var events = new java.util.concurrent.atomic.AtomicInteger();
		episodeManager.getSearchPublisher().attach(event -> {
			if (event.getState() == SearchStateEnum.ALL_SEARCH_DONE) {
				events.incrementAndGet();
			}
		});
		var active = EpisodeManager.class.getDeclaredField("searchCycleActive");
		active.setAccessible(true);
		active.setBoolean(episodeManager, true);
		var listener = EpisodeManager.class.getDeclaredMethod("buildSearchTaskMgrListener");
		listener.setAccessible(true);
		var callback = (com.dabi.habitv.core.task.TaskMgrListener) listener.invoke(episodeManager);
		callback.onAllTreatmentDone();
		callback.onAllTreatmentDone();
		assertEquals(1, events.get());
	}
}
