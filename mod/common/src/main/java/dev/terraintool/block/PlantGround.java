package dev.terraintool.block;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What plants stand on. 26.3 asks its tags supports_vegetation, supports_dry_vegetation,
 * supports_cactus, supports_sugar_cane and supports_bamboo; 1.21.1 has none of them, its plants
 * asking for dirt or farmland (a bush), the dead bush's ground, sand (cactus), dirt or sand (sugar
 * cane) and bamboo's ground instead. The mod's data keeps tags of 26.3's names, which hold its
 * layers, and both are asked: here for the mod's own plants, and by mixins for vanilla's
 * ({@code BushBlockMixin} and its neighbours), so every plant stands where it stood on 26.3.
 */
public final class PlantGround {
	/** The mod's tags of 26.3's names: what plants, plants of dry ground, cacti, sugar cane and bamboo stand on. */
	public static final TagKey<Block> VEGETATION = tag("supports_vegetation");
	public static final TagKey<Block> DRY_VEGETATION = tag("supports_dry_vegetation");
	public static final TagKey<Block> CACTUS = tag("supports_cactus");
	public static final TagKey<Block> SUGAR_CANE = tag("supports_sugar_cane");
	public static final TagKey<Block> BAMBOO = tag("supports_bamboo");

	private PlantGround() {
	}

	/** A block tag in vanilla's own namespace. */
	private static TagKey<Block> tag(String name) {
		return TagKey.create(Registries.BLOCK, ResourceLocation.withDefaultNamespace(name));
	}

	/** Ground plants grow on (26.3's supports_vegetation): soil, farmland and the soil layers. */
	static boolean vegetation(BlockState state) {
		return state.is(BlockTags.DIRT) || state.is(Blocks.FARMLAND) || state.is(VEGETATION);
	}

	/** Dry ground (26.3's supports_dry_vegetation): sand, terracotta, soil, and the sand and soil layers. */
	static boolean dry(BlockState state) {
		return state.is(BlockTags.DEAD_BUSH_MAY_PLACE_ON) || state.is(DRY_VEGETATION);
	}

	/** Ground cactus stands on (26.3's supports_cactus): sand and the sand layers. */
	static boolean cactus(BlockState state) {
		return state.is(BlockTags.SAND) || state.is(CACTUS);
	}
}
