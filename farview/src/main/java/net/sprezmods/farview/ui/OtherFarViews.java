package net.sprezmods.farview.ui;

import java.nio.file.Path;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import net.sprezmods.farview.FarEvents;
import net.sprezmods.farview.FarPlatform;
import net.sprezmods.farview.FarSettings;
import net.sprezmods.farview.FarViewMod;
import org.slf4j.LoggerFactory;

/**
 * Other far-view mods: with one installed (Distant Horizons, Voxy) the far view stays off, the two
 * would draw the far land over each other. A notice tells the player so, once a launch, at the
 * title screen (or as a world opens, launched straight into one), until they choose not to be told
 * again for that mod (FarSettings.noticesDismissed), with how to switch to the far view.
 */
public final class OtherFarViews {
	private OtherFarViews() {
	}

	/** A far-view mod the far view stands aside for: its mod id and name. */
	public record Other(String id, String name) {
	}

	/** The far-view mods it stands aside for (of several installed, the first here is the one named). */
	private static final Other[] OTHERS = { new Other("distanthorizons", "Distant Horizons"), new Other("voxy", "Voxy") };

	/** The other far-view mod installed, or null. */
	public static Other installed() {
		for (Other o : OTHERS) {
			if (FarPlatform.get().loaded(o.id())) {
				return o;
			}
		}
		return null;
	}

	/** Whether the notice has been shown this launch. */
	private static boolean shown;

	/** With another far view installed: the notice, unless the player chose not to be told again for it. */
	public static void register(Other other) {
		// (Nor in a dev run driving the game: it would wait under the notice.)
		if (FarSettings.get().noticesDismissed.contains(other.id()) || FarViewMod.driven()) {
			return;
		}
		FarEvents.SCREEN_OPENED.add(screen -> {
			if (screen instanceof TitleScreen) {
				show(Minecraft.getInstance(), screen, other);
			}
		});
		FarEvents.CLIENT_JOIN.add(mc -> show(mc, null, other));
	}

	/** Opens the notice, unless shown this launch or dismissed (back: the screen to return to, or null). */
	private static void show(Minecraft mc, Screen back, Other other) {
		if (shown || FarSettings.get().noticesDismissed.contains(other.id())) {
			return;
		}
		shown = true;
		mc.execute(() -> mc.gui.setScreen(new NoticeScreen(back, other)));
	}

	/** Its words: that the far view is off, and how to have it on instead. */
	static String text(Other other) {
		String n = other.name();
		return n + " is installed, so Sprez's Far View is off (the two would draw the far land over each other).\n\nTo use Sprez's Far View instead, remove "
				+ n + " from your mods folder (or turn it off in your launcher) and restart the game.";
	}

	/** The notice: its words, and Open mods folder, OK, Don't show this again. */
	static final class NoticeScreen extends Screen {
		/** How wide its words and buttons are at most (GUI pixels). */
		private static final int WIDTH = 340;
		/** The screen it returns to when closed (the title screen), or null (opened in a world). */
		private final Screen back;
		private final Other other;
		/** The y the title is drawn at, set as the screen is laid out. */
		private int titleY;

		/** The notice that other is installed, returning to back when closed (null: to the game). */
		NoticeScreen(Screen back, Other other) {
			super(Component.literal(other.name() + " is installed"));
			this.back = back;
			this.other = other;
		}

		@Override
		protected void init() {
			int w = Math.min(WIDTH, width - 40);
			MultiLineTextWidget words = new MultiLineTextWidget(Component.literal(text(other)), font).setMaxWidth(w).setCentered(true);
			int buttons = 20 * 2 + 4, block = 18 + words.getHeight() + 16 + buttons;
			int top = Math.max(12, (height - block) / 2);
			words.setPosition((width - words.getWidth()) / 2, top + 18);
			addRenderableWidget(words);
			int y = top + 18 + words.getHeight() + 16, half = (w - 4) / 2, x = (width - w) / 2;
			addRenderableWidget(Button.builder(Component.literal("Open mods folder"), b -> openMods()).bounds(x, y, half, 20).build());
			addRenderableWidget(Button.builder(Component.literal("OK"), b -> onClose()).bounds(x + half + 4, y, half, 20).build());
			addRenderableWidget(Button.builder(Component.literal("Don't show this again"), b -> {
				FarSettings s = FarSettings.get();
				if (!s.noticesDismissed.contains(other.id())) {
					s.noticesDismissed.add(other.id());
				}
				s.save();
				onClose();
			}).bounds(x, y + 24, w, 20).build());
			titleY = top;
		}

		@Override
		public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
			super.extractRenderState(g, mx, my, pt);
			g.centeredText(font, title, width / 2, titleY, 0xFFFFFFFF);
		}

		/** Back to the screen it was opened over (none, in a world). */
		@Override
		public void onClose() {
			minecraft.gui.setScreen(back);
		}

		/** The game's mods folder, in the system's own file browser (26.3 has no helper for it). */
		private static void openMods() {
			Path mods = FarPlatform.get().gameDir().resolve("mods");
			String[] command = switch (Util.getPlatform()) {
				case WINDOWS -> new String[] { "explorer.exe", mods.toString() };
				case OSX -> new String[] { "open", mods.toString() };
				default -> new String[] { "xdg-open", mods.toString() };
			};
			try {
				new ProcessBuilder(command).start();
			} catch (java.io.IOException e) {
				LoggerFactory.getLogger("sprezfarview").warn("Far view: couldn't open {}", mods, e);
			}
		}
	}
}
