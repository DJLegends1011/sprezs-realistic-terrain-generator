package net.sprezmods.farview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A player's settings file must mean the same after an update. One kept from when SRTG's jar held
 * the far view can say the player turned it off when asked; someone who installs it by itself
 * after that must not find it off.
 */
class FarSettingsTest {
	@TempDir
	Path dir;

	private FarSettings read(String json) throws IOException {
		Path file = dir.resolve("sprezfarview.json");
		Files.writeString(file, json);
		return FarSettings.read(file);
	}

	@Test
	void turnedOffWhenItCameWithSrtgItIsOnOnceInstalledByItself() throws IOException {
		assertTrue(read("{\"enabled\": false, \"asked\": true}").enabled);
	}

	@Test
	void turnedOffByHandItStaysOff() throws IOException {
		assertFalse(read("{\"enabled\": false, \"asked\": false}").enabled);
		assertFalse(read("{\"enabled\": false}").enabled);
	}

	@Test
	void vanillaWorldsAreDrawnUnlessTurnedOff() throws IOException {
		assertTrue(read("{}").vanillaWorlds);
		assertTrue(read("{\"vanillaWorlds\": true}").vanillaWorlds);
		assertFalse(read("{\"vanillaWorlds\": false}").vanillaWorlds);
	}

	@Test
	void whatTheFileDoesNotSayIsTheDefault() throws IOException {
		FarSettings s = read("{\"preset\": \"NO_SUCH_PRESET\"}");
		assertTrue(s.enabled);
		assertEquals(FarSettings.Preset.HIGH, s.preset);
	}

	@Test
	void aFileThatCannotBeReadIsNoSettings() throws IOException {
		assertNull(read("{\"enabled\": fal"));
		assertNull(FarSettings.read(dir.resolve("nothing.json")));
	}
}
