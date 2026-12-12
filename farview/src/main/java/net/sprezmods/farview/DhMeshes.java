package net.sprezmods.farview;

import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import org.lwjgl.opengl.GL20C;

/**
 * The far view's meshes for a shader pack (DhMesh), each tile's in a run of one buffer (DhBuffer),
 * and which of them are drawn a frame: the band's rings' tiles held, each in parts, the ground's tiles
 * each in sub-squares, those finer ground covers left out (a ring's parts under a finer ring's
 * tiles, a level's under the level inside it, any under the band's tiles, all under the game's own
 * chunks), and the trees' squares likewise by the band's tiles. On the render thread. (Its edges
 * are hard: the pack's own programs draw them, and can't blend them a pixel at a time.)
 */
final class DhMeshes implements AutoCloseable {
	/** Where every mesh's quads are kept. */
	private final DhBuffer buffer;
	private final FarColors colors;
	/** How many levels of ground there are (FarSampler's). */
	private final int levels;
	/** How far from the camera the trees stand as things of their own (blocks; 0 with none). */
	private float treeRadius;

	/** The band's rings, finest first. */
	private Ring[] rings = new Ring[0];
	// The ground: per level and slot, the tile sampled there (kept to mesh its neighbours' edges), its run and quads, and its sub-squares' ranges.
	private final FarSampler.Tile[][] samples;
	// Two meshes a tile (CROWNED, BARE): with its crowns, and bare for the trees to stand on.
	private static final int CROWNED = 0, BARE = 1;
	/** Per mesh (CROWNED, BARE), level and slot: its run's place in the buffer (-1 for none), and its quads. */
	private final int[][][] groundStart, groundQuads;
	/** Per mesh, level and slot: its sub-squares' ranges, ground and water (DhMesh.Terrain's; null at first). */
	private final int[][][][] groundRanges, waterRanges;
	/** The meshes each tile was made with (needs), and where remesh looks next. */
	private final int[][] meshedNeeds;
	private int remeshAt;
	// The trees: per slot, the square meshed there, its run and quads, and its sub-squares' ranges.
	private int treeSide;
	/** Per slot: the square meshed there (Integer.MIN_VALUE for none), its run's place (-1: none), its quads. */
	private int[] treeX, treeZ, treeStart, treeQuads;
	/** Per slot: its sub-squares' ranges (DhMesh.Trees'; null until meshed). */
	private int[][] treeRanges;
	/** For the far view's development: which parts are drawn (1 the band, 2 the ground, 4 the trees). */
	private static final int PARTS = Integer.getInteger("sprezfarview.debugParts", 7);
	/** How many band tiles, ground tiles and squares of trees have been meshed so far (for the log). */
	private int bandTiles, groundTiles, treeSquares;

	/** A ring of the band: per slot, the tile meshed there, its run, its solid and water quads, and its parts' ranges. */
	private static final class Ring {
		/** The ring, and its window's slots a side. */
		final FarBand band;
		final int side;
		/**
		 * Per slot: the tile meshed there (x, z; Integer.MIN_VALUE for none), its run's place in the
		 * buffer (-1 for none: nothing to draw, or no room), and how many of its quads are solid and
		 * how many water.
		 */
		final int[] x, z, start, solid, water;
		/** Per slot: its parts' ranges (DhMesh.Band's; null until a tile there has a run). */
		final int[][] ranges;
		/** Its slots in view this frame, and how far each is (for drawing nearest first). */
		final int[] order;
		final double[] distance;

		/** For a ring's window, no tile meshed yet. */
		Ring(FarBand band) {
			this.band = band;
			side = band.side;
			x = filled(band.slots, Integer.MIN_VALUE);
			z = filled(band.slots, Integer.MIN_VALUE);
			start = filled(band.slots, -1);
			solid = new int[band.slots];
			water = new int[band.slots];
			ranges = new int[band.slots][];
			order = new int[band.slots];
			distance = new double[band.slots];
		}

		/** Whether it draws its tile (tx, tz). */
		boolean drawn(int tx, int tz) {
			int slot = Math.floorMod(tz, side) * side + Math.floorMod(tx, side);
			return band.ready[slot] && x[slot] == tx && z[slot] == tz && start[slot] >= 0;
		}
	}

	/**
	 * For the far view as laid out: its levels of ground, the band's rings and the trees (null for
	 * no band, or no trees), with room for most quads at most. Nothing is meshed yet.
	 */
	DhMeshes(FarColors colors, int levels, FarRings band, FarTrees trees, int most) {
		this.colors = colors;
		this.levels = levels;
		buffer = new DhBuffer(most);
		makeBand(band);
		samples = new FarSampler.Tile[levels][FarSampler.SLOTS];
		groundStart = new int[2][levels][FarSampler.SLOTS];
		groundQuads = new int[2][levels][FarSampler.SLOTS];
		groundRanges = new int[2][levels][FarSampler.SLOTS][];
		waterRanges = new int[2][levels][FarSampler.SLOTS][];
		meshedNeeds = new int[levels][FarSampler.SLOTS];
		for (int[][] v : groundStart) {
			for (int[] s : v) {
				java.util.Arrays.fill(s, -1);
			}
		}
		makeTrees(trees);
	}

	/** A Ring for each of the band's rings (none for no band), nothing meshed in them. */
	private void makeBand(FarRings band) {
		rings = new Ring[band == null ? 0 : band.rings.length];
		for (int r = 0; r < rings.length; r++) {
			rings[r] = new Ring(band.rings[r]);
		}
	}

	/** The trees' slots for their window, and their reach (one slot and none for no trees), nothing meshed. */
	private void makeTrees(FarTrees trees) {
		treeSide = trees == null ? 1 : trees.side;
		treeRadius = trees == null ? 0 : trees.radius;
		int treeSlots = treeSide * treeSide;
		treeX = filled(treeSlots, Integer.MIN_VALUE);
		treeZ = filled(treeSlots, Integer.MIN_VALUE);
		treeStart = filled(treeSlots, -1);
		treeQuads = new int[treeSlots];
		treeRanges = new int[treeSlots][];
	}

	/** The band made anew (its reach changed): its tiles' quads let go, none held until they come again. */
	void resetBand(FarRings band) {
		for (Ring ring : rings) {
			for (int slot = 0; slot < ring.start.length; slot++) {
				buffer.free(ring.start[slot], ring.solid[slot] + ring.water[slot]);
			}
		}
		makeBand(band);
	}

	/** The trees made anew (their reach changed): their quads let go, none held until they come again. */
	void resetTrees(FarTrees trees) {
		for (int slot = 0; slot < treeStart.length; slot++) {
			buffer.free(treeStart[slot], treeQuads[slot]);
		}
		makeTrees(trees);
	}

	private static int[] filled(int n, int value) {
		int[] a = new int[n];
		java.util.Arrays.fill(a, value);
		return a;
	}

	/** Bytes the meshes' buffers take (the pages in use, full or not). */
	long bytes() {
		return buffer.bytes();
	}

	/** Quads held, all meshes. */
	long quadsHeld() {
		return buffer.held;
	}

	/** A band tile as made (its quads made with it, on the far view's threads). */
	void band(FarRings.Made made) {
		Ring ring = null;
		for (Ring r : rings) {
			if (r.band == made.ring()) {
				ring = r;
			}
		}
		if (ring == null) {
			return;
		}
		FarBand.Tile t = made.tile();
		int slot = Math.floorMod(t.tz(), ring.side) * ring.side + Math.floorMod(t.tx(), ring.side);
		buffer.free(ring.start[slot], ring.solid[slot] + ring.water[slot]);
		ring.start[slot] = -1;
		ring.solid[slot] = 0;
		ring.water[slot] = 0;
		DhMesh.Band dh = t.dh();
		if (dh == null) {
			return;
		}
		int start = buffer.put(dh.quads(), 0, dh.solid() + dh.water());
		if (++bandTiles % 500 == 0) {
			org.slf4j.LoggerFactory.getLogger("sprezfarview").info("Far view: shader meshes: {} band tiles, {} ground tiles, {} tree squares made; {} quads held ({} MB of room)", bandTiles, groundTiles,
					treeSquares, buffer.held, buffer.bytes() >> 20);
		}
		ring.x[slot] = t.tx();
		ring.z[slot] = t.tz();
		if (start >= 0) {
			ring.start[slot] = start;
			ring.solid[slot] = dh.solid();
			ring.water[slot] = dh.water();
			ring.ranges[slot] = dh.ranges();
		}
	}

	/** A ground tile as sampled: meshed, and its neighbours west and north of it again (their cells reach into it). */
	void ground(FarSampler.Tile t, FarSampler sampler) {
		int l = t.level(), slot = slot(t.tx(), t.tz());
		samples[l][slot] = t;
		groundTiles++;
		mesh(l, t.tx(), t.tz(), sampler);
		mesh(l, t.tx() - 1, t.tz(), sampler);
		mesh(l, t.tx(), t.tz() - 1, sampler);
		mesh(l, t.tx() - 1, t.tz() - 1, sampler);
	}

	/** The slot a level keeps tile (tx, tz) in (FarSampler's: its coordinates modulo its tiles a side). */
	private static int slot(int tx, int tz) {
		return Math.floorMod(tz, FarSampler.TILES) * FarSampler.TILES + Math.floorMod(tx, FarSampler.TILES);
	}

	/** The tile level l holds at (tx, tz), or null. */
	private FarSampler.Tile held(int l, int tx, int tz) {
		FarSampler.Tile t = samples[l][slot(tx, tz)];
		return t != null && t.tx() == tx && t.tz() == tz ? t : null;
	}

	/**
	 * Meshes level l's tile (tx, tz) anew, if it is held: its old quads let go, then the meshes it
	 * needs now made (needs), its cells reaching into the tiles east and south of it that are held.
	 */
	private void mesh(int l, int tx, int tz, FarSampler sampler) {
		FarSampler.Tile t = held(l, tx, tz);
		if (t == null) {
			return;
		}
		int slot = slot(tx, tz), needs = needs(sampler, l);
		meshedNeeds[l][slot] = needs;
		for (int v = CROWNED; v <= BARE; v++) {
			buffer.free(groundStart[v][l][slot], groundQuads[v][l][slot]);
			groundStart[v][l][slot] = -1;
			groundQuads[v][l][slot] = 0;
			if ((needs & 1 << v) == 0) {
				continue;
			}
			DhMesh.Terrain mesh = DhMesh.terrain(t, held(l, tx + 1, tz), held(l, tx, tz + 1), held(l, tx + 1, tz + 1), sampler.spacing(l), v == CROWNED, colors);
			int quads = mesh.quads().length / DhMesh.QUAD_INTS;
			int start = buffer.put(mesh.quads(), 0, quads);
			if (start >= 0) {
				groundStart[v][l][slot] = start;
				groundQuads[v][l][slot] = quads;
				groundRanges[v][l][slot] = mesh.ground();
				waterRanges[v][l][slot] = mesh.water();
			}
		}
	}

	/** A square of trees as fetched: whole trees near, crowns alone from afar. */
	void trees(FarTrees.Tile t, Vec3 cam) {
		int slot = Math.floorMod(t.tz(), treeSide) * treeSide + Math.floorMod(t.tx(), treeSide);
		buffer.free(treeStart[slot], treeQuads[slot]);
		treeStart[slot] = -1;
		treeQuads[slot] = 0;
		double cx = (t.tx() + 0.5) * FarTrees.TILE - cam.x, cz = (t.tz() + 0.5) * FarTrees.TILE - cam.z;
		DhMesh.Trees mesh = DhMesh.trees(t, Math.hypot(cx, cz) > 1024);
		treeSquares++;
		int quads = mesh.quads().length / DhMesh.QUAD_INTS;
		int start = buffer.put(mesh.quads(), 0, quads);
		treeX[slot] = t.tx();
		treeZ[slot] = t.tz();
		if (start >= 0) {
			treeStart[slot] = start;
			treeQuads[slot] = quads;
			treeRanges[slot] = mesh.ranges();
		}
	}

	/** Whether level l draws its tile (tx, tz). */
	private boolean groundDrawn(FarSampler sampler, int l, int tx, int tz) {
		int slot = slot(tx, tz);
		return (sampler.ready[l] >> slot & 1) != 0 && sampler.wantedX(l, slot % FarSampler.TILES) == tx && sampler.wantedZ(l, slot / FarSampler.TILES) == tz
				&& held(l, tx, tz) != null && (groundStart[CROWNED][l][slot] >= 0 || groundStart[BARE][l][slot] >= 0);
	}

	/**
	 * Whether a square of level l's ground (from (x0, z0), size blocks a side) is covered by finer
	 * ground: the level inside's tile there, the band's tiles, or the game's own chunks.
	 */
	private boolean covered(FarView.Frame f, int l, int x0, int z0, int size) {
		double dx = Math.max(Math.abs(x0 - f.cam().x), Math.abs(x0 + size - f.cam().x)), dz = Math.max(Math.abs(z0 - f.cam().z), Math.abs(z0 + size - f.cam().z));
		if (Math.hypot(dx, dz) < f.own() - 16 || gameDrawsAll(f, x0, z0, size)) {
			return true;
		}
		if (l == 0) {
			return bandCoversAll(0, rings.length, f, x0, z0, size);
		}
		int span = FarSampler.T * f.sampler().spacing(l - 1);
		if (groundDrawn(f.sampler(), l - 1, Math.floorDiv(x0, span), Math.floorDiv(z0, span))) {
			return true;
		}
		// Under the band (its rings reach past the innermost levels): the pack can't keep the
		// coarser ground out of it a pixel at a time as the far view's own shaders do, and where
		// its smoothed cliffs stand above the band's they showed through.
		return bandCoversAll(0, rings.length, f, x0, z0, size);
	}

	/** Whether the game draws every chunk over the square (x0, z0, size blocks a side) itself (its mask). */
	private static boolean gameDrawsAll(FarView.Frame f, int x0, int z0, int size) {
		int cx0 = Math.floorDiv(x0, 16), cz0 = Math.floorDiv(z0, 16), cx1 = Math.floorDiv(x0 + size - 1, 16), cz1 = Math.floorDiv(z0 + size - 1, 16);
		if (cx0 < f.maskX() || cz0 < f.maskZ() || cx1 >= f.maskX() + f.maskSide() || cz1 >= f.maskZ() + f.maskSide()) {
			return false;
		}
		for (int cz = cz0; cz <= cz1; cz++) {
			for (int cx = cx0; cx <= cx1; cx++) {
				if (!f.gameDraws(cx, cz)) {
					return false;
				}
			}
		}
		return true;
	}

	/**
	 * Whether one of the band's rings from first to below (not it) draws every tile over the square
	 * (x0, z0, size blocks a side); those with tiles much smaller than it aren't asked.
	 */
	private boolean bandCoversAll(int first, int below, FarView.Frame f, int x0, int z0, int size) {
		double near = Math.hypot(Math.max(0, Math.max(x0 - f.cam().x, f.cam().x - x0 - size)), Math.max(0, Math.max(z0 - f.cam().z, f.cam().z - z0 - size)));
		for (int r = Math.max(0, first); r < below; r++) {
			Ring ring = rings[r];
			int tb = ring.band.tileBlocks;
			if (near > ring.band.outer + tb || size > 2 * tb) {
				continue;
			}
			boolean all = true;
			for (int bz = Math.floorDiv(z0, tb); all && bz <= Math.floorDiv(z0 + size - 1, tb); bz++) {
				for (int bx = Math.floorDiv(x0, tb); bx <= Math.floorDiv(x0 + size - 1, tb); bx++) {
					if (!ring.drawn(bx, bz)) {
						all = false;
						break;
					}
				}
			}
			if (all) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether a box (its corners from the camera, and 4 blocks more each way) lies within the view's
	 * sides, top and bottom. Its near and far planes aren't asked: they are the world's, and the
	 * far terrain is drawn with its own (IrisFar).
	 */
	private static boolean seen(FrustumIntersection view, double x0, double y0, double z0, double x1, double y1, double z1) {
		int r = view.intersectAab((float) x0 - 4, (float) y0 - 4, (float) z0 - 4, (float) x1 + 4, (float) y1 + 4, (float) z1 + 4,
				FrustumIntersection.PLANE_MASK_NX | FrustumIntersection.PLANE_MASK_PX | FrustumIntersection.PLANE_MASK_NY | FrustumIntersection.PLANE_MASK_PY);
		return r == FrustumIntersection.INSIDE || r == FrustumIntersection.INTERSECT;
	}

	/**
	 * Sets the program's model offset for a mesh whose origin is (x, y, z): the origin from the
	 * camera, less the room its places keep before it (DhMesh.PAD).
	 */
	private static void offset(int uniform, double x, double y, double z, Vec3 cam) {
		GL20C.glUniform3f(uniform, (float) (x - DhMesh.PAD - cam.x), (float) (y - cam.y), (float) (z - DhMesh.PAD - cam.z));
	}

	/** Draws what is to be drawn this frame: the solid meshes, or the water's, each from its origin (the program's modelOffset). */
	void draw(boolean water, int offsetUniform, FarView.Frame f) {
		Vec3 cam = f.cam();
		buffer.bind();
		// The band, ring by ring and nearest first (the depth test turns away what its tiles hide).
		if ((PARTS & 1) != 0) {
			for (int r = 0; r < rings.length; r++) {
				drawRing(r, water, offsetUniform, f);
			}
		}
		if (!water) {
			drawTrees(offsetUniform, f);
		}
		// The ground, level by level: each sub-square as it is meshed with its crowns, or bare
		// where the trees stand (wholly within their reach).
		FarSampler sampler = f.sampler();
		for (int l = 0; l < ((PARTS & 2) != 0 ? levels : 0); l++) {
			int s = sampler.spacing(l), span = FarSampler.T * s, sub = span / DhMesh.SUBS;
			for (int slot = 0; slot < FarSampler.SLOTS; slot++) {
				FarSampler.Tile t = samples[l][slot];
				if (t == null || !groundDrawn(sampler, l, t.tx(), t.tz())) {
					continue;
				}
				int x0 = t.tx() * span, z0 = t.tz() * span;
				if (!seen(f.view(), x0 - cam.x, -64 - cam.y, z0 - cam.z, x0 + span + s - cam.x, 1024 - cam.y, z0 + span + s - cam.z)) {
					continue;
				}
				int runFirst = -1, runCount = 0, runVariant = -1;
				boolean placed = false;
				for (int k = 0; k < DhMesh.SUBS * DhMesh.SUBS; k++) {
					int sx = x0 + (k % DhMesh.SUBS) * sub, sz = z0 + (k / DhMesh.SUBS) * sub;
					// The water's the same either way: the crowned mesh's where there is one.
					int v = water ? (groundStart[CROWNED][l][slot] >= 0 ? CROWNED : BARE) : variant(l, slot, f.cam(), sx, sz, sub);
					int[] ranges = water ? waterRanges[v][l][slot] : groundRanges[v][l][slot];
					int count = ranges == null ? 0 : ranges[2 * k + 1];
					boolean drawn = count > 0 && !covered(f, l, sx, sz, sub);
					if (drawn && runCount > 0 && runVariant == v && runFirst + runCount == ranges[2 * k]) {
						runCount += count;
						continue;
					}
					if (runCount > 0) {
						if (!placed) {
							offset(offsetUniform, x0, DhMesh.BOTTOM, z0, cam);
							placed = true;
						}
						buffer.draw(groundStart[runVariant][l][slot] + runFirst, runCount);
						runCount = 0;
					}
					if (drawn) {
						runFirst = ranges[2 * k];
						runCount = count;
						runVariant = v;
					}
				}
				if (runCount > 0) {
					if (!placed) {
						offset(offsetUniform, x0, DhMesh.BOTTOM, z0, cam);
					}
					buffer.draw(groundStart[runVariant][l][slot] + runFirst, runCount);
				}
			}
		}
		buffer.unbind();
	}

	/**
	 * A ring's tiles in view, nearest first, each by its parts: but those the game draws itself
	 * (its chunks), or a finer ring's tiles (runs of the rest drawn together).
	 */
	private void drawRing(int r, boolean water, int offsetUniform, FarView.Frame f) {
		Vec3 cam = f.cam();
		Ring ring = rings[r];
		int tb = ring.band.tileBlocks, seenCount = 0;
		for (int slot = 0; slot < ring.start.length; slot++) {
			int n = water ? ring.water[slot] : ring.solid[slot];
			if (n == 0 || !ring.drawn(ring.x[slot], ring.z[slot])) {
				continue;
			}
			double x0 = (double) ring.x[slot] * tb, z0 = (double) ring.z[slot] * tb;
			if (!seen(f.view(), x0 - cam.x, -64 - cam.y, z0 - cam.z, x0 + tb - cam.x, 512 - cam.y, z0 + tb - cam.z)) {
				continue;
			}
			ring.order[seenCount++] = slot;
			ring.distance[slot] = Math.hypot(x0 + tb / 2.0 - cam.x, z0 + tb / 2.0 - cam.z);
		}
		Integer[] sorted = new Integer[seenCount];
		for (int k = 0; k < seenCount; k++) {
			sorted[k] = ring.order[k];
		}
		java.util.Arrays.sort(sorted, (p, q) -> Double.compare(ring.distance[p], ring.distance[q]));
		int parts = DhMesh.BAND_CHUNKS * DhMesh.BAND_CHUNKS, part = FarBand.PART * ring.band.scale;
		for (int slot : sorted) {
			offset(offsetUniform, (double) ring.x[slot] * tb, DhMesh.BOTTOM, (double) ring.z[slot] * tb, cam);
			int[] ranges = ring.ranges[slot];
			int base = water ? 2 * parts : 0, runFirst = -1, runCount = 0;
			for (int k = 0; k < parts; k++) {
				int first = ranges[base + 2 * k], count = ranges[base + 2 * k + 1];
				int px = ring.x[slot] * tb + (k % DhMesh.BAND_CHUNKS) * part, pz = ring.z[slot] * tb + (k / DhMesh.BAND_CHUNKS) * part;
				boolean drawn = count > 0 && (r == 0 ? !f.gameDraws(Math.floorDiv(px, 16), Math.floorDiv(pz, 16)) : !gameDrawsAll(f, px, pz, part) && !bandCoversAll(r - 3, r, f, px, pz, part));
				if (drawn && runCount > 0 && runFirst + runCount == first) {
					runCount += count;
					continue;
				}
				if (runCount > 0) {
					buffer.draw(ring.start[slot] + runFirst, runCount);
					runCount = 0;
				}
				if (drawn) {
					runFirst = first;
					runCount = count;
				}
			}
			if (runCount > 0) {
				buffer.draw(ring.start[slot] + runFirst, runCount);
			}
		}
	}

	/**
	 * Whether the ground drawn under band tile (bx, bz) is bare (the trees stand on it): the finest
	 * level drawn there, as its sub-square there is drawn (variant).
	 */
	private boolean crownless(FarView.Frame f, int bx, int bz) {
		FarSampler sampler = f.sampler();
		int x = bx * FarBand.TILE + FarBand.TILE / 2, z = bz * FarBand.TILE + FarBand.TILE / 2;
		for (int l = 0; l < levels; l++) {
			int span = FarSampler.T * sampler.spacing(l), tx = Math.floorDiv(x, span), tz = Math.floorDiv(z, span);
			if (groundDrawn(sampler, l, tx, tz)) {
				int sub = span / DhMesh.SUBS;
				return variant(l, slot(tx, tz), f.cam(), Math.floorDiv(x, sub) * sub, Math.floorDiv(z, sub) * sub, sub) == BARE;
			}
		}
		return false;
	}

	/**
	 * Which of a ground tile's meshes its sub-square (x0, z0, size blocks a side) is drawn with: bare
	 * where the trees reach all of it, else with its crowns; whichever there is if the one wanted
	 * isn't (yet: the trees' reach just changed).
	 */
	private int variant(int l, int slot, Vec3 cam, int x0, int z0, int size) {
		double dx = Math.max(Math.abs(x0 - cam.x), Math.abs(x0 + size - cam.x)), dz = Math.max(Math.abs(z0 - cam.z), Math.abs(z0 + size - cam.z));
		int want = treeRadius > 0 && Math.hypot(dx, dz) <= treeRadius ? BARE : CROWNED;
		return groundStart[want][l][slot] >= 0 ? want : 1 - want;
	}

	/**
	 * Which meshes level l's tiles want with the trees as far as they reach: bare if any of it
	 * shows within their reach (past the level inside's window), with crowns if any of it shows
	 * past (its window's farthest corner); a bit each (1 crowned, 2 bare).
	 */
	private int needs(FarSampler sampler, int l) {
		double inner = l == 0 ? 0 : (FarSampler.TILES / 2 - 1) * (double) FarSampler.T * sampler.spacing(l - 1);
		double outer = (FarSampler.TILES / 2 + 1) * (double) FarSampler.T * sampler.spacing(l) * Math.sqrt(2);
		int n = (treeRadius > 0 && inner < treeRadius ? 1 << BARE : 0) | (outer > treeRadius ? 1 << CROWNED : 0);
		return n == 0 ? 1 << CROWNED : n;
	}

	/**
	 * Meshes again a few ground tiles meshed for another reach of the trees (with the meshes they
	 * want now), on the render thread a frame at a time.
	 */
	void remesh(FarSampler sampler, int most) {
		for (int n = 0; n < levels * FarSampler.SLOTS && most > 0; n++) {
			remeshAt = (remeshAt + 1) % (levels * FarSampler.SLOTS);
			int l = remeshAt / FarSampler.SLOTS, slot = remeshAt % FarSampler.SLOTS;
			FarSampler.Tile t = samples[l][slot];
			if (t != null && meshedNeeds[l][slot] != needs(sampler, l)) {
				mesh(l, t.tx(), t.tz(), sampler);
				most--;
			}
		}
	}

	/**
	 * The trees, by sub-square: those the band draws, the game's chunks hold, past the trees'
	 * reach, or on ground with crowns of its own left out.
	 */
	private void drawTrees(int offsetUniform, FarView.Frame f) {
		Vec3 cam = f.cam();
		FarTrees trees = f.trees();
		if (trees != null && (PARTS & 4) != 0) {
			for (int slot = 0; slot < treeStart.length; slot++) {
				if (treeStart[slot] < 0 || !trees.ready[slot] || trees.wantedX(slot % treeSide) != treeX[slot] || trees.wantedZ(slot / treeSide) != treeZ[slot]) {
					continue;
				}
				int x0 = treeX[slot] * FarTrees.TILE, z0 = treeZ[slot] * FarTrees.TILE;
				if (!seen(f.view(), x0 - cam.x, -64 - cam.y, z0 - cam.z, x0 + FarTrees.TILE - cam.x, 512 - cam.y, z0 + FarTrees.TILE - cam.z)) {
					continue;
				}
				boolean placed = false;
				int[] ranges = treeRanges[slot];
				for (int k = 0; k < DhMesh.TREE_SUBS * DhMesh.TREE_SUBS; k++) {
					int count = ranges[2 * k + 1];
					if (count == 0) {
						continue;
					}
					int bx = Math.floorDiv(x0, FarBand.TILE) + k % DhMesh.TREE_SUBS, bz = Math.floorDiv(z0, FarBand.TILE) + k / DhMesh.TREE_SUBS;
					double sx0 = (double) bx * FarBand.TILE - cam.x, sz0 = (double) bz * FarBand.TILE - cam.z;
					double near = Math.hypot(Math.max(0, Math.max(sx0, -(sx0 + FarBand.TILE))), Math.max(0, Math.max(sz0, -(sz0 + FarBand.TILE))));
					double far = Math.hypot(Math.max(Math.abs(sx0), Math.abs(sx0 + FarBand.TILE)), Math.max(Math.abs(sz0), Math.abs(sz0 + FarBand.TILE)));
					if (near > treeRadius || far < f.own() || bandCoversAll(0, rings.length, f, bx * FarBand.TILE, bz * FarBand.TILE, FarBand.TILE) || !crownless(f, bx, bz)) {
						continue;
					}
					if (!placed) {
						offset(offsetUniform, x0, DhMesh.BOTTOM, z0, cam);
						placed = true;
					}
					buffer.draw(treeStart[slot] + ranges[2 * k], count);
				}
			}
		}
	}

	@Override
	public void close() {
		buffer.close();
	}
}
