package dev.terraintool.client;

import net.fabricmc.loader.api.FabricLoader;

/**
 * The harnesses of Fabric's dev client alone: the far view's measures (DevPerf) and its films
 * (DevCine), which read Sprez's Far View. Started like the others ({@link DevTools}).
 */
public final class FarViewDevTools {
	private FarViewDevTools() {
	}

	/**
	 * Registers DevPerf if its flag file is there and DevCine if a script was named. Called by name
	 * ({@code TerrainToolClient.startDevTools}), once, as Fabric's client starts.
	 */
	public static void start() {
		if (DevPerf.wanted(FabricLoader.getInstance().getGameDir())) {
			DevPerf.register();
		}
		if (DevCine.wanted()) {
			DevCine.register();
		}
	}
}
