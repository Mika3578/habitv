package com.dabi.habitv.plugin.email;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import javax.mail.MessagingException;
import javax.mail.internet.MimeBodyPart;
import javax.mail.internet.MimeMultipart;

import org.junit.Test;

import com.dabi.habitv.api.plugin.exception.TechnicalException;

public class MailPrivacyTest {
	@Test
	public void failedConnectionKeepsTheOriginalError() {
		var failure = new MessagingException("test connection failed");
		var receiver = new Pop3MessageReceiver("example.invalid", "995", "", "") {
			@Override
			public void connect() throws MessagingException {
				throw failure;
			}
		};
		assertSame(failure, assertThrows(TechnicalException.class, receiver::getAllMessages).getCause());
	}

	@Test
	public void skipsAttachmentsBeforeReadingBody() throws Exception {
		var parts = new MimeMultipart();
		var attachment = new MimeBodyPart();
		attachment.setDisposition("attachment");
		attachment.setText("attachment");
		parts.addBodyPart(attachment);
		var text = new MimeBodyPart();
		text.setText("body");
		parts.addBodyPart(text);
		assertEquals("body", EmailUtils.readMultipart(parts));
	}
}
