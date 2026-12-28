package com.dabi.habitv.framework.plugin.utils.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.dabi.habitv.framework.FrameworkConf;
import com.dabi.habitv.framework.plugin.utils.update.FindArtifactUtils.ArtifactVersion;

public class UpdaterChecksumTest {

	private static final String GROUP_ID = "com.dabi.habitv";
	private static final String ARTIFACT_ID = "checksumtool";
	private static final String ARTIFACT_VERSION = "4.1.0";
	private static final String RELATIVE_JAR = "com/dabi/habitv/checksumtool/4.1.0/checksumtool-4.1.0.jar";
	private static final String DOWNLOAD_PAYLOAD = "trusted-artifact-bytes";

	@Rule
	public TemporaryFolder temporaryFolder = new TemporaryFolder();

	private String previousUpdateUrl;
	private LocalTestHttpServer server;
	private final Map<String, String> responses = new HashMap<>();

	@Before
	public void setUp() throws IOException {
		previousUpdateUrl = System.getProperty(FrameworkConf.UPDATE_URL_PROPERTY);
		server = new LocalTestHttpServer(responses);
		System.setProperty(FrameworkConf.UPDATE_URL_PROPERTY,
				"http://127.0.0.1:" + server.getPort() + "/repository/");
	}

	@After
	public void tearDown() throws IOException {
		if (previousUpdateUrl == null) {
			System.clearProperty(FrameworkConf.UPDATE_URL_PROPERTY);
		} else {
			System.setProperty(FrameworkConf.UPDATE_URL_PROPERTY, previousUpdateUrl);
		}
		if (server != null) {
			server.stop();
		}
	}

	@Test
	public void nextUpdateRetriesAfterManifestWasUnavailable() throws Exception {
		File root = temporaryFolder.newFolder("plugins");
		RecordingUpdater updater = new RecordingUpdater(root.getAbsolutePath());
		updater.update(ARTIFACT_ID);
		assertEquals(0, updater.getUpdateDoneCount());
		addManifestEntry(sha256Of(DOWNLOAD_PAYLOAD));
		responses.put("/repository/" + RELATIVE_JAR, DOWNLOAD_PAYLOAD);
		updater.update(ARTIFACT_ID);
		assertEquals(1, updater.getUpdateDoneCount());
		assertEquals(DOWNLOAD_PAYLOAD, Files.readString(root.toPath().resolve(ARTIFACT_ID + ".jar")));
	}

	@Test
	public void matchingChecksumInstallsDownloadedArtifact() throws Exception {
		final String digest = sha256Of(DOWNLOAD_PAYLOAD);
		addManifestEntry(digest);
		responses.put("/repository/" + RELATIVE_JAR, DOWNLOAD_PAYLOAD);

		final File root = temporaryFolder.newFolder("plugins");
		final File current = new File(root, ARTIFACT_ID + ".jar");
		Files.write(current.toPath(), "old-version".getBytes(StandardCharsets.UTF_8));
		final RecordingUpdater updater = new RecordingUpdater(root.getAbsolutePath());

		updater.update(ARTIFACT_ID);

		assertEquals(1, updater.getUpdateDoneCount());
		assertEquals(0, updater.getUpdateErrorCount());
		assertEquals(DOWNLOAD_PAYLOAD, new String(Files.readAllBytes(current.toPath()), StandardCharsets.UTF_8));
		assertFalse(Files.exists(root.toPath().resolve(ARTIFACT_ID + ".jar.tmp")));
	}

	@Test
	public void mismatchedChecksumKeepsPreviousFile() throws Exception {
		addManifestEntry("0000000000000000000000000000000000000000000000000000000000000000");
		responses.put("/repository/" + RELATIVE_JAR, DOWNLOAD_PAYLOAD);

		final File root = temporaryFolder.newFolder("plugins");
		final File current = new File(root, ARTIFACT_ID + ".jar");
		Files.write(current.toPath(), "old-version".getBytes(StandardCharsets.UTF_8));
		final RecordingUpdater updater = new RecordingUpdater(root.getAbsolutePath());

		updater.update(ARTIFACT_ID);

		assertEquals(0, updater.getUpdateDoneCount());
		assertEquals(1, updater.getUpdateErrorCount());
		assertEquals("old-version", new String(Files.readAllBytes(current.toPath()), StandardCharsets.UTF_8));
		assertFalse(Files.exists(root.toPath().resolve(ARTIFACT_ID + ".jar.tmp")));
	}

	@Test
	public void enablingSnapshotsStillRequiresChecksum() throws Exception {
		responses.put("/repository/habitv-update-manifest.properties",
				"plugin|" + GROUP_ID + "|" + ARTIFACT_ID + "|4.1.0-SNAPSHOT|jar|snapshot.jar\n");
		responses.put("/repository/snapshot.jar", DOWNLOAD_PAYLOAD);
		final File root = temporaryFolder.newFolder("plugins");
		final RecordingUpdater updater = new RecordingUpdater(root.getAbsolutePath());
		updater.update(ARTIFACT_ID);
		assertEquals(0, updater.getUpdateDoneCount());
		assertEquals(1, updater.getUpdateErrorCount());
		assertFalse(Files.exists(root.toPath().resolve(ARTIFACT_ID + ".jar")));
	}

	@Test
	public void absentReleaseChecksumKeepsPreviousFile() throws Exception {
		assertRejectedRelease(null);
	}

	@Test
	public void emptyPrefixedReleaseChecksumKeepsPreviousFile() throws Exception {
		assertRejectedRelease("sha256:");
	}

	private void assertRejectedRelease(final String checksum) throws Exception {
		addManifestEntry(checksum);
		responses.put("/repository/" + RELATIVE_JAR, DOWNLOAD_PAYLOAD);

		final File root = temporaryFolder.newFolder("plugins");
		final File current = new File(root, ARTIFACT_ID + ".jar");
		Files.write(current.toPath(), "old-version".getBytes(StandardCharsets.UTF_8));
		final RecordingUpdater updater = new RecordingUpdater(root.getAbsolutePath());

		updater.update(ARTIFACT_ID);

		assertEquals(0, updater.getUpdateDoneCount());
		assertEquals(1, updater.getUpdateErrorCount());
		assertEquals("old-version", Files.readString(current.toPath()));
		assertFalse(Files.exists(root.toPath().resolve(ARTIFACT_ID + ".jar.tmp")));
	}

	@Test
	public void newerSnapshotSurvivesOlderSnapshot() throws Exception {
		checkPluginUpdate("4.1.10-SNAPSHOT", "4.1.9-SNAPSHOT", false);
	}

	@Test
	public void newerSnapshotSurvivesOlderRelease() throws Exception {
		checkPluginUpdate("4.1.1-SNAPSHOT", "4.1.0", false);
	}

	@Test
	public void releaseSurvivesSnapshotOfSameVersion() throws Exception {
		checkPluginUpdate("4.1.0", "4.1.0-SNAPSHOT", false);
	}

	@Test
	public void snapshotCanRefreshAtSameVersion() throws Exception {
		checkPluginUpdate("4.1.0-SNAPSHOT", "4.1.0-SNAPSHOT", true);
	}

	@Test
	public void releaseReplacesMatchingSnapshot() throws Exception {
		checkPluginUpdate("4.1.0-SNAPSHOT", "4.1.0", true);
	}

	@Test
	public void newerSnapshotCanReplaceRelease() throws Exception {
		checkPluginUpdate("4.1.9", "4.1.10-SNAPSHOT", true);
	}

	private void checkPluginUpdate(String installed, String offered, boolean expected) throws Exception {
		responses.put("/repository/habitv-update-manifest.properties",
				"plugin|" + GROUP_ID + "|" + ARTIFACT_ID + "|" + offered + "|jar|offer.jar|"
						+ sha256Of(DOWNLOAD_PAYLOAD) + "\n");
		responses.put("/repository/offer.jar", DOWNLOAD_PAYLOAD);
		File root = temporaryFolder.newFolder("plugins");
		Path current = Files.writeString(root.toPath().resolve(ARTIFACT_ID + ".jar"), "local");
		RecordingUpdater updater = new RecordingUpdater(root.getAbsolutePath(), installed);
		updater.update(ARTIFACT_ID);
		assertEquals(expected ? DOWNLOAD_PAYLOAD : "local", Files.readString(current));
		assertEquals(expected ? 1 : 0, updater.getUpdateDoneCount());
		assertEquals(0, updater.getUpdateErrorCount());
	}

	private void addManifestEntry(final String checksum) {
		final StringBuilder line = new StringBuilder();
		line.append("plugin|").append(GROUP_ID).append('|').append(ARTIFACT_ID).append('|')
				.append(ARTIFACT_VERSION).append("|jar|").append(RELATIVE_JAR);
		if (checksum != null) {
			line.append('|').append(checksum);
		}
		line.append('\n');
		responses.put("/repository/habitv-update-manifest.properties", line.toString());
	}

	private static String sha256Of(final String payload) throws IOException {
		final Path temp = Files.createTempFile("checksum-fixture", ".bin");
		try {
			Files.write(temp, payload.getBytes(StandardCharsets.UTF_8));
			return UpdateChecksum.sha256Hex(temp);
		} finally {
			Files.deleteIfExists(temp);
		}
	}

	private static final class RecordingUpdater extends Updater {

		private int updateDoneCount;
		private int updateErrorCount;

		private final String installed;

		RecordingUpdater(final String folderToUpdate) {
			this(folderToUpdate, "4.0.0");
		}

		RecordingUpdater(final String folderToUpdate, final String installed) {
			super(folderToUpdate, GROUP_ID, "4.1.0-SNAPSHOT", true);
			this.installed = installed;
		}

		int getUpdateDoneCount() {
			return updateDoneCount;
		}

		int getUpdateErrorCount() {
			return updateErrorCount;
		}

		@Override
		protected boolean deleteFiles() {
			return false;
		}

		@Override
		protected void onChecking(final String fileToUpdate) {
		}

		@Override
		protected String getCurrentVersion(final File currentFile) {
			return installed;
		}

		@Override
		protected String getLocalExtension() {
			return "jar";
		}

		@Override
		protected String getServerExtension() {
			return "jar";
		}

		@Override
		protected boolean performUpdate(final File current, final ArtifactVersion artifactVersion) {
			return true;
		}

		@Override
		protected void onUpdateError(final File current, final ArtifactVersion artifactNewVersion) {
			updateErrorCount++;
		}

		@Override
		protected void onUpdateDone(final File current, final ArtifactVersion artifactNewVersion) {
			updateDoneCount++;
		}

		@Override
		protected void onUpdate(final File current, final ArtifactVersion artifactNewVersion) {
		}
	}

	private static final class LocalTestHttpServer {
		private final ServerSocket serverSocket;
		private final Thread acceptThread;
		private final Map<String, String> responses;
		private volatile boolean running = true;

		private LocalTestHttpServer(final Map<String, String> responses) throws IOException {
			this.responses = responses;
			serverSocket = new ServerSocket();
			serverSocket.bind(new InetSocketAddress("127.0.0.1", 0));
			acceptThread = new Thread(new Runnable() {
				@Override
				public void run() {
					while (running) {
						try {
							handleClient(serverSocket.accept());
						} catch (IOException e) {
							if (running) {
								// ignore transient accept errors during shutdown
							}
						}
					}
				}
			}, "UpdaterChecksumTest-http");
			acceptThread.setDaemon(true);
			acceptThread.start();
		}

		private int getPort() {
			return serverSocket.getLocalPort();
		}

		private void stop() throws IOException {
			running = false;
			serverSocket.close();
			acceptThread.interrupt();
		}

		private void handleClient(final Socket client) {
			try {
				final BufferedReader reader = new BufferedReader(
						new InputStreamReader(client.getInputStream(), "US-ASCII"));
				final String requestLine = reader.readLine();
				if (requestLine == null) {
					return;
				}
				String line;
				while ((line = reader.readLine()) != null && !line.isEmpty()) {
					// consume request headers
				}
				final String path = parseRequestPath(requestLine);
				final String body = responses.get(path);
				final OutputStream out = client.getOutputStream();
				if (body == null) {
					writeHttpResponse(out, 404, "Not Found", new byte[0], "text/plain; charset=UTF-8");
				} else {
					final byte[] payload = body.getBytes("UTF-8");
					writeHttpResponse(out, 200, "OK", payload, "text/plain; charset=UTF-8");
				}
			} catch (IOException e) {
				// ignore client handling errors for test fixture robustness
			} finally {
				try {
					client.close();
				} catch (IOException e) {
					// ignore close errors
				}
			}
		}

		private static String parseRequestPath(final String requestLine) {
			final String[] parts = requestLine.split(" ");
			if (parts.length < 2) {
				return "/";
			}
			return parts[1];
		}

		private static void writeHttpResponse(final OutputStream out, final int statusCode, final String statusText,
				final byte[] payload, final String contentType) throws IOException {
			final String headers = "HTTP/1.1 " + statusCode + " " + statusText + "\r\n"
					+ "Content-Type: " + contentType + "\r\n"
					+ "Content-Length: " + payload.length + "\r\n"
					+ "Connection: close\r\n\r\n";
			out.write(headers.getBytes("US-ASCII"));
			out.write(payload);
			out.flush();
		}
	}
}
