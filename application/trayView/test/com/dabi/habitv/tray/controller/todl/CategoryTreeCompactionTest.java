package com.dabi.habitv.tray.controller.todl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Predicate;

import org.junit.Test;

import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.api.plugin.dto.StatusEnum;

public class CategoryTreeCompactionTest {

	private static final Predicate<CategoryDTO> NONE_HIDDEN = category -> false;

	private static CategoryDTO group(final String name, final CategoryDTO... children) {
		final CategoryDTO category = new CategoryDTO("p", name, name, null);
		category.addSubCategories(new LinkedHashSet<>(Arrays.asList(children)));
		return category;
	}

	private static CategoryDTO leaf(final String name) {
		final CategoryDTO category = new CategoryDTO("p", name, name, null);
		category.setDownloadable(true);
		return category;
	}

	@Test
	public void skipsSingleGroupingLevels() {
		final CategoryDTO highlights = leaf("Highlights");
		final CategoryDTO principal = group("Principal", group("Programmes", highlights));

		final List<CategoryDTO> children = CategoryTreeCompaction.compactedChildren(
				Collections.singleton(principal), NONE_HIDDEN);

		assertEquals(Collections.singletonList(highlights), children);
	}

	@Test
	public void keepsGroupsThatHaveSiblings() {
		final CategoryDTO england = group("England", leaf("Premier League"));
		final CategoryDTO spain = group("Spain", leaf("Liga"));

		final List<CategoryDTO> children = CategoryTreeCompaction.compactedChildren(
				new LinkedHashSet<>(Arrays.asList(england, spain)), NONE_HIDDEN);

		assertEquals(Arrays.asList(england, spain), children);
	}

	@Test
	public void keepsSingleDownloadableOrTemplateCategory() {
		final CategoryDTO downloadable = leaf("Unique");
		downloadable.addSubCategories(Collections.singleton(leaf("Child")));
		assertEquals(Collections.singletonList(downloadable), CategoryTreeCompaction
				.compactedChildren(Collections.singleton(downloadable), NONE_HIDDEN));

		final CategoryDTO template = group("Template", leaf("Child"));
		template.setTemplate(true);
		assertEquals(Collections.singletonList(template), CategoryTreeCompaction
				.compactedChildren(Collections.singleton(template), NONE_HIDDEN));
	}

	@Test
	public void keepsFrozenAndSelectedGroupsAccessible() {
		CategoryDTO group = group("Group", leaf("Child"));
		for (var state : List.of(StatusEnum.USER, StatusEnum.DELETED, StatusEnum.FAILED, StatusEnum.NEW)) {
			group.setState(state);
			assertEquals(List.of(group), CategoryTreeCompaction.compactedChildren(List.of(group), NONE_HIDDEN));
		}
		group.setState(StatusEnum.EXIST);
		group.setSelected(true);
		assertEquals(List.of(group), CategoryTreeCompaction.compactedChildren(List.of(group), NONE_HIDDEN));
		group.setSelected(false);
		assertEquals(List.copyOf(group.getSubCategories()),
				CategoryTreeCompaction.compactedChildren(List.of(group), NONE_HIDDEN));
	}

	@Test
	public void ignoresDeletedAndHiddenCategories() {
		final CategoryDTO kept = leaf("Kept");
		final CategoryDTO deleted = leaf("Deleted");
		deleted.setDeleted(true);
		final CategoryDTO hidden = leaf("Hidden");
		final CategoryDTO principal = group("Principal", kept, deleted, hidden);

		final List<CategoryDTO> children = CategoryTreeCompaction.compactedChildren(
				Collections.singleton(principal), category -> category == hidden);

		assertEquals(Collections.singletonList(kept), children);
	}

	@Test
	public void keepsGroupWhoseChildrenAreAllHidden() {
		final CategoryDTO child = leaf("Child");
		final CategoryDTO principal = group("Principal", child);

		final List<CategoryDTO> children = CategoryTreeCompaction.compactedChildren(
				Collections.singleton(principal), category -> category == child);

		assertEquals(Collections.singletonList(principal), children);
	}

	@Test
	public void emptyInputGivesEmptyList() {
		assertTrue(CategoryTreeCompaction.compactedChildren(null, NONE_HIDDEN).isEmpty());
	}
}
