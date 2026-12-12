package net.sprezmods.farview;

import java.util.List;
import java.util.Set;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Picks the far view's hooks into Iris's far-terrain support (sprezfarview.compat.mixins.json's
 * plugin) for the Iris installed: IrisDHCompat12Mixin for Iris 1.12 on, IrisDHCompatMixin for Iris
 * before it, told apart by a class only 1.12 has (asked of its file: no class of Iris's may be
 * loaded before mixins are applied to it). Which was applied is kept (applied), so the far view
 * stands in for Distant Horizons only through hooks that took (IrisFar.version). Every other mixin
 * of the configuration applies as it stands.
 */
public final class IrisMixins implements IMixinConfigPlugin {
	/**
	 * The system property that says which hooks were applied to Iris's DHCompat (11 or 12): a
	 * property, as the plugin's class may not be the one the game runs (on loaders that load it apart).
	 */
	private static final String APPLIED = "sprezfarview.irisHooks";

	/** Whether the Iris installed is 1.12 or later (its far-terrain program class is there). */
	private static boolean iris12() {
		return IrisMixins.class.getClassLoader().getResource("net/irisshaders/iris/compat/dh/IrisDhProgram.class") != null;
	}

	/** Which hooks were applied to Iris's DHCompat: 11, 12, or 0 for none (yet: it applies as DHCompat loads). */
	static int applied() {
		return Integer.getInteger(APPLIED, 0);
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		if (mixinClassName.endsWith(".IrisDHCompat12Mixin")) {
			return iris12();
		}
		if (mixinClassName.endsWith(".IrisDHCompatMixin")) {
			return !iris12();
		}
		return true;
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
		if (mixinClassName.endsWith(".IrisDHCompat12Mixin")) {
			System.setProperty(APPLIED, "12");
		} else if (mixinClassName.endsWith(".IrisDHCompatMixin")) {
			System.setProperty(APPLIED, "11");
		}
	}

	@Override
	public void onLoad(String mixinPackage) {
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}
