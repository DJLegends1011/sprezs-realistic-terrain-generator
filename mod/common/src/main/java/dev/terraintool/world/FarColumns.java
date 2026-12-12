package dev.terraintool.world;

/**
 * The ground seen from afar, as the generator gives it (Far View's API has the same record, but SRTG
 * runs without that mod too, so it keeps its own): n x n columns, {@link #INTS} ints each (row by
 * row, x fastest), and their runs, 3 ints each (y from, y to, a state), which a
 * column numbers from {@link #RUNS_FROM} ({@link #RUNS} of them). A column stands for the stride
 * blocks across it and is read at its middle. States are numbered as the source numbers them
 * (the generator), biomes too (the generator); -1 is none.
 * <p>
 * The runs are the blocks over the ground a column holds besides its top (trees, buildings), bottom
 * up: given at a block a column (stride 1), where the far view draws every block; then no crown is
 * given, its trees' blocks are runs. At wider strides there are none, and a tree is its crown over
 * the columns it covers (and its trunk in the column it stands in).
 */
public record FarColumns(int[] columns, int[] runs) {
	/** How many ints a column takes. */
	public static final int INTS = 16;

	/** The ground's top: the blocks below this y are solid. */
	public static final int GROUND = 0;
	/** A partial block lying on the ground (snow, a layer), or -1. */
	public static final int CAP = 1;
	/** The water's top (the blocks below it and over the ground are water), or {@link Integer#MIN_VALUE} for none. */
	public static final int WATER = 2;
	/** 1 if the water is frozen over, else 0. */
	public static final int ICE = 3;
	/** The ground's top block, the soil under it, and the rock a cliff shows. */
	public static final int SURFACE = 4, SOIL = 5, ROCK = 6;
	/** How many blocks deep the soil is under the top block. */
	public static final int SOIL_DEPTH = 7;
	/** The biome. */
	public static final int BIOME = 8;
	/** The trees' crown over the column: its bottom and top y ({@link Integer#MIN_VALUE} for none), and its foliage. */
	public static final int CROWN_BOTTOM = 9, CROWN_TOP = 10, FOLIAGE = 11;
	/** In the column a tree stands in: its trunk's state (else -1) and its foot's y. */
	public static final int TRUNK = 12, TRUNK_FOOT = 13;
	/** The column's first run (counted in runs, not ints) and how many it has. */
	public static final int RUNS_FROM = 14, RUNS = 15;
}
