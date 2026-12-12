//! L4: flora. Ground plants are in `ground`. Tree species are recipes like biomes: a form
//! ([`TreeForm`]: broadleaf, conifer, cactus, palm or mangrove), a bark, a foliage and a shape,
//! grown procedurally (see `grow`). Each biome lists the species of its
//! forests and how dense they are; trees are planted on suitable ground by those rules.
//!
//! Trees are made of SRTG's blocks: `terraintool:<wood>_branch` (2–14 px thick,
//! connecting in six directions), vanilla `<wood>_log` where a trunk is thicker than a block
//! is wide, and `terraintool:<leaf>_foliage`.
//!
//! Growing a tree takes milliseconds, so each species keeps a library of grown variants in
//! size classes ([`SIZES`]), and planting picks one (and a rotation) per tree by hash. Everything is
//! a pure function of the settings and position, so trees line up across chunks.

mod ground;
mod grow;
mod vanilla;

use std::collections::HashMap;
use std::sync::{Arc, Mutex, OnceLock};

use rayon::prelude::*;
use serde::{Deserialize, Serialize};

pub use ground::{
    builtin_plants, ground_cover, ground_cover_within, needle_floor, GroundPlant, GroundRules, Plant, PlantChoice,
    PlantForm, GROUND_MARGIN,
};
pub use grow::TreeModel;
pub use vanilla::{VBlock, VanillaTrees};

use crate::area::{Area, Material};
use crate::continent::Continent;
use crate::noise::{hash, hash01, smoothstep, Simplex};
use crate::params::{params, Biome, ParamSpec, Settings};

params! {
    /// The shape of one tree species, for a mature tree. Each tree varies around it.
    pub struct TreeShape in "tree" {
        height_m: "Height", "Size", [1.0, 80.0, 0.5], 18.0, "m",
            "Typical height of a grown tree";
        height_var: "Height variety", "Size", [0.0, 0.6, 0.01], 0.2, "frac",
            "How much heights vary from tree to tree";
        trunk_cm: "Trunk diameter", "Size", [4.0, 300.0, 1.0], 45.0, "cm",
            "At the base. A block is a metre, so 50 cm is an 8-pixel branch block; over a metre is a full log";
        crown_base: "Crown base", "Crown", [0.0, 0.95, 0.01], 0.35, "frac",
            "How high the crown starts, as a share of the tree's height. Forest trees shed their low branches";
        crown_width: "Crown width", "Crown", [0.05, 2.0, 0.01], 0.6, "×",
            "Crown diameter relative to the tree's height";
        widest: "Widest point", "Crown", [0.0, 1.0, 0.01], 0.45, "frac",
            "Where the crown is widest: 0 at its base (a spire), half-way (an egg), near the top (an umbrella)";
        upturn: "Reach for light", "Branches", [0.0, 1.0, 0.01], 0.3, "frac",
            "How strongly branches bend upward toward their tips";
        gnarl: "Gnarl", "Branches", [0.0, 1.0, 0.01], 0.3, "frac",
            "Kinks, lean and irregularity";
        leaf_density: "Leaf density", "Leaves", [0.05, 1.0, 0.01], 0.6, "frac",
            "How full the foliage clumps are. Lower shows more branches through the crown";
        leaf_size: "Leaf clumps", "Leaves", [0.5, 4.0, 0.1], 1.4, "m",
            "Radius of the foliage around each twig";
        whorl_m: "Whorl spacing", "Conifer", [0.2, 4.0, 0.05], 0.7, "m",
            "Conifers: height between the rings of branches";
        droop: "Branch droop", "Conifer", [-40.0, 60.0, 1.0], 10.0, "°",
            "Conifers: how far branches fall below horizontal before their tips turn up";
        dead_branches: "Dead branches", "Conifer", [0.0, 1.0, 0.01], 0.0, "frac",
            "Conifers: bare branch stubs left on the trunk below the living crown, where shade killed the lower branches";
        clumping: "Clumping", "Leaves", [0.0, 1.0, 0.01], 0.35, "frac",
            "Broad-leaved trees: how much the crown gathers into separate clumps with sky between them";
        wet: "Wet ground", "Climate", [0.0, 1.0, 0.01], 0.0, "frac",
            "How much it needs wet ground: at 1 it grows only by water or on bog (willows)";
        water_m: "Standing water", "Climate", [0.0, 3.0, 0.1], 0.0, "m",
            "How deep the water it can stand in: mangroves root in the shallows on their prop roots. 0: dry ground only";
        cold_c: "Cold limit", "Climate", [-20.0, 25.0, 0.5], 0.0, "°C",
            "Mean temperature below which it can't grow; trees shrink as it gets close";
        warm_c: "Warm limit", "Climate", [0.0, 40.0, 0.5], 30.0, "°C",
            "Mean temperature above which it can't grow";
    }
}

params! {
    /// How a biome's trees are spread.
    pub struct FloraRules in "flora" {
        cover: "Tree cover", "Forest", [0.0, 1.0, 0.01], 0.0, "frac",
            "Share of suitable ground under trees. Rock, water, scree, snow and steep slopes stay bare";
        spacing_m: "Tree spacing", "Forest", [2.0, 60.0, 0.5], 7.0, "m",
            "Distance between neighbouring trunks where the forest is closed";
        clearings: "Clearings", "Forest", [0.0, 1.0, 0.01], 0.2, "frac",
            "Share of the land left as glades and open patches, each up to a few hundred metres across, the forest thinning at their edges";
        size: "Tree size", "Forest", [0.3, 2.0, 0.05], 1.0, "×",
            "Scales every tree's height and crown";
        // The tree height curve (see `height_at`): how tall trees grow, as a share of Tree
        // size, at six heights spread evenly from the region's lowest land to its highest.
        height_0: "Height on the lowest land", "Height by altitude", [0.0, 1.5, 0.01], 1.0, "frac",
            "How tall trees grow on this region's lowest land, as a share of Tree size";
        height_20: "Height a fifth of the way up", "Height by altitude", [0.0, 1.5, 0.01], 1.0, "frac",
            "How tall trees grow a fifth of the way from this region's lowest land to its highest";
        height_40: "Height two fifths up", "Height by altitude", [0.0, 1.5, 0.01], 1.0, "frac",
            "How tall trees grow two fifths of the way from this region's lowest land to its highest";
        height_60: "Height three fifths up", "Height by altitude", [0.0, 1.5, 0.01], 1.0, "frac",
            "How tall trees grow three fifths of the way from this region's lowest land to its highest";
        height_80: "Height four fifths up", "Height by altitude", [0.0, 1.5, 0.01], 1.0, "frac",
            "How tall trees grow four fifths of the way from this region's lowest land to its highest";
        height_100: "Height on the highest land", "Height by altitude", [0.0, 1.5, 0.01], 1.0, "frac",
            "How tall trees grow on this region's highest land. Below a quarter, trees thin out as well as shrink, and at 0 none grow";
    }
}

/// Broadleaf trees grow by space colonisation; conifers in whorls; columnar cacti (saguaros)
/// as a trunk with arms.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum TreeForm {
    /// A spreading crown of forking limbs, grown by space colonisation.
    #[default]
    Broadleaf,
    /// A straight tapering trunk with whorls of branches, shorter toward the top.
    Conifer,
    /// A columnar cactus (a saguaro): a ribbed trunk, with arms once it is tall enough.
    Cactus,
    /// A bare trunk, leaning and curving up, with a crown of arching fronds.
    Palm,
    /// A rounded crown on prop roots, standing in the shallows.
    Mangrove,
}

/// Bark: the mod's branch blocks and the vanilla log for each. Mangrove and jungle came with
/// the mod's 0.7.
pub const WOODS: [&str; 10] =
    ["oak", "spruce", "birch", "dark_oak", "acacia", "poplar", "cherry", "pale_oak", "mangrove", "jungle"];

/// Foliage blocks. Spruce and fir are sprays with a facing ([`NEEDLE_SPRAYS`]); the rest
/// have none. Those from "maple" on came with the mod's 0.4; mangrove with its 0.7; the palms'
/// fronds and fans, and larch, with its 0.8.
pub const LEAVES: [&str; 24] = [
    "oak",
    "birch",
    "dark_oak",
    "acacia",
    "jungle",
    "cherry",
    "azalea",
    "pale_oak",
    "orange_poplar",
    "red_poplar",
    "yellow_poplar",
    "spruce",
    "pine",
    "maple",
    "beech",
    "aspen",
    "hawthorn",
    "juniper",
    "willow",
    "fir",
    "mangrove",
    "palm",
    "fan_palm",
    "larch",
];

/// Foliage whose blocks face out from the trunk: conifer sprays, and palm fronds and fans
/// (out from the crown).
pub const NEEDLE_SPRAYS: [&str; 5] = ["spruce", "fir", "palm", "fan_palm", "larch"];

/// Foliage with a tone (a per-tree shade): the mod's own, not the vanilla-textured ones.
pub const TONED: [&str; 17] = [
    "oak", "birch", "dark_oak", "acacia", "spruce", "pine", "maple", "beech", "aspen", "hawthorn", "juniper", "willow",
    "fir", "palm", "fan_palm", "mangrove", "larch",
];

/// One voxel of a tree.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Voxel {
    /// A branch block: diameter in pixels (2..=14, even), the faces it connects through (bit
    /// per direction: north, east, south, west, up, down) and the edges it connects across
    /// diagonally (bit per [`DIAGONALS`] entry; one, or two opposite ones).
    Wood {
        /// Its diameter in pixels: 2 to 14, even.
        thickness: u8,
        /// The faces it connects through: a bit each for north, east, south, west, up, down.
        conn: u8,
        /// The edges it connects across diagonally: a bit per [`DIAGONALS`] entry.
        diag: u16,
    },
    /// A full log, standing upright.
    Log,
    /// Foliage: how many steps through foliage it is from the nearest wood (1–7, 7 meaning
    /// 7 or more; Minecraft leaves decay when that reaches 7), and which way is out from the
    /// trunk (0–3 north, east, south, west; 4 up, over the trunk), for conifer sprays.
    Leaves {
        /// Steps through foliage from the nearest wood: 1 to 7, 7 meaning 7 or more.
        distance: u8,
        /// Which way is out from the trunk: 0 to 3 north, east, south, west; 4 up.
        facing: u8,
    },
    /// A saguaro block (the mod's `terraintool:saguaro`): the faces it connects through (as
    /// for wood), and whether it is an arm (thinner than the trunk).
    Cactus {
        /// The faces it connects through: a bit each for north, east, south, west, up, down.
        conn: u8,
        /// Whether it is an arm, thinner than the trunk.
        thin: bool,
    },
}

/// The twelve diagonal neighbours across a block's edges, in the order of the mod's
/// `Diagonal` half arms: north-up, north-down, south-up, south-down, east-up, east-down,
/// west-up, west-down, north-east, north-west, south-east, south-west.
pub const DIAGONALS: [[i32; 3]; 12] = [
    [0, 1, -1],
    [0, -1, -1],
    [0, 1, 1],
    [0, -1, 1],
    [1, 1, 0],
    [1, -1, 0],
    [-1, 1, 0],
    [-1, -1, 0],
    [1, 0, -1],
    [-1, 0, -1],
    [1, 0, 1],
    [-1, 0, 1],
];

/// Whether a block can hold these diagonal links: none, one, or two opposite ones (a rod).
pub fn diagonal_fits(mask: u16) -> bool {
    match mask.count_ones() {
        0 | 1 => true,
        2 => {
            let (i, j) = (mask.trailing_zeros() as usize, 15 - mask.leading_zeros() as usize);
            let (a, b) = (DIAGONALS[i], DIAGONALS[j]);
            a[0] == -b[0] && a[1] == -b[1] && a[2] == -b[2]
        }
        _ => false,
    }
}

/// A tree species.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Species {
    /// Its id, which biomes' forests name it by. One of the settings' own species with a
    /// built-in's id replaces that built-in.
    pub id: String,
    /// What people call it.
    pub name: String,
    /// The way it grows, which decides the kind of skeleton it gets.
    pub form: TreeForm,
    /// One of [`WOODS`].
    pub wood: String,
    /// One of [`LEAVES`].
    pub leaf: String,
    /// A mature tree's size and proportions, and the climate and ground it grows in.
    pub shape: TreeShape,
    /// Pods it hangs on its trunk, if any: "cocoa".
    #[serde(skip_serializing_if = "String::is_empty")]
    pub pods: String,
}

impl Default for Species {
    fn default() -> Self {
        Self {
            id: "tree".into(),
            name: "Tree".into(),
            form: TreeForm::Broadleaf,
            wood: "oak".into(),
            leaf: "oak".into(),
            shape: TreeShape::default(),
            pods: String::new(),
        }
    }
}

/// A species in a biome's forests, and its share of the trees.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct TreeChoice {
    /// The species' id (`Species::id`). One that names no species is passed over.
    pub species: String,
    /// How often it is picked against the biome's other species, before climate and ground are
    /// weighed in. Shares need not add up to 1.
    pub share: f32,
}

impl Default for TreeChoice {
    fn default() -> Self {
        Self { species: String::new(), share: 1.0 }
    }
}

/// The built-in species (`trees/species.json` at the repository root).
pub fn builtin_species() -> Vec<Species> {
    static ALL: OnceLock<Vec<Species>> = OnceLock::new();
    ALL.get_or_init(|| {
        serde_json::from_str(include_str!("../../../../trees/species.json")).expect("trees/species.json")
    })
    .clone()
}

/// The species `s` plants: the built-in ones, with the settings' own species replacing those
/// with the same id and added after them.
pub fn species_for(s: &Settings) -> Vec<Species> {
    let mut all = builtin_species();
    for sp in &s.species {
        match all.iter_mut().find(|b| b.id == sp.id) {
            Some(b) => *b = sp.clone(),
            None => all.push(sp.clone()),
        }
    }
    all
}

/// Size classes every species is grown in: young, half-grown and mature first (the classes
/// a forest of full-height trees uses), then smaller and bigger ones for trees the height
/// curve shrinks or raises (see [`height_at`]). Each class is grown only once a tree needs it.
pub const SIZES: [f32; 11] = [0.45, 0.7, 1.0, 0.12, 0.2, 0.3, 0.58, 0.85, 1.15, 1.3, 1.5];
/// Variants per size class.
pub const VARIANTS: usize = 8;

/// Grown variants of one size class of a species, keyed by everything that shapes them.
type Library = Vec<Arc<TreeModel>>;
/// Grown trees of a species in size class `class`: forest-grown, or `open`-grown (in
/// clearings, at forest edges and standing alone: lower, wider crowns on shorter trunks, as
/// field trees grow).
fn library(sp: &Species, size: f32, mpb: f32, open: bool, class: usize) -> Arc<Library> {
    static CACHE: OnceLock<Mutex<HashMap<String, Arc<Library>>>> = OnceLock::new();
    let key = format!(
        "{}|{}|{}|{}|{}|{}|{}",
        sp.id,
        serde_json::to_string(&sp.shape).unwrap_or_default(),
        serde_json::to_string(&sp.form).unwrap_or_default(),
        size,
        mpb,
        open,
        class
    );
    let cache = CACHE.get_or_init(Default::default);
    if let Some(l) = cache.lock().unwrap_or_else(|p| p.into_inner()).get(&key) {
        return l.clone();
    }
    let lib: Library =
        (0..VARIANTS).into_par_iter().map(|v| Arc::new(grow_variant(sp, size, mpb, open, class, v))).collect();
    let lib = Arc::new(lib);
    let mut c = cache.lock().unwrap_or_else(|p| p.into_inner());
    if c.len() > 512 {
        c.clear();
    }
    c.insert(key, lib.clone());
    lib
}

/// The clearing noise's level below which a share `share` of the land lies: measured once on
/// a fixed grid (the same for every area, so clearings meet across areas and chunks).
fn clearing_level(noise: &Simplex, share: f32) -> f32 {
    const N: usize = 96;
    let mut v: Vec<f32> = (0..N * N).map(|i| noise.fbm((i % N) as f64 * 0.37, (i / N) as f64 * 0.37, 3)).collect();
    v.sort_by(f32::total_cmp);
    v[((share.clamp(0.0, 1.0) * (v.len() - 1) as f32).round() as usize).min(v.len() - 1)]
}

/// How much of the forest stands at noise value `n` (1 in the forest, 0 in a clearing) when
/// `level` is [`clearing_level`] for the biome's share of clearings: the forest thins across a
/// band at each clearing's edge, so about that share of the land is open.
fn forest_at(n: f32, level: f32, share: f32) -> f32 {
    if share <= 0.0 {
        return 1.0;
    }
    if share >= 1.0 {
        return 0.0;
    }
    smoothstep(level - 0.07, level + 0.07, n)
}

/// The tree height curve's six points, lowest land first.
fn height_points(f: &FloraRules) -> [f32; 6] {
    [f.height_0, f.height_20, f.height_40, f.height_60, f.height_80, f.height_100].map(|h| h.max(0.0))
}

/// How tall trees grow (a share of Tree size) at `u` of the way from a region's lowest land
/// (0) to its highest (1): a smooth curve through the six points of `f` that never overshoots
/// them (monotone cubic interpolation, Fritsch and Carlson 1980). The tuner draws the same.
pub fn height_at(f: &FloraRules, u: f32) -> f32 {
    let y = height_points(f);
    let h = 0.2f32;
    let d: Vec<f32> = (0..5).map(|k| (y[k + 1] - y[k]) / h).collect();
    let mut m = [0.0f32; 6];
    m[0] = d[0];
    m[5] = d[4];
    for k in 1..5 {
        m[k] = if d[k - 1] * d[k] <= 0.0 { 0.0 } else { 0.5 * (d[k - 1] + d[k]) };
    }
    for k in 0..5 {
        if d[k] == 0.0 {
            m[k] = 0.0;
            m[k + 1] = 0.0;
        } else {
            let (a, b) = (m[k] / d[k], m[k + 1] / d[k]);
            let s = a * a + b * b;
            if s > 9.0 {
                let t = 3.0 / s.sqrt();
                m[k] = t * a * d[k];
                m[k + 1] = t * b * d[k];
            }
        }
    }
    let u = u.clamp(0.0, 1.0);
    let k = ((u / h) as usize).min(4);
    let t = (u - k as f32 * h) / h;
    let (t2, t3) = (t * t, t * t * t);
    let v = (2.0 * t3 - 3.0 * t2 + 1.0) * y[k]
        + (t3 - 2.0 * t2 + t) * h * m[k]
        + (-2.0 * t3 + 3.0 * t2) * y[k + 1]
        + (t3 - t2) * h * m[k + 1];
    v.max(0.0)
}

/// Whether a biome's height curve is flat at 100%, when trees grow exactly as without it.
fn full_height(f: &FloraRules) -> bool {
    height_points(f).iter().all(|&h| h == 1.0)
}

/// How much of the forest the height curve lets stand where it says `h`: all of it down to a
/// quarter of full height, then thinning, none at 0, so the forest gives out where the
/// curve does rather than ending in a carpet of tiny trees.
fn height_presence(h: f32) -> f32 {
    smoothstep(0.0, 0.25, h)
}

/// Each region's land, lowest to highest (Y), from the continent: the 0.5th and 99.5th
/// percentiles of its land cells, so a lone spike doesn't stretch it. The tree height curve
/// runs across it.
pub fn land_bands(c: &Continent) -> Vec<(f32, f32)> {
    let mut per: Vec<Vec<f32>> = vec![Vec::new(); c.regions.len()];
    for i in 0..c.height.len() {
        if !c.ocean[i] && c.height[i] > c.sea {
            if let Some(v) = per.get_mut(c.owner[i] as usize) {
                v.push(c.height[i]);
            }
        }
    }
    per.into_iter()
        .map(|mut v| {
            if v.is_empty() {
                return (c.sea, c.sea + 1.0);
            }
            v.sort_by(f32::total_cmp);
            let at = |q: f32| v[((q * (v.len() - 1) as f32).round() as usize).min(v.len() - 1)];
            let low = at(0.005);
            (low, at(0.995).max(low + 1.0))
        })
        .collect()
}

/// Where each biome's forest stands: its clearings and its height curve across its region's
/// land. Trees and fallen logs both follow it.
struct ForestField {
    clearing: Simplex,
    /// Per region: the clearing noise's level for its share of clearings.
    levels: Vec<f32>,
    /// Per region: its land, lowest to highest (empty when every curve is flat).
    bands: Vec<(f32, f32)>,
}

impl ForestField {
    fn new(c: &Continent, s: &Settings, biomes: &[Biome]) -> Self {
        let clearing = Simplex::new(s.seed ^ 0xF10_4A);
        let levels = biomes.iter().map(|b| clearing_level(&clearing, b.flora.clearings)).collect();
        let bands = if biomes.iter().all(|b| full_height(&b.flora)) { Vec::new() } else { land_bands(c) };
        Self { clearing, levels, bands }
    }

    /// The height curve's value for region `k` (biome `f`) on ground at `top`.
    fn height(&self, k: usize, f: &FloraRules, top: f32) -> f32 {
        match self.bands.get(k) {
            Some(&(low, high)) if !full_height(f) => height_at(f, (top - low) / (high - low)),
            _ => 1.0,
        }
    }

    /// How much forest region `k` (biome `f`) has at (x, z), on ground at `top`: 0 in a
    /// clearing or where the height curve gives out, 1 in the forest.
    fn presence(&self, k: usize, f: &FloraRules, x: i32, z: i32, top: f32) -> f32 {
        let open = forest_at(self.clearing.fbm(x as f64 / 90.0, z as f64 / 90.0, 3), self.levels[k], f.clearings);
        open * height_presence(self.height(k, f, top))
    }
}

/// The size class nearest (on a log scale) to `scale` of a mature tree.
fn nearest_class(scale: f32) -> usize {
    let l = scale.max(0.01).ln();
    (0..SIZES.len()).min_by(|&a, &b| (SIZES[a].ln() - l).abs().total_cmp(&(SIZES[b].ln() - l).abs())).unwrap_or(2)
}

/// The size class of a tree grown `grown` of its full size (at most 1) where the height
/// curve says `h`: young, half-grown or mature as ever, then shrunk or raised by `h` to the
/// nearest class. At `h` 1 that's the class itself, so a flat curve plants as before.
fn size_class(grown: f32, h: f32) -> usize {
    let base = [0.5, 0.8].iter().take_while(|&&t| grown >= t).count();
    if h == 1.0 {
        base
    } else {
        nearest_class(SIZES[base] * h)
    }
}

/// Variant `v` of size class `class` (see [`SIZES`]) of a species, exactly as forests of
/// `size` (the biome's tree size) at `mpb` metres per block grow it, forest- or `open`-grown.
pub fn grow_variant(sp: &Species, size: f32, mpb: f32, open: bool, class: usize, v: usize) -> TreeModel {
    let k = SIZES[class.min(SIZES.len() - 1)];
    let mut shape = sp.shape.clone();
    shape.height_m *= k * size;
    shape.trunk_cm *= k.powf(1.3) * size;
    if open {
        shape.height_m *= 0.85;
        shape.trunk_cm *= 1.1;
        shape.crown_base *= 0.45;
        shape.crown_width = (shape.crown_width * 1.3).min(2.0);
        shape.dead_branches *= 0.3;
    }
    let seed =
        hash(sp.id.len() as i32, sp.id.bytes().fold(0i32, |h, b| h.wrapping_mul(31).wrapping_add(b as i32)), 0x7EE5)
            as u64;
    grow::grow(sp.form, &shape, 1.0 / mpb.max(0.05), seed ^ ((class * VARIANTS + v) as u64 * 0x9E37_79B9) ^ open as u64)
}

/// One tree of a species, for previews: `variant` picks the seed.
pub fn grow_one(sp: &Species, mpb: f32, variant: u64) -> TreeModel {
    grow::grow(sp.form, &sp.shape, 1.0 / mpb, variant.wrapping_mul(0x9E37_79B9) ^ 0x7EE5)
}

/// One tree standing in the world.
#[derive(Clone, Debug)]
pub struct PlacedTree {
    /// Where the trunk meets the ground: the first block above the surface.
    pub x: i32,
    /// That block's y: the ground's top there, rounded up.
    pub y: i32,
    /// That block's z.
    pub z: i32,
    /// Its bark, one of [`WOODS`]: its species', or pale oak for a tree standing dead.
    pub wood: &'static str,
    /// Its foliage, one of [`LEAVES`].
    pub leaf: &'static str,
    /// Its grown shape, voxels counted from the trunk's foot, before it is mirrored and turned.
    pub model: Arc<TreeModel>,
    /// Quarter turns, and whether the model is mirrored.
    pub turns: u8,
    /// Whether the model is mirrored east for west, before it is turned.
    pub mirror: bool,
    /// The tree's foliage tone (0–3), so neighbours differ a little in colour.
    pub tone: u8,
    /// Whether it hangs cocoa pods on its trunk (a living cacao).
    pub cocoa: bool,
}

impl PlacedTree {
    /// The tree in vanilla blocks (`style`'s way) in world coordinates, turned to match.
    pub fn vanilla_voxels(&self, style: VanillaTrees) -> Vec<([i32; 3], VBlock)> {
        self.model
            .vanilla(style)
            .iter()
            .map(|&(p, b)| {
                let (mut dx, dz) = (p[0] as i32, p[2] as i32);
                if self.mirror {
                    dx = -dx;
                }
                let (rx, rz) = match self.turns % 4 {
                    0 => (dx, dz),
                    1 => (-dz, dx),
                    2 => (-dx, -dz),
                    _ => (dz, -dx),
                };
                ([self.x + rx, self.y + p[1] as i32, self.z + rz], vanilla::turn(b, self.turns, self.mirror))
            })
            .collect()
    }

    /// The tree's voxels in world coordinates, with connections turned to match.
    pub fn voxels(&self) -> impl Iterator<Item = ([i32; 3], Voxel)> + '_ {
        self.model.voxels.iter().map(move |&(p, v)| {
            let (mut dx, dz) = (p[0] as i32, p[2] as i32);
            if self.mirror {
                dx = -dx;
            }
            let (rx, rz) = match self.turns % 4 {
                0 => (dx, dz),
                1 => (-dz, dx),
                2 => (-dx, -dz),
                _ => (dz, -dx),
            };
            let v = match v {
                Voxel::Wood { thickness, conn, diag } => Voxel::Wood {
                    thickness,
                    conn: turn_conn(conn, self.turns, self.mirror),
                    diag: turn_diagonals(diag, self.turns, self.mirror),
                },
                Voxel::Leaves { distance, facing } => {
                    Voxel::Leaves { distance, facing: turn_facing(facing, self.turns, self.mirror) }
                }
                Voxel::Cactus { conn, thin } => Voxel::Cactus { conn: turn_conn(conn, self.turns, self.mirror), thin },
                other => other,
            };
            ([self.x + rx, self.y + p[1] as i32, self.z + rz], v)
        })
    }
}

/// Rotates connection bits (north, east, south, west, up, down) to match a turned tree.
fn turn_conn(conn: u8, turns: u8, mirror: bool) -> u8 {
    let mut c = conn;
    if mirror {
        // Mirroring x swaps east and west.
        let (e, w) = ((c >> 1) & 1, (c >> 3) & 1);
        c = (c & !0b1010) | (w << 1) | (e << 3);
    }
    for _ in 0..turns % 4 {
        // A quarter turn (x, z) → (−z, x) takes north to east, east to south, and so on.
        let h = c & 0b1111;
        c = (c & !0b1111) | ((h << 1) & 0b1111) | (h >> 3);
    }
    c
}

/// Turns diagonal links (bits of [`DIAGONALS`]) as a placed tree is turned and mirrored.
fn turn_diagonals(mask: u16, turns: u8, mirror: bool) -> u16 {
    let mut out = 0;
    for (i, d) in DIAGONALS.iter().enumerate().filter(|(i, _)| mask >> i & 1 == 1) {
        let (mut x, mut z) = (d[0], d[2]);
        if mirror {
            x = -x;
        }
        for _ in 0..turns % 4 {
            (x, z) = (-z, x);
        }
        let k = DIAGONALS.iter().position(|e| *e == [x, d[1], z]).unwrap_or(i);
        out |= 1 << k;
    }
    out
}

/// Turns a foliage facing (0–3 north, east, south, west; 4 up) with its tree.
fn turn_facing(facing: u8, turns: u8, mirror: bool) -> u8 {
    if facing >= 4 {
        return facing;
    }
    let f = if mirror && facing % 2 == 1 { 4 - facing } else { facing };
    (f + turns) % 4
}

/// Which grounds a tree can root in.
fn rootable(m: Material) -> f32 {
    match m {
        Material::Grass | Material::Downs | Material::Moor | Material::CoarseDirt => 1.0,
        Material::Marsh => 0.6,
        Material::Sand | Material::RedSand => 0.25,
        _ => 0.0,
    }
}

/// Whether a species can stand where the water is `depth` blocks deep (0 on dry ground), or
/// on `mud` (only those that stand in water: mangroves on a mudbank).
fn stands_in(sp: &Species, depth: f32, mud: bool, mpb: f32) -> f32 {
    let wades = sp.shape.water_m > 0.0;
    if depth > 0.0 {
        (depth <= sp.shape.water_m / mpb) as u8 as f32
    } else if mud {
        wades as u8 as f32
    } else {
        1.0
    }
}

/// How well a species grows at a mean temperature: none past its limits, stunted near them.
fn climate_fit(sh: &TreeShape, t: f32) -> f32 {
    smoothstep(sh.cold_c, sh.cold_c + 2.5, t) * (1.0 - smoothstep(sh.warm_c - 2.5, sh.warm_c, t))
}

/// The trees whose trunks stand on `area`. To get every tree reaching into a rectangle,
/// generate the area a tree's reach larger on every side ([`MAX_REACH`]). Biomes come from
/// the continent's regions as `s` has them now.
pub fn plant(c: &Continent, s: &Settings, area: &Area) -> Vec<PlacedTree> {
    let mpb = s.world.meters_per_block.max(0.05);
    let biomes: Vec<Biome> = c.region_biomes(s);
    let species = species_for(s);
    let by_id: HashMap<&str, &Species> = species.iter().map(|sp| (sp.id.as_str(), sp)).collect();
    let field = ForestField::new(c, s, &biomes);
    let (x0, z0) = (area.x0, area.z0);
    let (x1, z1) = (x0 + area.w as i32, z0 + area.h as i32);
    let mut out = Vec::new();
    // How wet the ground is: 1 at the water's edge and on mire, fading over 8 blocks.
    let wet = wetness(area, 8);
    for (k, b) in biomes.iter().enumerate() {
        let f = &b.flora;
        if f.cover <= 0.0 || b.trees.is_empty() {
            continue;
        }
        let choices: Vec<(&Species, f32)> =
            b.trees.iter().filter_map(|t| by_id.get(t.species.as_str()).map(|sp| (*sp, t.share))).collect();
        if choices.is_empty() {
            continue;
        }
        // How deep a water this forest's trees can stand in (mangroves), in blocks.
        let wades = choices.iter().map(|(sp, _)| sp.shape.water_m / mpb).fold(0.0f32, f32::max);
        // Grown trees by species, open-grown or not, and size class, fetched as needed.
        let mut libs: HashMap<(usize, bool, usize), Arc<Library>> = HashMap::new();
        let g = (f.spacing_m / mpb).max(2.0);
        let seed = hash(k as i32, c.regions[k].id as i32, s.seed ^ 0xF10_0001);
        let (i0, i1) = ((x0 as f32 / g).floor() as i32, ((x1 as f32) / g).ceil() as i32);
        let (j0, j1) = ((z0 as f32 / g).floor() as i32, ((z1 as f32) / g).ceil() as i32);
        for j in j0..=j1 {
            for i in i0..=i1 {
                let u = |n: i32| hash01(i * 3 + n, j, seed);
                let (x, z) = (((i as f32 + 0.15 + 0.7 * u(0)) * g) as i32, ((j as f32 + 0.15 + 0.7 * u(1)) * g) as i32);
                if x < x0 + 1 || z < z0 + 1 || x >= x1 - 1 || z >= z1 - 1 {
                    continue;
                }
                // Each region's forest grows only in that region, thinning across its border.
                let blend = c.layout.blend(x as f32 + 0.5, z as f32 + 0.5);
                if blend.main() != k {
                    continue;
                }
                let idx = (z - z0) as usize * area.w + (x - x0) as usize;
                // In water only trees that stand in it, and only as deep as they can.
                let depth = if area.water[idx].is_finite() { area.water[idx] - area.top[idx] } else { 0.0 };
                if depth > 0.0 && depth > wades {
                    continue;
                }
                let top = area.top[idx];
                // Steep or broken ground stays bare.
                let slope = [idx - 1, idx + 1, idx - area.w, idx + area.w]
                    .iter()
                    .map(|&n| (area.top[n] - top).abs())
                    .fold(0.0f32, f32::max);
                if slope > 1.6 {
                    continue;
                }
                // How much forest stands here: 0 in a clearing or where the height curve gives
                // out, thinning toward their edges.
                let forest = field.presence(k, f, x, z, top);
                let mud = area.mat[idx] == Material::Mud as u8 && depth <= 0.0;
                let ground =
                    if depth > 0.0 || (mud && wades > 0.0) { 1.0 } else { rootable(Material::from_u8(area.mat[idx])) };
                if u(2) > f.cover * forest * ground * blend.of(k).min(1.0) * 1.15 {
                    continue;
                }
                // The species, by share and how well each suits the temperature here.
                let temp = area.climate[2 * idx] as f32 - 64.0;
                // Wet-ground trees (willows) only near water or on bog; in water, only those
                // that stand in it this deep.
                let wetness = wet.get(idx).copied().unwrap_or(0.0);
                let weights: Vec<f32> = choices
                    .iter()
                    .map(|(sp, share)| {
                        share
                            * climate_fit(&sp.shape, temp)
                            * (1.0 - sp.shape.wet + sp.shape.wet * wetness)
                            * stands_in(sp, depth, mud, mpb)
                    })
                    .collect();
                let total: f32 = weights.iter().sum();
                if total <= 0.0 {
                    continue;
                }
                let mut r = u(3) * total;
                let mut pick = 0;
                for (n, w) in weights.iter().enumerate() {
                    if r < *w {
                        pick = n;
                        break;
                    }
                    r -= w;
                }
                let (sp, _) = choices[pick];
                // Smaller toward the edge of its climate, and some young trees everywhere; then
                // as tall as the height curve has trees at this height.
                let fit = climate_fit(&sp.shape, temp);
                let grown = (fit * (0.6 + 0.6 * u(4))).min(1.0);
                let class = size_class(grown, field.height(k, f, top));
                // Trees in clearings, at the forest's edge and in sparse woodland grow open.
                let open_grown = f.cover < 0.35 || forest < 0.75 * hash01(i, j, seed ^ 0x09E4) + 0.25;
                let lib = libs
                    .entry((pick, open_grown, class))
                    .or_insert_with(|| library(sp, f.size, mpb, open_grown, class));
                let mut model = lib[(hash(i, j, seed ^ 0x5EED) as usize) % lib.len()].clone();
                // Now and then a grown tree in a forest is dead and standing, more often in
                // wet ground (drowned at a lake's edge or on a bog).
                let conifer = sp.form == TreeForm::Conifer;
                let dead = f.cover >= 0.33
                    && SIZES[class] > 0.5
                    && matches!(sp.form, TreeForm::Broadleaf | TreeForm::Conifer)
                    && u(5) < if conifer { 0.035 } else { 0.02 } + 0.08 * wetness;
                if dead {
                    let keep = if conifer { 0.45 + 0.4 * u(6) } else { 0.65 + 0.35 * u(6) };
                    model = Arc::new(snag(&model, keep, hash(i, j, seed ^ 0x5A6)));
                }
                let h = hash(i, j, seed ^ 0x707);
                out.push(PlacedTree {
                    x,
                    y: top.ceil() as i32,
                    z,
                    // Dead wood weathers grey.
                    wood: if dead {
                        "pale_oak"
                    } else {
                        WOODS.iter().find(|w| **w == sp.wood).copied().unwrap_or("oak")
                    },
                    leaf: LEAVES.iter().find(|l| **l == sp.leaf).copied().unwrap_or("oak"),
                    model,
                    turns: (h & 3) as u8,
                    mirror: (h >> 2) & 1 == 1,
                    tone: ((h >> 3) & 3) as u8,
                    cocoa: !dead && sp.pods == "cocoa",
                });
            }
        }
    }
    out
}

/// What a tree seen from afar is made of: its foliage, its wood and its form.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize)]
pub struct LodKind {
    /// Its foliage, one of [`LEAVES`].
    pub leaf: &'static str,
    /// Its bark, one of [`WOODS`]: pale oak for a tree standing dead.
    pub wood: &'static str,
    /// The way its species grows (broadleaf, conifer, palm and so on).
    pub form: TreeForm,
}

/// A tree seen from afar (see [`plant_lod`]): where it stands and its rough shape, in blocks.
#[derive(Clone, Copy, Debug)]
pub struct LodTree {
    /// Block x of its trunk.
    pub x: i32,
    /// The y its trunk starts at: the ground's top there, rounded up.
    pub y: i32,
    /// Block z of its trunk.
    pub z: i32,
    /// Into the kinds [`plant_lod`] returns.
    pub kind: u16,
    /// How tall it is: at least 1.
    pub height: f32,
    /// How high its crown starts.
    pub crown_base: f32,
    /// How far its crown reaches from the trunk: 0.5 to [`MAX_REACH`].
    pub crown_radius: f32,
    /// Its foliage tone (0 to 3), as the real tree's.
    pub tone: u8,
    /// Standing dead: its trunk only.
    pub dead: bool,
}

/// The trees of `area` as seen from afar, for a view far wider than real blocks can be drawn:
/// the same sites, choices and seeds as [`plant`] (so each stands where the real one will,
/// of the same species and about its size), but read from an area at any stride and without
/// growing a single tree, its shape taken from the species' proportions. Returns the kinds of
/// tree there and the trees.
pub fn plant_lod(c: &Continent, s: &Settings, area: &Area) -> (Vec<LodKind>, Vec<LodTree>) {
    let mpb = s.world.meters_per_block.max(0.05);
    let biomes: Vec<Biome> = c.region_biomes(s);
    let species = species_for(s);
    let by_id: HashMap<&str, &Species> = species.iter().map(|sp| (sp.id.as_str(), sp)).collect();
    let field = ForestField::new(c, s, &biomes);
    let st = area.stride.max(1);
    let (x0, z0) = (area.x0, area.z0);
    let (x1, z1) = (x0 + area.w as i32 * st, z0 + area.h as i32 * st);
    let wet = wetness(area, (8 / st).max(1) as u32);
    let mut kinds: Vec<LodKind> = Vec::new();
    let mut out = Vec::new();
    for (k, b) in biomes.iter().enumerate() {
        let f = &b.flora;
        if f.cover <= 0.0 || b.trees.is_empty() {
            continue;
        }
        let choices: Vec<(&Species, f32)> =
            b.trees.iter().filter_map(|t| by_id.get(t.species.as_str()).map(|sp| (*sp, t.share))).collect();
        if choices.is_empty() {
            continue;
        }
        let wades = choices.iter().map(|(sp, _)| sp.shape.water_m / mpb).fold(0.0f32, f32::max);
        let g = (f.spacing_m / mpb).max(2.0);
        let seed = hash(k as i32, c.regions[k].id as i32, s.seed ^ 0xF10_0001);
        let (i0, i1) = ((x0 as f32 / g).floor() as i32, ((x1 as f32) / g).ceil() as i32);
        let (j0, j1) = ((z0 as f32 / g).floor() as i32, ((z1 as f32) / g).ceil() as i32);
        // Rows in parallel: a far ring's square can hold a whole continent's sites.
        let rows: Vec<Vec<(LodKind, LodTree)>> = (j0..=j1)
            .into_par_iter()
            .map(|j| {
                let mut row = Vec::new();
                for i in i0..=i1 {
                    let u = |n: i32| hash01(i * 3 + n, j, seed);
                    let (x, z) =
                        (((i as f32 + 0.15 + 0.7 * u(0)) * g) as i32, ((j as f32 + 0.15 + 0.7 * u(1)) * g) as i32);
                    if x < x0 + st || z < z0 + st || x >= x1 - st || z >= z1 - st {
                        continue;
                    }
                    let blend = c.layout.blend(x as f32 + 0.5, z as f32 + 0.5);
                    if blend.main() != k {
                        continue;
                    }
                    let idx = ((z - z0) / st) as usize * area.w + ((x - x0) / st) as usize;
                    let depth = if area.water[idx].is_finite() { area.water[idx] - area.top[idx] } else { 0.0 };
                    if depth > 0.0 && depth > wades {
                        continue;
                    }
                    let top = area.top[idx];
                    // As steep as plant's limit, over the stride.
                    let slope = [idx - 1, idx + 1, idx - area.w, idx + area.w]
                        .iter()
                        .map(|&n| (area.top[n] - top).abs())
                        .fold(0.0f32, f32::max);
                    if slope > 1.6 * st as f32 {
                        continue;
                    }
                    let forest = field.presence(k, f, x, z, top);
                    let mud = area.mat[idx] == Material::Mud as u8 && depth <= 0.0;
                    let ground = if depth > 0.0 || (mud && wades > 0.0) {
                        1.0
                    } else {
                        rootable(Material::from_u8(area.mat[idx]))
                    };
                    if u(2) > f.cover * forest * ground * blend.of(k).min(1.0) * 1.15 {
                        continue;
                    }
                    let temp = area.climate[2 * idx] as f32 - 64.0;
                    let wetness = wet.get(idx).copied().unwrap_or(0.0);
                    let weights: Vec<f32> = choices
                        .iter()
                        .map(|(sp, share)| {
                            share
                                * climate_fit(&sp.shape, temp)
                                * (1.0 - sp.shape.wet + sp.shape.wet * wetness)
                                * stands_in(sp, depth, mud, mpb)
                        })
                        .collect();
                    let total: f32 = weights.iter().sum();
                    if total <= 0.0 {
                        continue;
                    }
                    let mut r = u(3) * total;
                    let mut pick = 0;
                    for (n, w) in weights.iter().enumerate() {
                        if r < *w {
                            pick = n;
                            break;
                        }
                        r -= w;
                    }
                    let (sp, _) = choices[pick];
                    let fit = climate_fit(&sp.shape, temp);
                    let grown = (fit * (0.6 + 0.6 * u(4))).min(1.0);
                    let class = size_class(grown, field.height(k, f, top));
                    let open_grown = f.cover < 0.35 || forest < 0.75 * hash01(i, j, seed ^ 0x09E4) + 0.25;
                    let conifer = sp.form == TreeForm::Conifer;
                    let dead = f.cover >= 0.33
                        && SIZES[class] > 0.5
                        && matches!(sp.form, TreeForm::Broadleaf | TreeForm::Conifer)
                        && u(5) < if conifer { 0.035 } else { 0.02 } + 0.08 * wetness;
                    // Its shape from the species, as grow_variant scales it.
                    let height = sp.shape.height_m * SIZES[class] * f.size * if open_grown { 0.85 } else { 1.0 } / mpb;
                    let base = sp.shape.crown_base * if open_grown { 0.45 } else { 1.0 };
                    let width = (sp.shape.crown_width * if open_grown { 1.3 } else { 1.0 }).min(2.0);
                    let h = hash(i, j, seed ^ 0x707);
                    let kind = LodKind {
                        leaf: LEAVES.iter().find(|l| **l == sp.leaf).copied().unwrap_or("oak"),
                        wood: if dead {
                            "pale_oak"
                        } else {
                            WOODS.iter().find(|w| **w == sp.wood).copied().unwrap_or("oak")
                        },
                        form: sp.form,
                    };
                    row.push((
                        kind,
                        LodTree {
                            x,
                            y: top.ceil() as i32,
                            z,
                            kind: 0,
                            height: height.max(1.0),
                            crown_base: base * height,
                            crown_radius: (0.5 * width * height).clamp(0.5, MAX_REACH as f32),
                            tone: ((h >> 3) & 3) as u8,
                            dead,
                        },
                    ));
                }
                row
            })
            .collect();
        for (kind, mut t) in rows.into_iter().flatten() {
            t.kind = match kinds.iter().position(|q| *q == kind) {
                Some(n) => n as u16,
                None => {
                    kinds.push(kind);
                    (kinds.len() - 1) as u16
                }
            };
            out.push(t);
        }
    }
    (kinds, out)
}

/// A dead tree, still standing (a snag): its wood without foliage or twigs, broken off at
/// `keep` of its height. The trunk and limbs at least 0.45 as thick as the trunk's base stay,
/// with stubs of some thinner branches where they left the wood that stays.
fn snag(m: &TreeModel, keep: f32, seed: u32) -> TreeModel {
    const DIRS: [[i16; 3]; 6] = [[0, 0, -1], [1, 0, 0], [0, 0, 1], [-1, 0, 0], [0, 1, 0], [0, -1, 0]];
    let px = |v: &Voxel| match v {
        Voxel::Wood { thickness, .. } => *thickness,
        Voxel::Log => 16,
        _ => 0,
    };
    let wood: HashMap<[i16; 3], Voxel> = m.voxels.iter().filter(|(_, v)| px(v) > 0).map(|(p, v)| (*p, *v)).collect();
    let base = wood.get(&[0, 0, 0]).map_or(8, px);
    let cut = (m.height as f32 * keep).round() as i16;
    let thick = |p: &[i16; 3], v: &Voxel| p[1] <= cut && px(v) as f32 >= 0.45 * base as f32;
    let mut kept: HashMap<[i16; 3], Voxel> = wood.iter().filter(|(p, v)| thick(p, v)).map(|(p, v)| (*p, *v)).collect();
    // Stubs: the first block of some thinner branches leaving what stays.
    let stubs: Vec<([i16; 3], Voxel)> = wood
        .iter()
        .filter(|(p, v)| !thick(p, v) && p[1] <= cut && hash01(p[0] as i32 * 31 + p[2] as i32, p[1] as i32, seed) < 0.4)
        .filter(|(p, v)| match v {
            Voxel::Wood { conn, .. } => (0..6).any(|b| {
                conn >> b & 1 == 1 && kept.contains_key(&[p[0] + DIRS[b][0], p[1] + DIRS[b][1], p[2] + DIRS[b][2]])
            }),
            _ => false,
        })
        .map(|(p, v)| (*p, *v))
        .collect();
    kept.extend(stubs);
    // What stays joined to the trunk's foot.
    let mut joined = std::collections::HashSet::new();
    let mut stack = vec![[0i16, 0, 0]];
    while let Some(p) = stack.pop() {
        if !kept.contains_key(&p) || !joined.insert(p) {
            continue;
        }
        if let Some(Voxel::Wood { conn, diag, .. }) = kept.get(&p) {
            for b in 0..6 {
                if conn >> b & 1 == 1 {
                    stack.push([p[0] + DIRS[b][0], p[1] + DIRS[b][1], p[2] + DIRS[b][2]]);
                }
            }
            for (b, d) in DIAGONALS.iter().enumerate() {
                if diag >> b & 1 == 1 {
                    stack.push([p[0] + d[0] as i16, p[1] + d[1] as i16, p[2] + d[2] as i16]);
                }
            }
        } else {
            // Logs join whatever is around them.
            for d in DIRS {
                stack.push([p[0] + d[0], p[1] + d[1], p[2] + d[2]]);
            }
        }
    }
    let mut voxels: Vec<([i16; 3], Voxel)> = joined
        .iter()
        .map(|p| {
            let v = match kept[p] {
                // Arms only to wood that stays.
                Voxel::Wood { thickness, conn, diag } => {
                    let conn = (0..6)
                        .filter(|&b| {
                            conn >> b & 1 == 1
                                && joined.contains(&[p[0] + DIRS[b][0], p[1] + DIRS[b][1], p[2] + DIRS[b][2]])
                        })
                        .fold(0u8, |c, b| c | 1 << b);
                    let diag = (0..12)
                        .filter(|&b| {
                            diag >> b & 1 == 1
                                && joined.contains(&[
                                    p[0] + DIAGONALS[b][0] as i16,
                                    p[1] + DIAGONALS[b][1] as i16,
                                    p[2] + DIAGONALS[b][2] as i16,
                                ])
                        })
                        .fold(0u16, |d, b| d | 1 << b);
                    Voxel::Wood { thickness, conn, diag }
                }
                v => v,
            };
            (*p, v)
        })
        .collect();
    voxels.sort_by_key(|(p, _)| (p[1], p[2], p[0]));
    let height = voxels.iter().map(|(p, _)| p[1] as i32).max().unwrap_or(0);
    let reach = voxels.iter().map(|(p, _)| (p[0].abs()).max(p[2].abs()) as i32).max().unwrap_or(0);
    TreeModel { voxels, height, reach, vanilla: Default::default() }
}

/// Moss on faces of a block (the mod's wall moss): the cell it grows in and the faces it covers
/// (bits as for wood: north, east, south, west, up, down), toward the trunk or rock beside it.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct WallMoss {
    /// Block x of the cell it grows in.
    pub x: i32,
    /// That cell's y.
    pub y: i32,
    /// That cell's block z.
    pub z: i32,
    /// The faces of the cell it covers: bits 0 to 3, for north, east, south and west.
    pub faces: u8,
}

/// Whether each region's biome is a damp one: moss, ferns or bilberry among its ground plants.
fn damp_regions(biomes: &[Biome]) -> Vec<bool> {
    biomes
        .iter()
        .map(|b| {
            b.plants.iter().any(|p| {
                p.share > 0.0
                    && ["moss_carpet", "sphagnum", "fern", "lady_fern", "large_fern", "ostrich_fern", "bilberry"]
                        .contains(&p.plant.as_str())
            })
        })
        .collect()
}

/// Moss on the sides of trunks and rocks in damp woods: on the lowest three blocks of thick
/// trunks (logs, and branches 12 px or more, so it lies on the bark), and on rock faces a block
/// and a half high or more, up to four blocks above their foot. Most on the shady north side.
pub fn wall_moss(c: &Continent, s: &Settings, area: &Area, trees: &[PlacedTree]) -> Vec<WallMoss> {
    const SIDES: [[i32; 2]; 4] = [[0, -1], [1, 0], [0, 1], [-1, 0]];
    // The chance of moss on a face, by the way it faces (north, east, south, west).
    const FACING: [f32; 4] = [0.6, 0.3, 0.12, 0.3];
    let damp = damp_regions(&c.region_biomes(s));
    let (x0, z0) = (area.x0, area.z0);
    let (x1, z1) = (x0 + area.w as i32, z0 + area.h as i32);
    let at = |x: i32, z: i32| {
        ((x0..x1).contains(&x) && (z0..z1).contains(&z)).then(|| (z - z0) as usize * area.w + (x - x0) as usize)
    };
    let wet_here =
        |x: i32, z: i32| damp.get(c.layout.blend(x as f32 + 0.5, z as f32 + 0.5).main()).copied().unwrap_or(false);
    let seed = s.seed ^ 0x0B05_5000;
    let mut cells: HashMap<(i32, i32, i32), u8> = HashMap::new();
    for t in trees {
        if !wet_here(t.x, t.z) {
            continue;
        }
        let voxels: Vec<([i32; 3], Voxel)> = t.voxels().collect();
        let own: std::collections::HashSet<[i32; 3]> = voxels.iter().map(|(p, _)| *p).collect();
        for (p, v) in &voxels {
            let thick = matches!(v, Voxel::Log) || matches!(v, Voxel::Wood { thickness, .. } if *thickness >= 12);
            if !thick || p[1] < t.y || p[1] > t.y + 2 {
                continue;
            }
            for (k, d) in SIDES.iter().enumerate() {
                let n = [p[0] + d[0], p[1], p[2] + d[1]];
                let Some(i) = at(n[0], n[2]) else { continue };
                if own.contains(&n) || area.water[i].is_finite() || (n[1] as f32) < area.top[i].ceil() {
                    continue;
                }
                if hash01(n[0] * 3 + k as i32, n[2] * 7 + n[1], seed) < FACING[k] {
                    *cells.entry((n[0], n[1], n[2])).or_default() |= 1 << ((k + 2) % 4);
                }
            }
        }
    }
    let rock = [Material::Stone, Material::Andesite, Material::Granite, Material::Tuff];
    for z in z0 + 1..z1 - 1 {
        for x in x0 + 1..x1 - 1 {
            let i = at(x, z).unwrap();
            if !rock.contains(&Material::from_u8(area.mat[i])) || area.water[i].is_finite() || !wet_here(x, z) {
                continue;
            }
            let ta = area.top[i];
            // Its highest whole block (a partial top's layer is too low to hold moss on its side).
            let last = if ta.fract() > 0.0 { ta.floor() as i32 - 1 } else { ta as i32 - 1 };
            for (k, d) in SIDES.iter().enumerate() {
                let j = at(x + d[0], z + d[1]).unwrap();
                let tb = area.top[j];
                if area.water[j].is_finite() || ta - tb < 1.5 {
                    continue;
                }
                let first = tb.ceil() as i32;
                for y in first..=last.min(first + 3) {
                    let p = FACING[k] * 0.75 * (1.0 - 0.2 * (y - first) as f32);
                    if hash01((x + d[0]) * 5 + k as i32, (z + d[1]) * 11 + y, seed ^ 0x40C) < p {
                        *cells.entry((x + d[0], y, z + d[1])).or_default() |= 1 << ((k + 2) % 4);
                    }
                }
            }
        }
    }
    let mut out: Vec<WallMoss> = cells.into_iter().map(|((x, y, z), faces)| WallMoss { x, y, z, faces }).collect();
    out.sort_by_key(|m| (m.z, m.x, m.y));
    out
}

/// A fallen trunk on the forest floor: `len` blocks from (`x`, `z`) along +x, or +z if
/// `along_z`, `half` px (half its width; 3–7) thick. Its blocks lie on the ground like plants
/// (the mod's fallen logs), each with moss on top where `moss` says (bit per block), a
/// mushroom growing on it where `mushrooms` says, and a conifer seedling where `seedlings`
/// does (a nurse log).
#[derive(Clone, Debug)]
pub struct FallenLog {
    /// Block x of its first block.
    pub x: i32,
    /// Block z of its first block.
    pub z: i32,
    /// How many blocks long it is: 3 to 7.
    pub len: i32,
    /// Whether it runs toward +z from its first block. Otherwise toward +x.
    pub along_z: bool,
    /// Its bark, one of [`WOODS`].
    pub wood: &'static str,
    /// Half its width in pixels: 3 to 7.
    pub half: u8,
    /// Which of its blocks have moss on top: bit `d` for the block `d` along from the first.
    pub moss: u8,
    /// Which of its blocks grow a mushroom, a bit per block as in `moss`.
    pub mushrooms: u8,
    /// Which of its blocks carry a conifer seedling, a bit per block as in `moss`: only mossy
    /// blocks without a mushroom, on a fallen conifer.
    pub seedlings: u8,
}

impl FallenLog {
    /// Its blocks' columns, from the end at (`x`, `z`).
    pub fn cells(&self) -> impl Iterator<Item = (i32, i32)> + '_ {
        (0..self.len).map(move |d| if self.along_z { (self.x, self.z + d) } else { (self.x + d, self.z) })
    }
}

/// Fallen trees on the forest floor: trunks lying where they fell, 3 to 7 blocks long and about
/// as thick as their species' trunks. In forests (tree cover over a third), one for every few
/// dozen trees, on dry ground even enough to lie flat on (along the slope's contour where it
/// can't lie the way it fell), never through a standing tree. In damp forests (moss or ferns
/// on the ground) most are mossy. From the trees already planted on `area`.
///
/// Each log beds into the ground: under it and a block around it, the ground takes the
/// straight line that best fits it (moving it at most half a block or so), so a log, drawn
/// block by block on the ground under it, lies straight rather than following every bump.
pub fn deadwood(c: &Continent, s: &Settings, area: &mut Area, trees: &[PlacedTree]) -> Vec<FallenLog> {
    let mpb = s.world.meters_per_block.max(0.05);
    let biomes: Vec<Biome> = c.region_biomes(s);
    let species = species_for(s);
    let by_id: HashMap<&str, &Species> = species.iter().map(|sp| (sp.id.as_str(), sp)).collect();
    let field = ForestField::new(c, s, &biomes);
    let (x0, z0) = (area.x0, area.z0);
    let (x1, z1) = (x0 + area.w as i32, z0 + area.h as i32);
    // Columns a standing tree's wood takes near the ground.
    let mut taken = std::collections::HashSet::new();
    for t in trees {
        for (p, v) in t.voxels() {
            if !matches!(v, Voxel::Leaves { .. }) && p[1] <= t.y + 2 {
                taken.insert((p[0], p[2]));
            }
        }
    }
    // The ground under a log lying `len` blocks from (x, z): its tops, if all of it is dry,
    // rootable and clear of trees.
    let ground = |x: i32, z: i32, len: i32, along_z: bool| -> Option<(f32, f32)> {
        let (mut lo, mut hi) = (f32::MAX, f32::MIN);
        for d in 0..len {
            let (cx, cz) = if along_z { (x, z + d) } else { (x + d, z) };
            if cx < x0 + 1 || cz < z0 + 1 || cx >= x1 - 1 || cz >= z1 - 1 || taken.contains(&(cx, cz)) {
                return None;
            }
            let idx = (cz - z0) as usize * area.w + (cx - x0) as usize;
            if area.water[idx].is_finite() || rootable(Material::from_u8(area.mat[idx])) < 0.5 {
                return None;
            }
            lo = lo.min(area.top[idx]);
            hi = hi.max(area.top[idx]);
        }
        Some((lo, hi))
    };
    // The ground a log beds into: its blocks and those around them.
    let bed = |x: i32, z: i32, len: i32, along_z: bool| {
        (-1..=len)
            .flat_map(move |d| (-1..=1).map(move |side| if along_z { (x + side, z + d) } else { (x + d, z + side) }))
    };
    let mut bedded = std::collections::HashSet::new();
    let mut out = Vec::new();
    for (k, b) in biomes.iter().enumerate() {
        let f = &b.flora;
        if f.cover < 0.33 {
            continue;
        }
        let choices: Vec<(&Species, f32)> = b
            .trees
            .iter()
            .filter_map(|t| by_id.get(t.species.as_str()).map(|sp| (*sp, t.share)))
            .filter(|(sp, _)| sp.form != TreeForm::Cactus)
            .collect();
        let total: f32 = choices.iter().map(|(_, w)| w).sum();
        if total <= 0.0 {
            continue;
        }
        let damp = damp_regions(std::slice::from_ref(b))[0];
        let g = (f.spacing_m / mpb * 2.6).max(6.0);
        let seed = hash(k as i32, c.regions[k].id as i32, s.seed ^ 0xDEAD_0001);
        let (i0, i1) = ((x0 as f32 / g).floor() as i32, ((x1 as f32) / g).ceil() as i32);
        let (j0, j1) = ((z0 as f32 / g).floor() as i32, ((z1 as f32) / g).ceil() as i32);
        for j in j0..=j1 {
            for i in i0..=i1 {
                let u = |n: i32| hash01(i * 7 + n, j, seed);
                if u(0) > 0.45 * f.cover {
                    continue;
                }
                let (x, z) = (((i as f32 + 0.2 + 0.6 * u(1)) * g) as i32, ((j as f32 + 0.2 + 0.6 * u(2)) * g) as i32);
                let len = 3 + (u(3) * 5.0) as i32;
                if c.layout.blend(x as f32 + 0.5, z as f32 + 0.5).main() != k {
                    continue;
                }
                // Only in the forest: as often as the trees stand around it, so none out in a
                // clearing or above where the height curve gives out.
                if x < x0 || z < z0 || x >= x1 || z >= z1 {
                    continue;
                }
                let top = area.top[(z - z0) as usize * area.w + (x - x0) as usize];
                if hash01(i, j, seed ^ 0xF0E5) > field.presence(k, f, x, z, top) {
                    continue;
                }
                // The way it fell, or across the slope if it can't lie flat that way.
                let first = u(4) < 0.5;
                let Some(along_z) =
                    [first, !first].into_iter().find(|&a| ground(x, z, len, a).is_some_and(|(lo, hi)| hi - lo <= 0.9))
                else {
                    continue;
                };
                // Not into another log's bed.
                if bed(x, z, len, along_z).any(|p| bedded.contains(&p)) {
                    continue;
                }
                bedded.extend(bed(x, z, len, along_z));
                let mut r = u(5) * total;
                let mut pick = 0;
                for (n, (_, w)) in choices.iter().enumerate() {
                    if r < *w {
                        pick = n;
                        break;
                    }
                    r -= w;
                }
                let sp = choices[pick].0;
                // About as thick as a grown trunk of its kind, 6 to 14 px.
                let px = sp.shape.trunk_cm / 100.0 / mpb * 16.0 * (0.7 + 0.45 * u(6));
                let half = ((px / 2.0).round() as u8).clamp(3, 7);
                let mossy = u(8) < if damp { 0.75 } else { 0.2 };
                // Moss in patches along a mossy log: most blocks, not all.
                let moss =
                    (0..len).fold(0u8, |m, d| m | (((mossy && hash01(i * 7 + 9, j * 13 + d, seed) < 0.8) as u8) << d));
                // Mushrooms on rotting wood: now and then, more on damp ground.
                let mushrooms = (0..len).fold(0u8, |m, d| {
                    m | (((hash01(i * 7 + 11, j * 13 + d, seed) < if damp { 0.14 } else { 0.05 }) as u8) << d)
                });
                // Young conifers root in the moss of a fallen conifer: a nurse log.
                let seedlings = if sp.form == TreeForm::Conifer {
                    (0..len).fold(0u8, |m, d| m | (((hash01(i * 7 + 13, j * 13 + d, seed) < 0.22) as u8) << d))
                        & moss
                        & !mushrooms
                } else {
                    0
                };
                out.push(FallenLog {
                    x,
                    z,
                    len,
                    along_z,
                    wood: WOODS.iter().find(|w| **w == sp.wood).copied().unwrap_or("oak"),
                    half,
                    moss,
                    mushrooms,
                    seedlings,
                });
            }
        }
    }
    for l in &out {
        // The line through the ground under the log (least squares along it).
        let at = |x: i32, z: i32| (z - z0) as usize * area.w + (x - x0) as usize;
        let tops: Vec<f32> = l.cells().map(|(x, z)| area.top[at(x, z)]).collect();
        let n = tops.len() as f32;
        let (md, mt) = ((n - 1.0) / 2.0, tops.iter().sum::<f32>() / n);
        let (sxy, sxx) = tops
            .iter()
            .enumerate()
            .fold((0.0, 0.0), |(sxy, sxx), (d, t)| (sxy + (d as f32 - md) * (t - mt), sxx + (d as f32 - md).powi(2)));
        let slope = if sxx > 0.0 { sxy / sxx } else { 0.0 };
        for (i, (x, z)) in bed(l.x, l.z, l.len, l.along_z).enumerate() {
            if x < x0 || z < z0 || x >= x1 || z >= z1 || taken.contains(&(x, z)) || area.water[at(x, z)].is_finite() {
                continue;
            }
            let d = i as i32 / 3 - 1;
            area.top[at(x, z)] = mt + slope * (d as f32 - md);
        }
    }
    out
}

/// Per column, 1 on water and mire falling to 0 `reach` blocks from it.
fn wetness(area: &Area, reach: u32) -> Vec<f32> {
    let (w, h) = (area.w, area.h);
    let mut d = vec![u32::MAX; w * h];
    let mut queue = std::collections::VecDeque::new();
    for i in 0..w * h {
        if area.water[i].is_finite() || matches!(Material::from_u8(area.mat[i]), Material::Marsh | Material::Mud) {
            d[i] = 0;
            queue.push_back(i);
        }
    }
    while let Some(i) = queue.pop_front() {
        let n = d[i] + 1;
        if n > reach {
            continue;
        }
        let (x, z) = (i % w, i / w);
        for (ok, j) in [(x > 0, i.wrapping_sub(1)), (x + 1 < w, i + 1), (z > 0, i.wrapping_sub(w)), (z + 1 < h, i + w)]
        {
            if ok && d[j] > n {
                d[j] = n;
                queue.push_back(j);
            }
        }
    }
    d.iter().map(|&k| if k == u32::MAX { 0.0 } else { 1.0 - k as f32 / (reach + 1) as f32 }).collect()
}

/// How far a tree can reach from its trunk, in blocks, at most (crowns are clipped to it).
pub const MAX_REACH: i32 = 24;

#[cfg(test)]
mod tests {
    use super::*;

    fn curve(points: [f32; 6]) -> FloraRules {
        let [height_0, height_20, height_40, height_60, height_80, height_100] = points;
        FloraRules { height_0, height_20, height_40, height_60, height_80, height_100, ..FloraRules::default() }
    }

    #[test]
    fn a_flat_height_curve_keeps_the_size_classes_as_they_were() {
        // A tree is at most fully grown, and with the curve at 100% its class is as it always
        // was, so forests plant the same.
        for k in 0..=100 {
            let g = k as f32 / 100.0;
            let before = if g < 0.5 {
                0
            } else if g < 0.8 {
                1
            } else {
                2
            };
            assert_eq!(size_class(g, 1.0), before, "grown {g}");
        }
        // Otherwise the nearest class to the shrunk or raised size.
        assert_eq!(SIZES[size_class(1.0, 0.5)], 0.45);
        assert_eq!(SIZES[size_class(1.0, 1.5)], 1.5);
        assert_eq!(SIZES[size_class(0.9, 0.1)], 0.12);
        let flat = FloraRules::default();
        assert!(full_height(&flat));
        assert!((0..=20).all(|k| height_at(&flat, k as f32 / 20.0) == 1.0));
    }

    #[test]
    fn the_height_curve_runs_through_its_points_without_overshooting() {
        let f = curve([1.0, 0.95, 0.9, 0.7, 0.3, 0.0]);
        for (k, want) in [1.0, 0.95, 0.9, 0.7, 0.3, 0.0].iter().enumerate() {
            assert!((height_at(&f, k as f32 * 0.2) - want).abs() < 1e-5, "point {k}");
        }
        // Falling all the way, it falls everywhere, never rising between points.
        let mut last = f32::INFINITY;
        for k in 0..=200 {
            let h = height_at(&f, k as f32 / 200.0);
            assert!(h <= last + 1e-6, "rises at {}", k as f32 / 200.0);
            last = h;
        }
        // A peak in the middle stays the highest point.
        let g = curve([0.5, 0.8, 1.2, 0.8, 0.5, 0.2]);
        assert!((0..=200).all(|k| height_at(&g, k as f32 / 200.0) <= 1.2 + 1e-5));
        assert_eq!(height_presence(0.0), 0.0);
        assert_eq!(height_presence(0.25), 1.0);
    }
}
