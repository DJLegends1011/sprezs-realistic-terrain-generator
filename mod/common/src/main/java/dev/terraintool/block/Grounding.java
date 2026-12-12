package dev.terraintool.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.AbstractCandleBlock;
import net.minecraft.world.level.block.BambooSaplingBlock;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.BannerBlock;
import net.minecraft.world.level.block.BasePressurePlateBlock;
import net.minecraft.world.level.block.BaseTorchBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RedstoneWireBlock;
import net.minecraft.world.level.block.RedstoneWallTorchBlock;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Plants, fallen logs, carpets, torches and the like standing on a layer block sit on its surface rather than floating at
 * the block boundary above it. A plant (or a stack of them: tall flowers, sugar cane, cactus, bamboo)
 * is drawn and hit-tested {@link #sink} blocks lower; it still occupies its own block space.
 * Rendering applies it in the client's model wrapper, shapes in {@code BlockStateBaseMixin}.
 */
public final class Grounding {
	/** Tallest stack walked down. Renderers only see one section around the one being built. */
	private static final int MAX_STACK = 16;

	private Grounding() {}

	/**
	 * Whether a block rests on the ground and so should follow a layer's surface: plants, fallen logs, and
	 * the small things that stand on a full face (torches, lanterns, candles, standing signs,
	 * banners and heads, redstone dust, pressure plates, flower pots). Rails stay put: carts ride
	 * at the block's own height.
	 */
	public static boolean rests(BlockState state) {
		Block b = state.getBlock();
		return b instanceof VegetationBlock || b instanceof FallenLogBlock || b instanceof SugarCaneBlock || b instanceof CactusBlock
				|| b instanceof BambooSaplingBlock || b instanceof BambooStalkBlock || b instanceof CarpetBlock
				|| (b instanceof BaseTorchBlock && !(b instanceof WallTorchBlock) && !(b instanceof RedstoneWallTorchBlock))
				|| (b instanceof LanternBlock && !state.getValue(LanternBlock.HANGING))
				|| b instanceof AbstractCandleBlock || b instanceof StandingSignBlock || b instanceof BannerBlock
				|| b instanceof SkullBlock || b instanceof RedstoneWireBlock || b instanceof BasePressurePlateBlock
				|| b instanceof FlowerPotBlock;
	}

	/** The layer block the resting block (or stack) at {@code pos} stands on, if any. */
	public static BlockPos ground(BlockGetter level, BlockPos pos) {
		BlockPos.MutableBlockPos p = pos.mutable();
		for (int i = 0; i < MAX_STACK; i++) {
			BlockState below = level.getBlockState(p.move(Direction.DOWN));
			if (below.getBlock() instanceof LayerBlock) {
				return p.immutable();
			}
			if (!rests(below)) {
				return null;
			}
		}
		return null;
	}

	/** How far the resting block at {@code pos} sinks: the gap above the layer block it stands on, if any, and above any fallen log under it. */
	public static double sink(BlockGetter level, BlockPos pos) {
		BlockPos.MutableBlockPos p = pos.mutable();
		double logs = 0;
		for (int i = 0; i < MAX_STACK; i++) {
			BlockState below = level.getBlockState(p.move(Direction.DOWN));
			if (below.getBlock() instanceof LayerBlock) {
				return logs + LayerBlock.gap(below);
			}
			if (!rests(below)) {
				return logs;
			}
			logs += logGap(below);
		}
		return logs;
	}

	/** The space above a fallen log's top in its block (0 for anything else). */
	private static double logGap(BlockState state) {
		return state.getBlock() instanceof FallenLogBlock ? 1 - state.getValue(FallenLogBlock.THICKNESS) / 8.0 : 0;
	}

	/** How much of a resting block's drop comes from fallen logs under it (on top of the ground's). */
	public static double logsUnder(BlockGetter level, BlockPos pos) {
		BlockPos.MutableBlockPos p = pos.mutable();
		double logs = 0;
		for (int i = 0; i < MAX_STACK; i++) {
			BlockState below = level.getBlockState(p.move(Direction.DOWN));
			if (!rests(below)) {
				return logs;
			}
			logs += logGap(below);
		}
		return logs;
	}
}
