package dev.terraintool.client;

import java.util.List;
import java.util.Set;

import dev.terraintool.block.FoliageBlock;
import dev.terraintool.block.ModBlocks;
import dev.terraintool.client.fauna.WildlifeRenderers;
import dev.terraintool.platform.ClientRegistrar;
import dev.terraintool.platform.Platform;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.color.block.BlockTintSources;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.slf4j.LoggerFactory;

/**
 * The mod's client, the same for every loader: its loader's client entry point calls {@link #init}
 * once the client starts and {@link #register} with its registrar (dev.terraintool.platform), and
 * wraps the smooth ground's block models ({@link GroundQuads}) as its own model system allows.
 */
public class TerrainToolClient {
	/** A tree's foliage tone (ARGB, multiplied with the texture): as drawn, cooler, warmer, darker. */
	private static final int[] TONE_COLOURS = { 0xFFFFFFFF, 0xFFE4ECD6, 0xFFF4EAC6, 0xFFD2DAC8 };
	/** The tint of the mod's foliage: its block state's tone ({@link FoliageBlock#TONE}). */
	private static final BlockTintSource TONES = new BlockTintSource() {
		@Override
		public int color(BlockState state) {
			return TONE_COLOURS[state.getValue(FoliageBlock.TONE)];
		}

		@Override
		public Set<Property<?>> relevantProperties() {
			return Set.of(FoliageBlock.TONE);
		}
	};

	private TerrainToolClient() {
	}

	/**
	 * The client's start: its settings, Distant Horizons' colour of the mod's foliage if it is
	 * installed, and the development harnesses when the dev client asks for them.
	 */
	public static void init() {
		ClientConfig.load();
		if (Platform.get().isModLoaded("distanthorizons")) {
			dev.terraintool.compat.DistantFoliage.register();
		}
		startDevTools("dev.terraintool.client.DevTools");
	}

	/**
	 * Starts development harnesses (screenshots, measures, scripted walks) by their class's name,
	 * if the game was started for them ({@code -Dterraintool.devshots=true}) and this build has
	 * them. They are the dev clients' own (the {@code src/dev} folders in the repository): no
	 * jar holds them, so in a released build this does nothing.
	 */
	public static void startDevTools(String tools) {
		if (!Boolean.getBoolean("terraintool.devshots")) {
			return;
		}
		try {
			Class.forName(tools).getMethod("start").invoke(null);
		} catch (ClassNotFoundException e) {
			LoggerFactory.getLogger("terraintool").info("-Dterraintool.devshots is set, but this build has no development harnesses ({})", tools);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("The development harnesses couldn't start (" + tools + ")", e);
		}
	}

	/** The animals' renderers and the blocks' tints, with the loader. */
	public static void register(ClientRegistrar r) {
		WildlifeRenderers.register(r);
		// Biome grass colour for the faces the grass layer's models mark with tintindex 0.
		r.blockTint(List.of(BlockTintSources.grass()), ModBlocks.GRASS_LAYER);
		// The mod's foliage is coloured in its textures; the tint is only a tree's tone. The
		// vanilla-textured jungle leaves take the biome's foliage colour.
		r.blockTint(List.of(BlockTintSources.foliage()), ModBlocks.FOLIAGE.get("jungle"));
		ModBlocks.FOLIAGE.values().stream().filter(b -> b instanceof FoliageBlock).forEach(b -> r.blockTint(List.of(TONES), b));
		// 26.3's poplar leaves, on 26.2 birch's leaves texture in their own colour.
		ModBlocks.POPLAR_COLOURS.forEach((leaf, colour) -> r.blockTint(List.of(BlockTintSources.constant(colour)), ModBlocks.FOLIAGE.get(leaf)));
		// Grass plants follow the biome's grass, as vanilla's do.
		r.blockTint(List.of(BlockTintSources.grass()), ModBlocks.GRASS_TINTED.get("meadow_grass"));
		r.blockTint(List.of(BlockTintSources.doubleTallGrass()), ModBlocks.GRASS_TINTED.get("tall_meadow_grass"));
	}
}
