package net.sprezmods.farview.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What a player keeps of servers' far land is bounded: a server naming a new world each visit
 * can't fill the disk, as only the worlds opened last are kept, and nothing else in the folder is
 * touched.
 */
class KeptWorldsTest {
	@TempDir
	Path servers;

	private Path world(long openedAt) throws IOException {
		Path dir = servers.resolve(UUID.randomUUID().toString());
		Files.createDirectories(dir);
		Files.writeString(dir.resolve("tiles.dat"), "tiles");
		Files.setLastModifiedTime(dir, FileTime.fromMillis(openedAt));
		return dir;
	}

	@Test
	void onlyTheWorldsOpenedLastAreKept() throws IOException {
		Path oldest = world(1_000), older = world(2_000), newer = world(3_000), newest = world(4_000);
		StreamClient.Session.forgetOldest(servers, 2);
		assertFalse(Files.exists(oldest));
		assertFalse(Files.exists(older));
		assertTrue(Files.exists(newer.resolve("tiles.dat")));
		assertTrue(Files.exists(newest.resolve("tiles.dat")));
	}

	@Test
	void whatIsntAWorldsFolderIsLeftAlone() throws IOException {
		Path other = servers.resolve("notes");
		Files.createDirectories(other);
		Files.writeString(servers.resolve("readme.txt"), "mine");
		world(1_000);
		world(2_000);
		StreamClient.Session.forgetOldest(servers, 1);
		assertTrue(Files.exists(other));
		assertTrue(Files.exists(servers.resolve("readme.txt")));
		try (var list = Files.list(servers)) {
			assertEquals(1, list.filter(p -> StreamClient.isWorldId(p.getFileName().toString())).count());
		}
	}
}
