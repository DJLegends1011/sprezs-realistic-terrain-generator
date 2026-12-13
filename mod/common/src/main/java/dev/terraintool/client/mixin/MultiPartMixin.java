package dev.terraintool.client.mixin;

import java.util.function.Function;

import dev.terraintool.client.SharedMultiParts;
import net.minecraft.client.renderer.block.model.multipart.MultiPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.client.resources.model.MultiPartBakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * One of SRTG's multipart models is baked once: every state of its block after the first gets a
 * model of its own sharing the parts the first bake made, where vanilla bakes them all again for
 * each ({@link SharedMultiParts}). The parts' own models came from the baker's cache either way.
 */
@Mixin(MultiPart.class)
abstract class MultiPartMixin {
	/** The block's states. */
	@Shadow
	@Final
	private StateDefinition<Block, BlockState> definition;

	/** The parts the first bake made (null till then, and for other blocks' models). */
	@Unique
	private volatile SharedMultiParts.Parts terraintool$parts;

	/** A bake with the same transform as the first: a new model with the first one's parts. */
	@Inject(method = "bake", at = @At("HEAD"), cancellable = true)
	private void terraintool$baked(ModelBaker baker, Function<Material, TextureAtlasSprite> sprites, ModelState transform,
			ResourceLocation location, CallbackInfoReturnable<BakedModel> cir) {
		SharedMultiParts.Parts baked = terraintool$parts;
		if (baked != null && baked.transform() == transform) {
			cir.setReturnValue(new MultiPartBakedModel(baked.parts()));
		}
	}

	/** Keeps the parts of the first bake of one of SRTG's blocks (if it made vanilla's model: another mod may make its own). */
	@Inject(method = "bake", at = @At("RETURN"))
	private void terraintool$keep(ModelBaker baker, Function<Material, TextureAtlasSprite> sprites, ModelState transform,
			ResourceLocation location, CallbackInfoReturnable<BakedModel> cir) {
		if (terraintool$parts == null && cir.getReturnValue() != null && cir.getReturnValue().getClass() == MultiPartBakedModel.class
				&& SharedMultiParts.ours(definition)) {
			terraintool$parts = new SharedMultiParts.Parts(transform, ((MultiPartBakedModelAccess) cir.getReturnValue()).terraintool$parts());
		}
	}
}
