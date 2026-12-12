package dev.terraintool.world;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.terraintool.platform.Platform;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The generator called the way the game calls it: the library loaded from where the jars carry
 * it, through {@link Native}, with a new world's definition written by
 * {@link ContinentsSettings}.
 * <p>
 * The worlds made here must be the ones the generator's own tests record
 * (crates/mc-native/tests/golden.rs, in tests/golden/): the worlds players have, from the
 * definitions kept there as saves keep them, opened as the mod opens a kept one
 * ({@link ContinentsSettings#asKept}), and new worlds as the mod makes them today. Those files are
 * written by Rust alone, so agreeing with them from Java shows what the Rust tests can't: that a
 * definition kept in a save is read as those tests read it, that a new world's is what they take
 * it to be, and that blocks, biomes, structures and the far view's ground cross from Rust to Java
 * unchanged.
 * <p>
 * Skipped where the library isn't built (`cargo build -p mc-native --release`), unless the build
 * is run with -Prequire_natives.
 */
class GeneratorTest {
	/** The mod's dimension, and the seed and reach the recorded new worlds were made with. */
	private static final int MIN_Y = -64, HEIGHT = 1088, SITE_REACH = 6000;
	private static final long SEED = 1907;
	/** Where golden.rs keeps its fingerprints and the definitions of the worlds players have. */
	private static Path golden;

	private static Native lib;
	/** The recorded facts: what each is about (the text before " = ") to its value. */
	private static final Map<String, String> RECORDED = new TreeMap<>();

	@BeforeAll
	static void load() throws IOException {
		Platform.set(new TestPlatform(Path.of(System.getProperty("srtg.gameDir"))));
		String problem = Native.problem();
		if (problem != null) {
			String why = "No terrain generator to test (build it with `cargo build -p mc-native --release`): " + problem;
			if (Boolean.getBoolean("srtg.requireNative")) {
				fail(why);
			}
			Assumptions.abort(why);
		}
		lib = Native.get();
		stateNames = new String[lib.stateCount()];
		for (int i = 0; i < stateNames.length; i++) {
			stateNames[i] = lib.stateString(i);
		}
		biomeNames = new String[lib.biomeCount()];
		for (int i = 0; i < biomeNames.length; i++) {
			biomeNames[i] = lib.biomeName(i);
		}
		golden = Path.of(System.getProperty("srtg.golden"));
		for (String file : new String[] { "frozen.txt", "new-worlds.txt" }) {
			for (String line : Files.readAllLines(golden.resolve(file), StandardCharsets.UTF_8)) {
				if (!line.isBlank() && !line.startsWith("#")) {
					String[] fact = line.split(" = ", 2);
					RECORDED.put(fact[0], fact[1]);
				}
			}
		}
	}

	/** FNV-1a over 32-bit words, as golden.rs digests what it records. */
	private static final class Digest {
		private long hash = 0xCBF29CE484222325L;

		void word(int w) {
			hash = (hash ^ (w & 0xFFFFFFFFL)) * 0x100000001B3L;
		}

		void text(String s) {
			for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
				word(b & 0xFF);
			}
			word(-1);
		}

		@Override
		public String toString() {
			return String.format("%016x", hash);
		}
	}

	/** Every block state's name (as the game's commands write it) and every biome's id, by the library's numbers. */
	private static String[] stateNames, biomeNames;

	/**
	 * A digest's own numbers for the names it meets, as golden.rs gives them: each name the next
	 * number the first time it turns up, the names digested after everything else in that order.
	 * So a digest says what is where by name, as a save keeps it, whatever the library numbers
	 * its states; two of its numbers with one name get the same number here.
	 */
	private static final class Palette {
		private final String[] names;
		private final int[] byNumber;
		private final Map<String, Integer> byName = new HashMap<>();
		private final List<String> order = new ArrayList<>();

		Palette(String[] names) {
			this.names = names;
			byNumber = new int[names.length];
			Arrays.fill(byNumber, -1);
		}

		/** The own number of what the library numbers n. */
		int local(int n) {
			if (byNumber[n] < 0) {
				byNumber[n] = byName.computeIfAbsent(names[n], name -> {
					order.add(name);
					return order.size() - 1;
				});
			}
			return byNumber[n];
		}

		/** As {@link #local}, with a negative number (none) as -1. */
		int localOrNone(int n) {
			return n < 0 ? -1 : local(n);
		}

		/** The names met, in the order they turned up. */
		void into(Digest d) {
			d.word(order.size());
			order.forEach(d::text);
		}
	}

	/** Where a far-view column (16 ints, see tt_lod) holds block states' numbers (-1 for none), and where its biome's. */
	private static final Set<Integer> LOD_STATES = Set.of(1, 4, 5, 6, 11, 12);
	private static final int LOD_BIOME = 8;
	/** Where a far tree (10 ints, see tt_trees) holds block states' numbers: its foliage's and its wood's. */
	private static final Set<Integer> TREE_STATES = Set.of(7, 8);

	/** A new world's definition as the game writes it into the save (TerrainWorld.definition), with the terrain picked on Customize if one was. */
	private static String newWorld(Optional<String> terrain) {
		return newWorld(terrain, Optional.empty());
	}

	/** As {@link #newWorld(Optional)}, with Customize's Biomes button set if {@code mixed} is given. */
	private static String newWorld(Optional<String> terrain, Optional<Boolean> mixed) {
		String def = lib.builtinWorld();
		if (terrain.isPresent() || mixed.isPresent()) {
			def = new ContinentsSettings(Optional.empty(), Optional.empty(), Map.of(), Optional.empty(), Map.of(), Optional.empty(), Map.of(), Map.of(),
					Optional.empty(), Map.of(), Optional.empty(), terrain, mixed).apply(def);
		}
		return ContinentsSettings.forNewWorld(def);
	}

	/**
	 * A world's facts as golden.rs records them, under the same names: its spawn, its two nearest
	 * structures and every one within reach, the chunks round the spawn and round the two, and the
	 * far view's ground and trees.
	 */
	private static Map<String, String> facts(String name, long seed, String definition) {
		Map<String, String> facts = new TreeMap<>();
		String world = name + " " + seed + " ";
		MemorySegment g = lib.open(definition, seed, MIN_Y, HEIGHT);
		assertNotEquals(0, g.address(), () -> "the world couldn't be opened: " + lib.lastError());
		try (Arena arena = Arena.ofConfined()) {
			int[] spawn = lib.spawn(g);
			int x = spawn[0], z = spawn[2];
			facts.put(world + "spawn", spawn[0] + " " + spawn[1] + " " + spawn[2]);

			TreeSet<Long> chunks = new TreeSet<>();
			around(chunks, x, z);
			JsonArray sites = JsonParser.parseString(lib.sites(g, x, z, SITE_REACH)).getAsJsonArray();
			for (int i = 0; i < Math.min(2, sites.size()); i++) {
				JsonObject s = sites.get(i).getAsJsonObject();
				facts.put(world + "site " + i, s.get("id").getAsString() + " at " + s.get("x").getAsInt() + " " + s.get("y").getAsInt() + " " + s.get("z").getAsInt());
				around(chunks, s.get("x").getAsInt(), s.get("z").getAsInt());
			}
			Digest all = new Digest();
			for (int i = 0; i < sites.size(); i++) {
				JsonObject s = sites.get(i).getAsJsonObject();
				all.text(s.get("id").getAsString());
				all.word(s.get("x").getAsInt());
				all.word(s.get("y").getAsInt());
				all.word(s.get("z").getAsInt());
				s.getAsJsonArray("bounds").forEach(b -> all.word(b.getAsInt()));
			}
			facts.put(world + "sites", sites.size() + " " + all);

			MemorySegment states = arena.allocate(JAVA_INT, (long) HEIGHT * 256), biomes = arena.allocate(16), biomes3d = arena.allocate(HEIGHT / 4 * 16);
			for (long chunk : chunks) {
				int cx = (int) (chunk >> 32), cz = (int) chunk;
				int top = lib.chunk(g, cx, cz, states, biomes);
				assertNotEquals(Native.FAILED, top, () -> "chunk " + cx + "," + cz + ": " + lib.lastError());
				// Its blocks up to its highest and its biomes both ways, by name, its top, and its
				// structures' block entities and entities.
				Palette blocks = new Palette(stateNames), kinds = new Palette(biomeNames);
				Digest d = new Digest();
				for (long k = 0, n = Math.max(0, top - MIN_Y) * 256L; k < n; k++) {
					d.word(blocks.local(states.getAtIndex(JAVA_INT, k)));
				}
				for (long k = 0, n = lib.biomes3d(g, cx, cz, biomes3d); k < n; k++) {
					d.word(kinds.local(biomes3d.get(JAVA_BYTE, k) & 0xFF));
				}
				for (long k = 0; k < 16; k++) {
					d.word(kinds.local(biomes.get(JAVA_BYTE, k) & 0xFF));
				}
				d.word(top);
				d.text(lib.marks(g, cx, cz));
				blocks.into(d);
				kinds.into(d);
				facts.put(world + "chunk " + cx + "," + cz, d.toString());
			}

			int cx = Math.floorDiv(x, 16), cz = Math.floorDiv(z, 16);
			int x0 = (cx - 16) * 16, z0 = (cz - 16) * 16;
			facts.put(world + "far-ground-by-4 " + x0 + "," + z0, ground(g, x0, z0, 128, 4));
			facts.put(world + "far-ground-by-1 " + (cx * 16 - 16) + "," + (cz * 16 - 16), ground(g, cx * 16 - 16, cz * 16 - 16, 32, 1));
			facts.put(world + "far-trees " + x0 + "," + z0, trees(g, x0, z0, 128, 4));
		} finally {
			lib.close(g);
		}
		return facts;
	}

	/** The 3 x 3 chunks round block (x, z), each as its two coordinates in a long (in golden.rs's order: by x, then z). */
	private static void around(TreeSet<Long> chunks, int x, int z) {
		for (int dz = -1; dz <= 1; dz++) {
			for (int dx = -1; dx <= 1; dx++) {
				chunks.add((long) (Math.floorDiv(x, 16) + dx) << 32 | (Math.floorDiv(z, 16) + dz) & 0xFFFFFFFFL);
			}
		}
	}

	/** The far view's ground, n x n columns from block (x0, z0) at a stride: its columns, then their runs, block states and biomes by name. */
	private static String ground(MemorySegment g, int x0, int z0, int n, int stride) {
		try (Arena arena = Arena.ofConfined()) {
			MemorySegment columns = arena.allocate(JAVA_INT, (long) n * n * 16);
			long room = 1 << 16;
			MemorySegment runs = arena.allocate(JAVA_INT, room);
			int taken = lib.lod(g, x0, z0, n, stride, columns, runs, room);
			if (taken > room) {
				// (None were written: asked again with room for them.)
				room = taken;
				runs = arena.allocate(JAVA_INT, room);
				taken = lib.lod(g, x0, z0, n, stride, columns, runs, room);
			}
			assertTrue(taken >= 0, () -> "the far ground: " + lib.lastError());
			Palette blocks = new Palette(stateNames), kinds = new Palette(biomeNames);
			Digest d = new Digest();
			for (long k = 0; k < (long) n * n * 16; k++) {
				int v = columns.getAtIndex(JAVA_INT, k), field = (int) (k % 16);
				d.word(LOD_STATES.contains(field) ? blocks.localOrNone(v) : field == LOD_BIOME ? kinds.local(v) : v);
			}
			for (long k = 0; k < taken; k++) {
				int v = runs.getAtIndex(JAVA_INT, k);
				d.word(k % 3 == 2 ? blocks.local(v) : v);
			}
			blocks.into(d);
			kinds.into(d);
			return d.toString();
		}
	}

	/** The far view's trees in n x n samples from block (x0, z0) at a stride, their foliage and wood by name. */
	private static String trees(MemorySegment g, int x0, int z0, int n, int stride) {
		try (Arena arena = Arena.ofConfined()) {
			long room = 1 << 16;
			MemorySegment out = arena.allocate(JAVA_INT, room);
			int taken = lib.trees(g, x0, z0, n, stride, out, room);
			if (taken > room) {
				room = taken;
				out = arena.allocate(JAVA_INT, room);
				taken = lib.trees(g, x0, z0, n, stride, out, room);
			}
			assertTrue(taken >= 0, () -> "the far trees: " + lib.lastError());
			Palette blocks = new Palette(stateNames);
			Digest d = new Digest();
			for (long k = 0; k < taken; k++) {
				int v = out.getAtIndex(JAVA_INT, k);
				d.word(TREE_STATES.contains((int) (k % 10)) ? blocks.local(v) : v);
			}
			blocks.into(d);
			return d.toString();
		}
	}

	/** The recorded facts about one world on one seed. */
	private static Map<String, String> recorded(String name, long seed) {
		String world = name + " " + seed + " ";
		Map<String, String> facts = new TreeMap<>();
		RECORDED.forEach((what, value) -> {
			if (what.startsWith(world)) {
				facts.put(what, value);
			}
		});
		assertFalse(facts.isEmpty(), "nothing is recorded about " + world);
		return facts;
	}

	/** A block state as the game's commands write it, which is how the mod hands it to the game's parser: an id, then its properties, if any. */
	private static final Pattern STATE = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+(\\[[a-z0-9_]+=[a-z0-9_]+(,[a-z0-9_]+=[a-z0-9_]+)*\\])?");

	/**
	 * The game is given each block by its name, read from the library: every name comes through
	 * whole, in the form the game's parser reads, and the same however often and in whatever order
	 * it is asked for. No two biomes share an id.
	 */
	@Test
	void everyBlockStateAndBiomeReadsBackUnchanged() {
		for (int i = stateNames.length - 1; i >= 0; i--) {
			String again = lib.stateString(i);
			assertEquals(stateNames[i], again, "state " + i);
			assertTrue(STATE.matcher(again).matches(), "state " + i + " isn't a block state the game reads: " + again);
		}
		assertEquals("", lib.stateString(stateNames.length), "a state past the last has no name");
		for (int i = biomeNames.length - 1; i >= 0; i--) {
			assertEquals(biomeNames[i], lib.biomeName(i), "biome " + i);
			assertTrue(STATE.matcher(biomeNames[i]).matches(), biomeNames[i]);
		}
		assertEquals(biomeNames.length, Set.of(biomeNames).size(), () -> "two biomes share an id: " + Arrays.toString(biomeNames));
	}

	/**
	 * Every world players have (a definition kept in golden.rs's folder as a save keeps it, in the
	 * forms this version and earlier ones wrote) opens as the mod opens a kept world, and is the
	 * world recorded, on each seed it is recorded with.
	 */
	@Test
	void theWorldsPlayersHaveOpenAsRecorded() throws IOException {
		List<String[]> worlds = new ArrayList<>();
		try (var files = Files.list(golden.resolve("frozen"))) {
			for (Path file : files.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
				String name = file.getFileName().toString().replaceFirst("\\.json$", "");
				Set<String> seeds = new TreeSet<>();
				for (String what : RECORDED.keySet()) {
					String[] words = what.split(" ");
					if (words.length == 3 && words[0].equals(name) && words[2].equals("spawn")) {
						seeds.add(words[1]);
					}
				}
				assertFalse(seeds.isEmpty(), "nothing is recorded about " + name);
				String kept = ContinentsSettings.asKept(Files.readString(file, StandardCharsets.UTF_8));
				seeds.forEach(seed -> worlds.add(new String[] { name, seed, kept }));
			}
		}
		assertTrue(worlds.size() >= 10, () -> "the worlds players have: " + worlds.size());
		worlds.parallelStream().forEach(w -> {
			long seed = Long.parseLong(w[1]);
			assertEquals(recorded(w[0], seed), facts(w[0], seed, w[2]), w[0] + " " + seed);
		});
	}

	@Test
	void aNewWorldIsBlockyAndTheOneRecorded() {
		assertEquals(recorded("blocky", SEED), facts("blocky", SEED, newWorld(Optional.empty())));
	}

	@Test
	void aNewSmoothWorldIsTheOneRecorded() {
		assertEquals(recorded("smooth", SEED), facts("smooth", SEED, newWorld(Optional.of("smooth"))));
	}

	@Test
	void aNewWorldOfVanillaBlocksIsTheOneRecorded() {
		assertEquals(recorded("vanilla", SEED), facts("vanilla", SEED, newWorld(Optional.of("vanilla"))));
	}

	@Test
	void aNewWorldOfMixedBiomesIsTheOneRecorded() {
		assertEquals(recorded("mixed", SEED), facts("mixed", SEED, newWorld(Optional.of("blocky"), Optional.of(true))));
	}

	@Test
	void aDefinitionThatSaysNothingIsTheOneRecorded() {
		assertEquals(recorded("bare", SEED), facts("bare", SEED, ""));
		assertEquals(recorded("bare", SEED), facts("bare", SEED, "{}"));
	}

	/**
	 * The mod and the generator agree on the newest generation this version makes: the mod gives new
	 * worlds the newest the generator makes, and refuses a kept world exactly where the generator
	 * would ({@link KeptDefinition}).
	 */
	@Test
	void theModsNewestGenerationIsTheGeneratorsOwn() {
		assertNull(lib.refusal("{\"generation\": " + ContinentsSettings.GENERATION + "}"));
		String newer = lib.refusal("{\"generation\": " + (ContinentsSettings.GENERATION + 1) + "}");
		assertTrue(newer != null && newer.contains("newer version"), newer);
		assertEquals(ContinentsSettings.GENERATION, JsonParser.parseString(newWorld(Optional.empty())).getAsJsonObject().get("generation").getAsInt());
	}

	@Test
	void aDefinitionThatCantBeReadOpensNoWorldAndSaysWhy() {
		MemorySegment g = lib.open("{\"rules\": ", SEED, MIN_Y, HEIGHT);
		assertEquals(0, g.address());
		assertTrue(lib.lastError().contains("couldn't be read"), lib.lastError());
	}
}
