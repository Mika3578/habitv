package com.dabi.habitv.tray.controller.todl;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.StatusEnum;

/**
 * Skips pure grouping levels of the category tree (for example a single
 * "Principal" node holding a single "Programmes" node) so that the useful
 * categories appear right under their plugin.
 */
final class CategoryTreeCompaction {

	private CategoryTreeCompaction() {
	}

	/** Categories shown in the tree: not deleted and not hidden by the filter. */
	static List<CategoryDTO> visibleCategories(final Collection<CategoryDTO> categories,
			final Predicate<CategoryDTO> hidden) {
		if (categories == null || categories.isEmpty()) {
			return Collections.emptyList();
		}
		final List<CategoryDTO> visible = new ArrayList<>();
		for (CategoryDTO category : categories) {
			if (!category.isDeleted() && !hidden.test(category)) {
				visible.add(category);
			}
		}
		return visible;
	}

	/**
	 * Returns the categories to attach under a tree node, skipping every
	 * level that is the only visible child and only groups other categories
	 * (not downloadable, not a template, with visible sub-categories).
	 */
	static List<CategoryDTO> compactedChildren(final Collection<CategoryDTO> categories,
			final Predicate<CategoryDTO> hidden) {
		List<CategoryDTO> visible = visibleCategories(categories, hidden);
		while (visible.size() == 1 && isGroupingOnly(visible.get(0), hidden)) {
			visible = visibleCategories(visible.get(0).getSubCategories(), hidden);
		}
		return visible;
	}

	private static boolean isGroupingOnly(final CategoryDTO category,
			final Predicate<CategoryDTO> hidden) {
		// Keep the row available for unfreezing or clearing a selection.
		return (category.getState() == null || category.getState() == StatusEnum.EXIST)
				&& !category.isSelected()
				&& !category.isDownloadable() && !category.isTemplate()
				&& !visibleCategories(category.getSubCategories(), hidden).isEmpty();
	}
}
