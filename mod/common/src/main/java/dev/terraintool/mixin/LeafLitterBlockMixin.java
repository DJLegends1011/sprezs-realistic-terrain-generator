package dev.terraintool.mixin;

import dev.terraintool.block.LayerBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.LeafLitterBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Leaf litter needs a sturdy face below, which a partial layer doesn't have; it lies on layers
 * too (and is drawn on their surface, see {@code Grounding}).
 */
@Mixin(LeafLitterBlock.class)
abstract class LeafLitterBlockMixin {
	/** Litter stays on any of the mod's layers, whatever the layer's height. */
	@Inject(method = "canSurvive", at = @At("HEAD"), cancellable = true)
	private void terraintool$onLayers(BlockState state, LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		if (level.getBlockState(pos.below()).getBlock() instanceof LayerBlock) {
			cir.setReturnValue(true);
		}
	}
}
