package net.sprezmods.farview;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;

import net.minecraft.world.level.biome.Biome;
import net.sprezmods.farview.api.FarSource;

/**
 * The far view's trees, as things of their own: every tree within {@link #radius} blocks of the
 * camera (`FarSource.trees`, the same sites, species and sizes as the game's), in squares of
 * {@link #TILE} blocks round the camera, a window of them that moves with it as the far view's
 * levels do (FarSampler), each square fetched on the far view's threads, the nearest (and of those
 * the ones looked at) first, and drawn as soon as it is fetched. A square holds at most
 * {@link #CAPACITY} trees (a forest of 2-block spacing would hold more; the rest are left out).
 */
final class FarTrees {
	/**
	 * Blocks a square a side, the stride its trees are asked of the generator at (blocks), and the
	 * most trees a square holds.
	 */
	static final int TILE = 256, STRIDE = 4, CAPACITY = 2048;
	/**
	 * Floats a tree takes: its foot (x within its square, y, z within its square), its height; then
	 * its crown's base (blocks over its foot) and radius, its form (8 more if it stands dead), and
	 * one unused.
	 */
	static final int GEOMETRY_FLOATS = 8;

	/** A square's trees: their geometry ({@link #GEOMETRY_FLOATS} each) and colours (foliage, wood: RGB each). */
	record Tile(int tx, int tz, int count, float[] geometry, int[] colors) {
	}

	/** How far from the camera the trees stand (blocks), the window's squares a side, and its slots. */
	final int radius, side, slots;
	/**
	 * Within how far of the camera the band's rings draw every tree as blocks (blocks; 0 for no
	 * band): squares wholly within it aren't fetched (the band stands there; on High, all of them).
	 */
	volatile int under;
	/** Squares still wanted (as last scheduled; those not held). */
	int missing = -1;
	/** Where the trees come from. */
	private final FarSource world;
	/** The states' colours (FarSampler's). */
	private final FarColors colors;
	/** The far view's threads (FarSampler's pool), and how many they are. */
	private final Executor pool;
	private final int threads;
	/** Squares fetched on the far view's threads, for the render thread to take ({@link #poll}). */
	private final ConcurrentLinkedQueue<Tile> done = new ConcurrentLinkedQueue<>();
	/** Set by close: work still waiting for a thread does nothing. */
	private volatile boolean closed;

	// The render thread's alone.
	/** The window's first square (x, z). */
	int windowX, windowZ;
	/** Per slot: the square it holds (x, z; none at first), and how many trees that square has. */
	private final int[] heldX, heldZ, counts;
	/** Per slot: whether it holds the square the window wants there. */
	final boolean[] ready;
	/** The squares asked for and not yet taken by poll (their keys). */
	private final Set<Long> inFlight = new HashSet<>();
	/** The squares whose trees failed, asked for again a while later. */
	private final Retries retries = new Retries("the far view's trees of a square");
	/** The squares to be fetched again (a changed chunk under them). */
	private final Stale stale;
	/** Whether the window has been put round the camera (not before the first schedule). */
	private boolean placed;

	/**
	 * For the trees within radius blocks of the camera, fetched on pool (the far view's threads,
	 * threads of them).
	 */
	FarTrees(FarSource world, FarColors colors, Executor pool, int threads, int radius) {
		this.world = world;
		this.colors = colors;
		this.pool = pool;
		this.threads = threads;
		this.radius = radius;
		// The camera stays in the window's middle two squares each way: the radius from there, and one more.
		side = 2 * net.minecraft.util.Mth.positiveCeilDiv(radius, TILE) + 4;
		slots = side * side;
		heldX = new int[slots];
		heldZ = new int[slots];
		counts = new int[slots];
		java.util.Arrays.fill(heldX, Integer.MIN_VALUE);
		ready = new boolean[slots];
		stale = new Stale(slots);
	}

	/** The squares held over blocks x0 to x1, z0 to z1 (a changed chunk) fetched again, drawn as they were till then. */
	void stale(int x0, int z0, int x1, int z1) {
		for (int tz = Math.floorDiv(z0 - 16, TILE); tz <= Math.floorDiv(z1 + 15, TILE); tz++) {
			for (int tx = Math.floorDiv(x0 - 16, TILE); tx <= Math.floorDiv(x1 + 15, TILE); tx++) {
				int k = Math.floorMod(tz, side) * side + Math.floorMod(tx, side);
				if (heldX[k] == tx && heldZ[k] == tz) {
					stale.mark(k);
				} else {
					stale.changed(key(tx, tz));
				}
			}
		}
	}

	/** The x of the square the window wants in the slots of column sx (slot k's column is k modulo side). */
	int wantedX(int sx) {
		return windowX + Math.floorMod(sx - windowX, side);
	}

	/** The z of the square the window wants in the slots of row sz (slot k's row is k / side). */
	int wantedZ(int sz) {
		return windowZ + Math.floorMod(sz - windowZ, side);
	}

	/** How many trees slot k holds (0 unless it holds what the window wants there). */
	int count(int k) {
		return ready[k] ? counts[k] : 0;
	}

	/** As FarSampler's: moves the window with the camera and asks for the squares most wanted. */
	void schedule(double x, double z, double lookX, double lookZ, float drawn) {
		int tx = Math.floorDiv((int) Math.floor(x), TILE), tz = Math.floorDiv((int) Math.floor(z), TILE);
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
		retries.drain(inFlight::remove);
		if (inFlight.size() >= 2 * threads) {
			return;
		}
		List<double[]> wanted = new ArrayList<>();
		for (int k = 0; k < slots; k++) {
			if (ready[k] && !stale.is(k)) {
				continue;
			}
			int sx = wantedX(k % side), sz = wantedZ(k / side);
			if (inFlight.contains(key(sx, sz)) || retries.waiting(key(sx, sz))) {
				continue;
			}
			double x0 = (double) sx * TILE - x, x1 = x0 + TILE, z0 = (double) sz * TILE - z, z1 = z0 + TILE;
			double near = Math.hypot(Math.max(0, Math.max(x0, -x1)), Math.max(0, Math.max(z0, -z1)));
			if (near > radius) {
				continue;
			}
			double far = Math.hypot(Math.max(Math.abs(x0), Math.abs(x1)), Math.max(Math.abs(z0), Math.abs(z1)));
			if (far < Math.max(drawn, under)) {
				// Under the game's own chunks, or the band: their own trees stand there.
				continue;
			}
			double cx = (x0 + x1) / 2, cz = (z0 + z1) / 2, len = Math.hypot(cx, cz);
			double cos = len < 1 ? 1 : (cx * lookX + cz * lookZ) / len;
			wanted.add(new double[] { near * (1 + 0.75 * (1 - cos)), sx, sz });
		}
		wanted.sort((a, b) -> Double.compare(a[0], b[0]));
		missing = wanted.size() + inFlight.size();
		for (double[] w : wanted) {
			if (inFlight.size() >= 2 * threads) {
				break;
			}
			int sx = (int) w[1], sz = (int) w[2];
			inFlight.add(key(sx, sz));
			stale.asked(key(sx, sz));
			pool.execute(new Ranked(w[0], () -> {
				if (closed) {
					return;
				}
				try {
					done.add(fetch(sx, sz));
				} catch (RuntimeException e) {
					// (Unless the world has closed.)
					if (!closed) {
						retries.failed(key(sx, sz), e);
					}
				}
			}));
		}
	}

	/** On the render thread: a square fetched since that the window still wants (now held), or null. */
	Tile poll() {
		for (Tile t = done.poll(); t != null; t = done.poll()) {
			inFlight.remove(key(t.tx(), t.tz()));
			int sx = Math.floorMod(t.tx(), side), sz = Math.floorMod(t.tz(), side);
			if (wantedX(sx) == t.tx() && wantedZ(sz) == t.tz()) {
				int k = sz * side + sx;
				stale.came(k, key(t.tx(), t.tz()), heldX[k] == t.tx() && heldZ[k] == t.tz());
				heldX[k] = t.tx();
				heldZ[k] = t.tz();
				counts[k] = t.count();
				ready[k] = true;
				return t;
			}
			stale.forget(key(t.tx(), t.tz()));
		}
		return null;
	}

	/** A square's coordinates in one long (inFlight's key, and Stale's). */
	private static long key(int tx, int tz) {
		return (long) tx << 32 ^ tz & 0xFFFFFFFFL;
	}

	/**
	 * On the far view's threads: square (tx, tz)'s trees from the generator (the first
	 * {@link #CAPACITY} it gives), their geometry and colours as they are drawn.
	 */
	private Tile fetch(int tx, int tz) {
		int x0 = tx * TILE, z0 = tz * TILE;
		int[] t = world.trees(x0, z0, TILE / STRIDE, STRIDE);
		int n = Math.min(t.length / FarSource.TREE_INTS, CAPACITY);
		float[] geometry = new float[n * GEOMETRY_FLOATS];
		int[] rgb = new int[n * 2];
		for (int i = 0; i < n; i++) {
			int k = i * FarSource.TREE_INTS, g = i * GEOMETRY_FLOATS;
			int x = t[k], y = t[k + 1], z = t[k + 2];
			geometry[g] = x - x0 + 0.5F;
			geometry[g + 1] = y;
			geometry[g + 2] = z - z0 + 0.5F;
			geometry[g + 3] = t[k + 3] / 10.0F;
			geometry[g + 4] = t[k + 4] / 10.0F;
			geometry[g + 5] = t[k + 5] / 10.0F;
			geometry[g + 6] = t[k + 6] + (t[k + 9] != 0 ? 8 : 0);
			// The trees don't say their biome: the mod's foliage takes its tint from its state (its
			// tone), not the biome; vanilla's leaves get the first biome's.
			Biome biome = world.biome(0);
			// Leaves' colour from afar as the canopy's past the trees (so the two meet unseen): far
			// darker than their texture (up close a crown is mostly shade between its leaves). A dead
			// tree's pale wood darker too (bare, it stood out as a white post).
			rgb[2 * i] = FarSampler.crown(colors.color(world, t[k + 7], biome, x, z));
			int wood = colors.color(world, t[k + 8], biome, x, z);
			rgb[2 * i + 1] = t[k + 9] != 0 ? darken(wood, 0.55F) : wood;
		}
		return new Tile(tx, tz, n, geometry, rgb);
	}

	/** A colour (RGB) with each channel times f (f at most 1). */
	private static int darken(int rgb, float f) {
		return Math.round((rgb >> 16 & 255) * f) << 16 | Math.round((rgb >> 8 & 255) * f) << 8 | Math.round((rgb & 255) * f);
	}

	/** Squares still waiting for a thread aren't fetched (the threads themselves are FarSampler's to stop). */
	void close() {
		closed = true;
	}
}
