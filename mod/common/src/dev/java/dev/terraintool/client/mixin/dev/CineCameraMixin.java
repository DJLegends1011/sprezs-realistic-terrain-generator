package dev.terraintool.client.mixin.dev;

import dev.terraintool.client.DevHooks;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Development only: the camera where a DevCine script has it, and the world's field of view
 * narrowed by its zoom; the game's own otherwise. Applied after the mod's easing of the camera
 * over steps ({@code CameraMixin}), so the script has the last word.
 */
@Mixin(value = Camera.class, priority = 1100)
abstract class CineCameraMixin {
	@Shadow
	protected abstract void setPosition(double x, double y, double z);

	@Shadow
	protected abstract void setRotation(float yRot, float xRot);

	/** Once the game has placed the camera: moved and turned to where the script holds it, if it holds it. */
	@Inject(method = "alignWithEntity", at = @At("TAIL"))
	private void terraintool$cine(float partialTick, CallbackInfo ci) {
		double[] cam = DevHooks.camera();
		if (cam != null) {
			setRotation((float) cam[3], (float) cam[4]);
			setPosition(cam[0], cam[1], cam[2]);
		}
	}

	/** The field of view the game worked out, narrowed by the script's zoom. */
	@Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
	private void terraintool$cineFov(float partialTicks, CallbackInfoReturnable<Float> cir) {
		if (DevHooks.cine != null) {
			cir.setReturnValue(DevHooks.fov(cir.getReturnValue()));
		}
	}
}
