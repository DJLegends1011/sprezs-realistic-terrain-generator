package dev.terraintool.client;

import dev.terraintool.platform.Platform;

/**
 * The development harnesses every loader's dev client has, started when the game is run for them
 * ({@code -Dterraintool.devshots=true}, see {@code TerrainToolClient.startDevTools}). The
 * screenshots, the scripted walk and the list of the mod's ids are always there; the others each
 * wait for a flag file of their own in the game directory.
 */
public final class DevTools {
	private DevTools() {
	}

	/**
	 * Registers each harness that is wanted with the game's events. Called by name
	 * ({@code TerrainToolClient.startDevTools}), once, as the client starts.
	 */
	public static void start() {
		var dir = Platform.get().gameDir();
		DevShots.register();
		DevWalk.register();
		DevIds.register();
		if (DevCustomize.wanted(dir)) {
			DevCustomize.register();
		}
		if (DevFauna.wanted(dir)) {
			DevFauna.register();
		}
		if (DevTour.wanted(dir)) {
			DevTour.register();
		}
	}
}
