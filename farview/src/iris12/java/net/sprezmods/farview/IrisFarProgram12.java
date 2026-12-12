package net.sprezmods.farview;

import java.util.List;
import java.util.Set;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.backend.FramebufferDescription;
import net.irisshaders.iris.backend.GraphicsPipeline;
import net.irisshaders.iris.backend.GraphicsShader;
import net.irisshaders.iris.backend.PipelineState;
import net.irisshaders.iris.gl.blending.BlendMode;
import net.irisshaders.iris.gl.blending.BlendModeFunction;
import net.irisshaders.iris.gl.sampler.GlSampler;
import net.irisshaders.iris.gl.sampler.SamplerHolder.TextureBinding;
import net.irisshaders.iris.gl.uniform.UniformType;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.pipeline.transform.PatchShaderType;
import net.irisshaders.iris.pipeline.transform.TransformPatcher;
import net.irisshaders.iris.pipeline.transform.UniformPlan;
import net.irisshaders.iris.pipeline.transform.WorldShaderTransformer;
import net.irisshaders.iris.pipeline.transform.vulkan.VulkanShaderPatcher;
import net.irisshaders.iris.samplers.ProgramSamplers;
import net.irisshaders.iris.shaderpack.programs.ProgramSource;
import net.irisshaders.iris.shaderpack.texture.TextureStage;
import net.irisshaders.iris.targets.ColorAttachmentPlan;
import net.irisshaders.iris.targets.RenderFramebuffer;
import net.irisshaders.iris.targets.WorldRenderTargets;
import net.irisshaders.iris.uniforms.CommonUniforms;
import net.irisshaders.iris.uniforms.buffer.DrawUniforms;
import net.irisshaders.iris.vertices.ImmediateState;
import net.minecraft.client.Minecraft;
import org.joml.Vector2i;
import org.lwjgl.system.MemoryUtil;

/**
 * One of a shader pack's far-terrain programs (dh_terrain or dh_water) with Iris 1.12 on, as the far
 * view draws its land through it (IrisFarPipeline12): the pack's sources patched by Iris as for
 * Distant Horizons, Iris's uniforms and samplers for them, and a framebuffer onto the pack's buffers
 * with the far terrain's own depth. Iris's own (IrisDhProgram) can't be used without Distant
 * Horizons' classes, so this is made as it is, and is adapted from it: Iris is by the Iris
 * contributors (https://github.com/IrisShaders/Iris, version 1.12.3) and licensed under the GNU LGPL,
 * version 3, as this is.
 * <p>
 * Its vertices are the far view's 16 bytes (DhPages), without the 8 more Iris 1.12 takes for
 * Distant Horizons' block models (an offset within the block, a texture place and a normal), which
 * the far view has none of: Iris gives the program zeros for those, as for any input its vertices
 * lack. Made on the render thread with the pack's pipeline, compiled as Iris compiles the pack
 * (prepare), and drawn in Iris's render pass (draw).
 */
final class IrisFarProgram12 implements AutoCloseable {
	/** The far view's vertex (DhMesh): position and light, colour, and what it is (material, facing). */
	private static final VertexFormat FORMAT = VertexFormat.builder(0).addAttribute("vPosition", GpuFormat.RGBA16_UINT)
			.addAttribute("iris_color", GpuFormat.RGBA8_UNORM).addAttribute("irisExtra", GpuFormat.RGBA8_UINT).build();

	private final RenderFramebuffer framebuffer;
	private final DrawUniforms uniforms;
	private final ProgramSamplers resources;
	private final java.util.Map<PatchShaderType, String> sources;
	private final ColorAttachmentPlan.Program outputs;
	private final ProgramSource source;
	private final String name;
	/** Whether it is the water's: blended, and drawn with the see-through things. */
	private final boolean translucent;
	/** Made by prepare (null until then). */
	private GraphicsShader shader;
	private GraphicsPipeline pipeline;
	/** Zeros for the inputs the far view's vertices lack (null if the program reads none). */
	private GpuBuffer zeroVertices;

	/**
	 * The pack's program from source, with the pipeline parent's uniforms, samplers and buffers,
	 * writing depth into depth (the far terrain's, IrisFarPipeline12).
	 */
	IrisFarProgram12(IrisRenderingPipeline parent, ProgramSource source, boolean translucent, GpuTexture depth) {
		this.source = source;
		this.translucent = translucent;
		String name = source.getName();
		var sources = TransformPatcher.patchDHTerrain(name, source.getVertexSource().orElseThrow(), source.getTessControlSource().orElse(null),
				source.getTessEvalSource().orElse(null), source.getGeometrySource().orElse(null), source.getFragmentSource().orElseThrow(),
				parent.getTextureMap(), parent.getTextureOverrides(TextureStage.GBUFFERS_AND_SHADOW));
		this.name = name;
		sources = WorldShaderTransformer.patchDhUniforms(sources, false);
		sources = WorldShaderTransformer.vertexInputs(sources, WorldShaderTransformer.availableFormats(List.of(FORMAT)));
		this.sources = sources;
		var layout = VulkanShaderPatcher.discover(sources).layout();
		this.uniforms = new DrawUniforms(layout, UniformPlan.Profile.DH);
		try {
			this.uniforms.useFrameUniforms(parent.getFrameUniforms());
			CommonUniforms.addDrawUniforms(this.uniforms);
			this.uniforms.drawUniform("modelOffset", UniformType.VEC3);
			// (For Distant Horizons' boxes, which the far view has none of: declared as Iris does.)
			this.uniforms.drawUniform("uSkyLight", UniformType.INT);
			this.uniforms.drawUniform("uBlockLight", UniformType.INT);
			// The pack's render distance (its "far", which packs keep far terrain out of): the far
			// view's own for these programs alone (draw).
			this.uniforms.drawUniform("far", UniformType.FLOAT);

			this.resources = new ProgramSamplers(parent.getPackSamplers(), layout);
			this.resources.setExternalBindings(
					unit -> new TextureBinding("dh/lightmap", () -> Minecraft.getInstance().gameRenderer.levelLightmap(), () -> GlSampler.NEAREST));
			parent.addGbufferOrShadowSamplers(this.resources, this.resources, translucent ? parent::getFlippedAfterTranslucent : parent::getFlippedAfterPrepare,
					false, false, true, false, translucent ? WorldRenderTargets.Phase.TRANSLUCENT : WorldRenderTargets.Phase.OPAQUE);
			// The far view has no block textures (its vertices name none): the atlas a white pixel.
			this.resources.addTextureSampler(new TextureBinding("dh/blockAtlas", () -> parent.getWhitePixel().getTextureView(), () -> GlSampler.MIPPED_NEAREST),
					false, "dhBlockAtlas");
			this.resources.finish();

			int limit = RenderSystem.getDevice().getDeviceInfo().limits().maxColorAttachments();
			this.outputs = new ColorAttachmentPlan.Builder().program(name, source.getDirectives(), Set.of()).build(limit).program(name);
			this.framebuffer = parent.createDHFramebuffer(source, translucent);
			this.framebuffer.addDepthAttachment(depth);
		} catch (RuntimeException | Error failure) {
			this.uniforms.close();
			throw failure;
		}
	}

	/** Its depth attachment made again (the far terrain's depth was made again, at another size). */
	void depth(GpuTexture depth) {
		framebuffer.addDepthAttachment(depth);
	}

	/** Compiled, as Iris compiles the pack's programs (once). */
	void prepare() {
		if (shader != null) {
			return;
		}
		GraphicsShader made = null;
		try {
			var patched = TransformPatcher.patchProgram(name, sources, resources, uniforms, outputs);
			made = Iris.getRenderBackend().createGraphicsShader(name, patched, resources, uniforms);
			uniforms.resolveLayout(made.getSource().layout());
			var fixedState = RenderPipeline.builder().withLocation("sprezfarview/" + name).withVertexShader("core/screenquad")
					.withFragmentShader("core/blit_screen").withVertexBinding(0, FORMAT).withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
					.withCull(!translucent).withColorTargetState(ColorTargetState.DEFAULT)
					.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN, true)).build();
			var description = new FramebufferDescription(framebuffer.getColorViews(), framebuffer.getDepthView().texture().getFormat());
			BlendMode blend = translucent ? new BlendMode(BlendModeFunction.SRC_ALPHA.getGlId(), BlendModeFunction.ONE_MINUS_SRC_ALPHA.getGlId(),
					BlendModeFunction.ONE.getGlId(), BlendModeFunction.ONE_MINUS_SRC_ALPHA.getGlId()) : null;
			var attributes = WorldShaderTransformer.attributes(made.getSource().sources().get(PatchShaderType.VERTEX), List.of(FORMAT));
			if (attributes.stream().anyMatch(attribute -> attribute.binding() == 1)) {
				var data = MemoryUtil.memAlloc(32);
				try {
					MemoryUtil.memSet(data, 0);
					zeroVertices = RenderSystem.getDevice().createBuffer(() -> "Far view zero vertex attributes", GpuBuffer.USAGE_VERTEX, data);
				} finally {
					MemoryUtil.memFree(data);
				}
			}
			pipeline = made.createPipeline(new PipelineState(description, outputs.blends(source.getDirectives(), blend), attributes, FORMAT.getVertexSize(),
					fixedState, false, zeroVertices));
			shader = made;
		} catch (RuntimeException | Error failure) {
			framebuffer.destroy();
			if (made != null) {
				made.close();
			}
			throw failure;
		}
	}

	/** Whether it is compiled (prepare), and may draw. */
	boolean ready() {
		return pipeline != null;
	}

	/**
	 * Draws the pass's draws (DhPages), each from its mesh's offset, in a render pass of Iris's: each
	 * from its page's start (a whole page bound, the draw's first vertex its base), and the
	 * pipeline bound again only as the offset changes (binding it sends Iris's uniforms), so a
	 * mesh's runs cost a draw each, as with Iris before 1.12.
	 */
	void draw(List<DhPages.Draw> draws) {
		if (draws.isEmpty() || pipeline == null) {
			return;
		}
		int most = 0;
		for (DhPages.Draw d : draws) {
			most = Math.max(most, d.quads());
		}
		// The game's shared indices for quads (two triangles each), enough for the longest draw.
		var quads = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
		GpuBuffer indices = quads.getBuffer(6 * most);
		CommonUniforms.writeDrawUniforms(uniforms);
		var backend = Iris.getRenderBackend();
		var colors = framebuffer.getColorViews();
		var depth = framebuffer.getDepthView();
		boolean ignore = ImmediateState.temporarilyIgnorePass;
		ImmediateState.temporarilyIgnorePass = true;
		// While chunks within the render distance aren't drawn, the pack's "far" as far as the game
		// does draw (packs throw away far terrain short of it): else the game's, as Iris has it.
		float far = FarView.packFar();
		uniforms.set1f("far", far >= 0 ? far : Minecraft.getInstance().options.getEffectiveRenderDistance() * 16.0F);
		try (var pass = backend.createRenderPass(name, pipeline.framebuffer(), colors, depth, new Vector2i(depth.getWidth(0), depth.getHeight(0)))) {
			DhPages.Draw at = null;
			for (DhPages.Draw d : draws) {
				pass.setVertexBuffer(0, d.page().slice());
				pass.setIndexBuffer(indices, quads.type());
				if (at == null || d.x() != at.x() || d.y() != at.y() || d.z() != at.z()) {
					uniforms.set3f("modelOffset", d.x(), d.y(), d.z());
					uniforms.set1i("uSkyLight", 0);
					uniforms.set1i("uBlockLight", 0);
					pass.bindPipeline(pipeline);
					at = d;
				}
				pass.drawIndexed(6 * d.quads(), 1, 0, 4 * d.first(), 0);
			}
		} finally {
			ImmediateState.temporarilyIgnorePass = ignore;
		}
	}

	@Override
	public void close() {
		uniforms.close();
		framebuffer.destroy();
		if (pipeline != null) {
			Iris.getRenderBackend().retire(pipeline::close);
		}
		if (shader != null) {
			Iris.getRenderBackend().retire(shader::close);
		}
		if (zeroVertices != null) {
			zeroVertices.close();
		}
	}
}
