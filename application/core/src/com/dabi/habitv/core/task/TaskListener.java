package com.dabi.habitv.core.task;

public interface TaskListener {

	void onTaskEnded();

	void onTaskFailed();

	default void onTaskFinished() {
	}

}
