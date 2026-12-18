package com.dabi.habitv.tray.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;

import javafx.application.Platform;
import javafx.scene.control.TableColumn;

public class TableColumnAutoSizeTest {

	@BeforeClass
	public static void initFx() {
		try {
			Platform.startup(new Runnable() {
				@Override
				public void run() {
					// toolkit only
				}
			});
		} catch (IllegalStateException alreadyStarted) {
			// another test already started the toolkit
		}
	}

	@Test
	public void textWidthIsZeroForBlank() {
		assertEquals(0.0d, TableColumnAutoSize.textWidth(null), 0.0d);
		assertEquals(0.0d, TableColumnAutoSize.textWidth(""), 0.0d);
	}

	@Test
	public void widthForUsesWidestOfHeaderAndContent() {
		final double headerOnly = TableColumnAutoSize.widthFor("Durée", 0.0d);
		final double withContent = TableColumnAutoSize.widthFor("Durée",
				TableColumnAutoSize.textWidth("1:05:00"));
		assertTrue(withContent >= headerOnly);
		assertTrue(withContent > TableColumnAutoSize.textWidth("1:05:00"));
	}

	@Test
	public void applyFixedLocksColumnWidth() {
		final TableColumn<Object, String> column = new TableColumn<>("Statut");
		TableColumnAutoSize.applyFixed(column, TableColumnAutoSize.textWidth("Téléchargé"));
		assertEquals(column.getPrefWidth(), column.getMinWidth(), 0.0d);
		assertEquals(column.getPrefWidth(), column.getMaxWidth(), 0.0d);
		assertTrue(column.getPrefWidth() > TableColumnAutoSize.textWidth("Statut"));
	}

	@Test
	public void applyFlexibleKeepsGrowingRoom() {
		final TableColumn<Object, String> column = new TableColumn<>("Épisode");
		TableColumnAutoSize.applyFlexible(column, TableColumnAutoSize.textWidth("La Bretagne - S1E6"),
				120.0d);
		assertEquals(120.0d, column.getMinWidth(), 0.0d);
		assertTrue(column.getPrefWidth() >= 120.0d);
		assertEquals(Double.MAX_VALUE, column.getMaxWidth(), 0.0d);
	}
}
