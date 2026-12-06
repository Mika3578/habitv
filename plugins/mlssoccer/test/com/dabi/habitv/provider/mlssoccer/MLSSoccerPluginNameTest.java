package com.dabi.habitv.provider.mlssoccer;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class MLSSoccerPluginNameTest {

	@Test
	public void getNameMatchesModuleId() {
		assertEquals("mlssoccer", new MLSSoccerPluginManager().getName());
		assertEquals("mlssoccer", MLSSoccerConf.NAME);
	}
}
