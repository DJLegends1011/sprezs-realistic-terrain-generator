package net.sprezmods.farview.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A sprite's own pixels, for the far view's colour of a block (FarColors). */
@Mixin(SpriteContents.class)
public interface SpriteContentsAccessor {
	/** The sprite's image as the game keeps it (its {@code originalImage} field). */
	@Accessor("originalImage")
	NativeImage sprezfarview$originalImage();
}
