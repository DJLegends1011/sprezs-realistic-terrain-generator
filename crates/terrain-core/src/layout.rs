//! How a continent is cut into biome regions.
//!
//! * **Land:** one large ragged continent with bays and offshore islands, from the rules.
//! * **Regions:** a warped power diagram. Each region has a site and a weight; a point
//!   belongs to the region with the smallest `|q - site|² - weight`, where `q` is the point
//!   moved by a smooth warp so borders wander instead of running straight. Raising a weight
//!   pushes that region's borders outward, which is how the tuner resizes a region.
//! * **Blending:** across a band around every border, weights fade from one region to the
//!   next. Columns blend their biomes' surface rules by these weights, and each region's
//!   relief eases down to the shared lowland (see `continent`), so neighbours meet smoothly.
//! * **Roll:** a new layout spreads sites over the land and gives each a biome from the
//!   palette, by each biome's placement rules (coast or inland, frequency, size), avoiding
//!   the same biome next door.

use rayon::prelude::*;

use crate::grid::{diffuse_implicit, distance_from, D8};
use crate::noise::{hash01, lerp, smoothstep, Simplex};
use crate::params::{Biome, ContinentRules, Region};

/// The land mask of a continent, on its simulation grid.
pub(crate) struct Land {
    pub ocean: Vec<bool>,
    /// Distance to the sea, in cells.
    pub coast: Vec<f32>,
}

/// One large ragged continent with bays and offshore islands. `None` if cancelled.
pub(crate) fn land(seed: u32, rules: &ContinentRules, n: usize, cancelled: &(dyn Fn() -> bool + Sync)) -> Option<Land> {
    let nf = n as f32;
    let shape = Simplex::new(seed ^ 0xB10C_0001);
    let warp = Simplex::new(seed ^ 0xB10C_0002);
    let coast = Simplex::new(seed ^ 0xB10C_0003);
    let bias = lerp(-0.55, 0.35, rules.land_fraction);
    // How ragged the coast is: 0 the compact landmass, with the land share only roughly met.
    let ragged = rules.coast_shape.clamp(0.0, 1.0);
    let mut score = vec![0.0f32; n * n];
    for (i, sc) in score.iter_mut().enumerate() {
        if i % n == 0 && cancelled() {
            return None;
        }
        let (x, z) = ((i % n) as f32 + 0.5, (i / n) as f32 + 0.5);
        let (u, v) = (x / nf - 0.5, z / nf - 0.5);
        let (ud, vd) = (u as f64, v as f64);
        let wa = 0.12 + 0.16 * ragged;
        let wu = u + wa * warp.fbm(ud * 2.0, vd * 2.0, 3);
        let wv = v + wa * warp.fbm(ud * 2.0 + 9.0, vd * 2.0 - 4.0, 3);
        let falloff = smoothstep(0.55, 0.97, 2.0 * (wu * wu + wv * wv).sqrt());
        let body = shape.fbm(ud * 2.2 + 3.0, vd * 2.2 - 1.0, 6);
        let round = 0.5 * body + 0.45 * (1.0 - falloff) - 1.3 * falloff + bias;
        *sc = if ragged > 0.0 {
            // The pull toward one round mass weakens and bays, sounds and headlands come in,
            // a few kilometres down to a few hundred metres across; the sea keeps a wavering margin
            // round the square's edge.
            let bays = coast.fbm(ud * 6.0 - 2.0, vd * 6.0 + 5.0, 5);
            let edge = smoothstep(0.85, 1.02, 2.0 * (wu.powi(4) + wv.powi(4)).sqrt().sqrt());
            let broken = 0.55 * body + 0.5 * bays + 0.2 * (1.0 - falloff) - 0.45 * falloff - 2.0 * edge;
            lerp(round - bias, broken, ragged)
        } else {
            round
        };
    }
    // A ragged coast meets the land share exactly: the level that leaves that share above it.
    let level = if ragged > 0.0 {
        let mut sorted = score.clone();
        sorted.sort_by(f32::total_cmp);
        sorted[(((1.0 - rules.land_fraction.clamp(0.0, 1.0)) * (sorted.len() - 1) as f32).round() as usize)
            .min(sorted.len() - 1)]
    } else {
        0.0
    };
    let ocean: Vec<bool> = (0..n * n)
        .map(|i| {
            let (x, z) = ((i % n) as f32 + 0.5, (i / n) as f32 + 0.5);
            let border = x < 1.0 || z < 1.0 || x > nf - 1.0 || z > nf - 1.0;
            border || score[i] <= level
        })
        .collect();
    let coast = distance_from(&ocean, n);
    Some(Land { ocean, coast })
}

/// Up to four regions and their weights (summing to 1) at one point.
#[derive(Clone, Copy, Debug, Default)]
pub struct Blend {
    /// The regions' indices: the first `len` entries count.
    pub k: [u16; 4],
    /// Each of those regions' weight, in the same order.
    pub w: [f32; 4],
    /// How many regions there are here: 1 to 4 in a blend [`Layout::blend`] returns.
    pub len: usize,
}

impl Blend {
    /// Each region here with its weight.
    pub fn iter(&self) -> impl Iterator<Item = (usize, f32)> + Clone + '_ {
        (0..self.len).map(|i| (self.k[i] as usize, self.w[i]))
    }

    /// The region with the largest weight.
    pub fn main(&self) -> usize {
        self.iter().fold((0, -1.0), |b, (k, w)| if w > b.1 { (k, w) } else { b }).0
    }

    /// The weight of region `k` here (0 if it isn't one of them).
    pub fn of(&self, k: usize) -> f32 {
        self.iter().find(|&(j, _)| j == k).map_or(0.0, |(_, w)| w)
    }
}

/// How many regions each grid cell keeps as candidates for the blend at points inside it.
const CANDIDATES: usize = 5;

/// Region geometry: who owns a point, and how neighbouring regions blend.
pub struct Layout {
    sites: Vec<[f32; 2]>,
    weights: Vec<f32>,
    warp_x: Simplex,
    warp_z: Simplex,
    warp_amp: f32,
    warp_scale: f64,
    /// Half the transition width, in blocks.
    half: f32,
    /// Per grid cell, the regions worth scoring at points inside it (nearest by score first;
    /// `u16::MAX` pads), so a lookup costs a handful of regions however many there are.
    index: Vec<[u16; CANDIDATES]>,
    n: usize,
    cell: f32,
}

impl Layout {
    pub(crate) fn new(regions: &[Region], seed: u32, rules: &ContinentRules, mpb: f32, n: usize, cell: f32) -> Self {
        let region_blocks = rules.region_km * 1000.0 / mpb;
        let mut l = Self {
            sites: regions.iter().map(|r| r.site).collect(),
            weights: regions.iter().map(|r| r.weight).collect(),
            warp_x: Simplex::new(seed ^ 0x4E61_0001),
            warp_z: Simplex::new(seed ^ 0x4E61_0002),
            // Gentle enough that the warp never folds space over itself, which would cut
            // regions into pieces.
            warp_amp: 0.09 * region_blocks,
            warp_scale: (0.9 * region_blocks).max(64.0) as f64,
            half: 0.5 * rules.blend_m / mpb,
            index: Vec::new(),
            n,
            cell,
        };
        // Candidates are the best-scoring regions at each cell centre. Points elsewhere in
        // the cell differ by at most about a cell (and the warp's change over it), which
        // can't promote a region from sixth place into the blend.
        let k = l.sites.len();
        let mut index = vec![[u16::MAX; CANDIDATES]; n * n];
        index.par_iter_mut().enumerate().for_each(|(i, slot)| {
            let (x, z) = (((i % n) as f32 + 0.5) * cell, ((i / n) as f32 + 0.5) * cell);
            let q = l.warped(x, z);
            let mut best: [(f32, u16); CANDIDATES] = [(f32::MAX, u16::MAX); CANDIDATES];
            for r in 0..k {
                let e = l.score(r, q);
                if e < best[CANDIDATES - 1].0 {
                    let mut j = CANDIDATES - 1;
                    while j > 0 && best[j - 1].0 > e {
                        best[j] = best[j - 1];
                        j -= 1;
                    }
                    best[j] = (e, r as u16);
                }
            }
            *slot = best.map(|(_, r)| r);
        });
        l.index = index;
        l
    }

    fn warped(&self, x: f32, z: f32) -> [f32; 2] {
        let (xd, zd) = (x as f64 / self.warp_scale, z as f64 / self.warp_scale);
        [x + self.warp_amp * self.warp_x.fbm(xd, zd, 2), z + self.warp_amp * self.warp_z.fbm(xd + 31.0, zd - 17.0, 2)]
    }

    fn score(&self, k: usize, q: [f32; 2]) -> f32 {
        let s = self.sites[k];
        (q[0] - s[0]).powi(2) + (q[1] - s[1]).powi(2) - self.weights[k]
    }

    fn candidates(&self, x: f32, z: f32) -> &[u16] {
        let n = self.n as i64;
        let (cx, cz) =
            (((x / self.cell).floor() as i64).clamp(0, n - 1), ((z / self.cell).floor() as i64).clamp(0, n - 1));
        let c = &self.index[(cz * n + cx) as usize];
        let len = c.iter().position(|&r| r == u16::MAX).unwrap_or(CANDIDATES);
        &c[..len]
    }

    /// The region a block position belongs to.
    pub fn owner(&self, x: f32, z: f32) -> usize {
        let q = self.warped(x, z);
        self.candidates(x, z)
            .iter()
            .map(|&k| k as usize)
            .min_by(|&a, &b| self.score(a, q).total_cmp(&self.score(b, q)).then(a.cmp(&b)))
            .unwrap_or(0)
    }

    /// Region weights at a block position: 1 deep inside a region, crossing 0.5 at its
    /// border and falling to 0 half a transition width beyond it.
    pub fn blend(&self, x: f32, z: f32) -> Blend {
        let q = self.warped(x, z);
        let cand = self.candidates(x, z);
        let mut out = Blend::default();
        if cand.len() <= 1 || self.half <= 0.0 {
            out.k[0] = self.owner(x, z) as u16;
            out.w[0] = 1.0;
            out.len = 1;
            return out;
        }
        let mut e = [0.0f32; CANDIDATES];
        for (i, &k) in cand.iter().enumerate() {
            e[i] = self.score(k as usize, q);
        }
        // Signed distance from q to each region's border (positive inside): to the nearest
        // bisector, which in a power diagram is a straight line between the two sites.
        let mut total = 0.0;
        for (a, &ka) in cand.iter().enumerate() {
            let sa = self.sites[ka as usize];
            let mut d = f32::MAX;
            for (b, &kb) in cand.iter().enumerate() {
                if a == b {
                    continue;
                }
                let sb = self.sites[kb as usize];
                let sep = ((sa[0] - sb[0]).powi(2) + (sa[1] - sb[1]).powi(2)).sqrt().max(1e-3);
                d = d.min((e[b] - e[a]) / (2.0 * sep));
            }
            let w = smoothstep(-self.half, self.half, d);
            if w > 0.0 && out.len < 4 {
                out.k[out.len] = ka;
                out.w[out.len] = w;
                out.len += 1;
                total += w;
            }
        }
        if out.len == 0 {
            out.k[0] = self.owner(x, z) as u16;
            out.w[0] = 1.0;
            out.len = 1;
            return out;
        }
        for w in &mut out.w[..out.len] {
            *w /= total;
        }
        out
    }

    /// The weight region `k` needs for its border to pass through block (x, z): larger than
    /// its own if that point lies outside it (the region grows to reach it), smaller if
    /// inside. Every other region keeps its weight. `None` without a region `k`, or with no
    /// other region to share a border with.
    pub fn weight_through(&self, k: usize, x: f32, z: f32) -> Option<f32> {
        if k >= self.sites.len() || self.sites.len() < 2 {
            return None;
        }
        let q = self.warped(x, z);
        let rival = (0..self.sites.len()).filter(|&j| j != k).map(|j| self.score(j, q)).fold(f32::MAX, f32::min);
        let s = self.sites[k];
        Some((q[0] - s[0]).powi(2) + (q[1] - s[1]).powi(2) - rival)
    }

    /// Owner of every grid cell (at its centre).
    pub(crate) fn owners(&self) -> Vec<u16> {
        let (n, cell) = (self.n, self.cell);
        (0..n * n).map(|i| self.owner(((i % n) as f32 + 0.5) * cell, ((i / n) as f32 + 0.5) * cell) as u16).collect()
    }
}

/// The lowland the regions sit in, as an absolute Y per cell. It rises gently inland from
/// the coast. Along region borders, where every region drains, it is also made to fall all
/// the way to the sea (depressions along the borders are filled), so water that leaves a
/// region always finds a way out; that adjustment is spread smoothly into the regions.
/// Returns the lowland and the border cells (land cells with a neighbour in another region).
pub(crate) fn lowland(
    land: &Land,
    owner: &[u16],
    n: usize,
    sea: f32,
    rise: f32,
    scale_cells: f32,
) -> (Vec<f32>, Vec<bool>) {
    let len = n * n;
    let base: Vec<f32> =
        (0..len)
            .map(|i| {
                if land.ocean[i] {
                    sea
                } else {
                    sea + rise * (1.0 - libm::expf(-land.coast[i] / scale_cells.max(1.0)))
                }
            })
            .collect();
    let border: Vec<bool> = (0..len)
        .map(|i| {
            if land.ocean[i] {
                return false;
            }
            let (cx, cz) = ((i % n) as i32, (i / n) as i32);
            D8.iter().any(|&(dx, dz, _)| {
                let (x, z) = (cx + dx, cz + dz);
                x >= 0 && z >= 0 && x < n as i32 && z < n as i32 && {
                    let j = z as usize * n + x as usize;
                    !land.ocean[j] && owner[j] != owner[i]
                }
            })
        })
        .collect();
    if !border.iter().any(|b| *b) {
        return (base, border);
    }
    let filled = flood_within(&base, n, &land.ocean, &border, 1e-3);
    let fixed: Vec<bool> = (0..len).map(|i| land.ocean[i] || border[i]).collect();
    let mut lift: Vec<f32> = (0..len).map(|i| if border[i] { filled[i] - base[i] } else { 0.0 }).collect();
    if lift.iter().any(|v| *v > 1e-3) {
        // Spread the lift smoothly (close to harmonic) away from the borders.
        let alpha = vec![60.0f32; len];
        for _ in 0..4 {
            diffuse_implicit(&mut lift, n, &fixed, &alpha);
        }
    }
    ((0..len).map(|i| base[i] + lift[i].max(0.0)).collect(), border)
}

/// Priority-flood that only travels through `within` cells, from `outlet` cells. Cells it
/// can't reach keep their height.
fn flood_within(h: &[f32], n: usize, outlet: &[bool], within: &[bool], eps: f32) -> Vec<f32> {
    use std::cmp::Reverse;
    use std::collections::BinaryHeap;
    let mut filled = h.to_vec();
    let mut seen = vec![false; n * n];
    let mut heap = BinaryHeap::new();
    for i in 0..n * n {
        if outlet[i] {
            seen[i] = true;
            heap.push(Reverse((h[i].max(0.0).to_bits(), i)));
        }
    }
    while let Some(Reverse((_, c))) = heap.pop() {
        let (cx, cz) = ((c % n) as i32, (c / n) as i32);
        for &(dx, dz, _) in &D8 {
            let (x, z) = (cx + dx, cz + dz);
            if x < 0 || z < 0 || x >= n as i32 || z >= n as i32 {
                continue;
            }
            let j = z as usize * n + x as usize;
            if seen[j] || !within[j] {
                continue;
            }
            seen[j] = true;
            filled[j] = filled[j].max(filled[c] + eps);
            heap.push(Reverse((filled[j].max(0.0).to_bits(), j)));
        }
    }
    filled
}

/// A new layout: sites spread over the land, each given a biome from `palette` by the
/// biomes' placement rules. Returns the regions and the palette entry each came from.
pub(crate) fn roll(
    seed: u32,
    rules: &ContinentRules,
    mpb: f32,
    palette: &[Biome],
    land: &Land,
    n: usize,
    cell: f32,
) -> (Vec<Region>, Vec<usize>) {
    let land_cells: Vec<usize> = (0..n * n).filter(|&i| !land.ocean[i]).collect();
    let centre = |i: usize| [((i % n) as f32 + 0.5) * cell, ((i / n) as f32 + 0.5) * cell];
    let region_blocks = rules.region_km * 1000.0 / mpb;
    let area = land_cells.len() as f32 * cell * cell;
    let count = if palette.len() <= 1 || land_cells.is_empty() {
        1
    } else {
        ((area / (0.8 * region_blocks * region_blocks)).round() as usize).clamp(1, 2000)
    };
    let hs = seed ^ 0x2E61_0000;
    // Sites: Mitchell's best candidate, so they spread out without a grid.
    let mut sites: Vec<usize> = Vec::with_capacity(count);
    if land_cells.is_empty() {
        sites.push(n * n / 2 + n / 2);
    }
    while sites.len() < count {
        let k = sites.len() as i32;
        let pick = (0..16)
            .map(|t| land_cells[(hash01(k, t, hs) * land_cells.len() as f32) as usize % land_cells.len()])
            .max_by(|&a, &b| {
                let near = |c: usize| {
                    sites
                        .iter()
                        .map(|&s| {
                            let (p, q) = (centre(c), centre(s));
                            (p[0] - q[0]).powi(2) + (p[1] - q[1]).powi(2)
                        })
                        .fold(f32::MAX, f32::min)
                };
                near(a).total_cmp(&near(b)).then(b.cmp(&a))
            })
            .unwrap();
        sites.push(pick);
    }
    let spacing = (area / count as f32).sqrt();
    // Biomes, by placement rules, avoiding the same biome next door.
    let mut chosen: Vec<usize> = Vec::with_capacity(count);
    for (k, &c) in sites.iter().enumerate() {
        // A coastal biome needs the sea; an inland one prefers sites far from it, but on a
        // small continent every region touches the coast, so that is a preference only.
        let inland = land.coast[c] * cell / region_blocks;
        let coastal = inland < 0.5;
        let fit = |b: &Biome| match b.placement.coast.round() as i32 {
            1 => coastal as i32 as f32,
            -1 => 0.25 + 0.75 * smoothstep(0.1, 0.5, inland),
            _ => 1.0,
        };
        let neighbours: Vec<usize> = (0..k)
            .filter(|&j| {
                let (p, q) = (centre(c), centre(sites[j]));
                ((p[0] - q[0]).powi(2) + (p[1] - q[1]).powi(2)).sqrt() < 1.7 * spacing
            })
            .map(|j| chosen[j])
            .collect();
        let score = |b: usize, strict: bool| {
            let p = &palette[b];
            let fit = if strict { fit(p) } else { 1.0 };
            fit * p.placement.frequency.max(0.0) * if neighbours.contains(&b) { 0.15 } else { 1.0 }
        };
        let mut weights: Vec<f32> = (0..palette.len()).map(|b| score(b, true)).collect();
        if weights.iter().sum::<f32>() <= 0.0 {
            weights = (0..palette.len()).map(|b| score(b, false)).collect();
        }
        if weights.iter().sum::<f32>() <= 0.0 {
            weights = vec![1.0; palette.len()];
        }
        let mut r = hash01(k as i32, 77, hs) * weights.iter().sum::<f32>();
        let mut pick = palette.len() - 1;
        for (b, w) in weights.iter().enumerate() {
            if r < *w {
                pick = b;
                break;
            }
            r -= w;
        }
        chosen.push(pick);
    }
    let regions = sites
        .iter()
        .zip(&chosen)
        .enumerate()
        .map(|(k, (&c, &b))| {
            let size = palette[b].placement.size.max(0.1);
            Region {
                id: k as u32,
                biome: palette[b].clone(),
                site: centre(c),
                weight: (size * size - 1.0) * (0.5 * spacing).powi(2),
            }
        })
        .collect();
    (regions, chosen)
}
