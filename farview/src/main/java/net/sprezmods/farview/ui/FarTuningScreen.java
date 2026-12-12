package net.sprezmods.farview.ui;

import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.sprezmods.farview.FarSettings;
import net.sprezmods.farview.FarView;
import net.sprezmods.farview.source.FarSources;

/**
 * The far view's settings in the game (FarKeys' key, F7 by default): changed while the world
 * goes on behind them, each a moment after it is let go, the band or the trees alone made again
 * when only theirs changed. Two slots, A and B, to flip between (FarKeys' other key, F8, in the
 * game too) and compare. Moving a slider while on a preset makes it Custom from the preset's
 * values.
 */
final class FarTuningScreen extends Screen {
	/** The panel: its widgets' left edge and width, and the height of a row of them (GUI pixels). */
	private static final int X = 8, W = 236, ROW = 22;
	/** When a slider last moved (kept and applied once it has been still a moment), or -1. */
	private long dirtyNanos = -1;
	/** The widgets made again at the next tick, showing the new values (not while one handles a click). */
	private boolean rebuild;
	/** The y of the first status line under the widgets, set as the screen is laid out. */
	private int statusY;

	/** The screen, as FarKeys opens it (its key, and development's "open"). */
	FarTuningScreen() {
		super(Component.literal("Far view tuning"));
	}

	@Override
	protected void init() {
		FarSettings s = FarSettings.get();
		int half = (W - 4) / 2, y = 22;
		addRenderableWidget(Button.builder(Component.literal("Far View: " + (s.enabled ? "On" : "Off")), b -> {
			s.enabled = !s.enabled;
			keep();
		}).bounds(X, y, half, 20).tooltip(Tooltip.create(Component.literal("The land past your render distance, out to the horizon. Singleplayer worlds."))).build());
		addRenderableWidget(Button.builder(Component.literal("Quality: " + FarSettings.name(s.preset)), b -> {
			FarSettings.Preset[] all = FarSettings.Preset.values();
			s.preset = all[(s.preset.ordinal() + 1) % all.length];
			keep();
		}).bounds(X + half + 4, y, half, 20).tooltip(Tooltip.create(Component.literal("Potato, Low, Medium, High, Ultra, or Custom (your own values). Moving a slider makes it Custom."))).build());
		y += ROW;
		addRenderableWidget(new IntSlider(y, 256, 4096, 128, s::distance, v -> s.distanceChunks = v, v -> "Far distance: " + v + " chunks",
				"How far the far view reaches. Changing it lays the whole far view out again (the horizon takes the longest to fill)."));
		y += ROW;
		addRenderableWidget(new IntSlider(y, 0, 16384, 256, () -> FarView.effectiveBand(s), v -> s.bandBlocks = v, v -> "Full detail: " + (v == 0 ? "off" : v + " blocks"),
				"How far past your render distance the land is drawn in blocks, every tree and building as the game would: a block wide near you, wider farther out. The costliest part, but each doubling of it costs about one more ring."));
		y += ROW;
		addRenderableWidget(new IntSlider(y, 0, 2048, 64, s::coarse, v -> s.coarseBlocks = v, v -> "Finest for: " + v + " blocks",
				"How sharp the full detail is: how far past your render distance it is a block a column. Past it each ring is twice as far out and its columns twice as wide (2, 4, 8... blocks), so they stay a pixel or two across. More is sharper and costlier."));
		y += ROW;
		addRenderableWidget(new IntSlider(y, 0, 6144, 256, s::trees, v -> s.treeBlocks = v, v -> "Trees: " + (v == 0 ? "off" : v + " blocks"),
				"How far out trees stand as trees past the full detail; past them, forests are drawn as their canopy (the quicker, plainer far view)."));
		y += ROW;
		addRenderableWidget(Button.builder(Component.literal("Shadows: " + (s.sunShadows() ? "On" : "Off")), b -> {
			s.customize(FarView.effectiveBand(s), s.trees());
			s.shadows = !s.shadows;
			keep();
		}).bounds(X, y, half, 20).tooltip(Tooltip.create(Component.literal("The sun's shadows on the far view without a shader pack (a pack lights it itself)."))).build());
		boolean onA = "A".equals(s.slot);
		addRenderableWidget(Button.builder(Component.literal("Copy to " + (onA ? "B" : "A")), b -> {
			s.copyToOther();
			say("Far view: " + s.slot + " copied to " + (onA ? "B" : "A"));
		}).bounds(X + half + 4, y, half, 20).tooltip(Tooltip.create(Component.literal("This slot's values into the other, to change one thing there and compare."))).build());
		y += ROW;
		Button a = addRenderableWidget(Button.builder(Component.literal(onA ? "Slot A (on)" : "Slot A"), b -> flip()).bounds(X, y, half, 20)
				.tooltip(Tooltip.create(Component.literal("F8 flips between A and B, here or in the game."))).build());
		Button bb = addRenderableWidget(Button.builder(Component.literal(onA ? "Slot B" : "Slot B (on)"), b -> flip()).bounds(X + half + 4, y, half, 20)
				.tooltip(Tooltip.create(Component.literal("F8 flips between A and B, here or in the game."))).build());
		a.active = !onA;
		bb.active = onA;
		if (FarSources.VANILLA) {
			y += ROW;
			addRenderableWidget(Button.builder(Component.literal("Vanilla worlds: " + (s.vanillaWorlds ? "On" : "Off")), b -> {
				s.vanillaWorlds = !s.vanillaWorlds;
				keep();
			}).bounds(X, y, W, 20).tooltip(Tooltip.create(Component.literal(
					"Whether Far View also draws worlds made by the game's own generator. Off, it draws only the worlds of mods that work with it, like SRTG."))).build());
		}
		statusY = y + ROW + 2;
	}

	/** Kept and applied at once (a button), the widgets showing the new values. */
	private void keep() {
		FarSettings.get().save();
		dirtyNanos = -1;
		rebuild = true;
	}

	/** To the other slot (a slider's change still waiting kept first), which is said over the hotbar. */
	private void flip() {
		FarSettings s = FarSettings.get();
		if (dirtyNanos >= 0) {
			s.save();
			dirtyNanos = -1;
		}
		s.flip();
		say("Far view " + s.slot + ": " + s.summary());
		rebuild = true;
	}

	/** A line over the hotbar. */
	private void say(String text) {
		if (minecraft.player != null) {
			minecraft.player.sendOverlayMessage(Component.literal(text));
		}
	}

	/** Makes the widgets again if asked (rebuild), and keeps a slider's change once it is still a moment. */
	@Override
	public void tick() {
		if (rebuild) {
			rebuild = false;
			rebuildWidgets();
		}
		// A slider is applied once it has been still a third of a second.
		if (dirtyNanos >= 0 && System.nanoTime() - dirtyNanos > 330_000_000L) {
			dirtyNanos = -1;
			FarSettings.get().save();
		}
	}

	/** The far view's keys work here too: TUNE closes the screen, FLIP flips the slot. */
	@Override
	public boolean keyPressed(KeyEvent e) {
		if (FarKeys.TUNE.matches(e)) {
			onClose();
			return true;
		}
		if (FarKeys.FLIP.matches(e)) {
			flip();
			return true;
		}
		return super.keyPressed(e);
	}

	/** A slider's change still waiting is kept first. */
	@Override
	public void onClose() {
		if (dirtyNanos >= 0) {
			FarSettings.get().save();
		}
		super.onClose();
	}

	/** Not one: the world goes on behind it. */
	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float pt) {
		// The world as it is behind: only the panel darkened.
		g.fill(X - 4, 4, X + W + 4, Math.min(height - 2, statusY + 11 * 6 + 2), 0xA0000000);
	}

	/**
	 * The title, and under the widgets the far view's status: that it is off or not drawing this
	 * world, else how far along its parts are, the frame rate, and the keys.
	 */
	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
		super.extractRenderState(g, mx, my, pt);
		FarSettings s = FarSettings.get();
		g.text(font, "Far view tuning, slot " + s.slot, X, 8, 0xFFFFFFFF);
		FarView.Status st = FarView.status();
		int y = statusY;
		if (!st.running()) {
			line(g, y, !s.on() ? "Off" : FarView.vanillaHeld() ? "Off in vanilla worlds (Vanilla worlds above)" : "Not drawing this world", 0xFFC0C0C0);
			return;
		}
		line(g, y, st.band() == 0 ? "Full detail: off" : st.bandMissing() > 0 ? "Full detail: " + st.bandMissing() + " tiles to come"
				: "Full detail: whole in " + seconds(st.bandSeconds()), 0xFFC8C8C8);
		y += 11;
		line(g, y, st.trees() == 0 ? "Trees: off" : st.treesMissing() > 0 ? "Trees: " + st.treesMissing() + " squares to come" : "Trees: whole in " + seconds(st.treesSeconds()), 0xFFC8C8C8);
		y += 11;
		line(g, y, "Far levels: " + st.levelsWhole() + " of " + st.levels() + (Double.isNaN(st.levelsSeconds()) ? "" : ", all in " + seconds(st.levelsSeconds())), 0xFFC8C8C8);
		y += 11;
		line(g, y, minecraft.getFps() + " fps", 0xFFC8C8C8);
		y += 13;
		line(g, y, FarKeys.TUNE.getTranslatedKeyMessage().getString() + " closes, " + FarKeys.FLIP.getTranslatedKeyMessage().getString() + " flips A and B", 0xFFA0A0A0);
	}

	/** A line of the status at y, cut short to the panel's width. */
	private void line(GuiGraphicsExtractor g, int y, String text, int colour) {
		g.text(font, font.width(text) <= W ? text : font.plainSubstrByWidth(text, W), X, y, colour);
	}

	/** A time to a tenth of a second, or an ellipsis for one not known yet (NaN). */
	private static String seconds(double s) {
		return Double.isNaN(s) ? "…" : String.format(Locale.ROOT, "%.1f s", s);
	}

	/** A slider over whole steps of a setting (customizing a preset as it moves). */
	private final class IntSlider extends AbstractSliderButton {
		/** The setting's least and most, and the step it moves in (its own unit: chunks or blocks). */
		private final int min, max, step;
		/** Puts a value in the settings, and words it on the slider. */
		private final IntConsumer set;
		private final IntFunction<String> label;
		/** The value it shows. */
		private int current;

		/**
		 * A slider on the row at y, from min to max in steps of step: it starts at get's value (brought
		 * within its range), puts each new one with set, shows it as label words it, and has tip as its
		 * tooltip.
		 */
		IntSlider(int y, int min, int max, int step, IntSupplier get, IntConsumer set, IntFunction<String> label, String tip) {
			super(X, y, W, 20, Component.empty(), 0);
			this.min = min;
			this.max = max;
			this.step = step;
			this.set = set;
			this.label = label;
			current = Math.clamp(get.getAsInt(), min, max);
			value = (current - min) / (double) (max - min);
			setTooltip(Tooltip.create(Component.literal(tip)));
			updateMessage();
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.literal(label.apply(current)));
		}

		/**
		 * The slider has moved to another step: a preset becomes Custom from what is in effect, the
		 * value is put in the settings, and they are kept once it has been still a moment (dirtyNanos).
		 */
		@Override
		protected void applyValue() {
			int v = min + (int) Math.round(value * (max - min) / step) * step;
			if (v == current) {
				return;
			}
			current = v;
			FarSettings s = FarSettings.get();
			s.customize(FarView.effectiveBand(s), s.trees());
			set.accept(v);
			dirtyNanos = System.nanoTime();
		}

		@Override
		public void onRelease(MouseButtonEvent e) {
			super.onRelease(e);
			if (dirtyNanos >= 0) {
				// Let go: applied now, and the Quality button shows Custom.
				keep();
			}
		}
	}
}
