package dev.terraintool.fabric;

import dev.terraintool.TerrainTool;
import dev.terraintool.platform.Events;
import dev.terraintool.platform.Platform;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.world.item.CreativeModeTabs;

/** SRTG on Fabric: the platform, the mod's registrations, and Fabric's events passed on to the mod's. */
public class TerrainToolFabric implements ModInitializer {
	@Override
	public void onInitialize() {
		Platform.set(new FabricPlatform());
		TerrainTool.init();
		ServerLifecycleEvents.SERVER_STARTING.register(s -> Events.fire(Events.SERVER_STARTING, s));
		ServerLifecycleEvents.SERVER_STOPPED.register(s -> Events.fire(Events.SERVER_STOPPED, s));
		ServerTickEvents.END_SERVER_TICK.register(s -> Events.fire(Events.END_SERVER_TICK, s));
		net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.playS2C().register(dev.terraintool.world.BlockyTerrain.TYPE, dev.terraintool.world.BlockyTerrain.CODEC);
		net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> Events.PLAYER_JOIN.forEach(l -> l.accept(handler.getPlayer())));
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> Events.ENTITY_LOAD.forEach(l -> l.accept(entity, level)));
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> Events.AFTER_DAMAGE.forEach(h -> h.hurt(entity, source, taken)));
		ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.NATURAL_BLOCKS).register(entries -> Events.NATURAL_BLOCKS_TAB.forEach(l -> l.accept(entries::accept)));
		ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.SPAWN_EGGS).register(entries -> Events.SPAWN_EGGS_TAB.forEach(l -> l.accept(entries::accept)));
	}
}
