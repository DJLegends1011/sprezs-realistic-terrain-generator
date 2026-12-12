package dev.terraintool.fabric.client;

import java.util.function.Supplier;

import dev.terraintool.client.TerrainToolClient;
import dev.terraintool.platform.ClientEvents;
import dev.terraintool.platform.ClientRegistrar;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.color.block.BlockColor;
import net.minecraft.client.color.item.ItemColor;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;

/** SRTG's client on Fabric: its registrations through Fabric's registries, Fabric's events passed on, the smooth ground's models. */
public class TerrainToolFabricClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientTickEvents.START_CLIENT_TICK.register(mc -> ClientEvents.START_TICK.forEach(l -> l.accept(mc)));
		ClientTickEvents.END_CLIENT_TICK.register(mc -> ClientEvents.END_TICK.forEach(l -> l.accept(mc)));
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> ClientEvents.MESSAGE.forEach(l -> l.accept(message)));
		// /say from a function arrives as chat from the server.
		ClientReceiveMessageEvents.CHAT.register((message, signed, sender, params, time) -> ClientEvents.MESSAGE.forEach(l -> l.accept(message)));
		ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> ClientEvents.SCREEN_INIT.forEach(l -> l.accept(mc, screen)));
		// A server's world of blocky terrain has no smooth ground, nor one without SRTG: walk it as the server does.
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> dev.terraintool.block.SmoothGround.joined(mc.hasSingleplayerServer()));
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(dev.terraintool.world.BlockyTerrain.ID, (mc, handler, buf, sender) -> {
			boolean on = dev.terraintool.world.BlockyTerrain.read(buf).on();
			mc.execute(() -> dev.terraintool.block.SmoothGround.blockyWorld = on);
		});
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> dev.terraintool.block.SmoothGround.blockyWorld = false);
		TerrainToolClient.init();
		TerrainToolClient.register(new ClientRegistrar() {
			@Override
			public <T extends Entity> void renderer(EntityType<? extends T> type, EntityRendererProvider<T> provider) {
				EntityRendererRegistry.register(type, provider);
			}

			@Override
			public void layer(ModelLayerLocation layer, Supplier<LayerDefinition> definition) {
				EntityModelLayerRegistry.registerModelLayer(layer, definition::get);
			}

			@Override
			public void blockColor(BlockColor color, Block... blocks) {
				ColorProviderRegistry.BLOCK.register(color, blocks);
			}

			@Override
			public void renderLayer(net.minecraft.client.renderer.RenderType type, Block block) {
				net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap.INSTANCE.putBlock(block, type);
			}

			@Override
			public void itemColor(ItemColor color, ItemLike... items) {
				ColorProviderRegistry.ITEM.register(color, items);
			}
		});
		// The ground's layers are drawn as one smooth surface; plants follow it, and trunks, logs
		// and walls standing on it reach down to it.
		ModelLoadingPlugin.register(context -> context.modifyModelAfterBake().register((model, c) -> FabricGroundModel.wrap(model, c.id())));
	}
}
