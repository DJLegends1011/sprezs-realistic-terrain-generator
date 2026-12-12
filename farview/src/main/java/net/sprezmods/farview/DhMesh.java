package net.sprezmods.farview;

import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The far view as a shader pack's far-terrain programs take it (with Iris: IrisFarPipeline):
 * Distant Horizons' vertex, 16 bytes, four a quad, made on the far view's threads from its tiles.
 * A vertex is its place from its mesh's origin (x, y, z, 16 bits each, y from the world's bottom)
 * and light (the block's and the sky's, 4 bits each); its colour (RGBA); and what it is (one of
 * {@link #MAT_LEAVES}...: Distant Horizons' numbers, which packs know), the way it faces
 * (Distant Horizons' order: down, up, north, south, west, east) and a texture (none). A quad's
 * corners go counterclockwise seen from its front.
 */
final class DhMesh {
	/** Ints a vertex takes (its 16 bytes), and a quad (its four vertices). */
	static final int VERTEX_INTS = 4, QUAD_INTS = 4 * VERTEX_INTS;
	/** A mesh's origin's y: the world's bottom. */
	static final int BOTTOM = -64;
	/**
	 * Room before a mesh's own origin (x and z): its places are unsigned, and a tree at its
	 * square's edge reaches past it. A mesh is drawn from its origin less this.
	 */
	static final int PAD = 512;
	/** What a quad is, to the pack: Distant Horizons' numbers for a block's material. */
	static final int MAT_UNKNOWN = 0, MAT_LEAVES = 1, MAT_STONE = 2, MAT_WOOD = 3, MAT_METAL = 4, MAT_DIRT = 5, MAT_LAVA = 6, MAT_DEEPSLATE = 7, MAT_SNOW = 8,
			MAT_SAND = 9, MAT_TERRACOTTA = 10, MAT_NETHER = 11, MAT_WATER = 12, MAT_GRASS = 13, MAT_ILLUMINATED = 15;
	/** The way a quad faces, in Distant Horizons' order (not FarBand's, which has up before down). */
	static final int DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;
	/** Full sky light, no block light. */
	private static final int LIGHT = 0x0F;
	/** Water's alpha (its texture's, about). */
	static final int WATER_ALPHA = 180;

	private DhMesh() {
	}

	/** What a pack takes a block for. */
	static int material(BlockState s) {
		try {
			if (s.is(Blocks.WATER)) {
				return MAT_WATER;
			}
			if (s.is(Blocks.LAVA) || s.is(Blocks.MAGMA_BLOCK)) {
				return MAT_LAVA;
			}
			if (s.is(BlockTags.LEAVES) || s.getBlock() instanceof LeavesBlock) {
				return MAT_LEAVES;
			}
			if (s.getLightEmission() > 0) {
				return MAT_ILLUMINATED;
			}
			if (s.is(BlockTags.LOGS) || s.is(BlockTags.PLANKS) || s.is(BlockTags.WOODEN_FENCES) || s.is(BlockTags.WOODEN_STAIRS) || s.is(BlockTags.WOODEN_SLABS)) {
				return MAT_WOOD;
			}
			if (s.is(Blocks.SNOW) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.POWDER_SNOW) || s.is(BlockTags.ICE)) {
				return MAT_SNOW;
			}
			if (s.is(BlockTags.SAND) || s.is(Blocks.SANDSTONE) || s.is(Blocks.RED_SANDSTONE) || s.is(Blocks.GRAVEL)) {
				return MAT_SAND;
			}
			if (s.is(BlockTags.TERRACOTTA)) {
				return MAT_TERRACOTTA;
			}
			if (s.is(Blocks.DEEPSLATE) || s.is(Blocks.COBBLED_DEEPSLATE) || s.is(Blocks.TUFF)) {
				return MAT_DEEPSLATE;
			}
			if (s.is(Blocks.GRASS_BLOCK) || s.is(BlockTags.FLOWERS) || s.is(Blocks.GRASS) || s.is(Blocks.TALL_GRASS) || s.is(Blocks.FERN) || s.is(Blocks.MOSS_BLOCK)) {
				return MAT_GRASS;
			}
			if (s.is(BlockTags.DIRT) || s.is(Blocks.MUD) || s.is(Blocks.CLAY)) {
				return MAT_DIRT;
			}
			if (s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.MINEABLE_WITH_PICKAXE)) {
				return MAT_STONE;
			}
		} catch (RuntimeException e) {
			// Tags not bound yet: unknown.
		}
		return MAT_UNKNOWN;
	}

	/** A colour (RGB) as a vertex's bytes (R, G, B, A in memory order). */
	static int rgba(int rgb, int alpha) {
		return (rgb >> 16 & 255) | (rgb >> 8 & 255) << 8 | (rgb & 255) << 16 | alpha << 24;
	}

	/** Colours multiplied, channel by channel (RGB). */
	static int times(int a, int b) {
		return ((a >> 16 & 255) * (b >> 16 & 255) / 255) << 16 | ((a >> 8 & 255) * (b >> 8 & 255) / 255) << 8 | (a & 255) * (b & 255) / 255;
	}

	/** A colour (RGB) times f, each channel kept within 0 to 255. */
	static int scaled(int rgb, float f) {
		return net.minecraft.util.Mth.clamp(Math.round((rgb >> 16 & 255) * f), 0, 255) << 16 | net.minecraft.util.Mth.clamp(Math.round((rgb >> 8 & 255) * f), 0, 255) << 8 | net.minecraft.util.Mth.clamp(Math.round((rgb & 255) * f), 0, 255);
	}

	/** Colour a mixed toward b by t (0 all a, 1 all b), channel by channel (RGB). */
	static int mix(int a, int b, float t) {
		return Math.round((a >> 16 & 255) + ((b >> 16 & 255) - (a >> 16 & 255)) * t) << 16 | Math.round((a >> 8 & 255) + ((b >> 8 & 255) - (a >> 8 & 255)) * t) << 8
				| Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
	}

	/** A leaf block's colour seen whole: its opaque pixels' average, darkened by its gaps and a little greyed. */
	static int leaves(int rgb) {
		float r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255, grey = 0.299F * r + 0.587F * g + 0.114F * b;
		return net.minecraft.util.Mth.clamp(Math.round((grey + (r - grey) * 0.9F) * 0.72F), 0, 255) << 16 | net.minecraft.util.Mth.clamp(Math.round((grey + (g - grey) * 0.9F) * 0.72F), 0, 255) << 8
				| net.minecraft.util.Mth.clamp(Math.round((grey + (b - grey) * 0.9F) * 0.72F), 0, 255);
	}

	/** Quads as they are made. */
	static final class Quads {
		/** The quads so far, QUAD_INTS ints each (with room past them), and how many there are. */
		int[] data;
		int count;

		/** Room for capacity quads (16 at least) to start with, doubled as it fills. */
		Quads(int capacity) {
			data = new int[QUAD_INTS * Math.max(16, capacity)];
		}

		/** Where in data the next quad goes (more room made if there is none), the quad counted. */
		private int next() {
			if (QUAD_INTS * (count + 1) > data.length) {
				data = java.util.Arrays.copyOf(data, data.length * 2);
			}
			return QUAD_INTS * count++;
		}

		/** A quad: its corners (x, y, z each, counterclockwise from its front), its colour (each corner's, as bytes) and what it is. */
		void add(int x0, int y0, int z0, int c0, int x1, int y1, int z1, int c1, int x2, int y2, int z2, int c2, int x3, int y3, int z3, int c3, int material, int facing) {
			int at = next(), extra = material & 255 | facing << 8;
			vertex(at, x0, y0, z0, c0, extra);
			vertex(at + VERTEX_INTS, x1, y1, z1, c1, extra);
			vertex(at + 2 * VERTEX_INTS, x2, y2, z2, c2, extra);
			vertex(at + 3 * VERTEX_INTS, x3, y3, z3, c3, extra);
		}

		/**
		 * A vertex at data[at]: its place (x and z from the mesh's origin with PAD added, y from
		 * BOTTOM, each kept within 16 bits) and its light (full sky), its colour (as bytes), and
		 * extra (what it is in the low byte, the way it faces in the next).
		 */
		private void vertex(int at, int x, int y, int z, int color, int extra) {
			data[at] = net.minecraft.util.Mth.clamp(x + PAD, 0, 0xFFFF) | net.minecraft.util.Mth.clamp(y - BOTTOM, 0, 0xFFFF) << 16;
			data[at + 1] = net.minecraft.util.Mth.clamp(z + PAD, 0, 0xFFFF) | LIGHT << 16;
			data[at + 2] = color;
			data[at + 3] = extra;
		}

		/** A box's faces but its bottom, from its least corner to its most. */
		void box(int x0, int y0, int z0, int x1, int y1, int z1, int color, int material) {
			add(x0, y1, z0, color, x0, y1, z1, color, x1, y1, z1, color, x1, y1, z0, color, material, UP);
			add(x0, y0, z0, color, x0, y1, z0, color, x1, y1, z0, color, x1, y0, z0, color, material, NORTH);
			add(x0, y0, z1, color, x1, y0, z1, color, x1, y1, z1, color, x0, y1, z1, color, material, SOUTH);
			add(x0, y0, z0, color, x0, y0, z1, color, x0, y1, z1, color, x0, y1, z0, color, material, WEST);
			add(x1, y0, z0, color, x1, y1, z0, color, x1, y1, z1, color, x1, y0, z1, color, material, EAST);
		}

		/** The quads made, in an array of just their length. */
		int[] trimmed() {
			return java.util.Arrays.copyOf(data, QUAD_INTS * count);
		}
	}

	/**
	 * A band tile's faces as quads, by chunk (4 by 4 a tile, z then x): each chunk's solid ones,
	 * then each chunk's water. {@code ranges[2k]} and {@code ranges[2k + 1]} are chunk k's solid
	 * quads' first and count, {@code ranges[32 + 2k]} and {@code ranges[33 + 2k]} its water's.
	 */
	record Band(int[] quads, int solid, int water, int[] ranges) {
	}

	/** A band tile's parts a side (chunks at a block a column). */
	static final int BAND_CHUNKS = FarBand.TILE / FarBand.PART;

	/**
	 * FarBand's faces (its Mesher's four ints each) as quads, the mesh's origin the tile's corner;
	 * a coarse tile's (scale 2) are in two-block steps, made whole blocks here.
	 */
	static Band band(int[] faces, int count, int[] floors, FarColors colors, int scale) {
		int chunks = BAND_CHUNKS * BAND_CHUNKS;
		Quads[] solids = new Quads[chunks], waters = new Quads[chunks];
		for (int k = 0; k < chunks; k++) {
			solids[k] = new Quads(count / chunks + 16);
			waters[k] = new Quads(16);
		}
		for (int f = 0; f < count; f++) {
			int q0 = faces[4 * f], q1 = faces[4 * f + 1], q2 = faces[4 * f + 2], q3 = faces[4 * f + 3];
			int x = q0 & 127, z = q0 >> 7 & 127, dir = q0 >> 14 & 7, flags = q0 >> 17 & 7;
			int y = (q1 & 4095) - 64, w = q1 >> 12 & 511, h = q1 >>> 21 & 2047;
			// Its part (a chunk at a block a column): its column's (faces are joined only within a part).
			int chunk = Math.min(BAND_CHUNKS - 1, x / FarBand.PART) + BAND_CHUNKS * Math.min(BAND_CHUNKS - 1, z / FarBand.PART);
			if (scale != 1) {
				// Across in steps of its columns; up and down in blocks.
				x *= scale;
				z *= scale;
				w *= scale;
				if (dir == FarBand.UP || dir == FarBand.DOWN) {
					h *= scale;
				}
			}
			int step = scale;
			int sprite = q2 & 0xFFFF, material = q2 >> 16 & 15, tint = q3 & 0xFFFFFF;
			boolean wet = (flags & FarBand.FLAG_WATER) != 0;
			int rgb = times(colors.spriteColor(sprite), tint);
			if (material == MAT_LEAVES) {
				// Leaves as the game draws them: their texture's gaps dark (its opaque pixels' average is far too light).
				rgb = leaves(rgb);
			}
			int color = wet ? rgba(tint, WATER_ALPHA) : rgba(rgb, 255);
			Quads out = wet ? waters[chunk] : solids[chunk];
			if (wet && dir == FarBand.UP) {
				// A floor under the water, as deep as its shallowest column, of its first column's
				// colour: the band draws none under its water (from above it isn't seen), and the
				// eye, down through the game's water near the edge of its chunks, passes under the
				// band's water past them, where the pack showed the sky (a pale line round the game's
				// chunks). Rectangles of water span columns of other depths: it stands in for them.
				int cx = q0 & 127, cz = q0 >> 7 & 127, cw = q1 >> 12 & 511, ch = q1 >>> 21 & 2047, depth = 255, under = 0;
				for (int b = cz; b < Math.min(FarBand.TILE, cz + ch); b++) {
					for (int a = cx; a < Math.min(FarBand.TILE, cx + cw); a++) {
						int c = floors[b * FarBand.TILE + a];
						if ((c >> 16 & 0xFF) < depth) {
							depth = c >> 16 & 0xFF;
							under = c;
						}
					}
				}
				int floor = rgba((under >> 11 & 31) * 255 / 31 << 16 | (under >> 5 & 63) * 255 / 63 << 8 | (under & 31) * 255 / 31, 255);
				int fy = y - Math.max(1, depth);
				solids[chunk].add(x, fy, z, floor, x, fy, z + h, floor, x + w, fy, z + h, floor, x + w, fy, z, floor, MAT_SAND, UP);
			}
			switch (dir) {
				case FarBand.UP -> out.add(x, y, z, color, x, y, z + h, color, x + w, y, z + h, color, x + w, y, z, color, wet ? MAT_WATER : material, UP);
				case FarBand.DOWN -> out.add(x, y, z, color, x + w, y, z, color, x + w, y, z + h, color, x, y, z + h, color, material, DOWN);
				case FarBand.NORTH -> out.add(x, y, z, color, x, y + h, z, color, x + w, y + h, z, color, x + w, y, z, color, material, NORTH);
				case FarBand.SOUTH -> out.add(x, y, z + step, color, x + w, y, z + step, color, x + w, y + h, z + step, color, x, y + h, z + step, color, material, SOUTH);
				case FarBand.WEST -> out.add(x, y, z, color, x, y, z + w, color, x, y + h, z + w, color, x, y + h, z, color, material, WEST);
				default -> out.add(x + step, y, z, color, x + step, y + h, z, color, x + step, y + h, z + w, color, x + step, y, z + w, color, material, EAST);
			}
		}
		int solid = 0, water = 0;
		for (int k = 0; k < chunks; k++) {
			solid += solids[k].count;
			water += waters[k].count;
		}
		int[] all = new int[QUAD_INTS * (solid + water)];
		int[] ranges = new int[4 * chunks];
		int at = 0;
		for (int k = 0; k < chunks; k++) {
			ranges[2 * k] = at;
			ranges[2 * k + 1] = solids[k].count;
			System.arraycopy(solids[k].data, 0, all, QUAD_INTS * at, QUAD_INTS * solids[k].count);
			at += solids[k].count;
		}
		for (int k = 0; k < chunks; k++) {
			ranges[2 * chunks + 2 * k] = at;
			ranges[2 * chunks + 2 * k + 1] = waters[k].count;
			System.arraycopy(waters[k].data, 0, all, QUAD_INTS * at, QUAD_INTS * waters[k].count);
			at += waters[k].count;
		}
		return new Band(all, solid, water, ranges);
	}

	/** Sub-squares a terrain tile's mesh is made in (a side), each drawn or not as finer ground covers it. */
	static final int SUBS = 8, SUB_CELLS = FarSampler.T / SUBS;

	/**
	 * A terrain tile's quads, by sub-square (z then x): each one's ground (cells, then skirts
	 * hanging from its edges to hide the cracks where it meets ground of another level), then
	 * every sub-square's water. {@code ground[2k]} and {@code ground[2k + 1]} are sub-square k's
	 * first quad and count; {@code water} likewise.
	 */
	record Terrain(int[] quads, int[] ground, int[] water) {
	}

	/**
	 * A FarSampler tile as quads (the mesh's origin the tile's corner), its cells reaching to the
	 * first samples of the tiles east, south and south-east of it (or its own edge where those
	 * aren't held yet: made again when they come). With {@code crowns}, the trees' crowns stand
	 * on the ground (past the trees drawn as things of their own).
	 */
	static Terrain terrain(FarSampler.Tile t, FarSampler.Tile east, FarSampler.Tile south, FarSampler.Tile southEast, int s, boolean crowns, FarColors colors) {
		int n = FarSampler.T, m = n + 1;
		// Each sample's surface (the floor under water), water top (or MIN), colours and what it is.
		float[] surface = new float[m * m], wet = new float[m * m];
		int[] color = new int[m * m], rock = new int[m * m], waterColor = new int[m * m], material = new int[m * m];
		for (int j = 0; j < m; j++) {
			for (int i = 0; i < m; i++) {
				FarSampler.Tile from = t;
				int si = i, sj = j;
				if (i == n && j == n && southEast != null) {
					from = southEast;
					si = 0;
					sj = 0;
				} else if (i == n && j < n && east != null) {
					from = east;
					si = 0;
				} else if (j == n && i < n && south != null) {
					from = south;
					sj = 0;
				}
				si = Math.min(si, n - 1);
				sj = Math.min(sj, n - 1);
				int k = sj * n + si, at = j * m + i;
				int info = from.info()[k];
				float h = from.heights()[k];
				int ground = times(colors.spriteColor(info & 0xFFFF), from.ground()[k]);
				rock[at] = colors.spriteColor(from.rock()[k] & 0xFFFF);
				material[at] = info >>> 25 & 15;
				if ((info & FarSampler.FLAG_WATER) != 0) {
					int depth = info >> 16 & 0xFF;
					wet[at] = h;
					surface[at] = h - Math.max(1, depth);
					waterColor[at] = from.canopy()[k] & 0xFFFFFF;
					color[at] = ground;
				} else {
					wet[at] = Float.NEGATIVE_INFINITY;
					int canopy = from.canopy()[k];
					float cover = (canopy >>> 24) / 255.0F;
					if (crowns && cover > 0) {
						surface[at] = h + from.crowns()[k];
						color[at] = mix(ground, canopy & 0xFFFFFF, Math.min(1.0F, cover * 1.4F));
						if (cover > 0.5F) {
							material[at] = MAT_LEAVES;
						}
					} else {
						surface[at] = h;
						color[at] = ground;
					}
				}
			}
		}
		Quads ground = new Quads(n * n + 4 * n * SUBS), water = new Quads(64);
		int[] groundRanges = new int[2 * SUBS * SUBS], waterRanges = new int[2 * SUBS * SUBS];
		int skirt = Math.max(4, s);
		for (int b = 0; b < SUBS; b++) {
			for (int a = 0; a < SUBS; a++) {
				int sub = b * SUBS + a;
				groundRanges[2 * sub] = ground.count;
				waterRanges[2 * sub] = water.count;
				int i0 = a * SUB_CELLS, j0 = b * SUB_CELLS;
				for (int j = j0; j < j0 + SUB_CELLS; j++) {
					for (int i = i0; i < i0 + SUB_CELLS; i++) {
						cell(i, j, m, s, surface, wet, color, rock, waterColor, material, ground, water);
					}
				}
				// Skirts down from the sub-square's edges.
				for (int k = 0; k < SUB_CELLS; k++) {
					skirtWest(i0, j0 + k, m, s, skirt, surface, color, ground);
					skirtEast(i0 + SUB_CELLS, j0 + k, m, s, skirt, surface, color, ground);
					skirtNorth(i0 + k, j0, m, s, skirt, surface, color, ground);
					skirtSouth(i0 + k, j0 + SUB_CELLS, m, s, skirt, surface, color, ground);
				}
				groundRanges[2 * sub + 1] = ground.count - groundRanges[2 * sub];
				waterRanges[2 * sub + 1] = water.count - waterRanges[2 * sub];
			}
		}
		int[] all = java.util.Arrays.copyOf(ground.data, QUAD_INTS * (ground.count + water.count));
		System.arraycopy(water.data, 0, all, QUAD_INTS * ground.count, QUAD_INTS * water.count);
		for (int k = 0; k < SUBS * SUBS; k++) {
			waterRanges[2 * k] += ground.count;
		}
		return new Terrain(all, groundRanges, waterRanges);
	}

	/** Sample i's place along a tile (from its corner: samples are at the middles of their squares). */
	private static int at(int i, int s) {
		return i * s + s / 2;
	}

	/**
	 * Cell (i, j)'s quad, its corners the samples (i, j) to (i + 1, j + 1) of m a side, s blocks
	 * apart: its ground (rock where it is steep), and the water's top over it if any corner is wet.
	 */
	private static void cell(int i, int j, int m, int s, float[] surface, float[] wet, int[] color, int[] rock, int[] waterColor, int[] material, Quads ground, Quads water) {
		int a = j * m + i, b = a + 1, c = a + m + 1, d = a + m;
		float ha = surface[a], hb = surface[b], hc = surface[c], hd = surface[d];
		// The cell's slope: steep cells are rock, facing the way they lean; the rest face up, a
		// little darker the steeper (the pack lights them as flat).
		float dx = (hb - ha + hc - hd) / (2.0F * s), dz = (hd - ha + hc - hb) / (2.0F * s);
		float up = (float) (1.0 / Math.sqrt(dx * dx + dz * dz + 1.0));
		int facing = UP, mat;
		int ca, cb, cc, cd;
		if (up < 0.6F) {
			facing = Math.abs(dx) > Math.abs(dz) ? (dx < 0 ? EAST : WEST) : (dz < 0 ? SOUTH : NORTH);
			ca = rgba(rock[a], 255);
			cb = rgba(rock[b], 255);
			cc = rgba(rock[c], 255);
			cd = rgba(rock[d], 255);
			mat = MAT_STONE;
		} else {
			float shade = 0.8F + 0.2F * up * up;
			ca = rgba(scaled(color[a], shade), 255);
			cb = rgba(scaled(color[b], shade), 255);
			cc = rgba(scaled(color[c], shade), 255);
			cd = rgba(scaled(color[d], shade), 255);
			mat = material[a];
		}
		int xa = at(i, s), xb = at(i + 1, s), za = at(j, s), zb = at(j + 1, s);
		ground.add(xa, Math.round(ha), za, ca, xa, Math.round(hd), zb, cd, xb, Math.round(hc), zb, cc, xb, Math.round(hb), za, cb, mat, facing);
		float top = Math.max(Math.max(wet[a], wet[b]), Math.max(wet[c], wet[d]));
		if (top != Float.NEGATIVE_INFINITY) {
			int y = Math.round(top);
			int w = rgba(waterColor[wet[a] == Float.NEGATIVE_INFINITY ? (wet[b] != Float.NEGATIVE_INFINITY ? b : wet[c] != Float.NEGATIVE_INFINITY ? c : d) : a], WATER_ALPHA);
			water.add(xa, y, za, w, xa, y, zb, w, xb, y, zb, w, xb, y, za, w, MAT_WATER, UP);
		}
	}

	/**
	 * A skirt facing west under the edge from sample (i, j) to (i, j + 1): from the ground there
	 * down to skirt blocks below the lower of the two, its colour the ground's darkened.
	 */
	private static void skirtWest(int i, int j, int m, int s, int skirt, float[] surface, int[] color, Quads out) {
		int a = j * m + i, b = a + m;
		int x = at(i, s), z0 = at(j, s), z1 = at(j + 1, s);
		int y0 = Math.round(surface[a]), y1 = Math.round(surface[b]), low = Math.min(y0, y1) - skirt;
		int ca = rgba(scaled(color[a], 0.7F), 255), cb = rgba(scaled(color[b], 0.7F), 255);
		out.add(x, low, z0, ca, x, low, z1, cb, x, y1, z1, cb, x, y0, z0, ca, MAT_DIRT, WEST);
	}

	/** The same facing east. */
	private static void skirtEast(int i, int j, int m, int s, int skirt, float[] surface, int[] color, Quads out) {
		int a = j * m + i, b = a + m;
		int x = at(i, s), z0 = at(j, s), z1 = at(j + 1, s);
		int y0 = Math.round(surface[a]), y1 = Math.round(surface[b]), low = Math.min(y0, y1) - skirt;
		int ca = rgba(scaled(color[a], 0.7F), 255), cb = rgba(scaled(color[b], 0.7F), 255);
		out.add(x, low, z0, ca, x, y0, z0, ca, x, y1, z1, cb, x, low, z1, cb, MAT_DIRT, EAST);
	}

	/** A skirt facing north under the edge from sample (i, j) to (i + 1, j), as skirtWest's. */
	private static void skirtNorth(int i, int j, int m, int s, int skirt, float[] surface, int[] color, Quads out) {
		int a = j * m + i, b = a + 1;
		int z = at(j, s), x0 = at(i, s), x1 = at(i + 1, s);
		int y0 = Math.round(surface[a]), y1 = Math.round(surface[b]), low = Math.min(y0, y1) - skirt;
		int ca = rgba(scaled(color[a], 0.7F), 255), cb = rgba(scaled(color[b], 0.7F), 255);
		out.add(x0, low, z, ca, x0, y0, z, ca, x1, y1, z, cb, x1, low, z, cb, MAT_DIRT, NORTH);
	}

	/** The same facing south. */
	private static void skirtSouth(int i, int j, int m, int s, int skirt, float[] surface, int[] color, Quads out) {
		int a = j * m + i, b = a + 1;
		int z = at(j, s), x0 = at(i, s), x1 = at(i + 1, s);
		int y0 = Math.round(surface[a]), y1 = Math.round(surface[b]), low = Math.min(y0, y1) - skirt;
		int ca = rgba(scaled(color[a], 0.7F), 255), cb = rgba(scaled(color[b], 0.7F), 255);
		out.add(x0, low, z, ca, x1, low, z, cb, x1, y1, z, cb, x0, y0, z, ca, MAT_DIRT, SOUTH);
	}

	/** Sub-squares a square of trees is made in (a side): the band's tiles, which hide them where they are drawn. */
	static final int TREE_SUBS = FarTrees.TILE / FarBand.TILE;

	/** A square of trees as quads (the mesh's origin the square's corner), by sub-square: {@code ranges[2k]}, {@code ranges[2k + 1]}. */
	record Trees(int[] quads, int[] ranges) {
	}

	/**
	 * FarTrees' trees as boxes, as its shader makes them (FarTrees' QUADS): a trunk and a crown
	 * in one to three boxes by its form; from afar ({@code simple}), the crown alone.
	 */
	static Trees trees(FarTrees.Tile t, boolean simple) {
		int n = t.count(), subs = TREE_SUBS * TREE_SUBS;
		int[][] bySub = new int[subs][];
		int[] counts = new int[subs];
		for (int i = 0; i < n; i++) {
			float[] g = t.geometry();
			int b = i * FarTrees.GEOMETRY_FLOATS;
			int sx = net.minecraft.util.Mth.clamp((int) (g[b] / FarBand.TILE), 0, TREE_SUBS - 1), sz = net.minecraft.util.Mth.clamp((int) (g[b + 2] / FarBand.TILE), 0, TREE_SUBS - 1);
			int k = sz * TREE_SUBS + sx;
			if (bySub[k] == null) {
				bySub[k] = new int[16];
			} else if (counts[k] == bySub[k].length) {
				bySub[k] = java.util.Arrays.copyOf(bySub[k], counts[k] * 2);
			}
			bySub[k][counts[k]++] = i;
		}
		Quads out = new Quads(n * (simple ? 5 : 15));
		int[] ranges = new int[2 * subs];
		for (int k = 0; k < subs; k++) {
			ranges[2 * k] = out.count;
			for (int c = 0; c < counts[k]; c++) {
				tree(t, bySub[k][c], simple, out);
			}
			ranges[2 * k + 1] = out.count - ranges[2 * k];
		}
		return new Trees(out.trimmed(), ranges);
	}

	/**
	 * Tree i of the square as boxes. A dead tree or a cactus is its trunk alone (from afar, only
	 * one over 6 blocks tall). Any other, from afar, is one box of crown; near, a trunk from 2
	 * blocks under its foot and its crown over it: a conifer's three boxes narrowing upward, a
	 * palm's one at its top, the rest's two.
	 */
	private static void tree(FarTrees.Tile t, int i, boolean simple, Quads out) {
		float[] g = t.geometry();
		int b = i * FarTrees.GEOMETRY_FLOATS;
		float fx = g[b], fy = g[b + 1], fz = g[b + 2], h = g[b + 3], base = g[b + 4], radius = Math.max(g[b + 5], 0.5F);
		int form = (int) g[b + 6];
		boolean dead = form >= 8;
		form &= 7;
		int leaves = rgba(t.colors()[2 * i], 255), wood = rgba(t.colors()[2 * i + 1], 255);
		float crown = Math.max(h - base, 1.0F);
		if (dead || form == 2) {
			if (!simple || h > 6) {
				column(out, fx, fy - 2, fz, 0.5F, fy + h, wood, MAT_WOOD);
			}
			return;
		}
		if (simple) {
			float r = form == 1 ? 0.7F * radius : radius;
			float bottom = form == 3 ? h - Math.max(1.5F, 0.2F * h) : base;
			column(out, fx, fy + bottom, fz, r, fy + h, leaves, MAT_LEAVES);
			return;
		}
		float trunkTop = form == 3 ? h : base + 0.3F * crown;
		column(out, fx, fy - 2, fz, h > 18 ? 1.0F : 0.5F, fy + trunkTop, wood, MAT_WOOD);
		if (form == 1) {
			column(out, fx, fy + base, fz, radius, fy + base + 0.45F * crown, leaves, MAT_LEAVES);
			column(out, fx, fy + base + 0.35F * crown, fz, 0.65F * radius, fy + base + 0.75F * crown, leaves, MAT_LEAVES);
			column(out, fx, fy + base + 0.65F * crown, fz, 0.3F * radius + 0.5F, fy + h, leaves, MAT_LEAVES);
		} else if (form == 3) {
			column(out, fx, fy + h - Math.max(1.5F, 0.15F * h), fz, radius, fy + h, leaves, MAT_LEAVES);
		} else {
			column(out, fx, fy + base, fz, radius, fy + base + 0.7F * crown, leaves, MAT_LEAVES);
			column(out, fx, fy + base + 0.5F * crown, fz, 0.65F * radius, fy + h, leaves, MAT_LEAVES);
		}
	}

	/** A box round (x, z), r out each way (at least half a block), from y0 to y1, on whole blocks. */
	private static void column(Quads out, float x, float y0, float z, float r, float y1, int color, int material) {
		int x0 = (int) Math.floor(x - Math.max(r, 0.5F)), x1 = Math.max(x0 + 1, (int) Math.ceil(x + Math.max(r, 0.5F)));
		int z0 = (int) Math.floor(z - Math.max(r, 0.5F)), z1 = Math.max(z0 + 1, (int) Math.ceil(z + Math.max(r, 0.5F)));
		int b = Math.round(y0), top = Math.max(b + 1, Math.round(y1));
		out.box(x0, b, z0, x1, top, z1, color, material);
	}
}
