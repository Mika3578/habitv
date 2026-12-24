package com.dabi.habitv.core.task;

public enum EnqueueSkipReason {
	ALREADY_DOWNLOADED,
	ALREADY_QUEUED,
	ALREADY_PAUSED,
	ALREADY_DOWNLOADING,
	DUPLICATE_IN_BATCH
}
