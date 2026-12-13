package net.sprezmods.farview.stream;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.Function;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.sprezmods.farview.FarEvents;
import net.sprezmods.farview.FarPlatform;
import net.sprezmods.farview.Ranked;
import net.sprezmods.farview.api.FarColumns;
import net.sprezmods.farview.api.FarSource;
import net.sprezmods.farview.source.EditedColumns;
import net.sprezmods.farview.source.EditedIndex;
import net.sprezmods.farview.source.EditedSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The far view on a server that streams the far land (StreamServer): its ground asked of the
 * server, tile by tile, as the far view would ask a generator of its own ({@link RemoteSource}),
 * the most wanted first; the chunks players have changed sent by the server as they change
 * ({@link RemoteEdits}), drawn over it as in singleplayer. Everything the server sends is kept, per
 * world the server streams (sprezfarview/servers/&lt;its id&gt;/ in the game's folder), so joining
 * again asks only for what wasn't sent before.
 */
public final class StreamClient {
	private static final Logger LOGGER = LoggerFactory.getLogger("sprezfarview");
	/**
	 * The most bytes of tiles kept for a server's world (-Dsprezfarview.serverCacheMegabytes, in
	 * megabytes: 2048 unless set): past it no more are kept, and they are thrown away the next time
	 * the world opens (TileStore).
	 */
	private static final long KEPT = Long.getLong("sprezfarview.serverCacheMegabytes", 2048) << 20;
	/**
	 * The most servers' worlds kept (-Dsprezfarview.serverWorldsKept, 8 unless set): opening
	 * another throws away those last opened longest ago, so a server can't fill the disk by naming
	 * a new world each visit.
	 */
	static final int WORLDS_KEPT = Math.max(1, Integer.getInteger("sprezfarview.serverWorldsKept", 8));
	/** When a kept world's folder was last opened (its time; 0 if it can't be read). */
	private static long lastOpened(Path dir) {
		try {
			return Files.getLastModifiedTime(dir).toMillis();
		} catch (IOException e) {
			return 0;
		}
	}

	/** Whether name is a world's id as a folder is named by it. */
	static boolean isWorldId(String name) {
		try {
			return UUID.fromString(name).toString().equals(name);
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	/** The server's world streamed now (from the server's Hello until the player leaves), or null. */
	private static volatile Session session;

	private StreamClient() {
	}

	/** The server's world whose far land the far view can draw now (the server has welcomed this player), or null. */
	public static Session ready() {
		Session s = session;
		return s != null && s.welcomed && !s.closed ? s : null;
	}

	/**
	 * As the client starts: on joining a server that has the far view, it is told this player's far
	 * view can draw its far land (Hi); the server's messages are taken (on the client's thread); and
	 * on leaving, the session is closed.
	 */
	public static void register() {
		FarEvents.CLIENT_JOIN.add(mc -> {
			// (In singleplayer, and to the world's owner opened to LAN, the far view reads the world itself.)
			if (mc.getSingleplayerServer() == null && FarPlatform.get().serverTakes(FarPayloads.Hi.TYPE)) {
				FarPlatform.get().toServer(new FarPayloads.Hi(FarPayloads.PROTOCOL));
			}
		});
		FarEvents.CLIENT_LEAVE.add(mc -> close());
		FarPayloads.onClient(FarPayloads.Hello.TYPE, p -> hello(p));
		FarPayloads.onClient(FarPayloads.Welcome.TYPE, p -> {
			Session s = session;
			if (s != null) {
				s.welcome(p.keep());
			}
		});
		FarPayloads.onClient(FarPayloads.Palette.TYPE, p -> {
			Session s = session;
			if (s != null) {
				s.palette.extend(true, p.statesFrom(), p.states());
				s.palette.extend(false, p.biomesFrom(), p.biomes());
			}
		});
		FarPayloads.onClient(FarPayloads.Tile.TYPE, p -> {
			Session s = session;
			if (s != null) {
				CompletableFuture<byte[]> f = s.pending.remove(p.id());
				if (f != null) {
					f.complete(p.data());
				}
			}
		});
		FarPayloads.onClient(FarPayloads.EditIndex.TYPE, p -> {
			Session s = session;
			if (s != null) {
				s.edits.index(p.keys(), p.stamps());
			}
		});
		FarPayloads.onClient(FarPayloads.Edit.TYPE, p -> {
			Session s = session;
			if (s != null) {
				s.edits.put(p.key(), p.stamp(), p.data());
			}
		});
	}

	/** The server streams the far land: what is kept of its world opened, and the server told how much. */
	private static void hello(FarPayloads.Hello h) {
		close();
		if (h.protocol() != FarPayloads.PROTOCOL || Minecraft.getInstance().getSingleplayerServer() != null) {
			return;
		}
		try {
			Session s = new Session(h.world(), h.describe());
			session = s;
			FarPlatform.get().toServer(new FarPayloads.Join(h.world(), s.palette.stateCount(), s.palette.biomeCount(), s.palette.hash()));
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Far view: couldn't open what is kept of the server's far land", e);
		}
	}

	/** Closes the session open, if any (on leaving, and before another opens). */
	private static void close() {
		Session s = session;
		session = null;
		if (s != null) {
			s.close();
		}
	}

	/** A server's world streamed to this player: what is kept of it, and the tiles asked for and not yet come. */
	public static final class Session {
		/** The world's id as the server gave it, and the server's name for its source (for the log). */
		final UUID world;
		final String describe;
		/** The folder of what is kept of the world: sprezfarview/servers/(its id)/ in the game's folder. */
		private final Path dir;
		/** Kept there: the server's names (palette.txt), tiles (tiles.dat) and changed chunks (edits.dat). */
		final Names palette;
		final TileStore tiles;
		final RemoteEdits edits;
		/**
		 * The tiles asked of the server and not yet come, by the ask's id: each is completed on the
		 * client's thread with the bytes sent (none: the server couldn't make it), or fails as this closes.
		 */
		final ConcurrentHashMap<Integer, CompletableFuture<byte[]>> pending = new ConcurrentHashMap<>();
		/** The id of the last ask made. */
		private final AtomicInteger ids = new AtomicInteger();
		/** The server's ground alone (source() puts the changed chunks over it). */
		private final RemoteSource source;
		/** Whether the server has answered Join (the far view may draw then), and whether this is closed. */
		volatile boolean welcomed, closed;
		/** For the log: tiles the server sent, tiles read from what was kept, and the bytes of those sent. */
		final AtomicLong fromServer = new AtomicLong(), fromKept = new AtomicLong(), bytes = new AtomicLong();
		/** When it opened (System.nanoTime). */
		private final long since = System.nanoTime();

		/** Opens what is kept of the server's world (its folder made if new): names, tiles, changed chunks. */
		Session(UUID world, String describe) throws IOException {
			this.world = world;
			this.describe = describe;
			Path servers = FarPlatform.get().gameDir().resolve("sprezfarview").resolve("servers");
			dir = servers.resolve(world.toString());
			Files.createDirectories(dir);
			// (Its folder's time says when it was last opened.)
			Files.setLastModifiedTime(dir, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
			forgetOldest(servers, WORLDS_KEPT);
			palette = new Names(dir.resolve("palette.txt"));
			tiles = new TileStore(dir.resolve("tiles.dat"), KEPT);
			edits = new RemoteEdits(dir.resolve("edits.dat"), palette::state);
			source = new RemoteSource(this);
		}

		/**
		 * Throws away what is kept of the servers' worlds opened longest ago, past the most to keep:
		 * only the folders named as a world's id, and their files.
		 */
		static void forgetOldest(Path servers, int most) {
			List<Path> worlds = new ArrayList<>();
			try (var list = Files.list(servers)) {
				for (Path p : (Iterable<Path>) list::iterator) {
					if (Files.isDirectory(p) && isWorldId(p.getFileName().toString())) {
						worlds.add(p);
					}
				}
			} catch (IOException e) {
				LOGGER.warn("Far view: couldn't list the servers' worlds kept in {}", servers, e);
				return;
			}
			worlds.sort(java.util.Comparator.comparingLong(StreamClient::lastOpened).reversed());
			for (Path old : worlds.subList(Math.min(most, worlds.size()), worlds.size())) {
				try (var files = Files.list(old)) {
					for (Path f : (Iterable<Path>) files::iterator) {
						Files.deleteIfExists(f);
					}
					Files.deleteIfExists(old);
					LOGGER.info("Far view: threw away the far land kept of a server's world not opened lately ({})", old.getFileName());
				} catch (IOException e) {
					LOGGER.warn("Far view: couldn't throw away {}", old, e);
				}
			}
		}

		/** The server said whether what is kept stands: else it is thrown away. The far view starts drawing. */
		void welcome(boolean keep) {
			if (!keep) {
				palette.clear();
				tiles.clear();
				edits.clear();
			}
			LOGGER.info("Far view: drawing the server's far land ({}), {}", describe, keep ? tiles.count() + " tiles kept from before" : "from nothing");
			welcomed = true;
		}

		/** The far view's source: the server's ground, with the changed chunks it sent over it. */
		public FarSource source() {
			return Boolean.getBoolean("sprezfarview.noEdits") ? source : new EditedSource(source, edits);
		}

		/**
		 * Tile key as read reads it (an IllegalArgumentException if it can't), from what is kept, else
		 * asked of the server: on the far view's threads, which wait for it. The server's bytes are
		 * kept only once they have been read: a tile that can't be read is never drawn from again,
		 * and one kept that can't be (the file damaged) is asked of the server anew.
		 */
		<T> T fetch(TileStore.Key key, double rank, Function<byte[], T> read) {
			byte[] b = tiles.get(key);
			if (b != null) {
				try {
					T tile = read.apply(b);
					fromKept.incrementAndGet();
					return tile;
				} catch (IllegalArgumentException e) {
					LOGGER.warn("Far view: the tile {} kept from the server can't be read ({}): asking for it again", key, e.getMessage());
				}
			}
			for (int attempt = 0;; attempt++) {
				if (closed) {
					throw new IllegalStateException("The server's far land is closed");
				}
				int id = ids.incrementAndGet();
				CompletableFuture<byte[]> f = new CompletableFuture<>();
				pending.put(id, f);
				try {
					FarPlatform.get().toServer(new FarPayloads.Ask(id, key.kind(), key.x0(), key.z0(), key.n(), key.stride(), (float) Math.min(rank, 1e9)));
					b = f.get(60, TimeUnit.SECONDS);
				} catch (TimeoutException e) {
					pending.remove(id);
					if (attempt < 2) {
						continue;
					}
					throw new IllegalStateException("The server didn't send the far land's tile " + key);
				} catch (InterruptedException e) {
					pending.remove(id);
					Thread.currentThread().interrupt();
					throw new IllegalStateException("Interrupted");
				} catch (ExecutionException | RuntimeException e) {
					pending.remove(id);
					throw new IllegalStateException("The server's far land is closed", e);
				}
				if (b.length > 0) {
					T tile;
					try {
						tile = read.apply(b);
					} catch (IllegalArgumentException e) {
						throw new IllegalStateException("The server's tile " + key + " can't be read: " + e.getMessage(), e);
					}
					tiles.put(key, b);
					fromServer.incrementAndGet();
					bytes.addAndGet(b.length);
					return tile;
				}
				// The server couldn't make it (or had too many asks): again in a moment.
				if (attempt >= 3) {
					throw new IllegalStateException("The server couldn't make the far land's tile " + key);
				}
				try {
					Thread.sleep(1000L << attempt);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new IllegalStateException("Interrupted");
				}
			}
		}

		/**
		 * Closes it (on the client's thread): asks still waiting fail, so fetch throws on the far view's
		 * threads; the changed chunks are saved, what came (if anything) is logged, and the files are closed.
		 */
		void close() {
			closed = true;
			for (var f : pending.values()) {
				f.completeExceptionally(new IllegalStateException("closed"));
			}
			pending.clear();
			edits.save();
			if (fromServer.get() + fromKept.get() > 0) {
				LOGGER.info("Far view: from the server's far land ({}): {} tiles sent ({} MB), {} from what was kept, in {} s", describe, fromServer.get(),
						String.format("%.1f", bytes.get() / 1e6), fromKept.get(), (System.nanoTime() - since) / 1_000_000_000L);
			}
			tiles.close();
			palette.close();
		}
	}

	/** Packed columns read, which must be count of them: what was asked for, whatever the server sent. */
	static FarColumns columns(byte[] data, int count) {
		FarColumns c = TileCodec.columns(data);
		if (c.columns().length != count * FarColumns.INTS) {
			throw new IllegalArgumentException(c.columns().length / FarColumns.INTS + " columns where " + count + " were asked for");
		}
		return c;
	}

	/** The server's ground as the far view's source: its tiles, numbered by the server's names (Names). */
	private static final class RemoteSource implements FarSource {
		private final Session session;

		/** The ground of session's world. */
		RemoteSource(Session session) {
			this.session = session;
		}

		/** Kept, or asked of the server at the rank of this thread's work; waits for it (Session.fetch). */
		@Override
		public FarColumns lod(int x0, int z0, int n, int stride) {
			return session.fetch(new TileStore.Key(TileCodec.COLUMNS, x0, z0, n, stride), Ranked.current(), data -> columns(data, n * n));
		}

		/** As lod: kept, or asked of the server. */
		@Override
		public int[] trees(int x0, int z0, int n, int stride) {
			return session.fetch(new TileStore.Key(TileCodec.TREES, x0, z0, n, stride), Ranked.current(), data -> TileCodec.trees(data, x0, z0));
		}

		@Override
		public BlockState state(int i) {
			return session.palette.state(i);
		}

		@Override
		public int stateCount() {
			// (The server names no more states than the game has.)
			return Block.BLOCK_STATE_REGISTRY.size();
		}

		@Override
		public Biome biome(int i) {
			return session.palette.biome(i);
		}

		@Override
		public String describe() {
			return "the server's far land (" + session.describe + ")";
		}
	}

	/**
	 * The server's names, as this game's states and biomes: air for a state the game hasn't (or a
	 * number not named), plains for a biome it hasn't, the first biome named for a number not named.
	 */
	static final class Names extends StreamPalette {
		/**
		 * This game's state for each of the server's state numbers (null until it is named); its biome
		 * for each biome number, looked up when first asked for; and the biomes' names by number. The
		 * names come on the client's thread; the far view's threads read them.
		 */
		private AtomicReferenceArray<BlockState> states;
		private AtomicReferenceArray<Biome> biomes;
		private List<String> biomeNames;

		/** The server's names kept in file, read. */
		Names(Path file) {
			super(file);
		}

		/**
		 * (Made as the first name comes: that may be in the superclass's constructor, reading the file,
		 * before this class's fields would be made.)
		 */
		private void init() {
			if (states == null) {
				states = new AtomicReferenceArray<>(Block.BLOCK_STATE_REGISTRY.size() + 1);
				biomes = new AtomicReferenceArray<>(4096);
				biomeNames = new java.util.concurrent.CopyOnWriteArrayList<>();
			}
		}

		/** A state's name is parsed at once; a biome's is kept, to be looked up when first asked for. */
		@Override
		void named(boolean state, int i, String name) {
			init();
			if (state) {
				if (i < states.length()) {
					states.set(i, parse(name));
				}
			} else {
				biomeNames.add(name);
			}
		}

		/** The arrays made anew, empty. */
		@Override
		void cleared() {
			states = null;
			init();
		}

		/** This game's state for the server's number i: air for one not named, or a name the game hasn't. */
		BlockState state(int i) {
			var s = states;
			BlockState b = s != null && i >= 0 && i < s.length() ? s.get(i) : null;
			return b != null ? b : Blocks.AIR.defaultBlockState();
		}

		/**
		 * This game's biome for the server's number i, looked up in the open level's registry when
		 * first asked for: the first named for a number not named, plains for a name the game hasn't
		 * (or while none is named).
		 */
		Biome biome(int i) {
			var named = biomeNames;
			if (named == null || named.isEmpty()) {
				return fallback();
			}
			if (i < 0 || i >= named.size() || i >= biomes.length()) {
				i = 0;
			}
			Biome b = biomes.get(i);
			if (b == null) {
				b = lookUp(named.get(i));
				biomes.set(i, b);
			}
			return b;
		}

		/** The biome named name in the open level's registry; plains if it has none such. */
		private static Biome lookUp(String name) {
			var level = Minecraft.getInstance().level;
			ResourceLocation id = ResourceLocation.tryParse(name);
			if (level == null || id == null) {
				return fallback();
			}
			Biome b = level.registryAccess().registryOrThrow(Registries.BIOME).get(id);
			return b != null ? b : fallback();
		}

		/** Plains, from the open level's registry (null with no level open). */
		private static Biome fallback() {
			var level = Minecraft.getInstance().level;
			return level == null ? null : level.registryAccess().registryOrThrow(Registries.BIOME).get(Biomes.PLAINS);
		}
	}

	/**
	 * The chunks players have changed, as the server sent them (its index as the world opens, then
	 * each as it changes), kept with the server's tiles (edits.dat) with a stamp of how each stood,
	 * so joining again asks only for those changed since.
	 */
	static final class RemoteEdits implements EditedSource.Edits {
		/** The start of edits.dat: "SFEE", and its format's version (a file with another start is not read). */
		private static final int MAGIC = 0x53464545, VERSION = 1;
		/** The columns of a chunk (16 x 16). */
		private static final int CHUNK_COLUMNS = 256;
		private final Path file;
		/** By chunk key (ChunkPos.pack): its columns, the server's stamp of them, and its bytes as sent. */
		private final ConcurrentHashMap<Long, EditedColumns.Edit> edits = new ConcurrentHashMap<>();
		/** Their summaries, by where they are, measured without the generator (EditedColumns.summary). */
		private final EditedIndex index = new EditedIndex();
		/** The game's state for each of the server's numbers (the session's names). */
		private final java.util.function.IntFunction<BlockState> states;
		private final ConcurrentHashMap<Long, Integer> stamps = new ConcurrentHashMap<>();
		private final ConcurrentHashMap<Long, byte[]> packed = new ConcurrentHashMap<>();
		/** The chunks changed, or let go, since the far view last asked (changed). */
		private final ConcurrentLinkedQueue<Long> changed = new ConcurrentLinkedQueue<>();
		/** Whether anything changed since the file was read or last written. */
		private volatile boolean dirty;

		/**
		 * The changed chunks kept in file, read (none if it isn't there, or isn't of this format),
		 * states numbered as states names them.
		 */
		RemoteEdits(Path file, java.util.function.IntFunction<BlockState> states) {
			this.file = file;
			this.states = states;
			load();
		}

		@Override
		public boolean isEmpty() {
			return edits.isEmpty();
		}

		@Override
		public EditedColumns.Edit get(int cx, int cz) {
			return edits.get(ChunkPos.asLong(cx, cz));
		}

		@Override
		public Long changed() {
			return changed.poll();
		}

		@Override
		public EditedIndex index() {
			return index;
		}

		/** Chunk key held as it stands (e), with its summary. */
		private void hold(long key, EditedColumns.Edit e) {
			edits.put(key, e);
			index.put(ChunkPos.getX(key), ChunkPos.getZ(key), EditedColumns.summary(e, states));
		}

		/** The server's changed chunks and their stamps: those it no longer has let go, those missing or changed since asked for, nearest first. */
		void index(long[] keys, int[] stampsNow) {
			if (keys.length != stampsNow.length) {
				LOGGER.warn("Far view: the server's list of changed chunks has {} chunks and {} stamps: left as it was", keys.length, stampsNow.length);
				return;
			}
			Set<Long> now = new HashSet<>();
			List<Long> wanted = new ArrayList<>();
			for (int i = 0; i < keys.length; i++) {
				now.add(keys[i]);
				Integer had = stamps.get(keys[i]);
				if (had == null || had != stampsNow[i]) {
					wanted.add(keys[i]);
				}
			}
			for (Long k : new ArrayList<>(edits.keySet())) {
				if (!now.contains(k)) {
					remove(k);
				}
			}
			var player = Minecraft.getInstance().player;
			int px = player == null ? 0 : player.getBlockX() >> 4, pz = player == null ? 0 : player.getBlockZ() >> 4;
			wanted.sort(java.util.Comparator.comparingLong(k -> {
				long dx = ChunkPos.getX(k) - px, dz = ChunkPos.getZ(k) - pz;
				return dx * dx + dz * dz;
			}));
			for (int from = 0; from < wanted.size(); from += FarPayloads.AskEdits.MOST) {
				List<Long> part = wanted.subList(from, Math.min(wanted.size(), from + FarPayloads.AskEdits.MOST));
				FarPlatform.get().toServer(new FarPayloads.AskEdits(part.stream().mapToLong(Long::longValue).toArray()));
			}
			LOGGER.info("Far view: the server keeps {} changed chunks; {} kept from before, {} asked for", keys.length, keys.length - wanted.size(), wanted.size());
		}

		/** Chunk key as it stands now (data packed, TileCodec), or no longer changed (empty). */
		void put(long key, int stamp, byte[] data) {
			if (data.length == 0) {
				remove(key);
				return;
			}
			try {
				FarColumns c = columns(data, CHUNK_COLUMNS);
				hold(key, new EditedColumns.Edit(c.columns(), c.runs()));
				stamps.put(key, stamp);
				packed.put(key, data);
				changed.add(key);
				dirty = true;
			} catch (IllegalArgumentException e) {
				LOGGER.warn("Far view: a changed chunk from the server couldn't be read", e);
			}
		}

		/** Chunk key is changed no longer: let go, and the far view told if it had it. */
		private void remove(long key) {
			if (edits.remove(key) != null) {
				index.put(ChunkPos.getX(key), ChunkPos.getZ(key), null);
				changed.add(key);
			}
			stamps.remove(key);
			packed.remove(key);
			dirty = true;
		}

		/** Every changed chunk let go (what is kept of the world no longer stands). */
		void clear() {
			for (Long k : new ArrayList<>(edits.keySet())) {
				remove(k);
			}
		}

		/**
		 * Reads the file: after MAGIC and VERSION, how many chunks, then each one's key, stamp, length
		 * and packed columns. One that can't be read ends it (logged): those read before it stay.
		 */
		private void load() {
			if (!Files.isRegularFile(file)) {
				return;
			}
			try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(Files.newInputStream(file)))) {
				if (in.readInt() != MAGIC || in.readInt() != VERSION) {
					return;
				}
				int n = in.readInt();
				for (int i = 0; i < n; i++) {
					long key = in.readLong();
					int stamp = in.readInt();
					int length = in.readInt();
					if (length < 0 || length > in.available()) {
						throw new IOException("a changed chunk of " + length + " bytes in a file that has " + in.available() + " left");
					}
					byte[] data = new byte[length];
					in.readFully(data);
					FarColumns c = columns(data, CHUNK_COLUMNS);
					hold(key, new EditedColumns.Edit(c.columns(), c.runs()));
					stamps.put(key, stamp);
					packed.put(key, data);
				}
			} catch (IOException | RuntimeException e) {
				LOGGER.warn("Far view: couldn't read {}", file, e);
			}
		}

		/** Writes the file as load reads it, if anything changed since (as the session closes). */
		void save() {
			if (!dirty) {
				return;
			}
			try (DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(file)))) {
				out.writeInt(MAGIC);
				out.writeInt(VERSION);
				List<java.util.Map.Entry<Long, byte[]>> all = new ArrayList<>(packed.entrySet());
				out.writeInt(all.size());
				for (var e : all) {
					out.writeLong(e.getKey());
					out.writeInt(stamps.getOrDefault(e.getKey(), 0));
					out.writeInt(e.getValue().length);
					out.write(e.getValue());
				}
				dirty = false;
			} catch (IOException e) {
				LOGGER.warn("Far view: couldn't keep {}", file, e);
			}
		}
	}
}
