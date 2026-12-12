package dev.terraintool.mixin;

import dev.terraintool.block.PlantGround;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 1.21.1's plants (grass, ferns, flowers, saplings, tall flowers, berry bushes, and the azalea,
 * mangrove propagule, wither rose and nether plants, which add their own ground to this) stand on
 * dirt and farmland; 26.3's stand on its supports_vegetation tag, which the mod fills with its
 * soil layers. Here they stand on those too ({@link PlantGround#VEGETATION}); vanilla's rule
 * holds otherwise. Kinds with a ground of their own (crops, mushrooms, the dead bush) don't ask
 * this one.
 */
@Mixin(BushBlock.class)
abstract class BushBlockMixin {
	@Inject(method = "mayPlaceOn", at = @At("HEAD"), cancellable = true)
	private void terraintool$onLayers(BlockState state, BlockGetter level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		if (state.is(PlantGround.VEGETATION)) {
			cir.setReturnValue(true);
		}
	}
}
