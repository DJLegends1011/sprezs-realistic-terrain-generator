package net.sprezmods.farview.source;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.IntPredicate;

import net.sprezmods.farview.api.FarColumns;
import org.junit.jupiter.api.Test;

/**
 * A chunk counts as changed when a few of its columns are built on. A wall or a house over the
 * border between two chunks may leave only a column or two in the second: beside a changed chunk
 * those must count, or the build is cut off at the border; on its own, a column or two must not.
 */
class EditedCompareTest {
	private static final int W = FarColumns.INTS, NONE = Integer.MIN_VALUE;
	private static final IntPredicate NO_TREES = s -> false, SOLID = s -> s >= 0;

	/** A chunk's columns of flat ground at 64, nothing standing on it. */
	private static int[] flat() {
		int[] c = new int[256 * W];
		for (int k = 0; k < 256; k++) {
			int o = k * W;
			c[o + FarColumns.GROUND] = 64;
			c[o + FarColumns.CAP] = -1;
			c[o + FarColumns.WATER] = NONE;
			c[o + FarColumns.SURFACE] = 1;
			c[o + FarColumns.SOIL] = 2;
			c[o + FarColumns.ROCK] = 3;
			c[o + FarColumns.CROWN_BOTTOM] = NONE;
			c[o + FarColumns.CROWN_TOP] = NONE;
			c[o + FarColumns.FOLIAGE] = -1;
			c[o + FarColumns.TRUNK] = -1;
			c[o + FarColumns.TRUNK_FOOT] = NONE;
		}
		return c;
	}

	@Test
	void theEndOfAWallCountsOnlyBesideAChangedChunk() {
		int[] c = flat();
		for (int x = 0; x < 2; x++) {
			c[x * W + FarColumns.GROUND] = 134;
			c[x * W + FarColumns.SURFACE] = 10;
		}
		FarColumns gen = new FarColumns(flat(), new int[0]);
		int[] counts = EditedColumns.compare(new EditedColumns.Edit(c, new int[0]), gen, true, NO_TREES, SOLID);
		assertArrayEquals(new int[] { 2, 0, 0 }, counts);
		assertFalse(EditedColumns.differs(counts, EditedColumns.RAISED), "two columns on their own");
		assertTrue(EditedColumns.differs(counts, EditedColumns.RAISED_BESIDE), "two columns beside a changed chunk");
	}

	@Test
	void aChunkAsGeneratedIsNotChangedEvenBesideAChangedOne() {
		FarColumns gen = new FarColumns(flat(), new int[0]);
		int[] counts = EditedColumns.compare(new EditedColumns.Edit(flat(), new int[0]), gen, true, NO_TREES, SOLID);
		assertFalse(EditedColumns.differs(counts, EditedColumns.RAISED_BESIDE));
	}
}
