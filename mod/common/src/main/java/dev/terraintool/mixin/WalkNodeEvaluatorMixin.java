package dev.terraintool.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.terraintool.block.LayerBlock;
import dev.terraintool.block.SmoothGround;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Animals find their way over the layered ground as it is walked ({@link SmoothGround#middle}):
 * a layer's floor is its surface at its middle, not the top of its collision, which on a slope
 * reaches up to its uphill corner (up to a block or two above it), so slopes looked like walls to
 * pathfinding; and a layer is walked in (its surface under half a block up its block, as low snow
 * is) or on (higher), by where its surface is rather than by how many layers its block has, so
 * an animal standing on a thin layer has somewhere to start from; and a jump's headroom (asked of
 * animals under a block wide) leaves out the smooth ground's rise within its block, which an
 * animal steps over, up to half a block: the surface at a block's middle is lower than at its
 * uphill side, and the box clipped it, so narrow animals found no way up slopes.
 */
@Mixin(WalkNodeEvaluator.class)
abstract class WalkNodeEvaluatorMixin {
	/** The blocks handled here: the mod's layers, and snow unless the terrain is blocky. */
	private static boolean terraintool$layer(BlockState s) {
		// Snow is vanilla's to path over where the terrain is blocky.
		return s.getBlock() instanceof LayerBlock || s.is(Blocks.SNOW) && !SmoothGround.blockyWorld;
	}

	/**
	 * The floor at {@code pos} where a layer makes it: the surface, at its middle, of a layer in
	 * that block if it is walked in (its surface under half a block up), else of a layer in the
	 * block below. Any other floor is left to vanilla.
	 */
	@Inject(method = "getFloorLevel(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)D", at = @At("HEAD"), cancellable = true)
	private static void terraintool$layerFloor(BlockGetter level, BlockPos pos, CallbackInfoReturnable<Double> cir) {
		if (SmoothGround.legacyPaths) {
			return;
		}
		BlockState here = level.getBlockState(pos);
		if (terraintool$layer(here)) {
			// A layer walked in: the floor is its surface.
			float h = SmoothGround.middle(level, pos, here);
			if (h < 0.5F) {
				cir.setReturnValue(pos.getY() + (double) h);
				return;
			}
		}
		BlockPos below = pos.below();
		BlockState s = level.getBlockState(below);
		if (terraintool$layer(s)) {
			cir.setReturnValue(below.getY() + (double) SmoothGround.middle(level, below, s));
		}
	}

	// 1.20.1 tests a jump's headroom in findAcceptedNode itself (its only box test; 1.21.1 split it out as tryJumpOn).
	@WrapOperation(method = "findAcceptedNode", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/pathfinder/WalkNodeEvaluator;hasCollisions(Lnet/minecraft/world/phys/AABB;)Z"))
	/**
	 * A jump's headroom: where vanilla's box hits something and a smooth layer is at its feet or in
	 * the block under them, the test is made again with the box's bottom raised by up to half a
	 * block, so the ground's rise within its block doesn't count. Anywhere else the hit stands.
	 */
	private boolean terraintool$headroom(WalkNodeEvaluator self, AABB box, Operation<Boolean> original) {
		boolean hit = original.call(self, box);
		if (!hit || SmoothGround.legacyPaths) {
			return hit;
		}
		BlockGetter level = ((NodeEvaluatorAccess) self).terraintool$level();
		int y = Mth.floor(box.minY);
		BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
		boolean smooth = false;
		for (int x = Mth.floor(box.minX); x <= Mth.floor(box.maxX) && !smooth; x++) {
			for (int z = Mth.floor(box.minZ); z <= Mth.floor(box.maxZ) && !smooth; z++) {
				for (int k = -1; k <= 0 && !smooth; k++) {
					smooth = SmoothGround.smooth(level.getBlockState(m.set(x, y + k, z)));
				}
			}
		}
		if (!smooth) {
			return true;
		}
		return original.call(self, box.setMinY(box.minY + Math.min(0.5, box.getYsize() - 0.01)));
	}

	/**
	 * A layer's path type, by where its surface is at its middle: under half a block up its block
	 * it is walked in (open, or water if waterlogged); higher, it is blocked and walked on. (What a block is to
	 * pathfinding by itself: 1.21.1's getPathTypeFromState.)
	 */
	@Inject(method = "getBlockPathTypeRaw(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/pathfinder/BlockPathTypes;",
			at = @At("HEAD"), cancellable = true)
	private static void terraintool$layerType(BlockGetter level, BlockPos pos, CallbackInfoReturnable<BlockPathTypes> cir) {
		if (SmoothGround.legacyPaths) {
			return;
		}
		BlockState s = level.getBlockState(pos);
		if (terraintool$layer(s)) {
			boolean in = SmoothGround.middle(level, pos, s) < 0.5F;
			boolean wet = s.getBlock() instanceof LayerBlock && s.getValue(LayerBlock.WATERLOGGED);
			cir.setReturnValue(!in ? BlockPathTypes.BLOCKED : wet ? BlockPathTypes.WATER : BlockPathTypes.OPEN);
		}
	}
}
