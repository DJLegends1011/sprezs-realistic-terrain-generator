package net.sprezmods.farview.source;

import java.util.concurrent.ConcurrentHashMap;

/**
 * The changed chunks' summaries (EditedColumns.Summary) by where they are, for the far view's
 * threads to ask, several at once and without locks, what was built under a stretch of columns:
 * held in cells of {@link #CELL} x {@link #CELL} chunks (128 blocks a side), each an array made
 * anew whenever one of its chunks changes, so a reader holds one as it was. A stretch with no
 * changed chunk under it costs a lookup a cell; the widest columns (256 blocks) cover four.
 */
public final class EditedIndex {
	/** Chunks a cell a side. */
	public static final int CELL = 8;
	/** The cells with a changed chunk in them, by key (cell x and z, as ChunkPos.pack packs a chunk's). */
	private final ConcurrentHashMap<Long, EditedColumns.Summary[]> cells = new ConcurrentHashMap<>();
	/** How many chunks are held. */
	private volatile int size;

	/** A cell's key. */
	private static long key(int qx, int qz) {
		return (long) qx & 0xFFFFFFFFL | ((long) qz & 0xFFFFFFFFL) << 32;
	}

	/** Whether no chunk is held. */
	public boolean isEmpty() {
		return size == 0;
	}

	/** How many chunks are held. */
	public int size() {
		return size;
	}

	/** How many cells hold a chunk. */
	public int cells() {
		return cells.size();
	}

	/** The summaries of cell (qx, qz) (chunk (cx, cz) at [(cz & 7) * 8 + (cx & 7)]), or null if none of its chunks is held. Not to be changed. */
	public EditedColumns.Summary[] cell(int qx, int qz) {
		return cells.get(key(qx, qz));
	}

	/** Chunk (cx, cz)'s summary, or null if it isn't held. */
	public EditedColumns.Summary get(int cx, int cz) {
		EditedColumns.Summary[] c = cells.get(key(cx >> 3, cz >> 3));
		return c == null ? null : c[(cz & 7) * CELL + (cx & 7)];
	}

	/** Whether a chunk is held under blocks x0 to x1, z0 to z1 (x1 and z1 not included). */
	public boolean any(int x0, int z0, int x1, int z1) {
		if (size == 0) {
			return false;
		}
		int qx0 = x0 >> 7, qz0 = z0 >> 7, qx1 = (x1 - 1) >> 7, qz1 = (z1 - 1) >> 7;
		if ((long) (qx1 - qx0 + 1) * (qz1 - qz0 + 1) > cells.size()) {
			// (Fewer cells held than the stretch covers: those looked over instead.)
			for (Long k : cells.keySet()) {
				int qx = (int) (long) k, qz = (int) (k >> 32);
				if (qx >= qx0 && qx <= qx1 && qz >= qz0 && qz <= qz1 && anyIn(cells.get(k), qx, qz, x0, z0, x1, z1)) {
					return true;
				}
			}
			return false;
		}
		for (int qz = qz0; qz <= qz1; qz++) {
			for (int qx = qx0; qx <= qx1; qx++) {
				if (anyIn(cells.get(key(qx, qz)), qx, qz, x0, z0, x1, z1)) {
					return true;
				}
			}
		}
		return false;
	}

	/** Whether cell c (qx, qz) holds a chunk under blocks x0 to x1, z0 to z1. */
	private static boolean anyIn(EditedColumns.Summary[] c, int qx, int qz, int x0, int z0, int x1, int z1) {
		if (c == null) {
			return false;
		}
		int cx0 = Math.max(qx * CELL, x0 >> 4), cx1 = Math.min(qx * CELL + CELL - 1, (x1 - 1) >> 4);
		int cz0 = Math.max(qz * CELL, z0 >> 4), cz1 = Math.min(qz * CELL + CELL - 1, (z1 - 1) >> 4);
		for (int cz = cz0; cz <= cz1; cz++) {
			for (int cx = cx0; cx <= cx1; cx++) {
				if (c[(cz & 7) * CELL + (cx & 7)] != null) {
					return true;
				}
			}
		}
		return false;
	}

	/** Chunk (cx, cz) held with summary s, or let go (s null). */
	public synchronized void put(int cx, int cz, EditedColumns.Summary s) {
		long k = key(cx >> 3, cz >> 3);
		EditedColumns.Summary[] old = cells.get(k);
		int at = (cz & 7) * CELL + (cx & 7);
		if (old == null && s == null || old != null && old[at] == s) {
			return;
		}
		EditedColumns.Summary[] c = old == null ? new EditedColumns.Summary[CELL * CELL] : old.clone();
		size += (s != null ? 1 : 0) - (c[at] != null ? 1 : 0);
		c[at] = s;
		boolean empty = true;
		for (EditedColumns.Summary x : c) {
			empty &= x == null;
		}
		if (empty) {
			cells.remove(k);
		} else {
			cells.put(k, c);
		}
	}

	/** Every chunk let go. */
	public synchronized void clear() {
		cells.clear();
		size = 0;
	}
}
