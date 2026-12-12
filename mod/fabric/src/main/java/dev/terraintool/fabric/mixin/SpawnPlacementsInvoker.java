package dev.terraintool.fabric.mixin;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.SpawnPlacementType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** A mob type's spawn rules, registered as vanilla registers its own (on Fabric; NeoForge has an event for it). */
@Mixin(SpawnPlacements.class)
public interface SpawnPlacementsInvoker {
	/** Vanilla's private {@code SpawnPlacements.register}: the mixin replaces this body, which never runs. */
	@Invoker("register")
	static <T extends Mob> void terraintool$register(EntityType<T> type, SpawnPlacementType placement, Heightmap.Types heightmap,
			SpawnPlacements.SpawnPredicate<T> predicate) {
		throw new AssertionError();
	}
}
