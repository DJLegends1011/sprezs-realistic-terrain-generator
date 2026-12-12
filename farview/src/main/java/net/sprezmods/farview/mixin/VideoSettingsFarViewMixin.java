package net.sprezmods.farview.mixin;

import java.util.Arrays;

import com.mojang.serialization.Codec;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.screens.VideoSettingsScreen;
import net.minecraft.network.chat.Component;
import net.sprezmods.farview.FarSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Without Sodium or Embeddium (whose video settings replace these; there the far view's F7
 * tuning screen has its settings): the far view's switch and quality at the end of the game's own
 * video settings.
 */
@Mixin(VideoSettingsScreen.class)
abstract class VideoSettingsFarViewMixin {
	@Shadow
	private OptionsList list;

	@Inject(method = "init", at = @At("TAIL"))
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
		list.addSmall(on, quality);
	}
}
