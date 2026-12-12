package dev.terraintool.client;

import java.io.IOException;
import java.nio.file.Files;
import java.util.TreeSet;

import dev.terraintool.platform.ClientEvents;
import dev.terraintool.platform.Platform;
import net.minecraft.client.Minecraft;
import org.slf4j.LoggerFactory;

/**
 * Every id the mod has in the game's registries that saves keep (blocks, items, entities, the
 * world type and its generator...: all but sounds), written to terraintool-ids.txt in the game
 * directory as the first world opens: one line each, "registry id", sorted. One gone loses what a
 * world kept under it; tools/port_test.py checks the list against mod/ids.txt, every id a release
 * has had.
 */
final class DevIds {
	private DevIds() {
	}

	/** The registries whose ids no save keeps, left out. */
	private static final java.util.Set<String> NOT_KEPT = java.util.Set.of("minecraft:sound_event");
	/** Whether the list has been written this run. */
	private static boolean written;

	static void register() {
		ClientEvents.END_TICK.add(DevIds::tick);
	}

	/** Once a singleplayer world is open (its server's registries hold the data packs' too): the list written. */
	private static void tick(Minecraft mc) {
		var server = mc.getSingleplayerServer();
		if (written || server == null || mc.level == null) {
			return;
		}
		written = true;
		TreeSet<String> ids = new TreeSet<>();
		server.registryAccess().registries().filter(entry -> !NOT_KEPT.contains(entry.key().identifier().toString())).forEach(entry -> {
			for (var id : entry.value().keySet()) {
				if (id.getNamespace().equals("terraintool")) {
					ids.add(entry.key().identifier() + " " + id);
				}
			}
		});
		var file = Platform.get().gameDir().resolve("terraintool-ids.txt");
		try {
			Files.writeString(file, String.join("\n", ids) + "\n");
			LoggerFactory.getLogger("terraintool").info("DEV ids: {} written to {}", ids.size(), file.getFileName());
		} catch (IOException e) {
			LoggerFactory.getLogger("terraintool").warn("DEV ids: couldn't write {}", file, e);
		}
	}
}
