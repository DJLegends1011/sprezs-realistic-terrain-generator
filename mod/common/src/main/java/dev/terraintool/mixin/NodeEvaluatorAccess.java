package dev.terraintool.mixin;

import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The level a node evaluator is finding a path through ({@code WalkNodeEvaluatorMixin}). */
@Mixin(NodeEvaluator.class)
public interface NodeEvaluatorAccess {
	@Accessor("level")
	PathNavigationRegion terraintool$level();
}
