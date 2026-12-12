package dev.terraintool.block;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.util.Mth;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.UntintedParticleLeavesBlock;
import net.minecraft.world.level.block.sounds.AmbientLeavesBlockSoundPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * Foliage drawn in the mod's own colours: vanilla leaves (decay, falling leaves, shears)
 * whose models are see-through planes of leaves reaching past the block, so a crown has no
 * block outline. {@link #TONE} shades a whole tree a little differently from its neighbours
 * (the client tints by it), as no two trees in a forest are quite the same colour.
 */
public class FoliageBlock extends UntintedParticleLeavesBlock {
	/** Which of four shades its tree is drawn in, 0 to 3. */
	public static final IntegerProperty TONE = IntegerProperty.create("tone", 0, 3);

	/**
	 * The arguments are vanilla's ({@code UntintedParticleLeavesBlock}): how often a leaf particle
	 * falls, the particle, and the leaves' ambient sound. Starts at tone 0.
	 */
	public FoliageBlock(float particleChance, ParticleOptions particle, AmbientLeavesBlockSoundPlayer ambient, Properties properties) {
		super(particleChance, particle, ambient, properties);
		registerDefaultState(defaultBlockState().setValue(TONE, 0));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		builder.add(TONE);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState state = super.getStateForPlacement(context);
		// Placed by hand: a tone by position, so a hand-built crown varies as grown ones do.
		return state == null ? null : state.setValue(TONE, (int) (Mth.getSeed(context.getClickedPos()) >>> 16 & 3));
	}
}
