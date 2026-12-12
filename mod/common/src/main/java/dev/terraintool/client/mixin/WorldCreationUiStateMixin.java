package dev.terraintool.client.mixin;

import dev.terraintool.client.CustomizeContinentsScreen;
import net.minecraft.client.gui.screens.worldselection.PresetEditor;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The world creation screen's Customize button for the world type (Sprez's Realistic Terrain Generator)
 * (vanilla's editors are kept in a fixed map by world preset).
 */
@Mixin(WorldCreationUiState.class)
abstract class WorldCreationUiStateMixin {
	/**
	 * The chosen world type's editor asked for: ours ({@link CustomizeContinentsScreen}) where the
	 * type is the mod's, else vanilla's as ever.
	 */
	@Inject(method = "getPresetEditor", at = @At("HEAD"), cancellable = true)
	private void terraintool$customizeContinents(CallbackInfoReturnable<PresetEditor> cir) {
		WorldCreationUiState.WorldTypeEntry type = ((WorldCreationUiState) (Object) this).getWorldType();
		if (type != null && type.preset() != null && type.preset().is(CustomizeContinentsScreen.PRESET)) {
			cir.setReturnValue(CustomizeContinentsScreen::new);
		}
	}
}
