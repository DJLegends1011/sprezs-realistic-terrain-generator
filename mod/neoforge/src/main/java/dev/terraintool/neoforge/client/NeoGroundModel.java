package dev.terraintool.neoforge.client;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import dev.terraintool.client.GroundQuads;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.util.TriState;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.DelegateBlockStateModel;
import net.neoforged.neoforge.client.model.quad.BakedNormals;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * A block's model reshaped to the smooth ground on NeoForge: what to do is {@link GroundQuads}';
 * here the model's parts are gathered for the block where it stands and each of their quads is
 * baked again reshaped. A side that no longer meets its neighbour goes to the quads drawn always.
 */
final class NeoGroundModel extends DelegateBlockStateModel {
	/** The quads' cull faces, and none. */
	private static final Direction[] SIDES = { null, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST };
	/** How its block is reshaped (never null: a model that isn't reshaped isn't wrapped). */
	private final GroundQuads.Kind kind;

	private NeoGroundModel(BlockStateModel model, GroundQuads.Kind kind) {
		super(model);
		this.kind = kind;
	}

	/** The model as the smooth ground draws it, or as it is if its block state isn't reshaped. */
	static BlockStateModel wrap(BlockState state, BlockStateModel model) {
		GroundQuads.Kind kind = GroundQuads.kind(state);
		return kind == null ? model : new NeoGroundModel(model, kind);
	}

	@Override
	public void collectParts(BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, List<BlockStateModelPart> parts) {
		Object shape = GroundQuads.shape(kind, level, pos, state);
		if (shape == null) {
			delegate.collectParts(level, pos, state, random, parts);
			return;
		}
		List<BlockStateModelPart> own = new ArrayList<>();
		delegate.collectParts(level, pos, state, random, own);
		for (BlockStateModelPart part : own) {
			parts.add(reshaped(part, shape));
		}
	}

	/** Reshaped geometry depends on the neighbourhood, so it mustn't be shared through a cache key. */
	@Override
	public Object createGeometryKey(BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random) {
		return kind == GroundQuads.Kind.SMOOTH || GroundQuads.shape(kind, level, pos, state) != null ? null
				: delegate.createGeometryKey(level, pos, state, random);
	}

	/**
	 * The part with each quad reshaped by the shape ({@link GroundQuads#shape}'s): a quad that
	 * {@link GroundQuads#apply} drops is left out, one left with a cull face is kept under that face,
	 * and the rest are drawn always.
	 */
	private BlockStateModelPart reshaped(BlockStateModelPart part, Object shape) {
		List<BakedQuad> always = new ArrayList<>();
		Map<Direction, List<BakedQuad>> culled = new EnumMap<>(Direction.class);
		for (Direction side : SIDES) {
			for (BakedQuad q : part.getQuads(side)) {
				// A smooth layer's sides are culled by the reshaped ground, not by the neighbour.
				Quad m = new Quad(q, GroundQuads.keepsCulling(kind, side) ? side : null);
				if (GroundQuads.apply(kind, shape, m)) {
					(m.cull == null ? always : culled.computeIfAbsent(m.cull, d -> new ArrayList<>())).add(m.bake());
				}
			}
		}
		return new Part(part, always, culled);
	}

	/** A model part with its quads reshaped. */
	private record Part(BlockStateModelPart of, List<BakedQuad> always, Map<Direction, List<BakedQuad>> culled) implements BlockStateModelPart {
		@Override
		public List<BakedQuad> getQuads(Direction side) {
			return side == null ? always : culled.getOrDefault(side, List.of());
		}

		@Override
		@Deprecated
		public boolean useAmbientOcclusion() {
			return of.useAmbientOcclusion();
		}

		@Override
		public TriState ambientOcclusion() {
			return of.ambientOcclusion();
		}

		@Override
		public Material.Baked particleMaterial() {
			return of.particleMaterial();
		}

		@Override
		public int materialFlags() {
			return of.materialFlags();
		}
	}

	/** A baked quad as GroundQuads reads and changes it, baked again after. */
	private static final class Quad implements GroundQuads.Quad {
		/** The quad as the model baked it. */
		final BakedQuad q;
		/** Its four vertices as they are now: positions within the block, texture coordinates. */
		final float[] x = new float[4], y = new float[4], z = new float[4], u = new float[4], v = new float[4];
		/** The face whose neighbour hides it, or null if it is drawn always. */
		Direction cull;
		/** Whether any vertex was changed (else the baked quad serves as it is). */
		boolean moved;

		/** Reads the baked quad's vertices; {@code cull} is its cull face to begin with, or null. */
		Quad(BakedQuad q, Direction cull) {
			this.q = q;
			this.cull = cull;
			for (int i = 0; i < 4; i++) {
				Vector3fc p = q.position(i);
				x[i] = p.x();
				y[i] = p.y();
				z[i] = p.z();
				long uv = q.packedUV(i);
				u[i] = UVPair.unpackU(uv);
				v[i] = UVPair.unpackV(uv);
			}
		}

		/**
		 * The quad with its vertices as they are now: the baked one itself if nothing changed, else a
		 * new one with the same face, material and colours and no normals of its own (the game takes
		 * them from its face).
		 */
		BakedQuad bake() {
			if (!moved) {
				return q;
			}
			return new BakedQuad(new Vector3f(x[0], y[0], z[0]), new Vector3f(x[1], y[1], z[1]), new Vector3f(x[2], y[2], z[2]),
					new Vector3f(x[3], y[3], z[3]), UVPair.pack(u[0], v[0]), UVPair.pack(u[1], v[1]), UVPair.pack(u[2], v[2]),
					UVPair.pack(u[3], v[3]), q.direction(), q.materialInfo(), BakedNormals.UNSPECIFIED, q.bakedColors());
		}

		@Override
		public Direction face() {
			return q.direction();
		}

		@Override
		public float x(int i) {
			return x[i];
		}

		@Override
		public float y(int i) {
			return y[i];
		}

		@Override
		public float z(int i) {
			return z[i];
		}

		@Override
		public float u(int i) {
			return u[i];
		}

		@Override
		public float v(int i) {
			return v[i];
		}

		@Override
		public void pos(int i, float x, float y, float z) {
			this.x[i] = x;
			this.y[i] = y;
			this.z[i] = z;
			moved = true;
		}

		@Override
		public void uv(int i, float u, float v) {
			this.u[i] = u;
			this.v[i] = v;
			moved = true;
		}

		@Override
		public Direction cullFace() {
			return cull;
		}

		@Override
		public void cullFace(Direction face) {
			cull = face;
		}
	}
}
