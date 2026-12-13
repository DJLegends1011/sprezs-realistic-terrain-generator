package dev.terraintool.client.mixin;

import java.util.List;
import java.util.function.Predicate;

import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.MultiPartBakedModel;
import net.minecraft.world.level.block.state.BlockState;
import org.apache.commons.lang3.tuple.Pair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A baked multipart model's parts ({@code MultiPartMixin}). */
@Mixin(MultiPartBakedModel.class)
public interface MultiPartBakedModelAccess {
	/** Its parts, each a condition on the block state and the model drawn where it holds; never changed once baked. */
	@Accessor("selectors")
	List<Pair<Predicate<BlockState>, BakedModel>> terraintool$parts();
}
