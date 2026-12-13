package net.sprezmods.farview.forge;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import net.sprezmods.farview.FarEvents;
import net.sprezmods.farview.stream.FarPayloads;
import net.sprezmods.farview.FarPlatform;
import net.sprezmods.farview.FarViewMod;

/**
 * Sprez's Far View on Forge, either side: the platform, its messages, and Forge's events passed on
 * to its own. Its messages go on one channel, each as its type's id and itself (Wrapped); the
 * channel is optional both ways, so players without the far view may join a server that has it
 * and the other way round.
 */
@Mod("sprezfarview")
public final class FarViewForge {
	/** The channel all the far view's messages go on, either way (optional: either side may be without it). */
	static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(new ResourceLocation("sprezfarview", "stream"), () -> "1",
			NetworkRegistry.acceptMissingOr("1"), NetworkRegistry.acceptMissingOr("1"));

	/** A message of the far view's on the channel. */
	record Wrapped(FarPayloads.Message message) {
	}

	/** Every kind of message, by its type's id. */
	private static final Map<ResourceLocation, FarPayloads.Kind<?>> KINDS = new HashMap<>();

	/** Made by Forge as the mod loads. */
	public FarViewForge() {
		FarPlatform.set(new ForgeFarPlatform());
		for (FarPayloads.Kind<?> k : FarPayloads.toServer()) {
			KINDS.put(k.type().id(), k);
		}
		for (FarPayloads.Kind<?> k : FarPayloads.toClient()) {
			KINDS.put(k.type().id(), k);
		}
		CHANNEL.messageBuilder(Wrapped.class, 0)
				.encoder((w, buf) -> {
					buf.writeResourceLocation(w.message().type().id());
					w.message().write(buf);
				})
				.decoder(FarViewForge::read)
				.consumerMainThread((w, context) -> {
					if (w == null) {
						return;
					}
					var sender = context.get().getSender();
					if (context.get().getDirection().getReceptionSide().isServer()) {
						if (sender != null) {
							FarPayloads.toServer(w.message(), sender);
						}
					} else {
						FarPayloads.toClient(w.message());
					}
				})
				.add();
		MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent e) -> FarEvents.fire(FarEvents.SERVER_STARTED, e.getServer()));
		MinecraftForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> FarEvents.fire(FarEvents.SERVER_STOPPING, e.getServer()));
		MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> FarEvents.fire(FarEvents.SERVER_STOPPED, e.getServer()));
		MinecraftForge.EVENT_BUS.addListener((TickEvent.ServerTickEvent e) -> {
			if (e.phase == TickEvent.Phase.END) {
				FarEvents.fire(FarEvents.SERVER_TICK, e.getServer());
			}
		});
		MinecraftForge.EVENT_BUS.addListener((ChunkEvent.Unload e) -> {
			if (e.getLevel() instanceof ServerLevel level && e.getChunk() instanceof net.minecraft.world.level.chunk.LevelChunk chunk) {
				FarEvents.chunkUnload(level, chunk);
			}
		});
		MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
			if (e.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
				FarEvents.fire(FarEvents.PLAYER_LEAVE, player);
			}
		});
		FarViewMod.init();
		if (FMLEnvironment.dist.isClient()) {
			FarViewForgeClient.init(FMLJavaModLoadingContext.get().getModEventBus());
		}
	}

	/** A message as it comes: its kind's reader on the rest (null for a kind this side doesn't know). */
	private static Wrapped read(FriendlyByteBuf buf) {
		FarPayloads.Kind<?> k = KINDS.get(buf.readResourceLocation());
		if (k == null) {
			buf.skipBytes(buf.readableBytes());
			return null;
		}
		return new Wrapped(k.reader().apply(buf));
	}
}
