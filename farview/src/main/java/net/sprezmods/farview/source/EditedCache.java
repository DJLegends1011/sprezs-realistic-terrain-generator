package net.sprezmods.farview.source;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;

import net.sprezmods.farview.api.FarColumns;
import net.sprezmods.farview.stream.TileCodec;

/**
 * The changed chunks of a world's dimension kept with its save
 * (sprezfarview/changed/namespace/path.dat), so that opening it again neither reads them from the
 * region files nor compares them with the generator: a cache of the save, never trusted over it
 * (EditedChunks looks at a chunk again whenever the save has it from another time than this does).
 * It holds when the world was last looked over and the source it was compared with; the block
 * states' names, numbered (the game's own numbers change with the mods installed); the chunks to
 * look at next time whatever players' time near them (changed as the world closed, not yet looked
 * at); and per chunk its key, when it stood as kept, whether it is changed or nearly
 * ({@link #CHANGED}, {@link #NEAR}), its summary and its columns packed (TileCodec, its states by
 * those names' numbers; in place of biomes, 0 where a column differs from the generator's).
 * <p>
 * The file is untrusted: it is read whole (up to {@link #MOST_FILE} bytes), its CRC-32 checked,
 * and every count, length, number and height checked against its limits and the bytes left before
 * anything is made for it; a chunk's columns are unpacked (TileCodec, which checks its own) and
 * their states' numbers checked against the names. A file that fails any of it is refused whole
 * (an IllegalArgumentException), and the world looked over as if nothing were kept.
 */
final class EditedCache {
	/**
	 * The file's first ints: its mark ("SFVC") and its format's version. Version 1, written before
	 * columns were marked as differing from the generator's, is read too (Kept.marked false).
	 */
	private static final int MAGIC = 0x53465643, VERSION = 2;
	/** The most names, the longest name (chars), the most chunks, the most packed bytes a chunk and the longest file read (bytes). */
	static final int MOST_NAMES = 1 << 16, MOST_NAME = 1024, MOST_CHUNKS = 1 << 22, MOST_PACKED = 1 << 20, MOST_FILE = 1 << 30;
	/** A chunk's kind: changed (drawn as it stands), or nearly (raised a little: changed only beside a changed one). */
	static final int CHANGED = 0, NEAR = 1;
	/** The lowest and highest heights a summary may give (a world is within these). */
	private static final int LOWEST = -4096, HIGHEST = 4096;
	/** The fewest bytes a chunk takes in the file. */
	private static final int CHUNK_BYTES = 8 + 8 + 1 + 3 * 2 + 2 * 4 + 4;

	private EditedCache() {
	}

	/**
	 * A chunk as kept: its key (ChunkPos.pack), when it stood so (seconds since 1970: its save's
	 * time, or when it unloaded), its kind, its summary (states by name number) and its columns
	 * packed (none, empty, where they weren't held).
	 */
	record Chunk(long key, long time, int kind, EditedColumns.Summary summary, byte[] packed) {
	}

	/**
	 * What the file holds: when the world was last looked over (seconds since 1970, 0 never), the
	 * source compared with (its describe()), the names, the chunks to look at next time, the
	 * chunks, and whether their columns are marked as differing from the generator's or not (a
	 * file of version 1: its chunks are looked at again).
	 */
	record Kept(long looked, String source, List<String> names, long[] pending, List<Chunk> chunks, boolean marked) {
		/** What a file of this version holds. */
		Kept(long looked, String source, List<String> names, long[] pending, List<Chunk> chunks) {
			this(looked, source, names, pending, chunks, true);
		}
	}

	/** What file holds, or null if there is none (an IOException if it can't be read, an IllegalArgumentException if it isn't sound). */
	static Kept load(Path file) throws IOException {
		if (!Files.isRegularFile(file)) {
			return null;
		}
		long size = Files.size(file);
		if (size > MOST_FILE) {
			throw new IllegalArgumentException("a cache of changed chunks of " + size + " bytes");
		}
		return read(Files.readAllBytes(file));
	}

	/** Keeps k in file: written beside it, then put in its place whole, so a file half written is never read. */
	static void save(Path file, Kept k) throws IOException {
		Files.createDirectories(file.getParent());
		Path part = file.resolveSibling(file.getFileName() + ".part");
		Files.write(part, write(k));
		Files.move(part, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	/** k as the file's bytes. */
	static byte[] write(Kept k) {
		try {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream(64 + k.chunks().size() * 1024);
			DataOutputStream out = new DataOutputStream(bytes);
			out.writeInt(MAGIC);
			out.writeInt(VERSION);
			out.writeLong(k.looked());
			out.writeUTF(k.source());
			out.writeInt(k.names().size());
			for (String n : k.names()) {
				out.writeUTF(n);
			}
			out.writeInt(k.pending().length);
			for (long p : k.pending()) {
				out.writeLong(p);
			}
			out.writeInt(k.chunks().size());
			for (Chunk c : k.chunks()) {
				EditedColumns.Summary s = c.summary();
				out.writeLong(c.key());
				out.writeLong(c.time());
				out.writeByte(c.kind());
				out.writeShort(s.top());
				out.writeShort(s.ground());
				out.writeShort(s.cover());
				out.writeInt(s.topState());
				out.writeInt(s.sideState());
				out.writeInt(c.packed().length);
				out.write(c.packed());
			}
			CRC32 crc = new CRC32();
			crc.update(bytes.toByteArray());
			out.writeInt((int) crc.getValue());
			return bytes.toByteArray();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** The file's bytes read: an IllegalArgumentException if they aren't a sound file of this format. */
	static Kept read(byte[] data) {
		if (data.length < 12) {
			throw new IllegalArgumentException("a cache of changed chunks cut short");
		}
		CRC32 crc = new CRC32();
		crc.update(data, 0, data.length - 4);
		int stored = (data[data.length - 4] & 0xFF) << 24 | (data[data.length - 3] & 0xFF) << 16 | (data[data.length - 2] & 0xFF) << 8 | data[data.length - 1] & 0xFF;
		if ((int) crc.getValue() != stored) {
			throw new IllegalArgumentException("a damaged cache of changed chunks");
		}
		In in = new In(data, data.length - 4);
		try {
			int version;
			if (in.d.readInt() != MAGIC || (version = in.d.readInt()) != VERSION && version != 1) {
				throw new IllegalArgumentException("not a cache of changed chunks of this version");
			}
			long looked = in.d.readLong();
			String source = in.d.readUTF();
			int nameCount = in.count(MOST_NAMES, 2, "names");
			List<String> names = new ArrayList<>(nameCount);
			for (int i = 0; i < nameCount; i++) {
				String n = in.d.readUTF();
				if (n.length() > MOST_NAME) {
					throw new IllegalArgumentException("a block state's name " + n.length() + " long");
				}
				names.add(n);
			}
			long[] pending = new long[in.count(MOST_CHUNKS, 8, "chunks to look at")];
			for (int i = 0; i < pending.length; i++) {
				pending[i] = in.d.readLong();
			}
			int chunkCount = in.count(MOST_CHUNKS, CHUNK_BYTES, "chunks");
			List<Chunk> chunks = new ArrayList<>(chunkCount);
			for (int i = 0; i < chunkCount; i++) {
				long key = in.d.readLong(), time = in.d.readLong();
				int kind = in.d.readByte();
				int top = in.d.readShort(), ground = in.d.readShort(), cover = in.d.readShort();
				int topState = in.d.readInt(), sideState = in.d.readInt();
				if (kind != CHANGED && kind != NEAR || time < 0 || cover < 0 || cover > 256 || top < LOWEST || top > HIGHEST || ground < LOWEST || ground > HIGHEST
						|| topState < -1 || topState >= nameCount || sideState < -1 || sideState >= nameCount) {
					throw new IllegalArgumentException("a changed chunk kept unsoundly");
				}
				int length = in.d.readInt();
				if (length < 0 || length > MOST_PACKED || length > in.left()) {
					throw new IllegalArgumentException("a changed chunk of " + length + " bytes with " + in.left() + " left");
				}
				byte[] packed = new byte[length];
				in.d.readFully(packed);
				if (length > 0) {
					columns(packed, nameCount);
				}
				chunks.add(new Chunk(key, time, kind, new EditedColumns.Summary(top, ground, cover, topState, sideState), packed));
			}
			if (in.left() != 0) {
				throw new IllegalArgumentException("a cache of changed chunks with " + in.left() + " bytes left over");
			}
			return new Kept(looked, source, names, pending, chunks, version == VERSION);
		} catch (IOException e) {
			throw new IllegalArgumentException("a cache of changed chunks cut short", e);
		}
	}

	/**
	 * A chunk's packed columns unpacked, its states still by name number: an
	 * IllegalArgumentException unless they are a chunk's 16 x 16 columns whose states (and their
	 * runs') are each one of names names, or none, and whose biomes are 0 or none.
	 */
	static FarColumns columns(byte[] packed, int names) {
		FarColumns c = TileCodec.columns(packed);
		int w = FarColumns.INTS;
		int[] col = c.columns(), runs = c.runs();
		if (col.length != 256 * w) {
			throw new IllegalArgumentException("a changed chunk of " + col.length / w + " columns");
		}
		for (int k = 0; k < 256; k++) {
			if (col[k * w + FarColumns.BIOME] < -1 || col[k * w + FarColumns.BIOME] > 0) {
				throw new IllegalArgumentException("a changed chunk with a column marked " + col[k * w + FarColumns.BIOME]);
			}
			for (int f : new int[] { FarColumns.CAP, FarColumns.SURFACE, FarColumns.SOIL, FarColumns.ROCK, FarColumns.FOLIAGE, FarColumns.TRUNK }) {
				if (col[k * w + f] < -1 || col[k * w + f] >= names) {
					throw new IllegalArgumentException("a changed chunk naming state " + col[k * w + f] + " of " + names);
				}
			}
		}
		for (int r = 2; r < runs.length; r += 3) {
			if (runs[r] < -1 || runs[r] >= names) {
				throw new IllegalArgumentException("a changed chunk naming state " + runs[r] + " of " + names);
			}
		}
		return c;
	}

	/** The file's bytes read in order, short of its CRC. */
	private static final class In {
		final DataInputStream d;
		private final ByteArrayInputStream b;

		In(byte[] data, int length) {
			b = new ByteArrayInputStream(data, 0, length);
			d = new DataInputStream(b);
		}

		/** The bytes still to read. */
		int left() {
			return b.available();
		}

		/** How many things follow: no more than most, nor than the bytes left hold at least bytes each. */
		int count(int most, int bytes, String things) throws IOException {
			int n = d.readInt();
			if (n < 0 || n > most || n > left() / bytes) {
				throw new IllegalArgumentException("a cache of changed chunks said to hold " + n + " " + things);
			}
			return n;
		}
	}
}
