package dev.terraintool.fabric;

import java.nio.file.Path;
import java.util.function.Supplier;

import dev.terraintool.fabric.mixin.SpawnPlacementsInvoker;
import dev.terraintool.platform.Platform;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.fabricmc.fabric.api.registry.FlammableBlockRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;

/** What the mod needs from its loader, from Fabric (dev.terraintool.platform). */
final class FabricPlatform extends Platform {
	@Override
	public Path gameDir() {
		return FabricLoader.getInstance().getGameDir();
	}

	@Override
	public Path configDir() {
		return FabricLoader.getInstance().getConfigDir();
	}

	@Override
	public boolean isModLoaded(String id) {
		return FabricLoader.getInstance().isModLoaded(id);
	}

	@Override
	public String loader() {
		return "fabric";
	}

	@Override
	public void flammable(Block block, int igniteOdds, int burnOdds) {
		FlammableBlockRegistry.getDefaultInstance().add(block, igniteOdds, burnOdds);
	}

	@Override
	public void sendBlockyTerrain(net.minecraft.server.level.ServerPlayer player, dev.terraintool.world.BlockyTerrain message) {
		if (net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.canSend(player, dev.terraintool.world.BlockyTerrain.ID)) {
			net.minecraft.network.FriendlyByteBuf buf = net.fabricmc.fabric.api.networking.v1.PacketByteBufs.create();
			message.write(buf);
			net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(player, dev.terraintool.world.BlockyTerrain.ID, buf);
		}
	}

	@Override
	public void attributes(EntityType<? extends LivingEntity> type, Supplier<AttributeSupplier.Builder> attributes) {
		FabricDefaultAttributeRegistry.register(type, attributes.get());
	}

	@Override
	public <T extends Mob> void spawnPlacement(EntityType<T> type, SpawnPlacements.Type placement, Heightmap.Types heightmap,
			SpawnPlacements.SpawnPredicate<T> predicate) {
		SpawnPlacementsInvoker.terraintool$register(type, placement, heightmap, predicate);
	}
}
