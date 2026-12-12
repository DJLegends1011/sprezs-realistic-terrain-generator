package dev.terraintool.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.terraintool.block.PlantGround;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Bamboo stands, and is planted, on bamboo_plantable_on, and, as on 26.3 (supports_bamboo), on
 * the mod's soil, sand and gravel layers ({@link PlantGround#BAMBOO}): both where it is placed
 * and where it is checked after.
 */
@Mixin(BambooStalkBlock.class)
abstract class BambooStalkBlockMixin {
	@WrapOperation(method = { "canSurvive", "getStateForPlacement" }, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/block/state/BlockState;is(Lnet/minecraft/tags/TagKey;)Z"), require = 2)
	private boolean terraintool$onLayers(BlockState below, TagKey<Block> tag, Operation<Boolean> original) {
		return original.call(below, tag) || BlockTags.BAMBOO_PLANTABLE_ON.equals(tag) && below.is(PlantGround.BAMBOO);
	}
}
