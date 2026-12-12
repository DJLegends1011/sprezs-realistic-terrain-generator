package dev.terraintool.mixin;

import dev.terraintool.block.Grounding;
import dev.terraintool.block.LayerBlock;
import dev.terraintool.block.SmoothGround;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lowers the outline and collision shapes of plants standing on layer blocks (see {@link Grounding}); smooth layers' collision follows the ground ({@link SmoothGround}). */
@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class BlockStateBaseMixin {
	/** The block state this is mixed into. */
	private BlockState terraintool$self() {
		return (BlockState) (Object) this;
	}

	/**
	 * Lowers the shape a call is about to return by as far as the block sinks onto the ground under
	 * it, if it is a block that rests ({@link Grounding#rests}). Nothing where the shape was asked
	 * for without a place ({@code pos} null).
	 */
	private void terraintool$sink(BlockGetter level, BlockPos pos, CallbackInfoReturnable<VoxelShape> cir) {
		if (pos == null || !Grounding.rests(terraintool$self())) {
			return;
		}
		VoxelShape shape = cir.getReturnValue();
		double sink = shape.isEmpty() ? 0 : Grounding.sink(level, pos);
		if (sink > 0) {
			cir.setReturnValue(shape.move(0, -sink, 0));
		}
	}

	// getShape(level, pos) delegates to this one.
	/** A resting block's outline (what is aimed at and hit), lowered onto the ground. */
	@Inject(method = "getShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
			at = @At("RETURN"), cancellable = true)
	private void terraintool$sinkShape(BlockGetter level, BlockPos pos, CollisionContext context, CallbackInfoReturnable<VoxelShape> cir) {
		terraintool$sink(level, pos, cir);
	}

	/** A resting block's collision, lowered as its outline is. */
	@Inject(method = "getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
			at = @At("RETURN"), cancellable = true)
	private void terraintool$sinkCollision(BlockGetter level, BlockPos pos, CollisionContext context, CallbackInfoReturnable<VoxelShape> cir) {
		terraintool$sink(level, pos, cir);
	}

	/** A smooth layer's collision reaches above its block where the ground rises there
	 * ({@link SmoothGround#collision}): entities must look at it from the block above too. */
	@Inject(method = "hasLargeCollisionShape", at = @At("HEAD"), cancellable = true)
	private void terraintool$tallGround(CallbackInfoReturnable<Boolean> cir) {
		if (SmoothGround.smooth(terraintool$self())) {
			cir.setReturnValue(true);
		}
	}

	/** The two-argument form answers from a per-state cache, which can't know about the ground
	 * (resting blocks sink onto it, smooth layers are walked on as drawn, a layer is solid up to
	 * what stands on it). */
	@Inject(method = "getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
			at = @At("HEAD"), cancellable = true)
	private void terraintool$uncachedCollision(BlockGetter level, BlockPos pos, CallbackInfoReturnable<VoxelShape> cir) {
		if (pos != null && (Grounding.rests(terraintool$self()) || SmoothGround.smooth(terraintool$self()) || terraintool$self().getBlock() instanceof LayerBlock)) {
			cir.setReturnValue(terraintool$self().getCollisionShape(level, pos, CollisionContext.empty()));
		}
	}
}
