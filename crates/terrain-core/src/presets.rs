//! Built-in biomes. The hand-made blueprints live as JSON in the repository's `biomes`
//! folder (each a full recipe, snapshotted from a world worth keeping or made as a starting
//! point, most with the continent they start on); the rest are the original terrain presets,
//! which set only the physical inputs and use default physics (kept for tests, not offered).

use std::collections::BTreeMap;

use serde::Serialize;

use crate::params::{Biome, BiomeInputs, ContinentRules, PlacementRules, WorldSettings};

/// A biome that comes with the generator, and how it is offered.
#[derive(Clone, Debug, Serialize)]
pub struct BuiltinBiome {
    /// Its id: a blueprint's file name without `.json`, or a terrain preset's short name.
    pub id: &'static str,
    /// A sentence or two saying what it is like (a blueprint's `description`).
    pub blurb: String,
    /// The biome itself.
    pub biome: Biome,
    /// In the palette of a new world, and offered as a starting point: the blueprints.
    pub default: bool,
    /// The continent a new one of it starts on, if it has one: its shape and scale, the
    /// ranges its permutations draw from (`group.id`, as [`crate::recipe::rangeable`]) and
    /// the seed of the permutation it opens on.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub continent: Option<ContinentRules>,
    /// The world settings that continent was tuned with (its scale), if the blueprint has them.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub world: Option<WorldSettings>,
    /// The settings a new continent of it may vary: `group.id` → [lowest, highest].
    #[serde(skip_serializing_if = "BTreeMap::is_empty")]
    pub ranges: BTreeMap<String, [f32; 2]>,
    /// The seed of the permutation it opens on, if the blueprint names one.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub seed: Option<u32>,
    /// Where it is listed among the starting points: the blueprint's `group`, or "Starter
    /// continents" for one with a continent of its own and "Biomes" for one without.
    pub group: String,
}

fn blueprint(id: &'static str, json: &str) -> BuiltinBiome {
    let v: serde_json::Value = serde_json::from_str(json).expect("blueprint JSON");
    BuiltinBiome {
        id,
        blurb: v["description"].as_str().unwrap_or_default().to_string(),
        biome: serde_json::from_value(v["biome"].clone()).expect("blueprint biome"),
        default: true,
        continent: (!v["continent"].is_null())
            .then(|| serde_json::from_value(v["continent"].clone()).expect("blueprint continent")),
        world: (!v["world"].is_null()).then(|| serde_json::from_value(v["world"].clone()).expect("blueprint world")),
        ranges: serde_json::from_value(v["ranges"].clone()).unwrap_or_default(),
        seed: v["seed"].as_u64().map(|x| x as u32),
        group: v["group"]
            .as_str()
            .map(str::to_string)
            .unwrap_or_else(|| if v["continent"].is_null() { "Biomes" } else { "Starter continents" }.to_string()),
    }
}

#[allow(clippy::too_many_arguments)]
fn p(
    id: &'static str,
    name: &str,
    blurb: &str,
    relief_m: f32,
    valley_spacing_m: f32,
    hardness: f32,
    volcanism: f32,
    glaciation: f32,
    temperature_c: f32,
    precipitation_mm: f32,
    water_table: f32,
    smoothness: f32,
    coast: f32,
) -> BuiltinBiome {
    BuiltinBiome {
        id,
        blurb: blurb.to_string(),
        biome: Biome {
            name: name.to_string(),
            inputs: BiomeInputs {
                relief_m,
                valley_spacing_m,
                hardness,
                volcanism,
                glaciation,
                temperature_c,
                precipitation_mm,
                water_table,
                smoothness,
                ..BiomeInputs::default()
            },
            placement: PlacementRules { coast, ..PlacementRules::default() },
            ..Biome::default()
        },
        default: false,
        continent: None,
        world: None,
        ranges: BTreeMap::new(),
        seed: None,
        group: "Terrain only".to_string(),
    }
}

/// Every built-in biome: the blueprints (`biomes/*.json`) first, then the terrain-only presets.
pub fn builtin_biomes() -> Vec<BuiltinBiome> {
    // (In the terrain-only presets, valley spacing and relief together set slope steepness:
    // their values are chosen so the mean slope lands near the real place, Highlands ~25°,
    // tropical ridges ~40°+.)
    vec![
        blueprint("white_mountains", include_str!("../../../biomes/white_mountains.json")),
        blueprint("lake_country", include_str!("../../../biomes/lake_country.json")),
        blueprint("highland_glens", include_str!("../../../biomes/highland_glens.json")),
        blueprint("blue_ridge", include_str!("../../../biomes/blue_ridge.json")),
        blueprint("cherry_valleys", include_str!("../../../biomes/cherry_valleys.json")),
        blueprint("redwood_coast", include_str!("../../../biomes/redwood_coast.json")),
        blueprint("mediterranean_coast", include_str!("../../../biomes/mediterranean_coast.json")),
        blueprint("florida_keys", include_str!("../../../biomes/florida_keys.json")),
        blueprint("dolomites", include_str!("../../../biomes/dolomites.json")),
        blueprint("kweilin_karst", include_str!("../../../biomes/kweilin_karst.json")),
        blueprint("bora_bora", include_str!("../../../biomes/bora_bora.json")),
        blueprint("the_arctic", include_str!("../../../biomes/the_arctic.json")),
        blueprint("muldrow_glacier", include_str!("../../../biomes/muldrow_glacier.json")),
        blueprint("death_valley", include_str!("../../../biomes/death_valley.json")),
        blueprint("bateke_plateaus", include_str!("../../../biomes/bateke_plateaus.json")),
        blueprint("dells_of_the_wisconsin", include_str!("../../../biomes/dells_of_the_wisconsin.json")),
        blueprint("abiod_valley", include_str!("../../../biomes/abiod_valley.json")),
        blueprint("ahaggar_mountains", include_str!("../../../biomes/ahaggar_mountains.json")),
        blueprint("andes_apurimac", include_str!("../../../biomes/andes_apurimac.json")),
        blueprint("apuseni_mountains", include_str!("../../../biomes/apuseni_mountains.json")),
        blueprint("ben_nevis", include_str!("../../../biomes/ben_nevis.json")),
        blueprint("big_sur", include_str!("../../../biomes/big_sur.json")),
        blueprint("colchis", include_str!("../../../biomes/colchis.json")),
        blueprint("crimean_peninsula", include_str!("../../../biomes/crimean_peninsula.json")),
        blueprint("everglades", include_str!("../../../biomes/everglades.json")),
        blueprint("cape_formentor", include_str!("../../../biomes/cape_formentor.json")),
        blueprint("grand_tetons", include_str!("../../../biomes/grand_tetons.json")),
        blueprint("himalayas", include_str!("../../../biomes/himalayas.json")),
        blueprint("lakes_of_killarney", include_str!("../../../biomes/lakes_of_killarney.json")),
        blueprint("lake_kivu", include_str!("../../../biomes/lake_kivu.json")),
        blueprint("lena_pillars", include_str!("../../../biomes/lena_pillars.json")),
        blueprint("las_marismas", include_str!("../../../biomes/las_marismas.json")),
        blueprint("moorea", include_str!("../../../biomes/moorea.json")),
        blueprint("canyon", include_str!("../../../biomes/canyon.json")),
        blueprint("dunes", include_str!("../../../biomes/dunes.json")),
        blueprint("savanna", include_str!("../../../biomes/savanna.json")),
        blueprint("peatland", include_str!("../../../biomes/peatland.json")),
        blueprint("chalk_coast", include_str!("../../../biomes/chalk_coast.json")),
        blueprint("fjords", include_str!("../../../biomes/fjords.json")),
        blueprint("sonoran", include_str!("../../../biomes/sonoran.json")),
        p(
            "highlands",
            "Scottish Highlands",
            "Hard old rock, heavy glaciation, cool and very wet. Wide glens, cliff bands, moorland up high.",
            900.0,
            3000.0,
            0.78,
            0.0,
            0.88,
            8.0,
            2400.0,
            0.5,
            0.8,
            0.0,
        ),
        p(
            "norway",
            "Norwegian fjell",
            "Glacier-polished granite, deep valleys, cold and wet.",
            1100.0,
            3500.0,
            0.9,
            0.0,
            0.95,
            4.0,
            1800.0,
            0.4,
            0.5,
            0.0,
        ),
        p(
            "lakeland",
            "Lake country",
            "Finland or the Canadian Shield. Low relief, hard bedrock scoured by ice, basins full of water.",
            150.0,
            1500.0,
            0.85,
            0.0,
            0.92,
            3.0,
            700.0,
            0.8,
            0.7,
            0.0,
        ),
        p(
            "newengland",
            "New England hills",
            "Worn-down old mountains, glaciated, temperate and wet. Hills, ponds and rivers.",
            450.0,
            2000.0,
            0.62,
            0.0,
            0.7,
            8.0,
            1200.0,
            0.55,
            0.7,
            0.0,
        ),
        p(
            "rockies",
            "Rocky Mountains",
            "High uplift, alpine glaciation, drier. Too tall for 1 m blocks: a scale test.",
            1800.0,
            3500.0,
            0.72,
            0.0,
            0.6,
            6.0,
            600.0,
            0.2,
            0.4,
            0.0,
        ),
        p(
            "hawaii",
            "Volcanic islands",
            "Hotspot shields rising from the sea, eroded into fluted ridges. Warm and very wet.",
            1000.0,
            1100.0,
            0.6,
            0.9,
            0.0,
            24.0,
            2500.0,
            0.4,
            0.6,
            1.0,
        ),
        p(
            "tropical",
            "Tropical ridges",
            "Soft rock and huge rainfall: dense, sharp ridges and gullies.",
            600.0,
            450.0,
            0.5,
            0.0,
            0.0,
            24.0,
            3000.0,
            0.4,
            0.6,
            0.0,
        ),
        p(
            "redwoods",
            "Redwood coast",
            "Young coastal ranges, soft rock, wet winters. Forested ridges over gravel-bar rivers.",
            650.0,
            2400.0,
            0.4,
            0.0,
            0.0,
            12.0,
            1600.0,
            0.35,
            0.7,
            1.0,
        ),
        p(
            "highdesert",
            "High desert",
            "Great Basin or Patagonia: cool, dry ranges and gravel flats in a rain shadow.",
            900.0,
            3000.0,
            0.65,
            0.05,
            0.1,
            9.0,
            280.0,
            0.1,
            0.6,
            0.0,
        ),
        p(
            "mediterranean",
            "Mediterranean hills",
            "California or Provence: warm, dry summers, rounded hills on soft rock.",
            650.0,
            2200.0,
            0.45,
            0.0,
            0.0,
            16.0,
            600.0,
            0.25,
            0.7,
            0.0,
        ),
        p(
            "plains",
            "Grassy plains",
            "Low relief, deep soil, moderate rain.",
            60.0,
            2500.0,
            0.3,
            0.0,
            0.15,
            13.0,
            600.0,
            0.3,
            0.9,
            0.0,
        ),
        p(
            "marsh",
            "Marshland",
            "Almost no relief, soft sediment, groundwater at the surface.",
            15.0,
            1500.0,
            0.12,
            0.0,
            0.08,
            12.0,
            1100.0,
            0.95,
            0.9,
            0.0,
        ),
        p(
            "rainforest",
            "Rainforest basin",
            "Flat, hot, extremely wet. Rivers everywhere.",
            80.0,
            1800.0,
            0.25,
            0.0,
            0.0,
            27.0,
            3000.0,
            0.75,
            0.8,
            0.0,
        ),
    ]
}

/// The palette of a new world: the blueprints.
pub fn default_palette() -> Vec<Biome> {
    builtin_biomes().into_iter().filter(|b| b.default).map(|b| b.biome).collect()
}

/// A built-in biome by id.
pub fn builtin(id: &str) -> Option<Biome> {
    builtin_biomes().into_iter().find(|b| b.id == id).map(|b| b.biome)
}
