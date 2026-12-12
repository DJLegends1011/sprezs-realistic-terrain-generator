package dev.terraintool.compat;

import java.util.concurrent.atomic.AtomicLong;

/**
 * How much far terrain has been fed to Distant Horizons ({@code DistantLod}), and when last: a benchmark
 * (the dev client's DevPerf) reads it to tell when Distant Horizons' view has filled. Apart from
 * {@code DistantLod} so that reading it never loads Distant Horizons' API.
 */
public final class LodFeedStats {
	private static final AtomicLong SECTIONS = new AtomicLong();
	private static volatile long last;

	private LodFeedStats() {
	}

	/** Counts a section fed just now ({@code DistantLod}, as it hands each one over). */
	static void fed() {
		SECTIONS.incrementAndGet();
		last = System.nanoTime();
	}

	/** Sections fed since the game started. */
	public static long sections() {
		return SECTIONS.get();
	}

	/** When the last section was fed ({@link System#nanoTime()}), 0 if none has been. */
	public static long last() {
		return last;
	}
}
