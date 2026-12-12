//! Terrain generation shared by the tuner and the Minecraft mod.
//!
//! Pipeline:
//! * [`Continent::build`] lays out one ocean-bounded continent and its biome regions,
//!   simulates every region from its own biome, and works out the rivers and lakes.
//! * [`generate_area`] turns any rectangle of it into finished block columns.
//!
//! Both are deterministic: the same settings always give the same blocks, in any order.

// Everything public says what it is: one without a doc comment is a warning.
#![warn(missing_docs)]

pub mod area;
mod canyon;
pub mod continent;
mod detail;
pub mod fauna;
pub mod flora;
mod glacier;
pub mod grid;
mod lakes;
mod landforms;
pub mod layout;
pub mod noise;
pub mod params;
mod plateau;
pub mod presets;
pub mod recipe;
mod region;
pub mod spacing;
pub mod world;

pub use area::{generate_area, generate_area_strided, Area, AreaStats, Material, MATERIAL_COLOURS, MATERIAL_NAMES};
pub use canyon::{band, BANDS, BAND_NAMES};
pub use continent::{BiomeShare, Continent, ContinentStats, RegionStats};
pub use params::{
    continent_key, Biome, BiomeInputs, CanyonRules, CaveRules, ChalkRules, ContinentRules, DuneRules, EngineConstants,
    FjordRules, KeysRules, LagoonRules, Landform, ParamSpec, PeatRules, PlacementRules, PlateauRules, Region,
    SavannaRules, Settings, StageSpec, Stages, WaterRules, WorldSettings,
};
pub use presets::{builtin, builtin_biomes, default_palette, BuiltinBiome};
pub use recipe::{ContinentRecipe, Example};
pub use region::RegionCache;
pub use world::{preview, Placed, Preview, Travel, World, WorldRules};

/// Stored in saved presets so we can tell which engine produced them.
pub const ENGINE_VERSION: &str = env!("CARGO_PKG_VERSION");
