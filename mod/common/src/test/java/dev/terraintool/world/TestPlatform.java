package dev.terraintool.world;

import java.nio.file.Path;
import java.util.function.Supplier;

import dev.terraintool.platform.Platform;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.SpawnPlacementType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;

/** The loader the tests run on: there is none, only a folder to stand for the game's. */
final class TestPlatform extends Platform {
	private final Path game;

	TestPlatform(Path game) {
		this.game = game;
	}

	@Override
	public Path gameDir() {
		return game;
	}

	@Override
	public Path configDir() {
		return game.resolve("config");
	}

	@Override
	public boolean isModLoaded(String id) {
		return false;
	}

	@Override
	public String loader() {
		return "tests";
	}

	@Override
	public void flammable(Block block, int igniteOdds, int burnOdds) {
	}

	@Override
	public void sendBlockyTerrain(ServerPlayer player, BlockyTerrain message) {
	}

	@Override
	public void attributes(EntityType<? extends LivingEntity> type, Supplier<AttributeSupplier.Builder> attributes) {
	}

	@Override
	public <T extends Mob> void spawnPlacement(EntityType<T> type, SpawnPlacementType placement, Heightmap.Types heightmap, SpawnPlacements.SpawnPredicate<T> predicate) {
	}
}
