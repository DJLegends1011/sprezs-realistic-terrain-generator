package dev.terraintool.mixin;

import net.minecraft.util.ThreadingDetector;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every chunk section holds two paletted containers (its blocks and its biomes), and each made
 * its own threading detector: a semaphore and a lock that never wait, there only to crash the
 * game early if two threads touch one container at once. Our worlds are 68 sections tall, so at
 * render distance 32 with Distant Horizons that was 1.8 million detectors, about 330 MB of a
 * 3.4 GB heap, most of them in empty sky. While an SRTG world is open, the containers made share
 * one that is never used; in other worlds each has its own, as in vanilla (and so do all with
 * {@code -Dterraintool.threadingDetectors=true}).
 */
@Mixin(PalettedContainer.class)
abstract class PalettedContainerMixin {
	/** Whether each container keeps a detector of its own, as in vanilla (the system property above). */
	@Unique
	private static final boolean VANILLA = Boolean.getBoolean("terraintool.threadingDetectors");
	/** The one detector every container holds in place of its own; nothing ever locks it. */
	@Unique
	private static final ThreadingDetector UNUSED = new ThreadingDetector("PalettedContainer");

	/** The container's detector (vanilla's, or UNUSED). */
	@Shadow
	@Final
	private ThreadingDetector threadingDetector;

	/** A container made while an SRTG world is open takes the shared detector where it would have made its own. */
	@Redirect(method = "<init>*", at = @At(value = "NEW", target = "(Ljava/lang/String;)Lnet/minecraft/util/ThreadingDetector;"))
	private ThreadingDetector terraintool$shared(String name) {
		return VANILLA || dev.terraintool.world.TerrainWorld.current() == null ? new ThreadingDetector(name) : UNUSED;
	}

	/** Taking the lock of a container holding the shared detector does nothing, so it is never touched. */
	@Inject(method = "acquire", at = @At("HEAD"), cancellable = true)
	private void terraintool$acquire(CallbackInfo ci) {
		if (threadingDetector == UNUSED) {
			ci.cancel();
		}
	}

	/** Nor does letting it go. */
	@Inject(method = "release", at = @At("HEAD"), cancellable = true)
	private void terraintool$release(CallbackInfo ci) {
		if (threadingDetector == UNUSED) {
			ci.cancel();
		}
	}
}
