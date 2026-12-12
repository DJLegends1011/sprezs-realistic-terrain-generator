package dev.terraintool.platform;

import java.util.function.Supplier;

import net.minecraft.client.color.block.BlockColor;
import net.minecraft.client.color.item.ItemColor;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ItemLike;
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

	/** What colours these blocks' tinted faces. */
	void blockColor(BlockColor color, Block... blocks);

	/** The layer a block is drawn in (1.20.1 says it per block; 26.x reads it from the textures). */
	void renderLayer(RenderType type, Block block);

	/** An item's colour in hand and in menus (1.20.1 tints items here; 26.3 in their item model files). */
	void itemColor(ItemColor color, ItemLike... items);
}
