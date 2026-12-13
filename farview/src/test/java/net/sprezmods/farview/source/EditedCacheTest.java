package net.sprezmods.farview.source;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.zip.CRC32;

import net.sprezmods.farview.api.FarColumns;
import net.sprezmods.farview.stream.TileCodec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The cache of changed chunks is kept with a world's save and read back as it opens. What is kept
 * must come back as it was; a file that is damaged, cut short or not sound (counts, numbers or
 * heights it can't hold) must be refused whole, so the world is looked over again rather than
 * drawn from it.
 */
class EditedCacheTest {
	private static final int W = FarColumns.INTS;
	private static final List<String> NAMES = List.of("minecraft:grass_block[snowy=false]", "minecraft:dirt", "minecraft:red_concrete");

	/** A chunk's columns packed as the cache keeps them, every state one of the first states names (or none). */
	private static byte[] packed(int states) {
		int[] c = new int[256 * W];
		for (int k = 0; k < 256; k++) {
			int o = k * W;
			c[o + FarColumns.GROUND] = 64 + k % 7;
			c[o + FarColumns.CAP] = -1;
			c[o + FarColumns.WATER] = Integer.MIN_VALUE;
			c[o + FarColumns.SURFACE] = k % states;
			c[o + FarColumns.SOIL] = 1 % states;
			c[o + FarColumns.ROCK] = states - 1;
			c[o + FarColumns.BIOME] = -1;
			c[o + FarColumns.CROWN_BOTTOM] = Integer.MIN_VALUE;
			c[o + FarColumns.CROWN_TOP] = Integer.MIN_VALUE;
			c[o + FarColumns.FOLIAGE] = -1;
			c[o + FarColumns.TRUNK] = -1;
			c[o + FarColumns.TRUNK_FOOT] = Integer.MIN_VALUE;
			c[o + FarColumns.RUNS_FROM] = k;
			c[o + FarColumns.RUNS] = 1;
		}
		int[] runs = new int[3 * 256];
		for (int k = 0; k < 256; k++) {
			runs[3 * k] = 70;
			runs[3 * k + 1] = 130;
			runs[3 * k + 2] = states - 1;
		}
		return TileCodec.columns(new FarColumns(c, runs), s -> s, b -> -1);
	}

	private static EditedCache.Kept kept() {
		return new EditedCache.Kept(1_800_000_000L, "the world of continents", NAMES, new long[] { 7, -9 }, List.of(
				new EditedCache.Chunk(42L, 1_800_000_100L, EditedCache.CHANGED, new EditedColumns.Summary(130, 64, 25, 2, 2), packed(3)),
				new EditedCache.Chunk(-5L, 1_800_000_200L, EditedCache.NEAR, new EditedColumns.Summary(80, 70, 2, 1, -1), packed(2)),
				new EditedCache.Chunk(1L << 40, 1_800_000_300L, EditedCache.CHANGED, new EditedColumns.Summary(-60, -64, 9, 0, 0), new byte[0])));
	}

	/** bytes with their last four (the CRC-32 of the rest) made right again, as a file damaged on purpose would have them. */
	private static byte[] signed(byte[] bytes) {
		CRC32 crc = new CRC32();
		crc.update(bytes, 0, bytes.length - 4);
		ByteBuffer.wrap(bytes).putInt(bytes.length - 4, (int) crc.getValue());
		return bytes;
	}

	@Test
	void whatIsKeptComesBackAsItWas(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("changed").resolve("minecraft").resolve("overworld.dat");
		assertNull(EditedCache.load(file), "no file, nothing kept");
		EditedCache.save(file, kept());
		EditedCache.Kept back = EditedCache.load(file);
		assertEquals(1_800_000_000L, back.looked());
		assertEquals("the world of continents", back.source());
		assertEquals(NAMES, back.names());
		assertArrayEquals(new long[] { 7, -9 }, back.pending());
		assertEquals(3, back.chunks().size());
		for (int i = 0; i < 3; i++) {
			EditedCache.Chunk a = kept().chunks().get(i), b = back.chunks().get(i);
			assertEquals(a.key(), b.key());
			assertEquals(a.time(), b.time());
			assertEquals(a.kind(), b.kind());
			assertEquals(a.summary(), b.summary());
			assertArrayEquals(a.packed(), b.packed());
		}
		assertEquals(List.of(), Arrays.asList(Files.list(file.getParent()).filter(p -> p.toString().endsWith(".part")).toArray()), "nothing left half written");
	}

	@Test
	void aFileOfTheFormerVersionIsReadAndSaysItsColumnsArentMarked() {
		byte[] bytes = EditedCache.write(kept());
		ByteBuffer.wrap(bytes).putInt(4, 1);
		EditedCache.Kept back = EditedCache.read(signed(bytes));
		assertEquals(false, back.marked());
		assertEquals(3, back.chunks().size());
		assertEquals(true, EditedCache.read(EditedCache.write(kept())).marked());
		ByteBuffer.wrap(bytes).putInt(4, 3);
		assertThrows(IllegalArgumentException.class, () -> EditedCache.read(signed(bytes)), "a later version");
	}

	@Test
	void aDamagedFileIsRefused() {
		byte[] bytes = EditedCache.write(kept());
		bytes[bytes.length / 2] ^= 0x10;
		assertThrows(IllegalArgumentException.class, () -> EditedCache.read(bytes));
	}

	@Test
	void aFileCutShortIsRefused() {
		byte[] bytes = EditedCache.write(kept());
		for (int n : new int[] { 0, 3, 11, 40, bytes.length / 2, bytes.length - 1 }) {
			byte[] cut = Arrays.copyOf(bytes, n);
			assertThrows(IllegalArgumentException.class, () -> EditedCache.read(n >= 12 ? signed(cut) : cut), "cut to " + n + " bytes");
		}
	}

	/** Where the chunk count is in kept()'s bytes: after the header, the source, the names and the pending chunks. */
	private static int chunkCountAt() {
		int at = 4 + 4 + 8 + 2 + "the world of continents".length() + 4;
		for (String n : NAMES) {
			at += 2 + n.length();
		}
		return at + 4 + 2 * 8;
	}

	@Test
	void countsTheFileCannotHoldAreRefused() {
		for (int count : new int[] { -1, 4, 1 << 30 }) {
			byte[] bytes = EditedCache.write(kept());
			ByteBuffer.wrap(bytes).putInt(chunkCountAt(), count);
			assertThrows(IllegalArgumentException.class, () -> EditedCache.read(signed(bytes)), count + " chunks");
		}
	}

	@Test
	void aChunkNamingAStateNotNamedIsRefused() {
		EditedCache.Kept k = kept();
		EditedCache.Kept bad = new EditedCache.Kept(k.looked(), k.source(), NAMES.subList(0, 2), k.pending(), k.chunks().subList(0, 1));
		// (Its summary names state 2 of two too.)
		assertThrows(IllegalArgumentException.class, () -> EditedCache.read(EditedCache.write(bad)));
		EditedCache.Kept badColumns = new EditedCache.Kept(k.looked(), k.source(), NAMES.subList(0, 2), k.pending(),
				List.of(new EditedCache.Chunk(1, 1, EditedCache.CHANGED, new EditedColumns.Summary(100, 64, 3, 0, 1), packed(3))));
		assertThrows(IllegalArgumentException.class, () -> EditedCache.read(EditedCache.write(badColumns)));
	}

	@Test
	void aSummaryOutOfTheWorldIsRefused() {
		EditedCache.Kept k = kept();
		for (EditedColumns.Summary s : new EditedColumns.Summary[] { new EditedColumns.Summary(9000, 64, 3, 0, 0), new EditedColumns.Summary(100, 64, 300, 0, 0),
				new EditedColumns.Summary(100, 64, -1, 0, 0) }) {
			EditedCache.Kept bad = new EditedCache.Kept(k.looked(), k.source(), NAMES, k.pending(), List.of(new EditedCache.Chunk(1, 1, EditedCache.CHANGED, s, packed(3))));
			assertThrows(IllegalArgumentException.class, () -> EditedCache.read(EditedCache.write(bad)), s.toString());
		}
	}

	/** packed(3) with every column's biome (where the cache marks which columns differ from the generator's) set to mark. */
	private static byte[] marked(int mark) {
		FarColumns c = TileCodec.columns(packed(3));
		for (int k = 0; k < 256; k++) {
			c.columns()[k * W + FarColumns.BIOME] = mark;
		}
		return TileCodec.columns(c, s -> s, b -> b);
	}

	@Test
	void columnsMarkedOtherwiseThanChangedOrNotAreRefused() {
		EditedCache.columns(marked(0), 3);
		assertThrows(IllegalArgumentException.class, () -> EditedCache.columns(marked(2), 3));
	}

	@Test
	void aChunkKnowsWhichColumnsDiffer() {
		long[] changed = new long[4];
		changed[200 >> 6] |= 1L << (200 & 63);
		EditedColumns.Edit e = new EditedColumns.Edit(new int[256 * W], new int[0], changed);
		assertEquals(true, e.changed(200));
		assertEquals(false, e.changed(199));
		assertEquals(true, new EditedColumns.Edit(new int[256 * W], new int[0]).changed(199), "not known: every column counts");
	}

	@Test
	void columnsThatArentAChunksAreRefused() {
		int[] c = new int[4 * W];
		byte[] four = TileCodec.columns(new FarColumns(c, new int[0]), s -> s, b -> -1);
		assertThrows(IllegalArgumentException.class, () -> EditedCache.columns(four, 3));
		assertThrows(IllegalArgumentException.class, () -> EditedCache.columns(new byte[] { 1, 0, 9, 9, 9, 9 }, 3));
	}
}
