//! Lakes, at the count and size the water rules ask for, plus small lakes at the heads of
//! rivers so streams flow out of something rather than out of the ground.
//!
//! A lake starts at a dam site (its outlet) on a stream. Water rises from the lowest ground
//! just upstream, cell by cell, inside the site's own catchment, until it covers the target
//! area. Lakes need gentle ground: in a steep valley the dam would have to stand taller than
//! `max_dam` before the water covered much, and digging a big basin into a mountainside
//! looks like a quarry. So the count is always honoured, but a lake that won't fit at its
//! size is tried at other sites and then smaller (down to a pond), and the report says how
//! many came out smaller. At most `DIG` blocks are dug to round a basin off. On flat ground,
//! where the water would spread far past its size, a low natural levee keeps it to size.
//!
//! The dam is a moraine, not a wall: the rim around the lake stands a little over the water
//! and outside the catchment the ground falls away from it in a smooth apron. The hydrology
//! pass then finds each lake like any other closed hollow.

use std::cmp::Reverse;
use std::collections::BinaryHeap;

use crate::grid::{distance_from, priority_flood, receivers};
use crate::noise::{hash01, smoothstep, Simplex};
use crate::params::WaterRules;

const NEIGHBOURS: [(i64, i64); 8] = [(-1, -1), (0, -1), (1, -1), (-1, 0), (1, 0), (-1, 1), (0, 1), (1, 1)];
/// Fall of a dam's outer face, blocks per block (about 19°, like a moraine).
const DAM_SLOPE: f32 = 0.35;
/// How far into rising ground a lake may be dug, in blocks.
const DIG: f32 = 2.0;
/// Width, in blocks, over which a dam apron blends into the ground it covers.
const BLEND: f32 = 3.0;
/// How thick a lake's rim is, in cells, at or above the water. Ground between cells is
/// interpolated over a 4 × 4 neighbourhood, so a one-cell rim lets it sag under the water
/// just outside (most of all diagonally), which then has to be walled in.
pub(crate) const RIM_RINGS: usize = 1;
/// How many cells out from a lake its dam apron reaches at most.
const APRON_CELLS: f32 = 6.0;

/// Everything a lake site needs to know about the continent.
pub(crate) struct Ground<'a> {
    pub n: usize,
    pub ocean: &'a [bool],
    /// Where lakes may go: their outlets and the ground they flood.
    pub core: &'a [bool],
    pub precip_mm: &'a [f32],
    pub glaciation: &'a [f32],
    /// Square kilometres per cell.
    pub cell_km2: f32,
    /// Blocks per cell.
    pub cell_blocks: f32,
    pub mpb: f32,
    /// Upstream area (km², rain-weighted) a channel needs to be a river.
    pub river_km2: f32,
    /// Tallest dam allowed, in blocks above the dam site.
    pub max_dam: f32,
    pub seed: u32,
}

/// What the lake pass did, for the stats and the tuner.
#[derive(Clone, Debug, Default)]
pub(crate) struct LakeReport {
    pub requested: usize,
    pub placed: usize,
    /// Placed smaller than asked: no site could hold them at full size.
    pub reduced: usize,
    /// Small lakes made at river heads.
    pub sources: usize,
    /// Outlet (dam site) cell of every lake made.
    pub outlets: Vec<usize>,
}

struct Basin<'a> {
    g: &'a Ground<'a>,
    /// Who drains into each cell (CSR: `donors[start[c]..start[c + 1]]`).
    start: Vec<u32>,
    donors: Vec<u32>,
    catchment: Vec<u32>,
    seen: Vec<u32>,
    stamp: u32,
    /// Cells under (or shaped for) a lake already, so later lakes keep clear.
    taken: Vec<bool>,
}

/// The 8 neighbours of cell `c` on an `n` × `n` grid; `None` past the edge.
fn neighbours(n: usize, c: usize) -> [Option<usize>; 8] {
    let n = n as i64;
    let (cx, cz) = ((c as i64) % n, (c as i64) / n);
    NEIGHBOURS.map(|(ox, oz)| {
        let (x, z) = (cx + ox, cz + oz);
        (x >= 0 && z >= 0 && x < n && z < n).then(|| (z * n + x) as usize)
    })
}

impl Basin<'_> {
    /// Makes a lake of about `area` cells whose outlet is `d`. Changes the ground and returns
    /// true only if the lake covers at least `min_share` of `area` without reaching the sea or
    /// the edge of the world.
    fn make(&mut self, height: &mut [f32], d: usize, area: usize, min_share: f32) -> bool {
        let g = self.g;
        self.stamp += 1;
        let stamp = self.stamp;
        // The outlet's catchment: everything that drains through it.
        let mut stack = vec![d];
        self.catchment[d] = stamp;
        while let Some(c) = stack.pop() {
            for k in self.start[c]..self.start[c + 1] {
                let u = self.donors[k as usize] as usize;
                if self.catchment[u] != stamp {
                    self.catchment[u] = stamp;
                    stack.push(u);
                }
            }
        }
        // Fill from the lowest ground just upstream of the outlet.
        let mut heap = BinaryHeap::new();
        for k in self.start[d]..self.start[d + 1] {
            let u = self.donors[k as usize] as usize;
            if !self.taken[u] {
                self.seen[u] = stamp;
                heap.push(Reverse((height[u].max(0.0).to_bits(), u)));
            }
        }
        let mut level = f32::NEG_INFINITY;
        let mut lake: Vec<usize> = Vec::new();
        let mut dug: Vec<usize> = Vec::new();
        // The dam has reached its height: the water stops rising.
        let mut capped = false;
        while let Some(Reverse((bits, c))) = heap.pop() {
            let h = f32::from_bits(bits);
            if h > level {
                // The water would have to rise to h to take this cell.
                if lake.len() >= area {
                    break;
                }
                if !capped && h - height[d] > g.max_dam {
                    capped = true;
                    if level == f32::NEG_INFINITY {
                        level = height[d];
                    }
                }
                if capped && h - level > DIG {
                    break; // too steep to go on
                }
            }
            if lake.len() >= 2 * area {
                break; // flat ground: a levee keeps it to size
            }
            if capped && h > level {
                dug.push(c);
            } else {
                level = level.max(h);
            }
            lake.push(c);
            for nb in neighbours(g.n, c).into_iter().flatten() {
                if nb != d && self.catchment[nb] == stamp && self.seen[nb] != stamp && !g.ocean[nb] && !self.taken[nb] {
                    self.seen[nb] = stamp;
                    heap.push(Reverse((height[nb].max(0.0).to_bits(), nb)));
                }
            }
        }
        if lake.len() < 2 || (lake.len() as f32) < min_share * area as f32 {
            return false;
        }
        // A lake touching the sea or the world's edge would drain away.
        for &c in &lake {
            for nb in neighbours(g.n, c) {
                match nb {
                    None => return false,
                    Some(nb) if g.ocean[nb] => return false,
                    _ => {}
                }
            }
        }
        // The lake fills to the crest: a block and a half over the highest flooded ground.
        let crest = level + 1.5;
        for &c in &dug {
            height[c] = height[c].min(crest - 2.5);
        }
        self.shape(height, d, &lake, crest, stamp);
        true
    }

    /// The rim and the dam apron around a lake. Distances are true (Euclidean) distances to
    /// the nearest lake cell, so nothing comes out square, and the apron is blended into the
    /// ground with a smooth maximum, so it leaves no crease where it meets the hillside.
    fn shape(&mut self, height: &mut [f32], d: usize, lake: &[usize], crest: f32, stamp: u32) {
        let g = self.g;
        let n = g.n;
        let cell = g.cell_blocks;
        // Lake cells are marked with `seen = !stamp` while shaping.
        let mark = !stamp;
        for &c in lake {
            self.seen[c] = mark;
            self.taken[c] = true;
        }
        let edge: Vec<(i64, i64)> = lake
            .iter()
            .filter(|&&c| neighbours(n, c).into_iter().flatten().any(|nb| self.seen[nb] != mark))
            .map(|&c| ((c % n) as i64, (c / n) as i64))
            .collect();
        let reach = APRON_CELLS.ceil() as i64 + 1;
        let (mut x0, mut z0, mut x1, mut z1) = (i64::MAX, i64::MAX, i64::MIN, i64::MIN);
        for &(x, z) in &edge {
            (x0, z0, x1, z1) = (x0.min(x), z0.min(z), x1.max(x), z1.max(z));
        }
        let smax = |a: f32, b: f32| {
            let h = (BLEND - (a - b).abs()).max(0.0) / BLEND;
            a.max(b) + h * h * BLEND / 4.0
        };
        for z in (z0 - reach).max(0)..=(z1 + reach).min(n as i64 - 1) {
            for x in (x0 - reach).max(0)..=(x1 + reach).min(n as i64 - 1) {
                let i = z as usize * n + x as usize;
                if self.seen[i] == mark || g.ocean[i] {
                    continue;
                }
                let (mut dist2, mut cheb) = (i64::MAX, i64::MAX);
                for &(ex, ez) in &edge {
                    let (dx, dz) = ((ex - x).abs(), (ez - z).abs());
                    dist2 = dist2.min(dx * dx + dz * dz);
                    cheb = cheb.min(dx.max(dz));
                }
                let dist = (dist2 as f32).sqrt();
                if dist > APRON_CELLS {
                    continue;
                }
                if self.catchment[i] != stamp {
                    // Dam apron: from the rim the ground falls away gently.
                    let face = crest - DAM_SLOPE * (dist - 2.0).max(0.0) * cell;
                    height[i] = smax(height[i], face);
                }
                if cheb as usize <= RIM_RINGS {
                    // The rim holds the water: two cells deep, so the ground interpolated
                    // between it and the lake never dips under the water.
                    height[i] = height[i].max(crest);
                    self.taken[i] = true;
                }
            }
        }
        height[d] = height[d].max(crest);
        self.taken[d] = true;
    }
}

/// How water runs over the ground as it stands: depressions filled, where each cell drains
/// to, the rain-weighted area above it (km²), and who drains into each cell (CSR:
/// `donors[start[c]..start[c + 1]]`).
struct Drainage {
    filled: Vec<f32>,
    recv: Vec<u32>,
    flow: Vec<f32>,
    start: Vec<u32>,
    donors: Vec<u32>,
}

fn drainage(height: &[f32], g: &Ground) -> Drainage {
    let n = g.n;
    let len = n * n;
    let flood = priority_flood(height, n, g.ocean, 1e-3);
    let (recv, _) = receivers(&flood.filled, n, g.ocean);
    let mut flow: Vec<f32> = g.precip_mm.iter().map(|p| g.cell_km2 * (p / 1000.0).max(0.02)).collect();
    for &c in flood.order.iter().rev() {
        let (c, r) = (c as usize, recv[c as usize] as usize);
        if r != c {
            flow[r] += flow[c];
        }
    }
    let mut start = vec![0u32; len + 1];
    for (c, &r) in recv.iter().enumerate() {
        if r as usize != c {
            start[r as usize + 1] += 1;
        }
    }
    for i in 0..len {
        start[i + 1] += start[i];
    }
    let mut fill = start.clone();
    let mut donors = vec![0u32; start[len] as usize];
    for (c, &r) in recv.iter().enumerate() {
        if r as usize != c {
            donors[fill[r as usize] as usize] = c as u32;
            fill[r as usize] += 1;
        }
    }
    Drainage { filled: flood.filled, recv, flow, start, donors }
}

/// Makes `requested` lakes, plus the lakes at river sources the water rules ask for, in
/// `height`.
pub(crate) fn dam_lakes(height: &mut [f32], g: &Ground, water: &WaterRules, requested: usize) -> LakeReport {
    let n = g.n;
    let len = n * n;
    let mut report = LakeReport { requested, ..Default::default() };
    if requested == 0 && water.source_lakes <= 0.0 {
        return report;
    }
    // Drainage on the surface as it stands.
    let Drainage { filled, flow, start, donors, .. } = drainage(height, g);
    let coast = distance_from(g.ocean, n);
    let land = (0..len).filter(|&i| !g.ocean[i]).count();
    if land == 0 {
        return report;
    }
    let xz = |i: usize| ((i % n) as i64, (i / n) as i64);
    // Allowed, inland, off the grid's edge, and not in a hollow that already holds water.
    let inland: Vec<bool> = (0..len)
        .map(|i| {
            let (x, z) = xz(i);
            g.core[i]
                && x >= 2
                && z >= 2
                && x < n as i64 - 2
                && z < n as i64 - 2
                && coast[i] >= 2.0
                && filled[i] - height[i] < 0.01
        })
        .collect();

    // Lake sizes in cells: within a fifth of the typical width, and no single lake over a
    // quarter of the land.
    let size_cells = (water.lake_size_m / g.mpb / g.cell_blocks).max(0.5);
    let typical = std::f32::consts::FRAC_PI_4 * size_cells * size_cells;
    let cap = (0.25 * land as f32).max(2.0);
    // Scale 0 is a pond: a few cells, wherever the ground allows one.
    let area_at = |i: usize, scale: f32| -> usize {
        if scale <= 0.0 {
            return 3;
        }
        let (x, z) = xz(i);
        let k = 1.0 + 0.2 * (2.0 * hash01(x as i32, z as i32, g.seed ^ 0x1A4E_0002) - 1.0);
        ((typical * scale * k * k).min(cap).round() as usize).max(2)
    };

    let mut basin = Basin {
        g,
        start,
        donors,
        catchment: vec![0; len],
        seen: vec![0; len],
        stamp: 0,
        taken: g.core.iter().map(|c| !c).collect(),
    };

    // The requested lakes: the best sites first (wet, once glaciated, gentle valley floors,
    // with a random factor so they spread), any inland stream cell if it comes to that.
    if requested > 0 {
        let grad = |i: usize| {
            let (x, z) = xz(i);
            let at =
                |x: i64, z: i64| height[(z.clamp(0, n as i64 - 1) as usize) * n + x.clamp(0, n as i64 - 1) as usize];
            let gx = (at(x + 1, z) - at(x - 1, z)) / (2.0 * g.cell_blocks);
            let gz = (at(x, z + 1) - at(x, z - 1)) / (2.0 * g.cell_blocks);
            (gx * gx + gz * gz).sqrt()
        };
        let mut sites: Vec<(f32, usize)> = (0..len)
            .filter(|&i| !g.ocean[i] && inland[i] && basin.start[i + 1] > basin.start[i])
            .map(|i| {
                let (x, z) = xz(i);
                let wet = smoothstep(250.0, 900.0, g.precip_mm[i]) * (0.6 + 0.8 * g.glaciation[i]).min(1.4);
                let stream = smoothstep(0.05 * g.river_km2, 0.5 * g.river_km2, flow[i]);
                let gentle = 1.0 - smoothstep(0.02, 0.25, grad(i));
                (
                    (0.1 + wet)
                        * (0.2 + stream)
                        * (0.1 + gentle)
                        * (0.2 + hash01(x as i32, z as i32, g.seed ^ 0x1A4E_0001)),
                    i,
                )
            })
            .collect();
        sites.sort_by(|a, b| b.0.total_cmp(&a.0).then(a.1.cmp(&b.1)));
        // Full size first, spread out; then closer together; then smaller, down to ponds,
        // until the count is met. (size scale, spacing in typical widths, share of the size
        // a lake must reach to count)
        let passes = [
            (1.0, 1.2, 0.8),
            (1.0, 0.6, 0.8),
            (0.6, 0.5, 0.7),
            (0.35, 0.4, 0.6),
            (0.2, 0.0, 0.5),
            (0.08, 0.0, 0.5),
            (0.0, 0.0, 0.3),
        ];
        for (scale, spread, share) in passes {
            let spacing = (spread * size_cells * f32::sqrt(scale)).max(2.0);
            // Each try walks a catchment, so on a big continent only the best sites get one.
            let mut tries = 60 + 20 * (requested - report.placed);
            for &(_, d) in &sites {
                if report.placed >= requested || tries == 0 {
                    break;
                }
                let (dx, dz) = xz(d);
                if basin.taken[d]
                    || report.outlets.iter().any(|&m| {
                        let (mx, mz) = xz(m);
                        ((((mx - dx).pow(2) + (mz - dz).pow(2)) as f32).sqrt()) < spacing
                    })
                {
                    continue;
                }
                tries -= 1;
                if basin.make(height, d, area_at(d, scale), share) {
                    report.placed += 1;
                    report.reduced += (scale < 1.0) as usize;
                    report.outlets.push(d);
                }
            }
        }
    }

    // Small lakes where rivers begin, so streams flow out of them.
    if water.source_lakes > 0.0 {
        let heads: Vec<usize> = (0..len)
            .filter(|&i| {
                !g.ocean[i]
                    && flow[i] >= g.river_km2
                    && inland[i]
                    && (basin.start[i]..basin.start[i + 1])
                        .all(|k| flow[basin.donors[k as usize] as usize] < g.river_km2)
            })
            .collect();
        for d in heads {
            let (x, z) = xz(d);
            if hash01(x as i32, z as i32, g.seed ^ 0x1A4E_0003) >= water.source_lakes || basin.taken[d] {
                continue;
            }
            if [(0.15, 0.5), (0.06, 0.5), (0.0, 0.3)]
                .iter()
                .any(|&(scale, share)| basin.make(height, d, area_at(d, scale), share))
            {
                report.sources += 1;
                report.outlets.push(d);
            }
        }
    }
    report
}

/// How much higher than its outlet a lake's upstream end may be before the lake stops, as a
/// share of its depth: the valley floor is dug down by that much (ice overdeepens troughs), so
/// steep reaches make short lakes and gentle ones long lakes.
const RISE_PER_DEPTH: f32 = 1.0;

/// What the lakes along rivers came to.
#[derive(Clone, Debug, Default)]
pub(crate) struct RiverLakes {
    pub placed: usize,
    /// Outlet cell of each.
    pub outlets: Vec<usize>,
}

/// The water rules for lakes along rivers at a cell: the share of the main rivers' length to
/// put under lakes, the lake size (m), and the upstream area it takes to be a river (km²).
pub(crate) struct AlongRules {
    pub share: f32,
    pub size_m: f32,
    pub river_km2: f32,
}

/// Long lakes along the main rivers, as ice leaves them in mountain valleys (ribbon lakes,
/// lochs, finger lakes), so a river runs from lake to lake. Where `rules` gives a cell a share,
/// about that share of the rivers there twice the size it takes to be a river ends up
/// under lakes four fifths of its lake size wide and up to two and a half times as long, shorter on steep reaches and
/// short rivers. Run over
/// the whole continent, so lakes lie on the big rivers wherever they run.
///
/// Each lake lies along a stretch of river above its outlet, the gentlest stretches first.
/// The valley floor there is dug into a basin, deepest along the river, and the ground right
/// beside it cut back to a bank where it stood steeper; a low moraine across the valley at
/// the outlet holds the water, which spills over the outlet into the river below. The
/// hydrology pass then fills it like any other hollow, and the river leaves it there.
pub(crate) fn river_lakes(height: &mut [f32], g: &Ground, rules: &(dyn Fn(usize) -> AlongRules + Sync)) -> RiverLakes {
    let n = g.n;
    let len = n * n;
    let mut out = RiverLakes::default();
    let rules: Vec<AlongRules> = (0..len).map(rules).collect();
    if rules.iter().all(|r| r.share <= 0.0) {
        return out;
    }
    let Drainage { filled, recv, flow, start, donors } = drainage(height, g);
    let coast = distance_from(g.ocean, n);
    let xz = |i: usize| ((i % n) as i64, (i / n) as i64);
    let ok = |i: usize| {
        let (x, z) = xz(i);
        g.core[i] && !g.ocean[i] && coast[i] >= 3.0 && x >= 3 && z >= 3 && x < n as i64 - 3 && z < n as i64 - 3
    };
    // The main rivers: twice the area it takes to be a river, on open ground, where
    // lakes are asked for.
    let on_main: Vec<bool> = (0..len)
        .map(|i| ok(i) && rules[i].share > 0.0 && flow[i] >= 2.0 * rules[i].river_km2 && filled[i] - height[i] < 0.01)
        .collect();
    let target: f32 = (0..len).filter(|&i| on_main[i]).map(|i| rules[i].share.min(1.0)).sum();
    if target <= 0.0 {
        return out;
    }
    // Size, in cells, from the lake size at an outlet: four fifths of it wide and up to two and
    // a half times as long; depth in blocks.
    let shape = |d: usize| {
        let size = (rules[d].size_m / g.mpb / g.cell_blocks).max(1.0);
        let depth = (0.06 * size * g.cell_blocks).clamp(5.0, 30.0);
        ((0.4 * size).max(1.0), (2.5 * size).round().max(3.0) as usize, depth, (0.3 * size).round().max(3.0) as usize)
    };
    // The river upstream of a cell: its biggest tributary, while that is a river.
    let up = |c: usize| -> Option<usize> {
        (start[c]..start[c + 1])
            .map(|k| donors[k as usize] as usize)
            .filter(|&u| flow[u] >= rules[u].river_km2)
            .max_by(|&a, &b| flow[a].total_cmp(&flow[b]))
    };
    // Outlets, the gentlest reaches first (with a random factor, so lakes spread out).
    let mut sites: Vec<(f32, usize)> = (0..len)
        .filter(|&i| on_main[i])
        .map(|i| {
            let long = shape(i).1;
            let (mut c, mut k) = (i, 0);
            while k < long / 2 {
                match up(c) {
                    Some(u) => (c, k) = (u, k + 1),
                    None => break,
                }
            }
            let grad = (height[c] - height[i]) / ((k.max(1)) as f32 * g.cell_blocks);
            let gentle = 1.0 - smoothstep(0.005, 0.08, grad);
            let (x, z) = xz(i);
            ((0.2 + gentle) * (0.3 + hash01(x as i32, z as i32, g.seed ^ 0x21F7)), i)
        })
        .collect();
    sites.sort_by(|a, b| b.0.total_cmp(&a.0).then(a.1.cmp(&b.1)));
    // Cells under a lake, its banks or its dam, or the river just below one: kept clear.
    let mut taken = vec![false; len];
    let mut covered = 0usize;
    // Bays and points along the shores.
    let lobes = Simplex::new(g.seed ^ 0x21F9);
    for &(_, d) in &sites {
        if covered as f32 >= target {
            break;
        }
        if taken[d] {
            continue;
        }
        let (half_w, long, depth, shortest) = shape(d);
        let max_rise = RISE_PER_DEPTH * depth;
        let level = height[d];
        // Up the river from the outlet, as far as the lake's length, the river stays a river
        // on open ground, and the floor hasn't risen too far above the outlet.
        let mut path = Vec::with_capacity(long);
        let mut c = d;
        while path.len() < long {
            let Some(u) = up(c) else { break };
            if !ok(u) || taken[u] || rules[u].share <= 0.0 || height[u] - level > max_rise {
                break;
            }
            path.push(u);
            c = u;
        }
        // As long as the river allows, down to a quarter of its width.
        if path.len() < shortest {
            continue;
        }
        // Distance (cells) from (x, z) to the river through the outlet and up the path, and
        // how far along it the nearest point lies (0 at the outlet, 1 at the head).
        let pts: Vec<(f32, f32)> =
            std::iter::once(d).chain(path.iter().copied()).map(|i| ((i % n) as f32, (i / n) as f32)).collect();
        let total = (pts.len() - 1) as f32;
        let nearest = |x: f32, z: f32| -> (f32, f32) {
            let mut best = (f32::INFINITY, 0.0);
            for s in 0..pts.len() - 1 {
                let ((ax, az), (bx, bz)) = (pts[s], pts[s + 1]);
                let (dx, dz) = (bx - ax, bz - az);
                let t = (((x - ax) * dx + (z - az) * dz) / (dx * dx + dz * dz).max(1e-6)).clamp(0.0, 1.0);
                let (px, pz) = (ax + t * dx, az + t * dz);
                let dist = ((x - px).powi(2) + (z - pz).powi(2)).sqrt();
                if dist < best.0 {
                    best = (dist, (s as f32 + t) / total);
                }
            }
            best
        };
        // Its width along it: narrow at the outlet, full in the middle, rounded at the head.
        let width = |along: f32| {
            half_w * (0.35 + 0.65 * smoothstep(0.0, 0.25, along)) * (0.4 + 0.6 * smoothstep(1.0, 0.8, along))
        };
        let reach = (1.6 * half_w + 3.0).ceil() as i64;
        let (mut x0, mut z0, mut x1, mut z1) = (i64::MAX, i64::MAX, i64::MIN, i64::MIN);
        for &(x, z) in &pts {
            (x0, z0, x1, z1) = (x0.min(x as i64), z0.min(z as i64), x1.max(x as i64), z1.max(z as i64));
        }
        let (ox, oz) = pts[0];
        // The river below the outlet, which the moraine leaves a gap for.
        let mut below = Vec::new();
        let mut c = d;
        while below.len() < (2.0 * half_w) as usize + 3 {
            let r = recv[c] as usize;
            if r == c {
                break;
            }
            below.push(r);
            c = r;
        }
        // The ground as it was where this lake changes it, to put back if it won't hold water,
        // and the cells it keeps clear of other lakes.
        let mut was: Vec<(usize, f32)> = Vec::new();
        let mut keep: Vec<usize> = Vec::new();
        let (bx0, bz0, bx1, bz1) =
            ((x0 - reach).max(0), (z0 - reach).max(0), (x1 + reach).min(n as i64 - 1), (z1 + reach).min(n as i64 - 1));
        for z in bz0..=bz1 {
            for x in bx0..=bx1 {
                let i = z as usize * n + x as usize;
                if i == d || !ok(i) || below.contains(&i) {
                    continue;
                }
                let (fx, fz) = (x as f32, z as f32);
                let (dist, along) = nearest(fx, fz);
                let half = width(along);
                // Bays and points: the distance from the river stretched and shrunk smoothly, so
                // the lake floor and the bank above it stay one surface.
                let dist = dist / (1.0 + 0.35 * lobes.fbm(fx as f64 / 3.5, fz as f64 / 3.5, 2));
                // Across the valley at the outlet: the moraine that holds the water.
                let at_outlet = ((fx - ox).powi(2) + (fz - oz).powi(2)).sqrt();
                if along * total < 0.5 && at_outlet <= half + 1.5 {
                    if height[i] < level + 1.0 {
                        was.push((i, height[i]));
                        height[i] = level + 1.0;
                    }
                    keep.push(i);
                    continue;
                }
                // The basin: a bowl `depth` deep along the river, its floor reached by digging
                // the valley floor down by up to the rise along the lake plus that depth, and
                // the digging fading out across the valley, so its sides are never cut into. The
                // water then floods to wherever the ground is low enough: a ribbon in a narrow
                // valley, a broad lake where it opens out.
                let floor = level - 0.6 - depth * (1.0 - (dist / half).powi(2)).max(0.0);
                let dig = (max_rise + depth) * (1.0 - smoothstep(0.15 * half, 1.1 * half, dist));
                let new = if height[i] > floor { (height[i] - dig).max(floor) } else { height[i] };
                if new < height[i] - 1e-3 {
                    was.push((i, height[i]));
                    height[i] = new;
                }
                if dist <= 1.1 * half + 2.0 {
                    keep.push(i);
                }
            }
        }
        // The outlet is the lip the water spills over, down into the river below.
        was.push((d, height[d]));
        height[d] = level;
        if let Some(&r) = below.first() {
            was.push((r, height[r]));
            height[r] = height[r].min(level - 0.3);
        }
        // The water has to stay in: everything under the outlet's level it reaches from the
        // lake floor must lie in the ground shaped here, clear of the river below and the sea.
        // Where it would run out another way (past the river's bend below, or over low
        // ground toward the coast), the lake would come out lower and drain elsewhere, so the
        // ground goes back as it was and the next stretch of river is tried.
        let holds = {
            let mut seen = std::collections::HashSet::new();
            let mut stack: Vec<usize> = path.iter().copied().filter(|&p| height[p] < level).collect();
            let mut holds = !stack.is_empty();
            seen.extend(stack.iter().copied());
            while let Some(c) = stack.pop() {
                if !holds {
                    break;
                }
                for nb in neighbours(n, c) {
                    let Some(nb) = nb else {
                        holds = false;
                        break;
                    };
                    if height[nb] >= level || !seen.insert(nb) {
                        continue;
                    }
                    let (x, z) = xz(nb);
                    if g.ocean[nb] || below.contains(&nb) || x <= bx0 || z <= bz0 || x >= bx1 || z >= bz1 {
                        holds = false;
                        break;
                    }
                    stack.push(nb);
                }
            }
            holds
        };
        if !holds {
            for &(i, h) in was.iter().rev() {
                height[i] = h;
            }
            continue;
        }
        // Kept clear: the lake, its banks and moraine, and the river below it for a while
        // before another lake.
        for i in keep {
            taken[i] = true;
        }
        taken[d] = true;
        let mut c = d;
        for _ in 0..long / 2 {
            let r = recv[c] as usize;
            if r == c {
                break;
            }
            taken[r] = true;
            c = r;
        }
        covered += path.len();
        out.placed += 1;
        out.outlets.push(d);
    }
    out
}
