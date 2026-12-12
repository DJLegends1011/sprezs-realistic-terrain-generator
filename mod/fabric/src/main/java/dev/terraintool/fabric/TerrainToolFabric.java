package dev.terraintool.fabric;

import dev.terraintool.TerrainTool;
import dev.terraintool.platform.Events;
import dev.terraintool.platform.Platform;
import dev.terraintool.world.BlockyTerrain;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;

/** SRTG on Fabric: the platform, the mod's registrations, and Fabric's events passed on to the mod's. */
public class TerrainToolFabric implements ModInitializer {
	/** The creative menu's Natural Blocks tab, by its vanilla id. */
	private static final ResourceKey<CreativeModeTab> NATURAL_BLOCKS =
			ResourceKey.create(Registries.CREATIVE_MODE_TAB, Identifier.fromNamespaceAndPath("minecraft", "natural_blocks"));

	@Override
	public void onInitialize() {
		Platform.set(new FabricPlatform());
		PayloadTypeRegistry.clientboundPlay().register(BlockyTerrain.TYPE, BlockyTerrain.CODEC);
		TerrainTool.init();
		ServerLifecycleEvents.SERVER_STARTING.register(s -> Events.fire(Events.SERVER_STARTING, s));
		ServerLifecycleEvents.SERVER_STOPPED.register(s -> Events.fire(Events.SERVER_STOPPED, s));
		ServerTickEvents.END_SERVER_TICK.register(s -> Events.fire(Events.END_SERVER_TICK, s));
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> Events.PLAYER_JOIN.forEach(l -> l.accept(handler.getPlayer())));
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> Events.ENTITY_LOAD.forEach(l -> l.accept(entity, level)));
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> Events.AFTER_DAMAGE.forEach(h -> h.hurt(entity, source, taken)));
		CreativeModeTabEvents.modifyOutputEvent(NATURAL_BLOCKS).register(output -> Events.NATURAL_BLOCKS_TAB.forEach(l -> l.accept(output::accept)));
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.SPAWN_EGGS).register(output -> Events.SPAWN_EGGS_TAB.forEach(l -> l.accept(output::accept)));
	}
}
