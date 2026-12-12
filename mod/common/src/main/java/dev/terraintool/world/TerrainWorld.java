package dev.terraintool.world;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReferenceArray;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A world of continents open in the generator: its handle, and the game's block states for the
 * generator's state indices (parsed once each, as they first turn up).
 *
 * <p>A world keeps its definition (the continent scale, the distance between continents and
 * every continent's recipe) in its save, {@code terraintool/world.json}, so it generates the
 * same however the mod or the tuner's saved continents change later. A new world takes the
 * definition the tuner's World view sent ({@code config/terraintool/world.json}), or the
 * built-in continents, with what its creator chose on the Customize screen applied.
 */
public final class TerrainWorld {
	private static final Logger LOGGER = LoggerFactory.getLogger("terraintool");

	/** The save of the server starting or running (set at server start), for the definition. */
	private static volatile Path worldDir;
	/** The world open, or null: one at a time ({@link #get} closes it to open another). */
	private static volatile TerrainWorld current;

	/** The game's seed for the world. */
	public final long seed;
	/** The dimension's lowest y and its height in blocks. */
	public final int minY, height;
	/** The generator. */
	private final Native lib;
	/** The generator's handle on this world ({@link Native#open}), freed when the world closes. */
	private final MemorySegment handle;
	/**
	 * Calls into the generator under way, and whether the world is closed: closing waits for the
	 * calls under way and frees the generator, and calls after it don't reach it (Distant
	 * Horizons' threads may still ask for biomes as the world closes).
	 */
	private final java.util.concurrent.atomic.AtomicInteger users = new java.util.concurrent.atomic.AtomicInteger();
	private volatile boolean closed;
	/** The game's block states by the generator's index: null until {@link #state} first parses one. */
	private final AtomicReferenceArray<BlockState> states;
	/** The generator's biomes' ids ({@code minecraft:plains}) by its index. */
	public final String[] biomes;
	/** Vanilla's structures in this world, as its definition has them. */
	public final VanillaStructures vanilla;
	/** Its terrain (its definition's {@code terrain}): smooth (worlds that don't say), blocky, or vanilla (blocks alone). */
	public final String terrain;

	/**
	 * Opens the world in the generator from its definition ({@link #definition}), and sets whether
	 * the ground is blocky ({@code SmoothGround.blockyWorld}); throws if the generator can't be
	 * loaded, the definition can't be read or kept, or the generator can't open the world from it.
	 */
	private TerrainWorld(long seed, int minY, int height, Optional<ContinentsSettings> settings) {
		this.seed = seed;
		this.minY = minY;
		this.height = height;
		lib = Native.get();
		String def = definition(settings);
		vanilla = VanillaStructures.of(def);
		terrain = com.google.gson.JsonParser.parseString(def).getAsJsonObject().get("terrain") instanceof com.google.gson.JsonPrimitive t && t.isString() ? t.getAsString() : "smooth";
		dev.terraintool.block.SmoothGround.blockyWorld = blocky();
		if (blocky()) {
			LOGGER.info("SRTG world's terrain: {} (whole-block ground, no smooth ground)", terrain);
		}
		handle = lib.open(def, seed, minY, height);
		if (handle.address() == 0) {
			throw new IllegalStateException("The SRTG world couldn't be opened: " + lib.lastError());
		}
		states = new AtomicReferenceArray<>(lib.stateCount());
		blockEntity = new byte[lib.stateCount()];
		flowing = new byte[lib.stateCount()];
		biomes = new String[lib.biomeCount()];
		for (int i = 0; i < biomes.length; i++) {
			biomes[i] = lib.biomeName(i);
		}
	}

	/**
	 * The world for this seed and dimension, opened on first use (one at a time); a new world
	 * takes {@code settings} into its definition.
	 */
	public static TerrainWorld get(long seed, int minY, int height, Optional<ContinentsSettings> settings) {
		TerrainWorld w = current;
		if (w != null && w.seed == seed && w.minY == minY && w.height == height) {
			return w;
		}
		synchronized (TerrainWorld.class) {
			w = current;
			if (w == null || w.seed != seed || w.minY != minY || w.height != height) {
				if (w != null) {
					w.close();
				}
				w = new TerrainWorld(seed, minY, height, settings);
				current = w;
				LOGGER.info("SRTG world open: seed {}, Y {} to {}", seed, minY, minY + height);
			}
			return w;
		}
	}

	/** The world already open, if any (for biome lookups outside chunk generation). */
	public static TerrainWorld current() {
		return current;
	}

	/**
	 * As a server starts (a singleplayer world's too), before its levels load: notes its save's
	 * folder, where the world's definition is kept, and stops it (by throwing) if its world is
	 * SRTG's and the generator can't be loaded here, or the kept definition can't be read or is of a
	 * newer generation than this version makes.
	 */
	public static void serverStarting(MinecraftServer server) {
		worldDir = server.getWorldPath(LevelResource.ROOT);
		// Without the generator the first chunk would fail: stop before anything is generated.
		// (Singleplayer never gets here: the client stops first, ClientWorldGuard.)
		String problem = usesContinents(server.registryAccess()) ? Native.problem() : null;
		if (problem != null) {
			LOGGER.error("This server's world is an SRTG world, which can't be made or opened here (above). The server stops before generating anything, so the world is left as it was.");
			throw new IllegalStateException(problem);
		}
		// Nor with another definition than the world's own (see KeptDefinition).
		problem = usesContinents(server.registryAccess()) ? KeptDefinition.problem(worldDir) : null;
		if (problem != null) {
			LOGGER.error("{} The server stops before generating anything, so the world is left as it was.", problem);
			throw new IllegalStateException(problem);
		}
	}

	/** Whether a world's overworld is made by SRTG (its dimensions, as its save or world type has them). */
	public static boolean usesContinents(net.minecraft.core.RegistryAccess registries) {
		return registries.lookup(net.minecraft.core.registries.Registries.LEVEL_STEM)
				.flatMap(r -> r.getOptional(net.minecraft.world.level.dimension.LevelStem.OVERWORLD))
				.map(s -> s.generator() instanceof ContinentsChunkGenerator)
				.orElse(false);
	}

	/** As the server stops: closes the open world, if any, and forgets its save folder and blocky ground. */
	public static void serverStopped(MinecraftServer server) {
		synchronized (TerrainWorld.class) {
			if (current != null) {
				current.close();
				current = null;
			}
			worldDir = null;
			dev.terraintool.block.SmoothGround.blockyWorld = false;
		}
	}

	/**
	 * Closes the world: calls from now on don't reach the generator, and it is freed once those
	 * under way have returned (if one hasn't after 10 seconds, it is left unfreed).
	 */
	private void close() {
		closed = true;
		long until = System.currentTimeMillis() + 10_000;
		while (users.get() > 0) {
			if (System.currentTimeMillis() > until) {
				// A call that never returns: leave the generator be rather than free it under it.
				LOGGER.warn("SRTG world closed with the generator still in use; not freed");
				return;
			}
			Thread.onSpinWait();
			Thread.yield();
		}
		lib.close(handle);
	}

	/** Starts a call into the generator: false if the world is closed (the call mustn't be made). */
	private boolean enter() {
		users.incrementAndGet();
		if (closed) {
			users.decrementAndGet();
			return false;
		}
		return true;
	}

	/** Ends a call {@link #enter} started. */
	private void exit() {
		users.decrementAndGet();
	}

	private IllegalStateException closedError() {
		return new IllegalStateException("The SRTG world is closed");
	}

	/**
	 * A new world's definition before its creator's choices: the one the tuner's World view
	 * sent, or the built-in continents. (What the Customize screen starts from.)
	 */
	public static String newWorldDefinition(Native lib) {
		Path tuner = dev.terraintool.platform.Platform.get().configDir().resolve("terraintool").resolve("world.json");
		if (Files.exists(tuner)) {
			try {
				String def = Files.readString(tuner, StandardCharsets.UTF_8);
				LOGGER.info("New SRTG world from the tuner's World view ({})", tuner);
				return def;
			} catch (IOException e) {
				LOGGER.error("Couldn't read the tuner's world ({}), using the built-in continents", tuner, e);
			}
		}
		LOGGER.info("New SRTG world from the built-in continents");
		return lib.builtinWorld();
	}

	/** The world's definition: kept in its save, or (new) the tuner's or the built-in one with its creator's choices, saved into it. */
	private String definition(Optional<ContinentsSettings> settings) {
		Path dir = worldDir;
		Path kept = dir == null ? null : KeptDefinition.file(dir);
		try {
			if (kept != null && Files.exists(kept)) {
				LOGGER.info("SRTG world as kept in its save ({})", kept);
				return ContinentsSettings.asKept(Files.readString(kept, StandardCharsets.UTF_8));
			}
			String def = newWorldDefinition(lib);
			if (settings.isPresent()) {
				def = settings.get().apply(def);
				LOGGER.info("Customized: {}", settings.get());
			}
			// A new world has structures unless its creator turned them off, and lower land on small continents.
			def = ContinentsSettings.forNewWorld(def);
			if (kept != null) {
				Files.createDirectories(kept.getParent());
				Files.writeString(kept, def, StandardCharsets.UTF_8);
			}
			return def;
		} catch (IOException e) {
			// Never another definition in its place: the world's new chunks wouldn't match its old
			// ones. (A kept definition that can't be read is caught before the world opens, with
			// a message: ClientWorldGuard, serverStarting.)
			throw new IllegalStateException("The SRTG world's definition couldn't be read or kept (" + kept + ")", e);
		}
	}

	/** Whether its terrain is blocky (blocky, or vanilla blocks alone): whole-block ground, nothing smooth. */
	public boolean blocky() {
		return !terrain.equals("smooth");
	}

	/** How many block states the generator has (the indices {@link #state} takes). */
	public int stateCount() {
		return states.length();
	}

	/** The game's block state for the generator's index. */
	public BlockState state(int i) {
		BlockState s = states.get(i);
		if (s == null) {
			String text = lib.stateString(i);
			try {
				s = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, text, false).blockState();
			} catch (CommandSyntaxException | RuntimeException e) {
				LOGGER.warn("Unknown block state from the generator: {} ({})", text, e.getMessage());
				s = Blocks.STONE.defaultBlockState();
			}
			states.set(i, s);
		}
		return s;
	}

	/** Buffers for one chunk, one set per thread. */
	private static final ThreadLocal<MemorySegment[]> BUFFERS = new ThreadLocal<>();

	/** This thread's two buffers: a chunk's state indices (height × 256 ints) and its 16 biomes. */
	private MemorySegment[] buffers() {
		MemorySegment[] b = BUFFERS.get();
		if (b == null || b[0].byteSize() < (long) height * 256 * 4) {
			Arena a = Arena.ofAuto();
			b = new MemorySegment[] { a.allocate((long) height * 256 * 4, 4), a.allocate(16) };
			BUFFERS.set(b);
		}
		return b;
	}

	/** A chunk: its state indices (height × 256: y, then z, then x), its 16 biomes, and the y above its highest block. */
	public record Chunk(MemorySegment states, byte[] biomes, int top) {
		/** The state index at i: ((y - minY) × 16 + z) × 16 + x, with x and z within the chunk (0 to 15). */
		public int state(int i) {
			return states.getAtIndex(java.lang.foreign.ValueLayout.JAVA_INT, i);
		}
	}

	/** Chunk (cx, cz), valid until this thread asks for another. */
	public Chunk chunk(int cx, int cz) {
		if (!enter()) {
			throw closedError();
		}
		try {
			MemorySegment[] b = buffers();
			int top = lib.chunk(handle, cx, cz, b[0], b[1]);
			if (top == Native.FAILED) {
				throw new IllegalStateException("The SRTG generator failed on chunk " + cx + ", " + cz + ": " + lib.lastError());
			}
			return new Chunk(b[0], b[1].toArray(java.lang.foreign.ValueLayout.JAVA_BYTE), top);
		} finally {
			exit();
		}
	}

	/**
	 * Chunk (cx, cz)'s biomes by 4 × 4 × 4 blocks from the world's bottom up (y, then z, then x):
	 * the ground's, and underground the caves' own (all the first once the world is closed).
	 */
	public byte[] biomes3d(int cx, int cz) {
		int n = height / 4 * 16;
		if (!enter()) {
			return new byte[n];
		}
		try (java.lang.foreign.Arena a = java.lang.foreign.Arena.ofConfined()) {
			MemorySegment out = a.allocate(n);
			if (lib.biomes3d(handle, cx, cz, out) == Native.FAILED) {
				throw new IllegalStateException("The SRTG generator failed on chunk " + cx + ", " + cz + "'s biomes: " + lib.lastError());
			}
			return out.toArray(java.lang.foreign.ValueLayout.JAVA_BYTE);
		} finally {
			exit();
		}
	}

	/** Chunk (cx, cz)'s 16 biomes (all the first, once the world is closed). */
	public byte[] biomes(int cx, int cz) {
		if (!enter()) {
			return new byte[16];
		}
		try {
			MemorySegment b = buffers()[1];
			if (lib.biomes(handle, cx, cz, b) == Native.FAILED) {
				throw new IllegalStateException("The SRTG generator failed on chunk " + cx + ", " + cz + "'s biomes: " + lib.lastError());
			}
			return b.toArray(java.lang.foreign.ValueLayout.JAVA_BYTE);
		} finally {
			exit();
		}
	}

	/** The y above column (x, z)'s ground; with {@code wet}, above its water if it has any. */
	public int ground(int x, int z, boolean wet) {
		if (!enter()) {
			return minY + 64;
		}
		try {
			int[] water = new int[1];
			int y = lib.ground(handle, x, z, water);
			if (y == Native.FAILED) {
				return minY + 64;
			}
			return wet ? Math.max(y, water[0]) : y;
		} finally {
			exit();
		}
	}

	/** Where players first appear, as x, y, z; null once the world is closed, or if the generator failed. */
	public int[] spawn() {
		if (!enter()) {
			return null;
		}
		try {
			return lib.spawn(handle);
		} finally {
			exit();
		}
	}

	/** What is at block (x, z), for the debug screen: the continent's name, cell and seed, or "open sea". */
	public String describe(int x, int z) {
		return text(() -> lib.describe(handle, x, z));
	}

	/**
	 * Builds the continents within r blocks of (x, z), most at most, ahead of their first chunks:
	 * how many were built (0 once the world is closed).
	 */
	public int prepare(int x, int z, int r, int most) {
		if (!enter()) {
			return 0;
		}
		try {
			int n = lib.prepare(handle, x, z, r, most);
			if (n == Native.FAILED) {
				LOGGER.warn("SRTG couldn't build the continents near {}, {}: {}", x, z, lib.lastError());
				return 0;
			}
			return n;
		} finally {
			exit();
		}
	}

	/**
	 * The ground seen from afar (for the far view and Distant Horizons): n x n columns from block
	 * (x0, z0), each stride blocks across, {@link FarColumns#INTS} ints each, and their runs, 3
	 * ints each (y from, y to, state): see {@code Gen::lod}.
	 */
	public FarColumns lod(int x0, int z0, int n, int stride) {
		if (!enter()) {
			throw closedError();
		}
		try (java.lang.foreign.Arena a = java.lang.foreign.Arena.ofConfined()) {
			MemorySegment out = a.allocate(java.lang.foreign.ValueLayout.JAVA_INT, (long) n * n * FarColumns.INTS);
			// Room for a run or two a column; asked again with what they take if they took more.
			long cap = (long) n * n * 6;
			MemorySegment runs = a.allocate(java.lang.foreign.ValueLayout.JAVA_INT, cap);
			int took = lib.lod(handle, x0, z0, n, stride, out, runs, cap);
			if (took > cap) {
				cap = took;
				runs = a.allocate(java.lang.foreign.ValueLayout.JAVA_INT, cap);
				took = lib.lod(handle, x0, z0, n, stride, out, runs, cap);
			}
			if (took == Native.FAILED || took > cap) {
				throw new IllegalStateException("The SRTG generator failed on the far ground at " + x0 + ", " + z0 + ": " + lib.lastError());
			}
			return new FarColumns(out.toArray(java.lang.foreign.ValueLayout.JAVA_INT), runs.asSlice(0, (long) took * 4).toArray(java.lang.foreign.ValueLayout.JAVA_INT));
		} finally {
			exit();
		}
	}

	/** How many ints a tree takes in {@link #trees} (Far View's FarSource.TREE_INTS). */
	public static final int TREE_INTS = 10;

	/** The trees the far view draws in n x n samples a stride apart from block (x0, z0), {@link #TREE_INTS} ints each ({@code tt_trees}). */
	public int[] trees(int x0, int z0, int n, int stride) {
		if (!enter()) {
			throw closedError();
		}
		try (java.lang.foreign.Arena a = java.lang.foreign.Arena.ofConfined()) {
			long cap = 4096L * TREE_INTS;
			MemorySegment out = a.allocate(java.lang.foreign.ValueLayout.JAVA_INT, cap);
			int took = lib.trees(handle, x0, z0, n, stride, out, cap);
			if (took > cap) {
				cap = took;
				out = a.allocate(java.lang.foreign.ValueLayout.JAVA_INT, cap);
				took = lib.trees(handle, x0, z0, n, stride, out, cap);
			}
			if (took == Native.FAILED || took > cap) {
				throw new IllegalStateException("The SRTG generator failed on the far trees at " + x0 + ", " + z0 + ": " + lib.lastError());
			}
			return out.asSlice(0, (long) took * 4).toArray(java.lang.foreign.ValueLayout.JAVA_INT);
		} finally {
			exit();
		}
	}

	/** Chunk (cx, cz)'s structures' block entity data and entities, as the generator's JSON. */
	public String marks(int cx, int cz) {
		return text(() -> lib.marks(handle, cx, cz));
	}

	/** The structures within r blocks of (x, z), nearest first, as the generator's JSON. */
	public String sites(int x, int z, int r) {
		return text(() -> lib.sites(handle, x, z, r));
	}

	/** A call into the generator for text; throws if the world is closed. */
	private String text(java.util.function.Supplier<String> call) {
		if (!enter()) {
			throw closedError();
		}
		try {
			return call.get();
		} finally {
			exit();
		}
	}

	/**
	 * Whether the generator's state i is a spring (a fluid source it writes with its level said,
	 * {@code [level=0]}): set flowing once its chunk is in the world.
	 */
	public boolean flows(int i) {
		byte k = flowing[i];
		if (k == 0) {
			k = lib.stateString(i).endsWith("[level=0]") ? (byte) 2 : (byte) 1;
			flowing[i] = k;
		}
		return k == 2;
	}

	/** What {@link #flows} found, by state index: 0 not asked yet, 1 no, 2 yes. */
	private final byte[] flowing;

	/** Whether the game's state for index i has a block entity (a chest, a sign, a bed). */
	public boolean hasBlockEntity(int i) {
		byte k = blockEntity[i];
		if (k == 0) {
			k = state(i).hasBlockEntity() ? (byte) 2 : (byte) 1;
			blockEntity[i] = k;
		}
		return k == 2;
	}

	/** What {@link #hasBlockEntity} found, by state index: 0 not asked yet, 1 no, 2 yes. */
	private final byte[] blockEntity;

	/** Block column (x, z)'s animals, as the generator's JSON (see {@link Fauna}). */
	String fauna(int x, int z) {
		return text(() -> lib.fauna(handle, x, z));
	}

	private final Fauna fauna = new Fauna(this);

	/** Each continent's own animals. */
	public Fauna fauna() {
		return fauna;
	}
}
