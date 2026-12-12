package dev.terraintool.block;

import java.util.EnumMap;
import java.util.Map;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Fallen leaves on the forest floor, over one to four quarters of the block ({@link #AMOUNT}),
 * turned by {@link #FACING}: 26.3's leaf litter, which 1.21.1 hasn't (the mod's block of that
 * name was vanilla's on 26.3), with its states, so the mod's models draw it the same. It lies on
 * any sturdy top and on the layers (drawn on their surface, see {@link Grounding}); more of it
 * placed on it covers another quarter.
 */
public class LeafLitterBlock extends BushBlock {
	/** 1.21.1 asks every block for its codec. */
	public static final MapCodec<LeafLitterBlock> CODEC = simpleCodec(LeafLitterBlock::new);
	/** Which way it is turned: its first quarter's side. */
	public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
	/** The quarters covered, named as 26.3's (segment_amount). */
	public static final IntegerProperty AMOUNT = IntegerProperty.create("segment_amount", 1, 4);
	/** Each facing's first quarter: north's is the north-west one, and each turn a quarter clockwise. */
	private static final Map<Direction, VoxelShape> QUARTERS = new EnumMap<>(Map.of(
			Direction.NORTH, Block.box(0, 0, 0, 8, 1, 8),
			Direction.EAST, Block.box(8, 0, 0, 16, 1, 8),
			Direction.SOUTH, Block.box(8, 0, 8, 16, 1, 16),
			Direction.WEST, Block.box(0, 0, 8, 8, 1, 16)));
	/** Each state's outline, once asked for. */
	private static final Map<BlockState, VoxelShape> SHAPES = new java.util.concurrent.ConcurrentHashMap<>();

	/** {@code properties}: a ground plant's ({@link ModBlocks}). Starts as one quarter, facing north. */
	public LeafLitterBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(AMOUNT, 1));
	}

	@Override
	protected MapCodec<LeafLitterBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, AMOUNT);
	}

	/** The quarters it covers, from its facing's on round counter-clockwise, as one box around them (as 26.3's). */
	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPES.computeIfAbsent(state, s -> {
			VoxelShape shape = Shapes.empty();
			Direction d = s.getValue(FACING);
			for (int i = 0; i < s.getValue(AMOUNT); i++) {
				shape = Shapes.or(shape, QUARTERS.get(d));
				d = d.getCounterClockWise();
			}
			return Shapes.create(shape.bounds());
		});
	}

	/** On any sturdy top, as 26.3's, and on the layers, whose tops aren't full. */
	@Override
	protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
		BlockPos below = pos.below();
		BlockState ground = level.getBlockState(below);
		return ground.getBlock() instanceof LayerBlock || ground.isFaceSturdy(level, below, Direction.UP);
	}

	@Override
	protected boolean canBeReplaced(BlockState state, BlockPlaceContext context) {
		if (!context.isSecondaryUseActive() && context.getItemInHand().is(asItem()) && state.getValue(AMOUNT) < 4) {
			return true;
		}
		return super.canBeReplaced(state, context);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState there = context.getLevel().getBlockState(context.getClickedPos());
		return there.is(this) ? there.setValue(AMOUNT, Math.min(4, there.getValue(AMOUNT) + 1))
				: defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
	}

	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		return state.rotate(mirror.getRotation(state.getValue(FACING)));
	}
}
