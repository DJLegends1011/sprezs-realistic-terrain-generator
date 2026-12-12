package dev.terraintool.client;

import java.util.List;
import java.util.Set;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Adds the development harnesses' mixins to the client's, where there are any. The harnesses and
 * their mixins are the dev clients' own (the {@code src/dev} folders in the repository) and in no
 * jar, so the client's mixin configuration can't list them: it names this class as its plugin,
 * and this adds them when the game was started for the harnesses
 * ({@code -Dterraintool.devshots=true}) and the build has them. In a released build it adds
 * nothing.
 */
public final class DevMixins implements IMixinConfigPlugin {
	/**
	 * The harnesses' mixins, by name under the client's mixin package: the camera and the clock as
	 * a filming script has them, each frame bracketed for the measures and the films, and the
	 * mouse moved by a script.
	 */
	private static final List<String> MIXINS = List.of("dev.CineCameraMixin", "dev.DeltaTrackerMixin", "dev.GameRendererMixin", "dev.MouseHandlerInvoker");

	@Override
	public List<String> getMixins() {
		if (!Boolean.getBoolean("terraintool.devshots") || MixinEnvironment.getCurrentEnvironment().getSide() != MixinEnvironment.Side.CLIENT) {
			return null;
		}
		boolean here = DevMixins.class.getClassLoader().getResource("dev/terraintool/client/mixin/dev/CineCameraMixin.class") != null;
		return here ? MIXINS : null;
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
