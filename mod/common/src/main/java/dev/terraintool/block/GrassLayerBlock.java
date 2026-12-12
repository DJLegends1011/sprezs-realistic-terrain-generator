package dev.terraintool.block;

import java.util.List;
import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.placement.VegetationPlacements;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.configurations.RandomPatchConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.lighting.LightEngine;

/**
 * Grass layers behave like grass blocks: they spread to dirt and dirt layers nearby, die back to
 * dirt layers when covered, and grow grass and flowers when bonemealed. The rules and rates
 * are vanilla's ({@code SpreadingSnowyBlock}, {@code GrassBlock}).
 */
public class GrassLayerBlock extends LayerBlock implements BonemealableBlock {
	/** {@code properties} must tick at random: a random tick is when grass spreads or dies back. */
	public GrassLayerBlock(Properties properties) {
		super(properties);
	}

	/** Vanilla's test: grass needs light to pass into it from above, and no water on it. */
	static boolean canStayAlive(BlockState state, LevelReader level, BlockPos pos) {
		if (state.getFluidState().getAmount() == 8) {
			return false; // a waterlogged layer is under water
		}
		BlockPos abovePos = pos.above();
		BlockState above = level.getBlockState(abovePos);
		if (above.is(Blocks.SNOW) && above.getValue(SnowLayerBlock.LAYERS) == 1) {
			return true;
		}
		if (above.getFluidState().getAmount() == 8) {
			return false;
		}
		return LightEngine.getLightBlockInto(level, state, pos, above, abovePos, Direction.UP, above.getLightBlock(level, abovePos)) < 15;
	}

	/** Vanilla's test for grass spreading to a place: it could live there, and no water is above it. */
	private static boolean canPropagate(BlockState grass, LevelReader level, BlockPos pos) {
		return canStayAlive(grass, level, pos) && !level.getFluidState(pos.above()).is(FluidTags.WATER);
	}

	/** Turns dirt or a dirt layer at {@code pos} into grass, if grass could live there. */
	static void spreadTo(ServerLevel level, BlockPos pos) {
		BlockState target = level.getBlockState(pos);
		BlockState grass;
		if (target.is(Blocks.DIRT)) {
			grass = Blocks.GRASS_BLOCK.defaultBlockState()
					.setValue(SnowyDirtBlock.SNOWY, level.getBlockState(pos.above()).is(BlockTags.SNOW));
		} else if (target.is(ModBlocks.DIRT_LAYER)) {
			grass = ModBlocks.GRASS_LAYER.withShapeOf(target);
		} else {
			return;
		}
		if (canPropagate(grass, level, pos)) {
			level.setBlockAndUpdate(pos, grass);
		}
	}

	/**
	 * Melts its snow in torchlight ({@link #melt}) and does no more that tick. Otherwise, as a
	 * grass block: covered, it dies back to a dirt layer of the same shape; in light, it tries four
	 * places nearby to spread to.
	 */
	@Override
	protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		if (melt(state, level, pos)) {
			return;
		}
		if (!canStayAlive(state, level, pos)) {
			level.setBlockAndUpdate(pos, ModBlocks.DIRT_LAYER.withShapeOf(state));
			return;
		}
		if (level.getMaxLocalRawBrightness(pos.above()) >= 9) {
			for (int i = 0; i < 4; i++) {
				spreadTo(level, pos.offset(random.nextInt(3) - 1, random.nextInt(5) - 3, random.nextInt(3) - 1));
			}
		}
	}

	@Override
	public boolean isValidBonemealTarget(LevelReader level, BlockPos pos, BlockState state) {
		return level.getBlockState(pos.above()).isAir() && !level.isOutsideBuildHeight(pos.above());
	}

	@Override
	public boolean isBonemealSuccess(Level level, RandomSource random, BlockPos pos, BlockState state) {
		return true;
	}

	private static boolean isGrass(BlockState state) {
		return state.is(Blocks.GRASS_BLOCK) || state.is(ModBlocks.GRASS_LAYER);
	}

	/** Vanilla's grass bonemeal walk, spreading across grass blocks and grass layers alike. */
	@Override
	public void performBonemeal(ServerLevel level, RandomSource random, BlockPos pos, BlockState state) {
		BlockPos above = pos.above();
		attempts:
		for (int i = 0; i < 128; i++) {
			BlockPos p = above;
			for (int j = 0; j < i / 16; j++) {
				p = p.offset(random.nextIntBetweenInclusive(-1, 1),
						random.nextIntBetweenInclusive(-1, 1) * random.nextInt(3) / 2,
						random.nextIntBetweenInclusive(-1, 1));
				if (!isGrass(level.getBlockState(p.below())) || level.getBlockState(p).isCollisionShapeFullBlock(level, p)) {
					continue attempts;
				}
			}
			grow(level, random, p);
		}
	}

	/**
	 * What bone meal grows at one place of its walk, as on a grass block: short grass there now and
	 * then grows on; in air, a flower of the biome one time in eight, else grass.
	 */
	private static void grow(ServerLevel level, RandomSource random, BlockPos pos) {
		BlockState current = level.getBlockState(pos);
		if (current.is(Blocks.SHORT_GRASS) && random.nextFloat() < 0.1F
				&& current.getBlock() instanceof BonemealableBlock grass && grass.isValidBonemealTarget(level, pos, current)) {
			grass.performBonemeal(level, random, pos, current);
		}
		if (!current.isAir() || level.isOutsideBuildHeight(pos)) {
			return;
		}
		if (random.nextFloat() < 0.125F) {
			// 1.21.1's grass places its biome's first flower patch's flower (it has no bone meal features).
			List<ConfiguredFeature<?, ?>> flowers = level.getBiome(pos).value().getGenerationSettings().getFlowerFeatures();
			if (!flowers.isEmpty()) {
				((RandomPatchConfiguration) flowers.get(0).config()).feature().value()
						.place(level, level.getChunkSource().getGenerator(), random, pos);
			}
		} else {
			Optional<Holder.Reference<PlacedFeature>> grass =
					level.registryAccess().lookupOrThrow(Registries.PLACED_FEATURE).get(VegetationPlacements.GRASS_BONEMEAL);
			grass.ifPresent(f -> f.value().place(level, level.getChunkSource().getGenerator(), random, pos));
		}
	}

	/** As a grass block's: bone meal makes things grow around it, not the block itself. */
	@Override
	public Type getType() {
		return Type.NEIGHBOR_SPREADER;
	}
}
