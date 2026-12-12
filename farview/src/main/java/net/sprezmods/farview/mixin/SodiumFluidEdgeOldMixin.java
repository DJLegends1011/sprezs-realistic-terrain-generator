package net.sprezmods.farview.mixin;

import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.sprezmods.farview.FarView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The same as SodiumFluidEdgeMixin for the Sodiums of 1.21.1 and 1.20.1 (Sodium 0.8, Sodium 0.5 and
 * Embeddium, the last two under Sodium's old package), whose water asks isSideExposed of its own
 * block and a way: water at the render distance's edge isn't walled toward the chunks past it the
 * client doesn't hold (under a shader pack, see-through water showed those walls as a dark
 * staircase along every lake there).
 */
@Pseudo
@Mixin(targets = { "net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.DefaultFluidRenderer",
		"me.jellysquid.mods.sodium.client.render.chunk.compile.pipeline.FluidRenderer" }, remap = false)
abstract class SodiumFluidEdgeOldMixin {
	@Inject(method = "isSideExposed", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private void sprezfarview$edge(BlockAndTintGetter world, int x, int y, int z, Direction dir, float height, CallbackInfoReturnable<Boolean> cir) {
		if (dir.getAxis() != Direction.Axis.Y && FarView.active() && !FarView.clientHolds(x + dir.getStepX() >> 4, z + dir.getStepZ() >> 4)) {
			cir.setReturnValue(false);
		}
	}
}
