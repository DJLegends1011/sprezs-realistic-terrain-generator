package net.sprezmods.farview.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * StreamPalette numbers the block states and biomes of the streamed far land. Tiles kept on disk
 * are written in those numbers, so they must never change, and a server must be able to tell
 * whether what a player keeps was numbered the same way, from counts and a hash the player sends.
 */
class StreamPaletteTest {
	private static final List<String> STATES = List.of("minecraft:stone", "minecraft:grass_block[snowy=false]", "minecraft:water[level=0]", "minecraft:sand");
	private static final List<String> BIOMES = List.of("minecraft:plains", "minecraft:ocean");

	@TempDir
	Path dir;

	/** A palette holding the names above, kept in a file of this name. */
	private StreamPalette palette(String name) {
		StreamPalette p = new StreamPalette(dir.resolve(name));
		p.extend(true, 0, STATES);
		p.extend(false, 0, BIOMES);
		return p;
	}

	@Test
	void namesAreNumberedInTheOrderTheyCome() {
		StreamPalette p = palette("palette.txt");
		assertEquals(4, p.stateCount());
		assertEquals(2, p.biomeCount());
		assertEquals(STATES, p.states(0, 4));
		assertEquals(STATES.subList(2, 4), p.states(2, 4));
		assertEquals(BIOMES, p.biomes(0, 2));
		p.close();
	}

	@Test
	void theNamesAreStillThereWhenTheFileIsOpenedAgain() {
		StreamPalette first = palette("palette.txt");
		long hash = first.hash();
		first.close();

		StreamPalette again = new StreamPalette(dir.resolve("palette.txt"));
		assertEquals(STATES, again.states(0, again.stateCount()));
		assertEquals(BIOMES, again.biomes(0, again.biomeCount()));
		assertEquals(hash, again.hash());
		again.close();
	}

	@Test
	void aPlayerWithTheStartOfTheListsKeepsItsTiles() {
		StreamPalette server = palette("server.txt");
		// A player that joined when the server had numbered less.
		StreamPalette player = new StreamPalette(dir.resolve("player.txt"));
		player.extend(true, 0, STATES.subList(0, 3));
		player.extend(false, 0, BIOMES.subList(0, 1));

		assertTrue(server.startsWith(player.stateCount(), player.biomeCount(), player.hash()));
		assertTrue(server.startsWith(4, 2, server.hash()), "all of them");
		assertTrue(server.startsWith(0, 0, new StreamPalette(dir.resolve("none.txt")).hash()), "none of them");
		server.close();
		player.close();
	}

	@Test
	void aPlayerWhoseNamesDifferStartsAfresh() {
		StreamPalette server = palette("server.txt");
		// The same count of names, one of them another.
		StreamPalette other = new StreamPalette(dir.resolve("other.txt"));
		other.extend(true, 0, List.of("minecraft:stone", "minecraft:dirt", "minecraft:water[level=0]"));
		other.extend(false, 0, BIOMES.subList(0, 1));

		assertNotEquals(server.hash(3, 1), other.hash());
		assertFalse(server.startsWith(other.stateCount(), other.biomeCount(), other.hash()));
		// More names than the server has numbered.
		assertFalse(server.startsWith(5, 2, server.hash()));
		assertFalse(server.startsWith(4, 3, server.hash()));
		server.close();
		other.close();
	}

	@Test
	void countsNoPlayerCouldHaveNeverStand() {
		StreamPalette server = palette("server.txt");
		// The hash of counts out of range is 0: a player sending negative counts and 0 must not be
		// taken to keep its tiles (the server would then count the names it owes it from below 0).
		assertEquals(0, server.hash(-1, 0));
		assertFalse(server.startsWith(-1, 0, 0));
		assertFalse(server.startsWith(0, -1, 0));
		assertFalse(server.startsWith(-5, -5, 0));
		assertFalse(server.startsWith(Integer.MIN_VALUE, Integer.MAX_VALUE, 0));
		server.close();
	}

	@Test
	void namesSentAgainOrAfterAGapAreNotNumberedTwice() {
		StreamPalette player = new StreamPalette(dir.resolve("player.txt"));
		player.extend(true, 0, STATES.subList(0, 2));
		// Sent again from the start with one more: only the new one is added.
		player.extend(true, 0, STATES.subList(0, 3));
		assertEquals(STATES.subList(0, 3), player.states(0, player.stateCount()));
		// From past the end (the names between never came): ignored, to come again whole.
		player.extend(true, 5, List.of("minecraft:late"));
		assertEquals(3, player.stateCount());
		player.close();
	}

	@Test
	void clearedItForgetsEverything() {
		StreamPalette p = palette("palette.txt");
		p.clear();
		assertEquals(0, p.stateCount());
		assertEquals(0, p.biomeCount());
		assertEquals(new StreamPalette(dir.resolve("none.txt")).hash(), p.hash());

		StreamPalette again = new StreamPalette(dir.resolve("palette.txt"));
		assertEquals(0, again.stateCount());
		again.close();
	}
}
