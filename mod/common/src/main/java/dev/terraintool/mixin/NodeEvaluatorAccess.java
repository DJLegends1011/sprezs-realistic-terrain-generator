package dev.terraintool.mixin;

import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The level a node evaluator is finding a path through ({@code WalkNodeEvaluatorMixin}). */
@Mixin(NodeEvaluator.class)
public interface NodeEvaluatorAccess {
	/** The context of the path being found: its level is where the evaluator reads blocks. */
	@Accessor("currentContext")
	PathfindingContext terraintool$context();
}
