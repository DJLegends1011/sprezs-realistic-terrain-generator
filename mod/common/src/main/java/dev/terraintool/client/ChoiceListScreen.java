package dev.terraintool.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;

/**
 * A page of the Customize screen that lists things to have or not, and how often: the world's
 * structures, vanilla's structures, a continent's plants or animals. Each row has its box (in or
 * out), its name and a note, and its rate (Rare to Very common, ×¼ to ×4 of normal); headers
 * split the list into parts. A button at the top may switch the whole list (structures on or
 * off; vanilla's off, all on or chosen one by one), greying the rows when they don't count.
 */
final class ChoiceListScreen extends Screen {
	/** A row's rate button's width, and the margin kept at the screen's edges (pixels). */
	private static final int RATE_W = 72, PAD = 8;
	/** A row's height: taller with pictures. */
	private final int row;

	/** A row of the list (or a header, with only its text). */
	static class Row {
		/**
		 * What the world's settings name it by (a structure kind, a structure set, a plant, an
		 * animal), the grey words after its name where there's room, and its tooltip's words.
		 */
		final String id, note, tip;
		/** Its words (a plant's say what it grows as in a world of vanilla blocks). */
		String name;
		/** Whether it is a header: its name alone, nothing to click. */
		final boolean header;
		/** Whether it is in (its box ticked). */
		boolean on;
		/** How often, when it is in: an index into {@link ContinentChoices#RATES} (2 is normal). */
		int rate = 2;
		/** A picture of it (a texture), or null. */
		ResourceLocation thumb;

		/** A row to choose: in or out as {@code on} says, at the normal rate. */
		Row(String id, String name, String note, String tip, boolean on) {
			this(id, name, note, tip, on, false);
		}

		private Row(String id, String name, String note, String tip, boolean on, boolean header) {
			this.id = id;
			this.name = name;
			this.note = note;
			this.tip = tip;
			this.on = on;
			this.header = header;
		}

		/** A header with these words. */
		static Row header(String text) {
			return new Row("", text, "", "", false, true);
		}

		/** Its weight: 0 out, else its rate's multiple of normal. */
		double weight() {
			return on ? ContinentChoices.RATES[rate] : 0;
		}
	}

	/** The button switching the whole list, and whether the rows count as it stands. */
	interface Master {
		/** The button's words as the list stands (read again after every click). */
		Component label();

		/** The button's tooltip (read again after every click). */
		String tip();

		/** The button pressed: switches the whole list to its next state. */
		void click();

		/** Whether each row's own choice counts (else they show greyed). */
		boolean rowsCount();

		/** What a row shows when they don't: in (all on) or out (all off). */
		default boolean allOn() {
			return false;
		}
	}

	/** The screen this page goes back to. */
	private final Screen parent;
	/** The rows, headers among them, in the order shown. */
	private final List<Row> rows;
	/** The button switching the whole list, or null for a list without one (every row counts). */
	private final Master master;
	/** The words above the list ("" for none), and those shown in place of a list with no rows. */
	private final String intro, empty;
	/** Run after every change: a row clicked, or the whole list switched. */
	private final Runnable changed;
	private Button masterButton;
	/** The list's rectangle on screen (pixels). */
	private int listX, listY, listW, listH;
	/** How far down the list is scrolled (pixels). */
	private double scroll;

	/**
	 * A page titled {@code title} listing {@code rows}, going back to {@code parent}. {@code master}
	 * may be null (no button at the top), {@code intro} empty (no words above the list);
	 * {@code empty} is shown where there are no rows, and {@code changed} runs after every change.
	 */
	ChoiceListScreen(Screen parent, String title, String intro, List<Row> rows, Master master, String empty, Runnable changed) {
		super(Component.literal(title));
		this.parent = parent;
		this.intro = intro;
		this.rows = rows;
		this.master = master;
		this.empty = empty;
		this.changed = changed;
		this.row = rows.stream().anyMatch(r -> r.thumb != null) ? 36 : 20;
	}

	@Override
	protected void init() {
		int top = 22;
		if (master != null) {
			masterButton = addRenderableWidget(Button.builder(master.label(), b -> {
				master.click();
				b.setMessage(master.label());
				b.setTooltip(Tooltip.create(Component.literal(master.tip())));
				changed.run();
			}).bounds(width / 2 - 110, top, 220, 20).build());
			masterButton.setTooltip(Tooltip.create(Component.literal(master.tip())));
			top += 24;
		}
		List<FormattedCharSequence> lines = intro.isEmpty() ? List.of() : font.split(Component.literal(intro), Math.min(width - 2 * PAD, 440));
		listX = Math.max(PAD, width / 2 - 220);
		listW = Math.min(width - 2 * PAD, 440);
		listY = top + 4 + lines.size() * 10;
		listH = height - 34 - listY;
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(width / 2 - 100, height - 26, 200, 20).build());
		scroll = dev.terraintool.util.Java17.clamp(scroll, 0, maxScroll());
	}

	private int maxScroll() {
		return Math.max(0, rows.size() * row - listH);
	}

	/** Whether each row's own choice counts as the list stands (always, without a master button). */
	private boolean counts() {
		return master == null || master.rowsCount();
	}

	@Override
	public void onClose() {
		minecraft.setScreen(parent);
	}

	@Override
	public void render(GuiGraphics g, int mx, int my, float pt) {
		// This version's screens draw their own background (1.20.2 moved it into Screen.render).
		renderBackground(g);
		super.render(g, mx, my, pt);
		g.drawCenteredString(font, title, width / 2, 8, 0xFFFFFFFF);
		int iy = listY - 4 - (intro.isEmpty() ? 0 : font.split(Component.literal(intro), listW).size() * 10);
		for (FormattedCharSequence line : intro.isEmpty() ? List.<FormattedCharSequence>of() : font.split(Component.literal(intro), listW)) {
			g.drawString(font, line, listX, iy, 0xFFB8B8B8);
			iy += 10;
		}
		g.fill(listX, listY, listX + listW, listY + listH, 0x60000000);
		if (rows.isEmpty()) {
			g.drawCenteredString(font, empty, width / 2, listY + 10, 0xFFA0A0A0);
			return;
		}
		boolean counts = counts();
		g.enableScissor(listX, listY, listX + listW, listY + listH);
		boolean inList = mx >= listX && mx < listX + listW && my >= listY && my < listY + listH;
		Row tipRow = null;
		int tipPart = -1;
		for (int k = 0; k < rows.size(); k++) {
			Row r = rows.get(k);
			int y = listY + k * row - (int) scroll;
			if (y + row <= listY || y >= listY + listH) {
				continue;
			}
			if (r.header) {
				g.drawString(font, r.name, listX + 4, y + (row - 8) / 2 + 1, 0xFFFFD27F);
				continue;
			}
			boolean hover = inList && my >= y && my < y + row && counts;
			int part = hover ? part(mx) : -1;
			if (hover) {
				g.fill(listX, y, listX + listW, y + row, 0x28FFFFFF);
				tipRow = r;
				tipPart = part;
			}
			boolean on = counts ? r.on : master.allOn();
			int cbx = listX + 4, cby = y + (row - 12) / 2;
			CustomizeContinentsScreen.sprite(g, on ? (part == 0 ? CustomizeContinentsScreen.CHECKBOX_SELECTED_HIGHLIGHTED : CustomizeContinentsScreen.CHECKBOX_SELECTED)
					: (part == 0 ? CustomizeContinentsScreen.CHECKBOX_HIGHLIGHTED : CustomizeContinentsScreen.CHECKBOX), cbx, cby, 12, 12);
			int nx = cbx + 18, rx = listX + listW - 8 - RATE_W;
			if (r.thumb != null) {
				int ty = y + (row - 32) / 2;
				CustomizeContinentsScreen.picture(g, r.thumb, nx, ty, nx + 48, ty + 32);
				nx += 54;
			}
			int nameW = rx - 6 - nx;
			String name = fit(r.name, nameW);
			boolean bright = counts && r.on;
			g.drawString(font, name, nx, y + (row - 8) / 2, bright ? 0xFFFFFFFF : 0xFF808080);
			int used = font.width(name);
			if (used + 8 < nameW && !r.note.isEmpty()) {
				g.drawString(font, fit("  " + r.note, nameW - used), nx + used, y + (row - 8) / 2, 0xFF909090);
			}
			int ry = y + (row - 14) / 2;
			CustomizeContinentsScreen.sprite(g, !bright ? CustomizeContinentsScreen.BUTTON_DISABLED : part == 2 ? CustomizeContinentsScreen.BUTTON_HIGHLIGHTED
					: CustomizeContinentsScreen.BUTTON, rx, ry, RATE_W, 14);
			String rate = !counts ? (master.allOn() ? "Normal" : "None") : r.on ? ContinentChoices.RATE_NAMES[r.rate] : "None";
			g.drawCenteredString(font, rate, rx + RATE_W / 2, ry + 3, bright ? 0xFFFFFFFF : 0xFFA0A0A0);
		}
		g.disableScissor();
		int max = maxScroll();
		if (max > 0) {
			int track = listX + listW - 4;
			int thumbH = Math.max(12, listH * listH / (rows.size() * row));
			int thumbY = listY + (int) ((listH - thumbH) * (scroll / max));
			g.fill(track, listY, track + 4, listY + listH, 0x60000000);
			g.fill(track, thumbY, track + 4, thumbY + thumbH, 0xFFC0C0C0);
		}
		if (tipRow != null) {
			List<FormattedCharSequence> tip = new ArrayList<>();
			int w = Math.min(240, width / 2);
			switch (tipPart) {
				case 0 -> tip.addAll(font.split(Component.literal(tipRow.on ? "In: click to leave " + tipRow.name + " out" : "Out: click to have " + tipRow.name), w));
				case 2 -> tip.addAll(font.split(Component.literal(!tipRow.on ? "None: click to have " + tipRow.name
						: "How many: " + ContinentChoices.RATE_NAMES[tipRow.rate].toLowerCase(Locale.ROOT) + CustomizeContinentsScreen.rateNote(tipRow.rate)
								+ ". Click for more, right-click for fewer."), w));
				default -> {
					tip.add(Component.literal(tipRow.name).getVisualOrderText());
					if (!tipRow.tip.isEmpty()) {
						tip.addAll(font.split(Component.literal(tipRow.tip).withStyle(st -> st.withColor(0xFFC8C8C8)), w));
					}
				}
			}
			setTooltipForNextRenderPass(tip);
		}
	}

	/** The text cut to w pixels, an ellipsis where it was cut ("" where there's no room at all). */
	private String fit(String s, int w) {
		if (w <= 0) {
			return "";
		}
		return font.width(s) <= w ? s : font.plainSubstrByWidth(s, Math.max(0, w - font.width("…"))) + "…";
	}

	/** Which part of a row x is over: 0 the box, 2 the rate, 1 the rest. */
	private int part(double x) {
		if (x < listX + 18) {
			return 0;
		}
		int rx = listX + listW - 8 - RATE_W;
		return x >= rx && x < rx + RATE_W ? 2 : 1;
	}

	@Override
	public boolean mouseClicked(double mx, double my, int button) {
		if (super.mouseClicked(mx, my, button)) {
			return true;
		}
		if (counts() && mx >= listX && mx < listX + listW && my >= listY && my < listY + listH) {
			int k = (int) ((my - listY + scroll) / row);
			if (k >= 0 && k < rows.size() && !rows.get(k).header) {
				Row r = rows.get(k);
				if (part(mx) == 2 && r.on) {
					r.rate = Math.floorMod(r.rate + (button == 1 ? -1 : 1), ContinentChoices.RATES.length);
				} else if (part(mx) == 2) {
					r.on = true;
				} else {
					r.on = !r.on;
				}
				changed.run();
				minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double sy) {
		if (mx >= listX && mx < listX + listW && my >= listY && my < listY + listH) {
			scroll = dev.terraintool.util.Java17.clamp(scroll - sy * row, 0, maxScroll());
			return true;
		}
		return super.mouseScrolled(mx, my, sy);
	}
}
