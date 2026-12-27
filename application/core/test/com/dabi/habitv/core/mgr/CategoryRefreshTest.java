package com.dabi.habitv.core.mgr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

import com.dabi.habitv.api.plugin.api.PluginProviderInterface;
import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.EpisodeDTO;
import com.dabi.habitv.api.plugin.dto.StatusEnum;
import com.dabi.habitv.api.plugin.holder.ProviderPluginHolder;

public class CategoryRefreshTest {
	@Test(timeout = 10000)
	public void interruptedRefreshKeepsTheProviderAsFailed() throws Exception {
		final CountDownLatch entered = new CountDownLatch(1);
		final CountDownLatch release = new CountDownLatch(1);
		final PluginProviderInterface provider = new PluginProviderInterface() {
			public String getName() {
				return "news";
			}

			public Set<EpisodeDTO> findEpisode(CategoryDTO category) {
				return Set.of();
			}

			public Set<CategoryDTO> findCategory() {
				entered.countDown();
				try {
					release.await();
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
				}
				return Set.of();
			}
		};
		final CategoryManager manager = new CategoryManager(
				new ProviderPluginHolder(Map.of("news", provider)), Map.of());
		final FutureTask<Void> refresh = new FutureTask<>(() -> {
			assertEquals(StatusEnum.FAILED, manager.findCategory().get("news").getState());
			assertTrue(Thread.currentThread().isInterrupted());
			return null;
		});
		final Thread caller = new Thread(refresh, "refresh-caller");
		caller.start();
		try {
			assertTrue("Provider did not start", entered.await(3, TimeUnit.SECONDS));
			caller.interrupt();
			refresh.get(3, TimeUnit.SECONDS);
		} finally {
			release.countDown();
			caller.interrupt();
			manager.forceEnd();
			caller.join(1000);
			assertTrue("Refresh did not terminate", !caller.isAlive());
		}
	}
}
