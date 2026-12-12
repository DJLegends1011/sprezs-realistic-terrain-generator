package net.sprezmods.farview;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.irisshaders.iris.gl.sampler.GlSampler;
import net.irisshaders.iris.gl.sampler.SamplerHolder;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.shaderpack.programs.ProgramSource;
import net.irisshaders.iris.shadows.ShadowRenderingState;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The far view through a shader pack with Iris 1.12 on (IrisFar; IrisFarPipeline is for Iris before
 * it): a pack's far-terrain programs (IrisFarProgram12, its dh_terrain and dh_water) and the far
 * terrain's own depth, which the pack's passes read (dhDepthTex, and dhDepthTex1 without the water).
 * One a pack's pipeline, made with it and freed with it (IrisDHCompat12Mixin). Iris 1.12 asks for
 * the far terrain twice a frame (its renderLodPass): the solid ground once the world's solid things
 * are drawn, the water once the pack's deferred passes are done (lodPass). The meshes are the far
 * view's own (DhMeshes over DhPages), made in its pass earlier in the frame.
 * <p>
 * Made as Iris 1.12 makes its own for Distant Horizons (its DHCompatInternal, which can't be used
 * without Distant Horizons' classes), and partly adapted from it: Iris is by the Iris contributors
 * (https://github.com/IrisShaders/Iris, version 1.12.3) and licensed under the GNU LGPL, version 3,
 * as this is. On the render thread.
 */
final class IrisFarPipeline12 {
	private static final Logger LOGGER = LoggerFactory.getLogger("sprezfarview");
	/** The pipeline being drawn with, if it has far-terrain programs. */
	private static IrisFarPipeline12 current;

	/** What made it: the pack's pipeline's DHCompat, which alone frees it (cleared). */
	private final Object owner;
	/** The pack's programs for the solid ground (dh_terrain) and the water (dh_water: null if it has none). */
	private final IrisFarProgram12 solid, water;
	/** The far terrain's depth, and a copy taken before its water is drawn, with their views. */
	private GpuTexture depth, depthNoWater;
	private GpuTextureView depthView, depthNoWaterView;

	/** A pipeline's far-terrain programs (waterSource null: no dh_water), made with it by owner. */
	private IrisFarPipeline12(Object owner, IrisRenderingPipeline pipeline, ProgramSource terrain, ProgramSource waterSource) {
		this.owner = owner;
		sizeDepth();
		IrisFarProgram12 s = null;
		try {
			s = new IrisFarProgram12(pipeline, terrain, false, depth);
			water = waterSource == null ? null : new IrisFarProgram12(pipeline, waterSource, true, depth);
		} catch (RuntimeException | Error e) {
			if (s != null) {
				s.close();
			}
			closeDepth();
			throw e;
		}
		solid = s;
	}

	/** A pack's pipeline made, by owner (its DHCompat): its far-terrain programs, if it has them and the far view stands in. */
	static void created(Object owner, IrisRenderingPipeline pipeline) {
		try {
			free();
			if (!IrisFar.standsIn()) {
				return;
			}
			if (pipeline.getDHTerrainShader().isEmpty()) {
				LOGGER.info("Far view: the shader pack has no far-terrain programs (dh_terrain): the far view isn't drawn with it");
				return;
			}
			current = new IrisFarPipeline12(owner, pipeline, pipeline.getDHTerrainShader().get(), pipeline.getDHWaterShader().orElse(null));
			LOGGER.info("Far view: drawn with the shader pack's far-terrain programs");
		} catch (LinkageError e) {
			IrisFar.failed(e);
		} catch (Throwable e) {
			LOGGER.warn("Far view: couldn't take up the shader pack's far-terrain programs", e);
			current = null;
		}
	}

	/** The pack's programs compiled, as Iris compiles the rest of its pipeline's. */
	static void prepare() {
		IrisFarPipeline12 p = current;
		if (p == null) {
			return;
		}
		try {
			p.solid.prepare();
			if (p.water != null) {
				p.water.prepare();
			}
		} catch (LinkageError e) {
			IrisFar.failed(e);
			free();
		} catch (Throwable e) {
			LOGGER.warn("Far view: couldn't compile the shader pack's far-terrain programs", e);
			free();
		}
	}

	/** Owner's pipeline is being freed: what the far view made with it is freed too (not another's). */
	static void cleared(Object owner) {
		if (current != null && current.owner == owner) {
			free();
		}
	}

	/** What the far view made with the pipeline freed. */
	private static void free() {
		if (current != null) {
			current.close();
			current = null;
		}
	}

	/**
	 * Iris asking for the far terrain (its renderLodPass): the solid ground (deferred false), or the
	 * water (true), with what the far view's pass made this frame. Never into the pack's shadows (the
	 * far view has none).
	 */
	static void lodPass(boolean deferred) {
		IrisFarPipeline12 p = current;
		if (p == null || ShadowRenderingState.areShadowsCurrentlyBeingRendered() || !FarView.drawingThroughPack()) {
			return;
		}
		DhMeshes meshes = FarView.packMeshes();
		FarView.Frame frame = FarView.packFrame();
		if (meshes == null || frame == null || !(meshes.store() instanceof DhPages pages)) {
			return;
		}
		try {
			if (deferred) {
				p.drawWater(meshes, pages, frame);
			} else {
				p.drawSolid(meshes, pages, frame);
			}
		} catch (LinkageError e) {
			IrisFar.failed(e);
		}
	}

	/**
	 * The pack's far-terrain depth samplers, as Iris adds them for Distant Horizons (its
	 * addDepthSamplers): dhDepthTex (and dhDepthTex0) with the water, dhDepthTex1 without. While the
	 * far view isn't drawn through the pack, the world's depth (as Iris has it then).
	 */
	static void addDepthSamplers(SamplerHolder samplers) {
		samplers.addTextureSampler(new SamplerHolder.TextureBinding("dhDepthTex", () -> depthView(false), () -> GlSampler.NEAREST), false, "dhDepthTex",
				"dhDepthTex0");
		samplers.addTextureSampler(new SamplerHolder.TextureBinding("dhDepthTex1", () -> depthView(true), () -> GlSampler.NEAREST), false, "dhDepthTex1");
	}

	/** The far terrain's depth (noWater: before its water), or the world's while the far view isn't drawn through the pack. */
	private static GpuTextureView depthView(boolean noWater) {
		IrisFarPipeline12 p = current;
		if (p != null && p.depthView != null && FarView.drawingThroughPack()) {
			return noWater ? p.depthNoWaterView : p.depthView;
		}
		return Minecraft.getInstance().gameRenderer.mainRenderTarget().getDepthTextureView();
	}

	/** The far terrain's depth the size of the world's buffers (made again, and given to the programs, as that changes). */
	private void sizeDepth() {
		var main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
		if (depth != null && depthView.getWidth(0) == main.width && depthView.getHeight(0) == main.height) {
			return;
		}
		closeDepth();
		GpuDevice device = RenderSystem.getDevice();
		int usage = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT;
		depth = device.createTexture("Far view depth", usage, GpuFormat.D32_FLOAT, main.width, main.height, 1, 1);
		depthNoWater = device.createTexture("Far view depth (no water)", usage, GpuFormat.D32_FLOAT, main.width, main.height, 1, 1);
		depthView = device.createTextureView(depth);
		depthNoWaterView = device.createTextureView(depthNoWater);
		if (solid != null) {
			solid.depth(depth);
		}
		if (water != null) {
			water.depth(depth);
		}
	}

	/**
	 * The far view's solid ground: its depth cleared (Iris 1.12 draws with reverse Z: far is 0), its
	 * meshes drawn, and that depth kept (without the water to come) for the pack's passes.
	 */
	private void drawSolid(DhMeshes meshes, DhPages pages, FarView.Frame frame) {
		if (!solid.ready()) {
			return;
		}
		sizeDepth();
		var encoder = RenderSystem.getDevice().createCommandEncoder();
		encoder.clearDepthTexture(depth, 0.0);
		meshes.draw(false, -1, frame);
		solid.draw(pages.draws());
		encoder.copyTextureToTexture(depth, depthNoWater, 0, 0, 0, 0, 0, depthView.getWidth(0), depthView.getHeight(0));
	}

	/** The far view's water, as the world's see-through things are drawn (after the pack's deferred passes). */
	private void drawWater(DhMeshes meshes, DhPages pages, FarView.Frame frame) {
		if (water == null || !water.ready() || depth == null) {
			return;
		}
		meshes.draw(true, -1, frame);
		water.draw(pages.draws());
	}

	private void closeDepth() {
		if (depth != null) {
			depthView.close();
			depthNoWaterView.close();
			depth.close();
			depthNoWater.close();
			depth = null;
			depthView = null;
		}
	}

	/** Frees its programs and depth (as the pack's pipeline is freed). */
	private void close() {
		solid.close();
		if (water != null) {
			water.close();
		}
		closeDepth();
	}
}
