package net.sprezmods.farview.stream;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.LoggerFactory;

/**
 * Packed tiles (TileCodec) kept on disk: a server's for its world, a player's for each server
 * (StreamServer, StreamClient). One file, each tile appended as it comes after its key and length;
 * a tile made again (a newer one for the same key) is appended too, and the newest is the one
 * read. The index is read from the file as it opens (a tile cut short by a crash, and what follows,
 * is cut off). (A RandomAccessFile, not a FileChannel: the far view's threads are interrupted as it
 * stops, and an interrupted channel closes itself.)
 * <p>
 * The file has a limit. Once it has grown past it no more tiles are kept (those asked for are made
 * or sent again each time), and it is emptied the next time it opens, to fill with what is wanted
 * then. So it never takes more of the disk than its limit and one tile, however many tiles are
 * asked for while it is open. The index has a limit too, of tiles ({@link #MOST_TILES}), kept the
 * same way: each tile's place in it takes about 100 bytes of memory, more than a small tile takes
 * on disk, so the index of a file full of small tiles would fill the memory long before the file
 * filled its limit.
 */
final class TileStore implements AutoCloseable {
	/** What a tile is: its kind (TileCodec), and the request it answers (FarSource.lod or trees). */
	record Key(byte kind, int x0, int z0, int n, int stride) {
	}

	/** Where a tile's bytes lie in the file (after its header), and how many they are. */
	private record Entry(long at, int length) {
	}

	/**
	 * Each tile is kept after a header of HEADER bytes: MAGIC ("SFT1"), its key (a byte, then four
	 * ints) and its length. No tile is longer than MOST bytes: a header saying so is taken for damage.
	 */
	private static final int MAGIC = 0x53465431, HEADER = 25, MOST = 64 << 20;
	/**
	 * The most tiles kept, unless a store is opened with another limit: about 100 MB of the index in
	 * memory. Tiles average about 9 kB, so a server's 8 GB of them (StreamSettings) comes near it.
	 */
	static final int MOST_TILES = 1 << 20;

	private final Path file;
	/** The file open: read and written under this store's lock. */
	private final RandomAccessFile disk;
	/** Where each key's newest tile lies. */
	private final ConcurrentHashMap<Key, Entry> index = new ConcurrentHashMap<>();
	/** The size (bytes) past which no more is kept, and the file's end now, where the next tile goes. */
	private final long limit;
	private long end;
	/** How many tiles it keeps at the most: at that many, no more are kept. */
	private final int mostTiles;
	/** Whether it has said (in the log, once) that it keeps no more. */
	private boolean full;

	/**
	 * The store in file, opened (made if it isn't there); emptied first if it holds more than limit
	 * bytes, or as it is read if it holds MOST_TILES tiles or more.
	 */
	TileStore(Path file, long limit) throws IOException {
		this(file, limit, MOST_TILES);
	}

	/** The same, keeping mostTiles tiles at the most. */
	TileStore(Path file, long limit, int mostTiles) throws IOException {
		this.file = file;
		this.limit = limit;
		this.mostTiles = mostTiles;
		Files.createDirectories(file.getParent());
		disk = new RandomAccessFile(file.toFile(), "rw");
		if (disk.length() > limit) {
			LoggerFactory.getLogger("sprezfarview").info("Far view: {} held {} MB, more than its {} MB: emptied", file, disk.length() >> 20, limit >> 20);
			disk.setLength(0);
		}
		readIndex();
	}

	/**
	 * The index read from the file, tile by tile from its start. At the first that isn't whole (no
	 * MAGIC, a length that can't be, or one past the file's end) the file is cut off. Once the index
	 * holds mostTiles tiles the file is emptied (it was full, and may hold far more).
	 */
	private void readIndex() throws IOException {
		long size = disk.length(), at = 0;
		byte[] header = new byte[HEADER];
		ByteBuffer h = ByteBuffer.wrap(header);
		while (at + HEADER <= size && index.size() < mostTiles) {
			disk.seek(at);
			disk.readFully(header);
			h.clear();
			if (h.getInt() != MAGIC) {
				break;
			}
			Key k = new Key(h.get(), h.getInt(), h.getInt(), h.getInt(), h.getInt());
			int length = h.getInt();
			if (length < 0 || length > MOST || at + HEADER + length > size) {
				break;
			}
			index.put(k, new Entry(at + HEADER, length));
			at += HEADER + length;
		}
		if (index.size() >= mostTiles) {
			LoggerFactory.getLogger("sprezfarview").info("Far view: {} held {} tiles or more, its most: emptied", file, mostTiles);
			index.clear();
			at = 0;
		}
		if (at < size) {
			disk.setLength(at);
		}
		end = at;
	}

	/** The tile kept for key, or null. */
	byte[] get(Key key) {
		Entry e = index.get(key);
		if (e == null) {
			return null;
		}
		byte[] b = new byte[e.length()];
		synchronized (this) {
			try {
				disk.seek(e.at());
				disk.readFully(b);
			} catch (IOException x) {
				return null;
			}
		}
		return b;
	}

	/** Whether a tile is kept for key. */
	boolean has(Key key) {
		return index.containsKey(key);
	}

	/** Keeps data as key's tile, unless the file has grown past its limit or holds its most tiles. */
	synchronized void put(Key key, byte[] data) {
		if (end > limit || index.size() >= mostTiles) {
			if (!full) {
				full = true;
				LoggerFactory.getLogger("sprezfarview").info("Far view: {} has reached its {} MB or {} tiles: no more tiles are kept in it until it opens again, emptied", file,
						limit >> 20, mostTiles);
			}
			return;
		}
		ByteBuffer b = ByteBuffer.allocate(HEADER + data.length);
		b.putInt(MAGIC).put(key.kind()).putInt(key.x0()).putInt(key.z0()).putInt(key.n()).putInt(key.stride()).putInt(data.length).put(data).flip();
		try {
			long at = end;
			disk.seek(at);
			disk.write(b.array(), 0, b.limit());
			end = at + HEADER + data.length;
			index.put(key, new Entry(at + HEADER, data.length));
		} catch (IOException e) {
			LoggerFactory.getLogger("sprezfarview").warn("Far view: couldn't keep a tile in {}", file, e);
		}
	}

	/** How many tiles are kept, and the file's size (bytes). */
	int count() {
		return index.size();
	}

	/** The file's size (bytes). */
	synchronized long size() {
		return end;
	}

	/** Everything thrown away. */
	synchronized void clear() {
		index.clear();
		try {
			disk.setLength(0);
		} catch (IOException e) {
			LoggerFactory.getLogger("sprezfarview").warn("Far view: couldn't empty {}", file, e);
		}
		end = 0;
		full = false;
	}

	@Override
	public synchronized void close() {
		try {
			disk.close();
		} catch (IOException e) {
			// (Closing anyway.)
		}
	}
}
