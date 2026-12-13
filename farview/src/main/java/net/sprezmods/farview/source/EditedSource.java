package net.sprezmods.farview.source;

import java.util.Arrays;

import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.sprezmods.farview.api.FarColumns;
import net.sprezmods.farview.api.FarSource;

/**
 * The world's generator, with the chunks players have changed as they stand (EditedChunks, or on a
 * server the server's, StreamClient): their
 * columns in place of the generator's, a block a column as they are; a few blocks a column (to
 * 16), a sample's ground raised to the highest of what was built there (the columns that differ
 * from the generator's: the rest are its own, EditedColumns.convert) and its trees' crowns as
 * they are; wider, where a column stands for whole chunks, raised by what was built in them as
 * their summaries have it (a tower 60 blocks tall is still a bump on the skyline 10 km off, a few
 * pixels high). Their trees as things of their own are kept only where a trunk still stands. The
 * game's states are numbered after the generator's (its own number plus the generator's count).
 */
public final class EditedSource implements FarSource {
	/** The widest columns edits are drawn in column by column: wider, by their chunks' summaries. */
	public static final int WIDEST = 16;

	/** The changed chunks, as their columns (numbered as the source over them numbers states). */
	public interface Edits {
		/** Whether no chunk is changed: the ground and the trees are then the generator's as they come. */
		boolean isEmpty();

		/** Chunk (cx, cz) as it stands, if changed, else null. */
		EditedColumns.Edit get(int cx, int cz);

		/** The changed chunks' summaries, by where they are (each changed chunk has one). */
		EditedIndex index();

		/** A chunk changed since last asked (its key, ChunkPos.pack), or null: the far view makes its tiles again. */
		Long changed();

		/** On the far view's threads, before the first chunks are asked for: waits while the changed chunks kept are read (if they are). */
		default void await() {
		}
	}

	/** The ground under the edits: the generator's, or for a server's player what the server sends. */
	public final FarSource inner;
	/** The changed chunks laid over it. */
	public final Edits edits;
	/**
	 * How many states inner numbers (counted once, as this is made): the game's own are numbered
	 * from here up ({@link #id}).
	 */
	private final int innerStates;

	/** The ground of inner, with the chunks of edits over it as they stand. */
	public EditedSource(FarSource inner, Edits edits) {
		this.inner = inner;
		this.edits = edits;
		this.innerStates = inner.stateCount();
	}

	/** The number of the game's state s in the columns. */
	int id(BlockState s) {
		return innerStates + Block.getId(s);
	}

	/** Whether state i is a tree's (its leaves or its wood). */
	boolean tree(int i) {
		return EditedColumns.tree(state(i));
	}

	/** What {@link #solid(int)} has answered so far, by the state's number. */
	private final java.util.concurrent.ConcurrentHashMap<Integer, Boolean> solid = new java.util.concurrent.ConcurrentHashMap<>();

	/** Whether state i has something to stand on (not a plant, a torch: air to walk through). */
	boolean solid(int i) {
		return solid.computeIfAbsent(i, k -> EditedColumns.solid(state(k)));
	}

	/** What {@link #natural(int)} has answered so far, by the state's number. */
	private final java.util.concurrent.ConcurrentHashMap<Integer, Boolean> natural = new java.util.concurrent.ConcurrentHashMap<>();

	/** Whether world generation makes state i (EditedColumns.natural). */
	boolean natural(int i) {
		return natural.computeIfAbsent(i, k -> {
			BlockState s = state(k);
			return s == null || EditedColumns.natural(s);
		});
	}

	/** Whether state i is a tree's leaves. */
	private boolean leaves(int i) {
		BlockState s = state(i);
		return s != null && s.is(BlockTags.LEAVES);
	}

	/**
	 * The generator's columns, with the changed chunks under them as they stand (with no chunk
	 * changed under them, the generator's own).
	 */
	@Override
	public FarColumns lod(int x0, int z0, int n, int stride) {
		edits.await();
		FarColumns base = inner.lod(x0, z0, n, stride);
		if (edits.isEmpty() || !edits.index().any(x0, z0, x0 + n * stride, z0 + n * stride)) {
			return base;
		}
		return stride == 1 ? blocks(base, x0, z0, n) : stride <= WIDEST ? wide(base, x0, z0, n, stride) : coarse(base, x0, z0, n, stride);
	}

	/** A block a column: the edited chunks' columns in place, their runs after the generator's. */
	private FarColumns blocks(FarColumns base, int x0, int z0, int n) {
		int w = FarColumns.INTS;
		int[] c = base.columns().clone();
		int[] runs = base.runs();
		int count = runs.length / 3;
		int[] extra = new int[0];
		int extraCount = 0;
		EditedIndex index = edits.index();
		for (int j = 0; j < n; j++) {
			int z = z0 + j;
			// (A chunk's columns asked for once along the row.)
			int at = Integer.MIN_VALUE;
			EditedColumns.Edit e = null;
			for (int i = 0; i < n; i++) {
				int x = x0 + i;
				if (x >> 4 != at) {
					at = x >> 4;
					e = index.get(at, z >> 4) == null ? null : edits.get(at, z >> 4);
				}
				if (e == null) {
					continue;
				}
				int eo = ((z & 15) * 16 + (x & 15)) * w, o = (j * n + i) * w;
				int biome = c[o + FarColumns.BIOME];
				System.arraycopy(e.columns(), eo, c, o, w);
				c[o + FarColumns.BIOME] = biome;
				int from = e.columns()[eo + FarColumns.RUNS_FROM], many = e.columns()[eo + FarColumns.RUNS];
				if (extra.length < 3 * (extraCount + many)) {
					extra = Arrays.copyOf(extra, Math.max(3 * (extraCount + many), 2 * extra.length + 96));
				}
				System.arraycopy(e.runs(), 3 * from, extra, 3 * extraCount, 3 * many);
				c[o + FarColumns.RUNS_FROM] = count + extraCount;
				c[o + FarColumns.RUNS] = many;
				extraCount += many;
			}
		}
		int[] all = Arrays.copyOf(runs, runs.length + 3 * extraCount);
		System.arraycopy(extra, 0, all, runs.length, 3 * extraCount);
		return new FarColumns(c, all);
	}

	/**
	 * A few blocks a column: each sample over the columns of edited chunks that differ from the
	 * generator's (Edit.changed) as what stands there: raised to the highest of what was built, its
	 * crowns to the highest leaves among them, and if its middle is one of them, that column as it
	 * stands. Where none differs it stays the generator's sample, so an edited chunk reads as its
	 * neighbours do but for what was built.
	 */
	private FarColumns wide(FarColumns base, int x0, int z0, int n, int stride) {
		int w = FarColumns.INTS;
		int[] c = base.columns().clone();
		EditedIndex index = edits.index();
		for (int j = 0; j < n; j++) {
			int fz = z0 + j * stride;
			for (int i = 0; i < n; i++) {
				int fx = x0 + i * stride, o = (j * n + i) * w;
				int mx = fx + stride / 2, mz = fz + stride / 2;
				if (!index.any(fx, fz, fx + stride, fz + stride)) {
					continue;
				}
				EditedColumns.Edit middle = index.get(mx >> 4, mz >> 4) == null ? null : edits.get(mx >> 4, mz >> 4);
				boolean seen = false;
				int buildTop = Integer.MIN_VALUE, topState = -1, underState = -1, depth = 0, rockState = -1;
				int leafBottom = Integer.MAX_VALUE, leafTop = Integer.MIN_VALUE, foliage = -1;
				for (int z = fz; z < fz + stride; z++) {
					// (A chunk's columns asked for once along the row.)
					int at = Integer.MIN_VALUE;
					EditedColumns.Edit e = null;
					for (int x = fx; x < fx + stride; x++) {
						if (x >> 4 != at) {
							at = x >> 4;
							e = index.get(at, z >> 4) == null ? null : edits.get(at, z >> 4);
						}
						int k = (z & 15) * 16 + (x & 15);
						if (e == null || !e.changed(k)) {
							continue;
						}
						seen = true;
						int[] ec = e.columns(), er = e.runs();
						int eo = k * w;
						if (ec[eo + FarColumns.GROUND] > buildTop) {
							buildTop = ec[eo + FarColumns.GROUND];
							topState = ec[eo + FarColumns.SURFACE];
							underState = ec[eo + FarColumns.SOIL];
							depth = ec[eo + FarColumns.SOIL_DEPTH];
							rockState = ec[eo + FarColumns.ROCK];
						}
						for (int r = ec[eo + FarColumns.RUNS_FROM]; r < ec[eo + FarColumns.RUNS_FROM] + ec[eo + FarColumns.RUNS]; r++) {
							int y0 = er[3 * r], y1 = er[3 * r + 1], s = er[3 * r + 2];
							if (leaves(s)) {
								leafBottom = Math.min(leafBottom, y0);
								if (y1 > leafTop) {
									leafTop = y1;
									foliage = s;
								}
							} else if (!tree(s) && solid(s) && y1 > buildTop) {
								// (Its sides that block all the way down.)
								buildTop = y1;
								topState = s;
								underState = s;
								depth = y1 - y0 - 1;
								rockState = s;
							}
						}
					}
				}
				if (!seen) {
					continue;
				}
				boolean own = middle != null && middle.changed((mz & 15) * 16 + (mx & 15));
				if (own) {
					// The sample's own column as it stands, its trees as they are.
					int eo = ((mz & 15) * 16 + (mx & 15)) * w;
					int biome = c[o + FarColumns.BIOME];
					System.arraycopy(middle.columns(), eo, c, o, FarColumns.SOIL_DEPTH + 1);
					c[o + FarColumns.BIOME] = biome;
					c[o + FarColumns.CROWN_BOTTOM] = Integer.MIN_VALUE;
					c[o + FarColumns.CROWN_TOP] = Integer.MIN_VALUE;
					c[o + FarColumns.FOLIAGE] = -1;
					c[o + FarColumns.TRUNK] = -1;
					c[o + FarColumns.TRUNK_FOOT] = Integer.MIN_VALUE;
					int[] mc = middle.columns(), mr = middle.runs();
					for (int r = mc[eo + FarColumns.RUNS_FROM]; r < mc[eo + FarColumns.RUNS_FROM] + mc[eo + FarColumns.RUNS]; r++) {
						int s = mr[3 * r + 2];
						if (tree(s) && !leaves(s) && c[o + FarColumns.TRUNK] < 0) {
							c[o + FarColumns.TRUNK] = s;
							c[o + FarColumns.TRUNK_FOOT] = mr[3 * r];
						}
					}
				}
				if (buildTop > c[o + FarColumns.GROUND]) {
					c[o + FarColumns.GROUND] = buildTop;
					c[o + FarColumns.CAP] = -1;
					c[o + FarColumns.SURFACE] = topState;
					c[o + FarColumns.SOIL] = underState;
					c[o + FarColumns.SOIL_DEPTH] = depth;
					c[o + FarColumns.ROCK] = rockState;
					if (c[o + FarColumns.WATER] != Integer.MIN_VALUE && c[o + FarColumns.WATER] <= buildTop) {
						c[o + FarColumns.WATER] = Integer.MIN_VALUE;
						c[o + FarColumns.ICE] = 0;
					}
				}
				if (foliage >= 0 && (own || leafTop > c[o + FarColumns.CROWN_TOP])) {
					c[o + FarColumns.CROWN_BOTTOM] = leafBottom;
					c[o + FarColumns.CROWN_TOP] = leafTop;
					c[o + FarColumns.FOLIAGE] = foliage;
				}
			}
		}
		return new FarColumns(c, base.runs());
	}

	/** Builds less tall than this (blocks) leave a column wider than {@link #WIDEST} as generated. */
	private static final int LEAST_HEIGHT = 2;

	/**
	 * Wider than {@link #WIDEST}, a column standing for whole chunks: raised by what was built in
	 * them (their summaries), as tall over its own top (its ground or the water over it) as the
	 * tallest build stands over its ground (a column that wide is read at its middle: its ground may
	 * be the valley beside the hill a house stands on, and the hill would make the house a spike),
	 * topped and sided as the build that stands most there (its cover times its height), with no
	 * water or crowns. Left as generated if no build is {@link #LEAST_HEIGHT} tall, or none stands
	 * over the crowns there (the trees hide it).
	 */
	private FarColumns coarse(FarColumns base, int x0, int z0, int n, int stride) {
		int w = FarColumns.INTS, cell = EditedIndex.CELL;
		int[] c = null;
		EditedIndex index = edits.index();
		for (int j = 0; j < n; j++) {
			int fz = z0 + j * stride, cz0 = fz >> 4, cz1 = (fz + stride - 1) >> 4;
			for (int i = 0; i < n; i++) {
				int fx = x0 + i * stride, cx0 = fx >> 4, cx1 = (fx + stride - 1) >> 4;
				EditedColumns.Summary tallest = null, most = null;
				long mostWeight = 0;
				for (int qz = cz0 >> 3; qz <= cz1 >> 3; qz++) {
					for (int qx = cx0 >> 3; qx <= cx1 >> 3; qx++) {
						EditedColumns.Summary[] q = index.cell(qx, qz);
						if (q == null) {
							continue;
						}
						for (int cz = Math.max(cz0, qz * cell); cz <= Math.min(cz1, qz * cell + cell - 1); cz++) {
							for (int cx = Math.max(cx0, qx * cell); cx <= Math.min(cx1, qx * cell + cell - 1); cx++) {
								EditedColumns.Summary s = q[(cz & 7) * cell + (cx & 7)];
								if (s == null || s.height() < LEAST_HEIGHT) {
									continue;
								}
								if (tallest == null || s.height() > tallest.height()) {
									tallest = s;
								}
								long weight = (long) s.cover() * s.height();
								if (weight > mostWeight) {
									mostWeight = weight;
									most = s;
								}
							}
						}
					}
				}
				if (tallest == null) {
					continue;
				}
				int[] from = c == null ? base.columns() : c;
				int o = (j * n + i) * w;
				int top = Math.max(from[o + FarColumns.GROUND], from[o + FarColumns.WATER]) + tallest.height();
				if (from[o + FarColumns.CROWN_TOP] != Integer.MIN_VALUE && from[o + FarColumns.CROWN_TOP] >= top) {
					continue;
				}
				if (c == null) {
					c = base.columns().clone();
				}
				c[o + FarColumns.GROUND] = top;
				c[o + FarColumns.CAP] = -1;
				c[o + FarColumns.WATER] = Integer.MIN_VALUE;
				c[o + FarColumns.ICE] = 0;
				c[o + FarColumns.SURFACE] = most.topState();
				c[o + FarColumns.SOIL] = most.sideState();
				c[o + FarColumns.ROCK] = most.sideState();
				c[o + FarColumns.SOIL_DEPTH] = 0;
				c[o + FarColumns.CROWN_BOTTOM] = Integer.MIN_VALUE;
				c[o + FarColumns.CROWN_TOP] = Integer.MIN_VALUE;
				c[o + FarColumns.FOLIAGE] = -1;
				c[o + FarColumns.TRUNK] = -1;
				c[o + FarColumns.TRUNK_FOOT] = Integer.MIN_VALUE;
			}
		}
		return c == null ? base : new FarColumns(c, base.runs());
	}

	/** The generator's trees, less those in changed chunks whose trunk no longer stands (trunkAt). */
	@Override
	public int[] trees(int x0, int z0, int n, int stride) {
		edits.await();
		int[] t = inner.trees(x0, z0, n, stride);
		if (edits.isEmpty()) {
			return t;
		}
		int k = TREE_INTS, kept = 0;
		int[] out = new int[t.length];
		EditedIndex index = edits.index();
		for (int a = 0; a + k <= t.length; a += k) {
			int x = t[a], y = t[a + 1], z = t[a + 2];
			EditedColumns.Edit e = index.get(x >> 4, z >> 4) == null ? null : edits.get(x >> 4, z >> 4);
			if (e != null && !trunkAt(e, x, y, z)) {
				continue;
			}
			System.arraycopy(t, a, out, kept, k);
			kept += k;
		}
		return kept == t.length ? t : Arrays.copyOf(out, kept);
	}

	/** Whether a trunk still stands at (x, y, z) in an edited chunk (its wood within a few blocks of its foot). */
	private boolean trunkAt(EditedColumns.Edit e, int x, int y, int z) {
		int w = FarColumns.INTS, eo = ((z & 15) * 16 + (x & 15)) * w;
		int[] c = e.columns(), r = e.runs();
		for (int i = c[eo + FarColumns.RUNS_FROM]; i < c[eo + FarColumns.RUNS_FROM] + c[eo + FarColumns.RUNS]; i++) {
			if (Math.abs(r[3 * i] - y) <= 3 && tree(r[3 * i + 2]) && !leaves(r[3 * i + 2])) {
				return true;
			}
		}
		return false;
	}

	/** The generator's states by its own numbers, then the game's (Block.stateById) from its count up. */
	@Override
	public BlockState state(int i) {
		return i < innerStates ? inner.state(i) : Block.stateById(i - innerStates);
	}

	/** The generator's count, and every state of the game's after it. */
	@Override
	public int stateCount() {
		return innerStates + Block.BLOCK_STATE_REGISTRY.size();
	}

	@Override
	public Biome biome(int i) {
		return inner.biome(i);
	}

	@Override
	public String describe() {
		return inner.describe();
	}
}
