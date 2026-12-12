package dev.terraintool.platform;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ItemLike;

/** The game's moments the mod listens to, on both sides; the loader fires them ({@link Platform}). */
public final class Events {
	/** A server starting (a dedicated one, or a client's own for its world), before its levels load. */
	public static final List<Consumer<MinecraftServer>> SERVER_STARTING = new ArrayList<>();
	/** The server stopped, its levels closed. */
	public static final List<Consumer<MinecraftServer>> SERVER_STOPPED = new ArrayList<>();
	/** The end of each of the server's ticks. */
	public static final List<Consumer<MinecraftServer>> END_SERVER_TICK = new ArrayList<>();
	/** An entity come into a server's level, new or loaded with its chunk: it and the level. */
	public static final List<BiConsumer<Entity, ServerLevel>> ENTITY_LOAD = new ArrayList<>();
	/** A player joined the server. */
	public static final List<Consumer<net.minecraft.server.level.ServerPlayer>> PLAYER_JOIN = new ArrayList<>();
	/** A living entity hurt (after the damage is done): it, the source, the damage taken. */
	public static final List<Hurt> AFTER_DAMAGE = new ArrayList<>();
	/** Items for the creative menu's natural blocks and spawn eggs tabs. */
	public static final List<Consumer<Consumer<ItemLike>>> NATURAL_BLOCKS_TAB = new ArrayList<>();
	public static final List<Consumer<Consumer<ItemLike>>> SPAWN_EGGS_TAB = new ArrayList<>();

	/** A listener to {@link #AFTER_DAMAGE}. */
	public interface Hurt {
		/** The entity hurt, by what, and the damage it took. */
		void hurt(LivingEntity entity, DamageSource source, float taken);
	}

	private Events() {
	}

	/** Tells each listener of the value, in the order they were added. */
	public static <T> void fire(List<Consumer<T>> listeners, T value) {
		for (Consumer<T> l : listeners) {
			l.accept(value);
		}
	}
}
