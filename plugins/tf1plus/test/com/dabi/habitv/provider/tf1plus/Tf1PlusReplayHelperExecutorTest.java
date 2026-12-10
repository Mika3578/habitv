package com.dabi.habitv.provider.tf1plus;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import org.junit.After;
import org.junit.Test;

import com.dabi.habitv.api.plugin.holder.HelperVideoQuality;

public class Tf1PlusReplayHelperExecutorTest {

	@After
	public void clearHelperQuality() {
		System.clearProperty(HelperVideoQuality.PROPERTY);
	}

	@Test
	public void shouldBuildArgvWithSeparatePythonExecutableAndFlags() {
		final String[] argv = Tf1PlusReplayHelperExecutor.buildCommandArgv("14510214",
				"C:\\scripts\\tf1plus_helper.py", "C:\\out.mp4.tmp", "ffmpeg");
		assertEquals("python", argv[0]);
		assertEquals("C:\\scripts\\tf1plus_helper.py", argv[1]);
		assertEquals("--stream-id", argv[2]);
		assertEquals("14510214", argv[3]);
		assertTrue(Arrays.asList(argv).contains("--quality"));
		assertEquals(HelperVideoQuality.BEST, argv[Arrays.asList(argv).indexOf("--quality") + 1]);
	}

	@Test
	public void shouldPassConfiguredHelperQuality() {
		HelperVideoQuality.applyConfiguredProfile(HelperVideoQuality.P720);
		final String[] argv = Tf1PlusReplayHelperExecutor.buildCommandArgv("1", "script.py", "out.tmp",
				"ffmpeg");
		assertEquals(HelperVideoQuality.P720, argv[Arrays.asList(argv).indexOf("--quality") + 1]);
	}

	@Test
	public void shouldSplitPyLauncherStylePythonCommand() {
		final String previous = System.getProperty(Tf1PlusConf.PROPERTY_PYTHON);
		System.setProperty(Tf1PlusConf.PROPERTY_PYTHON, "py -3");
		try {
			final String[] argv = Tf1PlusReplayHelperExecutor.buildCommandArgv("1", "script.py", "out.tmp",
					"ffmpeg");
			assertEquals("py", argv[0]);
			assertEquals("-3", argv[1]);
			assertEquals("script.py", argv[2]);
		} finally {
			if (previous == null) {
				System.clearProperty(Tf1PlusConf.PROPERTY_PYTHON);
			} else {
				System.setProperty(Tf1PlusConf.PROPERTY_PYTHON, previous);
			}
		}
	}
}
