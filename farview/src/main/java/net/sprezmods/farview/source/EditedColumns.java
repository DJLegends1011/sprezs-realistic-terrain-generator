package net.sprezmods.farview.source;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import java.util.function.ToIntFunction;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.sprezmods.farview.api.FarColumns;

/**
 * A chunk as it stands (players' building, digging, felling) as the far view's columns, a block a
 * column, for those the generator's no longer match: the ground (the topmost solid that reaches
 * down through where the generator has its ground, its top, the soil and rock under it), water
 * and ice over it, a layer or snow on it, and everything over that as runs (trees, buildings,
 * bridges), a run a stretch of one block. The generator's columns there are the guide to where
 * the ground is, and give the biome.
 */
public final class EditedColumns {
	private EditedColumns() {
	}

	/** Runs a column keeps at most. */
	private static final int MAX_RUNS = 48;

	/**
	 * A chunk's columns (16 x 16, z then x, {@link FarColumns#INTS} each) and their runs (3 ints
	 * each), and which of them differ from the generator's (a bit each, column z * 16 + x; null
	 * where that isn't known, a server's player's, and all count): the rest are the generator's
	 * own (convert).
	 */
	public record Edit(int[] columns, int[] runs, long[] changed) {
		/** Columns of which it isn't known which differ: all count as if they did. */
		public Edit(int[] columns, int[] runs) {
			this(columns, runs, null);
		}

		/** Whether column k (z * 16 + x) differs from the generator's (or that isn't known). */
		public boolean changed(int k) {
			return changed == null || (changed[k >> 6] >>> (k & 63) & 1) != 0;
		}
	}

	/** How many of a chunk's columns must reach a height for its {@link Summary} to stand that high: two blocks across. */
	static final int SUMMARY_COLUMNS = 4;

	/**
	 * What a changed chunk's building comes to from afar, for the far view's widest columns
	 * (EditedSource, past {@link EditedSource#WIDEST} blocks a column), where a column stands for
	 * whole chunks (2 x 2 of them at 32 blocks, 16 x 16 at 256) and nothing finer than a chunk can be
	 * told apart: how high it stands (top: the highest y that {@link #SUMMARY_COLUMNS} of its raised
	 * columns reach, its ground if fewer are raised, so a pole, a flag or a door raises no column that
	 * wide while a tower two blocks across does: a tower a block across is a tenth of a pixel wide 5
	 * km off, and as a column 64 blocks wide would be a hill), over what ground (the generator's under it, on average: a house
	 * on a hill raises a wide column by the house, not the hill the column's middle may miss), over
	 * how many of its 256 columns (cover: those two blocks and more over the generator's ground and
	 * buildings), and what it is made of as seen from afar: the block most of its raised columns are
	 * topped with, and the one most of their height is (a wide column's top and sides). States
	 * numbered as the source over it numbers them (-1 none). A chunk only dug or felled has no
	 * cover, and nothing to raise.
	 */
	public record Summary(int top, int ground, int cover, int topState, int sideState) {
		/** A chunk with nothing standing over its ground. */
		static final Summary NONE = new Summary(0, 0, 0, -1, -1);

		/** How far its building stands over its ground (blocks; 0 with no cover). */
		public int height() {
			return cover == 0 ? 0 : top - ground;
		}
	}

	/**
	 * Chunk e's {@link Summary}: its columns against gen, the generator's (16 x 16 a block a column),
	 * or with none (a server's player has only what it was sent) against the chunk's own middling
	 * ground, a column counting only four blocks and more over it. tree and solid say what a state is
	 * (as differs); natural, if given, the tops that don't count (a vanilla world's generator is near
	 * the game's only within a few blocks: there, as {@link #built}, only what world generation
	 * doesn't make counts).
	 */
	static Summary summary(Edit e, FarColumns gen, IntPredicate tree, IntPredicate solid, IntPredicate natural) {
		int w = FarColumns.INTS;
		int[] c = e.columns(), r = e.runs();
		int median = 0, over = 2;
		if (gen == null) {
			int[] grounds = new int[256];
			for (int k = 0; k < 256; k++) {
				grounds[k] = c[k * w + FarColumns.GROUND];
			}
			java.util.Arrays.sort(grounds);
			median = grounds[128];
			over = 4;
		}
		int[] heights = new int[256];
		int cover = 0;
		long grounds = 0;
		java.util.Map<Integer, Integer> tops = new java.util.HashMap<>(), sides = new java.util.HashMap<>();
		for (int k = 0; k < 256; k++) {
			int o = k * w;
			int height = c[o + FarColumns.GROUND], topState = c[o + FarColumns.SURFACE];
			for (int i = c[o + FarColumns.RUNS_FROM]; i < c[o + FarColumns.RUNS_FROM] + c[o + FarColumns.RUNS]; i++) {
				int st = r[3 * i + 2];
				if (solid.test(st) && !tree.test(st) && r[3 * i + 1] > height) {
					height = r[3 * i + 1];
					topState = st;
				}
			}
			int ground = gen == null ? median : Math.max(gen.columns()[o], top(gen.columns(), gen.runs(), o, false, tree, solid));
			if (height < ground + over || natural != null && natural.test(topState)) {
				continue;
			}
			heights[cover++] = height;
			grounds += ground;
			tops.merge(topState, 1, Integer::sum);
			// What its sides are, block by block over the generator's ground: the ground raised (a
			// wall or tower solid all the way down is ground to the columns), its top, the soil under
			// that and the rock; then what stands on it.
			int g = c[o + FarColumns.GROUND];
			if (g > ground) {
				int soil = Math.max(0, Math.min(c[o + FarColumns.SOIL_DEPTH], g - 1 - ground));
				sides.merge(c[o + FarColumns.SURFACE], 1, Integer::sum);
				if (soil > 0) {
					sides.merge(c[o + FarColumns.SOIL], soil, Integer::sum);
				}
				if (g - 1 - soil > ground) {
					sides.merge(c[o + FarColumns.ROCK], g - 1 - soil - ground, Integer::sum);
				}
			}
			for (int i = c[o + FarColumns.RUNS_FROM]; i < c[o + FarColumns.RUNS_FROM] + c[o + FarColumns.RUNS]; i++) {
				int st = r[3 * i + 2], y0 = Math.max(r[3 * i], ground), y1 = r[3 * i + 1];
				if (solid.test(st) && !tree.test(st) && y1 > y0) {
					sides.merge(st, y1 - y0, Integer::sum);
				}
			}
		}
		if (cover == 0) {
			return Summary.NONE;
		}
		java.util.Arrays.sort(heights, 0, cover);
		int ground = (int) (grounds / cover);
		int top = cover >= SUMMARY_COLUMNS ? heights[cover - SUMMARY_COLUMNS] : ground;
		return new Summary(top, ground, cover, most(tops), sides.isEmpty() ? most(tops) : most(sides));
	}

	/**
	 * Chunk e's {@link Summary} as a server's player makes it, with no generator to measure it
	 * against: its states numbered as state names them.
	 */
	public static Summary summary(Edit e, java.util.function.IntFunction<BlockState> state) {
		return summary(e, null, i -> tree(state.apply(i)), i -> solid(state.apply(i)), null);
	}

	/** Whether s is a tree's (its leaves or its wood). */
	static boolean tree(BlockState s) {
		return s != null && (s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS));
	}

	/** Whether s has something to stand on (not a plant, a torch: air to walk through). */
	static boolean solid(BlockState s) {
		return s != null && !s.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
	}

	/** The state counted most (of two alike, the lower number, so the same chunk always gives the same). */
	private static int most(java.util.Map<Integer, Integer> counts) {
		int best = -1, most = 0;
		for (var e : counts.entrySet()) {
			if (e.getValue() > most || e.getValue() == most && e.getKey() < best) {
				best = e.getKey();
				most = e.getValue();
			}
		}
		return best;
	}

	/** A chunk's blocks: its sections (null where only air) from the world's lowest. */
	record Blocks16(PalettedContainer<BlockState>[] sections, int minY) {
		/** The block at (x, y, z): x and z in the chunk (0 to 15), y the world's. Air outside its sections. */
		BlockState get(int x, int y, int z) {
			int s = (y - minY) >> 4;
			if (s < 0 || s >= sections.length || sections[s] == null) {
				return Blocks.AIR.defaultBlockState();
			}
			return sections[s].get(x, y & 15, z);
		}

		/** The top of its highest section with anything in it (exclusive), or minY. */
		int top() {
			for (int s = sections.length - 1; s >= 0; s--) {
				if (sections[s] != null) {
					return minY + 16 * (s + 1);
				}
			}
			return minY;
		}
	}

	/**
	 * What a block is to its column: open (air, and what has nothing to stand on: a plant, a torch),
	 * water (and what stands in it with nothing to stand on: kelp), ice, a tree's (its leaves or its
	 * wood), or solid (the rest, and lava).
	 */
	private enum Kind { OPEN, WATER, ICE, TREE, SOLID }

	/** What s is to its column. */
	private static Kind kind(BlockState s) {
		if (s.isAir()) {
			return Kind.OPEN;
		}
		if (s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS)) {
			return Kind.TREE;
		}
		if (s.is(BlockTags.ICE)) {
			return Kind.ICE;
		}
		boolean empty = s.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
		if (!s.getFluidState().isEmpty() && s.getFluidState().is(FluidTags.WATER) && empty) {
			return Kind.WATER;
		}
		if (s.getFluidState().is(FluidTags.LAVA)) {
			return Kind.SOLID;
		}
		return empty ? Kind.OPEN : Kind.SOLID;
	}

	/** Whether s is a partial block (a slab, a layer, snow): drawn lying on the ground. */
	private static boolean partial(BlockState s) {
		if (s.is(Blocks.SNOW)) {
			return true;
		}
		var shape = s.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
		return !shape.isEmpty() && !Block.isShapeFullBlock(shape);
	}

	/**
	 * The chunk's columns, from its blocks; gen is the generator's for the same chunk (16 x 16 a
	 * block a column), id numbers a state as the far view's source does and state gives the state
	 * of a number (the source's or the game's). A column that stands as the generator has it
	 * ({@link #asGenerated}) is the generator's own, so the chunk draws as its neighbours do but
	 * for what was built; the rest are marked changed.
	 */
	static Edit convert(Blocks16 b, FarColumns gen, ToIntFunction<BlockState> id, IntFunction<BlockState> state) {
		int w = FarColumns.INTS;
		int[] out = new int[256 * w];
		long[] changed = new long[4];
		List<int[]> runs = new ArrayList<>();
		int top = b.top();
		int[] g = gen.columns(), gr = gen.runs();
		for (int z = 0; z < 16; z++) {
			for (int x = 0; x < 16; x++) {
				int k = z * 16 + x, o = k * w;
				int genGround = g[o + FarColumns.GROUND];
				int lo = Math.max(b.minY(), Math.min(genGround, top) - 24);
				// The stretches of solid (not water, not trees) from the top down: the ground is the
				// topmost that reaches down through the generator's ground's top block.
				int groundTop = Integer.MIN_VALUE;
				for (int y = top - 1; y >= lo; y--) {
					if (kind(b.get(x, y, z)) != Kind.SOLID) {
						continue;
					}
					int bottom = y;
					while (bottom - 1 >= lo && kind(b.get(x, bottom - 1, z)) == Kind.SOLID) {
						bottom--;
					}
					if (bottom <= genGround - 1 || bottom == lo) {
						groundTop = y;
						break;
					}
					y = bottom;
				}
				if (groundTop == Integer.MIN_VALUE) {
					// Nothing solid down to there (a pit dug deep): the generator's.
					System.arraycopy(g, o, out, o, w);
					out[o + FarColumns.RUNS_FROM] = runs.size();
					out[o + FarColumns.RUNS] = 0;
					continue;
				}
				BlockState surface = b.get(x, groundTop, z);
				int cap = -1, ground = groundTop + 1;
				if (partial(surface) && kind(b.get(x, groundTop - 1, z)) == Kind.SOLID) {
					cap = id.applyAsInt(surface);
					ground = groundTop;
					surface = b.get(x, groundTop - 1, z);
				} else if (b.get(x, ground, z).is(Blocks.SNOW)) {
					cap = id.applyAsInt(b.get(x, ground, z));
				}
				// The soil under the top, as deep as it goes alike (8 at most), and the rock under it.
				BlockState soil = b.get(x, ground - 2, z);
				int soilDepth = 0;
				if (kind(soil) == Kind.SOLID) {
					while (soilDepth < 8 && b.get(x, ground - 2 - soilDepth, z) == soil) {
						soilDepth++;
					}
				} else {
					soil = surface;
				}
				BlockState rock = b.get(x, ground - 2 - soilDepth, z);
				// (The same block on down, a wall or a tower's: its sides that all the way.)
				int rockId = kind(rock) == Kind.SOLID ? id.applyAsInt(rock) : g[o + FarColumns.ROCK];
				// Water (and ice) over the ground, and over the layer on it if there is one (a lake's
				// floor of mud or gravel layers).
				int over = ground + (cap >= 0 ? 1 : 0), y = over, water = Integer.MIN_VALUE, ice = 0;
				while (y < top) {
					Kind kd = kind(b.get(x, y, z));
					if (kd != Kind.WATER && kd != Kind.ICE) {
						break;
					}
					ice = kd == Kind.ICE ? 1 : 0;
					y++;
				}
				if (y > over) {
					water = y;
				}
				out[o + FarColumns.GROUND] = ground;
				out[o + FarColumns.CAP] = cap;
				out[o + FarColumns.WATER] = water;
				out[o + FarColumns.ICE] = ice;
				out[o + FarColumns.SURFACE] = id.applyAsInt(surface);
				out[o + FarColumns.SOIL] = id.applyAsInt(soil);
				out[o + FarColumns.ROCK] = rockId;
				out[o + FarColumns.SOIL_DEPTH] = soilDepth;
				out[o + FarColumns.BIOME] = g[o + FarColumns.BIOME];
				out[o + FarColumns.CROWN_BOTTOM] = Integer.MIN_VALUE;
				out[o + FarColumns.CROWN_TOP] = Integer.MIN_VALUE;
				out[o + FarColumns.FOLIAGE] = -1;
				out[o + FarColumns.TRUNK] = -1;
				out[o + FarColumns.TRUNK_FOOT] = Integer.MIN_VALUE;
				// Over it all, the runs: each stretch of one block, bottom up.
				int first = runs.size();
				int from = Math.max(ground + (cap >= 0 ? 1 : 0), water == Integer.MIN_VALUE ? ground : water);
				for (int ry = from; ry < top && runs.size() - first < MAX_RUNS; ) {
					BlockState s = b.get(x, ry, z);
					Kind kd = kind(s);
					// (Plants too, as the generator gives them: a column's grass, reeds, flowers.)
					if (s.isAir() || kd == Kind.WATER) {
						ry++;
						continue;
					}
					// (Alike by block: a trunk's branch blocks differ in state block to block.)
					int end = ry + 1;
					while (end < top && b.get(x, end, z).getBlock() == s.getBlock()) {
						end++;
					}
					runs.add(new int[] { ry, end, id.applyAsInt(s) });
					ry = end;
				}
				out[o + FarColumns.RUNS_FROM] = first;
				out[o + FarColumns.RUNS] = runs.size() - first;
				if (asGenerated(out, runs, o, g, gr, state)) {
					// The generator's own column, its runs as it gives them.
					runs.subList(first, runs.size()).clear();
					System.arraycopy(g, o, out, o, w);
					for (int r = g[o + FarColumns.RUNS_FROM]; r < g[o + FarColumns.RUNS_FROM] + g[o + FarColumns.RUNS]; r++) {
						runs.add(new int[] { gr[3 * r], gr[3 * r + 1], gr[3 * r + 2] });
					}
					out[o + FarColumns.RUNS_FROM] = first;
					out[o + FarColumns.RUNS] = runs.size() - first;
				} else {
					changed[k >> 6] |= 1L << (k & 63);
				}
			}
		}
		int[] flat = new int[3 * runs.size()];
		for (int r = 0; r < runs.size(); r++) {
			System.arraycopy(runs.get(r), 0, flat, 3 * r, 3);
		}
		return new Edit(out, flat, changed);
	}

	/**
	 * Whether column o of c (its runs in runs, from c's RUNS_FROM) stands as the generator's (g,
	 * its runs gr) has it, but for how each draws the same ground: the same top within a block (a
	 * layer whole, the ground's top block or a layer on it; the tops of what stands solid over it,
	 * trees aside), water to the same height, trees in both or neither, and a top the generator
	 * has, or one world generation makes (grass for dirt under it, a full layer read as a block).
	 * Ground plants don't count (the generator gives none a block a column: drawn, they were
	 * flowers as blocks). A vanilla world's generator is near the game's only within a few blocks
	 * and makes its trees up, so there a column is its own more often.
	 */
	private static boolean asGenerated(int[] c, List<int[]> runs, int o, int[] g, int[] gr, IntFunction<BlockState> state) {
		int eh = c[o] + (c[o + FarColumns.CAP] >= 0 ? 1 : 0), eTop = c[o + FarColumns.CAP] >= 0 ? c[o + FarColumns.CAP] : c[o + FarColumns.SURFACE];
		boolean eTrees = false;
		for (int r = c[o + FarColumns.RUNS_FROM]; r < c[o + FarColumns.RUNS_FROM] + c[o + FarColumns.RUNS]; r++) {
			int[] run = runs.get(r);
			BlockState s = state.apply(run[2]);
			if (tree(s)) {
				eTrees = true;
			} else if (solid(s) && run[1] > eh) {
				eh = run[1];
				eTop = run[2];
			}
		}
		int gh = g[o] + (g[o + FarColumns.CAP] >= 0 ? 1 : 0), gTop = g[o + FarColumns.CAP] >= 0 ? g[o + FarColumns.CAP] : g[o + FarColumns.SURFACE];
		boolean gTrees = false;
		for (int r = g[o + FarColumns.RUNS_FROM]; r < g[o + FarColumns.RUNS_FROM] + g[o + FarColumns.RUNS]; r++) {
			BlockState s = state.apply(gr[3 * r + 2]);
			if (tree(s)) {
				gTrees = true;
			} else if (solid(s) && gr[3 * r + 1] > gh) {
				gh = gr[3 * r + 1];
				gTop = gr[3 * r + 2];
			}
		}
		// (Water only where it stands over the ground: the generator gives dry ground a level under it.)
		int ew = c[o + FarColumns.WATER] > c[o] ? c[o + FarColumns.WATER] : Integer.MIN_VALUE, gw = g[o + FarColumns.WATER] > g[o] ? g[o + FarColumns.WATER] : Integer.MIN_VALUE;
		boolean water = ew == Integer.MIN_VALUE ? gw == Integer.MIN_VALUE : gw != Integer.MIN_VALUE && Math.abs(ew - gw) <= 1;
		BlockState top = state.apply(eTop);
		return Math.abs(eh - gh) <= 1 && water && eTrees == gTrees && top != null && (top == state.apply(gTop) || natural(top));
	}

	/**
	 * Raised columns that make a chunk changed ({@link #differs}): a few on its own, one beside a
	 * changed chunk (the end of a wall or a house built over the border between them, a column or
	 * two this side of it, would be cut off there).
	 */
	static final int RAISED = 3, RAISED_BESIDE = 1;

	/**
	 * How the chunk as it stands is unlike the generator's: columns built on (standing two blocks
	 * and more over the generator's ground and buildings), felled (where the generator has a tree
	 * and none stands, counted only where its trees are where the game's are: a vanilla world's
	 * stand in for them), and dug (two blocks and more lower). Plants (blocks with nothing to stand
	 * on) don't count.
	 */
	static int[] compare(Edit e, FarColumns gen, boolean exactTrees, IntPredicate tree, IntPredicate solid) {
		int w = FarColumns.INTS, raised = 0, felled = 0, dug = 0;
		int[] g = gen.columns(), gr = gen.runs();
		for (int k = 0; k < 256; k++) {
			int o = k * w;
			int eb = Math.max(e.columns()[o], top(e.columns(), e.runs(), o, false, tree, solid));
			int gb = Math.max(g[o], top(g, gr, o, false, tree, solid));
			if (eb >= gb + 2) {
				raised++;
			} else if (gb >= eb + 2) {
				dug++;
			}
			if (exactTrees && trees(g, gr, o, tree) && !trees(e.columns(), e.runs(), o, tree)) {
				felled++;
			}
		}
		return new int[] { raised, felled, dug };
	}

	/**
	 * Whether a chunk of those counts (compare, built) is changed: built on (raised columns, a few),
	 * felled (a dozen columns) or dug (half its columns: a quarry; the generator's ground leaves out
	 * the mouths of caves and the like, up to a hundred columns or so).
	 */
	static boolean differs(int[] counts, int raised) {
		return counts[0] >= raised || counts[1] >= 12 || counts[2] >= 128;
	}

	/**
	 * For a generator that only comes near the game's ground (a vanilla world's, its ground mostly
	 * within a few blocks, its trees stand-ins), compare's counts as far as they can be told: columns
	 * built on (topped with what world generation doesn't make: planks, glass, bricks, wool,
	 * concrete...), none felled, and dug deep (eight blocks and more under the generator's ground).
	 */
	static int[] built(Edit e, FarColumns gen, IntPredicate tree, IntPredicate solid, IntPredicate natural) {
		int w = FarColumns.INTS, built = 0, dug = 0;
		int[] c = e.columns(), r = e.runs(), g = gen.columns();
		for (int k = 0; k < 256; k++) {
			int o = k * w, topState = c[o + FarColumns.SURFACE], top = c[o];
			for (int i = c[o + FarColumns.RUNS_FROM]; i < c[o + FarColumns.RUNS_FROM] + c[o + FarColumns.RUNS]; i++) {
				int st = r[3 * i + 2];
				if (solid.test(st) && !tree.test(st) && r[3 * i + 1] > top) {
					top = r[3 * i + 1];
					topState = st;
				}
			}
			if (!natural.test(topState)) {
				built++;
			}
			if (g[o] - c[o] >= 8) {
				dug++;
			}
		}
		return new int[] { built, 0, dug };
	}

	/** For the log: the blocks topping columns that world generation doesn't make, a few of them. */
	static String unnatural(Edit e, IntPredicate tree, IntPredicate solid, IntPredicate natural, java.util.function.IntFunction<BlockState> state) {
		StringBuilder b = new StringBuilder();
		int[] c = e.columns(), r = e.runs();
		for (int k = 0; k < 256 && b.length() < 200; k++) {
			int o = k * FarColumns.INTS, topState = c[o + FarColumns.SURFACE], top = c[o];
			for (int i = c[o + FarColumns.RUNS_FROM]; i < c[o + FarColumns.RUNS_FROM] + c[o + FarColumns.RUNS]; i++) {
				int st = r[3 * i + 2];
				if (solid.test(st) && !tree.test(st) && r[3 * i + 1] > top) {
					top = r[3 * i + 1];
					topState = st;
				}
			}
			if (!natural.test(topState)) {
				b.append(' ').append(state.apply(topState));
			}
		}
		return b.toString();
	}

	/** Blocks world generation makes that the tags below leave out (by name: some are new in 26.x). */
	private static final java.util.Set<String> NATURAL = java.util.Set.of("cocoa", "azalea", "flowering_azalea", "lily_pad", "sea_pickle", "turtle_egg",
			"big_dripleaf", "mangrove_roots", "muddy_mangrove_roots", "creaking_heart", "pale_moss_block", "pale_moss_carpet", "resin_block", "sulfur",
			"potent_sulfur", "sulfur_spike", "cinnabar", "packed_ice", "glow_lichen", "pointed_dripstone", "mossy_cobblestone", "infested_stone",
			"infested_deepslate", "shelf_mushroom");

	/** Whether world generation makes s (stone, soil, sand, ores, snow and ice, trees, plants, water; SRTG's own blocks). */
	static boolean natural(BlockState s) {
		if (s.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty() || !s.getFluidState().isEmpty()) {
			return true;
		}
		var key = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock());
		if (key.getNamespace().equals("terraintool") || key.getNamespace().equals("minecraft") && NATURAL.contains(key.getPath())) {
			return true;
		}
		return s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.DIRT) || s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.DIRT) || s.is(Blocks.COARSE_DIRT)
				|| s.is(Blocks.PODZOL) || s.is(Blocks.MYCELIUM) || s.is(Blocks.ROOTED_DIRT) || s.is(Blocks.MUD) || s.is(Blocks.MOSS_BLOCK) || s.is(Blocks.SAND)
				|| s.is(Blocks.RED_SAND) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.STONE) || s.is(Blocks.DEEPSLATE) || s.is(Blocks.TUFF) || s.is(BlockTags.SAND) || s.is(BlockTags.TERRACOTTA) || s.is(BlockTags.SNOW)
				|| s.is(BlockTags.ICE) || s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || s.is(Blocks.COAL_ORE) || s.is(Blocks.DEEPSLATE_COAL_ORE) || s.is(BlockTags.IRON_ORES)
				|| s.is(BlockTags.COPPER_ORES) || s.is(BlockTags.GOLD_ORES) || s.is(Blocks.REDSTONE_ORE) || s.is(Blocks.DEEPSLATE_REDSTONE_ORE) || s.is(Blocks.LAPIS_ORE) || s.is(Blocks.DEEPSLATE_LAPIS_ORE)
				|| s.is(Blocks.DIAMOND_ORE) || s.is(Blocks.DEEPSLATE_DIAMOND_ORE) || s.is(Blocks.EMERALD_ORE) || s.is(Blocks.DEEPSLATE_EMERALD_ORE) || s.is(BlockTags.CORAL_BLOCKS) || s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY)
				|| s.is(Blocks.SANDSTONE) || s.is(Blocks.RED_SANDSTONE) || s.is(Blocks.CALCITE) || s.is(Blocks.DRIPSTONE_BLOCK) || s.is(Blocks.POINTED_DRIPSTONE)
				|| s.is(Blocks.OBSIDIAN) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.AMETHYST_BLOCK) || s.is(Blocks.BUDDING_AMETHYST)
				|| s.is(Blocks.MOSS_CARPET) || s.is(Blocks.SCULK) || s.is(Blocks.BEDROCK) || s.is(Blocks.MUSHROOM_STEM) || s.is(Blocks.RED_MUSHROOM_BLOCK)
				|| s.is(Blocks.BROWN_MUSHROOM_BLOCK) || s.is(Blocks.PUMPKIN) || s.is(Blocks.MELON) || s.is(Blocks.BEE_NEST) || s.is(Blocks.CACTUS)
				|| s.is(Blocks.BAMBOO) || s.is(Blocks.SUGAR_CANE) || s.is(Blocks.BLUE_ICE) || s.is(Blocks.POWDER_SNOW);
	}

	/** For the log: how the chunk differs (columns raised, felled, dug), and the first raised or dug column's blocks. */
	static String explain(Edit e, FarColumns gen, boolean exactTrees, IntPredicate tree, IntPredicate solid, Blocks16 blocks) {
		int w = FarColumns.INTS, raised = 0, felled = 0, dug = 0;
		int[] g = gen.columns(), gr = gen.runs();
		StringBuilder first = new StringBuilder();
		for (int k = 0; k < 256; k++) {
			int o = k * w;
			int eb = Math.max(e.columns()[o], top(e.columns(), e.runs(), o, false, tree, solid));
			int gb = Math.max(g[o], top(g, gr, o, false, tree, solid));
			if (eb >= gb + 2 || gb >= eb + 2) {
				if (eb >= gb + 2) {
					raised++;
				} else {
					dug++;
				}
				if (first.isEmpty() && blocks != null) {
					first.append(String.format(" %d,%d %d/%d [", k % 16, k / 16, eb, gb));
					for (int y = Math.max(eb, gb) + 1; y >= Math.min(eb, gb) - 2; y--) {
						first.append(y).append('=').append(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(blocks.get(k % 16, y, k / 16).getBlock()).getPath()).append(' ');
					}
					first.append(']');
				}
			}
			if (exactTrees && trees(g, gr, o, tree) && !trees(e.columns(), e.runs(), o, tree)) {
				felled++;
			}
		}
		return String.format(" raised %d, felled %d, dug %d;%s", raised, felled, dug, first);
	}

	/** Whether a column has a tree's block in its runs. */
	private static boolean trees(int[] c, int[] runs, int o, IntPredicate tree) {
		for (int r = c[o + FarColumns.RUNS_FROM]; r < c[o + FarColumns.RUNS_FROM] + c[o + FarColumns.RUNS]; r++) {
			if (tree.test(runs[3 * r + 2])) {
				return true;
			}
		}
		return false;
	}

	/** The top of a column's solid runs (trees only if counted), or MIN. */
	private static int top(int[] c, int[] runs, int o, boolean trees, IntPredicate tree, IntPredicate solid) {
		int t = Integer.MIN_VALUE;
		for (int r = c[o + FarColumns.RUNS_FROM]; r < c[o + FarColumns.RUNS_FROM] + c[o + FarColumns.RUNS]; r++) {
			int st = runs[3 * r + 2];
			if (solid.test(st) && (trees || !tree.test(st))) {
				t = Math.max(t, runs[3 * r + 1]);
			}
		}
		return t;
	}
}
