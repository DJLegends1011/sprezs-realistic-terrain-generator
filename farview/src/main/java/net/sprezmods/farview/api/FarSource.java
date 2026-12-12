package net.sprezmods.farview.api;

import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Where the far view's ground comes from: a world's own generator, read far past the chunks the
 * game has made. A mod whose world it is offers one ({@link FarSourceProvider}); else, in a world the
 * game makes with its own noise (a vanilla world), the far view reads that noise itself. The ground
 * comes as columns ({@link FarColumns}) and the trees as {@link #TREE_INTS} ints each, their states
 * and biomes by number. Called from the far view's threads, several at once.
 */
public interface FarSource {
	/**
	 * Ints a tree takes in {@link #trees}: x, y, z (its foot), its height, crown base and crown
	 * radius (tenths of a block), its form (0 broadleaf, 1 conifer, 2 cactus, 3 palm, 4 mangrove),
	 * its foliage's and its wood's states, and 1 if it stands dead (else 0).
	 */
	int TREE_INTS = 10;

	/** n x n columns from block (x0, z0), each stride blocks across (see {@link FarColumns}). */
	FarColumns lod(int x0, int z0, int n, int stride);

	/**
	 * The trees standing in the square of n x n samples a stride apart from block (x0, z0), as the
	 * game would grow them there (their ground read at the stride), {@link #TREE_INTS} ints each.
	 */
	int[] trees(int x0, int z0, int n, int stride);

	/** The block state numbered i in the columns and the trees. */
	BlockState state(int i);

	/** How many states they may number (0 to this, less one). */
	int stateCount();

	/** The biome numbered i in the columns (the first for an unknown one). */
	Biome biome(int i);

	/** A short name for the log. */
	String describe();
}
