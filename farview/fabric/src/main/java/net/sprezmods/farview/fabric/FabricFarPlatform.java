package net.sprezmods.farview.fabric;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.sprezmods.farview.FarPlatform;
import net.sprezmods.farview.api.FarSourceProvider;

/** What the far view asks of Fabric. */
final class FabricFarPlatform extends FarPlatform {
	@Override
	public Path configDir() {
		return FabricLoader.getInstance().getConfigDir();
	}

	@Override
	public Path gameDir() {
		return FabricLoader.getInstance().getGameDir();
	}

	@Override
	public boolean loaded(String mod) {
		return FabricLoader.getInstance().isModLoaded(mod);
	}

	@Override
	public String version(String mod) {
		return FabricLoader.getInstance().getModContainer(mod).map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
	}

	/** The mods' {@code sprezfarview} entrypoints (FarSourceProvider). */
	@Override
	public List<Provider> providers() {
		List<Provider> found = new ArrayList<>();
		for (var e : FabricLoader.getInstance().getEntrypointContainers("sprezfarview", FarSourceProvider.class)) {
			found.add(new Provider(e.getProvider().getMetadata().getId(), e.getEntrypoint()));
		}
		return found;
	}

	@Override
	public boolean serverTakes(CustomPacketPayload.Type<?> type) {
		return ClientPlayNetworking.canSend(type);
	}

	@Override
	public void toServer(CustomPacketPayload payload) {
		ClientPlayNetworking.send(payload);
	}

	@Override
	public void toPlayer(ServerPlayer player, CustomPacketPayload payload) {
		for (CustomPacketPayload p : net.sprezmods.farview.stream.FarParts.split(payload)) {
			ServerPlayNetworking.send(player, p);
		}
	}
}
