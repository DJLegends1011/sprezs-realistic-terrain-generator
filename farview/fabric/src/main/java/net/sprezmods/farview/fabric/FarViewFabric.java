package net.sprezmods.farview.fabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.sprezmods.farview.FarEvents;
import net.sprezmods.farview.stream.FarPayloads;
import net.sprezmods.farview.FarPlatform;
import net.sprezmods.farview.FarViewMod;

/** Sprez's Far View on Fabric, either side: the platform, its messages, and Fabric's events passed on to its own. */
public final class FarViewFabric implements ModInitializer {
	@Override
	public void onInitialize() {
		FarPlatform.set(new FabricFarPlatform());
		for (FarPayloads.Kind<?> k : FarPayloads.toServer()) {
			toServer(k);
		}
		for (FarPayloads.Kind<?> k : FarPayloads.toClient()) {
			toClient(k);
		}
		ServerLifecycleEvents.SERVER_STARTED.register(server -> FarEvents.fire(FarEvents.SERVER_STARTED, server));
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> FarEvents.fire(FarEvents.SERVER_STOPPING, server));
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> FarEvents.fire(FarEvents.SERVER_STOPPED, server));
		ServerTickEvents.END_SERVER_TICK.register(server -> FarEvents.fire(FarEvents.SERVER_TICK, server));
		ServerChunkEvents.CHUNK_UNLOAD.register(FarEvents::chunkUnload);
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> FarEvents.fire(FarEvents.PLAYER_LEAVE, handler.player));
		FarViewMod.init();
	}

	/** A message players send the server: registered, and each that comes passed on (FarPayloads.toServer). */
	private static <T extends CustomPacketPayload> void toServer(FarPayloads.Kind<T> k) {
		PayloadTypeRegistry.serverboundPlay().register(k.type(), k.codec());
		ServerPlayNetworking.registerGlobalReceiver(k.type(), (p, c) -> FarPayloads.toServer(p, c.player()));
	}

	/**
	 * A message the server sends players: registered, a large one as one that may pass the game's
	 * own limit (up to FarPayloads.LARGE bytes). The client's entry takes them as they come.
	 */
	private static <T extends CustomPacketPayload> void toClient(FarPayloads.Kind<T> k) {
		if (k.large()) {
			PayloadTypeRegistry.clientboundPlay().registerLarge(k.type(), k.codec(), FarPayloads.LARGE);
		} else {
			PayloadTypeRegistry.clientboundPlay().register(k.type(), k.codec());
		}
	}
}
