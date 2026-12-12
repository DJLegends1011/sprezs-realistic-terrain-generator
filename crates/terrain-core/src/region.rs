//! One region's simulation: its biome's uplift worn down by rivers and ice, then its lakes,
//! on its own square of the continent grid.
//!
//! The region's own cells evolve; every other cell in its square (the sea, or a neighbour)
//! is held at the lowland level and acts as an outlet, so the region drains to its coast and
//! to its borders like an island. Its relief is measured above the lowland. Nothing outside
//! the region's cells is read except the shared layout (land, ownership, lowland), so a
//! region's result depends only on its own biome and its shape: editing one region never
//! re-simulates another, and the result can be cached on exactly that.

use std::collections::HashMap;
use std::sync::{Arc, Mutex};

use crate::continent::cone_field;
use crate::grid::{box_blur, diffuse_implicit, distance_from, priority_flood, receivers, receivers_jittered};
use crate::lakes::{dam_lakes, Ground, LakeReport};
use crate::noise::{hash, hash01, lerp, smoothstep, Simplex};
use crate::params::{FjordRules, Landform, Region, Stages};

/// Everything a region's simulation reads besides its own biome.
pub(crate) struct RegionInput<'a> {
    /// The continent grid: side in cells, blocks per cell.
    pub n: usize,
    pub cell: f32,
    pub mpb: f32,
    pub seed: u32,
    pub stages: &'a Stages,
    pub ocean: &'a [bool],
    pub owner: &'a [u16],
    /// Lowland level per cell, absolute Y.
    pub lowland: &'a [f32],
    /// Half the transition width, in cells: the region's relief eases down over it.
    pub half_cells: f32,
    /// Sea level (Y).
    pub sea: f32,
    pub k: u16,
    pub region: &'a Region,
}

/// A finished region: absolute heights and rock on its square of the continent grid.
pub(crate) struct RegionSim {
    /// The square, in continent cells: corner and side.
    pub x0: usize,
    pub z0: usize,
    pub m: usize,
    /// Terrain Y. Meaningful on the region's own land cells.
    pub height: Vec<f32>,
    pub hardness: Vec<f32>,
    pub volcanic: Vec<f32>,
    /// Lakes made by the water rules; outlets are continent cell indices.
    pub report: LakeReport,
    pub ms: f64,
}

impl RegionSim {
    /// Index into this square of continent cell `i`, if it lies inside.
    pub fn local(&self, n: usize, i: usize) -> Option<usize> {
        let (x, z) = (i % n, i / n);
        (x >= self.x0 && z >= self.z0 && x < self.x0 + self.m && z < self.z0 + self.m)
            .then(|| (z - self.z0) * self.m + x - self.x0)
    }
}

/// Region simulations by everything they depend on. Shared between builds, so changing one
/// region re-simulates only that one.
#[derive(Default)]
pub struct RegionCache {
    map: Mutex<HashMap<u128, Arc<RegionSim>>>,
    /// Keys the previous build used: kept one build longer, so undoing a change is instant.
    previous: Mutex<Vec<u128>>,
}

impl RegionCache {
    /// How many region simulations it holds.
    pub fn len(&self) -> usize {
        self.map.lock().unwrap_or_else(|p| p.into_inner()).len()
    }

    /// Whether it holds no simulation.
    pub fn is_empty(&self) -> bool {
        self.len() == 0
    }
}

/// FNV-1a over 128 bits: collisions are not a practical concern for a cache key.
struct Fnv(u128);

impl Fnv {
    fn eat(&mut self, bytes: &[u8]) {
        for b in bytes {
            self.0 ^= *b as u128;
            self.0 = self.0.wrapping_mul(0x0000_0000_0100_0000_0000_0000_0000_013B);
        }
    }
}

/// The square a region is simulated on: its cells' bounding box plus a ring of outlets.
fn domain(inp: &RegionInput) -> (usize, usize, usize) {
    let n = inp.n;
    let (mut x0, mut z0, mut x1, mut z1) = (n, n, 0, 0);
    for (i, &o) in inp.owner.iter().enumerate() {
        if o == inp.k && !inp.ocean[i] {
            let (x, z) = (i % n, i / n);
            (x0, z0, x1, z1) = (x0.min(x), z0.min(z), x1.max(x), z1.max(z));
        }
    }
    if x0 > x1 {
        // No land at all: a token square around the site.
        let c = |v: f32| ((v / inp.cell) as usize).min(n - 1);
        (x0, z0) = (c(inp.region.site[0]), c(inp.region.site[1]));
        (x1, z1) = (x0, z0);
    }
    let (x0, z0) = (x0.saturating_sub(1), z0.saturating_sub(1));
    let (x1, z1) = ((x1 + 1).min(n - 1), (z1 + 1).min(n - 1));
    let m = (x1 - x0 + 1).max(z1 - z0 + 1).max(8).min(n);
    // Centre the shorter side on the box, kept inside the grid.
    let place = |a: usize, b: usize| (a + b + 1).saturating_sub(m) / 2;
    (place(x0, x1).min(n - m), place(z0, z1).min(n - m), m)
}

fn key(inp: &RegionInput, x0: usize, z0: usize, m: usize) -> u128 {
    let mut h = Fnv(0x6c62_272e_07bb_0142_62b8_2175_6295_c58d);
    h.eat(&serde_json::to_vec(&inp.region.biome.sim_key()).expect("biome serialises"));
    h.eat(&serde_json::to_vec(inp.stages).expect("stages serialise"));
    for v in [inp.region.id, inp.seed, inp.n as u32, x0 as u32, z0 as u32, m as u32] {
        h.eat(&v.to_le_bytes());
    }
    for v in [inp.cell, inp.mpb, inp.half_cells, inp.sea] {
        h.eat(&v.to_bits().to_le_bytes());
    }
    let n = inp.n;
    for z in z0..z0 + m {
        for x in x0..x0 + m {
            let i = z * n + x;
            h.eat(&[(inp.owner[i] == inp.k) as u8 | (inp.ocean[i] as u8) << 1]);
            h.eat(&inp.lowland[i].to_bits().to_le_bytes());
        }
    }
    h.0
}

/// The region's simulation, from `cache` if it has run with these inputs before. The key it
/// was found or stored under comes back too. `None` if cancelled.
pub(crate) fn simulate(
    inp: &RegionInput,
    cache: &RegionCache,
    cancelled: &(dyn Fn() -> bool + Sync),
) -> Option<(Arc<RegionSim>, u128, bool)> {
    let (x0, z0, m) = domain(inp);
    let k = key(inp, x0, z0, m);
    if let Some(sim) = cache.map.lock().unwrap_or_else(|p| p.into_inner()).get(&k) {
        return Some((sim.clone(), k, true));
    }
    let sim = Arc::new(run(inp, x0, z0, m, cancelled)?);
    cache.map.lock().unwrap_or_else(|p| p.into_inner()).insert(k, sim.clone());
    Some((sim, k, false))
}

/// Drops simulations neither this build nor the one before used.
pub(crate) fn keep_only(cache: &RegionCache, used: &[u128]) {
    let mut prev = cache.previous.lock().unwrap_or_else(|p| p.into_inner());
    cache.map.lock().unwrap_or_else(|p| p.into_inner()).retain(|k, _| used.contains(k) || prev.contains(k));
    *prev = used.to_vec();
}

fn run(inp: &RegionInput, x0: usize, z0: usize, m: usize, cancelled: &(dyn Fn() -> bool + Sync)) -> Option<RegionSim> {
    let t0 = std::time::Instant::now();
    let (b, e, w) = (&inp.region.biome.inputs, &inp.region.biome.engine, &inp.region.biome.water);
    let (n, cell, mpb, st) = (inp.n, inp.cell, inp.mpb, inp.stages);
    let len = m * m;
    let g = |l: usize| (z0 + l / m) * n + x0 + l % m;
    // Grid position of a local cell, for noise that lines up across the continent.
    let gxz = |l: usize| ((x0 + l % m) as f32, (z0 + l / m) as f32);
    let own: Vec<bool> = (0..len).map(|l| inp.owner[g(l)] == inp.k && !inp.ocean[g(l)]).collect();
    let fixed: Vec<bool> = own.iter().map(|o| !o).collect();
    let own_cells = own.iter().filter(|o| **o).count();
    let seed = hash(inp.region.id as i32, 0x5E6, inp.seed);
    let rough = Simplex::new(seed ^ 0xA11C_0004);
    let scour = Simplex::new(seed ^ 0xA11C_0005);
    let belts = Simplex::new(seed ^ 0xA11C_0002);
    let lith = Simplex::new(seed ^ 0xA11C_0003);

    // --- Uplift and rock ---
    // Relief rises from the coast over a distance that grows with the region, and from the
    // borders with other regions over half the transition width, where it meets the lowland.
    let sea: Vec<bool> = (0..len).map(|l| inp.ocean[g(l)]).collect();
    let others: Vec<bool> = (0..len).map(|l| !own[l] && !sea[l]).collect();
    let to_sea = distance_from(&sea, m);
    let to_border = if others.iter().any(|o| *o) { distance_from(&others, m) } else { vec![f32::INFINITY; len] };
    let extent = (own_cells as f32).sqrt().max(4.0);
    // Cliffs and fjords stand right at the sea, so their land doesn't ease down to it; nor do
    // keys, too small to.
    let steep_coast = matches!(
        inp.region.biome.landform,
        Landform::ChalkCoast | Landform::Fjords | Landform::Keys | Landform::Lagoon
    );
    let coast_taper = if steep_coast { 1.5 } else { (0.12 * extent).max(2.0) };
    let border_taper = inp.half_cells.max(1.5);
    let inland: Vec<f32> = (0..len)
        .map(|l| smoothstep(0.0, coast_taper, to_sea[l] - 0.5) * smoothstep(0.0, border_taper, to_border[l] - 0.5))
        .collect();
    let volc_amt = if st.volcanism { b.volcanism } else { 0.0 };
    let own_list: Vec<usize> = (0..len).filter(|&l| own[l] && inland[l] >= 0.5).collect();
    let cones: Vec<(f32, f32, f32, f32)> = if volc_amt > 0.02 && !own_list.is_empty() {
        (0..1 + (volc_amt * 3.5) as i32)
            .map(|c| {
                let l = own_list[(hash01(c, 1, seed ^ 0x7001) * own_list.len() as f32) as usize % own_list.len()];
                let r = (0.10 + 0.08 * hash01(c, 3, seed ^ 0x7001)) * extent * (0.7 + 0.5 * volc_amt);
                ((l % m) as f32 + 0.5, (l / m) as f32 + 0.5, r, 0.7 + 0.3 * hash01(c, 4, seed ^ 0x7001))
            })
            .collect()
    } else {
        Vec::new()
    };
    let volcanic = cone_field(m, &cones);
    let belt_cells = (e.belt_scale_km * 1000.0 / mpb / cell).max(2.0) as f64;
    let lith_cells = (450.0 / mpb / cell).max(1.5) as f64;
    let mut uplift = vec![0.0f32; len];
    let mut hardness = vec![0.0f32; len];
    for l in 0..len {
        let (x, z) = gxz(l);
        let (xd, zd) = (x as f64, z as f64);
        hardness[l] = (b.hardness + e.lithology * 0.6 * lith.fbm(xd / lith_cells, zd / lith_cells, 3)).clamp(0.0, 1.0);
        if own[l] {
            let rid = belts.ridged(xd / belt_cells + 3.1, zd / belt_cells - 7.7, 3);
            let c = e.uplift_contrast;
            uplift[l] = inland[l] * ((1.0 - c) + c * rid * 1.8) + 2.5 * volcanic[l];
        }
    }
    let spacing = (b.valley_spacing_m / mpb / cell).max(1.0);
    let erodibility: Vec<f32> = hardness.iter().map(|h| libm::exp2f((0.5 - h) * 3.0)).collect();
    // Hillslope diffusivity from the target valley spacing (in cells). Perron et al. 2008
    // relate spacing to (D/K)^(1/(2m+1)); the constant and exponent here are an empirical
    // fit to this solver, checked by rendering 250 m and 1200 m presets.
    let alpha = vec![0.009 * libm::powf(spacing, 1.5); len];

    // --- Fluvial erosion: implicit stream power (Braun & Willett 2013) + diffusion ---
    let mut h: Vec<f32> = (0..len)
        .map(|l| {
            if !own[l] {
                return 0.0;
            }
            let (x, z) = gxz(l);
            0.02 + 0.3 * uplift[l] + 0.05 * rough.fbm(x as f64 / 4.0, z as f64 / 4.0, 3)
        })
        .collect();
    let steps = if st.erosion { e.erosion_steps.round().max(0.0) as usize } else { 0 };
    if steps > 0 {
        let mm = e.concavity;
        let mut area = vec![0.0f32; len];
        for step in 0..steps {
            if cancelled() {
                return None;
            }
            let fl = priority_flood(&h, m, &fixed, 1e-4);
            h.copy_from_slice(&fl.filled);
            let (recv, dist) = receivers_jittered(&h, m, &fixed, seed ^ step as u32);
            area.fill(1.0);
            for &c in fl.order.iter().rev() {
                let (c, r) = (c as usize, recv[c as usize] as usize);
                if r != c {
                    area[r] += area[c];
                }
            }
            for &c in &fl.order {
                let c = c as usize;
                if fixed[c] {
                    continue;
                }
                let r = recv[c] as usize;
                if r == c {
                    h[c] += uplift[c];
                    continue;
                }
                let k = erodibility[c] * libm::powf(area[c], mm) / dist[c];
                h[c] = (h[c] + uplift[c] + k * h[r]) / (1.0 + k);
            }
            diffuse_implicit(&mut h, m, &fixed, &alpha);
        }
    } else {
        // Coarse-only view: the uplift pattern itself, smoothed.
        for l in 0..len {
            if own[l] {
                let (x, z) = gxz(l);
                h[l] = uplift[l] + 0.15 * rough.fbm(x as f64 / 6.0, z as f64 / 6.0, 3).max(-0.5);
            }
        }
    }

    // --- Scale to blocks above the lowland: `relief` is the height of the top 2% ---
    let relief = b.relief_m / mpb;
    let mut land_h: Vec<f32> = (0..len).filter(|&l| own[l]).map(|l| h[l].max(0.0)).collect();
    land_h.sort_by(|a, b| a.total_cmp(b));
    let top = land_h.get(((land_h.len() as f32 - 1.0) * 0.98) as usize).copied().unwrap_or(1.0).max(1e-6);
    // Heights above the lowland: 1 at the edges, `relief` at the summits.
    let mut rel: Vec<f32> = (0..len).map(|l| if own[l] { 1.0 + h[l].max(0.0) / top * relief } else { 0.0 }).collect();
    // A chalk coast is a raised plateau the sea has cut back: the whole region stands the
    // cliff height higher, easing down only to its borders with other regions.
    if inp.region.biome.landform == Landform::ChalkCoast {
        let lift = inp.region.biome.chalk.cliff_m / mpb;
        for l in 0..len {
            if own[l] {
                rel[l] += lift * smoothstep(0.0, border_taper, to_border[l] - 0.5);
            }
        }
    }

    // --- Glaciation: U-shaped valleys, scoured basins, knobby bedrock ---
    let glac = if st.glaciation { b.glaciation } else { 0.0 };
    if glac > 0.01 && own_cells > 0 {
        // Ice follows the valleys, so scour concentrates on valley floors: drainage area
        // before glaciation picks out the troughs that become ribbon lakes.
        let pre = priority_flood(&rel, m, &fixed, 1e-3);
        let (pre_recv, _) = receivers(&pre.filled, m, &fixed);
        let mut pre_area = vec![1.0f32; len];
        for &c in pre.order.iter().rev() {
            let (c, r) = (c as usize, pre_recv[c as usize] as usize);
            if r != c {
                pre_area[r] += pre_area[c];
            }
        }
        let r_cells = (spacing * 0.3).round().max(1.0) as usize;
        let smooth = box_blur(&rel, m, r_cells);
        let scour_cells = (300.0 / mpb / cell).max(1.5) as f64;
        // Glaciers carve valley long-profiles into steps: flat, overdeepened treads behind
        // rock lips. Scour below a tread is what holds a ribbon lake.
        let step_h = (relief * 0.04).clamp(6.0, 40.0);
        for l in 0..len {
            if !own[l] {
                continue;
            }
            let (x, z) = gxz(l);
            let mut y = rel[l];
            // Valley depth scale: the local relief around this cell.
            let dv = 4.0 + smooth[l].max(0.0) * 0.12 + relief * 0.04;
            let ex = 1.0 / (1.0 + 1.8 * glac * e.u_valley);
            let d = y - smooth[l];
            if d < 0.0 {
                let t = -d / dv;
                let t2 = if t < 1.0 { t + (libm::powf(t, ex) - t) * smoothstep(0.05, 0.35, t) } else { t };
                y = smooth[l] - dv * t2;
            }
            let low = 1.0 - smoothstep(4.0, 8.0 + relief * 0.6, y);
            let valley = smoothstep(3.4, 7.5, pre_area[l].ln());
            let b0 = (y / step_h).floor() * step_h;
            let stair = b0 + step_h * smoothstep(0.75, 1.0, (y - b0) / step_h);
            y = lerp(y, stair, valley * glac * e.u_valley.min(1.0));
            let (xd, zd) = (x as f64, z as f64);
            let basin = (scour.fbm(xd / scour_cells, zd / scour_cells, 3) + 0.06).max(0.0) * low
                + (scour.fbm(xd / scour_cells + 40.0, zd / scour_cells, 2) + 0.25).max(0.0) * valley;
            y -= basin * e.basin_depth * glac;
            y += glac * hardness[l] * low * rough.fbm(xd / 1.3, zd / 1.3, 2).max(0.0) * 3.0;
            // Basins deepen only well inside the region, so they don't hang over its border.
            let inside = smoothstep(0.0, border_taper, to_border[l] - 0.5);
            rel[l] = lerp(rel[l], y.max(1.0), inside);
        }
    }
    if cancelled() {
        return None;
    }
    let mut height: Vec<f32> = (0..len).map(|l| inp.lowland[g(l)] + rel[l]).collect();

    // --- Lakes behind natural dams, at the density the water rules ask for ---
    // Only well inside the region, where its terrain is shown unblended.
    let report = if st.lakes && own_cells > 0 {
        let core: Vec<bool> = (0..len).map(|l| own[l] && to_border[l] >= border_taper + 2.0).collect();
        let cell_km2 = (cell * mpb / 1000.0).powi(2);
        let requested = (w.lake_density * own_cells as f32 * cell_km2).round() as usize;
        let precip = vec![b.precipitation_mm.max(20.0); len];
        let glaciation = vec![glac; len];
        let ground = Ground {
            n: m,
            ocean: &fixed,
            core: &core,
            precip_mm: &precip,
            glaciation: &glaciation,
            cell_km2,
            cell_blocks: cell,
            mpb,
            river_km2: e.river_area_km2 / w.rivers.max(0.05),
            max_dam: (0.08 * relief).clamp(4.0, 30.0),
            seed: seed ^ 0x1A4E,
        };
        let mut r = dam_lakes(&mut height, &ground, w, requested);
        for o in &mut r.outlets {
            *o = g(*o);
        }
        r
    } else {
        LakeReport::default()
    };
    if inp.region.biome.landform == Landform::Fjords && own_cells > 0 {
        let inside: Vec<f32> = to_border.iter().map(|d| smoothstep(0.0, border_taper, d - 0.5)).collect();
        carve_fjords(&mut height, &own, &sea, &inside, m, cell, mpb, inp.sea, &inp.region.biome.fjords, seed);
    }
    Some(RegionSim { x0, z0, m, height, hardness, volcanic, report, ms: t0.elapsed().as_secs_f64() * 1000.0 })
}

/// Fjords: the biggest valleys that reach the sea become glacial troughs drowned by it. Along
/// each, from its mouth up to `reach` inland, the ground is cut to a flat floor below the sea
/// (deepest at the mouth, rising to the head) between steep walls, and the continent then
/// floods everything below sea level that the open sea can reach.
#[allow(clippy::too_many_arguments)]
fn carve_fjords(
    height: &mut [f32],
    own: &[bool],
    sea_cells: &[bool],
    inside: &[f32],
    m: usize,
    cell: f32,
    mpb: f32,
    sea: f32,
    r: &FjordRules,
    seed: u32,
) {
    let len = m * m;
    let fixed: Vec<bool> = own.iter().map(|o| !o).collect();
    let fl = priority_flood(height, m, &fixed, 1e-3);
    let (recv, dist) = receivers(&fl.filled, m, &fixed);
    let mut area = vec![1.0f32; len];
    for &c in fl.order.iter().rev() {
        let (c, r) = (c as usize, recv[c as usize] as usize);
        if r != c {
            area[r] += area[c];
        }
    }
    // Length of the way down to the sea along the valleys (NaN where water leaves by a border),
    // and the valley's mouth: the last cell before the sea.
    let mut path = vec![f32::NAN; len];
    let mut mouth = vec![usize::MAX; len];
    for &c in &fl.order {
        let (c, r) = (c as usize, recv[c as usize] as usize);
        path[c] = if r == c {
            if sea_cells[c] {
                0.0
            } else {
                f32::NAN
            }
        } else {
            path[r] + dist[c]
        };
        mouth[c] = if r == c {
            usize::MAX
        } else if sea_cells[r] {
            c
        } else {
            mouth[r]
        };
    }
    let scale = (r.scale_km * 1000.0 / mpb / cell).max(2.0);
    let reach = r.reach * scale;
    // Fjord mouths: the valleys reaching the sea with the most ground behind them, at least a
    // scale apart along the coast. Each fjord runs up its valley's main stem (always the
    // larger branch) as far as the reach allows, and up side valleys half its size or more.
    let mut main_donor = vec![usize::MAX; len];
    for c in 0..len {
        let r = recv[c] as usize;
        if r != c && (main_donor[r] == usize::MAX || area[c] > area[main_donor[r]]) {
            main_donor[r] = c;
        }
    }
    let mut mouths: Vec<usize> =
        (0..len).filter(|&i| own[i] && inside[i] > 0.5 && mouth[i] == i && area[i] >= 0.01 * scale * scale).collect();
    mouths.sort_by(|&a, &b| area[b].total_cmp(&area[a]).then(a.cmp(&b)));
    let mut chosen: Vec<usize> = Vec::new();
    for &mo in &mouths {
        let (x, z) = ((mo % m) as f32, (mo / m) as f32);
        if chosen.iter().all(|&c| ((c % m) as f32 - x).hypot((c / m) as f32 - z) >= scale) {
            chosen.push(mo);
        }
    }
    let mut axis = vec![false; len];
    let mut fjord_of = vec![usize::MAX; len];
    for &mo in &chosen {
        let mut stack = vec![mo];
        while let Some(c) = stack.pop() {
            if !own[c] || inside[c] <= 0.5 || path[c] > reach || axis[c] {
                continue;
            }
            axis[c] = true;
            fjord_of[c] = mo;
            let main = main_donor[c];
            if main != usize::MAX {
                stack.push(main);
                // Side valleys at least half the main stem's size branch off as arms.
                for (dx, dz) in [(-1i64, -1i64), (0, -1), (1, -1), (-1, 0), (1, 0), (-1, 1), (0, 1), (1, 1)] {
                    let (x, z) = ((c % m) as i64 + dx, (c / m) as i64 + dz);
                    if x < 0 || z < 0 || x >= m as i64 || z >= m as i64 {
                        continue;
                    }
                    let d = z as usize * m + x as usize;
                    if d != main
                        && recv[d] as usize == c
                        && area[d] >= 0.5 * area[main]
                        && area[d] >= 0.004 * scale * scale
                    {
                        stack.push(d);
                    }
                }
            }
        }
    }
    if !axis.iter().any(|a| *a) {
        return;
    }
    // Nearest trough cell to every cell (two chamfer sweeps, keeping the nearest seed).
    let mut near = vec![usize::MAX; len];
    let mut d2 = vec![f32::INFINITY; len];
    for i in 0..len {
        if axis[i] {
            near[i] = i;
            d2[i] = 0.0;
        }
    }
    let try_from = |i: usize, j: usize, near: &mut [usize], d2: &mut [f32]| {
        let s = near[j];
        if s == usize::MAX {
            return;
        }
        let (dx, dz) = ((i % m) as f32 - (s % m) as f32, (i / m) as f32 - (s / m) as f32);
        let dd = dx * dx + dz * dz;
        if dd < d2[i] {
            d2[i] = dd;
            near[i] = s;
        }
    };
    for z in 0..m {
        for x in 0..m {
            let i = z * m + x;
            for (ox, oz) in [(-1i64, 0i64), (-1, -1), (0, -1), (1, -1)] {
                let (xx, zz) = (x as i64 + ox, z as i64 + oz);
                if xx >= 0 && zz >= 0 && xx < m as i64 {
                    try_from(i, zz as usize * m + xx as usize, &mut near, &mut d2);
                }
            }
        }
    }
    for z in (0..m).rev() {
        for x in (0..m).rev() {
            let i = z * m + x;
            for (ox, oz) in [(1i64, 0i64), (1, 1), (0, 1), (-1, 1)] {
                let (xx, zz) = (x as i64 + ox, z as i64 + oz);
                if xx >= 0 && zz < m as i64 && xx < m as i64 {
                    try_from(i, zz as usize * m + xx as usize, &mut near, &mut d2);
                }
            }
        }
    }
    let depth = r.depth_m / mpb;
    let rough = Simplex::new(seed ^ 0xF10D);
    for i in 0..len {
        let a = near[i];
        if !own[i] || a == usize::MAX {
            continue;
        }
        let t = (path[a] / reach).clamp(0.0, 1.0);
        // Narrower and shallower toward the head, and side arms narrower than the main fjord.
        let arm = (area[a] / area[fjord_of[a]]).sqrt().sqrt().clamp(0.5, 1.0);
        let half = (r.water * scale * 0.5 * (1.0 - 0.45 * t) * arm).max(0.6);
        let floor = sea - depth * libm::powf(1.0 - t, 0.6) + 1.5 * t;
        let d = d2[i].sqrt();
        let (x, z) = ((i % m) as f64, (i / m) as f64);
        let wobble = 0.15 * half * rough.fbm(x / 3.0, z / 3.0, 2);
        let trough = if d <= half + wobble {
            floor + (sea + 1.5 - floor) * libm::powf((d / (half + wobble)).max(0.0), 3.0)
        } else {
            // Walls about 60 degrees, steepening into the mountains above.
            sea + 1.5 + 1.8 * (d - half - wobble) * cell
        };
        let cut = height[i].min(trough);
        height[i] += (cut - height[i]) * inside[i];
    }
}
