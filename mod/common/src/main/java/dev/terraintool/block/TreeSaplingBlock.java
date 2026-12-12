package dev.terraintool.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A sapling of one of the terrain generator's species. It grows as vanilla saplings do (two
 * stages in the light, or bone meal) into one of that species' grown trees ({@link TreeLibrary}),
 * if there's room for its wood.
 */
public class TreeSaplingBlock extends VegetationBlock implements BonemealableBlock {

	/** 26.2 asks every block for its codec (26.3 no longer does). */
	@Override
	protected com.mojang.serialization.MapCodec<? extends TreeSaplingBlock> codec() {
		return simpleCodec(p -> new TreeSaplingBlock(p, species, dry));
	}

	/** 0 as planted, 1 once it has taken: its next growth is the tree (vanilla's property). */
	public static final IntegerProperty STAGE = BlockStateProperties.STAGE;
	/** Its outline: 12 pixels across and high. */
	private static final VoxelShape SHAPE = Block.column(12, 0, 12);
	/** The species it grows into, as the tree library names it ("red_oak"). */
	private final String species;
	/** Whether it grows on sand and dry soil too. */
	private final boolean dry;

	/** {@code dry}: grows on sand and dry soil (a saguaro), not only where plants grow. */
	public TreeSaplingBlock(Properties properties, String species, boolean dry) {
		super(properties);
		this.species = species;
		this.dry = dry;
		registerDefaultState(stateDefinition.any().setValue(STAGE, 0));
	}

	/** The species it grows into, as the tree library names it ("red_oak"). */
	public String species() {
		return species;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(STAGE);
	}

	@Override
	protected boolean mayPlaceOn(BlockState state, BlockGetter level, BlockPos pos) {
		return state.is(BlockTags.SUPPORTS_VEGETATION) || (dry && state.is(BlockTags.SUPPORTS_DRY_VEGETATION));
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}

	@Override
	protected boolean isRandomlyTicking(BlockState state) {
		return true;
	}

	/** As vanilla's saplings: with light of 9 or more above it, one random tick in seven moves it on. */
	@Override
	protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		if (level.getMaxLocalRawBrightness(pos.above()) >= 9 && random.nextInt(7) == 0) {
			advance(level, pos, state, random);
		}
	}

	/** Moves it on: to its second stage, or from that into a tree (it stays a sapling if there's no room). */
	private void advance(ServerLevel level, BlockPos pos, BlockState state, RandomSource random) {
		if (state.getValue(STAGE) == 0) {
			level.setBlock(pos, state.setValue(STAGE, 1), Block.UPDATE_NONE);
		} else {
			TreeLibrary.grow(level, pos, species, random);
		}
	}

	@Override
	public boolean isValidBonemealTarget(LevelReader level, BlockPos pos, BlockState state) {
		return true;
	}

	@Override
	public boolean isBonemealSuccess(Level level, RandomSource random, BlockPos pos, BlockState state) {
		return random.nextFloat() < 0.45F;
	}

	@Override
	public void performBonemeal(ServerLevel level, RandomSource random, BlockPos pos, BlockState state) {
		advance(level, pos, state, random);
	}
}
