package dev.terraintool.neoforge.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import dev.terraintool.client.TerrainToolClient;
import dev.terraintool.platform.ClientEvents;
import dev.terraintool.platform.ClientRegistrar;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColor;
import net.minecraft.client.color.item.ItemColor;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * SRTG's client on NeoForge: NeoForge's events passed on, and the client's registrations, which
 * NeoForge takes in an event each (the mod's registrar records them all once, and each event hands
 * over its own), and the smooth ground's models.
 */
public final class TerrainToolNeoForgeClient {
	/** The client's registrations, or null until the first event asks for them ({@link #recorded()}). */
	private static Recorded recorded;

	private TerrainToolNeoForgeClient() {
	}

	/** Adds the client's listeners, to the mod's bus and the game's: called as the mod is made, on a client. */
	public static void init(IEventBus modBus) {
		modBus.addListener((FMLClientSetupEvent e) -> TerrainToolClient.init());
		modBus.addListener((EntityRenderersEvent.RegisterLayerDefinitions e) -> recorded().layers.forEach(l -> l.accept(e)));
		modBus.addListener((EntityRenderersEvent.RegisterRenderers e) -> recorded().renderers.forEach(l -> l.accept(e)));
		modBus.addListener((RegisterColorHandlersEvent.Block e) -> recorded().blockColors.forEach(l -> l.accept(e)));
		modBus.addListener((RegisterColorHandlersEvent.Item e) -> recorded().itemColors.forEach(l -> l.accept(e)));
		// The ground's layers are drawn as one smooth surface; plants follow it, and trunks, logs
		// and walls standing on it reach down to it.
		modBus.addListener((ModelEvent.ModifyBakingResult e) -> NeoGroundModel.wrapAll(e.getModels()));
		// A server without SRTG says nothing of its ground: blocky, as it walks it (BlockyTerrain).
		NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingIn e) -> dev.terraintool.block.SmoothGround.joined(net.minecraft.client.Minecraft.getInstance().hasSingleplayerServer()));
		NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut e) -> dev.terraintool.block.SmoothGround.blockyWorld = false);
		NeoForge.EVENT_BUS.addListener((ClientTickEvent.Pre e) -> ClientEvents.START_TICK.forEach(l -> l.accept(Minecraft.getInstance())));
		NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> ClientEvents.END_TICK.forEach(l -> l.accept(Minecraft.getInstance())));
		// Chat and the game's own messages (System, a kind of this event) alike.
		NeoForge.EVENT_BUS.addListener((ClientChatReceivedEvent e) -> ClientEvents.MESSAGE.forEach(l -> l.accept(e.getMessage())));
		NeoForge.EVENT_BUS.addListener((ScreenEvent.Init.Post e) -> ClientEvents.SCREEN_INIT.forEach(l -> l.accept(Minecraft.getInstance(), e.getScreen())));
	}

	/** The client's registrations, made once (the blocks and animals exist by NeoForge's first client registration event). */
	private static synchronized Recorded recorded() {
		if (recorded == null) {
			recorded = new Recorded();
			TerrainToolClient.register(recorded);
		}
		return recorded;
	}

	/** The mod's registrar here: each registration is kept as what to do with NeoForge's event for it. */
	private static final class Recorded implements ClientRegistrar {
		/** What to do with each of NeoForge's three events when it comes, in the order registered. */
		final List<Consumer<EntityRenderersEvent.RegisterLayerDefinitions>> layers = new ArrayList<>();
		final List<Consumer<EntityRenderersEvent.RegisterRenderers>> renderers = new ArrayList<>();
		final List<Consumer<RegisterColorHandlersEvent.Block>> blockColors = new ArrayList<>();
		final List<Consumer<RegisterColorHandlersEvent.Item>> itemColors = new ArrayList<>();

		@Override
		@SuppressWarnings("unchecked")
		public <T extends Entity> void renderer(EntityType<? extends T> type, EntityRendererProvider<T> provider) {
			renderers.add(e -> e.registerEntityRenderer((EntityType<T>) type, provider));
		}

		@Override
		public void layer(ModelLayerLocation layer, Supplier<LayerDefinition> definition) {
			layers.add(e -> e.registerLayerDefinition(layer, definition));
		}

		@Override
		public void blockColor(BlockColor color, Block... blocks) {
			blockColors.add(e -> e.register(color, blocks));
		}

		@Override
		public void renderLayer(net.minecraft.client.renderer.RenderType type, Block block) {
			// Nothing: NeoForge takes a block's layer from its model (NeoGroundModel says it).
		}

		@Override
		public void itemColor(ItemColor color, ItemLike... items) {
			itemColors.add(e -> e.register(color, items));
		}
	}
}
