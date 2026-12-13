package net.sprezmods.farview;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;

import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.sprezmods.farview.api.FarColumns;
import net.sprezmods.farview.api.FarSource;

/**
 * A ring of the full-detail band (FarRings): the ground past the game's own chunks block-built, as
 * the game would build it, its columns {@link #scale} blocks wide: a block a column next to the
 * game's chunks, and in each ring past it twice as wide (so a column stays a pixel or two across),
 * between {@link #inner} and {@link #outer} blocks from the camera; past the last, the far levels.
 * In tiles of {@link #TILE} by {@link #TILE} columns ({@link #tileBlocks} blocks), fetched nearest
 * first (and of those, the ones looked at) on the far view's threads and made into faces there
 * ({@link Mesher}: only faces open to the air, runs of like faces made one), each drawn as soon as
 * it is made.
 *
 * <p>Where its columns come from: a block a column, the generator's own plan of those chunks (their
 * ground, water, trees and buildings, `FarSource.lod` at a block a column); two blocks and more,
 * the generator sampled that far apart, each column the ground at its middle and the crowns over
 * it as blocks of leaves (with their trunks, to four wide) ({@link #strided}). (Two blocks could
 * be the plan a block a column, four columns to one ({@link #coarse}, -Dsprezfarview.stridedFrom=4):
 * its buildings kept, but its forests' crowns cut by branches into many runs, three times the faces.)
 */
final class FarBand {
	/** Columns a tile a side. */
	static final int TILE = 64;
	/** Columns fetched round a tile at a block a column, for the faces at its edges (16: the generator plans whole chunks). */
	private static final int BORDER = 16;
	/**
	 * Tiles a side asked of the generator at once at a block a column (two at two): it plans their
	 * square and the chunk round it together (and the trees' reach round that), half the work of
	 * each tile's own square and border (4.4 ms a tile rather than 10 to 13 on its own).
	 */
	private static final int GROUP = 4;
	/** Columns a side of the parts a tile's faces are joined within (a chunk at a block a column). */
	static final int PART = 16;
	/** Ints a face takes (see {@link Mesher}). */
	static final int FACE_INTS = 4;
	/** A face's direction, the way it looks: up, down, north (toward -z), south, west (toward -x), east. */
	static final int UP = 0, DOWN = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;
	/** A face's flag: it is the water's top (its tint the water's colour, the column's floor seen through it). */
	static final int FLAG_WATER = 1;
	/**
	 * From how many blocks a column the generator is sampled that far apart (below it, planned a
	 * block a column, and two made one), the crowns reach the ground, and a cliff's side is two
	 * strips (see strided, Mesher).
	 */
	private static final int STRIDED_FROM = Integer.getInteger("sprezfarview.stridedFrom", 2), CROWNS_DOWN_FROM = Integer.getInteger("sprezfarview.crownsDownFrom", 8),
			TWO_STRIPS_FROM = Integer.getInteger("sprezfarview.twoStripsFrom", 4);
	/** The most tiles a ring's window takes a side (the GPU's faces name their tile's slot in 14 bits). */
	static final int MAX_SIDE = 128;

	/**
	 * A tile's faces ({@link #FACE_INTS} each, see {@link Mesher}), positions within the tile in
	 * columns, and for each of its columns (z then x) under water, the floor's colour (RGB565) and
	 * the water's depth over it (8 bits, from bit 16): water's tops alike but for those are made one.
	 * With them: which tile it is (tx, tz), how many faces it has (count), the lowest and highest y
	 * they reach (low, high), its quads for a shader pack (dh: null without one), and its ring's
	 * blocks a column (scale).
	 */
	record Tile(int tx, int tz, int[] faces, int count, int[] water, int low, int high, DhMesh.Band dh, int scale) {
	}

	/** Blocks a column, blocks a tile a side, and which ring of the band this is (0 the finest). */
	final int scale, tileBlocks, index;
	/** How far from the camera it reaches (blocks): from inner (the game's chunks for the finest) to outer. */
	final int inner, outer;
	/** The window's tiles a side (at most {@link #MAX_SIDE}), and its slots (a tile each). */
	final int side, slots;
	/** Where the columns come from. */
	private final FarSource world;
	/** The states' sprites, tints and colours (FarSampler's). */
	private final FarColors colors;
	/** The far view's threads (FarSampler's pool), and how many they are. */
	private final Executor pool;
	private final int threads;
	/** Tiles made on the far view's threads, for the render thread to take ({@link #poll}). */
	private final ConcurrentLinkedQueue<Tile> done = new ConcurrentLinkedQueue<>();
	/** Set by close: tiles not yet begun aren't made. */
	private volatile boolean closed;
	/** With a shader pack: each tile's quads made too (DhMesh), on the far view's threads. */
	private final boolean meshing;

	// The render thread's alone.
	/** The window's first tile (x, z). */
	int windowX, windowZ;
	/** Per slot: the tile it holds (x, z); none at first. */
	private final int[] heldX, heldZ;
	/** Per slot: whether it holds the tile the window wants there. */
	final boolean[] ready;
	/** The tiles asked for and not yet taken by poll (their keys). */
	private final Set<Long> inFlight = new HashSet<>();
	/** The tiles whose making failed, asked for again a while later. */
	private final Retries retries = new Retries("a tile of the far view's nearest land");
	/** The tiles to be made again (a changed chunk under them). */
	private final Stale stale;
	/**
	 * Whether the window has been put round the camera (not before the first schedule), and what
	 * {@link #whole()} gives.
	 */
	private boolean placed, whole;

	/**
	 * The band's ring numbered index (0 the finest), scale blocks a column, from inner to outer
	 * blocks from the camera: its columns from world, its tiles made on pool (the far view's threads,
	 * threads of them), with their quads too if meshing.
	 */
	FarBand(FarSource world, FarColors colors, Executor pool, int threads, int scale, int index, int inner, int outer, boolean meshing) {
		this.meshing = meshing;
		this.world = world;
		this.colors = colors;
		this.pool = pool;
		this.threads = threads;
		this.scale = scale;
		this.index = index;
		this.inner = inner;
		this.outer = outer;
		tileBlocks = TILE * scale;
		// The camera stays in the window's middle two tiles each way: the ring's reach from there, and one more.
		side = Math.min(MAX_SIDE, 2 * net.minecraft.util.Mth.positiveCeilDiv(outer, tileBlocks) + 4);
		slots = side * side;
		heldX = new int[slots];
		heldZ = new int[slots];
		java.util.Arrays.fill(heldX, Integer.MIN_VALUE);
		ready = new boolean[slots];
		stale = new Stale(slots);
	}

	/**
	 * The tiles held over blocks x0 to x1, z0 to z1 (a changed chunk) made again, drawn as they
	 * were till then.
	 */
	void stale(int x0, int z0, int x1, int z1) {
		int margin = (BORDER + 1) * scale;
		for (int tz = Math.floorDiv(z0 - margin, tileBlocks); tz <= Math.floorDiv(z1 - 1 + margin, tileBlocks); tz++) {
			for (int tx = Math.floorDiv(x0 - margin, tileBlocks); tx <= Math.floorDiv(x1 - 1 + margin, tileBlocks); tx++) {
				int k = Math.floorMod(tz, side) * side + Math.floorMod(tx, side);
				if (heldX[k] == tx && heldZ[k] == tz) {
					stale.mark(k);
				} else {
					stale.changed(key(tx, tz));
				}
			}
		}
	}

	/**
	 * About how many faces the ring's tiles have at the most: the tiles over the ring (and a tile
	 * past its outer edge, two inside its inner), each a little more than the densest forest's
	 * 16,000 faces a block a column, fewer wider (tops of unlike columns joined less, fewer runs).
	 */
	long expectedFaces() {
		double out = outer + tileBlocks, in = Math.max(0, inner - 2.0 * tileBlocks);
		double tiles = Math.PI * (out * out - in * in) / ((double) tileBlocks * tileBlocks);
		return (long) (tiles * (scale == 1 ? 16_384 : scale == 2 ? 12_000 : 9_000));
	}

	/** Tiles the ring still wants (as last scheduled; the count of those not held). */
	int missing() {
		return missing;
	}

	/** What {@link #missing()} gives: -1 until the ring has first worked out which tiles it wants. */
	private int missing = -1;

	/** The x of the tile the window wants in the slots of column sx (slot k's column is k modulo side). */
	int wantedX(int sx) {
		return windowX + Math.floorMod(sx - windowX, side);
	}

	/** The z of the tile the window wants in the slots of row sz (slot k's row is k / side). */
	int wantedZ(int sz) {
		return windowZ + Math.floorMod(sz - windowZ, side);
	}

	/**
	 * As FarSampler's: moves the window with the camera and asks for the tiles most wanted, those
	 * that reach into the ring: past the game's chunks as drawn (own blocks out) for the finest, past
	 * its inner edge for the rest (a little either side, so the rings overlap: the finer is drawn
	 * where both are).
	 */
	void schedule(double x, double z, double lookX, double lookZ, float own, boolean make) {
		int tx = Math.floorDiv((int) Math.floor(x), tileBlocks), tz = Math.floorDiv((int) Math.floor(z), tileBlocks);
		if (!placed || tx < windowX + side / 2 - 1 || tx > windowX + side / 2) {
			windowX = tx - side / 2;
		}
		if (!placed || tz < windowZ + side / 2 - 1 || tz > windowZ + side / 2) {
			windowZ = tz - side / 2;
		}
		placed = true;
		for (int k = 0; k < slots; k++) {
			ready[k] = heldX[k] == wantedX(k % side) && heldZ[k] == wantedZ(k / side);
		}
		// A group or two a thread waiting, so a thread done with one finds the next (they are
		// the nearest work there is, ahead of the far levels' tiles, which can take seconds).
		int group = group(), most = group * group * (threads + 2);
		retries.drain(inFlight::remove);
		if (inFlight.size() >= most || !make) {
			return;
		}
		// (A coarser ring reaches a tile of its own in under the finer: where the finer fades out.
		// The finest, in under the game's chunks near their edge, whose water it draws over theirs:
		// FarView.EDGE.)
		double from = index == 0 ? own - 64 : Math.max(own - 32, inner - tileBlocks);
		List<double[]> wanted = new ArrayList<>();
		int waiting = 0;
		for (int k = 0; k < slots; k++) {
			if (ready[k] && !stale.is(k)) {
				continue;
			}
			int sx = wantedX(k % side), sz = wantedZ(k / side);
			if (inFlight.contains(key(sx, sz))) {
				continue;
			}
			if (retries.waiting(key(sx, sz))) {
				waiting++;
				continue;
			}
			double x0 = (double) sx * tileBlocks - x, x1 = x0 + tileBlocks, z0 = (double) sz * tileBlocks - z, z1 = z0 + tileBlocks;
			double near = Math.hypot(Math.max(0, Math.max(x0, -x1)), Math.max(0, Math.max(z0, -z1)));
			double far = Math.hypot(Math.max(Math.abs(x0), Math.abs(x1)), Math.max(Math.abs(z0), Math.abs(z1)));
			if (near > outer || far < from) {
				continue;
			}
			double cx = (x0 + x1) / 2, cz = (z0 + z1) / 2, len = Math.hypot(cx, cz);
			double cos = len < 1 ? 1 : (cx * lookX + cz * lookZ) / len;
			wanted.add(new double[] { near * (1 + 0.75 * (1 - cos)), sx, sz });
		}
		wanted.sort((a, b) -> Double.compare(a[0], b[0]));
		whole = wanted.isEmpty() && inFlight.isEmpty() && waiting == 0;
		missing = wanted.size() + inFlight.size() + waiting;
		// By group, the groups in the order of their most wanted tile.
		java.util.Map<Long, List<double[]>> groups = new java.util.LinkedHashMap<>();
		for (double[] w : wanted) {
			groups.computeIfAbsent(key(Math.floorDiv((int) w[1], group), Math.floorDiv((int) w[2], group)), g -> new ArrayList<>()).add(w);
		}
		for (List<double[]> members : groups.values()) {
			if (inFlight.size() >= most) {
				break;
			}
			int gx = Math.floorDiv((int) members.get(0)[1], group), gz = Math.floorDiv((int) members.get(0)[2], group);
			int[][] tiles = new int[members.size()][];
			for (int i = 0; i < tiles.length; i++) {
				double[] w = members.get(i);
				tiles[i] = new int[] { (int) w[1], (int) w[2] };
				inFlight.add(key(tiles[i][0], tiles[i][1]));
				stale.asked(key(tiles[i][0], tiles[i][1]));
			}
			pool.execute(new Ranked(members.get(0)[0], () -> {
				if (closed) {
					return;
				}
				try {
					if (scale < STRIDED_FROM) {
						fetch(gx, gz, tiles);
					} else {
						for (int[] t : tiles) {
							fetchStrided(t[0], t[1]);
						}
					}
				} catch (RuntimeException e) {
					// (Unless the world has closed.) The group's tiles made already are asked for again too.
					if (!closed) {
						for (int[] t : tiles) {
							retries.failed(key(t[0], t[1]), e);
						}
					}
				}
			}));
		}
	}

	/** Tiles a side asked of the generator at once. */
	private int group() {
		return scale == 1 ? GROUP : scale < STRIDED_FROM ? GROUP / 2 : 1;
	}

	/** Whether every tile the ring wants is held (as last scheduled). */
	boolean whole() {
		return whole;
	}

	/** On the render thread: a tile made since that the window still wants (now held), or null. */
	Tile poll() {
		for (Tile t = done.poll(); t != null; t = done.poll()) {
			inFlight.remove(key(t.tx(), t.tz()));
			int sx = Math.floorMod(t.tx(), side), sz = Math.floorMod(t.tz(), side);
			if (wantedX(sx) == t.tx() && wantedZ(sz) == t.tz()) {
				int k = sz * side + sx;
				stale.came(k, key(t.tx(), t.tz()), heldX[k] == t.tx() && heldZ[k] == t.tz());
				heldX[k] = t.tx();
				heldZ[k] = t.tz();
				ready[k] = true;
				return t;
			}
			stale.forget(key(t.tx(), t.tz()));
		}
		return null;
	}

	/** A tile's coordinates in one long (inFlight's key, and Stale's); a group's too, in schedule. */
	private static long key(int tx, int tz) {
		return (long) tx << 32 ^ tz & 0xFFFFFFFFL;
	}

	/** Time the ring's tiles took on the far view's threads, in nanoseconds: the generator's, the faces', the quads'; and how many. */
	final java.util.concurrent.atomic.AtomicLong lodNanos = new java.util.concurrent.atomic.AtomicLong(), meshNanos = new java.util.concurrent.atomic.AtomicLong(),
			quadNanos = new java.util.concurrent.atomic.AtomicLong(), made = new java.util.concurrent.atomic.AtomicLong();

	/**
	 * A ring planned a block a column (the finest; the two-block one too with
	 * -Dsprezfarview.stridedFrom=4): group (gx, gz)'s square fetched a block a column, and of it the
	 * tiles asked for ({tx, tz} each) made, each from its own square and border of the group's
	 * columns (their runs left in the group's).
	 */
	private void fetch(int gx, int gz, int[][] tiles) {
		int group = group(), span = group * tileBlocks, m = span + 2 * BORDER, sub = tileBlocks + 2 * BORDER, w = FarColumns.INTS;
		long t0 = System.nanoTime();
		FarColumns lod = world.lod(gx * span - BORDER, gz * span - BORDER, m, 1);
		lodNanos.addAndGet(System.nanoTime() - t0);
		int[] c = lod.columns();
		for (int[] t : tiles) {
			if (closed) {
				return;
			}
			int ox = (t[0] - gx * group) * tileBlocks, oz = (t[1] - gz * group) * tileBlocks;
			int[] columns = new int[sub * sub * w];
			for (int j = 0; j < sub; j++) {
				System.arraycopy(c, ((oz + j) * m + ox) * w, columns, j * sub * w, sub * w);
			}
			long t1 = System.nanoTime();
			Mesher mesher;
			if (scale == 2) {
				int[][] coarse = coarse(columns, lod.runs(), sub);
				mesher = new Mesher(coarse[0], coarse[1], sub / 2, t[0] * tileBlocks, t[1] * tileBlocks, BORDER / 2);
			} else {
				mesher = new Mesher(columns, lod.runs(), sub, t[0] * tileBlocks, t[1] * tileBlocks, BORDER);
			}
			done.add(make(t[0], t[1], mesher, t1));
		}
	}

	/**
	 * Two and more blocks a column (from STRIDED_FROM): tile (tx, tz) sampled that far apart, a
	 * column round it.
	 */
	private void fetchStrided(int tx, int tz) {
		if (closed) {
			return;
		}
		int m = TILE + 2;
		long t0 = System.nanoTime();
		FarColumns lod = world.lod(tx * tileBlocks - scale, tz * tileBlocks - scale, m, scale);
		lodNanos.addAndGet(System.nanoTime() - t0);
		long t1 = System.nanoTime();
		int[][] s = strided(lod.columns(), m, scale);
		done.add(make(tx, tz, new Mesher(s[0], s[1], m, tx * tileBlocks, tz * tileBlocks, 1), t1));
	}

	/** The tile meshed (its faces, and with a shader pack its quads). */
	private Tile make(int tx, int tz, Mesher mesher, long t1) {
		mesher.mesh();
		int[] faces = mesher.out();
		long t2 = System.nanoTime();
		DhMesh.Band dh = meshing ? DhMesh.band(faces, mesher.count, mesher.water, colors, scale) : null;
		long t3 = System.nanoTime();
		meshNanos.addAndGet(t2 - t1);
		quadNanos.addAndGet(t3 - t2);
		made.incrementAndGet();
		return new Tile(tx, tz, faces, mesher.count, mesher.water, mesher.low, mesher.high, dh, scale);
	}

	/**
	 * Columns sampled far apart as the band's: each the ground at its middle, and over it the
	 * crowns the generator spreads over the columns they cover, as runs of leaves from the crown's
	 * foot to its top (and four blocks a column, the trunk under one as a run of wood: wider, a
	 * trunk would be a tower). Returns the columns (their runs' places set) and the runs.
	 */
	private static int[][] strided(int[] c, int m, int scale) {
		int w = FarColumns.INTS;
		int[] runs = new int[3 * 2 * m * m];
		int count = 0;
		for (int k = 0; k < m * m; k++) {
			int b = k * w;
			int top = c[b + 1] >= 0 ? c[b] + 1 : c[b];
			c[b + 14] = count;
			int crownFoot = c[b + 9], crownTop = c[b + 10], leaves = c[b + 11];
			boolean crown = crownFoot != Integer.MIN_VALUE && crownTop > crownFoot && leaves >= 0;
			int trunk = c[b + 12], trunkFoot = c[b + 13];
			if (scale <= 4 && trunk >= 0 && trunkFoot != Integer.MIN_VALUE) {
				int from = Math.max(trunkFoot, top), to = crown ? Math.max(from, crownFoot) : from;
				if (to > from) {
					runs[3 * count] = from;
					runs[3 * count + 1] = to;
					runs[3 * count + 2] = trunk;
					count++;
				}
			}
			if (crown) {
				// Eight blocks a column and more, down to the ground: the gap under a crown isn't
				// seen that far off, and its underside, the ground's top under it and the gap's sides
				// were most of a forest's faces.
				int from = scale >= CROWNS_DOWN_FROM ? top : Math.max(crownFoot, top);
				if (crownTop > from) {
					runs[3 * count] = from;
					runs[3 * count + 1] = crownTop;
					runs[3 * count + 2] = leaves;
					count++;
				}
			}
			c[b + 15] = count - c[b + 14];
		}
		return new int[][] { c, java.util.Arrays.copyOf(runs, 3 * count) };
	}

	/**
	 * The columns (and their runs) a block a column, m a side, made two blocks a column, their
	 * heights still a block apart (so the water and ground meet the band's fine tiles level): each
	 * four's highest ground (its surface, soil and rock), their water's top, and a run's block
	 * where any of the four has one, of the kind most of them are.
	 */
	private static int[][] coarse(int[] c, int[] runs, int m) {
		int n = m / 2, w = FarColumns.INTS;
		int[] out = new int[n * n * w];
		int[] outRuns = new int[256];
		int runCount = 0;
		int[] count = new int[0], kind = new int[0], votes = new int[0];
		for (int j = 0; j < n; j++) {
			for (int i = 0; i < n; i++) {
				int best = -1, bestTop = Integer.MIN_VALUE, water = Integer.MIN_VALUE;
				boolean ice = false;
				int lowY = Integer.MAX_VALUE, highY = Integer.MIN_VALUE;
				for (int d = 0; d < 4; d++) {
					int k = ((2 * j + d / 2) * m + 2 * i + d % 2) * w;
					int top = c[k + 1] >= 0 ? c[k] + 1 : c[k];
					if (top > bestTop) {
						bestTop = top;
						best = k;
					}
					water = Math.max(water, c[k + 2]);
					ice |= c[k + 3] != 0;
					for (int r = c[k + 14]; r < c[k + 14] + c[k + 15]; r++) {
						lowY = Math.min(lowY, runs[3 * r]);
						highY = Math.max(highY, runs[3 * r + 1]);
					}
				}
				int o = (j * n + i) * w;
				out[o] = c[best];
				out[o + 1] = c[best + 1];
				out[o + 2] = water;
				out[o + 3] = ice ? 1 : 0;
				out[o + 4] = c[best + 4];
				out[o + 5] = c[best + 5];
				out[o + 6] = c[best + 6];
				out[o + 7] = c[best + 7];
				out[o + 8] = c[best + 8];
				out[o + 9] = Integer.MIN_VALUE;
				out[o + 10] = Integer.MIN_VALUE;
				out[o + 11] = -1;
				out[o + 12] = -1;
				out[o + 13] = Integer.MIN_VALUE;
				out[o + 14] = runCount;
				out[o + 15] = 0;
				if (lowY > highY) {
					continue;
				}
				// Each block's count of the four, and its two most common kinds.
				int len = highY - lowY;
				if (count.length < len) {
					count = new int[len];
					kind = new int[2 * len];
					votes = new int[2 * len];
				}
				java.util.Arrays.fill(count, 0, len, 0);
				java.util.Arrays.fill(votes, 0, 2 * len, 0);
				for (int d = 0; d < 4; d++) {
					int k = ((2 * j + d / 2) * m + 2 * i + d % 2) * w;
					for (int r = c[k + 14]; r < c[k + 14] + c[k + 15]; r++) {
						int state = runs[3 * r + 2];
						for (int y = runs[3 * r]; y < runs[3 * r + 1]; y++) {
							int cell = y - lowY;
							count[cell]++;
							if (votes[2 * cell] == 0 || kind[2 * cell] == state) {
								kind[2 * cell] = state;
								votes[2 * cell]++;
							} else if (votes[2 * cell + 1] == 0 || kind[2 * cell + 1] == state) {
								kind[2 * cell + 1] = state;
								votes[2 * cell + 1]++;
							}
						}
					}
				}
				int floor = c[best + 1] >= 0 ? c[best] + 1 : c[best];
				int start = runCount;
				for (int cell = 0; cell < len; cell++) {
					int y = lowY + cell;
					if (count[cell] == 0 || y < floor) {
						continue;
					}
					int state = votes[2 * cell + 1] > votes[2 * cell] ? kind[2 * cell + 1] : kind[2 * cell];
					if (runCount > start && outRuns[3 * (runCount - 1) + 1] == y && outRuns[3 * (runCount - 1) + 2] == state) {
						outRuns[3 * (runCount - 1) + 1] = y + 1;
						continue;
					}
					if (3 * (runCount + 1) > outRuns.length) {
						outRuns = java.util.Arrays.copyOf(outRuns, outRuns.length * 2);
					}
					outRuns[3 * runCount] = y;
					outRuns[3 * runCount + 1] = y + 1;
					outRuns[3 * runCount + 2] = state;
					runCount++;
				}
				out[o + 15] = runCount - start;
			}
		}
		return new int[][] { out, java.util.Arrays.copyOf(outRuns, 3 * runCount) };
	}

	/** Tiles not yet begun aren't made (the threads themselves are FarSampler's to stop). */
	void close() {
		closed = true;
	}

	/**
	 * A tile's faces. Each column is its ground (rock, soil, its surface, the snow or layer on it),
	 * the water over it, and the runs of blocks over that (trees, buildings); a face is made where a
	 * block meets the air or a lower neighbour (not water: what is under it isn't seen). Tops of the
	 * ground and water, alike in height and kind, are made one rectangle; sides alike in height and
	 * kind, one strip along the row.
	 *
	 * <p>A face is four ints: x, z (within the tile in columns, 7 bits each), its direction (3 bits),
	 * flags (3: water) (and as uploaded to the GPU repacked, x and z in 6 bits, the slot it is drawn
	 * from in 14); y + 64 (12 bits), its
	 * width (9) and height (11); its sprite (16 bits, none for water: its floor is the column's);
	 * its tint (RGB; water's own colour). A face's corner is its least x, y, z; a top
	 * or bottom spans x and z, a north or south face x and y, a west or east face z and y.
	 */
	private final class Mesher {
		/** The columns fetched, the tile's own and those round it (FarColumns.INTS each), and their runs. */
		private final int[] c, runs;
		/** Fetched columns a side, and the tile's first block (x, z). */
		private final int m, x0, z0;
		/** Its columns a side, the columns round them, and blocks a column (the ring's). */
		private final int cells, border, scale;
		/**
		 * Columns a part spans (faces are joined only within one: a shader pack's path leaves out the
		 * game's chunks, and a coarser ring's under a finer one, a part at a time).
		 */
		private final int chunk = PART;
		/** Per column: the top of its ground (the snow or layer on it included), the top of the water over it (or the ground's). */
		private final int[] top, wet;
		/** The faces made so far ({@link #FACE_INTS} each; the array grows as they are added), and how many. */
		private int[] faces = new int[FACE_INTS * 4096];
		int count;
		/** Per column of the tile (z then x) under water: the floor's colour and the water's depth, as Tile's. */
		final int[] water = new int[TILE * TILE];
		/** The lowest and highest y its faces reach. */
		int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
		/** Side faces before they are joined along their rows: dir, plane, along, y0, y1, sprite, tint. */
		private final List<int[]> sides = new ArrayList<>();
		/** Runs' tops and bottoms before they are joined into rectangles: dir, y, sprite, tint, j, i. */
		private final List<int[]> flats = new ArrayList<>();

		/**
		 * For the tile whose first block is (x0, z0), from columns m a side and their runs: the
		 * tile's own in the middle, border of them round it (for the faces at its edges).
		 */
		Mesher(int[] columns, int[] runs, int m, int x0, int z0, int border) {
			this.cells = TILE;
			this.border = border;
			this.scale = FarBand.this.scale;
			this.c = columns;
			this.runs = runs;
			this.m = m;
			this.x0 = x0;
			this.z0 = z0;
			top = new int[m * m];
			wet = new int[m * m];
			for (int k = 0; k < m * m; k++) {
				int b = k * FarColumns.INTS;
				top[k] = c[b + 1] >= 0 ? c[b] + 1 : c[b];
				wet[k] = Math.max(top[k], c[b + 2]);
			}
		}

		/** The faces made ({@link #FACE_INTS} each), in an array of just their length. */
		int[] out() {
			return java.util.Arrays.copyOf(faces, count * FACE_INTS);
		}

		/** Where fetched column k's ints start. */
		private int base(int k) {
			return k * FarColumns.INTS;
		}

		/** Fetched column k's biome. */
		private Biome biome(int k) {
			return world.biome(c[base(k) + 8]);
		}

		/**
		 * Adds a face, packed as the class says: looking dir, its corner at column (x, z) of the tile
		 * and height y, w columns wide, and h columns long (a top or bottom) or h blocks high (a
		 * side). aux is what it is made of (DhMesh's materials, kept above the sprite's 16 bits for a
		 * shader pack); depth goes in the byte above the tint (0 from every caller).
		 */
		private void emit(int dir, int x, int z, int y, int w, int h, int flags, int sprite, int aux, int tint, int depth) {
			if (FACE_INTS * (count + 1) > faces.length) {
				faces = java.util.Arrays.copyOf(faces, faces.length * 2);
			}
			int f = FACE_INTS * count++;
			low = Math.min(low, y);
			high = Math.max(high, dir >= NORTH ? y + h : y);
			faces[f] = x & 127 | (z & 127) << 7 | dir << 14 | flags << 17;
			faces[f + 1] = (y + 64) & 4095 | (w & 511) << 12 | (h & 2047) << 21;
			faces[f + 2] = sprite & 0xFFFF | aux << 16;
			faces[f + 3] = tint & 0xFFFFFF | Math.min(depth, 255) << 24;
		}

		/**
		 * Makes the tile's faces: its columns' tops, then each column's ground sides and its runs'
		 * faces, alike ones joined.
		 */
		void mesh() {
			tops();
			for (int j = 0; j < cells; j++) {
				for (int i = 0; i < cells; i++) {
					groundSides(i, j);
					runFaces(i, j);
				}
			}
			joinSides();
			joinFlats();
		}

		/** Column (i, j) of the tile, as an index into the fetched columns. */
		private int at(int i, int j) {
			return (j + border) * m + i + border;
		}

		/** The fetched column next to column k on its dir side (NORTH to EAST). */
		private int neighbour(int k, int dir) {
			return switch (dir) {
				case NORTH -> k - m;
				case SOUTH -> k + m;
				case WEST -> k - 1;
				default -> k + 1;
			};
		}

		/** Whether a run in column k starts at y (covering the face below it). */
		private boolean runStarts(int k, int y) {
			int b = base(k), first = c[b + 14], n = c[b + 15];
			for (int r = first; r < first + n; r++) {
				if (runs[3 * r] == y && solid(runs[3 * r + 2])) {
					return true;
				}
			}
			return false;
		}

		/** Whether a run in column k ends at y (covering the face above it). */
		private boolean runEnds(int k, int y) {
			int b = base(k), first = c[b + 14], n = c[b + 15];
			for (int r = first; r < first + n; r++) {
				if (runs[3 * r + 1] == y && solid(runs[3 * r + 2])) {
					return true;
				}
			}
			return false;
		}

		/** Drawn as a block (a lily pad, flat on the water, would stand as one). */
		private boolean solid(int state) {
			if (state < 0) {
				return false;
			}
			var s = world.state(state);
			return !s.isAir() && !s.is(Blocks.LILY_PAD);
		}

		/** The ground's or the water's top of each column, alike ones joined into rectangles. */
		private void tops() {
			int[][] face = new int[cells * cells][];
			for (int j = 0; j < cells; j++) {
				for (int i = 0; i < cells; i++) {
					int k = at(i, j), b = base(k);
					double x = x0 + i * scale, z = z0 + j * scale;
					Biome biome = biome(k);
					int ground = c[b + 1] >= 0 ? c[b + 1] : c[b + 4];
					int[] f;
					if (wet[k] > top[k]) {
						if (c[b + 3] != 0) {
							// Frozen over: ice is the top.
							f = new int[] { wet[k], 0, colors.sprite(Blocks.ICE.defaultBlockState()), DhMesh.MAT_SNOW, 0xFFFFFF, 0 };
						} else {
							// Water: its colour; the floor seen through it, and its depth, the column's.
							int floor = colors.color(world, ground, biome, x, z);
							int depth = Math.min(wet[k] - top[k], 255);
							water[j * TILE + i] = (floor >> 19 & 31) << 11 | (floor >> 10 & 63) << 5 | (floor >> 3 & 31) | depth << 16;
							f = new int[] { wet[k], FLAG_WATER, 0, DhMesh.MAT_WATER, colors.color(Blocks.WATER.defaultBlockState(), biome, x, z), 0 };
						}
					} else if (runStarts(k, top[k])) {
						continue;
					} else {
						f = new int[] { top[k], 0, colors.sprite(world, ground), colors.material(world, ground), colors.tint(world, ground, biome, x, z), 0 };
					}
					face[j * cells + i] = f;
				}
			}
			boolean[] used = new boolean[cells * cells];
			for (int j = 0; j < cells; j++) {
				for (int i = 0; i < cells; i++) {
					int k = j * cells + i;
					if (used[k] || face[k] == null) {
						continue;
					}
					int[] f = face[k];
					int w = 1;
					while (i + w < cells && (i + w) % chunk != 0 && !used[k + w] && same(face[k + w], f)) {
						w++;
					}
					int h = 1;
					grow:
					while (j + h < cells && (j + h) % chunk != 0) {
						for (int d = 0; d < w; d++) {
							int n = (j + h) * cells + i + d;
							if (used[n] || !same(face[n], f)) {
								break grow;
							}
						}
						h++;
					}
					for (int dj = 0; dj < h; dj++) {
						for (int di = 0; di < w; di++) {
							used[(j + dj) * cells + i + di] = true;
						}
					}
					emit(UP, i, j, f[0], w, h, f[1], f[2], f[3], f[4], f[5]);
				}
			}
		}

		/** Whether two columns' tops are alike in everything (so may be one rectangle); a may be none. */
		private boolean same(int[] a, int[] b) {
			return a != null && java.util.Arrays.equals(a, b);
		}

		/**
		 * The ground's sides where a neighbour is lower (its ground, or the water over it): the
		 * snow or layer, the surface, the soil and the rock, each its own sprite.
		 */
		private void groundSides(int i, int j) {
			int k = at(i, j), b = base(k);
			int g = c[b], soil = Math.max(0, c[b + 7]);
			Biome biome = biome(k);
			double x = x0 + i * scale, z = z0 + j * scale;
			for (int dir = NORTH; dir <= EAST; dir++) {
				int low = wet[neighbour(k, dir)];
				if (low >= top[k]) {
					continue;
				}
				if (scale >= TWO_STRIPS_FROM) {
					// Four blocks a column and more, two strips: the surface down through its soil
					// (the layer on it a block tall, a sliver of a pixel that far off), and the rock.
					side(dir, i, j, Math.max(g - 1 - soil, low), top[k], c[b + 4], biome, x, z);
					side(dir, i, j, low, g - 1 - soil, c[b + 6], biome, x, z);
					continue;
				}
				if (c[b + 1] >= 0) {
					side(dir, i, j, Math.max(g, low), g + 1, c[b + 1], biome, x, z);
				}
				side(dir, i, j, Math.max(g - 1, low), g, c[b + 4], biome, x, z);
				side(dir, i, j, Math.max(g - 1 - soil, low), g - 1, c[b + 5], biome, x, z);
				side(dir, i, j, low, g - 1 - soil, c[b + 6], biome, x, z);
			}
		}

		/**
		 * A side face of column (i, j) looking dir, from y0 up to y1, of state (tinted as at block
		 * (x, z) in biome), kept to be joined along its row (joinSides). None if it has no height or
		 * the state isn't drawn as a block.
		 */
		private void side(int dir, int i, int j, int y0, int y1, int state, Biome biome, double x, double z) {
			if (y1 <= y0 || !solid(state)) {
				return;
			}
			boolean ns = dir == NORTH || dir == SOUTH;
			// (What it is rides with its sprite, above its 16 bits.)
		sides.add(new int[] { dir, ns ? j : i, ns ? i : j, y0, y1, colors.sideSprite(world, state) | colors.material(world, state) << 16, colors.sideTint(world, state, biome, x, z) });
		}

		/** A run's top and bottom where they meet the air, and its sides where its neighbours don't cover them. */
		private void runFaces(int i, int j) {
			int k = at(i, j), b = base(k), first = c[b + 14], n = c[b + 15];
			Biome biome = biome(k);
			double x = x0 + i * scale, z = z0 + j * scale;
			for (int r = first; r < first + n; r++) {
				int y0 = runs[3 * r], y1 = runs[3 * r + 1], state = runs[3 * r + 2];
				if (!solid(state) || y1 <= y0) {
					continue;
				}
				if (!runStarts(k, y1)) {
					flats.add(new int[] { UP, y1, colors.sprite(world, state) | colors.material(world, state) << 16, colors.tint(world, state, biome, x, z), j, i });
				}
				if (y0 > wet[k] && !runEnds(k, y0)) {
					flats.add(new int[] { DOWN, y0, colors.sprite(world, state) | colors.material(world, state) << 16, colors.tint(world, state, biome, x, z), j, i });
				}
				for (int dir = NORTH; dir <= EAST; dir++) {
					int nk = neighbour(k, dir);
					// What the neighbour has solid: its ground (and water) to its top, and its runs.
					int from = Math.max(y0, wet[nk]);
					List<int[]> open = new ArrayList<>();
					if (from < y1) {
						open.add(new int[] { from, y1 });
					}
					int nb = base(nk), nFirst = c[nb + 14], nCount = c[nb + 15];
					for (int nr = nFirst; nr < nFirst + nCount && !open.isEmpty(); nr++) {
						if (!solid(runs[3 * nr + 2])) {
							continue;
						}
						int a = runs[3 * nr], e = runs[3 * nr + 1];
						List<int[]> left = new ArrayList<>();
						for (int[] o : open) {
							if (e <= o[0] || a >= o[1]) {
								left.add(o);
								continue;
							}
							if (a > o[0]) {
								left.add(new int[] { o[0], a });
							}
							if (e < o[1]) {
								left.add(new int[] { e, o[1] });
							}
						}
						open = left;
					}
					for (int[] o : open) {
						side(dir, i, j, o[0], o[1], state, biome, x, z);
					}
				}
			}
		}

		/** The side faces, alike ones next to each other along a row made one. */
		private void joinSides() {
			sides.sort((a, b) -> {
				for (int f : new int[] { 0, 1, 3, 4, 5, 6, 2 }) {
					int d = Integer.compare(a[f], b[f]);
					if (d != 0) {
						return d;
					}
				}
				return 0;
			});
			int[] run = null;
			int length = 0;
			for (int[] s : sides) {
				if (run != null && s[0] == run[0] && s[1] == run[1] && s[3] == run[3] && s[4] == run[4] && s[5] == run[5] && s[6] == run[6] && s[2] == run[2] + length && s[2] % chunk != 0) {
					length++;
					continue;
				}
				flush(run, length);
				run = s;
				length = 1;
			}
			flush(run, length);
		}

		/**
		 * The runs' tops and bottoms: alike ones next to each other along a row made one, then
		 * those alike in their place along the row in rows next to each other.
		 */
		private void joinFlats() {
			flats.sort((a, b) -> {
				for (int f = 0; f < 6; f++) {
					int d = Integer.compare(a[f], b[f]);
					if (d != 0) {
						return d;
					}
				}
				return 0;
			});
			// Along the rows: dir, y, sprite, tint, j, i, length.
			List<int[]> rows = new ArrayList<>();
			int[] run = null;
			for (int[] f : flats) {
				if (run != null && f[0] == run[0] && f[1] == run[1] && f[2] == run[2] && f[3] == run[3] && f[4] == run[4] && f[5] == run[5] + run[6] && f[5] % chunk != 0) {
					run[6]++;
					continue;
				}
				run = new int[] { f[0], f[1], f[2], f[3], f[4], f[5], 1 };
				rows.add(run);
			}
			// Across them: by all but the row (j last), then rows next to each other.
			rows.sort((a, b) -> {
				for (int f : new int[] { 0, 1, 2, 3, 5, 6, 4 }) {
					int d = Integer.compare(a[f], b[f]);
					if (d != 0) {
						return d;
					}
				}
				return 0;
			});
			int[] rect = null;
			int height = 0;
			for (int[] r : rows) {
				if (rect != null && r[0] == rect[0] && r[1] == rect[1] && r[2] == rect[2] && r[3] == rect[3] && r[5] == rect[5] && r[6] == rect[6] && r[4] == rect[4] + height && r[4] % chunk != 0) {
					height++;
					continue;
				}
				if (rect != null) {
					emit(rect[0], rect[5], rect[4], rect[1], rect[6], height, 0, rect[2] & 0xFFFF, rect[2] >>> 16, rect[3], 0);
				}
				rect = r;
				height = 1;
			}
			if (rect != null) {
				emit(rect[0], rect[5], rect[4], rect[1], rect[6], height, 0, rect[2] & 0xFFFF, rect[2] >>> 16, rect[3], 0);
			}
		}

		/**
		 * Adds side face s (as in sides) and those like it after it along the row as one face, length
		 * columns wide; nothing for null.
		 */
		private void flush(int[] s, int length) {
			if (s == null) {
				return;
			}
			int dir = s[0];
			boolean ns = dir == NORTH || dir == SOUTH;
			int i = ns ? s[2] : s[1], j = ns ? s[1] : s[2];
			emit(dir, i, j, s[3], length, s[4] - s[3], 0, s[5] & 0xFFFF, s[5] >>> 16, s[6], 0);
		}
	}
}
