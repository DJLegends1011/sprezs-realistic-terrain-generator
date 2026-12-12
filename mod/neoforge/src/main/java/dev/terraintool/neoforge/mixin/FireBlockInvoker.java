package dev.terraintool.neoforge.mixin;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Fire's table of what burns how readily (private in vanilla), for the mod's blocks. */
@Mixin(FireBlock.class)
public interface FireBlockInvoker {
	/** Vanilla's private {@code FireBlock.setFlammable}, to be called on the fire block itself. */
	@Invoker("setFlammable")
	void terraintool$setFlammable(Block block, int igniteOdds, int burnOdds);
}
