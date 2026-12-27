package com.dabi.habitv.framework.plugin.utils;

import java.util.LinkedList;
import java.util.List;

public final class ProcessingThreads {

	private static boolean blocker;

	private ProcessingThreads() {

	}

	private static final List<Process> PROCESSING_LIST = new LinkedList<>();

	public static void addProcessing(final Process process) {
		synchronized (ProcessingThreads.class) {
			if (!blocker) {
				PROCESSING_LIST.add(process);
				return;
			}
		}
		CmdExecutor.destroyProcessTree(process);
	}

	public static synchronized void removeProcessing(final Process process) {
		if (!blocker) {
			PROCESSING_LIST.remove(process);
		}
	}

	public static void killAllProcessing() {
		final List<Process> processes;
		synchronized (ProcessingThreads.class) {
			blocker = true;
			processes = List.copyOf(PROCESSING_LIST);
			PROCESSING_LIST.clear();
		}
		processes.forEach(CmdExecutor::destroyProcessTree);
	}

}
