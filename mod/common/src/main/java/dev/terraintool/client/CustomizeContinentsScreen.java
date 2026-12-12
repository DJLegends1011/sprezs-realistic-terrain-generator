package dev.terraintool.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.terraintool.world.ContinentsChunkGenerator;
import dev.terraintool.world.ContinentsSettings;
import dev.terraintool.world.Native;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPreset;

/**
 * Customize for the world type (Sprez's Realistic Terrain Generator): how big the continents are and how
 * much sea lies between them (with what crossing them takes, on foot and by boat), which
 * continent types the world has and how often each turns up, whether each continent is one biome
 * or mixes in others, with a map of the continents around the spawn as they will be and pictures
 * of every type ({@link ContinentDetailScreen}).
 *
 * <p>The choices go into the world's generator ({@link ContinentsSettings}), which applies them
 * to the world's definition when the world is first opened.
 */
public class CustomizeContinentsScreen extends Screen {
	/** The world type this screen customizes (the world preset terraintool:continents). */
	public static final ResourceKey<WorldPreset> PRESET = ResourceKey.create(Registries.WORLD_PRESET, new ResourceLocation("terraintool", "continents"));

	/** The spacing slider's steps: the sea between continents (km). */
	private static final double[] OCEAN_KM = { 0.05, 0.1, 0.2, 0.3, 0.5, 1, 1.5, 2, 2.5, 3, 4, 5, 6, 8, 10, 12, 15, 20, 25, 30, 40 };
	/** The size slider's ends and its step (the continents' scale). */
	private static final double SCALE_MIN = 0.25, SCALE_MAX = 3.0, SCALE_STEP = 0.05;
	/** Blocks a second on foot, sprinting, and in a boat. */
	static final double WALK = 4.317, SPRINT = 5.612, BOAT = 8.0;
	/** The map's texture, while this screen has it. */
	private static final ResourceLocation MAP = new ResourceLocation("terraintool", "customize_map");
	/** The open sea on the map: the thumbnails' deepest sea, so their squares don't show. */
	private static final int SEA = 0xFF2C3680;
	/** A list row's height, its rate button's width, and the margin kept at the screen's edges (pixels). */
	private static final int ROW = 24, RATE_W = 66, PAD = 8;
	/** How long the choices must stand unchanged before the map is made again (ms). */
	private static final long SETTLE_MS = 250;
	/**
	 * A widget's face as this version draws it: a part of a GUI texture (the sprite atlas came in
	 * 1.20.2). A checkbox is a 20 × 20 square of checkbox.png, scaled; a button's face is a
	 * 200 × 20 strip of widgets.png, nine-sliced as vanilla's buttons are.
	 */
	record Sprite(ResourceLocation texture, int u, int v, int w, int h, int textureW, int textureH, boolean button) {
	}

	private static final ResourceLocation CHECKBOX_TEXTURE = new ResourceLocation("textures/gui/checkbox.png");
	/** Vanilla's sprites for the rows' boxes and rate buttons, which are drawn here and aren't widgets. */
	static final Sprite CHECKBOX = new Sprite(CHECKBOX_TEXTURE, 0, 0, 20, 20, 64, 64, false);
	static final Sprite CHECKBOX_HIGHLIGHTED = new Sprite(CHECKBOX_TEXTURE, 20, 0, 20, 20, 64, 64, false);
	static final Sprite CHECKBOX_SELECTED = new Sprite(CHECKBOX_TEXTURE, 0, 20, 20, 20, 64, 64, false);
	static final Sprite CHECKBOX_SELECTED_HIGHLIGHTED = new Sprite(CHECKBOX_TEXTURE, 20, 20, 20, 20, 64, 64, false);
	static final Sprite BUTTON = new Sprite(AbstractWidget.WIDGETS_LOCATION, 0, 66, 200, 20, 256, 256, true);
	static final Sprite BUTTON_HIGHLIGHTED = new Sprite(AbstractWidget.WIDGETS_LOCATION, 0, 86, 200, 20, 256, 256, true);
	static final Sprite BUTTON_DISABLED = new Sprite(AbstractWidget.WIDGETS_LOCATION, 0, 46, 200, 20, 256, 256, true);

	/** The Create World screen this goes back to: Done puts the choices into its world. */
	private final CreateWorldScreen parent;
	/** What the player chooses, and what there is to choose among. */
	final ContinentChoices choices;
	/** The seed the map is made with: the one typed on Create World, else the one rolled for the world. */
	final long seed;
	/** Whether the seed field was empty: the map shows a seed rolled for it, which Done writes in. */
	private final boolean randomSeed;
	/** The map's maker, or null where the generator or the world's definition couldn't be loaded. */
	final ContinentPreviews previews;

	/** The number of the last request made of the previews, or -1 before the first. */
	private int requested = -1;
	/** When the choices last changed (ms), or -1 when the map is up to date with them. */
	private long changedAt = -1;
	/** The world laid out as the previews last sent it, or null before the first. */
	ContinentPreviews.Layout layout;
	/** The map's texture ({@link #MAP}), made when the screen first opens; null without previews. */
	private DynamicTexture map;
	/** Which continent each map pixel's land is (its index in the layout's list, plus one), 0 the sea. */
	private final int[] owner = new int[ContinentPreviews.MAP_PX * ContinentPreviews.MAP_PX];
	/** The typical continent's land across, measured on the finished map, and the sea from its coast to its nearest neighbour's, as laid out (blocks; NaN until known). */
	private double landAcross = Double.NaN, coastToCoast = Double.NaN;
	/** The layout's continents whose thumbnails are on the map, by cell ({@link #key}). */
	private final Set<Long> drawn = new HashSet<>();
	/** Whether the map's pixels have changed since they were last uploaded. */
	private boolean mapDirty;
	/** Why the last request failed, as the generator says it, or null if it didn't. */
	private String failure;

	/**
	 * Where things are on screen (pixels): the map's square, the list's rectangle, the lines of
	 * the two notes under the sliders, and the width of the left column (map, sliders, buttons).
	 */
	private int mapX, mapY, mapSide, listX, listY, listW, listH, noteY1, noteY2, leftW;
	/** How far down the list is scrolled (pixels). */
	private double scroll;
	private ScaleSlider scaleSlider;
	private DistanceSlider distanceSlider;
	private Button oneButton;
	private Button terrainButton;
	private Button biomesButton;
	private Button done;

	/**
	 * Customize for the world being made on {@code parent}, with the choices made before if it was
	 * opened already (they are in {@code context}'s generator). The map is made for the seed typed
	 * there, or the one rolled if none is.
	 */
	public CustomizeContinentsScreen(CreateWorldScreen parent, WorldCreationContext context) {
		super(Component.literal("Customize Continents"));
		this.parent = parent;
		choices = new ContinentChoices(context);
		previews = choices.lib == null || choices.base == null ? null : new ContinentPreviews(choices.lib);
		OptionalLong typed = WorldOptions.parseSeed(parent.getUiState().getSeed());
		seed = typed.orElse(context.options().seed());
		randomSeed = typed.isEmpty();
	}

	/** The world's own structures' page. */
	ChoiceListScreen structuresScreen() {
		List<ChoiceListScreen.Row> rows = new ArrayList<>(choices.structureKinds);
		return new ChoiceListScreen(this, "SRTG Structures", "", rows, new ChoiceListScreen.Master() {
			public Component label() {
				return Component.literal("SRTG structures: " + (choices.structuresOn ? "On" : "Off"));
			}

			public String tip() {
				return "Villages, lighthouses, mines and the other places of the continents. Off: the world has none of them (its continents' land only).";
			}

			public void click() {
				choices.structuresOn = !choices.structuresOn;
			}

			public boolean rowsCount() {
				return choices.structuresOn;
			}
		}, "No structures in this build", this::changed);
	}

	/** Vanilla's structures' page. */
	ChoiceListScreen vanillaScreen() {
		String intro = "Vanilla's structures come in the vanilla biomes the continents' ground has (villages on plains, savanna, taiga, snow and desert; temples in "
				+ "deserts and jungles; monuments in the deep sea), set on the ground as it is.";
		return new ChoiceListScreen(this, "Vanilla Structures", intro, choices.vanillaSets, new ChoiceListScreen.Master() {
			public Component label() {
				return Component.literal("Vanilla structures: " + switch (choices.vanillaMode) {
					case "on" -> "All on";
					case "custom" -> "Custom";
					default -> "Off";
				});
			}

			public String tip() {
				return "Off: none (the continents' own structures stand in for them). All on: every one, as vanilla has them. Custom: each as chosen below.";
			}

			public void click() {
				choices.vanillaMode = switch (choices.vanillaMode) {
					case "off" -> "on";
					case "on" -> "custom";
					default -> "off";
				};
			}

			public boolean rowsCount() {
				return choices.vanillaMode.equals("custom");
			}

			public boolean allOn() {
				return choices.vanillaMode.equals("on");
			}
		}, "None of vanilla's structures can come in this world's biomes", this::changed);
	}

	// Layout and widgets.

	@Override
	protected void init() {
		int top = 24, bottom = height - 30;
		// Wide enough for the world button's words where the screen has room (the list keeps 220).
		int words = font.width(INFINITE) + 16;
		leftW = dev.terraintool.util.Java17.clamp(Math.max((int) (width * 0.42), words), 150, Math.max(150, Math.min(340, width - 2 * PAD - 12 - 220)));
		int controls = 2 * 33 + 2 + 3 * 24;
		mapSide = Math.max(40, Math.min(leftW, bottom - top - controls - 4));
		mapX = PAD + (leftW - mapSide) / 2;
		mapY = top;
		int y = mapY + mapSide + 5;
		scaleSlider = addRenderableWidget(new ScaleSlider(PAD, y, leftW));
		noteY1 = y + 23;
		y += 34;
		distanceSlider = addRenderableWidget(new DistanceSlider(PAD, y, leftW));
		noteY2 = y + 23;
		y += 34;
		oneButton = addRenderableWidget(Button.builder(oneText(), b -> {
			setOneContinent(!choices.oneContinent);
			b.setMessage(oneText());
			distanceSlider.active = !choices.oneContinent;
		}).bounds(PAD, y, leftW, 20).build());
		oneButton.setTooltip(Tooltip.create(Component.literal("One continent surrounded by endless ocean (tune plants and animals if you want more than what spawns in that biome), "
				+ "or procedurally generated continents that spawn as you sail toward them.")));
		distanceSlider.active = !choices.oneContinent;
		y += 24;
		terrainButton = addRenderableWidget(Button.builder(terrainText(), b -> {
			choices.terrain = ContinentChoices.TERRAINS.get((ContinentChoices.TERRAINS.indexOf(choices.terrain) + 1) % ContinentChoices.TERRAINS.size());
			b.setMessage(terrainText());
			choices.relabelPlants();
		}).bounds(PAD, y, leftW, 20).build());
		terrainButton.setTooltip(Tooltip.create(Component.literal(TERRAIN_TIP)));
		y += 24;
		biomesButton = addRenderableWidget(Button.builder(biomesText(), b -> {
			choices.mixed = !choices.mixed;
			b.setMessage(biomesText());
			changed();
		}).bounds(PAD, y, leftW, 20).build());
		biomesButton.setTooltip(Tooltip.create(Component.literal(BIOMES_TIP)));
		listX = PAD + leftW + 12;
		listW = width - PAD - listX;
		listY = top + 13;
		listH = bottom - 4 - listY;
		// The bottom row: the structures' pages, each as wide as its words, then Done and Cancel.
		String srtg = "SRTG Structures…", vanillaText = "Vanilla Structures…";
		int gap = 4, avail = width - 2 * PAD;
		int zw = font.width(srtg) + 12, vw = font.width(vanillaText) + 12, dw = Math.min(150, (avail - zw - vw - 3 * gap) / 2);
		if (dw < 50) {
			srtg = "SRTG…";
			vanillaText = "Vanilla…";
			zw = font.width(srtg) + 12;
			vw = font.width(vanillaText) + 12;
			dw = Math.min(150, (avail - zw - vw - 3 * gap) / 2);
		}
		int bx = (width - (zw + vw + 2 * dw + 3 * gap)) / 2, by = height - 26;
		Button structures = addRenderableWidget(Button.builder(Component.literal(srtg), b -> minecraft.setScreen(structuresScreen())).bounds(bx, by, zw, 20).build());
		structures.setTooltip(Tooltip.create(Component.literal("Customize which SRTG structures spawn")));
		Button vanilla = addRenderableWidget(Button.builder(Component.literal(vanillaText), b -> minecraft.setScreen(vanillaScreen()))
				.bounds(bx + zw + gap, by, vw, 20).build());
		vanilla.setTooltip(Tooltip.create(Component.literal("Customize which vanilla structures spawn")));
		done = addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> finish(true)).bounds(bx + zw + vw + 2 * gap, by, dw, 20).build());
		addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> finish(false)).bounds(bx + zw + vw + dw + 3 * gap, by, dw, 20).build());
		scroll = dev.terraintool.util.Java17.clamp(scroll, 0, maxScroll());
		updateTooltips();
		updateDone();
		if (previews != null && map == null) {
			map = new DynamicTexture(ContinentPreviews.MAP_PX, ContinentPreviews.MAP_PX, false);
			map.getPixels().fillRect(0, 0, ContinentPreviews.MAP_PX, ContinentPreviews.MAP_PX, ContinentShots.abgr(SEA));
			map.upload();
			minecraft.getTextureManager().register(MAP, map);
		}
		if (requested < 0) {
			requestPreview();
		}
	}

	private int maxScroll() {
		return Math.max(0, choices.entries.size() * ROW - listH);
	}

	/** The world button's words, for one continent and for continents without end. */
	private static final String SINGLE = "World: Single Continent", INFINITE = "World: Infinite Procedural Continents";
	private static final String TERRAIN_TIP = "Smooth: smooth ground, with SRTG's trees and plants. "
			+ "Blocky: whole-block ground, with SRTG's trees and plants. "
			+ "Vanilla Only: whole-block ground, and trees and plants made of vanilla blocks, with no SRTG blocks in the world.";

	private static final String BIOMES_TIP = "One per continent: every continent is a single biome. "
			+ "Mixed: each continent is its own type with one or two other types mixed in, in parts a few kilometres across. "
			+ "With a single continent, any of the other types can be mixed into it. The Florida Keys and the lagoon islands, like Bora Bora, stay whole.";

	/** The biomes button's words ("Biomes: One each" where the screen is too narrow for the whole). */
	private Component biomesText() {
		String one = "Biomes: One per continent";
		return Component.literal(choices.mixed ? "Biomes: Mixed" : font.width(one) <= leftW - 8 ? one : "Biomes: One each");
	}

	/** The terrain button's words. */
	private Component terrainText() {
		return Component.literal("Terrain: " + switch (choices.terrain) {
			case "blocky" -> "Blocky";
			case "vanilla" -> "Vanilla Only";
			default -> "Smooth";
		});
	}

	/** The world button's words ("World: Infinite" where the screen is too narrow for the whole). */
	private Component oneText() {
		return Component.literal(choices.oneContinent ? SINGLE : font.width(INFINITE) <= leftW - 8 ? INFINITE : "World: Infinite");
	}

	/** One continent or continents without end (see {@link ContinentChoices#setOneContinent}); the map follows. */
	void setOneContinent(boolean one) {
		if (choices.setOneContinent(one)) {
			changed();
		}
	}

	/** Starts the world on type e, or on any again if it was the start; the map follows. */
	void startOn(ContinentChoices.Entry e) {
		choices.startOn(e);
		changed();
	}

	/**
	 * Done can be pressed while some continent type is on, or where there was nothing to choose
	 * among (it changes nothing then).
	 */
	private void updateDone() {
		if (done != null) {
			done.active = choices.base == null || choices.entries.stream().anyMatch(e -> e.on);
		}
	}

	/** Sets the two sliders' tooltips (once the sliders are made). */
	private void updateTooltips() {
		if (scaleSlider == null) {
			return;
		}
		String scaleText = "How big the continents are. Time to cross by foot listed below. One Minecraft day is around 20 IRL minutes.";
		String seaText = "How far apart the continents are";
		scaleSlider.setTooltip(Tooltip.create(Component.literal(scaleText)));
		distanceSlider.setTooltip(Tooltip.create(Component.literal(seaText)));
	}

	/** The choices changed: the map follows once they settle. */
	void changed() {
		changedAt = System.currentTimeMillis();
		updateDone();
	}

	@Override
	public void tick() {
		if (changedAt >= 0 && System.currentTimeMillis() - changedAt >= SETTLE_MS) {
			requestPreview();
		}
	}

	/** Asks for the map of the choices as they stand (nothing without previews, or with every type off). */
	private void requestPreview() {
		changedAt = -1;
		if (previews == null || choices.entries.stream().noneMatch(e -> e.on)) {
			return;
		}
		// As the world will be made: with what a new world has where the choices don't say, its
		// generation included, which mixed continents need.
		requested = previews.request(ContinentsSettings.forNewWorld(choices.settings().apply(choices.base)), seed, choices.scale);
	}

	/** Takes in the previews' results: a new layout clears the map, thumbnails are painted onto it. */
	private void pump() {
		if (previews == null) {
			return;
		}
		Object r;
		while ((r = previews.poll()) != null) {
			if (r instanceof ContinentPreviews.Layout l && l.generation() == requested) {
				layout = l;
				failure = null;
				drawn.clear();
				Arrays.fill(owner, 0);
				landAcross = Double.NaN;
				coastToCoast = l.sea();
				map.getPixels().fillRect(0, 0, ContinentPreviews.MAP_PX, ContinentPreviews.MAP_PX, ContinentShots.abgr(SEA));
				mapDirty = true;
				updateTooltips();
			} else if (r instanceof ContinentPreviews.Thumb t && layout != null && t.generation() == layout.generation()) {
				paint(t);
			} else if (r instanceof ContinentPreviews.Failed f && f.generation() == requested) {
				failure = f.message();
			}
		}
		if (mapDirty) {
			map.upload();
			mapDirty = false;
		}
	}

	/** A placed continent's cell (i, j) as one number. */
	private static long key(Native.Placed p) {
		return (long) p.i() << 32 | (p.j() & 0xFFFFFFFFL);
	}

	/** A continent's thumbnail onto the map: its sea doesn't cover a neighbour's land. */
	private void paint(ContinentPreviews.Thumb t) {
		NativeImage img = map.getPixels();
		int px = ContinentPreviews.MAP_PX;
		float k = px / (float) layout.span();
		float x0 = layout.cx() - layout.span() / 2f, z0 = layout.cz() - layout.span() / 2f;
		Native.Placed p = t.placed();
		int me = layout.placed().indexOf(p) + 1;
		int ax = (int) Math.floor((p.x() - x0) * k), az = (int) Math.floor((p.z() - z0) * k);
		int side = Math.max(1, Math.round(p.size() * k));
		int w = t.w();
		byte[] rgba = t.rgba();
		for (int y = Math.max(0, az); y < Math.min(px, az + side); y++) {
			int v = Math.min(w - 1, (y - az) * w / side);
			for (int x = Math.max(0, ax); x < Math.min(px, ax + side); x++) {
				int u = Math.min(w - 1, (x - ax) * w / side);
				int o = 4 * (v * w + u);
				int r = rgba[o] & 255, g = rgba[o + 1] & 255, b = rgba[o + 2] & 255;
				boolean sea = r == 44 && g <= 84 && b >= 128;
				int i = y * px + x;
				if (sea && owner[i] != 0) {
					continue;
				}
				img.setPixelRGBA(x, y, 0xFF000000 | b << 16 | g << 8 | r);
				owner[i] = sea ? 0 : me;
			}
		}
		drawn.add(key(p));
		mapDirty = true;
		if (drawn.size() == layout.placed().size()) {
			measure();
		}
	}

	/**
	 * The land as the finished map has it: how far across the typical continent's land is (its
	 * longer side; the median over the continents wholly on the map). A continent is built in a
	 * square its land doesn't fill, so this is less than the square's side. (The sea between
	 * coasts comes with the layout: the generator spaces continents by it.)
	 */
	private void measure() {
		int n = ContinentPreviews.MAP_PX, count = layout.placed().size();
		double px = layout.span() / (double) n;
		int[] x0 = new int[count], z0 = new int[count], x1 = new int[count], z1 = new int[count];
		Arrays.fill(x0, Integer.MAX_VALUE);
		Arrays.fill(z0, Integer.MAX_VALUE);
		Arrays.fill(x1, -1);
		Arrays.fill(z1, -1);
		for (int i = 0; i < n * n; i++) {
			int o = owner[i] - 1;
			if (o >= 0) {
				x0[o] = Math.min(x0[o], i % n);
				x1[o] = Math.max(x1[o], i % n);
				z0[o] = Math.min(z0[o], i / n);
				z1[o] = Math.max(z1[o], i / n);
			}
		}
		List<Double> across = new ArrayList<>();
		for (int k = 0; k < count; k++) {
			Native.Placed p = layout.placed().get(k);
			float[] sq = { (p.x() - (layout.cx() - layout.span() / 2f)) / (float) px, (p.z() - (layout.cz() - layout.span() / 2f)) / (float) px, p.size() / (float) px };
			boolean whole = sq[0] >= 0 && sq[1] >= 0 && sq[0] + sq[2] <= n && sq[1] + sq[2] <= n;
			if (whole && x1[k] >= 0) {
				across.add((Math.max(x1[k] - x0[k], z1[k] - z0[k]) + 1) * px);
			}
		}
		landAcross = ContinentChoices.median(across);
	}

	// Drawing.

	@Override
	public void render(GuiGraphics g, int mx, int my, float pt) {
		// This version's screens draw their own background (1.20.2 moved it into Screen.render).
		renderBackground(g);
		super.render(g, mx, my, pt);
		pump();
		g.drawCenteredString(font, title, width / 2, 8, 0xFFFFFFFF);
		drawMap(g, mx, my);
		drawNotes(g);
		drawList(g, mx, my);
	}

	/** The map's square on screen of a world rectangle (x, z, side). */
	private int[] onMap(float x, float z, float side) {
		float k = mapSide / (float) layout.span();
		float x0 = layout.cx() - layout.span() / 2f, z0 = layout.cz() - layout.span() / 2f;
		int sx = mapX + Math.round((x - x0) * k), sz = mapY + Math.round((z - z0) * k);
		return new int[] { sx, sz, Math.max(1, Math.round(side * k)) };
	}

	/**
	 * The map: the continents painted so far, a pale square where one's thumbnail is still to come,
	 * the spawn's continent outlined, the scale bar, the tooltip of the continent under the mouse,
	 * and over it the last failure, "No continents" or "Charting…" as the case is. Without previews,
	 * a dark square that says there is no map.
	 */
	private void drawMap(GuiGraphics g, int mx, int my) {
		g.fill(mapX - 1, mapY - 1, mapX + mapSide + 1, mapY + mapSide + 1, 0xFF000000);
		if (previews == null) {
			g.fill(mapX, mapY, mapX + mapSide, mapY + mapSide, 0xFF202020);
			// Without the generator, why is told in the (empty) list, which has the room.
			g.drawWordWrap(font, Component.literal(Native.problem() != null ? "No map."
					: "No preview: the SRTG generator couldn't be loaded here. " + (choices.libError == null ? "" : choices.libError)),
					mapX + 6, mapY + 6, mapSide - 12, 0xFFFF8080);
			return;
		}
		picture(g, MAP, mapX, mapY, mapX + mapSide, mapY + mapSide);
		ContinentChoices.Entry hovered = null;
		if (layout != null) {
			g.enableScissor(mapX, mapY, mapX + mapSide, mapY + mapSide);
			for (Native.Placed p : layout.placed()) {
				int[] r = onMap(p.x(), p.z(), p.size());
				if (!drawn.contains(key(p))) {
					int inset = r[2] / 6;
					g.fill(r[0] + inset, r[1] + inset, r[0] + r[2] - inset, r[1] + r[2] - inset, 0x40FFFFFF);
				}
				if (p.i() == 0 && p.j() == 0) {
					g.renderOutline(r[0], r[1], r[2], r[2], 0xB0FFFFFF);
				}
			}
			g.disableScissor();
			drawScaleBar(g);
			if (mx >= mapX && mx < mapX + mapSide && my >= mapY && my < mapY + mapSide) {
				Native.Placed p = placedAt(mx, my);
				if (p != null && p.recipe() < choices.entries.size()) {
					hovered = choices.entries.get(p.recipe());
					List<Component> lines = new ArrayList<>();
					lines.add(Component.literal(hovered.name));
					String mixedIn = mixedIn(layout.partners().get(layout.placed().indexOf(p)));
					if (!mixedIn.isEmpty()) {
						lines.add(Component.literal("With " + mixedIn).withStyle(st -> st.withColor(0xFFB8B8B8)));
					}
					lines.add(Component.literal("About " + km(p.size()) + " across, with its coasts").withStyle(st -> st.withColor(0xFFB8B8B8)));
					if (p.i() == 0 && p.j() == 0) {
						lines.add(Component.literal("Where you start (outlined)").withStyle(st -> st.withColor(0xFFB8B8B8)));
					}
					lines.add(Component.literal("Click for pictures and more").withStyle(st -> st.withColor(0xFF80C0FF)));
					setTooltipForNextRenderPass(lines.stream().map(Component::getVisualOrderText).toList());
				}
			}
		}
		boolean charting = layout == null || changedAt >= 0 || layout.generation() != requested || drawn.size() < layout.placed().size();
		if (failure != null) {
			g.drawWordWrap(font, Component.literal(failure), mapX + 4, mapY + mapSide / 2 - 10, mapSide - 8, 0xFFFF8080);
		} else if (choices.entries.stream().noneMatch(e -> e.on)) {
			g.drawCenteredString(font, "No continents", mapX + mapSide / 2, mapY + mapSide / 2 - 4, 0xFFFF8080);
		} else if (charting) {
			g.drawString(font, "Charting…", mapX + mapSide - 4 - font.width("Charting…"), mapY + mapSide - 12, 0xFFE0E0E0);
		}
	}

	/** The names of the types mixed into a continent (their recipes' indices), as "A and B"; "" for none. */
	private String mixedIn(int[] partners) {
		List<String> names = new ArrayList<>();
		for (int k : partners) {
			if (k >= 0 && k < choices.entries.size()) {
				names.add(choices.entries.get(k).name);
			}
		}
		return String.join(" and ", names);
	}

	/** The continent under a point of the map (its land if any is there), or null. */
	private Native.Placed placedAt(int mx, int my) {
		float k = layout.span() / (float) mapSide;
		float wx = layout.cx() - layout.span() / 2f + (mx - mapX + 0.5f) * k;
		float wz = layout.cz() - layout.span() / 2f + (my - mapY + 0.5f) * k;
		Native.Placed best = null;
		float bestD = Float.MAX_VALUE;
		for (Native.Placed p : layout.placed()) {
			if (wx < p.x() || wz < p.z() || wx >= p.x() + p.size() || wz >= p.z() + p.size()) {
				continue;
			}
			float dx = wx - (p.x() + p.size() / 2f), dz = wz - (p.z() + p.size() / 2f);
			float d = dx * dx + dz * dz;
			if (d < bestD) {
				best = p;
				bestD = d;
			}
		}
		return best;
	}

	/**
	 * The scale bar in the map's bottom left corner: the longest round length (250 m to 50 km)
	 * within three tenths of the map's span.
	 */
	private void drawScaleBar(GuiGraphics g) {
		int[] steps = { 250, 500, 1000, 2000, 5000, 10000, 20000, 50000 };
		int len = steps[0];
		for (int s : steps) {
			if (s <= 0.3f * layout.span()) {
				len = s;
			}
		}
		int px = Math.round(len / (float) layout.span() * mapSide);
		int x0 = mapX + 5, y = mapY + mapSide - 6;
		g.fill(x0, y, x0 + px + 1, y + 2, 0xC0000000);
		g.fill(x0 - 1, y - 1, x0 + px, y + 1, 0xFFFFFFFF);
		g.fill(x0 - 1, y - 4, x0, y + 1, 0xFFFFFFFF);
		g.fill(x0 + px - 1, y - 4, x0 + px, y + 1, 0xFFFFFFFF);
		g.drawString(font, len >= 1000 ? len / 1000 + " km" : len + " m", x0 + 2, y - 11, 0xFFFFFFFF);
	}

	/**
	 * The notes under the sliders, once there is a layout: how far across the typical continent's
	 * land is and how long the walk takes; the sea from coast to coast and the crossing by boat, or
	 * that the one continent is alone. Greyed while the map is behind the choices.
	 */
	private void drawNotes(GuiGraphics g) {
		if (layout == null) {
			return;
		}
		int colour = changedAt >= 0 || layout.generation() != requested ? 0xFF808080 : 0xFFC8C8C8;
		note(g, Double.isNaN(landAcross) ? "Measuring the land…" : "~" + km(landAcross) + " across: " + minutes(landAcross / WALK) + " on foot", noteY1, colour);
		String sea = Double.isNaN(coastToCoast) ? "Measuring the sea…" : "~" + distance(coastToCoast) + " coast to coast";
		String boat = Double.isNaN(coastToCoast) ? sea : sea + ": " + minutes(coastToCoast / BOAT) + " by boat";
		note(g, choices.oneContinent ? "Alone in an endless sea" : font.width(boat) <= leftW ? boat : sea, noteY2, colour);
	}

	/** One note, centred in the left column at y and cut to the column's width. */
	private void note(GuiGraphics g, String text, int y, int colour) {
		String s = font.width(text) <= leftW ? text : font.plainSubstrByWidth(text, leftW);
		g.drawString(font, s, PAD + (leftW - font.width(s)) / 2, y, colour);
	}

	/**
	 * The list of continent types: its heading (how many are on, with All and None; or the one
	 * continent's name), a row for each (its box, first picture, name, "Start" on the type the
	 * world starts on, and its rate), the scroll bar, and the tooltip of the row under the mouse.
	 */
	private void drawList(GuiGraphics g, int mx, int my) {
		long on = choices.entries.stream().filter(e -> e.on).count();
		if (choices.oneContinent) {
			String one = choices.entries.stream().filter(e -> e.on).map(e -> e.name).findFirst().orElse("none");
			g.drawString(font, "The continent: " + one, listX, listY - 11, on == 0 ? 0xFFFF8080 : 0xFFFFFFFF);
		} else {
			g.drawString(font, "Continent types: " + on + " of " + choices.entries.size(), listX, listY - 11, on == 0 ? 0xFFFF8080 : 0xFFFFFFFF);
			int allX = listX + listW - font.width("All  None"), noneX = allX + font.width("All  ");
			boolean overHeader = my >= listY - 12 && my < listY - 1;
			g.drawString(font, "All", allX, listY - 11, overHeader && mx >= allX && mx < allX + font.width("All") ? 0xFFFFFF80 : 0xFF80C0FF);
			g.drawString(font, "None", noneX, listY - 11, overHeader && mx >= noneX && mx < noneX + font.width("None") ? 0xFFFFFF80 : 0xFF80C0FF);
		}
		g.fill(listX, listY, listX + listW, listY + listH, 0x60000000);
		if (choices.entries.isEmpty() && Native.problem() != null) {
			g.drawWordWrap(font, Component.literal(Native.problem()), listX + 6, listY + 6, listW - 12, 0xFFFF8080);
			return;
		}
		g.enableScissor(listX, listY, listX + listW, listY + listH);
		boolean inList = mx >= listX && mx < listX + listW && my >= listY && my < listY + listH;
		ContinentChoices.Entry tipEntry = null;
		int tipPart = -1;
		for (ContinentChoices.Entry e : choices.entries) {
			int y = listY + e.index * ROW - (int) scroll;
			if (y + ROW <= listY || y >= listY + listH) {
				continue;
			}
			boolean hover = inList && my >= y && my < y + ROW;
			int part = hover ? part(mx) : -1;
			if (hover) {
				g.fill(listX, y, listX + listW, y + ROW, 0x28FFFFFF);
				tipEntry = e;
				tipPart = part;
			}
			int cbx = listX + 4, cby = y + (ROW - 12) / 2;
			sprite(g, e.on ? (part == 0 ? CHECKBOX_SELECTED_HIGHLIGHTED : CHECKBOX_SELECTED) : (part == 0 ? CHECKBOX_HIGHLIGHTED : CHECKBOX), cbx, cby, 12, 12);
			int px = cbx + 16, pw = 36, ph = ROW - 4;
			List<ResourceLocation> shots = e.shots(minecraft);
			ResourceLocation picture = shots.isEmpty() ? null : ContinentShots.texture(minecraft, shots.get(0), true);
			if (picture == null) {
				g.fill(px, y + 2, px + pw, y + 2 + ph, SEA);
			} else {
				picture(g, picture, px, y + 2, px + pw, y + 2 + ph);
			}
			if (!e.on) {
				g.fill(px, y + 2, px + pw, y + 2 + ph, 0xA0000000);
			}
			boolean start = !choices.oneContinent && e.name.equals(choices.spawnOn);
			int nx = px + pw + 5, rx = listX + listW - 10 - RATE_W, end = choices.oneContinent ? listX + listW - 10 : rx - 4 - (start ? font.width("Start") + 6 : 0);
			int nameW = end - nx;
			String name = font.width(e.name) <= nameW ? e.name : font.plainSubstrByWidth(e.name, nameW - font.width("…")) + "…";
			g.drawString(font, name, nx, y + (ROW - 8) / 2, !e.on ? 0xFF808080 : part == 1 ? 0xFFFFFF80 : 0xFFFFFFFF);
			if (start) {
				g.drawString(font, "Start", rx - 4 - font.width("Start"), y + (ROW - 8) / 2, 0xFFFFD27F);
			}
			if (!choices.oneContinent) {
				int ry = y + (ROW - 14) / 2;
				sprite(g, !e.on ? BUTTON_DISABLED : part == 2 ? BUTTON_HIGHLIGHTED : BUTTON, rx, ry, RATE_W, 14);
				g.drawCenteredString(font, ContinentChoices.RATE_NAMES[e.rate], rx + RATE_W / 2, ry + 3, e.on ? 0xFFFFFFFF : 0xFFA0A0A0);
			}
		}
		g.disableScissor();
		int max = maxScroll();
		if (max > 0) {
			int track = listX + listW - 4;
			int thumbH = Math.max(12, listH * listH / (choices.entries.size() * ROW));
			int thumbY = listY + (int) ((listH - thumbH) * (scroll / max));
			g.fill(track, listY, track + 4, listY + listH, 0x60000000);
			g.fill(track, thumbY, track + 4, thumbY + thumbH, 0xFFC0C0C0);
		}
		if (tipEntry != null) {
			List<FormattedCharSequence> tip = new ArrayList<>();
			int w = Math.min(220, width / 2);
			switch (tipPart) {
				case 0 -> tip.addAll(font.split(Component.literal(choices.oneContinent ? (tipEntry.on ? "The world's one continent" : "Click to make " + tipEntry.name + " the world's one continent")
						: tipEntry.on ? "In this world: click to leave " + tipEntry.name + " out" : "Left out: click to have " + tipEntry.name + " in this world"), w));
				case 2 -> tip.addAll(font.split(Component.literal("How often " + tipEntry.name + " turns up: " + ContinentChoices.RATE_NAMES[tipEntry.rate].toLowerCase(Locale.ROOT)
						+ rateNote(tipEntry.rate) + ". Click for more often, right-click for less."), w));
				default -> {
					tip.add(Component.literal(tipEntry.name).getVisualOrderText());
					if (!tipEntry.description.isEmpty()) {
						tip.addAll(font.split(Component.literal(tipEntry.description).withStyle(st -> st.withColor(0xFFC8C8C8)), w));
					}
					if (!choices.oneContinent && tipEntry.name.equals(choices.spawnOn)) {
						tip.add(Component.literal("You start on one of these").withStyle(st -> st.withColor(0xFFFFD27F)).getVisualOrderText());
					}
					tip.add(Component.literal("Click for pictures, plants, animals and more").withStyle(st -> st.withColor(0xFF80C0FF)).getVisualOrderText());
				}
			}
			setTooltipForNextRenderPass(tip);
		}
	}

	/** Which part of a list row x is over: 0 the checkbox, 2 the spawn rate (none with one continent), 1 the rest. */
	private int part(double x) {
		if (x < listX + 18) {
			return 0;
		}
		int rx = listX + listW - 10 - RATE_W;
		return !choices.oneContinent && x >= rx && x < rx + RATE_W ? 2 : 1;
	}

	/** A widget's face (a checkbox, a button's) at x, y, w, h, blended as vanilla's widgets draw theirs. */
	static void sprite(GuiGraphics g, Sprite sprite, int x, int y, int w, int h) {
		RenderSystem.enableBlend();
		RenderSystem.defaultBlendFunc();
		if (sprite.button()) {
			g.blitNineSliced(sprite.texture(), x, y, w, h, 20, 4, sprite.w(), sprite.h(), sprite.u(), sprite.v());
		} else {
			g.blit(sprite.texture(), x, y, w, h, sprite.u(), sprite.v(), sprite.w(), sprite.h(), sprite.textureW(), sprite.textureH());
		}
		RenderSystem.disableBlend();
	}

	/** A whole texture (a picture, the map) stretched over the rectangle x0, y0 to x1, y1. */
	static void picture(GuiGraphics g, ResourceLocation texture, int x0, int y0, int x1, int y1) {
		RenderSystem.enableBlend();
		RenderSystem.defaultBlendFunc();
		g.blit(texture, x0, y0, x1 - x0, y1 - y0, 0f, 0f, 1, 1, 1, 1);
		RenderSystem.disableBlend();
	}

	// Input.

	@Override
	public boolean mouseClicked(double mx, double my, int button) {
		if (super.mouseClicked(mx, my, button)) {
			return true;
		}
		if (!choices.oneContinent && my >= listY - 12 && my < listY - 1) {
			int allX = listX + listW - font.width("All  None"), noneX = allX + font.width("All  ");
			if (mx >= allX && mx < allX + font.width("All")) {
				choices.entries.forEach(e -> e.on = true);
				click();
				changed();
				return true;
			}
			if (mx >= noneX && mx < noneX + font.width("None")) {
				choices.entries.forEach(e -> e.on = false);
				choices.spawnOn = null;
				click();
				changed();
				return true;
			}
		}
		if (mx >= listX && mx < listX + listW && my >= listY && my < listY + listH) {
			int k = (int) ((my - listY + scroll) / ROW);
			if (k >= 0 && k < choices.entries.size()) {
				ContinentChoices.Entry e = choices.entries.get(k);
				switch (part(mx)) {
					case 0 -> toggle(e);
					case 2 -> cycleRate(e, button == 1 ? -1 : 1);
					default -> openDetail(e);
				}
				click();
				return true;
			}
		}
		if (layout != null && mx >= mapX && mx < mapX + mapSide && my >= mapY && my < mapY + mapSide) {
			Native.Placed p = placedAt((int) mx, (int) my);
			if (p != null && p.recipe() < choices.entries.size()) {
				click();
				openDetail(choices.entries.get(p.recipe()));
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double sy) {
		if (mx >= listX && mx < listX + listW && my >= listY && my < listY + listH) {
			scroll = dev.terraintool.util.Java17.clamp(scroll - sy * ROW, 0, maxScroll());
			return true;
		}
		return super.mouseScrolled(mx, my, sy);
	}

	/** In or out (with one continent: this one, the others out). */
	void toggle(ContinentChoices.Entry e) {
		if (choices.oneContinent) {
			choices.entries.forEach(x -> x.on = x == e);
		} else {
			e.on = !e.on;
			if (!e.on && e.name.equals(choices.spawnOn)) {
				choices.spawnOn = null;
			}
		}
		changed();
	}

	/**
	 * A type's rate a step up ({@code step} 1) or down (-1), round from either end to the other; a
	 * type that was out comes in instead, at the rate it had. Nothing with one continent.
	 */
	void cycleRate(ContinentChoices.Entry e, int step) {
		if (choices.oneContinent) {
			return;
		}
		if (!e.on) {
			e.on = true;
		} else {
			e.rate = Math.floorMod(e.rate + step, ContinentChoices.RATES.length);
		}
		changed();
	}

	/** Plays a button's click, for the list and the map, which aren't widgets. */
	private void click() {
		minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
	}

	/** Opens a continent type's own page ({@link ContinentDetailScreen}). */
	void openDetail(ContinentChoices.Entry e) {
		minecraft.setScreen(new ContinentDetailScreen(this, e));
	}

	@Override
	public void onClose() {
		finish(false);
	}

	/** Back to the world's creation, with the choices (Done) or without them (Cancel). */
	void finish(boolean apply) {
		if (apply && choices.base != null) {
			ContinentsSettings s = choices.settings();
			parent.getUiState().updateDimensions((registries, dims) -> withSettings(dims, s));
			if (randomSeed) {
				// An empty field rolls a new seed now and then (going back to its tab does): the world
				// made is the one the map showed.
				parent.getUiState().setSeed(Long.toString(seed));
			}
		}
		if (previews != null) {
			previews.close();
		}
		var textures = minecraft.getTextureManager();
		if (map != null) {
			textures.release(MAP);
			map = null;
		}
		ContinentShots.releaseAll(minecraft);
		minecraft.setScreen(parent);
	}

	/** The world's dimensions with the choices in its generator (the overworld's height kept). */
	private static WorldDimensions withSettings(WorldDimensions dims, ContinentsSettings s) {
		ChunkGenerator g = dims.overworld();
		Optional<LevelStem> stem = dims.get(LevelStem.OVERWORLD);
		if (!(g instanceof ContinentsChunkGenerator) || stem.isEmpty()) {
			return dims;
		}
		return new WorldDimensions(WorldDimensions.withOverworld(dims.dimensions(), stem.get().type(), new ContinentsChunkGenerator(g.getBiomeSource(), Optional.of(s))));
	}

	// Words and numbers.

	/**
	 * What a rate (an index into {@link ContinentChoices#RATES}) comes to beside normal, in brackets
	 * for a tooltip; "" for normal.
	 */
	static String rateNote(int rate) {
		return switch (rate) {
			case 0 -> " (a quarter as often as normal)";
			case 1 -> " (half as often as normal)";
			case 3 -> " (twice as often as normal)";
			case 4 -> " (four times as often as normal)";
			default -> "";
		};
	}

	/** A distance in blocks, in kilometres: to a tenth under 10 km ("3.4 km"), whole from there. */
	static String km(double blocks) {
		double k = blocks / 1000;
		return k < 9.95 ? String.format(Locale.ROOT, "%.1f km", k) : Math.round(k) + " km";
	}

	/** A distance in blocks, in metres under a kilometre (to the ten). */
	static String distance(double blocks) {
		return blocks < 950 ? Math.round(blocks / 10) * 10 + " m" : km(blocks);
	}

	/** A time in seconds, in words to the minute: "under a minute", "25 min", "2 h", "1 h 5 min". */
	static String minutes(double seconds) {
		double m = seconds / 60;
		if (m < 1) {
			return "under a minute";
		}
		if (m < 59.5) {
			return Math.round(m) + " min";
		}
		long h = (long) (m / 60);
		long r = Math.round(m - 60 * h);
		return r == 60 ? h + 1 + " h" : h + " h" + (r > 0 ? " " + r + " min" : "");
	}

	// The sliders.

	/** The size slider: the continents' scale, in steps of {@link #SCALE_STEP}. */
	private final class ScaleSlider extends AbstractSliderButton {
		/** At (x, y), w pixels wide, showing the scale as chosen. */
		ScaleSlider(int x, int y, int w) {
			super(x, y, w, 20, Component.empty(), (choices.scale - SCALE_MIN) / (SCALE_MAX - SCALE_MIN));
			updateMessage();
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.literal("Continent size: ×" + String.format(Locale.ROOT, "%.2f", choices.scale)));
		}

		@Override
		protected void applyValue() {
			double v = SCALE_MIN + value * (SCALE_MAX - SCALE_MIN);
			double snapped = Math.round(v / SCALE_STEP) * SCALE_STEP;
			snapped = Math.round(snapped * 100) / 100.0;
			if (snapped != choices.scale) {
				choices.scale = snapped;
				changed();
			}
		}
	}

	/** The spacing slider: the sea between continents, through the steps of {@link #OCEAN_KM}. */
	private final class DistanceSlider extends AbstractSliderButton {
		/** At (x, y), w pixels wide, on the step nearest the sea as chosen. */
		DistanceSlider(int x, int y, int w) {
			super(x, y, w, 20, Component.empty(), nearestStep(choices.oceanKm) / (double) (OCEAN_KM.length - 1));
			updateMessage();
		}

		/** The step of {@link #OCEAN_KM} (its index) nearest a distance in km. */
		private static int nearestStep(double km) {
			int best = 0;
			for (int k = 0; k < OCEAN_KM.length; k++) {
				if (Math.abs(OCEAN_KM[k] - km) < Math.abs(OCEAN_KM[best] - km)) {
					best = k;
				}
			}
			return best;
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.literal("Continent spacing: " + (choices.oceanKm < 1 ? Math.round(choices.oceanKm * 1000) + " m" : (choices.oceanKm == Math.rint(choices.oceanKm) ? String.valueOf((int) choices.oceanKm) : String.valueOf(choices.oceanKm)) + " km")));
		}

		@Override
		protected void applyValue() {
			double km = OCEAN_KM[(int) Math.round(value * (OCEAN_KM.length - 1))];
			if (km != choices.oceanKm) {
				choices.oceanKm = km;
				changed();
			}
		}
	}
}
