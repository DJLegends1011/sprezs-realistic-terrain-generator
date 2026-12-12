package net.sprezmods.farview;

/**
 * Work for the far view's threads, the most wanted first: its rank is about how far from the
 * camera it lies (blocks, more for what isn't looked at, or is coarse), so the land round the
 * player comes before the horizon whichever part of the far view asks. While it runs, its rank is
 * the thread's ({@link #current}): on a server, the far land is asked of the server by it.
 */
public record Ranked(double rank, Runnable work) implements Runnable, Comparable<Ranked> {
	/** The rank of the work each thread is running (unset outside any). */
	private static final ThreadLocal<Double> RUNNING = new ThreadLocal<>();

	/** Runs the work, its rank the thread's ({@link #current}) until it ends. */
	@Override
	public void run() {
		RUNNING.set(rank);
		try {
			work.run();
		} finally {
			RUNNING.remove();
		}
	}

	/** The rank of the work this thread is doing (0 outside any). */
	public static double current() {
		Double r = RUNNING.get();
		return r == null ? 0 : r;
	}

	/** The lesser rank first: a priority queue hands out the most wanted work (the nearest) before the rest. */
	@Override
	public int compareTo(Ranked o) {
		return Double.compare(rank, o.rank);
	}
}
