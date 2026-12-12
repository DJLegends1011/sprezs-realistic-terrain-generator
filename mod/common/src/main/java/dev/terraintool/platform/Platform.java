package dev.terraintool.platform;

import java.nio.file.Path;
import java.util.function.Supplier;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.SpawnPlacementType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.level.block.Block;

/**
 * What the mod needs from its loader (Fabric or NeoForge on this branch): each loader's entry point
 * sets {@link #set} to its own before anything else runs, and fires {@link Events} and
 * {@link ClientEvents}. The rest of the mod (mod/common) never touches a loader's API.
 */
public abstract class Platform {
	private static Platform instance;

	/** The loader's own, or null before its entry point has set it. */
	public static Platform get() {
		return instance;
	}

	/** Set once, by the loader's entry point (or a test's stand-in), before anything else of the mod runs. */
	public static void set(Platform p) {
		instance = p;
	}

	/** The game's directory (where saves, screenshots and the dev flags are). */
	public abstract Path gameDir();

	/** The game's config directory. */
	public abstract Path configDir();

	/** Whether a mod with this id is installed in this game. */
	public abstract boolean isModLoaded(String id);

	/** "fabric" or "neoforge" (or "forge"): for the log. */
	public abstract String loader();

	/** Fire catches and spreads to the block at these rates (as vanilla's FireBlock.setFlammable). */
	public abstract void flammable(Block block, int igniteOdds, int burnOdds);

	/** Tells a player whether the world's terrain is blocky (if the player's game has the mod). */
	public abstract void sendBlockyTerrain(net.minecraft.server.level.ServerPlayer player, dev.terraintool.world.BlockyTerrain message);

	/** An entity type's attributes, given to the loader to register at its time. */
	public abstract void attributes(EntityType<? extends LivingEntity> type, Supplier<AttributeSupplier.Builder> attributes);

	/** Where and when a mob type may spawn (vanilla's SpawnPlacements), given to the loader to register at its time. */
	public abstract <T extends Mob> void spawnPlacement(EntityType<T> type, SpawnPlacementType placement, Heightmap.Types heightmap,
			SpawnPlacements.SpawnPredicate<T> predicate);
}
