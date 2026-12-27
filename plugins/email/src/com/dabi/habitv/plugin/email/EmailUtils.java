package com.dabi.habitv.plugin.email;

import java.io.IOException;

import javax.mail.BodyPart;
import javax.mail.MessagingException;
import javax.mail.Multipart;

public class EmailUtils {

	public static String readMultipart(Multipart multipart) throws MessagingException, IOException {
		for (int j = 0; j < multipart.getCount(); j++) {

			BodyPart bodyPart = multipart.getBodyPart(j);

			String disposition = bodyPart.getDisposition();

			if (!"ATTACHMENT".equalsIgnoreCase(disposition)) {
				return bodyPart.getContent().toString();
			}
		}
		return null;
	}

}
