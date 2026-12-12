package net.sprezmods.farview.mixin;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.sprezmods.farview.FarView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sodium, if installed, with the far view: water at the render distance's edge isn't walled toward
 * the chunks past it the client doesn't hold (they read as air; the walls, seen through the
 * water's top, made a pale line round every lake there, under a shader pack too).
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.DefaultFluidRenderer", remap = false)
abstract class SodiumFluidEdgeMixin {
	@Inject(method = "isFluidSideExposed", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private void sprezfarview$edge(BlockAndTintGetter world, BlockState state, BlockPos neighbour, Direction dir, float height, CallbackInfoReturnable<Boolean> cir) {
		if (dir.getAxis() != Direction.Axis.Y && FarView.active() && !FarView.clientHolds(neighbour.getX() >> 4, neighbour.getZ() >> 4)) {
			cir.setReturnValue(false);
		}
	}
}
