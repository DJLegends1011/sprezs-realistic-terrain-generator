package net.sprezmods.farview;

/**
 * What the far view asks of Iris the same way whatever its version (IrisFar): whether a shader pack
 * is in use, and building the pack again. Only reached with Iris installed. Iris's classes it names
 * (its API, and Iris itself) are those every version the far view fits has.
 */
final class IrisPack {
	private IrisPack() {
	}

	/** Whether a shader pack is in use (Iris's own word). */
	static boolean inUse() {
		return net.irisshaders.iris.api.v0.IrisApi.getInstance().isShaderPackInUse();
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
