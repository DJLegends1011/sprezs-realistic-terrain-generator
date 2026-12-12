package dev.terraintool.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.MultifaceSpreader;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

/**
 * Moss on the side of a trunk or a rock, on any faces of its block (like glow lichen). On 26.3 a
 * plain multiface block; 1.21.1's multiface block is abstract (each kind names its codec and how
 * it spreads) and can't be waterlogged unless the kind says so, so this is a kind of its own,
 * waterlogged as 26.3's multiface blocks are (as glow lichen is here). Nothing asks it to spread.
 */
public class WallMossBlock extends MultifaceBlock implements SimpleWaterloggedBlock {
	/** 1.21.1 asks every block for its codec. */
	public static final MapCodec<WallMossBlock> CODEC = simpleCodec(WallMossBlock::new);
	/** Whether there is water in its block. */
	public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
	/** How it would spread (vanilla's class asks; nothing has it spread). */
	private final MultifaceSpreader spreader = new MultifaceSpreader(this);

	/** {@code properties}: a ground plant's ({@link ModBlocks}). Starts dry. */
	public WallMossBlock(Properties properties) {
		super(properties);
		registerDefaultState(defaultBlockState().setValue(WATERLOGGED, false));
	}

	@Override
	protected MapCodec<WallMossBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		builder.add(WATERLOGGED);
	}

	@Override
	protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor, LevelAccessor level, BlockPos pos,
			BlockPos neighborPos) {
		if (state.getValue(WATERLOGGED)) {
			level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
		}
		return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
	}

	@Override
	protected FluidState getFluidState(BlockState state) {
		return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
	}

	@Override
	protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
		return state.getFluidState().isEmpty();
	}

	@Override
	public MultifaceSpreader getSpreader() {
		return spreader;
	}
}
