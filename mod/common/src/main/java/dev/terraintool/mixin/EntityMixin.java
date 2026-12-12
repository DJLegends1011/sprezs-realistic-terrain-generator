package dev.terraintool.mixin;

import java.util.List;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.terraintool.block.SmoothGround;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Walking over the smooth ground ({@code SmoothGround#collision}), a flight of small steps.
 *
 * <p>Stepping up takes the step height that carries an entity furthest. Vanilla tries the heights
 * of what it ran into from the lowest and takes the first that moves it at all; with a block's
 * worth of steps in one stride, as on the smooth ground, that
 * lifts it one small step and it runs into the next one's edge: it stops or is turned aside,
 * and a player loses their sprint, every few steps up a slope. Of heights that carry it as far,
 * the lowest is still taken.
 *
 * <p>Stepping down: walking off one of those steps onto the smooth ground, an entity is put down
 * on it at once, as far as it could have stepped up, instead of falling. Otherwise it is off the
 * ground for a moment at every step down a slope: it drops in jerks, its view stops bobbing
 * and its footsteps stop. A drop that isn't onto smooth ground, or is further than a step, is
 * fallen as ever, and a jump is never pulled down. The server, replaying a player's move, puts
 * it down the same way, so the two agree.
 */
@Mixin(Entity.class)
abstract class EntityMixin {
	/** Vanilla's: how much of {@code movement} a box can make among these shapes. */
	@Shadow
	private static Vec3 collideWithShapes(Vec3 movement, AABB box, List<VoxelShape> shapes) {
		throw new AssertionError();
	}

	/**
	 * Stepping down (see the class comment): an entity that has moved along the ground without
	 * rising, and now has smooth ground less than a step's height under it, is put down on it.
	 */
	@Inject(method = "collide", at = @At("RETURN"), cancellable = true)
	private void terraintool$stepDown(Vec3 movement, CallbackInfoReturnable<Vec3> cir) {
		Entity self = (Entity) (Object) this;
		float step = self.maxUpStep();
		Vec3 moved = cir.getReturnValue();
		if (step <= 0 || movement.y > 0 || !self.onGround() || self.isPassenger() || moved.horizontalDistanceSqr() < 1.0E-8) {
			return;
		}
		AABB box = self.getBoundingBox().move(moved);
		Level level = self.level();
		double down = Shapes.collide(Direction.Axis.Y, box, level.getBlockCollisions(self, box.expandTowards(0, -step, 0)), -step);
		if (down > -1.0E-7 || down <= -step + 1.0E-7 || !terraintool$smoothUnder(level, box.move(0, down, 0))) {
			return;
		}
		cir.setReturnValue(new Vec3(moved.x, moved.y + down, moved.z));
	}

	/** Whether a smooth layer is what a box standing here stands on (its collision reaches up to two blocks above it). */
	private static boolean terraintool$smoothUnder(Level level, AABB box) {
		int y = Mth.floor(box.minY - 1.0E-4);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int x = Mth.floor(box.minX); x <= Mth.floor(box.maxX - 1.0E-7); x++) {
			for (int z = Mth.floor(box.minZ); z <= Mth.floor(box.maxZ - 1.0E-7); z++) {
				for (int k = 0; k <= 2; k++) {
					if (SmoothGround.smooth(level.getBlockState(pos.set(x, y - k, z)))) {
						return true;
					}
				}
			}
		}
		return false;
	}

	/**
	 * Stepping up (see the class comment): of the step heights vanilla is about to try, the one that
	 * carries the entity furthest goes first (the lowest of those that carry it as far); the others
	 * keep their order after it.
	 */
	@WrapOperation(method = "collide", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/entity/Entity;collectCandidateStepUpHeights(Lnet/minecraft/world/phys/AABB;Ljava/util/List;FF)[F"))
	private float[] terraintool$furthestStepFirst(AABB box, List<VoxelShape> colliders, float maxStep, float skip, Operation<float[]> original,
			@Local(argsOnly = true) Vec3 movement) {
		float[] heights = original.call(box, colliders, maxStep, skip);
		if (heights.length < 2) {
			return heights;
		}
		int best = 0;
		double furthest = -1;
		for (int i = 0; i < heights.length; i++) {
			double d = collideWithShapes(new Vec3(movement.x, heights[i], movement.z), box, colliders).horizontalDistanceSqr();
			if (d > furthest + 1e-9) {
				furthest = d;
				best = i;
			}
		}
		if (best == 0) {
			return heights;
		}
		// Tried first; the rest as they were, in case it carries no further than standing still.
		float[] order = new float[heights.length];
		order[0] = heights[best];
		System.arraycopy(heights, 0, order, 1, best);
		System.arraycopy(heights, best + 1, order, best + 1, heights.length - best - 1);
		return order;
	}
}
