package dev.terraintool.forge.mixin;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Fire's table of what burns how readily (private on 1.20.1), for the mod's blocks. */
@Mixin(FireBlock.class)
public interface FireBlockInvoker {
	@Invoker("setFlammable")
	void terraintool$setFlammable(Block block, int igniteOdds, int burnOdds);
}
