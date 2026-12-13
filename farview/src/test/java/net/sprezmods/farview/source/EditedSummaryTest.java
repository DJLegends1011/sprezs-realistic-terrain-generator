package net.sprezmods.farview.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.IntPredicate;

import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.sprezmods.farview.api.FarColumns;
import net.sprezmods.farview.api.FarSource;
import org.junit.jupiter.api.Test;

/**
 * Past the band's 16-block columns a far column stands for whole chunks, and a changed chunk is
 * drawn there from its summary. A tower must still raise that column, by its own height over its
 * own ground, in its colours; a pole must not, nor a house hidden under the trees.
 */
class EditedSummaryTest {
	private static final int W = FarColumns.INTS, NONE = Integer.MIN_VALUE;
	/** States by number: grass, dirt, stone, and the builds' red, yellow and planks. */
	private static final int GRASS = 1, DIRT = 2, STONE = 3, RED = 10, YELLOW = 11, PLANKS = 12;
	private static final IntPredicate NO_TREES = s -> false, SOLID = s -> s >= 0;

	/** A chunk's (or a tile's) n x n columns of flat ground, its top at ground, nothing standing on it. */
	private static int[] flat(int n, int ground) {
		int[] c = new int[n * n * W];
		for (int k = 0; k < n * n; k++) {
			int o = k * W;
			c[o + FarColumns.GROUND] = ground;
			c[o + FarColumns.CAP] = -1;
			c[o + FarColumns.WATER] = NONE;
			c[o + FarColumns.SURFACE] = GRASS;
			c[o + FarColumns.SOIL] = DIRT;
			c[o + FarColumns.ROCK] = STONE;
			c[o + FarColumns.SOIL_DEPTH] = 3;
			c[o + FarColumns.BIOME] = 0;
			c[o + FarColumns.CROWN_BOTTOM] = NONE;
			c[o + FarColumns.CROWN_TOP] = NONE;
			c[o + FarColumns.FOLIAGE] = -1;
			c[o + FarColumns.TRUNK] = -1;
			c[o + FarColumns.TRUNK_FOOT] = NONE;
		}
		return c;
	}

	/** Column (x, z) of a chunk's columns made solid up to top, of one state (a tower: ground to the columns). */
	private static void solid(int[] c, int x, int z, int top, int state) {
		int o = (z * 16 + x) * W;
		c[o + FarColumns.GROUND] = top;
		c[o + FarColumns.SURFACE] = state;
		c[o + FarColumns.SOIL] = state;
		c[o + FarColumns.ROCK] = state;
		c[o + FarColumns.SOIL_DEPTH] = 8;
	}

	private static EditedColumns.Summary summary(int[] columns) {
		FarColumns gen = new FarColumns(flat(16, 64), new int[0]);
		return EditedColumns.summary(new EditedColumns.Edit(columns, new int[0]), gen, NO_TREES, SOLID, null);
	}

	@Test
	void aTowerIsSummedUpAsItsTopOverItsGroundInItsColour() {
		int[] c = flat(16, 64);
		for (int z = 4; z < 9; z++) {
			for (int x = 4; x < 9; x++) {
				solid(c, x, z, 124, RED);
			}
		}
		EditedColumns.Summary s = summary(c);
		assertEquals(124, s.top());
		assertEquals(64, s.ground());
		assertEquals(25, s.cover());
		assertEquals(60, s.height());
		assertEquals(RED, s.topState());
		assertEquals(RED, s.sideState());
	}

	@Test
	void aPoleBesideAHutDoesNotStandForTheChunk() {
		int[] c = flat(16, 64);
		for (int z = 0; z < 2; z++) {
			for (int x = 0; x < 2; x++) {
				solid(c, x, z, 70, PLANKS);
			}
		}
		solid(c, 10, 10, 134, YELLOW);
		EditedColumns.Summary s = summary(c);
		assertEquals(5, s.cover());
		assertEquals(70, s.top(), "the hut's top, which four columns reach, not the pole's");
		assertEquals(PLANKS, s.topState());
	}

	@Test
	void aLonePoleRaisesNothing() {
		int[] c = flat(16, 64);
		solid(c, 7, 7, 94, YELLOW);
		solid(c, 9, 9, 66, PLANKS);
		EditedColumns.Summary s = summary(c);
		assertEquals(2, s.cover());
		assertEquals(0, s.height(), "fewer than four columns raised: nothing a column that wide would show");
	}

	@Test
	void aChunkOnlyDugHasNothingToRaise() {
		int[] c = flat(16, 64);
		for (int k = 0; k < 256; k++) {
			c[k * W + FarColumns.GROUND] = 50;
		}
		EditedColumns.Summary s = summary(c);
		assertEquals(0, s.cover());
		assertEquals(0, s.height());
	}

	@Test
	void withoutTheGeneratorAChunkIsMeasuredFromItsOwnMiddlingGround() {
		int[] c = flat(16, 64);
		for (int z = 4; z < 9; z++) {
			for (int x = 4; x < 9; x++) {
				solid(c, x, z, 124, RED);
			}
		}
		EditedColumns.Summary s = EditedColumns.summary(new EditedColumns.Edit(c, new int[0]), null, NO_TREES, SOLID, null);
		assertEquals(60, s.height());
		assertEquals(25, s.cover());
	}

	@Test
	void theIndexFindsChunksOnEitherSideOfTheOrigin() {
		EditedIndex index = new EditedIndex();
		EditedColumns.Summary s = new EditedColumns.Summary(100, 64, 9, RED, RED);
		assertFalse(index.any(-1000, -1000, 1000, 1000));
		index.put(-1, -9, s);
		assertSame(s, index.get(-1, -9));
		assertNull(index.get(-1, -8));
		assertTrue(index.any(-16, -144, 0, -128), "the chunk's own blocks");
		assertFalse(index.any(0, -144, 16, -128), "the chunk east of it");
		assertTrue(index.any(-100_000, -100_000, 100_000, 100_000), "a stretch wider than the cells held");
		index.put(-1, -9, null);
		assertTrue(index.isEmpty());
		assertFalse(index.any(-1000, -1000, 1000, 1000));
	}

	/** A source of flat ground at y, its crowns (if any) up to crownTop, n x n columns at any stride. */
	private record Flat(int y, int crownTop) implements FarSource {
		@Override
		public FarColumns lod(int x0, int z0, int n, int stride) {
			int[] c = flat(n, y);
			if (crownTop != NONE) {
				for (int k = 0; k < n * n; k++) {
					c[k * W + FarColumns.CROWN_BOTTOM] = y + 4;
					c[k * W + FarColumns.CROWN_TOP] = crownTop;
					c[k * W + FarColumns.FOLIAGE] = 20;
				}
			}
			return new FarColumns(c, new int[0]);
		}

		@Override
		public int[] trees(int x0, int z0, int n, int stride) {
			return new int[0];
		}

		@Override
		public BlockState state(int i) {
			return null;
		}

		@Override
		public int stateCount() {
			return 100;
		}

		@Override
		public Biome biome(int i) {
			return null;
		}

		@Override
		public String describe() {
			return "flat ground";
		}
	}

	/** Changed chunks of which only the summaries are known. */
	private record Summaries(EditedIndex index) implements EditedSource.Edits {
		@Override
		public boolean isEmpty() {
			return index.isEmpty();
		}

		@Override
		public EditedColumns.Edit get(int cx, int cz) {
			return null;
		}

		@Override
		public Long changed() {
			return null;
		}
	}

	@Test
	void aWideColumnIsRaisedByTheBuildsHeightOverItsOwnGround() {
		EditedIndex index = new EditedIndex();
		// A house 8 tall on a hill at 100, in the second chunk of the column the 64-block column at
		// x 64 stands for; the column's middle is down in the valley at 60.
		index.put(5, 1, new EditedColumns.Summary(108, 100, 30, PLANKS, PLANKS));
		index.put(6, 2, new EditedColumns.Summary(80, 70, 4, RED, YELLOW));
		FarColumns c = new EditedSource(new Flat(60, NONE), new Summaries(index)).lod(0, 0, 4, 64);
		int o = (0 * 4 + 1) * W;
		assertEquals(70, c.columns()[o + FarColumns.GROUND], "raised by the taller build's 10, not to the hill's top");
		assertEquals(PLANKS, c.columns()[o + FarColumns.SURFACE], "topped as the build that stands most there");
		assertEquals(PLANKS, c.columns()[o + FarColumns.ROCK]);
		assertEquals(60, c.columns()[FarColumns.GROUND], "the column beside it as generated");
	}

	@Test
	void aBuildUnderTheTreesLeavesAWideColumnAsGenerated() {
		EditedIndex index = new EditedIndex();
		index.put(0, 0, new EditedColumns.Summary(72, 64, 40, PLANKS, PLANKS));
		index.put(4, 0, new EditedColumns.Summary(134, 64, 25, RED, RED));
		FarColumns c = new EditedSource(new Flat(64, 99), new Summaries(index)).lod(0, 0, 2, 64);
		assertEquals(64, c.columns()[FarColumns.GROUND], "a house under crowns 35 high");
		assertEquals(99, c.columns()[FarColumns.CROWN_TOP]);
		assertEquals(134, c.columns()[W + FarColumns.GROUND], "a tower over them");
		assertEquals(NONE, c.columns()[W + FarColumns.CROWN_TOP]);
	}
}
