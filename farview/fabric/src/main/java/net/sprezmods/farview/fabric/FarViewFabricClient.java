package net.sprezmods.farview.fabric;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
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
			KeyBindingHelper.registerKeyBinding(FarKeys.TUNE);
			KeyBindingHelper.registerKeyBinding(FarKeys.FLIP);
		}
	}

	/** The server's message, read on the network's thread and taken on the client's. */
	private static <T extends FarPayloads.Message> void receive(FarPayloads.Kind<T> k) {
		ClientPlayNetworking.registerGlobalReceiver(k.type().id(), (client, handler, buf, sender) -> {
			T m = k.reader().apply(buf);
			client.execute(() -> FarPayloads.toClient(m));
		});
	}
}
