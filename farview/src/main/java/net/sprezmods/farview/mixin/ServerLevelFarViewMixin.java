package net.sprezmods.farview.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.sprezmods.farview.source.EditedChunks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Says while a server's level is ticking a chunk on its own (EditedChunks.Weather): its weather and
 * its random ticks, where grass spreads and dies back, leaves fall, ice forms and melts and
 * saplings grow. What changes then isn't anyone's build, so LevelChunkFarViewMixin doesn't mark the
 * chunk for it. Nothing the game does is changed.
 */
@Mixin(ServerLevel.class)
abstract class ServerLevelFarViewMixin implements EditedChunks.Weather {
	/** Whether a chunk is being ticked on its own (on the server's thread). */
	@Unique
	private boolean sprezfarview$weathering;

	@Inject(method = "tickChunk", at = @At("HEAD"))
	private void sprezfarview$weatherFrom(LevelChunk chunk, int randomTickSpeed, CallbackInfo ci) {
		sprezfarview$weathering = true;
	}

	@Inject(method = "tickChunk", at = @At("RETURN"))
	private void sprezfarview$weatherTo(LevelChunk chunk, int randomTickSpeed, CallbackInfo ci) {
		sprezfarview$weathering = false;
	}

	@Override
	public boolean sprezfarview$weathering() {
		return sprezfarview$weathering;
	}
}
