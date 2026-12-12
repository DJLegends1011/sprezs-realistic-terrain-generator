package dev.terraintool.forge.client;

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
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;

/**
 * SRTG's client on Forge: Forge's events passed on, and the client's registrations, which
 * Forge takes in an event each (the mod's registrar records them all once, and each event hands
 * over its own), and the smooth ground's models.
 */
public final class TerrainToolForgeClient {
	/** The client's registrations, or null until the first event asks for them ({@link #recorded()}). */
	private static Recorded recorded;

	private TerrainToolForgeClient() {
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
		modBus.addListener((ModelEvent.ModifyBakingResult e) -> ForgeGroundModel.wrapAll(e.getModels()));
		// A server without SRTG says nothing of its ground: blocky, as it walks it (BlockyTerrain).
		MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingIn e) -> dev.terraintool.block.SmoothGround.joined(Minecraft.getInstance().hasSingleplayerServer()));
		MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut e) -> dev.terraintool.block.SmoothGround.blockyWorld = false);
		MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent e) -> (e.phase == TickEvent.Phase.START ? ClientEvents.START_TICK : ClientEvents.END_TICK)
				.forEach(l -> l.accept(Minecraft.getInstance())));
		// Chat and the game's own messages (System, a kind of this event) alike.
		MinecraftForge.EVENT_BUS.addListener((ClientChatReceivedEvent e) -> ClientEvents.MESSAGE.forEach(l -> l.accept(e.getMessage())));
		MinecraftForge.EVENT_BUS.addListener((ScreenEvent.Init.Post e) -> ClientEvents.SCREEN_INIT.forEach(l -> l.accept(Minecraft.getInstance(), e.getScreen())));
	}

	/** The client's registrations, made once (the blocks and animals exist by Forge's first client registration event). */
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
			// Nothing: Forge takes a block's layer from its model (ForgeGroundModel says it).
		}

		@Override
		public void itemColor(ItemColor color, ItemLike... items) {
			itemColors.add(e -> e.register(color, items));
		}
	}
}
