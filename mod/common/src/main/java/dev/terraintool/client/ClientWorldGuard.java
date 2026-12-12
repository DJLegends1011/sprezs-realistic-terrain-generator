package dev.terraintool.client;

import java.nio.file.Path;

import dev.terraintool.world.ContinentsChunkGenerator;
import dev.terraintool.world.KeptDefinition;
import dev.terraintool.world.Native;
import dev.terraintool.world.TerrainWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Stops singleplayer before an SRTG world is made or opened on a computer the generator doesn't
 * run on (the jar has no library for it, or it won't load), with a message saying why, where the
 * game would otherwise crash at the world's first chunk. Likewise a world whose own definition,
 * kept in its save, can't be read, or which a later version made ({@link KeptDefinition}). A server
 * stops in its log instead ({@link TerrainWorld#serverStarting}).
 */
public final class ClientWorldGuard {
	private static final Logger LOGGER = LoggerFactory.getLogger("terraintool");

	private ClientWorldGuard() {
	}

	/**
	 * Create World pressed: if the new world is SRTG's and can't be made here, says why (back to
	 * {@code back}, the Create World screen, to pick another world type) and returns true. Nothing
	 * is written yet then.
	 */
	public static boolean stopCreate(WorldCreationContext settings, Screen back) {
		if (!(settings.selectedDimensions().overworld() instanceof ContinentsChunkGenerator)) {
			return false;
		}
		String problem = Native.problem();
		if (problem == null) {
			return false;
		}
		LOGGER.error("Create World stopped before the world was made: {}", problem);
		Minecraft mc = Minecraft.getInstance();
		mc.gui.setScreen(new AlertScreen(() -> mc.gui.setScreen(back),
				Component.literal("Sprez's Realistic Terrain Generator can't make this world"),
				Component.literal(problem + " Pick another world type for this world.")));
		return true;
	}

	/**
	 * A world about to be opened from worldDir: if it's SRTG's and can't be opened here, or its
	 * kept definition can't be read or is of a newer generation than this version makes, says why
	 * (then the world list) and returns true; the caller closes what it opened.
	 */
	public static boolean stopLoad(RegistryAccess registries, Path worldDir) {
		if (!TerrainWorld.usesContinents(registries)) {
			return false;
		}
		String problem = Native.problem();
		if (problem == null) {
			problem = KeptDefinition.problem(worldDir);
		}
		if (problem == null) {
			return false;
		}
		LOGGER.error("SRTG world not opened: {}", problem);
		Minecraft mc = Minecraft.getInstance();
		mc.gui.setScreen(new AlertScreen(() -> mc.gui.setScreen(new SelectWorldScreen(new TitleScreen())),
				Component.literal("Sprez's Realistic Terrain Generator can't open this world"),
				Component.literal(problem + " The world is left as it was.")));
		return true;
	}
}
