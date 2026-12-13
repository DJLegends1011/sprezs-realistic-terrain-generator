package net.sprezmods.farview.source;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.storage.LevelResource;
import net.sprezmods.farview.FarEvents;
import net.sprezmods.farview.api.FarColumns;
import net.sprezmods.farview.api.FarSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The chunks of the world open whose blocks players have changed from what its generator makes
 * there (a house, a mine, a felled wood, a flattened hill), for the far view to draw as they stand
 * (EditedSource). A chunk is looked at once a player has spent a while near it (its inhabited time,
 * the game's own count: buildings take time, passing by doesn't): as it unloads, and as the world
 * opens, those saved since the last look (the region files' times), nearest first, on a thread of
 * their own. Which chunks were changed is kept in the world's folder (sprezfarview/edited.dat, a
 * few bytes a chunk); what stands there is read from the world's own save each time. On a server
 * that streams the far land (StreamServer), the same, its players told of each chunk as it changes.
 */
public final class EditedChunks implements EditedSource.Edits {
	private static final Logger LOGGER = LoggerFactory.getLogger("sprezfarview");
	/** Ticks a player must have been near a chunk (within the simulation distance) for it to be looked at (3 minutes). */
	private static final long INHABITED = Long.getLong("sprezfarview.editedTicks", 3600);
	/** The most chunks held (16 kB or so each). */
	private static final int MOST = 8192;
	/** edited.dat's first two ints: its mark ("SFVE") and its format's version. */
	private static final int MAGIC = 0x53465645, VERSION = 1;
	/** A region file's name, with its region's x and z (a region is 32 x 32 chunks). */
	private static final Pattern REGION = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");

	/** -Dsprezfarview.debugEdits: the chunks looked at, logged. */
	private static final boolean DEBUG = Boolean.getBoolean("sprezfarview.debugEdits");
	/** Counted for that log: chunks seen unloading (only while it is on), and chunks looked at. */
	private final java.util.concurrent.atomic.AtomicLong unloads = new java.util.concurrent.atomic.AtomicLong(), lookedAt = new java.util.concurrent.atomic.AtomicLong();

	/** The world open's changed chunks, or null: one world's at a time ({@link #open} lets go of the last). */
	private static volatile EditedChunks current;

	/** The world they are of. */
	final ServerLevel level;
	/** Where the changed chunks' keys are kept (edited.dat), and the folder of the world's region files. */
	private final Path file, regions;
	/** The changed chunks as they stand, by key (ChunkPos.pack). */
	private final ConcurrentHashMap<Long, EditedColumns.Edit> edits = new ConcurrentHashMap<>();
	/** Their summaries, by where they are (for the far view's widest columns). */
	private final EditedIndex index = new EditedIndex();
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
	/** Set as the world closes: no chunk is looked at from then on. */
	private volatile boolean closed;
	/**
	 * The chunk the world is looked over from as it opens, nearest first: the player's, or for a
	 * server's streaming the world's spawn.
	 */
	private final int centerX, centerZ;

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
	 * own (dimensions/namespace/path/region) if that folder is there, else the world's (region).
	 */
	private EditedChunks(ServerLevel level, int centerX, int centerZ) {
		this.level = level;
		this.centerX = centerX;
		this.centerZ = centerZ;
		Path root = level.getServer().getWorldPath(LevelResource.ROOT);
		file = root.resolve("sprezfarview").resolve("edited.dat");
		ResourceLocation id = level.dimension().location();
		Path dimension = root.resolve("dimensions").resolve(id.getNamespace()).resolve(id.getPath()).resolve("region");
		regions = Files.isDirectory(dimension) ? dimension : root.resolve("region");
	}

	/** Watches chunks unloading, and keeps what was found as the server stops. */
	public static void register() {
		FarEvents.CHUNK_UNLOAD.add((level, chunk) -> {
			EditedChunks e = current;
			if (e != null && e.level == level) {
				e.unloaded(chunk);
			}
		});
		FarEvents.SERVER_STOPPING.add(server -> closeCurrent());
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
			closeCurrent();
			e = new EditedChunks(w, centerX, centerZ);
			e.source = new EditedSource(inner, e);
			current = e;
			EditedChunks started = e;
			e.scanner.execute(() -> {
				try {
					started.scan();
				} catch (RuntimeException x) {
					LOGGER.warn("Far view: couldn't look over the world for chunks players changed", x);
				}
			});
		} else {
			// (Laid out again in the same world: the same chunks, a new source.)
			e.source = new EditedSource(inner, e);
		}
		e.local |= local;
		return e.source;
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
		return new HashSet<>(edits.keySet());
	}

	/** The source the chunks are compared with: the generator's, with these edits over it. */
	public EditedSource source() {
		return source;
	}

	/** Lets go of the world open's, if any: its threads stopped, and which chunks are changed kept. */
	private static synchronized void closeCurrent() {
		EditedChunks e = current;
		current = null;
		if (e != null) {
			e.closed = true;
			e.worker.shutdownNow();
			e.scanner.shutdownNow();
			e.save();
		}
	}

	@Override
	public Long changed() {
		return changed.poll();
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
	public EditedIndex index() {
		return index;
	}

	/** Chunk key as it stands, if changed, else null. */
	public EditedColumns.Edit get(long key) {
		return edits.get(key);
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

	/**
	 * On the server thread: a chunk unloading, looked at (on the edits' thread) if players were near
	 * it a while. (Its sections as they are: an unloaded chunk is changed no more, and one loaded
	 * again is read anew.)
	 */
	private void unloaded(LevelChunk chunk) {
		if (DEBUG && unloads.incrementAndGet() % 200 == 0) {
			LOGGER.info("Far view: {} chunks unloaded, {} looked at; this one inhabited {} ticks", unloads.get(), lookedAt.get(), chunk.getInhabitedTime());
		}
		if (closed || chunk.getInhabitedTime() < INHABITED && !surfaceStructure(chunk)) {
			return;
		}
		LevelChunkSection[] sections = chunk.getSections();
		@SuppressWarnings("unchecked")
		PalettedContainer<BlockState>[] copy = new PalettedContainer[sections.length];
		for (int s = 0; s < sections.length; s++) {
			if (sections[s] != null && !sections[s].hasOnlyAir()) {
				copy[s] = sections[s].getStates();
			}
		}
		EditedColumns.Blocks16 blocks = new EditedColumns.Blocks16(copy, level.getMinBuildHeight());
		long key = ChunkPos.asLong(chunk.getPos().x, chunk.getPos().z);
		try {
			worker.execute(() -> look(key, blocks));
		} catch (java.util.concurrent.RejectedExecutionException e) {
			// Closed.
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

	/** Chunk key as it stands against the generator: kept if they differ, let go if not. */
	private void look(long key, EditedColumns.Blocks16 blocks) {
		EditedSource s = source;
		if (s == null || closed) {
			return;
		}
		int cx = ChunkPos.getX(key), cz = ChunkPos.getZ(key);
		try {
			FarColumns gen = s.inner.lod(cx * 16, cz * 16, 16, 1);
			EditedColumns.Edit e = EditedColumns.convert(blocks, gen, s::id);
			boolean exactTrees = true;
			boolean differs = exactTrees ? EditedColumns.differs(e, gen, true, s::tree, s::solid) : EditedColumns.built(e, gen, s::tree, s::solid, s::natural);
			lookedAt.incrementAndGet();
			if (DEBUG && differs) {
				LOGGER.info("Far view: chunk {}, {} changed:{}", cx, cz, exactTrees ? EditedColumns.explain(e, gen, true, s::tree, s::solid, blocks)
						: EditedColumns.unnatural(e, s::tree, s::solid, s::natural, s::state));
			}
			if (differs) {
				if (edits.size() < MOST || edits.containsKey(key)) {
					edits.put(key, e);
					index.put(cx, cz, EditedColumns.summary(e, gen, s::tree, s::solid, exactTrees ? null : s::natural));
					tell(key);
				}
			} else if (edits.remove(key) != null) {
				index.put(cx, cz, null);
				tell(key);
			}
		} catch (IllegalStateException e) {
			// The world has closed.
		}
	}

	/**
	 * As the world opens: the chunks changed when last open, and those saved since it was last
	 * looked over (all of them the first time), nearest first, those players spent a while near.
	 */
	private void scan() {
		long started = System.currentTimeMillis() / 1000, t0 = System.nanoTime();
		Set<Long> known = new HashSet<>();
		long last = load(known);
		List<long[]> wanted = new ArrayList<>();
		if (!Files.isDirectory(regions)) {
			// (A new world: nothing saved yet.)
			save(started);
			return;
		}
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
					continue;
				}
				for (int i = 0; i < 1024; i++) {
					if (header.getInt(4 * i) == 0) {
						continue;
					}
					int cx = rx * 32 + (i & 31), cz = rz * 32 + (i >> 5);
					long key = ChunkPos.asLong(cx, cz);
					if (known.contains(key) || (header.getInt(4096 + 4 * i) & 0xFFFFFFFFL) >= last - 60) {
						// Those changed when last open first, then nearest first.
						long dx = cx - centerX, dz = cz - centerZ;
						boolean was = known.contains(key);
						wanted.add(new long[] { (was ? 0 : 1L << 40) + dx * dx + dz * dz, key, was ? 1 : 0 });
					}
				}
			}
		} catch (IOException e) {
			LOGGER.warn("Far view: couldn't look over the world's region files in {}", regions, e);
			return;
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
					look(w[1], blocks);
					looked++;
				}
			} catch (RuntimeException e) {
				// A chunk that can't be read (an older format, a damaged file): left as generated.
			}
		}
		save(started);
		LOGGER.info("Far view: {} chunks players changed ({} looked at of {} saved since last, in {} s)", edits.size(), looked, wanted.size(),
				String.format("%.1f", (System.nanoTime() - t0) / 1e9));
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

	/** The chunks changed when last kept, into known; and when the world was last looked over (seconds, 0 never). */
	private long load(Set<Long> known) {
		if (!Files.isRegularFile(file)) {
			return 0;
		}
		try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(Files.newInputStream(file)))) {
			if (in.readInt() != MAGIC || in.readInt() != VERSION) {
				return 0;
			}
			long last = in.readLong();
			int n = in.readInt();
			for (int i = 0; i < n; i++) {
				known.add(in.readLong());
			}
			return last;
		} catch (IOException e) {
			LOGGER.warn("Far view: couldn't read {}", file, e);
			return 0;
		}
	}

	/**
	 * When this opening's look over the world began (seconds since 1970), or -1 until it is done:
	 * nothing is kept before then.
	 */
	private long scanned = -1;

	/**
	 * The look over the world that began at started (seconds since 1970) is done: kept, with which
	 * chunks are changed.
	 */
	private void save(long started) {
		scanned = started;
		save();
	}

	/** Which chunks are changed, and when the world was last looked over (if it was, this time). */
	private synchronized void save() {
		if (scanned < 0) {
			// (Not looked over this time: what was kept stands.)
			return;
		}
		try {
			Files.createDirectories(file.getParent());
			try (DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(file)))) {
				out.writeInt(MAGIC);
				out.writeInt(VERSION);
				out.writeLong(scanned);
				var keys = new ArrayList<>(edits.keySet());
				out.writeInt(keys.size());
				for (long k : keys) {
					out.writeLong(k);
				}
			}
		} catch (IOException e) {
			LOGGER.warn("Far view: couldn't keep {}", file, e);
		}
	}
}
