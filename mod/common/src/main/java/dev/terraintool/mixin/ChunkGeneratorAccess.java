package dev.terraintool.mixin;

import java.util.List;
import java.util.function.Supplier;

import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The world's features step by step, in the order whose places give each its seed, to place other
 * mods' as vanilla does ({@link dev.terraintool.world.ContinentsChunkGenerator}).
 */
@Mixin(ChunkGenerator.class)
public interface ChunkGeneratorAccess {
	/** One entry per decoration step: the step's features in the game's order, and each one's index in it. */
	@Accessor("featuresPerStep")
	Supplier<List<FeatureSorter.StepFeatureData>> terraintool$featuresPerStep();
}
