package net.sprezmods.farview;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Stale says which tiles are to be made again after a chunk under them changed. A tile asked for
 * before the change shows the land as it was, so when it comes its slot must stay marked until one
 * asked for afterwards does.
 */
class StaleTest {
	private static final long KEY = 42;

	/** Waits for the clock Stale reads to move on, so "before" and "after" are told apart. */
	private static void tick() {
		long from = System.nanoTime();
		while (System.nanoTime() == from) {
			Thread.onSpinWait();
		}
	}

	@Test
	void aSlotIsStaleOnceMarked() {
		Stale stale = new Stale(4);
		assertFalse(stale.is(2));
		stale.mark(2);
		assertTrue(stale.is(2));
		assertFalse(stale.is(1));
	}

	@Test
	void aTileAskedForAfterTheChangeMakesItsSlotFresh() {
		Stale stale = new Stale(4);
		stale.mark(2);
		tick();
		stale.asked(KEY);
		stale.came(2, KEY, true);
		assertFalse(stale.is(2));
	}

	@Test
	void aTileAskedForBeforeTheChangeLeavesItsSlotStale() {
		Stale stale = new Stale(4);
		stale.asked(KEY);
		tick();
		stale.mark(2);
		stale.came(2, KEY, true);
		assertTrue(stale.is(2));

		// The one asked for since does make it fresh.
		tick();
		stale.asked(KEY);
		stale.came(2, KEY, true);
		assertFalse(stale.is(2));
	}

	@Test
	void anotherTileComingIntoTheSlotMakesItFresh() {
		Stale stale = new Stale(4);
		stale.asked(KEY);
		tick();
		stale.mark(2);
		// Not the tile the slot held: the mark was for that one.
		stale.came(2, KEY, false);
		assertFalse(stale.is(2));
	}

	@Test
	void aTileBeingMadeAsAChunkUnderItChangesComesStale() {
		Stale stale = new Stale(4);
		stale.asked(KEY);
		tick();
		// No slot holds it yet: nothing to mark till it comes.
		stale.changed(KEY);
		stale.came(2, KEY, false);
		assertTrue(stale.is(2));

		// Made again, asked for since: fresh.
		tick();
		stale.asked(KEY);
		stale.came(2, KEY, true);
		assertFalse(stale.is(2));
	}

	@Test
	void aChangeUnderATileNotBeingMadeMarksNothing() {
		Stale stale = new Stale(4);
		stale.changed(KEY);
		tick();
		stale.asked(KEY);
		stale.came(2, KEY, false);
		assertFalse(stale.is(2));
	}

	@Test
	void aTileAskedForAgainAfterTheChangeComesFresh() {
		Stale stale = new Stale(4);
		stale.asked(KEY);
		tick();
		stale.changed(KEY);
		tick();
		stale.asked(KEY);
		stale.came(2, KEY, false);
		assertFalse(stale.is(2));
	}

	@Test
	void aTileNobodyAskedForLeavesItsSlotStale() {
		Stale stale = new Stale(4);
		stale.mark(2);
		tick();
		stale.asked(KEY);
		stale.forget(KEY);
		stale.came(2, KEY, true);
		assertTrue(stale.is(2));
	}
}
