package net.sprezmods.farview;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Whether the game has a chunk's ground built to draw: Sodium builds a chunk's sections a moment
 * after the chunk and its neighbours have come, and the far view keeping out of a chunk from the
 * moment it came left a hole for those frames (the sky, or under a shader pack its fog's pale
 * colour: chunk-shaped patches flickering at the render distance's edge as the player moves). So a
 * chunk is the game's only once Sodium has built the sections its ground's top lies in. Without
 * Sodium (the game's own renderer) a chunk is the game's as it comes, as before.
 *
 * <p>On the render thread. Each chunk's top sections are found once (its heights at five columns),
 * a chunk built is asked again every eighth frame (Sodium builds everything again when shaders or
 * the render distance change), one not yet built every frame.
 */
final class GameSections {
	private GameSections() {
	}

	/**
	 * Whether to wait for Sodium's (or Embeddium's) sections: it is installed, and
	 * -Dsprezfarview.dontWaitForSections is unset. Turned off if it turns out not to have what it is
	 * asked (another version's classes).
	 */
	private static boolean sodium = (FarPlatform.get().loaded("sodium") || FarPlatform.get().loaded("embeddium")) && !Boolean.getBoolean("sprezfarview.dontWaitForSections");
	/** Per chunk: the lowest and highest section its ground's top lies in (16 bits each, from the world's bottom). */
	private static final Long2IntOpenHashMap TOPS = new Long2IntOpenHashMap();
	/** The chunks whose top sections Sodium had built when last asked. */
	private static final LongOpenHashSet BUILT = new LongOpenHashSet();
	/** Frames counted (beginFrame): it spreads the chunks asked again over frames, and times the letting go. */
	private static int frame;
	/** -Dsprezfarview.debugSections: how many chunks it held for Sodium, logged now and then. */
	private static final boolean DEBUG = Boolean.getBoolean("sprezfarview.debugSections");
	/**
	 * How many times a chunk was found not yet built (each frame it is asked: the far view draws
	 * under it, where it would have left a hole), and frames: counted for the
	 * -Dsprezfarview.debugSections line in the log.
	 */
	static long held, frames;

	/** At the start of a frame's mask: chunks far from the window let go now and then. */
	static void beginFrame(int x0, int z0, int side) {
		frame++;
		frames++;
		if (DEBUG && (frame % 1200) == 0) {
			org.slf4j.LoggerFactory.getLogger("sprezfarview").info("Far view: {} chunk-frames held for Sodium in {} frames ({} a frame)", held, frames, String.format("%.2f", held / (double) frames));
		}
		if ((frame & 63) == 0) {
			TOPS.keySet().removeIf(k -> outside(k, x0, z0, side));
			BUILT.removeIf(k -> outside(k, x0, z0, side));
		}
	}

	/** Whether the chunk keyed so lies well outside the mask's window (more than two chunks past its edge). */
	private static boolean outside(long key, int x0, int z0, int side) {
		int x = ChunkPos.getX(key), z = ChunkPos.getZ(key);
		return x < x0 - 2 || z < z0 - 2 || x > x0 + side + 2 || z > z0 + side + 2;
	}

	/** Chunk (x, z) unloaded: forgotten. */
	static void gone(int x, int z) {
		long key = ChunkPos.asLong(x, z);
		TOPS.remove(key);
		BUILT.remove(key);
	}

	/** Whether the game draws chunk (x, z)'s ground (loaded, its neighbours too, asked of the caller): its top sections built. */
	static boolean built(Minecraft mc, int x, int z) {
		if (!sodium) {
			return true;
		}
		long key = ChunkPos.asLong(x, z);
		boolean was = BUILT.contains(key);
		if (was && ((frame + x * 7 + z * 13) & 7) != 0) {
			return true;
		}
		int tops = TOPS.getOrDefault(key, -1);
		if (tops < 0) {
			var chunk = mc.level.getChunk(x, z);
			int low = Integer.MAX_VALUE, top = Integer.MIN_VALUE;
			for (int k = 0; k < 5; k++) {
				int h = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, k == 4 ? 8 : (k & 1) * 15, k == 4 ? 8 : (k >> 1) * 15);
				low = Math.min(low, h);
				top = Math.max(top, h);
			}
			int min = mc.level.getMinSection();
			int s0 = Math.max(0, Math.floorDiv(low - 1, 16) - min), s1 = Math.max(s0, Math.floorDiv(top - 1, 16) - min);
			tops = s0 | s1 << 16;
			TOPS.put(key, tops);
		}
		int min = mc.level.getMinSection(), s0 = tops & 0xFFFF, s1 = tops >>> 16;
		boolean now;
		try {
			now = Sodium.built(x, s0 + min, s1 + min, z);
		} catch (LinkageError e) {
			sodium = false;
			org.slf4j.LoggerFactory.getLogger("sprezfarview").warn("Far view: this version of Sodium can't say which chunks it has built, so the far view doesn't wait for them", e);
			return true;
		}
		if (now) {
			BUILT.add(key);
		} else {
			BUILT.remove(key);
			held++;
		}
		return now;
	}

	/** Sodium's own word (apart, so the class is only loaded with Sodium there). */
	private static final class Sodium {
		/**
		 * Whether Sodium has chunk (x, z)'s sections y0 to y1 ready to draw (of more than five, the
		 * ends and some between are asked); yes while it has no renderer.
		 */
		static boolean built(int x, int y0, int y1, int z) {
			// (Sodium 0.5 and Embeddium, 1.20.1's, under their old package.)
			var renderer = me.jellysquid.mods.sodium.client.render.SodiumWorldRenderer.instanceNullable();
			if (renderer == null) {
				return true;
			}
			// The lowest and highest of its top's sections (most chunks one or two); a steep chunk's
			// between them too, five in all at most.
			int step = Math.max(1, (y1 - y0 + 3) / 4);
			for (int y = y0; y <= y1; y += step) {
				if (!renderer.isSectionReady(x, y, z)) {
					return false;
				}
			}
			return y1 == y0 || renderer.isSectionReady(x, y1, z);
		}
	}
}
