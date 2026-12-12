package net.sprezmods.farview;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL33C;

/**
 * The far view's own OpenGL on Minecraft 1.21.1, whose renderer has no GPU layer of the kind 26.x's
 * has (pipelines, texel buffers, render passes): programs made from the far view's shaders (the
 * same as 26.3's, their includes resolved here, the game's by the stand-ins below), texel buffers,
 * and a uniform buffer. Everything on the render thread, within the game's OpenGL 3.2 core context
 * (texel buffers and uniform buffers are 3.1's; drawing with a base vertex 3.2's).
 */
final class FarGl {
	private FarGl() {
	}

	/** Where the far view's uniform block (FarInfo) is bound. */
	static final int INFO_BINDING = 7;

	/**
	 * What the far view's shaders ask of the game's includes, which 1.21.1 hasn't: the values as plain
	 * uniforms the renderer sets, and functions of ours by the same names.
	 */
	private static final Map<String, String> GAME_INCLUDES = Map.of(
			"minecraft:fog.glsl", """
					uniform vec4 FogColor;
					uniform float FogEnvironmentalStart;
					uniform float FogEnvironmentalEnd;
					uniform float FogRenderDistanceStart;
					uniform float FogRenderDistanceEnd;

					// How far into a fog that thickens evenly: 0 before it starts, 1 from where it is whole.
					float far_fog(float at, float start, float whole) {
					    return at <= start ? 0.0 : at >= whole ? 1.0 : (at - start) / (whole - start);
					}

					// The thicker of the air's haze (by the straight distance) and the fog at the edge of the view.
					vec4 apply_fog(vec4 color, float straight, float level, float airStart, float airWhole, float edgeStart, float edgeWhole, vec4 fog) {
					    float thick = max(far_fog(straight, airStart, airWhole), far_fog(level, edgeStart, edgeWhole));
					    return vec4(mix(color.rgb, fog.rgb, thick * fog.a), color.a);
					}

					float fog_spherical_distance(vec3 at) {
					    return length(at);
					}

					float fog_cylindrical_distance(vec3 at) {
					    return max(length(at.xz), abs(at.y));
					}
					""",
			"minecraft:dynamictransforms.glsl", """
					uniform mat4 ModelViewMat;
					uniform vec4 ColorModulator;
					""",
			"minecraft:projection.glsl", """
					uniform mat4 ProjMat;
					""",
			"minecraft:sample_lightmap.glsl", """
					// (16 by 16 texels, for a uv of 0 to 240 each way.)
					vec4 sample_lightmap(sampler2D light, ivec2 uv) {
					    return texture(light, clamp(uv / 256.0 + 1.0 / 32.0, 1.0 / 32.0, 31.0 / 32.0));
					}
					""");

	/** An include's line in a shader. */
	private static final Pattern INCLUDE = Pattern.compile("^#include <([^>]+)>\\s*$", Pattern.MULTILINE);
	/** A varying's explicit place (26.3's shaders name them; 3.3 without separate shader objects can't). */
	private static final Pattern VARYING_LOCATION = Pattern.compile("^layout\\(location = \\d+\\) ((?:flat )?(?:in|out) )", Pattern.MULTILINE);

	/** A program of the far view's (shaders/core/name.vsh and .fsh), its uniforms looked up as asked. */
	static final class Program {
		/** OpenGL's name for it. */
		final int id;
		/** Where its uniforms are, by name, as they have been asked for (-1 for one it hasn't). */
		private final Map<String, Integer> uniforms = new HashMap<>();

		/** {@code id}: OpenGL's name for a program already linked. */
		Program(int id) {
			this.id = id;
		}

		/** Where a uniform is, or -1 if the program hasn't it. */
		int uniform(String name) {
			return uniforms.computeIfAbsent(name, n -> GL20C.glGetUniformLocation(id, n));
		}

		/** Deletes it. */
		void close() {
			GL20C.glDeleteProgram(id);
		}
	}

	/** The program made from core/name's two shaders, its samplers given units (name, unit, ...) and FarInfo its binding. */
	static Program program(String name, Object... samplers) {
		int vs = shader(GL20C.GL_VERTEX_SHADER, name + ".vsh"), fs = shader(GL20C.GL_FRAGMENT_SHADER, name + ".fsh");
		int p = GL20C.glCreateProgram();
		GL20C.glAttachShader(p, vs);
		GL20C.glAttachShader(p, fs);
		GL30C.glBindFragDataLocation(p, 0, "fragColor");
		GL20C.glLinkProgram(p);
		GL20C.glDeleteShader(vs);
		GL20C.glDeleteShader(fs);
		if (GL20C.glGetProgrami(p, GL20C.GL_LINK_STATUS) == 0) {
			String log = GL20C.glGetProgramInfoLog(p);
			GL20C.glDeleteProgram(p);
			throw new IllegalStateException("Far view: couldn't link " + name + ": " + log);
		}
		int block = GL31C.glGetUniformBlockIndex(p, "FarInfo");
		if (block != GL31C.GL_INVALID_INDEX) {
			GL31C.glUniformBlockBinding(p, block, INFO_BINDING);
		}
		GlStateManager._glUseProgram(p);
		for (int k = 0; k + 1 < samplers.length; k += 2) {
			int at = GL20C.glGetUniformLocation(p, (String) samplers[k]);
			if (at >= 0) {
				GL20C.glUniform1i(at, (Integer) samplers[k + 1]);
			}
		}
		GlStateManager._glUseProgram(0);
		return new Program(p);
	}

	/** A shader from shaders/core/file, made for 1.21.1's GLSL 3.30 core. */
	private static int shader(int type, String file) {
		String source = expand(read("shaders/core/" + file), new HashSet<>());
		source = source.replace("#extension GL_ARB_separate_shader_objects : require\n", "");
		source = VARYING_LOCATION.matcher(source).replaceAll("$1");
		source = source.replace("gl_VertexIndex", "gl_VertexID").replace("gl_InstanceIndex", "gl_InstanceID");
		int s = GL20C.glCreateShader(type);
		GL20C.glShaderSource(s, source);
		GL20C.glCompileShader(s);
		if (GL20C.glGetShaderi(s, GL20C.GL_COMPILE_STATUS) == 0) {
			String log = GL20C.glGetShaderInfoLog(s);
			GL20C.glDeleteShader(s);
			throw new IllegalStateException("Far view: couldn't compile " + file + ": " + log);
		}
		return s;
	}

	/** The source with its includes in place, each once (the game's by the stand-ins above). */
	private static String expand(String source, Set<String> done) {
		Matcher m = INCLUDE.matcher(source);
		StringBuilder out = new StringBuilder();
		while (m.find()) {
			String name = m.group(1);
			String text;
			if (!done.add(name)) {
				text = "";
			} else if (GAME_INCLUDES.containsKey(name)) {
				text = GAME_INCLUDES.get(name);
			} else {
				String[] at = name.split(":", 2);
				text = expand(read(at[0], "shaders/include/" + at[1]), done);
			}
			m.appendReplacement(out, Matcher.quoteReplacement(text));
		}
		m.appendTail(out);
		return out.toString();
	}

	/** One of the far view's own files, as text. */
	private static String read(String path) {
		return read("sprezfarview", path);
	}

	/** A resource as text. */
	private static String read(String namespace, String path) {
		var id = ResourceLocation.fromNamespaceAndPath(namespace, path);
		var resource = Minecraft.getInstance().getResourceManager().getResource(id).orElseThrow(() -> new IllegalStateException("Far view: no " + id));
		try (InputStream in = resource.open()) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new IllegalStateException("Far view: couldn't read " + id, e);
		}
	}

	/** A buffer the shaders read as a texel buffer of one format (a samplerBuffer or usamplerBuffer). */
	static final class TexelBuffer {
		/** OpenGL's names for the buffer and for the texture that reads it. */
		final int buffer, texture;
		/** Its bytes. */
		final long size;

		/** An empty one of {@code size} bytes (16 at least), read as {@code format} (one of OpenGL's). */
		TexelBuffer(long size, int format) {
			this.size = Math.max(16, size);
			buffer = GL15C.glGenBuffers();
			GL15C.glBindBuffer(GL31C.GL_TEXTURE_BUFFER, buffer);
			GL15C.glBufferData(GL31C.GL_TEXTURE_BUFFER, this.size, GL15C.GL_DYNAMIC_DRAW);
			GL15C.glBindBuffer(GL31C.GL_TEXTURE_BUFFER, 0);
			texture = GL11C.glGenTextures();
			int unit = GlStateManager._getActiveTexture();
			// (A unit of the far view's own while it is made: the game keeps track of its 2D textures only.)
			GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + 15);
			GL11C.glBindTexture(GL31C.GL_TEXTURE_BUFFER, texture);
			GL31C.glTexBuffer(GL31C.GL_TEXTURE_BUFFER, format, buffer);
			GL11C.glBindTexture(GL31C.GL_TEXTURE_BUFFER, 0);
			GL13C.glActiveTexture(unit);
		}

		/** data (from its position to its limit) written at offset bytes in. */
		void write(long offset, ByteBuffer data) {
			GL15C.glBindBuffer(GL31C.GL_TEXTURE_BUFFER, buffer);
			GL15C.glBufferSubData(GL31C.GL_TEXTURE_BUFFER, offset, data);
			GL15C.glBindBuffer(GL31C.GL_TEXTURE_BUFFER, 0);
		}

		/** Bound for the program on texture unit (as the shader's sampler names it). */
		void bind(int unit) {
			GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + unit);
			GL11C.glBindTexture(GL31C.GL_TEXTURE_BUFFER, texture);
		}

		/** Deletes it. */
		void close() {
			GL11C.glDeleteTextures(texture);
			GL15C.glDeleteBuffers(buffer);
		}
	}

	/**
	 * The pass that writes the far view's depth into the game's: a triangle over the screen, the far
	 * view's depth read at each pixel, and where it drew, the same distance as the game's projection
	 * has it (Planes: the far view's and the game's projections' z terms, A and B each).
	 */
	static Program depthProgram() {
		int vs = compile(GL20C.GL_VERTEX_SHADER, "far depth", """
				#version 330
				void main() {
				    vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
				    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
				}
				""");
		int fs = compile(GL20C.GL_FRAGMENT_SHADER, "far depth", """
				#version 330
				uniform sampler2D FarDepth;
				uniform vec4 Planes;
				out vec4 fragColor;
				void main() {
				    float d = texelFetch(FarDepth, ivec2(gl_FragCoord.xy), 0).r;
				    if (d >= 1.0) {
				        discard;
				    }
				    // Its distance (eye z) from the far view's depth, and that as the game's depth.
				    float z = -Planes.y / (Planes.x + (d * 2.0 - 1.0));
				    float game = -Planes.z - Planes.w / z;
				    gl_FragDepth = clamp(game * 0.5 + 0.5, 0.0, 1.0);
				    fragColor = vec4(0.0);
				}
				""");
		int p = GL20C.glCreateProgram();
		GL20C.glAttachShader(p, vs);
		GL20C.glAttachShader(p, fs);
		GL20C.glLinkProgram(p);
		GL20C.glDeleteShader(vs);
		GL20C.glDeleteShader(fs);
		if (GL20C.glGetProgrami(p, GL20C.GL_LINK_STATUS) == 0) {
			throw new IllegalStateException("Far view: couldn't link the depth pass: " + GL20C.glGetProgramInfoLog(p));
		}
		GlStateManager._glUseProgram(p);
		GL20C.glUniform1i(GL20C.glGetUniformLocation(p, "FarDepth"), 0);
		GlStateManager._glUseProgram(0);
		return new Program(p);
	}

	private static int compile(int type, String name, String source) {
		int s = GL20C.glCreateShader(type);
		GL20C.glShaderSource(s, source);
		GL20C.glCompileShader(s);
		if (GL20C.glGetShaderi(s, GL20C.GL_COMPILE_STATUS) == 0) {
			String log = GL20C.glGetShaderInfoLog(s);
			GL20C.glDeleteShader(s);
			throw new IllegalStateException("Far view: couldn't compile " + name + ": " + log);
		}
		return s;
	}

	/** A sampler of the block atlas's texels: crisp up close (nearest), mipmapped from afar, as 26.3's far view has it. */
	static int atlasSampler() {
		int s = GL33C.glGenSamplers();
		GL33C.glSamplerParameteri(s, GL11C.GL_TEXTURE_WRAP_S, GL13C.GL_CLAMP_TO_EDGE);
		GL33C.glSamplerParameteri(s, GL11C.GL_TEXTURE_WRAP_T, GL13C.GL_CLAMP_TO_EDGE);
		GL33C.glSamplerParameteri(s, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_LINEAR_MIPMAP_LINEAR);
		GL33C.glSamplerParameteri(s, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
		if (GL.getCapabilities().GL_EXT_texture_filter_anisotropic) {
			GL33C.glSamplerParameterf(s, 0x84FE /* GL_TEXTURE_MAX_ANISOTROPY_EXT */, 8.0F);
		}
		return s;
	}
}
