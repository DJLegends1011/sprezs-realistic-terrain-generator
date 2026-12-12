package net.sprezmods.farview.fabric;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.sprezmods.farview.stream.FarParts;
import net.sprezmods.farview.stream.FarPayloads;
import net.sprezmods.farview.FarPlatform;
import net.sprezmods.farview.api.FarSourceProvider;

/** What the far view asks of Fabric on 1.20.1: its messages each on a channel of its own (their type's id). */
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
	public boolean serverTakes(FarPayloads.Type<?> type) {
		return ClientPlayNetworking.canSend(type.id());
	}

	@Override
	public void toServer(FarPayloads.Message message) {
		ClientPlayNetworking.send(message.type().id(), written(message));
	}

	/** (Fabric's API for 1.20.1 doesn't split messages larger than the game takes: FarParts does.) */
	@Override
	public void toPlayer(ServerPlayer player, FarPayloads.Message message) {
		for (FarPayloads.Message m : FarParts.split(message)) {
			ServerPlayNetworking.send(player, m.type().id(), written(m));
		}
	}

	private static FriendlyByteBuf written(FarPayloads.Message message) {
		FriendlyByteBuf b = PacketByteBufs.create();
		message.write(b);
		return b;
	}
}
