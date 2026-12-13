package net.sprezmods.farview;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.sprezmods.farview.api.FarColumns;
import net.sprezmods.farview.api.FarSource;

/**
 * The far view's samples of the ground: levels of windows {@link #N} samples a side round the
 * camera, level l's spaced {@code spacing << l} blocks apart, each window {@link #TILES} by
 * {@link #TILES} tiles of {@link #T} by {@link #T} samples. A tile lives in the slot its
 * coordinates name modulo {@link #TILES}, so as a window moves with the camera (a tile at a time,
 * when the camera leaves its middle two) only the tiles it gains are sampled; until then the slot
 * says it doesn't hold them, and the level outside shows there. Tiles are sampled on threads of
 * their own, the most wanted first (the nearest, and of those the ones the camera looks at), and
 * each is drawn as soon as it is sampled.
 *
 * <p>A sample is the ground (its block's sprite and tint; under water, the floor's, with the
 * water's depth and colour) and the trees' crowns over it, from the generator at that spacing
 * (`FarSource.lod`).
 */
final class FarSampler implements AutoCloseable {
	/** Samples a window a side and a tile a side, tiles a window a side, and a window's slots (a tile each). */
	static final int N = 256, T = 32, TILES = N / T, SLOTS = TILES * TILES;
	/** In a sample's info (see {@link #top}): set where it is open water, its depth then in bits 16 to 23. */
	static final int FLAG_WATER = 1 << 24;

	/**
	 * A tile as sampled: per sample, row by row, its ground's height, the crowns' height over it
	 * (spread: see Samples), its ground's tint (RGB), its crowns' colour and how much of it they
	 * cover (or the water's colour), its ground's sprite, water depth and flags, and the sprite of
	 * the rock under it (which steep ground shows).
	 */
	record Tile(int level, int tx, int tz, float[] heights, float[] crowns, int[] ground, int[] canopy, int[] info, int[] rock) {
	}

	/** How many levels, and the blocks between the innermost level's samples. */
	final int levels, spacing;
	/** Where the ground comes from. */
	private final FarSource world;
	/** The states' sprites, tints and colours, which the band and the trees share. */
	final FarColors colors;
	/** The far view's threads, the most wanted work first (Ranked): the band and the trees work on them too. */
	final ExecutorService pool;
	/** How many threads the pool has. */
	final int threads;
	/** Tiles sampled on the far view's threads, for the render thread to take ({@link #poll}). */
	private final ConcurrentLinkedQueue<Tile> done = new ConcurrentLinkedQueue<>();
	/** Set by close: work still waiting for a thread does nothing. */
	private volatile boolean closed;

	// The render thread's alone.
	/** Per level: the window's first tile (x, z). */
	final int[] windowX, windowZ;
	/** Per level and slot: the tile it holds (x, z); none at first. */
	private final int[][] heldX, heldZ;
	/** Per level: a bit for each slot that holds the tile its window wants there. */
	final long[] ready;
	/** The tiles asked for and not yet taken by poll (their keys). */
	private final Set<Long> inFlight = new HashSet<>();
	/** The tiles whose sampling failed, asked for again a while later. */
	private final Retries retries = new Retries("a tile of the far land");
	/** Per level: the tiles to be made again (a changed chunk under them). */
	private final Stale[] stale;
	/** Of those, the coarse levels' (see {@link #slow}). */
	private int slowInFlight;
	/** Whether the windows have been put round the camera (not before the first schedule). */
	private boolean placed;

	/** remote: the ground is a server's (StreamClient), whose threads mostly wait for it. */
	FarSampler(FarSource world, int levels, int spacing, boolean remote) {
		this.world = world;
		this.levels = levels;
		this.spacing = spacing;
		this.colors = new FarColors(world.stateCount() + 2);
		windowX = new int[levels];
		windowZ = new int[levels];
		heldX = new int[levels][SLOTS];
		heldZ = new int[levels][SLOTS];
		for (int[] h : heldX) {
			java.util.Arrays.fill(h, Integer.MIN_VALUE);
		}
		ready = new long[levels];
		stale = new Stale[levels];
		for (int l = 0; l < levels; l++) {
			stale[l] = new Stale(SLOTS);
		}
		// (Asking a server, as many again: they wait for its answers, and meanwhile the others make
		// faces of what came.)
		threads = Math.max(2, Runtime.getRuntime().availableProcessors() / 4) * (remote ? 2 : 1);
		// The most wanted work first, whichever part asks (Ranked).
		pool = new java.util.concurrent.ThreadPoolExecutor(threads, threads, 0L, java.util.concurrent.TimeUnit.MILLISECONDS, new java.util.concurrent.PriorityBlockingQueue<>(), r -> {
			Thread t = new Thread(r, "Far view");
			t.setDaemon(true);
			t.setPriority(Thread.MIN_PRIORITY + 1);
			return t;
		});
	}

	/**
	 * Whether a level's tiles are slow to sample: a kilometre or more square, they touch several
	 * continents in a world of them, each built first if it isn't yet (a second or more for a big one).
	 */
	private boolean slow(int level) {
		return T * spacing(level) >= 1024;
	}

	/** Blocks between a level's samples: the innermost's, doubled each level out. */
	int spacing(int level) {
		return spacing << level;
	}

	/**
	 * Half the width the levels cover, in blocks, as the camera moves in the middle of its window:
	 * from three tiles to five (four on the whole).
	 */
	int reach() {
		return TILES / 2 * T * spacing(levels - 1);
	}

	/**
	 * The tiles of every level held over blocks x0 to x1, z0 to z1 (a changed chunk: EditedSource
	 * draws it at every spacing), made again, drawn as they were till then.
	 */
	void stale(int x0, int z0, int x1, int z1) {
		for (int l = 0; l < levels; l++) {
			int s = spacing(l), span = T * s;
			for (int tz = Math.floorDiv(z0 - 2 * s, span); tz <= Math.floorDiv(z1 - 1 + 2 * s, span); tz++) {
				for (int tx = Math.floorDiv(x0 - 2 * s, span); tx <= Math.floorDiv(x1 - 1 + 2 * s, span); tx++) {
					int slot = Math.floorMod(tz, TILES) * TILES + Math.floorMod(tx, TILES);
					if (heldX[l][slot] == tx && heldZ[l][slot] == tz) {
						stale[l].mark(slot);
					} else {
						stale[l].changed(key(l, tx, tz));
					}
				}
			}
		}
	}

	/** The tile a level's window wants in slot (sx, sz). */
	int wantedX(int level, int sx) {
		return windowX[level] + Math.floorMod(sx - windowX[level], TILES);
	}

	/** That tile's z ({@link #wantedX} gives its x). */
	int wantedZ(int level, int sz) {
		return windowZ[level] + Math.floorMod(sz - windowZ[level], TILES);
	}

	/**
	 * On the render thread, each frame: moves each window with the camera at (x, z), looking
	 * along (lookX, lookZ), and asks for the tiles most wanted. Tiles wholly within drawn blocks
	 * of the camera (the game's own chunks cover them, once they have come) wait their turn
	 * with those at three quarters of that.
	 */
	void schedule(double x, double z, double lookX, double lookZ, float drawn) {
		for (int l = 0; l < levels; l++) {
			int span = T * spacing(l);
			int tx = Math.floorDiv((int) Math.floor(x), span), tz = Math.floorDiv((int) Math.floor(z), span);
			// The camera stays in the window's middle two tiles each way.
			if (!placed || tx < windowX[l] + TILES / 2 - 1 || tx > windowX[l] + TILES / 2) {
				windowX[l] = tx - TILES / 2;
			}
			if (!placed || tz < windowZ[l] + TILES / 2 - 1 || tz > windowZ[l] + TILES / 2) {
				windowZ[l] = tz - TILES / 2;
			}
			long bits = 0;
			for (int slot = 0; slot < SLOTS; slot++) {
				if (heldX[l][slot] == wantedX(l, slot % TILES) && heldZ[l][slot] == wantedZ(l, slot / TILES)) {
					bits |= 1L << slot;
				}
			}
			ready[l] = bits;
		}
		placed = true;
		retries.drain(k -> {
			if (inFlight.remove(k) && slow((int) (k >>> 56))) {
				slowInFlight--;
			}
		});
		if (inFlight.size() >= 2 * threads) {
			return;
		}
		List<double[]> wanted = new ArrayList<>();
		for (int l = 0; l < levels; l++) {
			int span = T * spacing(l);
			// A tile wholly within the finer level's window shows only where that level's tiles
			// aren't held yet: wanted as if at three quarters of its reach, after the land
			// nearer (the coarse levels' middle tiles had come first, and took seconds each).
			double finer = l > 0 ? (TILES / 2 - 1) * (double) T * spacing(l - 1) : 0;
			for (int slot = 0; slot < SLOTS; slot++) {
				if ((ready[l] >> slot & 1) != 0 && !stale[l].is(slot)) {
					continue;
				}
				int tx = wantedX(l, slot % TILES), tz = wantedZ(l, slot / TILES);
				if (inFlight.contains(key(l, tx, tz)) || retries.waiting(key(l, tx, tz))) {
					continue;
				}
				double x0 = (double) tx * span - x, x1 = x0 + span, z0 = (double) tz * span - z, z1 = z0 + span;
				double near = Math.hypot(Math.max(0, Math.max(x0, -x1)), Math.max(0, Math.max(z0, -z1)));
				double far = Math.hypot(Math.max(Math.abs(x0), Math.abs(x1)), Math.max(Math.abs(z0), Math.abs(z1)));
				if (far < drawn) {
					near = Math.max(near, 0.75 * drawn);
				}
				if (far < finer) {
					near = Math.max(near, 0.75 * finer);
				}
				double cx = (x0 + x1) / 2, cz = (z0 + z1) / 2, len = Math.hypot(cx, cz);
				double cos = len < 1 ? 1 : (cx * lookX + cz * lookZ) / len;
				wanted.add(new double[] { near * (1 + 0.75 * (1 - cos)) + 0.25 * span, l, tx, tz });
			}
		}
		wanted.sort((a, b) -> Double.compare(a[0], b[0]));
		for (double[] w : wanted) {
			if (inFlight.size() >= 2 * threads) {
				break;
			}
			int l = (int) w[1], tx = (int) w[2], tz = (int) w[3];
			if (slow(l)) {
				// At most half the threads on them, the rest kept for the land nearer.
				if (slowInFlight >= Math.max(1, threads / 2)) {
					continue;
				}
				slowInFlight++;
			}
			inFlight.add(key(l, tx, tz));
			stale[l].asked(key(l, tx, tz));
			pool.execute(new Ranked(w[0], () -> {
				if (closed) {
					return;
				}
				Tile t;
				try {
					t = sample(l, tx, tz);
				} catch (RuntimeException e) {
					// (Unless the world has closed.)
					if (!closed) {
						retries.failed(key(l, tx, tz), e);
					}
					return;
				}
				done.add(t);
			}));
		}
	}

	/** On the render thread: a tile sampled since that its window still wants (now held), or null. */
	Tile poll() {
		for (Tile t = done.poll(); t != null; t = done.poll()) {
			inFlight.remove(key(t.level(), t.tx(), t.tz()));
			if (slow(t.level())) {
				slowInFlight--;
			}
			int sx = Math.floorMod(t.tx(), TILES), sz = Math.floorMod(t.tz(), TILES);
			if (wantedX(t.level(), sx) == t.tx() && wantedZ(t.level(), sz) == t.tz()) {
				int slot = sz * TILES + sx;
				stale[t.level()].came(slot, key(t.level(), t.tx(), t.tz()), heldX[t.level()][slot] == t.tx() && heldZ[t.level()][slot] == t.tz());
				heldX[t.level()][slot] = t.tx();
				heldZ[t.level()][slot] = t.tz();
				ready[t.level()] |= 1L << slot;
				return t;
			}
			stale[t.level()].forget(key(t.level(), t.tx(), t.tz()));
		}
		return null;
	}

	/** A tile's level and coordinates in one long (inFlight's key, and Stale's). */
	private static long key(int level, int tx, int tz) {
		return (long) level << 56 ^ ((long) tx & 0xFFFFFFFL) << 28 ^ (long) tz & 0xFFFFFFFL;
	}

	/** Samples a tile, with a sample's border round it for spreading the crowns. */
	private Tile sample(int l, int tx, int tz) {
		int s = spacing(l), m = T + 2;
		int x0 = tx * T * s - s, z0 = tz * T * s - s;
		int[] c = world.lod(x0, z0, m, s).columns();
		Samples raw = new Samples(m);
		for (int j = 0; j < m; j++) {
			for (int i = 0; i < m; i++) {
				top(c, (j * m + i) * FarColumns.INTS, x0 + i * s + s / 2.0, z0 + j * s + s / 2.0, raw, j * m + i);
			}
		}
		return raw.tile(l, tx, tz);
	}

	/** A tile's samples, with its border, before the trees are spread over them. */
	private static final class Samples {
		/** Samples a side, the border included. */
		final int m;
		/** The ground's top (or the water's), the crowns' height over it (0 for none), their colour. */
		final float[] ground, crown;
		/**
		 * Per sample: the crowns' colour and the ground's tint (RGB), the ground's sprite, water depth
		 * and flags (as Tile's info), the water's colour (RGB) where it is open water, and the sprite
		 * of the rock under the ground.
		 */
		final int[] crownRgb, groundTint, info, water, rock;

		/** For m by m samples, none filled in yet (FarSampler.top does that, a column at a time). */
		Samples(int m) {
			this.m = m;
			ground = new float[m * m];
			crown = new float[m * m];
			crownRgb = new int[m * m];
			groundTint = new int[m * m];
			info = new int[m * m];
			water = new int[m * m];
			rock = new int[m * m];
		}

		/**
		 * The tile without its border, the crowns spread over the samples round each (3 by 3): a
		 * crown a sample's width or less across stands on one sample in many, and as spikes the
		 * forest would read as a bed of nails; spread, it is a canopy as high as the trees are
		 * many, with as many blocks of leaves (the fragment shader's).
		 */
		Tile tile(int level, int tx, int tz) {
			float[] heights = new float[T * T], crowns = new float[T * T];
			int[] groundOut = new int[T * T], canopy = new int[T * T], infoOut = new int[T * T], rockOut = new int[T * T];
			for (int j = 0; j < T; j++) {
				for (int i = 0; i < T; i++) {
					int at = (j + 1) * m + i + 1, out = j * T + i;
					groundOut[out] = groundTint[at];
					infoOut[out] = info[at];
					rockOut[out] = rock[at];
					if ((info[at] & FLAG_WATER) != 0) {
						heights[out] = ground[at];
						canopy[out] = water[at];
						continue;
					}
					float sum = 0;
					int covered = 0, r = 0, g = 0, b = 0;
					for (int dj = -1; dj <= 1; dj++) {
						for (int di = -1; di <= 1; di++) {
							int k = at + dj * m + di;
							// (Not over ground as high as the crowns' top: a cliff's top over the
							// wood under it, a tower over the trees round it.)
							if (crown[k] > 0 && ground[k] + crown[k] > ground[at]) {
								sum += crown[k];
								covered++;
								r += crownRgb[k] >> 16 & 0xFF;
								g += crownRgb[k] >> 8 & 0xFF;
								b += crownRgb[k] & 0xFF;
							}
						}
					}
					heights[out] = ground[at];
					crowns[out] = sum / 9.0F;
					if (covered > 0) {
						int cover = Math.round(255 * covered / 9.0F);
						canopy[out] = cover << 24 | (r / covered) << 16 | (g / covered) << 8 | b / covered;
					}
				}
			}
			return new Tile(level, tx, tz, heights, crowns, groundOut, canopy, infoOut, rockOut);
		}
	}

	/** A column: its ground (the snow or layer on it, else its surface; under water the floor) and what stands on it. */
	private void top(int[] c, int k, double x, double z, Samples out, int at) {
		Biome biome = world.biome(c[k + 8]);
		int block = c[k + 1] >= 0 ? c[k + 1] : c[k + 4];
		float h = c[k];
		int sprite = colors.sprite(world, block), tint = colors.tint(world, block, biome, x, z);
		int flags = 0, material = colors.material(world, block);
		if (c[k + 2] > c[k]) {
			if (c[k + 3] != 0) {
				// Frozen over: the ice is the ground.
				h = c[k + 2];
				sprite = colors.sprite(Blocks.ICE.defaultBlockState());
				tint = colors.tint(Blocks.ICE.defaultBlockState(), biome, x, z);
				material = DhMesh.MAT_SNOW;
			} else {
				// The floor (its sprite and tint) seen through the water, its depth, the water's colour.
				int depth = Math.min(255, c[k + 2] - c[k]);
				h = c[k + 2];
				flags = FLAG_WATER | depth << 16;
				out.water[at] = colors.color(Blocks.WATER.defaultBlockState(), biome, x, z);
			}
		}
		out.ground[at] = h;
		out.groundTint[at] = tint;
		// The rock under it, which steep ground shows (a cliff is bare rock, not its top's grass).
		out.rock[at] = colors.sprite(world, c[k + 6]);
		// (What the ground is, for a shader pack, above the flags: DhMesh.)
		out.info[at] = flags | sprite & 0xFFFF | (material & 15) << 25;
		if (flags == 0 && c[k + 10] != Integer.MIN_VALUE && c[k + 10] > h) {
			out.crown[at] = c[k + 10] - h;
			out.crownRgb[at] = crown(colors.color(world, c[k + 11], biome, x, z));
		}
	}

	/**
	 * A crown's colour from afar: its leaves' average is far too light (up close a crown is mostly
	 * shade between them), so darkened and a little greyed, as SRTG has Distant Horizons' (DistantFoliage).
	 */
	static int crown(int rgb) {
		float r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
		float grey = 0.299F * r + 0.587F * g + 0.114F * b;
		return channel(grey + (r - grey) * 0.85F) << 16 | channel(grey + (g - grey) * 0.85F) << 8 | channel(grey + (b - grey) * 0.85F);
	}

	/** A channel of a crown's colour (0 to 255) darkened to six tenths, as a whole number. */
	private static int channel(float value) {
		return net.minecraft.util.Mth.clamp(Math.round(value * 0.6F), 0, 255);
	}

	/** Stops the far view's threads: work still waiting is dropped, the band's and the trees' too. */
	@Override
	public void close() {
		closed = true;
		pool.shutdownNow();
	}
}
