package dev.terraintool.neoforge.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dev.terraintool.client.GroundQuads;
import dev.terraintool.client.RenderLayers;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

/**
 * A block's model reshaped to the smooth ground on NeoForge: what to do is {@link GroundQuads}';
 * the neighbourhood is read when the section is built ({@link #getModelData}) and the quads are
 * copies of the model's, changed. The sides of a smooth layer and the floor of a footed block no
 * longer meet their neighbour, so they are drawn without culling (in the list of quads with no
 * side), as Fabric's renderer does when their cull face is cleared.
 */
final class NeoGroundModel extends BakedModelWrapper<BakedModel> {
	private static final ModelProperty<Object> SHAPE = new ModelProperty<>();
	/** Floats a vertex takes in a baked quad (vanilla's block format), and where its position and texture coordinates are. */
	private static final int STRIDE = 8, UV = 4;
	/** How its block is reshaped (never null: a model that isn't reshaped isn't wrapped). */
	private final GroundQuads.Kind kind;
	/** The layer the block is drawn in (null: as the model says), from its textures (client/RenderLayers). */
	private final ChunkRenderTypeSet layers;

	private NeoGroundModel(BakedModel model, GroundQuads.Kind kind, ChunkRenderTypeSet layers) {
		super(model);
		this.kind = kind;
		this.layers = layers;
	}

	/**
	 * Wraps the models of every block state the smooth ground reshapes, and of the mod's blocks drawn
	 * cut out (NeoForge takes a block's layer from its model).
	 */
	static void wrapAll(Map<ModelResourceLocation, BakedModel> models) {
		for (Block block : BuiltInRegistries.BLOCK) {
			RenderType layer = RenderLayers.layer(block, s -> models.get(BlockModelShaper.stateToModelLocation(s)));
			ChunkRenderTypeSet layers = layer == null ? null : ChunkRenderTypeSet.of(layer);
			for (BlockState state : block.getStateDefinition().getPossibleStates()) {
				GroundQuads.Kind kind = GroundQuads.kind(state);
				if (kind != null || layers != null) {
					models.computeIfPresent(BlockModelShaper.stateToModelLocation(state), (k, m) -> new NeoGroundModel(m, kind, layers));
				}
			}
		}
	}

	@Override
	public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) {
		return layers != null ? layers : super.getRenderTypes(state, random, data);
	}

	@Override
	public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
		data = super.getModelData(level, pos, state, data);
		if (kind == null) {
			return data;
		}
		Object shape = GroundQuads.shape(kind, level, pos, state);
		return shape == null ? data : data.derive().with(SHAPE, shape).build();
	}

	@Override
	public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random, ModelData data, RenderType renderType) {
		Object shape = kind == null ? null : data.get(SHAPE);
		if (shape == null) {
			return super.getQuads(state, side, random, data, renderType);
		}
		if (side != null) {
			// What leaves its side's list is drawn with the unculled ones instead.
			if (!kept(side)) {
				return List.of();
			}
			return reshape(super.getQuads(state, side, random, data, renderType), side, shape, true);
		}
		List<BakedQuad> out = reshape(super.getQuads(state, null, random, data, renderType), null, shape, false);
		for (Direction d : Direction.values()) {
			if (!kept(d)) {
				out.addAll(reshape(super.getQuads(state, d, random, data, renderType), d, shape, false));
			}
		}
		return out;
	}

	/** Whether a side's quads stay culled by that side: up and down for a smooth layer, all but the floor for a footed block. */
	private boolean kept(Direction side) {
		return switch (kind) {
			case SMOOTH -> side.getAxis() == Direction.Axis.Y;
			case FOOTED -> side != Direction.DOWN;
			case GROUNDED -> true;
		};
	}

	/**
	 * The quads changed: those left out dropped; with {@code culled}, the ones still culled by their
	 * side, else the ones no longer culled (whose cull face GroundQuads cleared, or which had none).
	 */
	private List<BakedQuad> reshape(List<BakedQuad> quads, Direction side, Object shape, boolean culled) {
		List<BakedQuad> out = new ArrayList<>(quads.size());
		for (BakedQuad q : quads) {
			Quad v = new Quad(q.getVertices().clone(), q.getDirection(), side);
			if (GroundQuads.apply(kind, shape, v) && (v.cull != null) == culled) {
				out.add(new BakedQuad(v.vertices, q.getTintIndex(), q.getDirection(), q.getSprite(), q.isShade(), q.hasAmbientOcclusion()));
			}
		}
		return out;
	}

	/** A copy of a baked quad's vertices as GroundQuads reads and changes them. */
	private static final class Quad implements GroundQuads.Quad {
		final int[] vertices;
		final Direction face;
		/** The face whose neighbour hides it, or null if it is drawn always. */
		Direction cull;

		Quad(int[] vertices, Direction face, Direction cull) {
			this.vertices = vertices;
			this.face = face;
			this.cull = cull;
		}

		private float get(int i, int k) {
			return Float.intBitsToFloat(vertices[i * STRIDE + k]);
		}

		private void set(int i, int k, float f) {
			vertices[i * STRIDE + k] = Float.floatToRawIntBits(f);
		}

		@Override
		public Direction face() {
			return face;
		}

		@Override
		public float x(int i) {
			return get(i, 0);
		}

		@Override
		public float y(int i) {
			return get(i, 1);
		}

		@Override
		public float z(int i) {
			return get(i, 2);
		}

		@Override
		public float u(int i) {
			return get(i, UV);
		}

		@Override
		public float v(int i) {
			return get(i, UV + 1);
		}

		@Override
		public void pos(int i, float x, float y, float z) {
			set(i, 0, x);
			set(i, 1, y);
			set(i, 2, z);
		}

		@Override
		public void uv(int i, float u, float v) {
			set(i, UV, u);
			set(i, UV + 1, v);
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
