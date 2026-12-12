package net.sprezmods.farview.mixin;

import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.framegraph.FramePass;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LevelTargetBundle;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.util.profiling.ProfilerFiller;
import net.sprezmods.farview.FarView;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The far view's pass of the frame: after the sky, before the terrain (FarView). NeoForge on 26.2
 * draws the main pass with an addMainPass of its own (the model-view matrix added), the game's
 * left for other mods to call (it calls NeoForge's): the pass is added from whichever comes first
 * in a frame, once.
 */
@Mixin(LevelRenderer.class)
abstract class LevelRendererFarViewMixin {
	/** The frame's render targets: the far view is drawn into the main one. */
	@Shadow
	@Final
	private LevelTargetBundle targets;

	/** The frame the far view's pass was last added to. */
	@Unique
	private FrameGraphBuilder sprezfarview$lastFrame;

	/** As the frame's main pass is about to be added, with the far view on: a pass before it that draws it. */
	@Inject(method = "addMainPass(Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lnet/minecraft/client/renderer/state/level/LevelRenderState;Lnet/minecraft/util/profiling/ProfilerFiller;Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;)V",
			at = @At("HEAD"))
	private void sprezfarview$farView(FrameGraphBuilder frame, FeatureRenderDispatcher.PreparedFrame featureFrame, GpuBufferSlice terrainFog,
			LevelRenderState levelState, ProfilerFiller profiler, ChunkSectionsToRender chunkSectionsToRender, CallbackInfo ci) {
		sprezfarview$pass(frame);
	}

	/** The same for NeoForge's own (absent elsewhere: not required). */
	@Inject(method = "addMainPass(Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lnet/minecraft/client/renderer/state/level/LevelRenderState;Lnet/minecraft/util/profiling/ProfilerFiller;Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;Lorg/joml/Matrix4fc;)V",
			at = @At("HEAD"), require = 0)
	private void sprezfarview$farViewNeoForge(FrameGraphBuilder frame, FeatureRenderDispatcher.PreparedFrame featureFrame, GpuBufferSlice terrainFog,
			LevelRenderState levelState, ProfilerFiller profiler, ChunkSectionsToRender chunkSectionsToRender, Matrix4fc modelView, CallbackInfo ci) {
		sprezfarview$pass(frame);
	}

	/** Adds the far view's pass to the frame, if it is on and hasn't been added to this one yet. */
	@Unique
	private void sprezfarview$pass(FrameGraphBuilder frame) {
		if (FarView.active() && frame != sprezfarview$lastFrame) {
			sprezfarview$lastFrame = frame;
			FramePass pass = frame.addPass("sprezfarview");
			targets.main = pass.readsAndWrites(targets.main);
			pass.executes(() -> FarView.draw(targets.main.get()));
		}
	}
}
