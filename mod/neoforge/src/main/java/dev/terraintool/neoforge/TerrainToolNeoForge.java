package dev.terraintool.neoforge;

import dev.terraintool.TerrainTool;
import dev.terraintool.platform.Events;
import dev.terraintool.platform.Platform;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * SRTG on NeoForge: the platform; the mod's registrations when NeoForge registers blocks (the
 * game's registries all take entries then); NeoForge's events passed on to the mod's.
 */
@Mod(TerrainTool.MOD_ID)
public class TerrainToolNeoForge {
	/** The mod's platform, held as its own type for what it hands over in NeoForge's events. */
	private static final NeoForgePlatform PLATFORM = new NeoForgePlatform();
	/** The creative menu's Natural Blocks tab, by its vanilla id. */
	private static final net.minecraft.resources.ResourceKey<net.minecraft.world.item.CreativeModeTab> NATURAL_BLOCKS = net.minecraft.resources.ResourceKey.create(
			Registries.CREATIVE_MODE_TAB, net.minecraft.resources.Identifier.fromNamespaceAndPath("minecraft", "natural_blocks"));
	/** Entities that joined a level this tick, for the mod's listeners at its end. */
	private static final java.util.List<Joined> JOINED = new java.util.ArrayList<>();

	/** An entity and the level it joined. */
	private record Joined(net.minecraft.world.entity.Entity entity, ServerLevel level) {
	}

	/** Tells the mod's listeners of the entities that joined this tick and are still in their level. */
	private static void joined() {
		if (JOINED.isEmpty()) {
			return;
		}
		java.util.List<Joined> now = new java.util.ArrayList<>(JOINED);
		JOINED.clear();
		for (Joined j : now) {
			if (!j.entity().isRemoved() && j.entity().level() == j.level()) {
				Events.ENTITY_LOAD.forEach(l -> l.accept(j.entity(), j.level()));
			}
		}
	}

	/**
	 * Called by NeoForge as it loads the mod: sets the platform and adds the listeners, on the mod's
	 * bus for what is registered and set up, on the game's for the rest, and the client's on a client.
	 */
	public TerrainToolNeoForge(IEventBus modBus, ModContainer container) {
		Platform.set(PLATFORM);
		modBus.addListener((RegisterEvent e) -> {
			if (e.getRegistryKey().equals(Registries.BLOCK)) {
				TerrainTool.init();
			}
		});
		modBus.addListener((EntityAttributeCreationEvent e) -> PLATFORM.attributes(e));
		// Whether a world's terrain is blocky: optional, so players without the mod may join.
		modBus.addListener((net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent e) -> e.registrar("1").optional()
				.playToClient(dev.terraintool.world.BlockyTerrain.TYPE, dev.terraintool.world.BlockyTerrain.CODEC,
						(v, context) -> dev.terraintool.block.SmoothGround.blockyWorld = v.on()));
		NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent e) -> {
			if (e.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
				Events.PLAYER_JOIN.forEach(l -> l.accept(player));
			}
		});
		modBus.addListener((RegisterSpawnPlacementsEvent e) -> PLATFORM.placements(e));
		modBus.addListener((FMLCommonSetupEvent e) -> e.enqueueWork(PLATFORM::flammables));
		modBus.addListener((BuildCreativeModeTabContentsEvent e) -> {
			if (e.getTabKey().equals(NATURAL_BLOCKS)) {
				Events.NATURAL_BLOCKS_TAB.forEach(l -> l.accept(e::accept));
			} else if (e.getTabKey().equals(CreativeModeTabs.SPAWN_EGGS)) {
				Events.SPAWN_EGGS_TAB.forEach(l -> l.accept(e::accept));
			}
		});
		// Before the levels load (as Fabric's SERVER_STARTING): the world's save is known when its generator opens.
		NeoForge.EVENT_BUS.addListener((ServerAboutToStartEvent e) -> Events.fire(Events.SERVER_STARTING, e.getServer()));
		NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> Events.fire(Events.SERVER_STOPPED, e.getServer()));
		NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> {
			Events.fire(Events.END_SERVER_TICK, e.getServer());
			joined();
		});
		// NeoForge tells of an entity joining while its chunk is still being loaded, where reading
		// the ground round it (as the mod's listeners do) would wait on chunks that can't come yet:
		// so they hear of it at the end of the tick, as Fabric's comes later.
		NeoForge.EVENT_BUS.addListener((EntityJoinLevelEvent e) -> {
			if (e.getLevel() instanceof ServerLevel level) {
				JOINED.add(new Joined(e.getEntity(), level));
			}
		});
		NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post e) -> Events.AFTER_DAMAGE.forEach(h -> h.hurt(e.getEntity(), e.getSource(), e.getInflictedDamage())));
		if (FMLEnvironment.getDist().isClient()) {
			dev.terraintool.neoforge.client.TerrainToolNeoForgeClient.init(modBus);
		}
	}
}
