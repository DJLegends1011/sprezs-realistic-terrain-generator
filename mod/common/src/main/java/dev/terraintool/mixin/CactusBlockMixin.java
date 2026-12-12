package dev.terraintool.mixin;

import dev.terraintool.block.PlantGround;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Cactus stands on sand, and, as on 26.3 (supports_cactus), on the mod's sand layers
 * ({@link PlantGround#CACTUS}). The rest of its rule (nothing solid beside it, no liquid above)
 * is vanilla's.
 *
 * <p>Asked of what it answered rather than of its test of the ground: Forge's cactus asks the
 * ground (canSustainPlant) where vanilla's asks for sand, so the rule's other half is asked here
 * again, as vanilla's has it, when the ground is one of the layers.
 */
@Mixin(CactusBlock.class)
abstract class CactusBlockMixin {
	@Inject(method = "canSurvive", at = @At("RETURN"), cancellable = true)
	private void terraintool$onLayers(BlockState state, LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		if (cir.getReturnValueZ() || !level.getBlockState(pos.below()).is(PlantGround.CACTUS)) {
			return;
		}
		for (Direction d : Direction.Plane.HORIZONTAL) {
			if (level.getBlockState(pos.relative(d)).isSolid() || level.getFluidState(pos.relative(d)).is(FluidTags.LAVA)) {
				return;
			}
		}
		cir.setReturnValue(!level.getBlockState(pos.above()).liquid());
	}
}
