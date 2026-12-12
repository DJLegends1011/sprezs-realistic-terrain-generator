package net.sprezmods.farview.mixin;

import java.util.Set;
import java.util.function.Function;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.densityfunction.DensitySamplerSet;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.MaterialSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * The game's surface rules' context, made and moved column by column outside a chunk: the far
 * view (VanillaSource) asks a vanilla world's own rules what each far column's top is (grass,
 * sand, snow, the badlands' bands), as the game does building a chunk's surface.
 */
@Mixin(MaterialRuleContext.class)
public interface MaterialRuleContextAccessor {
	/** A new context: the game's own constructor, its arguments the game's. */
	@Invoker("<init>")
	static MaterialRuleContext create(MaterialSystem system, RandomState randomState, DensityVolume expectedVolume, DensitySamplerSet densitySamplers,
			Function<BlockPos, Holder<Biome>> biomeGetter, WorldGenerationContext context, Set<Holder<Biome>> possibleBiomes) {
		throw new AssertionError();
	}

	/** Moves it to the column at (blockX, blockZ), given the surface's slope there (the game's updateXZ). */
	@Invoker("updateXZ")
	void sprezfarview$updateXZ(int blockX, int blockZ, int surfaceGradientX, int surfaceGradientZ);

	/**
	 * Moves it to the column's block at blockY (the game's updateY): how many blocks of the ground
	 * lie from its top down to that one (1 for the top block) and from its bottom up to it, and
	 * the top of the water over the column (Integer.MIN_VALUE for none).
	 */
	@Invoker("updateY")
	void sprezfarview$updateY(int stoneDepthAbove, int stoneDepthBelow, int waterHeight, int blockY);
}
