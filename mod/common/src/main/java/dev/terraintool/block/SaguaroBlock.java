package dev.terraintool.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A saguaro: a ribbed column of cactus, a trunk (10 px across) or an arm ({@link #THIN}, 8 px),
 * joined to its neighbours through any of its six faces. The terrain generator grows them as a
 * trunk with arms that step out and rise beside it. Like cactus it pricks whatever touches it,
 * and a piece left without anything under it or beside it falls apart.
 */
public class SaguaroBlock extends Block {
	/** An arm (8 px across) rather than a trunk (10 px). */
	public static final BooleanProperty THIN = BooleanProperty.create("thin");
	/** The six faces, in the order of a join mask's bits: bit i is the join through {@code DIRECTIONS[i]}. */
	private static final Direction[] DIRECTIONS = {
			Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.UP, Direction.DOWN };
	/** Shapes by join mask (thin ones from index 64), each built when first asked for. */
	private static final VoxelShape[] SHAPES = new VoxelShape[2 * 64];

	/** Starts as a piece of trunk joined to nothing. */
	public SaguaroBlock(Properties properties) {
		super(properties);
		BlockState state = stateDefinition.any().setValue(THIN, false);
		for (Direction d : DIRECTIONS) {
			state = state.setValue(arm(d), false);
		}
		registerDefaultState(state);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(PipeBlock.NORTH, PipeBlock.EAST, PipeBlock.SOUTH, PipeBlock.WEST, PipeBlock.UP, PipeBlock.DOWN, THIN);
	}

	/** The state property of the join through a face (vanilla's pipe properties: north, east and so on). */
	public static BooleanProperty arm(Direction d) {
		return PipeBlock.PROPERTY_BY_DIRECTION.get(d);
	}

	/** Its joins as bits, bit i for {@code DIRECTIONS[i]}. */
	private static int mask(BlockState state) {
		int mask = 0;
		for (int i = 0; i < DIRECTIONS.length; i++) {
			if (state.getValue(arm(DIRECTIONS[i]))) {
				mask |= 1 << i;
			}
		}
		return mask;
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		int key = (state.getValue(THIN) ? 64 : 0) + mask(state);
		VoxelShape shape = SHAPES[key];
		if (shape == null) {
			shape = buildShape(state.getValue(THIN), mask(state));
			SHAPES[key] = shape;
		}
		return shape;
	}

	/** The column (from the ground, or from an elbow's underside, to the top or the block above) and its side arms. */
	private static VoxelShape buildShape(boolean thin, int mask) {
		double t = thin ? 4 : 5, a = 4;
		boolean up = (mask & 1 << 4) != 0, down = (mask & 1 << 5) != 0, sideways = (mask & 0b1111) != 0;
		double y0 = down || !sideways ? 0 : 8 - a, y1 = up ? 16 : 15;
		VoxelShape shape = Block.box(8 - t, y0, 8 - t, 8 + t, y1, 8 + t);
		for (int i = 0; i < 4; i++) {
			if ((mask & 1 << i) == 0) {
				continue;
			}
			shape = Shapes.or(shape, switch (DIRECTIONS[i]) {
				case NORTH -> Block.box(8 - a, 8 - a, 0, 8 + a, 8 + a, 8 - t);
				case SOUTH -> Block.box(8 - a, 8 - a, 8 + t, 8 + a, 8 + a, 16);
				case WEST -> Block.box(0, 8 - a, 8 - a, 8 - t, 8 + a, 8 + a);
				default -> Block.box(8 + t, 8 - a, 8 - a, 16, 8 + a, 8 + a);
			});
		}
		return shape;
	}

	/**
	 * Against a saguaro's side it starts an arm joined to it; on top of one it joins it and carries
	 * on as the piece below, trunk or arm. Anywhere else it is joined to nothing: a piece of trunk
	 * (or, under a saguaro, of arm).
	 */
	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		Direction toward = context.getClickedFace().getOpposite();
		BlockState there = context.getLevel().getBlockState(context.getClickedPos().relative(toward));
		boolean joins = there.getBlock() instanceof SaguaroBlock;
		// Against the side of a saguaro it starts an arm; on top it carries on as the block below.
		boolean thin = joins && (toward != Direction.DOWN || there.getValue(THIN));
		return defaultBlockState().setValue(arm(toward), joins && toward != Direction.UP).setValue(THIN, thin);
	}

	/**
	 * Held up by a saguaro under it, by ground that holds cactus or dry vegetation (vanilla's tags),
	 * or by a saguaro beside it that it joins.
	 */
	@Override
	protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
		BlockState below = level.getBlockState(pos.below());
		if (below.getBlock() instanceof SaguaroBlock || below.is(BlockTags.SUPPORTS_CACTUS) || below.is(BlockTags.SUPPORTS_DRY_VEGETATION)) {
			return true;
		}
		for (Direction d : Direction.Plane.HORIZONTAL) {
			if (state.getValue(arm(d)) && level.getBlockState(pos.relative(d)).getBlock() instanceof SaguaroBlock) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The join toward a changed neighbour follows a saguaro's join back, and goes with anything else.
	 * A piece nothing holds up any more is broken a tick later ({@link #tick}).
	 */
	@Override
	protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction direction,
			BlockPos neighborPos, BlockState neighbor, RandomSource random) {
		BlockState out = neighbor.getBlock() instanceof SaguaroBlock
				? state.setValue(arm(direction), neighbor.getValue(arm(direction.getOpposite())))
				: state.setValue(arm(direction), false);
		if (!out.canSurvive(level, pos)) {
			ticks.scheduleTick(pos, this, 1);
		}
		return out;
	}

	/** Breaks, dropping itself, if nothing holds it up. */
	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		if (!state.canSurvive(level, pos)) {
			level.destroyBlock(pos, true);
		}
	}

	/** Pricks whatever is inside its block, with a cactus's damage. */
	@Override
	protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity, InsideBlockEffectApplier effects, boolean past) {
		entity.hurt(level.damageSources().cactus(), 1.0F);
	}

	/** Sky light passes down by the column: it doesn't shade what is under it. */
	@Override
	protected boolean propagatesSkylightDown(BlockState state) {
		return true;
	}

	/** Never a way through for mobs. */
	@Override
	protected boolean isPathfindable(BlockState state, PathComputationType type) {
		return false;
	}

	/** Turns the four side joins; those up and down stay. */
	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		BlockState out = state;
		for (Direction d : Direction.Plane.HORIZONTAL) {
			out = out.setValue(arm(rotation.rotate(d)), state.getValue(arm(d)));
		}
		return out;
	}

	/** Mirrors the four side joins. */
	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		BlockState out = state;
		for (Direction d : Direction.Plane.HORIZONTAL) {
			out = out.setValue(arm(mirror.mirror(d)), state.getValue(arm(d)));
		}
		return out;
	}
}
