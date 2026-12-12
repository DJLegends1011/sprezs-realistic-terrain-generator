package dev.terraintool.mixin;

import dev.terraintool.block.LayerBlock;
import dev.terraintool.block.SmoothGround;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Snow layers and the mod's layers. Snow is part of the smooth ground, as the mod's loose layers
 * are: it hides only the face beneath it (the client draws its top sloped, see
 * {@code LayerBlock#getOcclusionShape}) and is walked on as drawn, a layer soft as vanilla's
 * snow is ({@link SmoothGround#collision}). And a layer
 * of snow that settles on one of the mod's layers (falling snow, or placed) covers it instead
 * ({@link LayerBlock#SNOWY}): a snow block above a partial layer would float over its surface.
 * Layers are tagged {@code snow_layer_can_survive_on}, so snow falls on them at all.
 */
@Mixin(SnowLayerBlock.class)
abstract class SnowLayerBlockMixin extends Block {
	/** Never run: it is here because the mixin extends {@code Block}, to override its methods. */
	SnowLayerBlockMixin(Properties properties) {
		super(properties);
	}

	/** Snow hides only the face beneath it, as a smooth layer does. */
	@Override
	protected VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
		return LayerBlock.FLOOR;
	}

	/**
	 * Where the ground is smooth, snow is walked on as drawn, a layer lower than its surface, and
	 * is solid up to what stands on it ({@link LayerBlock#filled}). Asked of something that isn't
	 * a level (a lone chunk), or where the terrain is blocky, vanilla's collision stands; during
	 * world generation, where neighbours mustn't be read, it has none.
	 */
	@Inject(method = "getCollisionShape", at = @At("HEAD"), cancellable = true)
	private void terraintool$walkSmooth(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context,
			CallbackInfoReturnable<VoxelShape> cir) {
		if (level instanceof CollisionGetter && SmoothGround.smooth(state)) {
			cir.setReturnValue(LayerBlock.filled(SmoothGround.collision(level, pos, 1 / 8F, Shapes.empty()), level, pos));
		}
	}

	/**
	 * On the server, a single layer of snow that lands on one of the mod's layers is taken away
	 * again and the layer under it made snowy instead.
	 */
	@Override
	protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
		super.onPlace(state, level, pos, oldState, movedByPiston);
		if (level.isClientSide() || state.getValue(SnowLayerBlock.LAYERS) != 1) {
			return;
		}
		BlockState ground = level.getBlockState(pos.below());
		if (ground.getBlock() instanceof LayerBlock) {
			level.removeBlock(pos, false);
			if (!ground.getValue(LayerBlock.SNOWY)) {
				level.setBlockAndUpdate(pos.below(), ground.setValue(LayerBlock.SNOWY, true));
			}
		}
	}
}
