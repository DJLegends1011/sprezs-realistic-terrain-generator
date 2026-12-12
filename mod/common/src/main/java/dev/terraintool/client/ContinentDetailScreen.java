package dev.terraintool.client;

import java.util.List;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;

/**
 * One continent type on the Customize screen: its pictures (taken in the game, on the ground
 * and from the air, shown in turn), what it is like, how big it comes at the world's scale and how long
 * crossing it takes, a map of one from above, and whether the world has it and how often; its
 * plants and animals, to tune ({@link ChoiceListScreen}).
 */
final class ContinentDetailScreen extends Screen {
	/** The texture of the map of one from above, while this screen has it. */
	private static final ResourceLocation THUMB = new ResourceLocation("terraintool", "customize_continent");
	/** How long a picture shows before the next takes its turn (ms). */
	private static final long SHOT_MS = 6000;
	/** The map from above's pixels across. */
	private static final int THUMB_PX = 128;

	/** The Customize screen this page goes back to, whose choices it changes. */
	private final CustomizeContinentsScreen parent;
	/** The continent type shown. */
	private final ContinentChoices.Entry entry;
	/** Which of its pictures is showing (an index into its shots). */
	private int shot;
	/** When that picture came up (ms); kept at now while it is still being read. */
	private long shownAt = System.currentTimeMillis();
	/** The map from above (RGBA) as the previews' thread made it; null until then, or if it couldn't. */
	private volatile byte[] thumbPixels;
	/** In [0], the side (blocks) of the continent that map shows; 0 until known. */
	private final int[] thumbSize = new int[1];
	/** That map as a texture ({@link #THUMB}), once its pixels have come; null until then. */
	private DynamicTexture thumb;
	/** The buttons: whether the world has the type, how often, and whether the world starts on it. */
	private Button include, rate, start;
	/** The picture's rectangle (16:9), and the left edge and width of the words beside it (pixels). */
	private int imgX, imgY, imgW, imgH, colX, colW;

	/**
	 * The page of one continent type, opened from Customize. If the map's previews are there, asks
	 * them for a map of one such continent from above, rolled from the world's seed and the type.
	 */
	ContinentDetailScreen(CustomizeContinentsScreen parent, ContinentChoices.Entry entry) {
		super(Component.literal(entry.name));
		this.parent = parent;
		this.entry = entry;
		if (parent.previews != null) {
			int seed = (int) parent.seed ^ entry.index * 0x9E3779B9;
			parent.previews.recipe(entry.index, seed, THUMB_PX, thumbSize).thenAccept(px -> thumbPixels = px);
		}
	}

	@Override
	protected void init() {
		int top = 24, bottom = height - 32;
		imgW = Math.min((int) (width * 0.6), (bottom - top - 12) * 16 / 9);
		imgH = imgW * 9 / 16;
		imgX = 8;
		imgY = top;
		colX = imgX + imgW + 10;
		colW = width - 8 - colX;
		int y = height - 26, x = width / 2 - 200;
		include = addRenderableWidget(Button.builder(Component.empty(), b -> {
			parent.toggle(entry);
			update();
		}).bounds(x, y, 104, 20).build());
		rate = addRenderableWidget(Button.builder(Component.empty(), b -> {
			parent.cycleRate(entry, 1);
			update();
		}).bounds(x + 108, y, 124, 20).build());
		start = addRenderableWidget(Button.builder(Component.empty(), b -> {
			parent.startOn(entry);
			update();
		}).bounds(x + 236, y, 100, 20).build());
		addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, b -> onClose()).bounds(x + 340, y, 60, 20).build());
		// Its plants and animals, to tune.
		int half = (colW - 4) / 2;
		Button plants = addRenderableWidget(Button.builder(Component.literal("Plants…"), b -> minecraft.setScreen(new ChoiceListScreen(this, entry.name + ": plants",
				"What grows on " + entry.name + ", and how much of it. A plant it hasn't, added, grows on any soft ground in the light whatever the climate "
						+ "(carrots in the Arctic); one left out grows nowhere on it." + mixedNote(), parent.choices.plantRows(entry), null, "", parent::changed)))
				.bounds(colX, y - 24, half, 20).build());
		plants.setTooltip(Tooltip.create(Component.literal("The plants of " + entry.name + " (food plants first): which grow on it, and how much")));
		Button animals = addRenderableWidget(Button.builder(Component.literal("Animals…"), b -> minecraft.setScreen(new ChoiceListScreen(this, entry.name + ": animals",
				"What lives on " + entry.name + ", and how often each spawns. An animal it hasn't, added, is spawned as the land is made on any firm ground, "
						+ "whatever its own spawn rules ask (horses on snow); one left out never spawns on it." + mixedNote(), parent.choices.animalRows(entry), null, "", parent::changed)))
				.bounds(colX + half + 4, y - 24, colW - half - 4, 20).build());
		animals.setTooltip(Tooltip.create(Component.literal("The animals of " + entry.name + ": which live on it, and how many")));
		update();
		// All its pictures read ahead, so turning to the next doesn't wait.
		entry.shots(minecraft).forEach(s -> ContinentShots.texture(minecraft, s, false));
	}

	/**
	 * With mixed biomes, a sentence for the plants' and animals' pages: a type's choices go wherever
	 * its biome is, its parts of other continents too ("" otherwise).
	 */
	private String mixedNote() {
		return parent.choices.mixed ? " With mixed biomes, this goes for " + entry.name + "'s parts of other continents too." : "";
	}

	/** The three buttons' words and tooltips, and whether each can be pressed, as the choices stand. */
	private void update() {
		boolean one = parent.choices.oneContinent;
		include.setMessage(Component.literal(entry.on ? "In this world: Yes" : "In this world: No"));
		include.setTooltip(Tooltip.create(Component.literal(one ? (entry.on ? entry.name + " is the world's one continent" : "Click to make " + entry.name + " the world's one continent")
				: entry.on ? "Click to leave " + entry.name + " out of this world" : "Click to have " + entry.name + " in this world")));
		rate.setMessage(Component.literal("Spawn rate: " + ContinentChoices.RATE_NAMES[entry.rate]));
		rate.active = entry.on && !one;
		rate.setTooltip(Tooltip.create(Component.literal(one ? "With a single continent there is only the one"
				: "How often " + entry.name + " turns up among the continents" + CustomizeContinentsScreen.rateNote(entry.rate) + ". Click to change.")));
		boolean starts = one ? entry.on : entry.name.equals(parent.choices.spawnOn);
		start.setMessage(Component.literal(starts ? "Start here: Yes" : "Start here: No"));
		start.active = !one;
		start.setTooltip(Tooltip.create(Component.literal(one ? "With a single continent you start on it"
				: starts ? "You start on a " + entry.name + " continent. Click to start wherever the world rolls"
						: "Click to start the world on a " + entry.name + " continent (the others are still rolled as they come)")));
	}

	@Override
	public void render(GuiGraphics g, int mx, int my, float pt) {
		// This version's screens draw their own background (1.20.2 moved it into Screen.render).
		renderBackground(g);
		super.render(g, mx, my, pt);
		if (thumbPixels != null && thumb == null) {
			upload(thumbPixels);
		}
		g.drawCenteredString(font, title, width / 2, 8, 0xFFFFFFFF);
		List<ResourceLocation> shots = entry.shots(minecraft);
		g.fill(imgX - 1, imgY - 1, imgX + imgW + 1, imgY + imgH + 1, 0xFF000000);
		if (!shots.isEmpty()) {
			if (shots.size() > 1 && System.currentTimeMillis() - shownAt > SHOT_MS) {
				shot = (shot + 1) % shots.size();
				shownAt = System.currentTimeMillis();
			}
			shot = Math.min(shot, shots.size() - 1);
			ResourceLocation picture = ContinentShots.texture(minecraft, shots.get(shot), false);
			if (picture != null) {
				CustomizeContinentsScreen.picture(g, picture, imgX, imgY, imgX + imgW, imgY + imgH);
			} else {
				g.fill(imgX, imgY, imgX + imgW, imgY + imgH, 0xFF202830);
				g.drawCenteredString(font, "Loading…", imgX + imgW / 2, imgY + imgH / 2 - 4, 0xFFB8B8B8);
				shownAt = System.currentTimeMillis();
			}
			if (!entry.on) {
				g.fill(imgX, imgY, imgX + imgW, imgY + imgH, 0x80000000);
			}
			if (shots.size() > 1) {
				g.drawString(font, "Picture " + (shot + 1) + " of " + shots.size() + " (click for the next)", imgX, imgY + imgH + 4, 0xFFB8B8B8);
			}
		} else {
			g.fill(imgX, imgY, imgX + imgW, imgY + imgH, 0xFF202830);
			if (thumb != null) {
				int side = imgH - 8;
				int x = imgX + (imgW - side) / 2;
				CustomizeContinentsScreen.picture(g, THUMB, x, imgY + 4, x + side, imgY + 4 + side);
			}
			g.drawString(font, "No pictures of this one yet: a map of one from above", imgX, imgY + imgH + 4, 0xFFB8B8B8);
		}
		// What it is like, how big, and a map of one.
		int y = imgY;
		if (!entry.description.isEmpty()) {
			List<FormattedCharSequence> lines = font.split(Component.literal(entry.description), colW);
			for (FormattedCharSequence line : lines) {
				g.drawString(font, line, colX, y, 0xFFE0E0E0);
				y += 10;
			}
			y += 6;
		}
		double scale = parent.choices.scale;
		double lo = entry.sizeLo * scale, hi = entry.sizeHi * scale;
		String size = Math.abs(hi - lo) < 100 ? "About " + CustomizeContinentsScreen.km(lo) + " across"
				: CustomizeContinentsScreen.km(lo).replace(" km", "") + "–" + CustomizeContinentsScreen.km(hi) + " across";
		String foot = Math.abs(hi - lo) < 100 ? CustomizeContinentsScreen.minutes(lo / CustomizeContinentsScreen.WALK) + " to walk across"
				: CustomizeContinentsScreen.minutes(lo / CustomizeContinentsScreen.WALK) + "–" + CustomizeContinentsScreen.minutes(hi / CustomizeContinentsScreen.WALK) + " to walk across";
		for (String s : new String[] { size, foot }) {
			for (FormattedCharSequence line : font.split(Component.literal(s), colW)) {
				g.drawString(font, line, colX, y, 0xFFC8C8C8);
				y += 10;
			}
		}
		int room = height - 58 - (y + 4);
		if (thumb != null && !shots.isEmpty() && room >= 40) {
			int side = Math.min(colW, room - 10);
			g.fill(colX - 1, y + 3, colX + side + 1, y + 5 + side, 0xFF000000);
			CustomizeContinentsScreen.picture(g, THUMB, colX, y + 4, colX + side, y + 4 + side);
			if (thumbSize[0] > 0) {
				g.drawString(font, "One from above, " + CustomizeContinentsScreen.km(thumbSize[0]), colX, y + 7 + side, 0xFF909090);
			}
		}
	}

	/** Makes the map from above a texture ({@link #THUMB}) from its pixels (on the render thread). */
	private void upload(byte[] rgba) {
		NativeImage img = new NativeImage(THUMB_PX, THUMB_PX, false);
		for (int y = 0; y < THUMB_PX; y++) {
			for (int x = 0; x < THUMB_PX; x++) {
				int o = 4 * (y * THUMB_PX + x);
				// NativeImage takes ABGR.
				img.setPixelRGBA(x, y, 0xFF000000 | (rgba[o + 2] & 255) << 16 | (rgba[o + 1] & 255) << 8 | rgba[o] & 255);
			}
		}
		thumb = new DynamicTexture(img);
		minecraft.getTextureManager().register(THUMB, thumb);
	}

	@Override
	public boolean mouseClicked(double mx, double my, int button) {
		if (super.mouseClicked(mx, my, button)) {
			return true;
		}
		if (mx >= imgX && mx < imgX + imgW && my >= imgY && my < imgY + imgH && entry.shots(minecraft).size() > 1) {
			shot = (shot + 1) % entry.shots(minecraft).size();
			shownAt = System.currentTimeMillis();
			minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
			return true;
		}
		return false;
	}

	@Override
	public void onClose() {
		if (thumb != null) {
			minecraft.getTextureManager().release(THUMB);
			thumb = null;
		}
		minecraft.setScreen(parent);
	}
}
