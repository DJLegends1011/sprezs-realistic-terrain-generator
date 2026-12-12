package dev.terraintool.block;

import java.util.List;
import java.util.Optional;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A low plant of the mod's (heather, sedge, field flowers...): 26.3's bush, which 1.21.1 hasn't.
 * No collision, broken at a touch, and bone meal spreads it to a free spot beside it where it
 * can grow. It grows where 26.3's plants do ({@link PlantGround#vegetation}).
 */
public class LowPlantBlock extends BushBlock implements BonemealableBlock {
	/** 1.21.1 asks every block for its codec. */
	public static final MapCodec<LowPlantBlock> CODEC = simpleCodec(LowPlantBlock::new);
	/** Its outline: the whole block, 13 pixels high. */
	private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 13, 16);

	/** {@code properties}: a ground plant's ({@link ModBlocks}). */
	public LowPlantBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected MapCodec<LowPlantBlock> codec() {
		return CODEC;
	}

	@Override
	protected boolean mayPlaceOn(BlockState state, BlockGetter level, BlockPos pos) {
		return PlantGround.vegetation(state);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}

	/** A free spot beside it, in the given order, where it could grow. */
	private Optional<BlockPos> spot(List<Direction> directions, LevelReader level, BlockPos pos) {
		BlockState plant = defaultBlockState();
		for (Direction d : directions) {
			BlockPos next = pos.relative(d);
			if (level.isEmptyBlock(next) && plant.canSurvive(level, next)) {
				return Optional.of(next);
			}
		}
		return Optional.empty();
	}

	@Override
	public boolean isValidBonemealTarget(LevelReader level, BlockPos pos, BlockState state) {
		return spot(Direction.Plane.HORIZONTAL.stream().toList(), level, pos).isPresent();
	}

	@Override
	public boolean isBonemealSuccess(Level level, RandomSource random, BlockPos pos, BlockState state) {
		return true;
	}

	@Override
	public void performBonemeal(ServerLevel level, RandomSource random, BlockPos pos, BlockState state) {
		spot(Direction.Plane.HORIZONTAL.shuffledCopy(random), level, pos).ifPresent(p -> level.setBlockAndUpdate(p, defaultBlockState()));
	}
}
