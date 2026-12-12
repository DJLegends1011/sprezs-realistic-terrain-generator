package dev.terraintool.block;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A conifer seedling a hand high: scenery, so unlike a sapling it doesn't grow on. It roots in
 * the forest floor and, as young spruces do on a nurse log, on fallen trunks, mossy or bare.
 */
public class SeedlingBlock extends VegetationBlock {

	/** 26.2 asks every block for its codec (26.3 no longer does). */
	@Override
	protected com.mojang.serialization.MapCodec<? extends SeedlingBlock> codec() {
		return simpleCodec(SeedlingBlock::new);
	}

	/** Its outline: 8 pixels across, 10 high. */
	private static final VoxelShape SHAPE = Block.column(8, 0, 10);

	/** {@code properties}: a plant's, as {@link ModBlocks} makes them (no collision, broken at a touch). */
	public SeedlingBlock(Properties properties) {
		super(properties);
	}

	/** On any fallen log, and where plants grow. */
	@Override
	protected boolean mayPlaceOn(BlockState state, BlockGetter level, BlockPos pos) {
		return state.getBlock() instanceof FallenLogBlock || state.is(BlockTags.SUPPORTS_VEGETATION);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}
}
