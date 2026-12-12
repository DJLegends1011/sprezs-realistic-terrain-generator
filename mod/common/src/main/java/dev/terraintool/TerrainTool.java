package dev.terraintool;

import dev.terraintool.block.ModBlocks;
import dev.terraintool.fauna.Wildlife;
import dev.terraintool.platform.Events;
import dev.terraintool.platform.Platform;
import dev.terraintool.world.ContinentsBiomeSource;
import dev.terraintool.world.ContinentsChunkGenerator;
import dev.terraintool.world.Lookahead;
import dev.terraintool.world.TerrainWorld;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

/**
 * The mod's start, the same for every loader: its loader's entry point (dev.terraintool.fabric or
 * dev.terraintool.neoforge) sets the {@link Platform} and calls {@link #init} where the game's
 * registries take new entries, then fires {@link Events}.
 */
public class TerrainTool {
	/** The mod's id with every loader, and the namespace of what it registers and of its resources. */
	public static final String MOD_ID = "terraintool";

	/** An identifier in the mod's namespace: {@code terraintool:path}. */
	public static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
	}

	/**
	 * Registers what the mod adds (its blocks, the world's generator and biome source, the animals)
	 * and its listeners to {@link Events}. The loader's entry point calls it once, after it has set
	 * the {@link Platform}.
	 */
	public static void init() {
		ModBlocks.init();
		// The world of continents: a world type (the preset terraintool:continents, listed as
		// "Sprez's Realistic Terrain Generator") whose overworld the generator makes
		// (dev.terraintool.world).
		Registry.register(BuiltInRegistries.CHUNK_GENERATOR, id("continents"), ContinentsChunkGenerator.CODEC);
		Registry.register(BuiltInRegistries.BIOME_SOURCE, id("continents"), ContinentsBiomeSource.CODEC);
		// The continents' own animals (fauna/fauna.json).
		Wildlife.register();
		// Distant Horizons, if installed, fed straight from the continents.
		if (Platform.get().isModLoaded("distanthorizons") && System.getenv("TT_NO_DH_FEED") == null) {
			dev.terraintool.compat.DistantLod.register();
		}
		// The animals' spawn eggs in the creative menu's spawn eggs.
		Events.SPAWN_EGGS_TAB.add(output -> Wildlife.EGGS.forEach(output));
		Events.SERVER_STARTING.add(TerrainWorld::serverStarting);
		Events.SERVER_STOPPED.add(TerrainWorld::serverStopped);
		Events.END_SERVER_TICK.add(Lookahead::tick);
		Events.ENTITY_LOAD.add(Wildlife::outOfTheGround);
		// Players told whether the world is of vanilla blocks (no smooth ground), so they walk as the server does.
		dev.terraintool.world.BlockyTerrain.register();
		Events.NATURAL_BLOCKS_TAB.add(output -> {
			ModBlocks.LAYERS.values().forEach(output);
			ModBlocks.BRANCHES.values().forEach(output);
			ModBlocks.FALLEN_LOGS.values().forEach(output);
			ModBlocks.FOLIAGE.values().forEach(output);
			ModBlocks.PLANTS.values().forEach(output);
			output.accept(ModBlocks.SAGUARO);
			output.accept(ModBlocks.WALL_MOSS);
			ModBlocks.SAPLINGS.values().forEach(output);
		});
	}
}
