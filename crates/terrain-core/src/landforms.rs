//! Landform details placed per column, on top of a region's simulated ground: dunes, savanna
//! outcrops, bog pools and chalk cliffs. (Canyon formations are in `canyon`; fjords are carved
//! in the region's simulation, in `region`.)
//!
//! Like everything in the column pass, each is a pure function of position and settings.
//! Discrete objects (outcrops, pools, stacks) sit on a hashed grid, so a column only looks at
//! the few grid cells that can reach it.

use crate::noise::{hash, hash01, smooth_min, smoothstep, Simplex};
use crate::params::{ChalkRules, DuneRules, PeatRules, SavannaRules};

/// What a column is part of, for its surface material.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub(crate) enum Feature {
    #[default]
    None,
    /// Bare rock of an outcrop or a stack.
    Rock,
    /// A beach below cliffs.
    Beach,
    /// The rim of a bog pool.
    PoolRim,
}

/// Calls `f(centre_x, centre_z, hashes)` for every object on the grid of cell size `g` within
/// `reach` of (x, z), `per_cell` objects per cell on average.
fn objects(
    seed: u32,
    g: f32,
    per_cell: f32,
    reach: f32,
    x: f32,
    z: f32,
    mut f: impl FnMut(f32, f32, &dyn Fn(i32) -> f32),
) {
    let (i0, i1) = (((x - reach) / g).floor() as i32, ((x + reach) / g).floor() as i32);
    let (j0, j1) = (((z - reach) / g).floor() as i32, ((z + reach) / g).floor() as i32);
    for j in j0..=j1 {
        for i in i0..=i1 {
            let hc = hash(i, j, seed);
            let count = per_cell.floor() as i32 + ((hc & 0xFFFF) as f32 / 65536.0 < per_cell.fract()) as i32;
            for q in 0..count {
                let u = move |k: i32| hash01(i * 7 + q, j * 13 + k, seed);
                let (cx, cz) = ((i as f32 + u(1)) * g, (j as f32 + u(2)) * g);
                if (cx - x).powi(2) + (cz - z).powi(2) <= reach * reach {
                    f(cx, cz, &u);
                }
            }
        }
    }
}

// --- Dunes ---

/// A sand sea's relief.
pub(crate) struct Dunes {
    height: f32,
    spacing: f32,
    variety: f32,
    pattern: f32,
    cover: f32,
    noise: Simplex,
}

impl Dunes {
    pub fn new(seed: u32, r: &DuneRules, mpb: f32) -> Self {
        let spacing = (r.spacing_m / mpb).max(8.0);
        Self {
            // Taller than an eighth of the spacing and the lee slopes get too steep to walk up.
            height: (r.height_m / mpb).min(0.125 * spacing),
            spacing,
            variety: r.variety.clamp(0.0, 1.0),
            pattern: r.pattern.clamp(0.0, 1.0),
            cover: r.cover.clamp(0.0, 1.0),
            noise: Simplex::new(seed ^ 0xD0_E5),
        }
    }

    /// One train of dunes moving along (vx, vz): 0 in the hollows, about 1 at the crests.
    /// Long windward slopes steepening toward the crest, a shorter, steeper lee slope, and
    /// the top rounded off between them, as the wind shapes it.
    fn train(&self, x: f32, z: f32, (vx, vz): (f32, f32), spacing: f32, slip: f32, seed: f64) -> f32 {
        let (xd, zd) = (x as f64, z as f64);
        let s = spacing as f64;
        let along = xd * vx as f64 + zd * vz as f64;
        let across = -xd * vz as f64 + zd * vx as f64;
        // Crests wander, and where they break into crescents their horns trail downwind. The
        // wander changes slowly enough along the wind that the crests never stall or fold.
        let bend = 0.15 * s * self.noise.fbm(xd / (2.5 * s) + seed, zd / (2.5 * s), 2) as f64;
        let crescents = 1.0 - (2.0 * self.pattern - 1.0).abs();
        let lobe = 0.5
            + 0.5
                * (std::f64::consts::TAU
                    * (across / (1.7 * s) + 0.3 * self.noise.fbm(xd / (3.0 * s), zd / (3.0 * s) + seed, 2) as f64))
                    .cos();
        let horns = 0.3 * s * crescents as f64 * (1.0 - lobe);
        let p = ((along + bend + horns) / s).rem_euclid(1.0) as f32;
        let crest = 1.0 - slip;
        let shape = smooth_min(libm::powf(p / crest, 1.3), (1.0 - p) / slip, 0.25);
        // Gaps between crescents.
        shape * (1.0 - crescents * (1.0 - smoothstep(0.1, 0.55, lobe as f32)))
    }

    /// Dune relief at (x, z) above the floor between dunes, for wind blowing toward (vx, vz).
    pub fn at(&self, x: f32, z: f32, wind: (f32, f32)) -> f32 {
        let (xd, zd, s) = (x as f64, z as f64, self.spacing as f64);
        // The lee slope is as wide as it must be for the tallest dunes to stay walkable (under
        // about 25°); in blocks a real slip face (34°) is a staircase you have to jump up.
        let slip = (1.5 * self.height / (0.45 * self.spacing)).clamp(0.15, 0.5);
        let trans = self.train(x, z, wind, self.spacing, slip, 0.0);
        // Star dunes: three trains from directions a third of a turn apart, symmetric, meeting
        // in peaks with arms running out along each crest.
        let star_k = smoothstep(0.6, 1.0, self.pattern);
        let rel = if star_k > 0.0 {
            let rot = |a: f32| {
                let (c, s) = (libm::cosf(a), libm::sinf(a));
                (wind.0 * c - wind.1 * s, wind.0 * s + wind.1 * c)
            };
            let t: Vec<f32> = [0.0f32, 2.094, 4.189]
                .iter()
                .enumerate()
                .map(|(k, a)| self.train(x, z, rot(*a), self.spacing, 0.5, 40.0 * (k + 1) as f64))
                .collect();
            let star = 0.45 * t.iter().copied().fold(0.0, f32::max) + 0.55 * libm::cbrtf(t[0] * t[1] * t[2]) * 1.5;
            trans + (star.min(1.2) - trans) * star_k
        } else {
            trans
        };
        // Some dunes tall, some low; crests rising and falling along their length.
        let v = self.noise.fbm(xd / (3.0 * s) - 70.0, zd / (3.0 * s), 3);
        let amp = (1.0 + self.variety * 1.2 * v).clamp(0.3, 1.5);
        // Where sand is thin, dunes stand apart on the floor.
        let thin = 0.5 + 0.5 * self.noise.fbm(xd / (4.0 * s) + 15.0, zd / (4.0 * s) - 8.0, 3);
        let cover =
            if self.cover >= 0.99 { 1.0 } else { smoothstep(1.0 - self.cover - 0.12, 1.0 - self.cover + 0.12, thin) };
        // Small dunes ride on big ones (on low dunes they'd only be bumps).
        let small = if self.height > 16.0 && self.spacing > 120.0 {
            0.1 * self.train(x, z, wind, self.spacing / 6.0, 0.3, 9.0)
        } else {
            0.0
        };
        self.height * cover * (amp * rel + small)
    }

    /// Dune relief as a share of the full dune height, for colouring.
    pub fn relative(&self, rise: f32) -> f32 {
        rise / self.height.max(1.0)
    }
}

// --- Savanna outcrops ---

/// Granite kopjes (heaps of boulders) and inselbergs (bare domes).
pub(crate) struct Outcrops {
    seed: u32,
    /// Grid cell size and the typical radius and height, in blocks.
    g: f32,
    radius: f32,
    height: f32,
    boulders: Simplex,
    shape: Simplex,
}

/// How much an outcrop's ragged outline wanders in and out, as a share of its radius.
const RAGGED: f32 = 0.3;
/// How drawn out an outcrop is at most: its length over its width.
const LONGEST: f32 = 2.2;

impl Outcrops {
    pub fn new(seed: u32, r: &SavannaRules, mpb: f32) -> Option<Self> {
        if r.outcrops <= 0.0 {
            return None;
        }
        let km = 1000.0 / mpb;
        Some(Self {
            seed: seed ^ 0x5A7A,
            g: km / r.outcrops.sqrt(),
            radius: (0.5 * r.outcrop_m / mpb).max(2.0),
            height: (r.outcrop_height_m / mpb).max(1.0),
            boulders: Simplex::new(seed ^ 0xB0_1D),
            shape: Simplex::new(seed ^ 0x0C_5A),
        })
    }

    /// Rise above the plain at (x, z). An outcrop stands only where all of it `fits` (tested
    /// around its edge), so none is cut off by a border or the sea: one that doesn't fit is
    /// made smaller until it does, and left out only if even a small one won't.
    pub fn at(&self, x: f32, z: f32, fits: &dyn Fn(f32, f32) -> bool) -> f32 {
        let mut best = 0.0f32;
        // The farthest an outcrop reaches: the largest size, drawn out, at its most ragged.
        let edge = 1.0 / (1.0 - RAGGED);
        objects(self.seed, self.g, 1.0, 2.0 * self.radius * LONGEST.sqrt() * edge, x, z, |cx, cz, u| {
            // Sizes vary by a factor of two either way.
            let r = self.radius * libm::exp2f(2.0 * u(3) - 1.0);
            // Drawn out along a random direction: (a, b) are along and across, in radii.
            let stretch = libm::sqrtf(1.0 + (LONGEST - 1.0) * u(5));
            let (sin, cos) = libm::sincosf(std::f32::consts::TAU * u(6));
            let (dx, dz) = (x - cx, z - cz);
            let local = |r: f32| ((dx * cos + dz * sin) / (r * stretch), (dz * cos - dx * sin) * stretch / r);
            let (a, b) = local(r);
            if (a * a + b * b).sqrt() >= edge {
                return;
            }
            // A ragged outline: lobes and bays scaled to the outcrop, each its own.
            let (ox, oz) = (97.0 * u(7) as f64, 97.0 * u(8) as f64);
            let ragged = |a: f32, b: f32| {
                1.0 + RAGGED * self.shape.fbm(1.3 * a as f64 + ox, 1.3 * b as f64 + oz, 2).clamp(-1.0, 1.0)
            };
            // Its edge, a little beyond, in twelve directions.
            let fits_all = |r: f32| {
                (0..12).all(|k| {
                    let (s, c) = libm::sincosf(k as f32 * std::f32::consts::TAU / 12.0);
                    let e = 1.1 / ragged(c, s);
                    let (a, b) = (e * c * r * stretch, e * s * r / stretch);
                    fits(cx + a * cos - b * sin, cz + a * sin + b * cos)
                })
            };
            let Some(r) = [r, 0.7 * r, 0.5 * r, 0.35 * r].into_iter().find(|&r| fits_all(r)) else {
                return;
            };
            let (a, b) = local(r);
            let d0 = (a * a + b * b).sqrt();
            if d0 >= edge {
                return;
            }
            let (la, lb) = (1.3 * a as f64 + ox, 1.3 * b as f64 + oz);
            let d = d0 * ragged(a, b);
            if d >= 1.0 || !fits(cx, cz) {
                return;
            }
            let h = self.height * libm::powf(r / self.radius, 0.7) * (0.7 + 0.6 * u(4));
            // Steep flanks and a rounded top with a few summits, cracked along its joints, and
            // boulders strewn around its foot.
            let core = d / 0.85;
            let body = if core < 1.0 { libm::powf(1.0 - core * core, 0.6) } else { 0.0 };
            let summits = 0.7 + 0.3 * self.shape.fbm(1.5 * la + 40.0, 1.5 * lb, 2);
            let joint = self.shape.fbm(x as f64 / (0.5 * r) as f64 + ox, z as f64 / (0.5 * r) as f64 - oz, 2).abs();
            let dome = h * body * summits * (0.85 + 0.15 * smoothstep(0.0, 0.1, joint));
            let heap = (0.55 + 0.45 * self.boulders.fbm(x as f64 / 3.5, z as f64 / 3.5, 2)).clamp(0.0, 1.0);
            // Big boulders at the foot, small ones over the top.
            let size = h.min(1.2 + 1.8 * smoothstep(0.55, 0.8, d));
            let strewn = size * smoothstep(1.0, 0.75, d) * smoothstep(0.55, 0.85, heap);
            // Small ones are heaps of rounded boulders, big ones bare rock.
            let kopje = 1.0 - smoothstep(6.0, 30.0, r);
            best = best.max(dome * (1.0 - kopje * (1.0 - heap)) + strewn);
        });
        best
    }
}

// --- Bog pools ---

/// A bog pool's effect on one column.
#[derive(Clone, Copy, Debug, Default)]
pub(crate) struct Pool {
    /// Water level, if the column is under the pool.
    pub level: Option<f32>,
    /// Depth of the bed below the level.
    pub depth: f32,
    /// The column is on the pool's shore: its ground eases to `shore` (the water's level) by
    /// `pull`, all the way at the water's edge, so the water lies flush with the bog.
    pub shore: Option<f32>,
    pub pull: f32,
    /// The shore's first blocks, wet and muddy.
    pub rim: bool,
}

/// How far a pool's shore reaches, past its edge, as a share of its size.
const SHORE: f32 = 0.6;

/// Share of grid cells that hold a pool, so the pattern isn't a regular lattice.
const POOL_ODDS: f32 = 0.8;

pub(crate) struct Pools {
    seed: u32,
    g: f32,
    /// Half length and half width of a pool, in blocks.
    along: f32,
    across: f32,
    pattern: f32,
    /// How far the bog's hummocks raise it on average, in blocks.
    rise: f32,
}

impl Pools {
    pub fn new(seed: u32, r: &PeatRules, mpb: f32) -> Option<Self> {
        if r.pools <= 0.01 {
            return None;
        }
        let len = (r.pool_m / mpb).max(2.0);
        let elong = 1.0 + 3.0 * r.pattern.clamp(0.0, 1.0);
        // Mean area of a pool with the size spread below (sizes 0.45–1.25, log-uniform), in
        // the share of grid cells that have one.
        let area = std::f32::consts::PI * len * len / (4.0 * elong) * 0.665 * POOL_ODDS;
        Some(Self {
            seed: seed ^ 0xB06,
            g: (area / r.pools.clamp(0.01, 0.8)).sqrt().max(len / elong + 3.0),
            along: 0.5 * len,
            across: 0.5 * len / elong,
            pattern: r.pattern.clamp(0.0, 1.0),
            rise: 0.5 * r.hummocks.max(0.0),
        })
    }

    /// The pool nearest (x, z), if any. `floor_at` is the bog's surface without detail. A
    /// pool's water lies flush with the bog: its level is the whole block nearest the ground
    /// around it (hummocks and all), and its shore eases to that level, down or up, so it is
    /// never sunk below its banks nor walled in. Pools lie across the slope (`slope_at` gives
    /// the downhill direction) when patterned.
    pub fn at(
        &self,
        x: f32,
        z: f32,
        floor_at: &dyn Fn(f32, f32) -> f32,
        slope_at: &dyn Fn(f32, f32) -> (f32, f32),
        present: &dyn Fn(f32, f32) -> bool,
    ) -> Pool {
        // The two nearest pool centres: each column belongs to the nearer, and a strip of
        // peat always separates neighbours, so no two water levels ever touch.
        let mut near: [(f32, f32, f32, u32); 2] = [(f32::MAX, 0.0, 0.0, 0); 2];
        objects(self.seed, self.g, 1.0, 1.5 * self.g, x, z, |cx, cz, u| {
            let d = (x - cx).powi(2) + (z - cz).powi(2);
            let id = (u(9) * 1e6) as u32;
            if d < near[0].0 {
                near[1] = near[0];
                near[0] = (d, cx, cz, id);
            } else if d < near[1].0 {
                near[1] = (d, cx, cz, id);
            }
        });
        let (d0, cx, cz, id) = near[0];
        if d0 == f32::MAX || !present(cx, cz) || hash01(id as i32, 7, self.seed) > POOL_ODDS {
            return Pool::default();
        }
        // How far into the peat between this pool and the next: the shore fades out in it.
        let between = near[1].0.sqrt() - d0.sqrt();
        let u = |k: u32| hash01(id as i32, k as i32, self.seed);
        // Orientation: at random, or along the contour.
        let (gx, gz) = slope_at(cx, cz);
        let contour = libm::atan2f(gx, -gz);
        let random = u(1) * std::f32::consts::PI;
        let ang = random + (contour - random) * self.pattern;
        let (ca, sa) = (libm::cosf(ang), libm::sinf(ang));
        let size = 0.45 * libm::powf(1.25 / 0.45, u(2));
        let (a, b) = (self.along * size, self.across * size);
        let (dx, dz) = (x - cx, z - cz);
        let (p, q) = ((dx * ca + dz * sa) / a, (-dx * sa + dz * ca) / b);
        let wobble = 1.0 + 0.15 * libm::sinf(3.0 * libm::atan2f(q, p) + 6.0 * u(3));
        let d = (p * p + q * q).sqrt() / wobble;
        if d > 1.0 + SHORE {
            return Pool::default();
        }
        let banks = [(1.2, 0.0), (-1.2, 0.0), (0.0, 1.2), (0.0, -1.2)]
            .iter()
            .map(|&(s, t)| floor_at(cx + s * a * ca - t * b * sa, cz + s * a * sa + t * b * ca))
            .sum::<f32>()
            / 4.0;
        // Water fills the blocks below `level`, its surface a little under it, and the shore
        // stands at `level` itself: flush, as a pool in the peat is.
        let level = (banks + self.rise).round();
        // The strip of peat between two pools stays dry, holding the water at the edge.
        if between < 3.0 {
            return if d < 1.15 {
                Pool { shore: Some(level), pull: 1.0, rim: true, ..Default::default() }
            } else {
                Pool::default()
            };
        }
        if d <= 1.0 {
            Pool { level: Some(level), depth: 1.0 + 1.5 * (1.0 - d * d), ..Default::default() }
        } else {
            // At the water itself all the way (lower ground there would let it spill out).
            let pull =
                if d < 1.15 { 1.0 } else { (1.0 - smoothstep(1.0, 1.0 + SHORE, d)) * smoothstep(3.0, 6.0, between) };
            Pool { shore: Some(level), pull, rim: d < 1.35, ..Default::default() }
        }
    }
}

// --- Chalk cliffs ---

/// A chalk coast's effect on one column.
#[derive(Clone, Copy, Debug)]
pub(crate) struct Cliff {
    pub h: f32,
    pub feature: Feature,
}

pub(crate) struct Chalk {
    cliff: f32,
    jagged: f32,
    beaches: f32,
    beach: f32,
    noise: Simplex,
    seed: u32,
}

impl Chalk {
    pub fn new(seed: u32, r: &ChalkRules, mpb: f32) -> Self {
        Self {
            cliff: r.cliff_m / mpb,
            jagged: r.jagged.clamp(0.0, 1.0),
            beaches: r.beaches.clamp(0.0, 1.0),
            beach: (r.beach_m / mpb).max(2.0),
            noise: Simplex::new(seed ^ 0xC4A1),
            seed: seed ^ 0x57AC,
        }
    }

    /// The column at (x, z) with ground `h` and signed distance `coast` (blocks, negative at
    /// sea) from the simulation grid's coastline: downs rising to a cliff, the cliff's foot (a beach or deep water), and
    /// stacks standing off the headlands. `strength` fades it all out (near rivers, at borders).
    /// `inland` is the ground a little way inland, which sets how high the cliff stands: high
    /// where a spur of the downs meets the sea, lower where a valley does.
    #[allow(clippy::too_many_arguments)]
    pub fn at(&self, x: f32, z: f32, h: f32, coast: f32, inland: f32, cell: f32, sea: f32, strength: f32) -> Cliff {
        let (xd, zd) = (x as f64, z as f64);
        // Where the cliff stands: on the grid's coast, cut back into coves and bays.
        let cut = self.jagged
            * (1.4 * cell * (0.5 + 0.5 * self.noise.fbm(xd / 220.0, zd / 220.0, 3))
                + 10.0 * (0.5 + 0.5 * self.noise.fbm(xd / 37.0, zd / 37.0, 2)));
        let edge = coast - cut;
        if edge > 4.0 * cell || edge < -3.0 * cell || strength <= 0.0 {
            return Cliff { h, feature: Feature::None };
        }
        // Cliff tops follow the downs behind them (the Seven Sisters), but stand at least a third
        // of the cliff height even where a valley meets the sea.
        let top = sea + (inland - sea).max(0.35 * self.cliff) * strength;
        if edge > 0.0 {
            // The downs run out level to the cliff edge instead of rounding off over the last cell.
            let fade = 1.0 - smoothstep(0.5 * cell, 2.0 * cell, edge);
            return Cliff { h: h + (top - h).max(0.0) * fade, feature: Feature::None };
        }
        let out = -edge;
        // Sea stacks off the headlands.
        let mut stack = f32::MIN;
        if self.jagged > 0.05 && out < 80.0 {
            objects(self.seed, 45.0, 0.6 * self.jagged, 14.0, x, z, |sx, sz, u| {
                let r = 3.0 + 7.0 * u(3);
                let d = ((x - sx).powi(2) + (z - sz).powi(2)).sqrt();
                if d < r && u(4) < 0.8 {
                    stack = stack.max(top * (0.75 + 0.2 * u(5)) - 4.0 * (d / r).powi(4));
                }
            });
        }
        if stack > h.min(sea) {
            return Cliff { h: stack, feature: Feature::Rock };
        }
        let beach = 0.5 + 0.5 * self.noise.fbm(xd / 320.0 - 90.0, zd / 320.0, 2) < self.beaches;
        if beach && out < self.beach {
            // Shingle and sand from the cliff foot down to the water.
            let t = out / self.beach;
            return Cliff { h: h.min(sea + 1.4 - 2.6 * t), feature: Feature::Beach };
        }
        let deep = if beach { sea - 1.2 - 0.12 * (out - self.beach) } else { sea - 3.0 - 0.1 * out };
        Cliff { h: h.min(deep), feature: Feature::None }
    }
}
