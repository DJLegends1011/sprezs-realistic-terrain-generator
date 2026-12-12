package net.sprezmods.farview.neoforge;

import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.sprezmods.farview.FarEvents;
import net.sprezmods.farview.ui.FarKeys;
import net.sprezmods.farview.FarViewMod;

/** Sprez's Far View on NeoForge, the client: its keys, and NeoForge's client events passed on. */
final class FarViewNeoForgeClient {
	private FarViewNeoForgeClient() {
	}

	/**
	 * From FarViewNeoForge, on a client: the client's events passed on, the far view's client part
	 * started (FarViewMod.initClient), and its keys registered when NeoForge asks for them, if it
	 * uses them.
	 */
	static void init(IEventBus modBus) {
		NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> FarEvents.fire(FarEvents.CLIENT_TICK, Minecraft.getInstance()));
		NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn e) -> FarEvents.fire(FarEvents.CLIENT_JOIN, Minecraft.getInstance()));
		NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> FarEvents.fire(FarEvents.CLIENT_LEAVE, Minecraft.getInstance()));
		NeoForge.EVENT_BUS.addListener((ScreenEvent.Init.Post e) -> FarEvents.fire(FarEvents.SCREEN_OPENED, e.getScreen()));
		FarViewMod.initClient();
		modBus.addListener((RegisterKeyMappingsEvent e) -> {
			if (FarViewMod.keys()) {
				e.register(FarKeys.TUNE);
				e.register(FarKeys.FLIP);
			}
		});
	}
}
