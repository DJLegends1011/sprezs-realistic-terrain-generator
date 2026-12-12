package net.sprezmods.farview.mixin;

import java.util.function.Supplier;

import net.irisshaders.iris.compat.dh.DHCompat;
import net.irisshaders.iris.gl.sampler.SamplerHolder;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.pipeline.WorldRenderingPipeline;
import net.sprezmods.farview.IrisFar;
import net.sprezmods.farview.IrisFarHooks12;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Iris 1.12 on, if installed (IrisMixins applies IrisDHCompatMixin before it): the far view stands
 * in for Distant Horizons (IrisFar). Iris's part for it (DHCompat) says there is far terrain, how far
 * it reaches and its projection, adds the pack's samplers of its depth, has the far view's programs
 * made, compiled and freed with each pack's pipeline, and asks for it to be drawn (renderLodPass);
 * all of it only while the far view is wanted and Distant Horizons isn't there. Iris's own drawing
 * of it needs Distant Horizons' classes, so it is never made while the far view stands in.
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.compat.dh.DHCompat", remap = false)
abstract class IrisDHCompat12Mixin {
	/** Whether there is far terrain to draw: yes while the far view stands in. */
	@Inject(method = "hasRenderingEnabled", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private static void sprezfarview$enabled(CallbackInfoReturnable<Boolean> cir) {
		if (IrisFar.standsIn()) {
			cir.setReturnValue(true);
		}
	}

	/**
	 * As a pipeline's DHCompat is made, whether Iris makes its own drawing of Distant Horizons'
	 * terrain (which needs Distant Horizons' classes): never while the far view stands in, else as
	 * Iris says.
	 */
	@Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/irisshaders/iris/compat/dh/DHCompat;hasRenderingEnabled()Z"), remap = false, require = 0)
	private boolean sprezfarview$ownDrawing() {
		return !IrisFar.standsIn() && DHCompat.hasRenderingEnabled();
	}

	/**
	 * Each frame: whether there is far terrain, and the pack built again if that has changed since
	 * it was built (IrisFar.checkFrame).
	 */
	@Inject(method = "checkFrame", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private static void sprezfarview$frame(CallbackInfoReturnable<Boolean> cir) {
		if (IrisFar.checkFrame()) {
			cir.setReturnValue(true);
		}
	}

	/** The far terrain's far plane: the far view's. */
	@Inject(method = "getFarPlane", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private static void sprezfarview$farPlane(CallbackInfoReturnable<Float> cir) {
		if (IrisFar.standsIn()) {
			cir.setReturnValue(IrisFar.farPlane());
		}
	}

	/** The far terrain's near plane: the far view's. */
	@Inject(method = "getNearPlane", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private static void sprezfarview$nearPlane(CallbackInfoReturnable<Float> cir) {
		if (IrisFar.standsIn()) {
			cir.setReturnValue(IrisFar.nearPlane());
		}
	}

	/** How far the far terrain reaches: the far view's reach. */
	@Inject(method = "getRenderDistance", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private static void sprezfarview$renderDistance(CallbackInfoReturnable<Integer> cir) {
		if (IrisFar.standsIn()) {
			cir.setReturnValue(IrisFar.renderDistance());
		}
	}

	/** The far terrain's projection: the world's, with the far view's near and far planes (as Iris makes it for Distant Horizons). */
	@Inject(method = "getProjection()Lorg/joml/Matrix4f;", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private static void sprezfarview$projection(CallbackInfoReturnable<Matrix4f> cir) {
		if (IrisFar.standsIn()) {
			cir.setReturnValue(DHCompat.getProjection(IrisFar.nearPlane(), IrisFar.farPlane()));
		}
	}

	/** While the far view stands in, the pack isn't said to be incompatible. */
	@Inject(method = "lastPackIncompatible", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
	private static void sprezfarview$compatible(CallbackInfoReturnable<Boolean> cir) {
		if (IrisFar.standsIn()) {
			cir.setReturnValue(false);
		}
	}

	/** As a pipeline's DHCompat is made: the far view's programs made with it (a shader pack's alone has them). */
	@Inject(method = "<init>(Lnet/irisshaders/iris/pipeline/WorldRenderingPipeline;Z)V", at = @At("RETURN"), remap = false, require = 0)
	private void sprezfarview$created(WorldRenderingPipeline pipeline, boolean renderShadows, CallbackInfo ci) {
		if (pipeline instanceof IrisRenderingPipeline p) {
			IrisFarHooks12.created(this, p);
		}
	}

	/** As the pipeline compiles its programs: the far view's too. */
	@Inject(method = "prepare", at = @At("HEAD"), remap = false, require = 0)
	private void sprezfarview$prepare(CallbackInfo ci) {
		IrisFarHooks12.prepare();
	}

	/** As the pipeline is cleared: the far view's programs made with it freed. */
	@Inject(method = "clearPipeline", at = @At("HEAD"), remap = false, require = 0)
	private void sprezfarview$cleared(CallbackInfo ci) {
		IrisFarHooks12.cleared(this);
	}

	/** As a program's samplers are added: the far terrain's depth, while the far view stands in. */
	@Inject(method = "addDepthSamplers", at = @At("HEAD"), remap = false, require = 0)
	private static void sprezfarview$depthSamplers(SamplerHolder samplers, Supplier<DHCompat> compat, CallbackInfo ci) {
		if (IrisFar.standsIn()) {
			IrisFarHooks12.addDepthSamplers(samplers);
		}
	}

	/** Iris asking for the far terrain to be drawn: the solid ground (deferred false) or the water (true). */
	@Inject(method = "renderLodPass", at = @At("HEAD"), remap = false, require = 0)
	private static void sprezfarview$draw(boolean deferred, CallbackInfo ci) {
		IrisFarHooks12.lodPass(deferred);
	}
}
