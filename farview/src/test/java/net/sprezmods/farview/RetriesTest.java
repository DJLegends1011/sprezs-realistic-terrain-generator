package net.sprezmods.farview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * A tile the far view's workers couldn't make leaves a gap for a moment, not for good: it is taken
 * off what is in flight, waits, and is then asked for again.
 */
class RetriesTest {
	@Test
	void aFailedTileIsTakenOffWhatIsInFlightAndWaits() {
		Retries r = new Retries("a test tile", 60_000_000_000L);
		Set<Long> inFlight = new HashSet<>(Set.of(1L, 2L, 3L));
		r.failed(2L, new IllegalStateException("the server couldn't make it"));
		r.failed(3L, new RuntimeException("a source's bug"));
		assertFalse(r.waiting(2L), "nothing waits until the render thread has taken the failures");
		r.drain(inFlight::remove);
		assertEquals(Set.of(1L), inFlight, "the failed tiles are no longer in flight");
		assertTrue(r.waiting(2L));
		assertTrue(r.waiting(3L));
		assertFalse(r.waiting(1L), "a tile that didn't fail doesn't wait");
	}

	@Test
	void aFailedTileIsAskedForAgainOnceItHasWaited() {
		Retries r = new Retries("a test tile", 0);
		r.failed(7L, new IllegalStateException());
		r.drain(k -> {
		});
		assertFalse(r.waiting(7L));
	}
}
