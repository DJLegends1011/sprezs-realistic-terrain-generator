package dev.terraintool.client.mixin.dev;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The mouse, moved by a harness (DevCustomize): 26.2's method for it is private. */
@Mixin(MouseHandler.class)
public interface MouseHandlerInvoker {
	/** Moves the mouse to a place in the window, in its pixels. */
	@Invoker("onMove")
	void terraintool$onMove(long window, double x, double y);
}
