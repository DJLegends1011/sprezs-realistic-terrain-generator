package dev.terraintool.mixin;

import dev.terraintool.block.PlantGround;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.DeadBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The dead bush stands on dead_bush_may_place_on, and, as on 26.3 (supports_dry_vegetation), on
 * the mod's sand and soil layers ({@link PlantGround#DRY_VEGETATION}).
 */
@Mixin(DeadBushBlock.class)
abstract class DeadBushBlockMixin {
	@Inject(method = "mayPlaceOn", at = @At("HEAD"), cancellable = true)
	private void terraintool$onLayers(BlockState state, BlockGetter level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		if (state.is(PlantGround.DRY_VEGETATION)) {
			cir.setReturnValue(true);
		}
	}
}
