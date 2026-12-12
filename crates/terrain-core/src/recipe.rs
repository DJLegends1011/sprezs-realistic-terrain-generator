//! Continent recipes: one biome on a continent of its own, as tuned, and how far a new
//! continent of it may stray from that. A world of continents to sail between rolls one of
//! these for each new continent: every setting given a range is drawn within it from the new
//! continent's seed, and everything else stays as tuned.
//!
//! Settings are named by where they live in a biome or in the settings, as `group.id`:
//! `continent.size_blocks`, `world.sea_level`, `inputs.relief_m`, `water.river_lakes`,
//! `flora.cover` and so on (see [`rangeable`]).

use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};
use serde_json::Value;

use crate::flora::{FloraRules, GroundRules};
use crate::noise::hash01;
use crate::params::{
    Biome, BiomeInputs, CanyonRules, CaveRules, ChalkRules, ContinentRules, DuneRules, EngineConstants, FjordRules,
    KeysRules, LagoonRules, ParamSpec, PeatRules, PlacementRules, PlateauRules, Region, SavannaRules, Settings,
    WaterRules, WorldSettings,
};

/// The continent a recipe was tuned on, exactly: its seed and its regions as laid out (each
/// with its own copy of the biome), so it can be opened again just as it was.
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Example {
    /// The seed it was built with.
    pub seed: u32,
    /// Its regions as they were laid out, each with its own copy of the biome.
    pub regions: Vec<Region>,
}

/// One biome's continent: the biome, the continent and world rules it was tuned with, a
/// range for any setting a new continent of it may roll within, and the tuned continent itself.
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct ContinentRecipe {
    /// The biome the whole continent is made of.
    pub biome: Biome,
    /// The continent rules it was tuned with: its size, land share, coast shape and so on.
    pub continent: ContinentRules,
    /// The world settings it was tuned with: metres per block, sea level, world top, warp.
    pub world: WorldSettings,
    /// `group.id` → [lowest, highest]. A setting without one is the same on every continent.
    #[serde(skip_serializing_if = "BTreeMap::is_empty")]
    pub ranges: BTreeMap<String, [f32; 2]>,
    /// The continent it was tuned on, if that was kept.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub example: Option<Example>,
}

/// Every setting a recipe can give a range, by `group.id`, with its slider's spec (limits
/// and step).
pub fn rangeable() -> Vec<(String, ParamSpec)> {
    let groups: [(&str, Vec<ParamSpec>); 18] = [
        ("continent", ContinentRules::schema()),
        ("world", WorldSettings::schema()),
        ("inputs", BiomeInputs::schema()),
        ("engine", EngineConstants::schema()),
        ("water", WaterRules::schema()),
        ("canyon", CanyonRules::schema()),
        ("dunes", DuneRules::schema()),
        ("savanna", SavannaRules::schema()),
        ("peat", PeatRules::schema()),
        ("chalk", ChalkRules::schema()),
        ("fjords", FjordRules::schema()),
        ("keys", KeysRules::schema()),
        ("lagoon", LagoonRules::schema()),
        ("plateau", PlateauRules::schema()),
        ("caves", CaveRules::schema()),
        ("placement", PlacementRules::schema()),
        ("flora", FloraRules::schema()),
        ("ground", GroundRules::schema()),
    ];
    groups.into_iter().flat_map(|(g, specs)| specs.into_iter().map(move |p| (format!("{g}.{}", p.id), p))).collect()
}

/// Settings with the regions given: one continent with a single biome, or the example's.
fn settings(
    continent: ContinentRules,
    world: WorldSettings,
    biome: Biome,
    seed: u32,
    regions: Vec<Region>,
) -> Settings {
    Settings { seed, world, continent, palette: vec![biome], regions, ..Settings::default() }
}

impl ContinentRecipe {
    /// The continent it was tuned on, exactly as it was (or, without an example, its biome
    /// laid out fresh on seed 0).
    pub fn tuned(&self) -> Settings {
        let (seed, regions) = self.example.as_ref().map_or((0, Vec::new()), |e| (e.seed, e.regions.clone()));
        settings(self.continent.clone(), self.world.clone(), self.biome.clone(), seed, regions)
    }

    /// A new continent of it, for `seed`: every ranged setting drawn evenly within its range
    /// (on its slider's step) from the seed, the rest as tuned, and the biome over all of it as
    /// one region (region 0: the continent's seed already makes its simulation its own).
    pub fn roll(&self, seed: u32) -> Settings {
        self.roll_scaled(seed, 1.0)
    }

    /// As [`roll`](Self::roll), with the continent's size (as drawn) times `scale`: a world's
    /// continent scale, which makes every continent bigger or smaller without touching its recipe.
    pub fn roll_scaled(&self, seed: u32, scale: f32) -> Settings {
        let specs: BTreeMap<String, ParamSpec> = rangeable().into_iter().collect();
        let mut continent = serde_json::to_value(&self.continent).unwrap_or(Value::Null);
        let mut world = serde_json::to_value(&self.world).unwrap_or(Value::Null);
        let mut biome = serde_json::to_value(&self.biome).unwrap_or(Value::Null);
        for (key, &[lo, hi]) in &self.ranges {
            let Some(spec) = specs.get(key) else { continue };
            let Some((group, id)) = key.split_once('.') else { continue };
            // A draw of its own per setting, from its name and the seed, so adding a range
            // to one setting doesn't change what another rolls.
            let name = key.bytes().fold(0x811C_9DC5u32, |h, b| (h ^ b as u32).wrapping_mul(0x0100_0193));
            let u = hash01(name as i32, 0x000C_0A57, seed);
            let (lo, hi) = (lo.min(hi).max(spec.min), hi.max(lo).min(spec.max));
            // One of the slider's steps inside the range, evenly; a range narrower than a step
            // (one value, say) is its lowest value as given.
            let step = if spec.step > 0.0 { spec.step } else { 1e-3 };
            let (first, last) = ((lo / step - 1e-4).ceil(), (hi / step + 1e-4).floor());
            let v =
                if first <= last { (first + (u * (last - first + 1.0)).floor().min(last - first)) * step } else { lo };
            let target = match group {
                "continent" => &mut continent,
                "world" => &mut world,
                _ => &mut biome[group],
            };
            if let Some(obj) = target.as_object_mut() {
                obj.insert(id.to_string(), serde_json::json!(v));
            }
        }
        let continent: ContinentRules = serde_json::from_value(continent).unwrap_or_else(|_| self.continent.clone());
        let world: WorldSettings = serde_json::from_value(world).unwrap_or_else(|_| self.world.clone());
        let biome: Biome = serde_json::from_value(biome).unwrap_or_else(|_| self.biome.clone());
        let mut continent = continent;
        continent.size_blocks *= scale.clamp(0.05, 16.0);
        let centre = 0.5 * continent.size_blocks;
        let region = Region { id: 0, biome: biome.clone(), site: [centre, centre], weight: 0.0 };
        settings(continent, world, biome, seed, vec![region])
    }
}
