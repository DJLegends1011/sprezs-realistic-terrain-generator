package net.sprezmods.farview.neoforge;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.sprezmods.farview.FarEvents;
import net.sprezmods.farview.stream.FarPayloads;
import net.sprezmods.farview.FarPlatform;
import net.sprezmods.farview.FarViewMod;

/**
 * Sprez's Far View on NeoForge, either side: the platform, its messages (optional, so players
 * without it may join a server that has it, and the other way; NeoForge splits those larger than
 * the game's limit itself), and NeoForge's events passed on to its own.
 */
@Mod("sprezfarview")
public final class FarViewNeoForge {
	/**
	 * By NeoForge, as the game starts: the platform set first, the messages registered when
	 * NeoForge asks for them, the server's events passed on, the far view's start for both sides
	 * (FarViewMod.init), and on a client the client's part (FarViewNeoForgeClient).
	 */
	public FarViewNeoForge(IEventBus modBus, ModContainer container) {
		FarPlatform.set(new NeoForgeFarPlatform());
		modBus.addListener((RegisterPayloadHandlersEvent e) -> {
			PayloadRegistrar r = e.registrar(Integer.toString(FarPayloads.PROTOCOL)).optional();
			for (FarPayloads.Kind<?> k : FarPayloads.toServer()) {
				toServer(r, k);
			}
			for (FarPayloads.Kind<?> k : FarPayloads.toClient()) {
				toClient(r, k);
			}
		});
		NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> FarEvents.fire(FarEvents.SERVER_STARTED, e.getServer()));
		NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> FarEvents.fire(FarEvents.SERVER_STOPPING, e.getServer()));
		NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> FarEvents.fire(FarEvents.SERVER_STOPPED, e.getServer()));
		NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> FarEvents.fire(FarEvents.SERVER_TICK, e.getServer()));
		NeoForge.EVENT_BUS.addListener((ChunkEvent.Unload e) -> {
			if (e.getLevel() instanceof ServerLevel level && e.getChunk() instanceof net.minecraft.world.level.chunk.LevelChunk chunk) {
				FarEvents.chunkUnload(level, chunk);
			}
		});
		NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
			if (e.getEntity() instanceof ServerPlayer player) {
				FarEvents.fire(FarEvents.PLAYER_LEAVE, player);
			}
		});
		FarViewMod.init();
		if (FMLEnvironment.dist.isClient()) {
			FarViewNeoForgeClient.init(modBus);
		}
	}

	/** A message players send the server: registered, and each that comes passed on (FarPayloads.toServer). */
	private static <T extends CustomPacketPayload> void toServer(PayloadRegistrar r, FarPayloads.Kind<T> k) {
		r.playToServer(k.type(), k.codec(), (p, context) -> {
			if (context.player() instanceof ServerPlayer player) {
				FarPayloads.toServer(p, player);
			}
		});
	}

	/** A message the server sends players: registered, and each that comes passed on (FarPayloads.toClient). */
	private static <T extends CustomPacketPayload> void toClient(PayloadRegistrar r, FarPayloads.Kind<T> k) {
		r.playToClient(k.type(), k.codec(), (p, context) -> FarPayloads.toClient(p));
	}
}
