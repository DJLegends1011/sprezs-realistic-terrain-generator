//! Canyon country: flat-lying sandstone under a hard caprock, worn back into mesas, buttes and
//! spires (Monument Valley), or at high coverage a plateau cut by canyons.
//!
//! Formations are too small for the simulation grid (a spire is a few blocks across), so
//! they are placed per column, on top of the region's simulated floor. Each is a discrete
//! object: a flat caprock top at a common height above the floor, a vertical cliff, and a
//! concave skirt of talus below it. Sizes follow a log-normal distribution (median from
//! *Formation size* for the large ones and an eighth of it for the small ones, mixed by
//! *Large ones* and spread by *Size variety*); how many there are follows from *Coverage*,
//! counting overlaps, so 90% coverage really covers about 90% of the ground and the gaps
//! between merged formations read as canyons.
//!
//! Formations are found by hashing a grid per size band (radius 2–4, 4–8, … blocks), with
//! cells a few radii wide, so any column checks only the handful of cells that can reach it.

use crate::noise::{hash, hash01, smoothstep, Simplex};
use crate::params::CanyonRules;

/// Rock colours of canyon walls and talus, as block names.
pub const BAND_NAMES: [&str; 8] = [
    "red_sandstone",
    "orange_terracotta",
    "red_terracotta",
    "terracotta",
    "brown_terracotta",
    "yellow_terracotta",
    "white_terracotta",
    "light_gray_terracotta",
];

/// Which colour each Y level of canyon rock is, repeating every 64 blocks: mostly the
/// orange-red of massive sandstone, with thin pale, brown and red beds.
pub const BANDS: [u8; 64] = [
    1, 1, 1, 0, 0, 1, 1, 1, 2, 1, 1, 0, 0, 0, 1, 1, 6, 1, 1, 1, 3, 3, 1, 1, 0, 0, 1, 1, 1, 2, 2, 1, 1, 1, 5, 1, 1, 0,
    0, 0, 1, 1, 1, 4, 4, 1, 1, 1, 2, 1, 1, 7, 1, 1, 0, 1, 1, 1, 3, 1, 1, 2, 1, 1,
];

/// The rock band at height `y`.
pub fn band(y: i32) -> u8 {
    BANDS[y.rem_euclid(BANDS.len() as i32) as usize]
}

/// What a column of canyon ground is part of.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub(crate) enum Part {
    #[default]
    Floor,
    Talus,
    /// A formation's cliff or caprock.
    Rock,
}

/// A formation's contribution at one column.
#[derive(Clone, Copy, Debug, Default)]
pub(crate) struct Hit {
    /// Height above the column's floor.
    pub rise: f32,
    pub part: Part,
}

/// Radius bands: 2^B_LO .. 2^B_HI blocks.
const B_LO: i32 = 1;
const B_HI: i32 = 11;
/// Most formations a grid cell may hold; denser bands get smaller cells instead.
const PER_CELL: f32 = 3.0;

/// Standard normal CDF.
fn phi(x: f32) -> f32 {
    0.5 * (1.0 + libm::erff(x / std::f32::consts::SQRT_2))
}

/// Formation statistics for one set of rules, worked out once per area.
pub(crate) struct Field {
    seed: u32,
    /// Per radius band: grid cell size and expected formations per cell (0 if none).
    bands: Vec<(f32, f32)>,
    height: f32,
    talus: f32,
    dome: f32,
    pinnacles: f32,
    wobble: Simplex,
}

impl Field {
    pub fn new(seed: u32, r: &CanyonRules, mpb: f32) -> Self {
        // Two families of log-normal radii: large (mesas, big buttes) and small (buttes, spires).
        let large = (0.5 * r.formation_m / mpb).max(1.5);
        let small = (large / 8.0).max(1.0);
        let q = r.large_share.clamp(0.0, 1.0);
        let sigma = 0.9 * r.variety.clamp(0.0, 1.0) + 0.08;
        // Mean footprint of a log-normal radius (its second moment), elongation included.
        let footprint = |m: f32| std::f32::consts::PI * m * m * libm::expf(2.0 * sigma * sigma) * 1.3;
        let mean_area = (1.0 - q) * footprint(small) + q * footprint(large);
        // Overlapping discs: covered share = 1 - exp(-density × mean area).
        let density = -libm::logf(1.0 - r.coverage.clamp(0.0, 0.95)) / mean_area;
        let bands = (B_LO..B_HI)
            .map(|b| {
                let (lo, hi) = (libm::logf((1u32 << b) as f32), libm::logf((1u32 << (b + 1)) as f32));
                let mass = |m: f32| phi((hi - libm::logf(m)) / sigma) - phi((lo - libm::logf(m)) / sigma);
                let share = (1.0 - q) * mass(small) + q * mass(large);
                let lambda = density * share;
                if lambda * 1e9 < 1.0 {
                    return (1.0, 0.0);
                }
                let g = (4.0 * (1u32 << b) as f32).min((PER_CELL / lambda).sqrt()).max(2.0);
                (g, lambda * g * g)
            })
            .collect();
        Self {
            seed,
            bands,
            height: r.height_m / mpb,
            talus: r.talus.clamp(0.0, 0.95),
            dome: r.dome.clamp(0.0, 1.0),
            pinnacles: r.pinnacles.clamp(0.0, 1.0),
            wobble: Simplex::new(seed ^ 0x000C_A270),
        }
    }

    /// The formations at block (x, z), standing on `floor_here`. `floor_at` gives the floor
    /// height anywhere, so a formation's caprock is flat at its centre's floor plus its
    /// height; a formation exists only where `present` is true at its centre.
    pub fn at(
        &self,
        x: f32,
        z: f32,
        floor_here: f32,
        floor_at: &dyn Fn(f32, f32) -> f32,
        present: &dyn Fn(f32, f32) -> bool,
    ) -> Hit {
        // Ragged outlines: the lookup wanders a little.
        let (xd, zd) = (x as f64, z as f64);
        let (px, pz) = (
            x + 3.0 * self.wobble.fbm(xd / 23.0, zd / 23.0, 2),
            z + 3.0 * self.wobble.fbm(xd / 23.0 + 50.0, zd / 23.0, 2),
        );
        let mut best = Hit::default();
        for (bi, &(g, per_cell)) in self.bands.iter().enumerate() {
            if per_cell <= 0.0 {
                continue;
            }
            let b = B_LO + bi as i32;
            let r_hi = (1u32 << (b + 1)) as f32;
            let reach = r_hi + (self.talus * self.height / 0.65).min(2.5 * r_hi) + 4.0;
            let (i0, i1) = (((px - reach) / g).floor() as i32, ((px + reach) / g).floor() as i32);
            let (j0, j1) = (((pz - reach) / g).floor() as i32, ((pz + reach) / g).floor() as i32);
            let bs = self.seed ^ (b as u32).wrapping_mul(0x9E37_79B9);
            for j in j0..=j1 {
                for i in i0..=i1 {
                    let hc = hash(i, j, bs);
                    let count = per_cell.floor() + ((hc & 0xFFFF) as f32 / 65536.0 < per_cell.fract()) as u32 as f32;
                    for q in 0..count as i32 {
                        let u = |k: i32| hash01(i * 7 + q, j * 13 + k, bs);
                        let (cx, cz) = ((i as f32 + u(1)) * g, (j as f32 + u(2)) * g);
                        let r = (1u32 << b) as f32 * libm::exp2f(u(3));
                        let (dx, dz) = (px - cx, pz - cz);
                        if dx * dx + dz * dz > (reach + r).powi(2) {
                            continue;
                        }
                        let Some((d_out, top_frac, hf)) =
                            self.formation(r, (dx, dz), [u(4), u(5), u(6), u(7), u(8), u(9)])
                        else {
                            continue;
                        };
                        if !present(cx, cz) {
                            continue;
                        }
                        let hit = if d_out <= 0.0 {
                            // Pinnacles: towers and the notches between them from a noise a few dozen
                            // blocks across (a massif breaks into towers down to about half its
                            // height), and a finer one that makes their tops jagged.
                            let (spikes, jag) = if self.pinnacles > 0.0 {
                                let towers = self.wobble.fbm(xd / 64.0 + 400.0, zd / 64.0 - 70.0, 3);
                                let fine = self.wobble.fbm(xd / 7.0 - 33.0, zd / 7.0 + 12.0, 2).abs();
                                (
                                    1.0 - self.pinnacles * 0.55 * smoothstep(-0.1, 0.3, -towers),
                                    self.pinnacles * 5.0 * fine,
                                )
                            } else {
                                (1.0, 0.0)
                            };
                            Hit { rise: floor_at(cx, cz) + hf * top_frac * spikes - jag - floor_here, part: Part::Rock }
                        } else {
                            let t = self.talus * hf;
                            let apron = (t / 0.65).min(2.5 * r).max(1.0);
                            if d_out >= apron {
                                continue;
                            }
                            Hit { rise: t * libm::powf(1.0 - d_out / apron, 1.6), part: Part::Talus }
                        };
                        if hit.rise > best.rise {
                            best = hit;
                        }
                    }
                }
            }
        }
        best
    }

    /// One formation of radius `r` seen from offset (dx, dz): distance outside its cliff
    /// (≤ 0 inside), how much of its full height stands there, and that full height.
    fn formation(&self, r: f32, (dx, dz): (f32, f32), u: [f32; 6]) -> Option<(f32, f32, f32)> {
        // Larger formations are often elongated, small ones round.
        let elong = 1.0 + 1.4 * u[0] * smoothstep(6.0, 60.0, r);
        let ang = u[1] * std::f32::consts::PI;
        let (ca, sa) = (libm::cosf(ang), libm::sinf(ang));
        let (a, b) = (dx * ca + dz * sa, -dx * sa + dz * ca);
        let (a, b) = ((a / elong.sqrt()).abs(), (b * elong.sqrt()).abs());
        // Joints in the rock make cliffs run straight and meet at corners: outlines between
        // round and blocky (a superellipse), with notches and alcoves along them.
        let p = 2.0 + 3.0 * u[5] * smoothstep(4.0, 30.0, r);
        let d = libm::powf(libm::powf(a, p) + libm::powf(b, p), 1.0 / p);
        let phi = libm::atan2f(b, a);
        let lobes = 1.0
            + 0.09 * libm::sinf(3.0 * phi + std::f32::consts::TAU * u[2])
            + 0.06 * libm::sinf(7.0 * phi + std::f32::consts::TAU * u[3])
            + 0.04 * libm::sinf(13.0 * phi + std::f32::consts::TAU * u[4]);
        let edge = r * lobes;
        // Smaller formations have lost more of their height.
        let hf = self.height * (0.62 + 0.38 * smoothstep(0.0, 1.2, r / self.height.max(1.0))) * (0.88 + 0.12 * u[2]);
        if d <= edge {
            // Spires (much narrower than tall) round off toward a point.
            let spire = 1.0 - smoothstep(0.15, 0.4, r / hf.max(1.0));
            let mut top = 1.0 - spire * 0.25 * (d / edge).powi(2);
            // Domes: the top rounded down toward the edge, which stands only (1 - dome) high.
            if self.dome > 0.0 {
                let t = (d / edge).min(1.0);
                top *= 1.0 - self.dome * (1.0 - (1.0 - t * t).max(0.0).sqrt());
            }
            Some((d - edge, top, hf))
        } else {
            Some(((d - edge) * elong.sqrt().min(1.5), 1.0, hf))
        }
    }
}
