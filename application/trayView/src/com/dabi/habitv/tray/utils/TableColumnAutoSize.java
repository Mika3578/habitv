package com.dabi.habitv.tray.utils;

import javafx.scene.control.TableColumn;
import javafx.scene.text.Text;

/**
 * Sizes {@link TableColumn}s from header and cell text width so compact columns
 * stay tight while flexible ones absorb remaining table space.
 */
public final class TableColumnAutoSize {

	private static final double CELL_PADDING = 28.0d;

	private TableColumnAutoSize() {
	}

	public static double textWidth(final String value) {
		if (value == null || value.isEmpty()) {
			return 0.0d;
		}
		return new Text(value).getLayoutBounds().getWidth();
	}

	public static double widthFor(final String header, final double maxContentWidth) {
		return Math.ceil(Math.max(textWidth(header), maxContentWidth) + CELL_PADDING);
	}

	public static void applyFixed(final TableColumn<?, ?> column, final double maxContentWidth) {
		final double width = widthFor(column.getText(), maxContentWidth);
		column.setMinWidth(width);
		column.setPrefWidth(width);
		column.setMaxWidth(width);
	}

	public static void applyFlexible(final TableColumn<?, ?> column, final double maxContentWidth,
			final double minWidth) {
		final double width = Math.max(minWidth, widthFor(column.getText(), maxContentWidth));
		column.setMinWidth(minWidth);
		column.setPrefWidth(width);
		column.setMaxWidth(Double.MAX_VALUE);
	}
}
