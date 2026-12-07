package com.dabi.habitv.framework.plugin.utils;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ConfiguredScriptCmdExecutorTest {

	@Test
	public void formatCommandForLogQuotesArgumentsWithSpaces() {
		assertEquals("python script.py", ConfiguredScriptCmdExecutor.formatCommandForLog(
				new String[] { "python", "script.py" }));
		assertEquals("python \"my script.py\"", ConfiguredScriptCmdExecutor.formatCommandForLog(
				new String[] { "python", "my script.py" }));
		assertEquals("\"\"", ConfiguredScriptCmdExecutor.formatCommandForLog(new String[] { "" }));
	}

	@Test
	public void cmdTokenConstantMatchesCmdExecutor() {
		assertEquals("#CMD#", ConfiguredScriptCmdExecutor.CMD_TOKEN);
	}
}