package net.sprezmods.farview;

import java.lang.reflect.Field;
import java.nio.FloatBuffer;

import com.mojang.blaze3d.platform.GlStateManager;
import net.irisshaders.iris.api.v0.IrisApi;
import net.irisshaders.iris.compat.dh.IrisLodRenderProgram;
import net.irisshaders.iris.gl.framebuffer.GlFramebuffer;
import net.irisshaders.iris.gl.program.ProgramImages;
import net.irisshaders.iris.gl.program.ProgramSamplers;
import net.irisshaders.iris.gl.program.ProgramUniforms;
import net.irisshaders.iris.gl.texture.DepthBufferFormat;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.shaderpack.programs.ProgramSource;
import net.irisshaders.iris.targets.DepthTexture;
import net.irisshaders.iris.uniforms.CapturedRenderingState;
import net.irisshaders.iris.uniforms.custom.CustomUniforms;
import net.minecraft.client.Minecraft;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.system.MemoryStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A shader pack's far-terrain programs and their framebuffers, for the far view (IrisFar), made as
 * Iris makes them for Distant Horizons (its DHCompatInternal, which can't be used without Distant
 * Horizons' classes): the pack's dh_terrain (and dh_water) built by Iris, framebuffers onto the
 * pack's buffers that program writes, and the far terrain's own depth (Distant Horizons' depth
 * texture, and a copy without the water) that the pack's passes read. One a pack's pipeline,
 * made with it (IrisDHCompatMixin) and freed with it.
 * <p>
 * How the programs, framebuffers and depth textures are made follows Iris's DHCompatInternal, and
 * parts of it are adapted from that class: Iris is by the Iris contributors
 * (https://github.com/IrisShaders/Iris) and licensed under the GNU LGPL, version 3, as this is.
 */
final class IrisFarPipeline {
	private static final Logger LOGGER = LoggerFactory.getLogger("sprezfarview");
	/** The pipeline being drawn with, if it has far-terrain programs. */
	static IrisFarPipeline current;
	/**
	 * Iris's far-terrain program's private fields, opened once (idOf): its GL name, and what it
	 * keeps its uniforms, samplers, custom uniforms and images in.
	 */
	private static Field programId, programUniforms, programSamplers, programCustom, programImages;

	/** The pack's programs for the solid ground (dh_terrain) and the water (dh_water: null if it has none). */
	private final IrisLodRenderProgram solid, water;
	/** The framebuffers each program draws into (the water's null with no water program). */
	private final GlFramebuffer solidFramebuffer, waterFramebuffer;
	/** The programs' GL names (the water's 0 with none). */
	private final int solidId, waterId;
	/** The far terrain's depth, and a copy taken before its water is drawn (null until sizeDepth makes them). */
	private DepthTexture depth, depthNoWater;
	/** The size the depth textures were made at, and the world's depth buffer's version then (-1 at first). */
	private int width, height, version = -1;
	/**
	 * Without glCopyImageSubData (OpenGL 4.3, which macOS lacks; or -Dsprezfarview.blitDepth for
	 * a check), the depth is copied by a blit between two framebuffers of its own: their GL names
	 * (0 until made).
	 */
	private int copyFrom, copyTo;
	/** Whether to copy the depth by a blit (copyFrom), asked of the render thread's GL as the pipeline is made. */
	private final boolean blit = Boolean.getBoolean("sprezfarview.blitDepth") || org.lwjgl.opengl.GL.getCapabilities().glCopyImageSubData == 0L;

	/** A pipeline's far-terrain programs and framebuffers, made by Iris (waterSource null: no dh_water). */
	private IrisFarPipeline(IrisRenderingPipeline pipeline, ProgramSource terrain, ProgramSource waterSource) {
		CustomUniforms custom = pipeline.getCustomUniforms();
		solid = IrisLodRenderProgram.createProgram(terrain.getName(), false, false, terrain, custom, pipeline);
		solidFramebuffer = pipeline.createDHFramebuffer(terrain, false);
		if (waterSource != null) {
			water = IrisLodRenderProgram.createProgram(waterSource.getName(), false, true, waterSource, custom, pipeline);
			waterFramebuffer = pipeline.createDHFramebuffer(waterSource, true);
		} else {
			water = null;
			waterFramebuffer = null;
		}
		solidId = idOf(solid);
		waterId = water == null ? 0 : idOf(water);
	}

	/** Whether a shader pack is in use (Iris's own word). */
	static boolean packInUse() {
		return IrisApi.getInstance().isShaderPackInUse();
	}

	/** A pack's pipeline made (Iris's DHCompat, as it is): its far-terrain programs, if it has them. */
	static void created(IrisRenderingPipeline pipeline) {
		cleared();
		if (!IrisFar.standsIn()) {
			return;
		}
		try {
			if (pipeline.getDHTerrainShader().isEmpty()) {
				LOGGER.info("Far view: the shader pack has no far-terrain programs (dh_terrain): the far view isn't drawn with it");
				return;
			}
			current = new IrisFarPipeline(pipeline, pipeline.getDHTerrainShader().get(), pipeline.getDHWaterShader().orElse(null));
			LOGGER.info("Far view: drawn with the shader pack's far-terrain programs");
		} catch (Throwable e) {
			LOGGER.warn("Far view: couldn't take up the shader pack's far-terrain programs", e);
			current = null;
		}
	}

	/** The pipeline freed (or another coming). */
	static void cleared() {
		if (current != null) {
			current.free();
			current = null;
		}
	}

	/** The far terrain's depth, while the far view draws (else none: in the Nether, say, the last world's would be read). */
	static int depthTexture() {
		IrisFarPipeline p = current;
		return p == null || p.depth == null || !FarView.drawingThroughPack() ? 0 : p.depth.getTextureId();
	}

	/** The same without the far view's water: the solid ground's alone. */
	static int depthTextureNoWater() {
		IrisFarPipeline p = current;
		return p == null || p.depthNoWater == null || !FarView.drawingThroughPack() ? 0 : p.depthNoWater.getTextureId();
	}

	/** The far terrain's projection: the world's, its near and far planes the far view's. */
	static Matrix4f projection() {
		Matrix4f world = new Matrix4f(CapturedRenderingState.INSTANCE.getGbufferProjection());
		return new Matrix4f().setPerspective(world.perspectiveFov(), world.m11() / world.m00(), IrisFar.nearPlane(), IrisFar.farPlane());
	}

	/** The far terrain's depth the size of the world's buffers, each attached to the framebuffers. */
	private void sizeDepth() {
		var target = Minecraft.getInstance().getMainRenderTarget();
		// (As the world's buffers are made again, so are the framebuffers onto them.)
		int now = ((net.irisshaders.iris.targets.Blaze3dRenderTargetExt) target).iris$getDepthBufferVersion();
		if (depth != null && target.width == width && target.height == height && now == version) {
			return;
		}
		version = now;
		if (depth != null) {
			depth.destroy();
			depthNoWater.destroy();
		}
		width = target.width;
		height = target.height;
		depth = new DepthTexture("Far view depth", width, height, DepthBufferFormat.DEPTH32F);
		depthNoWater = new DepthTexture("Far view depth (no water)", width, height, DepthBufferFormat.DEPTH32F);
		solidFramebuffer.addDepthAttachment(depth.getTextureId());
		if (waterFramebuffer != null) {
			waterFramebuffer.addDepthAttachment(depth.getTextureId());
		}
		if (blit) {
			if (copyFrom == 0) {
				copyFrom = GL30C.glGenFramebuffers();
				copyTo = GL30C.glGenFramebuffers();
			}
			int was = GL11C.glGetInteger(GL30C.GL_FRAMEBUFFER_BINDING);
			for (int[] f : new int[][] { { copyFrom, depth.getTextureId() }, { copyTo, depthNoWater.getTextureId() } }) {
				GlStateManager._glBindFramebuffer(GL30C.GL_FRAMEBUFFER, f[0]);
				GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_DEPTH_ATTACHMENT, GL11C.GL_TEXTURE_2D, f[1], 0);
				// (Depth alone: no colour to draw or read.)
				GL11C.glDrawBuffer(GL11C.GL_NONE);
				GL11C.glReadBuffer(GL11C.GL_NONE);
			}
			GlStateManager._glBindFramebuffer(GL30C.GL_FRAMEBUFFER, was);
		}
	}

	/**
	 * The far view's solid ground, in the frame's far-view pass (before the world's terrain): its
	 * depth cleared, its meshes drawn, and that depth kept (without the water to come) for the
	 * pack's passes.
	 */
	void drawSolid(DhMeshes meshes, FarView.Frame frame) {
		sizeDepth();
		int read = GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING), draw = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
		solidFramebuffer.bind();
		GlStateManager._depthMask(true);
		// (Iris 1.8 on 1.21.1 draws with standard Z: near 0, far 1.)
		boolean reverse = false;
		GL30C.glClearBufferfv(GL11C.GL_DEPTH, 0, new float[] { reverse ? 0.0F : 1.0F });
		GlStateManager._enableDepthTest();
		GlStateManager._depthFunc(reverse ? GL11C.GL_GREATER : GL11C.GL_LESS);
		for (int i = 0; i < 8; i++) {
			GL30C.glDisablei(GL11C.GL_BLEND, i);
		}
		GlStateManager._enableCull();
		solid.bind();
		uniforms(solid, solidId, frame);
		meshes.draw(false, solid.modelOffsetUniform, frame);
		solid.unbind();
		if (blit) {
			GlStateManager._glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, copyFrom);
			GlStateManager._glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, copyTo);
			GL30C.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL11C.GL_DEPTH_BUFFER_BIT, GL11C.GL_NEAREST);
		} else {
			GL43C.glCopyImageSubData(depth.getTextureId(), GL11C.GL_TEXTURE_2D, 0, 0, 0, 0, depthNoWater.getTextureId(), GL11C.GL_TEXTURE_2D, 0, 0, 0, 0, width, height, 1);
		}
		// (The game binds its immediate buffer's vertex array again: the far view's meshes bound theirs.)
		com.mojang.blaze3d.vertex.BufferUploader.invalidate();
		net.sprezmods.farview.mixin.ShaderInstanceAccessor.sprezfarview$setLastProgramId(-1);
		GlStateManager._glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, read);
		GlStateManager._glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, draw);
	}

	/** The far view's water, as the world's see-through things are drawn (after the pack's deferred passes). */
	void drawWater(DhMeshes meshes, FarView.Frame frame) {
		if (water == null || depth == null) {
			return;
		}
		int read = GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING), draw = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
		waterFramebuffer.bind();
		GlStateManager._enableDepthTest();
		GlStateManager._depthFunc(GL11C.GL_LESS);
		GlStateManager._depthMask(true);
		for (int i = 0; i < 8; i++) {
			GL30C.glEnablei(GL11C.GL_BLEND, i);
		}
		GlStateManager._blendFuncSeparate(GL11C.GL_SRC_ALPHA, GL11C.GL_ONE_MINUS_SRC_ALPHA, GL11C.GL_ONE, GL11C.GL_ONE_MINUS_SRC_ALPHA);
		GlStateManager._enableCull();
		water.bind();
		uniforms(water, waterId, frame);
		meshes.draw(true, water.modelOffsetUniform, frame);
		water.unbind();
		for (int i = 0; i < 8; i++) {
			GL30C.glDisablei(GL11C.GL_BLEND, i);
		}
		// (The game binds its immediate buffer's vertex array again: the far view's meshes bound theirs.)
		com.mojang.blaze3d.vertex.BufferUploader.invalidate();
		net.sprezmods.farview.mixin.ShaderInstanceAccessor.sprezfarview$setLastProgramId(-1);
		GlStateManager._glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, read);
		GlStateManager._glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, draw);
	}

	/** What Iris's far-terrain program is given each frame (its fillUniformData, which asks Distant Horizons for its near plane). */
	private static void uniforms(IrisLodRenderProgram program, int id, FarView.Frame frame) {
		Matrix4fc modelView = CapturedRenderingState.INSTANCE.getGbufferModelView();
		Matrix4f projection = projection();
		try (MemoryStack stack = MemoryStack.stackPush()) {
			FloatBuffer m = stack.mallocFloat(16);
			matrix(program.modelViewUniform, modelView, m);
			matrix(program.modelViewInverseUniform, new Matrix4f(modelView).invert(), m);
			matrix(program.projectionUniform, projection, m);
			matrix(program.projectionInverseUniform, new Matrix4f(projection).invert(), m);
			if (program.normalMatrix3fUniform >= 0) {
				FloatBuffer n = stack.mallocFloat(9);
				new Matrix4f(modelView).invert().transpose3x3(new Matrix3f()).get(n);
				GL20C.glUniformMatrix3fv(program.normalMatrix3fUniform, false, n);
			}
		}
		if (program.mircoOffsetUniform >= 0) {
			GL20C.glUniform1f(program.mircoOffsetUniform, 0.01F);
		}
		if (program.worldYOffsetUniform >= 0) {
			GL20C.glUniform1f(program.worldYOffsetUniform, 0.0F);
		}
		if (program.clipDistanceUniform >= 0) {
			GL20C.glUniform1f(program.clipDistanceUniform, frame.own());
		}
		try {
			((ProgramSamplers) programSamplers.get(program)).update();
			((ProgramUniforms) programUniforms.get(program)).update();
			((CustomUniforms) programCustom.get(program)).push(program);
			((ProgramImages) programImages.get(program)).update();
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
		// While chunks within the render distance aren't drawn, the pack's "far" (after Iris's
		// own) as far as the game does draw: packs throw away far terrain short of it.
		float far = FarView.packFar();
		if (far >= 0) {
			int location = farLocations.computeIfAbsent(id, k -> GL20C.glGetUniformLocation(k, "far"));
			if (location >= 0) {
				GL20C.glUniform1f(location, far);
			}
		}
	}

	/** Each program's "far" uniform (-1 where it has none). */
	private static final java.util.Map<Integer, Integer> farLocations = new java.util.HashMap<>();

	/** A matrix to the uniform at location, if the program has it (b: room for its 16 floats). */
	private static void matrix(int location, Matrix4fc m, FloatBuffer b) {
		if (location >= 0) {
			m.get(b);
			GL20C.glUniformMatrix4fv(location, false, b);
		}
	}

	/** The program's GL name (and the fields its uniforms are kept in, found once). */
	private static int idOf(IrisLodRenderProgram program) {
		try {
			if (programId == null) {
				Class<?> c = IrisLodRenderProgram.class;
				programId = open(c, "id");
				programUniforms = open(c, "uniforms");
				programSamplers = open(c, "samplers");
				programCustom = open(c, "customUniforms");
				programImages = open(c, "images");
			}
			return programId.getInt(program);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Iris's far-terrain program has changed", e);
		}
	}

	/** Class c's field of this name, made readable though private. */
	private static Field open(Class<?> c, String name) throws NoSuchFieldException {
		Field f = c.getDeclaredField(name);
		f.setAccessible(true);
		return f;
	}

	/** Frees its programs and depth textures (as the pack's pipeline is freed). */
	private void free() {
		solid.free();
		if (water != null) {
			water.free();
		}
		// (The framebuffers are the pack's buffers', freed with them; the copy's are the far view's.)
		if (depth != null) {
			depth.destroy();
			depthNoWater.destroy();
		}
		if (copyFrom != 0) {
			GL30C.glDeleteFramebuffers(copyFrom);
			GL30C.glDeleteFramebuffers(copyTo);
		}
	}
}
