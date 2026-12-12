package net.sprezmods.farview;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import org.slf4j.LoggerFactory;

/**
 * The far view's settings, kept in config/sprezfarview.json and changed in Sodium's video settings
 * (FarSodiumOptions): on or off, and a preset (how far the far view reaches, how far the
 * full-detail band and the trees as things of their own, the sun's shadows on it), or the player's
 * own values. A {@code -Dsprezfarview...} property overrides its setting (the benchmark's).
 */
public final class FarSettings {
	/** How much the far view draws, from least to most; CUSTOM is the player's own values. */
	public enum Preset {
		POTATO(512, 0, 1024, false), LOW(512, 512, 1024, true), MEDIUM(768, 1536, 1536, true), HIGH(1024, 4096, 2048, true), ULTRA(2048, 12288, 3072, true), CUSTOM(1024, 4096, 2048, true);

		/**
		 * What it sets: the far view's distance (chunks), the band's reach past the game's chunks and
		 * the trees' reach (blocks), how far the band is a block a column (blocks: the same in every
		 * preset), and the sun's shadows. CUSTOM's own aren't read (the player's values are).
		 */
		final int distance, band, trees, coarse = 256;
		final boolean shadows;

		Preset(int distance, int band, int trees, boolean shadows) {
			this.distance = distance;
			this.band = band;
			this.trees = trees;
			this.shadows = shadows;
		}
	}

	/** One slot's values (the other slot's, kept while this one is in use). */
	public static final class Values {
		/** As the settings' own fields of these names. */
		public Preset preset = Preset.HIGH;
		public int distanceChunks = 1024, bandBlocks = 4096, treeBlocks = 2048, coarseBlocks = 256;
		public boolean shadows = true;
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	/** The settings in use (null until first asked for: get). */
	private static FarSettings current;

	/** The player's switch: whether the far view is on ({@link #on} is what is in effect). */
	public boolean enabled = true;
	/** The player's preset ({@link #preset()} is the one in effect). */
	public Preset preset = Preset.HIGH;
	/** The player's own values (CUSTOM): the far view's distance in chunks, the band's reach and the trees' in blocks, and the sun's shadows. */
	public int distanceChunks = 1024, bandBlocks = 4096, treeBlocks = 2048;
	public boolean shadows = true;
	/** Of the band, how far past the game's chunks it is a block a column (CUSTOM; past it, ring by ring 2, 4, 8... blocks). */
	public int coarseBlocks = 256;
	/** Which slot these values are (A or B), and the other's, to flip between in the game. */
	public String slot = "A";
	/** The other slot's values (null until the first flip or copy). */
	public Values other;
	/** The other far-view mods (their ids) the player chose not to be told again keep the far view off (OtherFarViews). */
	public java.util.List<String> noticesDismissed = new java.util.ArrayList<>();
	/**
	 * From when SRTG's jar held the far view: whether the player had been asked whether to keep it
	 * on. Only in files written then ({@link #read}); null since.
	 */
	private Boolean asked;
	/** Whether it draws vanilla worlds (the game's own noise, VanillaSource) as well as those of mods that offer their ground. */
	public boolean vanillaWorlds = true;

	/**
	 * The settings (the game has one), read from the file when first asked for: the defaults if it
	 * isn't there or can't be read.
	 */
	public static synchronized FarSettings get() {
		if (current == null) {
			current = load();
		}
		return current;
	}

	/** The file they are kept in. */
	private static Path file() {
		return FarPlatform.get().configDir().resolve("sprezfarview.json");
	}

	private static FarSettings load() {
		FarSettings s = read(file());
		return s != null ? s : new FarSettings();
	}

	/**
	 * The settings a file holds (High where its preset is null or not one of them), or null if it
	 * isn't there or can't be read.
	 */
	static FarSettings read(Path file) {
		if (Files.exists(file)) {
			try (Reader r = Files.newBufferedReader(file)) {
				FarSettings s = GSON.fromJson(r, FarSettings.class);
				if (s != null) {
					if (s.preset == null) {
						s.preset = Preset.HIGH;
					}
					if (Boolean.TRUE.equals(s.asked)) {
						// Turned off then, it had come unasked for; installed by itself since, it is wanted.
						s.enabled = true;
					}
					s.asked = null;
					return s;
				}
			} catch (IOException | JsonParseException e) {
				LoggerFactory.getLogger("sprezfarview").warn("Far view: couldn't read {}: the defaults", file, e);
			}
		}
		return null;
	}

	/** Keeps the settings, and lays the far view out again with them. */
	public synchronized void save() {
		write();
		FarView.settingsChanged();
	}

	/** Writes the settings to the file (a failure is logged, and they stand for this run of the game). */
	private void write() {
		try {
			Files.createDirectories(file().getParent());
			try (Writer w = Files.newBufferedWriter(file())) {
				GSON.toJson(this, w);
			}
		} catch (IOException e) {
			LoggerFactory.getLogger("sprezfarview").warn("Far view: couldn't keep {}", file(), e);
		}
	}

	/** The preset in effect (-Dsprezfarview.preset, the benchmark's, else the player's). */
	Preset preset() {
		String p = System.getProperty("sprezfarview.preset");
		return p != null ? Preset.valueOf(p.toUpperCase(java.util.Locale.ROOT)) : preset;
	}

	/** Whether the player's own values are in effect (the preset in effect is CUSTOM). */
	private boolean custom() {
		return preset() == Preset.CUSTOM;
	}

	/** Whether the far view is on (-Dsprezfarview). */
	public boolean on() {
		String p = System.getProperty("sprezfarview");
		return p != null ? Boolean.parseBoolean(p) : enabled;
	}

	/** How far the far view reaches (chunks; -Dsprezfarview.chunks). */
	public int distance() {
		return Integer.getInteger("sprezfarview.chunks", custom() ? distanceChunks : preset().distance);
	}

	/** How far past the game's own chunks the full-detail band reaches (blocks; 0 for none; -Dsprezfarview.band). */
	int band() {
		return Integer.getInteger("sprezfarview.band", custom() ? bandBlocks : preset().band);
	}

	/** How far out the trees stand as things of their own (blocks; 0 for none; -Dsprezfarview.trees). */
	public int trees() {
		return Integer.getInteger("sprezfarview.trees", custom() ? treeBlocks : preset().trees);
	}

	/** How far past the game's chunks the band is a block a column (blocks; -Dsprezfarview.bandCoarse). */
	public int coarse() {
		return Integer.getInteger("sprezfarview.bandCoarse", custom() ? coarseBlocks : preset().coarse);
	}

	/**
	 * Custom from here on, starting from what is in effect (a preset's values, or with a shader
	 * pack the band and trees as drawn): for the tuning screen's sliders.
	 */
	public synchronized void customize(int band, int trees) {
		if (preset == Preset.CUSTOM) {
			return;
		}
		distanceChunks = preset.distance;
		bandBlocks = band;
		treeBlocks = trees;
		coarseBlocks = preset.coarse;
		shadows = preset.shadows;
		preset = Preset.CUSTOM;
	}

	/** Flips to the other slot (the first time, a copy of this one), kept, and laid out with it. */
	public synchronized void flip() {
		Values now = new Values();
		now.preset = preset;
		now.distanceChunks = distanceChunks;
		now.bandBlocks = bandBlocks;
		now.treeBlocks = treeBlocks;
		now.coarseBlocks = coarseBlocks;
		now.shadows = shadows;
		Values next = other == null ? now : other;
		preset = next.preset == null ? Preset.HIGH : next.preset;
		distanceChunks = next.distanceChunks;
		bandBlocks = next.bandBlocks;
		treeBlocks = next.treeBlocks;
		coarseBlocks = next.coarseBlocks;
		shadows = next.shadows;
		other = now;
		slot = "A".equals(slot) ? "B" : "A";
		save();
	}

	/**
	 * This slot's values copied into the other (what it held is gone), and kept: the tuning screen's
	 * Copy to A or B.
	 */
	public synchronized void copyToOther() {
		Values now = new Values();
		now.preset = preset;
		now.distanceChunks = distanceChunks;
		now.bandBlocks = bandBlocks;
		now.treeBlocks = treeBlocks;
		now.coarseBlocks = coarseBlocks;
		now.shadows = shadows;
		other = now;
		save();
	}

	/** In a line, what this slot draws (for the A/B message). */
	public String summary() {
		return String.format("%s: %d chunks, full detail %d blocks (finest %d), trees %d blocks%s", name(preset()), distance(), band(), Math.min(coarse(), band()), trees(),
				sunShadows() ? "" : ", no shadows");
	}

	/** A preset's name as the player reads it. */
	public static String name(Preset p) {
		return switch (p) {
			case POTATO -> "Potato";
			case LOW -> "Low";
			case MEDIUM -> "Medium";
			case HIGH -> "High";
			case ULTRA -> "Ultra";
			case CUSTOM -> "Custom";
		};
	}

	/** Whether the sun casts shadows on the far view (-Dsprezfarview.shadows). */
	public boolean sunShadows() {
		String p = System.getProperty("sprezfarview.shadows");
		return p != null ? Boolean.parseBoolean(p) : custom() ? shadows : preset().shadows;
	}

	/** What a preset sets, for its tooltip. */
	public static String describe(Preset p) {
		if (p == Preset.CUSTOM) {
			return "Your own values, below.";
		}
		return String.format("Out to %d chunks; the full-detail band %s; trees as trees to %d blocks; %s.", p.distance, p.band == 0 ? "off" : p.band + " blocks past your chunks", p.trees,
				p.shadows ? "the sun's shadows" : "no shadows");
	}
}
