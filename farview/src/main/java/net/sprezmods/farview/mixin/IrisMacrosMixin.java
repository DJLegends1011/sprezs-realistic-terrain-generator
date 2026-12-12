package net.sprezmods.farview.mixin;

import java.util.Collection;
import java.util.List;

import net.irisshaders.iris.helpers.StringPair;
import net.sprezmods.farview.IrisFar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Iris (or Oculus), if installed: a pack is built with its far-terrain parts (DISTANT_HORIZONS
 * defined) while the far view stands in for Distant Horizons (IrisFar), as if it were there. (Iris
 * 1.7 asks Fabric's loader whether Distant Horizons is installed, Oculus Forge's: the define is added
 * to the list both make, as it is handed back.)
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.gl.shader.StandardMacros", remap = false)
abstract class IrisMacrosMixin {
	@ModifyArg(method = "createStandardEnvironmentDefines", at = @At(value = "INVOKE",
			target = "Lcom/google/common/collect/ImmutableList;copyOf(Ljava/util/Collection;)Lcom/google/common/collect/ImmutableList;"), remap = false, require = 0)
	@SuppressWarnings("unchecked")
	private static Collection<?> sprezfarview$far(Collection<?> defines) {
		boolean far = IrisFar.standsIn();
		IrisFar.packBuilt(far);
		if (far && defines instanceof List<?> list && list.stream().noneMatch(p -> p instanceof StringPair s && s.key().equals("DISTANT_HORIZONS"))) {
			((List<StringPair>) list).add(new StringPair("DISTANT_HORIZONS", ""));
		}
		return defines;
	}
}
