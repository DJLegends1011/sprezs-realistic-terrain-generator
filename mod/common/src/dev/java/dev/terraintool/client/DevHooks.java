package dev.terraintool.client;

/**
 * Development only: what the client's mixins ask of the filming harness (DevCine, in Fabric's dev
 * client with Sprez's Far View), which sets {@link #cine} when it runs. Without it the camera, the
 * clock and the frames are the game's own.
 */
public final class DevHooks {
	/** A filming script's say over the camera, the clock and each frame. */
	public interface Cine {
		/** The camera (x, y, z, yaw, pitch), or null to leave it be. */
		double[] camera();

		/** The clock's time (ms) as the game is to have it, given the real clock's. */
		long clock(long ms);

		/** The world's field of view, given the game's (narrowed by a zoom the script holds). */
		default double fov(double fov) {
			return fov;
		}

		/** The game is about to draw a frame (on the render thread). */
		void frameStart();

		/** The game has drawn the frame: the time to read it back, if it is filmed. */
		void frameEnd();
	}

	/** The filming harness, or null when there is none (no script, or a build without DevCine). */
	public static volatile Cine cine;

	private DevHooks() {
	}

	/** The camera a filming script holds (x, y, z, yaw, pitch), or null for the game's own. */
	public static double[] camera() {
		Cine c = cine;
		return c == null ? null : c.camera();
	}

	/** The world's field of view (degrees): the game's, narrowed by a filming script's zoom. */
	public static float fov(float fov) {
		Cine c = cine;
		return c == null ? fov : (float) c.fov(fov);
	}

	/** The time (ms) the game's timer is told it is, given the real time: a filming script's, or the same. */
	public static long clock(long ms) {
		Cine c = cine;
		return c == null ? ms : c.clock(ms);
	}

	/** Tells the filming harness, if there is one, that a frame is about to be drawn. */
	public static void frameStart() {
		Cine c = cine;
		if (c != null) {
			c.frameStart();
		}
	}

	/** Tells it the frame has been drawn. */
	public static void frameEnd() {
		Cine c = cine;
		if (c != null) {
			c.frameEnd();
		}
	}
}
