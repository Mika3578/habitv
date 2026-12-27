package com.dabi.habitv.plugin.email;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import javax.mail.Address;
import javax.mail.FetchProfile;
import javax.mail.Folder;
import javax.mail.Message;
import javax.mail.MessagingException;
import javax.mail.Multipart;
import javax.mail.Part;
import javax.mail.Session;
import javax.mail.Store;
import javax.mail.internet.ContentType;
import javax.mail.internet.ParseException;

import com.dabi.habitv.api.plugin.exception.TechnicalException;
import com.google.common.base.Joiner;

public class Pop3MessageReceiver implements MessageReceiver {

	private String host;
	private String port;
	private String username;
	private String password;

	private Store store = null;
	private Folder folder;

	public Pop3MessageReceiver(String host, String port, String username, String password) {
		super();
		this.host = host;
		this.port = port;
		this.username = username;
		this.password = password;
	}

	public void connect() throws MessagingException {

		Properties props = new Properties();
		props.setProperty("mail.pop3s.ssl.protocols", "TLSv1.3 TLSv1.2");
		props.setProperty("mail.pop3s.ssl.checkserveridentity", "true");
		store = Session.getInstance(props, null).getStore("pop3s");
		store.connect(host, Integer.parseInt(port), username, password);
	}

	public void openFolder(String folderName) throws MessagingException {

		// Open the Folder
		folder = store.getDefaultFolder();

		folder = folder.getFolder(folderName);

		if (folder == null) {
			throw new TechnicalException("Invalid folder");
		}

		folder.open(Folder.READ_ONLY);
	}

	public void closeFolder() throws MessagingException {
		folder.close(false);
	}

	public int getMessageCount() throws MessagingException {
		return folder.getMessageCount();
	}

	public int getNewMessageCount() throws MessagingException {
		return folder.getNewMessageCount();
	}

	public void disconnect() throws MessagingException {
		store.close();
	}

	public List<Map<String, String>> getAllMessages() {
		try {
			connect();
			openFolder("INBOX");
			return findAllMessages();
		} catch (MessagingException | IOException e) {
			throw new TechnicalException(e);
		} finally {
			try {
				if (folder != null && folder.isOpen()) {
					closeFolder();
				}
			} catch (MessagingException ignored) {
				// Still close the store if the folder failed to close.
			}
			try {
				if (store != null) {
					disconnect();
				}
			} catch (MessagingException ignored) {
				// Preserve the original failure.
			}
		}
	}

	private List<Map<String, String>> findAllMessages() throws MessagingException, IOException {
		List<Map<String, String>> messages = new ArrayList<>();

		// Attributes & Flags for all messages ..
		Message[] msgs = folder.getMessages();

		// Use a suitable FetchProfile
		FetchProfile fp = new FetchProfile();
		fp.add(FetchProfile.Item.ENVELOPE);
		folder.fetch(msgs, fp);

		for (int i = 0; i < msgs.length; i++) {
			messages.add(dumpPart(msgs[i]));
		}
		return messages;
	}

	private Map<String, String> dumpPart(Part p) throws MessagingException, IOException {
		Map<String, String> message = new HashMap<>();
		if (p instanceof Message) {
			dumpEnvelope((Message) p, message);
		}

		String ct = p.getContentType();
		try {
			String contentType = (new ContentType(ct)).toString();
			message.put(EmailConf.CONTENT_TYPE, contentType);
		} catch (ParseException ignored) {
			// Omit malformed content types without logging message headers.
		}

		/*
		 * Using isMimeType to determine the content type avoids fetching the
		 * actual content data until we need it.
		 */
		if (p.isMimeType("text/plain")) {
			String content = (String) p.getContent();
			message.put(EmailConf.CONTENT, content);
		} else {
			message.put(EmailConf.CONTENT, EmailUtils.readMultipart((Multipart) p.getContent()));
		}

		// if (p instanceof Message) {
		// ((Message) p).setFlag(Flag.SEEN, true);
		// }

		return message;
	}

	private void dumpEnvelope(Message m, Map<String, String> message) throws MessagingException {
		Address[] a;
		// FROM
		if ((a = m.getFrom()) != null) {
			message.put(EmailConf.FROM, Joiner.on(",").join(a));
		}

		// TO
		if ((a = m.getRecipients(Message.RecipientType.TO)) != null) {
			message.put(EmailConf.TO, Joiner.on(",").join(a));
		}

		// SUBJECT
		message.put(EmailConf.SUBJECT, m.getSubject());

		// DATE
		Date d = m.getSentDate();
		String dateStr = d != null ? d.toString() : "UNKNOWN";
		message.put(EmailConf.DATE, dateStr);

	}

}
