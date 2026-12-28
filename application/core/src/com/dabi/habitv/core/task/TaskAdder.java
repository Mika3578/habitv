package com.dabi.habitv.core.task;


public interface TaskAdder {

	default boolean restorePaused(com.dabi.habitv.api.plugin.dto.EpisodeDTO episode) {
		return false;
	}

	TaskAdResult addRetreiveTask(RetrieveTask retreiveTask);

	TaskAdResult addExportTask(ExportTask exportTask, String category);

	TaskAdResult addDownloadTask(DownloadTask downloadTask, String channel);

}
