package dev.terraintool.client;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.terraintool.world.ContinentsChunkGenerator;
import dev.terraintool.world.ContinentsSettings;
import dev.terraintool.world.Native;
import dev.terraintool.world.TerrainWorld;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;

/**
 * What a player chooses on Customize, and what there is to choose among: the world's continent
 * types (from its definition) with each one's plants and animals, the kinds of its own
 * structures and vanilla's structure sets, the continents' scale and the sea between them, one
 * continent or continents without end, the type the world starts on, its terrain, and whether
 * each continent is one biome or mixes in others.
 * {@link CustomizeContinentsScreen} and its pages show them and change them; {@link #settings}
 * is what goes into the world's generator when the player is done.
 */
final class ContinentChoices {
	/** Spawn rates: a continent type's share of the continents. */
	static final double[] RATES = { 0.25, 0.5, 1, 2, 4 };
	/** The rates' names as the rate buttons show them, in the same order. */
	static final String[] RATE_NAMES = { "Rare", "Uncommon", "Normal", "Common", "Very common" };
	/** The most pictures a continent type shows. */
	private static final int MAX_SHOTS = 8;
	/** The terrains in the order the button goes through them (the definition's {@code terrain}). */
	static final List<String> TERRAINS = List.of("smooth", "blocky", "vanilla");

	/** A kind of the world's structures and the player's choices for it. */
	static final class Kind extends ChoiceListScreen.Row {
		/** The continent types that have it, by name, as the generator's library lists them. */
		final List<String> continents;

		/**
		 * A kind as the generator's library lists it: in, at the normal rate, with its picture if
		 * the mod has one. Its continents are its row's note, and with {@code blurb} its tooltip.
		 */
		Kind(String id, String name, String blurb, List<String> continents) {
			super(id, name, String.join(", ", continents), blurb + (continents.isEmpty() ? "" : "\nOn: " + String.join(", ", continents)), true);
			this.continents = continents;
			// Its picture (structures/thumbs.py draws them), if there is one.
			ResourceLocation picture = ResourceLocation.fromNamespaceAndPath("terraintool", "textures/gui/structures/" + id + ".png");
			if (net.minecraft.client.Minecraft.getInstance().getResourceManager().getResource(picture).isPresent()) {
				this.thumb = picture;
			}
		}
	}

	/**
	 * A plant or an animal of a continent type: its share of the ground cover or its spawn
	 * weight as the type has it (or, not native to it, as a typical type has it), and whether
	 * it is native there.
	 */
	static final class Tuned extends ChoiceListScreen.Row {
		/** Its share (a plant) or spawn weight (an animal) at the normal rate. */
		final double base;
		/** Whether the continent type has it of its own. */
		final boolean native_;

		/** A native one starts in, at the normal rate (as the type has it); any other starts out. */
		Tuned(String id, String name, String note, String tip, double base, boolean native_) {
			super(id, name, note, tip, native_);
			this.base = base;
			this.native_ = native_;
		}

		/** Its value as chosen (0: none), or null where it is as the type has it. */
		Double chosen() {
			boolean asIs = native_ ? on && rate == 2 : !on;
			return asIs ? null : weight() * base;
		}

		/** Takes a value chosen before. */
		void take(double value) {
			on = value > 0;
			if (on) {
				rate = nearestRate(value / base);
			}
		}
	}

	/** Whether the world has its own structures, and each kind's choices. */
	boolean structuresOn = true;
	final List<Kind> structureKinds = new ArrayList<>();
	/** Vanilla's structures: off, all on, or each set its own (custom); the sets the continents' biomes allow. */
	String vanillaMode = "off";
	final List<ChoiceListScreen.Row> vanillaSets = new ArrayList<>();
	/** One continent alone in the sea (the spawn's), or continents without end. */
	boolean oneContinent;
	/**
	 * The terrain: smooth, blocky (whole-block ground, SRTG's trees and plants) or vanilla (blocks
	 * alone); blocky by default.
	 */
	String terrain = "blocky";
	/**
	 * Continents of mixed biomes: each continent its own type with one or two of the world's other
	 * types mixed in (in a world of one continent, any of the others). Off by default: one biome to
	 * a continent.
	 */
	boolean mixed;
	/** The types switched on before one continent was chosen, to have back on going procedural again. */
	private boolean[] procedural;
	/** The type the world starts on (with continents without end), or null for any. */
	String spawnOn;
	/** The plants and animals any continent may be given (id, name), and what typical types give them. */
	private final Map<String, String> plantNames = new java.util.LinkedHashMap<>(), animalNames = new java.util.LinkedHashMap<>();
	/** The vanilla block growing in place of each of SRTG's plants where the terrain is Vanilla Only, by plant id. */
	private final Map<String, String> plantStandIns = new HashMap<>();
	/** By id: a plant's share, an animal's weight, on a typical type (the median of those that have it). */
	private final Map<String, Double> typicalShare = new HashMap<>(), typicalWeight = new HashMap<>();
	/** Choices made before (Customize opened already), for each type's plants and animals once listed. */
	private ContinentsSettings prior;
	/** Food plants, offered first to any continent (bilberry and lingonberry give sweet berries). */
	static final List<String> FOOD = List.of("wild_carrot", "wild_potato", "sea_beet", "wild_wheat", "wild_sugarcane", "pumpkin_vine", "melon_vine", "bilberry",
			"lingonberry", "brown_mushroom", "red_mushroom");

	/** One continent type of the world's definition and the player's choices for it. */
	static final class Entry {
		/** Its recipe's place in the definition's list: the number the generator knows it by. */
		final int index;
		/**
		 * Its recipe's name and description ("" without one), and the name as its pictures' files
		 * have it ({@link ContinentChoices#slug(String)}).
		 */
		final String name, description, slug;
		/** The sizes its recipe rolls (blocks, before the world's scale). */
		final float sizeLo, sizeHi;
		/** Whether the world has it. */
		boolean on;
		/** How often it turns up, when it is on: an index into {@link ContinentChoices#RATES}. */
		int rate;
		/** Its pictures, looked for when first asked; null until then. */
		private List<ResourceLocation> shots;
		/** Its recipe's own plants (share) and animals (weight), by id. */
		final Map<String, Double> plants = new java.util.LinkedHashMap<>(), animals = new java.util.LinkedHashMap<>();
		/** Its plants and animals as listed for the player (made when first shown). */
		List<ChoiceListScreen.Row> plantRows, animalRows;

		/** A type as its recipe has it: out if its {@code weight} is 0, else on at the rate nearest it. */
		Entry(int index, String name, String description, float sizeLo, float sizeHi, double weight) {
			this.index = index;
			this.name = name;
			this.description = description;
			this.sizeLo = sizeLo;
			this.sizeHi = sizeHi;
			this.slug = slug(name);
			on = weight > 0;
			rate = nearestRate(weight > 0 ? weight : 1);
		}

		/** Its share of the continents as chosen: 0 out, else its rate's multiple of normal. */
		double weight() {
			return on ? RATES[rate] : 0;
		}

		/** Its pictures shipped with the mod ({@link ContinentShots}), the first the list's. */
		List<ResourceLocation> shots(net.minecraft.client.Minecraft mc) {
			if (shots == null) {
				shots = ContinentShots.of(mc, slug, MAX_SHOTS);
			}
			return shots;
		}
	}

	/** The generator's library, or null where it couldn't be loaded (then there is nothing to choose among). */
	final Native lib;
	/** The new world's definition before the player's choices (JSON), or null without the library. */
	final String base;
	/** Why the library or the definition couldn't be read, or null. */
	final String libError;
	/** The world's continent types, in its definition's order (none if it couldn't be read). */
	final List<Entry> entries = new ArrayList<>();
	/** The continents' scale (a multiple of the sizes their recipes roll) and the sea between them (km). */
	double scale = 0.85, oceanKm = 2.0;

	/**
	 * The choices as a new world starts with them: the definition's own, with those made before if
	 * Customize was opened already (they are in the world's generator, in {@code context}).
	 */
	ContinentChoices(WorldCreationContext context) {
		Native lib = null;
		String def = null, error = null;
		try {
			lib = Native.get();
			def = TerrainWorld.newWorldDefinition(lib);
			read(def);
		} catch (Throwable t) {
			error = Native.problem() != null ? Native.problem() : String.valueOf(t.getMessage());
			def = null;
			entries.clear();
		}
		this.lib = lib;
		base = def;
		libError = error;
		if (lib != null) {
			try {
				for (JsonElement e : JsonParser.parseString(lib.structureKinds()).getAsJsonArray()) {
					JsonObject k = e.getAsJsonObject();
					List<String> where = new ArrayList<>();
					if (k.get("continents") instanceof JsonArray a) {
						a.forEach(c -> where.add(c.getAsString()));
					}
					structureKinds.add(new Kind(k.get("id").getAsString(), k.get("name").getAsString(), k.get("blurb") == null ? "" : k.get("blurb").getAsString(), where));
				}
			} catch (RuntimeException e) {
				structureKinds.clear();
			}
		}
		catalogues();
		typicals();
		if (lib != null) {
			vanillaSets(context, lib);
		}
		// Choices made before, if Customize was opened already.
		if (context.selectedDimensions().overworld() instanceof ContinentsChunkGenerator g && g.settings().isPresent()) {
			ContinentsSettings s = g.settings().get();
			prior = s;
			s.continentScale().ifPresent(v -> scale = v);
			s.oceanKm().ifPresent(v -> oceanKm = v);
			s.structures().ifPresent(v -> structuresOn = v);
			s.oneContinent().ifPresent(v -> oneContinent = v);
			s.terrain().filter(TERRAINS::contains).ifPresent(v -> terrain = v);
			s.mixedBiomes().ifPresent(v -> mixed = v);
			s.spawnContinent().filter(v -> entries.stream().anyMatch(e -> e.name.equals(v))).ifPresent(v -> spawnOn = v);
			s.vanilla().ifPresent(v -> vanillaMode = v);
			for (ChoiceListScreen.Row r : vanillaSets) {
				Double w = s.vanillaRates().get(r.id);
				if (w != null) {
					r.on = w > 0;
					if (w > 0) {
						r.rate = nearestRate(w);
					}
				}
			}
			for (Kind k : structureKinds) {
				Double w = s.structureRates().get(k.id);
				if (w != null) {
					k.on = w > 0;
					if (w > 0) {
						k.rate = nearestRate(w);
					}
				}
			}
			for (Entry e : entries) {
				Double w = s.weights().get(e.name);
				if (w != null) {
					e.on = w > 0;
					if (w > 0) {
						e.rate = nearestRate(w);
					}
				}
			}
		}
	}

	/** The world's rules and continent types from its definition. */
	private void read(String def) {
		JsonObject d = JsonParser.parseString(def).getAsJsonObject();
		if (d.get("rules") instanceof JsonObject rules) {
			if (rules.get("continent_scale") != null) {
				scale = rules.get("continent_scale").getAsDouble();
			}
			if (rules.get("ocean_km") != null) {
				oceanKm = rules.get("ocean_km").getAsDouble();
			}
			if (rules.get("mixed_biomes") != null) {
				mixed = rules.get("mixed_biomes").getAsDouble() >= 0.5;
			}
		}
		JsonArray recipes = d.getAsJsonArray("recipes");
		for (int k = 0; k < recipes.size(); k++) {
			JsonObject r = recipes.get(k).getAsJsonObject();
			String name = r.get("name").getAsString();
			String description = r.get("description") != null && r.get("description").isJsonPrimitive() ? r.get("description").getAsString() : "";
			float lo = 8192, hi = 8192;
			if (r.get("continent") instanceof JsonObject c && c.get("size_blocks") != null) {
				lo = hi = c.get("size_blocks").getAsFloat();
			}
			if (r.get("ranges") instanceof JsonObject ranges && ranges.get("continent.size_blocks") instanceof JsonArray a && a.size() == 2) {
				lo = Math.min(a.get(0).getAsFloat(), a.get(1).getAsFloat());
				hi = Math.max(a.get(0).getAsFloat(), a.get(1).getAsFloat());
			}
			double weight = r.get("weight") != null ? r.get("weight").getAsDouble() : 1;
			Entry entry = new Entry(k, name, description, lo, hi, weight);
			if (r.get("biome") instanceof JsonObject b) {
				if (b.get("plants") instanceof JsonArray ps) {
					for (JsonElement x : ps) {
						JsonObject c = x.getAsJsonObject();
						entry.plants.merge(c.get("plant").getAsString(), c.get("share") != null ? c.get("share").getAsDouble() : 1, Double::sum);
					}
				}
				if (b.get("fauna") instanceof JsonArray fs) {
					for (JsonElement x : fs) {
						JsonObject c = x.getAsJsonObject();
						entry.animals.merge(c.get("animal").getAsString(), c.get("weight") != null ? c.get("weight").getAsDouble() : 1, Double::sum);
					}
				}
			}
			entries.add(entry);
		}
	}

	/** The plants (plants.json) and animals (fauna.json) the mod has, by id, from its assets. */
	private void catalogues() {
		var rm = net.minecraft.client.Minecraft.getInstance().getResourceManager();
		for (String file : new String[] { "plants.json", "fauna.json" }) {
			rm.getResource(ResourceLocation.fromNamespaceAndPath("terraintool", file)).ifPresent(res -> {
				try (var in = new java.io.InputStreamReader(res.open(), java.nio.charset.StandardCharsets.UTF_8)) {
					for (JsonElement e : JsonParser.parseReader(in).getAsJsonArray()) {
						JsonObject o = e.getAsJsonObject();
						if (file.equals("plants.json")) {
							plantNames.put(o.get("id").getAsString(), o.get("name").getAsString().replace(" (vanilla)", ""));
							if (o.get("vanilla") != null) {
								plantStandIns.put(o.get("id").getAsString(), o.get("vanilla").getAsString());
							}
						} else if (o.get("status") == null || !o.get("status").getAsString().equals("planned")) {
							animalNames.put(o.get("id").getAsString(), o.get("name").getAsString());
						}
					}
				} catch (java.io.IOException | RuntimeException ex) {
					// No catalogue: the lists show only what the types have.
				}
			});
		}
	}

	/** Each plant's and animal's typical value (the median over the types that have it). */
	private void typicals() {
		Map<String, List<Double>> shares = new HashMap<>(), weights = new HashMap<>();
		for (Entry e : entries) {
			e.plants.forEach((id, v) -> shares.computeIfAbsent(id, x -> new ArrayList<>()).add(v));
			e.animals.forEach((id, v) -> weights.computeIfAbsent(id, x -> new ArrayList<>()).add(v));
		}
		shares.forEach((id, v) -> typicalShare.put(id, median(v)));
		weights.forEach((id, v) -> typicalWeight.put(id, median(v)));
	}

	/** Vanilla's structure sets that can come in this world (some structure of each in a biome the continents have), named. */
	private void vanillaSets(WorldCreationContext context, Native lib) {
		try {
			var access = context.worldgenLoadContext();
			var biomes = access.lookupOrThrow(Registries.BIOME);
			List<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>> ours = new ArrayList<>();
			for (int i = 0; i < lib.biomeCount(); i++) {
				biomes.get(ResourceKey.create(Registries.BIOME, ResourceLocation.parse(lib.biomeName(i)))).ifPresent(ours::add);
			}
			Map<String, String[]> known = new HashMap<>();
			for (String[] k : dev.terraintool.world.VanillaStructures.KNOWN) {
				known.put(k[0], k);
			}
			List<ChoiceListScreen.Row> found = new ArrayList<>();
			access.lookupOrThrow(Registries.STRUCTURE_SET).listElements().forEach(h -> {
				boolean possible = h.value().structures().stream().anyMatch(e -> ours.stream().anyMatch(b -> e.structure().value().biomes().contains(b)));
				if (!possible) {
					return;
				}
				String id = h.key().location().toString();
				String[] k = known.get(id);
				found.add(new ChoiceListScreen.Row(id, k != null ? k[1] : id, "", k != null ? k[2] : "", true));
			});
			// In the order the list names them, then any others (a mod's).
			List<String> order = dev.terraintool.world.VanillaStructures.KNOWN.stream().map(k -> k[0]).toList();
			found.sort(java.util.Comparator.comparingInt(r -> order.indexOf(r.id) < 0 ? 999 : order.indexOf(r.id)));
			vanillaSets.addAll(found);
		} catch (RuntimeException e) {
			vanillaSets.clear();
		}
	}

	/** A continent type's plants as listed: food plants first (its own or not), then its others, then all the rest. */
	List<ChoiceListScreen.Row> plantRows(Entry e) {
		if (e.plantRows == null) {
			List<ChoiceListScreen.Row> rows = new ArrayList<>();
			rows.add(ChoiceListScreen.Row.header("Food plants"));
			for (String id : FOOD) {
				if (plantNames.containsKey(id) || e.plants.containsKey(id)) {
					rows.add(tunedPlant(e, id));
				}
			}
			rows.add(ChoiceListScreen.Row.header("Its other plants"));
			for (String id : e.plants.keySet()) {
				if (!FOOD.contains(id)) {
					rows.add(tunedPlant(e, id));
				}
			}
			rows.add(ChoiceListScreen.Row.header("Plants of other continents"));
			for (String id : plantNames.keySet()) {
				if (!FOOD.contains(id) && !e.plants.containsKey(id)) {
					rows.add(tunedPlant(e, id));
				}
			}
			e.plantRows = rows;
		}
		return e.plantRows;
	}

	/**
	 * A plant's row for a continent type: in at the type's own share if it is native there, else out
	 * at a typical type's (0.005 if no type has it); then as chosen before, if it was.
	 */
	private Tuned tunedPlant(Entry e, String id) {
		boolean own = e.plants.containsKey(id);
		double base = own ? e.plants.get(id) : typicalShare.getOrDefault(id, 0.005);
		String name = plantLabel(id);
		String tip = own ? "Native to " + e.name + ": it grows where the ground and climate suit it."
				: "Not native to " + e.name + ". Added, it grows on any soft ground in the light (turf, earth, sand, gravel), whatever the climate.";
		Tuned t = new Tuned(id, name, "", tip, base, own);
		if (prior != null && prior.plants().get(e.name) instanceof Map<String, Double> m && m.get(id) != null) {
			t.take(m.get(id));
		}
		return t;
	}

	/**
	 * A plant's words on its row: its name, and where the terrain is Vanilla Only the vanilla plant
	 * growing in its place ("Heather (as Bush)"), named as the game names it.
	 */
	private String plantLabel(String id) {
		String name = plantNames.getOrDefault(id, id);
		String standIn = plantStandIns.get(id);
		if (!terrain.equals("vanilla") || standIn == null) {
			return name;
		}
		// What this version grows there: the stand-in as the world's blocks are swapped for this
		// version's (dev.terraintool.world.Substitutes), none if it is left out.
		try {
			net.minecraft.world.level.block.state.BlockState grown = dev.terraintool.world.Substitutes.parse(standIn, true);
			return grown.isAir() ? name + " (left out)" : name + " (as " + grown.getBlock().getName().getString() + ")";
		} catch (Exception e) {
			return name;
		}
	}

	/** Every plant row made so far worded for the terrain as it is now. */
	void relabelPlants() {
		for (Entry e : entries) {
			if (e.plantRows != null) {
				for (ChoiceListScreen.Row r : e.plantRows) {
					if (!r.header) {
						r.name = plantLabel(r.id);
					}
				}
			}
		}
	}

	/** A continent type's animals as listed: its own, then all the others. */
	List<ChoiceListScreen.Row> animalRows(Entry e) {
		if (e.animalRows == null) {
			List<ChoiceListScreen.Row> rows = new ArrayList<>();
			rows.add(ChoiceListScreen.Row.header("Its animals"));
			for (String id : e.animals.keySet()) {
				rows.add(tunedAnimal(e, id));
			}
			rows.add(ChoiceListScreen.Row.header("Animals of other continents"));
			animalNames.entrySet().stream().filter(a -> !e.animals.containsKey(a.getKey())).sorted(Map.Entry.comparingByValue())
					.forEach(a -> rows.add(tunedAnimal(e, a.getKey())));
			e.animalRows = rows;
		}
		return e.animalRows;
	}

	/**
	 * An animal's row for a continent type: in at the type's own spawn weight if it is native there,
	 * else out at a typical type's (4 if no type has it); then as chosen before, if it was.
	 */
	private Tuned tunedAnimal(Entry e, String id) {
		boolean own = e.animals.containsKey(id);
		double base = own ? e.animals.get(id) : typicalWeight.getOrDefault(id, 4.0);
		String name = animalNames.getOrDefault(id, id);
		String tip = own ? "Native to " + e.name + "."
				: "Not native to " + e.name + ". Added, it is spawned on any firm ground in daylight as the world is made, whatever its own spawn rules ask (horses on snow).";
		Tuned t = new Tuned(id, name, "", tip, base, own);
		if (prior != null && prior.animals().get(e.name) instanceof Map<String, Double> m && m.get(id) != null) {
			t.take(m.get(id));
		}
		return t;
	}

	/** The player's choices as they stand. */
	ContinentsSettings settings() {
		Map<String, Double> weights = new HashMap<>();
		Map<String, Map<String, Double>> plants = new HashMap<>(), animals = new HashMap<>();
		for (Entry e : entries) {
			weights.put(e.name, e.weight());
			tuned(e.plantRows, e.name, plants);
			tuned(e.animalRows, e.name, animals);
			// Choices made before for a type not listed since.
			if (prior != null && e.plantRows == null && prior.plants().containsKey(e.name)) {
				plants.put(e.name, prior.plants().get(e.name));
			}
			if (prior != null && e.animalRows == null && prior.animals().containsKey(e.name)) {
				animals.put(e.name, prior.animals().get(e.name));
			}
		}
		Map<String, Double> rates = new HashMap<>();
		for (Kind k : structureKinds) {
			rates.put(k.id, k.weight());
		}
		Map<String, Double> vanillaRates = new HashMap<>();
		for (ChoiceListScreen.Row r : vanillaSets) {
			vanillaRates.put(r.id, r.weight());
		}
		return new ContinentsSettings(Optional.of(scale), Optional.of(oceanKm), weights, Optional.of(structuresOn), rates, Optional.of(oneContinent), plants, animals,
				Optional.of(vanillaMode), vanillaMode.equals("custom") ? vanillaRates : Map.of(), Optional.ofNullable(oneContinent ? null : spawnOn), Optional.of(terrain),
				Optional.of(mixed));
	}

	/**
	 * Puts into {@code into}, under the continent type's name, the values of the rows changed from
	 * what the type has ({@link Tuned#chosen}), by id; nothing if the rows were never listed
	 * (null) or none is changed.
	 */
	private static void tuned(List<ChoiceListScreen.Row> rows, String name, Map<String, Map<String, Double>> into) {
		if (rows == null) {
			return;
		}
		Map<String, Double> m = new HashMap<>();
		for (ChoiceListScreen.Row r : rows) {
			if (r instanceof Tuned t && t.chosen() != null) {
				m.put(t.id, t.chosen());
			}
		}
		if (!m.isEmpty()) {
			into.put(name, m);
		}
	}

	/**
	 * One continent or continents without end. One keeps a single type switched on (the start's,
	 * else the first on), remembering the rest; going back brings them back as they were.
	 * Returns whether that changed anything.
	 */
	boolean setOneContinent(boolean one) {
		if (one == oneContinent) {
			return false;
		}
		if (one) {
			procedural = new boolean[entries.size()];
			for (int k = 0; k < entries.size(); k++) {
				procedural[k] = entries.get(k).on;
			}
			Entry keep = entries.stream().filter(e -> e.on && e.name.equals(spawnOn)).findFirst()
					.orElse(entries.stream().filter(e -> e.on).findFirst().orElse(entries.isEmpty() ? null : entries.get(0)));
			entries.forEach(e -> e.on = e == keep);
		} else if (procedural != null) {
			for (int k = 0; k < entries.size(); k++) {
				entries.get(k).on = procedural[k];
			}
			procedural = null;
		}
		oneContinent = one;
		return true;
	}

	/** Starts the world on type e (it is switched on), or on any again if it was the start. */
	void startOn(Entry e) {
		if (e.name.equals(spawnOn)) {
			spawnOn = null;
		} else {
			spawnOn = e.name;
			e.on = true;
		}
	}

	/** The rate (an index into {@link #RATES}) nearest w, a multiple of normal, by ratio. */
	static int nearestRate(double w) {
		int best = 2;
		double bestD = Double.MAX_VALUE;
		for (int k = 0; k < RATES.length; k++) {
			double d = Math.abs(Math.log(w / RATES[k]));
			if (d < bestD) {
				best = k;
				bestD = d;
			}
		}
		return best;
	}

	/**
	 * A name as file names have it: accents dropped, lower case, every run of anything but letters
	 * and digits an underscore (none at the ends), so "The Arctic" is the_arctic.
	 */
	static String slug(String name) {
		String plain = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
		return plain.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
	}

	/** The median (of an even count, the upper of the middle two), or NaN of none. */
	static double median(List<Double> v) {
		if (v.isEmpty()) {
			return Double.NaN;
		}
		List<Double> s = new ArrayList<>(v);
		s.sort(Double::compare);
		return s.get(s.size() / 2);
	}
}
