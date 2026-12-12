package net.sprezmods.farview;

import net.irisshaders.iris.gl.sampler.SamplerHolder;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;

/**
 * What the Iris 1.12 mixin (IrisDHCompat12Mixin) asks of the far view (IrisFarPipeline12): only
 * reached with Iris 1.12 on installed. A version of Iris whose classes differ from those the far
 * view was built against (a method gone) stops the far view standing in for Distant Horizons
 * (IrisFar.failed), rather than the game.
 */
public final class IrisFarHooks12 {
	private IrisFarHooks12() {
	}

	/** A pack's pipeline made, by owner (its DHCompat): the far view's programs made with it. */
	public static void created(Object owner, IrisRenderingPipeline pipeline) {
		try {
			IrisFarPipeline12.created(owner, pipeline);
		} catch (LinkageError e) {
			IrisFar.failed(e);
		}
	}

	/** The pipeline compiling its programs: the far view's too. */
	public static void prepare() {
		try {
			IrisFarPipeline12.prepare();
		} catch (LinkageError e) {
			IrisFar.failed(e);
		}
	}

	/** Owner's pipeline being freed: what the far view made with it is freed too. */
	public static void cleared(Object owner) {
		try {
			IrisFarPipeline12.cleared(owner);
		} catch (LinkageError e) {
			IrisFar.failed(e);
		}
	}

	/** A program's samplers being added: the far terrain's depth. */
	public static void addDepthSamplers(SamplerHolder samplers) {
		try {
			IrisFarPipeline12.addDepthSamplers(samplers);
		} catch (LinkageError e) {
			IrisFar.failed(e);
		}
	}

	/** Iris asking for the far terrain: the solid ground (deferred false) or the water (true). */
	public static void lodPass(boolean deferred) {
		try {
			IrisFarPipeline12.lodPass(deferred);
		} catch (LinkageError e) {
			IrisFar.failed(e);
		}
	}
}
