package dev.terraintool.mixin;

import dev.terraintool.world.SeededRandomState;
import net.minecraft.core.HolderGetter;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps the seed a world's random state was made from ({@link SeededRandomState}). */
@Mixin(RandomState.class)
public class RandomStateMixin implements SeededRandomState {
	/** The seed. */
	@Unique
	private long terraintool$seed;

	/** Keeps the seed as the random state is made. */
	@Inject(method = "<init>", at = @At("TAIL"))
	private void terraintool$keepSeed(NoiseGeneratorSettings settings, HolderGetter<NormalNoise.NoiseParameters> noises, long seed, CallbackInfo ci) {
		terraintool$seed = seed;
	}

	@Override
	public long terraintool$seed() {
		return terraintool$seed;
	}
}
