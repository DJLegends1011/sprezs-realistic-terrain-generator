package dev.terraintool.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A desert plant: grows on sand, gravel and dry soil as well as on grass. Spiny ones (prickly
 * pear, barrel cactus, cholla) prick whatever walks into them, as cactus does.
 */
public class DesertPlantBlock extends BushBlock {
	/** Whether it pricks what walks into it. */
	private final boolean spiny;
	/** Its outline: a column standing in the middle of its block. */
	private final VoxelShape shape;

	/**
	 * {@code spiny}: it pricks what walks into it. {@code width} and {@code height}: its outline's,
	 * in pixels (1/16 block).
	 */
	public DesertPlantBlock(Properties properties, boolean spiny, double width, double height) {
		super(properties);
		this.spiny = spiny;
		this.shape = Block.box(8 - width / 2, 0, 8 - width / 2, 8 + width / 2, height, 8 + width / 2);
	}

	/** On ground that holds dry vegetation (vanilla's tag) as well as where other plants grow. */
	@Override
	protected boolean mayPlaceOn(BlockState state, BlockGetter level, BlockPos pos) {
		return PlantGround.dry(state) || PlantGround.vegetation(state);
	}

	@Override
	public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return shape;
	}

	/** A spiny one pricks living things inside it, with a cactus's damage; dropped items are left alone. */
	@Override
	public void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
		if (spiny && entity instanceof LivingEntity) {
			entity.hurt(level.damageSources().cactus(), 1.0F);
		}
	}
}
