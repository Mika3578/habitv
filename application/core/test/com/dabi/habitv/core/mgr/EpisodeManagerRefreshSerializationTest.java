package com.dabi.habitv.core.mgr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
 * provider while one is still queued or active. Offline and latch-driven.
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
						assertTrue(releaseFindEpisode.await(5, TimeUnit.SECONDS));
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
		final Map<String, CategoryDTO> categoriesToGrab = buildCategoriesToGrab();
		episodeManager.retreiveEpisode(categoriesToGrab);
		assertTrue("first refresh should reach provider findEpisode",
				enteredFindEpisode.await(5, TimeUnit.SECONDS));
		assertEquals(1, findEpisodeCalls.get());

		episodeManager.retreiveEpisode(categoriesToGrab);
		assertEquals("overlapping refresh must not enqueue a second search", 1,
				findEpisodeCalls.get());
		assertFalse("second SearchTask must not reach findEpisode while first is active",
				secondFindEpisode.await(300, TimeUnit.MILLISECONDS));
		assertEquals(1, findEpisodeCalls.get());

		releaseFindEpisode.countDown();
		assertFalse("no deferred second search after first completes",
				secondFindEpisode.await(300, TimeUnit.MILLISECONDS));
		assertEquals(1, findEpisodeCalls.get());
	}

	@Test
	public void retreiveEpisodeAllowsRefreshAfterSearchCompletes() throws Exception {
		final AtomicInteger findEpisodeCalls = new AtomicInteger();
		final PluginProviderInterface provider = new PluginProviderInterface() {
			@Override
			public String getName() {
				return PROVIDER;
			}

			@Override
			public Set<EpisodeDTO> findEpisode(final CategoryDTO category) {
				findEpisodeCalls.incrementAndGet();
				return Collections.emptySet();
			}

			@Override
			public Set<CategoryDTO> findCategory() {
				return Collections.emptySet();
			}
		};

		episodeManager = buildEpisodeManager(provider, "target/test-refresh-serialization-index-2");
		final Map<String, CategoryDTO> categoriesToGrab = buildCategoriesToGrab();
		episodeManager.retreiveEpisode(categoriesToGrab);
		assertTrue("first refresh should call findEpisode",
				waitUntilCallsAtLeast(findEpisodeCalls, 1, 5000));

		final long deadline = System.currentTimeMillis() + 5000;
		while (findEpisodeCalls.get() < 2 && System.currentTimeMillis() < deadline) {
			Thread.sleep(25);
			episodeManager.retreiveEpisode(categoriesToGrab);
		}
		assertTrue("a later refresh must be allowed after the first search finishes",
				findEpisodeCalls.get() >= 2);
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

	private static boolean waitUntilCallsAtLeast(final AtomicInteger calls, final int expected,
			final long timeoutMs) throws InterruptedException {
		final long deadline = System.currentTimeMillis() + timeoutMs;
		while (System.currentTimeMillis() < deadline) {
			if (calls.get() >= expected) {
				return true;
			}
			Thread.sleep(25);
		}
		return calls.get() >= expected;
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
