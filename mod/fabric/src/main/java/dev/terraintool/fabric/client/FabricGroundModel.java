package dev.terraintool.fabric.client;

import java.util.function.Predicate;

import dev.terraintool.client.GroundQuads;
import net.fabricmc.fabric.api.client.model.loading.v1.wrapper.WrapperBlockStateModel;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A block's model reshaped to the smooth ground on Fabric, through Fabric's renderer API (Indigo, or
 * Sodium's own): what to do is {@link GroundQuads}'; here each quad is changed as it is emitted.
 */
final class FabricGroundModel extends WrapperBlockStateModel {
	/** How its block is reshaped (never null: a model that isn't reshaped isn't wrapped). */
	private final GroundQuads.Kind kind;

	private FabricGroundModel(BlockStateModel wrapped, GroundQuads.Kind kind) {
		super(wrapped);
		this.kind = kind;
	}

	/** The model as the smooth ground draws it, or as it is if its block state isn't reshaped. */
	static BlockStateModel wrap(BlockStateModel model, BlockState state) {
		GroundQuads.Kind kind = GroundQuads.kind(state);
		return kind == null ? model : new FabricGroundModel(model, kind);
	}

	/**
	 * The wrapped model's quads, each reshaped on its way to the emitter (or as they are where the
	 * block needs no reshaping here). The wrapped model may leave out early only the faces that keep
	 * their culling ({@link GroundQuads#keepsCulling}): a smooth layer's sides are wanted even where
	 * the neighbour would hide them.
	 */
	@Override
	public void emitQuads(QuadEmitter emitter, BlockAndTintGetter view, BlockPos pos, BlockState state, RandomSource random,
			Predicate<Direction> cullTest) {
		Object shape = GroundQuads.shape(kind, view, pos, state);
		if (shape == null) {
			super.emitQuads(emitter, view, pos, state, random, cullTest);
			return;
		}
		emitter.pushTransform(quad -> GroundQuads.apply(kind, shape, new Quad(quad)));
		super.emitQuads(emitter, view, pos, state, random, d -> d != null && GroundQuads.keepsCulling(kind, d) && cullTest.test(d));
		emitter.popTransform();
	}

	/** Reshaped geometry depends on the neighbourhood, so it mustn't be shared through a cache key. */
	@Override
	public Object createGeometryKey(BlockAndTintGetter view, BlockPos pos, BlockState state, RandomSource random) {
		return kind == GroundQuads.Kind.SMOOTH || GroundQuads.shape(kind, view, pos, state) != null ? null
				: super.createGeometryKey(view, pos, state, random);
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
