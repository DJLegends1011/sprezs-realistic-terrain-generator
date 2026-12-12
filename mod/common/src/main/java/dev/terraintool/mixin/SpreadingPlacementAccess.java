package dev.terraintool.mixin;

import java.util.Optional;

import net.minecraft.core.Vec3i;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** A structure placement's own settings, to rebuild it at another rate ({@link dev.terraintool.world.VanillaStructures}). */
@Mixin(StructurePlacement.class)
public interface SpreadingPlacementAccess {
	/** Which of vanilla's random draws decides, by the frequency, whether a start is kept. */
	@Invoker("frequencyReductionMethod")
	StructurePlacement.FrequencyReductionMethod terraintool$reduction();

	/** The share of its possible starts that are kept, 0 to 1. */
	@Invoker("frequency")
	float terraintool$frequency();

	/** The number that sets this placement's randomness apart from other placements' in the same world. */
	@Invoker("salt")
	int terraintool$salt();

	/** How far from its chunk's corner {@code /locate} says a start is. */
	@Invoker("locateOffset")
	Vec3i terraintool$locateOffset();

	/** The structure set it keeps clear of, and by how many chunks, if any. */
	@Invoker("exclusionZone")
	Optional<StructurePlacement.ExclusionZone> terraintool$exclusion();
}
