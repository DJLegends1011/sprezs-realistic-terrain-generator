package net.sprezmods.farview;

import java.util.HashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongConsumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Work the far view's workers couldn't do while the world was open (a tile, a square of trees):
 * its source threw, say a server that couldn't make its tile. The worker says so (failed); the
 * render thread takes it off what is in flight (drain) and asks for it again a few seconds later
 * (waiting), so a failure leaves a gap for a moment, not for good, and a run of them can't use up
 * the work allowed in flight. Unexpected failures are said in the log now and then; an
 * IllegalStateException, which sources throw as they close or can't serve yet, quietly.
 */
final class Retries {
	private static final Logger LOGGER = LoggerFactory.getLogger("sprezfarview");
	/** How long a failed piece waits before it is asked again (ns). */
	private static final long WAIT = 5_000_000_000L;
	/** How often a failure is said in the log at most (ns), across all the far view's workers. */
	private static final long LOG_EVERY = 30_000_000_000L;
	/** The most failed pieces remembered as waiting: past it, all are asked again. */
	private static final int MOST_WAITING = 4096;
	/** When a failure was last said (System.nanoTime), and those not said since. */
	private static final AtomicLong lastSaid = new AtomicLong(System.nanoTime() - LOG_EVERY);
	private static final AtomicInteger unsaid = new AtomicInteger();

	/** What the pieces are, for the log ("a tile of the far land"). */
	private final String what;
	/** How long a failed piece waits (ns: WAIT, or a test's). */
	private final long wait;
	/** The pieces failed, told by the workers, not yet taken by the render thread. */
	private final ConcurrentLinkedQueue<Long> failed = new ConcurrentLinkedQueue<>();
	/** On the render thread: when each failed piece may be asked for again (System.nanoTime). */
	private final HashMap<Long, Long> until = new HashMap<>();

	Retries(String what) {
		this(what, WAIT);
	}

	/** The same, a failed piece waiting wait ns (tests). */
	Retries(String what, long wait) {
		this.what = what;
		this.wait = wait;
	}

	/** On a worker: the piece keyed so couldn't be made (e: why). */
	void failed(long key, RuntimeException e) {
		failed.add(key);
		if (e instanceof IllegalStateException) {
			return;
		}
		long now = System.nanoTime(), last = lastSaid.get();
		if (now - last >= LOG_EVERY && lastSaid.compareAndSet(last, now)) {
			int more = unsaid.getAndSet(0);
			LOGGER.warn("Far view: couldn't make {}, asked for again in a few seconds{}", what, more > 0 ? " (and " + more + " others since last said)" : "", e);
		} else {
			unsaid.incrementAndGet();
		}
	}

	/** On the render thread: each piece failed since, given to forget (to take it off what is in flight), and held back a while. */
	void drain(LongConsumer forget) {
		long now = System.nanoTime();
		for (Long k = failed.poll(); k != null; k = failed.poll()) {
			forget.accept(k);
			if (until.size() >= MOST_WAITING) {
				until.clear();
			}
			until.put(k, now + wait);
		}
	}

	/** On the render thread: whether the piece keyed so failed lately, and waits before it is asked for again. */
	boolean waiting(long key) {
		if (until.isEmpty()) {
			return false;
		}
		Long t = until.get(key);
		if (t == null) {
			return false;
		}
		if (System.nanoTime() >= t) {
			until.remove(key);
			return false;
		}
		return true;
	}
}
