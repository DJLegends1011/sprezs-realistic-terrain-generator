package dev.terraintool.platform;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** The client's moments the mod listens to; the loader fires them ({@link Platform}). Client only. */
public final class ClientEvents {
	/** The start of each of the client's ticks. */
	public static final List<Consumer<Minecraft>> START_TICK = new ArrayList<>();
	/** The end of each of the client's ticks. */
	public static final List<Consumer<Minecraft>> END_TICK = new ArrayList<>();
	/** A chat or game message the player receives. */
	public static final List<Consumer<Component>> MESSAGE = new ArrayList<>();
	/** A screen set up (its widgets made). */
	public static final List<BiConsumer<Minecraft, Screen>> SCREEN_INIT = new ArrayList<>();

	private ClientEvents() {
	}
}
