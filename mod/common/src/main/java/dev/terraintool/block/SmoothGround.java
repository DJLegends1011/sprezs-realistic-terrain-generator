package dev.terraintool.block;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The ground drawn as one smooth surface. Terrain heights come in steps of a layer (1/8 block);
 * drawn as they are, every step is a ledge with a dark edge, and a smooth hill turns into
 * contour stripes. So each loose layer block's top (soil, sand, gravel, snow) is drawn as a
 * slope through its corners, each corner the mean height of the (up to) four columns around
 * it, and a step stays a step only where the ground drops more than {@link #STEP} (banks) or
 * below the layer's own block. Rock layers stay as they are, crisp ledges.
 *
 * <p>The client draws it ({@code client.GroundQuads}); both sides walk on it ({@link #collision}):
 * a smooth layer's collision follows the surface in quarter-block steps, so a smoothed slope is
 * walked up without jumping, while a ledge of rock or full blocks still has to be climbed. On a
 * slope a layer's uphill corners can be above its own block (up to a block or two, where the
 * ground above stands on whole blocks), and its collision follows them there: cut off at its
 * block, it left a wall up to the next column's ground that the eye can't see.
 *
 * <p>Columns are read from the 3×3 around a block, a column's height relative to the block's
 * own y. A column is smooth (a loose layer: its top can be drawn sloped, though not below its
 * block), fixed (a rock layer, or a full block, drawn as it is) or neither (a wall or a drop out
 * of reach). Corners are the mean of the smooth columns around them; fixed ones
 * keep their edges, the ground meeting them in a step (their faces beside a layer always show,
 * see {@code LayerBlock#getOcclusionShape}). A layer is its column's ground whatever stands on
 * it: a log or a wall placed on the ground doesn't lift it.
 */
public final class SmoothGround {
	/** Corners whose columns differ by more than this stay apart, a step (blocks). */
	public static final float STEP = 1.25F;

	/**
	 * A column's kind in a {@link Patch}: no ground in reach, a loose layer (its top drawn sloped), or
	 * a rock layer or full block (drawn as it is).
	 */
	public static final byte NONE = 0, SMOOTH = 1, FIXED = 2;

	/** Development only: animals find their way as before the pathfinding fix ({@code DevFauna} compares the two). */
	public static boolean legacyPaths;

	/** Whether the client draws the ground smooth (its config: smoothGround). Collision is smooth either way, so client and server agree. */
	public static boolean enabled = true;

	/**
	 * The world open has blocky terrain (its definition's {@code terrain}: blocky, or vanilla blocks
	 * alone), or is on a server without SRTG: nothing is smooth, so snow is drawn, walked on and
	 * found a way over as vanilla's. Set by the server as the world opens, and on a player's client
	 * by the server's word ({@code BlockyTerrain}; blocky until it comes, joined), so both sides
	 * agree on what is walked on.
	 */
	public static volatile boolean blockyWorld;

	private SmoothGround() {
	}

	/**
	 * The client has joined a server: on another's, the ground is blocky until it says otherwise (a
	 * server without SRTG says nothing, and walks snow as vanilla does). The game's own server
	 * (singleplayer) has set it already.
	 */
	public static void joined(boolean ownServer) {
		if (!ownServer) {
			blockyWorld = true;
		}
	}

	/** Blocks whose tops are drawn smooth: the mod's loose layers (not rock) and vanilla snow layers; none where the terrain is blocky. */
	public static boolean smooth(BlockState s) {
		return !blockyWorld && smoothKind(s);
	}

	/** Blocks of the kinds drawn smooth wherever the ground is (what the client's models are made ready for, whatever world is open). */
	public static boolean smoothKind(BlockState s) {
		return (s.getBlock() instanceof LayerBlock && !s.requiresCorrectToolForDrops()) || s.is(Blocks.SNOW);
	}

	/** Any layer block, smooth or rock. */
	private static boolean layer(BlockState s) {
		return s.getBlock() instanceof LayerBlock || s.is(Blocks.SNOW);
	}

	/** The height of a layer block (or snow) above the bottom of its block: its layers, in blocks. */
	private static float top(BlockState layer) {
		return layer.getValue(BlockStateProperties.LAYERS) / 8F;
	}

	/**
	 * The 3×3 columns around a block: heights relative to its y, kinds, and for smooth columns
	 * the bottom of their layer block (their surface is never drawn below it); index
	 * (dz + 1) * 3 + dx + 1.
	 */
	public static final class Patch {
		/** Each column's ground height in blocks, relative to the block's y; NaN where there is none. */
		final float[] h = new float[9];
		/** The bottom of a smooth column's layer block, a fixed column's own height; NaN for none. */
		final float[] base = new float[9];
		/** Each column's kind ({@link SmoothGround#NONE}, {@code SMOOTH} or {@code FIXED}). */
		final byte[] kind = new byte[9];

		/** The ground height of the column (dx, dz) away (each -1 to 1), relative to the block's y. */
		public float h(int dx, int dz) {
			return h[(dz + 1) * 3 + dx + 1];
		}

		/** The lowest that column's surface is drawn: its layer block's bottom if smooth, else its height. */
		public float base(int dx, int dz) {
			return base[(dz + 1) * 3 + dx + 1];
		}

		/** That column's kind ({@link SmoothGround#SMOOTH} and the others). */
		public byte kind(int dx, int dz) {
			return kind[(dz + 1) * 3 + dx + 1];
		}
	}

	/** Reads the 3×3 columns around the block at {@code pos}, their heights relative to its y. */
	public static Patch read(BlockGetter view, BlockPos pos) {
		Patch p = new Patch();
		BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
		for (int dz = -1; dz <= 1; dz++) {
			for (int dx = -1; dx <= 1; dx++) {
				column(view, m, pos.getX() + dx, pos.getY(), pos.getZ() + dz, p, (dz + 1) * 3 + dx + 1);
			}
		}
		return p;
	}

	/** How far above and below a block its neighbours' ground is looked for. */
	private static final int REACH = 6;

	/**
	 * A column's ground: its layer, if it has one up to two blocks above the block looking (a
	 * layer is the ground whatever stands on it: a log, a wall, a tree), otherwise its topmost
	 * full block, climbing up through solid blocks or looking down through air, plants, trees and
	 * water, within {@link #REACH} blocks. Found the same whichever neighbour looks (they're at
	 * most a block apart), so they agree on it and the surface they draw closes up. Ground out of
	 * reach (a high wall, a deep drop) or in a chunk that isn't loaded is neither.
	 */
	private static void column(BlockGetter view, BlockPos.MutableBlockPos m, int x, int y, int z, Patch p, int i) {
		if (view instanceof LevelReader level && !level.hasChunkAt(x, z)) {
			none(p, i);
			return;
		}
		// Generated ground has layers only on top, so natural rock never hides one.
		for (int k = 2; k >= -REACH; k--) {
			BlockState s = view.getBlockState(m.set(x, y + k, z));
			if (layer(s)) {
				set(p, i, k + top(s), k, smooth(s));
				return;
			}
		}
		int k = 2;
		BlockState s = view.getBlockState(m.set(x, y + k, z));
		if (layer(s) || s.isSolidRender(view, m)) {
			// Ground at or above two blocks up: climb to its top.
			while (!layer(s)) {
				BlockState up = view.getBlockState(m.set(x, y + k + 1, z));
				if (!layer(up) && !up.isSolidRender(view, m)) {
					set(p, i, k + 1, k + 1, false);
					return;
				}
				if (++k > REACH) {
					none(p, i);
					return;
				}
				s = up;
			}
			set(p, i, k + top(s), k, smooth(s));
			return;
		}
		for (k = 1; k >= -REACH; k--) {
			s = view.getBlockState(m.set(x, y + k, z));
			if (layer(s)) {
				set(p, i, k + top(s), k, smooth(s));
				return;
			}
			if (s.isSolidRender(view, m)) {
				set(p, i, k + 1, k + 1, false);
				return;
			}
		}
		none(p, i);
	}

	/** Records column i's ground: its height, and for a smooth one the bottom of its layer block. */
	private static void set(Patch p, int i, float h, float base, boolean smooth) {
		p.h[i] = h;
		p.base[i] = smooth ? base : h;
		p.kind[i] = smooth ? SMOOTH : FIXED;
	}

	/** Records that column i has no ground in reach. */
	private static void none(Patch p, int i) {
		p.h[i] = Float.NaN;
		p.base[i] = Float.NaN;
		p.kind[i] = NONE;
	}

	/**
	 * The height of corner (cx, cz) (0 or 1: west or east, north or south edge) of the column at
	 * (ox, oz) in the patch, as that column draws it. All columns touching a corner agree on it
	 * unless they span more than a step or it would take one below its block, so the surface has
	 * no cracks; where they don't, the higher column draws a skirt down to the lower one, or
	 * the blocks below show their sides.
	 */
	public static float corner(Patch p, int ox, int oz, int cx, int cz) {
		float own = p.h(ox, oz);
		if (p.kind(ox, oz) != SMOOTH) {
			return own;
		}
		// The smooth columns at the corner, in height order; this column's group is the run of
		// them joined to its own height by steps of at most STEP. Every column in a group finds
		// the same group, however far the others are, and so the same corner.
		float[] hs = new float[4], bases = new float[4];
		int n = 0;
		for (int k = 0; k < 4; k++) {
			int dx = ox + cx - 1 + (k & 1), dz = oz + cz - 1 + (k >> 1);
			if (p.kind(dx, dz) == SMOOTH) {
				// Insertion by height (ties by base), at most four.
				float h = p.h(dx, dz), b = p.base(dx, dz);
				int j = n++;
				while (j > 0 && (hs[j - 1] > h || (hs[j - 1] == h && bases[j - 1] > b))) {
					hs[j] = hs[j - 1];
					bases[j] = bases[j - 1];
					j--;
				}
				hs[j] = h;
				bases[j] = b;
			}
		}
		int lo = 0;
		while (lo < n - 1 && hs[lo] < own) {
			lo++;
		}
		int hi = lo;
		while (lo > 0 && hs[lo] - hs[lo - 1] <= STEP) {
			lo--;
		}
		while (hi < n - 1 && hs[hi + 1] - hs[hi] <= STEP) {
			hi++;
		}
		// The mean of the group, kept above every member's own block (no surface is drawn
		// below its layer, where the full block under it would show through) and no more than
		// a step above the lowest member's top.
		float sum = 0, floor = Float.NEGATIVE_INFINITY, cap = Float.POSITIVE_INFINITY;
		for (int k = lo; k <= hi; k++) {
			sum += hs[k];
			floor = Math.max(floor, bases[k]);
			cap = Math.min(cap, hs[k] + STEP);
		}
		return Math.max(Math.min(sum / (hi - lo + 1), cap), floor);
	}

	/**
	 * The walking surface's height at the middle of a layer block (or vanilla snow), above its
	 * block's bottom: the mean of its corners, as its collision has them (snow a layer softer);
	 * a rock layer's, or one where the neighbours can't be read, its own height. What
	 * pathfinding takes as a layer's floor ({@code WalkNodeEvaluatorMixin}).
	 */
	public static float middle(BlockGetter level, BlockPos pos, BlockState state) {
		float sink = state.is(Blocks.SNOW) ? 1 / 8F : 0;
		if (!smooth(state) || !(level instanceof CollisionGetter) || level instanceof WorldGenRegion) {
			return top(state) - sink;
		}
		Patch p = read(level, pos);
		float sum = 0;
		for (int k = 0; k < 4; k++) {
			sum += corner(p, 0, 0, k & 1, k >> 1);
		}
		return dev.terraintool.util.Java17.clamp(sum / 4 - sink, 0F, REACH_UP / 16F);
	}

	/** Steps of the walking surface across a block, each way. */
	private static final int CELLS = 4;
	/** How high a smooth layer's collision reaches, in 1/16 block: two blocks, all an entity's
	 * collision search looks below it (and so all a layer that says its shape is large is asked). */
	private static final int REACH_UP = 32;
	/** Walking surfaces by their corner heights (in 1/16 block, 0 to {@link #REACH_UP} each); emptied
	 * past {@link #KEEP} rather than growing to every one of the 1.2 million there could be. */
	private static final Map<Integer, VoxelShape> WALKING = new ConcurrentHashMap<>();
	/** How many walking surfaces are kept before they are all dropped. */
	private static final int KEEP = 65_536;

	/**
	 * The collision of a smooth layer: its top following the surface the client draws, in
	 * {@link #CELLS} × {@link #CELLS} steps a sixteenth of a block apart in height, above its
	 * own block too where the surface rises there (so its state says its collision shape is
	 * large, see {@code BlockStateBaseMixin}). Each step up a smoothed slope is a quarter of its
	 * rise across the block, at most half a block, under what a player steps up without jumping,
	 * and you stand within a step of the surface you see. {@code sink} lowers it (snow is soft by a layer). Only where
	 * neighbours can be read (a level, not a lone chunk), so client and server, which both ask
	 * the level, get the same.
	 */
	public static VoxelShape collision(BlockGetter level, BlockPos pos, float sink, VoxelShape plain) {
		// Not during world generation either (a chunk's animals are checked there), where a
		// neighbouring chunk must not be read.
		if (!(level instanceof CollisionGetter) || level instanceof WorldGenRegion) {
			return plain;
		}
		Patch p = read(level, pos);
		int key = 0;
		for (int k = 0; k < 4; k++) {
			float c = corner(p, 0, 0, k & 1, k >> 1) - sink;
			key = key * (REACH_UP + 1) + dev.terraintool.util.Java17.clamp(Math.round(c * 16), 0, REACH_UP);
		}
		if (WALKING.size() > KEEP) {
			WALKING.clear();
		}
		return WALKING.computeIfAbsent(key, SmoothGround::walking);
	}

	/** The stepped surface for corner heights packed (north-west first) in {@code key}. */
	private static VoxelShape walking(int key) {
		float[] c = new float[4];
		for (int k = 3; k >= 0; k--) {
			c[k] = key % (REACH_UP + 1);
			key /= REACH_UP + 1;
		}
		VoxelShape shape = Shapes.empty();
		int w = 16 / CELLS;
		for (int j = 0; j < CELLS; j++) {
			for (int i = 0; i < CELLS; i++) {
				float x = (i + 0.5F) / CELLS, z = (j + 0.5F) / CELLS;
				float n = c[0] + (c[1] - c[0]) * x, s = c[2] + (c[3] - c[2]) * x;
				int h = Math.round(n + (s - n) * z);
				if (h > 0) {
					shape = Shapes.or(shape, Block.box(i * w, 0, j * w, (i + 1) * w, h, (j + 1) * w));
				}
			}
		}
		return shape.optimize();
	}
}
