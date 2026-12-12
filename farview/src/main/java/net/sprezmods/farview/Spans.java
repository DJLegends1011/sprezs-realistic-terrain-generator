package net.sprezmods.farview;

import java.util.Map;
import java.util.TreeMap;

/** Room in a buffer of a fixed size: runs of it handed out first fit, and taken back (neighbouring free runs joined). */
final class Spans {
	/** Free runs: start to length. */
	private final TreeMap<Integer, Integer> free = new TreeMap<>();

	/** A buffer of size, all of it free. */
	Spans(int size) {
		free.put(0, size);
	}

	/** The start of a run of n, or -1 if there is none that long. */
	int take(int n) {
		for (Map.Entry<Integer, Integer> e : free.entrySet()) {
			if (e.getValue() >= n) {
				int start = e.getKey(), length = e.getValue();
				free.remove(start);
				if (length > n) {
					free.put(start + n, length - n);
				}
				return start;
			}
		}
		return -1;
	}

	/** Takes back the run of n from start (as take gave it): free again, joined to the free runs beside it. */
	void give(int start, int n) {
		if (n <= 0) {
			return;
		}
		Map.Entry<Integer, Integer> before = free.floorEntry(start), after = free.ceilingEntry(start);
		if (after != null && after.getKey() == start + n) {
			n += after.getValue();
			free.remove(after.getKey());
		}
		if (before != null && before.getKey() + before.getValue() == start) {
			free.put(before.getKey(), before.getValue() + n);
		} else {
			free.put(start, n);
		}
	}
}
