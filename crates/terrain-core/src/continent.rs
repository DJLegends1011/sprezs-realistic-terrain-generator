//! L1: the continent pass. Lays out one ocean-bounded landmass and its biome regions
//! (`layout`), simulates every region on its own from its own biome (`region`, in
//! parallel and cached, so editing one region re-runs only that one), assembles them over
//! the shared lowland, and then extracts the hydrology of the whole: lakes at their spill
//! level and a river network whose water surface only goes downhill. Everything finer is
//! decided later, per column, in `area`.

use std::collections::HashMap;
use std::sync::{Arc, Mutex};

use rayon::prelude::*;
use serde::Serialize;

use crate::detail::{Tile, TileKey};
use crate::grid::{bicubic, bilinear, distance_from, max_filter, priority_flood, receivers};
use crate::lakes::RiverLakes;
use crate::layout::{self, Layout};
use crate::noise::{hash01, lerp, smoothstep};
use crate::params::{Biome, Landform, Region, Settings, Stages};
use crate::presets::default_palette;
use crate::region::{self, RegionCache, RegionInput, RegionSim};

/// The continent surface at fractional cell position (gx, gz), as `(ground, bed, shore)`:
/// `ground` is the dry land surface the column pass builds on and river surfaces are fitted
/// to; near lakes, `bed` is the true (deeper) surface under the water and `shore` decides
/// where the water ends (NaN away from lakes).
///
/// Away from lakes all three are the smooth (bicubic) surface. Near a lake that surface would
/// overshoot below the water just outside the rim, pulled down by the deep lake cells two
/// cells away, and the water there would have to be walled in. So the shoreline comes from a
/// second surface, interpolated the same way from heights where lake cells sit only a block
/// under the water (`shore`): it crosses the water level smoothly between lake and rim (rims
/// are a block above the water) and never sags below it outside. Dry ground near a lake is
/// the higher of the two surfaces.
pub(crate) fn ground_at(
    height: &[f32],
    shore: &[f32],
    lake_zone: &[f32],
    n: usize,
    gx: f32,
    gz: f32,
) -> (f32, f32, f32) {
    let bed = bicubic(height, n, gx, gz);
    if bilinear(lake_zone, n, gx, gz) <= 0.0 {
        return (bed, bed, f32::NAN);
    }
    let s = bicubic(shore, n, gx, gz);
    (bed.max(s), bed, s)
}

/// How far beyond a river's bank zone fine detail fades back in, in blocks. Within it the
/// ground follows the continent surface the river's water level was worked out from.
pub(crate) const RIVER_FADE: f32 = 12.0;

/// One straight piece of river between two network nodes. Positions are in blocks,
/// surfaces are Y levels; width and depth are in blocks.
#[derive(Clone, Debug)]
pub struct RiverSeg {
    /// Block x of its upstream end.
    pub ax: f32,
    /// Block z of its upstream end.
    pub az: f32,
    /// Block x of its downstream end.
    pub bx: f32,
    /// Block z of its downstream end.
    pub bz: f32,
    /// Water surface (Y) at the upstream end.
    pub sa: f32,
    /// Water surface (Y) at the downstream end: never above the upstream end's, nor below the sea.
    pub sb: f32,
    /// Channel width at the upstream end.
    pub wa: f32,
    /// Channel width at the downstream end.
    pub wb: f32,
    /// Depth of the channel's middle below the water, at the upstream end.
    pub da: f32,
    /// Depth of the channel's middle below the water, at the downstream end.
    pub db: f32,
    /// Floodplain reach beyond the channel edge (blocks); 0 where the river isn't meandering.
    pub fa: f32,
    /// The same at the downstream end.
    pub fb: f32,
}

/// Result of a river lookup at one point.
#[derive(Clone, Copy, Debug)]
pub struct RiverHit {
    /// Distance from the river centreline, in blocks.
    pub d: f32,
    /// The channel's width there, in blocks.
    pub width: f32,
    /// Width of the bank zone outside the channel that blends into the terrain.
    pub bank: f32,
    /// Water surface Y (before rounding down to a block level).
    pub surface: f32,
    /// How far the channel's middle lies below the water surface, in blocks.
    pub depth: f32,
}

/// A biome on a continent, and its share of the land.
#[derive(Clone, Debug, Serialize)]
pub struct BiomeShare {
    /// The biome's name (`Biome::name`): regions whose biomes share a name count together.
    pub name: String,
    /// Share of the land area this biome's regions cover.
    pub share: f32,
}

/// Figures about a built continent, for the tuner's readout and the tests.
#[derive(Clone, Debug, Serialize)]
pub struct ContinentStats {
    /// Cells along a side of the simulation grid.
    pub n: usize,
    /// Blocks per grid cell.
    pub cell: f32,
    /// The side of the simulated square, in blocks (`n` × `cell`).
    pub size: f32,
    /// How long the build took, in milliseconds.
    pub ms: f64,
    /// Share of the grid's cells that are land.
    pub land_fraction: f32,
    /// The continent's peak: the highest cell's ground (Y).
    pub max_y: f32,
    /// How many straight pieces the river network is made of.
    pub river_segments: usize,
    /// The land's largest catchment (its flow in km² of rain-fed land, as rivers count it) and
    /// the river threshold where it is: no rivers at all means the one stays under the other.
    pub largest_catchment_km2: f32,
    /// The flow (km²) a channel needs to be a river at the cell with the largest catchment.
    pub threshold_there_km2: f32,
    /// How many cells lie under a lake.
    pub lake_cells: usize,
    /// Lakes the water rules asked for, how many fitted, and the small lakes made at river
    /// heads (see `lakes`), over all regions.
    pub lakes_requested: usize,
    /// How many of the lakes asked for were made, over all regions.
    pub lakes_placed: usize,
    /// Of those, how many came out smaller than asked (no site could hold them at full size).
    pub lakes_reduced: usize,
    /// Small lakes made at river heads, over all regions.
    pub source_lakes: usize,
    /// Long lakes made along rivers.
    pub river_lakes: usize,
    /// Regions simulated for this build; the rest came from the cache.
    pub regions_simulated: usize,
    /// Typical distance between region sites (blocks): a region's weight is
    /// `(size² − 1) × (spacing / 2)²` for a size factor relative to the typical region.
    pub region_spacing: f32,
    /// A good place to look: on the largest river, away from the coast (block x, z).
    pub focus: [f32; 2],
    /// Biomes present, largest first.
    pub biomes: Vec<BiomeShare>,
}

/// One region of a built continent, for the tuner.
#[derive(Clone, Debug, Serialize)]
pub struct RegionStats {
    /// The region's id (`Region::id`).
    pub id: u32,
    /// Its biome's name.
    pub name: String,
    /// Its biome's landform.
    pub landform: Landform,
    /// Its land area in km², at the world's metres per block.
    pub land_km2: f32,
    /// Lakes its water rules asked for: its lake density over its land.
    pub lakes_requested: usize,
    /// How many of those were made.
    pub lakes_placed: usize,
    /// Of those, how many came out smaller than asked.
    pub lakes_reduced: usize,
    /// Small lakes made at its river heads.
    pub source_lakes: usize,
    /// Long lakes made along rivers whose outlets lie in it.
    pub river_lakes: usize,
    /// Simulation time; 0 when it came from the cache.
    pub ms: f64,
    /// Whether its simulation came from the cache, not from this build.
    pub cached: bool,
}

/// A built continent: the fields of its simulation grid (ground, water, rock, climate), its
/// regions and its river network. Every column of it is generated from these (see `area`).
pub struct Continent {
    /// Cells along a side of the simulation grid. Every per-cell field holds `n` × `n` values,
    /// row by row (x fastest).
    pub n: usize,
    /// Blocks per grid cell.
    pub cell: f32,
    /// Sea level (Y), a whole block.
    pub sea: f32,
    /// Terrain Y per cell.
    pub height: Vec<f32>,
    /// Lake surface Y per cell, NaN where there is no lake.
    pub lake: Vec<f32>,
    /// 1 within two cells of a lake, else 0: where shores are shaped and fine detail is faded
    /// out (see `ground_at`).
    pub(crate) lake_zone: Vec<f32>,
    /// Heights with lake cells raised to a block under their water, for shorelines.
    pub(crate) shore: Vec<f32>,
    /// Where each lake made by the water rules drains out (block x, z).
    pub lake_outlets: Vec<[f32; 2]>,
    /// Whether each cell is sea: the land mask's sea, and ground carved below sea level that the
    /// open sea reaches (fjords).
    pub ocean: Vec<bool>,
    /// Rain-weighted upstream area in km² (at 1000 mm/yr).
    pub flow_km2: Vec<f32>,
    /// Whether each cell holds a river: land whose flow reaches its biome's river threshold.
    pub river: Vec<bool>,
    /// How volcanic each cell is, 0 to 1: the shield volcanoes' cones, highest at their centres.
    pub volcanic: Vec<f32>,
    /// Rock hardness per cell, 0 (soft sediment) to 1 (granite): its biome's, varied in patches.
    pub hardness: Vec<f32>,
    /// How hard past ice worked each cell, 0 to 1: its biome's glaciation, and 0 at sea.
    pub glaciation: Vec<f32>,
    /// Rainfall per cell (mm/yr): its biome's, at least 20.
    pub precip_mm: Vec<f32>,
    /// Gradient magnitude in blocks per block.
    pub slope: Vec<f32>,
    /// Distance to the nearest ocean cell, in blocks.
    pub coast_dist: Vec<f32>,
    /// Highest ground within two cells: how much land stands behind a coast.
    pub coast_relief: Vec<f32>,
    /// Distance to the coastline in blocks: positive on land, negative at sea.
    pub coast_signed: Vec<f32>,
    /// Distance to the nearest river cell, in blocks.
    pub river_dist: Vec<f32>,
    /// Distance to the nearest lake cell, in blocks; empty without a plateau biome (whose lakes
    /// lie in basins cut down into it).
    pub lake_dist: Vec<f32>,
    /// Glacier ice: its surface per cell, and a little under the ground where there is none
    /// (so it can be interpolated to the ice's edge). Empty if no biome has glaciers.
    pub ice: Vec<f32>,
    /// The ice's thickness per cell, running on negative past its edge with the distance
    /// from it, so the edge can be drawn anywhere between cells.
    pub ice_thick: Vec<f32>,
    /// The regions as laid out: the settings' own, or a fresh layout from the palette.
    pub regions: Vec<Region>,
    /// For a fresh layout, the palette entry each region came from.
    pub region_palette: Vec<Option<usize>>,
    /// Index of the region owning each cell.
    pub owner: Vec<u16>,
    /// The lowland the regions sit in (Y per cell).
    pub lowland: Vec<f32>,
    /// How much of each landform each cell is (0 at sea), indexed by `Landform::index`;
    /// empty for landforms no region has. Where landform objects (formations, outcrops,
    /// pools) may stand.
    pub(crate) landform_w: Vec<Vec<f32>>,
    /// The regions' geometry: which region a point belongs to, and how neighbours blend there.
    pub layout: Layout,
    /// Figures about each region, in the order of `regions`.
    pub region_stats: Vec<RegionStats>,
    /// The river network, as straight pieces.
    pub segs: Vec<RiverSeg>,
    seg_start: Vec<u32>,
    seg_items: Vec<u32>,
    /// The same for plateau gorges, whose walls stand well back from their rivers: segments
    /// within that reach of each cell. Empty without a plateau biome.
    far_start: Vec<u32>,
    far_items: Vec<u32>,
    /// Fine-detail tiles, built on demand. Only a cache: tiles are pure functions of their key.
    pub(crate) tiles: Mutex<(Option<TileKey>, HashMap<(i32, i32), Arc<Tile>>)>,
    /// Figures about the whole build.
    pub stats: ContinentStats,
}

/// Shield-volcano cones: (centre x, centre z, radius, amplitude) in cells → field in [0, 1].
pub(crate) fn cone_field(n: usize, cones: &[(f32, f32, f32, f32)]) -> Vec<f32> {
    (0..n * n)
        .map(|i| {
            let (x, z) = ((i % n) as f32 + 0.5, (i / n) as f32 + 0.5);
            cones.iter().fold(0.0f32, |acc, &(cx, cz, r, a)| {
                let d = ((x - cx).powi(2) + (z - cz).powi(2)).sqrt() / r;
                acc.max(a * libm::powf((1.0 - d).max(0.0), 1.5))
            })
        })
        .collect()
}

impl Continent {
    /// Builds the continent `s` describes: its land and regions, every region's simulation, and
    /// the lakes and rivers of the whole.
    pub fn build(s: &Settings) -> Continent {
        Self::build_cancellable(s, &|| false).expect("never cancelled")
    }

    /// [`Continent::build`], giving up (`None`) as soon as `cancelled` returns true. It is
    /// checked between erosion steps and stages, so a superseded build stops quickly.
    pub fn build_cancellable(s: &Settings, cancelled: &(dyn Fn() -> bool + Sync)) -> Option<Continent> {
        Self::build_with(s, &RegionCache::default(), cancelled)
    }

    /// [`Continent::build_cancellable`], reusing region simulations from `cache` when their
    /// inputs haven't changed, and leaving this build's in it.
    pub fn build_with(s: &Settings, cache: &RegionCache, cancelled: &(dyn Fn() -> bool + Sync)) -> Option<Continent> {
        let t0 = std::time::Instant::now();
        let (grid, st) = (Grid::new(s), &s.stages);

        // The land and its regions, then the ground of every region on its own.
        let (plan, mask_sea) = continent_plan(s, grid, cancelled)?;
        let sims = region_simulations(s, &plan, &mask_sea, cache, cancelled)?;

        // The regions put together over the lowland. All of this reads the land mask's sea. Once
        // the ground is known the sea is let into the fjords carved into it, and everything
        // after this reads that sea.
        let (mut height, hardness, volcanic) = assembled_ground(&plan, &mask_sea, &sims);
        let landform_w = landform_weights(&plan, &mask_sea);
        let (glaciation, precip_mm) = climate(&plan, st, &mask_sea);
        if cancelled() {
            return None;
        }
        let ocean = sea_with_fjords(&grid, &height, mask_sea);

        // The water of the whole. The long lakes are dug before the hydrology, which fills them
        // like any other hollow and then rims every lake. That is the last change to the ground:
        // the ice and the rivers are fitted to it as the hydrology leaves it.
        let along = long_lakes(&plan, st, &ocean, &precip_mm, &glaciation, &mut height);
        let terrain = hydrology(&plan, st, ocean, height, &precip_mm);
        let (ice, ice_thick) = glacier_ice(&plan, &terrain);
        let (river, segs) = river_network(&plan, st, &terrain);
        let (seg_start, seg_items) = index_channels(&grid, &segs);
        let gorge_reach = gorge_reach(&plan);
        let (far_start, far_items) = index_gorges(&grid, &segs, gorge_reach);

        // What the column pass and the tuner read off the finished continent.
        let slope = slopes(&grid, &terrain.height);
        let (coast_dist, coast_relief, coast_signed) = coast_fields(&grid, &terrain.ocean, &terrain.height);
        let (region_stats, stats) = figures(t0, &plan, &sims, &along, &terrain, &coast_dist, segs.len());
        let lake_dist = lake_distances(&grid, &terrain.lake, gorge_reach);
        Some(Continent {
            n: grid.n,
            cell: grid.cell,
            sea: grid.sea,
            height: terrain.height,
            lake: terrain.lake,
            lake_zone: terrain.lake_zone,
            shore: terrain.shore,
            lake_outlets: lake_outlets(&grid, &sims, &along),
            ocean: terrain.ocean,
            flow_km2: terrain.flow,
            river_dist: distance_from(&river, grid.n).iter().map(|d| d * grid.cell).collect(),
            lake_dist,
            ice,
            ice_thick,
            river,
            volcanic,
            hardness,
            glaciation,
            precip_mm,
            slope,
            coast_dist,
            coast_relief,
            coast_signed,
            regions: plan.regions,
            region_palette: plan.region_palette,
            owner: plan.owner,
            lowland: plan.lowland,
            landform_w,
            layout: plan.layout,
            region_stats,
            segs,
            seg_start,
            seg_items,
            far_start,
            far_items,
            tiles: Mutex::new((None, HashMap::new())),
            stats,
        })
    }

    /// Size of the simulated domain in blocks.
    pub fn size(&self) -> f32 {
        self.n as f32 * self.cell
    }

    /// How much of landform `lf` the ground at block (x, z) is, from the cell weights.
    pub(crate) fn landform_weight(&self, lf: Landform, x: f32, z: f32) -> f32 {
        let w = &self.landform_w[lf.index()];
        if w.is_empty() {
            0.0
        } else {
            bilinear(w, self.n, x / self.cell - 0.5, z / self.cell - 0.5)
        }
    }

    /// The region a block position belongs to.
    pub fn region_at(&self, x: f32, z: f32) -> usize {
        self.layout.owner(x, z)
    }

    /// The biome each region is simulated from, as `s` has it now. Column-only values (surface
    /// rules, roughness, climate) are read from here rather than from the cached continent,
    /// which only depends on the simulation's inputs.
    pub fn region_biomes(&self, s: &Settings) -> Vec<Biome> {
        if s.regions.len() == self.regions.len() {
            return s.regions.iter().map(|r| r.biome.clone()).collect();
        }
        let palette = if s.palette.is_empty() { default_palette() } else { s.palette.clone() };
        self.regions
            .iter()
            .zip(&self.region_palette)
            .map(|(r, p)| p.and_then(|p| palette.get(p).cloned()).unwrap_or_else(|| r.biome.clone()))
            .collect()
    }

    /// The glacier ice at block (x, z), if any biome has glaciers: its surface (which may be
    /// below the ground near the ice's edge) and thickness (negative past the edge).
    pub(crate) fn ice_at(&self, x: f32, z: f32) -> Option<(f32, f32)> {
        let (gx, gz) = (x / self.cell - 0.5, z / self.cell - 0.5);
        (!self.ice.is_empty()).then(|| (bilinear(&self.ice, self.n, gx, gz), bilinear(&self.ice_thick, self.n, gx, gz)))
    }

    /// Distance from block (x, z) to the nearest river, in blocks (cell resolution).
    pub(crate) fn river_distance(&self, x: f32, z: f32) -> f32 {
        bilinear(&self.river_dist, self.n, x / self.cell - 0.5, z / self.cell - 0.5)
    }

    /// The nearest river to block (x, z) within a plateau gorge's reach: the distance from its
    /// centre line and its width there (blocks).
    pub(crate) fn gorge_river(&self, x: f32, z: f32) -> Option<(f32, f32)> {
        let (cx, cz) = ((x / self.cell).floor() as i64, (z / self.cell).floor() as i64);
        if self.far_start.is_empty() || cx < 0 || cz < 0 || cx >= self.n as i64 || cz >= self.n as i64 {
            return None;
        }
        let ci = cz as usize * self.n + cx as usize;
        let mut best: Option<(f32, f32)> = None;
        for &k in &self.far_items[self.far_start[ci] as usize..self.far_start[ci + 1] as usize] {
            let s = &self.segs[k as usize];
            let (dx, dz) = (s.bx - s.ax, s.bz - s.az);
            let l2 = dx * dx + dz * dz;
            let t = if l2 > 0.0 { (((x - s.ax) * dx + (z - s.az) * dz) / l2).clamp(0.0, 1.0) } else { 0.0 };
            let (qx, qz) = (s.ax + t * dx - x, s.az + t * dz - z);
            let d = (qx * qx + qz * qz).sqrt();
            let width = lerp(s.wa, s.wb, t);
            if best.is_none_or(|(bd, bw)| d - 0.5 * width < bd - 0.5 * bw) {
                best = Some((d, width));
            }
        }
        best
    }

    /// Distance from block (x, z) to the nearest lake cell's centre (blocks), where plateaus
    /// need it.
    pub(crate) fn lake_distance(&self, x: f32, z: f32) -> f32 {
        if self.lake_dist.is_empty() {
            return f32::INFINITY;
        }
        bilinear(&self.lake_dist, self.n, x / self.cell - 0.5, z / self.cell - 0.5)
    }

    /// The river whose channel is nearest block (x, z), if (x, z) lies in its channel, in its
    /// bank zone or within `RIVER_FADE` beyond that.
    pub fn nearest_river(&self, x: f32, z: f32) -> Option<RiverHit> {
        let (cx, cz) = ((x / self.cell).floor() as i64, (z / self.cell).floor() as i64);
        if cx < 0 || cz < 0 || cx >= self.n as i64 || cz >= self.n as i64 {
            return None;
        }
        let ci = cz as usize * self.n + cx as usize;
        let items = &self.seg_items[self.seg_start[ci] as usize..self.seg_start[ci + 1] as usize];
        let mut best: Option<(f32, RiverHit)> = None;
        for &k in items {
            let s = &self.segs[k as usize];
            let (dx, dz) = (s.bx - s.ax, s.bz - s.az);
            let l2 = dx * dx + dz * dz;
            let t = if l2 > 0.0 { (((x - s.ax) * dx + (z - s.az) * dz) / l2).clamp(0.0, 1.0) } else { 0.0 };
            let (qx, qz) = (s.ax + t * dx - x, s.az + t * dz - z);
            let d = (qx * qx + qz * qz).sqrt();
            let width = lerp(s.wa, s.wb, t);
            let bank = bank_width(width).max(lerp(s.fa, s.fb, t));
            if d >= 0.5 * width + bank + RIVER_FADE {
                continue;
            }
            let score = d - 0.5 * width;
            if best.as_ref().is_none_or(|(b, _)| score < *b) {
                best = Some((
                    score,
                    RiverHit { d, width, bank, surface: lerp(s.sa, s.sb, t), depth: lerp(s.da, s.db, t) },
                ));
            }
        }
        best.map(|(_, h)| h)
    }

    /// Shaded overview of the continent, RGBA, one pixel per cell.
    pub fn map_rgba(&self) -> Vec<u8> {
        let n = self.n;
        let top = self.stats.max_y.max(self.sea + 1.0);
        let ramp: [(f32, [f32; 3]); 6] = [
            (0.0, [112.0, 150.0, 86.0]),
            (0.2, [140.0, 160.0, 96.0]),
            (0.45, [160.0, 146.0, 104.0]),
            (0.7, [138.0, 128.0, 118.0]),
            (0.88, [168.0, 168.0, 168.0]),
            (1.0, [240.0, 242.0, 245.0]),
        ];
        let mut out = vec![0u8; n * n * 4];
        for i in 0..n * n {
            let (x, z) = ((i % n) as f32, (i / n) as f32);
            let h = self.height[i];
            let mut col = if self.ocean[i] {
                let t = ((self.sea - h) / 40.0).clamp(0.0, 1.0);
                [lerp(92.0, 34.0, t), lerp(150.0, 70.0, t), lerp(196.0, 130.0, t)]
            } else {
                let t = ((h - self.sea) / (top - self.sea)).clamp(0.0, 1.0);
                let k = ramp.iter().position(|(p, _)| *p >= t).unwrap_or(ramp.len() - 1).max(1);
                let (p0, c0) = ramp[k - 1];
                let (p1, c1) = ramp[k];
                let f = ((t - p0) / (p1 - p0)).clamp(0.0, 1.0);
                [lerp(c0[0], c1[0], f), lerp(c0[1], c1[1], f), lerp(c0[2], c1[2], f)]
            };
            if !self.ocean[i] {
                // Hillshade, light from the north-west.
                let gx =
                    (bicubic(&self.height, n, x + 1.0, z) - bicubic(&self.height, n, x - 1.0, z)) / (2.0 * self.cell);
                let gz =
                    (bicubic(&self.height, n, x, z + 1.0) - bicubic(&self.height, n, x, z - 1.0)) / (2.0 * self.cell);
                let (nx, ny, nz) = (-gx * 2.0, 1.0, -gz * 2.0);
                let len = (nx * nx + ny * ny + nz * nz).sqrt();
                let (lx, ly, lz) = (-0.6, 0.7, -0.6);
                let lambert = ((nx * lx + ny * ly + nz * lz) / len / 1.08).clamp(0.0, 1.0);
                let shade = 0.55 + 0.6 * lambert;
                for c in &mut col {
                    *c *= shade;
                }
                if self.lake[i].is_finite() {
                    col = [72.0, 124.0, 176.0];
                } else if self.river[i] {
                    col = [64.0, 112.0, 190.0];
                }
            }
            for k in 0..3 {
                out[i * 4 + k] = col[k].clamp(0.0, 255.0) as u8;
            }
            out[i * 4 + 3] = 255;
        }
        out
    }
}

// --- The phases of a build, in the order `Continent::build_with` runs them ---

/// The simulation grid of one build, with the world's scale, sea level and seed: what every
/// phase of a build reads.
#[derive(Clone, Copy)]
struct Grid {
    /// Cells along a side. Every per-cell field holds `n` × `n` values, row by row (x fastest).
    n: usize,
    /// Cells in all: `n` × `n`.
    len: usize,
    /// Blocks per cell.
    cell: f32,
    /// Metres per block.
    mpb: f32,
    /// The area of one cell, in km².
    cell_km2: f32,
    /// Sea level (Y), a whole block.
    sea: f32,
    /// The world's seed.
    seed: u32,
}

impl Grid {
    /// The grid of the continent `s` describes.
    fn new(s: &Settings) -> Grid {
        let (w, rules) = (&s.world, &s.continent);
        let mpb = w.meters_per_block.max(0.05);
        let size = rules.size_blocks;
        // Small worlds get a finer cell, so the simulation always has 128 cells across.
        let cell = rules.cell_blocks.min(size / 128.0).max(4.0);
        let n = ((size / cell).round() as usize).clamp(32, 2048);
        let cell_km2 = (cell * mpb / 1000.0).powi(2);
        Grid { n, len: n * n, cell, mpb, cell_km2, sea: w.sea_level.round(), seed: s.seed }
    }

    /// The column and row of cell `i`.
    fn xz(&self, i: usize) -> (f32, f32) {
        ((i % self.n) as f32, (i / self.n) as f32)
    }

    /// Block (x, z) of the centre of cell `i`.
    fn centre(&self, i: usize) -> (f32, f32) {
        (((i % self.n) as f32 + 0.5) * self.cell, ((i / self.n) as f32 + 0.5) * self.cell)
    }
}

/// The plan of one continent: the grid it is built on, its regions, the cells each region owns
/// and the lowland the regions sit in. All of it is settled before any ground is made.
struct Plan {
    /// The grid the continent is built on.
    grid: Grid,
    /// The regions: the settings' own, or a fresh layout from the palette.
    regions: Vec<Region>,
    /// For a fresh layout, the palette entry each region came from.
    region_palette: Vec<Option<usize>>,
    /// The regions' geometry: which region a point belongs to, and how neighbours blend there.
    layout: Layout,
    /// Index of the region owning each cell.
    owner: Vec<u16>,
    /// The lowland the regions sit in (Y per cell).
    lowland: Vec<f32>,
    /// Whether each cell is a border cell: land with a neighbour in another region.
    border: Vec<bool>,
}

impl Plan {
    /// The biome of the region that owns cell `i`.
    fn biome(&self, i: usize) -> &Biome {
        &self.regions[self.owner[i] as usize].biome
    }

    /// The flow (km²) a channel needs to be a river at cell `i`, by its biome's rules.
    fn river_km2(&self, i: usize) -> f32 {
        let b = self.biome(i);
        b.engine.river_area_km2 / b.water.rivers.max(0.05)
    }
}

/// The plan of the continent `s` describes, on `grid`: its land, its regions (the settings'
/// own, or a fresh layout rolled from the palette when the settings have none), the cells each
/// region owns and the lowland between them. Returns the plan with the land mask's sea, a flag
/// per cell. `None` if cancelled.
fn continent_plan(s: &Settings, grid: Grid, cancelled: &(dyn Fn() -> bool + Sync)) -> Option<(Plan, Vec<bool>)> {
    let Grid { n, cell, mpb, sea, seed, .. } = grid;
    let rules = &s.continent;
    let size = rules.size_blocks;
    let land = layout::land(seed, rules, n, cancelled)?;
    let (regions, region_palette) = if s.regions.is_empty() {
        let palette = if s.palette.is_empty() { default_palette() } else { s.palette.clone() };
        let (r, from) = layout::roll(seed, rules, mpb, &palette, &land, n, cell);
        (r, from.into_iter().map(Some).collect())
    } else {
        (s.regions.clone(), vec![None; s.regions.len()])
    };
    let lay = Layout::new(&regions, seed, rules, mpb, n, cell);
    let owner = lay.owners();
    if cancelled() {
        return None;
    }
    let (lowland, border) = layout::lowland(&land, &owner, n, sea, rules.lowland_m / mpb, 0.15 * size / cell);
    Some((Plan { grid, regions, region_palette, layout: lay, owner, lowland, border }, land.ocean))
}

/// One region's simulation as `region::simulate` returns it: the simulation, the key it is
/// cached under and whether it came from the cache.
type Simulated = (Arc<RegionSim>, u128, bool);

/// Every region simulated on its own, in parallel: each from its own biome, on the cells `plan`
/// gives it, over the lowland and beside the land mask's sea (`ocean`). A simulation `cache`
/// holds for the same inputs is reused, this build's are left in it, and those that neither
/// this build nor the one before used are dropped from it. Returns one simulation per region,
/// in the order of the regions. `None` if cancelled.
fn region_simulations(
    s: &Settings,
    plan: &Plan,
    ocean: &[bool],
    cache: &RegionCache,
    cancelled: &(dyn Fn() -> bool + Sync),
) -> Option<Vec<Simulated>> {
    let Grid { n, cell, mpb, sea, seed, .. } = plan.grid;
    let half_cells = 0.5 * s.continent.blend_m / mpb / cell;
    let sims = plan
        .regions
        .par_iter()
        .enumerate()
        .map(|(k, region)| {
            let inp = RegionInput {
                n,
                cell,
                mpb,
                seed,
                stages: &s.stages,
                ocean,
                owner: &plan.owner,
                lowland: &plan.lowland,
                half_cells,
                sea,
                k: k as u16,
                region,
            };
            region::simulate(&inp, cache, cancelled)
        })
        .collect::<Option<Vec<_>>>()?;
    region::keep_only(cache, &sims.iter().map(|s| s.1).collect::<Vec<_>>());
    Some(sims)
}

/// The regions' simulations put together, as `(height, hardness, volcanic)` per cell: each
/// region's relief over the lowland, eased down across borders, and a sea floor that deepens
/// away from the land; the rock's hardness, which is the biome's own outside the square its
/// region was simulated on; and how volcanic the cell is. `ocean` is the land mask's sea and
/// `sims` the regions' simulations, in the order of the regions.
fn assembled_ground(plan: &Plan, ocean: &[bool], sims: &[Simulated]) -> (Vec<f32>, Vec<f32>, Vec<f32>) {
    let Grid { n, len, cell, sea, .. } = plan.grid;
    let (regions, owner, lowland) = (&plan.regions, &plan.owner, &plan.lowland);
    // Right at a border the ground is the lowland itself, which falls all the way to the
    // sea along the borders, so water leaving a region never pools there.
    let land_dist = distance_from(&ocean.iter().map(|o| !o).collect::<Vec<_>>(), n);
    let to_border = distance_from(&plan.border, n);
    let mut height = vec![0.0f32; len];
    let mut hardness = vec![0.0f32; len];
    let mut volcanic = vec![0.0f32; len];
    for i in 0..len {
        let k = owner[i] as usize;
        let sim = &sims[k].0;
        let l = sim.local(n, i);
        hardness[i] = l.map_or(regions[k].biome.inputs.hardness, |l| sim.hardness[l]);
        volcanic[i] = l.map_or(0.0, |l| sim.volcanic[l]);
        height[i] = if ocean[i] {
            sea - (3.0 + land_dist[i] * cell * 0.06).min(48.0)
        } else {
            let own = l.map_or(lowland[i] + 1.0, |l| sim.height[l]);
            let (x, z) = plan.grid.centre(i);
            let w = plan.layout.blend(x, z).of(k) * smoothstep(0.0, 2.0, to_border[i]);
            lowland[i] + 1.0 + w * (own - lowland[i] - 1.0)
        };
    }
    (height, hardness, volcanic)
}

/// How much of each landform each cell is, indexed by `Landform::index`: the blend weights, at
/// the cell's centre, of the regions with that landform, and 0 at sea. The field of a landform
/// no region has is empty. `ocean` is the land mask's sea.
fn landform_weights(plan: &Plan, ocean: &[bool]) -> Vec<Vec<f32>> {
    let (len, regions) = (plan.grid.len, &plan.regions);
    Landform::ALL
        .iter()
        .map(|&lf| {
            if !regions.iter().any(|r| r.biome.landform == lf) {
                return Vec::new();
            }
            (0..len)
                .into_par_iter()
                .map(|i| {
                    if ocean[i] {
                        return 0.0;
                    }
                    let (x, z) = plan.grid.centre(i);
                    plan.layout
                        .blend(x, z)
                        .iter()
                        .filter(|&(k, _)| regions[k].biome.landform == lf)
                        .map(|(_, w)| w)
                        .sum()
                })
                .collect()
        })
        .collect()
}

/// The climate each cell takes from its region's biome, as `(glaciation, precip_mm)`: how hard
/// past ice worked it, which is 0 at sea and everywhere when the glaciation stage is off, and
/// its rainfall in mm/yr, at least 20. `ocean` is the land mask's sea.
fn climate(plan: &Plan, st: &Stages, ocean: &[bool]) -> (Vec<f32>, Vec<f32>) {
    let len = plan.grid.len;
    let glaciation: Vec<f32> =
        (0..len).map(|i| if ocean[i] || !st.glaciation { 0.0 } else { plan.biome(i).inputs.glaciation }).collect();
    let precip_mm: Vec<f32> = (0..len).map(|i| plan.biome(i).inputs.precipitation_mm.max(20.0)).collect();
    (glaciation, precip_mm)
}

/// The sea with its fjords: ground carved below the sea (fjords) that the open sea reaches is
/// sea. Takes the land mask's sea, `ocean`, and returns it with those cells added: every cell
/// beside a sea cell whose `height` lies more than a block under sea level, and on from there.
fn sea_with_fjords(grid: &Grid, height: &[f32], mut ocean: Vec<bool>) -> Vec<bool> {
    let Grid { n, len, sea, .. } = *grid;
    let mut queue: std::collections::VecDeque<usize> = (0..len).filter(|&i| ocean[i]).collect();
    while let Some(c) = queue.pop_front() {
        let (cx, cz) = ((c % n) as i64, (c / n) as i64);
        for (dx, dz) in [(1i64, 0i64), (-1, 0), (0, 1), (0, -1)] {
            let (x, z) = (cx + dx, cz + dz);
            if x < 0 || z < 0 || x >= n as i64 || z >= n as i64 {
                continue;
            }
            let j = z as usize * n + x as usize;
            if !ocean[j] && height[j] < sea - 1.0 {
                ocean[j] = true;
                queue.push_back(j);
            }
        }
    }
    ocean
}

/// Long lakes along the main rivers, where the water rules ask for them. Digs them into
/// `height` (see `lakes::river_lakes`) and returns what was made, which is nothing when the
/// lakes stage is off. `ocean` is the sea with its fjords; `precip_mm` and `glaciation` are the
/// climate of each cell.
fn long_lakes(
    plan: &Plan,
    st: &Stages,
    ocean: &[bool],
    precip_mm: &[f32],
    glaciation: &[f32],
    height: &mut [f32],
) -> RiverLakes {
    let Grid { n, cell, mpb, cell_km2, seed, .. } = plan.grid;
    // Over the whole continent, so they lie on the big rivers wherever they run (often
    // along the lowlands between regions), each place by its own biome's rules.
    if st.lakes {
        let land: Vec<bool> = ocean.iter().map(|o| !o).collect();
        let ground = crate::lakes::Ground {
            n,
            ocean,
            core: &land,
            precip_mm,
            glaciation,
            cell_km2,
            cell_blocks: cell,
            mpb,
            river_km2: 0.0,
            max_dam: 0.0,
            seed: seed ^ 0x21F0,
        };
        let rules = |i: usize| {
            let b = plan.biome(i);
            crate::lakes::AlongRules {
                share: b.water.river_lakes,
                size_m: b.water.lake_size_m,
                river_km2: plan.river_km2(i),
            }
        };
        crate::lakes::river_lakes(height, &ground, &rules)
    } else {
        crate::lakes::RiverLakes::default()
    }
}

/// The finished ground of the whole continent and the water on it: the sea, the heights with
/// the lakes' rims, the lakes, and where the rain drains and how much of it. The ice and the
/// rivers are fitted to it, and nothing changes it.
struct Terrain {
    /// Whether each cell is sea: the land mask's sea, and the fjords the open sea reaches.
    ocean: Vec<bool>,
    /// Terrain Y per cell.
    height: Vec<f32>,
    /// Lake surface Y per cell, NaN where there is no lake.
    lake: Vec<f32>,
    /// Heights with lake cells raised to a block under their water, for shorelines.
    shore: Vec<f32>,
    /// 1 within `lakes::RIM_RINGS` cells of a lake, else 0 (see `ground_at`).
    lake_zone: Vec<f32>,
    /// The cells from the outlets upward: a cell's receiver always comes before it.
    order: Vec<u32>,
    /// The cell each cell drains to: itself for the sea and for a cell with no lower neighbour.
    recv: Vec<u32>,
    /// Rain-weighted upstream area in km² (at 1000 mm/yr).
    flow: Vec<f32>,
}

impl Terrain {
    /// The ground the column pass puts under a river at block (x, z): the continent surface,
    /// interpolated the same way (fine detail fades out along rivers there).
    fn ground(&self, grid: &Grid, x: f32, z: f32) -> f32 {
        ground_at(&self.height, &self.shore, &self.lake_zone, grid.n, x / grid.cell - 0.5, z / grid.cell - 0.5).0
    }
}

/// The hydrology of the whole continent: lakes at their spill level, the routing of the flow,
/// and the discharge. Takes the sea and the ground as the long lakes leave them. Every hollow
/// is filled to its spill level and kept as a lake where it is deeper than its biome's least
/// lake depth (nowhere when the lakes stage is off), every lake gets its rim, and the rain
/// (`precip_mm`) is routed downhill over the result and added up along the way. Returns the
/// finished terrain.
fn hydrology(plan: &Plan, st: &Stages, ocean: Vec<bool>, mut height: Vec<f32>, precip_mm: &[f32]) -> Terrain {
    let Grid { n, len, cell_km2, .. } = plan.grid;
    let lakefill = priority_flood(&height, n, &ocean, 0.0);
    let lake: Vec<f32> = (0..len)
        .map(|i| {
            let depth = lakefill.filled[i] - height[i];
            if st.lakes && !ocean[i] && depth > plan.biome(i).engine.lake_min_depth.max(0.05) {
                lakefill.filled[i]
            } else {
                f32::NAN
            }
        })
        .collect();
    // Every lake, natural or dammed, gets a rim two cells thick a block above its water, so
    // the ground interpolated around it holds the water without walls (see
    // `lakes::RIM_RINGS` and `ground_at`). The lake keeps the level found above.
    {
        let r = crate::lakes::RIM_RINGS as i64;
        let mut rim = height.clone();
        for c in 0..len {
            let l = lake[c];
            if !l.is_finite() {
                continue;
            }
            let (cx, cz) = ((c % n) as i64, (c / n) as i64);
            for z in (cz - r).max(0)..=(cz + r).min(n as i64 - 1) {
                for x in (cx - r).max(0)..=(cx + r).min(n as i64 - 1) {
                    let i = z as usize * n + x as usize;
                    if !ocean[i] && !lake[i].is_finite() {
                        rim[i] = rim[i].max(l + 1.0);
                    }
                }
            }
        }
        height = rim;
    }
    let shore: Vec<f32> =
        (0..len).map(|i| if lake[i].is_finite() { height[i].max(lake[i] - 1.0) } else { height[i] }).collect();
    let lake_zone =
        max_filter(&lake.iter().map(|l| l.is_finite() as u8 as f32).collect::<Vec<_>>(), n, crate::lakes::RIM_RINGS);
    let routed = priority_flood(&height, n, &ocean, 1e-3);
    let (recv, _) = receivers(&routed.filled, n, &ocean);
    let mut flow: Vec<f32> = precip_mm.iter().map(|p| cell_km2 * (p / 1000.0).max(0.02)).collect();
    for &c in routed.order.iter().rev() {
        let (c, r) = (c as usize, recv[c as usize] as usize);
        if r != c {
            flow[r] += flow[c];
        }
    }
    Terrain { ocean, height, lake, shore, lake_zone, order: routed.order, recv, flow }
}

/// Glacier ice, as `(ice, ice_thick)` per cell: the ice's surface, and a little under the
/// ground where there is none; and its thickness, running on negative past its edge with the
/// distance from it. Both are empty if no biome has glaciers, or if no ice forms.
fn glacier_ice(plan: &Plan, terrain: &Terrain) -> (Vec<f32>, Vec<f32>) {
    let Grid { n, len, cell, mpb, sea, .. } = plan.grid;
    let Terrain { ocean, height, order, recv, .. } = terrain;
    if plan.regions.iter().any(|r| r.biome.water.glaciers > 0.0) {
        let climate = |i: usize| {
            let b = plan.biome(i);
            (b.inputs.temperature_c, b.engine.lapse_c_per_km, b.engine.snowline_c, b.water.glaciers)
        };
        let surface = crate::glacier::glaciers(height, ocean, recv, order, n, cell, sea, mpb, &climate);
        if surface.iter().any(|s| s.is_finite()) {
            let has: Vec<bool> = surface.iter().map(|s| s.is_finite()).collect();
            let d = distance_from(&has, n);
            let top = (0..len).map(|i| if has[i] { surface[i] } else { height[i] - 4.0 / mpb }).collect();
            let t = (0..len)
                .map(|i| if has[i] { (surface[i] - height[i]).max(1.0 / mpb) } else { -(2.0 + 8.0 * d[i]) / mpb })
                .collect();
            (top, t)
        } else {
            (Vec::new(), Vec::new())
        }
    } else {
        (Vec::new(), Vec::new())
    }
}

/// The river network of the whole continent, as `(river, segs)`: whether each cell holds a
/// river, and the network as straight pieces whose water surface only goes downhill. It is
/// fitted to the finished terrain, and there is none when the rivers stage is off.
fn river_network(plan: &Plan, st: &Stages, terrain: &Terrain) -> (Vec<bool>, Vec<RiverSeg>) {
    let grid = &plan.grid;
    let nodes = river_nodes(plan, st, terrain);
    // The bends are shaped by the gradients between the surfaces at the nodes. Tracing the
    // courses then lowers those surfaces to the ground between the nodes, and the segments
    // end on the lowered ones.
    let mut surf = node_surfaces(grid, terrain, &nodes);
    let bends = meanders(plan, terrain, &nodes, &surf);
    let (course_of, courses) = river_courses(grid, terrain, &nodes, &bends, &mut surf);
    let segs = river_segments(&terrain.recv, &nodes, &bends, &surf, &course_of, &courses);
    (nodes.river, segs)
}

/// The nodes of the river network, one per cell: a river cell's channel runs from its own node
/// to the node of the cell it drains to.
struct Nodes {
    /// Whether each cell holds a river: land whose flow reaches its biome's river threshold.
    river: Vec<bool>,
    /// The river cell with the most flow of those draining into each cell: its main stem
    /// upstream. `u32::MAX` if no river cell drains into it.
    main: Vec<u32>,
    /// Block x of each node.
    px: Vec<f32>,
    /// Block z of each node.
    pz: Vec<f32>,
    /// The channel's width at each node, in blocks.
    width: Vec<f32>,
    /// Depth of the channel's middle below the water at each node, in blocks.
    depth: Vec<f32>,
    /// The level (Y) the water may not drop below at each node: that of the next lake
    /// downstream, or the sea's.
    floor_lvl: Vec<f32>,
}

/// The nodes of the river network on the finished terrain: which cells hold a river (none when
/// the rivers stage is off), each cell's main stem upstream, where the nodes lie, and the
/// channel's width, depth and lowest water level at each.
fn river_nodes(plan: &Plan, st: &Stages, terrain: &Terrain) -> Nodes {
    let Grid { len, mpb, sea, .. } = plan.grid;
    let Terrain { ocean, lake, order, recv, flow, .. } = terrain;
    let river: Vec<bool> = (0..len).map(|i| st.rivers && !ocean[i] && flow[i] >= plan.river_km2(i)).collect();
    let mut main = vec![u32::MAX; len];
    let mut best = vec![0.0f32; len];
    for c in 0..len {
        let r = recv[c] as usize;
        if river[c] && r != c && flow[c] > best[r] {
            best[r] = flow[c];
            main[r] = c as u32;
        }
    }
    let (px, pz) = node_positions(&plan.grid, terrain, &river, &main);
    // Width and depth from discharge (hydraulic geometry), converted to blocks.
    let width: Vec<f32> =
        (0..len).map(|i| (3.0 * flow[i].sqrt() * plan.biome(i).engine.river_width).max(1.5) / mpb).collect();
    let depth: Vec<f32> = flow.iter().map(|q| (0.8 + 0.5 * libm::powf(*q, 0.35)) / mpb).collect();
    // A river may not drop below the next lake downstream before it reaches it.
    let mut floor_lvl = vec![sea; len];
    for &c in order {
        let (c, r) = (c as usize, recv[c as usize] as usize);
        if r != c {
            floor_lvl[c] = if lake[r].is_finite() { lake[r] } else { floor_lvl[r] };
        }
    }
    Nodes { river, main, px, pz, width, depth, floor_lvl }
}

/// Node positions, as `(px, pz)` in blocks: jittered cell centres, then smoothed along the
/// network so channels don't follow the 8 grid directions. `river` says which cells hold a
/// river and `main` gives each cell's main stem upstream.
fn node_positions(grid: &Grid, terrain: &Terrain, river: &[bool], main: &[u32]) -> (Vec<f32>, Vec<f32>) {
    let Grid { len, cell, seed, .. } = *grid;
    let (ocean, recv) = (&terrain.ocean, &terrain.recv);
    let mut px = vec![0.0f32; len];
    let mut pz = vec![0.0f32; len];
    for i in 0..len {
        let (x, z) = grid.xz(i);
        let (jx, jz) = if ocean[i] {
            (0.0, 0.0)
        } else {
            (hash01(x as i32, z as i32, seed ^ 0xB0) - 0.5, hash01(x as i32, z as i32, seed ^ 0xB1) - 0.5)
        };
        px[i] = (x + 0.5 + 0.5 * jx) * cell;
        pz[i] = (z + 0.5 + 0.5 * jz) * cell;
    }
    for _ in 0..2 {
        let (ox, oz) = (px.clone(), pz.clone());
        for c in 0..len {
            let r = recv[c] as usize;
            if !river[c] || r == c {
                continue;
            }
            let (mut sx, mut sz, mut ws) = (0.5 * ox[c] + 0.25 * ox[r], 0.5 * oz[c] + 0.25 * oz[r], 0.75);
            if main[c] != u32::MAX {
                let d = main[c] as usize;
                sx += 0.25 * ox[d];
                sz += 0.25 * oz[d];
                ws += 0.25;
            }
            px[c] = sx / ws;
            pz[c] = sz / ws;
        }
    }
    (px, pz)
}

/// How far below the ground a river's water sits, in blocks, where its channel is `depth` deep
/// in the middle.
fn margin(depth: f32) -> f32 {
    0.5 + 0.5 * depth
}

/// The water surface (Y) at each river node, NaN elsewhere. In a lake it is the lake's level;
/// anywhere else the water sits a little below the ground, which is the lower of the cell's
/// height and the ground where the node lies. It is never below the node's floor level or the
/// sea, and never above a surface upstream of it.
fn node_surfaces(grid: &Grid, terrain: &Terrain, nodes: &Nodes) -> Vec<f32> {
    let Grid { len, sea, .. } = *grid;
    let Terrain { height, lake, order, recv, .. } = terrain;
    let Nodes { river, px, pz, depth, floor_lvl, .. } = nodes;
    let ground = |x: f32, z: f32| terrain.ground(grid, x, z);
    let mut surf = vec![f32::NAN; len];
    for c in 0..len {
        if river[c] {
            let s0 = if lake[c].is_finite() { lake[c] } else { height[c].min(ground(px[c], pz[c])) - margin(depth[c]) };
            surf[c] = s0.max(floor_lvl[c]).max(sea);
        }
    }
    // Water surfaces only go downhill.
    for &c in order.iter().rev() {
        let (c, r) = (c as usize, recv[c as usize] as usize);
        if river[c] && r != c && river[r] {
            surf[r] = surf[r].min(surf[c]);
        }
    }
    surf
}

/// The bends of the river network, a value per node: rivers on gentle gradients swing from
/// side to side.
struct Meanders {
    /// The direction from each node to its receiver's, as a unit vector.
    dir: Vec<(f32, f32)>,
    /// How far the channel swings to either side at each node, in blocks.
    amp: Vec<f32>,
    /// The length of one swing there and back at each node, in blocks.
    wavelength: Vec<f32>,
    /// Where in its swing the channel is at each node, in radians.
    phase: Vec<f32>,
}

/// Meanders: rivers on gentle gradients swing from side to side. Returns the direction, the
/// bend's amplitude and wavelength, and the phase at each node. `surf` is the water surface at
/// the nodes, whose fall to the next node is the gradient.
fn meanders(plan: &Plan, terrain: &Terrain, nodes: &Nodes, surf: &[f32]) -> Meanders {
    let Grid { len, cell, sea, seed, .. } = plan.grid;
    let Terrain { lake, order, recv, .. } = terrain;
    let Nodes { river, px, pz, width, .. } = nodes;
    // Everything is a per-node value, so a tributary's last point is exactly its
    // receiver's point and bends stay continuous through every confluence.
    let mut dir = vec![(0.0f32, 0.0f32); len];
    let mut amp = vec![0.0f32; len];
    let mut wavelength = vec![1.0f32; len];
    for c in 0..len {
        let r = recv[c] as usize;
        if !river[c] || r == c {
            continue;
        }
        let (dx, dz) = (px[r] - px[c], pz[r] - pz[c]);
        let l = (dx * dx + dz * dz).sqrt().max(1e-3);
        dir[c] = (dx / l, dz / l);
        // Meander wavelength is roughly 11 channel widths in real rivers.
        wavelength[c] = (11.0 * width[c]).max(48.0);
        let grad = (surf[c] - if river[r] { surf[r] } else { sea }).max(0.0) / l;
        let flat = 1.0 - smoothstep(0.002, 0.015, grad);
        if !lake[c].is_finite() {
            // Real meanders swing about half a wavelength (sinuosity ~1.5).
            amp[c] = plan.biome(c).engine.meander * flat * (3.0 * width[c] + 6.0).min(0.8 * cell);
        }
    }
    // Phase accumulated downstream-to-upstream from the sea, with some irregularity.
    let mut phase = vec![0.0f32; len];
    for &c in order {
        let (c, r) = (c as usize, recv[c as usize] as usize);
        if river[c] && r != c {
            let l = ((px[r] - px[c]).powi(2) + (pz[r] - pz[c]).powi(2)).sqrt();
            let jitter = 0.7 + 0.6 * hash01(c as i32, 7, seed ^ 0x3EA);
            phase[c] = phase[r] + std::f32::consts::TAU * l / wavelength[c] * jitter;
        }
    }
    Meanders { dir, amp, wavelength, phase }
}

/// Where the segment out of node `c` goes: its centreline at t in [0, 1], and the receiver's
/// bend amplitude, width and depth that it blends into. `recv` is the cell each cell drains to.
fn path(c: usize, recv: &[u32], nodes: &Nodes, bends: &Meanders) -> (impl Fn(f32) -> (f32, f32), f32, f32, f32) {
    let Nodes { river, main, px, pz, width, depth, .. } = nodes;
    let Meanders { dir, amp, phase, .. } = bends;
    let node_dir = |i: usize, fallback: (f32, f32)| if river[i] && recv[i] as usize != i { dir[i] } else { fallback };
    let r = recv[c] as usize;
    let (dc, dr) = (dir[c], node_dir(r, dir[c]));
    let (ar, phr) = if river[r] { (amp[r], phase[r]) } else { (0.0, phase[c]) };
    let (wb, db) = if river[r] && main[r] == c as u32 { (width[r], depth[r]) } else { (width[c], depth[c]) };
    let (ac, phc) = (amp[c], phase[c]);
    let (pxc, pzc, pxr, pzr) = (px[c], pz[c], px[r], pz[r]);
    let point = move |t: f32| {
        let (bx, bz) = (lerp(pxc, pxr, t), lerp(pzc, pzr, t));
        let (dx, dz) = (lerp(dc.0, dr.0, t), lerp(dc.1, dr.1, t));
        let l = (dx * dx + dz * dz).sqrt().max(1e-3);
        let off = lerp(ac, ar, t) * libm::sinf(lerp(phc, phr, t));
        (bx - dz / l * off, bz + dx / l * off)
    };
    (point, ar, wb, db)
}

/// The course of one segment of river, from its node towards its receiver's: the points along
/// it and the water surface at each.
struct Course {
    /// The points, as block (x, z), from the segment's own node downstream.
    pts: Vec<(f32, f32)>,
    /// The water surface (Y) at each point.
    s: Vec<f32>,
    /// Pieces the whole segment was split into (more than `pts` - 1 if it met the sea).
    k: usize,
    /// Whether the segment met the sea and ends at the shore.
    mouth: bool,
}

/// The water surface along each river, following the ground. Returns `(course_of, courses)`:
/// for each cell the number of its segment's course in `courses`, or `u32::MAX` if it has none.
/// `surf` is the water surface at the nodes; where a course comes down below the surface of the
/// node it flows into, that node's surface is lowered to it.
fn river_courses(
    grid: &Grid,
    terrain: &Terrain,
    nodes: &Nodes,
    bends: &Meanders,
    surf: &mut [f32],
) -> (Vec<u32>, Vec<Course>) {
    let Grid { len, sea, .. } = *grid;
    let Terrain { ocean, lake, order, recv, .. } = terrain;
    let Nodes { river, px, pz, depth, floor_lvl, .. } = nodes;
    let (amp, wavelength) = (&bends.amp, &bends.wavelength);
    let ground = |x: f32, z: f32| terrain.ground(grid, x, z);
    // Between nodes a channel crosses ground the nodes don't see: a concave valley floor
    // sags below the straight line between them, and meanders swing across the valley.
    // Walking each segment downstream, the surface never stands higher than the ground
    // there allows, so the water always lies in a channel rather than on a bank or a
    // wall. A river that reaches the sea ends at the shore.
    let mut course_of = vec![u32::MAX; len];
    let mut courses: Vec<Course> = Vec::new();
    for &c in order.iter().rev() {
        let (c, r) = (c as usize, recv[c as usize] as usize);
        if !river[c] || r == c || (lake[c].is_finite() && (lake[r].is_finite() || ocean[r])) {
            continue; // not a river, or fully under lake water
        }
        let (point, ar, _, db) = path(c, recv, nodes, bends);
        let l = ((px[r] - px[c]).powi(2) + (pz[r] - pz[c]).powi(2)).sqrt();
        // Enough pieces to draw the bends smoothly (about 8 per wavelength, scaled by how
        // big the bend is so faint meanders stay cheap), and to follow the ground where a
        // straight surface would stand above it half-way, or where the river meets the sea.
        let bend = smoothstep(0.5, 6.0, amp[c].max(ar));
        let k_bend = (l * 8.0 * bend / wavelength[c]).ceil() as usize;
        let (mx, mz) = point(0.5);
        let s_end = if river[r] { surf[r] } else { sea };
        let sags = ground(mx, mz) - margin(0.5 * (depth[c] + db)) < 0.5 * (surf[c] + s_end);
        let k_ground = if sags || ocean[r] { (l / 12.0).ceil() as usize } else { 1 };
        let k = k_bend.max(k_ground).clamp(1, 16);
        let floor = floor_lvl[c].max(sea);
        let mut run = surf[c];
        let (mut pts, mut sv) = (vec![point(0.0)], vec![run]);
        let mut mouth = false;
        for j in 1..=k {
            let t = j as f32 / k as f32;
            let p = point(t);
            let g = ground(p.0, p.1);
            if ocean[r] && g < sea + 0.5 {
                pts.push(p);
                sv.push(sea);
                mouth = true;
                break;
            }
            // Inside the lake it flows out of, the surface is the lake's.
            if !(lake[c].is_finite() && g < lake[c] + 0.25) {
                run = run.min(g - margin(lerp(depth[c], db, t)));
            }
            run = run.max(floor);
            pts.push(p);
            sv.push(run);
        }
        if river[r] && !mouth {
            surf[r] = surf[r].min(*sv.last().unwrap());
        }
        course_of[c] = courses.len() as u32;
        courses.push(Course { pts, s: sv, k, mouth });
    }
    (course_of, courses)
}

/// The river network as straight pieces: every course cut at its points, cell by cell and
/// downstream along each course, with the channel's width, depth and floodplain blending from
/// its own node's to its receiver's. `recv` is the cell each cell drains to, `surf` the water
/// surface at the nodes once the courses are traced, and `course_of` and `courses` what
/// `river_courses` returns.
fn river_segments(
    recv: &[u32],
    nodes: &Nodes,
    bends: &Meanders,
    surf: &[f32],
    course_of: &[u32],
    courses: &[Course],
) -> Vec<RiverSeg> {
    let Nodes { river, width, depth, .. } = nodes;
    let (amp, len) = (&bends.amp, course_of.len());
    let mut segs = Vec::new();
    for c in 0..len {
        let Some(cr) = courses.get(course_of[c] as usize) else { continue };
        let r = recv[c] as usize;
        let (_, ar, wb, db) = path(c, recv, nodes, bends);
        let last = cr.pts.len() - 1;
        // The floodplain covers the meander belt.
        let meanders = amp[c].max(ar) > 0.5;
        for j in 1..=last {
            let (t0, t1) = ((j - 1) as f32 / cr.k as f32, j as f32 / cr.k as f32);
            // Every segment into a node ends at that node's (lowest) surface.
            let sb = if j == last && river[r] && !cr.mouth { surf[r] } else { cr.s[j] };
            segs.push(RiverSeg {
                ax: cr.pts[j - 1].0,
                az: cr.pts[j - 1].1,
                bx: cr.pts[j].0,
                bz: cr.pts[j].1,
                sa: cr.s[j - 1],
                sb,
                wa: lerp(width[c], wb, t0),
                wb: lerp(width[c], wb, t1),
                da: lerp(depth[c], db, t0),
                db: lerp(depth[c], db, t1),
                fa: if meanders { lerp(amp[c], ar, t0) + 2.0 } else { 0.0 },
                fb: if meanders { lerp(amp[c], ar, t1) + 2.0 } else { 0.0 },
            });
        }
    }
    segs
}

/// Spatial index: which segments can affect each cell. A segment reaches as far as its channel,
/// its bank zone or floodplain and `RIVER_FADE` beyond that, with two blocks to spare. Returns
/// the index as `index_segments` lays it out.
fn index_channels(grid: &Grid, segs: &[RiverSeg]) -> (Vec<u32>, Vec<u32>) {
    index_segments(segs, grid.n, grid.cell, |sg| {
        let wmax = sg.wa.max(sg.wb);
        0.5 * wmax + bank_width(wmax).max(sg.fa.max(sg.fb)) + RIVER_FADE + 2.0
    })
}

/// How far from a river's centre line the plateau gorges reach, in blocks: the farthest any
/// plateau region's can (see `plateau::reach`), and 0 if no region is a plateau.
fn gorge_reach(plan: &Plan) -> f32 {
    let (regions, mpb) = (&plan.regions, plan.grid.mpb);
    regions
        .iter()
        .filter(|r| r.biome.landform == Landform::Plateau)
        .map(|r| crate::plateau::reach(&r.biome.plateau, mpb))
        .fold(0.0f32, f32::max)
}

/// The spatial index as far as plateau gorges reach: for each cell, the segments whose channel
/// is within `gorge_reach` of it, laid out like `index_channels`. Empty if `gorge_reach` is 0.
fn index_gorges(grid: &Grid, segs: &[RiverSeg], gorge_reach: f32) -> (Vec<u32>, Vec<u32>) {
    if gorge_reach > 0.0 {
        index_segments(segs, grid.n, grid.cell, |sg| 0.5 * sg.wa.max(sg.wb) + gorge_reach)
    } else {
        (Vec::new(), Vec::new())
    }
}

/// The slope of the ground at each cell: its gradient's magnitude in blocks per block, from
/// the heights of the cells on either side (the cell's own at the grid's edge).
fn slopes(grid: &Grid, height: &[f32]) -> Vec<f32> {
    let Grid { n, len, cell, .. } = *grid;
    (0..len)
        .map(|i| {
            let (x, z) = ((i % n) as i64, (i / n) as i64);
            let at =
                |x: i64, z: i64| height[(z.clamp(0, n as i64 - 1) as usize) * n + x.clamp(0, n as i64 - 1) as usize];
            let gx = (at(x + 1, z) - at(x - 1, z)) / (2.0 * cell);
            let gz = (at(x, z + 1) - at(x, z - 1)) / (2.0 * cell);
            (gx * gx + gz * gz).sqrt()
        })
        .collect()
}

/// The coast as the column pass reads it, as `(coast_dist, coast_relief, coast_signed)` per
/// cell: the distance to the nearest sea cell in blocks, the highest ground within two cells,
/// and the distance to the coastline in blocks, positive on land and negative at sea.
fn coast_fields(grid: &Grid, ocean: &[bool], height: &[f32]) -> (Vec<f32>, Vec<f32>, Vec<f32>) {
    let Grid { n, len, cell, .. } = *grid;
    let coast_dist: Vec<f32> = distance_from(ocean, n).iter().map(|d| d * cell).collect();
    let coast_relief = max_filter(height, n, 2);
    let to_land = distance_from(&ocean.iter().map(|o| !o).collect::<Vec<_>>(), n);
    let coast_signed: Vec<f32> = (0..len).map(|i| coast_dist[i] - to_land[i] * cell).collect();
    (coast_dist, coast_relief, coast_signed)
}

/// Distance from each cell to the nearest lake cell, in blocks, where plateaus need it: empty
/// if `gorge_reach` is 0. `lake` is the lake surface per cell, NaN where there is no lake.
fn lake_distances(grid: &Grid, lake: &[f32], gorge_reach: f32) -> Vec<f32> {
    let (n, cell) = (grid.n, grid.cell);
    if gorge_reach > 0.0 {
        distance_from(&lake.iter().map(|l| l.is_finite()).collect::<Vec<_>>(), n).iter().map(|d| d * cell).collect()
    } else {
        Vec::new()
    }
}

/// The figures about a build, as `(region_stats, stats)`: those about each region, in the
/// order of the regions, and those about the whole. `t0` is when the build began, `sims` the
/// regions' simulations and `along` the long lakes made; `coast_dist` is each cell's distance
/// to the sea in blocks and `river_segments` how many pieces the river network has.
fn figures(
    t0: std::time::Instant,
    plan: &Plan,
    sims: &[Simulated],
    along: &RiverLakes,
    terrain: &Terrain,
    coast_dist: &[f32],
    river_segments: usize,
) -> (Vec<RegionStats>, ContinentStats) {
    let Grid { n, len, cell, .. } = plan.grid;
    let nf = n as f32;
    let (regions, owner) = (&plan.regions, &plan.owner);
    let Terrain { ocean, height, lake, flow, .. } = terrain;
    let land = ocean.iter().filter(|o| !**o).count();
    let inland = coast_dist.iter().copied().fold(0.0f32, f32::max) * 0.35;
    let focus = (0..len)
        .filter(|&i| !ocean[i] && coast_dist[i] >= inland)
        .max_by(|&a, &b| flow[a].total_cmp(&flow[b]).then(b.cmp(&a)))
        .map(|i| [((i % n) as f32 + 0.5) * cell, ((i / n) as f32 + 0.5) * cell])
        .unwrap_or([0.5 * nf * cell, 0.5 * nf * cell]);
    let mut land_cells = vec![0usize; regions.len()];
    for i in 0..len {
        if !ocean[i] {
            land_cells[owner[i] as usize] += 1;
        }
    }
    let biomes = biome_shares(regions, &land_cells, land);
    let region_stats = region_figures(plan, sims, along, &land_cells);
    let sum = |f: fn(&RegionStats) -> usize| region_stats.iter().map(f).sum::<usize>();
    let biggest = (0..len).filter(|&i| !ocean[i]).max_by(|&a, &b| flow[a].total_cmp(&flow[b]));
    let stats = ContinentStats {
        n,
        cell,
        size: nf * cell,
        ms: t0.elapsed().as_secs_f64() * 1000.0,
        land_fraction: land as f32 / len as f32,
        max_y: height.iter().copied().fold(f32::MIN, f32::max),
        river_segments,
        largest_catchment_km2: biggest.map_or(0.0, |i| flow[i]),
        threshold_there_km2: biggest.map_or(0.0, |i| plan.river_km2(i)),
        lake_cells: lake.iter().filter(|l| l.is_finite()).count(),
        lakes_requested: sum(|r| r.lakes_requested),
        lakes_placed: sum(|r| r.lakes_placed),
        lakes_reduced: sum(|r| r.lakes_reduced),
        source_lakes: sum(|r| r.source_lakes),
        river_lakes: sum(|r| r.river_lakes),
        regions_simulated: region_stats.iter().filter(|r| !r.cached).count(),
        region_spacing: (land as f32 * cell * cell / regions.len().max(1) as f32).sqrt(),
        focus,
        biomes,
    };
    (region_stats, stats)
}

/// The biomes present and the share of the land each one's regions cover, largest first.
/// `land_cells` is how many land cells each region owns and `land` how many there are in all.
fn biome_shares(regions: &[Region], land_cells: &[usize], land: usize) -> Vec<BiomeShare> {
    let mut biomes: Vec<BiomeShare> = Vec::new();
    for (k, r) in regions.iter().enumerate() {
        let share = land_cells[k] as f32 / land.max(1) as f32;
        match biomes.iter_mut().find(|b| b.name == r.biome.name) {
            Some(b) => b.share += share,
            None => biomes.push(BiomeShare { name: r.biome.name.clone(), share }),
        }
    }
    biomes.retain(|b| b.share > 0.0);
    biomes.sort_by(|a, b| b.share.total_cmp(&a.share));
    biomes
}

/// The figures about each region, in the order of the regions: its land, the lakes its
/// simulation reports and the long lakes whose outlets lie in it, and how long its simulation
/// took. `land_cells` is how many land cells each region owns.
fn region_figures(plan: &Plan, sims: &[Simulated], along: &RiverLakes, land_cells: &[usize]) -> Vec<RegionStats> {
    let (cell_km2, owner) = (plan.grid.cell_km2, &plan.owner);
    plan.regions
        .iter()
        .zip(sims)
        .enumerate()
        .map(|(k, (r, (sim, _, cached)))| RegionStats {
            id: r.id,
            name: r.biome.name.clone(),
            landform: r.biome.landform,
            land_km2: land_cells[k] as f32 * cell_km2,
            lakes_requested: sim.report.requested,
            lakes_placed: sim.report.placed,
            lakes_reduced: sim.report.reduced,
            source_lakes: sim.report.sources,
            river_lakes: along.outlets.iter().filter(|&&o| owner[o] as usize == k).count(),
            ms: if *cached { 0.0 } else { sim.ms },
            cached: *cached,
        })
        .collect()
}

/// Where each lake made by the water rules drains out, as block (x, z): the lakes of the
/// regions' simulations in the order of the regions, then the long lakes along the rivers.
fn lake_outlets(grid: &Grid, sims: &[Simulated], along: &RiverLakes) -> Vec<[f32; 2]> {
    let (n, cell) = (grid.n, grid.cell);
    let mut lake_outlets: Vec<usize> = Vec::new();
    for (sim, _, _) in sims {
        lake_outlets.extend(&sim.report.outlets);
    }
    lake_outlets.extend(&along.outlets);
    lake_outlets.iter().map(|&i| [((i % n) as f32 + 0.5) * cell, ((i / n) as f32 + 0.5) * cell]).collect()
}

/// Width of the zone outside a channel where the terrain is blended down to the bank.
pub fn bank_width(width: f32) -> f32 {
    2.0 + 1.5 * width
}

/// A spatial index of river segments: for each cell, the segments within `pad` of it (blocks),
/// as the start of each cell's run and the runs' segment numbers.
fn index_segments(segs: &[RiverSeg], n: usize, cell: f32, pad: impl Fn(&RiverSeg) -> f32) -> (Vec<u32>, Vec<u32>) {
    let len = n * n;
    let cell_range = |sg: &RiverSeg| {
        let pad = pad(sg);
        let x0 = (((sg.ax.min(sg.bx) - pad) / cell).floor() as i64).clamp(0, n as i64 - 1) as usize;
        let x1 = (((sg.ax.max(sg.bx) + pad) / cell).floor() as i64).clamp(0, n as i64 - 1) as usize;
        let z0 = (((sg.az.min(sg.bz) - pad) / cell).floor() as i64).clamp(0, n as i64 - 1) as usize;
        let z1 = (((sg.az.max(sg.bz) + pad) / cell).floor() as i64).clamp(0, n as i64 - 1) as usize;
        (x0, x1, z0, z1)
    };
    let mut counts = vec![0u32; len + 1];
    for sg in segs {
        let (x0, x1, z0, z1) = cell_range(sg);
        for z in z0..=z1 {
            for x in x0..=x1 {
                counts[z * n + x + 1] += 1;
            }
        }
    }
    for i in 0..len {
        counts[i + 1] += counts[i];
    }
    let start = counts.clone();
    let mut fill = counts;
    let mut items = vec![0u32; start[len] as usize];
    for (k, sg) in segs.iter().enumerate() {
        let (x0, x1, z0, z1) = cell_range(sg);
        for z in z0..=z1 {
            for x in x0..=x1 {
                let ci = z * n + x;
                items[fill[ci] as usize] = k as u32;
                fill[ci] += 1;
            }
        }
    }
    (start, items)
}
