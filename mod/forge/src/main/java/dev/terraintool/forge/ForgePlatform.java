package dev.terraintool.forge;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import dev.terraintool.platform.Platform;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.event.entity.SpawnPlacementRegisterEvent;

/**
 * What the mod needs from its loader, from Forge (dev.terraintool.platform). What Forge takes
 * only in its own events (attributes, spawn rules, flammability after the blocks are made) is kept
 * here and handed over when those come.
 */
final class ForgePlatform extends Platform {
	/** Each entity type's attributes, kept for NeoForge's attribute event. */
	private final Map<EntityType<? extends LivingEntity>, Supplier<AttributeSupplier.Builder>> attributes = new LinkedHashMap<>();
	/** The mob types' spawn rules, kept for NeoForge's spawn placement event. */
	private final List<Placement<?>> placements = new ArrayList<>();
	/** What tells fire of each of the mod's blocks that burn, kept for the common setup. */
	private final List<Runnable> flammables = new ArrayList<>();
	/**
	 * The mod's messages to clients. Either side may be without the mod (a vanilla client on a
	 * server with SRTG, or the other way round): it is then simply not sent.
	 */
	static final net.minecraftforge.network.simple.SimpleChannel CHANNEL = net.minecraftforge.network.NetworkRegistry.newSimpleChannel(
			dev.terraintool.world.BlockyTerrain.ID, () -> "1", net.minecraftforge.network.NetworkRegistry.acceptMissingOr("1"),
			net.minecraftforge.network.NetworkRegistry.acceptMissingOr("1"));

	static {
		CHANNEL.messageBuilder(dev.terraintool.world.BlockyTerrain.class, 0, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT)
				.encoder(dev.terraintool.world.BlockyTerrain::write)
				.decoder(dev.terraintool.world.BlockyTerrain::read)
				.consumerMainThread((m, context) -> dev.terraintool.block.SmoothGround.blockyWorld = m.on())
				.add();
	}

	/** A mob type's spawn rule, as {@link #spawnPlacement} was given it. */
	private record Placement<T extends Mob>(EntityType<T> type, SpawnPlacements.Type placement, Heightmap.Types heightmap,
			SpawnPlacements.SpawnPredicate<T> predicate) {
		/** Hands it to NeoForge's event, in place of any rule the type has already. */
		void register(SpawnPlacementRegisterEvent e) {
			e.register(type, placement, heightmap, predicate, SpawnPlacementRegisterEvent.Operation.REPLACE);
		}
	}

	@Override
	public Path gameDir() {
		return FMLPaths.GAMEDIR.get();
	}

	@Override
	public Path configDir() {
		return FMLPaths.CONFIGDIR.get();
	}

	@Override
	public boolean isModLoaded(String id) {
		return ModList.get().isLoaded(id);
	}

	@Override
	public String loader() {
		return "forge";
	}

	@Override
	public void flammable(Block block, int igniteOdds, int burnOdds) {
		// Fire's table is filled after the blocks are registered (common setup).
		flammables.add(() -> ((dev.terraintool.forge.mixin.FireBlockInvoker) Blocks.FIRE).terraintool$setFlammable(block, igniteOdds, burnOdds));
	}

	@Override
	public void sendBlockyTerrain(net.minecraft.server.level.ServerPlayer player, dev.terraintool.world.BlockyTerrain message) {
		if (CHANNEL.isRemotePresent(player.connection.connection)) {
			CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player), message);
		}
	}

	@Override
	public void attributes(EntityType<? extends LivingEntity> type, Supplier<AttributeSupplier.Builder> attributes) {
		this.attributes.put(type, attributes);
	}

	@Override
	public <T extends Mob> void spawnPlacement(EntityType<T> type, SpawnPlacements.Type placement, Heightmap.Types heightmap,
			SpawnPlacements.SpawnPredicate<T> predicate) {
		placements.add(new Placement<>(type, placement, heightmap, predicate));
	}

	/** Hands the kept attributes to NeoForge's event, each built now. */
	void attributes(EntityAttributeCreationEvent e) {
		attributes.forEach((type, a) -> e.put(type, a.get().build()));
	}

	/** Hands the kept spawn rules to NeoForge's event. */
	void placements(SpawnPlacementRegisterEvent e) {
		placements.forEach(p -> p.register(e));
	}

	/** Tells fire of the mod's blocks that burn, in the common setup (after the blocks are registered). */
	void flammables() {
		flammables.forEach(Runnable::run);
	}
}
