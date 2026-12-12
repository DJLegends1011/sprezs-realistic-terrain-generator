package net.sprezmods.farview.stream;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongConsumer;
import java.util.zip.CRC32;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.storage.LevelResource;
import net.sprezmods.farview.FarEvents;
import net.sprezmods.farview.FarPlatform;
import net.sprezmods.farview.api.FarColumns;
import net.sprezmods.farview.api.FarSource;
import net.sprezmods.farview.source.EditedChunks;
import net.sprezmods.farview.source.EditedColumns;
import net.sprezmods.farview.source.EditedSource;
import net.sprezmods.farview.source.FarSources;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The far view's server half: a server streaming the far land (StreamSettings) to its players'
 * far views, which on a server have no generator of their own (and so the world's generator and
 * its data stay on the server). A player's far view asks for the tiles it wants as it would ask a
 * generator, the most wanted first (StreamClient); the server samples each from its overworld's own
 * source (FarSources: the generator of the mod that makes it, else the game's noise) on threads of
 * its own, each player's most wanted first and the players in turn, keeps it in memory and on disk
 * with the world (sprezfarview/stream/), and sends it to every player who asks for it, so each tile
 * is sampled once for them all. The chunks players change (EditedChunks, looked at on the server
 * as in singleplayer) are sent as their columns as they change, and each player's far view draws
 * them over the tiles. At most StreamSettings.bytesPerSecond a second go to each player.
 */
public final class StreamServer {
	private static final Logger LOGGER = LoggerFactory.getLogger("sprezfarview");
	/** The format of what is kept on disk: a change throws it away. */
	private static final int FORMAT = 1;
	/** An empty answer: the tile couldn't be had, or not now. */
	private static final byte[] EMPTY = new byte[0];
	/** The running server's stream, or null (no server, streaming off, or its far land can't be read). */
	private static volatile StreamServer current;

	final MinecraftServer server;
	/** The overworld: the one level whose far land is streamed. */
	private final ServerLevel level;
	private final StreamSettings settings;
	/** The overworld's source, and the numbering tiles and changed chunks are given in (the changed chunks' source, which numbers the game's states after the generator's). */
	private final FarSource source, numbering;
	/** The chunks players have changed, or null with edits off (-Dsprezfarview.noEdits). */
	private final EditedChunks edits;
	/** The stream's state and biome numbers (palette.txt), and its tiles on disk (tiles.dat) and in memory. */
	private final StreamPalette.Numbering palette;
	private final TileStore store;
	private final Memory memory;
	/** The world's id for its streamed far land, and its source's name: each player is told both (Hello). */
	private final UUID world;
	private final String describe;
	/** Two threads that read tiles from disk and pack changed chunks, off the server's thread. */
	private final ExecutorService readers;
	/** The samplers' threads, each running work. */
	private final List<Thread> workers = new ArrayList<>();
	/** The players streamed to (from their Join until they leave), by player id. */
	private final Map<UUID, Viewer> viewers = new ConcurrentHashMap<>();
	/** Who has been greeted and joined, and what each may ask for besides. */
	private final StreamLimits limits = new StreamLimits();
	/** The tiles being sampled now, each completed with its packed bytes: another ask for one waits on it. */
	private final ConcurrentHashMap<TileStore.Key, CompletableFuture<byte[]>> making = new ConcurrentHashMap<>();
	/** Changed chunks packed (TileCodec), made as first wanted and again as they change. */
	private final ConcurrentHashMap<Long, byte[]> editBytes = new ConcurrentHashMap<>();
	/** editChanged, as the one object the changed chunks are told to tell, and at the end to stop telling. */
	private final LongConsumer editListener = this::editChanged;
	/** The source's states and biomes as the stream numbers them (0 not yet known, else the number and 1). */
	private final java.util.concurrent.atomic.AtomicIntegerArray stateNumbers;
	/** The source's biomes as the stream numbers them, each worked out when first met. */
	private final ConcurrentHashMap<Integer, Integer> biomeNumbers = new ConcurrentHashMap<>();
	/** The players' asks waiting for the samplers (theirs, under this lock), and whose turn is next. */
	private final Object queue = new Object();
	/** Under the queue's lock: where among the viewers the samplers look first for the next ask. */
	private int turn;
	/** The server is stopping: the samplers end. */
	private volatile boolean closed;
	private final Stats stats = new Stats();
	/** Numbers asks and sends as they are made: of two of the same rank, the earlier goes first. */
	private final AtomicLong seq = new AtomicLong();
	/** On the server's thread: when the log last had a report (System.nanoTime), and the bytes sent then. */
	private long lastReport = System.nanoTime(), reportedSent;

	/**
	 * Starts streaming level's far land from the source found: the chunks players changed opened over
	 * it, what is kept with the world opened (or thrown away, if what makes the far land changed), and
	 * the samplers' and readers' threads started.
	 */
	private StreamServer(MinecraftServer server, ServerLevel level, FarSources.Found found, StreamSettings settings) throws IOException {
		this.server = server;
		this.level = level;
		this.settings = settings;
		this.source = found.source();
		var spawn = level.getSharedSpawnPos();
		FarSource withEdits = EditedChunks.open(level, source, spawn.getX() >> 4, spawn.getZ() >> 4, false);
		this.edits = withEdits instanceof EditedSource && EditedChunks.current() != null ? EditedChunks.current() : null;
		this.numbering = edits != null ? edits.source() : source;
		this.stateNumbers = new java.util.concurrent.atomic.AtomicIntegerArray(Math.max(1, numbering.stateCount()));
		this.describe = source.describe();
		Path dir = server.getWorldPath(LevelResource.ROOT).resolve("sprezfarview").resolve("stream");
		Files.createDirectories(dir);
		this.world = identify(dir, fingerprint(found));
		this.palette = new StreamPalette.Numbering(dir.resolve("palette.txt"));
		try {
			this.store = new TileStore(dir.resolve("tiles.dat"), (long) settings.diskMegabytes << 20);
		} catch (Throwable t) {
			// (The names' file let go too, so the next start can open it again.)
			palette.close();
			throw t;
		}
		this.memory = new Memory((long) settings.memoryMegabytes << 20);
		this.readers = Executors.newFixedThreadPool(2, r -> thread(r, "Far view stream reader"));
		for (int i = 0; i < settings.threadCount(); i++) {
			Thread t = thread(this::work, "Far view stream");
			workers.add(t);
			t.start();
		}
		if (edits != null) {
			edits.listen(editListener);
		}
		LOGGER.info("Far view: streaming the far land of {} to players ({} threads, at most {} bytes a second each; {} tiles kept, {} MB)", describe, workers.size(),
				settings.bytesPerSecond > 0 ? settings.bytesPerSecond : "any", store.count(), store.size() >> 20);
	}

	/** A daemon thread for r, a step above the lowest priority, not yet started. */
	private static Thread thread(Runnable r, String name) {
		Thread t = new Thread(r, name);
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY + 1);
		return t;
	}

	/** What makes the world's far land what it is: a change, and what is kept is thrown away (and players' with it, the world given a new id). */
	private String fingerprint(FarSources.Found found) {
		StringBuilder b = new StringBuilder();
		b.append("format=").append(FORMAT);
		b.append(";farview=").append(version("sprezfarview"));
		b.append(";minecraft=").append(version("minecraft"));
		b.append(";source=").append(found.source().describe());
		b.append(";mod=").append(found.mod()).append('@').append(version(found.mod()));
		b.append(";seed=").append(level.getSeed());
		return b.toString();
	}

	private static String version(String mod) {
		return FarPlatform.get().version(mod);
	}

	/** The world's id for its streamed far land (kept in dir/world.properties), a new one if fingerprint changed, what was kept then thrown away. */
	private static UUID identify(Path dir, String fingerprint) throws IOException {
		Path file = dir.resolve("world.properties");
		Properties p = new Properties();
		if (Files.isRegularFile(file)) {
			try (Reader r = Files.newBufferedReader(file)) {
				p.load(r);
			}
		}
		String id = p.getProperty("world");
		if (id != null && fingerprint.equals(p.getProperty("fingerprint"))) {
			try {
				return UUID.fromString(id);
			} catch (IllegalArgumentException e) {
				// (Made again below.)
			}
		}
		if (id != null) {
			LOGGER.info("Far view: the world's far land changed ({} from {}): what was kept is thrown away", fingerprint, p.getProperty("fingerprint"));
		}
		Files.deleteIfExists(dir.resolve("tiles.dat"));
		Files.deleteIfExists(dir.resolve("palette.txt"));
		UUID world = UUID.randomUUID();
		p.setProperty("world", world.toString());
		p.setProperty("fingerprint", fingerprint);
		try (Writer w = Files.newBufferedWriter(file)) {
			p.store(w, "Sprez's Far View: the id of this world's streamed far land, and what it was made from");
		}
		return world;
	}

	/** Starts and stops with the server, takes its players' asks, and sends each its share as the server ticks. */
	public static void register() {
		FarEvents.SERVER_STARTED.add(StreamServer::start);
		FarEvents.SERVER_STOPPING.add(server -> stop());
		FarEvents.SERVER_TICK.add(server -> {
			StreamServer s = current;
			if (s != null && s.server == server) {
				s.tick();
			}
		});
		FarEvents.PLAYER_LEAVE.add(player -> {
			StreamServer s = current;
			if (s != null) {
				s.viewers.remove(player.getUUID());
				s.limits.left(player.getUUID());
			}
		});
		FarPayloads.onServer(FarPayloads.Hi.TYPE, (p, player) -> {
			StreamServer s = current;
			if (s != null) {
				s.hi(player, p);
			}
		});
		FarPayloads.onServer(FarPayloads.Join.TYPE, (p, player) -> {
			StreamServer s = current;
			if (s != null) {
				s.join(player, p);
			}
		});
		FarPayloads.onServer(FarPayloads.Ask.TYPE, (p, player) -> {
			StreamServer s = current;
			if (s != null) {
				s.ask(player, p);
			}
		});
		FarPayloads.onServer(FarPayloads.AskEdits.TYPE, (p, player) -> {
			StreamServer s = current;
			if (s != null) {
				s.askEdits(player, p);
			}
		});
	}

	/** The server has started: its overworld's far land streamed, if that is on and its ground can be read. */
	private static void start(MinecraftServer server) {
		StreamSettings settings = StreamSettings.read();
		if (!settings.stream) {
			return;
		}
		ServerLevel overworld = server.overworld();
		FarSources.Found found = overworld == null ? null : FarSources.find(overworld);
		if (found == null) {
			LOGGER.info("Far view: streaming is on, but this world's far land can't be read (no mod offers its generator's ground, nor is it the game's noise)");
			return;
		}
		try {
			current = new StreamServer(server, overworld, found, settings);
		} catch (IOException | RuntimeException | Error e) {
			// (An Error too, out of memory say: the server runs on without streaming.)
			LOGGER.error("Far view: couldn't start streaming the far land: not streaming it", e);
		}
	}

	/** The server is stopping: the stream closed, if there is one. */
	private static void stop() {
		StreamServer s = current;
		current = null;
		if (s != null) {
			s.close();
		}
	}

	/** As the server stops: the samplers and readers ended, a last report logged, the files closed. */
	private void close() {
		closed = true;
		synchronized (queue) {
			queue.notifyAll();
		}
		readers.shutdownNow();
		for (Thread t : workers) {
			t.interrupt();
		}
		if (edits != null) {
			edits.unlisten(editListener);
		}
		report(true);
		store.close();
		palette.close();
	}

	// ---- The players.

	/** A player streamed to: what it has been sent of the names, what it asked for and what waits to be sent. */
	private final class Viewer {
		final ServerPlayer player;
		/** Under the viewer's lock: how many state and biome names it has. */
		int statesSent, biomesSent;
		/** Its asks waiting for the samplers (under the queue's lock). */
		final PriorityQueue<Job> asks = new PriorityQueue<>();
		/**
		 * What waits to be sent (the most wanted first: changed chunks, then tiles by rank): no more
		 * tiles, nor bytes of them, than the limits let it have waiting (share).
		 */
		final PriorityBlockingQueue<Out> out = new PriorityBlockingQueue<>();
		/**
		 * Its tiles and changed chunks waiting to be sent, its asks no far view makes, and its
		 * messages this tick, as the limits count them.
		 */
		final StreamLimits.Share share = new StreamLimits.Share();
		/** Whether a send to it is already on the server's queue. */
		final java.util.concurrent.atomic.AtomicBoolean flushing = new java.util.concurrent.atomic.AtomicBoolean();
		/**
		 * Bytes it may be sent now, as of lastNanos: it grows by the setting's bytes a second, up to a
		 * quarter of a second's worth, and what is sent comes off it (used up, nothing more is sent
		 * until it has grown back). Left alone with no limit set.
		 */
		double budget;
		/** When flush last looked at it (System.nanoTime): its budget grows by the time since. */
		long lastNanos = System.nanoTime();
		/** For the log: bytes, tiles and changed chunks sent to it, and when it joined (System.nanoTime). */
		long bytes, tiles, edits;
		final long since = System.nanoTime();

		/** A viewer for player, sent nothing yet. */
		Viewer(ServerPlayer player) {
			this.player = player;
		}
	}

	/** A tile asked for by a viewer, waiting for the samplers. */
	private record Job(Viewer viewer, int id, TileStore.Key key, float rank, long seq) implements Comparable<Job> {
		/** The most wanted (the least rank) first; of the same rank, the first asked. */
		@Override
		public int compareTo(Job o) {
			int c = Float.compare(rank, o.rank);
			return c != 0 ? c : Long.compare(seq, o.seq);
		}
	}

	/**
	 * Something to send a viewer: a tile (id), or a changed chunk (key, stamp); and how many state
	 * and biome names it may number (those are sent first if the viewer lacks them).
	 */
	private record Out(int id, long key, int stamp, byte[] data, float rank, long seq, int states, int biomes, boolean edit) implements Comparable<Out> {
		/** The least rank first (changed chunks, at -1, before tiles); of the same rank, the first queued. */
		@Override
		public int compareTo(Out o) {
			int c = Float.compare(rank, o.rank);
			return c != 0 ? c : Long.compare(seq, o.seq);
		}
	}

	/** A player's far view can draw from the server: told the world's id (the singleplayer world's owner draws it from its own game). */
	private void hi(ServerPlayer p, FarPayloads.Hi hi) {
		if (hi.protocol() != FarPayloads.PROTOCOL) {
			// (Said once a connection: a player can send Hi again and again.)
			if (limits.mismatch(p.getUUID())) {
				LOGGER.info("Far view: {} speaks protocol {} (the server {}): not streamed to", p.getName().getString(), hi.protocol(), FarPayloads.PROTOCOL);
			}
			return;
		}
		// (Once a connection: a Hi again asks for nothing new.)
		if (server.isSingleplayerOwner(p.getGameProfile()) || !limits.greet(p.getUUID())) {
			return;
		}
		FarPlatform.get().toPlayer(p, new FarPayloads.Hello(FarPayloads.PROTOCOL, world, describe));
	}

	/**
	 * The player said what it keeps of the world: told whether that stands, then sent the changed
	 * chunks' index. Once a connection, after its Hi: each Join has every changed chunk checked.
	 */
	private void join(ServerPlayer p, FarPayloads.Join j) {
		if (!limits.join(p.getUUID())) {
			return;
		}
		boolean keep = j.world().equals(world) && palette.startsWith(j.states(), j.biomes(), j.hash());
		Viewer v = new Viewer(p);
		synchronized (v) {
			v.statesSent = keep ? j.states() : 0;
			v.biomesSent = keep ? j.biomes() : 0;
		}
		viewers.put(p.getUUID(), v);
		FarPlatform.get().toPlayer(p, new FarPayloads.Welcome(keep));
		LOGGER.info("Far view: streaming to {} ({}; {} names kept)", p.getName().getString(), keep ? "it keeps what it was sent" : "from nothing", j.states() + j.biomes());
		// The changed chunks' index, packing those not packed yet off the server's thread.
		readers.execute(() -> {
			List<Long> keys = edits == null ? List.of() : new ArrayList<>(edits.keys());
			long[] k = new long[keys.size()];
			int[] stamps = new int[keys.size()];
			int n = 0;
			for (long key : keys) {
				byte[] b = editBytes(key);
				if (b != null) {
					k[n] = key;
					stamps[n] = stamp(b);
					n++;
				}
			}
			long[] kk = java.util.Arrays.copyOf(k, n);
			int[] ss = java.util.Arrays.copyOf(stamps, n);
			server.execute(() -> {
				if (viewers.get(p.getUUID()) == v) {
					FarPlatform.get().toPlayer(p, new FarPayloads.EditIndex(kk, ss));
				}
			});
		});
	}

	/**
	 * A tile asked for: sent from memory at once, else read from disk, else sampled in its turn, if
	 * a far view asks for a tile like it that near the player (StreamLimits.reach and near). Farther
	 * out it is answered empty (the player has moved on since asking, or left the overworld). A tile
	 * no far view asks for isn't answered at all, and a player asking for many is streamed to no more.
	 */
	private void ask(ServerPlayer p, FarPayloads.Ask a) {
		Viewer v = viewers.get(p.getUUID());
		if (v == null) {
			return;
		}
		int reach = StreamLimits.reach(a);
		if (reach < 0) {
			if (v.share.strike() && viewers.remove(p.getUUID(), v)) {
				LOGGER.warn("Far view: {} asked for more than {} tiles no far view asks for: not streamed to again until it reconnects", p.getName().getString(),
						StreamLimits.MOST_STRIKES);
			}
			return;
		}
		if (!v.share.takeTile()) {
			// (Far more waiting than a far view ever has: dropped.)
			return;
		}
		if (p.level() != level || !StreamLimits.near(a, reach, p.getX(), p.getZ())) {
			answer(v, a.id(), EMPTY, a.rank());
			return;
		}
		TileStore.Key key = a.key();
		byte[] b = memory.get(key);
		if (b != null) {
			stats.memory.incrementAndGet();
			answer(v, a.id(), b, a.rank());
			return;
		}
		try {
			readers.execute(() -> {
				byte[] d = store.get(key);
				if (d != null) {
					stats.disk.incrementAndGet();
					memory.put(key, d);
					answer(v, a.id(), d, a.rank());
					return;
				}
				synchronized (queue) {
					v.asks.add(new Job(v, a.id(), key, a.rank(), seq.incrementAndGet()));
					queue.notify();
				}
			});
		} catch (java.util.concurrent.RejectedExecutionException e) {
			// Stopping.
		}
	}

	/**
	 * Tile id, an ask of v's that ask counted, is answered: queued to be sent (empty if it couldn't be
	 * had, or if v has as many bytes waiting as the limits let it: asked for again then), noting how
	 * many names are numbered by now (all the tile uses are among them), and v's sending woken. It
	 * is counted out as it is sent (flush).
	 */
	private void answer(Viewer v, int id, byte[] data, float rank) {
		if (!v.share.queueTile(data.length)) {
			data = EMPTY;
		}
		v.out.add(new Out(id, 0, 0, data, rank, seq.incrementAndGet(), palette.stateCount(), palette.biomeCount(), false));
		wake(v);
	}

	/** The samplers' work: each player's most wanted tile in turn, sampled once however many ask for it. */
	private void work() {
		while (!closed) {
			Job j;
			synchronized (queue) {
				j = next();
				if (j == null) {
					try {
						queue.wait(1000);
					} catch (InterruptedException e) {
						return;
					}
					continue;
				}
			}
			if (viewers.get(j.viewer().player.getUUID()) != j.viewer()) {
				// (Gone.)
				continue;
			}
			CompletableFuture<byte[]> mine = new CompletableFuture<>(), was = making.putIfAbsent(j.key(), mine);
			if (was != null) {
				// Being sampled for another: sent this one too when it is.
				stats.shared.incrementAndGet();
				was.thenAccept(b -> answer(j.viewer(), j.id(), b, j.rank()));
				continue;
			}
			byte[] b = memory.get(j.key());
			if (b == null) {
				b = store.get(j.key());
			}
			try {
				if (b == null) {
					b = make(j.key());
				}
			} catch (RuntimeException | LinkageError e) {
				if (closed) {
					return;
				}
				stats.failed.incrementAndGet();
				LOGGER.warn("Far view: couldn't sample the far land's tile {}", j.key(), e);
				b = new byte[0];
			} finally {
				making.remove(j.key());
			}
			mine.complete(b);
			answer(j.viewer(), j.id(), b, j.rank());
		}
	}

	/** Under the queue's lock: the next player's most wanted ask, the players in turn, or null if none waits. */
	private Job next() {
		List<Viewer> list = new ArrayList<>(viewers.values());
		for (int k = 0; k < list.size(); k++) {
			Viewer v = list.get((turn + k) % list.size());
			Job j = v.asks.poll();
			if (j != null) {
				turn = (turn + k + 1) % list.size();
				return j;
			}
		}
		return null;
	}

	/** A tile sampled from the source, packed, and kept. */
	private byte[] make(TileStore.Key k) {
		long t0 = System.nanoTime();
		byte[] b;
		long t1;
		if (k.kind() == TileCodec.COLUMNS) {
			FarColumns c = source.lod(k.x0(), k.z0(), k.n(), k.stride());
			t1 = System.nanoTime();
			b = TileCodec.columns(c, this::stateNumber, this::biomeNumber);
		} else {
			int[] t = source.trees(k.x0(), k.z0(), k.n(), k.stride());
			t1 = System.nanoTime();
			b = TileCodec.trees(t, k.x0(), k.z0(), this::stateNumber);
		}
		long t2 = System.nanoTime();
		store.put(k, b);
		memory.put(k, b);
		stats.made(k, t1 - t0, t2 - t1, b.length);
		return b;
	}

	/** The stream's number for state i as the source (with the changed chunks' states after the generator's) numbers it. */
	private int stateNumber(int i) {
		if (i < 0 || i >= stateNumbers.length()) {
			return palette.state(null);
		}
		int n = stateNumbers.get(i);
		if (n == 0) {
			n = palette.state(numbering.state(i)) + 1;
			stateNumbers.set(i, n);
		}
		return n - 1;
	}

	/** The stream's number for biome i as the source numbers it (plains for one with no id in this world). */
	private int biomeNumber(int i) {
		return biomeNumbers.computeIfAbsent(i, k -> {
			Biome b = numbering.biome(k);
			ResourceLocation id = b == null ? null : level.registryAccess().registryOrThrow(Registries.BIOME).getKey(b);
			return palette.biome(id == null ? "minecraft:plains" : id.toString());
		});
	}

	// ---- Changed chunks.

	/** Chunk key packed as it stands (null if it isn't changed), made now if it isn't yet. */
	private byte[] editBytes(long key) {
		byte[] b = editBytes.get(key);
		if (b == null && edits != null) {
			EditedColumns.Edit e = edits.get(key);
			if (e == null) {
				return null;
			}
			b = TileCodec.columns(new FarColumns(e.columns(), e.runs()), this::stateNumber, this::biomeNumber);
			editBytes.put(key, b);
		}
		return b;
	}

	/** A changed chunk's stamp: the CRC-32 of its packed bytes (a player asks again when it differs). */
	private static int stamp(byte[] b) {
		CRC32 c = new CRC32();
		c.update(b);
		return (int) c.getValue();
	}

	/** On the edits' thread: chunk key changed (or no longer is): every player streamed to is sent it. */
	private void editChanged(long key) {
		editBytes.remove(key);
		byte[] b = editBytes(key);
		byte[] data = b == null ? new byte[0] : b;
		int stamp = b == null ? 0 : stamp(b);
		for (Viewer v : viewers.values()) {
			v.share.editPushed();
			v.out.add(new Out(0, key, stamp, data, -1, seq.incrementAndGet(), palette.stateCount(), palette.biomeCount(), true));
			wake(v);
		}
		if (DEBUG) {
			LOGGER.info("Far view: chunk {}, {} changed: sent to {} players", ChunkPos.getX(key), ChunkPos.getZ(key), viewers.size());
		}
	}

	/** -Dsprezfarview.debugEdits: each changed chunk sent to the players, logged. */
	private static final boolean DEBUG = Boolean.getBoolean("sprezfarview.debugEdits");

	/**
	 * Changed chunks a player asked for (those it lacks, or keeps as they stood before), unless it
	 * has more waiting than a far view ever asks for.
	 */
	private void askEdits(ServerPlayer p, FarPayloads.AskEdits a) {
		Viewer v = viewers.get(p.getUUID());
		// (A far view asks for no more than MOST at a time.)
		if (v == null || edits == null || a.keys().length > FarPayloads.AskEdits.MOST || !v.share.takeEdits(a.keys().length)) {
			return;
		}
		long[] keys = a.keys().clone();
		try {
			readers.execute(() -> {
				for (long key : keys) {
					byte[] b = editBytes(key);
					byte[] data = b == null ? new byte[0] : b;
					v.out.add(new Out(0, key, b == null ? 0 : stamp(b), data, -1, seq.incrementAndGet(), palette.stateCount(), palette.biomeCount(), true));
				}
				wake(v);
			});
		} catch (java.util.concurrent.RejectedExecutionException e) {
			// Stopping.
		}
	}

	// ---- Sending.

	/** On the server's thread, each tick: each player sent what waits for it, as much as its share of bytes allows. */
	private void tick() {
		for (Viewer v : viewers.values()) {
			v.share.newTick();
			flush(v);
		}
		if (System.nanoTime() - lastReport > 60_000_000_000L) {
			report(false);
		}
	}

	/** Something waits to be sent to v: sent on the server's thread at once, between its ticks (not only as one ends: a far view waits for each tile). */
	private void wake(Viewer v) {
		if (v.flushing.compareAndSet(false, true)) {
			server.execute(() -> {
				v.flushing.set(false);
				if (viewers.get(v.player.getUUID()) == v) {
					flush(v);
				}
			});
		}
	}

	/**
	 * On the server's thread: v sent what waits for it, as much as its share of bytes allows and no
	 * more messages a tick than the limits let.
	 */
	private void flush(Viewer v) {
		long now = System.nanoTime();
		double rate = settings.bytesPerSecond;
		if (rate > 0) {
			// Up to a quarter of a second's worth saved up.
			v.budget = Math.min(v.budget + rate * (now - v.lastNanos) / 1e9, rate / 4);
		}
		v.lastNanos = now;
		Out o;
		while ((rate <= 0 || v.budget > 0) && v.out.peek() != null && v.share.send() && (o = v.out.poll()) != null) {
			names(v, o.states(), o.biomes());
			if (o.edit()) {
				FarPlatform.get().toPlayer(v.player, new FarPayloads.Edit(o.key(), o.stamp(), o.data()));
				v.edits++;
				v.share.editSent();
			} else {
				FarPlatform.get().toPlayer(v.player, new FarPayloads.Tile(o.id(), o.data()));
				v.tiles++;
				v.share.tileSent(o.data().length);
			}
			v.bytes += o.data().length + 16;
			stats.sent.addAndGet(o.data().length + 16);
			if (rate > 0) {
				v.budget -= o.data().length + StreamLimits.MESSAGE_COST;
			}
		}
	}

	/** The state and biome names a player lacks, up to these counts, sent first (all those numbered by now). */
	private void names(Viewer v, int states, int biomes) {
		synchronized (v) {
			if (states <= v.statesSent && biomes <= v.biomesSent) {
				return;
			}
			int s = palette.stateCount(), b = palette.biomeCount();
			FarPlatform.get().toPlayer(v.player, new FarPayloads.Palette(v.statesSent, palette.states(v.statesSent, s), v.biomesSent, palette.biomes(v.biomesSent, b)));
			v.statesSent = s;
			v.biomesSent = b;
		}
	}

	/** In the log, now and then while tiles are being asked for: what they cost, and what was sent. */
	private void report(boolean last) {
		lastReport = System.nanoTime();
		String made = stats.describe();
		long sent = stats.sent.get();
		if (made == null && sent == reportedSent && !last) {
			return;
		}
		reportedSent = sent;
		LOGGER.info("Far view: streamed: {}; in all {} tiles sampled ({} s of the samplers' time), from memory {}, disk {}, shared {}, failed {}; {} MB sent; {} tiles kept ({} MB)",
				made == null ? "nothing sampled since" : made, stats.madeAll.get(), stats.nanosAll.get() / 1_000_000_000L, stats.memory.get(), stats.disk.get(), stats.shared.get(),
				stats.failed.get(), String.format("%.1f", stats.sent.get() / 1e6), store.count(), store.size() >> 20);
		for (Viewer v : viewers.values()) {
			LOGGER.info("Far view:   to {}: {} tiles, {} changed chunks, {} MB in {} s", v.player.getName().getString(), v.tiles, v.edits, String.format("%.1f", v.bytes / 1e6),
					(System.nanoTime() - v.since) / 1_000_000_000L);
		}
	}

	/** What the samplers did since last reported: per kind and stride, how many tiles, the time each took to sample and pack, and their size. */
	private static final class Stats {
		/**
		 * Since the server started: asks answered from memory, from disk, and by a tile already being
		 * sampled for another; tiles that couldn't be sampled; bytes sent; tiles sampled, and the
		 * nanoseconds sampling and packing them took.
		 */
		final AtomicLong memory = new AtomicLong(), disk = new AtomicLong(), shared = new AtomicLong(), failed = new AtomicLong(), sent = new AtomicLong(), madeAll = new AtomicLong(),
				nanosAll = new AtomicLong();
		/**
		 * Since last described, by kind, size and stride: how many tiles, the nanoseconds sampling them
		 * and packing them, and their packed bytes.
		 */
		private final Map<String, long[]> made = new LinkedHashMap<>();

		/** Tile k was sampled and packed: counted, with the nanoseconds each took and its packed size. */
		synchronized void made(TileStore.Key k, long sampleNanos, long packNanos, int bytes) {
			String what = (k.kind() == TileCodec.TREES ? "trees " : "columns ") + k.n() + "x" + k.n() + " at " + k.stride();
			madeAll.incrementAndGet();
			nanosAll.addAndGet(sampleNanos + packNanos);
			long[] m = made.computeIfAbsent(what, w -> new long[4]);
			m[0]++;
			m[1] += sampleNanos;
			m[2] += packNanos;
			m[3] += bytes;
		}

		/** Since last asked, or null if nothing was made. */
		synchronized String describe() {
			if (made.isEmpty()) {
				return null;
			}
			StringBuilder b = new StringBuilder();
			for (var e : made.entrySet()) {
				long[] m = e.getValue();
				b.append(b.isEmpty() ? "" : "; ").append(m[0]).append(" of ").append(e.getKey()).append(String.format(" (%.1f ms sampled, %.1f packed, %.1f kB)", m[1] / 1e6 / m[0],
						m[2] / 1e6 / m[0], m[3] / 1e3 / m[0]));
			}
			made.clear();
			return b.toString();
		}
	}

	/**
	 * Tiles kept in memory, the least lately used let go past a size (bytes): each tile's bytes, and
	 * what holding it takes besides (ENTRY), so that many small tiles can't take far more.
	 */
	private static final class Memory {
		/** What holding a tile takes besides its bytes: its key, the map's entry and the array's header. */
		private static final int ENTRY = 128;
		/** The most bytes held, and how many are held now. */
		private final long most;
		private long size;
		/** The tiles, in the order last used: the least lately used first. */
		private final LinkedHashMap<TileStore.Key, byte[]> map = new LinkedHashMap<>(256, 0.75F, true);

		/** A memory of up to most bytes, empty. */
		Memory(long most) {
			this.most = most;
		}

		/** The tile held for k (which makes it the latest used), or null. */
		synchronized byte[] get(TileStore.Key k) {
			return map.get(k);
		}

		/** Holds b as k's tile, then lets the least lately used go until no more than most bytes are held. */
		synchronized void put(TileStore.Key k, byte[] b) {
			byte[] was = map.put(k, b);
			size += b.length + (was == null ? ENTRY : -was.length);
			for (Iterator<Map.Entry<TileStore.Key, byte[]>> it = map.entrySet().iterator(); size > most && it.hasNext();) {
				size -= it.next().getValue().length + ENTRY;
				it.remove();
			}
		}
	}
}
