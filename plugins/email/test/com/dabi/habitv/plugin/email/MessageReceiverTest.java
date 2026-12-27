package com.dabi.habitv.plugin.email;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assume.assumeTrue;

import org.junit.Test;

/** Optional live checks. Use only a disposable test mailbox. */
public class MessageReceiverTest {
	static String setting(String name) {
		String value = System.getenv("HABITV_TEST_" + name);
		assumeTrue("Mail test setting missing: " + name, value != null && !value.isBlank());
		return value;
	}

	@Test
	public void pop3() {
		assertNotNull(new Pop3MessageReceiver(setting("POP3_HOST"), setting("POP3_PORT"),
				setting("POP3_USER"), setting("POP3_PASSWORD")).getAllMessages());
	}

	@Test
	public void imap() {
		assertNotNull(new IMAPMessageReceiver(setting("IMAP_HOST"),
				setting("IMAP_USER"), setting("IMAP_PASSWORD")).getAllMessages());
	}
}
