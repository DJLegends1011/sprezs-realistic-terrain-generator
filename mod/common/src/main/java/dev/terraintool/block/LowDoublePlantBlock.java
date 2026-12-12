package dev.terraintool.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Tall grass that stands under eye height: a block and a half at most, so you see over a field
 * of it. The lower block draws the whole plant, blades and tips in one piece, so the wind sways
 * it as one (and it can be drawn a few heights); the upper block only holds the space, and its
 * outline is the tips. It grows where 26.3's plants do ({@link PlantGround#vegetation}).
 */
public class LowDoublePlantBlock extends DoublePlantBlock {
	/** The lower block's outline: the whole height of its block. */
	private static final VoxelShape LOWER = Block.box(2, 0, 2, 14, 16, 14);
	/** The upper block's outline: the tips, 6 pixels high. */
	private static final VoxelShape UPPER = Block.box(2, 0, 2, 14, 6, 14);

	/** {@code properties}: a plant's, as {@link ModBlocks} makes them (no collision, broken at a touch). */
	public LowDoublePlantBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected boolean mayPlaceOn(BlockState state, BlockGetter level, BlockPos pos) {
		return PlantGround.vegetation(state);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return state.getValue(HALF) == DoubleBlockHalf.LOWER ? LOWER : UPPER;
	}
}
