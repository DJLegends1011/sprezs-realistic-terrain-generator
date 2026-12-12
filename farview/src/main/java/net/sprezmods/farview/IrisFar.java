package net.sprezmods.farview;


/**
 * The far view with a shader pack (Iris): drawn through the pack's far-terrain programs (those it
 * has for Distant Horizons: dh_terrain, dh_water), which light and fog it as the pack does the
 * rest of the world. Iris is told there is far terrain (the client mixins IrisDHCompatMixin and
 * IrisMacrosMixin), so it builds them, and the pack's passes that read far terrain's depth and
 * distances (dhDepthTex, dhRenderDistance...) get the far view's. Nothing here names Iris's
 * classes (IrisFarPipeline does), so it may be asked whether Iris is there or not.
 */
public final class IrisFar {
	/** Whether Iris is installed (null until asked once the far view has started). */
	private static Boolean iris;
	/** Whether this version of Iris turned out not to fit the far view (failed): it isn't drawn with packs then. */
	private static volatile boolean misfit;

	/**
	 * Whether Iris is installed, of a version the far view fits ({@link #fits}): false until the far
	 * view has started (Iris may build its pack before
	 * any mod is set up, as on NeoForge 1.21.1: built then without far terrain, it is built again
	 * with it once a world the far view draws opens, checkFrame).
	 */
	static boolean iris() {
		if (misfit) {
			return false;
		}
		if (iris == null) {
			if (!FarPlatform.ready()) {
				return false;
			}
			// (Oculus on Forge is Iris under another id.)
			iris = (FarPlatform.get().loaded("iris") || FarPlatform.get().loaded("oculus")) && fits();
		}
		return iris;
	}

	/**
	 * Whether this version of Iris has the far-terrain support the far view stands in for: its
	 * DHCompat with getDepthTex (before 1.12). Iris 1.12 rewrote it: told there is far terrain, it
	 * builds Distant Horizons' own classes, and without Distant Horizons the game stops. With such an
	 * Iris the far view isn't drawn through shader packs, and Iris is never told it is there.
	 */
	private static boolean fits() {
		try {
			Class.forName("net.irisshaders.iris.compat.dh.DHCompat", false, IrisFar.class.getClassLoader()).getDeclaredMethod("getDepthTex");
			return true;
		} catch (ReflectiveOperationException | LinkageError e) {
			org.slf4j.LoggerFactory.getLogger("sprezfarview").info("Far view: this version of Iris can't take the far view in place of Distant Horizons, so the far view isn't drawn through shader packs");
			return false;
		}
	}

	private IrisFar() {
	}

	/**
	 * This version of Iris doesn't fit the far view (a class or method it was built against is
	 * gone): from now on it isn't drawn through shader packs, and Iris is told there is no far
	 * terrain. Said in the log once.
	 */
	static void failed(LinkageError e) {
		if (!misfit) {
			misfit = true;
			org.slf4j.LoggerFactory.getLogger("sprezfarview").error("Far view: this version of Iris doesn't fit Sprez's Far View, so the far view isn't drawn with shader packs. An update of Far View may fix it.", e);
		}
	}

	/** Whether the pack was last built told there is far terrain (null until it is built). */
	private static Boolean builtFor;

	/**
	 * Whether the far view stands in for Distant Horizons with Iris: it is wanted, Iris is there
	 * (and Distant Horizons isn't), and a world it can draw is open (else a pack, told there is far
	 * terrain, would leave the game's edge unfogged).
	 */
	public static boolean standsIn() {
		return iris() && FarView.wanted() && FarView.canDraw();
	}

	/** The pack is being built: told whether there is far terrain. */
	public static void packBuilt(boolean far) {
		builtFor = far;
	}

	/**
	 * Each frame (Iris's checkFrame): whether there is far terrain, the pack built again (as Iris
	 * does for Distant Horizons switched on or off) if it was built for the other (a world it
	 * draws opened or closed since).
	 */
	public static boolean checkFrame() {
		boolean now = standsIn();
		if (builtFor != null && builtFor != now && shadersOn()) {
			builtFor = now;
			IrisFarHooks.reload();
		}
		return now;
	}

	/** Whether a shader pack is drawing the world. */
	static boolean shadersOn() {
		return iris() && IrisFarPipeline.packInUse();
	}

	/** How far the far view reaches (blocks): its fog's end, for the pack. */
	public static int renderDistance() {
		return FarView.plannedReach();
	}

	/** The far terrain's near and far planes (blocks), for its projection. */
	public static float nearPlane() {
		return 16.0F;
	}

	/** The far terrain's far plane (blocks): twice the far view's reach, past its windows' farthest corner. */
	public static float farPlane() {
		return 2.0F * FarView.plannedReach();
	}
}
