//! Spacing continents by their coasts: a continent's land as its build lays it out
//! (the land mask the build starts from), and how near two continents' coasts come.

use crate::layout;
use crate::params::{Landform, Settings};

/// How far the land in the game reaches past the centres of the mask's edge cells, as a share
/// of a cell, where two continents come nearest. Measured on 48 straits between continents
/// packed 50 m apart at scales ×0.25 to ×1.5: 0.46, the middle half 0.25 to 0.65.
pub const COAST_REACH: f32 = 0.46;

/// How far further formations (karst towers, sea stacks) stand out in the shallows: 90% of
/// their land within half a cell and 24 blocks of the edge cells' centres.
pub const FORMATION_BLOCKS: f32 = 24.0;

/// A continent's land, for spacing: its edge cells, and a lookup of the one nearest any point.
pub struct Footprint {
    /// Blocks per cell of the land mask.
    pub cell: f32,
    /// The side of its square (blocks).
    pub size: f32,
    /// Land cells on the coast: their centres, in blocks from the square's north-west corner.
    pub coast: Vec<[f32; 2]>,
    /// How far its land reaches past those centres (blocks): the coast's own reach, and for an
    /// island in a lagoon the reef and the motus on it.
    pub reach: f32,
    /// The bounds of the coast's centres (x0, z0, x1, z1), and the middle of the land (blocks).
    pub bounds: [f32; 4],
    /// The middle of its land: the mean of its land cells' centres (x, z), in blocks from the
    /// square's north-west corner.
    pub middle: [f32; 2],
    /// Furthest any coast centre lies from the middle (blocks).
    pub radius: f32,
    /// For each cell of a grid `fw` across, `fcell` blocks a cell, from (`f0`, `f0`): the coast
    /// centre nearest the cell's middle (a mask at most 256 across has fewer edge cells than
    /// fit in 16 bits).
    near: Vec<u16>,
    f0: f32,
    fcell: f32,
    fw: usize,
}

impl Footprint {
    /// The footprint of a continent rolled as `s`, with a lookup good to `sea` blocks off its
    /// square (beyond, distances are a lower bound). None without land.
    pub fn new(s: &Settings, sea: f32) -> Option<Footprint> {
        let rules = &s.continent;
        let size = rules.size_blocks;
        // The build's own grid while it is fine enough to matter; at most 256 across.
        let cell = rules.cell_blocks.min(size / 128.0).max(4.0).max(size / 256.0);
        let n = ((size / cell).round() as usize).clamp(32, 2048);
        let cell = size / n as f32;
        let land = layout::land(s.seed, rules, n, &|| false)?;
        let ocean = &land.ocean;
        let mut coast = Vec::new();
        let (mut sx, mut sz, mut count) = (0.0f64, 0.0f64, 0usize);
        for i in 0..n * n {
            if ocean[i] {
                continue;
            }
            let (x, z) = (i % n, i / n);
            let centre = [(x as f32 + 0.5) * cell, (z as f32 + 0.5) * cell];
            sx += centre[0] as f64;
            sz += centre[1] as f64;
            count += 1;
            let shore = [(0i64, 1i64), (0, -1), (1, 0), (-1, 0)].iter().any(|&(dx, dz)| {
                let (a, b) = (x as i64 + dx, z as i64 + dz);
                a < 0 || b < 0 || a >= n as i64 || b >= n as i64 || ocean[b as usize * n + a as usize]
            });
            if shore {
                coast.push(centre);
            }
        }
        if coast.is_empty() {
            return None;
        }
        let middle = [(sx / count as f64) as f32, (sz / count as f64) as f32];
        let mut bounds = [f32::MAX, f32::MAX, f32::MIN, f32::MIN];
        let mut radius = 0.0f32;
        for p in &coast {
            bounds = [bounds[0].min(p[0]), bounds[1].min(p[1]), bounds[2].max(p[0]), bounds[3].max(p[1])];
            radius = radius.max(((p[0] - middle[0]).powi(2) + (p[1] - middle[1]).powi(2)).sqrt());
        }
        let reach = COAST_REACH * cell + offshore_reach(s);
        // The lookup's grid: the square and `sea` (and a little) round it, at most 384 across.
        let pad = sea.max(0.0) + reach + 4.0 * cell;
        let fcell = cell.max((size + 2.0 * pad) / 384.0);
        let fw = ((size + 2.0 * pad) / fcell).ceil() as usize + 1;
        let f0 = -pad;
        let near = nearest_of(&coast, f0, fcell, fw);
        Some(Footprint { cell, size, coast, reach, bounds, middle, radius, near, f0, fcell, fw })
    }

    /// The coast centre nearest point `p` (both from the square's corner), if `p` is within
    /// the lookup's grid.
    pub fn nearest_to(&self, p: [f32; 2]) -> Option<[f32; 2]> {
        let (gx, gz) = (((p[0] - self.f0) / self.fcell).floor() as i64, ((p[1] - self.f0) / self.fcell).floor() as i64);
        let fw = self.fw as i64;
        if gx < 0 || gz < 0 || gx >= fw || gz >= fw {
            return None;
        }
        let near = (-1..=1).flat_map(|dz| (-1..=1).map(move |dx| (gx + dx, gz + dz)));
        near.filter(|&(x, z)| x >= 0 && z >= 0 && x < fw && z < fw)
            .map(|(x, z)| self.coast[self.near[(z * fw + x) as usize] as usize])
            .min_by(|a, b| {
                ((p[0] - a[0]).powi(2) + (p[1] - a[1]).powi(2))
                    .total_cmp(&((p[0] - b[0]).powi(2) + (p[1] - b[1]).powi(2)))
            })
    }

    /// How far (blocks) point `p` (from the square's corner) lies from the nearest coast centre;
    /// beyond the lookup's grid, a lower bound.
    pub fn distance(&self, p: [f32; 2]) -> f32 {
        let gx = ((p[0] - self.f0) / self.fcell).floor();
        let gz = ((p[1] - self.f0) / self.fcell).floor();
        let fw = self.fw as f32;
        if gx < 0.0 || gz < 0.0 || gx >= fw || gz >= fw {
            let b = self.bounds;
            let dx = (b[0] - p[0]).max(p[0] - b[2]).max(0.0);
            let dz = (b[1] - p[1]).max(p[1] - b[3]).max(0.0);
            return (dx * dx + dz * dz).sqrt();
        }
        let (gx, gz) = (gx as i64, gz as i64);
        let mut best = f32::MAX;
        for dz in -1..=1 {
            for dx in -1..=1 {
                let (x, z) = (gx + dx, gz + dz);
                if x < 0 || z < 0 || x >= self.fw as i64 || z >= self.fw as i64 {
                    continue;
                }
                let k = self.near[z as usize * self.fw + x as usize] as usize;
                let q = self.coast[k];
                best = best.min((p[0] - q[0]).powi(2) + (p[1] - q[1]).powi(2));
            }
        }
        best.sqrt()
    }
}

/// How far past its coast a continent has land of other kinds (blocks): the reef round a
/// lagoon and the motus on it, or formations standing in the shallows.
pub fn offshore_reach(s: &Settings) -> f32 {
    let mpb = s.world.meters_per_block.max(0.05);
    s.regions
        .iter()
        .map(|r| &r.biome)
        .chain(s.palette.iter())
        .map(|b| match b.landform {
            Landform::Lagoon => {
                1.15 * b.lagoon.lagoon_km * 1000.0 / mpb
                    + 0.5 * b.lagoon.reef_m / mpb
                    + 0.5 * s.continent.cell_blocks
                    + 3.0
            }
            Landform::Canyon => FORMATION_BLOCKS,
            _ => 0.0,
        })
        .fold(0.0, f32::max)
}

/// For each cell of a `w`-across grid (`cell` blocks, from (`f0`, `f0`)), the index of the
/// point nearest its middle: seeded where the points fall, spread in passes each way.
fn nearest_of(points: &[[f32; 2]], f0: f32, cell: f32, w: usize) -> Vec<u16> {
    const NONE: u16 = u16::MAX;
    let mut near = vec![NONE; w * w];
    let mid = |i: usize| [f0 + ((i % w) as f32 + 0.5) * cell, f0 + ((i / w) as f32 + 0.5) * cell];
    let d2 = |a: [f32; 2], b: [f32; 2]| (a[0] - b[0]).powi(2) + (a[1] - b[1]).powi(2);
    for (k, p) in points.iter().enumerate() {
        let (x, z) = (((p[0] - f0) / cell).floor(), ((p[1] - f0) / cell).floor());
        if x < 0.0 || z < 0.0 || x >= w as f32 || z >= w as f32 {
            continue;
        }
        let i = z as usize * w + x as usize;
        if near[i] == NONE || d2(*p, mid(i)) < d2(points[near[i] as usize], mid(i)) {
            near[i] = k as u16;
        }
    }
    let forward: [(i64, i64); 4] = [(-1, 0), (-1, -1), (0, -1), (1, -1)];
    let backward: [(i64, i64); 4] = [(1, 0), (1, 1), (0, 1), (-1, 1)];
    for pass in 0..3 {
        let offsets = if pass % 2 == 0 { &forward } else { &backward };
        for t in 0..w * w {
            let i = if pass % 2 == 0 { t } else { w * w - 1 - t };
            let (x, z) = ((i % w) as i64, (i / w) as i64);
            for &(dx, dz) in offsets {
                let (a, b) = (x + dx, z + dz);
                if a < 0 || b < 0 || a >= w as i64 || b >= w as i64 {
                    continue;
                }
                let c = near[b as usize * w + a as usize];
                if c != NONE
                    && (near[i] == NONE || d2(points[c as usize], mid(i)) < d2(points[near[i] as usize], mid(i)))
                {
                    near[i] = c;
                }
            }
        }
    }
    near
}

/// How much sea lies between two footprints' coasts, the first's square at `a`, the second's at
/// `b` (their north-west corners, blocks): their nearest coast centres' distance, less how far
/// each one's land reaches past them (negative where they would overlap). Never more than the
/// sea there is: each side's lookup is exact near it and a lower bound further off, so the
/// nearer side measures.
pub fn sea_between(fa: &Footprint, a: [f32; 2], fb: &Footprint, b: [f32; 2]) -> f32 {
    nearest(fa, a, fb, b).max(nearest(fb, b, fa, a)) - fa.reach - fb.reach
}

/// The distance from `fa`'s coast centres (its square at `a`) to `fb`'s nearest (at `b`), by
/// `fb`'s lookup.
fn nearest(fa: &Footprint, a: [f32; 2], fb: &Footprint, b: [f32; 2]) -> f32 {
    let (ox, oz) = (a[0] - b[0], a[1] - b[1]);
    let (ab, bb) = (fa.bounds, fb.bounds);
    // The bounds' distance is never more than the coasts'.
    let bdx = (bb[0] - (ab[2] + ox)).max((ab[0] + ox) - bb[2]).max(0.0);
    let bdz = (bb[1] - (ab[3] + oz)).max((ab[1] + oz) - bb[3]).max(0.0);
    let floor = (bdx * bdx + bdz * bdz).sqrt();
    let mut best = f32::MAX;
    for p in &fa.coast {
        let q = [p[0] + ox, p[1] + oz];
        let dx = (bb[0] - q[0]).max(q[0] - bb[2]).max(0.0);
        let dz = (bb[1] - q[1]).max(q[1] - bb[3]).max(0.0);
        if dx * dx + dz * dz >= best * best {
            continue;
        }
        best = best.min(fb.distance(q));
        if best <= floor {
            break;
        }
    }
    best
}
