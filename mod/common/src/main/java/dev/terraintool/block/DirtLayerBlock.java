package dev.terraintool.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Dirt layers turn to grass from nearby grass. Grass layers spread onto them themselves
 * ({@link GrassLayerBlock}); vanilla grass blocks only spread onto full dirt, so a dirt layer
 * takes grass from them instead. A grass block tries 4 of its 45 neighbour offsets per random
 * tick; a dirt layer tries the 4 mirrored offsets, which gives the same rate.
 */
public class DirtLayerBlock extends LayerBlock {
	/** {@code properties} must tick at random: a random tick is when it looks for grass to take. */
	public DirtLayerBlock(Properties properties) {
		super(properties);
	}

	/** Melts its snow in torchlight ({@link #melt}) and does no more that tick; else looks for grass nearby. */
	@Override
	protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		if (melt(state, level, pos)) {
			return;
		}
		for (int i = 0; i < 4; i++) {
			// Vanilla spreads to offsets with dy in [-3, 1], so sources sit at dy in [-1, 3].
			BlockPos source = pos.offset(random.nextInt(3) - 1, random.nextInt(5) - 1, random.nextInt(3) - 1);
			BlockState grass = level.getBlockState(source);
			if (grass.is(Blocks.GRASS_BLOCK) && level.getMaxLocalRawBrightness(source.above()) >= 9
					&& GrassLayerBlock.canStayAlive(grass, level, source)) {
				GrassLayerBlock.spreadTo(level, pos);
				return;
			}
		}
	}
}
