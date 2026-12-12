package dev.terraintool.world;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonParser;

/**
 * A world's definition as its save keeps it ({@code terraintool/world.json} in the save's folder):
 * written once, when the world is made, and read every time it opens, so the world's chunks to
 * come match those already made whatever a later version of the mod would choose for a new world.
 * <p>
 * A world whose kept definition can't be read, by the mod or by the generator, is not opened.
 * Opening it with another definition (the built-in one, say) would make every new chunk from the
 * wrong world, with a seam where it meets the old ones, and nothing but the log would say so.
 * Nor is one of a newer generation than this version makes ({@link ContinentsSettings#GENERATION}):
 * a later version made it, and this one would make its chunks still to come differently.
 */
public final class KeptDefinition {
	private KeptDefinition() {
	}

	/** Where the world in this folder keeps its definition. */
	public static Path file(Path worldDir) {
		return worldDir.resolve("terraintool").resolve("world.json");
	}

	/**
	 * Why the definition kept in this world's folder can't be used, in plain words for the player
	 * and the log, or null if it can be, or if the world keeps none yet (a new world). Where the
	 * generator loads, it is asked too, as the world will open it ({@link ContinentsSettings#asKept}).
	 */
	public static String problem(Path worldDir) {
		Path file = file(worldDir);
		if (!Files.exists(file)) {
			return null;
		}
		String why;
		try {
			String text = Files.readString(file, StandardCharsets.UTF_8);
			if (JsonParser.parseString(text) instanceof JsonObject def) {
				if (def.get("generation") instanceof JsonPrimitive g && g.isNumber() && g.getAsDouble() > ContinentsSettings.GENERATION) {
					return "This world was made by a newer version of Sprez's Realistic Terrain Generator (its terrain generation is " + g.getAsString()
							+ ", this version's newest " + ContinentsSettings.GENERATION + "). Update SRTG to open it: this version would make its new chunks"
							+ " differently from the ones already there.";
				}
				String refused = Native.problem() == null ? Native.get().refusal(ContinentsSettings.asKept(text)) : null;
				if (refused == null) {
					return null;
				}
				why = "the terrain generator can't read them (" + refused + ")";
			} else {
				// (Read, but not a definition: a list, a number, nothing at all.)
				why = "the file is damaged";
			}
		} catch (IOException e) {
			why = "the file couldn't be opened (" + e.getClass().getSimpleName() + ")";
		} catch (JsonParseException e) {
			why = "the file is damaged";
		}
		return "This world's terrain settings (terraintool/world.json in its save folder) can't be read: " + why
				+ ". Without them, new chunks wouldn't match the ones already there.";
	}
}
