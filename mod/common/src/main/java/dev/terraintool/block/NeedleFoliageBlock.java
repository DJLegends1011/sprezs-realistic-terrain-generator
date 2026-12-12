package dev.terraintool.block;

import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.sounds.AmbientLeavesBlockSoundPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/**
 * Conifer foliage: sprays that reach out from the trunk ({@link #FACING}, the way out) and
 * droop, or point up at the top of the tree. World generation sets the facing from where the
 * block is in the crown; placed by hand it faces away from the player.
 */
public class NeedleFoliageBlock extends FoliageBlock {
	/** The way its spray reaches: out to one of the four sides, or up (never down). */
	public static final EnumProperty<Direction> FACING = EnumProperty.create("facing", Direction.class,
			Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.UP);

	/** The arguments are {@link FoliageBlock}'s. Starts facing north. */
	public NeedleFoliageBlock(float particleChance, ParticleOptions particle, AmbientLeavesBlockSoundPlayer ambient, Properties properties) {
		super(particleChance, particle, ambient, properties);
		registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		builder.add(FACING);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState state = super.getStateForPlacement(context);
		return state == null ? null : state.setValue(FACING, context.getHorizontalDirection());
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
	}

	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
	}
}
