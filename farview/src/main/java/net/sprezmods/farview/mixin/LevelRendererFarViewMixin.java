package net.sprezmods.farview.mixin;

import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.framegraph.FramePass;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LevelTargetBundle;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.sprezmods.farview.FarView;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The far view's pass of the frame: after the sky, before the terrain (FarView). */
@Mixin(LevelRenderer.class)
abstract class LevelRendererFarViewMixin {
	/** The frame's render targets: the far view is drawn into the main one. */
	@Shadow
	@Final
	private LevelTargetBundle targets;

	/** As the frame's main pass is about to be added, with the far view on: a pass before it that draws it. */
	@Inject(method = "addMainPass", at = @At("HEAD"))
	private void sprezfarview$farView(FrameGraphBuilder frame, FeatureRenderDispatcher.PreparedFrame featureFrame, GpuBufferSlice terrainFog,
			ChunkSectionsToRender chunkSectionsToRender, boolean consistentDepthRequired, CallbackInfo ci) {
		if (FarView.active()) {
			FramePass pass = frame.addPass("sprezfarview");
			targets.main = pass.readsAndWrites(targets.main);
			pass.executes(() -> FarView.draw(targets.main.get()));
		}
	}
}
