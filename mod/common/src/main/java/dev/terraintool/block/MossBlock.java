package dev.terraintool.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Moss lying on the ground in cushions, the ground showing between them: on soil, on rock and
 * on layers (like a carpet, on anything with a top to lie on), drawn on a layer's surface.
 */
public class MossBlock extends VegetationBlock {

	/** 26.2 asks every block for its codec (26.3 no longer does). */
	@Override
	protected com.mojang.serialization.MapCodec<? extends MossBlock> codec() {
		return simpleCodec(MossBlock::new);
	}

	/** Its outline: a sheet a pixel thick over the floor of its block. */
	private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 1, 16);

	/** {@code properties}: a plant's, without the random offset in its block ({@link ModBlocks}). */
	public MossBlock(Properties properties) {
		super(properties);
	}

	/** On any layer, and on any block whose top is sturdy. */
	@Override
	protected boolean mayPlaceOn(BlockState state, BlockGetter level, BlockPos pos) {
		return state.getBlock() instanceof LayerBlock || state.isFaceSturdy(level, pos, Direction.UP);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}
}
