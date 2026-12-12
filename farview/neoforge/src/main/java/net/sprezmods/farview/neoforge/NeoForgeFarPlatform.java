package net.sprezmods.farview.neoforge;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.network.PacketDistributor;
import net.sprezmods.farview.FarPlatform;
import net.sprezmods.farview.api.FarSourceProvider;

/** What the far view asks of NeoForge. */
final class NeoForgeFarPlatform extends FarPlatform {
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

	/** The id of the mod whose jar holds class c (from NeoForge's scan of each mod's classes; "?" if none). */
	private static String modOf(Class<?> c) {
		String name = c.getName().replace('.', '/');
		for (var scan : ModList.get().getAllScanData()) {
			for (var data : scan.getClasses()) {
				if (data.clazz().getInternalName().equals(name)) {
					for (var file : scan.getIModInfoData()) {
						if (!file.getMods().isEmpty()) {
							return file.getMods().getFirst().getModId();
						}
					}
				}
			}
		}
		return "?";
	}

	@Override
	public boolean serverTakes(CustomPacketPayload.Type<?> type) {
		var connection = Minecraft.getInstance().getConnection();
		return connection != null && connection.hasChannel(type);
	}

	@Override
	public void toServer(CustomPacketPayload payload) {
		ClientPacketDistributor.sendToServer(payload);
	}

	@Override
	public void toPlayer(ServerPlayer player, CustomPacketPayload payload) {
		PacketDistributor.sendToPlayer(player, payload);
	}
}
