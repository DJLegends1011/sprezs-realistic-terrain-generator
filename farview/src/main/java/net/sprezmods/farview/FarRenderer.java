package net.sprezmods.farview;

import java.nio.ByteBuffer;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.world.phys.Vec3;
import net.sprezmods.farview.mixin.ShaderInstanceAccessor;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryUtil;

/**
 * Draws the far view's levels (FarSampler), its trees and its band on Minecraft 1.21.1, whose
 * renderer has no GPU layer like 26.x's: the same shaders as 26.3's (FarGl makes them for 1.21.1's
 * OpenGL), each vertex a sample or a face its vertex shader reads from texel buffers by slot, drawn
 * as 26.3 draws them. The far view has a depth buffer of its own and a projection whose near plane
 * is a little way out (the game's 24-bit depth from 5 cm can't tell kilometres apart): it draws
 * into the game's colour and its own depth, then its depth goes into the game's as the game's
 * projection has it (its far plane moved out, CameraFarViewMixin), so the terrain, clouds and all
 * the game draws after sort against the far land. Before the game's terrain, wherever the game has
 * no chunk of its own to draw.
 */
final class FarRenderer implements AutoCloseable {
	/** Most levels the shaders take. */
	static final int MAX_LEVELS = 8;
	/** The most chunks a side the chunk mask takes: render distance 64 and a chunk either side. */
	static final int MAX_MASK = 2 * 65 + 1;
	/** FarSampler's: samples a window a side, samples a tile a side, and slots a level. */
	private static final int N = FarSampler.N, T = FarSampler.T, SLOTS = FarSampler.SLOTS;
	/** Samples a slot's tile holds: a texel each in the levels' buffers. */
	private static final int TEXELS_PER_SLOT = T * T;
	/** The most sprites the sprite table takes (four floats each); any numbered past them aren't put in it. */
	private static final int MAX_SPRITES = 8192;
	/**
	 * Bytes of the FarInfo uniform block (farinfo.glsl; 16 a vector): two vectors a level, five for
	 * the grid, the chunk mask, the camera and the sun, two a ring, and one more.
	 */
	private static final int INFO_SIZE = 16 * MAX_LEVELS * 2 + 16 * 5 + 16 * FarRings.MAX_RINGS * 2 + 16;
	/** For the far view's development: which parts are drawn (1 the band, 2 the ground, 4 the trees), and which of the band's rings (a bit each). */
	private static final int PARTS = Integer.getInteger("sprezfarview.debugParts", 15), RINGS = Integer.getInteger("sprezfarview.debugRings", 127);
	/** How long a band tile takes to fade in over what stood there before it. */
	private static final long FADE_NANOS = 400_000_000L;
	/** Quads a tree takes near (a trunk and up to three crown boxes, five faces each) and from afar (one box). */
	private static final int TREE_QUADS = 20, TREE_QUADS_AFAR = 5;
	/** The far view's near plane (blocks), as far out as anything it draws comes (less with a render distance under it). */
	private static final float NEAR = Float.parseFloat(System.getProperty("sprezfarview.near", "16"));
	/** The game's own near plane (GameRenderer's). */
	private static final float GAME_NEAR = 0.05F;
	/** Texture units: the block atlas and the lightmap where the game has them, the texel buffers on the others it keeps track of. */
	private static final int ATLAS = 0, LIGHT = 2;
	private static final int[] BUFFER_UNITS = { 1, 3, 4, 5, 6, 7, 8, 9, 10, 11 };

	/** The programs (made on first use, on the render thread): the levels' ground, the trees, the band, the floor under the water; the depth pass. */
	private FarGl.Program ground, treeProgram, bandProgram, floor, depthProgram;
	private static final String[] GROUND_BUFFERS = { "FarHeight", "FarCrown", "FarGround", "FarCanopy", "FarSample", "FarRock", "FarSprites", "FarChunks", "FarBandMask" };
	private static final String[] TREE_BUFFERS = { "FarTreeGeometry", "FarTreeColors", "FarTreeTiles", "FarChunks", "FarBandMask" };
	private static final String[] BAND_BUFFERS = { "BandFaces", "BandTiles", "BandWater", "FarSprites", "FarChunks", "FarBandMask" };
	private static final String[] FLOOR_BUFFERS = { "FarHeight", "FarCrown", "FarGround", "FarCanopy", "FarSample", "FarSprites", "FarChunks" };

	/** How many levels it draws (at most {@link #MAX_LEVELS}). */
	private final int levels;
	/**
	 * The levels' tiles as the shaders read them, a texel a sample (by level, then slot, then the
	 * tile's samples row by row; FarSampler.Tile's arrays): the ground's height, the crowns' height
	 * over it, the ground's tint, the canopy (the crowns' colour and cover, or the water's colour),
	 * each sample's info, and its rock's sprite. Then the sprite table (where each numbered sprite
	 * lies in the block atlas) and the chunk mask (a byte a chunk, written each frame).
	 */
	private final FarGl.TexelBuffer heights, crowns, groundColors, canopy, samples, rock, sprites, chunks;
	/**
	 * The trees' squares: their trees (geometry, colours), and each square's place and how it is
	 * drawn. Made again, alone, when the trees' reach changes (resetTrees).
	 */
	private FarGl.TexelBuffer treeGeometry, treeColors, treeTiles;
	/** How many squares the trees' buffers have room for (FarTrees.slots; 0 with no trees). */
	private int treeSlots;
	/**
	 * The band's rings (FarRings), each with buffers of its own (Ring), and for every ring's slots
	 * one after another, how far its tile has faded in (0 none held, 255 wholly): coarser rings,
	 * the levels and the trees keep out where it is drawn. Made again, alone, when the band changes
	 * (resetBand): the levels keep what they hold.
	 */
	private Ring[] rings = new Ring[0];
	private FarGl.TexelBuffer bandMask;
	/** The uniform block all the far view's shaders share (FarInfo), written each frame. */
	private final int info;
	/** An empty vertex array (every vertex is pulled from texel buffers), the quads' index buffer (int indices, 0 1 2 2 3 0 a quad) and how many quads it holds. */
	private final int vertexArray, quadIndices;
	private int quadsHeld;
	/** The block atlas's texels: crisp up close (nearest), mipmapped from afar (0: the atlas's own, where samplers aren't to be had). */
	private final int atlasSampler;
	/** The far view's own framebuffer (the game's colour, its own depth) and that depth, at the game's size. */
	private int framebuffer, depth, depthWidth = -1, depthHeight = -1;
	/** How many sprites the sprite table holds so far. */
	private int spritesUploaded;

	/**
	 * On the render thread: buffers for levels levels (at most {@link #MAX_LEVELS}), treeSlots
	 * squares of trees (0 for none) and band's rings (null for none), nothing in them yet.
	 */
	FarRenderer(int levels, int treeSlots, FarRings band) {
		this.levels = Math.min(levels, MAX_LEVELS);
		long texels = (long) this.levels * SLOTS * TEXELS_PER_SLOT;
		heights = new FarGl.TexelBuffer(texels * 4, GL30C.GL_R32F);
		crowns = new FarGl.TexelBuffer(texels * 4, GL30C.GL_R32F);
		groundColors = new FarGl.TexelBuffer(texels * 4, GL11C.GL_RGBA8);
		canopy = new FarGl.TexelBuffer(texels * 4, GL11C.GL_RGBA8);
		samples = new FarGl.TexelBuffer(texels * 4, GL30C.GL_R32UI);
		rock = new FarGl.TexelBuffer(texels * 4, GL30C.GL_R32UI);
		sprites = new FarGl.TexelBuffer((long) MAX_SPRITES * 16, GL30C.GL_RGBA32F);
		chunks = new FarGl.TexelBuffer((long) MAX_MASK * MAX_MASK, GL30C.GL_R8UI);
		makeTrees(treeSlots);
		makeBand(band);
		info = GL15C.glGenBuffers();
		GL15C.glBindBuffer(GL31C.GL_UNIFORM_BUFFER, info);
		GL15C.glBufferData(GL31C.GL_UNIFORM_BUFFER, INFO_SIZE, GL15C.GL_DYNAMIC_DRAW);
		GL15C.glBindBuffer(GL31C.GL_UNIFORM_BUFFER, 0);
		vertexArray = GL30C.glGenVertexArrays();
		quadIndices = GL15C.glGenBuffers();
		var caps = GL.getCapabilities();
		atlasSampler = caps.OpenGL33 || caps.GL_ARB_sampler_objects ? FarGl.atlasSampler() : 0;
	}

	/** The trees' buffers, with room for slots squares (for one square at 0). */
	private void makeTrees(int slots) {
		treeSlots = slots;
		long trees = (long) Math.max(1, slots) * FarTrees.CAPACITY;
		treeGeometry = new FarGl.TexelBuffer(trees * FarTrees.GEOMETRY_FLOATS * 4, GL30C.GL_RGBA32F);
		treeColors = new FarGl.TexelBuffer(trees * 2 * 4, GL11C.GL_RGBA8);
		treeTiles = new FarGl.TexelBuffer((long) Math.max(1, slots) * 16, GL30C.GL_RGBA32F);
	}

	/** Faces a page of a ring's buffer holds (64 MB): pages are added as a ring needs them. */
	private static final int PAGE = 1 << Integer.getInteger("sprezfarview.bandPageBits", 22);
	/** The most pages all rings take (-Dsprezfarview.bandFaces, the most faces; 64 million, 1 GB), and how many they have. */
	private final int mostPages = (int) Math.max(1, Long.getLong("sprezfarview.bandFaces", 64L << 20) / PAGE);
	private int pages;
	/** Whether a tile has been left out for want of room (warned of in the log once). */
	private boolean full;

	/** A Ring for each of band's rings (none for null) and the band mask over all their slots, no tile held. */
	private void makeBand(FarRings band) {
		int n = band == null ? 0 : band.rings.length, offset = 0;
		rings = new Ring[n];
		pages = 0;
		full = false;
		for (int r = 0; r < n; r++) {
			rings[r] = new Ring(band.rings[r], offset);
			offset += band.rings[r].slots;
		}
		bandMask = new FarGl.TexelBuffer(Math.max(4, offset), GL30C.GL_R8UI);
	}

	/**
	 * A ring of the band on the GPU: its faces (in pages, each tile's in a run of one, its start the
	 * page times PAGE and where in it), each slot's place and its columns under water, and what the
	 * render thread knows of each slot's tile.
	 */
	private final class Ring {
		/** The ring whose tiles these are. */
		final FarBand band;
		/** Its slots (the ring's), and where they start in the band mask. */
		final int slots, maskOffset;
		/**
		 * Per slot: its tile's corner less the camera (x, z), its blocks a column and its ring (four
		 * floats, written each frame); and for each of its tile's columns, what lies under its water
		 * (an int each: FarBand.Tile's water).
		 */
		final FarGl.TexelBuffer tiles, water;
		/** The pages of faces ({@link #PAGE} faces each, 16 bytes a face), and what is free in each. */
		final java.util.List<FarGl.TexelBuffer> faces = new java.util.ArrayList<>();
		final java.util.List<Spans> rooms = new java.util.ArrayList<>();
		/**
		 * Per slot: where its tile's faces start (the page times PAGE, and the place in it) and how
		 * many they are (0 for none), the lowest and highest y they reach, and the tile (x, z) last
		 * put there (none at first).
		 */
		final int[] start, count, low, high, heldX, heldZ;
		/** When each slot's tile came (System.nanoTime), to fade it in. */
		final long[] arrived;
		/**
		 * Per slot, as placeBand last worked out: whether its tile is to be drawn (held, in view, and
		 * not wholly under the next finer ring's), and how far its middle lies from the camera (blocks).
		 */
		final boolean[] seen;
		final double[] distance;
		/** The slots to draw, nearest first (the count first). */
		int[] order = new int[1];
		/** How many faces the ring holds. */
		long held;

		/** For band's slots, none holding a tile and no page yet; maskOffset as the field. */
		Ring(FarBand band, int maskOffset) {
			this.band = band;
			this.slots = band.slots;
			this.maskOffset = maskOffset;
			start = new int[slots];
			count = new int[slots];
			low = new int[slots];
			high = new int[slots];
			heldX = new int[slots];
			heldZ = new int[slots];
			java.util.Arrays.fill(heldX, Integer.MIN_VALUE);
			arrived = new long[slots];
			seen = new boolean[slots];
			distance = new double[slots];
			tiles = new FarGl.TexelBuffer((long) slots * 16, GL30C.GL_RGBA32F);
			water = new FarGl.TexelBuffer((long) slots * FarBand.TILE * FarBand.TILE * 4, GL30C.GL_R32UI);
		}

		/** Whether slot k's tile is drawn (held, and with room in the buffer). */
		boolean drawn(int k) {
			return band.ready[k] && count[k] > 0;
		}

		/** How far slot k's tile has faded in at now: 0 not drawn, 255 wholly. */
		int fade(int k, long now) {
			return !drawn(k) ? 0 : (int) Math.min(255, 1 + 254 * (now - arrived[k]) / FADE_NANOS);
		}

		/** Puts a tile as made into its slot (on the render thread), in room of its own in the ring's buffer. */
		void upload(FarBand.Tile tile) {
			int side = band.side, slot = Math.floorMod(tile.tz(), side) * side + Math.floorMod(tile.tx(), side);
			ByteBuffer w = MemoryUtil.memAlloc(tile.water().length * 4);
			try {
				w.asIntBuffer().put(tile.water());
				water.write((long) slot * w.capacity(), w);
			} finally {
				MemoryUtil.memFree(w);
			}
			// The same tile made again (the far view laid out anew) stays as faded in as it was.
			boolean again = heldX[slot] == tile.tx() && heldZ[slot] == tile.tz() && count[slot] > 0;
			heldX[slot] = tile.tx();
			heldZ[slot] = tile.tz();
			if (!again) {
				arrived[slot] = System.nanoTime();
			}
			if (count[slot] > 0) {
				rooms.get(start[slot] / PAGE).give(start[slot] % PAGE, count[slot]);
			}
			held -= count[slot];
			count[slot] = 0;
			int n = Math.min(tile.count(), PAGE);
			if (n == 0) {
				return;
			}
			int at = take(n);
			if (at < 0) {
				if (!full) {
					full = true;
					org.slf4j.LoggerFactory.getLogger("sprezfarview").warn("Far view: the band's buffers are full ({} faces): -Dsprezfarview.bandFaces for more", (long) mostPages * PAGE);
				}
				return;
			}
			ByteBuffer b = MemoryUtil.memAlloc(n * 16);
			try {
				int[] f = tile.faces();
				for (int k = 0; k < n; k++) {
					// Its place in the tile (6 bits each: under 64), way and flags, and its tile's slot in
					// the 14 bits left (16,384: the ring's window a side up to 128 tiles).
					int q = f[4 * k];
					b.putInt(q & 63 | (q >> 7 & 63) << 6 | (q >> 14 & 7) << 12 | (q >> 17 & 7) << 15 | slot << 18).putInt(f[4 * k + 1]).putInt(f[4 * k + 2]).putInt(f[4 * k + 3]);
				}
				b.flip();
				faces.get(at / PAGE).write((long) (at % PAGE) * 16, b);
			} finally {
				MemoryUtil.memFree(b);
			}
			start[slot] = at;
			count[slot] = n;
			low[slot] = tile.low();
			high[slot] = tile.high();
			held += n;
		}

		/** Room for n faces: in a page it has, or a page more while all rings have fewer than the most; -1 if none. */
		private int take(int n) {
			for (int p = 0; p < rooms.size(); p++) {
				int at = rooms.get(p).take(n);
				if (at >= 0) {
					return p * PAGE + at;
				}
			}
			if (pages >= mostPages) {
				return -1;
			}
			pages++;
			int p = faces.size();
			faces.add(new FarGl.TexelBuffer((long) PAGE * 16, GL30C.GL_RGBA32UI));
			rooms.add(new Spans(PAGE));
			return p * PAGE + rooms.get(p).take(n);
		}

		/** Frees the ring's buffers. */
		void close() {
			for (FarGl.TexelBuffer f : faces) {
				f.close();
			}
			tiles.close();
			water.close();
		}
	}

	/** The trees' squares made anew (their reach changed): none held until they come again. */
	void resetTrees(int slots) {
		treeGeometry.close();
		treeColors.close();
		treeTiles.close();
		makeTrees(slots);
	}

	/** The band made anew (its reach changed): none of its tiles held until they come again. */
	void resetBand(FarRings band) {
		for (Ring r : rings) {
			r.close();
		}
		bandMask.close();
		makeBand(band);
	}

	/** Faces each ring holds (millions), and the pages they take, in a line. */
	String bandFaces() {
		StringBuilder b = new StringBuilder();
		for (Ring r : rings) {
			b.append(b.isEmpty() ? "" : ", ").append(r.band.scale).append(": ").append(String.format("%.1fM", r.held / 1e6));
		}
		return b + " (" + pages + " pages of " + (PAGE >> 20) + "M)";
	}

	/** Faces all the band's rings hold. */
	long bandHeld() {
		long n = 0;
		for (Ring r : rings) {
			n += r.held;
		}
		return n;
	}

	/** Puts a tile as sampled into its slot (on the render thread). */
	void upload(FarSampler.Tile tile) {
		int l = tile.level();
		if (l >= levels) {
			return;
		}
		int slot = l * SLOTS + Math.floorMod(tile.tz(), FarSampler.TILES) * FarSampler.TILES + Math.floorMod(tile.tx(), FarSampler.TILES);
		long offset = (long) slot * TEXELS_PER_SLOT * 4, size = (long) TEXELS_PER_SLOT * 4;
		ByteBuffer h = MemoryUtil.memAlloc((int) size), w = MemoryUtil.memAlloc((int) size), g = MemoryUtil.memAlloc((int) size), c = MemoryUtil.memAlloc((int) size),
				s = MemoryUtil.memAlloc((int) size), r = MemoryUtil.memAlloc((int) size);
		try {
			for (int k = 0; k < TEXELS_PER_SLOT; k++) {
				h.putFloat(tile.heights()[k]);
				w.putFloat(tile.crowns()[k]);
				rgba(g, tile.ground()[k] | 0xFF000000);
				rgba(c, tile.canopy()[k]);
				s.putInt(tile.info()[k]);
				r.putInt(tile.rock()[k]);
			}
			h.flip();
			w.flip();
			g.flip();
			c.flip();
			s.flip();
			r.flip();
			heights.write(offset, h);
			crowns.write(offset, w);
			groundColors.write(offset, g);
			canopy.write(offset, c);
			samples.write(offset, s);
			rock.write(offset, r);
		} finally {
			MemoryUtil.memFree(h);
			MemoryUtil.memFree(w);
			MemoryUtil.memFree(g);
			MemoryUtil.memFree(c);
			MemoryUtil.memFree(s);
			MemoryUtil.memFree(r);
		}
	}

	/** Band tiles uploaded so far (a line in the log every 500). */
	private int bandUploads;

	/** Puts a band tile as made into its ring's slot (on the render thread). */
	void upload(FarRings.Made made) {
		for (Ring r : rings) {
			if (r.band == made.ring()) {
				r.upload(made.tile());
			}
		}
		if (++bandUploads % 500 == 0) {
			org.slf4j.LoggerFactory.getLogger("sprezfarview").info("Far view: band {} tiles made, {} faces held", bandUploads, bandHeld());
		}
	}

	/** Puts a square of trees as fetched into its slot (on the render thread). */
	void upload(FarTrees.Tile tile, int side) {
		int slot = Math.floorMod(tile.tz(), side) * side + Math.floorMod(tile.tx(), side);
		if (slot >= treeSlots || tile.count() == 0) {
			return;
		}
		long first = (long) slot * FarTrees.CAPACITY;
		ByteBuffer g = MemoryUtil.memAlloc(tile.geometry().length * 4), c = MemoryUtil.memAlloc(tile.colors().length * 4);
		try {
			for (float f : tile.geometry()) {
				g.putFloat(f);
			}
			for (int rgb : tile.colors()) {
				rgba(c, rgb | 0xFF000000);
			}
			g.flip();
			c.flip();
			treeGeometry.write(first * FarTrees.GEOMETRY_FLOATS * 4, g);
			treeColors.write(first * 2 * 4, c);
		} finally {
			MemoryUtil.memFree(g);
			MemoryUtil.memFree(c);
		}
	}

	/** ARGB as the RGBA8 texel buffers take it (R, G, B, A bytes). */
	private static void rgba(ByteBuffer b, int argb) {
		b.put((byte) (argb >> 16)).put((byte) (argb >> 8)).put((byte) argb).put((byte) (argb >>> 24));
	}

	/** Puts any sprites numbered since into the sprite table. */
	private void uploadSprites(FarColors colors) {
		int count = Math.min(colors.sprites(), MAX_SPRITES);
		if (count <= spritesUploaded) {
			return;
		}
		float[] rects = colors.rects(count);
		ByteBuffer b = MemoryUtil.memAlloc(count * 16);
		try {
			for (float f : rects) {
				b.putFloat(f);
			}
			b.flip();
			sprites.write(0, b);
		} finally {
			MemoryUtil.memFree(b);
		}
		spritesUploaded = count;
	}

	/** The quads' index buffer holding at least quads quads (bound to the vertex array as it is made). */
	private void quads(int quads) {
		if (quads <= quadsHeld) {
			return;
		}
		int n = Math.max(quads, quadsHeld * 2);
		ByteBuffer b = MemoryUtil.memAlloc(n * 6 * 4);
		try {
			for (int q = 0; q < n; q++) {
				int v = 4 * q;
				b.putInt(v).putInt(v + 1).putInt(v + 2).putInt(v + 2).putInt(v + 3).putInt(v);
			}
			b.flip();
			GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER, quadIndices);
			GL15C.glBufferData(GL15C.GL_ELEMENT_ARRAY_BUFFER, b, GL15C.GL_STATIC_DRAW);
		} finally {
			MemoryUtil.memFree(b);
		}
		quadsHeld = n;
	}

	/** n quads from the vertex first (a draw's base vertex: 4 a quad). */
	private static void drawQuads(int n, int first) {
		GL32C.glDrawElementsBaseVertex(GL11C.GL_TRIANGLES, 6 * n, GL11C.GL_UNSIGNED_INT, 0L, first);
	}

	/** The far view's depth at the game's size, and its framebuffer drawing into the game's colour with it. */
	private void framebuffer(com.mojang.blaze3d.pipeline.RenderTarget main) {
		if (framebuffer == 0) {
			framebuffer = GL30C.glGenFramebuffers();
		}
		if (depth == 0 || depthWidth != main.width || depthHeight != main.height) {
			if (depth != 0) {
				GlStateManager._deleteTexture(depth);
			}
			depth = GlStateManager._genTexture();
			GlStateManager._activeTexture(GL13C.GL_TEXTURE0);
			GlStateManager._bindTexture(depth);
			GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL30C.GL_DEPTH_COMPONENT32F, main.width, main.height, 0, GL11C.GL_DEPTH_COMPONENT, GL11C.GL_FLOAT, (ByteBuffer) null);
			GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
			GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
			GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL14C.GL_TEXTURE_COMPARE_MODE, GL11C.GL_NONE);
			depthWidth = main.width;
			depthHeight = main.height;
			GlStateManager._glBindFramebuffer(GL30C.GL_FRAMEBUFFER, framebuffer);
			GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_DEPTH_ATTACHMENT, GL11C.GL_TEXTURE_2D, depth, 0);
		}
		// The game's colour attached every frame. As the window changes size (going fullscreen, say) the
		// game makes its buffers again, and OpenGL often gives the new colour texture the old one's name:
		// kept by its name alone, the framebuffer went on drawing into the deleted texture, so the far
		// land never showed while its depth still went into the game's.
		GlStateManager._glBindFramebuffer(GL30C.GL_FRAMEBUFFER, framebuffer);
		GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11C.GL_TEXTURE_2D, main.getColorTextureId(), 0);
	}

	/** The programs, made the first time they are needed. */
	private void programs() {
		if (ground != null) {
			return;
		}
		ground = FarGl.program("farview", units(GROUND_BUFFERS));
		treeProgram = FarGl.program("farview_trees", units(TREE_BUFFERS));
		bandProgram = FarGl.program("farview_band", units(BAND_BUFFERS));
		floor = FarGl.program("farview_floor", units(FLOOR_BUFFERS));
		depthProgram = FarGl.depthProgram();
	}

	/** Sampler names and units for a program: its texel buffers', the atlas's and the lightmap's. */
	private static Object[] units(String[] buffers) {
		java.util.List<Object> out = new java.util.ArrayList<>();
		for (int k = 0; k < buffers.length; k++) {
			out.add(buffers[k]);
			out.add(BUFFER_UNITS[k]);
		}
		out.add("Sampler0");
		out.add(ATLAS);
		out.add("Sampler2");
		out.add(LIGHT);
		return out.toArray();
	}

	/** Program p in use with this frame's matrices and fog, and its texel buffers on their units (null: one bound later). */
	private void use(FarGl.Program p, Matrix4f modelView, Matrix4f projection, float[] fog, FarGl.TexelBuffer... buffers) {
		GlStateManager._glUseProgram(p.id);
		try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
			var m = stack.mallocFloat(16);
			GL20C.glUniformMatrix4fv(p.uniform("ProjMat"), false, projection.get(m));
			GL20C.glUniformMatrix4fv(p.uniform("ModelViewMat"), false, modelView.get(m));
		}
		GL20C.glUniform4f(p.uniform("FogColor"), fog[0], fog[1], fog[2], fog[3]);
		GL20C.glUniform1f(p.uniform("FogEnvironmentalStart"), fog[4]);
		GL20C.glUniform1f(p.uniform("FogEnvironmentalEnd"), fog[5]);
		GL20C.glUniform1f(p.uniform("FogRenderDistanceStart"), fog[6]);
		GL20C.glUniform1f(p.uniform("FogRenderDistanceEnd"), fog[7]);
		GL20C.glUniform4f(p.uniform("ColorModulator"), 1, 1, 1, 1);
		for (int k = 0; k < buffers.length; k++) {
			if (buffers[k] != null) {
				buffers[k].bind(BUFFER_UNITS[k]);
			}
		}
	}

	/**
	 * Draws the levels into the game's colour, round a camera at cam, but where the game has its
	 * own chunks: the mask, side by side chunks (1 for each the game draws) from chunk (maskX,
	 * maskZ). modelView and projection are the game's for its terrain this frame.
	 */
	void draw(Matrix4f modelView, Matrix4f projection, Vec3 cam, FrustumIntersection frustum, FarSampler sampler, FarTrees trees, FarRings band, float[] sun, ByteBuffer mask,
			int side, int maskX, int maskZ, float own) {
		boolean any = false;
		for (int l = 0; l < levels; l++) {
			any |= sampler.ready[l] != 0;
		}
		if (!any) {
			return;
		}
		programs();
		Minecraft mc = Minecraft.getInstance();
		var main = mc.getMainRenderTarget();
		uploadSprites(sampler.colors);
		chunks.write(0, mask);
		int bx = (int) Math.floor(cam.x), bz = (int) Math.floor(cam.z);
		ByteBuffer b = MemoryUtil.memAlloc(INFO_SIZE);
		try {
			for (int l = 0; l < MAX_LEVELS; l++) {
				if (l < levels) {
					// The window's first sample, at the middle of its cell.
					int s = sampler.spacing(l);
					vec4(b, (float) ((double) sampler.windowX[l] * T * s + s / 2.0 - cam.x), (float) ((double) sampler.windowZ[l] * T * s + s / 2.0 - cam.z), s, 0.0F);
				} else {
					vec4(b, 0.0F, 0.0F, 1.0F, 0.0F);
				}
			}
			for (int l = 0; l < MAX_LEVELS; l++) {
				if (l < levels) {
					long r = sampler.ready[l];
					ivec4(b, (int) r, (int) (r >>> 32), Math.floorMod(sampler.windowX[l], FarSampler.TILES), Math.floorMod(sampler.windowZ[l], FarSampler.TILES));
				} else {
					ivec4(b, 0, 0, 0, 0);
				}
			}
			vec4(b, N, levels, T, (float) cam.y);
			vec4(b, (float) (maskX * 16.0 - cam.x), (float) (maskZ * 16.0 - cam.z), side, trees == null ? 0.0F : trees.radius);
			ivec4(b, bx, bz, 0, 0);
			vec4(b, (float) (cam.x - bx), (float) (cam.z - bz), 0.0F, 0.0F);
			vec4(b, sun[0], sun[1], sun[2], sun[3]);
			for (int r = 0; r < FarRings.MAX_RINGS; r++) {
				if (r < rings.length) {
					FarBand ring = rings[r].band;
					ivec4(b, ring.windowX, ring.windowZ, ring.side, rings[r].maskOffset);
				} else {
					ivec4(b, 0, 0, 0, 0);
				}
			}
			for (int r = 0; r < FarRings.MAX_RINGS; r++) {
				if (r < rings.length) {
					FarBand ring = rings[r].band;
					vec4(b, ring.tileBlocks, fadeFrom(ring), ring.outer, 0.0F);
				} else {
					vec4(b, 1.0F, 0.0F, 0.0F, 0.0F);
				}
			}
			ivec4(b, rings.length, Boolean.getBoolean("sprezfarview.debugTint") ? 2 : 0, mc.level.getSeaLevel(), 0);
			b.flip();
			GL15C.glBindBuffer(GL31C.GL_UNIFORM_BUFFER, info);
			GL15C.glBufferData(GL31C.GL_UNIFORM_BUFFER, b, GL15C.GL_DYNAMIC_DRAW);
			GL15C.glBindBuffer(GL31C.GL_UNIFORM_BUFFER, 0);
		} finally {
			MemoryUtil.memFree(b);
		}
		int[] treeQuads = trees == null ? null : placeTrees(cam, frustum, trees);
		int bandMost = placeBand(cam, frustum);
		int[] tiles = groundTiles(cam, frustum, sampler, Math.min(own, (0.5F * (side - 1) - 1) * 16));

		// The far view's projection: the game's (its field of view, its view bobbing), but from its
		// near plane out to the far view's reach, mapped in clip space from the game's.
		float gameFar = mc.gameRenderer.getDepthFar(), far = Math.max(gameFar, FarView.depthFar());
		float near = Math.min(NEAR, Math.max(1.0F, own * 0.5F));
		float a0 = -(gameFar + GAME_NEAR) / (gameFar - GAME_NEAR), b0 = -2.0F * gameFar * GAME_NEAR / (gameFar - GAME_NEAR);
		float a1 = -(far + near) / (far - near), b1 = -2.0F * far * near / (far - near);
		Matrix4f toFar = new Matrix4f().m22(b1 / b0).m32(b1 * a0 / b0 - a1);
		Matrix4f farProjection = toFar.mul(projection, new Matrix4f());
		float[] fog = RenderSystem.getShaderFogColor();
		// The air's haze as 26.x has it (its environmental fog, from 0 to 1024 blocks, stretched to the far
		// view's edge as FogRendererFarViewMixin does there): this version's fog has none of its own, so far
		// land would only fade at the very edge. Only in the air's fog (moved out to the far view's edge by
		// this version's FogRendererFarViewMixin); thick fog (water, lava, blindness) as it is.
		float fogEnd = RenderSystem.getShaderFogEnd();
		boolean air = fogEnd >= FarView.fogEnd() - 1.0F;
		float[] fogs = { fog[0], fog[1], fog[2], fog[3], air ? 0.0F : 1e30F, air ? Math.max(1024.0F, FarView.fogEnd()) : 1e30F, RenderSystem.getShaderFogStart(), fogEnd };
		mc.gameRenderer.lightTexture().turnOnLightLayer();
		int lightmap = RenderSystem.getShaderTexture(2);
		int atlas = mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getId();

		framebuffer(main);
		GlStateManager._glBindFramebuffer(GL30C.GL_FRAMEBUFFER, framebuffer);
		GlStateManager._viewport(0, 0, main.width, main.height);
		GlStateManager._depthMask(true);
		GlStateManager._clearDepth(1.0);
		GlStateManager._clear(GL11C.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
		GlStateManager._enableDepthTest();
		GlStateManager._depthFunc(GL11C.GL_LEQUAL);
		GlStateManager._disableBlend();
		GlStateManager._colorMask(true, true, true, true);
		GlStateManager._activeTexture(GL13C.GL_TEXTURE0 + ATLAS);
		GlStateManager._bindTexture(atlas);
		GL33C.glBindSampler(ATLAS, atlasSampler);
		GlStateManager._activeTexture(GL13C.GL_TEXTURE0 + LIGHT);
		GlStateManager._bindTexture(lightmap);
		GL31C.glBindBufferBase(GL31C.GL_UNIFORM_BUFFER, FarGl.INFO_BINDING, info);
		GL30C.glBindVertexArray(vertexArray);
		quads(Math.max(Math.max(T * T, FarTrees.CAPACITY * TREE_QUADS), bandMost));
		GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER, quadIndices);
		try {
			// Nearest first, so the depth test turns away what lies behind: the band, the trees, then the ground.
			GlStateManager._enableCull();
			for (int r = 0; r < rings.length && (PARTS & 1) != 0; r++) {
				if ((RINGS >> r & 1) != 0) {
					drawBand(rings[r], modelView, farProjection, fogs);
				}
			}
			GlStateManager._disableCull();
			if (trees != null && (PARTS & 4) != 0) {
				use(treeProgram, modelView, farProjection, fogs, treeGeometry, treeColors, treeTiles, chunks, bandMask);
				for (int k = 0; k < treeSlots; k++) {
					if (treeQuads[k] > 0) {
						drawQuads(trees.count(k) * treeQuads[k], k * FarTrees.CAPACITY * TREE_QUADS * 4);
					}
				}
			}
			if ((PARTS & 2) != 0) {
				use(ground, modelView, farProjection, fogs, heights, crowns, groundColors, canopy, samples, rock, sprites, chunks, bandMask);
				for (int k = 0; k < tiles[0]; k++) {
					drawQuads(T * T, 4 * T * T * tiles[k + 1]);
				}
			}
			// Last: behind all the rest, only where nothing else is.
			if ((PARTS & 8) != 0) {
				use(floor, modelView, farProjection, fogs, heights, crowns, groundColors, canopy, samples, sprites, chunks);
				drawQuads(1, 0);
			}

			// The far view's depth into the game's, as the game's projection has it, where it drew.
			main.bindWrite(false);
			GlStateManager._colorMask(false, false, false, false);
			GlStateManager._depthFunc(GL11C.GL_ALWAYS);
			GlStateManager._glUseProgram(depthProgram.id);
			GL20C.glUniform4f(depthProgram.uniform("Planes"), a1, b1, a0, b0);
			GlStateManager._activeTexture(GL13C.GL_TEXTURE0);
			GL33C.glBindSampler(0, 0);
			GlStateManager._bindTexture(depth);
			GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
		} finally {
			GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER, 0);
			GL30C.glBindVertexArray(0);
			// The game's note of its immediate buffer's vertex array, bound last, forgotten: it binds it again.
			com.mojang.blaze3d.vertex.BufferUploader.invalidate();
			GL31C.glBindBufferBase(GL31C.GL_UNIFORM_BUFFER, FarGl.INFO_BINDING, 0);
			GL33C.glBindSampler(ATLAS, 0);
			for (int unit : BUFFER_UNITS) {
				GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + unit);
				GL11C.glBindTexture(GL31C.GL_TEXTURE_BUFFER, 0);
			}
			GL13C.glActiveTexture(GL13C.GL_TEXTURE0);
			GlStateManager._activeTexture(GL13C.GL_TEXTURE0);
			GlStateManager._glUseProgram(0);
			ShaderInstanceAccessor.sprezfarview$setLastProgramId(-1);
			GlStateManager._colorMask(true, true, true, true);
			GlStateManager._depthFunc(GL11C.GL_LEQUAL);
			GlStateManager._depthMask(true);
			GlStateManager._enableCull();
			main.bindWrite(false);
		}
	}

	private static void vec4(ByteBuffer b, float x, float y, float z, float w) {
		b.putFloat(x).putFloat(y).putFloat(z).putFloat(w);
	}

	private static void ivec4(ByteBuffer b, int x, int y, int z, int w) {
		b.putInt(x).putInt(y).putInt(z).putInt(w);
	}

	/**
	 * The ground's tiles to draw (their numbers: level, then tile in its window, the count first):
	 * those in view, and not wholly covered by finer ground (the level inside's tiles there all held,
	 * a ring of the band's wholly faded in, or the game's own chunks, own blocks round the camera).
	 */
	private int[] groundTiles(Vec3 cam, FrustumIntersection frustum, FarSampler sampler, float own) {
		int tiles = FarSampler.TILES;
		int[] out = new int[1 + levels * tiles * tiles];
		for (int l = 0; l < levels; l++) {
			int s = sampler.spacing(l), span = T * s;
			for (int b = 0; b < tiles; b++) {
				for (int a = 0; a < tiles; a++) {
					// Its cells: from its first sample to the next tile's (half a sample in).
					double x0 = (double) (sampler.windowX[l] + a) * span + s / 2.0, z0 = (double) (sampler.windowZ[l] + b) * span + s / 2.0, x1 = x0 + span, z1 = z0 + span;
					if (!seen(frustum, x0 - cam.x, -64 - cam.y, z0 - cam.z, x1 - cam.x, 1100 - cam.y, z1 - cam.z)) {
						continue;
					}
					double fx = Math.max(Math.abs(x0 - cam.x), Math.abs(x1 - cam.x)), fz = Math.max(Math.abs(z0 - cam.z), Math.abs(z1 - cam.z));
					if (Math.hypot(fx, fz) < own - 16) {
						continue;
					}
					if (l > 0 && finerHolds(sampler, l - 1, x0, z0, x1, z1) || bandHolds(0, rings.length, cam, span, x0, z0, x1, z1)) {
						continue;
					}
					out[1 + out[0]++] = (l * tiles + b) * tiles + a;
				}
			}
		}
		return out;
	}

	/** Whether level l holds every tile over (x0, z0) to (x1, z1), and the next past it (its cells reach into it). */
	private static boolean finerHolds(FarSampler sampler, int l, double x0, double z0, double x1, double z1) {
		int span = T * sampler.spacing(l);
		int tx0 = (int) Math.floor(x0 / span), tz0 = (int) Math.floor(z0 / span), tx1 = (int) Math.floor(x1 / span) + 1, tz1 = (int) Math.floor(z1 / span) + 1;
		for (int tz = tz0; tz <= tz1; tz++) {
			for (int tx = tx0; tx <= tx1; tx++) {
				int ax = tx - sampler.windowX[l], az = tz - sampler.windowZ[l];
				if (ax < 0 || az < 0 || ax >= FarSampler.TILES || az >= FarSampler.TILES) {
					return false;
				}
				int slot = Math.floorMod(tz, FarSampler.TILES) * FarSampler.TILES + Math.floorMod(tx, FarSampler.TILES);
				if ((sampler.ready[l] >> slot & 1) == 0) {
					return false;
				}
			}
		}
		return true;
	}

	/** Where a ring starts fading out toward its outer edge (blocks from the camera): a tile of its own in from there. */
	private static float fadeFrom(FarBand ring) {
		return ring.outer - Math.max(32, Math.min(ring.tileBlocks, (ring.outer - ring.inner) / 2));
	}

	/**
	 * Whether one of the rings from first to below (not it) draws all of (x0, z0) to (x1, z1) (blocks; a square
	 * span wide), wholly faded in: inside where it starts fading out, its tiles all there held and
	 * faded in. Only the rings whose tiles aren't too small beside it are asked.
	 */
	private boolean bandHolds(int first, int below, Vec3 cam, double span, double x0, double z0, double x1, double z1) {
		double fx = Math.max(Math.abs(x0 - cam.x), Math.abs(x1 - cam.x)), fz = Math.max(Math.abs(z0 - cam.z), Math.abs(z1 - cam.z));
		double far = Math.hypot(fx, fz);
		long now = System.nanoTime();
		for (int r = first; r < below; r++) {
			Ring ring = rings[r];
			FarBand b = ring.band;
			int tb = b.tileBlocks, side = b.side;
			if (far > fadeFrom(b) || span > 8.0 * tb) {
				continue;
			}
			boolean all = true;
			for (int tz = (int) Math.floor(z0 / tb); all && tz <= (int) Math.floor((z1 - 1) / tb); tz++) {
				for (int tx = (int) Math.floor(x0 / tb); tx <= (int) Math.floor((x1 - 1) / tb); tx++) {
					int ax = tx - b.windowX, az = tz - b.windowZ;
					if (ax < 0 || az < 0 || ax >= side || az >= side || ring.fade(Math.floorMod(tz, side) * side + Math.floorMod(tx, side), now) < 255) {
						all = false;
						break;
					}
				}
			}
			if (all) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether a box (x, y and z less the camera's) is in view: to its sides, top and bottom (its
	 * near and far, in reverse Z, aren't JOML's to work out; nothing the far view draws is past
	 * its far plane), with a little room for the view's bobbing.
	 */
	private static boolean seen(FrustumIntersection view, double x0, double y0, double z0, double x1, double y1, double z1) {
		int r = view.intersectAab((float) x0 - 2, (float) y0 - 2, (float) z0 - 2, (float) x1 + 2, (float) y1 + 2, (float) z1 + 2,
				FrustumIntersection.PLANE_MASK_NX | FrustumIntersection.PLANE_MASK_PX | FrustumIntersection.PLANE_MASK_NY | FrustumIntersection.PLANE_MASK_PY);
		return r == FrustumIntersection.INSIDE || r == FrustumIntersection.INTERSECT;
	}

	/**
	 * Each ring's tiles' places from the camera, and how far each slot's tile has faded in (the
	 * mask); which to draw (in view, and not wholly under a finer ring's), nearest first. Returns the
	 * most faces a tile drawn has.
	 */
	private int placeBand(Vec3 cam, FrustumIntersection view) {
		if (rings.length == 0) {
			return 0;
		}
		int most = 0, maskSlots = 0;
		for (Ring r : rings) {
			maskSlots += r.slots;
		}
		long now = System.nanoTime();
		ByteBuffer mask = MemoryUtil.memAlloc(maskSlots);
		try {
			for (int i = 0; i < rings.length; i++) {
				Ring ring = rings[i];
				FarBand band = ring.band;
				int side = band.side, tb = band.tileBlocks;
				ByteBuffer tiles = MemoryUtil.memAlloc(ring.slots * 16);
				try {
					for (int k = 0; k < ring.slots; k++) {
						double x0 = (double) band.wantedX(k % side) * tb - cam.x, z0 = (double) band.wantedZ(k / side) * tb - cam.z;
						tiles.putFloat((float) x0).putFloat((float) z0).putFloat(band.scale).putFloat(i);
						// (A tile the buffer had no room for isn't drawn: what lies under it stands there instead.)
						mask.put((byte) ring.fade(k, now));
						ring.seen[k] = ring.drawn(k) && seen(view, x0, ring.low[k] - cam.y, z0, x0 + tb, ring.high[k] - cam.y, z0 + tb)
								&& !(i > 0 && bandHolds(i - 1, i, cam, tb, x0 + cam.x, z0 + cam.z, x0 + cam.x + tb, z0 + cam.z + tb));
						ring.distance[k] = Math.hypot(x0 + tb / 2.0, z0 + tb / 2.0);
						if (ring.seen[k]) {
							most = Math.max(most, ring.count[k]);
						}
					}
					tiles.flip();
					ring.tiles.write(0, tiles);
				} finally {
					MemoryUtil.memFree(tiles);
				}
				int n = 0;
				Integer[] order = new Integer[ring.slots];
				for (int k = 0; k < ring.slots; k++) {
					if (ring.seen[k]) {
						order[n++] = k;
					}
				}
				// By page, then nearest first: a page bound for each draw (as they came, nearest first)
				// held the GPU up, 0.8 ms a frame for the finest ring alone.
				java.util.Arrays.sort(order, 0, n, (p, q) -> ring.start[p] / PAGE != ring.start[q] / PAGE ? Integer.compare(ring.start[p] / PAGE, ring.start[q] / PAGE)
						: Double.compare(ring.distance[p], ring.distance[q]));
				if (ring.order.length < n + 1) {
					ring.order = new int[ring.slots + 1];
				}
				ring.order[0] = n;
				for (int k = 0; k < n; k++) {
					ring.order[k + 1] = order[k];
				}
			}
			mask.flip();
			bandMask.write(0, mask);
		} finally {
			MemoryUtil.memFree(mask);
		}
		return most;
	}

	/** A ring of the band, a draw a tile, from its run of the ring's buffer. */
	private void drawBand(Ring ring, Matrix4f modelView, Matrix4f projection, float[] fog) {
		if (ring.order[0] == 0) {
			return;
		}
		use(bandProgram, modelView, projection, fog, null, ring.tiles, ring.water, sprites, chunks, bandMask);
		int bound = -1;
		for (int i = 0; i < ring.order[0]; i++) {
			int k = ring.order[i + 1], page = ring.start[k] / PAGE;
			if (page != bound) {
				ring.faces.get(page).bind(BUFFER_UNITS[0]);
				bound = page;
			}
			drawQuads(ring.count[k], ring.start[k] % PAGE * 4);
		}
	}

	/**
	 * Where each square of trees lies from the camera, and how it is drawn: in squares nearer than
	 * half the trees' radius each tree whole, farther one box a tree. Returns the quads a tree each
	 * square's trees take (0 for none).
	 */
	private int[] placeTrees(Vec3 cam, FrustumIntersection view, FarTrees trees) {
		int side = trees.side;
		ByteBuffer tiles = MemoryUtil.memAlloc(treeSlots * 16);
		int[] quads = new int[treeSlots];
		try {
			for (int k = 0; k < treeSlots; k++) {
				double x0 = (double) trees.wantedX(k % side) * FarTrees.TILE - cam.x, z0 = (double) trees.wantedZ(k / side) * FarTrees.TILE - cam.z;
				double near = Math.hypot(Math.max(0, Math.max(x0, -(x0 + FarTrees.TILE))), Math.max(0, Math.max(z0, -(z0 + FarTrees.TILE))));
				// (Those out of view not drawn: trees stand from y -64 to 448 at most.)
				boolean seen = seen(view, x0, -64 - cam.y, z0, x0 + FarTrees.TILE, 448 - cam.y, z0 + FarTrees.TILE);
				quads[k] = trees.count(k) == 0 || !seen ? 0 : near < 0.5 * trees.radius ? TREE_QUADS : TREE_QUADS_AFAR;
				tiles.putFloat((float) x0).putFloat((float) z0).putFloat(quads[k]).putFloat(0.0F);
			}
			tiles.flip();
			treeTiles.write(0, tiles);
		} finally {
			MemoryUtil.memFree(tiles);
		}
		return quads;
	}

	@Override
	public void close() {
		heights.close();
		crowns.close();
		groundColors.close();
		treeGeometry.close();
		treeColors.close();
		treeTiles.close();
		for (Ring r : rings) {
			r.close();
		}
		bandMask.close();
		canopy.close();
		samples.close();
		rock.close();
		sprites.close();
		chunks.close();
		GL15C.glDeleteBuffers(info);
		GL15C.glDeleteBuffers(quadIndices);
		GL30C.glDeleteVertexArrays(vertexArray);
		if (atlasSampler != 0) {
			GL33C.glDeleteSamplers(atlasSampler);
		}
		if (framebuffer != 0) {
			GL30C.glDeleteFramebuffers(framebuffer);
		}
		if (depth != 0) {
			GlStateManager._deleteTexture(depth);
		}
		for (FarGl.Program p : new FarGl.Program[] { ground, treeProgram, bandProgram, floor, depthProgram }) {
			if (p != null) {
				p.close();
			}
		}
	}
}
