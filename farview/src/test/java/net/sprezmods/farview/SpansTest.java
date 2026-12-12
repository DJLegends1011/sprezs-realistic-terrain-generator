package net.sprezmods.farview;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * Spans hands out room in the far view's vertex buffers. Two tiles given the same room would draw
 * over each other, and room that isn't joined up again when given back would run out though the
 * buffer is empty.
 */
class SpansTest {
	@Test
	void roomIsHandedOutFromTheStartWithoutOverlap() {
		Spans spans = new Spans(100);
		assertEquals(0, spans.take(30));
		assertEquals(30, spans.take(50));
		assertEquals(80, spans.take(20));
	}

	@Test
	void thereIsNoneWhenNoRunIsLongEnough() {
		Spans spans = new Spans(100);
		assertEquals(0, spans.take(60));
		assertEquals(-1, spans.take(41));
		// (And asking didn't take any.)
		assertEquals(60, spans.take(40));
		assertEquals(-1, spans.take(1));
	}

	@Test
	void theFirstRunLongEnoughIsTaken() {
		Spans spans = new Spans(100);
		spans.take(10);
		spans.take(30);
		spans.take(60);
		spans.give(0, 10);
		spans.give(40, 60);
		// 20 doesn't fit the 10 free at the start.
		assertEquals(40, spans.take(20));
		assertEquals(0, spans.take(10));
		assertEquals(60, spans.take(40));
	}

	@Test
	void roomGivenBackJoinsItsNeighbours() {
		Spans spans = new Spans(90);
		spans.take(30);
		spans.take(30);
		spans.take(30);
		// The two ends first, then the middle between them: one run of 90 again.
		spans.give(0, 30);
		spans.give(60, 30);
		assertEquals(-1, spans.take(31));
		spans.give(30, 30);
		assertEquals(0, spans.take(90));
	}

	@Test
	void roomGivenBackJoinsTheRunBeforeOrAfterAlone() {
		Spans spans = new Spans(90);
		spans.take(90);
		spans.give(0, 30);
		spans.give(30, 30);
		assertEquals(0, spans.take(60));

		spans.give(30, 30);
		spans.give(0, 30);
		assertEquals(0, spans.take(60));
	}

	@Test
	void givingBackNothingChangesNothing() {
		Spans spans = new Spans(10);
		spans.take(10);
		spans.give(4, 0);
		spans.give(4, -3);
		assertEquals(-1, spans.take(1));
	}
}
