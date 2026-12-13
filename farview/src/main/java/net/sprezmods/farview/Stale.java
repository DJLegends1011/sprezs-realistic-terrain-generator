package net.sprezmods.farview;

import java.util.HashMap;
import java.util.Map;

/**
 * Tiles to be made again, a changed chunk under them (EditedChunks), while what they hold is drawn
 * on until the new ones come: when each slot was marked, and when each tile was last asked for (one
 * asked for before its slot was marked is still stale when it comes). A tile no slot holds yet,
 * being made as a chunk under it changes, may come without the change: its slot is marked as it
 * comes. The render thread's alone.
 */
final class Stale {
	/** Per slot: when it was marked (System.nanoTime), 0 while it isn't. */
	private final long[] since;
	/** Per tile's key: when it was last asked for (System.nanoTime), until it comes. */
	private final Map<Long, Long> asked = new HashMap<>();
	/** Per tile's key: when a chunk under it changed while it was being made (System.nanoTime), until it comes. */
	private final Map<Long, Long> changed = new HashMap<>();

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

	/**
	 * A chunk changed under the tile keyed so, which no slot holds: if it is being made, it may
	 * come without the change, and its slot is marked as it comes (came).
	 */
	void changed(long key) {
		if (asked.containsKey(key)) {
			changed.put(key, System.nanoTime());
		}
	}

	/** The tile keyed so came for slot k (same: the tile the slot held before). */
	void came(int k, long key, boolean same) {
		Long when = asked.remove(key);
		Long change = changed.remove(key);
		if (!same || since[k] != 0 && when != null && when >= since[k]) {
			since[k] = 0;
		}
		// (Asked for before a chunk under it changed: it may not show the change, so made again.)
		if (change != null && when != null && change >= when) {
			since[k] = change;
		}
	}

	/** The tile keyed so came and isn't wanted any more. */
	void forget(long key) {
		asked.remove(key);
		changed.remove(key);
	}
}
