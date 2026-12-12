package dev.terraintool.fabric.client;

import java.util.List;
import java.util.function.Supplier;

import dev.terraintool.block.SmoothGround;
import dev.terraintool.client.TerrainToolClient;
import dev.terraintool.platform.ClientEvents;
import dev.terraintool.platform.ClientRegistrar;
import dev.terraintool.platform.Platform;
import dev.terraintool.world.BlockyTerrain;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.BlockColorRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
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
		ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> SmoothGround.joined(mc.hasSingleplayerServer()));
		ClientPlayNetworking.registerGlobalReceiver(BlockyTerrain.TYPE, (v, context) -> SmoothGround.blockyWorld = v.on());
		ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> SmoothGround.blockyWorld = false);
		TerrainToolClient.init();
		// The far view's measures and films, for Fabric's dev client only (they read Sprez's Far View).
		if (Platform.get().isModLoaded("sprezfarview")) {
			TerrainToolClient.startDevTools("dev.terraintool.client.FarViewDevTools");
		}
		TerrainToolClient.register(new ClientRegistrar() {
			@Override
			public <T extends Entity> void renderer(EntityType<? extends T> type, EntityRendererProvider<T> provider) {
				EntityRendererRegistry.register(type, provider);
			}

			@Override
			public void layer(ModelLayerLocation layer, Supplier<LayerDefinition> definition) {
				ModelLayerRegistry.registerModelLayer(layer, definition::get);
			}

			@Override
			public void blockTint(List<BlockTintSource> sources, Block block) {
				BlockColorRegistry.register(sources, block);
			}
		});
		// The ground's layers are drawn as one smooth surface; plants follow it, and trunks, logs
		// and walls standing on it reach down to it.
		ModelLoadingPlugin.register(context -> context.modifyBlockModelAfterBake().register((model, bake) -> FabricGroundModel.wrap(model, bake.state())));
	}
}
