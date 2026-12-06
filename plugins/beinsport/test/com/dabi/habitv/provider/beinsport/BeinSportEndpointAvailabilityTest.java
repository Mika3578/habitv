package com.dabi.habitv.provider.beinsport;

import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.UnknownHostException;
import java.util.Set;

import org.junit.Test;

import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.exception.TechnicalException;

public class BeinSportEndpointAvailabilityTest {

	@Test
	public void isUnavailableForHttp403() {
		assertTrue(BeinSportEndpointAvailability.isUnavailable(
				new TechnicalException(new IOException(
						"Server returned HTTP response code: 403 for URL: http://www.beinsports.com/us/videos"))));
	}

	@Test
	public void isUnavailableForUnknownHost() {
		assertTrue(BeinSportEndpointAvailability.isUnavailable(
				new TechnicalException(new UnknownHostException("www.beinsports.com"))));
	}

	@Test
	public void findCategoryReturnsEmptyWhenCatalogueForbidden() {
		final BeinSportPluginManager plugin = new BeinSportPluginManager() {
			@Override
			public InputStream getInputStreamFromUrl(final String url) {
				throw new TechnicalException(new IOException(
						"Server returned HTTP response code: 403 for URL: " + url));
			}
		};
		final Set<CategoryDTO> categories = plugin.findCategory();
		assertTrue(categories.isEmpty());
	}

	@Test
	public void findCategoryReturnsEmptyWhenHostUnresolvable() {
		final BeinSportPluginManager plugin = new BeinSportPluginManager() {
			@Override
			public InputStream getInputStreamFromUrl(final String url) {
				throw new TechnicalException(new UnknownHostException("www.beinsports.com"));
			}
		};
		final Set<CategoryDTO> categories = plugin.findCategory();
		assertTrue(categories.isEmpty());
	}
}
