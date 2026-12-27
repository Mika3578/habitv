package com.dabi.habitv.framework.plugin.utils;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;

import com.dabi.habitv.api.plugin.exception.ExecutorStoppedException;

public class CmdExecutorStopTest {

	@Test
	public void stopBeforeStartDoesNotLaunchTheCommand() {
		final CmdExecutor executor = new CmdExecutor("", "unused", -1) {
			@Override
			protected Process buildProcess() {
				throw new AssertionError("Command launched after stop");
			}
		};
		executor.stop();
		assertThrows(ExecutorStoppedException.class, executor::start);
	}

	@Test(timeout = 30000)
	public void stopKillsLauncherAndChildBeforeWorkerReturns() throws Exception {
		final CountDownLatch ready = new CountDownLatch(1);
		final Path directory = Files.createTempDirectory("launcher");
		final Path retry = directory.resolve("retry");
		final AtomicReference<Process> launcher = new AtomicReference<>();
		final AtomicReference<ProcessHandle> child = new AtomicReference<>();
		final CmdExecutor executor = new CmdExecutor("", "fixture", -1) {
			@Override
			protected Process buildProcess() {
				try {
					launcher.set(Helper.launch("parent", retry.toString()));
					return launcher.get();
				} catch (IOException e) {
					throw new AssertionError(e);
				}
			}

			@Override
			protected String handleProgression(String line) {
				if (line.startsWith("child=")) {
					child.set(ProcessHandle.of(Long.parseLong(line.substring(6))).orElseThrow());
					ready.countDown();
				}
				return null;
			}
		};
		final AtomicReference<Throwable> error = new AtomicReference<>();
		final Thread worker = new Thread(() -> {
			try {
				executor.start();
			} catch (Throwable t) {
				error.set(t);
			}
		});
		worker.start();
		try {
			assertTrue(ready.await(15, TimeUnit.SECONDS));
			assertTrue(child.get().isAlive());
			executor.stop();
			worker.join(5000);
			assertFalse(worker.isAlive());
			assertTrue(String.valueOf(error.get()), error.get() instanceof ExecutorStoppedException);
			assertFalse(launcher.get().isAlive());
			assertFalse("Launcher retried after cancellation", Files.exists(retry));
			if (child.get().isAlive()) {
				// Linux can retain a pid for an exited process until PID 1 reaps it.
				Path status = Path.of("/proc", Long.toString(child.get().pid()), "status");
				try {
					assertTrue(Files.readAllLines(status).stream().anyMatch(line -> line.startsWith("State:\tZ")));
				} catch (java.nio.file.NoSuchFileException e) {
					assertFalse(child.get().isAlive());
				}
			}
		} finally {
			executor.stop();
			if (child.get() != null && child.get().isAlive()) {
				child.get().destroyForcibly();
			}
			Files.deleteIfExists(retry);
			Files.deleteIfExists(directory);
		}
	}

	@Test(timeout = 10000)
	public void stopDoesNotWaitForAnUnresponsiveProcessUnderItsMonitor() throws Exception {
		var destroying = new CountDownLatch(1);
		var release = new java.util.concurrent.Semaphore(0);
		var active = new CountDownLatch(1);
		var executor = new CmdExecutor("", "fixture", -1) {
			@Override
			protected Process buildProcess() {
				return new Process() {
					public java.io.InputStream getInputStream() { return java.io.InputStream.nullInputStream(); }
					public java.io.InputStream getErrorStream() { return java.io.InputStream.nullInputStream(); }
					public java.io.OutputStream getOutputStream() { return java.io.OutputStream.nullOutputStream(); }
					public int waitFor() throws InterruptedException {
						active.countDown();
						release.acquire();
						return 0;
					}
					public int exitValue() { throw new IllegalThreadStateException(); }
					public void destroy() {
						destroying.countDown();
						release.acquireUninterruptibly();
					}
				};
			}
		};
		var worker = java.util.concurrent.CompletableFuture.runAsync(() ->
				assertThrows(ExecutorStoppedException.class, executor::start), Thread::startVirtualThread);
		try {
			assertTrue(active.await(2, TimeUnit.SECONDS));
			var stop = java.util.concurrent.CompletableFuture.runAsync(executor::stop);
			stop.get(2, TimeUnit.SECONDS);
			assertTrue(destroying.await(2, TimeUnit.SECONDS));
			assertFalse(worker.isDone());
			executor.stop();
		} finally {
			release.release(2);
		}
		worker.get(2, TimeUnit.SECONDS);
	}

	public static class Helper {
		static Process launch(String role, String retry) throws IOException {
			return new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
					"-cp", System.getProperty("java.class.path"), Helper.class.getName(), role, retry).start();
		}

		public static void main(String[] args) throws Exception {
			if ("parent".equals(args[0])) {
				final Process child = launch("child", args[1]);
				System.out.println("child=" + child.pid());
				child.waitFor();
				// Record a retry without leaving a second worker behind on test failure.
				Files.createFile(Path.of(args[1]));
			} else {
				new CountDownLatch(1).await(45, TimeUnit.SECONDS);
			}
		}
	}
}
