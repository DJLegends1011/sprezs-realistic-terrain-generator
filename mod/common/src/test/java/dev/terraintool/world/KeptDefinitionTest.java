package dev.terraintool.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.terraintool.platform.Platform;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * KeptDefinition says whether the definition a world keeps in its save can be used. The game asks
 * before it opens the world and refuses to open one whose definition can't be read, because with
 * any other definition its new chunks would come from another world. Nor does it open one a
 * later version made, of a generation this one doesn't make.
 */
class KeptDefinitionTest {
	@TempDir
	Path world;

	/** The folder that stands for the game's, where the generator is copied out to as the game does. */
	@BeforeAll
	static void game() {
		Platform.set(new TestPlatform(Path.of(System.getProperty("srtg.gameDir"))));
	}

	/** For the tests that ask the generator: skipped where it isn't built, unless the build is run with -Prequire_natives. */
	private static void needGenerator() {
		String problem = Native.problem();
		if (problem != null) {
			if (Boolean.getBoolean("srtg.requireNative")) {
				fail(problem);
			}
			Assumptions.abort(problem);
		}
	}

	private void keep(String contents) throws IOException {
		Path file = KeptDefinition.file(world);
		Files.createDirectories(file.getParent());
		Files.writeString(file, contents);
	}

	@Test
	void itIsKeptInTheSavesTerraintoolFolder() {
		assertEquals(world.resolve("terraintool").resolve("world.json"), KeptDefinition.file(world));
	}

	@Test
	void aWorldThatKeepsNoneYetIsANewWorld() {
		assertNull(KeptDefinition.problem(world));
	}

	@Test
	void aDefinitionThatReadsIsUsed() throws IOException {
		keep("{\"rules\": {\"coast_spacing\": 1.0}, \"terrain\": \"blocky\"}");
		assertNull(KeptDefinition.problem(world));
		// What the game writes for a new world, and what the oldest worlds keep.
		keep(ContinentsSettings.forNewWorld("{}"));
		assertNull(KeptDefinition.problem(world));
		keep("{}");
		assertNull(KeptDefinition.problem(world));
	}

	@Test
	void aDamagedFileIsAProblemThePlayerIsTold() throws IOException {
		// Cut short, overwritten, or holding something that isn't a definition.
		for (String damaged : new String[] { "{\"rules\": {\"coast_spacing\": 1.", "\0\0\0\0\0\0\0\0", "not a definition {", "[1, 2, 3]", "\"blocky\"", "42", "" }) {
			keep(damaged);
			String problem = KeptDefinition.problem(world);
			assertNotNull(problem, damaged);
			assertTrue(problem.contains("terraintool/world.json") && problem.contains("damaged"), problem);
		}
	}

	@Test
	void aWorldANewerVersionMadeIsAProblemThePlayerIsTold() throws IOException {
		JsonObject newer = JsonParser.parseString(ContinentsSettings.forNewWorld("{}")).getAsJsonObject();
		newer.addProperty("generation", ContinentsSettings.GENERATION + 1);
		keep(newer.toString());
		String problem = KeptDefinition.problem(world);
		assertNotNull(problem);
		assertTrue(problem.contains("newer version") && problem.contains("Update SRTG"), problem);
		// Its own generation, and the oldest, are this version's to make.
		newer.addProperty("generation", ContinentsSettings.GENERATION);
		keep(newer.toString());
		assertNull(KeptDefinition.problem(world));
	}

	@Test
	void aDefinitionTheGeneratorCantReadIsAProblemThePlayerIsTold() throws IOException {
		needGenerator();
		// JSON the mod reads, which isn't a definition the generator does.
		for (String unreadable : new String[] { "{\"generation\": \"one\"}", "{\"rules\": {\"continent_scale\": \"big\"}}", "{\"recipes\": [{\"name\": 5}]}",
				"{\"terrain\": \"cubes\"}" }) {
			keep(unreadable);
			String problem = KeptDefinition.problem(world);
			assertNotNull(problem, unreadable);
			assertTrue(problem.contains("terraintool/world.json") && problem.contains("can't read"), problem);
		}
		// What the game writes for a new world, and what the oldest worlds keep, it reads.
		keep(ContinentsSettings.forNewWorld(Native.get().builtinWorld()));
		assertNull(KeptDefinition.problem(world));
		keep("{}");
		assertNull(KeptDefinition.problem(world));
	}

	@Test
	void aFileThatCantBeOpenedIsAProblem() throws IOException {
		// (A folder where the file should be: reading it fails on every system.)
		Files.createDirectories(KeptDefinition.file(world));
		String problem = KeptDefinition.problem(world);
		assertNotNull(problem);
		assertTrue(problem.contains("couldn't be opened"), problem);
	}
}
