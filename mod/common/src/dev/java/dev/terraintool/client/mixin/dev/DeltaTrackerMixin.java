package dev.terraintool.client.mixin.dev;

import dev.terraintool.client.DevHooks;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Development only: the game's clock as a DevCine script has it, a frame's worth of time a frame
 * while it films a locked shot (every frame smooth however long it took); the real clock otherwise.
 */
@Mixin(DeltaTracker.Timer.class)
abstract class DeltaTrackerMixin {
	/** The time (ms) the timer moves the game on to, as the filming script has it. */
	@ModifyVariable(method = "advanceGameTime", at = @At("HEAD"), argsOnly = true)
	private long terraintool$gameClock(long ms) {
		return DevHooks.clock(ms);
	}

	/** The same for the timer's real time, so that what runs on it keeps step with the game. */
	@ModifyVariable(method = "advanceRealTime", at = @At("HEAD"), argsOnly = true)
	private long terraintool$realClock(long ms) {
		return DevHooks.clock(ms);
	}
}
