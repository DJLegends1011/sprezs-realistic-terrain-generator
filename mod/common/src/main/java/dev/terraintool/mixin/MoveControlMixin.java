package dev.terraintool.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.terraintool.block.SmoothGround;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A mob walking on the smooth ground doesn't hop at every step. Vanilla has a mob jump while its
 * feet are below the top of the collision of the block it stands in (to climb out of a slab or
 * a path block); a smooth layer's collision tops out at its uphill corner, so on a slope that was
 * always, and animals hopped their way along (DevFauna counted about one jump per animal every
 * three seconds). Here the layer's top is its surface at its middle ({@link SmoothGround#middle}):
 * a mob under that still climbs out; one standing on it walks.
 */
@Mixin(MoveControl.class)
abstract class MoveControlMixin {
	/**
	 * The shape whose top a mob's feet are measured against: for a smooth layer, a box as high as
	 * its surface at its middle (nothing, if that is at its block's floor) in place of its collision.
	 */
	@WrapOperation(method = "tick", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/block/state/BlockState;getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;"))
	private VoxelShape terraintool$surfaceToClimb(BlockState state, BlockGetter level, BlockPos pos, Operation<VoxelShape> original) {
		if (SmoothGround.legacyPaths || !SmoothGround.smooth(state)) {
			return original.call(state, level, pos);
		}
		float h = SmoothGround.middle(level, pos, state);
		return h <= 0 ? Shapes.empty() : Shapes.box(0, 0, 0, 1, h, 1);
	}
}
