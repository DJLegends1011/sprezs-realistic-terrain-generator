package dev.terraintool.client;

import dev.terraintool.block.FoliageBlock;
import dev.terraintool.block.ModBlocks;
import dev.terraintool.client.fauna.WildlifeRenderers;
import dev.terraintool.platform.ClientRegistrar;
import dev.terraintool.platform.Platform;
import net.minecraft.client.color.block.BlockColor;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.world.level.FoliageColor;
import net.minecraft.world.level.GrassColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.slf4j.LoggerFactory;

/**
 * The mod's client, the same for every loader: its loader's client entry point calls {@link #init}
 * once the client starts and {@link #register} with its registrar (dev.terraintool.platform), and
 * wraps the smooth ground's block models ({@link GroundQuads}) as its own model system allows.
 */
public class TerrainToolClient {
	/** A tree's foliage tone (RGB, multiplied with the texture): as drawn, cooler, warmer, darker. */
	private static final int[] TONE_COLOURS = { 0xFFFFFF, 0xE4ECD6, 0xF4EAC6, 0xD2DAC8 };

	/** The biome's grass colour (vanilla's default in hand and in menus). */
	private static final BlockColor GRASS = (state, level, pos, tint) ->
			level != null && pos != null ? BiomeColors.getAverageGrassColor(level, pos) : GrassColor.getDefaultColor();
	/** The biome's grass colour, read at the lower half of a two-block plant. */
	private static final BlockColor TALL_GRASS = (state, level, pos, tint) -> level != null && pos != null
			? BiomeColors.getAverageGrassColor(level, state.hasProperty(DoublePlantBlock.HALF) && state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos)
			: GrassColor.getDefaultColor();
	/** The biome's foliage colour. */
	private static final BlockColor FOLIAGE = (state, level, pos, tint) ->
			level != null && pos != null ? BiomeColors.getAverageFoliageColor(level, pos) : FoliageColor.getDefaultColor();
	/** A tree's tone ({@link FoliageBlock#TONE}). */
	private static final BlockColor TONES = (state, level, pos, tint) -> TONE_COLOURS[state.getValue(FoliageBlock.TONE)];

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

	/** The animals' renderers and the blocks' and items' colours, with the loader. */
	public static void register(ClientRegistrar r) {
		// The cut-out blocks, once the models are first baked (the loading screen gone).
		dev.terraintool.platform.ClientEvents.END_TICK.add(mc -> {
			if (mc.getOverlay() == null) {
				RenderLayers.assign(r);
			}
		});
		WildlifeRenderers.register(r);
		// Biome grass colour for the faces the grass layer's models mark with tintindex 0.
		r.blockColor(GRASS, ModBlocks.GRASS_LAYER);
		// The mod's foliage is coloured in its textures; the tint is only a tree's tone. The
		// vanilla-textured jungle leaves take the biome's foliage colour.
		r.blockColor(FOLIAGE, ModBlocks.FOLIAGE.get("jungle"));
		r.blockColor(TONES, ModBlocks.FOLIAGE.values().stream().filter(b -> b instanceof FoliageBlock).toArray(Block[]::new));
		// 26.3's poplar leaves: birch's leaves texture in their own colour.
		ModBlocks.POPLAR_COLOURS.forEach((leaf, colour) -> {
			r.blockColor((state, level, pos, tint) -> colour & 0xFFFFFF, ModBlocks.FOLIAGE.get(leaf));
			r.itemColor((stack, tint) -> colour, ModBlocks.FOLIAGE.get(leaf));
		});
		// Grass plants follow the biome's grass, as vanilla's do.
		r.blockColor(GRASS, ModBlocks.GRASS_TINTED.get("meadow_grass"));
		r.blockColor(TALL_GRASS, ModBlocks.GRASS_TINTED.get("tall_meadow_grass"));
		// In hand and in menus (26.3's item models carry these): vanilla's default grass and the jungle's foliage.
		r.itemColor((stack, tint) -> 0xFF000000 | GrassColor.getDefaultColor(), ModBlocks.GRASS_LAYER, ModBlocks.GRASS_TINTED.get("tall_meadow_grass"));
		r.itemColor((stack, tint) -> 0xFF000000 | GrassColor.get(0.5, 1.0), ModBlocks.GRASS_TINTED.get("meadow_grass"));
		r.itemColor((stack, tint) -> 0xFF48B518, ModBlocks.FOLIAGE.get("jungle"));
	}
}
