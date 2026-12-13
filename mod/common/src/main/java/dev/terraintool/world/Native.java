package dev.terraintool.world;

import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/**
 * The terrain generator: terrain-core in Rust ({@code crates/mc-native}), a native library
 * shipped in the jar and called through Java's foreign function API (no JNI). Every function
 * there catches its own failures and reports them through {@link #lastError()}.
 */
public final class Native {
	private static final Logger LOGGER = LoggerFactory.getLogger("terraintool");
	/** The library's API version this code was written against ({@code ffi::API_VERSION}). */
	private static final int API_VERSION = 10;
	/** What an int function returns when it failed ({@code ffi::FAILED}); {@link #lastError()} says why. */
	public static final int FAILED = Integer.MIN_VALUE;

	/** The library, once loaded. */
	private static volatile Native instance;
	/** Why it couldn't be loaded, for {@link #get()} to throw again: loading is tried once. */
	private static volatile String loadError;
	/** Why it couldn't be loaded, in plain words (see {@link #problem()}). */
	private static volatile String problem;

	/** The library's functions ({@code tt_open}, {@code tt_close} and the rest), found once as it loads. */
	private final MethodHandle hOpen, hClose, hStateCount, hStateString, hBiomeCount, hBiomeName, hChunk, hBiomes, hGround, hSpawn, hDescribe, hBuiltinWorld, hLastError, hLayout, hPreviewCell, hPreviewRecipe, hPartners, hTravel, hFauna, hMarks, hSites, hStructureKinds, hPrepare, hBiomes3d, hLod, hTrees;

	/** Finds the library's functions; throws if it speaks another API version or hasn't one of them. */
	private Native(SymbolLookup lib) {
		Linker l = Linker.nativeLinker();
		java.util.function.BiFunction<String, FunctionDescriptor, MethodHandle> f = (name, d) ->
				l.downcallHandle(lib.find(name).orElseThrow(() -> new IllegalStateException("no " + name + " in the terrain library")), d);
		int version = (int) invoke(f.apply("tt_api_version", FunctionDescriptor.of(JAVA_INT)));
		if (version != API_VERSION) {
			throw new IllegalStateException("the terrain library speaks API " + version + ", this mod " + API_VERSION);
		}
		hOpen = f.apply("tt_open", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_INT));
		hClose = f.apply("tt_close", FunctionDescriptor.ofVoid(ADDRESS));
		hStateCount = f.apply("tt_state_count", FunctionDescriptor.of(JAVA_INT));
		hStateString = f.apply("tt_state_string", FunctionDescriptor.of(JAVA_LONG, JAVA_INT, ADDRESS, JAVA_LONG));
		hBiomeCount = f.apply("tt_biome_count", FunctionDescriptor.of(JAVA_INT));
		hBiomeName = f.apply("tt_biome_name", FunctionDescriptor.of(JAVA_LONG, JAVA_INT, ADDRESS, JAVA_LONG));
		hChunk = f.apply("tt_chunk", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS));
		hBiomes = f.apply("tt_biomes", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS));
		hGround = f.apply("tt_ground", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS));
		hSpawn = f.apply("tt_spawn", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
		hDescribe = f.apply("tt_describe", FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, JAVA_LONG));
		hBuiltinWorld = f.apply("tt_builtin_world", FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_LONG));
		hLastError = f.apply("tt_last_error", FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_LONG));
		hLayout = f.apply("tt_layout", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_FLOAT, JAVA_FLOAT, JAVA_FLOAT, JAVA_FLOAT, JAVA_INT, ADDRESS));
		hPreviewCell = f.apply("tt_preview_cell", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS));
		hPreviewRecipe = f.apply("tt_preview_recipe", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS));
		hPartners = f.apply("tt_partners", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT));
		hTravel = f.apply("tt_travel", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
		hFauna = f.apply("tt_fauna", FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, JAVA_LONG));
		hMarks = f.apply("tt_marks", FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, JAVA_LONG));
		hSites = f.apply("tt_sites", FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, JAVA_LONG));
		hStructureKinds = f.apply("tt_structure_kinds", FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_LONG));
		hPrepare = f.apply("tt_prepare", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
		hBiomes3d = f.apply("tt_biomes3d", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, JAVA_LONG));
		hLod = f.apply("tt_lod", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG));
		hTrees = f.apply("tt_trees", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, JAVA_LONG));
	}

	/** The library, loaded on first use; throws (with the reason) if it can't be. */
	public static Native get() {
		Native n = instance;
		if (n != null) {
			return n;
		}
		synchronized (Native.class) {
			if (instance == null) {
				if (loadError != null) {
					throw new IllegalStateException(loadError);
				}
				try {
					instance = new Native(SymbolLookup.libraryLookup(extract(), Arena.global()));
					LOGGER.info("Terrain generator loaded ({}): {} block states, {} biomes", platform(), instance.stateCount(), instance.biomeCount());
				} catch (Throwable t) {
					if (t instanceof Missing) {
						problem = "This copy of SRTG doesn't include a terrain generator for " + describe() + ", so it can't make or open SRTG worlds on this computer."
								+ " The generator can be built for Windows and Linux on 64-bit Intel and AMD processors, and macOS on Apple Silicon.";
						LOGGER.error("{} ({})", problem, t.getMessage());
					} else {
						problem = "SRTG's terrain generator wouldn't load on this computer (" + describe() + "), so it can't make or open SRTG worlds here: " + t.getMessage();
						LOGGER.error(problem, t);
					}
					loadError = "The SRTG generator couldn't be loaded: " + t;
					throw new IllegalStateException(loadError, t);
				}
			}
			return instance;
		}
	}

	/**
	 * Why SRTG's worlds can't be made or opened here, in plain words for players and the log, or
	 * null if the generator loads. Loads it if it hasn't been yet.
	 */
	public static String problem() {
		if (instance != null || problem != null) {
			return problem;
		}
		try {
			get();
			return null;
		} catch (IllegalStateException e) {
			return problem;
		}
	}

	/** The jar has no library for this platform. */
	private static final class Missing extends IOException {
		/** {@code message}: which resource the jar hasn't. */
		Missing(String message) {
			super(message);
		}
	}

	/** This computer's platform as the jar's {@code natives} folders name them: {@code windows-x86_64}, {@code linux-x86_64}, {@code macos-aarch64}. */
	static String platform() {
		String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
		String arch = System.getProperty("os.arch", "").toLowerCase(java.util.Locale.ROOT);
		String o = os.contains("win") ? "windows" : os.contains("mac") || os.contains("darwin") ? "macos" : os.contains("linux") ? "linux" : os.replaceAll("[^a-z0-9]", "");
		String a = arch.equals("amd64") || arch.equals("x86_64") ? "x86_64" : arch.equals("aarch64") || arch.equals("arm64") ? "aarch64" : arch.replaceAll("[^a-z0-9_]", "");
		return o + "-" + a;
	}

	/** The platform in plain words: "Windows", "Linux on ARM", "macOS". */
	private static String describe() {
		String p = platform();
		String os = p.startsWith("windows-") ? "Windows" : p.startsWith("macos-") ? "macOS" : p.startsWith("linux-") ? "Linux" : System.getProperty("os.name", "this system");
		return p.endsWith("-x86_64") ? os : p.endsWith("-aarch64") ? os + " on ARM" : os + " (" + System.getProperty("os.arch", "") + ")";
	}

	/** Copies the library out of the jar (once per build of it) and returns where it is. */
	private static Path extract() throws IOException {
		String platform = platform();
		String file = platform.startsWith("windows-") ? "terrain_native.dll" : platform.startsWith("macos-") ? "libterrain_native.dylib" : "libterrain_native.so";
		String resource = "/natives/" + platform + "/" + file;
		try (InputStream in = Native.class.getResourceAsStream(resource)) {
			if (in == null) {
				throw new Missing("this jar has no " + resource);
			}
			byte[] bytes = in.readAllBytes();
			// Named by its contents: a loaded library is locked, and a new one must not clash.
			String stamp = Integer.toHexString(java.util.Arrays.hashCode(bytes)) + "-" + bytes.length;
			Path dir = dev.terraintool.platform.Platform.get().gameDir().resolve(".terraintool").resolve("natives");
			Files.createDirectories(dir);
			Path out = dir.resolve(stamp + "-" + file);
			if (!Files.exists(out) || Files.size(out) != bytes.length) {
				Path tmp = Files.createTempFile(dir, "terrain", ".tmp");
				Files.write(tmp, bytes);
				Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			}
			return out;
		}
	}

	/**
	 * Calls one of the library's functions; whatever the call itself throws comes out as an
	 * {@link IllegalStateException}.
	 */
	private static Object invoke(MethodHandle h, Object... args) {
		try {
			return h.invokeWithArguments(args);
		} catch (Throwable t) {
			throw new IllegalStateException(t);
		}
	}

	/**
	 * The text of a function that writes it into a buffer (its last two arguments, after
	 * {@code argsThenBuf}: the buffer and its room in bytes) and returns its length: called once
	 * with no buffer to learn the length, then with one that long. Empty if the function failed.
	 */
	private String string(MethodHandle h, Object... argsThenBuf) {
		try (Arena a = Arena.ofConfined()) {
			Object[] args = java.util.Arrays.copyOf(argsThenBuf, argsThenBuf.length + 2);
			args[args.length - 2] = MemorySegment.NULL;
			args[args.length - 1] = 0L;
			long len = (long) invoke(h, args);
			MemorySegment buf = a.allocate(Math.max(1, len));
			args[args.length - 2] = buf;
			args[args.length - 1] = len;
			invoke(h, args);
			return new String(buf.asSlice(0, len).toArray(ValueLayout.JAVA_BYTE), StandardCharsets.UTF_8);
		}
	}

	/**
	 * The message of the last call that failed on this thread (the library keeps one a thread); empty
	 * if none has.
	 */
	public String lastError() {
		return string(hLastError);
	}

	/** How many block states the generator has: the state indices it writes run below this. */
	public int stateCount() {
		return (int) invoke(hStateCount);
	}

	/** Block state i as a command writes it ({@code name[key=value,...]}); empty for an index it hasn't. */
	public String stateString(int i) {
		return string(hStateString, i);
	}

	/** How many biomes the generator hands out: the biome indices it writes run below this. */
	public int biomeCount() {
		return (int) invoke(hBiomeCount);
	}

	/** Biome i's id as the game names it ({@code minecraft:plains}, which an index it hasn't gives too). */
	public String biomeName(int i) {
		return string(hBiomeName, i);
	}

	/** The built-in world's definition as JSON: its rules and every built-in continent. */
	public String builtinWorld() {
		return string(hBuiltinWorld);
	}

	/** Opens a world (its definition as JSON, the game's seed, its dimension): a handle, or NULL. */
	public MemorySegment open(String json, long seed, int minY, int height) {
		try (Arena a = Arena.ofConfined()) {
			byte[] b = json.getBytes(StandardCharsets.UTF_8);
			MemorySegment s = a.allocate(Math.max(1, b.length));
			s.copyFrom(MemorySegment.ofArray(b));
			return (MemorySegment) invoke(hOpen, s, (long) b.length, seed, minY, height);
		}
	}

	/**
	 * Why the generator won't open a world from this definition (JSON), in its own words: it can't
	 * be read, or it is of a newer generation than this version makes. Null if it will. The world is
	 * opened and closed again; nothing is built.
	 */
	public String refusal(String definition) {
		MemorySegment g = open(definition, 0, 0, 16);
		if (g.address() == 0) {
			return lastError();
		}
		close(g);
		return null;
	}

	/** Closes a world {@link #open} opened and frees it: its handle mustn't be used again. */
	public void close(MemorySegment g) {
		invoke(hClose, g);
	}

	/** Chunk (cx, cz) into {@code states} (height × 256 ints) and {@code biomes} (16 bytes): the y above its highest block, or FAILED. */
	public int chunk(MemorySegment g, int cx, int cz, MemorySegment states, MemorySegment biomes) {
		return (int) invoke(hChunk, g, cx, cz, states, biomes);
	}

	/** Chunk (cx, cz)'s biomes alone into {@code biomes} (16 bytes, as {@link #chunk}'s): 0, or FAILED. */
	public int biomes(MemorySegment g, int cx, int cz, MemorySegment biomes) {
		return (int) invoke(hBiomes, g, cx, cz, biomes);
	}

	/** Chunk (cx, cz)'s biomes by 4 × 4 × 4 blocks into {@code out} (y, then z, then x): how many, or FAILED. */
	public int biomes3d(MemorySegment g, int cx, int cz, MemorySegment out) {
		return (int) invoke(hBiomes3d, g, cx, cz, out, out.byteSize());
	}

	/** The y above column (x, z)'s ground, and its water's in {@code water[0]}: or FAILED. */
	public int ground(MemorySegment g, int x, int z, int[] water) {
		try (Arena a = Arena.ofConfined()) {
			MemorySegment w = a.allocate(JAVA_INT);
			int y = (int) invoke(hGround, g, x, z, w);
			water[0] = w.get(JAVA_INT, 0);
			return y;
		}
	}

	/** Where players first appear, as x, y, z; null if it failed. */
	public int[] spawn(MemorySegment g) {
		try (Arena a = Arena.ofConfined()) {
			MemorySegment out = a.allocate(JAVA_INT, 3);
			if ((int) invoke(hSpawn, g, out) == FAILED) {
				return null;
			}
			return out.toArray(JAVA_INT);
		}
	}

	/** One continent placed in the world: its cell, which recipe, its seed, and its square (x, z, side). */
	public record Placed(int i, int j, int recipe, int seed, int x, int z, int size) {
	}

	/** The continents whose squares reach into a block rectangle, nearest its middle first. */
	public java.util.List<Placed> layout(MemorySegment g, float x0, float z0, float x1, float z1, int limit) {
		try (Arena a = Arena.ofConfined()) {
			MemorySegment out = a.allocate(JAVA_INT, 7L * Math.max(1, limit));
			int n = (int) invoke(hLayout, g, x0, z0, x1, z1, limit, out);
			java.util.List<Placed> list = new java.util.ArrayList<>();
			for (int k = 0; k < Math.max(0, n); k++) {
				int[] v = out.asSlice(28L * k, 28).toArray(JAVA_INT);
				list.add(new Placed(v[0], v[1], v[2], v[3], v[4], v[5], v[6]));
			}
			return list;
		}
	}

	/**
	 * The continent types mixed into cell (i, j)'s continent in a world of mixed biomes, by their
	 * recipes' indices (none where no continent stands, or with one biome per continent).
	 */
	public int[] partners(MemorySegment g, int i, int j) {
		try (Arena a = Arena.ofConfined()) {
			// At most two are mixed in; room for more costs nothing.
			MemorySegment out = a.allocate(JAVA_INT, 8);
			int n = (int) invoke(hPartners, g, i, j, out, 8);
			return n <= 0 ? new int[0] : out.asSlice(0, 4L * Math.min(n, 8)).toArray(JAVA_INT);
		}
	}

	/** A thumbnail of cell (i, j)'s continent, w × w RGBA, or null. */
	public byte[] previewCell(MemorySegment g, int i, int j, int w) {
		try (Arena a = Arena.ofConfined()) {
			MemorySegment out = a.allocate(4L * w * w);
			int peak = (int) invoke(hPreviewCell, g, i, j, w, out);
			return peak == FAILED ? null : out.toArray(ValueLayout.JAVA_BYTE);
		}
	}

	/** A thumbnail of a continent of recipe k rolled with seed, w × w RGBA, and its side in blocks (in size[0]), or null. */
	public byte[] previewRecipe(MemorySegment g, int k, int seed, int w, int[] size) {
		try (Arena a = Arena.ofConfined()) {
			MemorySegment out = a.allocate(4L * w * w);
			MemorySegment s = a.allocate(JAVA_INT);
			int peak = (int) invoke(hPreviewRecipe, g, k, seed, w, out, s);
			size[0] = s.get(JAVA_INT, 0);
			return peak == FAILED ? null : out.toArray(ValueLayout.JAVA_BYTE);
		}
	}

	/** The typical continent's side and sea to its neighbour (blocks), the grid's pitch, continents sampled; or null. */
	public float[] travel(MemorySegment g) {
		try (Arena a = Arena.ofConfined()) {
			MemorySegment out = a.allocate(JAVA_FLOAT, 4);
			return (int) invoke(hTravel, g, out) == FAILED ? null : out.toArray(JAVA_FLOAT);
		}
	}

	/** What is at block (x, z), for the debug screen: the continent's name, cell and seed, or "open sea". */
	public String describe(MemorySegment g, int x, int z) {
		return string(hDescribe, g, x, z);
	}

	/** Block column (x, z)'s animals, as JSON (see {@code tt_fauna}). */
	public String fauna(MemorySegment g, int x, int z) {
		return string(hFauna, g, x, z);
	}

	/** Chunk (cx, cz)'s structures' block entity data and entities, as JSON (see {@code tt_marks}). */
	public String marks(MemorySegment g, int cx, int cz) {
		return string(hMarks, g, cx, cz);
	}

	/** The structures within r blocks of (x, z), nearest first, as JSON (see {@code tt_sites}). */
	public String sites(MemorySegment g, int x, int z, int r) {
		return string(hSites, g, x, z, r);
	}

	/** Builds the continents within r blocks of (x, z), most at most: how many were built, or FAILED. */
	public int prepare(MemorySegment g, int x, int z, int r, int most) {
		return (int) invoke(hPrepare, g, x, z, r, most);
	}

	/**
	* The ground seen from afar: n x n columns at a stride, 16 ints each into out, and their runs
	* into runs (room for cap ints). Returns how many ints the runs take (see {@code tt_lod}).
	*/
	public int lod(MemorySegment g, int x0, int z0, int n, int stride, MemorySegment out, MemorySegment runs, long cap) {
		try {
			return (int) hLod.invokeExact(g, x0, z0, n, stride, out, runs, cap);
		} catch (Throwable t) {
			throw new IllegalStateException(t);
		}
	}

	/**
	* The trees the far view draws in n x n samples at a stride, 10 ints each into out (room for
	* cap ints). Returns how many ints they take (see {@code tt_trees}).
	*/
	public int trees(MemorySegment g, int x0, int z0, int n, int stride, MemorySegment out, long cap) {
		try {
			return (int) hTrees.invokeExact(g, x0, z0, n, stride, out, cap);
		} catch (Throwable t) {
			throw new IllegalStateException(t);
		}
	}

	/** Every kind of structure, as JSON (see {@code tt_structure_kinds}). */
	public String structureKinds() {
		return string(hStructureKinds);
	}
}
