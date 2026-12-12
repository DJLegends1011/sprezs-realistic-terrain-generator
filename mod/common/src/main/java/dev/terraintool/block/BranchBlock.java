package dev.terraintool.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A branch: a bark-covered stem through the middle of the block, 2 to 14 pixels thick, with
 * arms out to any of its six faces. The terrain generator builds its trees from these (and
 * vanilla logs where a trunk is a block or more across).
 *
 * <p>An arm stays connected while the block it reaches into is there; between two branches
 * an arm follows the neighbour, so placing a branch against another joins them. Using an axe
 * on a branch shaves it a size thinner (from the thinnest back to the thickest).
 *
 * <p>Besides its six face arms a branch may reach diagonally ({@link Diagonal}): a half arm to
 * the middle of one edge, or a rod through two opposite edges, so branches at 45° run smooth.
 * Diagonal reaches are set by world generation; they don't follow neighbours.
 */
public class BranchBlock extends Block {
	/** Half the stem's width in pixels: thickness 3 is a 6-pixel branch. */
	public static final IntegerProperty THICKNESS = IntegerProperty.create("thickness", 1, 7);
	/** Thickness of a branch placed against something that isn't a branch. */
	private static final int DEFAULT_THICKNESS = 3;
	/** The six faces, in the order of an arm mask's bits: bit i is the arm toward {@code DIRECTIONS[i]}. */
	private static final Direction[] DIRECTIONS = {
			Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.UP, Direction.DOWN };
	/** Its diagonal reach, if any. */
	public static final EnumProperty<Diagonal> DIAGONAL = EnumProperty.create("diagonal", Diagonal.class);
	/** Shapes by thickness, arm mask and diagonal, each built when first asked for. */
	private static final VoxelShape[] SHAPES = new VoxelShape[8 * 64 * Diagonal.values().length];

	/** Starts as a bare stem of the default thickness: no arms, no diagonal. */
	public BranchBlock(Properties properties) {
		super(properties);
		BlockState state = stateDefinition.any().setValue(THICKNESS, DEFAULT_THICKNESS).setValue(DIAGONAL, Diagonal.NONE);
		for (Direction d : DIRECTIONS) {
			state = state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(d), false);
		}
		registerDefaultState(state);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(THICKNESS, PipeBlock.NORTH, PipeBlock.EAST, PipeBlock.SOUTH, PipeBlock.WEST, PipeBlock.UP, PipeBlock.DOWN, DIAGONAL);
	}

	/** The state property of the arm toward a face (vanilla's pipe properties: north, east and so on). */
	private static BooleanProperty arm(Direction d) {
		return PipeBlock.PROPERTY_BY_DIRECTION.get(d);
	}

	@Override
	public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		int t = state.getValue(THICKNESS);
		int mask = 0;
		for (int i = 0; i < DIRECTIONS.length; i++) {
			if (state.getValue(arm(DIRECTIONS[i]))) {
				mask |= 1 << i;
			}
		}
		Diagonal diagonal = state.getValue(DIAGONAL);
		int key = (t * 64 + mask) * Diagonal.values().length + diagonal.ordinal();
		VoxelShape shape = SHAPES[key];
		if (shape == null) {
			shape = buildShape(t, mask, diagonal);
			SHAPES[key] = shape;
		}
		return shape;
	}

	/**
	 * The shape of a branch of thickness {@code t}: the stem's cube in the middle, a box out to the
	 * face for each arm in {@code mask}, and a box for each half of its diagonal reach.
	 */
	private static VoxelShape buildShape(int t, int mask, Diagonal diagonal) {
		double lo = 8 - t, hi = 8 + t;
		VoxelShape shape = Block.box(lo, lo, lo, hi, hi, hi);
		// Diagonal arms, as a box halfway out along each (close enough to hit and stand on).
		for (Diagonal half : diagonal.halves()) {
			int[] d = half.step();
			double cx = 8 + d[0] * 4, cy = 8 + d[1] * 4, cz = 8 + d[2] * 4;
			shape = Shapes.or(shape, Block.box(Math.max(0, cx - t), Math.max(0, cy - t), Math.max(0, cz - t),
					Math.min(16, cx + t), Math.min(16, cy + t), Math.min(16, cz + t)));
		}
		for (int i = 0; i < DIRECTIONS.length; i++) {
			if ((mask & (1 << i)) == 0) {
				continue;
			}
			VoxelShape arm = switch (DIRECTIONS[i]) {
				case NORTH -> Block.box(lo, lo, 0, hi, hi, lo);
				case SOUTH -> Block.box(lo, lo, hi, hi, hi, 16);
				case WEST -> Block.box(0, lo, lo, lo, hi, hi);
				case EAST -> Block.box(hi, lo, lo, 16, hi, hi);
				case DOWN -> Block.box(lo, 0, lo, hi, lo, hi);
				case UP -> Block.box(lo, hi, lo, hi, 16, hi);
			};
			shape = Shapes.or(shape, arm);
		}
		return shape;
	}

	/**
	 * Takes its thickness from what it is placed against (a branch's or a size thinner, thick against
	 * a log), and reaches an arm toward it if that is something to join: a branch, a log, leaves or a
	 * sturdy face.
	 */
	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		Direction toward = context.getClickedFace().getOpposite();
		BlockPos against = context.getClickedPos().relative(toward);
		BlockState there = context.getLevel().getBlockState(against);
		int t = DEFAULT_THICKNESS;
		if (there.getBlock() instanceof BranchBlock) {
			// Stacked on top of a branch it carries the stem on; anywhere else it forks off thinner.
			int under = there.getValue(THICKNESS);
			t = toward == Direction.DOWN ? under : Math.max(1, under - 1);
		} else if (there.is(BlockTags.LOGS)) {
			t = toward.getAxis() == Direction.Axis.Y ? 7 : 5;
		}
		boolean joins = there.getBlock() instanceof BranchBlock || there.is(BlockTags.LOGS) || there.is(BlockTags.LEAVES)
				|| there.isFaceSturdy(context.getLevel(), against, toward.getOpposite());
		return defaultBlockState().setValue(THICKNESS, t).setValue(arm(toward), joins);
	}

	/**
	 * The arm toward a changed neighbour: it follows a branch's arm back, lets go of air (or
	 * anything replaceable), and stays as it is beside any other block.
	 */
	@Override
	public BlockState updateShape(BlockState state, Direction direction, BlockState neighbor, LevelAccessor level, BlockPos pos,
			BlockPos neighborPos) {
		if (neighbor.getBlock() instanceof BranchBlock) {
			return state.setValue(arm(direction), neighbor.getValue(arm(direction.getOpposite())));
		}
		if (neighbor.isAir() || neighbor.canBeReplaced()) {
			return state.setValue(arm(direction), false);
		}
		return state;
	}

	/** (1.20.1 has one use for a block, with or without an item: anything but an axe passes, to the item's own use.) */
	/** An axe shaves the branch a size thinner, the thinnest back to the thickest. */
	@Override
	public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		ItemStack stack = player.getItemInHand(hand);
		if (!stack.is(ItemTags.AXES)) {
			return InteractionResult.PASS;
		}
		int t = state.getValue(THICKNESS);
		level.setBlock(pos, state.setValue(THICKNESS, t == 1 ? 7 : t - 1), Block.UPDATE_ALL_IMMEDIATE);
		level.playSound(player, pos, SoundEvents.AXE_STRIP, SoundSource.BLOCKS, 1.0F, 1.0F);
		return InteractionResult.sidedSuccess(level.isClientSide());
	}

	/** Sky light passes down by the stem: a branch doesn't shade what is under it. */
	@Override
	public boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
		return true;
	}

	/** Never a way through for mobs, however thin the stem. */
	@Override
	public boolean isPathfindable(BlockState state, BlockGetter level, BlockPos pos, PathComputationType type) {
		return false;
	}

	/** Turns the four side arms and the diagonal reach; the arms up and down stay. */
	@Override
	public BlockState rotate(BlockState state, Rotation rotation) {
		BlockState out = state.setValue(DIAGONAL, state.getValue(DIAGONAL).rotate(rotation));
		for (Direction d : Direction.Plane.HORIZONTAL) {
			out = out.setValue(arm(rotation.rotate(d)), state.getValue(arm(d)));
		}
		return out;
	}

	/** Mirrors the four side arms and the diagonal reach. */
	@Override
	public BlockState mirror(BlockState state, Mirror mirror) {
		BlockState out = state.setValue(DIAGONAL, state.getValue(DIAGONAL).mirror(mirror));
		for (Direction d : Direction.Plane.HORIZONTAL) {
			out = out.setValue(arm(mirror.mirror(d)), state.getValue(arm(d)));
		}
		return out;
	}
}
