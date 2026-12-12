package dev.terraintool.client.mixin;

import dev.terraintool.client.ClientWorldGuard;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Create World: an SRTG world isn't made where the generator can't run, and the player is told why. */
@Mixin(CreateWorldScreen.class)
abstract class CreateWorldScreenMixin {
	@Shadow
	public abstract WorldCreationUiState getUiState();

	/** Create World pressed: stops if the world can't be made here ({@link ClientWorldGuard#stopCreate}). */
	@Inject(method = "onCreate", at = @At("HEAD"), cancellable = true)
	private void terraintool$noGenerator(CallbackInfo ci) {
		if (ClientWorldGuard.stopCreate(getUiState().getSettings(), (Screen) (Object) this)) {
			ci.cancel();
		}
	}
}
