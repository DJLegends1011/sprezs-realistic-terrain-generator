package dev.terraintool.fabric.client;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

import dev.terraintool.client.GroundQuads;
import net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A block's model reshaped to the smooth ground on Fabric, through Fabric's renderer API (Indigo, or
 * Sodium's own): what to do is {@link GroundQuads}'; here each quad is changed as it is emitted.
 */
final class FabricGroundModel extends ForwardingBakedModel {
	/** Which block states' models are reshaped, by their model's name (states aren't given as models bake). */
	private static Map<ModelResourceLocation, GroundQuads.Kind> kinds;
	/** How its block is reshaped (never null: a model that isn't reshaped isn't wrapped). */
	private final GroundQuads.Kind kind;

	private FabricGroundModel(BakedModel model, GroundQuads.Kind kind) {
		this.wrapped = model;
		this.kind = kind;
	}

	/** The model as the smooth ground draws it, or as it is if its block state isn't reshaped. */
	static BakedModel wrap(BakedModel model, net.minecraft.resources.ResourceLocation id) {
		if (id == null || model == null) {
			return model;
		}
		GroundQuads.Kind kind = kinds().get(id);
		return kind == null ? model : new FabricGroundModel(model, kind);
	}

	private static synchronized Map<ModelResourceLocation, GroundQuads.Kind> kinds() {
		if (kinds == null) {
			Map<ModelResourceLocation, GroundQuads.Kind> m = new HashMap<>();
			for (Block block : BuiltInRegistries.BLOCK) {
				for (BlockState state : block.getStateDefinition().getPossibleStates()) {
					GroundQuads.Kind k = GroundQuads.kind(state);
					if (k != null) {
						m.put(BlockModelShaper.stateToModelLocation(state), k);
					}
				}
			}
			kinds = m;
		}
		return kinds;
	}

	@Override
	public boolean isVanillaAdapter() {
		return false;
	}

	/**
	 * The wrapped model's quads, each reshaped on its way to the emitter (or as they are where the
	 * block needs no reshaping here). The wrapped model may leave out early only the faces that keep
	 * their culling ({@link GroundQuads#keepsCulling}): a smooth layer's sides are wanted even where
	 * the neighbour would hide them.
	 */
	@Override
	public void emitBlockQuads(BlockAndTintGetter view, BlockState state, BlockPos pos, Supplier<RandomSource> random, RenderContext context) {
		Object shape = GroundQuads.shape(kind, view, pos, state);
		if (shape == null) {
			super.emitBlockQuads(view, state, pos, random, context);
			return;
		}
		context.pushTransform(quad -> GroundQuads.apply(kind, shape, new Quad(quad)));
		super.emitBlockQuads(view, state, pos, random, context);
		context.popTransform();
	}

	/** A quad of Fabric's renderer as GroundQuads reads and changes it. */
	private record Quad(MutableQuadView q) implements GroundQuads.Quad {
		@Override
		public Direction face() {
			return q.nominalFace();
		}

		@Override
		public float x(int i) {
			return q.x(i);
		}

		@Override
		public float y(int i) {
			return q.y(i);
		}

		@Override
		public float z(int i) {
			return q.z(i);
		}

		@Override
		public float u(int i) {
			return q.u(i);
		}

		@Override
		public float v(int i) {
			return q.v(i);
		}

		@Override
		public void pos(int i, float x, float y, float z) {
			q.pos(i, x, y, z);
		}

		@Override
		public void uv(int i, float u, float v) {
			q.uv(i, u, v);
		}

		@Override
		public Direction cullFace() {
			return q.cullFace();
		}

		@Override
		public void cullFace(Direction face) {
			q.cullFace(face);
		}
	}
}
