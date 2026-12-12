package net.sprezmods.farview;

import java.util.List;
import java.util.Set;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Adds the development harness's mixin to the far view's, where there is one. The harness (FarDev)
 * and its mixin are the dev clients' own (the {@code src/dev} folder in the repository) and in no
 * jar, so the far view's mixin configuration can't list it: it names this class as its plugin,
 * and this adds it when the client was started for the harness ({@code -Dsprezfarview.devShot})
 * and the build has it. In a released build it adds nothing.
 */
public final class DevMixins implements IMixinConfigPlugin {
	/** The harness's mixin, on a client started for it in a build that has it; else none (null). */
	@Override
	public List<String> getMixins() {
		if (System.getProperty("sprezfarview.devShot") == null || MixinEnvironment.getCurrentEnvironment().getSide() != MixinEnvironment.Side.CLIENT) {
			return null;
		}
		boolean here = DevMixins.class.getClassLoader().getResource("net/sprezmods/farview/mixin/dev/FarDevFrameMixin.class") != null;
		// (Each frame as it starts, for FarDev's frame times.)
		return here ? List.of("dev.FarDevFrameMixin") : null;
	}

	@Override
	public void onLoad(String mixinPackage) {
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		return true;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}
