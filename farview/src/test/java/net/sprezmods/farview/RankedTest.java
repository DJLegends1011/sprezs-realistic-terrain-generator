package net.sprezmods.farview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.PriorityBlockingQueue;

import org.junit.jupiter.api.Test;

/**
 * Ranked orders the far view's work so the land round the player is made before the horizon, and
 * tells work that is running how wanted it is.
 */
class RankedTest {
	@Test
	void theLowestRankComesFirst() {
		PriorityBlockingQueue<Ranked> queue = new PriorityBlockingQueue<>();
		List<Double> ran = new ArrayList<>();
		for (double rank : new double[] { 300, 16, 4096, 0, 128 }) {
			queue.add(new Ranked(rank, () -> ran.add(rank)));
		}
		while (!queue.isEmpty()) {
			queue.poll().run();
		}
		assertEquals(List.of(0.0, 16.0, 128.0, 300.0, 4096.0), ran);
	}

	@Test
	void runningWorkKnowsItsRank() {
		double[] seen = { -1 };
		assertEquals(0, Ranked.current());
		new Ranked(250, () -> seen[0] = Ranked.current()).run();
		assertEquals(250, seen[0]);
		assertEquals(0, Ranked.current());
	}

	@Test
	void theRankIsForgottenWhenTheWorkFails() {
		Ranked failing = new Ranked(250, () -> {
			throw new IllegalStateException("failed");
		});
		assertThrows(IllegalStateException.class, failing::run);
		assertEquals(0, Ranked.current());
	}
}
