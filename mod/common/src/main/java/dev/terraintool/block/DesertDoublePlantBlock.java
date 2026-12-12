package dev.terraintool.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;

/** A two-block desert plant (ocotillo): on dry ground, and spiny. */
public class DesertDoublePlantBlock extends DoublePlantBlock {
	/** {@code properties}: a plant's, as {@link ModBlocks} makes them (no collision, broken at a touch). */
	public DesertDoublePlantBlock(Properties properties) {
		super(properties);
	}

	/** On ground that holds dry vegetation (vanilla's tag) as well as where other plants grow. */
	@Override
	protected boolean mayPlaceOn(BlockState state, BlockGetter level, BlockPos pos) {
		return PlantGround.dry(state) || PlantGround.vegetation(state);
	}

	/** Pricks living things inside it, with a cactus's damage; dropped items are left alone. */
	@Override
	protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
		if (entity instanceof LivingEntity) {
			entity.hurt(level.damageSources().cactus(), 1.0F);
		}
	}
}
