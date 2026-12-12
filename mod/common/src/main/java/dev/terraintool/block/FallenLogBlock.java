package dev.terraintool.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A fallen trunk lying on the forest floor along x or z, 4 to 16 pixels thick, its underside
 * on the floor of its block, with moss along its top if {@link #MOSSY}. It rests on the ground
 * like a plant ({@link Grounding}): on a layer block it lies on the layer's surface and, with
 * the smooth ground, follows it, so a log several blocks long lies along the slope it fell on.
 * With nothing under it, it falls, as sand does. The terrain generator lays these in forests.
 */
public class FallenLogBlock extends FallingBlock {

	/** 26.2 asks every block for its codec (26.3 no longer does). */
	@Override
	protected com.mojang.serialization.MapCodec<? extends FallenLogBlock> codec() {
		return simpleCodec(FallenLogBlock::new);
	}

	/** The way it lies: along x or along z. */
	public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
	/** Half the trunk's width in pixels: thickness 4 is an 8-pixel log. */
	public static final IntegerProperty THICKNESS = IntegerProperty.create("thickness", 2, 8);
	/** Moss grows along its top. */
	public static final BooleanProperty MOSSY = BooleanProperty.create("mossy");
	/** Shapes by axis and thickness (those along z from index 9), each built when first asked for. */
	private static final VoxelShape[] SHAPES = new VoxelShape[2 * 9];

	/** Starts lying along x, 10 pixels thick, without moss. */
	public FallenLogBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.X).setValue(THICKNESS, 5).setValue(MOSSY, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(AXIS, THICKNESS, MOSSY);
	}

	/** A box the length of its block, as wide and as tall as the trunk is thick, on the block's floor. */
	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		int t = state.getValue(THICKNESS);
		boolean x = state.getValue(AXIS) == Direction.Axis.X;
		int key = (x ? 0 : 9) + t;
		VoxelShape shape = SHAPES[key];
		if (shape == null) {
			shape = x ? Block.box(0, 0, 8 - t, 16, 2 * t, 8 + t) : Block.box(8 - t, 0, 0, 8 + t, 2 * t, 16);
			SHAPES[key] = shape;
		}
		return shape;
	}

	/** Bark dust, for the specks that fall from it while it hangs over a gap. */
	@Override
	public int getDustColor(BlockState state, BlockGetter level, BlockPos pos) {
		return state.getMapColor(level, pos).col;
	}

	/** Laid along the way the player faces. */
	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(AXIS, context.getHorizontalDirection().getAxis());
	}

	/** A quarter turn swaps its axis; a half turn (and any mirroring) leaves it as it lies. */
	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		if (rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90) {
			return state.setValue(AXIS, state.getValue(AXIS) == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X);
		}
		return state;
	}
}
