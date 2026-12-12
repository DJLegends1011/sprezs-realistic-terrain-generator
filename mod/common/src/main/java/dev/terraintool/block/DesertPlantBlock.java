package dev.terraintool.block;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A desert plant: grows on sand, gravel and dry soil as well as on grass. Spiny ones (prickly
 * pear, barrel cactus, cholla) prick whatever walks into them, as cactus does.
 */
public class DesertPlantBlock extends VegetationBlock {

	/** 26.2 asks every block for its codec (26.3 no longer does). */
	@Override
	protected com.mojang.serialization.MapCodec<? extends DesertPlantBlock> codec() {
		return simpleCodec(p -> new DesertPlantBlock(p, spiny, width, height));
	}

	/** Whether it pricks what walks into it. */
	private final boolean spiny;
	/** Its outline: a column standing in the middle of its block. */
	private final VoxelShape shape;
	private final double width, height;

	/**
	 * {@code spiny}: it pricks what walks into it. {@code width} and {@code height}: its outline's,
	 * in pixels (1/16 block).
	 */
	public DesertPlantBlock(Properties properties, boolean spiny, double width, double height) {
		super(properties);
		this.spiny = spiny;
		this.shape = Block.column(width, 0, height);
		this.width = width;
		this.height = height;
	}

	/** On ground that holds dry vegetation (vanilla's tag) as well as where other plants grow. */
	@Override
	protected boolean mayPlaceOn(BlockState state, BlockGetter level, BlockPos pos) {
		return state.is(BlockTags.SUPPORTS_DRY_VEGETATION) || state.is(BlockTags.SUPPORTS_VEGETATION);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return shape;
	}

	/** A spiny one pricks living things inside it, with a cactus's damage; dropped items are left alone. */
	@Override
	protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity, InsideBlockEffectApplier effects, boolean past) {
		if (spiny && entity instanceof LivingEntity) {
			entity.hurt(level.damageSources().cactus(), 1.0F);
		}
	}
}
