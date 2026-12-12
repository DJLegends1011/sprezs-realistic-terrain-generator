package dev.terraintool.block;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import dev.terraintool.mixin.UseOnContextAccess;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A block of 1–8 layers, each 1/8 block (2 px) tall: terrain surfaces at fractional heights.
 *
 * <p>Modelled on vanilla snow layers, with three differences. Collision matches the visible
 * height, so you walk on the surface rather than sinking in. Placing anything against its top
 * puts it in the full block space above; a loose layer only gives way to a block placed against
 * another block that it's in the way of.
 * And it can be waterlogged, so river and lake beds don't leave air gaps under water.
 *
 * <p>Snow falling on a layer doesn't stack a snow block on it (which would float above a
 * partial surface): it covers the layer ({@link #SNOWY}, a snow top), and melts off in
 * torchlight as snow does. See {@code SnowLayerBlockMixin}.
 */
public class LayerBlock extends Block implements SimpleWaterloggedBlock {
	/** The layers of a full block. */
	public static final int MAX_LAYERS = 8;
	/** Its height in layers, 1 to 8 (vanilla's property, as snow's). */
	public static final IntegerProperty LAYERS = BlockStateProperties.LAYERS;
	/** Water fills the rest of its block. */
	public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
	/** Snow lies on it. */
	public static final BooleanProperty SNOWY = BlockStateProperties.SNOWY;

	/**
	 * What a smooth layer hides of its neighbours: only the face beneath it (see
	 * {@link #getOcclusionShape}).
	 */
	public static final VoxelShape FLOOR = Block.box(0, 0, 0, 16, 0.01, 16);
	/** Shape per layer count; index 0 is unused. */
	private static final VoxelShape[] SHAPES = new VoxelShape[MAX_LAYERS + 1];

	static {
		for (int n = 1; n <= MAX_LAYERS; n++) {
			SHAPES[n] = Block.box(0, 0, 0, 16, n * 2, 16);
		}
	}

	/** Starts as one layer, dry and without snow. */
	public LayerBlock(Properties properties) {
		super(properties);
		registerDefaultState(getStateDefinition().any().setValue(LAYERS, 1).setValue(WATERLOGGED, false).setValue(SNOWY, false));
	}

	/** Its box: the block's whole floor, as high as its layers. */
	private static VoxelShape shape(BlockState state) {
		return SHAPES[state.getValue(LAYERS)];
	}

	/** This block with another layer block's height, waterlogging and snow (grass dying to dirt, say). */
	public BlockState withShapeOf(BlockState other) {
		return defaultBlockState().setValue(LAYERS, other.getValue(LAYERS)).setValue(WATERLOGGED, other.getValue(WATERLOGGED))
				.setValue(SNOWY, other.getValue(SNOWY));
	}

	/** Snow on a layer melts where a light brighter than 11 shines on it, as snow layers do. */
	static boolean melt(BlockState state, ServerLevel level, BlockPos pos) {
		if (!state.getValue(SNOWY) || level.getBrightness(LightLayer.BLOCK, pos.above()) <= 11) {
			return false;
		}
		level.setBlockAndUpdate(pos, state.setValue(SNOWY, false));
		return true;
	}

	/** A snowy layer ticks at random whatever its kind, so its snow can melt. */
	@Override
	protected boolean isRandomlyTicking(BlockState state) {
		return state.getValue(SNOWY) || super.isRandomlyTicking(state);
	}

	@Override
	protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		melt(state, level, pos);
	}

	/** The empty space above a layer block's surface, in blocks: 0 for a full block. */
	public static double gap(BlockState state) {
		return (MAX_LAYERS - state.getValue(LAYERS)) / (double) MAX_LAYERS;
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return shape(state);
	}

	/**
	 * Smooth layers are walked on as the client draws them ({@link SmoothGround#collision}); rock
	 * layers as boxes. Either is solid up to whatever stands on it ({@link #filled}).
	 */
	@Override
	protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return filled(SmoothGround.smooth(state) ? SmoothGround.collision(level, pos, 0, shape(state)) : shape(state), level, pos);
	}

	/** A ground shape and the floor of what stands on it, joined (see {@link #filled}). */
	private record Filled(VoxelShape ground, VoxelShape floor) {
	}

	/**
	 * Joined shapes, kept while there are fewer than {@link #KEEP}. Shapes don't compare by what they
	 * are, so a block whose collision is made anew on each call (one a piston moves, another mod's)
	 * would add one each time: emptied when full rather than growing for as long as the game runs.
	 */
	private static final Map<Filled, VoxelShape> FILLED = new ConcurrentHashMap<>();
	/** How many joined shapes are kept before they are all dropped. */
	private static final int KEEP = 65_536;

	/**
	 * A layer's (or snow's) collision, solid up to the floor of a block standing on it: under a
	 * wall, a trunk or a door's panel, where that block's own collision meets the bottom of its
	 * block. The client draws such a block down to the ground ({@code FootedModel}), but its
	 * collision is its box, and the gap between the box and the surface was a slit under every wall
	 * built on the ground that mobs saw through and arrows flew through (both test the blocks'
	 * collision). Only under that block's floor: a door's panel fills a strip, so its doorway is
	 * walked through as before, and an open fence gate or a top slab fills nothing. Plants and the
	 * like sink onto the surface instead ({@link Grounding}).
	 */
	public static VoxelShape filled(VoxelShape ground, BlockGetter level, BlockPos pos) {
		// Not during world generation (a chunk's animals are checked there): the collision
		// search looks a block past an animal's box, at the neighbouring chunk's layers and snow,
		// and what stands on those must not be read then.
		if (level == null || pos == null || level instanceof WorldGenRegion) {
			return ground;
		}
		BlockPos above = pos.above();
		BlockState on = level.getBlockState(above);
		if (on.isAir() || on.getBlock() instanceof LayerBlock || on.is(Blocks.SNOW) || Grounding.rests(on)) {
			return ground;
		}
		VoxelShape floor = on.getCollisionShape(level, above).getFaceShape(Direction.DOWN);
		if (floor.isEmpty()) {
			return ground;
		}
		if (FILLED.size() > KEEP) {
			FILLED.clear();
		}
		return FILLED.computeIfAbsent(new Filled(ground, floor), f -> Shapes.or(f.ground(), f.floor()).optimize());
	}

	/**
	 * Things that stand on a full face (torches, carpets, lanterns, candles, signs, banners,
	 * redstone, pressure plates, rails) stand on any layer, and are drawn down on its surface
	 * ({@link Grounding}).
	 */
	@Override
	protected VoxelShape getBlockSupportShape(BlockState state, BlockGetter level, BlockPos pos) {
		return Shapes.block();
	}

	/**
	 * Its box, where vanilla would take its collision (a smooth layer's is stepped and can reach
	 * above its block).
	 */
	@Override
	protected VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return shape(state);
	}

	/** Light is stopped by what {@link #getOcclusionShape} covers, not as by a full cube. */
	@Override
	protected boolean useShapeForLightOcclusion(BlockState state) {
		return true;
	}

	/**
	 * A smooth layer hides only the face beneath it: the client draws its top sloped, so at an
	 * edge it may be lower than its box (or not there at all), and a neighbour's face it hid
	 * there would leave a hole to look through. Rock layers are drawn as boxes and hide as boxes.
	 */
	@Override
	protected VoxelShape getOcclusionShape(BlockState state) {
		return SmoothGround.smooth(state) ? FLOOR : shape(state);
	}

	/**
	 * A full block of layers darkens the corners around it as a full cube does (ambient occlusion),
	 * whatever the shape of its collision; a lower one doesn't.
	 */
	@Override
	protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
		return state.getValue(LAYERS) == MAX_LAYERS ? 0.2F : 1.0F;
	}

	/**
	 * Mobs walk in a low layer, as in low snow, and on a high one, as on a bottom slab (where
	 * pathfinding asks of a place, it goes by the surface there: {@code WalkNodeEvaluatorMixin}).
	 */
	@Override
	protected boolean isPathfindable(BlockState state, PathComputationType type) {
		return switch (type) {
			case LAND -> !SmoothGround.legacyPaths && state.getValue(LAYERS) < 4;
			case WATER -> state.getValue(WATERLOGGED);
			default -> false;
		};
	}

	/** Layers rest on a full face, like snow. */
	@Override
	protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
		BlockPos below = pos.below();
		return Block.isFaceFull(level.getBlockState(below).getCollisionShape(level, below), Direction.UP);
	}

	/** Gone when what it rests on goes; a waterlogged one keeps its water flowing. */
	@Override
	protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos,
			Direction direction, BlockPos neighborPos, BlockState neighborState, RandomSource random) {
		if (!state.canSurvive(level, pos)) {
			return Blocks.AIR.defaultBlockState();
		}
		if (state.getValue(WATERLOGGED)) {
			ticks.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
		}
		return super.updateShape(state, level, ticks, pos, direction, neighborPos, neighborState, random);
	}

	/**
	 * More of the same layer stacks into this block, and a block set on it goes above it. But a
	 * loose layer in the way of a block placed against another (its side, under a wall, beside a
	 * trunk) gives way to it, whatever its height (otherwise the block isn't placed at all). Rock
	 * layers don't.
	 */
	@Override
	protected boolean canBeReplaced(BlockState state, BlockPlaceContext context) {
		if (context.getItemInHand().is(asItem())) {
			return state.getValue(LAYERS) < MAX_LAYERS && (!context.replacingClickedOnBlock() || context.getClickedFace() == Direction.UP);
		}
		if (!(context.getItemInHand().getItem() instanceof BlockItem) || !SmoothGround.smooth(state)) {
			return false;
		}
		BlockPos hit = ((UseOnContextAccess) context).terraintool$hit().getBlockPos();
		return context.getLevel().getBlockState(hit) != state;
	}

	/**
	 * Placed into the same kind of layer it adds a layer to it (a full block of them holds no water);
	 * placed anywhere else it is one layer, waterlogged if it went into a water source.
	 */
	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState existing = context.getLevel().getBlockState(context.getClickedPos());
		if (existing.is(this)) {
			// The new layer goes on top of any snow.
			int n = Math.min(MAX_LAYERS, existing.getValue(LAYERS) + 1);
			return existing.setValue(LAYERS, n).setValue(WATERLOGGED, n < MAX_LAYERS && existing.getValue(WATERLOGGED)).setValue(SNOWY, false);
		}
		boolean water = context.getLevel().getFluidState(context.getClickedPos()).getType() == Fluids.WATER;
		return defaultBlockState().setValue(WATERLOGGED, water);
	}

	@Override
	protected FluidState getFluidState(BlockState state) {
		return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(LAYERS, WATERLOGGED, SNOWY);
	}
}
