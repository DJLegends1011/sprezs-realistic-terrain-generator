package net.sprezmods.farview.mixin;

import net.irisshaders.iris.platform.IrisPlatformHelpers;
import net.sprezmods.farview.IrisFar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Iris, if installed: a pack is built with its far-terrain parts (DISTANT_HORIZONS defined) while
 * the far view stands in for Distant Horizons (IrisFar), as if it were there.
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.gl.shader.StandardMacros", remap = false)
abstract class IrisMacrosMixin {
	/**
	 * Iris asking, as it builds a pack's defines, whether a mod is installed: for Distant Horizons,
	 * yes too while the far view stands in (and which answer the pack was built with is kept:
	 * IrisFar.packBuilt); for any other mod, Iris's own answer.
	 */
	@Redirect(method = "createStandardEnvironmentDefines", at = @At(value = "INVOKE", target = "Lnet/irisshaders/iris/platform/IrisPlatformHelpers;isModLoaded(Ljava/lang/String;)Z"), remap = false, require = 0)
	private static boolean sprezfarview$far(IrisPlatformHelpers helpers, String mod) {
		if ("distanthorizons".equals(mod)) {
			boolean far = IrisFar.standsIn();
			IrisFar.packBuilt(far);
			return helpers.isModLoaded(mod) || far;
		}
		return helpers.isModLoaded(mod);
	}
}
