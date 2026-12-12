package net.sprezmods.farview;

import java.nio.file.Path;
import java.util.List;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.sprezmods.farview.api.FarSourceProvider;

/**
 * What the far view asks of the mod loader it runs on (Fabric, NeoForge): its folders, which mods
 * are installed, the mods offering far ground, and sending its messages. The game's events it
 * listens for come the other way, fired by each loader's entry ({@link FarEvents}). The loader's
 * entry sets it before anything else of the far view's is loaded.
 */
public abstract class FarPlatform {
	/** The loader's platform (null until its entry sets it). */
	private static FarPlatform it;

	/** By the loader's entry, first. */
	public static void set(FarPlatform platform) {
		it = platform;
	}

	/** Whether the loader's entry has set it (some mods ask the far view things before it has). */
	static boolean ready() {
		return it != null;
	}

	/** The loader's platform; an IllegalStateException if no loader's entry has set it. */
	public static FarPlatform get() {
		if (it == null) {
			throw new IllegalStateException("Sprez's Far View: no loader set it up");
		}
		return it;
	}

	/** The game's config folder. */
	public abstract Path configDir();

	/** The game's folder (mods/, saves/ in it). */
	public abstract Path gameDir();

	/** Whether the mod of this id is installed. */
	public abstract boolean loaded(String mod);

	/** The installed version of the mod of this id, "?" if it isn't. */
	public abstract String version(String mod);

	/** A mod's far ground for the worlds it makes, and the mod's id. */
	public record Provider(String mod, FarSourceProvider provider) {
	}

	/**
	 * The mods offering far ground (Fabric: the {@code sprezfarview} entrypoint; NeoForge: a
	 * {@code META-INF/services/net.sprezmods.farview.api.FarSourceProvider} file), asked once.
	 */
	public abstract List<Provider> providers();

	/** Whether the server this player is on takes messages of this type (it has the far view). */
	public abstract boolean serverTakes(CustomPacketPayload.Type<?> type);

	/** A message to the server this player is on. */
	public abstract void toServer(CustomPacketPayload payload);

	/** A message to a player, from the server. */
	public abstract void toPlayer(ServerPlayer player, CustomPacketPayload payload);
}
