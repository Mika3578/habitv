package com.dabi.habitv.api.plugin.holder;

/** Optional capability for commands which understand fragment checkpoints. */
public interface ResumableProcess extends ProcessHolder {
	boolean usesPartFiles();
	boolean allowsResume();
	default boolean keepsFragments() { return false; }
	/** Allow a completed sibling stream to be reused while a partial stream continues. */
	default boolean enablePartFilesForResume() { return false; }
	void resumeFrom(int fragments, long bytes);
}
