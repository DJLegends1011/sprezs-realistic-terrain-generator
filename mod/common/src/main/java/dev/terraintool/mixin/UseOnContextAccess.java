package dev.terraintool.mixin;

import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Where a click landed, for a layer deciding whether it gives way to a block placed ({@code LayerBlock.canBeReplaced}). */
@Mixin(UseOnContext.class)
public interface UseOnContextAccess {
	/** The click's hit: the block that was clicked, the face and the point on it. */
	@Invoker("getHitResult")
	BlockHitResult terraintool$hit();
}
