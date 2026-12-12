package dev.terraintool.forge;

import dev.terraintool.TerrainTool;
import dev.terraintool.platform.Events;
import dev.terraintool.platform.Platform;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.SpawnPlacementRegisterEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.RegisterEvent;

/**
 * SRTG on Forge: the platform; the mod's registrations when Forge registers blocks (the
 * game's registries all take entries then); Forge's events passed on to the mod's.
 */
@Mod(TerrainTool.MOD_ID)
public class TerrainToolForge {
	private static final ForgePlatform PLATFORM = new ForgePlatform();
	/** Entities that joined a level this tick, for the mod's listeners at its end. */
	private static final java.util.List<Joined> JOINED = new java.util.ArrayList<>();

	private record Joined(net.minecraft.world.entity.Entity entity, ServerLevel level) {
	}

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

	/** Made by Forge as the mod loads. */
	public TerrainToolForge() {
		IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
		Platform.set(PLATFORM);
		modBus.addListener((RegisterEvent e) -> {
			if (e.getRegistryKey().equals(Registries.BLOCK)) {
				// Forge 1.20.1 opens each registry only during its own event, but the mod makes its
				// blocks' items, its animals and their voices with its blocks (as the other loaders
				// let it): those registries are opened for that while, and closed again after.
				java.util.List<Runnable> close = new java.util.ArrayList<>();
				for (var key : java.util.List.of(Registries.ITEM, Registries.ENTITY_TYPE, Registries.SOUND_EVENT)) {
					net.minecraftforge.registries.ForgeRegistry<?> r = net.minecraftforge.registries.RegistryManager.ACTIVE.getRegistry(key.location());
					if (r == null) {
						continue;
					}
					// Each as it was: frozen (its event is over), or only closed to vanilla's register calls (its event to come).
					boolean frozen = r.isLocked();
					Object vanilla = net.minecraft.core.registries.BuiltInRegistries.REGISTRY.get(key.location());
					r.unfreeze();
					close.add(() -> {
						if (frozen) {
							r.freeze();
						} else if (vanilla instanceof net.minecraftforge.registries.ILockableRegistry l) {
							l.lock();
						}
					});
				}
				try {
					TerrainTool.init();
				} finally {
					close.forEach(Runnable::run);
				}
			}
		});
		modBus.addListener((EntityAttributeCreationEvent e) -> PLATFORM.attributes(e));
		modBus.addListener((SpawnPlacementRegisterEvent e) -> PLATFORM.placements(e));
		modBus.addListener((FMLCommonSetupEvent e) -> e.enqueueWork(PLATFORM::flammables));
		modBus.addListener((BuildCreativeModeTabContentsEvent e) -> {
			if (e.getTabKey() == CreativeModeTabs.NATURAL_BLOCKS) {
				Events.NATURAL_BLOCKS_TAB.forEach(l -> l.accept(e::accept));
			} else if (e.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
				Events.SPAWN_EGGS_TAB.forEach(l -> l.accept(e::accept));
			}
		});
		// Before the levels load (as Fabric's SERVER_STARTING): the world's save is known when its generator opens.
		MinecraftForge.EVENT_BUS.addListener((ServerAboutToStartEvent e) -> Events.fire(Events.SERVER_STARTING, e.getServer()));
		MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> Events.fire(Events.SERVER_STOPPED, e.getServer()));
		MinecraftForge.EVENT_BUS.addListener((TickEvent.ServerTickEvent e) -> {
			if (e.phase == TickEvent.Phase.END) {
				Events.fire(Events.END_SERVER_TICK, e.getServer());
				joined();
			}
		});
		// Forge tells of an entity joining while its chunk is still being loaded, where reading the
		// ground round it (as the mod's listeners do) would wait on chunks that can't come yet: so
		// they hear of it at the end of the tick, as Fabric's comes later.
		MinecraftForge.EVENT_BUS.addListener((EntityJoinLevelEvent e) -> {
			if (e.getLevel() instanceof ServerLevel level) {
				JOINED.add(new Joined(e.getEntity(), level));
			}
		});
		MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent e) -> {
			if (e.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
				Events.PLAYER_JOIN.forEach(l -> l.accept(player));
			}
		});
		MinecraftForge.EVENT_BUS.addListener((LivingDamageEvent e) -> Events.AFTER_DAMAGE.forEach(h -> h.hurt(e.getEntity(), e.getSource(), e.getAmount())));
		if (FMLEnvironment.dist.isClient()) {
			dev.terraintool.forge.client.TerrainToolForgeClient.init(modBus);
		}
	}
}
