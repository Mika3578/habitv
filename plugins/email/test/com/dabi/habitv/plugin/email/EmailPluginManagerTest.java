package com.dabi.habitv.plugin.email;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.Test;

import com.dabi.habitv.api.plugin.dto.CategoryDTO;
import com.dabi.habitv.framework.plugin.tpl.TemplateUtils;

public class EmailPluginManagerTest {
	@Test
	public void templates() {
		var categories = new EmailPluginManager().findCategory();
		assertEquals(Set.of(EmailConf.IMAP, EmailConf.POP),
				categories.stream().map(CategoryDTO::getName).collect(Collectors.toSet()));
		assertTrue(categories.stream().allMatch(CategoryDTO::isTemplate));
	}

	@Test
	public void listTestMailbox() {
		var plugin = new EmailPluginManager();
		var sample = TemplateUtils.buildSampleCat(plugin.getName(), "fixture", Map.of(
				EmailConf.HOST, MessageReceiverTest.setting("IMAP_HOST"),
				EmailConf.USER, MessageReceiverTest.setting("IMAP_USER"),
				EmailConf.PASSWORD, MessageReceiverTest.setting("IMAP_PASSWORD")));
		new CategoryDTO(plugin.getName(), EmailConf.IMAP, EmailConf.IMAP, "ext").addSubCategory(sample);
		assertNotNull(plugin.findEpisode(sample));
	}
}
