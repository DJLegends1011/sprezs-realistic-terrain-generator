package dev.terraintool.client;

import java.util.List;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

/** A screen's widgets (its buttons and fields), for the dev harnesses that press them. */
public final class Widgets {
	private Widgets() {
	}

	/** The screen's children that are widgets, in the screen's own order. */
	public static List<AbstractWidget> of(Screen screen) {
		return screen.children().stream().filter(c -> c instanceof AbstractWidget).map(c -> (AbstractWidget) c).toList();
	}
}
