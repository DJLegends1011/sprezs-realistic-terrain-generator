package net.sprezmods.farview.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.sprezmods.farview.FarView;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The far view's part of the frame: after the sky, just before the terrain's first layer (FarView),
 * with the frame's camera rotation (the pose the terrain is drawn with) and projection. (1.20.1 has
 * no frame graph; Sodium and Embeddium replace the layer's drawing, not this call to it.)
 */
@Mixin(LevelRenderer.class)
abstract class LevelRendererFarViewMixin {
	@Inject(method = "renderLevel", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;renderChunkLayer(Lnet/minecraft/client/renderer/RenderType;Lcom/mojang/blaze3d/vertex/PoseStack;DDDLorg/joml/Matrix4f;)V", ordinal = 0))
	private void sprezfarview$farView(PoseStack poseStack, float partialTick, long finishNanoTime, boolean renderBlockOutline, Camera camera, GameRenderer gameRenderer,
			LightTexture lightTexture, Matrix4f projection, CallbackInfo ci) {
		if (FarView.active()) {
			FarView.draw(new Matrix4f(poseStack.last().pose()), projection);
		}
	}
}
