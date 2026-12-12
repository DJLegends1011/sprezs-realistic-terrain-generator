package net.sprezmods.farview.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.FogRenderer;
import net.sprezmods.farview.FarView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * With the far view, the terrain's fog is at the far view's edge rather than its own chunks'
 * (FarView), so the terrain doesn't fade out where the far view goes on. Only the air's fog, which
 * ends at the render distance; thick fog (water, lava, blindness, a foggy biome) as it is.
 */
// Before Sodium's own copy of the fog (at the same return, priority 1000), so its terrain takes ours.
@Mixin(value = FogRenderer.class, priority = 900)
abstract class FogRendererFarViewMixin {
	@Inject(method = "setupFog", at = @At("TAIL"))
	private static void sprezfarview$farFog(Camera camera, FogRenderer.FogMode mode, float farPlaneDistance, boolean thickFog, float partialTick, CallbackInfo ci) {
		if (mode == FogRenderer.FogMode.FOG_TERRAIN && FarView.active() && RenderSystem.getShaderFogEnd() >= farPlaneDistance - 1.0F) {
			RenderSystem.setShaderFogStart(Math.max(RenderSystem.getShaderFogStart(), FarView.fogStart()));
			RenderSystem.setShaderFogEnd(Math.max(RenderSystem.getShaderFogEnd(), FarView.fogEnd()));
		}
	}
}
