//! Native fauna: the animals a biome's continent has (`Biome::fauna`), from a catalogue
//! (`fauna/fauna.json` at the repository root) of vanilla's mobs standing in for the real
//! animals of each place and SRTG's own. In the game they replace vanilla's
//! spawns by biome for everything but monsters, bats and glow squid (see the mod's `Fauna`).

use std::sync::OnceLock;

use serde::{Deserialize, Serialize};

/// An animal of the catalogue.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Animal {
    /// Its id, which biomes' fauna lists name it by. No two animals share one.
    pub id: String,
    /// What people call it.
    pub name: String,
    /// The entity the game spawns for it (`minecraft:wolf`, `terraintool:red_deer`).
    pub entity: String,
    /// Its spawn category, as vanilla names them: `creature`, `water_creature`,
    /// `water_ambient` and so on.
    pub category: String,
    /// How many spawn together, at least and at most.
    pub group: [u32; 2],
    /// `vanilla`, `new` (the mod's own) or `planned` (not in the mod yet: skipped).
    pub status: String,
    /// The real animal's scientific name.
    #[serde(default)]
    pub real: String,
    /// For the mod's own: the vanilla mob whose body it borrows, or its own model's name.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub base: Option<String>,
    /// A remark for people reading the catalogue (which real animals it stands for, how the
    /// game varies its coat): the generator makes no use of it.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub note: Option<String>,
}

/// An animal in a biome's fauna, by its catalogue id, and how often it spawns against the
/// others of its category.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct FaunaChoice {
    /// The animal's catalogue id (`Animal::id`).
    pub animal: String,
    /// Its spawn weight against the biome's other animals of its category: rounded to a whole
    /// number, at least 1. 0 or less leaves it out.
    pub weight: f32,
    /// Spawns on any firm ground in daylight when the world generates, whatever its own spawn
    /// rules ask (an animal a player chose for a continent it isn't native to: horses on the
    /// Arctic's snow).
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub anywhere: bool,
}

impl Default for FaunaChoice {
    fn default() -> Self {
        Self { animal: String::new(), weight: 1.0, anywhere: false }
    }
}

/// The built-in animals (`fauna/fauna.json` at the repository root).
pub fn builtin_animals() -> &'static [Animal] {
    static ALL: OnceLock<Vec<Animal>> = OnceLock::new();
    ALL.get_or_init(|| serde_json::from_str(include_str!("../../../fauna/fauna.json")).expect("fauna/fauna.json"))
}

/// A spawn entry of a biome's fauna: what the game needs.
#[derive(Clone, Debug, PartialEq, Serialize)]
pub struct Spawn {
    /// The entity the game spawns (`Animal::entity`).
    pub entity: String,
    /// Its spawn category, as vanilla names them (`Animal::category`).
    pub category: String,
    /// How often it spawns against the biome's others of its category: a whole number, 1 or more.
    pub weight: u32,
    /// The fewest that spawn together.
    pub min: u32,
    /// The most that spawn together, never under `min`.
    pub max: u32,
    /// Whether it spawns on any firm ground in daylight when the world generates
    /// (`FaunaChoice::anywhere`).
    pub anywhere: bool,
}

/// A biome's fauna as spawn entries: its choices that the catalogue knows and the mod has
/// (planned ones are left out), weights rounded to whole numbers (at least 1).
pub fn spawns(fauna: &[FaunaChoice]) -> Vec<Spawn> {
    let animals = builtin_animals();
    fauna
        .iter()
        .filter(|c| c.weight > 0.0)
        .filter_map(|c| {
            let a = animals.iter().find(|a| a.id == c.animal && a.status != "planned")?;
            Some(Spawn {
                entity: a.entity.clone(),
                category: a.category.clone(),
                weight: c.weight.round().max(1.0) as u32,
                min: a.group[0],
                max: a.group[1].max(a.group[0]),
                anywhere: c.anywhere,
            })
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Every built-in biome's fauna names animals of the catalogue, and the catalogue's ids are
    /// unique.
    #[test]
    fn built_in_fauna_names_catalogue_animals() {
        let animals = builtin_animals();
        let mut ids: Vec<&str> = animals.iter().map(|a| a.id.as_str()).collect();
        ids.sort();
        ids.dedup();
        assert_eq!(ids.len(), animals.len(), "duplicate animal ids");
        for b in crate::builtin_biomes() {
            for c in &b.biome.fauna {
                assert!(animals.iter().any(|a| a.id == c.animal), "{}: no animal {}", b.biome.name, c.animal);
            }
        }
    }
}
