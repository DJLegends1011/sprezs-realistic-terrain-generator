package net.sprezmods.farview.mixin;

import net.sprezmods.farview.FarView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sodium, if installed, with the far view: no chunk section fades in. Sodium fades a section in from
 * the fog's colour as it is first built, over the game's Chunk Fade time; the far view sets that
 * to none (the far view already shows that ground), and Sodium then divides by it: a section drawn
 * in the millisecond it was uploaded (most, the clock being that coarse) took the fog's colour
 * whole for a frame, a pale flash as each chunk came. A section not to fade is one Sodium marks
 * as built without a time (as it does those near the player).
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.RenderSection", remap = false)
abstract class SodiumFadeMixin {
	@Inject(method = "consumeFade", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
	private void sprezfarview$noFade(CallbackInfoReturnable<Boolean> cir) {
		if (cir.getReturnValueZ() && FarView.active()) {
			cir.setReturnValue(false);
		}
	}
}
