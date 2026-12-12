package dev.terraintool.client.fauna;

import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;

/** A deer as drawn: whether it carries antlers. */
public class DeerRenderState extends LivingEntityRenderState {
	/** The deer's own {@code hasAntlers}; a fawn's are never drawn ({@link DeerModel#setupAnim}). */
	public boolean antlers;
}
