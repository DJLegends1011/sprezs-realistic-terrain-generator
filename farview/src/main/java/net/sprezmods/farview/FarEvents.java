package net.sprezmods.farview;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * The game's events the far view listens for: plain lists its parts add to as it starts, which each
 * loader's entry fires as its own events come (FarPlatform says why). Client events only in the
 * client.
 */
public final class FarEvents {
	/** The end of each of the client's ticks. */
	public static final List<Consumer<Minecraft>> CLIENT_TICK = new CopyOnWriteArrayList<>();
	/** The player has joined a world (singleplayer's or a server's) and can send messages. */
	public static final List<Consumer<Minecraft>> CLIENT_JOIN = new CopyOnWriteArrayList<>();
	/** The player has left it. */
	public static final List<Consumer<Minecraft>> CLIENT_LEAVE = new CopyOnWriteArrayList<>();
	/** A screen has been laid out (its widgets added). */
	public static final List<Consumer<Screen>> SCREEN_OPENED = new CopyOnWriteArrayList<>();
	/** The server has started (its levels loaded). */
	public static final List<Consumer<MinecraftServer>> SERVER_STARTED = new CopyOnWriteArrayList<>();
	/** The server is stopping (its levels still there). */
	public static final List<Consumer<MinecraftServer>> SERVER_STOPPING = new CopyOnWriteArrayList<>();
	/** The server has stopped (its chunks saved, its levels gone). */
	public static final List<Consumer<MinecraftServer>> SERVER_STOPPED = new CopyOnWriteArrayList<>();
	/** The end of each of the server's ticks. */
	public static final List<Consumer<MinecraftServer>> SERVER_TICK = new CopyOnWriteArrayList<>();
	/** A chunk of a server's level is unloading. */
	public static final List<BiConsumer<ServerLevel, LevelChunk>> CHUNK_UNLOAD = new CopyOnWriteArrayList<>();
	/** A player has left the server. */
	public static final List<Consumer<ServerPlayer>> PLAYER_LEAVE = new CopyOnWriteArrayList<>();

	private FarEvents() {
	}

	/** Tells each listener. */
	public static <T> void fire(List<Consumer<T>> listeners, T what) {
		for (Consumer<T> l : listeners) {
			l.accept(what);
		}
	}

	/** A chunk unloading, to each listener. */
	public static void chunkUnload(ServerLevel level, LevelChunk chunk) {
		for (BiConsumer<ServerLevel, LevelChunk> l : CHUNK_UNLOAD) {
			l.accept(level, chunk);
		}
	}
}
