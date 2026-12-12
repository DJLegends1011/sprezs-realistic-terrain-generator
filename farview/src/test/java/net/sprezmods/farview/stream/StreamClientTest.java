package net.sprezmods.farview.stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.sprezmods.farview.FarPlatform;
import net.sprezmods.farview.api.FarColumns;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A player's far view on a server that streams the far land draws what the server sends. A server
 * can be wrong, out of date or hostile, and a file kept on disk can be damaged: whatever comes, a
 * tile that can't be read is never drawn from and never kept, and the far view's threads get the
 * one failure they expect (an IllegalStateException) instead of whatever the bad bytes threw.
 */
class StreamClientTest {
	private static final TileStore.Key KEY = new TileStore.Key(TileCodec.COLUMNS, 64, -128, 4, 2);

	@TempDir
	Path game;
	private StreamClient.Session session;
	/** What the server answers each tile asked of it with, and how many were asked. */
	private Function<FarPayloads.Ask, byte[]> server;
	private int asked;

	/** The loader's part: the game's folder, and messages to the server answered here as a server would. */
	private final class Loader extends FarPlatform {
		@Override
		public Path configDir() {
			return game.resolve("config");
		}

		@Override
		public Path gameDir() {
			return game;
		}

		@Override
		public boolean loaded(String mod) {
			return false;
		}

		@Override
		public String version(String mod) {
			return "?";
		}

		@Override
		public List<Provider> providers() {
			return List.of();
		}

		@Override
		public boolean serverTakes(CustomPacketPayload.Type<?> type) {
			return true;
		}

		@Override
		public void toServer(CustomPacketPayload payload) {
			if (payload instanceof FarPayloads.Ask ask) {
				asked++;
				CompletableFuture<byte[]> waiting = session.pending.remove(ask.id());
				waiting.complete(server.apply(ask));
			}
		}

		@Override
		public void toPlayer(ServerPlayer player, CustomPacketPayload payload) {
		}
	}

	@BeforeEach
	void open() throws IOException {
		FarPlatform.set(new Loader());
		session = new StreamClient.Session(UUID.randomUUID(), "a test");
	}

	@AfterEach
	void close() {
		session.close();
	}

	/** n x n columns of flat ground at height y, packed as a server packs them. */
	private static byte[] flat(int n, int y) {
		int[] col = new int[n * n * FarColumns.INTS];
		for (int k = 0; k < n * n; k++) {
			int o = k * FarColumns.INTS;
			col[o + FarColumns.GROUND] = y;
			col[o + FarColumns.CAP] = -1;
			col[o + FarColumns.WATER] = Integer.MIN_VALUE;
			col[o + FarColumns.CROWN_BOTTOM] = Integer.MIN_VALUE;
			col[o + FarColumns.CROWN_TOP] = Integer.MIN_VALUE;
			col[o + FarColumns.FOLIAGE] = -1;
			col[o + FarColumns.TRUNK] = -1;
			col[o + FarColumns.TRUNK_FOOT] = Integer.MIN_VALUE;
		}
		return TileCodec.columns(new FarColumns(col, new int[0]), s -> s, b -> b);
	}

	private FarColumns fetch() {
		return session.fetch(KEY, 100, data -> StreamClient.columns(data, KEY.n() * KEY.n()));
	}

	@Test
	void aTileFromTheServerIsReadAndKept() {
		server = ask -> flat(4, 70);
		assertEquals(70, fetch().columns()[FarColumns.GROUND]);
		assertEquals(1, asked);
		assertArrayEquals(flat(4, 70), session.tiles.get(KEY));

		// The next time it comes from what is kept: the server isn't asked.
		server = ask -> flat(4, 99);
		assertEquals(70, fetch().columns()[FarColumns.GROUND]);
		assertEquals(1, asked);
	}

	@Test
	void theServerIsAskedForTheTileTheFarViewWants() {
		FarPayloads.Ask[] got = new FarPayloads.Ask[1];
		server = ask -> {
			got[0] = ask;
			return flat(4, 70);
		};
		fetch();
		assertEquals(KEY, got[0].key());
		assertEquals(100, got[0].rank());
	}

	@Test
	void bytesThatAreNoTileAreNeitherDrawnNorKept() {
		server = ask -> new byte[] { 1, 0, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9 };
		assertThrows(IllegalStateException.class, this::fetch);
		assertNull(session.tiles.get(KEY));
		assertFalse(session.tiles.has(KEY));
	}

	@Test
	void aTileOfAnotherSizeThanAskedForIsNeitherDrawnNorKept() {
		// Well formed, but 3 x 3 columns where 4 x 4 were asked for: drawn, it would be read past its end.
		server = ask -> flat(3, 70);
		assertThrows(IllegalStateException.class, this::fetch);
		assertNull(session.tiles.get(KEY));
	}

	@Test
	void aKeptTileThatCantBeReadIsAskedForAgain() {
		session.tiles.put(KEY, new byte[] { 1, 0, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9 });
		server = ask -> flat(4, 81);
		assertEquals(81, fetch().columns()[FarColumns.GROUND]);
		assertEquals(1, asked);
		// And the one that came replaces it.
		assertArrayEquals(flat(4, 81), session.tiles.get(KEY));
		assertEquals(81, fetch().columns()[FarColumns.GROUND]);
		assertEquals(1, asked);
	}

	@Test
	void aChangedChunkThatIsNotAChunksColumnsIsLeftOut() {
		long chunk = 5;
		session.edits.put(chunk, 1, new byte[] { 1, 0, 9, 9, 9, 9, 9, 9, 9, 9, 9, 9 });
		session.edits.put(chunk, 1, flat(4, 70));
		assertEquals(true, session.edits.isEmpty());

		session.edits.put(chunk, 1, flat(16, 70));
		assertFalse(session.edits.isEmpty());
	}

	@Test
	void aListOfChangedChunksThatDoesNotMatchItsStampsIsIgnored() {
		session.edits.put(5, 1, flat(16, 70));
		// Two chunks, one stamp: read as it stands it would look past the stamps' end.
		session.edits.index(new long[] { 9, 5 }, new int[] { 1 });
		assertFalse(session.edits.isEmpty());
	}
}
