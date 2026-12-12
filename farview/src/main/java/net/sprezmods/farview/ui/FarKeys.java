package net.sprezmods.farview.ui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.sprezmods.farview.FarEvents;
import net.sprezmods.farview.FarSettings;
import net.sprezmods.farview.FarView;

/** The far view's keys: its tuning screen (F7), and flipping between its two slots, A and B (F8). */
public final class FarKeys {
	/** Opens the tuning screen, and closes it (F7 unless bound to another). */
	public static final KeyMapping TUNE = new KeyMapping("key.sprezfarview.tuning", InputConstants.KEY_F7, KeyMapping.Category.MISC);
	/** Flips between slots A and B, in the game and on the tuning screen (F8 unless bound to another). */
	public static final KeyMapping FLIP = new KeyMapping("key.sprezfarview.flip", InputConstants.KEY_F8, KeyMapping.Category.MISC);

	private FarKeys() {
	}

	/** Its keys' ticks (the loader registers the keys themselves, TUNE and FLIP, when FarViewMod.keys says so). */
	public static void register() {
		FarEvents.CLIENT_TICK.add(FarKeys::tick);
	}

	/**
	 * Development (SRTG's dev tools: DevPerf's devTune, DevCine's far): what the tuning screen would
	 * do, by name: open, close, flip, copy, or a value set as name=value (distance, band, coarse,
	 * trees). And the player and view moved, name=value too: pitch, yaw, up, y, east, fov.
	 */
	public static void dev(String action) {
		Minecraft mc = Minecraft.getInstance();
		FarSettings s = FarSettings.get();
		switch (action) {
			case "open" -> mc.gui.setScreen(new FarTuningScreen());
			case "close" -> mc.gui.setScreen(null);
			case "flip" -> s.flip();
			case "copy" -> s.copyToOther();
			default -> {
				String[] kv = action.split("=", 2);
				int v = Integer.parseInt(kv[1]);
				// The camera (not the settings): pitch, yaw, the field of view, and teleports (up and east
				// by so many blocks, y to that height).
				switch (kv[0]) {
					case "pitch" -> {
						mc.player.setXRot(v);
						return;
					}
					case "yaw" -> {
						mc.player.setYRot(v);
						return;
					}
					case "up" -> {
						mc.player.connection.sendCommand("tp @s ~ ~" + v + " ~");
						return;
					}
					case "y" -> {
						mc.player.connection.sendCommand("tp @s ~ " + v + " ~");
						return;
					}
					case "fov" -> {
						mc.options.fov().set(v);
						return;
					}
					case "east" -> {
						mc.player.connection.sendCommand("tp @s ~" + v + " ~ ~");
						return;
					}
					default -> {
					}
				}
				s.customize(FarView.effectiveBand(s), s.trees());
				switch (kv[0]) {
					case "trees" -> s.treeBlocks = v;
					case "band" -> s.bandBlocks = v;
					case "coarse" -> s.coarseBlocks = v;
					case "distance" -> s.distanceChunks = v;
					default -> throw new IllegalArgumentException(action);
				}
				s.save();
			}
		}
	}

	/** Development: whether a screen is the tuning screen (the world goes on behind it). */
	public static boolean tuning(net.minecraft.client.gui.screens.Screen screen) {
		return screen instanceof FarTuningScreen;
	}

	/** Development: what is in effect and how far along, in a line. */
	public static String devStatus() {
		return FarSettings.get().slot + " " + FarSettings.get().summary() + "; " + FarView.status();
	}

	/**
	 * Each client tick, the keys pressed since: TUNE opens the tuning screen if no screen is up; FLIP
	 * flips the slot, and says over the hotbar which it is now and what it draws.
	 */
	private static void tick(Minecraft mc) {
		while (TUNE.consumeClick()) {
			if (mc.gui.screen() == null) {
				mc.gui.setScreen(new FarTuningScreen());
			}
		}
		while (FLIP.consumeClick()) {
			FarSettings s = FarSettings.get();
			s.flip();
			if (mc.player != null) {
				mc.player.sendOverlayMessage(Component.literal("Far view " + s.slot + ": " + s.summary()));
			}
		}
	}
}
