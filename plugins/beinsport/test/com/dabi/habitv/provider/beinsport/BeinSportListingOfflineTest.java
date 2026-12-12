package com.dabi.habitv.provider.beinsport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import org.junit.Test;

import com.dabi.habitv.api.plugin.dto.CategoryDTO;

public class BeinSportListingOfflineTest {

	@Test
	public void homeUrlUsesHttpsPublicHost() {
		assertEquals("https://www.beinsports.com/us/videos", BeinSportConf.VIDEOS_URL);
		assertTrue(BeinSportConf.HOME_URL.startsWith("https://"));
	}

	@Test
	public void findCategoryKeepsRootWhenLegacySelectBoxMissing() throws IOException {
		final BeinSportPluginManager plugin = new BeinSportPluginManager() {
			@Override
			public InputStream getInputStreamFromUrl(final String url) {
				assertEquals(BeinSportConf.VIDEOS_URL, url);
				return new ByteArrayInputStream(
						"<!DOCTYPE html><html><body><p>no bein-selectBox</p></body></html>"
								.getBytes(StandardCharsets.UTF_8));
			}
		};
		final Set<CategoryDTO> categories = plugin.findCategory();
		assertEquals(1, categories.size());
		final CategoryDTO root = categories.iterator().next();
		assertEquals(BeinSportConf.VIDEOS_URL, root.getId());
		assertTrue(root.getSubCategories().isEmpty());
	}

	@Test
	public void toUrlKeepsAbsoluteHttpsLinks() throws Exception {
		final BeinSportPluginManager plugin = new BeinSportPluginManager();
		final java.lang.reflect.Method toUrl = BeinSportPluginManager.class.getDeclaredMethod("toUrl", String.class);
		toUrl.setAccessible(true);
		assertEquals("https://www.beinsports.com/us/foo",
				toUrl.invoke(plugin, "https://www.beinsports.com/us/foo"));
		assertEquals("http://www.beinsports.com/us/bar",
				toUrl.invoke(plugin, "http://www.beinsports.com/us/bar"));
		assertEquals(BeinSportConf.HOME_URL + "/us/rel", toUrl.invoke(plugin, "/us/rel"));
	}
}
