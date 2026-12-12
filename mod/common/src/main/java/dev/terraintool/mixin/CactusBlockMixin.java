package dev.terraintool.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.terraintool.block.PlantGround;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Cactus stands on sand, and, as on 26.3 (supports_cactus), on the mod's sand layers
 * ({@link PlantGround#CACTUS}). The rest of its rule (nothing solid beside it, no liquid above)
 * is vanilla's.
 */
@Mixin(CactusBlock.class)
abstract class CactusBlockMixin {
	@WrapOperation(method = "canSurvive", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/block/state/BlockState;is(Lnet/minecraft/tags/TagKey;)Z"))
	private boolean terraintool$onLayers(BlockState below, TagKey<Block> tag, Operation<Boolean> original) {
		return original.call(below, tag) || BlockTags.SAND.equals(tag) && below.is(PlantGround.CACTUS);
	}
}
