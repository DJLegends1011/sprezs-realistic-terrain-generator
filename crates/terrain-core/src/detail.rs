//! Fine detail: a second erosion pass at 8-block resolution that carves the gullies and
//! spurs between the continent grid and single blocks.
//!
//! The world is cut into fixed tiles. Each tile starts from the continent surface (looked
//! up through the same domain warp as the columns), runs stream-power incision with no
//! uplift, and keeps only the small-scale part of the change, so the continent's shape,
//! rivers and lakes stay exactly where they were. Tiles overlap by a margin and are blended
//! across it, and each tile is a pure function of its position, so any area comes out the
//! same whichever tiles were built first.

use std::sync::Arc;

use rayon::prelude::*;

use crate::continent::Continent;
use crate::grid::{bicubic, bilinear, box_blur, diffuse_implicit, priority_flood, receivers_jittered};
use crate::noise::{hash, smoothstep, Simplex};
use crate::params::Settings;

/// Tile core size in blocks.
pub const TILE: i32 = 1024;
/// Extra ground each tile simulates on every side; tiles blend across it.
pub const MARGIN: i32 = 256;
/// Blocks per fine cell.
pub const FINE: i32 = 8;
const STEPS: usize = 60;
/// Stream-power coefficient for the fine pass (blocks, fine cells).
const INCISION: f32 = 0.02;
/// Block-scale roughness added to the start surface so channels can nucleate.
const SEED_ROUGHNESS: f32 = 1.5;
const MAX_CACHED: usize = 256;

/// Everything a tile depends on besides its continent.
#[derive(Clone, Copy, Debug, PartialEq)]
pub(crate) struct TileKey {
    seed: u32,
    warp: (u32, u32, bool),
}

impl TileKey {
    fn of(s: &Settings) -> Self {
        let w = Warp::new(s);
        Self { seed: s.seed, warp: (w.amp.to_bits(), (w.scale as f32).to_bits(), w.on) }
    }
}

/// The domain warp the column pass applies before looking up the continent. Tiles must
/// use the identical warp or their gullies would not line up with the slopes.
pub(crate) struct Warp {
    x: Simplex,
    z: Simplex,
    amp: f32,
    scale: f64,
    on: bool,
}

impl Warp {
    pub fn new(s: &Settings) -> Self {
        Self {
            x: Simplex::new(s.seed ^ 0xC0DE_0001),
            z: Simplex::new(s.seed ^ 0xC0DE_0002),
            amp: s.world.warp_amp,
            scale: s.world.warp_scale.max(1.0) as f64,
            on: s.stages.detail && s.world.warp_amp > 0.0,
        }
    }

    pub fn apply(&self, fx: f64, fz: f64) -> (f32, f32) {
        if !self.on {
            return (fx as f32, fz as f32);
        }
        let dx = self.amp * self.x.fbm(fx / self.scale, fz / self.scale, 3);
        let dz = self.amp * self.z.fbm(fx / self.scale, fz / self.scale, 3);
        ((fx + dx as f64) as f32, (fz + dz as f64) as f32)
    }
}

pub(crate) struct Tile {
    x0: f32,
    z0: f32,
    n: usize,
    /// Height change from fine erosion (blocks), small scales only.
    detail: Vec<f32>,
}

fn build_tile(c: &Continent, s: &Settings, warp: &Warp, tx: i32, tz: i32) -> Tile {
    let n = ((TILE + 2 * MARGIN) / FINE) as usize;
    let (x0, z0) = ((tx * TILE - MARGIN) as f32, (tz * TILE - MARGIN) as f32);
    let len = n * n;
    let mut base = vec![0.0f32; len];
    let mut kf = vec![0.0f32; len];
    let mut outlet = vec![false; len];
    for j in 0..n {
        for i in 0..n {
            let k = j * n + i;
            let fx = x0 as f64 + (i as f64 + 0.5) * FINE as f64;
            let fz = z0 as f64 + (j as f64 + 0.5) * FINE as f64;
            let (wx, wz) = warp.apply(fx, fz);
            let (gx, gz) = (wx / c.cell - 0.5, wz / c.cell - 0.5);
            let h = bicubic(&c.height, c.n, gx, gz);
            base[k] = h;
            let hard = bilinear(&c.hardness, c.n, gx, gz);
            let rain = bilinear(&c.precip_mm, c.n, gx, gz);
            // Soft rock and wet climates cut deeper gullies.
            kf[k] = libm::exp2f((0.5 - hard) * 3.0) * libm::sqrtf((rain / 1000.0).clamp(0.5, 3.0));
            let (cx, cz) =
                (gx.round().clamp(0.0, c.n as f32 - 1.0) as usize, gz.round().clamp(0.0, c.n as f32 - 1.0) as usize);
            let lake = c.lake[cz * c.n + cx];
            outlet[k] =
                i == 0 || j == 0 || i == n - 1 || j == n - 1 || h < c.sea + 0.5 || (lake.is_finite() && h <= lake);
        }
    }
    // Detail is measured against the depression-filled start, so filling pits in the
    // interpolated surface doesn't show up as bumps.
    let start = priority_flood(&base, n, &outlet, 1e-3).filled;
    // A perfectly smooth slope never concentrates flow, so nothing would incise. Real
    // hillsides are rough; a little block-scale roughness lets channels nucleate.
    let rough = Simplex::new(s.seed ^ 0x6011_1E5);
    let mut h: Vec<f32> = start
        .iter()
        .enumerate()
        .map(|(k, v)| {
            let (fx, fz) = (x0 as f64 + (k % n) as f64 * FINE as f64, z0 as f64 + (k / n) as f64 * FINE as f64);
            if outlet[k] {
                *v
            } else {
                v + SEED_ROUGHNESS * rough.fbm(fx / 24.0, fz / 24.0, 3)
            }
        })
        .collect();
    let alpha = vec![0.1f32; len];
    let mut area = vec![0.0f32; len];
    let tile_seed = hash(tx, tz, s.seed ^ 0x711E);
    for step in 0..STEPS {
        let fl = priority_flood(&h, n, &outlet, 1e-3);
        h.copy_from_slice(&fl.filled);
        let (recv, dist) = receivers_jittered(&h, n, &outlet, tile_seed ^ step as u32);
        area.fill(1.0);
        for &c in fl.order.iter().rev() {
            let (c, r) = (c as usize, recv[c as usize] as usize);
            if r != c {
                area[r] += area[c];
            }
        }
        // Incision only: no uplift, so channels cut down toward the continent's own valleys.
        for &c in &fl.order {
            let c = c as usize;
            let r = recv[c] as usize;
            if outlet[c] || r == c {
                continue;
            }
            let f = INCISION * kf[c] * libm::powf(area[c], 0.45) / dist[c];
            h[c] = (h[c] + f * h[r]) / (1.0 + f);
        }
        diffuse_implicit(&mut h, n, &outlet, &alpha);
    }
    // Keep only the small-scale part: broad lowering would move the continent's surface.
    let change: Vec<f32> = h.iter().zip(&start).map(|(a, b)| a - b).collect();
    let broad = box_blur(&change, n, 6);
    let detail = change.iter().zip(&broad).map(|(c, b)| c - b).collect();
    Tile { x0, z0, n, detail }
}

/// The tiles covering an area, ready for lock-free sampling.
pub(crate) struct TileSet {
    tiles: Vec<Arc<Tile>>,
}

impl TileSet {
    /// Fine-detail height offset at a block position, blended across tile overlaps.
    pub fn detail_at(&self, x: f32, z: f32) -> f32 {
        let ext = (TILE + 2 * MARGIN) as f32;
        let (mut sum, mut wsum) = (0.0f32, 0.0f32);
        for t in &self.tiles {
            let (lx, lz) = (x - t.x0, z - t.z0);
            if lx < 0.0 || lz < 0.0 || lx >= ext || lz >= ext {
                continue;
            }
            let edge = lx.min(lz).min(ext - lx).min(ext - lz);
            let w = smoothstep(0.0, MARGIN as f32, edge);
            if w > 0.0 {
                sum += w * bilinear(&t.detail, t.n, lx / FINE as f32 - 0.5, lz / FINE as f32 - 0.5);
                wsum += w;
            }
        }
        if wsum > 0.0 {
            sum / wsum
        } else {
            0.0
        }
    }
}

/// Tiles covering the block rectangle [x0, x1) × [z0, z1), building missing ones in parallel.
pub(crate) fn tiles_for(c: &Continent, s: &Settings, warp: &Warp, x0: i32, z0: i32, x1: i32, z1: i32) -> TileSet {
    let key = TileKey::of(s);
    let range = |a: i32, b: i32| (a - MARGIN).div_euclid(TILE)..=(b + MARGIN).div_euclid(TILE);
    let needed: Vec<(i32, i32)> = range(z0, z1).flat_map(|tz| range(x0, x1).map(move |tx| (tx, tz))).collect();
    let missing: Vec<(i32, i32)> = {
        let mut cache = c.tiles.lock().unwrap_or_else(|p| p.into_inner());
        if cache.0 != Some(key) || cache.1.len() > MAX_CACHED {
            cache.0 = Some(key);
            cache.1.clear();
        }
        needed.iter().filter(|k| !cache.1.contains_key(k)).copied().collect()
    };
    let built: Vec<((i32, i32), Arc<Tile>)> =
        missing.par_iter().map(|&(tx, tz)| ((tx, tz), Arc::new(build_tile(c, s, warp, tx, tz)))).collect();
    let mut cache = c.tiles.lock().unwrap_or_else(|p| p.into_inner());
    // If another caller switched the cache to different settings meanwhile, don't mix them.
    let same = cache.0 == Some(key);
    if same {
        for (k, t) in &built {
            cache.1.insert(*k, t.clone());
        }
    }
    let tiles = needed
        .iter()
        .map(|&(tx, tz)| {
            let cached = if same { cache.1.get(&(tx, tz)).cloned() } else { None };
            cached
                .or_else(|| built.iter().find(|(b, _)| *b == (tx, tz)).map(|(_, t)| t.clone()))
                .unwrap_or_else(|| Arc::new(build_tile(c, s, warp, tx, tz)))
        })
        .collect();
    TileSet { tiles }
}
