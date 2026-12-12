package net.sprezmods.farview.mixin;

import net.sprezmods.farview.FarView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Iris, if installed: the far view's water is drawn with the world's see-through things, after the pack's deferred passes. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.IrisRenderingPipeline", remap = false)
abstract class IrisTranslucentsMixin {
	@Inject(method = "beginTranslucents", at = @At("RETURN"), remap = false, require = 0)
	private void sprezfarview$farWater(CallbackInfo ci) {
		FarView.drawWater();
	}
}
