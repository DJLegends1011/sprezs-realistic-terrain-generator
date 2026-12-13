package net.sprezmods.farview.source;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;

import com.mojang.serialization.Codec;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.storage.LevelResource;
import net.sprezmods.farview.FarEvents;
import net.sprezmods.farview.api.FarColumns;
import net.sprezmods.farview.api.FarSource;
import net.sprezmods.farview.stream.TileCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The chunks of the world open whose blocks players have changed from what its generator makes
 * there (a house, a mine, a felled wood, a flattened hill), for the far view to draw as they stand
 * (EditedSource). A chunk whose blocks changed at its surface (Touched, which the far view's mixin
 * into LevelChunk marks) is looked at a few seconds after the last change, while still loaded
 * (the far view draws it as soon as the player is past the game's own chunks), and as it unloads;
 * a chunk not so marked, as it unloads if players spent a while near it (its inhabited time, the
 * game's own count, for chunks changed before the far view was installed or in ways the mark
 * misses) or it holds a surface structure; and as the world opens, those saved since the last look
 * (the region files' times), nearest first, on a thread of their own. A chunk changed through the
 * mark, or beside a changed one, counts as changed with a single column raised (a tower a block
 * wide; the end of a build over the border); one found otherwise needs a few, so that the ways the
 * game's ground differs from the generator's here and there don't count. What was found is kept with the world's save (EditedCache: each changed chunk's
 * columns packed and its summary), read before the far view makes its first tile, so opening the
 * world again reads from its region files only the chunks saved since they were looked at. In
 * memory each changed chunk is held packed (a few kilobytes) with its summary, and the columns of
 * only those the far view asked for last unpacked; past a limit of memory, a chunk changed is held
 * by its summary alone, and that logged. On a server that streams the far land (StreamServer), the
 * same, its players told of each chunk as it changes.
 */
public final class EditedChunks implements EditedSource.Edits {
	private static final Logger LOGGER = LoggerFactory.getLogger("sprezfarview");
	/** Ticks a player must have been near a chunk (within the simulation distance) for it to be looked at (3 minutes). */
	private static final long INHABITED = Long.getLong("sprezfarview.editedTicks", 3600);
	/**
	 * The most bytes of changed chunks' packed columns held (-Dsprezfarview.editsMemory, in MB; a
	 * sixteenth of the heap): some 250,000 chunks in a 4 GB heap. Past it, a chunk changed is held
	 * by its summary alone (drawn wider than EditedSource.WIDEST only), and that logged.
	 */
	private static final long MOST_BYTES = Long.getLong("sprezfarview.editsMemory", Runtime.getRuntime().maxMemory() / 16 >> 20) << 20;
	/**
	 * How many chunks' columns are held unpacked at most (-Dsprezfarview.editsUnpacked), some 18 kB
	 * each: those the far view's threads asked for last. The rest are unpacked as they are asked
	 * for (a few hundredths of a millisecond each).
	 */
	private static final int UNPACKED = Integer.getInteger("sprezfarview.editsUnpacked", 2048);
	/**
	 * How far apart (seconds) the time a chunk is kept from and its save's time may be for what is
	 * kept to stand: a chunk looked at as it unloads is saved a moment after. Any further apart,
	 * the save may hold something else, and the chunk is looked at again.
	 */
	private static final long SLACK = 10;
	/**
	 * How long a touched chunk must have been left alone to be looked at while loaded (ticks: 3
	 * seconds, so a build going up isn't looked at block by block), how often the touched chunks
	 * are gone over for those (ticks), and how many at most each time (each copied on the server's
	 * thread).
	 */
	private static final int QUIET = 60, LOOK_EVERY = 10, MOST_LIVE = 4;
	/** The most chunks held as nearly changed (a column or two raised: changed if a chunk beside them is). */
	private static final int MOST_NEAR = 4096;
	/** How often what was found is kept while chunks change (server ticks: 30 seconds). */
	private static final int KEEP_EVERY = 600;
	/** How long the far view's threads wait for what was kept to be read (seconds): past that, they go on, and its tiles are made again once it has been. */
	private static final long WAIT = 30;
	/** The old file of which chunks were changed (edited.dat, keys only): its first two ints, its mark ("SFVE") and its format's version. */
	private static final int OLD_MAGIC = 0x53465645, OLD_VERSION = 1;
	/** A region file's name, with its region's x and z (a region is 32 x 32 chunks). */
	private static final Pattern REGION = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");

	/** -Dsprezfarview.debugEdits: the chunks looked at, logged. */
	private static final boolean DEBUG = Boolean.getBoolean("sprezfarview.debugEdits");
	/**
	 * Counted for the logs: chunks seen unloading (only while that is on), chunks looked at and the
	 * time those looks took (ns), and chunks looked at while loaded and the time their copying took
	 * on the server's thread (ns).
	 */
	private final java.util.concurrent.atomic.AtomicLong unloads = new java.util.concurrent.atomic.AtomicLong(), lookedAt = new java.util.concurrent.atomic.AtomicLong(),
			lookNanos = new java.util.concurrent.atomic.AtomicLong(), live = new java.util.concurrent.atomic.AtomicLong(), copyNanos = new java.util.concurrent.atomic.AtomicLong();

	/** The world open's changed chunks, or null: one world's at a time ({@link #open} lets go of the last). */
	private static volatile EditedChunks current;
	/** Server ticks counted, for going over the touched chunks every LOOK_EVERY and keeping what was found every KEEP_EVERY. */
	private static int ticks;

	/** The world they are of. */
	final ServerLevel level;
	/** Where what was found is kept (EditedCache), the old file of which chunks were (edited.dat), and the folder of the world's region files. */
	private final Path file, oldFile, regions;
	/** Of the changed chunks, those unpacked last (at most UNPACKED), by key (ChunkPos.pack). */
	private final ConcurrentHashMap<Long, Unpacked> unpacked = new ConcurrentHashMap<>();
	/** Counts the far view's asks for unpacked columns: which were asked for last. */
	private final java.util.concurrent.atomic.AtomicLong asks = new java.util.concurrent.atomic.AtomicLong();
	/** Bytes of packed columns held, and how many changed chunks are held by their summary alone (past MOST_BYTES). */
	private final java.util.concurrent.atomic.AtomicLong packedBytes = new java.util.concurrent.atomic.AtomicLong();
	private final java.util.concurrent.atomic.AtomicInteger summaryOnly = new java.util.concurrent.atomic.AtomicInteger();
	/** Whether a chunk held by its summary alone has been logged (the first is; the count is in each look over the world's line, and as it closes). */
	private boolean warned;
	/** Their summaries, by where they are (for the far view's widest columns). */
	private final EditedIndex index = new EditedIndex();
	/**
	 * The changed chunks, by key: when each stood so (seconds since 1970: its save's time, or when
	 * it unloaded) and its columns packed (TileCodec, states by {@link #names}).
	 */
	private final ConcurrentHashMap<Long, Kept> kept = new ConcurrentHashMap<>();
	/** The block states named in the packed columns, numbered as they were first met. */
	private final Names names = new Names();
	/**
	 * The chunks looked at as they stood in the game (unloading, or loaded a while after a change)
	 * since the world opened: what its save had of them before stands no more.
	 */
	private final Set<Long> seenLive = ConcurrentHashMap.newKeySet();
	/** Chunks to look at however briefly players were near them (those the cache said to, as the world opens). */
	private final Set<Long> pending = ConcurrentHashMap.newKeySet();
	/**
	 * The chunks nearly changed, by key (ChunkPos.pack): a column or two raised, too few alone,
	 * changed once a chunk beside them is. Held packed as the changed are, with their summaries.
	 */
	private final ConcurrentHashMap<Long, Near> near = new ConcurrentHashMap<>();
	/** The loaded chunks touched (their keys) till they unload: to be looked at next time if the world closes first. */
	private final Set<Long> touched = ConcurrentHashMap.newKeySet();
	/** The chunks unloaded and waiting for the edits' thread, by key, and how many times. */
	private final ConcurrentHashMap<Long, Integer> queued = new ConcurrentHashMap<>();
	/**
	 * The chunks kept (and nearly changed) that the look over the world as it opened hasn't yet
	 * found as kept or read again, nor a look at them in the game since: if the world closes
	 * first, they keep their times ({@link #retime}), and the next opening reads them again.
	 */
	private final Set<Long> unchecked = ConcurrentHashMap.newKeySet();
	/** Set once what was kept has been read (or there was none): the far view's threads wait for it ({@link #await}). */
	private final CountDownLatch ready = new CountDownLatch(1);
	/** Whether a thread of the far view's gave up waiting for it (its tiles made again once it is read). */
	private boolean late;
	/** Whether anything has changed since what was found was last kept. */
	private volatile boolean dirty;
	/**
	 * The chunks changed, or no longer, since the far view here last asked (their keys): added to
	 * only while {@link #local}.
	 */
	private final ConcurrentLinkedQueue<Long> changed = new ConcurrentLinkedQueue<>();
	/** Whether the far view in this game draws the world (singleplayer): it takes the changed chunks from {@link #changed}. */
	private volatile boolean local;
	/** Told of each chunk changed, or no longer (its key), on the edits' threads: the server's streaming. */
	private final java.util.List<java.util.function.LongConsumer> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();
	/** Chunks unloading looked at; and the world looked over as it opens, apart (a long look over holds none of them up). */
	private final ExecutorService worker = thread("Far view edits"), scanner = thread("Far view edits scan");
	/**
	 * The generator's ground with these chunks over it, as last opened: a chunk is compared with its
	 * inner, and its states numbered as it numbers them.
	 */
	private volatile EditedSource source;
	/**
	 * Each dimension's last closed while the server runs (by the file it is kept in), till the
	 * server has stopped and saved its chunks: see {@link #retime}.
	 */
	private static final Map<Path, EditedChunks> closedThisRun = new ConcurrentHashMap<>();

	/** Set as the world closes: no chunk is looked at from then on. */
	private volatile boolean closed;
	/**
	 * The chunk the world is looked over from as it opens, nearest first: the player's, or for a
	 * server's streaming the world's spawn.
	 */
	private final int centerX, centerZ;

	/**
	 * A changed chunk as kept: when it stood so (seconds since 1970), its columns packed (states by
	 * {@link #names}; null where held by its summary alone), and the CRC-32 of those (alike, the
	 * chunk changed in no way the far view shows).
	 */
	private record Kept(long time, byte[] packed, int stamp) {
	}

	/** A nearly changed chunk: its summary (states as the source numbers them), its columns packed, when it stood so. */
	private record Near(EditedColumns.Summary summary, byte[] packed, long time) {
	}

	/**
	 * A server's chunk that the far view's mixin into LevelChunk (LevelChunkFarViewMixin) marks once
	 * a block at its surface has changed since it was loaded, so it is looked at as it unloads.
	 */
	public interface Touched {
		/** Whether a block at its surface has changed since it was loaded, or last looked at. */
		boolean sprezfarview$touched();

		/** The level's game time (ticks) at the last such change. */
		long sprezfarview$changedAt();

		/** It has been looked at: unmarked, so the next change marks it again. */
		void sprezfarview$looked();
	}

	/**
	 * A server's level that the far view's mixin into ServerLevel (ServerLevelFarViewMixin) says is
	 * ticking a chunk on its own (its weather and random ticks), when no change made counts.
	 */
	public interface Weather {
		/** Whether a chunk is being ticked on its own now (on the server's thread). */
		boolean sprezfarview$weathering();
	}

	/** A changed chunk's columns unpacked: from what as kept, numbered for which source, and when last asked for (asks). */
	private static final class Unpacked {
		final Kept from;
		final EditedSource source;
		final EditedColumns.Edit edit;
		volatile long used;

		Unpacked(Kept from, EditedSource source, EditedColumns.Edit edit, long used) {
			this.from = from;
			this.source = source;
			this.edit = edit;
			this.used = used;
		}
	}

	/** One thread named name (a daemon, at the lowest priority) for the edits' work, a task at a time. */
	private static ExecutorService thread(String name) {
		return Executors.newSingleThreadExecutor(r -> {
			Thread t = new Thread(r, name);
			t.setDaemon(true);
			t.setPriority(Thread.MIN_PRIORITY);
			return t;
		});
	}

	/**
	 * The changed chunks of level, none yet (see {@link #open}). Its region files are its dimension's
	 * own (dimensions/namespace/path/region) if that folder is there, else the world's (region);
	 * what was found is kept in sprezfarview/changed/namespace/path.dat.
	 */
	private EditedChunks(ServerLevel level, int centerX, int centerZ) {
		this.level = level;
		this.centerX = centerX;
		this.centerZ = centerZ;
		Path root = level.getServer().getWorldPath(LevelResource.ROOT);
		ResourceLocation id = level.dimension().location();
		file = root.resolve("sprezfarview").resolve("changed").resolve(id.getNamespace()).resolve(id.getPath() + ".dat");
		oldFile = root.resolve("sprezfarview").resolve("edited.dat");
		Path dimension = root.resolve("dimensions").resolve(id.getNamespace()).resolve(id.getPath()).resolve("region");
		regions = Files.isDirectory(dimension) ? dimension : root.resolve("region");
	}

	/**
	 * Watches chunks unloading and the touched chunks still loaded, keeps what was found every so
	 * often while chunks change, and as the server stops.
	 */
	public static void register() {
		FarEvents.CHUNK_UNLOAD.add((level, chunk) -> {
			EditedChunks e = current;
			if (e != null && e.level == level) {
				e.unloaded(chunk);
			}
		});
		FarEvents.SERVER_TICK.add(server -> {
			EditedChunks e = current;
			if (e == null) {
				return;
			}
			ticks++;
			if (ticks % LOOK_EVERY == 0) {
				e.lookLoaded();
			}
			if (e.dirty && ticks % KEEP_EVERY == 0) {
				try {
					e.worker.execute(e::save);
				} catch (java.util.concurrent.RejectedExecutionException x) {
					// Closed.
				}
			}
		});
		FarEvents.SERVER_STOPPING.add(server -> closeCurrent(true));
		FarEvents.SERVER_STOPPED.add(server -> {
			for (EditedChunks e : closedThisRun.values()) {
				e.retime();
			}
			closedThisRun.clear();
		});
	}

	/**
	 * The far view's source for world w: its generator's (inner), with the chunks changed there,
	 * looked over nearest chunk (centerX, centerZ) first as the world opens; local if the far view
	 * in this game draws it (else a server streaming it opens it).
	 */
	public static FarSource open(ServerLevel w, FarSource inner, int centerX, int centerZ, boolean local) {
		// (-Dsprezfarview.noEdits: the generator's alone, as before.)
		if (inner == null || Boolean.getBoolean("sprezfarview.noEdits")) {
			return inner;
		}
		EditedChunks e = current;
		if (e == null || e.level != w) {
			closeCurrent(false);
			e = new EditedChunks(w, centerX, centerZ);
			e.source = new EditedSource(inner, e);
			current = e;
			// (A mixin that doesn't apply fails without a word: said here.)
			if (Touched.class.isAssignableFrom(LevelChunk.class)) {
				LOGGER.info("Far view: chunks whose blocks change are looked at a few seconds after, and as they unload");
			} else {
				LOGGER.warn("Far view: the mixin into LevelChunk didn't apply: chunks are looked at only once players have spent a while near them");
			}
			if (!Weather.class.isAssignableFrom(ServerLevel.class)) {
				LOGGER.warn("Far view: the mixin into ServerLevel didn't apply: grass spreading and leaves falling mark chunks to be looked at too");
			}
			EditedChunks started = e;
			e.scanner.execute(() -> {
				try {
					started.scan();
				} catch (RuntimeException x) {
					LOGGER.warn("Far view: couldn't look over the world for chunks players changed", x);
				} finally {
					started.loaded();
				}
			});
		} else {
			// (Laid out again in the same world: the same chunks, a new source.)
			e.source = new EditedSource(inner, e);
		}
		e.local |= local;
		return e.source;
	}

	/** On the server's thread, from the mixin: a block at chunk's surface changed, the first since it loaded. */
	public static void touched(LevelChunk chunk) {
		EditedChunks e = current;
		if (e != null && e.level == chunk.getLevel()) {
			long key = ChunkPos.asLong(chunk.getPos().x, chunk.getPos().z);
			e.touched.add(key);
			if (DEBUG) {
				LOGGER.info("Far view: chunk {}, {} touched", chunk.getPos().x, chunk.getPos().z);
			}
		}
	}

	/** The chunks changed in the world open, or null while none is (or edits are off). */
	public static EditedChunks current() {
		return current;
	}

	/** Tells listener of each chunk changed from now on, or let go (its key, ChunkPos.pack). */
	public void listen(java.util.function.LongConsumer listener) {
		listeners.add(listener);
	}

	/** Tells listener no more. */
	public void unlisten(java.util.function.LongConsumer listener) {
		listeners.remove(listener);
	}

	/** The changed chunks' keys (ChunkPos.pack), as now. */
	public java.util.Set<Long> keys() {
		return new HashSet<>(kept.keySet());
	}

	/** The source the chunks are compared with: the generator's, with these edits over it. */
	public EditedSource source() {
		return source;
	}

	/**
	 * Lets go of the world open's, if any: its threads stopped, and what was found kept (on the
	 * server's thread as it stops, else on a thread of its own: never the render thread's).
	 */
	private static synchronized void closeCurrent(boolean stopping) {
		EditedChunks e = current;
		current = null;
		if (e != null) {
			e.closed = true;
			e.worker.shutdownNow();
			e.scanner.shutdownNow();
			e.unpacked.clear();
			closedThisRun.put(e.file, e);
			Runnable keep = () -> {
				e.save();
				LOGGER.info("Far view: {} changed chunks kept in {} ({} kB); held: {}", e.kept.size(), e.file.getFileName(), sizeOf(e.file) >> 10, e.held());
			};
			if (stopping) {
				keep.run();
			} else {
				Thread t = new Thread(keep, "Far view edits kept");
				t.setDaemon(true);
				t.start();
			}
		}
	}

	@Override
	public Long changed() {
		return changed.poll();
	}

	@Override
	public boolean isEmpty() {
		return kept.isEmpty();
	}

	@Override
	public EditedColumns.Edit get(int cx, int cz) {
		return get(ChunkPos.asLong(cx, cz));
	}

	@Override
	public EditedIndex index() {
		return index;
	}

	/**
	 * On the far view's threads: waits until what was kept has been read (WAIT seconds at most),
	 * so no tile is made without the chunks changed and then made again with them.
	 */
	@Override
	public void await() {
		if (ready.getCount() == 0) {
			return;
		}
		try {
			if (!ready.await(WAIT, TimeUnit.SECONDS)) {
				synchronized (ready) {
					late |= ready.getCount() > 0;
				}
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/** What was kept has been read: the far view's threads go on (and if one gave up waiting, every changed chunk's tiles made again). */
	private void loaded() {
		boolean wasLate;
		synchronized (ready) {
			if (ready.getCount() == 0) {
				return;
			}
			ready.countDown();
			wasLate = late;
		}
		if (wasLate) {
			for (long k : kept.keySet()) {
				tell(k);
			}
		}
	}

	/**
	 * Chunk key as it stands, if changed (and held with its columns), else null: unpacked now if it
	 * isn't among those unpacked last. Any thread.
	 */
	public EditedColumns.Edit get(long key) {
		Kept k = kept.get(key);
		EditedSource s = source;
		if (k == null || k.packed() == null || s == null) {
			return null;
		}
		Unpacked u = unpacked.get(key);
		if (u != null && u.from == k && u.source == s) {
			u.used = asks.incrementAndGet();
			return u.edit;
		}
		EditedColumns.Edit e;
		try {
			e = unpack(k.packed(), s);
		} catch (IllegalArgumentException x) {
			// (Packed here, or checked as read: not to happen.)
			LOGGER.warn("Far view: a changed chunk's columns couldn't be unpacked", x);
			return null;
		}
		unpacked.put(key, new Unpacked(k, s, e, asks.incrementAndGet()));
		if (unpacked.size() > UNPACKED) {
			trim();
		}
		return e;
	}

	/** The chunks unpacked longest ago let go, down to three quarters of UNPACKED. */
	private void trim() {
		synchronized (unpacked) {
			if (unpacked.size() <= UNPACKED) {
				return;
			}
			List<Map.Entry<Long, Unpacked>> all = new ArrayList<>(unpacked.entrySet());
			all.sort(java.util.Comparator.comparingLong(e -> e.getValue().used));
			for (int i = 0; i < all.size() - UNPACKED * 3 / 4; i++) {
				unpacked.remove(all.get(i).getKey(), all.get(i).getValue());
			}
		}
	}

	/** Chunk key changed, or no longer: the far view here and the server's players told. */
	private void tell(long key) {
		if (local) {
			changed.add(key);
		}
		for (var l : listeners) {
			try {
				l.accept(key);
			} catch (RuntimeException e) {
				LOGGER.warn("Far view: telling of a changed chunk failed", e);
			}
		}
	}

	/** Seconds since 1970, as the region files keep their chunks' times. */
	private static long now() {
		return System.currentTimeMillis() / 1000;
	}

	/**
	 * On the server thread: a chunk unloading, looked at (on the edits' thread) if a block at its
	 * surface changed while it was loaded, players were near it a while, it holds a surface
	 * structure, or it is changed or nearly as kept. (Its sections as they are: an unloaded chunk is
	 * changed no more, and one loaded again is read anew.)
	 */
	private void unloaded(LevelChunk chunk) {
		if (DEBUG && unloads.incrementAndGet() % 200 == 0) {
			LOGGER.info("Far view: {} chunks unloaded, {} looked at; this one inhabited {} ticks", unloads.get(), lookedAt.get(), chunk.getInhabitedTime());
		}
		long key = ChunkPos.asLong(chunk.getPos().x, chunk.getPos().z);
		boolean changedHere = touched.remove(key) || chunk instanceof Touched t && t.sprezfarview$touched();
		if (closed || !changedHere && chunk.getInhabitedTime() < INHABITED && !surfaceStructure(chunk) && !kept.containsKey(key) && !near.containsKey(key)) {
			return;
		}
		queue(chunk, key, false, changedHere);
	}

	/**
	 * On the server thread, every LOOK_EVERY ticks: the touched chunks still loaded and left alone
	 * QUIET ticks since their last change looked at (MOST_LIVE at most), and unmarked, so a change
	 * after it marks them again. A chunk no longer loaded is the unload's to look at.
	 */
	private void lookLoaded() {
		if (closed || touched.isEmpty()) {
			return;
		}
		long now = level.getGameTime();
		int taken = 0;
		for (var it = touched.iterator(); it.hasNext() && taken < MOST_LIVE;) {
			long key = it.next();
			LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
			if (!(chunk instanceof Touched t)) {
				continue;
			}
			if (t.sprezfarview$touched() && now - t.sprezfarview$changedAt() < QUIET) {
				continue;
			}
			it.remove();
			if (t.sprezfarview$touched()) {
				t.sprezfarview$looked();
				queue(chunk, key, true, true);
				taken++;
			}
		}
	}

	/**
	 * On the server thread: chunk key's blocks handed to the edits' thread to be looked at as they
	 * stand now (changedHere: touched). Their sections as they are if it is unloading (changed no
	 * more, and one loaded again is read anew), else copied (the game goes on changing them).
	 */
	private void queue(LevelChunk chunk, long key, boolean copy, boolean changedHere) {
		long t0 = System.nanoTime(), time = now();
		LevelChunkSection[] sections = chunk.getSections();
		@SuppressWarnings("unchecked")
		PalettedContainer<BlockState>[] states = new PalettedContainer[sections.length];
		for (int s = 0; s < sections.length; s++) {
			if (sections[s] != null && !sections[s].hasOnlyAir()) {
				states[s] = copy ? sections[s].getStates().copy() : sections[s].getStates();
			}
		}
		if (copy) {
			live.incrementAndGet();
			copyNanos.addAndGet(System.nanoTime() - t0);
		}
		EditedColumns.Blocks16 blocks = new EditedColumns.Blocks16(states, level.getMinBuildHeight());
		queued.merge(key, 1, Integer::sum);
		try {
			worker.execute(() -> {
				try {
					look(key, blocks, time, false, changedHere);
				} finally {
					// (Once closed, a look may have been cut short: still to be looked at.)
					if (!closed) {
						queued.computeIfPresent(key, (k, n) -> n > 1 ? n - 1 : null);
					}
				}
			});
		} catch (java.util.concurrent.RejectedExecutionException e) {
			// Closed (and kept as still to be looked at).
		}
	}

	/**
	 * Whether a structure on the surface stands in the chunk (a village, an outpost, another mod's buildings): drawn as it
	 * stands however long players were near (otherwise a mod's buildings show in the far view only once players have
	 * spent a while by them). Those under the ground (mineshafts, strongholds) don't count.
	 */
	private static boolean surfaceStructure(LevelChunk chunk) {
		for (var e : chunk.getAllReferences().entrySet()) {
			if (!e.getValue().isEmpty() && e.getKey().step() == GenerationStep.Decoration.SURFACE_STRUCTURES) {
				return true;
			}
		}
		for (var e : chunk.getAllStarts().entrySet()) {
			if (e.getValue().isValid() && e.getKey().step() == GenerationStep.Decoration.SURFACE_STRUCTURES) {
				return true;
			}
		}
		return false;
	}

	/** The same from a saved chunk's "structures". */
	private boolean surfaceStructures(CompoundTag structures) {
		var registry = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.STRUCTURE);
		for (String part : new String[] { "References", "starts" }) {
			CompoundTag t = structures.getCompound(part);
			for (String id : t.getAllKeys()) {
				ResourceLocation rid = ResourceLocation.tryParse(id);
				var s = rid == null ? null : registry.get(rid);
				if (s != null && s.step() == GenerationStep.Decoration.SURFACE_STRUCTURES
						&& !(part.equals("starts") && t.getCompound(id).getString("id").equals("INVALID"))) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Chunk key as it stood at time (seconds since 1970) against the generator: kept if they
	 * differ, let go if not. fromSave: as its save has it (the world opening), which stands over
	 * what was kept of it, but not over a look at it as it stood in the game since the world opened.
	 * changedHere: touched (or to be looked at as if it was), which with a chunk changed as kept or
	 * beside one makes a single raised column enough.
	 */
	private void look(long key, EditedColumns.Blocks16 blocks, long time, boolean fromSave, boolean changedHere) {
		EditedSource s = source;
		if (s == null || closed) {
			return;
		}
		int cx = ChunkPos.getX(key), cz = ChunkPos.getZ(key);
		try {
			long t0 = System.nanoTime();
			FarColumns gen = s.inner.lod(cx * 16, cz * 16, 16, 1);
			EditedColumns.Edit e = EditedColumns.convert(blocks, gen, s::id, s::state);
			boolean exactTrees = !(s.inner instanceof VanillaSource);
			int[] counts = exactTrees ? EditedColumns.compare(e, gen, true, s::tree, s::solid) : EditedColumns.built(e, gen, s::tree, s::solid, s::natural);
			boolean few = changedHere || kept.containsKey(key) || besideChanged(cx, cz);
			boolean differs = EditedColumns.differs(counts, few ? EditedColumns.RAISED_BESIDE : EditedColumns.RAISED);
			lookedAt.incrementAndGet();
			lookNanos.addAndGet(System.nanoTime() - t0);
			if (DEBUG && counts[0] > 0) {
				LOGGER.info("Far view: chunk {}, {} {}:{}", cx, cz, differs ? "changed" : "nearly changed", exactTrees ? EditedColumns.explain(e, gen, true, s::tree, s::solid, blocks)
						: EditedColumns.unnatural(e, s::tree, s::solid, s::natural, s::state));
			}
			if (differs || counts[0] > 0) {
				EditedColumns.Summary summary = EditedColumns.summary(e, gen, s::tree, s::solid, exactTrees ? null : s::natural);
				if (differs) {
					keep(key, summary, pack(e, s), time, fromSave);
				} else {
					nearly(key, summary, pack(e, s), time, fromSave);
				}
			} else {
				let(key, fromSave);
			}
		} catch (IllegalStateException e) {
			// The world has closed.
		}
	}

	/**
	 * Chunk key changed: as it stood at time, its summary and its columns packed (fromSave as look
	 * says). Newly so, the nearly changed chunks beside it are changed too, and those beside them.
	 */
	private synchronized void keep(long key, EditedColumns.Summary summary, byte[] packed, long time, boolean fromSave) {
		if (!fresh(key, fromSave)) {
			return;
		}
		near.remove(key);
		if (hold(key, summary, packed, time)) {
			java.util.ArrayDeque<Long> beside = new java.util.ArrayDeque<>(List.of(key));
			while (!beside.isEmpty()) {
				long k = beside.pop();
				for (int dz = -1; dz <= 1; dz++) {
					for (int dx = -1; dx <= 1; dx++) {
						long b = ChunkPos.asLong(ChunkPos.getX(k) + dx, ChunkPos.getZ(k) + dz);
						Near n = near.remove(b);
						if (n != null && hold(b, n.summary(), n.packed(), n.time())) {
							beside.push(b);
						}
					}
				}
			}
		}
	}

	/** Chunk key held as changed (keep's, with the lock held): returns whether it is newly so. */
	private boolean hold(long key, EditedColumns.Summary summary, byte[] packed, long time) {
		Kept was = kept.get(key);
		int stamp = stamp(packed);
		long had = was == null || was.packed() == null ? 0 : was.packed().length;
		boolean wasSummaryOnly = was != null && was.packed() == null;
		if (packedBytes.get() - had + packed.length > MOST_BYTES) {
			// (Past the memory allowed: held by its summary alone, drawn only where a column stands for whole chunks.)
			if (!wasSummaryOnly) {
				summaryOnly.incrementAndGet();
			}
			if (!warned || DEBUG) {
				warned = true;
				LOGGER.warn("Far view: {} MB of changed chunks' columns held, the most allowed (-Dsprezfarview.editsMemory): chunk {}, {} held by its summary alone, and those changed after it"
						+ " till some are let go", MOST_BYTES >> 20, ChunkPos.getX(key), ChunkPos.getZ(key));
			}
			packed = null;
		} else if (wasSummaryOnly) {
			summaryOnly.decrementAndGet();
		}
		packedBytes.addAndGet((packed == null ? 0 : packed.length) - had);
		kept.put(key, new Kept(time, packed, stamp));
		unpacked.remove(key);
		index.put(ChunkPos.getX(key), ChunkPos.getZ(key), summary);
		dirty = true;
		if (was == null || was.stamp() != stamp) {
			tell(key);
		}
		return was == null;
	}

	/**
	 * Chunk key nearly changed (fromSave as look says): as it stood at time, its summary and its
	 * columns packed, held to be changed if a chunk beside it is (no longer changed if it was).
	 */
	private synchronized void nearly(long key, EditedColumns.Summary summary, byte[] packed, long time, boolean fromSave) {
		if (!fresh(key, fromSave)) {
			return;
		}
		drop(key);
		if (near.size() < MOST_NEAR || near.containsKey(key)) {
			near.put(key, new Near(summary, packed, time));
			dirty = true;
		} else if (DEBUG) {
			LOGGER.info("Far view: chunk {}, {} nearly changed, past the {} held as so", ChunkPos.getX(key), ChunkPos.getZ(key), MOST_NEAR);
		}
	}

	/** Whether a chunk beside chunk (cx, cz) is changed. */
	private boolean besideChanged(int cx, int cz) {
		for (int dz = -1; dz <= 1; dz++) {
			for (int dx = -1; dx <= 1; dx++) {
				if ((dx != 0 || dz != 0) && kept.containsKey(ChunkPos.asLong(cx + dx, cz + dz))) {
					return true;
				}
			}
		}
		return false;
	}

	/** Chunk key no longer changed (fromSave as look says). */
	private synchronized void let(long key, boolean fromSave) {
		if (fresh(key, fromSave)) {
			if (near.remove(key) != null) {
				dirty = true;
			}
			drop(key);
		}
	}

	/** Chunk key no longer held as changed (with the lock held), if it was: the far view and the server's players told. */
	private void drop(long key) {
		Kept was = kept.remove(key);
		if (was == null) {
			return;
		}
		if (was.packed() == null) {
			summaryOnly.decrementAndGet();
		} else {
			packedBytes.addAndGet(-was.packed().length);
		}
		unpacked.remove(key);
		index.put(ChunkPos.getX(key), ChunkPos.getZ(key), null);
		dirty = true;
		tell(key);
	}

	/**
	 * Whether a look at chunk key stands (fromSave as look says): one at it as it stood in the game
	 * always does (they come in order), one at its save only if there was none such since the world
	 * opened.
	 */
	private boolean fresh(long key, boolean fromSave) {
		if (fromSave) {
			return !seenLive.contains(key);
		}
		seenLive.add(key);
		unchecked.remove(key);
		return true;
	}

	/** The CRC-32 of packed columns. */
	private static int stamp(byte[] packed) {
		CRC32 c = new CRC32();
		c.update(packed);
		return (int) c.getValue();
	}

	/**
	 * A chunk's columns packed as kept (TileCodec): states by their names' numbers, and in place
	 * of biomes (the generator's are drawn) which columns differ from the generator's: 0 where one
	 * does, none where not.
	 */
	private byte[] pack(EditedColumns.Edit e, EditedSource s) {
		int[] c = e.columns().clone();
		for (int k = 0; k < 256; k++) {
			c[k * FarColumns.INTS + FarColumns.BIOME] = e.changed(k) ? 0 : -1;
		}
		return TileCodec.columns(new FarColumns(c, e.runs()), i -> names.number(s.state(i)), b -> b);
	}

	/**
	 * Packed columns as s numbers states (an IllegalArgumentException if they aren't a chunk's
	 * columns naming states there are names for: EditedCache.columns).
	 */
	private EditedColumns.Edit unpack(byte[] packed, EditedSource s) {
		int count = names.size();
		FarColumns c = EditedCache.columns(packed, count);
		int[] ids = new int[count];
		java.util.Arrays.fill(ids, Integer.MIN_VALUE);
		java.util.function.IntUnaryOperator id = n -> {
			if (n < 0) {
				return -1;
			}
			if (ids[n] == Integer.MIN_VALUE) {
				ids[n] = s.id(names.state(n));
			}
			return ids[n];
		};
		int w = FarColumns.INTS;
		int[] col = c.columns(), runs = c.runs();
		for (int k = 0; k < 256; k++) {
			for (int f : new int[] { FarColumns.CAP, FarColumns.SURFACE, FarColumns.SOIL, FarColumns.ROCK, FarColumns.FOLIAGE, FarColumns.TRUNK }) {
				col[k * w + f] = id.applyAsInt(col[k * w + f]);
			}
		}
		for (int r = 2; r < runs.length; r += 3) {
			runs[r] = id.applyAsInt(runs[r]);
		}
		// Which columns differ from the generator's (none marked: packed before that was kept, all count).
		long[] changed = new long[4];
		boolean any = false;
		for (int k = 0; k < 256; k++) {
			if (col[k * w + FarColumns.BIOME] == 0) {
				changed[k >> 6] |= 1L << (k & 63);
				any = true;
			}
			col[k * w + FarColumns.BIOME] = -1;
		}
		return new EditedColumns.Edit(col, runs, any ? changed : null);
	}

	/**
	 * As the world opens: what was kept read (the far view's threads wait for it), then the world
	 * looked over: the chunks kept whose save is from another time than they are kept from, those
	 * the cache said to look at, and those saved since it was last looked over (all of them the
	 * first time) that players spent a while near, nearest first. Chunks kept that the save no longer
	 * has are let go.
	 */
	private void scan() {
		long started = now(), t0 = System.nanoTime();
		long last = load();
		lastScanned = last;
		int fromCache = kept.size();
		unchecked.addAll(kept.keySet());
		unchecked.addAll(near.keySet());
		loaded();
		List<long[]> wanted = new ArrayList<>();
		if (!Files.isDirectory(regions)) {
			// (A new world: nothing saved yet.)
			unchecked.clear();
			save(started);
			return;
		}
		Set<Long> seen = new HashSet<>(), unread = new HashSet<>();
		try (var list = Files.newDirectoryStream(regions, "r.*.mca")) {
			ByteBuffer header = ByteBuffer.allocate(8192);
			for (Path p : list) {
				Matcher m = REGION.matcher(p.getFileName().toString());
				if (!m.matches()) {
					continue;
				}
				int rx = Integer.parseInt(m.group(1)), rz = Integer.parseInt(m.group(2));
				header.clear();
				try (FileChannel ch = FileChannel.open(p, StandardOpenOption.READ)) {
					while (header.hasRemaining() && ch.read(header) > 0) {
					}
				}
				if (header.position() < 8192) {
					unread.add(ChunkPos.asLong(rx, rz));
					continue;
				}
				for (int i = 0; i < 1024; i++) {
					if (header.getInt(4 * i) == 0) {
						continue;
					}
					int cx = rx * 32 + (i & 31), cz = rz * 32 + (i >> 5);
					long key = ChunkPos.asLong(cx, cz), saved = header.getInt(4096 + 4 * i) & 0xFFFFFFFFL;
					seen.add(key);
					Kept k = kept.get(key);
					Near n = near.get(key);
					long time = k != null ? k.time() : n != null ? n.time() : -1;
					boolean whole = time >= 0 || pending.contains(key);
					if (time >= 0 && Math.abs(saved - time) <= SLACK) {
						// (As kept: its save is what was looked at.)
						unchecked.remove(key);
						continue;
					}
					if (whole || saved >= last - 60) {
						// Those kept or to be looked at first, then nearest first.
						long dx = cx - centerX, dz = cz - centerZ;
						wanted.add(new long[] { (whole ? 0 : 1L << 40) + dx * dx + dz * dz, key, whole ? 1 : 0, saved });
					}
				}
			}
		} catch (IOException e) {
			LOGGER.warn("Far view: couldn't look over the world's region files in {}", regions, e);
			return;
		}
		Set<Long> held = new HashSet<>(kept.keySet());
		held.addAll(near.keySet());
		for (long key : held) {
			if (!seen.contains(key) && !unread.contains(ChunkPos.asLong(ChunkPos.getX(key) >> 5, ChunkPos.getZ(key) >> 5))) {
				// (The save has it no longer: the generator's again.)
				let(key, true);
				unchecked.remove(key);
			}
		}
		wanted.sort((a, b) -> Long.compare(a[0], b[0]));
		var codec = PalettedContainer.codecRW(net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY, BlockState.CODEC, PalettedContainer.Strategy.SECTION_STATES,
				net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
		int looked = 0;
		for (long[] w : wanted) {
			if (closed) {
				return;
			}
			try {
				ChunkPos pos = new ChunkPos(ChunkPos.getX(w[1]), ChunkPos.getZ(w[1]));
				if (w[2] == 0) {
					// First only its inhabited time and status, read without the rest made.
					var fields = new net.minecraft.nbt.visitors.CollectFields(new net.minecraft.nbt.visitors.FieldSelector(net.minecraft.nbt.LongTag.TYPE, "InhabitedTime"),
							new net.minecraft.nbt.visitors.FieldSelector(net.minecraft.nbt.StringTag.TYPE, "Status"),
							new net.minecraft.nbt.visitors.FieldSelector(CompoundTag.TYPE, "structures"));
					level.getChunkSource().chunkMap.chunkScanner().scanChunk(pos, fields).join();
					if (!(fields.getResult() instanceof CompoundTag few) || few.getLong("InhabitedTime") < INHABITED && !surfaceStructures(few.getCompound("structures"))
							|| !few.getString("Status").equals("minecraft:full")) {
						continue;
					}
				}
				Optional<CompoundTag> tag = level.getChunkSource().chunkMap.read(pos).join();
				if (tag.isEmpty()) {
					continue;
				}
				CompoundTag c = tag.get();
				if (!c.getString("Status").equals("minecraft:full")
						|| w[2] == 0 && c.getLong("InhabitedTime") < INHABITED && !surfaceStructures(c.getCompound("structures"))) {
					continue;
				}
				EditedColumns.Blocks16 blocks = decode(c, codec);
				if (blocks != null) {
					look(w[1], blocks, w[3], true, w[2] == 1);
					looked++;
				}
			} catch (RuntimeException e) {
				// A chunk that can't be read (an older format, a damaged file): left as generated.
			} finally {
				// (Once closed, a look may have been cut short: left unchecked.)
				if (!closed) {
					unchecked.remove(w[1]);
				}
			}
		}
		pending.clear();
		unchecked.clear();
		save(started);
		LOGGER.info("Far view: {} chunks players changed ({} as kept, {} looked at of {} read again or saved since last, in {} s); held: {}", kept.size(), fromCache, looked,
				wanted.size(), String.format("%.1f", (System.nanoTime() - t0) / 1e9), held());
	}

	/** A saved chunk's blocks, from its sections' block states. */
	private EditedColumns.Blocks16 decode(CompoundTag chunk, Codec<PalettedContainer<BlockState>> codec) {
		int min = level.getMinSection(), count = level.getSectionsCount();
		@SuppressWarnings("unchecked")
		PalettedContainer<BlockState>[] sections = new PalettedContainer[count];
		ListTag list = chunk.getList("sections", net.minecraft.nbt.Tag.TAG_COMPOUND);
		for (int i = 0; i < list.size(); i++) {
			CompoundTag section = list.getCompound(i);
			int s = section.getByte("Y") - min;
			if (s < 0 || s >= count) {
				continue;
			}
			if (section.contains("block_states", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
				sections[s] = codec.parse(NbtOps.INSTANCE, section.getCompound("block_states")).result().orElse(null);
			}
		}
		return new EditedColumns.Blocks16(sections, level.getMinBuildHeight());
	}

	/**
	 * What was kept, read (EditedCache: refused whole if it isn't sound, and the world looked over
	 * as if nothing were); without it, the old file's chunks (edited.dat) to be looked at. Returns
	 * when the world was last looked over (seconds since 1970, 0 never).
	 */
	private long load() {
		long t0 = System.nanoTime();
		EditedCache.Kept k;
		try {
			k = EditedCache.load(file);
		} catch (IOException | IllegalArgumentException e) {
			LOGGER.warn("Far view: couldn't read {}: the world is looked over for chunks players changed as if it were new", file, e);
			k = null;
		}
		if (k == null) {
			return loadOld();
		}
		EditedSource s = source;
		names.load(k.names());
		// (Compared with another source than this, as by another version, or kept before columns were
		// marked as the generator's or not: looked at again, drawn till then.)
		boolean same = k.source().equals(s.inner.describe()) && k.marked();
		int[] ids = new int[k.names().size()];
		for (int i = 0; i < ids.length; i++) {
			ids[i] = s.id(names.state(i));
		}
		for (EditedCache.Chunk c : k.chunks()) {
			EditedColumns.Summary m = c.summary();
			EditedColumns.Summary summary = new EditedColumns.Summary(m.top(), m.ground(), m.cover(), m.topState() < 0 ? -1 : ids[m.topState()], m.sideState() < 0 ? -1 : ids[m.sideState()]);
			if (c.kind() == EditedCache.NEAR) {
				if (c.packed().length > 0 && near.size() < MOST_NEAR) {
					near.put(c.key(), new Near(summary, c.packed(), same ? c.time() : 0));
				}
				continue;
			}
			byte[] packed = c.packed().length == 0 || packedBytes.get() + c.packed().length > MOST_BYTES ? null : c.packed();
			if (packed == null) {
				summaryOnly.incrementAndGet();
			} else {
				packedBytes.addAndGet(packed.length);
			}
			// (One held by its summary alone is looked at again, for its columns if they may be held now.)
			kept.put(c.key(), new Kept(same && packed != null ? c.time() : 0, packed, packed == null ? 0 : stamp(packed)));
			index.put(ChunkPos.getX(c.key()), ChunkPos.getZ(c.key()), summary);
		}
		if (summaryOnly.get() > 0) {
			LOGGER.warn("Far view: {} changed chunks held by their summaries alone, past the {} MB of their columns allowed (-Dsprezfarview.editsMemory)", summaryOnly.get(),
					MOST_BYTES >> 20);
		}
		for (long p : k.pending()) {
			pending.add(p);
		}
		LOGGER.info("Far view: {} changed chunks read from {} ({} kB) in {} ms", kept.size(), file.getFileName(), String.format("%.0f", sizeOf(file) / 1024.0),
				String.format("%.0f", (System.nanoTime() - t0) / 1e6));
		return k.looked();
	}

	/**
	 * What the changed chunks hold in memory, for the log: their packed columns, those unpacked,
	 * the summaries and their cells (those two reckoned from the objects' usual sizes); and how many
	 * chunks have been looked at, and the time a look takes (the generator's columns, the chunk's
	 * made, the two compared: summed up and packed only if it differs), and of them how many while
	 * loaded, and the time their copying took on the server's thread.
	 */
	String held() {
		long unpackedBytes = 0;
		for (Unpacked u : unpacked.values()) {
			unpackedBytes += 4L * (u.edit.columns().length + u.edit.runs().length) + 64;
		}
		// (A map entry, its key, the Kept and its array's header, the summary; a cell of 64.)
		long summaries = kept.size() * 152L + index.cells() * 300L;
		long looks = lookedAt.get(), lives = live.get();
		return String.format("%d kB of columns packed, %d unpacked (%d kB), %d kB of summaries and the like%s; %d chunks looked at, %.1f ms each; %d of them loaded, copied in %.2f ms each"
				+ " on the server's thread", packedBytes.get() >> 10, unpacked.size(), unpackedBytes >> 10, summaries >> 10,
				summaryOnly.get() > 0 ? "; " + summaryOnly.get() + " by their summaries alone" : "", looks, looks == 0 ? 0.0 : lookNanos.get() / 1e6 / looks, lives,
				lives == 0 ? 0.0 : copyNanos.get() / 1e6 / lives);
	}

	/** A file's size in bytes (0 if it isn't there). */
	private static long sizeOf(Path p) {
		try {
			return Files.isRegularFile(p) ? Files.size(p) : 0;
		} catch (IOException e) {
			return 0;
		}
	}

	/** The old file's changed chunks (edited.dat: their keys), to be looked at; returns when the world was last looked over (0 never). */
	private long loadOld() {
		if (!Files.isRegularFile(oldFile)) {
			return 0;
		}
		try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(Files.newInputStream(oldFile)))) {
			if (in.readInt() != OLD_MAGIC || in.readInt() != OLD_VERSION) {
				return 0;
			}
			long last = in.readLong();
			int n = in.readInt();
			if (n < 0 || n > EditedCache.MOST_CHUNKS) {
				return 0;
			}
			for (int i = 0; i < n; i++) {
				pending.add(in.readLong());
			}
			return last;
		} catch (IOException e) {
			LOGGER.warn("Far view: couldn't read {}", oldFile, e);
			return 0;
		}
	}

	/**
	 * When this opening's look over the world began (seconds since 1970), or -1 until it is done;
	 * and when the last one did, as read (what is kept says that until this one is done).
	 */
	private volatile long scanned = -1, lastScanned;

	/** The look over the world that began at started (seconds since 1970) is done: what was found kept. */
	private void save(long started) {
		scanned = started;
		save();
	}

	/**
	 * Once the server has stopped and saved its chunks: each chunk kept given its save's time, so
	 * the world opening next takes it as kept (the times are compared, SLACK). A chunk looked at
	 * and not changed since has a save of that or of earlier: the time kept from is when it was
	 * looked at, which the save's needn't be near (a chunk unloaded unchanged isn't saved again),
	 * and it would be read again for nothing. Those still to be looked at keep theirs, and so do
	 * those the look over the world as it opened hadn't got to (unchecked): their saves may hold
	 * what was never looked at. On the server's thread, a region file's header read for each
	 * region with a chunk kept.
	 */
	private void retime() {
		Set<Long> still = new HashSet<>(pending);
		still.addAll(queued.keySet());
		still.addAll(touched);
		still.addAll(unchecked);
		Map<Long, List<Long>> byRegion = new HashMap<>();
		for (Set<Long> keys : List.of(kept.keySet(), near.keySet())) {
			for (long key : keys) {
				if (!still.contains(key)) {
					byRegion.computeIfAbsent(ChunkPos.asLong(ChunkPos.getX(key) >> 5, ChunkPos.getZ(key) >> 5), r -> new ArrayList<>()).add(key);
				}
			}
		}
		int changed = 0;
		ByteBuffer header = ByteBuffer.allocate(8192);
		for (var r : byRegion.entrySet()) {
			Path p = regions.resolve("r." + ChunkPos.getX(r.getKey()) + "." + ChunkPos.getZ(r.getKey()) + ".mca");
			header.clear();
			try (FileChannel ch = FileChannel.open(p, StandardOpenOption.READ)) {
				while (header.hasRemaining() && ch.read(header) > 0) {
				}
			} catch (IOException x) {
				continue;
			}
			if (header.position() < 8192) {
				continue;
			}
			for (long key : r.getValue()) {
				int i = (ChunkPos.getX(key) & 31) + (ChunkPos.getZ(key) & 31) * 32;
				long saved = header.getInt(4096 + 4 * i) & 0xFFFFFFFFL;
				if (header.getInt(4 * i) == 0 || saved == 0) {
					continue;
				}
				Kept k = kept.get(key);
				if (k != null && k.time() != saved) {
					kept.put(key, new Kept(saved, k.packed(), k.stamp()));
					changed++;
				}
				Near n = near.get(key);
				if (n != null && n.time() != saved) {
					near.put(key, new Near(n.summary(), n.packed(), saved));
					changed++;
				}
			}
		}
		if (changed > 0) {
			save();
		}
		if (DEBUG || changed > 0) {
			LOGGER.info("Far view: {} kept chunks given their save's time", changed);
		}
	}

	/**
	 * What was found kept (EditedCache), off the render thread: each changed chunk, the chunks
	 * still to be looked at, and when the world was last looked over.
	 */
	private synchronized void save() {
		EditedSource s = source;
		if (s == null) {
			return;
		}
		dirty = false;
		List<EditedCache.Chunk> chunks = new ArrayList<>();
		for (var e : kept.entrySet()) {
			EditedColumns.Summary m = index.get(ChunkPos.getX(e.getKey()), ChunkPos.getZ(e.getKey()));
			if (m == null) {
				continue;
			}
			EditedColumns.Summary named = new EditedColumns.Summary(m.top(), m.ground(), m.cover(), m.topState() < 0 ? -1 : names.number(s.state(m.topState())),
					m.sideState() < 0 ? -1 : names.number(s.state(m.sideState())));
			byte[] packed = e.getValue().packed();
			chunks.add(new EditedCache.Chunk(e.getKey(), e.getValue().time(), EditedCache.CHANGED, named, packed == null ? new byte[0] : packed));
		}
		for (var e : near.entrySet()) {
			EditedColumns.Summary m = e.getValue().summary();
			EditedColumns.Summary named = new EditedColumns.Summary(m.top(), m.ground(), m.cover(), m.topState() < 0 ? -1 : names.number(s.state(m.topState())),
					m.sideState() < 0 ? -1 : names.number(s.state(m.sideState())));
			chunks.add(new EditedCache.Chunk(e.getKey(), e.getValue().time(), EditedCache.NEAR, named, e.getValue().packed()));
		}
		// Still to be looked at: those the cache said to and not yet, those unloaded and waiting, and those touched and still loaded.
		Set<Long> still = new HashSet<>(pending);
		still.addAll(queued.keySet());
		still.addAll(touched);
		try {
			EditedCache.save(file, new EditedCache.Kept(scanned >= 0 ? scanned : lastScanned, s.inner.describe(), names.all(), still.stream().mapToLong(Long::longValue).toArray(), chunks));
			Files.deleteIfExists(oldFile);
		} catch (IOException | RuntimeException e) {
			dirty = true;
			LOGGER.warn("Far view: couldn't keep {}", file, e);
		}
	}

	/**
	 * The block states named in the packed columns, numbered in the order first met (the game's own
	 * numbers change with the mods installed). Any thread.
	 */
	private static final class Names {
		/** The names by number, the states they name (air for one the game hasn't now), and each state's number. */
		private final List<String> names = new ArrayList<>();
		private final List<BlockState> states = new ArrayList<>();
		private final Map<BlockState, Integer> numbers = new HashMap<>();

		/** How many are numbered. */
		synchronized int size() {
			return names.size();
		}

		/** State s's number, numbered now if it isn't yet. */
		synchronized int number(BlockState s) {
			if (s == null) {
				s = Blocks.AIR.defaultBlockState();
			}
			Integer n = numbers.get(s);
			if (n == null) {
				n = names.size();
				names.add(BlockStateParser.serialize(s));
				states.add(s);
				numbers.put(s, n);
			}
			return n;
		}

		/** The state numbered n. */
		synchronized BlockState state(int n) {
			return states.get(n);
		}

		/** The names, by number. */
		synchronized List<String> all() {
			return new ArrayList<>(names);
		}

		/** Names kept, numbered in their order (before any other is). */
		synchronized void load(List<String> kept) {
			for (String name : kept) {
				BlockState s;
				try {
					s = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), name, false).blockState();
				} catch (Exception e) {
					s = Blocks.AIR.defaultBlockState();
				}
				numbers.putIfAbsent(s, names.size());
				names.add(name);
				states.add(s);
			}
		}
	}
}
