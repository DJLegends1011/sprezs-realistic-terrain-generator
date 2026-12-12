package net.sprezmods.farview.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.sprezmods.farview.FarView;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** With the far view, the camera's far plane reaches it (FarView), before the projection is set up from it. */
@Mixin(Camera.class)
abstract class CameraFarViewMixin {
	/** The camera's far plane (blocks). */
	@Shadow
	private float depthFar;

	/** Right after the camera sets its far plane: moved out to the far view's, if that is farther. */
	@Inject(method = "update", at = @At(value = "FIELD", target = "Lnet/minecraft/client/Camera;depthFar:F", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER))
	private void sprezfarview$farPlane(DeltaTracker deltaTracker, CallbackInfo ci) {
		if (FarView.active()) {
			depthFar = Math.max(depthFar, FarView.depthFar());
		}
	}
}
