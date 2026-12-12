package net.sprezmods.farview.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.sprezmods.farview.FarView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * With the far view, the game's render-distance fog is at the far view's edge rather than its own
 * chunks' (FarView), so the terrain doesn't fade out where the far view goes on, and the air's haze
 * reaches as far.
 */
// Before Sodium's own copy of the fog (at the same return, priority 1000), so its terrain takes ours.
@Mixin(value = FogRenderer.class, priority = 900)
abstract class FogRendererFarViewMixin {
	@Inject(method = "setupFog", at = @At("RETURN"))
	private void sprezfarview$farFog(Camera camera, int renderDistanceInChunks, DeltaTracker deltaTracker, float darkenWorldAmount, ClientLevel level,
			CallbackInfoReturnable<FogData> cir) {
		if (FarView.active()) {
			FogData fog = cir.getReturnValue();
			fog.renderDistanceStart = Math.max(fog.renderDistanceStart, FarView.fogStart());
			fog.renderDistanceEnd = Math.max(fog.renderDistanceEnd, FarView.fogEnd());
			// The air's haze (0 to 1024 blocks by default) stretched to the far view's edge, but not
			// thick fog (water, lava, blindness, heavy rain: ends under 256 blocks).
			if (fog.environmentalEnd >= 256.0F) {
				float scale = Math.max(1.0F, FarView.fogEnd() / 1024.0F);
				fog.environmentalStart *= scale;
				fog.environmentalEnd *= scale;
			}
		}
	}
}
