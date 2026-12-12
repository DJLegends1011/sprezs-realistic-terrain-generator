package dev.terraintool.world;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Development only, with {@code -Dterraintool.profile=true}: where chunk generation's time goes,
 * summed over all threads (DevPerf prints it): the native library's chunk and biomes, and the
 * Java side's filling of the chunk's sections, and other mods' ores. A chunk's biomes are asked
 * for first, so their time also holds the planning of the tile (16 × 16 chunks) of each tile's
 * first chunk.
 */
public final class Profile {
	/** Whether the times are kept ({@code -Dterraintool.profile=true}); off, nothing is timed or counted. */
	public static final boolean ON = Boolean.getBoolean("terraintool.profile");
	/**
	 * The chunks filled, and the nanoseconds of thread time they took in all: in the native library's
	 * chunk, in filling the chunk's sections, in its biomes (with tile planning) and in other mods' ores.
	 */
	public static final AtomicLong CHUNKS = new AtomicLong(), NATIVE_CHUNK = new AtomicLong(), FILL = new AtomicLong(), BIOMES = new AtomicLong(),
			MOD_FEATURES = new AtomicLong();

	private Profile() {
	}

	/** The time now ({@link System#nanoTime()}), to hand {@link #add} when the work is done; 0 when off. */
	public static long start() {
		return ON ? System.nanoTime() : 0;
	}

	/** Adds the nanoseconds since {@code since} (a {@link #start}) to a total; nothing when off. */
	public static void add(AtomicLong to, long since) {
		if (ON) {
			to.addAndGet(System.nanoTime() - since);
		}
	}

	/** The totals as one line for the log: how many chunks, and each time as milliseconds a chunk. */
	public static String summary() {
		long n = Math.max(1, CHUNKS.get());
		return String.format("%d chunks: native chunk %.2f ms, fill %.2f ms, biomes and tile planning %.2f ms, other mods' ores %.2f ms a chunk (thread time)",
				CHUNKS.get(), NATIVE_CHUNK.get() / 1e6 / n, FILL.get() / 1e6 / n, BIOMES.get() / 1e6 / n, MOD_FEATURES.get() / 1e6 / n);
	}
}
