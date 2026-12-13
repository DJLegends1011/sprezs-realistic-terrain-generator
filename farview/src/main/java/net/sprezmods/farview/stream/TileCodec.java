package net.sprezmods.farview.stream;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.function.IntUnaryOperator;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import net.sprezmods.farview.api.FarColumns;
import net.sprezmods.farview.api.FarSource;

/**
 * The far land packed small, as a server sends it to its players and both keep it on disk
 * (StreamServer, StreamClient, TileStore), and as a world's changed chunks are kept with its save
 * (EditedCache): a source's columns ({@link FarColumns}, a changed chunk's too) or its trees. Each of the columns' fields is a plane of its own, row by row: the
 * ground as steps from the column before, the water's and crowns' heights from the column's
 * ground, states and biomes by the stream's numbers (StreamPalette), then each column's runs in
 * turn; varints, then deflated. A column's first run isn't sent: they come in order.
 * <p>
 * Packed bytes come from a server or from a file on disk, so reading them trusts nothing they say:
 * bytes that aren't a whole, well-formed tile are refused with an IllegalArgumentException, and
 * nothing is set aside for them beyond what bytes of their length could unpack to.
 */
public final class TileCodec {
	/** What a tile holds: columns (FarSource.lod) or trees (FarSource.trees). */
	static final byte COLUMNS = 0, TREES = 1;
	/** The packed format's version, a tile's first byte: a tile of another is refused. */
	private static final byte VERSION = 1;
	/** The ints a column takes. */
	private static final int W = FarColumns.INTS;
	/** The most bytes a tile's contents may unpack to. */
	private static final int MOST_UNPACKED = 64 << 20;
	/** Deflate packs no more tightly than this (1032 to 1): contents said to be longer can't be in the bytes given. */
	private static final int MOST_RATIO = 1032;
	/** The most columns a tile holds (512 x 512, the largest a far view asks for), and the most trees. */
	static final int MOST_COLUMNS = 512 * 512, MOST_TREES = 1 << 20;
	/** The fewest bytes a column takes (a byte for each of its 15 planes), a run (3) and a tree (10). */
	private static final int COLUMN_BYTES = 15, RUN_BYTES = 3, TREE_BYTES = 10;

	private TileCodec() {
	}

	/** Columns as the source gives them, its states and biomes renumbered by state and biome. */
	public static byte[] columns(FarColumns c, IntUnaryOperator state, IntUnaryOperator biome) {
		int[] col = c.columns(), runs = c.runs();
		int count = col.length / W;
		Out out = new Out(count * 12 + runs.length * 2 + 64);
		out.varint(count);
		int prev = 64;
		for (int k = 0; k < count; k++) {
			int g = col[k * W + FarColumns.GROUND];
			out.zigzag(g - prev);
			prev = g;
		}
		states(out, col, count, FarColumns.CAP, state);
		heights(out, col, count, FarColumns.WATER);
		for (int k = 0; k < count; k++) {
			out.varint(col[k * W + FarColumns.ICE]);
		}
		states(out, col, count, FarColumns.SURFACE, state);
		states(out, col, count, FarColumns.SOIL, state);
		states(out, col, count, FarColumns.ROCK, state);
		for (int k = 0; k < count; k++) {
			out.zigzag(col[k * W + FarColumns.SOIL_DEPTH]);
		}
		for (int k = 0; k < count; k++) {
			int b = col[k * W + FarColumns.BIOME];
			out.varint(b < 0 ? 0 : biome.applyAsInt(b) + 1);
		}
		heights(out, col, count, FarColumns.CROWN_BOTTOM);
		heights(out, col, count, FarColumns.CROWN_TOP);
		states(out, col, count, FarColumns.FOLIAGE, state);
		states(out, col, count, FarColumns.TRUNK, state);
		heights(out, col, count, FarColumns.TRUNK_FOOT);
		for (int k = 0; k < count; k++) {
			out.varint(col[k * W + FarColumns.RUNS]);
		}
		for (int k = 0; k < count; k++) {
			int o = k * W, ground = col[o + FarColumns.GROUND];
			for (int r = col[o + FarColumns.RUNS_FROM]; r < col[o + FarColumns.RUNS_FROM] + col[o + FarColumns.RUNS]; r++) {
				int y0 = runs[3 * r], y1 = runs[3 * r + 1], s = runs[3 * r + 2];
				out.zigzag(y0 - ground);
				out.zigzag(y1 - y0);
				out.varint(s < 0 ? 0 : state.applyAsInt(s) + 1);
			}
		}
		return out.deflated(COLUMNS);
	}

	/** Columns as packed, states and biomes by the stream's numbers. */
	public static FarColumns columns(byte[] data) {
		In in = new In(inflate(data, COLUMNS));
		int count = in.count(MOST_COLUMNS, COLUMN_BYTES, "columns");
		int[] col = new int[count * W];
		int prev = 64;
		for (int k = 0; k < count; k++) {
			prev += in.zigzag();
			col[k * W + FarColumns.GROUND] = prev;
		}
		states(in, col, count, FarColumns.CAP);
		heights(in, col, count, FarColumns.WATER);
		for (int k = 0; k < count; k++) {
			col[k * W + FarColumns.ICE] = in.varint();
		}
		states(in, col, count, FarColumns.SURFACE);
		states(in, col, count, FarColumns.SOIL);
		states(in, col, count, FarColumns.ROCK);
		for (int k = 0; k < count; k++) {
			col[k * W + FarColumns.SOIL_DEPTH] = in.zigzag();
		}
		for (int k = 0; k < count; k++) {
			col[k * W + FarColumns.BIOME] = in.varint() - 1;
		}
		heights(in, col, count, FarColumns.CROWN_BOTTOM);
		heights(in, col, count, FarColumns.CROWN_TOP);
		states(in, col, count, FarColumns.FOLIAGE);
		states(in, col, count, FarColumns.TRUNK);
		heights(in, col, count, FarColumns.TRUNK_FOOT);
		// Each column's runs, of which there can be no more than the bytes still to read hold.
		int total = 0, most = in.left() / RUN_BYTES;
		for (int k = 0; k < count; k++) {
			int many = in.varint();
			if (many < 0 || many > most - total) {
				throw new IllegalArgumentException("a far view tile with more runs than it holds");
			}
			col[k * W + FarColumns.RUNS_FROM] = total;
			col[k * W + FarColumns.RUNS] = many;
			total += many;
		}
		int[] runs = new int[3 * total];
		for (int k = 0; k < count; k++) {
			int o = k * W, ground = col[o + FarColumns.GROUND];
			for (int r = col[o + FarColumns.RUNS_FROM]; r < col[o + FarColumns.RUNS_FROM] + col[o + FarColumns.RUNS]; r++) {
				int y0 = ground + in.zigzag();
				runs[3 * r] = y0;
				runs[3 * r + 1] = y0 + in.zigzag();
				runs[3 * r + 2] = in.varint() - 1;
			}
		}
		in.end();
		return new FarColumns(col, runs);
	}

	/** A source's trees ({@link FarSource#TREE_INTS} ints each) in the square from block (x0, z0), their states renumbered by state. */
	static byte[] trees(int[] t, int x0, int z0, IntUnaryOperator state) {
		int k = FarSource.TREE_INTS, count = t.length / k;
		Out out = new Out(count * 14 + 16);
		out.varint(count);
		int prevY = 64;
		for (int a = 0; a < count * k; a += k) {
			out.zigzag(t[a] - x0);
			out.zigzag(t[a + 2] - z0);
			out.zigzag(t[a + 1] - prevY);
			prevY = t[a + 1];
			out.zigzag(t[a + 3]);
			out.zigzag(t[a + 4]);
			out.zigzag(t[a + 5]);
			out.zigzag(t[a + 6]);
			out.varint(t[a + 7] < 0 ? 0 : state.applyAsInt(t[a + 7]) + 1);
			out.varint(t[a + 8] < 0 ? 0 : state.applyAsInt(t[a + 8]) + 1);
			out.zigzag(t[a + 9]);
		}
		return out.deflated(TREES);
	}

	/** Trees as packed, in the square from block (x0, z0). */
	static int[] trees(byte[] data, int x0, int z0) {
		In in = new In(inflate(data, TREES));
		int count = in.count(MOST_TREES, TREE_BYTES, "trees"), k = FarSource.TREE_INTS;
		int[] t = new int[count * k];
		int prevY = 64;
		for (int a = 0; a < count * k; a += k) {
			t[a] = x0 + in.zigzag();
			t[a + 2] = z0 + in.zigzag();
			prevY += in.zigzag();
			t[a + 1] = prevY;
			t[a + 3] = in.zigzag();
			t[a + 4] = in.zigzag();
			t[a + 5] = in.zigzag();
			t[a + 6] = in.zigzag();
			t[a + 7] = in.varint() - 1;
			t[a + 8] = in.varint() - 1;
			t[a + 9] = in.zigzag();
		}
		in.end();
		return t;
	}

	/** A plane of states (-1 for none), renumbered. */
	private static void states(Out out, int[] col, int count, int field, IntUnaryOperator state) {
		for (int k = 0; k < count; k++) {
			int s = col[k * W + field];
			out.varint(s < 0 ? 0 : state.applyAsInt(s) + 1);
		}
	}

	/** A plane of states read into each column's field (-1 for none). */
	private static void states(In in, int[] col, int count, int field) {
		for (int k = 0; k < count; k++) {
			col[k * W + field] = in.varint() - 1;
		}
	}

	/** A plane of heights (Integer.MIN_VALUE for none) from each column's ground. */
	private static void heights(Out out, int[] col, int count, int field) {
		for (int k = 0; k < count; k++) {
			int h = col[k * W + field];
			if (h == Integer.MIN_VALUE) {
				out.varint(0);
			} else {
				out.varint(1 + zigzag(h - col[k * W + FarColumns.GROUND]));
			}
		}
	}

	/** A plane of heights read (Integer.MIN_VALUE for none), each from its column's ground, read before it. */
	private static void heights(In in, int[] col, int count, int field) {
		for (int k = 0; k < count; k++) {
			int v = in.varint();
			col[k * W + field] = v == 0 ? Integer.MIN_VALUE : col[k * W + FarColumns.GROUND] + unzigzag(v - 1);
		}
	}

	/** v folded to an unsigned int (0, -1, 1, -2 become 0, 1, 2, 3): small numbers make short varints. */
	private static int zigzag(int v) {
		return v << 1 ^ v >> 31;
	}

	/** The signed int that zigzag folded to v. */
	private static int unzigzag(int v) {
		return v >>> 1 ^ -(v & 1);
	}

	/** The packed bytes' contents, checked to be of the kind asked for. */
	private static byte[] inflate(byte[] data, byte kind) {
		if (data.length < 6 || data[0] != VERSION || data[1] != kind) {
			throw new IllegalArgumentException("not a far view tile of kind " + kind);
		}
		int size = (data[2] & 0xFF) | (data[3] & 0xFF) << 8 | (data[4] & 0xFF) << 16 | (data[5] & 0xFF) << 24;
		if (size < 0 || size > MOST_UNPACKED) {
			throw new IllegalArgumentException("a far view tile said to hold " + size + " bytes");
		}
		if (size > (long) (data.length - 6) * MOST_RATIO) {
			throw new IllegalArgumentException("a far view tile cut short");
		}
		byte[] raw = new byte[size];
		Inflater inflater = new Inflater();
		try {
			inflater.setInput(data, 6, data.length - 6);
			int n = 0;
			while (n < size) {
				int got = inflater.inflate(raw, n, size - n);
				if (got == 0 && (inflater.finished() || inflater.needsInput())) {
					break;
				}
				n += got;
			}
			if (n != size) {
				throw new IllegalArgumentException("a far view tile cut short");
			}
			if (inflater.inflate(new byte[1]) != 0) {
				throw new IllegalArgumentException("a far view tile longer than it says");
			}
		} catch (DataFormatException e) {
			throw new IllegalArgumentException("a damaged far view tile", e);
		} finally {
			inflater.end();
		}
		return raw;
	}

	/** Varints written into a growing array. */
	private static final class Out {
		/** The bytes, and how many of them are written. */
		private byte[] b;
		private int n;

		/** Room for size bytes to begin with (64 at least): it grows as it fills. */
		Out(int size) {
			b = new byte[Math.max(64, size)];
		}

		/** v as a varint: seven bits a byte, the lowest first, the top bit set on all but the last byte. */
		void varint(int v) {
			if (n + 5 > b.length) {
				b = Arrays.copyOf(b, b.length * 2);
			}
			while ((v & ~0x7F) != 0) {
				b[n++] = (byte) (v & 0x7F | 0x80);
				v >>>= 7;
			}
			b[n++] = (byte) v;
		}

		/** A signed int: folded (zigzag), then as a varint. */
		void zigzag(int v) {
			varint(TileCodec.zigzag(v));
		}

		/** The contents deflated, after a header: the version, the kind, the contents' length. */
		byte[] deflated(byte kind) {
			Deflater deflater = new Deflater(5);
			try {
				deflater.setInput(b, 0, n);
				deflater.finish();
				ByteArrayOutputStream out = new ByteArrayOutputStream(n / 3 + 64);
				out.write(VERSION);
				out.write(kind);
				out.write(n);
				out.write(n >> 8);
				out.write(n >> 16);
				out.write(n >> 24);
				byte[] buf = new byte[65536];
				while (!deflater.finished()) {
					int got = deflater.deflate(buf);
					out.write(buf, 0, got);
				}
				return out.toByteArray();
			} finally {
				deflater.end();
			}
		}
	}

	/** Varints read from an array. */
	private static final class In {
		/** The bytes, and how many of them are read. */
		private final byte[] b;
		private int n;

		/** Reads b from its start. */
		In(byte[] b) {
			this.b = b;
		}

		/** The next varint; an IllegalArgumentException if the bytes end within it or it runs past five. */
		int varint() {
			int v = 0, shift = 0;
			while (true) {
				// (An int is five bytes at most.)
				if (n >= b.length || shift > 28) {
					throw new IllegalArgumentException("a far view tile cut short");
				}
				byte x = b[n++];
				v |= (x & 0x7F) << shift;
				if (x >= 0) {
					return v;
				}
				shift += 7;
			}
		}

		/** The bytes still to read. */
		int left() {
			return b.length - n;
		}

		/** Everything has been read: there must be nothing left. */
		void end() {
			if (n != b.length) {
				throw new IllegalArgumentException("a far view tile with " + left() + " bytes left over");
			}
		}

		/** How many things follow: no more than most, nor than the bytes still to read hold at least bytes each. */
		int count(int most, int bytes, String things) {
			int count = varint();
			if (count < 0 || count > most || count > left() / bytes) {
				throw new IllegalArgumentException("a far view tile said to hold " + count + " " + things);
			}
			return count;
		}

		/** The next signed int (a varint, unfolded). */
		int zigzag() {
			return unzigzag(varint());
		}
	}
}
