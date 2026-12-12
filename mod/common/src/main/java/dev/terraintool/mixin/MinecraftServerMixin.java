package dev.terraintool.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.terraintool.world.ContinentsChunkGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Climate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A new world of continents starts its players on the spawn continent's dry land: the chunk the
 * generator picks ({@link ContinentsChunkGenerator#getOrigin}) stands in for the one vanilla's climate
 * would (26.3 asks the generator itself; 26.2 doesn't).
 */
@Mixin(MinecraftServer.class)
public class MinecraftServerMixin {
	/** The start of the world's players: the generator's choice in a world of continents, else vanilla's. */
	@WrapOperation(method = "setInitialSpawn", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/biome/Climate$Sampler;findSpawnPosition()Lnet/minecraft/core/BlockPos;"))
	private static BlockPos terraintool$spawn(Climate.Sampler sampler, Operation<BlockPos> original, @Local(argsOnly = true) ServerLevel level) {
		if (level.getChunkSource().getGenerator() instanceof ContinentsChunkGenerator g) {
			return g.getOrigin(level.getChunkSource().randomState()).getWorldPosition();
		}
		return original.call(sampler);
	}
}
