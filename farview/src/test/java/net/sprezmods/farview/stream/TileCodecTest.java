package net.sprezmods.farview.stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.Random;
import java.util.function.IntUnaryOperator;
import java.util.zip.Deflater;

import net.sprezmods.farview.api.FarColumns;
import net.sprezmods.farview.api.FarSource;
import org.junit.jupiter.api.Test;

/**
 * TileCodec packs the far land for the wire and for the disk. What is packed must come back
 * exactly, and bytes that aren't a tile must be refused instead of being read as one.
 */
class TileCodecTest {
	private static final int W = FarColumns.INTS, NONE = Integer.MIN_VALUE;
	private static final IntUnaryOperator SAME = v -> v;

	/** A state or biome number: mostly a small one, sometimes a large one, sometimes none (-1). */
	private static int number(Random r) {
		int k = r.nextInt(10);
		return k == 0 ? -1 : k == 1 ? 90_000 + r.nextInt(9_000) : r.nextInt(300);
	}

	/** A height near the ground, or none. */
	private static int height(Random r, int ground) {
		return r.nextInt(4) == 0 ? NONE : ground + r.nextInt(80) - 20;
	}

	/**
	 * Columns as a source gives them: every field in use, each with some columns that have none of
	 * it, and runs on about a third of the columns, numbered in the columns' order.
	 */
	private static FarColumns columns(long seed, int count) {
		Random r = new Random(seed);
		int[] col = new int[count * W];
		int[] runs = new int[3 * count * 4];
		int ground = 70, made = 0;
		for (int k = 0; k < count; k++) {
			int o = k * W;
			ground += r.nextInt(9) - 4;
			col[o + FarColumns.GROUND] = ground;
			col[o + FarColumns.CAP] = number(r);
			col[o + FarColumns.WATER] = height(r, ground);
			col[o + FarColumns.ICE] = r.nextInt(2);
			col[o + FarColumns.SURFACE] = number(r);
			col[o + FarColumns.SOIL] = number(r);
			col[o + FarColumns.ROCK] = number(r);
			col[o + FarColumns.SOIL_DEPTH] = r.nextInt(7) - 1;
			col[o + FarColumns.BIOME] = number(r);
			col[o + FarColumns.CROWN_BOTTOM] = height(r, ground);
			col[o + FarColumns.CROWN_TOP] = height(r, ground);
			col[o + FarColumns.FOLIAGE] = number(r);
			col[o + FarColumns.TRUNK] = number(r);
			col[o + FarColumns.TRUNK_FOOT] = height(r, ground);
			int many = r.nextInt(3) == 0 ? 1 + r.nextInt(4) : 0;
			col[o + FarColumns.RUNS_FROM] = made;
			col[o + FarColumns.RUNS] = many;
			for (int y = ground; many > 0; many--, made++) {
				runs[3 * made] = y += r.nextInt(5);
				runs[3 * made + 1] = y += 1 + r.nextInt(12);
				runs[3 * made + 2] = number(r);
			}
		}
		return new FarColumns(col, Arrays.copyOf(runs, 3 * made));
	}

	/** Trees as a source gives them, in the square from block (x0, z0). */
	private static int[] trees(long seed, int count, int x0, int z0) {
		Random r = new Random(seed);
		int[] t = new int[count * FarSource.TREE_INTS];
		for (int a = 0; a < t.length; a += FarSource.TREE_INTS) {
			t[a] = x0 + r.nextInt(512);
			t[a + 1] = 60 + r.nextInt(200);
			t[a + 2] = z0 + r.nextInt(512);
			t[a + 3] = r.nextInt(40);
			t[a + 4] = r.nextInt(40) - 20;
			t[a + 5] = r.nextInt(1 << 20) - (1 << 19);
			t[a + 6] = r.nextInt(16);
			t[a + 7] = number(r);
			t[a + 8] = number(r);
			t[a + 9] = r.nextInt();
		}
		return t;
	}

	@Test
	void columnsComeBackAsTheyWentIn() {
		for (int count : new int[] { 0, 1, 16 * 16, 64 * 64 }) {
			FarColumns in = columns(count + 7, count);
			FarColumns out = TileCodec.columns(TileCodec.columns(in, SAME, SAME));
			assertArrayEquals(in.columns(), out.columns(), count + " columns");
			assertArrayEquals(in.runs(), out.runs(), count + " columns' runs");
		}
	}

	@Test
	void columnsAreSentByTheStreamsNumbers() {
		FarColumns in = columns(3, 400);
		// The stream numbers states and biomes its own way; none (-1) stays none.
		FarColumns out = TileCodec.columns(TileCodec.columns(in, s -> s + 1000, b -> b + 5));

		int[] want = in.columns().clone();
		for (int k = 0; k < want.length / W; k++) {
			for (int field : new int[] { FarColumns.CAP, FarColumns.SURFACE, FarColumns.SOIL, FarColumns.ROCK, FarColumns.FOLIAGE, FarColumns.TRUNK }) {
				if (want[k * W + field] >= 0) {
					want[k * W + field] += 1000;
				}
			}
			if (want[k * W + FarColumns.BIOME] >= 0) {
				want[k * W + FarColumns.BIOME] += 5;
			}
		}
		int[] wantRuns = in.runs().clone();
		for (int r = 2; r < wantRuns.length; r += 3) {
			if (wantRuns[r] >= 0) {
				wantRuns[r] += 1000;
			}
		}
		assertArrayEquals(want, out.columns());
		assertArrayEquals(wantRuns, out.runs());
	}

	@Test
	void treesComeBackAsTheyWentIn() {
		for (int count : new int[] { 0, 1, 500 }) {
			int x0 = -4096, z0 = 20480;
			int[] in = trees(count + 11, count, x0, z0);
			assertArrayEquals(in, TileCodec.trees(TileCodec.trees(in, x0, z0, SAME), x0, z0), count + " trees");
		}
	}

	@Test
	void treesAreSentByTheStreamsNumbers() {
		int[] in = trees(5, 200, 0, 0);
		int[] out = TileCodec.trees(TileCodec.trees(in, 0, 0, s -> s + 1000), 0, 0);
		int[] want = in.clone();
		for (int a = 0; a < want.length; a += FarSource.TREE_INTS) {
			for (int field : new int[] { 7, 8 }) {
				if (want[a + field] >= 0) {
					want[a + field] += 1000;
				}
			}
		}
		assertArrayEquals(want, out);
	}

	@Test
	void treesArePlacedFromTheSquareTheyAreReadInto() {
		// Trees are packed by where they stand in their square, so the square's corner is given
		// again to read them.
		int[] in = trees(9, 50, 1024, -2048);
		int[] moved = TileCodec.trees(TileCodec.trees(in, 1024, -2048, SAME), 0, 0);
		for (int a = 0; a < in.length; a += FarSource.TREE_INTS) {
			assertEquals(in[a] - 1024, moved[a]);
			assertEquals(in[a + 1], moved[a + 1]);
			assertEquals(in[a + 2] + 2048, moved[a + 2]);
		}
	}

	@Test
	void landThatRepeatsPacksSmall() {
		// The sea: 64 x 64 columns all alike are 65,536 ints, and far less packed.
		int count = 64 * 64;
		int[] col = new int[count * W];
		for (int k = 0; k < count; k++) {
			int o = k * W;
			col[o + FarColumns.GROUND] = 40;
			col[o + FarColumns.CAP] = -1;
			col[o + FarColumns.WATER] = 63;
			col[o + FarColumns.SURFACE] = 12;
			col[o + FarColumns.SOIL] = 12;
			col[o + FarColumns.ROCK] = 1;
			col[o + FarColumns.SOIL_DEPTH] = 3;
			col[o + FarColumns.BIOME] = 4;
			col[o + FarColumns.CROWN_BOTTOM] = NONE;
			col[o + FarColumns.CROWN_TOP] = NONE;
			col[o + FarColumns.FOLIAGE] = -1;
			col[o + FarColumns.TRUNK] = -1;
			col[o + FarColumns.TRUNK_FOOT] = NONE;
		}
		byte[] packed = TileCodec.columns(new FarColumns(col, new int[0]), SAME, SAME);
		assertTrue(packed.length < 1024, "the sea packed into " + packed.length + " bytes");
		assertArrayEquals(col, TileCodec.columns(packed).columns());
	}

	@Test
	void aTileOfTheOtherKindIsRefused() {
		byte[] columns = TileCodec.columns(columns(1, 16), SAME, SAME);
		byte[] trees = TileCodec.trees(trees(1, 16, 0, 0), 0, 0, SAME);
		assertThrows(IllegalArgumentException.class, () -> TileCodec.trees(columns, 0, 0));
		assertThrows(IllegalArgumentException.class, () -> TileCodec.columns(trees));
	}

	@Test
	void bytesThatAreNoTileAreRefused() {
		byte[] tile = TileCodec.columns(columns(2, 256), SAME, SAME);

		assertThrows(IllegalArgumentException.class, () -> TileCodec.columns(new byte[0]), "nothing");
		assertThrows(IllegalArgumentException.class, () -> TileCodec.columns(Arrays.copyOf(tile, 5)), "less than a header");

		byte[] version = tile.clone();
		version[0]++;
		assertThrows(IllegalArgumentException.class, () -> TileCodec.columns(version), "another version");

		assertThrows(IllegalArgumentException.class, () -> TileCodec.columns(Arrays.copyOf(tile, tile.length / 2)), "cut short");

		// The contents' first byte says how they are deflated: 0 is no way there is.
		byte[] damaged = tile.clone();
		damaged[6] = 0;
		assertThrows(IllegalArgumentException.class, () -> TileCodec.columns(damaged), "damaged");
	}

	// Bytes that say more than they hold: a server's, or a damaged file's.

	/** A tile's bytes with these contents, as TileCodec writes them: the version, the kind, the contents' length, the contents deflated. */
	private static byte[] tile(byte kind, byte[] contents, int saidLength) {
		Deflater deflater = new Deflater();
		deflater.setInput(contents);
		deflater.finish();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.write(1);
		out.write(kind);
		for (int shift = 0; shift < 32; shift += 8) {
			out.write(saidLength >> shift);
		}
		byte[] buf = new byte[4096];
		while (!deflater.finished()) {
			out.write(buf, 0, deflater.deflate(buf));
		}
		deflater.end();
		return out.toByteArray();
	}

	/** Contents: each number as the varint a tile writes it as. */
	private static byte[] numbers(int... numbers) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		for (int v : numbers) {
			while ((v & ~0x7F) != 0) {
				out.write(v & 0x7F | 0x80);
				v >>>= 7;
			}
			out.write(v);
		}
		return out.toByteArray();
	}

	private static byte[] tile(byte kind, byte[] contents) {
		return tile(kind, contents, contents.length);
	}

	/** Read as both kinds: bytes either read, or are refused as no tile. Anything else thrown fails the test. */
	private static void readOrRefuse(byte[] data) {
		try {
			TileCodec.columns(data);
		} catch (IllegalArgumentException e) {
			// Refused.
		}
		try {
			TileCodec.trees(data, 0, 0);
		} catch (IllegalArgumentException e) {
			// Refused.
		}
	}

	@Test
	void aTileSaidToBeLongerThanItsBytesCanHoldIsRefused() {
		// Six bytes of header saying two gigabytes follow: nothing that long may be set aside for it.
		for (int said : new int[] { Integer.MAX_VALUE, -1, Integer.MIN_VALUE, 65 << 20, 1 << 20 }) {
			byte[] data = tile(TileCodec.COLUMNS, new byte[8], said);
			assertThrows(IllegalArgumentException.class, () -> TileCodec.columns(data), "said to hold " + said);
		}
		// And one saying less than it holds.
		assertThrows(IllegalArgumentException.class, () -> TileCodec.columns(tile(TileCodec.COLUMNS, new byte[64], 3)));
	}

	@Test
	void aTileSaidToHoldMoreThanItDoesIsRefused() {
		// 200 million columns, in four bytes.
		assertThrows(IllegalArgumentException.class, () -> TileCodec.columns(tile(TileCodec.COLUMNS, numbers(200_000_000))));
		// A count that reads as negative.
		assertThrows(IllegalArgumentException.class, () -> TileCodec.columns(tile(TileCodec.COLUMNS, numbers(-1))));
		assertThrows(IllegalArgumentException.class, () -> TileCodec.trees(tile(TileCodec.TREES, numbers(-1)), 0, 0));
		// One column more than a far view ever asks for, with bytes enough for them all.
		byte[] many = Arrays.copyOf(numbers(TileCodec.MOST_COLUMNS + 1), 3 + 15 * (TileCodec.MOST_COLUMNS + 1));
		assertThrows(IllegalArgumentException.class, () -> TileCodec.columns(tile(TileCodec.COLUMNS, many)));
		// A number that never ends.
		assertThrows(IllegalArgumentException.class, () -> TileCodec.columns(tile(TileCodec.COLUMNS, new byte[] { -128, -128, -128, -128, -128, -128, 0 })));
		// One column, every field of it there, saying it has a million runs.
		assertThrows(IllegalArgumentException.class, () -> TileCodec.columns(tile(TileCodec.COLUMNS, numbers(1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1_000_000))));
		// One tree, cut off after three of the ten numbers a tree takes.
		assertThrows(IllegalArgumentException.class, () -> TileCodec.trees(tile(TileCodec.TREES, numbers(1, 2, 2, 2)), 0, 0));
		// A whole tile with a byte left over after it.
		byte[] whole = numbers(1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
		assertEquals(1, TileCodec.columns(tile(TileCodec.COLUMNS, whole)).columns().length / W);
		assertThrows(IllegalArgumentException.class, () -> TileCodec.columns(tile(TileCodec.COLUMNS, Arrays.copyOf(whole, whole.length + 1))));
	}

	@Test
	void damagedTilesAreReadOrRefusedAndNothingElse() {
		Random r = new Random(77);
		byte[] columns = TileCodec.columns(columns(21, 64), SAME, SAME), trees = TileCodec.trees(trees(22, 40, 0, 0), 0, 0, SAME);
		for (byte[] whole : new byte[][] { columns, trees }) {
			// Cut off at every length.
			for (int length = 0; length < whole.length; length++) {
				readOrRefuse(Arrays.copyOf(whole, length));
			}
			// Each byte in turn changed.
			for (int at = 0; at < whole.length; at++) {
				byte[] changed = whole.clone();
				changed[at] ^= (byte) (1 << r.nextInt(8));
				readOrRefuse(changed);
			}
		}
		// Contents of any bytes at all, well packed, so it is the reading of them that is tried.
		for (int round = 0; round < 2000; round++) {
			byte[] contents = new byte[r.nextInt(200)];
			r.nextBytes(contents);
			if (r.nextBoolean()) {
				// (Mostly small numbers, as a tile's are, so more of them read as counts that could be.)
				for (int i = 0; i < contents.length; i++) {
					contents[i] &= 0x0F;
				}
			}
			readOrRefuse(tile(r.nextBoolean() ? TileCodec.COLUMNS : TileCodec.TREES, contents));
		}
	}
}
