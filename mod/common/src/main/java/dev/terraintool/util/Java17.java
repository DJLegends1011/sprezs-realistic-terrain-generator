package dev.terraintool.util;

/** Java 21's calls the mod makes, for Minecraft 1.20.1's Java 17. */
public final class Java17 {
	private Java17() {
	}

	/** A value held between two others. */
	public static int clamp(long v, int lo, int hi) {
		return (int) Math.min(hi, Math.max(lo, v));
	}

	/** A value held between two others. */
	public static long clamp(long v, long lo, long hi) {
		return Math.min(hi, Math.max(lo, v));
	}

	/** A value held between two others. */
	public static float clamp(float v, float lo, float hi) {
		return Math.min(hi, Math.max(lo, v));
	}

	/** A value held between two others. */
	public static double clamp(double v, double lo, double hi) {
		return Math.min(hi, Math.max(lo, v));
	}
}
