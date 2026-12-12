package net.sprezmods.farview;


/**
 * The far view with a shader pack (Iris): drawn through the pack's far-terrain programs (those it
 * has for Distant Horizons: dh_terrain, dh_water), which light and fog it as the pack does the
 * rest of the world. Iris is told there is far terrain (the client mixins IrisDHCompatMixin, or
 * IrisDHCompat12Mixin for Iris 1.12, and IrisMacrosMixin), so it builds them, and the pack's passes
 * that read far terrain's depth and distances (dhDepthTex, dhRenderDistance...) get the far view's.
 * Iris 1.12 rewrote its far-terrain support, so there are two ways through: IrisFarPipeline for
 * Iris before 1.12, IrisFarPipeline12 (src/iris12) for 1.12 on (version). Nothing here names Iris's
 * classes, so it may be asked whether Iris is there or not.
 */
public final class IrisFar {
	/** Whether Iris is installed (null until asked once the far view has started). */
	private static Boolean iris;
	/** Whether this version of Iris turned out not to fit the far view (failed): it isn't drawn with packs then. */
	private static volatile boolean misfit;
	/** Which far-terrain support Iris has (see version): -1 until asked. */
	private static int version = -1;

	/**
	 * Whether Iris is installed, of a version the far view fits (version): false until the far view
	 * has started (Iris may build its pack before any mod is set up, as on NeoForge 1.21.1: built
	 * then without far terrain, it is built again with it once a world the far view draws opens,
	 * checkFrame).
	 */
	static boolean iris() {
		if (misfit) {
			return false;
		}
		if (iris == null) {
			if (!FarPlatform.ready()) {
				return false;
			}
			iris = FarPlatform.get().loaded("iris") && version() != 0;
		}
		return iris;
	}

	/**
	 * Which far-terrain support the Iris installed has, by its DHCompat: 11 for Iris before 1.12
	 * (which has getDepthTex, and draws with IrisFarPipeline), 12 for Iris 1.12 on (which has
	 * renderLodPass, and draws with IrisFarPipeline12), 0 for neither (no Iris, or one the far view
	 * doesn't know, or whose hooks for it weren't applied: it isn't drawn through shader packs then,
	 * and Iris is never told it is there). Asked of the class without starting it.
	 */
	public static int version() {
		if (version < 0) {
			int v = 0;
			try {
				Class<?> compat = Class.forName("net.irisshaders.iris.compat.dh.DHCompat", false, IrisFar.class.getClassLoader());
				if (has(compat, "getDepthTex")) {
					v = 11;
				} else if (has(compat, "renderLodPass", boolean.class)) {
					v = 12;
				}
			} catch (ReflectiveOperationException | LinkageError e) {
				// No Iris.
			}
			// (Only through hooks that were applied: IrisMixins.)
			if (v != IrisMixins.applied()) {
				v = 0;
			}
			if (v == 0 && FarPlatform.ready() && FarPlatform.get().loaded("iris")) {
				org.slf4j.LoggerFactory.getLogger("sprezfarview").info("Far view: this version of Iris can't take the far view in place of Distant Horizons, so the far view isn't drawn through shader packs");
			}
			version = v;
		}
		return version;
	}

	/** Whether class c declares the method of this name taking these. */
	private static boolean has(Class<?> c, String name, Class<?>... parameters) {
		try {
			c.getDeclaredMethod(name, parameters);
			return true;
		} catch (NoSuchMethodException e) {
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
			IrisPack.reload();
		}
		return now;
	}

	/** Whether a shader pack is drawing the world. */
	static boolean shadersOn() {
		return iris() && IrisPack.inUse();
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
