package net.sprezmods.farview.mixin;

import java.util.function.Function;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.SurfaceRules;
import net.minecraft.world.level.levelgen.SurfaceSystem;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * The game's surface rules' context, made and moved column by column outside a chunk: the far
 * view (VanillaSource) asks a vanilla world's own rules what each far column's top is (grass,
 * sand, snow, the badlands' bands), as the game does building a chunk's surface.
 */
@Mixin(SurfaceRules.Context.class)
public interface SurfaceRulesContextAccessor {
	/**
	 * A new context: the game's own constructor, its arguments the game's (the chunk is read for
	 * its heights by the rules' steep slopes, the noise chunk for its preliminary surface).
	 */
	@Invoker("<init>")
	static SurfaceRules.Context create(SurfaceSystem system, RandomState randomState, ChunkAccess chunk, NoiseChunk noiseChunk, Function<BlockPos, Holder<Biome>> biomeGetter,
			Registry<Biome> biomes, WorldGenerationContext context) {
		throw new AssertionError();
	}

	/** Moves it to the column at (blockX, blockZ) (the game's updateXZ). */
	@Invoker("updateXZ")
	void sprezfarview$updateXZ(int blockX, int blockZ);

	/**
	 * Moves it to the column's block at (blockX, blockY, blockZ) (the game's updateY): how many
	 * blocks of the ground lie from its top down to that one (1 for the top block) and from its
	 * bottom up to it, and the top of the water over the column (Integer.MIN_VALUE for none).
	 */
	@Invoker("updateY")
	void sprezfarview$updateY(int stoneDepthAbove, int stoneDepthBelow, int waterHeight, int blockX, int blockY, int blockZ);
}
