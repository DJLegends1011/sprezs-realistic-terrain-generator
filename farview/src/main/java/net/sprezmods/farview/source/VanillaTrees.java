package net.sprezmods.farview.source;

import java.util.List;

import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.sprezmods.farview.api.FarColumns;
import net.sprezmods.farview.api.FarSource;

/**
 * Trees for a vanilla world's far view (VanillaSource), where the game's own stand only in chunks
 * made in full: by biome, its own kinds of tree, about as many as its features place a chunk and
 * about as tall, each on a 4-block grid of the world (a cell holds one tree or none, at a place in
 * it and of a height the world's seed and the cell give), so every part of the far view (the
 * band's blocks, the coarser rings' crowns, the levels' canopy, the trees as boxes) agrees.
 */
final class VanillaTrees {
	private VanillaTrees() {
	}

	/** Blocks a side of the grid's cells. */
	static final int GRID = 4;

	/**
	 * A biome's trees: how many a chunk (the game's own counts, about), their height, crown
	 * radius, form (FarTrees': 0 broadleaf, 1 conifer), how much of the tree the crown is, and
	 * their leaves and wood (and a second kind, a share of them: a forest's birches).
	 */
	record Kind(float perChunk, int low, int high, float radius, int form, float crown, BlockState leaves, BlockState log, BlockState leaves2, BlockState log2, float share2) {
		/** One kind of tree only (no second): leaves and log as their blocks' default states. */
		Kind(float perChunk, int low, int high, float radius, int form, float crown, Block leaves, Block log) {
			this(perChunk, low, high, radius, form, crown, leaves.defaultBlockState(), log.defaultBlockState(), leaves.defaultBlockState(), log.defaultBlockState(), 0);
		}

		/** The same with a second kind of tree (leaves2, log2) for share2 of them (0 to 1). */
		Kind with(Block leaves2, Block log2, float share2) {
			return new Kind(perChunk, low, high, radius, form, crown, leaves, log, leaves2.defaultBlockState(), log2.defaultBlockState(), share2);
		}

		/** The chance a grid cell holds one. */
		float chance() {
			return Math.min(0.9F, perChunk * GRID * GRID / 256.0F);
		}

		/** The share of the ground its crowns cover (overlapping as they fall). */
		float cover() {
			return (float) (1 - Math.exp(-perChunk / 256.0 * Math.PI * radius * radius));
		}
	}

	/** No trees: a biome that has none (none a chunk, so no cell holds one and no column a crown). */
	static final Kind NONE = new Kind(0, 0, 0, 0, 0, 0, Blocks.OAK_LEAVES, Blocks.OAK_LOG);

	/** A biome's kind of tree: by name for the game's own, else by its tags (a data pack's forest), else none. */
	static Kind kind(Holder<Biome> biome) {
		String name = biome.unwrapKey().map(k -> k.identifier().getPath()).orElse("");
		Kind k = switch (name) {
			case "forest" -> new Kind(10, 5, 7, 2.5F, 0, 0.55F, Blocks.OAK_LEAVES, Blocks.OAK_LOG).with(Blocks.BIRCH_LEAVES, Blocks.BIRCH_LOG, 0.2F);
			case "flower_forest" -> new Kind(6, 5, 7, 2.5F, 0, 0.55F, Blocks.OAK_LEAVES, Blocks.OAK_LOG).with(Blocks.BIRCH_LEAVES, Blocks.BIRCH_LOG, 0.3F);
			case "birch_forest" -> new Kind(10, 5, 7, 2.0F, 0, 0.5F, Blocks.BIRCH_LEAVES, Blocks.BIRCH_LOG);
			case "old_growth_birch_forest" -> new Kind(10, 9, 14, 2.5F, 0, 0.45F, Blocks.BIRCH_LEAVES, Blocks.BIRCH_LOG);
			case "dark_forest" -> new Kind(16, 6, 9, 3.5F, 0, 0.5F, Blocks.DARK_OAK_LEAVES, Blocks.DARK_OAK_LOG);
			case "pale_garden" -> new Kind(14, 6, 9, 3.5F, 0, 0.5F, Blocks.PALE_OAK_LEAVES, Blocks.PALE_OAK_LOG);
			case "taiga", "snowy_taiga" -> new Kind(10, 7, 12, 2.0F, 1, 0.75F, Blocks.SPRUCE_LEAVES, Blocks.SPRUCE_LOG);
			case "old_growth_pine_taiga" -> new Kind(10, 15, 25, 2.5F, 1, 0.45F, Blocks.SPRUCE_LEAVES, Blocks.SPRUCE_LOG);
			case "old_growth_spruce_taiga" -> new Kind(10, 15, 30, 2.5F, 1, 0.7F, Blocks.SPRUCE_LEAVES, Blocks.SPRUCE_LOG);
			case "grove" -> new Kind(8, 7, 12, 2.0F, 1, 0.75F, Blocks.SPRUCE_LEAVES, Blocks.SPRUCE_LOG);
			case "windswept_forest" -> new Kind(4, 6, 10, 2.0F, 1, 0.7F, Blocks.SPRUCE_LEAVES, Blocks.SPRUCE_LOG).with(Blocks.OAK_LEAVES, Blocks.OAK_LOG, 0.4F);
			case "windswept_hills", "windswept_gravelly_hills" -> new Kind(0.3F, 6, 10, 2.0F, 1, 0.7F, Blocks.SPRUCE_LEAVES, Blocks.SPRUCE_LOG).with(Blocks.OAK_LEAVES, Blocks.OAK_LOG, 0.5F);
			case "jungle" -> new Kind(25, 8, 24, 3.0F, 0, 0.4F, Blocks.JUNGLE_LEAVES, Blocks.JUNGLE_LOG).with(Blocks.OAK_LEAVES, Blocks.OAK_LOG, 0.2F);
			case "bamboo_jungle" -> new Kind(12, 8, 20, 3.0F, 0, 0.4F, Blocks.JUNGLE_LEAVES, Blocks.JUNGLE_LOG);
			case "sparse_jungle" -> new Kind(3, 6, 12, 3.0F, 0, 0.45F, Blocks.JUNGLE_LEAVES, Blocks.JUNGLE_LOG);
			case "savanna" -> new Kind(1.2F, 5, 8, 3.0F, 0, 0.3F, Blocks.ACACIA_LEAVES, Blocks.ACACIA_LOG);
			case "savanna_plateau", "windswept_savanna" -> new Kind(2, 5, 8, 3.0F, 0, 0.3F, Blocks.ACACIA_LEAVES, Blocks.ACACIA_LOG);
			case "plains", "sunflower_plains" -> new Kind(0.05F, 5, 7, 2.5F, 0, 0.55F, Blocks.OAK_LEAVES, Blocks.OAK_LOG);
			case "meadow" -> new Kind(0.1F, 5, 7, 2.5F, 0, 0.55F, Blocks.OAK_LEAVES, Blocks.OAK_LOG).with(Blocks.BIRCH_LEAVES, Blocks.BIRCH_LOG, 0.5F);
			case "cherry_grove" -> new Kind(6, 6, 9, 3.0F, 0, 0.5F, Blocks.CHERRY_LEAVES, Blocks.CHERRY_LOG);
			case "swamp" -> new Kind(2, 5, 8, 3.0F, 0, 0.55F, Blocks.OAK_LEAVES, Blocks.OAK_LOG);
			case "mangrove_swamp" -> new Kind(20, 6, 10, 3.0F, 0, 0.55F, Blocks.MANGROVE_LEAVES, Blocks.MANGROVE_LOG);
			case "wooded_badlands" -> new Kind(5, 5, 7, 2.5F, 0, 0.55F, Blocks.OAK_LEAVES, Blocks.OAK_LOG);
			case "snowy_plains" -> new Kind(0.1F, 7, 12, 2.0F, 1, 0.75F, Blocks.SPRUCE_LEAVES, Blocks.SPRUCE_LOG);
			default -> null;
		};
		if (k != null) {
			return k;
		}
		if (biome.is(BiomeTags.IS_JUNGLE)) {
			return new Kind(15, 8, 18, 3.0F, 0, 0.4F, Blocks.JUNGLE_LEAVES, Blocks.JUNGLE_LOG);
		}
		if (biome.is(BiomeTags.IS_TAIGA)) {
			return new Kind(8, 7, 12, 2.0F, 1, 0.75F, Blocks.SPRUCE_LEAVES, Blocks.SPRUCE_LOG);
		}
		if (biome.is(BiomeTags.IS_FOREST)) {
			return new Kind(8, 5, 7, 2.5F, 0, 0.55F, Blocks.OAK_LEAVES, Blocks.OAK_LOG);
		}
		if (biome.is(BiomeTags.IS_SAVANNA)) {
			return new Kind(1.5F, 5, 8, 3.0F, 0, 0.3F, Blocks.ACACIA_LEAVES, Blocks.ACACIA_LOG);
		}
		return NONE;
	}

	/** A number from 0 to 1 for the world's seed, a place and a salt, the same each time. */
	static float hash(long seed, int x, int z, int salt) {
		long h = seed ^ (long) x * 0x9E3779B97F4A7C15L ^ (long) z * 0xC2B2AE3D27D4EB4FL ^ (long) salt * 0x165667B19E3779F9L;
		h = (h ^ h >>> 30) * 0xBF58476D1CE4E5B9L;
		h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
		h ^= h >>> 31;
		return (h >>> 40) / (float) (1L << 24);
	}

	/** Cell (cx, cz)'s tree: its place (x, z), height, and whether it is the second kind; null for none. */
	private static int[] tree(long seed, int cx, int cz, Kind kind) {
		if (kind.perChunk <= 0 || hash(seed, cx, cz, 1) >= kind.chance()) {
			return null;
		}
		int x = cx * GRID + (int) (hash(seed, cx, cz, 2) * GRID), z = cz * GRID + (int) (hash(seed, cx, cz, 3) * GRID);
		int h = kind.low + (int) (hash(seed, cx, cz, 4) * (kind.high - kind.low + 1));
		return new int[] { x, z, h, hash(seed, cx, cz, 5) < kind.share2 ? 1 : 0 };
	}

	/**
	 * Columns a stride or more across: each covered by a crown or not, as much of the ground as the
	 * biome's crowns cover, its top as high as its trees, from the crown's foot; and up to four
	 * blocks a column, a trunk under some (as SRTG's continents have them).
	 */
	static void crowns(int[] out, int n, int sx, int sz, int stride, int[] ground, int[] biome, Kind[] kinds, int sea, long seed) {
		for (int j = 0; j < n; j++) {
			for (int i = 0; i < n; i++) {
				int k = j * n + i, o = k * FarColumns.INTS, x = sx + i * stride, z = sz + j * stride;
				Kind kind = kinds[biome[k]];
				if (kind.perChunk <= 0 || ground[k] < sea || hash(seed, x, z, 11) >= kind.cover()) {
					continue;
				}
				int h = kind.low + (int) (hash(seed, x, z, 12) * (kind.high - kind.low + 1));
				int top = ground[k] + h, depth = Math.max(2, Math.round(h * kind.crown));
				boolean second = hash(seed, x, z, 13) < kind.share2;
				out[o + 9] = top - depth;
				out[o + 10] = top;
				out[o + 11] = Block.getId(second ? kind.leaves2 : kind.leaves);
				if (stride <= 4 && hash(seed, x, z, 14) < kind.perChunk * stride * stride / 256.0F / kind.cover()) {
					out[o + 12] = Block.getId(second ? kind.log2 : kind.log);
					out[o + 13] = ground[k];
				}
			}
		}
	}

	/**
	 * A block a column (n x n from (x0, z0)): each tree of the cells round them as the blocks it
	 * is made of, its trunk and its crown (a broadleaf's a rounded mass, a conifer's a cone), as runs
	 * up each column over its ground (wood through leaves). Returns how many runs.
	 */
	static int blocks(int[] out, int n, int x0, int z0, int[] ground, int[] biome, Kind[] kinds, int sea, long seed, List<int[]> runs) {
		int reach = 4;
		// Each column's blocks over its ground, as they are laid (0 none, else state + 1), up to 40 high.
		int up = 40;
		int[][] cells = new int[n * n][];
		int cx0 = Math.floorDiv(x0 - reach, GRID), cx1 = Math.floorDiv(x0 + n + reach, GRID), cz0 = Math.floorDiv(z0 - reach, GRID), cz1 = Math.floorDiv(z0 + n + reach, GRID);
		for (int cz = cz0; cz <= cz1; cz++) {
			for (int cx = cx0; cx <= cx1; cx++) {
				// Its biome and ground: the column's it stands in (or the nearest of the tile's).
				int ci = Math.clamp(cx * GRID + GRID / 2 - x0, 0, n - 1), cj = Math.clamp(cz * GRID + GRID / 2 - z0, 0, n - 1);
				Kind kind = kinds[biome[cj * n + ci]];
				int[] t = tree(seed, cx, cz, kind);
				if (t == null) {
					continue;
				}
				int ti = Math.clamp(t[0] - x0, 0, n - 1), tj = Math.clamp(t[1] - z0, 0, n - 1);
				int foot = ground[tj * n + ti];
				if (foot < sea) {
					continue;
				}
				int h = t[2], top = foot + h, depth = Math.max(2, Math.round(h * kind.crown));
				int leaves = Block.getId(t[3] != 0 ? kind.leaves2 : kind.leaves) + 1, wood = Block.getId(t[3] != 0 ? kind.log2 : kind.log) + 1;
				float r = kind.radius;
				int ri = (int) Math.ceil(r);
				for (int dz = -ri; dz <= ri; dz++) {
					for (int dx = -ri; dx <= ri; dx++) {
						int i = t[0] + dx - x0, j = t[1] + dz - z0;
						if (i < 0 || j < 0 || i >= n || j >= n) {
							continue;
						}
						float d = (float) Math.sqrt(dx * dx + dz * dz);
						if (d > r + 0.3F) {
							continue;
						}
						int from, to;
						if (kind.form == 1) {
							// A cone: as wide as the crown at its foot, to a point at the top.
							from = top - depth;
							to = top - Math.round(d / (r + 0.3F) * depth);
						} else {
							// A rounded mass, flatter for a shallow crown (an acacia's).
							float middle = top - depth * 0.45F, halfHeight = Math.max(1.0F, depth * 0.55F);
							float span = halfHeight * (float) Math.sqrt(Math.max(0, 1 - (d / (r + 0.3F)) * (d / (r + 0.3F))));
							from = Math.round(middle - span);
							to = Math.round(middle + span) + 1;
						}
						lay(cells, n, i, j, ground[j * n + i], up, Math.max(from, ground[j * n + i]), Math.min(to, top + 1), leaves, false);
					}
				}
				if (t[0] >= x0 && t[1] >= z0 && t[0] < x0 + n && t[1] < z0 + n) {
					lay(cells, n, t[0] - x0, t[1] - z0, foot, up, foot, top, wood, true);
				}
			}
		}
		int count = 0;
		for (int k = 0; k < n * n; k++) {
			int o = k * FarColumns.INTS;
			out[o + 14] = count;
			int[] c = cells[k];
			if (c == null) {
				continue;
			}
			int g = ground[k];
			for (int y = 0; y < up; ) {
				if (c[y] == 0) {
					y++;
					continue;
				}
				int s = c[y], y1 = y + 1;
				while (y1 < up && c[y1] == s) {
					y1++;
				}
				runs.add(new int[] { g + y, g + y1, s - 1 });
				count++;
				y = y1;
			}
			out[o + 15] = count - out[o + 14];
		}
		return count;
	}

	/** Lays a state (+ 1) from y0 to y1 in column (i, j) over its ground g: wood over anything, leaves only where nothing is. */
	private static void lay(int[][] cells, int n, int i, int j, int g, int up, int y0, int y1, int state, boolean wood) {
		int k = j * n + i;
		for (int y = Math.max(y0, g); y < Math.min(y1, g + up); y++) {
			if (cells[k] == null) {
				cells[k] = new int[up];
			}
			if (wood || cells[k][y - g] == 0) {
				cells[k][y - g] = state;
			}
		}
	}

	/** The trees as things of their own (FarTrees), n x n cells of the grid from (x0, z0) (stride the grid's). */
	static int[] list(int x0, int z0, int n, int stride, int[] ground, int[] biome, Kind[] kinds, int sea, long seed) {
		int w = FarSource.TREE_INTS;
		int[] out = new int[n * n * w];
		int count = 0;
		for (int j = 0; j < n; j++) {
			for (int i = 0; i < n; i++) {
				int k = j * n + i;
				Kind kind = kinds[biome[k]];
				int cx = Math.floorDiv(x0 + i * stride, GRID), cz = Math.floorDiv(z0 + j * stride, GRID);
				int[] t = tree(seed, cx, cz, kind);
				if (t == null || ground[k] < sea) {
					continue;
				}
				int h = t[2], depth = Math.max(2, Math.round(h * kind.crown));
				int o = count++ * w;
				out[o] = t[0];
				out[o + 1] = ground[k];
				out[o + 2] = t[1];
				out[o + 3] = h * 10;
				out[o + 4] = (h - depth) * 10;
				out[o + 5] = Math.round(kind.radius * 10);
				out[o + 6] = kind.form;
				out[o + 7] = Block.getId(t[3] != 0 ? kind.leaves2 : kind.leaves);
				out[o + 8] = Block.getId(t[3] != 0 ? kind.log2 : kind.log);
				out[o + 9] = 0;
			}
		}
		return java.util.Arrays.copyOf(out, count * w);
	}
}
