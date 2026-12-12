package net.sprezmods.farview;

import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import org.joml.Matrix4f;

/**
 * What the Iris mixins ask of the far view (IrisFarPipeline): only reached with Iris installed. A
 * version of Iris whose classes differ from those the far view was built against (a method gone)
 * stops the far view standing in for Distant Horizons (IrisFar.failed), rather than the game.
 */
public final class IrisFarHooks {
	private IrisFarHooks() {
	}

	/** A shader pack's pipeline has been made: its far-terrain programs taken up, if it has them. */
	public static void created(IrisRenderingPipeline pipeline) {
		try {
			IrisFarPipeline.created(pipeline);
		} catch (LinkageError e) {
			IrisFar.failed(e);
		}
	}

	/** The pipeline is being freed: what the far view made with it is freed too. */
	public static void cleared() {
		try {
			IrisFarPipeline.cleared();
		} catch (LinkageError e) {
			IrisFar.failed(e);
		}
	}

	/** The far terrain's depth texture (its GL name), or 0 while the far view isn't drawn through the pack. */
	public static int depthTexture() {
		try {
			return IrisFarPipeline.depthTexture();
		} catch (LinkageError e) {
			IrisFar.failed(e);
			return 0;
		}
	}

	/** The same without the far view's water. */
	public static int depthTextureNoWater() {
		try {
			return IrisFarPipeline.depthTextureNoWater();
		} catch (LinkageError e) {
			IrisFar.failed(e);
			return 0;
		}
	}

	/** The far terrain's projection: the world's, its near and far planes the far view's (null if Iris can't say). */
	public static Matrix4f projection() {
		try {
			return IrisFarPipeline.projection();
		} catch (LinkageError e) {
			IrisFar.failed(e);
			return null;
		}
	}

	/** The shader pack built again. */
	static void reload() {
		try {
			net.irisshaders.iris.Iris.reload();
		} catch (java.io.IOException | LinkageError e) {
			org.slf4j.LoggerFactory.getLogger("sprezfarview").warn("Far view: couldn't reload the shader pack", e);
		}
	}
}
