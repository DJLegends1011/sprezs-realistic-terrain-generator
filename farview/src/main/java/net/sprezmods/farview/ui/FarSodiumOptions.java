package net.sprezmods.farview.ui;

import net.caffeinemc.mods.sodium.api.config.ConfigEntryPoint;
import net.caffeinemc.mods.sodium.api.config.StorageEventHandler;
import net.caffeinemc.mods.sodium.api.config.option.OptionImpact;
import net.caffeinemc.mods.sodium.api.config.structure.ConfigBuilder;
import net.caffeinemc.mods.sodium.api.config.structure.OptionGroupBuilder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.sprezmods.farview.FarSettings;

/**
 * The far view's page in Sodium's video settings (its config API: the entrypoint
 * sodium:config_api_user, called only when Sodium is installed): on or off, a preset, and the
 * player's own values when the preset is Custom.
 */
public final class FarSodiumOptions implements ConfigEntryPoint {
	/** An option's id: name in the far view's namespace. */
	private static ResourceLocation id(String name) {
		return ResourceLocation.fromNamespaceAndPath("sprezfarview", name);
	}

	/** A preset's name as the Quality option shows it. */
	private static Component name(FarSettings.Preset p) {
		return Component.literal(switch (p) {
			case POTATO -> "Potato";
			case LOW -> "Low";
			case MEDIUM -> "Medium";
			case HIGH -> "High";
			case ULTRA -> "Ultra";
			case CUSTOM -> "Custom";
		});
	}

	/**
	 * The page: Far View on or off and its Quality, then the Custom values (distance, full detail,
	 * trees, shadows), open to change only while it is on and Quality is Custom. Each change is kept
	 * with FarSettings.save, which lays the far view out again.
	 */
	@Override
	public void registerConfigLate(ConfigBuilder b) {
		FarSettings s = FarSettings.get();
		StorageEventHandler keep = s::save;
		ResourceLocation enabled = id("enabled"), preset = id("preset");
		OptionGroupBuilder main = b.createOptionGroup().setName(Component.literal("Far view"));
		main.addOption(b.createBooleanOption(enabled).setName(Component.literal("Far View"))
				.setTooltip(Component.literal("The land past your render distance, out to the horizon, drawn from the world's generator. Singleplayer worlds; off while Distant Horizons is installed."))
				.setImpact(OptionImpact.MEDIUM).setDefaultValue(true).setBinding(v -> s.enabled = v, () -> s.enabled).setStorageHandler(keep));
		main.addOption(b.createEnumOption(preset, FarSettings.Preset.class).setName(Component.literal("Quality"))
				.setTooltip(p -> Component.literal(FarSettings.describe(p))).setElementNameProvider(FarSodiumOptions::name).setImpact(OptionImpact.VARIES)
				.setDefaultValue(FarSettings.Preset.HIGH).setBinding(v -> s.preset = v, () -> s.preset).setStorageHandler(keep)
				.setEnabledProvider(state -> state.readBooleanOption(enabled), enabled));
		OptionGroupBuilder own = b.createOptionGroup().setName(Component.literal("Custom"));
		own.addOption(b.createIntegerOption(id("distance")).setName(Component.literal("Far View Distance"))
				.setTooltip(Component.literal("How far the far view reaches, in chunks."))
				.setRange(256, 4096, 128).setValueFormatter(v -> Component.literal(v + " chunks")).setImpact(OptionImpact.LOW).setDefaultValue(1024)
				.setBinding(v -> s.distanceChunks = v, () -> s.distanceChunks).setStorageHandler(keep)
				.setEnabledProvider(state -> state.readBooleanOption(enabled) && state.readEnumOption(preset, FarSettings.Preset.class) == FarSettings.Preset.CUSTOM, enabled, preset));
		own.addOption(b.createIntegerOption(id("band")).setName(Component.literal("Full Detail"))
				.setTooltip(Component.literal("How far past your render distance the land is drawn in blocks, with every tree, before the lighter far view takes over: a block wide near you, wider farther out. The most costly setting."))
				.setRange(0, 16384, 256).setValueFormatter(v -> Component.literal(v == 0 ? "Off" : v + " blocks")).setImpact(OptionImpact.HIGH).setDefaultValue(4096)
				.setBinding(v -> s.bandBlocks = v, () -> s.bandBlocks).setStorageHandler(keep)
				.setEnabledProvider(state -> state.readBooleanOption(enabled) && state.readEnumOption(preset, FarSettings.Preset.class) == FarSettings.Preset.CUSTOM, enabled, preset));
		own.addOption(b.createIntegerOption(id("trees")).setName(Component.literal("Tree Distance"))
				.setTooltip(Component.literal("How far out trees stand as trees; past it, forests are drawn as their canopy."))
				.setRange(0, 6144, 256).setValueFormatter(v -> Component.literal(v == 0 ? "Off" : v + " blocks")).setImpact(OptionImpact.MEDIUM).setDefaultValue(2048)
				.setBinding(v -> s.treeBlocks = v, () -> s.treeBlocks).setStorageHandler(keep)
				.setEnabledProvider(state -> state.readBooleanOption(enabled) && state.readEnumOption(preset, FarSettings.Preset.class) == FarSettings.Preset.CUSTOM, enabled, preset));
		own.addOption(b.createBooleanOption(id("shadows")).setName(Component.literal("Far Shadows"))
				.setTooltip(Component.literal("The sun's shadows on the far view: hills and mountains shade the land behind them. (With a shader pack, the pack lights the far view.)"))
				.setImpact(OptionImpact.LOW).setDefaultValue(true).setBinding(v -> s.shadows = v, () -> s.shadows).setStorageHandler(keep)
				.setEnabledProvider(state -> state.readBooleanOption(enabled) && state.readEnumOption(preset, FarSettings.Preset.class) == FarSettings.Preset.CUSTOM, enabled, preset));
		b.registerOwnModOptions().setName("Sprez's Far View").addPage(b.createOptionPage().setName(Component.literal("Far View")).addOptionGroup(main).addOptionGroup(own));
	}
}
