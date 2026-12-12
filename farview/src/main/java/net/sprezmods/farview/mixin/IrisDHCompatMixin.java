package net.sprezmods.farview.mixin;

import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.pipeline.WorldRenderingPipeline;
import net.sprezmods.farview.IrisFar;
import net.sprezmods.farview.IrisFarHooks;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Iris, if installed: the far view stands in for Distant Horizons (IrisFar). Iris's part for it
 * (DHCompat) says there is far terrain, how far it reaches, its projection and depth, and makes the
 * far view's programs with each pack's pipeline; all of it only while the far view is wanted and
 * Distant Horizons isn't there. In Far View's mixins for other mods (sprezfarview.compat.mixins.json),
 * which may fail to apply to a version of Iris without stopping the game: the far view is then
 * drawn without the pack.
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.compat.dh.DHCompat", remap = false)
abstract class IrisDHCompatMixin {
	/** Whether there is far terrain to draw: yes while the far view stands in. */
	@Inject(method = "hasRenderingEnabled", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private static void sprezfarview$enabled(CallbackInfoReturnable<Boolean> cir) {
		if (IrisFar.standsIn()) {
			cir.setReturnValue(true);
		}
	}

	/**
	 * Each frame: there is far terrain while the far view stands in, and the pack is built again
	 * if that has changed since it was built (IrisFar.checkFrame).
	 */
	@Inject(method = "checkFrame", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private static void sprezfarview$frame(CallbackInfoReturnable<Boolean> cir) {
		if (IrisFar.checkFrame()) {
			cir.setReturnValue(true);
		}
	}

	/** The far terrain's far plane (blocks): the far view's. */
	@Inject(method = "getFarPlane", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private static void sprezfarview$farPlane(CallbackInfoReturnable<Float> cir) {
		if (IrisFar.standsIn()) {
			cir.setReturnValue(IrisFar.farPlane());
		}
	}

	/** The far terrain's near plane (blocks): the far view's. */
	@Inject(method = "getNearPlane", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private static void sprezfarview$nearPlane(CallbackInfoReturnable<Float> cir) {
		if (IrisFar.standsIn()) {
			cir.setReturnValue(IrisFar.nearPlane());
		}
	}

	/** How far the far terrain reaches (blocks): the far view's reach. */
	@Inject(method = "getRenderDistance", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private static void sprezfarview$renderDistance(CallbackInfoReturnable<Integer> cir) {
		if (IrisFar.standsIn()) {
			cir.setReturnValue(IrisFar.renderDistance());
		}
	}

	/** The far terrain's projection: the far view's. */
	@Inject(method = "getProjection()Lorg/joml/Matrix4f;", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private static void sprezfarview$projection(CallbackInfoReturnable<Matrix4f> cir) {
		Matrix4f projection;
		if (IrisFar.standsIn() && (projection = IrisFarHooks.projection()) != null) {
			cir.setReturnValue(projection);
		}
	}

	/** While the far view stands in, the pack isn't said to be incompatible. */
	@Inject(method = "lastPackIncompatible", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private static void sprezfarview$compatible(CallbackInfoReturnable<Boolean> cir) {
		if (IrisFar.standsIn()) {
			cir.setReturnValue(false);
		}
	}

	/** As a pack's pipeline's DHCompat is made: the far view's programs made with it. */
	@Inject(method = "<init>(Lnet/irisshaders/iris/pipeline/IrisRenderingPipeline;Z)V", at = @At("RETURN"), remap = false, require = 0)
	private void sprezfarview$created(IrisRenderingPipeline pipeline, boolean renderShadows, CallbackInfo ci) {
		IrisFarHooks.created(pipeline);
	}

	/** The same, in the versions of Iris whose DHCompat is given any pipeline (only a shader pack's has programs). */
	@Inject(method = "<init>(Lnet/irisshaders/iris/pipeline/WorldRenderingPipeline;Z)V", at = @At("RETURN"), remap = false, require = 0)
	private void sprezfarview$createdForAny(WorldRenderingPipeline pipeline, boolean renderShadows, CallbackInfo ci) {
		if (pipeline instanceof IrisRenderingPipeline p) {
			IrisFarHooks.created(p);
		}
	}

	/** As the pipeline is cleared: the far view's programs freed. */
	@Inject(method = "clearPipeline", at = @At("HEAD"), remap = false, require = 0)
	private void sprezfarview$cleared(CallbackInfo ci) {
		IrisFarHooks.cleared();
	}

	/** The far terrain's depth texture: the far view's (0 while it isn't drawn through the pack). */
	@Inject(method = "getDepthTex", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private void sprezfarview$depth(CallbackInfoReturnable<Integer> cir) {
		if (IrisFar.standsIn()) {
			cir.setReturnValue(IrisFarHooks.depthTexture());
		}
	}

	/** The same without the water. */
	@Inject(method = "getDepthTexNoTranslucent", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private void sprezfarview$depthNoWater(CallbackInfoReturnable<Integer> cir) {
		if (IrisFar.standsIn()) {
			cir.setReturnValue(IrisFarHooks.depthTextureNoWater());
		}
	}
}
