package net.sprezmods.farview;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import net.sprezmods.farview.api.FarSource;
import net.sprezmods.farview.source.EditedSource;

/**
 * The full-detail band, graded: rings of block-built ground (FarBand), a block a column from the
 * game's chunks out to {@code first} blocks past them, then each ring twice as far out and its
 * columns twice as wide (2, 4, 8... blocks), so a column stays about the same size on the screen
 * (at 1440p and the game's field of view a block is about 1000 / d pixels at d blocks: with
 * {@code first} 256 past a render distance of 32, a column is 1.3 to 2.7 pixels in every ring),
 * out to {@code reach} blocks past the game's chunks; past the last ring, the far levels. Where two
 * rings both hold a place, the finer is drawn.
 */
final class FarRings {
	/** The coarsest ring's blocks a column. */
	static final int MAX_SCALE = 64;
	/** The most rings (1 to MAX_SCALE blocks a column). */
	static final int MAX_RINGS = 7;
	/**
	 * Past the finest ring, how far each ring reaches against the finest's edge times its blocks a
	 * column (-Dsprezfarview.ringDensity): at 1, a column at a ring's outer edge is as wide
	 * on the screen as a block at the finest's; less, coarser columns sooner and fewer tiles.
	 */
	static final double DENSITY = Double.parseDouble(System.getProperty("sprezfarview.ringDensity", "1"));

	/** The rings, the finest (a block a column) first; none if the band reaches nowhere past the game's chunks. */
	final FarBand[] rings;
	/** How far the band reaches from the camera (blocks). */
	final int outer;
	/** The ring poll asks first the next time. */
	private int next;

	/**
	 * The rings of a band from own blocks from the camera (where the game's chunks end) to reach
	 * blocks past that: the finest is first blocks wide (a tile at least), and each one after it
	 * reaches as the class says. Their tiles are made on pool (the far view's threads, threads of
	 * them), with their quads too if meshing.
	 */
	FarRings(FarSource world, FarColors colors, Executor pool, int threads, int own, int first, int reach, boolean meshing) {
		List<FarBand> list = new ArrayList<>();
		int end = own + reach, edge = own + Math.max(first, FarBand.TILE);
		int inner = own;
		for (int scale = 1; scale <= MAX_SCALE && inner < end; scale *= 2) {
			// (At least a tile of its own wide.)
			int outer = (int) Math.min(scale == 1 ? edge : Math.max(inner + (long) FarBand.TILE * scale, Math.round(edge * scale * DENSITY)), end);
			// The finest ring's window at most 128 tiles a side (wider rings stay well within).
			outer = Math.min(outer, (FarBand.MAX_SIDE - 4) / 2 * FarBand.TILE * scale);
			if (outer <= inner) {
				break;
			}
			list.add(new FarBand(world, colors, pool, threads, scale, list.size(), inner, outer, meshing));
			inner = outer;
		}
		rings = list.toArray(new FarBand[0]);
		outer = rings.length == 0 ? own : rings[rings.length - 1].outer;
	}

	/**
	 * Faster than this (blocks a second, the camera across the ground), the finest ring makes no
	 * tiles (-Dsprezfarview.fast): it plans the land a block a column, as the game plans its
	 * own chunks, and flown over quickly (with an elytra, say) it planned a strip ahead as fast
	 * as the camera swept it, taking a third of the game's own chunks a second; it catches up a
	 * moment after the camera slows (Distant Horizons pauses its generation likewise).
	 */
	private static final double FAST = Double.parseDouble(System.getProperty("sprezfarview.fast", "50"));
	/**
	 * Where the camera was when last scheduled (x NaN before the first time), and its speed across
	 * the ground, smoothed (blocks a second).
	 */
	private double lastX = Double.NaN, lastZ, speed;
	/**
	 * When that was, and until when the finest ring rests: a second past the last time the camera
	 * was faster than FAST (both System.nanoTime).
	 */
	private long lastNanos, fastUntil;

	/**
	 * On the render thread, each frame: every ring scheduled (FarBand.schedule) for a camera at
	 * (x, z) looking along (lookX, lookZ), the game's own chunks drawn own blocks out; the finest
	 * makes no tiles while the camera moves fast ({@link #FAST}).
	 */
	void schedule(double x, double z, double lookX, double lookZ, float own) {
		long now = System.nanoTime();
		if (!Double.isNaN(lastX) && now > lastNanos) {
			double dt = (now - lastNanos) / 1e9, moved = Math.hypot(x - lastX, z - lastZ);
			// (A teleport isn't flight.)
			if (moved < 1000) {
				speed += (moved / dt - speed) * Math.min(1, dt * 4);
			}
		}
		lastX = x;
		lastZ = z;
		lastNanos = now;
		if (speed > FAST) {
			fastUntil = now + 1_000_000_000L;
		}
		boolean fast = now < fastUntil;
		for (FarBand r : rings) {
			r.schedule(x, z, lookX, lookZ, own, !(fast && r.scale == 1));
		}
	}

	/** Whether the finest ring is resting as the camera moves fast. */
	boolean resting() {
		return System.nanoTime() < fastUntil;
	}

	/** A tile made in one of the rings. */
	record Made(FarBand ring, FarBand.Tile tile) {
	}

	/** On the render thread: a tile made since that its ring's window still wants, or null (the rings taken in turn). */
	Made poll() {
		for (int k = 0; k < rings.length; k++) {
			FarBand r = rings[(next + k) % rings.length];
			FarBand.Tile t = r.poll();
			if (t != null) {
				next = (next + k + 1) % rings.length;
				return new Made(r, t);
			}
		}
		return null;
	}

	/** Whether every ring holds every tile it wants. */
	boolean whole() {
		for (FarBand r : rings) {
			if (!r.whole()) {
				return false;
			}
		}
		return true;
	}

	/** Tiles still wanted, all rings. */
	int missing() {
		int n = 0;
		for (FarBand r : rings) {
			n += Math.max(0, r.missing());
		}
		return n;
	}

	/**
	 * How many tiles the far view's threads have made, all rings (those made again, or no longer
	 * wanted when they came, counted too).
	 */
	long made() {
		long n = 0;
		for (FarBand r : rings) {
			n += r.made.get();
		}
		return n;
	}

	/** Time a tile took (ms, all rings' tiles): from the generator, made into faces, into quads. */
	double[] times() {
		long n = Math.max(1, made()), lod = 0, mesh = 0, quads = 0;
		for (FarBand r : rings) {
			lod += r.lodNanos.get();
			mesh += r.meshNanos.get();
			quads += r.quadNanos.get();
		}
		return new double[] { lod / 1e6 / n, mesh / 1e6 / n, quads / 1e6 / n };
	}

	/** About how many faces all rings' tiles have at the most (each ring's expectedFaces, summed). */
	long expectedFaces() {
		long n = 0;
		for (FarBand r : rings) {
			n += r.expectedFaces();
		}
		return n;
	}

	/** In a line: each ring's columns and reach. */
	String describe() {
		StringBuilder b = new StringBuilder();
		for (FarBand r : rings) {
			b.append(b.isEmpty() ? "" : ", ").append(r.scale).append(r.scale == 1 ? " block to " : " blocks to ").append(r.outer);
		}
		return b.toString();
	}

	/** The tiles over blocks x0 to x1, z0 to z1 (a changed chunk) made again in the rings that show it (EditedSource.WIDEST blocks a column and less). */
	void stale(int x0, int z0, int x1, int z1) {
		for (FarBand r : rings) {
			if (r.scale <= EditedSource.WIDEST) {
				r.stale(x0, z0, x1, z1);
			}
		}
	}

	/** Closes every ring: tiles still waiting for a thread aren't made. */
	void close() {
		for (FarBand r : rings) {
			r.close();
		}
	}
}
