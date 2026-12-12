package net.sprezmods.farview.mixin;

import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The game's note of the program it last used: forgotten once the far view has used its own (FarRenderer). */
@Mixin(ShaderInstance.class)
public interface ShaderInstanceAccessor {
	@Accessor("lastProgramId")
	static void sprezfarview$setLastProgramId(int id) {
		throw new AssertionError();
	}
}
