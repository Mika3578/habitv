package com.dabi.habitv.api.plugin.holder;

import static org.junit.Assert.assertEquals;

import org.junit.After;
import org.junit.Test;

public class HelperVideoQualityTest {

	@After
	public void clearProperty() {
		System.clearProperty(HelperVideoQuality.PROPERTY);
	}

	@Test
	public void shouldNormalizeKnownProfiles() {
		assertEquals(HelperVideoQuality.BEST, HelperVideoQuality.normalize(null));
		assertEquals(HelperVideoQuality.BEST, HelperVideoQuality.normalize(" "));
		assertEquals(HelperVideoQuality.MAX_1080P, HelperVideoQuality.normalize("Max-1080P"));
		assertEquals(HelperVideoQuality.P720, HelperVideoQuality.normalize("720p"));
		assertEquals(HelperVideoQuality.P480, HelperVideoQuality.normalize("480P"));
		assertEquals(HelperVideoQuality.BEST, HelperVideoQuality.normalize("custom"));
	}

	@Test
	public void shouldApplyAndResolveConfiguredProfile() {
		HelperVideoQuality.applyConfiguredProfile(HelperVideoQuality.P720);
		assertEquals(HelperVideoQuality.P720, System.getProperty(HelperVideoQuality.PROPERTY));
		assertEquals(HelperVideoQuality.P720, HelperVideoQuality.resolveConfigured());

		HelperVideoQuality.applyConfiguredProfile(HelperVideoQuality.BEST);
		assertEquals(null, System.getProperty(HelperVideoQuality.PROPERTY));
		assertEquals(HelperVideoQuality.BEST, HelperVideoQuality.resolveConfigured());
	}
}
