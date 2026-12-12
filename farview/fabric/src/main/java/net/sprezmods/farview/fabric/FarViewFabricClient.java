package net.sprezmods.farview.fabric;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.sprezmods.farview.FarEvents;
import net.sprezmods.farview.ui.FarKeys;
import net.sprezmods.farview.stream.FarPayloads;
import net.sprezmods.farview.FarViewMod;

/** Sprez's Far View on Fabric, the client: the server's messages, its keys, and Fabric's client events passed on. */
public final class FarViewFabricClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		for (FarPayloads.Kind<?> k : FarPayloads.toClient()) {
			receive(k);
		}
		ClientTickEvents.END_CLIENT_TICK.register(mc -> FarEvents.fire(FarEvents.CLIENT_TICK, mc));
		ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> FarEvents.fire(FarEvents.CLIENT_JOIN, mc));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> FarEvents.fire(FarEvents.CLIENT_LEAVE, mc));
		ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> FarEvents.fire(FarEvents.SCREEN_OPENED, screen));
		FarViewMod.initClient();
		if (FarViewMod.keys()) {
			KeyMappingHelper.registerKeyMapping(FarKeys.TUNE);
			KeyMappingHelper.registerKeyMapping(FarKeys.FLIP);
		}
	}

	/** A message the server sends players: each that comes passed on (FarPayloads.toClient). */
	private static <T extends CustomPacketPayload> void receive(FarPayloads.Kind<T> k) {
		ClientPlayNetworking.registerGlobalReceiver(k.type(), (p, c) -> FarPayloads.toClient(p));
	}
}
