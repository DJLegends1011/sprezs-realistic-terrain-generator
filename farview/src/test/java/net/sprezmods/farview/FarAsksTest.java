package net.sprezmods.farview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadPoolExecutor;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.sprezmods.farview.api.FarColumns;
import net.sprezmods.farview.api.FarSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A server streaming the far land answers only the tiles FarAsks says a far view asks for, and only
 * within its reach of the player. Every tile a player's far view really asks for must pass, or its
 * land would be missing: the far view's own parts (the levels, the band's rings, the trees) are run
 * here at the farthest settings, from places all over the world, and every tile they ask for is
 * checked. Tiles of any other shape must not pass, or a player's game could have the server sample
 * land nobody draws.
 */
class FarAsksTest {
	/** Where the camera is put: the world's middle, ordinary places, and far out, both ways. */
	private static final double[][] CAMERAS = { { 0.5, 0.5 }, { 12_345.6, -9_876.5 }, { -1_000_000.25, 3_000_000.75 }, { 29_000_000.5, -29_000_000.5 } };
	/** The game's chunks drawn round the camera (blocks): a render distance of 32. */
	private static final int OWN = 32 * 16;

	@BeforeAll
	static void bootstrap() {
		// (The levels' colours read the game's blocks as they are made.)
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	/**
	 * A source that notes every tile asked of it and has none to give: the far view's parts take that
	 * as a tile that failed, to ask for again later, and go on asking for the others.
	 */
	private static final class Asked implements FarSource {
		/** What it throws for every tile (one, made once: the parts ask for many thousands). */
		private static final IllegalStateException NONE = new IllegalStateException("not here");
		/** Each tile asked for (kind, x0, z0, n, stride), and how far it was from the camera (FarAsks.distance) over its reach. */
		final Map<String, Double> over = new ConcurrentHashMap<>();
		private final double x, z;

		Asked(double x, double z) {
			this.x = x;
			this.z = z;
		}

		private void note(boolean trees, int x0, int z0, int n, int stride) {
			String what = (trees ? "trees " : "columns ") + n + "x" + n + " at " + stride + " from " + x0 + ", " + z0 + " (camera at " + x + ", " + z + ")";
			int reach = FarAsks.reach(trees, x0, z0, n, stride);
			over.put(what, reach < 0 ? Double.POSITIVE_INFINITY : FarAsks.distance(x0, z0, n, stride, x, z) - reach);
			throw NONE;
		}

		@Override
		public FarColumns lod(int x0, int z0, int n, int stride) {
			note(false, x0, z0, n, stride);
			return null;
		}

		@Override
		public int[] trees(int x0, int z0, int n, int stride) {
			note(true, x0, z0, n, stride);
			return null;
		}

		@Override
		public BlockState state(int i) {
			return null;
		}

		@Override
		public int stateCount() {
			return 1;
		}

		@Override
		public Biome biome(int i) {
			return null;
		}

		@Override
		public String describe() {
			return "a test";
		}

		/** Every tile asked for passes: a shape FarAsks allows, within its reach of the camera. */
		void allPass(int atLeast) {
			assertTrue(over.size() >= atLeast, "only " + over.size() + " tiles asked for");
			for (var e : over.entrySet()) {
				assertTrue(e.getValue() <= 0, e.getKey() + ": " + (e.getValue().isInfinite() ? "a shape no far view asks for" : e.getValue() + " blocks past its reach"));
			}
		}
	}

	@Test
	void everyTileTheBandsRingsAskForIsAnswered() {
		// The farthest the tuning screen reaches (a block a column for 2048 blocks, the band to
		// 16,384), and past it, as far as each ring's window can reach.
		int[][] settings = { { 2048, 16_384 }, { 8192, 1_000_000 } };
		for (int[] s : settings) {
			for (double[] c : CAMERAS) {
				Asked source = new Asked(c[0], c[1]);
				FarRings rings = new FarRings(source, null, Runnable::run, 1 << 16, OWN, s[0], s[1], false);
				rings.schedule(c[0], c[1], 1, 0, OWN);
				source.allPass(rings.rings.length);
				if (s[1] >= 1_000_000) {
					assertEquals(FarRings.MAX_RINGS, rings.rings.length, "every ring");
				}
			}
		}
	}

	@Test
	void everyTileTheTreesAskForIsAnswered() {
		// The tuning screen's farthest, and the farthest a server answers.
		for (int radius : new int[] { 6144, FarAsks.MOST_TREES }) {
			for (double[] c : CAMERAS) {
				Asked source = new Asked(c[0], c[1]);
				FarTrees trees = new FarTrees(source, null, Runnable::run, 1 << 16, radius);
				trees.schedule(c[0], c[1], 1, 0, OWN);
				source.allPass(100);
			}
		}
	}

	@Test
	void everyTileTheLevelsAskForIsAnswered() throws InterruptedException {
		// Spacing 8 is the most a render distance of 32 lays out; 8 levels the most there are.
		int[][] layouts = { { 2, 1 }, { 4, 5 }, { 8, FarRenderer.MAX_LEVELS } };
		for (int[] l : layouts) {
			for (double[] c : CAMERAS) {
				Asked source = new Asked(c[0], c[1]);
				try (FarSampler sampler = new FarSampler(source, l[1], l[0], true)) {
					// A few at a time, each failing at once: until every tile of every window was asked for.
					int window = FarSampler.SLOTS * l[1];
					for (int round = 0; source.over.size() < window && round < 10 * window; round++) {
						sampler.schedule(c[0], c[1], 1, 0, OWN);
						ThreadPoolExecutor pool = (ThreadPoolExecutor) sampler.pool;
						while (pool.getCompletedTaskCount() < pool.getTaskCount()) {
							Thread.sleep(1);
						}
					}
					assertEquals(window, source.over.size(), "every tile of every level's window");
					source.allPass(window);
				}
			}
		}
	}

	@Test
	void tilesNoFarViewAsksForAreRefused() {
		// The shapes the far view does ask for, as a check on those that follow.
		assertTrue(FarAsks.reach(false, -8, -8, 34, 8) > 0, "a level's tile");
		assertTrue(FarAsks.reach(false, -2, 126, 66, 2) > 0, "a ring's tile");
		assertTrue(FarAsks.reach(false, 240, -16, 288, 1) > 0, "a ring's group planned a block a column");
		assertTrue(FarAsks.reach(true, 256, -512, 64, 4) > 0, "a square's trees");

		int[][] columns = {
				// One column, and any size not the far view's.
				{ 0, 0, 1, 1 }, { -8, -8, 33, 8 }, { -8, -8, 512, 8 }, { 0, 0, 64, 4 },
				// Off the grid by a block.
				{ -7, -8, 34, 8 }, { -8, -9, 34, 8 }, { -1, 126, 66, 2 }, { 241, -16, 288, 1 },
				// Strides that aren't a power of two, or past the far view's.
				{ -3, -3, 34, 3 }, { 0, 0, 34, 0 }, { 8, 8, 34, -8 }, { -2048, -2048, 34, 2048 }, { -128, -128, 66, 128 }, { -2, -2, 288, 2 },
				{ 0, 0, 34, Integer.MIN_VALUE } };
		for (int[] a : columns) {
			assertEquals(-1, FarAsks.reach(false, a[0], a[1], a[2], a[3]), "columns " + a[2] + "x" + a[2] + " at " + a[3] + " from " + a[0] + ", " + a[1]);
		}
		int[][] trees = { { 0, 0, 64, 8 }, { 0, 0, 32, 4 }, { 4, 0, 64, 4 }, { 0, -4, 64, 4 }, { -4, -4, 66, 4 } };
		for (int[] a : trees) {
			assertEquals(-1, FarAsks.reach(true, a[0], a[1], a[2], a[3]), "trees " + a[2] + "x" + a[2] + " at " + a[3] + " from " + a[0] + ", " + a[1]);
		}
	}

	@Test
	void distanceIsToTheTilesNearestEdgeAlongXOrZ() {
		// A tile of 34 columns 8 apart from (-8, -8) covers -8 to 264 each way.
		assertEquals(0, FarAsks.distance(-8, -8, 34, 8, 100, 100));
		assertEquals(0, FarAsks.distance(-8, -8, 34, 8, 264, -8));
		assertEquals(36, FarAsks.distance(-8, -8, 34, 8, 300, 0));
		assertEquals(1008, FarAsks.distance(-8, -8, 34, 8, -16, -1016));
		assertEquals(1008, FarAsks.distance(-8, -8, 34, 8, 1272, 1000));
	}
}
