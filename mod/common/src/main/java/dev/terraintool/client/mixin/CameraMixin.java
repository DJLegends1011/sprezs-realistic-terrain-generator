package dev.terraintool.client.mixin;

import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Eases the camera over a step. Walking over the smooth ground the player steps up and down a
 * few sixteenths of a block at a time ({@code SmoothGround#collision}, {@code EntityMixin}); the
 * camera follows each step over a few frames instead of jumping to it, so a slope feels walked
 * rather than climbed. Jumps, falls, flying, swimming, riding and anything over a block follow
 * at once.
 */
@Mixin(Camera.class)
abstract class CameraMixin {
	/** Seconds for the eased camera to close about two thirds of a step. */
	@Unique
	private static final double TERRAINTOOL$EASE_S = 0.07;

	@Shadow
	private Entity entity;
	@Shadow
	private Vec3 position;

	/** The camera's eased height (its y in the world), or NaN before its first frame. */
	@Unique
	private double terraintool$eased = Double.NaN;
	/** When the last frame was eased ({@link System#nanoTime}). */
	@Unique
	private long terraintool$lastNanos;

	@Shadow
	protected abstract void setPosition(double x, double y, double z);

	/**
	 * Once the game has put the camera on its entity for the frame: while the entity walks, the
	 * camera's height closes on the one the game gave it over a few frames. Otherwise, and over a
	 * jump of more than a block, it is left where the game put it.
	 */
	@Inject(method = "alignWithEntity", at = @At("TAIL"), require = 1)
	private void terraintool$easeSteps(float partialTick, CallbackInfo ci) {
		long now = System.nanoTime();
		double dt = Math.min(0.1, (now - terraintool$lastNanos) / 1e9);
		terraintool$lastNanos = now;
		double target = position.y;
		boolean walking = entity instanceof LivingEntity living && living.onGround() && !living.isPassenger() && !living.isInWater()
				&& !(living instanceof Player player && player.getAbilities().flying);
		if (!walking || Double.isNaN(terraintool$eased) || Math.abs(target - terraintool$eased) > 1) {
			terraintool$eased = target;
			return;
		}
		terraintool$eased += (target - terraintool$eased) * (1 - Math.exp(-dt / TERRAINTOOL$EASE_S));
		setPosition(position.x, terraintool$eased, position.z);
	}
}
