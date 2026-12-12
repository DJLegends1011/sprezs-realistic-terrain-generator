package net.sprezmods.farview.forge;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.network.PacketDistributor;
import net.sprezmods.farview.stream.FarParts;
import net.sprezmods.farview.stream.FarPayloads;
import net.sprezmods.farview.FarPlatform;
import net.sprezmods.farview.api.FarSourceProvider;

/** What the far view asks of Forge: its messages on one channel (FarViewForge.CHANNEL). */
final class ForgeFarPlatform extends FarPlatform {
	@Override
	public Path configDir() {
		return FMLPaths.CONFIGDIR.get();
	}

	@Override
	public Path gameDir() {
		return FMLPaths.GAMEDIR.get();
	}

	@Override
	public boolean loaded(String mod) {
		return ModList.get().isLoaded(mod);
	}

	@Override
	public String version(String mod) {
		return ModList.get().getModContainerById(mod).map(c -> c.getModInfo().getVersion().toString()).orElse("?");
	}

	/**
	 * The mods' {@code META-INF/services/net.sprezmods.farview.api.FarSourceProvider} files (Java's
	 * service loader, over every mod's jar), each provider named by the mod whose jar holds its class.
	 */
	@Override
	public List<Provider> providers() {
		List<Provider> found = new ArrayList<>();
		for (ServiceLoader.Provider<FarSourceProvider> p : ServiceLoader.load(FarSourceProvider.class, FarSourceProvider.class.getClassLoader()).stream().toList()) {
			found.add(new Provider(modOf(p.type()), p.get()));
		}
		return found;
	}

	/** The id of the mod whose jar holds class c (its module's), or by its package ("?" if neither tells). */
	private static String modOf(Class<?> c) {
		String module = c.getModule() == null ? null : c.getModule().getName();
		if (module != null) {
			for (var info : ModList.get().getMods()) {
				try {
					if (module.equals(info.getOwningFile().getFile().getSecureJar().name())) {
						return info.getModId();
					}
				} catch (RuntimeException e) {
					// (A mod file without a jar of its own: not this one.)
				}
			}
		}
		return c.getPackageName().startsWith("dev.terraintool") ? "terraintool" : "?";
	}

	@Override
	public boolean serverTakes(FarPayloads.Type<?> type) {
		var connection = Minecraft.getInstance().getConnection();
		return connection != null && FarViewForge.CHANNEL.isRemotePresent(connection.getConnection());
	}

	@Override
	public void toServer(FarPayloads.Message message) {
		FarViewForge.CHANNEL.sendToServer(new FarViewForge.Wrapped(message));
	}

	/** (Forge's channels don't split messages larger than the game takes: FarParts does.) */
	@Override
	public void toPlayer(ServerPlayer player, FarPayloads.Message message) {
		if (!FarViewForge.CHANNEL.isRemotePresent(player.connection.connection)) {
			return;
		}
		for (FarPayloads.Message m : FarParts.split(message)) {
			FarViewForge.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new FarViewForge.Wrapped(m));
		}
	}
}
