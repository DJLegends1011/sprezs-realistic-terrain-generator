package net.sprezmods.farview.mixin;

import java.util.Arrays;

import com.mojang.serialization.Codec;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.network.chat.Component;
import net.sprezmods.farview.FarSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Without Sodium (whose video settings have the far view's page, FarSodiumOptions): the far view's
 * switch and quality at the end of the game's own video settings.
 */
@Mixin(VideoSettingsScreen.class)
abstract class VideoSettingsFarViewMixin {
	@Inject(method = "addOptions", at = @At("RETURN"))
	private void sprezfarview$farView(CallbackInfo ci) {
		FarSettings s = FarSettings.get();
		OptionInstance<Boolean> on = OptionInstance.createBoolean("options.sprezfarview", OptionInstance.cachedConstantTooltip(Component.translatable("options.sprezfarview.tooltip")), s.enabled, v -> {
			s.enabled = v;
			s.save();
		});
		OptionInstance<FarSettings.Preset> quality = new OptionInstance<>("options.sprezfarview.quality", p -> net.minecraft.client.gui.components.Tooltip.create(Component.literal(FarSettings.describe(p))),
				(caption, p) -> Component.translatable("options.sprezfarview.quality." + p.name().toLowerCase(java.util.Locale.ROOT)),
				new OptionInstance.Enum<>(Arrays.asList(FarSettings.Preset.values()), Codec.STRING.xmap(FarSettings.Preset::valueOf, FarSettings.Preset::name)), s.preset, p -> {
					s.preset = p;
					s.save();
				});
		var list = ((OptionsSubScreenAccessor) (Object) this).sprezfarview$list();
		list.addHeader(Component.translatable("options.sprezfarview.header"));
		list.addSmall(on, quality);
	}
}
