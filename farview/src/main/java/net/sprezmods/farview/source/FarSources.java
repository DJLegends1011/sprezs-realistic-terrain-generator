package net.sprezmods.farview.source;

import java.util.List;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.sprezmods.farview.FarPlatform;
import net.sprezmods.farview.api.FarSource;
import net.sprezmods.farview.api.FarSourceProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Where the far view's ground comes from in a world: the generator of the mod that makes it (its
 * {@link FarSourceProvider}), else the game's own noise in a world it makes with it (a vanilla
 * world, and those of data packs that keep its generator), else nowhere. Asked by the far view in
 * singleplayer (FarView) and by a server streaming the far land (StreamServer), so nothing here
 * is the client's.
 */
public final class FarSources {
	private static final Logger LOGGER = LoggerFactory.getLogger("sprezfarview");

	private FarSources() {
	}

	/** A world's far ground, and which mod offers it ("minecraft" for the game's own noise). */
	public record Found(FarSource source, String mod) {
	}

	/** Whether this build draws vanilla worlds at all (VanillaSource reads 26.3's material system): the tuning screen offers the choice only where it does. */
	public static final boolean VANILLA = true;

	/** The far ground of world w, or null if none can be had. */
	public static Found find(ServerLevel w) {
		Found offered = offered(w);
		if (offered != null) {
			return offered;
		}
		if (w.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator noise) {
			return new Found(new VanillaSource(w, noise), "minecraft");
		}
		return null;
	}

	/** Whether world w's ground can be read (its mod offers it, or the game makes it with its own noise). */
	public static boolean canRead(ServerLevel w) {
		return offered(w) != null || w.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator;
	}

	/** The mods offering far ground, asked in turn (null until first asked); one that fails is dropped. */
	private static volatile List<FarPlatform.Provider> providers;

	/** The far ground the first mod to claim world w offers, or null if none does. */
	public static Found offered(ServerLevel w) {
		List<FarPlatform.Provider> list = providers;
		if (list == null) {
			synchronized (FarSources.class) {
				if (providers == null) {
					List<FarPlatform.Provider> found = new java.util.concurrent.CopyOnWriteArrayList<>();
					try {
						found.addAll(FarPlatform.get().providers());
					} catch (RuntimeException | java.util.ServiceConfigurationError e) {
						LOGGER.warn("Far view: a mod's far ground couldn't be loaded", e);
					}
					providers = found;
				}
				list = providers;
			}
		}
		for (FarPlatform.Provider p : list) {
			try {
				FarSource s = p.provider().sourceFor(w);
				if (s != null) {
					return new Found(s, p.mod());
				}
			} catch (RuntimeException | LinkageError e) {
				LOGGER.warn("Far view: {}'s far ground failed; not asked again", p.mod(), e);
				list.remove(p);
			}
		}
		return null;
	}
}
