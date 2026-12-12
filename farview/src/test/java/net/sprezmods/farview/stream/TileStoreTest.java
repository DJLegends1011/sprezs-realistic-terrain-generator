package net.sprezmods.farview.stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * TileStore keeps packed tiles in one file that is only ever added to. A tile kept must be the
 * tile read, now and after the game has been closed and opened again, and a file a crash left
 * half written must lose only what was being written. Neither the file nor its index in memory may
 * grow past their limits, however many tiles are asked for, or a player could fill a server's disk
 * or memory.
 */
class TileStoreTest {
	/** What a tile takes in the file besides its bytes: a mark, its key and its length. */
	private static final int HEADER = 25;
	private static final long NO_LIMIT = Long.MAX_VALUE;

	@TempDir
	Path dir;

	private Path file() {
		// (In a folder that isn't there yet: the store makes it.)
		return dir.resolve("farview").resolve("tiles.bin");
	}

	private static TileStore.Key key(int x) {
		return new TileStore.Key(TileCodec.COLUMNS, x, -x, 64, 4);
	}

	private static byte[] bytes(int seed, int length) {
		byte[] b = new byte[length];
		new Random(seed).nextBytes(b);
		return b;
	}

	@Test
	void aTileKeptIsTheTileRead() throws IOException {
		try (TileStore store = new TileStore(file(), NO_LIMIT)) {
			assertNull(store.get(key(1)));
			assertFalse(store.has(key(1)));

			store.put(key(1), bytes(1, 300));
			store.put(key(2), bytes(2, 0));
			store.put(key(3), bytes(3, 70_000));

			assertArrayEquals(bytes(1, 300), store.get(key(1)));
			assertArrayEquals(bytes(2, 0), store.get(key(2)));
			assertArrayEquals(bytes(3, 70_000), store.get(key(3)));
			assertTrue(store.has(key(2)));
			assertNull(store.get(key(4)));
			assertEquals(3, store.count());
			assertEquals(3 * HEADER + 300 + 70_000, store.size());
		}
	}

	@Test
	void everyPartOfAKeyTellsTilesApart() throws IOException {
		try (TileStore store = new TileStore(file(), NO_LIMIT)) {
			TileStore.Key[] keys = {
					new TileStore.Key(TileCodec.COLUMNS, 0, 0, 64, 4),
					new TileStore.Key(TileCodec.TREES, 0, 0, 64, 4),
					new TileStore.Key(TileCodec.COLUMNS, 256, 0, 64, 4),
					new TileStore.Key(TileCodec.COLUMNS, 0, 256, 64, 4),
					new TileStore.Key(TileCodec.COLUMNS, 0, 0, 32, 4),
					new TileStore.Key(TileCodec.COLUMNS, 0, 0, 64, 8),
			};
			for (int k = 0; k < keys.length; k++) {
				store.put(keys[k], bytes(k, 40 + k));
			}
			for (int k = 0; k < keys.length; k++) {
				assertArrayEquals(bytes(k, 40 + k), store.get(keys[k]), "key " + k);
			}
		}
	}

	@Test
	void tilesAreStillThereWhenTheFileIsOpenedAgain() throws IOException {
		try (TileStore store = new TileStore(file(), NO_LIMIT)) {
			for (int k = 0; k < 20; k++) {
				store.put(key(k), bytes(k, 100 * k));
			}
		}
		try (TileStore store = new TileStore(file(), NO_LIMIT)) {
			assertEquals(20, store.count());
			for (int k = 0; k < 20; k++) {
				assertArrayEquals(bytes(k, 100 * k), store.get(key(k)), "tile " + k);
			}
			assertEquals(Files.size(file()), store.size());
		}
	}

	@Test
	void aTileMadeAgainReplacesTheOneKept() throws IOException {
		try (TileStore store = new TileStore(file(), NO_LIMIT)) {
			store.put(key(1), bytes(1, 500));
			store.put(key(2), bytes(2, 500));
			store.put(key(1), bytes(3, 200));
			assertArrayEquals(bytes(3, 200), store.get(key(1)));
			assertEquals(2, store.count());
		}
		// The older one is still in the file, before the newer: the newer is the one read.
		try (TileStore store = new TileStore(file(), NO_LIMIT)) {
			assertArrayEquals(bytes(3, 200), store.get(key(1)));
			assertArrayEquals(bytes(2, 500), store.get(key(2)));
			assertEquals(2, store.count());
		}
	}

	@Test
	void aTileCutShortByACrashIsDroppedAndTheRestKept() throws IOException {
		try (TileStore store = new TileStore(file(), NO_LIMIT)) {
			store.put(key(1), bytes(1, 300));
			store.put(key(2), bytes(2, 300));
			store.put(key(3), bytes(3, 300));
		}
		long whole = Files.size(file());
		try (RandomAccessFile f = new RandomAccessFile(file().toFile(), "rw")) {
			f.setLength(whole - 10);
		}

		try (TileStore store = new TileStore(file(), NO_LIMIT)) {
			assertEquals(2, store.count());
			assertArrayEquals(bytes(1, 300), store.get(key(1)));
			assertArrayEquals(bytes(2, 300), store.get(key(2)));
			assertNull(store.get(key(3)));
			// The half-written tile is cut off, so the next one kept follows a whole one.
			assertEquals(2 * (HEADER + 300), Files.size(file()));
			store.put(key(4), bytes(4, 50));
		}
		try (TileStore store = new TileStore(file(), NO_LIMIT)) {
			assertEquals(3, store.count());
			assertArrayEquals(bytes(4, 50), store.get(key(4)));
		}
	}

	@Test
	void whatFollowsBytesThatAreNoTileIsDropped() throws IOException {
		try (TileStore store = new TileStore(file(), NO_LIMIT)) {
			store.put(key(1), bytes(1, 300));
		}
		Files.write(file(), new byte[100], StandardOpenOption.APPEND);

		try (TileStore store = new TileStore(file(), NO_LIMIT)) {
			assertEquals(1, store.count());
			assertArrayEquals(bytes(1, 300), store.get(key(1)));
			assertEquals(HEADER + 300, Files.size(file()));
		}
	}

	@Test
	void aFileOverItsLimitIsEmptiedAsItOpens() throws IOException {
		try (TileStore store = new TileStore(file(), NO_LIMIT)) {
			store.put(key(1), bytes(1, 1000));
			store.put(key(2), bytes(2, 1000));
		}
		long size = Files.size(file());

		// At its limit it is kept.
		try (TileStore store = new TileStore(file(), size)) {
			assertEquals(2, store.count());
		}
		try (TileStore store = new TileStore(file(), size - 1)) {
			assertEquals(0, store.count());
			assertEquals(0, store.size());
			assertEquals(0, Files.size(file()));
			store.put(key(3), bytes(3, 10));
			assertArrayEquals(bytes(3, 10), store.get(key(3)));
		}
	}

	@Test
	void pastItsLimitNoMoreTilesAreKeptUntilItOpensAgain() throws IOException {
		// However many tiles are asked for while it is open, it takes its limit of the disk and
		// one tile more at most.
		long limit = 10 * (HEADER + 1000);
		try (TileStore store = new TileStore(file(), limit)) {
			for (int k = 0; k < 100; k++) {
				store.put(key(k), bytes(k, 1000));
			}
			assertEquals(11, store.count());
			assertEquals(11 * (HEADER + 1000), store.size());
			assertEquals(store.size(), Files.size(file()));
			// Those kept before it filled are still read; the rest were never kept.
			assertArrayEquals(bytes(10, 1000), store.get(key(10)));
			assertNull(store.get(key(11)));
			assertFalse(store.has(key(99)));
		}
		// Opened again it is emptied, as a file over its limit is, and keeps what is wanted now.
		try (TileStore store = new TileStore(file(), limit)) {
			assertEquals(0, store.count());
			store.put(key(99), bytes(99, 1000));
			assertArrayEquals(bytes(99, 1000), store.get(key(99)));
		}
	}

	@Test
	void atItsMostTilesNoMoreAreKeptUntilItOpensAgain() throws IOException {
		try (TileStore store = new TileStore(file(), NO_LIMIT, 10)) {
			for (int k = 0; k < 100; k++) {
				store.put(key(k), bytes(k, 40));
			}
			assertEquals(10, store.count());
			assertArrayEquals(bytes(9, 40), store.get(key(9)));
			assertFalse(store.has(key(10)));
		}
		// Opened again it is emptied (it was full), and keeps what is wanted now.
		try (TileStore store = new TileStore(file(), NO_LIMIT, 10)) {
			assertEquals(0, store.count());
			assertEquals(0, Files.size(file()));
			store.put(key(99), bytes(99, 40));
			assertArrayEquals(bytes(99, 40), store.get(key(99)));
		}
	}

	@Test
	void aFileOfMoreTilesThanItsMostIsEmptiedAsItOpensNotReadIntoMemory() throws IOException {
		// More empty tiles than the most a store keeps, in a file well under its size limit (a
		// header each): their index would take far more memory than the file takes disk.
		int tiles = TileStore.MOST_TILES + TileStore.MOST_TILES / 8;
		Files.createDirectories(file().getParent());
		try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file()), 1 << 20))) {
			for (int k = 0; k < tiles; k++) {
				out.writeInt(0x53465431);
				out.writeByte(TileCodec.COLUMNS);
				out.writeInt(k);
				out.writeInt(0);
				out.writeInt(1);
				out.writeInt(1);
				out.writeInt(0);
			}
		}
		assertEquals((long) tiles * HEADER, Files.size(file()));
		try (TileStore store = new TileStore(file(), 8192L << 20)) {
			assertEquals(0, store.count());
			assertEquals(0, Files.size(file()));
			store.put(key(1), bytes(1, 300));
			assertArrayEquals(bytes(1, 300), store.get(key(1)));
		}
	}

	@Test
	void emptiedWhileOpenItKeepsTilesAgain() throws IOException {
		long limit = 2 * (HEADER + 1000);
		try (TileStore store = new TileStore(file(), limit)) {
			for (int k = 0; k < 10; k++) {
				store.put(key(k), bytes(k, 1000));
			}
			assertEquals(3, store.count());
			store.clear();
			store.put(key(7), bytes(7, 1000));
			assertArrayEquals(bytes(7, 1000), store.get(key(7)));
		}
	}

	@Test
	void clearedItHoldsNothingAndKeepsWhatComesAfter() throws IOException {
		try (TileStore store = new TileStore(file(), NO_LIMIT)) {
			store.put(key(1), bytes(1, 300));
			store.clear();
			assertEquals(0, store.count());
			assertEquals(0, store.size());
			assertNull(store.get(key(1)));
			store.put(key(2), bytes(2, 300));
			assertArrayEquals(bytes(2, 300), store.get(key(2)));
		}
		try (TileStore store = new TileStore(file(), NO_LIMIT)) {
			assertEquals(1, store.count());
			assertArrayEquals(bytes(2, 300), store.get(key(2)));
		}
	}
}
