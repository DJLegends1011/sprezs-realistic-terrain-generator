package net.sprezmods.farview.forge;

import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.sprezmods.farview.FarEvents;
import net.sprezmods.farview.ui.FarKeys;
import net.sprezmods.farview.FarViewMod;

/** Sprez's Far View on Forge, the client: its keys, and Forge's client events passed on. */
final class FarViewForgeClient {
	private FarViewForgeClient() {
	}

	/** Once, as the mod loads on a client. {@code modBus}: the far view's own event bus. */
	static void init(IEventBus modBus) {
		MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent e) -> {
			if (e.phase == TickEvent.Phase.END) {
				FarEvents.fire(FarEvents.CLIENT_TICK, Minecraft.getInstance());
			}
		});
		MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn e) -> FarEvents.fire(FarEvents.CLIENT_JOIN, Minecraft.getInstance()));
		MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> FarEvents.fire(FarEvents.CLIENT_LEAVE, Minecraft.getInstance()));
		MinecraftForge.EVENT_BUS.addListener((ScreenEvent.Init.Post e) -> FarEvents.fire(FarEvents.SCREEN_OPENED, e.getScreen()));
		FarViewMod.initClient();
		modBus.addListener((RegisterKeyMappingsEvent e) -> {
			if (FarViewMod.keys()) {
				e.register(FarKeys.TUNE);
				e.register(FarKeys.FLIP);
			}
		});
	}
}
