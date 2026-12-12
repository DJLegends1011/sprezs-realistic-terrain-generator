package dev.terraintool.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.terraintool.block.PlantGround;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Sugar cane stands on dirt or sand, and, as on 26.3 (supports_sugar_cane), on the mod's soil
 * and sand layers ({@link PlantGround#SUGAR_CANE}); it still needs water beside its ground, as
 * vanilla's does.
 */
@Mixin(SugarCaneBlock.class)
abstract class SugarCaneBlockMixin {
	@WrapOperation(method = "canSurvive", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/block/state/BlockState;is(Lnet/minecraft/tags/TagKey;)Z"))
	private boolean terraintool$onLayers(BlockState below, TagKey<Block> tag, Operation<Boolean> original) {
		return original.call(below, tag) || BlockTags.DIRT.equals(tag) && below.is(PlantGround.SUGAR_CANE);
	}
}
