package dev.terraintool.client;

import java.util.List;

import dev.terraintool.block.BranchBlock;
import dev.terraintool.block.Grounding;
import dev.terraintool.block.SaguaroBlock;
import dev.terraintool.block.SmoothGround;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * How the smooth ground is drawn, for every loader: which blocks' models are reshaped
 * ({@link #kind}), what each needs from its neighbourhood ({@link #shape}), and how each of its
 * quads changes ({@link #apply}). On 26.3 this is SmoothLayerModel, GroundedModel and FootedModel;
 * here the loaders' own model wrappers (Fabric's renderer API, NeoForge's model data) call it
 * through {@link Quad}.
 *
 * <ul>
 * <li>{@link Kind#SMOOTH}: a layer block (or snow layer) drawn as part of the smooth ground
 * ({@link SmoothGround}): its box reshaped, the top sloped through the corner heights, each side
 * running from the top edge down to the neighbour's surface (a skirt where the neighbour is lower,
 * nothing where the ground runs on smoothly), the bottom as it was.
 * <li>{@link Kind#GROUNDED}: a plant lowered onto the layer block it stands on (see
 * {@link Grounding}). With the smooth ground each point of the plant drops by the surface's depth
 * under it, so leaf litter and carpets lie on a slope and grass stands in it; otherwise the whole
 * plant drops to the layer's top. Up a stack (a cactus, sugar cane, bamboo, a tall flower) the
 * ground and its neighbours are read from the level itself, not the view the section is built
 * from: Sodium's reaches only two blocks past the section, so a block at the bottom of one found
 * no ground, or a different neighbourhood than the blocks under it, and stood apart from them.
 * <li>{@link Kind#FOOTED}: a block standing on a smooth layer drawn down to the layer's surface: a
 * tree's trunk, a log or a wall placed on the ground. Its box starts where the layer's box ends,
 * which the smooth surface may be below (a gap under it) or above (sunk in); the points of its
 * model on its floor go to the surface under each, so it stands on the ground. Only the bottom
 * stretches. Collision keeps the box.
 * </ul>
 */
public final class GroundQuads {
	/**
	 * Tolerances (blocks): heights within EPS are the same; a point within FOOT_EPS of a footed
	 * block's floor is on it, and a footed block is left alone where no corner drops more.
	 */
	private static final float EPS = 1e-4F, FOOT_EPS = 1e-3F;
	/** Endings of the names of blocks that stand on the ground: trees and what's built. */
	private static final List<String> BUILT = List.of("_log", "_wood", "_stem", "_hyphae", "_planks", "_stairs", "_slab", "_fence",
			"_fence_gate", "_wall", "_door", "bricks", "_wool", "_concrete", "_tiles", "cobblestone");

	private GroundQuads() {
	}

	/** The ways a block's model is reshaped (each is told in the class's own comment). */
	public enum Kind {
		SMOOTH, GROUNDED, FOOTED
	}

	/** One quad of a model, as a loader holds it: positions within the block (0 to 1), its texture's coordinates. */
	public interface Quad {
		/** The face it nominally belongs to (null for none). */
		Direction face();

		/** The x of vertex i (0 to 3), within the block. */
		float x(int i);

		/** The y of vertex i, within the block (0 is the block's floor). */
		float y(int i);

		/** The z of vertex i, within the block. */
		float z(int i);

		/** The texture coordinate u at vertex i, as the loader has it. */
		float u(int i);

		/** The texture coordinate v at vertex i, as the loader has it. */
		float v(int i);

		/** Moves vertex i to (x, y, z), within the block. */
		void pos(int i, float x, float y, float z);

		/** Sets vertex i's texture coordinates. */
		void uv(int i, float u, float v);

		/** The face whose neighbour hides it, or null. */
		Direction cullFace();

		/** Sets the face whose neighbour hides it; null has it drawn whatever the neighbours. */
		void cullFace(Direction face);
	}

	/** Which way a block state's model is reshaped, or null for none. Decided once, as the models bake. */
	public static Kind kind(BlockState state) {
		if (SmoothGround.smoothKind(state)) {
			return Kind.SMOOTH;
		}
		if (Grounding.rests(state)) {
			return Kind.GROUNDED;
		}
		return stands(state) ? Kind.FOOTED : null;
	}

	/**
	 * Whether a block stands on the ground as {@link Kind#FOOTED}: trunks (branches and saguaros
	 * reaching down), logs and the usual building blocks, by name (tags aren't bound when models bake).
	 * Natural ground (stone, dirt, sand) isn't: layers are its top.
	 */
	static boolean stands(BlockState state) {
		Block block = state.getBlock();
		if (block instanceof BranchBlock || block instanceof SaguaroBlock) {
			return state.getValue(PipeBlock.DOWN);
		}
		String name = BuiltInRegistries.BLOCK.getKey(block).getPath();
		return BUILT.stream().anyMatch(name::endsWith);
	}

	/**
	 * What a block of that kind at pos needs to reshape its quads (a {@link Smooth}, or the drop at
	 * the four corners as a float[4]), or null to draw it as it is. Depends on the neighbourhood, so a
	 * reshaped model must never be shared through a cache.
	 */
	public static Object shape(Kind kind, BlockAndTintGetter view, BlockPos pos, BlockState state) {
		if (view == null || pos == null || kind == null) {
			return null;
		}
		return switch (kind) {
			case SMOOTH -> SmoothGround.enabled && SmoothGround.smooth(state) ? smooth(view, pos, state) : null;
			case GROUNDED -> grounded(view, pos);
			case FOOTED -> footed(view, pos);
		};
	}

	/**
	 * Reshapes one quad by what {@link #shape} found: false if the quad is to be left out. Sides of a
	 * smooth layer and floors of a footed block lose their cull face (they no longer meet the
	 * neighbour), so a loader that sorts quads by cull face must take that from the quad afterwards.
	 */
	public static boolean apply(Kind kind, Object shape, Quad quad) {
		return switch (kind) {
			case SMOOTH -> reshape(quad, (Smooth) shape);
			case GROUNDED -> {
				lower(quad, (float[]) shape, false);
				yield true;
			}
			case FOOTED -> {
				lower(quad, (float[]) shape, true);
				// The floor no longer meets the block beneath, so never hide it behind that block.
				if (quad.cullFace() == Direction.DOWN) {
					quad.cullFace(null);
				}
				yield true;
			}
		};
	}

	/** Which faces' quads a smooth layer draws before reshaping: only up and down are culled as they were (the sides' culling depends on the reshaped ground). */
	public static boolean keepsCulling(Kind kind, Direction face) {
		return kind != Kind.SMOOTH || face == null || face.getAxis() == Direction.Axis.Y;
	}

	// ---- The smooth layer.

	/**
	 * What one block needs to reshape its quads, its heights in blocks above the block's floor:
	 * {@code top} the layer's own; {@code corners} the surface at its four corners (index cx + 2 cz:
	 * west or east, north or south); {@code skirt} for each side (by
	 * {@link Direction#get2DDataValue()}) the bottom edge of its skirt at the side's two ends
	 * ({@link GroundQuads#ends}); {@code stretch} whether a side's texture is stretched over its
	 * height (snow) and not hung from its top edge.
	 */
	record Smooth(float top, float[] corners, float[][] skirt, boolean stretch) {
		/** Surface height at (x, z) in the block, bilinear between the corners. */
		float at(float x, float z) {
			float n = corners[0] + (corners[1] - corners[0]) * x;
			float s = corners[2] + (corners[3] - corners[2]) * x;
			return n + (s - n) * z;
		}
	}

	/**
	 * What the smooth layer at pos needs: its own height, its four corners' (index cx + 2 cz) and
	 * the bottom edge of each side's skirt (blocks above its floor), read from the columns around
	 * it. Null where its top is level and no neighbour's ground is lower: it is drawn as its model is.
	 */
	private static Smooth smooth(BlockAndTintGetter view, BlockPos pos, BlockState state) {
		SmoothGround.Patch p = SmoothGround.read(view, pos);
		float top = p.h(0, 0);
		float[] c = new float[4];
		boolean flat = true;
		for (int k = 0; k < 4; k++) {
			c[k] = SmoothGround.corner(p, 0, 0, k & 1, k >> 1);
			flat &= Math.abs(c[k] - top) < EPS;
		}
		// Each side's bottom edge at its two ends (corner order as in the side's quad, below).
		float[][] skirt = new float[4][];
		for (Direction d : Direction.Plane.HORIZONTAL) {
			int ndx = d.getStepX(), ndz = d.getStepZ();
			int[] ends = ends(d);
			float[] b = new float[2];
			byte kind = p.kind(ndx, ndz);
			for (int e = 0; e < 2; e++) {
				int cx = ends[e] & 1, cz = ends[e] >> 1;
				BlockPos side = pos.relative(d);
				b[e] = switch (kind) {
					case SmoothGround.SMOOTH -> SmoothGround.corner(p, ndx, ndz, cx - ndx, cz - ndz);
					case SmoothGround.FIXED -> p.h(ndx, ndz);
					// A wall hides this side; a drop shows all of it (the blocks below show the rest).
					default -> view.getBlockState(side).isSolidRender(view, side) ? 1 : 0;
				};
				flat &= Math.abs(Math.max(0, b[e]) - top) < EPS || b[e] >= top;
			}
			skirt[d.get2DDataValue()] = b;
		}
		return flat ? null : new Smooth(top, c, skirt, state.is(Blocks.SNOW));
	}

	/** The corners (index cx + 2 cz) at the ends of a side, in the order its edge runs (x, or z). */
	private static int[] ends(Direction d) {
		return switch (d) {
			case NORTH -> new int[] {0, 1};
			case SOUTH -> new int[] {2, 3};
			case WEST -> new int[] {0, 2};
			default -> new int[] {1, 3}; // EAST
		};
	}

	/**
	 * Reshapes one quad of a smooth layer: a top quad's points go to the sloped surface, a side's
	 * run from the surface down to the neighbour's (its texture hung from the top edge, or
	 * stretched for snow) and lose their cull face, the bottom stays. False for a side with
	 * nothing to show (the ground runs on at least as high), which is left out.
	 */
	private static boolean reshape(Quad quad, Smooth s) {
		Direction face = quad.face();
		if (face == null || face == Direction.DOWN) {
			return true;
		}
		if (face == Direction.UP) {
			for (int i = 0; i < 4; i++) {
				quad.pos(i, quad.x(i), s.at(quad.x(i), quad.z(i)), quad.z(i));
			}
			return true;
		}
		// A side: its top vertices go to the surface, its bottom ones to the neighbour's.
		float[] b = s.skirt[face.get2DDataValue()];
		boolean alongX = face.getAxis() == Direction.Axis.Z;
		float hi = Float.NEGATIVE_INFINITY;
		for (int i = 0; i < 4; i++) {
			hi = Math.max(hi, quad.y(i));
		}
		// Texture rows per block of height, from the original quad (top rows at the top).
		float vTop = 0, vBottom = 0;
		for (int i = 0; i < 4; i++) {
			if (quad.y(i) > hi - EPS) {
				vTop = quad.v(i);
			} else {
				vBottom = quad.v(i);
			}
		}
		float perBlock = (vBottom - vTop) / Math.max(hi, EPS);
		boolean visible = false;
		float[] ys = new float[4];
		float[] vs = new float[4];
		for (int i = 0; i < 4; i++) {
			float x = quad.x(i), z = quad.z(i);
			float t = alongX ? x : z;
			float top = s.at(x, z);
			// Down to the neighbour's edge, even below this block (over the block beneath, whose
			// side shows there too): cut off at this block's bottom, a straight skirt would leave
			// a sliver open where the neighbour's edge crosses it. At most a block down.
			float bottom = Math.min(top, Math.max(-1, b[0] + (b[1] - b[0]) * t));
			boolean isTop = quad.y(i) > hi - EPS;
			ys[i] = isTop ? top : bottom;
			visible |= top - Math.max(0, bottom) > EPS;
			// Snow is one colour: stretch it. Other sides keep their texture's scale, hung
			// from the top edge, so grass sides keep their fringe; at most a block of it.
			vs[i] = s.stretch ? (isTop ? vTop : vBottom)
					: isTop ? vTop : vTop + perBlock * Math.min(1, top - bottom);
		}
		if (!visible) {
			return false;
		}
		// The bottom edge stands a hair out from the block face beneath, so the two never fight.
		float ox = face.getStepX() * 0.002F, oz = face.getStepZ() * 0.002F;
		for (int i = 0; i < 4; i++) {
			boolean isTop = quad.y(i) > hi - EPS;
			quad.pos(i, quad.x(i) + (isTop ? 0 : ox), ys[i], quad.z(i) + (isTop ? 0 : oz));
			quad.uv(i, quad.u(i), vs[i]);
		}
		quad.cullFace(null);
		return true;
	}

	// ---- Grounded plants and footed blocks.

	/** How far to lower a plant at each corner of its block, or null for not at all. */
	private static float[] grounded(BlockAndTintGetter view, BlockPos pos) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level != null && Grounding.rests(view.getBlockState(pos.below()))) {
			view = level;
		}
		BlockPos ground = SmoothGround.enabled ? Grounding.ground(view, pos) : null;
		if (ground == null) {
			float sink = (float) Grounding.sink(view, pos);
			return sink == 0 ? null : new float[] {sink, sink, sink, sink};
		}
		SmoothGround.Patch p = SmoothGround.read(view, ground);
		// Standing on a fallen log: down to the log's top too.
		float logs = (float) Grounding.logsUnder(view, pos);
		float[] d = new float[4];
		boolean none = true;
		for (int k = 0; k < 4; k++) {
			d[k] = clamp(1 - SmoothGround.corner(p, 0, 0, k & 1, k >> 1), -0.5F, 1F) + logs;
			none &= d[k] == 0;
		}
		return none ? null : d;
	}

	/** How far to lower a block's floor at each corner: to the smooth surface of the layer under it. */
	private static float[] footed(BlockAndTintGetter view, BlockPos pos) {
		BlockPos below = pos.below();
		BlockState ground = view.getBlockState(below);
		if (!SmoothGround.smooth(ground)) {
			return null;
		}
		float[] d = new float[4];
		if (!SmoothGround.enabled) {
			java.util.Arrays.fill(d, 1 - ground.getValue(BlockStateProperties.LAYERS) / 8F);
		} else {
			SmoothGround.Patch p = SmoothGround.read(view, below);
			for (int k = 0; k < 4; k++) {
				d[k] = clamp(1 - SmoothGround.corner(p, 0, 0, k & 1, k >> 1), -0.5F, 1F);
			}
		}
		for (float v : d) {
			if (Math.abs(v) > FOOT_EPS) {
				return d;
			}
		}
		return null;
	}

	/** Lowers a quad's points by the drop at each corner (bilinear between them); with floorOnly, only those on the block's floor. */
	private static void lower(Quad quad, float[] d, boolean floorOnly) {
		for (int i = 0; i < 4; i++) {
			if (floorOnly && quad.y(i) > FOOT_EPS) {
				continue;
			}
			float x = clamp(quad.x(i), 0, 1), z = clamp(quad.z(i), 0, 1);
			float n = d[0] + (d[1] - d[0]) * x, s = d[2] + (d[3] - d[2]) * x;
			quad.pos(i, quad.x(i), quad.y(i) - (n + (s - n) * z), quad.z(i));
		}
	}

	private static float clamp(float v, float lo, float hi) {
		return v < lo ? lo : v > hi ? hi : v;
	}
}
