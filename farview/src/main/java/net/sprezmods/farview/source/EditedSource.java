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
 * 16), a sample's ground raised to the highest of what stands over it there and its trees' crowns
 * as they are; wider, the generator's alone (a building is a pixel or less that far). Their trees
 * as things of their own are kept only where a trunk still stands. The game's states are numbered
 * after the generator's (its own number plus the generator's count).
 */
public final class EditedSource implements FarSource {
	/** The widest columns edits are drawn in. */
	public static final int WIDEST = 16;

	/** The changed chunks, as their columns (numbered as the source over them numbers states). */
	public interface Edits {
		/** Whether no chunk is changed: the ground and the trees are then the generator's as they come. */
		boolean isEmpty();

		/** Chunk (cx, cz) as it stands, if changed, else null. */
		EditedColumns.Edit get(int cx, int cz);

		/** A chunk changed since last asked (its key, ChunkPos.pack), or null: the far view makes its tiles again. */
		Long changed();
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
		BlockState s = state(i);
		return s != null && (s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS));
	}

	/** What {@link #solid(int)} has answered so far, by the state's number. */
	private final java.util.concurrent.ConcurrentHashMap<Integer, Boolean> solid = new java.util.concurrent.ConcurrentHashMap<>();

	/** Whether state i has something to stand on (not a plant, a torch: air to walk through). */
	boolean solid(int i) {
		return solid.computeIfAbsent(i, k -> {
			BlockState s = state(k);
			return s != null && !s.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, net.minecraft.core.BlockPos.ZERO).isEmpty();
		});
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
	 * The generator's columns, with the changed chunks under them as they stand: at a stride over
	 * {@link #WIDEST}, or with no chunk changed under them, the generator's own.
	 */
	@Override
	public FarColumns lod(int x0, int z0, int n, int stride) {
		FarColumns base = inner.lod(x0, z0, n, stride);
		if (stride > WIDEST || edits.isEmpty()) {
			return base;
		}
		int span = n * stride;
		boolean any = false;
		for (int cz = z0 >> 4; cz <= (z0 + span - 1) >> 4 && !any; cz++) {
			for (int cx = x0 >> 4; cx <= (x0 + span - 1) >> 4 && !any; cx++) {
				any = edits.get(cx, cz) != null;
			}
		}
		if (!any) {
			return base;
		}
		return stride == 1 ? blocks(base, x0, z0, n) : wide(base, x0, z0, n, stride);
	}

	/** A block a column: the edited chunks' columns in place, their runs after the generator's. */
	private FarColumns blocks(FarColumns base, int x0, int z0, int n) {
		int w = FarColumns.INTS;
		int[] c = base.columns().clone();
		int[] runs = base.runs();
		int count = runs.length / 3;
		int[] extra = new int[0];
		int extraCount = 0;
		for (int j = 0; j < n; j++) {
			int z = z0 + j;
			for (int i = 0; i < n; i++) {
				int x = x0 + i;
				EditedColumns.Edit e = edits.get(x >> 4, z >> 4);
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

	/** A few blocks a column: each sample over an edited chunk as what stands there. */
	private FarColumns wide(FarColumns base, int x0, int z0, int n, int stride) {
		int w = FarColumns.INTS;
		int[] c = base.columns().clone();
		for (int j = 0; j < n; j++) {
			int fz = z0 + j * stride;
			for (int i = 0; i < n; i++) {
				int fx = x0 + i * stride, o = (j * n + i) * w;
				int mx = fx + stride / 2, mz = fz + stride / 2;
				boolean near = false;
				for (int cz = fz >> 4; cz <= (fz + stride - 1) >> 4 && !near; cz++) {
					for (int cx = fx >> 4; cx <= (fx + stride - 1) >> 4 && !near; cx++) {
						near = edits.get(cx, cz) != null;
					}
				}
				if (!near) {
					continue;
				}
				EditedColumns.Edit middle = edits.get(mx >> 4, mz >> 4);
				boolean seen = false;
				int buildTop = Integer.MIN_VALUE, topState = -1, underState = -1, depth = 0, rockState = -1;
				int leafBottom = Integer.MAX_VALUE, leafTop = Integer.MIN_VALUE, foliage = -1;
				for (int z = fz; z < fz + stride; z++) {
					for (int x = fx; x < fx + stride; x++) {
						EditedColumns.Edit e = edits.get(x >> 4, z >> 4);
						if (e == null) {
							continue;
						}
						seen = true;
						int[] ec = e.columns(), er = e.runs();
						int eo = ((z & 15) * 16 + (x & 15)) * w;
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
				if (middle != null) {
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
				if (foliage >= 0 && (middle != null || leafTop > c[o + FarColumns.CROWN_TOP])) {
					c[o + FarColumns.CROWN_BOTTOM] = leafBottom;
					c[o + FarColumns.CROWN_TOP] = leafTop;
					c[o + FarColumns.FOLIAGE] = foliage;
				}
			}
		}
		return new FarColumns(c, base.runs());
	}

	/** The generator's trees, less those in changed chunks whose trunk no longer stands (trunkAt). */
	@Override
	public int[] trees(int x0, int z0, int n, int stride) {
		int[] t = inner.trees(x0, z0, n, stride);
		if (edits.isEmpty()) {
			return t;
		}
		int k = TREE_INTS, kept = 0;
		int[] out = new int[t.length];
		for (int a = 0; a + k <= t.length; a += k) {
			int x = t[a], y = t[a + 1], z = t[a + 2];
			EditedColumns.Edit e = edits.get(x >> 4, z >> 4);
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
