package dev.terraintool.client.mixin;

import java.util.function.Predicate;

import dev.terraintool.client.SharedMultiParts;
import net.minecraft.client.renderer.block.model.multipart.Selector;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A part of one of SRTG's multipart models makes its condition once, where vanilla makes it again
 * each time it is asked: once for each of the block's states as their models are grouped, and
 * again as each is baked ({@link SharedMultiParts}).
 */
@Mixin(Selector.class)
abstract class SelectorMixin {
	/** The condition made, and the block's states it was made for (null till then, and for other blocks' parts). */
	@Unique
	private volatile SharedMultiParts.Condition terraintool$condition;

	/** Answers with the condition already made for the same block. */
	@Inject(method = "getPredicate", at = @At("HEAD"), cancellable = true)
	private void terraintool$made(StateDefinition<Block, BlockState> definition, CallbackInfoReturnable<Predicate<BlockState>> cir) {
		SharedMultiParts.Condition made = terraintool$condition;
		if (made != null && made.definition() == definition) {
			cir.setReturnValue(made.predicate());
		}
	}

	/** Keeps the condition just made, if the part is one of SRTG's blocks'. */
	@Inject(method = "getPredicate", at = @At("RETURN"))
	private void terraintool$keep(StateDefinition<Block, BlockState> definition, CallbackInfoReturnable<Predicate<BlockState>> cir) {
		if (terraintool$condition == null && cir.getReturnValue() != null && SharedMultiParts.ours(definition)) {
			terraintool$condition = new SharedMultiParts.Condition(definition, cir.getReturnValue());
		}
	}
}
