package net.sprezmods.farview.mixin.dev;

import net.minecraft.client.Minecraft;
import net.sprezmods.farview.FarDev;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Development (FarDev's frame times, -Dsprezfarview.devFrames): each frame as it starts. */
@Mixin(Minecraft.class)
abstract class FarDevFrameMixin {
	@Inject(method = "runTick", at = @At("HEAD"))
	private void sprezfarview$frame(boolean advanceGameTime, CallbackInfo ci) {
		if (FarDev.FRAMES > 0) {
			FarDev.frame();
		}
	}
}
