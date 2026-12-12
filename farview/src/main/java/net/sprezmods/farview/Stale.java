package net.sprezmods.farview;

import java.util.HashMap;
import java.util.Map;

/**
 * Tiles to be made again, a changed chunk under them (EditedChunks), while what they hold is drawn
 * on until the new ones come: when each slot was marked, and when each tile was last asked for (one
 * asked for before its slot was marked is still stale when it comes). The render thread's alone.
 */
final class Stale {
	/** Per slot: when it was marked (System.nanoTime), 0 while it isn't. */
	private final long[] since;
	/** Per tile's key: when it was last asked for (System.nanoTime), until it comes. */
	private final Map<Long, Long> asked = new HashMap<>();

	/** For a window of slots, none marked. */
	Stale(int slots) {
		since = new long[slots];
	}

	/** Slot k's tile to be made again. */
	void mark(int k) {
		since[k] = System.nanoTime();
	}

	/** Whether slot k's tile is to be made again. */
	boolean is(int k) {
		return since[k] != 0;
	}

	/** The tile keyed so is being asked for. */
	void asked(long key) {
		asked.put(key, System.nanoTime());
	}

	/** The tile keyed so came for slot k (same: the tile the slot held before). */
	void came(int k, long key, boolean same) {
		Long when = asked.remove(key);
		if (!same || since[k] != 0 && when != null && when >= since[k]) {
			since[k] = 0;
		}
	}

	/** The tile keyed so came and isn't wanted any more. */
	void forget(long key) {
		asked.remove(key);
	}
}
