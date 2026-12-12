package net.sprezmods.farview;

import java.nio.ByteBuffer;
import java.util.Optional;
import java.util.OptionalDouble;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import org.lwjgl.system.MemoryUtil;

/**
 * Draws the far view's levels (FarSampler) as one mesh through the game's own GPU layer (pipelines,
 * texel buffers, a render pass: no GL of our own, so the Vulkan backend draws it too): every
 * level's window of quads, each vertex a sample its vertex shader reads from texel buffers by
 * slot, the heights; the fragment shader takes the ground's kind from the samples (its block's
 * sprite in the game's block atlas, the tint, the trees' crowns, the water's depth and colour) and
 * the light from the game's lightmap (`shaders/core/farview.*`). It draws into the game's colour
 * and depth before its terrain does, wherever the game has no chunk of its own to draw.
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
	/** The levels' ground (farview.vsh, farview.fsh): a draw a tile, a quad for each square of four samples. */
	private static final RenderPipeline PIPELINE = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
			.withLocation(Identifier.fromNamespaceAndPath("sprezfarview", "pipeline/far_view"))
			.withVertexShader(Identifier.fromNamespaceAndPath("sprezfarview", "core/farview"))
			.withFragmentShader(Identifier.fromNamespaceAndPath("sprezfarview", "core/farview"))
			.withBindGroupLayout(BindGroupLayout.builder()
					.withUniform("FarInfo", UniformType.UNIFORM_BUFFER)
					.withUniform("FarHeight", UniformType.TEXEL_BUFFER, GpuFormat.R32_FLOAT)
					.withUniform("FarCrown", UniformType.TEXEL_BUFFER, GpuFormat.R32_FLOAT)
					.withUniform("FarGround", UniformType.TEXEL_BUFFER, GpuFormat.RGBA8_UNORM)
					.withUniform("FarCanopy", UniformType.TEXEL_BUFFER, GpuFormat.RGBA8_UNORM)
					.withUniform("FarSample", UniformType.TEXEL_BUFFER, GpuFormat.R32_UINT)
					.withUniform("FarRock", UniformType.TEXEL_BUFFER, GpuFormat.R32_UINT)
					.withUniform("FarSprites", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT)
					.withUniform("FarChunks", UniformType.TEXEL_BUFFER, GpuFormat.R8_UINT)
					.withUniform("FarBandMask", UniformType.TEXEL_BUFFER, GpuFormat.R8_UINT)
					.withUniform("Sampler0", UniformType.COMBINED_IMAGE_SAMPLER)
					.withUniform("Sampler2", UniformType.COMBINED_IMAGE_SAMPLER)
					.build())
			.withPrimitiveTopology(PrimitiveTopology.QUADS)
			.withColorTargetState(ColorTargetState.DEFAULT)
			.withDepthStencilState(DepthStencilState.DEFAULT)
			.withCull(false)
			.build();
	/** The trees as boxes (farview_trees.vsh, farview_trees.fsh): a draw a square of them. */
	private static final RenderPipeline TREES = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
			.withLocation(Identifier.fromNamespaceAndPath("sprezfarview", "pipeline/far_view_trees"))
			.withVertexShader(Identifier.fromNamespaceAndPath("sprezfarview", "core/farview_trees"))
			.withFragmentShader(Identifier.fromNamespaceAndPath("sprezfarview", "core/farview_trees"))
			.withBindGroupLayout(BindGroupLayout.builder()
					.withUniform("FarInfo", UniformType.UNIFORM_BUFFER)
					.withUniform("FarTreeGeometry", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT)
					.withUniform("FarTreeColors", UniformType.TEXEL_BUFFER, GpuFormat.RGBA8_UNORM)
					.withUniform("FarTreeTiles", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT)
					.withUniform("FarChunks", UniformType.TEXEL_BUFFER, GpuFormat.R8_UINT)
					.withUniform("FarBandMask", UniformType.TEXEL_BUFFER, GpuFormat.R8_UINT)
					.withUniform("Sampler2", UniformType.COMBINED_IMAGE_SAMPLER)
					.build())
			.withPrimitiveTopology(PrimitiveTopology.QUADS)
			.withColorTargetState(ColorTargetState.DEFAULT)
			.withDepthStencilState(DepthStencilState.DEFAULT)
			.withCull(false)
			.build();

	/** The band's faces (farview_band.vsh, farview_band.fsh): a draw a tile, a quad a face, their backs culled. */
	private static final RenderPipeline BAND = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
			.withLocation(Identifier.fromNamespaceAndPath("sprezfarview", "pipeline/far_view_band"))
			.withVertexShader(Identifier.fromNamespaceAndPath("sprezfarview", "core/farview_band"))
			.withFragmentShader(Identifier.fromNamespaceAndPath("sprezfarview", "core/farview_band"))
			.withBindGroupLayout(BindGroupLayout.builder()
					.withUniform("FarInfo", UniformType.UNIFORM_BUFFER)
					.withUniform("BandFaces", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_UINT)
					.withUniform("BandTiles", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT)
					.withUniform("BandWater", UniformType.TEXEL_BUFFER, GpuFormat.R32_UINT)
					.withUniform("FarSprites", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT)
					.withUniform("FarChunks", UniformType.TEXEL_BUFFER, GpuFormat.R8_UINT)
					.withUniform("FarBandMask", UniformType.TEXEL_BUFFER, GpuFormat.R8_UINT)
					.withUniform("Sampler0", UniformType.COMBINED_IMAGE_SAMPLER)
					.withUniform("Sampler2", UniformType.COMBINED_IMAGE_SAMPLER)
					.build())
			.withPrimitiveTopology(PrimitiveTopology.QUADS)
			.withColorTargetState(ColorTargetState.DEFAULT)
			.withDepthStencilState(DepthStencilState.DEFAULT)
			.withCull(true)
			.build();

	/**
	 * The floor under the far view's water (farview_floor.vsh): the eye, down through the game's
	 * water near the edge of its chunks, passes under the far view's past them, where it draws no
	 * ground.
	 */
	private static final RenderPipeline FLOOR = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
			.withLocation(Identifier.fromNamespaceAndPath("sprezfarview", "pipeline/far_view_floor"))
			.withVertexShader(Identifier.fromNamespaceAndPath("sprezfarview", "core/farview_floor"))
			.withFragmentShader(Identifier.fromNamespaceAndPath("sprezfarview", "core/farview_floor"))
			.withBindGroupLayout(BindGroupLayout.builder()
					.withUniform("FarInfo", UniformType.UNIFORM_BUFFER)
					.withUniform("FarHeight", UniformType.TEXEL_BUFFER, GpuFormat.R32_FLOAT)
					.withUniform("FarCrown", UniformType.TEXEL_BUFFER, GpuFormat.R32_FLOAT)
					.withUniform("FarGround", UniformType.TEXEL_BUFFER, GpuFormat.RGBA8_UNORM)
					.withUniform("FarCanopy", UniformType.TEXEL_BUFFER, GpuFormat.RGBA8_UNORM)
					.withUniform("FarSample", UniformType.TEXEL_BUFFER, GpuFormat.R32_UINT)
					.withUniform("FarSprites", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT)
					.withUniform("FarChunks", UniformType.TEXEL_BUFFER, GpuFormat.R8_UINT)
					.withUniform("Sampler0", UniformType.COMBINED_IMAGE_SAMPLER)
					.withUniform("Sampler2", UniformType.COMBINED_IMAGE_SAMPLER)
					.build())
			.withPrimitiveTopology(PrimitiveTopology.QUADS)
			.withColorTargetState(ColorTargetState.DEFAULT)
			.withDepthStencilState(DepthStencilState.DEFAULT)
			.withCull(false)
			.build();

	/** How many levels it draws (at most {@link #MAX_LEVELS}). */
	private final int levels;
	/**
	 * The levels' tiles as the shaders read them, a texel a sample (by level, then slot, then the
	 * tile's samples row by row; FarSampler.Tile's arrays): the ground's height, the crowns' height
	 * over it, the ground's tint, the canopy (the crowns' colour and cover, or the water's colour),
	 * each sample's info, and its rock's sprite. Then the sprite table (where each numbered sprite
	 * lies in the block atlas) and the chunk mask (a byte a chunk, written each frame).
	 */
	private final GpuBuffer heights, crowns, ground, canopy, samples, rock, sprites, chunks;
	/**
	 * The trees' squares: their trees (geometry, colours), and each square's place and how it is
	 * drawn. Made again, alone, when the trees' reach changes (resetTrees).
	 */
	private GpuBuffer treeGeometry, treeColors, treeTiles;
	/** How many squares the trees' buffers have room for (FarTrees.slots; 0 with no trees). */
	private int treeSlots;
	/**
	 * The band's rings (FarRings), each with buffers of its own (Ring), and for every ring's slots
	 * one after another, how far its tile has faded in (0 none held, 255 wholly): coarser rings,
	 * the levels and the trees keep out where it is drawn. Made again, alone, when the band changes
	 * (resetBand): the levels keep what they hold.
	 */
	private Ring[] rings = new Ring[0];
	private GpuBuffer bandMask;
	/** The FarInfo uniform block all the far view's shaders share (farinfo.glsl), written anew each frame. */
	private final MappableRingBuffer info = new MappableRingBuffer(() -> "Far view", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, INFO_SIZE);
	/** The block atlas's texels: crisp up close (nearest), mipmapped from afar. */
	private final GpuSampler atlasSampler;
	/** How many sprites the sprite table holds so far. */
	private int spritesUploaded;

	/**
	 * On the render thread: buffers for levels levels (at most {@link #MAX_LEVELS}), treeSlots
	 * squares of trees (0 for none) and band's rings (null for none), nothing in them yet.
	 */
	FarRenderer(int levels, int treeSlots, FarRings band) {
		this.levels = Math.min(levels, MAX_LEVELS);
		long texels = (long) this.levels * SLOTS * TEXELS_PER_SLOT;
		int usage = GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST;
		var device = RenderSystem.getDevice();
		heights = device.createBuffer(() -> "Far view heights", usage, texels * 4);
		crowns = device.createBuffer(() -> "Far view crowns", usage, texels * 4);
		ground = device.createBuffer(() -> "Far view ground", usage, texels * 4);
		canopy = device.createBuffer(() -> "Far view canopy", usage, texels * 4);
		samples = device.createBuffer(() -> "Far view samples", usage, texels * 4);
		rock = device.createBuffer(() -> "Far view rock", usage, texels * 4);
		sprites = device.createBuffer(() -> "Far view sprites", usage, (long) MAX_SPRITES * 16);
		chunks = device.createBuffer(() -> "Far view chunk mask", usage, (long) MAX_MASK * MAX_MASK);
		makeTrees(treeSlots);
		makeBand(band);
		atlasSampler = device.createSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR, FilterMode.NEAREST, 8, OptionalDouble.empty());
	}

	/** The trees' buffers, with room for slots squares (for one square at 0). */
	private void makeTrees(int slots) {
		treeSlots = slots;
		int usage = GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST;
		var device = RenderSystem.getDevice();
		long trees = (long) Math.max(1, slots) * FarTrees.CAPACITY;
		treeGeometry = device.createBuffer(() -> "Far view trees", usage, trees * FarTrees.GEOMETRY_FLOATS * 4);
		treeColors = device.createBuffer(() -> "Far view tree colours", usage, trees * 2 * 4);
		treeTiles = device.createBuffer(() -> "Far view tree squares", usage, (long) Math.max(1, slots) * 16);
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
		bandMask = RenderSystem.getDevice().createBuffer(() -> "Far view band mask", GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST, Math.max(4, offset));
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
		final GpuBuffer tiles, water;
		/** The pages of faces ({@link #PAGE} faces each, 16 bytes a face), and what is free in each. */
		final java.util.List<GpuBuffer> faces = new java.util.ArrayList<>();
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
			int usage = GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST;
			var device = RenderSystem.getDevice();
			tiles = device.createBuffer(() -> "Far view band tiles " + band.scale, usage, (long) slots * 16);
			water = device.createBuffer(() -> "Far view band water " + band.scale, usage, (long) slots * FarBand.TILE * FarBand.TILE * 4);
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
				RenderSystem.getDevice().createCommandEncoder().writeToBuffer(water.slice((long) slot * w.capacity(), w.capacity()), w);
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
					// the 14 bits left (16,384: the ring's window a side up to 128 tiles; in 12, a band of
					// 2048 blocks, 84 a side, had its far tiles drawn over its near ones and holes where
					// they belonged).
					int q = f[4 * k];
					b.putInt(q & 63 | (q >> 7 & 63) << 6 | (q >> 14 & 7) << 12 | (q >> 17 & 7) << 15 | slot << 18).putInt(f[4 * k + 1]).putInt(f[4 * k + 2]).putInt(f[4 * k + 3]);
				}
				b.flip();
				RenderSystem.getDevice().createCommandEncoder().writeToBuffer(faces.get(at / PAGE).slice((long) (at % PAGE) * 16, (long) n * 16), b);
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
			faces.add(RenderSystem.getDevice().createBuffer(() -> "Far view band " + band.scale + " page " + p, GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST, (long) PAGE * 16));
			rooms.add(new Spans(PAGE));
			return p * PAGE + rooms.get(p).take(n);
		}

		/** Frees the ring's buffers. */
		void close() {
			for (GpuBuffer f : faces) {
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
			CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
			encoder.writeToBuffer(heights.slice(offset, size), h);
			encoder.writeToBuffer(crowns.slice(offset, size), w);
			encoder.writeToBuffer(ground.slice(offset, size), g);
			encoder.writeToBuffer(canopy.slice(offset, size), c);
			encoder.writeToBuffer(samples.slice(offset, size), s);
			encoder.writeToBuffer(rock.slice(offset, size), r);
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
			CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
			encoder.writeToBuffer(treeGeometry.slice(first * FarTrees.GEOMETRY_FLOATS * 4, g.remaining()), g);
			encoder.writeToBuffer(treeColors.slice(first * 2 * 4, c.remaining()), c);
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
			RenderSystem.getDevice().createCommandEncoder().writeToBuffer(sprites.slice(0, (long) count * 16), b);
		} finally {
			MemoryUtil.memFree(b);
		}
		spritesUploaded = count;
	}

	/**
	 * Draws the levels into the game's target, round a camera at cam, but where the game has its
	 * own chunks: the mask, side by side chunks (1 for each the game draws) from chunk (maskX, maskZ).
	 */
	void draw(RenderTarget target, Vec3 cam, FrustumIntersection frustum, FarSampler sampler, FarTrees trees, FarRings band, float[] sun, ByteBuffer mask, int side, int maskX, int maskZ, float own) {
		boolean any = false;
		for (int l = 0; l < levels; l++) {
			any |= sampler.ready[l] != 0;
		}
		if (!any) {
			return;
		}
		uploadSprites(sampler.colors);
		RenderSystem.getDevice().createCommandEncoder().writeToBuffer(chunks.slice(0, (long) side * side), mask);
		int bx = (int) Math.floor(cam.x), bz = (int) Math.floor(cam.z);
		try (GpuBufferSlice.MappedView view = info.currentBuffer().map(false, true)) {
			Std140Builder b = Std140Builder.intoBuffer(view.data());
			for (int l = 0; l < MAX_LEVELS; l++) {
				if (l < levels) {
					// The window's first sample, at the middle of its cell.
					int s = sampler.spacing(l);
					b.putVec4((float) ((double) sampler.windowX[l] * T * s + s / 2.0 - cam.x), (float) ((double) sampler.windowZ[l] * T * s + s / 2.0 - cam.z), s, 0.0F);
				} else {
					b.putVec4(0.0F, 0.0F, 1.0F, 0.0F);
				}
			}
			for (int l = 0; l < MAX_LEVELS; l++) {
				if (l < levels) {
					long r = sampler.ready[l];
					b.putIVec4((int) r, (int) (r >>> 32), Math.floorMod(sampler.windowX[l], FarSampler.TILES), Math.floorMod(sampler.windowZ[l], FarSampler.TILES));
				} else {
					b.putIVec4(0, 0, 0, 0);
				}
			}
			b.putVec4(N, levels, T, (float) cam.y);
			b.putVec4((float) (maskX * 16.0 - cam.x), (float) (maskZ * 16.0 - cam.z), side, trees == null ? 0.0F : trees.radius);
			b.putIVec4(bx, bz, 0, 0);
			b.putVec4((float) (cam.x - bx), (float) (cam.z - bz), 0.0F, 0.0F);
			b.putVec4(sun[0], sun[1], sun[2], sun[3]);
			for (int r = 0; r < FarRings.MAX_RINGS; r++) {
				if (r < rings.length) {
					FarBand ring = rings[r].band;
					b.putIVec4(ring.windowX, ring.windowZ, ring.side, rings[r].maskOffset);
				} else {
					b.putIVec4(0, 0, 0, 0);
				}
			}
			for (int r = 0; r < FarRings.MAX_RINGS; r++) {
				if (r < rings.length) {
					FarBand ring = rings[r].band;
					b.putVec4(ring.tileBlocks, fadeFrom(ring), ring.outer, 0.0F);
				} else {
					b.putVec4(1.0F, 0.0F, 0.0F, 0.0F);
				}
			}
			b.putIVec4(rings.length, Boolean.getBoolean("sprezfarview.debugTint") ? 2 : 0, Minecraft.getInstance().level.getSeaLevel(), 0);
		}
		// Before the pass: nothing is written while one is open.
		int[] treeQuads = trees == null ? null : placeTrees(cam, frustum, trees);
		int bandMost = placeBand(cam, frustum);
		int[] tiles = groundTiles(cam, frustum, sampler, Math.min(own, (0.5F * (side - 1) - 1) * 16));
		RenderSystem.AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
		// For the terrain, the trees and the band, before the pass (a longer one is written).
		indices.requestIndexCount(6 * Math.max(Math.max(T * T, FarTrees.CAPACITY * TREE_QUADS), bandMost));
		Minecraft mc = Minecraft.getInstance();
		try (RenderPass pass = RenderSystem.getDevice()
				.createCommandEncoder()
				.createRenderPass(() -> "Far view", target.getColorTextureView(), Optional.empty(), target.getDepthTextureView(), OptionalDouble.empty())) {
			RenderSystem.bindDefaultUniforms(pass);
			// Nearest first, so the depth test turns away what lies behind: the band, the trees, then the ground.
			for (int r = 0; r < rings.length && (PARTS & 1) != 0; r++) {
				if ((RINGS >> r & 1) != 0) {
					drawBand(pass, rings[r]);
				}
			}
			if (trees != null && (PARTS & 4) != 0) {
				drawTrees(pass, trees, treeQuads);
			}
			pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE));
			pass.setUniform("DynamicTransforms", RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy()));
			pass.setUniform("FarInfo", info.currentBuffer());
			pass.setUniform("FarHeight", heights);
			pass.setUniform("FarCrown", crowns);
			pass.setUniform("FarGround", ground);
			pass.setUniform("FarCanopy", canopy);
			pass.setUniform("FarSample", samples);
			pass.setUniform("FarRock", rock);
			pass.setUniform("FarSprites", sprites);
			pass.setUniform("FarChunks", chunks);
			pass.setUniform("FarBandMask", bandMask);
			pass.setUniform("Sampler0", mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView(), atlasSampler);
			pass.setUniform("Sampler2", mc.gameRenderer.lightmap(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
			pass.setVertexBuffer(0, null);
			pass.setIndexBuffer(indices.getBuffer(), indices.type());
			for (int k = 0; k < tiles[0] && (PARTS & 2) != 0; k++) {
				pass.drawIndexed(6 * T * T, 1, 0, 4 * T * T * tiles[k + 1], 0);
			}
			// Last: behind all the rest, only where nothing else is.
			if ((PARTS & 8) != 0) {
				pass.setPipeline(RenderSystem.getCompiledPipeline(FLOOR));
				pass.setUniform("DynamicTransforms", RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy()));
				pass.setUniform("FarInfo", info.currentBuffer());
				pass.setUniform("FarHeight", heights);
				pass.setUniform("FarCrown", crowns);
				pass.setUniform("FarGround", ground);
				pass.setUniform("FarCanopy", canopy);
				pass.setUniform("FarSample", samples);
				pass.setUniform("FarSprites", sprites);
				pass.setUniform("FarChunks", chunks);
				pass.setUniform("Sampler0", mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView(), atlasSampler);
				pass.setUniform("Sampler2", mc.gameRenderer.lightmap(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
				pass.setVertexBuffer(0, null);
				pass.setIndexBuffer(indices.getBuffer(), indices.type());
				pass.drawIndexed(6, 1, 0, 0, 0);
			}
		}
		info.rotate();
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
			CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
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
					encoder.writeToBuffer(ring.tiles.slice(0, (long) ring.slots * 16), tiles);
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
			encoder.writeToBuffer(bandMask.slice(0, maskSlots), mask);
		} finally {
			MemoryUtil.memFree(mask);
		}
		return most;
	}

	/** A ring of the band, a draw a tile, from its run of the ring's buffer. */
	private void drawBand(RenderPass pass, Ring ring) {
		if (ring.order[0] == 0) {
			return;
		}
		RenderSystem.AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
		Minecraft mc = Minecraft.getInstance();
		pass.setPipeline(RenderSystem.getCompiledPipeline(BAND));
		RenderSystem.bindDefaultUniforms(pass);
		pass.setUniform("DynamicTransforms", RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy()));
		pass.setUniform("FarInfo", info.currentBuffer());
		pass.setUniform("BandTiles", ring.tiles);
		pass.setUniform("BandWater", ring.water);
		pass.setUniform("FarSprites", sprites);
		pass.setUniform("FarChunks", chunks);
		pass.setUniform("FarBandMask", bandMask);
		pass.setUniform("Sampler0", mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView(), atlasSampler);
		pass.setUniform("Sampler2", mc.gameRenderer.lightmap(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
		pass.setVertexBuffer(0, null);
		pass.setIndexBuffer(indices.getBuffer(), indices.type());
		int bound = -1;
		for (int i = 0; i < ring.order[0]; i++) {
			int k = ring.order[i + 1], page = ring.start[k] / PAGE;
			if (page != bound) {
				pass.setUniform("BandFaces", ring.faces.get(page));
				bound = page;
			}
			pass.drawIndexed(6 * ring.count[k], 1, 0, ring.start[k] % PAGE * 4, 0);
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
			RenderSystem.getDevice().createCommandEncoder().writeToBuffer(treeTiles.slice(0, (long) treeSlots * 16), tiles);
		} finally {
			MemoryUtil.memFree(tiles);
		}
		return quads;
	}

	/** The trees, a draw a square, each square's trees as boxes. */
	private void drawTrees(RenderPass pass, FarTrees trees, int[] quads) {
		RenderSystem.AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
		pass.setPipeline(RenderSystem.getCompiledPipeline(TREES));
		RenderSystem.bindDefaultUniforms(pass);
		pass.setUniform("DynamicTransforms", RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy()));
		pass.setUniform("FarInfo", info.currentBuffer());
		pass.setUniform("FarTreeGeometry", treeGeometry);
		pass.setUniform("FarTreeColors", treeColors);
		pass.setUniform("FarTreeTiles", treeTiles);
		pass.setUniform("FarChunks", chunks);
		pass.setUniform("FarBandMask", bandMask);
		pass.setUniform("Sampler2", Minecraft.getInstance().gameRenderer.lightmap(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
		pass.setVertexBuffer(0, null);
		pass.setIndexBuffer(indices.getBuffer(), indices.type());
		for (int k = 0; k < treeSlots; k++) {
			if (quads[k] > 0) {
				pass.drawIndexed(6 * trees.count(k) * quads[k], 1, 0, k * FarTrees.CAPACITY * TREE_QUADS * 4, 0);
			}
		}
	}

	@Override
	public void close() {
		heights.close();
		crowns.close();
		ground.close();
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
		info.close();
		atlasSampler.close();
	}
}
