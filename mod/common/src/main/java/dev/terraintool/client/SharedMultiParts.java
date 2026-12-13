package dev.terraintool.client;

import java.util.List;
import java.util.function.Predicate;

import dev.terraintool.TerrainTool;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import org.apache.commons.lang3.tuple.Pair;

/**
 * This Minecraft bakes a multipart block's model once for each of its block states, and each bake
 * makes its own list of every part with its own condition objects. A branch has 147 parts and
 * 8,512 states (17,024 for mangrove's, which can be waterlogged), so SRTG's ten branches made
 * 13.8 million parts and about 60 million condition objects: some 5.5 GB held for as long as the
 * game runs (26.x bakes a multipart block's parts once). For SRTG's own blocks, a part's condition
 * is made once ({@code SelectorMixin}) and every state's model shares the parts the first state's
 * bake made ({@code MultiPartMixin}). Each state still has its own model, as in vanilla: a model
 * remembers which parts each state it has drawn uses, in a map that isn't safe to share between
 * the threads that build chunks' meshes.
 */
public final class SharedMultiParts {
	private SharedMultiParts() {}

	/** A part's condition, made for one block's states. */
	public record Condition(StateDefinition<Block, BlockState> definition, Predicate<BlockState> predicate) {}

	/** The parts a multipart block's first bake made (each a condition and its model), for the transform it was baked with. */
	public record Parts(ModelState transform, List<Pair<Predicate<BlockState>, BakedModel>> parts) {}

	/** Whether a block is one of SRTG's (only their models are shared: other mods' and vanilla's are baked as vanilla bakes them). */
	public static boolean ours(StateDefinition<Block, BlockState> definition) {
		return BuiltInRegistries.BLOCK.getKey(definition.getOwner()).getNamespace().equals(TerrainTool.MOD_ID);
	}
}
