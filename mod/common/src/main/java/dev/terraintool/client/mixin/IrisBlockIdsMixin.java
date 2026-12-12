package dev.terraintool.client.mixin;

import dev.terraintool.client.ShaderBlockIds;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Iris, if installed: our blocks share their vanilla counterparts' shader IDs (see {@link ShaderBlockIds}). */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings", remap = false)
abstract class IrisBlockIdsMixin {
	/** The IDs Iris is about to set from a shader pack, with ours added. */
	@ModifyVariable(method = "setBlockStateIds", at = @At("HEAD"), argsOnly = true, require = 0, remap = false)
	private Object2IntMap<BlockState> terraintool$withOurs(Object2IntMap<BlockState> ids) {
		return ShaderBlockIds.withOurs(ids);
	}
}
