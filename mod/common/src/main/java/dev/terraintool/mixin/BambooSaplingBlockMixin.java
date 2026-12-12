package dev.terraintool.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.terraintool.block.PlantGround;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.BambooSaplingBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A bamboo shoot stands on bamboo_plantable_on, and, as on 26.3 (supports_bamboo), on the mod's
 * soil, sand and gravel layers ({@link PlantGround#BAMBOO}). The grown stalk: {@code BambooStalkBlockMixin}.
 */
@Mixin(BambooSaplingBlock.class)
abstract class BambooSaplingBlockMixin {
	@WrapOperation(method = "canSurvive", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/block/state/BlockState;is(Lnet/minecraft/tags/TagKey;)Z"))
	private boolean terraintool$onLayers(BlockState below, TagKey<Block> tag, Operation<Boolean> original) {
		return original.call(below, tag) || BlockTags.BAMBOO_PLANTABLE_ON.equals(tag) && below.is(PlantGround.BAMBOO);
	}
}
