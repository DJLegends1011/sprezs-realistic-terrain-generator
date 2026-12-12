package net.sprezmods.farview.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

/**
 * A server streaming the far land answers each player only as much as a far view ever asks for:
 * a player that repeats itself or asks for more must not get the server to work, or hold memory,
 * for nothing. (FarAsksTest checks that every tile a far view asks for is one the server answers.)
 */
class StreamLimitsTest {
	private final StreamLimits limits = new StreamLimits();
	private final UUID player = UUID.randomUUID(), other = UUID.randomUUID();

	@Test
	void aPlayerIsGreetedAndJoinedOnceAConnection() {
		assertFalse(limits.join(player), "a Join before any Hi");
		assertTrue(limits.greet(player));
		assertFalse(limits.greet(player), "a second Hi");
		assertTrue(limits.join(player));
		assertFalse(limits.join(player), "a second Join");
		// Another player is its own.
		assertTrue(limits.greet(other));
		assertTrue(limits.join(other));
	}

	@Test
	void aPlayerWhoComesBackStartsAfresh() {
		limits.greet(player);
		limits.join(player);
		limits.left(player);
		assertFalse(limits.join(player), "a Join before the new connection's Hi");
		assertTrue(limits.greet(player));
		assertTrue(limits.join(player));
	}

	@Test
	void changedChunksWaitingAreLimitedButTheServersOwnNewsIsNot() {
		StreamLimits.Share share = new StreamLimits.Share();
		int most = FarPayloads.AskEdits.MOST;
		// All a far view asks for as it joins: the server keeps at most 8,192 changed chunks.
		for (int asked = 0; asked < 8192; asked += most) {
			assertTrue(share.takeEdits(Math.min(most, 8192 - asked)));
		}
		int refused = 0;
		for (int i = 0; i < 100; i++) {
			refused += share.takeEdits(most) ? 0 : 1;
		}
		assertTrue(refused > 95, "asks past the limit refused");
		assertTrue(share.editsWaiting() <= StreamLimits.MOST_EDITS_WAITING);
		// Chunks changing meanwhile are still sent.
		int before = share.editsWaiting();
		share.editPushed();
		assertEquals(before + 1, share.editsWaiting());
		// And once they are sent, a player may ask again.
		for (int i = share.editsWaiting(); i > 0; i--) {
			share.editSent();
		}
		assertTrue(share.takeEdits(most));
	}

	@Test
	void aPlayerOfAnotherProtocolIsSaidInTheLogOnceAConnection() {
		assertTrue(limits.mismatch(player));
		for (int i = 0; i < 1000; i++) {
			assertFalse(limits.mismatch(player), "Hi again");
		}
		assertTrue(limits.mismatch(other), "another player");
		limits.left(player);
		assertTrue(limits.mismatch(player), "its next connection");
	}

	/** An ask for tile kind (TileCodec's), n by n of them stride blocks apart from (x0, z0). */
	private static FarPayloads.Ask ask(byte kind, int x0, int z0, int n, int stride) {
		return new FarPayloads.Ask(1, kind, x0, z0, n, stride, 100);
	}

	@Test
	void asksNoFarViewMakesAreRefused() {
		// A level's tile (34 columns 8 blocks apart, a sample round it) is one a far view asks for.
		assertTrue(StreamLimits.reach(ask(TileCodec.COLUMNS, -8, -8, 34, 8)) > 0);
		FarPayloads.Ask[] never = {
				// One column, anywhere: as many tiles as there are places, each kept by the server.
				ask(TileCodec.COLUMNS, 1, 1, 1, 1), ask(TileCodec.COLUMNS, 12_345_678, -3, 1, 1),
				// A far view's size, off its grid; and the largest a far view's size was ever let be.
				ask(TileCodec.COLUMNS, -7, -8, 34, 8), ask(TileCodec.COLUMNS, 0, 0, 512, 1024),
				// A kind of tile there isn't, and a rank that isn't a number.
				ask((byte) 7, -8, -8, 34, 8), new FarPayloads.Ask(1, TileCodec.COLUMNS, -8, -8, 34, 8, Float.NaN),
				new FarPayloads.Ask(1, TileCodec.COLUMNS, -8, -8, 34, 8, Float.POSITIVE_INFINITY) };
		for (FarPayloads.Ask a : never) {
			assertEquals(-1, StreamLimits.reach(a), a.toString());
		}
	}

	@Test
	void aFarViewsTileFarFromThePlayerIsOutOfReach() {
		FarPayloads.Ask level = ask(TileCodec.COLUMNS, -8, -8, 34, 8);
		int reach = StreamLimits.reach(level);
		// It covers -8 to 264 each way.
		assertTrue(StreamLimits.near(level, reach, 100, 100), "the player over it");
		assertTrue(StreamLimits.near(level, reach, 264 + reach + StreamLimits.MARGIN, 0), "as far as its reach and the margin");
		assertFalse(StreamLimits.near(level, reach, 264 + reach + StreamLimits.MARGIN + 1, 0), "a block past them");
		assertFalse(StreamLimits.near(level, reach, 0, -8 - reach - StreamLimits.MARGIN - 1), "the same along z");
		// A continent away: the server would build it for nobody.
		assertFalse(StreamLimits.near(level, reach, 0, 100_000));
		FarPayloads.Ask trees = ask(TileCodec.TREES, 256 * 39_062, 0, 64, 4);
		assertTrue(StreamLimits.reach(trees) > 0);
		assertFalse(StreamLimits.near(trees, StreamLimits.reach(trees), 0, 0));
		// The coarsest level's tiles are a kilometre of samples apart, and reach that much farther.
		FarPayloads.Ask coarse = ask(TileCodec.COLUMNS, 100 * 32_768 - 1024, -1024, 34, 1024);
		assertTrue(StreamLimits.near(coarse, StreamLimits.reach(coarse), 100 * 32_768 - 100_000, 0));
	}

	@Test
	void tilesWaitingAreLimitedUntilSent() {
		StreamLimits.Share share = new StreamLimits.Share();
		for (int i = 0; i < StreamLimits.MOST_TILES_WAITING; i++) {
			assertTrue(share.takeTile());
		}
		// A flood of asks past it holds nothing more.
		for (int i = 0; i < 100_000; i++) {
			assertFalse(share.takeTile());
		}
		assertEquals(StreamLimits.MOST_TILES_WAITING, share.tilesWaiting());
		// Answered and queued, a tile still waits: only once sent may another be asked for.
		assertTrue(share.queueTile(1000));
		assertFalse(share.takeTile(), "queued to be sent, not yet sent");
		share.tileSent(1000);
		assertTrue(share.takeTile());
	}

	@Test
	void bytesOfTilesWaitingToBeSentAreLimited() {
		StreamLimits.Share share = new StreamLimits.Share();
		int tile = 1 << 20, queued = 0;
		while (share.queueTile(tile)) {
			queued++;
		}
		assertTrue(share.tileBytesWaiting() <= StreamLimits.MOST_TILE_BYTES_WAITING, share.tileBytesWaiting() + " bytes waiting");
		assertTrue(queued >= 16, "a far view's few dozen tiles still fit: " + queued);
		// Past it a tile is answered empty, which takes no bytes.
		assertFalse(share.queueTile(tile));
		assertTrue(share.queueTile(0));
		share.tileSent(tile);
		assertTrue(share.queueTile(tile), "once one was sent");
	}

	@Test
	void aPlayerAskingForTilesNoFarViewAsksForIsStoppedAfterAFew() {
		StreamLimits.Share share = new StreamLimits.Share();
		for (int i = 0; i < StreamLimits.MOST_STRIKES; i++) {
			assertFalse(share.strike(), "ask " + i);
		}
		assertTrue(share.strike());
	}

	@Test
	void messagesATickAreLimited() {
		StreamLimits.Share share = new StreamLimits.Share();
		int sent = 0;
		while (share.send()) {
			sent++;
		}
		assertEquals(StreamLimits.MOST_SENDS_A_TICK, sent);
		share.newTick();
		assertTrue(share.send(), "the next tick");
	}
}
