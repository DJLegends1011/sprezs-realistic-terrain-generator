package dev.terraintool.block;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Grown trees for saplings: the terrain generator's own trees, grown ahead of time for each
 * species (two sizes, three of each) and shipped in the jar ({@code tree_library/<species>.json},
 * written by mc-export's {@code tree_library} example). A sapling that grows places one of them,
 * turned and mirrored at random, with a tone of its own.
 */
public final class TreeLibrary {
	private static final Logger LOGGER = LoggerFactory.getLogger("terraintool");
	/** Each species' trees, read from the jar when first asked for. */
	private static final Map<String, List<Tree>> CACHE = new ConcurrentHashMap<>();

	/**
	 * One grown tree. {@code blocks}: its blocks as runs of four numbers, x, y, z from the sapling
	 * (y under 0 for the trunk's buried block) and an index into {@code states}, the block states
	 * the tree is made of.
	 */
	record Tree(int[] blocks, BlockState[] states) {
	}

	private TreeLibrary() {
	}

	/** A species' grown trees in the file's order, the smaller size first; empty if it has none. */
	static List<Tree> trees(String species) {
		return CACHE.computeIfAbsent(species, TreeLibrary::load);
	}

	/**
	 * Reads a species' file from the jar: each variant's palette of block states, and its blocks as
	 * runs of four numbers (x, y, z, palette index). A missing file, or one that can't be read
	 * through, is logged and gives the trees read so far.
	 */
	private static List<Tree> load(String species) {
		List<Tree> out = new ArrayList<>();
		try (InputStream in = TreeLibrary.class.getResourceAsStream("/tree_library/" + species + ".json")) {
			if (in == null) {
				LOGGER.warn("No grown trees for {}", species);
				return out;
			}
			JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
			for (var v : root.getAsJsonArray("variants")) {
				JsonObject o = v.getAsJsonObject();
				JsonArray palette = o.getAsJsonArray("palette");
				BlockState[] states = new BlockState[palette.size()];
				for (int i = 0; i < states.length; i++) {
					states[i] = dev.terraintool.world.Substitutes.parse(palette.get(i).getAsString());
				}
				JsonArray b = o.getAsJsonArray("blocks");
				int[] blocks = new int[b.size()];
				for (int i = 0; i < blocks.length; i++) {
					blocks[i] = b.get(i).getAsInt();
				}
				out.add(new Tree(blocks, states));
			}
		} catch (CommandSyntaxException | RuntimeException | java.io.IOException e) {
			LOGGER.warn("Couldn't read the grown trees for {}: {}", species, e.getMessage());
		}
		return out;
	}

	/** Whether a tree can grow into this block: air, plants and leaves give way, the rest doesn't. */
	private static boolean room(BlockState s) {
		return s.isAir() || s.canBeReplaced() || s.is(BlockTags.LEAVES) || s.is(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK, net.minecraft.resources.ResourceLocation.withDefaultNamespace("saplings")));
	}

	/**
	 * Grows one of the species' trees at {@code pos} (the sapling's block), if there's room for
	 * its wood: foliage that would run into something is left out. The trunk's buried block takes
	 * the place of the ground under the sapling. Returns whether it grew.
	 */
	public static boolean grow(ServerLevel level, BlockPos pos, String species, RandomSource random) {
		List<Tree> trees = trees(species);
		if (trees.isEmpty()) {
			return false;
		}
		// Young saplings mostly grow the smaller trees (the first half of the list).
		Tree tree = trees.get(random.nextFloat() < 0.6F ? random.nextInt((trees.size() + 1) / 2) : random.nextInt(trees.size()));
		Rotation rotation = Rotation.getRandom(random);
		Mirror mirror = random.nextBoolean() ? Mirror.FRONT_BACK : Mirror.NONE;
		int tone = random.nextInt(4);
		int[] b = tree.blocks();
		BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
		// Wood needs room everywhere above ground.
		for (int i = 0; i < b.length; i += 4) {
			if (b[i + 1] < 0 || tree.states()[b[i + 3]].is(BlockTags.LEAVES)) {
				continue;
			}
			place(m, pos, b[i], b[i + 1], b[i + 2], rotation, mirror);
			if (!(m.equals(pos)) && !room(level.getBlockState(m))) {
				return false;
			}
		}
		for (int i = 0; i < b.length; i += 4) {
			BlockState state = tree.states()[b[i + 3]].mirror(mirror).rotate(rotation);
			if (state.hasProperty(FoliageBlock.TONE)) {
				state = state.setValue(FoliageBlock.TONE, tone);
			}
			place(m, pos, b[i], b[i + 1], b[i + 2], rotation, mirror);
			boolean buried = b[i + 1] < 0;
			if (buried || m.equals(pos) || room(level.getBlockState(m))) {
				// No neighbour updates: the tree's own blocks already join up as grown.
				level.setBlock(m, state, Block.UPDATE_CLIENTS);
			}
		}
		return true;
	}

	/**
	 * Sets {@code m} to where a tree's block (x, y, z) goes from the sapling at {@code pos}:
	 * mirrored, then turned.
	 */
	private static void place(BlockPos.MutableBlockPos m, BlockPos pos, int x, int y, int z, Rotation rotation, Mirror mirror) {
		if (mirror == Mirror.FRONT_BACK) {
			x = -x;
		}
		int rx = x, rz = z;
		switch (rotation) {
			case CLOCKWISE_90 -> {
				rx = -z;
				rz = x;
			}
			case CLOCKWISE_180 -> {
				rx = -x;
				rz = -z;
			}
			case COUNTERCLOCKWISE_90 -> {
				rx = z;
				rz = -x;
			}
			default -> {
			}
		}
		m.set(pos.getX() + rx, pos.getY() + y, pos.getZ() + rz);
	}
}
