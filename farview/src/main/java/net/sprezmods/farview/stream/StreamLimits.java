package net.sprezmods.farview.stream;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import net.sprezmods.farview.FarAsks;

/**
 * What a player may ask of a server streaming the far land, besides its share of bytes a second:
 * one greeting and one join a connection; tiles of the shapes a far view asks for, near the player
 * (FarAsks); so many tiles and changed chunks waiting to be sent; and so many messages a tick. A
 * player's far view never needs more; a player sending more would only have the server work, and
 * hold memory, for nothing.
 */
final class StreamLimits {
	/**
	 * The most changed chunks one player may have waiting to be sent: all a far view asks for as it
	 * joins a server of up to some ten thousand (EditedChunks), with room for chunks changing
	 * meanwhile. On a server of more, the asks past it are dropped: those chunks come as they change,
	 * or as the player joins again.
	 */
	static final int MOST_EDITS_WAITING = 12_000;
	/**
	 * The most tiles one player may have asked for and not yet been sent (waiting for the samplers,
	 * or to be sent): an ask past it is dropped. Each of a far view's threads waits for the tile it
	 * asked for, so it has a few dozen waiting at the most.
	 */
	static final int MOST_TILES_WAITING = 2048;
	/**
	 * The most bytes of tiles waiting to be sent to one player: a tile that would take it past this
	 * is sent empty instead, and the far view asks for it again in a moment. A far view has a few
	 * dozen tiles waiting, the largest about a megabyte.
	 */
	static final long MOST_TILE_BYTES_WAITING = 32L << 20;
	/**
	 * The most asks for tiles no far view asks for (FarAsks) a player may make: past it, the server
	 * streams to it no more until it joins again.
	 */
	static final int MOST_STRIKES = 64;
	/**
	 * How far past a tile's reach (FarAsks) the player may be (blocks): the camera's lead over where
	 * the server last heard the player was, flying fast with asks waiting their turn on the far
	 * view's threads.
	 */
	static final int MARGIN = 1024;
	/** The most messages sent one player a tick, however small: a flood of empty answers stays off the server's thread. */
	static final int MOST_SENDS_A_TICK = 256;
	/** What a message costs of a player's share of bytes besides its data: its framing, so empty ones aren't free. */
	static final int MESSAGE_COST = 64;

	/** The players greeted (answered a Hi) and joined since they came, and those told apart for another protocol, by id. */
	private final Set<UUID> greeted = ConcurrentHashMap.newKeySet(), joined = ConcurrentHashMap.newKeySet(), mismatched = ConcurrentHashMap.newKeySet();

	/** A player's Hi: whether to answer it (the first of its connection only). */
	boolean greet(UUID player) {
		return greeted.add(player);
	}

	/** A player's Hi in another protocol: whether to say so in the log (the first of its connection only). */
	boolean mismatch(UUID player) {
		return mismatched.add(player);
	}

	/** A player's Join: whether to take it (once a connection, after a Hi was answered). */
	boolean join(UUID player) {
		return greeted.contains(player) && joined.add(player);
	}

	/** The player has left: when it comes back it may greet and join again. */
	void left(UUID player) {
		greeted.remove(player);
		joined.remove(player);
		mismatched.remove(player);
	}

	/**
	 * How far from the player a far view asks for tile a at the most (blocks, FarAsks.reach), or -1
	 * if no far view asks for one like it (nor gives it a rank that isn't a number).
	 */
	static int reach(FarPayloads.Ask a) {
		if (a.kind() != TileCodec.COLUMNS && a.kind() != TileCodec.TREES || !Float.isFinite(a.rank())) {
			return -1;
		}
		return FarAsks.reach(a.kind() == TileCodec.TREES, a.x0(), a.z0(), a.n(), a.stride());
	}

	/** Whether tile a lies within reach blocks of a player at (x, z), and MARGIN more, along x and along z. */
	static boolean near(FarPayloads.Ask a, int reach, double x, double z) {
		return FarAsks.distance(a.x0(), a.z0(), a.n(), a.stride(), x, z) <= (double) reach + MARGIN;
	}

	/** One player's tiles and changed chunks waiting to be sent, its asks that no far view makes, and its messages this tick. */
	static final class Share {
		/** Changed chunks waiting to be sent to it, asked for or pushed. */
		private final AtomicInteger editsWaiting = new AtomicInteger();
		/** Tiles it asked for and hasn't been sent, and the bytes of those queued to be sent. */
		private final AtomicInteger tilesWaiting = new AtomicInteger();
		private final AtomicLong tileBytesWaiting = new AtomicLong();
		/** Its asks for tiles no far view asks for. */
		private final AtomicInteger strikes = new AtomicInteger();
		/** On the server's thread: messages sent to it this tick. */
		private int sendsThisTick;

		/** A player asked for n changed chunks: whether they may wait to be sent (counted if so). */
		boolean takeEdits(int n) {
			if (editsWaiting.addAndGet(n) > MOST_EDITS_WAITING) {
				editsWaiting.addAndGet(-n);
				return false;
			}
			return true;
		}

		/** A chunk changed and is to be sent to the player: counted, never refused (the server's own news). */
		void editPushed() {
			editsWaiting.incrementAndGet();
		}

		/** A changed chunk was sent. */
		void editSent() {
			editsWaiting.decrementAndGet();
		}

		/** The changed chunks waiting to be sent to it. */
		int editsWaiting() {
			return editsWaiting.get();
		}

		/** The player asked for a tile: whether it may wait to be answered (counted if so, until it is sent). */
		boolean takeTile() {
			if (tilesWaiting.incrementAndGet() > MOST_TILES_WAITING) {
				tilesWaiting.decrementAndGet();
				return false;
			}
			return true;
		}

		/**
		 * A tile it asked for is answered with bytes: whether they may be queued to be sent (counted
		 * if so), else it is to be answered empty.
		 */
		boolean queueTile(int bytes) {
			if (tileBytesWaiting.addAndGet(bytes) > MOST_TILE_BYTES_WAITING) {
				tileBytesWaiting.addAndGet(-bytes);
				return false;
			}
			return true;
		}

		/** A tile of these bytes was sent: counted out, so another may be asked for. */
		void tileSent(int bytes) {
			tileBytesWaiting.addAndGet(-bytes);
			tilesWaiting.decrementAndGet();
		}

		/** The tiles asked for and not yet sent. */
		int tilesWaiting() {
			return tilesWaiting.get();
		}

		/** The bytes of the tiles queued to be sent. */
		long tileBytesWaiting() {
			return tileBytesWaiting.get();
		}

		/** The player asked for a tile no far view asks for: whether it has now asked for more than MOST_STRIKES. */
		boolean strike() {
			return strikes.incrementAndGet() > MOST_STRIKES;
		}

		/** On the server's thread, as a tick starts: none sent yet this tick. */
		void newTick() {
			sendsThisTick = 0;
		}

		/** On the server's thread: whether another message may be sent this tick, counted if so. */
		boolean send() {
			if (sendsThisTick >= MOST_SENDS_A_TICK) {
				return false;
			}
			sendsThisTick++;
			return true;
		}
	}
}
