package dev.terraintool.mixin;

import dev.terraintool.block.SmoothGround;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Walking over the smooth ground ({@code SmoothGround#collision}), a flight of small steps.
 *
 * <p>Stepping up is vanilla's: 1.20.1 lifts an entity its whole step height and takes whichever
 * carries it further, which crosses a block's worth of small steps in one stride. (1.21 tries
 * the heights of what it ran into from the lowest and takes the first that moves it at all, which
 * the 1.21.1 port reorders to the furthest first; 1.20.1 has nothing to reorder.)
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
}
