package dev.terraintool.platform;

import java.util.List;
import java.util.function.Supplier;

import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;

/**
 * What the client registers with its loader, at the loader's time for each: the loader passes its
 * own to {@code TerrainToolClient} (Fabric at client start, NeoForge in its registration events).
 */
public interface ClientRegistrar {
	/** What draws an entity type. */
	<T extends Entity> void renderer(EntityType<? extends T> type, EntityRendererProvider<T> provider);

	/** An entity model's layer, and what makes its parts. */
	void layer(ModelLayerLocation layer, Supplier<LayerDefinition> definition);

	/** A block's tints, by the tint index its model's faces give. */
	void blockTint(List<BlockTintSource> sources, Block block);
}
