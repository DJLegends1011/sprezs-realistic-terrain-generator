package net.sprezmods.farview;

import net.sprezmods.farview.source.EditedChunks;
import net.sprezmods.farview.stream.FarParts;
import net.sprezmods.farview.stream.StreamServer;
import net.sprezmods.farview.ui.FarKeys;
import net.sprezmods.farview.ui.OtherFarViews;
import org.slf4j.LoggerFactory;

/** The far view's start in the game, which each loader's entry calls (after FarPlatform.set). */
public final class FarViewMod {
	/** Whether the far view uses its keys (set by initClient: not with another far-view mod installed). */
	private static boolean keys;

	private FarViewMod() {
	}

	/**
	 * Both sides, as the game starts: the server half of streaming the far land (StreamServer, off
	 * unless its setting is on), and the chunks players change looked at on a server as in
	 * singleplayer (EditedChunks). (The messages, FarPayloads.toServer() and toClient(), the loader
	 * registers.)
	 */
	public static void init() {
		EditedChunks.register();
		StreamServer.register();
	}

	/**
	 * The client, after init: the far view, and its keys (its tuning screen, A and B), whether it
	 * starts on or off; none with another far-view mod installed (Distant Horizons, Voxy), which
	 * draws its own.
	 */
	public static void initClient() {
		OtherFarViews.Other other = OtherFarViews.installed();
		if (other == null) {
			FarView.register();
			FarKeys.register();
			keys = true;
		} else {
			LoggerFactory.getLogger("sprezfarview").info("Far view: off, as {} is installed", other.name());
			OtherFarViews.register(other);
		}
		startDevTools();
		FarEvents.CLIENT_LEAVE.add(mc -> FarParts.clear());
	}

	/**
	 * Whether the game was started for the far view's development harness to drive it
	 * ({@code -Dsprezfarview.devShot}): then nothing is asked or announced that would wait under it.
	 */
	public static boolean driven() {
		return System.getProperty("sprezfarview.devShot") != null;
	}

	/**
	 * Starts the development harness (FarDev: a screenshot once the far view has filled, frame
	 * times) if the game was started for it and this build has it. It is the dev clients' own
	 * (the {@code src/dev} folder in the repository): no jar holds it, so in a released build
	 * this does nothing.
	 */
	private static void startDevTools() {
		if (!driven()) {
			return;
		}
		try {
			Class.forName("net.sprezmods.farview.FarDev").getMethod("start").invoke(null);
		} catch (ClassNotFoundException e) {
			LoggerFactory.getLogger("sprezfarview").info("Far view: -Dsprezfarview.devShot is set, but this build has no development harness");
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("The far view's development harness couldn't start", e);
		}
	}

	/** Whether the loader registers the far view's keys (FarKeys.TUNE and FLIP): not while another far view draws. */
	public static boolean keys() {
		return keys;
	}
}
