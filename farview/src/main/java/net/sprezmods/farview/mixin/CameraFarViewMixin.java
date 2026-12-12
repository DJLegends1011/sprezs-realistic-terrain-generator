package net.sprezmods.farview.mixin;

import net.minecraft.client.renderer.GameRenderer;
import net.sprezmods.farview.FarView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * With the far view, the game's far plane reaches it (FarView): the far view's depth, written into
 * the game's after it is drawn (FarRenderer), stays nearer than it, so what the game draws later
 * (clouds, weather, translucent things) goes behind the far land where it should.
 */
@Mixin(GameRenderer.class)
abstract class CameraFarViewMixin {
	@Inject(method = "getDepthFar", at = @At("RETURN"), cancellable = true)
	private void sprezfarview$farPlane(CallbackInfoReturnable<Float> cir) {
		if (FarView.active()) {
			cir.setReturnValue(Math.max(cir.getReturnValueF(), FarView.depthFar()));
		}
	}
}
