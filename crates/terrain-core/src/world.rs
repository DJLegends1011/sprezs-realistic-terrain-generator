//! The world of continents: each continent rolled from one of the world's
//! continent recipes, laid out with open sea between, as far as the world goes.
//!
//! Candidates stand on a grid laid like bricks (every other row shifted half a cell), each one
//! a cell. How they are placed depends on [`WorldRules::coast_spacing`]:
//!
//! * **By their coasts** (worlds from mod 0.25): the cells are gathered into groups, each round
//!   a site on a coarser grid of its own (about three cells across), each cell in the group of
//!   the site nearest it. A group's continents are packed round its site, nearest first: each
//!   comes in toward the site, from whichever side brings it nearest, until its coast is the
//!   sea asked for from the nearest coast already there, so it has a neighbour that close and
//!   none is closer. The groups are packed in an order where no two next to each other come
//!   together (four turns, like the squares of a chessboard twice over), each round the
//!   continents of the neighbours packed before it, so between groups the sea is the same; a
//!   group's land stays near enough its site that only neighbours meet. A continent that finds
//!   no room gives way and leaves open sea. Its square, which its land doesn't fill, may run
//!   over a neighbour's.
//! * **By their squares** (worlds made before): a cell as wide as a typical continent (the
//!   recipes' middle sizes, at the world's scale) plus the sea, each candidate somewhere near
//!   its cell's middle. Two candidates closer than half that sea (a big continent beside its
//!   neighbour, or two pushed together) can't both stand: the one with the lower priority (a
//!   hash of its cell) gives way, and its cell is open sea. So the sea between neighbouring
//!   continents' squares is about the distance asked for and never under half of it; coasts
//!   are further apart, the land being inside the square.
//!
//! Cell (0, 0), the spawn, always stands (of the recipe the world starts on, if it names one).
//! Everything about a cell comes from the world seed and the cells around it, so any part of
//! the world can be laid out on its own, in any order.
//!
//! A tour ([`World::touring`]) instead has each of the world's continent types once, nearest the
//! spawn first, each in the middle of its cell, the cells as wide as the largest continent and
//! the sea, so none gives way to another; beyond them the sea goes on.
//!
//! In a world of mixed biomes ([`WorldRules::mixed_biomes`]) each continent is still of its
//! cell's recipe, which decides its size, coast and where it stands, and one or two of the
//! world's other recipes are mixed in ([`World::partners`]): its regions are laid out from all
//! their biomes, by the biomes' placement rules.

use std::collections::{HashMap, VecDeque};
use std::sync::{Arc, Mutex};

use rayon::prelude::*;
use serde::{Deserialize, Serialize};

use crate::area::{generate_area_strided, MATERIAL_COLOURS};
use crate::continent::Continent;
use crate::noise::{hash, hash01};
use crate::params::{params, ParamSpec, Settings};
use crate::recipe::ContinentRecipe;
use crate::spacing::{sea_between, Footprint};

params! {
    /// How big a world's continents are and how far apart: settings of the world, not of any
    /// continent, so they change every continent alike without touching its recipe.
    pub struct WorldRules in "worldgen" {
        continent_scale: "Continent scale", "World", [0.25, 3.0, 0.05], 0.85, "×",
            "Every continent's size times this, its recipe and ranges unchanged: below 1 all of them are smaller, above 1 all bigger";
        ocean_km: "Distance between continents", "World", [0.05, 40.0, 0.05], 2.0, "km",
            "How much sea there is between neighbouring continents: spaced by their coasts, from each continent's coast to its nearest neighbour's where they come closest, and no two closer; else about the sea between their squares (never less than half of it), the coasts further apart";
        one_continent: "One continent", "World", [0.0, 1.0, 1.0], 0.0, "on/off",
            "On: the world is a single continent (the spawn's) in an endless sea; off: continents without end";
        heights_follow_scale: "Lower land on small continents", "World", [0.0, 1.0, 1.0], 1.0, "on/off",
            "On: below ×0.85, the scale the continents are tuned at, each continent's relief and inland lowlands are lowered with it (times the square root of scale / 0.85), so small continents are about as steep as at ×0.85 rather than all mountain, and the air cools faster with height to match, so snow, glaciers and the tree line stand as far up their slopes; off: their heights as their recipes have them at any scale (worlds made before mod 0.23)";
        coast_spacing: "Spaced by their coasts", "World", [0.0, 1.0, 1.0], 1.0, "on/off",
            "On: the distance between continents is from coast to coast: they gather in groups, each packed in against its neighbours until the sea between their coasts is the distance asked for where they come closest, with wider sea between the groups; off: it is the sea between the squares they are built in, their coasts further apart (worlds made before mod 0.25)";
        mixed_biomes: "Mixed biomes", "World", [0.0, 1.0, 1.0], 0.0, "on/off",
            "On: each continent is its own type with one or two of the world's other types mixed in, in regions a few kilometres across; off: each continent is one biome. Types shaped from the whole coast (keys, lagoons) are never mixed";
    }
}

/// The world scale the continents' recipes are tuned at (the default): below it their heights
/// shrink with the scale (see [`WorldRules::height_factor`]).
pub const TUNED_SCALE: f32 = 0.85;

/// The widest a region of a continent of mixed biomes is, in km. A region needs room for its own
/// relief and valleys inside the band where it gives way to its neighbours (600 m wide on the
/// built-in continents, 300 m into each side): at 3 km three fifths of its width is its own, and
/// the widest valleys of the built-in biomes (about 3 km apart) still fit. Narrower, as the
/// blueprints' own 1 km would be, a mix is a patchwork of transitions; wider, a continent at the
/// default scale has too few regions for its biomes to each turn up more than once.
pub const MIXED_REGION_KM: f32 = 3.0;

/// The narrowest a region of a continent of mixed biomes is, in km: small continents get smaller
/// regions so that each biome has room ([`mixed_region_km`]), down to this.
pub const MIXED_REGION_KM_MIN: f32 = 1.0;

/// How many regions a continent of mixed biomes is cut into for each of its biomes, about (when
/// they are no wider than [`MIXED_REGION_KM`]): the layout avoids the same biome next door, so
/// with two each, every biome nearly always gets one.
const REGIONS_PER_BIOME: f32 = 2.0;

/// The region size (km) for a continent of `biomes` mixed biomes with settings `s`: about
/// [`REGIONS_PER_BIOME`] regions for each biome over its land (its square times its land share;
/// a layout gives land / (0.8 × size²) regions), between [`MIXED_REGION_KM_MIN`] and
/// [`MIXED_REGION_KM`].
pub fn mixed_region_km(s: &Settings, biomes: usize) -> f32 {
    (land_km2(s) / (0.8 * REGIONS_PER_BIOME * biomes.max(1) as f32)).sqrt().clamp(MIXED_REGION_KM_MIN, MIXED_REGION_KM)
}

/// About how much land (km²) a continent with settings `s` has: its square times its land share
/// (which a ragged coast meets exactly, and every built-in continent's coast is ragged).
fn land_km2(s: &Settings) -> f32 {
    let side_km = s.continent.size_blocks * s.world.meters_per_block.max(0.05) / 1000.0;
    side_km * side_km * s.continent.land_fraction.clamp(0.0, 1.0)
}

impl WorldRules {
    /// What a continent's relief and inland lowlands are multiplied by at this world's scale:
    /// 1 at ×0.85 and above, √(scale / 0.85) below. Measured: with
    /// it, slopes down to ×0.25 stay about as steep as at ×0.85 (the Tetons' mean grade 0.33
    /// at ×0.25 against 0.29, the Himalayas' 0.39 against 0.42), where without it they are up
    /// to twice as steep. Formations, plateaus and cliffs keep their heights: they are sheer by
    /// nature, and lowering them only flattened the karst and the gorges. The lapse rate is
    /// divided by it, so the climate at a share of the heights is as it was: a small Himalaya
    /// keeps its snow and glaciers on its peaks (without, at ×0.25 it was forest to the top).
    pub fn height_factor(&self) -> f32 {
        let s = self.continent_scale.clamp(0.05, 16.0);
        if self.heights_follow_scale < 0.5 || s >= TUNED_SCALE {
            1.0
        } else {
            (s / TUNED_SCALE).sqrt()
        }
    }

    /// Continent `recipe` rolled for `seed` as this world has it: at its scale, its relief and
    /// inland lowlands lowered below ×0.85 (and its lapse rate raised to match).
    pub fn roll(&self, recipe: &ContinentRecipe, seed: u32) -> Settings {
        let mut s = recipe.roll_scaled(seed, self.continent_scale);
        let f = self.height_factor();
        if f < 1.0 {
            s.continent.lowland_m *= f;
            for b in s.palette.iter_mut().chain(s.regions.iter_mut().map(|r| &mut r.biome)) {
                b.inputs.relief_m *= f;
                b.engine.lapse_c_per_km /= f;
            }
        }
        s
    }
}

/// One continent's place in the world.
#[derive(Clone, Debug, PartialEq, Serialize)]
pub struct Placed {
    /// Its cell: column and row.
    pub cell: [i32; 2],
    /// Which of the world's recipes it is.
    pub recipe: usize,
    /// The seed it is rolled with.
    pub seed: u32,
    /// Its square: the block (x, z) of its north-west corner, and its side in blocks.
    pub origin: [f32; 2],
    /// The side of its square, in blocks.
    pub size: f32,
}

/// How far a candidate may sit from its cell's middle, as a share of the cell.
const JITTER: f32 = 0.35;

/// Spaced by coasts: a group's cells across, about (its site's grid, in cells), and how far a
/// site may sit from its place on that grid, as a share of it.
const GROUP: f32 = 3.0;
const GROUP_JITTER: f32 = 0.1;

/// How far from its site a group's land may reach, as a share of the groups' pitch: short of
/// halfway to the nearest group not next to it (1.8 pitches off, less the sites' jitter), so
/// only neighbours ever meet, and they are packed one after the other.
const GROUP_REACH: f32 = 0.76;

/// A continent packed in its group, and its land.
#[derive(Clone)]
struct Packed {
    placed: Placed,
    land: Arc<Footprint>,
}

/// A group's continents, packed.
type Group = Arc<Vec<Placed>>;

/// Continents' land kept (worked out again when needed after): a few groups' worth, about
/// 150 kB each.
const LANDS_KEPT: usize = 256;

/// Continents' land kept, by cell, and the order it came in (oldest first).
type Lands = (HashMap<(i32, i32), Arc<Footprint>>, VecDeque<(i32, i32)>);

/// A cell's continent rolled, with its land: its recipe and seed (None without land).
type Rolled = Option<(usize, u32, Arc<Footprint>)>;

impl Packed {
    /// The middle of its land, in the world.
    fn middle(&self) -> [f32; 2] {
        [self.placed.origin[0] + self.land.middle[0], self.placed.origin[1] + self.land.middle[1]]
    }
}

/// A world: its seed, rules and the recipes its continents are rolled from (with weights).
pub struct World {
    /// The world's seed: which continent each cell holds, and where, comes from it.
    pub seed: u32,
    /// How big its continents are and how far apart.
    pub rules: WorldRules,
    /// The recipes its continents are rolled from ([`Placed::recipe`] is an index into them).
    pub recipes: Vec<ContinentRecipe>,
    weights: Vec<f32>,
    /// The recipe the spawn's continent is, if the world names one (else rolled like any).
    spawn: Option<usize>,
    /// A tour's cells and the recipe each holds ([`World::touring`]).
    tour: Option<HashMap<(i32, i32), usize>>,
    /// How far a candidate may sit from its cell's middle, as a share of the cell.
    jitter: f32,
    /// The grid's pitch, the sea asked for, and the largest square any recipe can roll (all
    /// in blocks, at the world's scale).
    pitch: f32,
    sea: f32,
    largest: f32,
    /// Candidates worked out so far, by cell (a roll is a few hundred microseconds).
    candidates: Mutex<HashMap<(i32, i32), Option<Placed>>>,
    /// Spaced by coasts: the groups' grid's pitch (blocks), the groups packed so far (each a
    /// tenth of a second or so, most of it working out its continents' land), and the land of
    /// the continents last needed, by cell (the newest [`LANDS_KEPT`]).
    group_pitch: f32,
    groups: Mutex<HashMap<(i32, i32), Group>>,
    lands: Mutex<Lands>,
}

/// The sizes a recipe can roll: its range, or its one size.
fn size_range(r: &ContinentRecipe) -> (f32, f32) {
    let s = r.continent.size_blocks;
    r.ranges.get("continent.size_blocks").map_or((s, s), |&[lo, hi]| (lo.min(hi), lo.max(hi)))
}

impl World {
    /// `weights` gives each recipe's share of the continents (missing ones count 1).
    pub fn new(seed: u32, rules: WorldRules, recipes: Vec<ContinentRecipe>, weights: &[f32]) -> Self {
        let scale = rules.continent_scale.clamp(0.05, 16.0);
        let largest = recipes.iter().map(|r| size_range(r).1).fold(1024.0f32, f32::max) * scale;
        // A typical continent: the median of the recipes' middle sizes.
        let mut middles: Vec<f32> = recipes
            .iter()
            .map(|r| {
                let (lo, hi) = size_range(r);
                0.5 * (lo + hi)
            })
            .collect();
        middles.sort_by(f32::total_cmp);
        let typical = middles.get(middles.len() / 2).copied().unwrap_or(8192.0) * scale;
        let sea = rules.ocean_km.max(0.0) * 1000.0;
        let weights = (0..recipes.len()).map(|k| weights.get(k).copied().unwrap_or(1.0).max(0.0)).collect();
        // Spaced by coasts, the cells only say which continents there are and which side each
        // comes in from: closer than their squares, so a group has about as many as fit round it.
        let pitch = if rules.coast_spacing >= 0.5 { 0.7 * typical + sea } else { typical + sea };
        Self {
            seed,
            rules,
            recipes,
            weights,
            spawn: None,
            tour: None,
            jitter: JITTER,
            pitch,
            sea,
            largest,
            candidates: Mutex::new(HashMap::new()),
            group_pitch: GROUP * pitch,
            groups: Mutex::new(HashMap::new()),
            lands: Mutex::new((HashMap::new(), VecDeque::new())),
        }
    }

    /// Whether continents are packed by their coasts ([`WorldRules::coast_spacing`]); a tour,
    /// or a world of one continent, keeps to its cells.
    pub fn coast_spaced(&self) -> bool {
        self.rules.coast_spacing >= 0.5 && self.tour.is_none() && self.rules.one_continent < 0.5
    }

    /// The world as a tour: each recipe it has (a weight above 0) once, the spawn's first (the
    /// one it starts on, if set), then the rest in their order in the cells nearest the spawn,
    /// each in its cell's middle; the cells as wide as the largest continent and the sea asked
    /// for, so none is closer to another than that sea and every one stands. For seeing every
    /// kind of continent in one world (b-roll, pictures).
    pub fn touring(mut self) -> Self {
        let mut order: Vec<usize> = (0..self.recipes.len()).filter(|&k| self.weights[k] > 0.0).collect();
        if let Some(k) = self.spawn.filter(|k| order.contains(k)) {
            order.retain(|&o| o != k);
            order.insert(0, k);
        }
        self.pitch = self.largest + self.sea.max(1.0);
        self.jitter = 0.0;
        // Cells by distance from the spawn (their middles, every other row shifted), then angle.
        let r = (order.len() as f32).sqrt().ceil() as i32 + 1;
        let mut cells: Vec<(i32, i32)> = (-r..=r).flat_map(|j| (-r..=r).map(move |i| (i, j))).collect();
        let at = |&(i, j): &(i32, i32)| {
            let [x, z] = self.centre(i, j);
            (x * x + z * z, z.atan2(x))
        };
        cells.sort_by(|a, b| {
            let (da, aa) = at(a);
            let (db, ab) = at(b);
            da.total_cmp(&db).then(aa.total_cmp(&ab))
        });
        self.tour = Some(cells.into_iter().zip(order).collect());
        self.candidates.lock().unwrap_or_else(|p| p.into_inner()).clear();
        self
    }

    /// The world with its spawn's continent of recipe `k` (None, or one it hasn't: rolled).
    pub fn starting_on(mut self, k: Option<usize>) -> Self {
        self.spawn = k.filter(|&k| k < self.recipes.len());
        self.candidates.lock().unwrap_or_else(|p| p.into_inner()).clear();
        self.groups.lock().unwrap_or_else(|p| p.into_inner()).clear();
        self
    }

    /// The grid's pitch: a cell's width (blocks).
    pub fn pitch(&self) -> f32 {
        self.pitch
    }

    /// The middle of cell (i, j).
    fn centre(&self, i: i32, j: i32) -> [f32; 2] {
        let shift = if j.rem_euclid(2) == 1 { 0.5 } else { 0.0 };
        [(i as f32 + shift) * self.pitch, j as f32 * self.pitch]
    }

    /// Cell (i, j)'s candidate, whether it stands or not.
    fn candidate(&self, i: i32, j: i32) -> Option<Placed> {
        if self.rules.one_continent >= 0.5 && (i, j) != (0, 0) {
            return None;
        }
        if let Some(c) = self.candidates.lock().unwrap_or_else(|p| p.into_inner()).get(&(i, j)) {
            return c.clone();
        }
        let total: f32 = self.weights.iter().sum();
        let toured = self.tour.as_ref().map(|t| t.get(&(i, j)).copied());
        if toured == Some(None) {
            return None;
        }
        let c = (!self.recipes.is_empty() && total > 0.0).then(|| {
            let u = |k: i32| self.u(i, j, k);
            let (mut recipe, seed) = self.rolled(i, j);
            if let Some(Some(k)) = toured {
                recipe = k;
            }
            let size = self.recipes[recipe].roll_scaled(seed, self.rules.continent_scale).continent.size_blocks;
            let [cx, cz] = self.centre(i, j);
            let (dx, dz) =
                ((u(2) - 0.5) * 2.0 * self.jitter * self.pitch, (u(3) - 0.5) * 2.0 * self.jitter * self.pitch);
            Placed { cell: [i, j], recipe, seed, origin: [cx + dx - 0.5 * size, cz + dz - 0.5 * size], size }
        });
        let mut cache = self.candidates.lock().unwrap_or_else(|p| p.into_inner());
        if cache.len() > 200_000 {
            cache.clear();
        }
        cache.insert((i, j), c.clone());
        c
    }

    /// A draw in [0, 1) for cell (i, j): `k` says which.
    fn u(&self, i: i32, j: i32, k: i32) -> f32 {
        hash01(i.wrapping_mul(31).wrapping_add(k), j.wrapping_mul(17).wrapping_sub(k), self.seed ^ 0x0057_A1D0)
    }

    /// Cell (i, j)'s recipe (by the weights; the spawn's, the one it starts on if set) and the
    /// seed its continent is rolled with. Only with recipes and some weight.
    fn rolled(&self, i: i32, j: i32) -> (usize, u32) {
        let total: f32 = self.weights.iter().sum();
        let mut pick = self.u(i, j, 1) * total;
        let mut recipe = self.weights.len() - 1;
        for (k, w) in self.weights.iter().enumerate() {
            if pick < *w {
                recipe = k;
                break;
            }
            pick -= w;
        }
        if let (Some(k), (0, 0)) = (self.spawn, (i, j)) {
            recipe = k;
        }
        (recipe, hash(i, j, self.seed ^ 0x0C0F_FEE5))
    }

    /// A cell's priority when two candidates are too close: the spawn's first.
    fn priority(&self, i: i32, j: i32) -> u32 {
        if (i, j) == (0, 0) {
            u32::MAX
        } else {
            hash(i, j, self.seed ^ 0x0BA5_1C00) >> 1
        }
    }

    /// How many cells around a candidate one closer than half the sea can be in.
    fn reach(&self) -> i32 {
        ((self.largest + 0.5 * self.sea) / self.pitch + 2.0 * self.jitter).ceil() as i32 + 1
    }

    /// The continent of cell (i, j), if one stands there: spaced by coasts, if it found room
    /// in its group; else if no candidate too close to it has a higher priority.
    pub fn cell(&self, i: i32, j: i32) -> Option<Placed> {
        if self.coast_spaced() {
            let (gi, gj) = self.group_at(self.centre(i, j));
            return self.group(gi, gj).iter().find(|p| p.cell == [i, j]).cloned();
        }
        let p = self.candidate(i, j)?;
        let (r, mine) = (self.reach(), self.priority(i, j));
        for b in j - r..=j + r {
            for a in i - r..=i + r {
                if (a, b) == (i, j) || self.priority(a, b) < mine {
                    continue;
                }
                if let Some(q) = self.candidate(a, b) {
                    if gap(&p, &q) < 0.5 * self.sea {
                        return None;
                    }
                }
            }
        }
        Some(p)
    }

    /// The continents whose squares reach into the block rectangle [x0, x1) × [z0, z1), at
    /// most `limit` of them (nearest the rectangle's centre first); none if the rectangle
    /// holds far more cells than that (zoomed too far out).
    pub fn within(&self, x0: f32, z0: f32, x1: f32, z1: f32, limit: usize) -> Vec<Placed> {
        if self.coast_spaced() {
            let mut out = self.placed_within(x0, z0, x1, z1, limit);
            let (mx, mz) = (0.5 * (x0 + x1), 0.5 * (z0 + z1));
            let d = |p: &Placed| (p.origin[0] + 0.5 * p.size - mx).powi(2) + (p.origin[1] + 0.5 * p.size - mz).powi(2);
            out.sort_by(|a, b| d(a).total_cmp(&d(b)));
            out.truncate(limit);
            return out;
        }
        let m = self.largest + self.pitch;
        let (j0, j1) = (((z0 - m) / self.pitch).floor() as i32, ((z1 + m) / self.pitch).ceil() as i32);
        let (i0, i1) = (((x0 - m) / self.pitch).floor() as i32, ((x1 + m) / self.pitch).ceil() as i32);
        let cells = (j1 - j0 + 1) as i64 * (i1 - i0 + 1) as i64;
        let mut out: Vec<Placed> = Vec::new();
        if cells > 4 * limit as i64 + 256 {
            return out;
        }
        for j in j0..=j1 {
            for i in i0..=i1 {
                if let Some(p) = self.cell(i, j) {
                    let [ox, oz] = p.origin;
                    if ox < x1 && oz < z1 && ox + p.size > x0 && oz + p.size > z0 {
                        out.push(p);
                    }
                }
            }
        }
        let (mx, mz) = (0.5 * (x0 + x1), 0.5 * (z0 + z1));
        let d = |p: &Placed| (p.origin[0] + 0.5 * p.size - mx).powi(2) + (p.origin[1] + 0.5 * p.size - mz).powi(2);
        out.sort_by(|a, b| d(a).total_cmp(&d(b)));
        out.truncate(limit);
        out
    }

    /// Spaced by coasts: each continent whose square reaches into the block rectangle, and the
    /// sea from its coast to its nearest neighbour's where they come closest (blocks; infinite
    /// with none near). Empty for a world spaced by squares.
    pub fn coast_seas(&self, x0: f32, z0: f32, x1: f32, z1: f32) -> Vec<(Placed, f32)> {
        if !self.coast_spaced() {
            return Vec::new();
        }
        // Near enough to be its nearest: its sea, and any land's reach.
        let m = self.sea + 2048.0;
        let near = self.packed(&self.placed_within(x0 - m, z0 - m, x1 + m, z1 + m, usize::MAX));
        near.par_iter()
            .filter(|p| {
                let [ox, oz] = p.placed.origin;
                ox < x1 && oz < z1 && ox + p.placed.size > x0 && oz + p.placed.size > z0
            })
            .map(|p| {
                let sea = near.iter().filter(|q| q.placed.cell != p.placed.cell).fold(f32::INFINITY, |best, q| {
                    if bounds_sea(p, q) >= best {
                        best
                    } else {
                        best.min(sea_between(&p.land, p.placed.origin, &q.land, q.placed.origin))
                    }
                });
                (p.placed.clone(), sea)
            })
            .collect()
    }

    /// Spaced by coasts: where the continents of cells `a` and `b` come closest, as the centres of
    /// their nearest edge cells (block x, z in the world), and the sea between their coasts
    /// there (blocks). None unless both stand, or if they are far apart.
    pub fn closest_coasts(&self, a: [i32; 2], b: [i32; 2]) -> Option<([f32; 2], [f32; 2], f32)> {
        if !self.coast_spaced() {
            return None;
        }
        let find = |c: [i32; 2]| {
            let (gi, gj) = self.group_at(self.centre(c[0], c[1]));
            let placed = self.group(gi, gj).iter().find(|p| p.cell == c).cloned()?;
            Some(Packed { land: self.land(&placed)?, placed })
        };
        let (p, q) = (find(a)?, find(b)?);
        let (po, qo) = (p.placed.origin, q.placed.origin);
        let mut best: Option<([f32; 2], [f32; 2], f32)> = None;
        for c in &p.land.coast {
            let at = [c[0] + po[0] - qo[0], c[1] + po[1] - qo[1]];
            let Some(n) = q.land.nearest_to(at) else { continue };
            let d = ((at[0] - n[0]).powi(2) + (at[1] - n[1]).powi(2)).sqrt();
            if best.is_none_or(|(_, _, b)| d < b) {
                best = Some(([c[0] + po[0], c[1] + po[1]], [n[0] + qo[0], n[1] + qo[1]], d));
            }
        }
        best.map(|(x, y, d)| (x, y, d - p.land.reach - q.land.reach))
    }

    /// What it is like to travel here: the typical continent's side and the typical open sea
    /// between a continent and its nearest neighbour (medians over the cells within `radius` of
    /// the spawn), in blocks: spaced by coasts, coast to coast where they come closest (within
    /// two cells at most: each continent's land is worked out); else between their squares.
    pub fn travel(&self, radius: i32) -> Travel {
        let median = |mut v: Vec<f32>| {
            v.sort_by(f32::total_cmp);
            v.get(v.len() / 2).copied().unwrap_or(0.0)
        };
        if self.coast_spaced() {
            let r = radius.min(2) as f32 * self.pitch;
            let seas = self.coast_seas(-r, -r, r, r);
            let sizes = seas.iter().map(|(p, _)| p.size).collect();
            let near = seas.iter().map(|&(_, s)| s).filter(|s| s.is_finite()).collect();
            return Travel { continent: median(sizes), sea: median(near), continents: seas.len() };
        }
        let mut placed = Vec::new();
        for j in -radius..=radius {
            for i in -radius..=radius {
                if let Some(p) = self.cell(i, j) {
                    placed.push(p);
                }
            }
        }
        let sizes = placed.iter().map(|p| p.size).collect();
        let gaps = placed
            .iter()
            .map(|p| placed.iter().filter(|q| q.cell != p.cell).map(|q| gap(p, q)).fold(f32::INFINITY, f32::min))
            .filter(|g| g.is_finite())
            .collect();
        Travel { continent: median(sizes), sea: median(gaps), continents: placed.len() }
    }

    /// Spaced by coasts: group (gi, gj)'s site, round which its continents gather. The spawn's
    /// group's is the spawn's cell's middle.
    fn site(&self, gi: i32, gj: i32) -> [f32; 2] {
        if (gi, gj) == (0, 0) {
            return self.centre(0, 0);
        }
        let g = self.group_pitch;
        let shift = if gj.rem_euclid(2) == 1 { 0.5 } else { 0.0 };
        let u = |k: i32| {
            hash01(gi.wrapping_mul(53).wrapping_add(k), gj.wrapping_mul(29).wrapping_sub(k), self.seed ^ 0x6A0B_5173)
        };
        [
            (gi as f32 + shift + GROUP_JITTER * (2.0 * u(1) - 1.0)) * g,
            (gj as f32 + GROUP_JITTER * (2.0 * u(2) - 1.0)) * g,
        ]
    }

    /// The groups whose sites may be among the nearest to block (x, z).
    fn groups_round(&self, x: f32, z: f32) -> impl Iterator<Item = (i32, i32)> {
        let g = self.group_pitch;
        let (gi0, gj0) = ((x / g).round() as i32, (z / g).round() as i32);
        (gj0 - 2..=gj0 + 2).flat_map(move |gj| (gi0 - 3..=gi0 + 2).map(move |gi| (gi, gj)))
    }

    /// The group whose site is nearest block (x, z).
    fn group_at(&self, [x, z]: [f32; 2]) -> (i32, i32) {
        let mut best = ((0, 0), f32::MAX);
        for (gi, gj) in self.groups_round(x, z) {
            let [sx, sz] = self.site(gi, gj);
            let d = (sx - x).powi(2) + (sz - z).powi(2);
            if d < best.1 {
                best = ((gi, gj), d);
            }
        }
        best.0
    }

    /// Group (gi, gj)'s continents, packed (and kept) on first use.
    fn group(&self, gi: i32, gj: i32) -> Group {
        if let Some(g) = self.groups.lock().unwrap_or_else(|p| p.into_inner()).get(&(gi, gj)) {
            return g.clone();
        }
        let g = Arc::new(self.pack(gi, gj));
        let mut cache = self.groups.lock().unwrap_or_else(|p| p.into_inner());
        if cache.len() > 4096 {
            cache.clear();
        }
        cache.insert((gi, gj), g.clone());
        g
    }

    /// The six groups next to group (gi, gj) (their grid is laid like bricks).
    fn neighbours(gi: i32, gj: i32) -> [(i32, i32); 6] {
        let (a, b) = if gj.rem_euclid(2) == 1 { (gi, gi + 1) } else { (gi - 1, gi) };
        [(gi - 1, gj), (gi + 1, gj), (a, gj - 1), (b, gj - 1), (a, gj + 1), (b, gj + 1)]
    }

    /// The order groups are packed in, 0 to 3: no two next to each other alike, so each is packed
    /// round those of its neighbours that come before it, and they never wait on it.
    fn colour(gi: i32, gj: i32) -> i32 {
        gi.rem_euclid(2) + 2 * gj.rem_euclid(2)
    }

    /// Packs group (gi, gj): its cells' continents, the spawn first, then nearest its site first,
    /// each brought in toward the site until its coast is the sea from the nearest coast there
    /// (its own group's, or those of the neighbouring groups packed before it), its square on
    /// whole chunks, from whichever side brings it nearest the site. One that can't come within
    /// [`GROUP_REACH`] of the site gives way.
    fn pack(&self, gi: i32, gj: i32) -> Vec<Placed> {
        let site = self.site(gi, gj);
        let (p, g) = (self.pitch, self.group_pitch);
        let total: f32 = self.weights.iter().sum();
        if self.recipes.is_empty() || total <= 0.0 {
            return Vec::new();
        }
        // Its cells: those whose middles are nearer its site than any other, each with the way it
        // comes in from (its middle, moved a little, so they don't all line up).
        let mut cells: Vec<((i32, i32), [f32; 2])> = Vec::new();
        let (j0, j1) = (((site[1] - 1.6 * g) / p).floor() as i32 - 1, ((site[1] + 1.6 * g) / p).ceil() as i32 + 1);
        let (i0, i1) = (((site[0] - 1.6 * g) / p).floor() as i32 - 2, ((site[0] + 1.6 * g) / p).ceil() as i32 + 2);
        for j in j0..=j1 {
            for i in i0..=i1 {
                let c = self.centre(i, j);
                if self.group_at(c) == (gi, gj) {
                    let from = [
                        c[0] + 0.6 * p * (self.u(i, j, 4) - 0.5) - site[0],
                        c[1] + 0.6 * p * (self.u(i, j, 5) - 0.5) - site[1],
                    ];
                    cells.push(((i, j), from));
                }
            }
        }
        let far = |c: &((i32, i32), [f32; 2])| c.1[0] * c.1[0] + c.1[1] * c.1[1];
        cells.sort_by(|a, b| (a.0 != (0, 0)).cmp(&(b.0 != (0, 0))).then(far(a).total_cmp(&far(b))).then(a.0.cmp(&b.0)));
        // Their land (a few tens of milliseconds each, so all at once), and the continents of the
        // neighbouring groups packed before this one.
        let colour = Self::colour(gi, gj);
        let before: Vec<(i32, i32)> =
            Self::neighbours(gi, gj).into_iter().filter(|&(a, b)| Self::colour(a, b) < colour).collect();
        let (lands, fixed): (Vec<Rolled>, Vec<Packed>) = rayon::join(
            || {
                cells
                    .par_iter()
                    .map(|&((i, j), _)| {
                        let (recipe, seed) = self.rolled(i, j);
                        Some((recipe, seed, self.land_at([i, j], recipe, seed)?))
                    })
                    .collect()
            },
            || {
                let placed: Vec<Placed> = before
                    .par_iter()
                    .flat_map_iter(|&(a, b)| self.group(a, b).iter().cloned().collect::<Vec<_>>())
                    .collect();
                self.packed(&placed)
            },
        );
        let reach = GROUP_REACH * g - 0.5 * self.sea;
        let mut packed: Vec<Packed> = Vec::new();
        for (k, &((i, j), from)) in cells.iter().enumerate() {
            let Some((recipe, seed, land)) = lands[k].clone() else { continue };
            let size = land.size;
            let at = |origin: [f32; 2]| Packed {
                placed: Placed { cell: [i, j], recipe, seed, origin, size },
                land: land.clone(),
            };
            // The sea from its coast to the nearest one there, less the sea asked for.
            let short = |origin: [f32; 2]| {
                let me = at(origin);
                packed.iter().chain(fixed.iter()).fold(f32::MAX, |best, q| {
                    if bounds_sea(&me, q) - self.sea >= best {
                        best
                    } else {
                        best.min(sea_between(&land, origin, &q.land, q.placed.origin) - self.sea)
                    }
                })
            };
            // Its land within reach of the site (the spawn's stands whatever).
            let keeps = |origin: [f32; 2]| {
                let r = reach - land.reach;
                (i, j) == (0, 0)
                    || land
                        .coast
                        .iter()
                        .all(|q| (origin[0] + q[0] - site[0]).powi(2) + (origin[1] + q[1] - site[1]).powi(2) <= r * r)
            };
            // In from its cell's side, or round from there if that leaves it further out:
            // whichever way it comes to rest nearest the site.
            let len = (from[0] * from[0] + from[1] * from[1]).sqrt();
            let a0 = if len > 1.0 { from[1].atan2(from[0]) } else { self.u(i, j, 6) * std::f32::consts::TAU };
            let mut best: Option<([f32; 2], f32)> = None;
            for turn in [0.0f32, 1.0, -1.0, 2.0, -2.0, 3.0, -3.0, 4.0] {
                let a = a0 + turn * std::f32::consts::FRAC_PI_4;
                let Some(o) = self.come_in(site, [a.cos(), a.sin()], &land, &packed, reach, &short) else { continue };
                let m = [o[0] + land.middle[0] - site[0], o[1] + land.middle[1] - site[1]];
                let d = (m[0] * m[0] + m[1] * m[1]).sqrt();
                if best.is_none_or(|(_, b)| d < b - 1.0) && keeps(o) {
                    best = Some((o, d));
                }
                if packed.is_empty() && best.is_some_and(|(_, d)| d < 32.0) {
                    break;
                }
            }
            let spawn = || {
                [((site[0] - land.middle[0]) / 16.0).round() * 16.0, ((site[1] - land.middle[1]) / 16.0).round() * 16.0]
            };
            if let Some(origin) = best.map(|(o, _)| o).or_else(|| ((i, j) == (0, 0)).then(spawn)) {
                packed.push(at(origin));
            }
        }
        packed.into_iter().map(|p| p.placed).collect()
    }

    /// The land of the continent of cell `cell`, of recipe `recipe` rolled with `seed`: worked
    /// out, or as kept.
    fn land_at(&self, cell: [i32; 2], recipe: usize, seed: u32) -> Option<Arc<Footprint>> {
        let key = (cell[0], cell[1]);
        if let Some(f) = self.lands.lock().unwrap_or_else(|p| p.into_inner()).0.get(&key) {
            return Some(f.clone());
        }
        let land = Arc::new(Footprint::new(&self.settings_of(cell, recipe, seed), self.sea)?);
        let mut kept = self.lands.lock().unwrap_or_else(|p| p.into_inner());
        let (map, order) = &mut *kept;
        if map.insert(key, land.clone()).is_none() {
            order.push_back(key);
            while order.len() > LANDS_KEPT {
                if let Some(old) = order.pop_front() {
                    map.remove(&old);
                }
            }
        }
        Some(land)
    }

    /// A placed continent's land.
    fn land(&self, p: &Placed) -> Option<Arc<Footprint>> {
        self.land_at(p.cell, p.recipe, p.seed)
    }

    /// Placed continents with their land (worked out in parallel where it isn't kept).
    fn packed(&self, placed: &[Placed]) -> Vec<Packed> {
        placed.par_iter().filter_map(|p| Some(Packed { land: self.land(p)?, placed: p.clone() })).collect()
    }

    /// Where a continent with `land` comes to rest coming in toward `site` along `dir`: its
    /// square's corner, on whole chunks, its coast the sea asked for from the nearest coast there.
    /// It starts beyond its own group's continents `own` (out further while it overlaps others),
    /// no further than `reach` from the site. `short` is the sea from its coast to the nearest one
    /// less the sea asked for, with its square at a corner.
    fn come_in(
        &self,
        site: [f32; 2],
        dir: [f32; 2],
        land: &Footprint,
        own: &[Packed],
        reach: f32,
        short: &dyn Fn([f32; 2]) -> f32,
    ) -> Option<[f32; 2]> {
        let origin_at = |s: f32| [site[0] + s * dir[0] - land.middle[0], site[1] + s * dir[1] - land.middle[1]];
        // Start just beyond what of its own group it could meet on the way in.
        let mut s = 0.0f32;
        for q in own {
            let m = q.middle();
            let (dx, dz) = (m[0] - site[0], m[1] - site[1]);
            let along = dx * dir[0] + dz * dir[1];
            let side = (dx * dir[1] - dz * dir[0]).abs();
            let r = q.land.radius + q.land.reach + land.radius + land.reach + self.sea + 32.0;
            if side < r {
                s = s.max(along + (r * r - side * side).sqrt());
            }
        }
        // Out past any neighbouring group's continent there.
        let mut gap = short(origin_at(s));
        while gap < 0.0 {
            s += 256.0;
            if s > reach {
                return None;
            }
            gap = short(origin_at(s));
        }
        // In until its coast meets one: each step as far as the nearest coast allows, so it never
        // passes the sea asked for.
        let mut clear = s;
        for _ in 0..400 {
            if gap <= 1.0 || s <= 0.0 {
                break;
            }
            clear = s;
            s = (s - gap.max(2.0)).max(0.0);
            gap = short(origin_at(s));
        }
        if gap < -1.0 {
            // A last step too far: back to where it touches.
            let (mut lo, mut hi) = (s, clear);
            for _ in 0..16 {
                let mid = 0.5 * (lo + hi);
                if short(origin_at(mid)) < 0.0 {
                    lo = mid;
                } else {
                    hi = mid;
                }
            }
            s = hi;
        }
        // On whole chunks, no nearer than the sea asked for: the nearest corner that keeps it, a
        // chunk further out if none does.
        (0..8).find_map(|out| {
            let o = origin_at(s + 16.0 * out as f32);
            let (fx, fz) = ((o[0] / 16.0).floor() * 16.0, (o[1] / 16.0).floor() * 16.0);
            [[fx, fz], [fx + 16.0, fz], [fx, fz + 16.0], [fx + 16.0, fz + 16.0]]
                .into_iter()
                .map(|c| (c, short(c)))
                .filter(|&(_, g)| g >= -1.0)
                .min_by(|a, b| a.1.total_cmp(&b.1))
                .map(|(c, _)| c)
        })
    }

    /// Spaced by coasts: the continents whose squares reach into the block rectangle; none if it
    /// would take far more groups than `limit` continents fill.
    fn placed_within(&self, x0: f32, z0: f32, x1: f32, z1: f32, limit: usize) -> Vec<Placed> {
        let g = self.group_pitch;
        // A group's land lies within its reach of its site, its squares no more than a square further.
        let m = GROUP_REACH * g + self.largest;
        let (gj0, gj1) = (((z0 - m) / g).floor() as i32 - 1, ((z1 + m) / g).ceil() as i32 + 1);
        let (gi0, gi1) = (((x0 - m) / g).floor() as i32 - 1, ((x1 + m) / g).ceil() as i32 + 1);
        let count = (gj1 - gj0 + 1) as i64 * (gi1 - gi0 + 1) as i64;
        if count > (limit.min(1 << 20) as i64 / 2).max(100) + 64 {
            return Vec::new();
        }
        let keys: Vec<(i32, i32)> = (gj0..=gj1).flat_map(|gj| (gi0..=gi1).map(move |gi| (gi, gj))).collect();
        let groups: Vec<Group> = keys.par_iter().map(|&(gi, gj)| self.group(gi, gj)).collect();
        let mut out = Vec::new();
        for p in groups.iter().flat_map(|g| g.iter()) {
            let [ox, oz] = p.origin;
            if ox < x1 && oz < z1 && ox + p.size > x0 && oz + p.size > z0 {
                out.push(p.clone());
            }
        }
        out
    }

    /// The settings of a placed continent: its recipe rolled with its seed, at the world's
    /// scale (its heights lowered below ×0.85, [`WorldRules::roll`]), and in a world of mixed
    /// biomes its partners' biomes with it ([`World::partners`]). Its blocks run from (0, 0) to
    /// its size; in the world they start at its origin.
    pub fn settings(&self, p: &Placed) -> Settings {
        self.settings_of(p.cell, p.recipe, p.seed)
    }

    /// The settings of cell `cell`'s continent of recipe `recipe`, rolled with `seed` (see
    /// [`World::settings`]). With partners, the continent keeps its own recipe's size, coast and
    /// world settings, so it stands where it would alone, and its regions are laid out afresh
    /// from its own biome and its partners' (each rolled from its recipe with the same seed, at
    /// the world's scale), by their placement rules, [`mixed_region_km`] across. Its own biome's
    /// frequency is multiplied by the number of partners, so it takes about half the regions
    /// and the partners share the rest: the continent is still mostly the type it is shown as.
    fn settings_of(&self, cell: [i32; 2], recipe: usize, seed: u32) -> Settings {
        let mut s = self.rules.roll(&self.recipes[recipe], seed);
        let partners = self.partners_of(cell, recipe, &s);
        if partners.is_empty() {
            return s;
        }
        let count = partners.len();
        for k in partners {
            s.palette.extend(self.rules.roll(&self.recipes[k], seed).palette.into_iter().take(1));
        }
        s.palette[0].placement.frequency *= count as f32;
        s.regions.clear();
        s.continent.region_km = mixed_region_km(&s, s.palette.len());
        s
    }

    /// Whether the world's continents mix biomes ([`WorldRules::mixed_biomes`]).
    pub fn mixed(&self) -> bool {
        self.rules.mixed_biomes >= 0.5
    }

    /// The recipes mixed into a placed continent, in the order its palette has them (see
    /// [`World::settings`]): in a world of mixed biomes one or two (an even draw), each drawn from
    /// the world's other recipes by their weights, without repeats; in a world of one continent,
    /// where the weights only choose the continent, from all of them alike. Never one whose
    /// landform needs a continent of its own ([`Landform::whole_continent`]), and none into a
    /// continent of one. A continent too small for its draw keeps fewer: each biome needs land
    /// for about two regions of [`MIXED_REGION_KM_MIN`] (land / (0.8 × size²) regions), so the
    /// smallest have none. The draws are hashes of the world's seed and the cell, so a cell's
    /// partners never depend on where its continent stands or what was laid out before. Empty in
    /// a world of one biome per continent.
    ///
    /// [`Landform::whole_continent`]: crate::params::Landform::whole_continent
    pub fn partners(&self, p: &Placed) -> Vec<usize> {
        if !self.mixed() || p.recipe >= self.recipes.len() {
            return Vec::new();
        }
        self.partners_of(p.cell, p.recipe, &self.rules.roll(&self.recipes[p.recipe], p.seed))
    }

    /// [`World::partners`] of cell `cell`'s continent of recipe `own`, `s` its settings as rolled
    /// alone.
    fn partners_of(&self, cell: [i32; 2], own: usize, s: &Settings) -> Vec<usize> {
        let whole = |k: usize| self.recipes[k].biome.landform.whole_continent();
        if !self.mixed() || own >= self.recipes.len() || whole(own) {
            return Vec::new();
        }
        let alike = self.rules.one_continent >= 0.5;
        let mut pool: Vec<(usize, f32)> = (0..self.recipes.len())
            .filter(|&k| k != own && !whole(k))
            .map(|k| (k, if alike { 1.0 } else { self.weights[k] }))
            .filter(|&(_, w)| w > 0.0)
            .collect();
        let [i, j] = cell;
        let u = |k: i32| {
            hash01(i.wrapping_mul(43).wrapping_add(k), j.wrapping_mul(59).wrapping_sub(k), self.seed ^ 0x3A1C_ED00)
        };
        let drawn = if u(0) < 0.5 { 1 } else { 2 };
        // Room: how many biomes its land holds two regions of the narrowest size each for.
        let room = (land_km2(s) / (0.8 * REGIONS_PER_BIOME * MIXED_REGION_KM_MIN * MIXED_REGION_KM_MIN)) as usize;
        let count = drawn.min(room.saturating_sub(1));
        let mut out = Vec::with_capacity(count);
        for n in 0..count {
            let total: f32 = pool.iter().map(|&(_, w)| w).sum();
            if pool.is_empty() || total <= 0.0 {
                break;
            }
            let mut pick = u(1 + n as i32) * total;
            let mut at = pool.len() - 1;
            for (m, &(_, w)) in pool.iter().enumerate() {
                if pick < w {
                    at = m;
                    break;
                }
                pick -= w;
            }
            out.push(pool.remove(at).0);
        }
        out
    }
}

/// What travelling in a world is like (see [`World::travel`]).
#[derive(Clone, Copy, Debug, Serialize)]
pub struct Travel {
    /// The typical continent's side and the typical sea to its nearest neighbour (blocks).
    pub continent: f32,
    /// The typical open sea from a continent to its nearest neighbour (blocks); 0 with no
    /// neighbour to measure to.
    pub sea: f32,
    /// How many continents the cells sampled hold.
    pub continents: usize,
}

impl Travel {
    /// Minutes on foot across the typical continent (walking, sprinting) and by boat to the
    /// nearest one, at Minecraft's speeds (4.3, 5.6 and 8 blocks a second).
    pub fn minutes(&self) -> (f32, f32, f32) {
        (self.continent / 4.317 / 60.0, self.continent / 5.612 / 60.0, self.sea / 8.0 / 60.0)
    }
}

/// No more than the sea between two packed continents' coasts: their coasts' bounds' distance,
/// less their reach.
fn bounds_sea(p: &Packed, q: &Packed) -> f32 {
    let (a, b) = (p.land.bounds, q.land.bounds);
    let (pa, qb) = (p.placed.origin, q.placed.origin);
    let dx = (b[0] + qb[0] - (a[2] + pa[0])).max(a[0] + pa[0] - (b[2] + qb[0])).max(0.0);
    let dz = (b[1] + qb[1] - (a[3] + pa[1])).max(a[1] + pa[1] - (b[3] + qb[1])).max(0.0);
    (dx * dx + dz * dz).sqrt() - p.land.reach - q.land.reach
}

/// The open sea between two squares: along whichever axis they are further apart (negative
/// if they overlap).
pub fn gap(p: &Placed, q: &Placed) -> f32 {
    let gx = (q.origin[0] - (p.origin[0] + p.size)).max(p.origin[0] - (q.origin[0] + q.size));
    let gz = (q.origin[1] - (p.origin[1] + p.size)).max(p.origin[1] - (q.origin[1] + q.size));
    gx.max(gz)
}

/// A small picture of a continent, for world maps.
pub struct Preview {
    /// `w` × `w` pixels, RGBA, one per `size / w` blocks.
    pub rgba: Vec<u8>,
    /// The picture's side in pixels.
    pub w: usize,
    /// The continent's land area in km², at its metres per block.
    pub land_km2: f32,
    /// Its highest ground (Y), as the picture's coarse build has it.
    pub peak_y: f32,
}

/// A continent's picture `w` pixels across, built on a grid of `w` cells whatever its size (so
/// a big continent costs no more than a small one, about a tenth of a second), coloured by its
/// ground as the columns have it, hill-shaded. A thumbnail: the full build has finer detail
/// (and a slightly different coast). `None` if `cancelled` turned true.
pub fn preview(settings: &Settings, w: usize, cancelled: &(dyn Fn() -> bool + Sync)) -> Option<Preview> {
    let mut s = settings.clone();
    let size = s.continent.size_blocks;
    let w = w.clamp(32, 512);
    s.continent.cell_blocks = (size / w as f32).max(s.continent.cell_blocks);
    let c = Continent::build_cancellable(&s, cancelled)?;
    let stride = (size / w as f32).ceil().max(1.0) as i32;
    let a = generate_area_strided(&c, &s, 0, 0, w, w, stride);
    let sea = c.sea;
    let surf = |k: usize| if a.water[k].is_finite() { a.water[k] } else { a.top[k] };
    let mut rgba = vec![0u8; w * w * 4];
    for z in 0..w {
        for x in 0..w {
            let k = z * w + x;
            let (west, north) = (if x > 0 { k - 1 } else { k }, if z > 0 { k - w } else { k });
            let shade =
                (1.0 + 1.6 / stride as f32 * ((surf(k) - surf(west)) + (surf(k) - surf(north)))).clamp(0.55, 1.5);
            let col = if a.water[k].is_finite() {
                let d = ((a.water[k] - a.top[k]) / 12.0).clamp(0.0, 1.0);
                if a.water[k] <= sea {
                    [44.0, 84.0 - 30.0 * d, 168.0 - 40.0 * d]
                } else {
                    [56.0, 118.0 - 30.0 * d, 212.0 - 40.0 * d]
                }
            } else {
                let b = MATERIAL_COLOURS[(a.mat[k] as usize).min(MATERIAL_COLOURS.len() - 1)];
                [b[0] as f32 * shade, b[1] as f32 * shade, b[2] as f32 * shade]
            };
            rgba[k * 4..k * 4 + 4].copy_from_slice(&[
                col[0].clamp(0.0, 255.0) as u8,
                col[1].clamp(0.0, 255.0) as u8,
                col[2].clamp(0.0, 255.0) as u8,
                255,
            ]);
        }
    }
    let land = c.ocean.iter().filter(|o| !**o).count() as f32;
    let km_per_cell = c.cell * s.world.meters_per_block / 1000.0;
    Some(Preview { rgba, w, land_km2: land * km_per_cell * km_per_cell, peak_y: c.stats.max_y })
}
