package dev.terraintool.client.mixin.dev;

import dev.terraintool.client.DevHooks;
import dev.terraintool.client.PerfProbe;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Development only: brackets the frame's drawing (after the game has extracted what to draw) with
 * GPU timestamps while DevPerf measures ({@link PerfProbe}), and films it while a DevCine script
 * does; nothing otherwise.
 */
@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
	/** Before the frame is drawn: its start stamped for the measure, and the filming harness told. */
	@Inject(method = "render()V", at = @At("HEAD"))
	private void terraintool$frameStart(CallbackInfo ci) {
		PerfProbe.frameStart();
		DevHooks.frameStart();
	}

	/** After it is drawn: its end stamped, and the filming harness told (it reads a filmed frame back). */
	@Inject(method = "render()V", at = @At("RETURN"))
	private void terraintool$frameEnd(CallbackInfo ci) {
		PerfProbe.frameEnd();
		DevHooks.frameEnd();
	}
}
