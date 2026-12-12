package net.sprezmods.farview;

/**
 * The tiles the far view asks its source for (FarSource.lod and trees), by shape, and how far from
 * the camera it asks for each: what a server streaming the far land (StreamServer) takes from a
 * player. The levels (FarSampler.sample), the band's rings (FarBand.fetch and fetchStrided) and the
 * trees (FarTrees.fetch) each ask for tiles of one size, at strides of their own, with corners on a
 * grid of that stride, and only for the tiles their windows hold round the camera. A tile of
 * another shape, or farther out, is none a far view asks for: a server sampling it would work for
 * nobody, and keep it on disk.
 * <p>
 * Every setting a player can choose is allowed for, and FarBand's -Dsprezfarview.stridedFrom up to
 * 4. Each part's own numbers are read from it where they are visible here; FarAsksTest runs the
 * parts themselves and checks that every tile they ask for is one this allows. A change to the
 * tiles a part asks for needs this changed with it, and a new FarPayloads.PROTOCOL: a server
 * speaking the old one would refuse the new tiles.
 */
public final class FarAsks {
	/**
	 * The most blocks apart the levels' samples are: the innermost level's spacing at the largest
	 * render distance a server allows (32 chunks: 8 blocks, FarView.start), doubled for each level
	 * out to the most there are.
	 */
	static final int MOST_LEVEL_STRIDE = 8 << (FarRenderer.MAX_LEVELS - 1);
	/**
	 * The farthest the trees are asked for (blocks): past the tuning screen's farthest (6144). A
	 * player who sets them farther (-Dsprezfarview.trees) has none past this from a server.
	 */
	static final int MOST_TREES = 8192;
	/**
	 * A group of the band's tiles planned a block a column at once (FarBand.fetch): blocks a side
	 * (four tiles at a block a column, or two at two), and the columns round it (a chunk).
	 */
	static final int GROUP_BLOCKS = 4 * FarBand.TILE, GROUP_BORDER = 16;

	private FarAsks() {
	}

	/**
	 * How far from the camera the far view asks for a tile like this at the most (blocks, along x or
	 * z, to the tile's nearest edge: {@link #distance}), or -1 if it never asks for one like it: of
	 * trees or of columns, n by n of them stride blocks apart from (x0, z0).
	 */
	public static int reach(boolean trees, int x0, int z0, int n, int stride) {
		if (stride < 1 || Integer.bitCount(stride) != 1) {
			return -1;
		}
		if (trees) {
			// A square's trees, from its corner (FarTrees.fetch).
			boolean square = n == FarTrees.TILE / FarTrees.STRIDE && stride == FarTrees.STRIDE && on(x0, z0, 0, FarTrees.TILE);
			return square ? MOST_TREES : -1;
		}
		// A level's tile, with a sample round it (FarSampler.sample): the window holds tiles out to
		// half its width from the camera.
		if (n == FarSampler.T + 2 && stride >= 2 && stride <= MOST_LEVEL_STRIDE && on(x0, z0, stride, FarSampler.T * stride)) {
			return FarSampler.TILES / 2 * FarSampler.T * stride;
		}
		// A ring's tile sampled stride blocks apart, with a column round it (FarBand.fetchStrided).
		if (n == FarBand.TILE + 2 && stride <= FarRings.MAX_SCALE && on(x0, z0, stride, FarBand.TILE * stride)) {
			return ringReach(stride);
		}
		// A group of a ring's tiles planned a block a column (FarBand.fetch): the finest ring's, or the
		// next one's.
		if (n == GROUP_BLOCKS + 2 * GROUP_BORDER && stride == 1 && on(x0, z0, GROUP_BORDER, GROUP_BLOCKS)) {
			return ringReach(2);
		}
		return -1;
	}

	/**
	 * How far (x, z) is from the n by n tile stride blocks apart from (x0, z0), as {@link #reach}
	 * measures it: blocks along x or z, whichever is more, to its nearest edge (0 within it).
	 */
	public static double distance(int x0, int z0, int n, int stride, double x, double z) {
		double span = (double) n * stride;
		double dx = Math.max(0, Math.max(x0 - x, x - (x0 + span))), dz = Math.max(0, Math.max(z0 - z, z - (z0 + span)));
		return Math.max(dx, dz);
	}

	/**
	 * How far a ring of scale blocks a column reaches at the most (blocks): FarRings keeps its window
	 * to FarBand.MAX_SIDE tiles a side, and it asks for no tile past its outer edge.
	 */
	private static int ringReach(int scale) {
		return (FarBand.MAX_SIDE - 4) / 2 * FarBand.TILE * scale;
	}

	/** Whether (x0, z0) lies border blocks short of a corner of a grid of squares span blocks a side. */
	private static boolean on(int x0, int z0, int border, int span) {
		return Math.floorMod((long) x0 + border, span) == 0 && Math.floorMod((long) z0 + border, span) == 0;
	}
}
