package dev.terraintool.world;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import dev.terraintool.platform.Platform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The terrain generator: terrain-core in Rust ({@code crates/mc-native}), a native library shipped
 * in the jar and called through Java's native interface ({@link NativeJni}; main calls the same
 * library through the foreign function API, which this Java hasn't). Every function there catches
 * its own failures and reports them through {@link #lastError()}. A world is a {@code long} handle,
 * 0 for none.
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

	/** Finds the library's functions; throws if it speaks another API version or hasn't one of them. */
	private Native() {
		int version = NativeJni.apiVersion();
		if (version != API_VERSION) {
			throw new IllegalStateException("the terrain library speaks API " + version + ", this mod " + API_VERSION);
		}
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
					System.load(extract().toAbsolutePath().toString());
					instance = new Native();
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
			Path dir = Platform.get().gameDir().resolve(".terraintool").resolve("natives");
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

	/** A direct buffer of n bytes in native order, as the library takes them. */
	public static ByteBuffer buffer(long n) {
		return ByteBuffer.allocateDirect((int) Math.max(1, n)).order(ByteOrder.nativeOrder());
	}

	/** The first n bytes of a buffer. */
	public static byte[] bytes(ByteBuffer b, int n) {
		byte[] out = new byte[n];
		for (int i = 0; i < n; i++) {
			out[i] = b.get(i);
		}
		return out;
	}

	/** The first n ints of a buffer. */
	public static int[] ints(ByteBuffer b, int n) {
		int[] out = new int[n];
		java.nio.IntBuffer v = b.asIntBuffer();
		for (int i = 0; i < n; i++) {
			out[i] = v.get(i);
		}
		return out;
	}

	private static String text(byte[] b) {
		return b == null ? "" : new String(b, StandardCharsets.UTF_8);
	}

	/**
	 * The message of the last call that failed on this thread (the library keeps one a thread); empty
	 * if none has.
	 */
	public String lastError() {
		return text(NativeJni.lastError());
	}

	/** How many block states the generator has: the state indices it writes run below this. */
	public int stateCount() {
		return NativeJni.stateCount();
	}

	/** Block state i as a command writes it ({@code name[key=value,...]}); empty for an index it hasn't. */
	public String stateString(int i) {
		return text(NativeJni.stateString(i));
	}

	/** How many biomes the generator hands out: the biome indices it writes run below this. */
	public int biomeCount() {
		return NativeJni.biomeCount();
	}

	/** Biome i's id as the game names it ({@code minecraft:plains}, which an index it hasn't gives too). */
	public String biomeName(int i) {
		return text(NativeJni.biomeName(i));
	}

	/** The built-in world's definition as JSON: its rules and every built-in continent. */
	public String builtinWorld() {
		return text(NativeJni.builtinWorld());
	}

	/** Opens a world (its definition as JSON, the game's seed, its dimension): a handle, or 0. */
	public long open(String json, long seed, int minY, int height) {
		return NativeJni.open(json.getBytes(StandardCharsets.UTF_8), seed, minY, height);
	}

	/**
	 * Why the generator won't open a world from this definition (JSON), in its own words: it can't
	 * be read, or it is of a newer generation than this version makes. Null if it will. The world is
	 * opened and closed again; nothing is built.
	 */
	public String refusal(String definition) {
		long g = open(definition, 0, 0, 16);
		if (g == 0) {
			return lastError();
		}
		close(g);
		return null;
	}

	/** Closes a world {@link #open} opened and frees it: its handle mustn't be used again. */
	public void close(long g) {
		NativeJni.close(g);
	}

	/** Chunk (cx, cz) into {@code states} (height × 256 ints) and {@code biomes} (16 bytes): the y above its highest block, or FAILED. */
	public int chunk(long g, int cx, int cz, ByteBuffer states, ByteBuffer biomes) {
		return NativeJni.chunk(g, cx, cz, states, biomes);
	}

	/** Chunk (cx, cz)'s biomes alone into {@code biomes} (16 bytes, as {@link #chunk}'s): 0, or FAILED. */
	public int biomes(long g, int cx, int cz, ByteBuffer biomes) {
		return NativeJni.biomes(g, cx, cz, biomes);
	}

	/** Chunk (cx, cz)'s biomes by 4 × 4 × 4 blocks into {@code out} (y, then z, then x): how many, or FAILED. */
	public int biomes3d(long g, int cx, int cz, ByteBuffer out) {
		return NativeJni.biomes3d(g, cx, cz, out);
	}

	/** The y above column (x, z)'s ground, and its water's in {@code water[0]}: or FAILED. */
	public int ground(long g, int x, int z, int[] water) {
		return NativeJni.ground(g, x, z, water);
	}

	/** Where players first appear, as x, y, z; null if it failed. */
	public int[] spawn(long g) {
		int[] out = new int[3];
		return NativeJni.spawn(g, out) == FAILED ? null : out;
	}

	/** One continent placed in the world: its cell, which recipe, its seed, and its square (x, z, side). */
	public record Placed(int i, int j, int recipe, int seed, int x, int z, int size) {
	}

	/** The continents whose squares reach into a block rectangle, nearest its middle first. */
	public java.util.List<Placed> layout(long g, float x0, float z0, float x1, float z1, int limit) {
		int[] v = new int[7 * Math.max(1, limit)];
		int n = NativeJni.layout(g, x0, z0, x1, z1, limit, v);
		java.util.List<Placed> list = new java.util.ArrayList<>();
		for (int k = 0; k < Math.max(0, n); k++) {
			int o = 7 * k;
			list.add(new Placed(v[o], v[o + 1], v[o + 2], v[o + 3], v[o + 4], v[o + 5], v[o + 6]));
		}
		return list;
	}

	/**
	 * The continent types mixed into cell (i, j)'s continent in a world of mixed biomes, by their
	 * recipes' indices (none where no continent stands, or with one biome per continent).
	 */
	public int[] partners(long g, int i, int j) {
		// At most two are mixed in; room for more costs nothing.
		int[] out = new int[8];
		int n = NativeJni.partners(g, i, j, out);
		return n <= 0 ? new int[0] : java.util.Arrays.copyOf(out, Math.min(n, out.length));
	}

	/** A thumbnail of cell (i, j)'s continent, w × w RGBA, or null. */
	public byte[] previewCell(long g, int i, int j, int w) {
		ByteBuffer out = buffer(4L * w * w);
		int peak = NativeJni.previewCell(g, i, j, w, out);
		return peak == FAILED ? null : bytes(out, 4 * w * w);
	}

	/** A thumbnail of a continent of recipe k rolled with seed, w × w RGBA, and its side in blocks (in size[0]), or null. */
	public byte[] previewRecipe(long g, int k, int seed, int w, int[] size) {
		ByteBuffer out = buffer(4L * w * w);
		int peak = NativeJni.previewRecipe(g, k, seed, w, out, size);
		return peak == FAILED ? null : bytes(out, 4 * w * w);
	}

	/** The typical continent's side and sea to its neighbour (blocks), the grid's pitch, continents sampled; or null. */
	public float[] travel(long g) {
		float[] out = new float[4];
		return NativeJni.travel(g, out) == FAILED ? null : out;
	}

	/** What is at block (x, z), for the debug screen: the continent's name, cell and seed, or "open sea". */
	public String describe(long g, int x, int z) {
		return text(NativeJni.describe(g, x, z));
	}

	/** Block column (x, z)'s animals, as JSON (see {@code tt_fauna}). */
	public String fauna(long g, int x, int z) {
		return text(NativeJni.fauna(g, x, z));
	}

	/** Chunk (cx, cz)'s structures' block entity data and entities, as JSON (see {@code tt_marks}). */
	public String marks(long g, int cx, int cz) {
		return text(NativeJni.marks(g, cx, cz));
	}

	/** The structures within r blocks of (x, z), nearest first, as JSON (see {@code tt_sites}). */
	public String sites(long g, int x, int z, int r) {
		return text(NativeJni.sites(g, x, z, r));
	}

	/** Builds the continents within r blocks of (x, z), most at most: how many were built, or FAILED. */
	public int prepare(long g, int x, int z, int r, int most) {
		return NativeJni.prepare(g, x, z, r, most);
	}

	/**
	 * The ground seen from afar: n x n columns at a stride, 16 ints each into out, and their runs
	 * into runs (its capacity / 4 ints). Returns how many ints the runs take (see {@code tt_lod}).
	 */
	public int lod(long g, int x0, int z0, int n, int stride, ByteBuffer out, ByteBuffer runs) {
		return NativeJni.lod(g, x0, z0, n, stride, out, runs);
	}

	/** The far view's trees (see {@code tt_trees}): ints written, or what they would take if more than out holds. */
	public int trees(long g, int x0, int z0, int n, int stride, ByteBuffer out) {
		return NativeJni.trees(g, x0, z0, n, stride, out);
	}

	/** Every kind of structure, as JSON (see {@code tt_structure_kinds}). */
	public String structureKinds() {
		return text(NativeJni.structureKinds());
	}
}
