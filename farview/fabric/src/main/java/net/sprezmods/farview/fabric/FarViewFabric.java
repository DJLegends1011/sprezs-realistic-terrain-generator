package net.sprezmods.farview.fabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.sprezmods.farview.FarEvents;
import net.sprezmods.farview.stream.FarPayloads;
import net.sprezmods.farview.FarPlatform;
import net.sprezmods.farview.FarViewMod;

/** Sprez's Far View on Fabric, either side: the platform, its players' messages, and Fabric's events passed on to its own. */
public final class FarViewFabric implements ModInitializer {
	@Override
	public void onInitialize() {
		FarPlatform.set(new FabricFarPlatform());
		for (FarPayloads.Kind<?> k : FarPayloads.toServer()) {
			toServer(k);
		}
		ServerLifecycleEvents.SERVER_STARTED.register(server -> FarEvents.fire(FarEvents.SERVER_STARTED, server));
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> FarEvents.fire(FarEvents.SERVER_STOPPING, server));
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> FarEvents.fire(FarEvents.SERVER_STOPPED, server));
		ServerTickEvents.END_SERVER_TICK.register(server -> FarEvents.fire(FarEvents.SERVER_TICK, server));
		ServerChunkEvents.CHUNK_UNLOAD.register(FarEvents::chunkUnload);
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> FarEvents.fire(FarEvents.PLAYER_LEAVE, handler.player));
		FarViewMod.init();
	}

	/** A player's message, read on the network's thread and taken on the server's. */
	private static <T extends FarPayloads.Message> void toServer(FarPayloads.Kind<T> k) {
		ServerPlayNetworking.registerGlobalReceiver(k.type().id(), (server, player, handler, buf, sender) -> {
			T m = k.reader().apply(buf);
			server.execute(() -> FarPayloads.toServer(m, player));
		});
	}
}
