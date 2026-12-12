package dev.terraintool.client.mixin;

import dev.terraintool.client.FreeRotations;
import net.minecraft.client.renderer.block.model.BlockElementRotation;
import net.minecraft.client.renderer.block.model.FaceBakery;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Turns a model element's points by its 26.x rotation, when it has one ({@link FreeRotations}). */
@Mixin(FaceBakery.class)
abstract class FaceBakeryMixin {
	@Inject(method = "applyElementRotation", at = @At("HEAD"), cancellable = true, require = 1)
	private void terraintool$freeRotation(Vector3f point, BlockElementRotation rotation, CallbackInfo ci) {
		if (FreeRotations.apply(point, rotation)) {
			ci.cancel();
		}
	}
}
