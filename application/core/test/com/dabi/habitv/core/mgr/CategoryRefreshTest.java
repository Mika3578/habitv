package com.dabi.habitv.core.mgr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

import com.dabi.habitv.api.plugin.api.PluginProviderInterface;
import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.dto.StatusEnum;
import com.dabi.habitv.api.plugin.holder.ProviderPluginHolder;

public class CategoryRefreshTest {
	@Test(timeout = 10000)
	public void interruptedRefreshKeepsTheProviderAsFailed() {
		final CountDownLatch release = new CountDownLatch(1);
		final PluginProviderInterface provider = new PluginProviderInterface() {
			public String getName() {
				return "news";
			}

			public Set<EpisodeDTO> findEpisode(CategoryDTO category) {
				return Set.of();
			}

			public Set<CategoryDTO> findCategory() {
				try {
					release.await(5, TimeUnit.SECONDS);
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
				}
				return Set.of();
			}
		};
		final CategoryManager manager = new CategoryManager(
				new ProviderPluginHolder(Map.of("news", provider)), Map.of());
		try {
			Thread.currentThread().interrupt();
			assertEquals(StatusEnum.FAILED, manager.findCategory().get("news").getState());
			assertTrue(Thread.currentThread().isInterrupted());
		} finally {
			Thread.interrupted();
			release.countDown();
			manager.forceEnd();
		}
	}
}
