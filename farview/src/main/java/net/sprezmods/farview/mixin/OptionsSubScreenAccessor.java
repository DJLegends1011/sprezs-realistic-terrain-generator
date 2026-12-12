package net.sprezmods.farview.mixin;

import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** An options screen's list of options (VideoSettingsFarViewMixin adds the far view's). */
@Mixin(OptionsSubScreen.class)
public interface OptionsSubScreenAccessor {
	/** The screen's list of options (its {@code list} field). */
	@Accessor("list")
	OptionsList sprezfarview$list();
}
