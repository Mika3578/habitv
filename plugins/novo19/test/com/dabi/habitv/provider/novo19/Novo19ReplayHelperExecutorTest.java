package com.dabi.habitv.provider.novo19;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import org.junit.After;
import org.junit.Test;

import com.dabi.habitv.api.plugin.holder.HelperVideoQuality;

public class Novo19ReplayHelperExecutorTest {

	@After
	public void clearHelperQuality() {
		System.clearProperty(HelperVideoQuality.PROPERTY);
	}

	@Test
	public void shouldBuildArgvWithQualityFlag() {
		final String[] argv = Novo19ReplayHelperExecutor.buildCommandArgv("asset-1",
				"C:\\scripts\\novo19_helper.py", "C:\\out.mp4.tmp", "ffmpeg");
		assertEquals("python", argv[0]);
		assertEquals("C:\\scripts\\novo19_helper.py", argv[1]);
		assertEquals("--asset-id", argv[2]);
		assertEquals("asset-1", argv[3]);
		assertTrue(Arrays.asList(argv).contains("--quality"));
		assertEquals(HelperVideoQuality.BEST, argv[Arrays.asList(argv).indexOf("--quality") + 1]);
	}

	@Test
	public void shouldPassConfiguredHelperQuality() {
		HelperVideoQuality.applyConfiguredProfile(HelperVideoQuality.P480);
		final String[] argv = Novo19ReplayHelperExecutor.buildCommandArgv("asset-2", "script.py", "out.tmp",
				"ffmpeg");
		assertEquals(HelperVideoQuality.P480, argv[Arrays.asList(argv).indexOf("--quality") + 1]);
	}
}
