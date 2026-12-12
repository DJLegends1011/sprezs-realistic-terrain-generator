//! Where a continent's structures stand: for each kind its recipe has, how many (by the kind's
//! rules and the world's rate for it), the sites the ground offers (scored on the continent's
//! own grid: its heights, slopes, coast, rivers, ice), and each laid out there.

use std::collections::{HashMap, HashSet};

use terrain_core::{generate_area, generate_area_strided, Area, Continent, Settings};

use super::{library, step, turn_xz, village, Kind, Library, Piece, Rng, Template};
use crate::blocks::State;

/// Ground flags of a column at a site.
pub const NO_TREES: u8 = 1;
/// Plants are kept off it (the ground's cover, moss on walls).
pub const NO_PLANTS: u8 = 2;
/// No cave is carved under it.
pub const NO_CAVES: u8 = 4;
/// Its water taken away (the ground raised to the pad above it).
pub const DRY: u8 = 8;
/// Its height changed (else only its flags apply).
pub const MOVED: u8 = 16;
/// Levelled for its earth (a lawn, a terrace's walk): where the land there is bare rock, it
/// takes the soil of the land round it (terraces were built of earth carried up).
pub const SOIL: u8 = 32;
/// Over a face its cut or its hill leaves: no soil under the surface block, so the face shows
/// the land's rock (a turf lip over stone) rather than bands of dirt.
pub const BARE: u8 = 64;

/// What a site does to a column: its new ground (the first air above it, may be fractional
/// where it eases back to the land's own) and its flags.
#[derive(Clone, Copy, Debug)]
pub struct Ground {
    /// The column's new ground (its first air) where `MOVED` is set; without it, the land's own
    /// height as the site found it.
    pub top: f32,
    /// Which of the flags apply to the column (`NO_TREES`, `DRY` and the rest), or'd together.
    pub flags: u8,
}

/// A structure laid out: everything it puts into the world, in the continent's own coordinates.
pub struct Site {
    /// Its kind: an index into [`Library::kinds`].
    pub kind: usize,
    /// Its centre (x, z): a village's plaza, else the spot it was looked for round (a single
    /// structure may stand some blocks off it).
    pub center: [i32; 2],
    /// The y it stands at (the first air over its ground): a single template's feet, a village's
    /// plaza, the land at a cluster's centre.
    pub y: i32,
    /// Every column it touches: (x0, z0, x1, z1), inclusive.
    pub bounds: [i32; 4],
    /// What it does to the ground, by column (x, z).
    pub ground: HashMap<(i32, i32), Ground>,
    /// Blocks laid loose: paving, steps, terrace walls (over whatever the column holds).
    pub blocks: Vec<([i32; 3], State)>,
    /// Its templates, each placed.
    pub pieces: Vec<Piece>,
    /// Entities of its own (cats in the lanes): where, id, SNBT.
    pub entities: Vec<([f32; 3], String, String)>,
}

impl Site {
    /// A site of kind `kind` (an index into the library's) centred on `center` at height `y`,
    /// with nothing in it yet.
    pub fn new(kind: usize, center: [i32; 2], y: i32) -> Site {
        Site {
            kind,
            center,
            y,
            bounds: [center[0], center[1], center[0], center[1]],
            ground: HashMap::new(),
            blocks: Vec::new(),
            pieces: Vec::new(),
            entities: Vec::new(),
        }
    }

    /// Whether its bounds reach into columns (x0, z0) to (x1, z1), inclusive.
    pub fn touches(&self, x0: i32, z0: i32, x1: i32, z1: i32) -> bool {
        !(self.bounds[2] < x0 || self.bounds[0] > x1 || self.bounds[3] < z0 || self.bounds[1] > z1)
    }

    /// Recomputes its bounds from its ground, blocks and pieces.
    pub fn close(&mut self, lib: &Library) {
        let mut b = [i32::MAX, i32::MAX, i32::MIN, i32::MIN];
        let mut add = |x: i32, z: i32| {
            b[0] = b[0].min(x);
            b[1] = b[1].min(z);
            b[2] = b[2].max(x);
            b[3] = b[3].max(z);
        };
        for &(x, z) in self.ground.keys() {
            add(x, z);
        }
        for (p, _) in &self.blocks {
            add(p[0], p[2]);
        }
        for p in &self.pieces {
            let pb = p.bounds(&lib.templates[p.t as usize]);
            add(pb[0], pb[1]);
            add(pb[2], pb[3]);
        }
        if b[0] <= b[2] {
            self.bounds = b;
        }
    }

    /// Sets a column's ground (keeping flags set before, lowering never undoes a raise's DRY).
    pub fn set_ground(&mut self, x: i32, z: i32, top: f32, flags: u8) {
        let e = self.ground.entry((x, z)).or_insert(Ground { top, flags: 0 });
        e.top = top;
        e.flags |= flags | MOVED;
    }

    /// Adds flags to a column without moving its ground. `natural` is the land's own height
    /// there, kept for a column the site hadn't touched before.
    pub fn flag(&mut self, x: i32, z: i32, natural: f32, flags: u8) {
        let e = self.ground.entry((x, z)).or_insert(Ground { top: natural, flags: 0 });
        e.flags |= flags;
    }
}

/// The world's choices: structures at all, and each kind's rate (1 as its rules have it, 0 none).
#[derive(Clone, Debug, Default)]
pub struct Rates {
    /// Whether the world has structures at all.
    pub enabled: bool,
    /// Each kind's rate, by the kind's id; a kind the world doesn't name has rate 1.
    pub rates: HashMap<String, f32>,
    /// The world's generation: kinds that came later aren't planned (`Kind::since`).
    pub generation: u32,
}

impl Rates {
    /// The rate of the kind whose id is `id`: 0 in a world without structures, 1 for a kind the
    /// world doesn't name, never below 0.
    pub fn of(&self, id: &str) -> f32 {
        if !self.enabled {
            return 0.0;
        }
        self.rates.get(id).copied().unwrap_or(1.0).max(0.0)
    }
}

/// A rectangle of the land's own columns sampled at full resolution: ground heights (the first
/// air over each), water.
pub struct Local {
    /// The x of its first column (its west edge), in the continent's own blocks.
    pub x0: i32,
    /// The z of its first column (its north edge).
    pub z0: i32,
    /// How many columns wide it is (along x).
    pub w: i32,
    /// How many columns deep it is (along z).
    pub h: i32,
    /// Each column's ground height (the first air over it, unrounded), z then x.
    pub top: Vec<f32>,
    /// Each column's water surface (NaN where it has none), z then x. A column is wet where
    /// this is above its ground.
    pub water: Vec<f32>,
    /// The sea's level: the height the sea's surface has in `water`.
    pub sea: f32,
}

impl Local {
    /// Samples continent `c`'s ground (as settings `s` make it) over the `w` × `h` columns from
    /// (x0, z0), every block of it; `sea` is the sea's level.
    pub fn sample(c: &Continent, s: &Settings, sea: f32, x0: i32, z0: i32, w: i32, h: i32) -> Local {
        let a: Area = generate_area(c, s, x0, z0, w as usize, h as usize);
        Local { x0, z0, w, h, top: a.top, water: a.water, sea }
    }

    /// Whether column (x, z) is one of the rectangle's. (The lookups below read a column outside
    /// it as the nearest one inside.)
    pub fn inside(&self, x: i32, z: i32) -> bool {
        x >= self.x0 && z >= self.z0 && x < self.x0 + self.w && z < self.z0 + self.h
    }

    fn k(&self, x: i32, z: i32) -> usize {
        ((z - self.z0).clamp(0, self.h - 1) * self.w + (x - self.x0).clamp(0, self.w - 1)) as usize
    }

    /// The ground's height (first air over the solid ground, rounded).
    pub fn ground(&self, x: i32, z: i32) -> i32 {
        self.top[self.k(x, z)].round() as i32
    }

    /// The ground's height as it was sampled, unrounded.
    pub fn ground_f(&self, x: i32, z: i32) -> f32 {
        self.top[self.k(x, z)]
    }

    /// Whether the column holds water (of the sea, a lake or a river).
    pub fn wet(&self, x: i32, z: i32) -> bool {
        let k = self.k(x, z);
        !self.water[k].is_nan() && self.water[k] > self.top[k]
    }

    /// The water's surface level there (NaN where dry).
    pub fn water_at(&self, x: i32, z: i32) -> f32 {
        self.water[self.k(x, z)]
    }

    /// Whether the column holds the sea: water over its ground, its surface at the sea's level
    /// (within 0.6).
    pub fn sea_at(&self, x: i32, z: i32) -> bool {
        let k = self.k(x, z);
        !self.water[k].is_nan() && self.water[k] > self.top[k] && (self.water[k] - self.sea).abs() < 0.6
    }
}

/// Plans the structures of a continent of recipe `name` (and its biomes' `names`), from `seed`.
/// `keep_out`: places (x, z, radius, in the continent's own blocks) no site may reach into:
/// where vanilla's villages and outposts may stand.
///
/// On a continent whose regions are of more than one biome, a kind stands only in the regions it
/// belongs to ([`kind_regions`]), and how many it gets comes from their share of the land and
/// coast. A continent of one biome plans as the kind's rules have it for the whole continent.
pub fn plan_continent(
    c: &Continent,
    s: &Settings,
    names: &[&str],
    seed: u64,
    sea: f32,
    rates: &Rates,
    keep_out: &[[i32; 3]],
) -> Vec<Site> {
    plan_continent_in(library(), c, s, names, seed, sea, rates, keep_out)
}

/// Plans a continent's structures as [`plan_continent`] does, from the templates and kinds of
/// `lib` rather than the embedded library's.
#[allow(clippy::too_many_arguments)]
pub fn plan_continent_in(
    lib: &Library,
    c: &Continent,
    s: &Settings,
    names: &[&str],
    seed: u64,
    sea: f32,
    rates: &Rates,
    keep_out: &[[i32; 3]],
) -> Vec<Site> {
    let mut sites: Vec<Site> = Vec::new();
    if !rates.enabled {
        return sites;
    }
    let land_km2 = c.stats.land_fraction * c.size() * c.size() / 1e6;
    let coast_km = coast_length_km(c, None);
    // The biome of each region, where they aren't all one.
    let region_names: Vec<String> = c.region_biomes(s).into_iter().map(|b| b.name).collect();
    let mixed = region_names.iter().any(|n| !n.eq_ignore_ascii_case(&region_names[0]));
    for (ki, kind) in lib.kinds.iter().enumerate() {
        if !kind.continents.iter().any(|n| n == "*" || names.iter().any(|m| m.eq_ignore_ascii_case(n))) {
            continue;
        }
        // The regions it may stand in (None: anywhere on the continent).
        let within = if mixed {
            match kind_regions(kind, names, &region_names) {
                Some(r) => (!r.iter().all(|&ok| ok)).then_some(r),
                None => continue,
            }
        } else if kind.exclude.iter().any(|n| names.iter().any(|m| m.eq_ignore_ascii_case(n))) {
            continue;
        } else {
            None
        };
        if kind.since > rates.generation {
            continue;
        }
        // The kind as worlds of this generation have it: with the replacements they use, and
        // without templates that came after them.
        let in_generation;
        let kind = if lib.has_generations() {
            in_generation = kind.in_generation(lib, rates.generation);
            &in_generation
        } else {
            kind
        };
        let rate = rates.of(&kind.id);
        if rate <= 0.0 {
            continue;
        }
        let mut rng = Rng::new(seed ^ hash_str(&kind.id));
        let r = kind.rules;
        let (land_km2, coast_km) = match &within {
            Some(regions) => (land_km2 * land_share(c, regions), coast_length_km(c, Some(regions))),
            None => (land_km2, coast_km),
        };
        let mut n = r.min;
        if n == 0 && rng.f() < (r.chance * rate).min(1.0) {
            n = 1;
        }
        n += rng.poisson((r.per_km2 * land_km2 + r.per_km_coast * coast_km) * rate);
        let n = n.min(((r.max as f32) * rate.max(1.0)).round() as u32);
        if n == 0 {
            continue;
        }
        let mut cands = candidates(c, sea, &kind.site, &mut rng);
        if matches!(kind.site.as_str(), "cliff" | "hillside" | "gorge" | "headland") {
            cands = steep(c, s, sea, &kind.site, cands);
        }
        // In its own regions, by the region a block belongs to.
        let inside =
            |x: i32, z: i32| within.as_ref().is_none_or(|r| r[c.region_at(x as f32, z as f32).min(r.len() - 1)]);
        cands.retain(|&(x, z, _)| inside(x, z));
        let debug = std::env::var("TT_DEBUG_SITES").is_ok();
        if debug {
            eprintln!("  {}: want {}, {} candidates for '{}'", kind.id, n, cands.len(), kind.site);
        }
        let mut placed = 0;
        let mut tries = 0;
        for (x, z, _) in cands {
            if placed >= n || tries > 8 + 4 * n as usize {
                break;
            }
            let far = sites.iter().all(|o| {
                let d = (((o.center[0] - x).pow(2) + (o.center[1] - z).pow(2)) as f32).sqrt();
                let need = if o.kind == ki {
                    r.spacing
                } else {
                    r.spacing.min(lib.kinds[o.kind].rules.spacing).clamp(120.0, 260.0)
                };
                d >= need
            });
            if !far {
                continue;
            }
            tries += 1;
            let mut srng = Rng::new(seed ^ hash_str(&kind.id) ^ ((x as u64) << 32 | (z as u32 as u64)));
            let site = match kind.layout.as_str() {
                "village" => village::layout(lib, ki, kind, c, s, sea, [x, z], &mut srng),
                "cluster" => village::cluster(lib, ki, kind, c, s, sea, [x, z], &mut srng),
                _ => fit_single(lib, ki, kind, c, s, sea, [x, z], &mut srng),
            };
            if debug && site.is_none() {
                eprintln!("    {} at {},{}: didn't fit", kind.id, x, z);
            }
            if let Some(mut site) = site {
                site.close(lib);
                // All of it in its own regions: its centre and its bounds' corners.
                let [x0, z0, x1, z1] = site.bounds;
                if ![(site.center[0], site.center[1]), (x0, z0), (x1, z0), (x0, z1), (x1, z1)]
                    .iter()
                    .all(|&(x, z)| inside(x, z))
                {
                    continue;
                }
                // Not over another's ground, nor where vanilla's may stand.
                if sites.iter().any(|o| o.touches(site.bounds[0], site.bounds[1], site.bounds[2], site.bounds[3])) {
                    continue;
                }
                if keep_out.iter().any(|&[x, z, r]| site.touches(x - r, z - r, x + r, z + r)) {
                    continue;
                }
                sites.push(site);
                placed += 1;
            }
        }
    }
    sites
}

/// A string's 64-bit hash (FNV-1a), the same on every machine: what a kind's planning is seeded
/// with, from its id.
pub fn hash_str(s: &str) -> u64 {
    let mut h: u64 = 0xcbf2_9ce4_8422_2325;
    for b in s.bytes() {
        h ^= b as u64;
        h = h.wrapping_mul(0x0100_0000_01b3);
    }
    h
}

/// On a continent of several biomes, the regions a kind stands in, by the biome of each region
/// (`region_names`, in the order of the regions); None if it stands in none. A kind whose list of
/// continents names some of the regions' biomes stands in their regions; one that stands on any
/// continent (`*`), or is there by the recipe's own name (one not among the biomes), anywhere.
/// Either way not in a region whose biome its `exclude` list names, and nowhere if that list
/// names the recipe's own name; nowhere either if it names none of `names`, the recipe's name
/// and its biomes' (as [`plan_continent`] has them).
pub fn kind_regions(kind: &Kind, names: &[&str], region_names: &[String]) -> Option<Vec<bool>> {
    let listed = |list: &[String], n: &str| list.iter().any(|m| m.eq_ignore_ascii_case(n));
    let biome = |n: &str| region_names.iter().any(|m| m.eq_ignore_ascii_case(n));
    if names.iter().any(|n| !biome(n) && listed(&kind.exclude, n)) {
        return None;
    }
    let by_biome = region_names.iter().any(|n| listed(&kind.continents, n));
    if !by_biome && !kind.continents.iter().any(|n| n == "*") && !names.iter().any(|n| listed(&kind.continents, n)) {
        return None;
    }
    let regions: Vec<bool> =
        region_names.iter().map(|n| (!by_biome || listed(&kind.continents, n)) && !listed(&kind.exclude, n)).collect();
    regions.iter().any(|&ok| ok).then_some(regions)
}

/// The share of continent `c`'s land (by its grid's cells) in the regions `within` marks.
fn land_share(c: &Continent, within: &[bool]) -> f32 {
    let (mut land, mut inside) = (0usize, 0usize);
    for k in 0..c.n * c.n {
        if !c.ocean[k] {
            land += 1;
            inside += within.get(c.owner[k] as usize).copied().unwrap_or(false) as usize;
        }
    }
    inside as f32 / land.max(1) as f32
}

/// The length of continent `c`'s coast (km), by its grid's cells: all of it, or only along the
/// regions `within` marks.
fn coast_length_km(c: &Continent, within: Option<&[bool]>) -> f32 {
    let n = c.n;
    let mut edges = 0usize;
    for j in 1..n - 1 {
        for i in 1..n - 1 {
            let k = j * n + i;
            if c.ocean[k] {
                continue;
            }
            if within.is_some_and(|r| !r.get(c.owner[k] as usize).copied().unwrap_or(false)) {
                continue;
            }
            if c.ocean[k - 1] || c.ocean[k + 1] || c.ocean[k - n] || c.ocean[k + n] {
                edges += 1;
            }
        }
    }
    edges as f32 * c.cell / 1000.0
}

/// The continent's grid fields at cell (i, j).
struct Cell<'a> {
    c: &'a Continent,
    sea: f32,
}

impl Cell<'_> {
    fn k(&self, i: i32, j: i32) -> Option<usize> {
        let n = self.c.n as i32;
        (i >= 0 && j >= 0 && i < n && j < n).then(|| (j * n + i) as usize)
    }

    fn land(&self, k: usize) -> bool {
        !self.c.ocean[k] && self.c.height[k] > self.sea + 1.0 && self.c.lake[k].is_nan() && !self.c.river[k]
    }

    /// The share of cells within `r` cells that are sea, and the highest ground among them.
    fn around(&self, i: i32, j: i32, r: i32) -> (f32, f32) {
        let (mut sea, mut all, mut hi) = (0, 0, f32::MIN);
        for dj in -r..=r {
            for di in -r..=r {
                if di * di + dj * dj > r * r {
                    continue;
                }
                if let Some(k) = self.k(i + di, j + dj) {
                    all += 1;
                    if self.c.ocean[k] {
                        sea += 1;
                    } else {
                        hi = hi.max(self.c.height[k]);
                    }
                }
            }
        }
        (sea as f32 / all.max(1) as f32, hi)
    }
}

/// Places a structure of a site kind could stand, best first (with some chance mixed in), as
/// block (x, z) at cell centres and scores.
pub fn candidates(c: &Continent, sea: f32, site: &str, rng: &mut Rng) -> Vec<(i32, i32, f32)> {
    let g = Cell { c, sea };
    let n = c.n as i32;
    let cell = c.cell;
    let mut land_heights: Vec<f32> = (0..c.n * c.n).filter(|&k| g.land(k)).map(|k| c.height[k]).collect();
    land_heights.sort_by(|a, b| a.partial_cmp(b).unwrap());
    let pct = |p: f32| -> f32 {
        if land_heights.is_empty() {
            sea
        } else {
            land_heights[((land_heights.len() - 1) as f32 * p) as usize]
        }
    };
    let (h50, h75, h90) = (pct(0.5), pct(0.75), pct(0.9));
    let r_blocks = |b: f32| ((b / cell).ceil() as i32).max(1);
    // Distance to the nearest lake cell (blocks), by a sweep over the grid.
    let lake_d = lake_distance(c);
    let mut out = Vec::new();
    // Every other cell (or every cell on a coarse grid), away from the edges.
    let stride = ((40.0 / cell).round() as i32).max(1);
    let mut j = 2;
    while j < n - 2 {
        let mut i = 2;
        while i < n - 2 {
            let k = (j * n + i) as usize;
            let h = c.height[k] - sea;
            let slope = c.slope[k];
            let coast = c.coast_dist[k];
            let river = c.river_dist.get(k).copied().unwrap_or(f32::MAX);
            let lake_near = lake_d[k];
            let land = g.land(k);
            // The rise across the cells round it (blocks), for slopes too short for the grid's own.
            let mut lo_h = f32::MAX;
            let mut hi_h = f32::MIN;
            for dj in -1..=1 {
                for di in -1..=1 {
                    if let Some(kk) = g.k(i + di, j + dj) {
                        lo_h = lo_h.min(c.height[kk]);
                        hi_h = hi_h.max(c.height[kk]);
                    }
                }
            }
            let relief = (hi_h - lo_h) / (2.0 * cell);
            let slope = slope.max(relief * 0.8);
            let score: Option<f32> = match site {
                "coast_town" if land && (12.0..170.0).contains(&coast) && (2.0..60.0).contains(&h) && slope < 0.45 => {
                    Some(
                        1.0 - (coast - 70.0).abs() / 140.0 + 0.4 * (slope.min(0.25) / 0.25)
                            - (slope - 0.3).max(0.0) * 3.0,
                    )
                }
                "town" if land && h > 3.0 && slope < 0.3 && coast > 40.0 => {
                    let wet = if river < 140.0 { 1.0 - river / 140.0 } else { 0.0 };
                    Some(0.5 + wet - slope * 2.0)
                }
                "riverside" if land && river < 70.0 && river > 6.0 && slope < 0.3 && h > 1.0 => {
                    Some(1.0 - river / 70.0 - slope)
                }
                "lakeside" if land && lake_near < 60.0 && slope < 0.35 => Some(1.0 - lake_near / 60.0 - slope),
                "shore" if land && coast < 40.0 && h < 10.0 && slope < 0.3 => Some(1.0 - coast / 40.0 - slope),
                "wetland" if land && h < 6.0 && slope < 0.25 && (river < 40.0 || lake_near < 40.0 || coast < 40.0) => {
                    Some(1.0 - river.min(lake_near).min(coast) / 40.0 - slope)
                }
                "headland" if land && coast < 52.0 => {
                    let (frac, _) = g.around(i, j, r_blocks(110.0));
                    Some(frac * 0.5 + (c.coast_relief[k] - sea).max(0.0) / 30.0 + h / 80.0 + 0.3 * rng.f())
                }
                "summit" if land && h > 8.0 && c.height[k] >= h75 => {
                    let (_, hi) = g.around(i, j, r_blocks(220.0));
                    (c.height[k] >= hi - 2.0).then(|| (c.height[k] - h50) / 100.0 - slope * 0.5)
                }
                "slope_view" if land && c.height[k] >= h75 && (0.1..0.7).contains(&slope) => {
                    Some((c.height[k] - h50) / 120.0 + 0.3 - (slope - 0.35).abs())
                }
                "hillside" if land && h > 6.0 && coast > 30.0 => Some(slope.min(1.0) + h / 300.0 + 0.3 * rng.f()),
                "glacier" => {
                    let thick = c.ice_thick.get(k).copied().unwrap_or(-1.0);
                    (!c.ocean[k] && thick > 6.0 && slope < 0.35).then(|| thick.min(40.0) / 40.0 - slope)
                }
                "ice_shore" => {
                    let thick = c.ice_thick.get(k).copied().unwrap_or(-1.0);
                    (land && coast < 220.0 && slope < 0.3 && h > 1.0)
                        .then(|| 1.0 - coast / 220.0 - slope + if thick > 0.0 { -0.3 } else { 0.0 })
                }
                "cliff" if land && coast < 52.0 => {
                    Some((c.coast_relief[k] - sea).max(0.0) / 25.0 + h / 100.0 - coast / 200.0 + slope + 0.3 * rng.f())
                }
                "gorge" if land && river < 90.0 && h > 6.0 => Some(slope.min(2.0) / 2.0 + 0.5 - river / 200.0),
                "islet" if land && coast < 30.0 => {
                    let (frac, _) = g.around(i, j, r_blocks(70.0));
                    (frac > 0.55).then_some(frac)
                }
                "forest" if land && slope < 0.35 && coast > 60.0 && h > 4.0 => {
                    Some(0.6 - slope + if river < 80.0 { 0.3 } else { 0.0 })
                }
                "flat" if land && slope < 0.18 && h > 2.0 => Some(1.0 - slope * 4.0),
                "high_flat" if land && slope < 0.3 && c.height[k] >= h50 => {
                    Some((c.height[k] - h50) / 100.0 + 0.5 - slope)
                }
                "peak_camp" if land && c.height[k] >= h90 && slope < 0.5 => {
                    Some(0.6 + (c.height[k] - h90) / 100.0 - slope)
                }
                "any" if land && slope < 0.5 => Some(0.5 - slope),
                // The open sea: well out from the coast, deep enough to cover a ship, not abyssal.
                "open_sea"
                    if c.ocean[k]
                        && -c.coast_signed[k] > 100.0
                        && (sea - c.height[k]) > 10.0
                        && (sea - c.height[k]) < 70.0 =>
                {
                    Some(0.5 + (-c.coast_signed[k]).min(400.0) / 800.0)
                }
                _ => None,
            };
            if let Some(sc) = score {
                let x = ((i as f32 + 0.5) * cell) as i32;
                let z = ((j as f32 + 0.5) * cell) as i32;
                out.push((x, z, sc + 0.6 * rng.f()));
            }
            i += stride;
        }
        j += stride;
    }
    out.sort_by(|a, b| b.2.partial_cmp(&a.2).unwrap_or(std::cmp::Ordering::Equal));
    out.truncate(400);
    out
}

/// Candidates re-scored by the ground itself (sampled every 4 blocks over 64 round each, the
/// grid being too coarse for cliffs): the steepest drop between neighbouring samples. Cliffs
/// want a drop of 5 or more over 4 blocks, hillsides a steady slope, gorges a steep wall.
fn steep(c: &Continent, s: &Settings, sea: f32, site: &str, cands: Vec<(i32, i32, f32)>) -> Vec<(i32, i32, f32)> {
    let strict = steep_pass(c, s, sea, site, &cands, false);
    if !strict.is_empty() {
        return strict;
    }
    // None as steep as wanted: the best the ground has (a low point, a bluff, a gentle slope).
    steep_pass(c, s, sea, site, &cands, true)
}

fn steep_pass(
    c: &Continent,
    s: &Settings,
    sea: f32,
    site: &str,
    cands: &[(i32, i32, f32)],
    relaxed: bool,
) -> Vec<(i32, i32, f32)> {
    let mut out = Vec::new();
    // Spread over the continent: none within 160 blocks of one looked at already.
    let mut seen: Vec<(i32, i32)> = Vec::new();
    let mut looked = 0;
    for &(x, z, sc) in cands.iter() {
        if looked >= 120 {
            break;
        }
        if seen.iter().any(|&(sx, sz)| (sx - x).abs() < 160 && (sz - z).abs() < 160) {
            continue;
        }
        seen.push((x, z));
        looked += 1;
        let a = generate_area_strided(c, s, x - 32, z - 32, 16, 16, 4);
        let h = |i: usize, j: usize| a.top[j * 16 + i];
        let wet = |i: usize, j: usize| !a.water[j * 16 + i].is_nan() && a.water[j * 16 + i] > a.top[j * 16 + i];
        let mut drop = 0.0f32;
        let mut sum = 0.0f32;
        let mut cnt = 0.0f32;
        let mut sea_near = false;
        let mut sea_cells = 0;
        let mut centre_hi = f32::MIN;
        for j in 0..16 {
            for i in 0..16 {
                if (6..10).contains(&i) && (6..10).contains(&j) && !wet(i, j) {
                    centre_hi = centre_hi.max(h(i, j));
                }
                if wet(i, j) {
                    if (a.water[j * 16 + i] - sea).abs() < 0.6 {
                        sea_near = true;
                        sea_cells += 1;
                    }
                    continue;
                }
                if i + 1 < 16 && !wet(i + 1, j) {
                    let d = (h(i, j) - h(i + 1, j)).abs() / 4.0;
                    drop = drop.max(d);
                    sum += d;
                    cnt += 1.0;
                }
                if j + 1 < 16 && !wet(i, j + 1) {
                    let d = (h(i, j) - h(i, j + 1)).abs() / 4.0;
                    drop = drop.max(d);
                    sum += d;
                    cnt += 1.0;
                }
            }
        }
        let mean = sum / cnt.max(1.0);
        if std::env::var("TT_DEBUG_STEEP").is_ok() {
            eprintln!("    steep {site} at {x},{z}: drop {drop:.2} mean {mean:.2} sea {sea_near} sea_cells {sea_cells} centre {:.1}", centre_hi - sea);
        }
        let fine = if !relaxed {
            match site {
                "cliff" if drop >= 1.0 && sea_near && centre_hi > sea + 6.0 => {
                    Some(drop.min(4.0) + (centre_hi - sea).min(40.0) / 20.0 + sc * 0.2)
                }
                "headland" if sea_cells >= 40 && centre_hi > sea + 5.0 => {
                    Some(sea_cells as f32 / 100.0 + (centre_hi - sea).min(40.0) / 30.0 + sc * 0.1)
                }
                "hillside" if (0.18..3.0).contains(&mean) && drop >= 0.45 => Some(1.0 - (mean - 0.9).abs() + sc * 0.1),
                "gorge" if drop >= 1.0 => Some(drop.min(4.0) + sc * 0.2),
                _ => None,
            }
        } else {
            match site {
                "cliff" if sea_near && centre_hi > sea + 1.5 => Some(drop + (centre_hi - sea) / 10.0 + sc * 0.1),
                "headland" if sea_cells >= 30 && centre_hi > sea + 1.0 => {
                    Some(sea_cells as f32 / 100.0 + (centre_hi - sea) / 10.0 + sc * 0.1)
                }
                "hillside" if mean >= 0.1 && drop >= 0.25 => Some(mean + sc * 0.1),
                "gorge" if drop >= 0.5 => Some(drop + sc * 0.1),
                _ => None,
            }
        };
        if let Some(f) = fine {
            out.push((x, z, f));
        }
    }
    out.sort_by(|a, b| b.2.partial_cmp(&a.2).unwrap_or(std::cmp::Ordering::Equal));
    out
}

/// Each grid cell's distance to the nearest lake cell, in blocks (a two-pass chamfer sweep).
fn lake_distance(c: &Continent) -> Vec<f32> {
    let n = c.n;
    let mut d = vec![f32::MAX; n * n];
    for (k, v) in d.iter_mut().enumerate() {
        if !c.lake[k].is_nan() {
            *v = 0.0;
        }
    }
    let (a, b) = (1.0f32, std::f32::consts::SQRT_2);
    for j in 0..n {
        for i in 0..n {
            let k = j * n + i;
            let mut v = d[k];
            if i > 0 {
                v = v.min(d[k - 1] + a);
            }
            if j > 0 {
                v = v.min(d[k - n] + a);
            }
            if i > 0 && j > 0 {
                v = v.min(d[k - n - 1] + b);
            }
            if i + 1 < n && j > 0 {
                v = v.min(d[k - n + 1] + b);
            }
            d[k] = v;
        }
    }
    for j in (0..n).rev() {
        for i in (0..n).rev() {
            let k = j * n + i;
            let mut v = d[k];
            if i + 1 < n {
                v = v.min(d[k + 1] + a);
            }
            if j + 1 < n {
                v = v.min(d[k + n] + a);
            }
            if i + 1 < n && j + 1 < n {
                v = v.min(d[k + n + 1] + b);
            }
            if i > 0 && j + 1 < n {
                v = v.min(d[k + n - 1] + b);
            }
            d[k] = v;
        }
    }
    d.iter().map(|v| if *v == f32::MAX { f32::MAX } else { v * c.cell }).collect()
}

/// The template's base (its columns at the ground) turned `rot` and placed with its local
/// origin at (ox, oz): world columns.
pub fn base_cells(t: &Template, rot: u8, ox: i32, oz: i32) -> Vec<(i32, i32)> {
    t.base
        .iter()
        .map(|c| {
            let (x, z) = turn_xz(c[0], c[1], rot);
            (x + ox, z + oz)
        })
        .collect()
}

/// A single template fitted to the ground near (x, z): turned the way that suits the ground
/// best, levelled to a pad (or set on a summit, cut into a hill, at the shore).
#[allow(clippy::too_many_arguments)]
pub fn fit_single(
    lib: &Library,
    ki: usize,
    kind: &Kind,
    c: &Continent,
    s: &Settings,
    sea: f32,
    at: [i32; 2],
    rng: &mut Rng,
) -> Option<Site> {
    if kind.fit == "span" {
        // Whichever of its lengths fits the gorge best.
        return kind
            .templates
            .iter()
            .filter_map(|&ti| fit_span(ki, ti, &lib.templates[ti], c, s, sea, at))
            .min_by(|a, b| a.0.partial_cmp(&b.0).unwrap_or(std::cmp::Ordering::Equal))
            .map(|(_, site)| site);
    }
    let ti = *rng.pick(&kind.templates)?;
    let t = &lib.templates[ti];
    let brink = kind.fit == "brink";
    // On a cliff's brink the spot is looked for farther round (the edge may be off the candidate).
    let (span, extra) = if brink { (24, 16) } else { (12, 0) };
    // The land sampled round it: the template turned any way at any spot looked at, and the
    // widest easing of its ground (24) and its hill round that, so no edit stops at the edge.
    let reach = t.size[0].max(t.size[2]) / 2 + span + 28 + extra;
    let local = Local::sample(c, s, sea, at[0] - reach - 8, at[1] - reach - 8, 2 * (reach + 8), 2 * (reach + 8));
    let mut best: Option<(f32, u8, i32, i32, i32)> = None;
    // The template's base centred on candidates around the spot, each turn.
    let cx = (t.min[0] + t.x1()) / 2;
    let cz = (t.min[2] + t.z1()) / 2;
    for dz in (-span..=span).step_by(4) {
        for dx in (-span..=span).step_by(4) {
            for rot in 0..4u8 {
                let (rcx, rcz) = turn_xz(cx, cz, rot);
                let (ox, oz) = (at[0] + dx - rcx, at[1] + dz - rcz);
                let cells = base_cells(t, rot, ox, oz);
                if cells.is_empty() || !cells.iter().all(|&(x, z)| local.inside(x, z)) {
                    continue;
                }
                let mut hs: Vec<i32> = cells.iter().map(|&(x, z)| local.ground(x, z)).collect();
                hs.sort();
                let (lo, hi, med) = (hs[0], hs[hs.len() - 1], hs[hs.len() / 2]);
                let wet = cells.iter().filter(|&&(x, z)| local.wet(x, z)).count();
                let (y, cost) = match kind.fit.as_str() {
                    "summit" => (hi, (hi - lo) as f32 * 0.3 - hi as f32 * 0.05 + wet as f32 * 5.0),
                    "shore" => {
                        // Its front (local south) over the sea, its back on land.
                        let (fx, fz) = step(super::facing_index("south").unwrap() + rot);
                        let front = (0..6)
                            .filter(|d| local.sea_at(at[0] + dx + fx * (8 + d), at[1] + dz + fz * (8 + d)))
                            .count();
                        let back_dry = cells.iter().filter(|&&(x, z)| !local.wet(x, z)).count();
                        (
                            sea as i32 + 1,
                            (6 - front) as f32 * 3.0
                                + if back_dry < cells.len() / 3 { 50.0 } else { 0.0 }
                                + (hi - sea as i32).max(0) as f32 * 0.5,
                        )
                    }
                    "waterfront" => {
                        // Its front (local south) over water (a river's, a lake's or the sea's), its back on land.
                        let (fx, fz) = step(super::facing_index("south").unwrap() + rot);
                        let mut level = f32::MIN;
                        let mut front = 0;
                        for d in 0..6 {
                            let (wx, wz) = (at[0] + dx + fx * (8 + d), at[1] + dz + fz * (8 + d));
                            if local.wet(wx, wz) {
                                front += 1;
                                level = level.max(local.water_at(wx, wz));
                            }
                        }
                        let back_dry = cells.iter().filter(|&&(x, z)| !local.wet(x, z)).count();
                        let y = if level > f32::MIN { level as i32 + 1 } else { med };
                        (
                            y,
                            (6 - front) as f32 * 3.0
                                + if back_dry < cells.len() / 3 { 50.0 } else { 0.0 }
                                + (hi - y).max(0) as f32 * 0.5
                                + (y - lo).max(0) as f32 * 0.2,
                        )
                    }
                    "cut" => {
                        // The door facing downhill, the hill rising behind it.
                        let door = t.anchor("door").map(|a| a.pos).unwrap_or([cx, 0, t.z1() + 1]);
                        let (wdx, wdz) = turn_xz(door[0], door[2], rot);
                        let (doorx, doorz) = (ox + wdx, oz + wdz);
                        let yd = local.ground(doorx, doorz);
                        let behind: f32 = cells.iter().map(|&(x, z)| (local.ground(x, z) - yd) as f32).sum::<f32>()
                            / cells.len() as f32;
                        // On a ridge (the land falling away under its yard, its terraces, the hill
                        // it is cut into) it would stand on banks of fill: count how much it needs.
                        // (Its worst tenth: a bank of fill on any side of it counts.) Too steep a
                        // mountainside, and it would be dug deep into it: count that too.
                        let mut fills: Vec<i32> = Vec::new();
                        let mut hill_fills: Vec<i32> = Vec::new();
                        let mut cuts: Vec<i32> = Vec::new();
                        let mut add = |lx: i32, lz: i32, level: i32, slack: i32, hill: bool| {
                            let (wx, wz) = turn_xz(lx, lz, rot);
                            let g = local.ground(ox + wx, oz + wz);
                            if hill {
                                hill_fills.push((level - slack - g).max(0));
                            } else {
                                fills.push((level - slack - g).max(0));
                                cuts.push((g - level - 6).max(0));
                            }
                        };
                        // (And its yard's deepest fill: one edge over a drop would stand as a pillar.)
                        let mut yard_max = 0;
                        for p in &t.pads {
                            for pz in p[1]..=p[3] {
                                for px in p[0]..=p[2] {
                                    add(px, pz, yd, 2, false);
                                    let (wx, wz) = turn_xz(px, pz, rot);
                                    yard_max = yard_max.max(yd - local.ground(ox + wx, oz + wz));
                                }
                            }
                        }
                        for e in &t.earth {
                            add(e[0], e[1], yd + e[2], 2, false);
                        }
                        for h in &t.hill {
                            add(h[0], h[1], yd + h[2], 4, true);
                        }
                        let p90 = |mut v: Vec<i32>| -> f32 {
                            v.sort_unstable();
                            v.get(v.len() * 9 / 10).copied().unwrap_or(0) as f32
                        };
                        let (fill, hill_fill, dig) = (p90(fills), p90(hill_fills), p90(cuts));
                        let deep = (yard_max - 4).max(0) as f32;
                        (
                            yd,
                            10.0 - behind.min(8.0)
                                + fill * 2.0
                                + hill_fill * 1.2
                                + deep * 1.5
                                + dig * 0.6
                                + wet as f32 * 5.0
                                + if local.wet(doorx, doorz) { 50.0 } else { 0.0 },
                        )
                    }
                    "brink" => {
                        // On a cliff's edge: its base high, its front (local south) over the drop
                        // or the sea within a few blocks (a low bluff will do where the coast has
                        // no cliffs; the higher and steeper, the better).
                        let (fx, fz) = step(super::facing_index("south").unwrap() + rot);
                        let (ex, ez) = turn_xz(cx, t.z1(), rot);
                        let (ex, ez) = (ox + ex, oz + ez);
                        let drop = (1..=10)
                            .filter(|&d| {
                                let (wx, wz) = (ex + fx * d, ez + fz * d);
                                local.inside(wx, wz) && (local.wet(wx, wz) || local.ground(wx, wz) < med - 4)
                            })
                            .count() as i32;
                        let high = (med as f32 - sea).min(30.0);
                        let bad = if drop < 2 || high < 3.5 { 100.0 } else { 0.0 };
                        (med, (hi - lo) as f32 * 0.5 + (10 - drop) as f32 * 2.0 + wet as f32 * 5.0 - high * 0.3 + bad)
                    }
                    "seabed" => {
                        // On the sea floor, all of it under the sea and the sea deep enough to
                        // cover it.
                        let all_sea = cells.iter().all(|&(x, z)| local.sea_at(x, z));
                        let cover = sea - hi as f32 - (t.min[1] + t.size[1]) as f32;
                        (
                            med,
                            (hi - lo) as f32 + if all_sea { 0.0 } else { 100.0 } + if cover < 1.0 { 50.0 } else { 0.0 },
                        )
                    }
                    // A headland's: high ground over the sea rather than a ledge at its foot.
                    _ if kind.site == "headland" => {
                        (med, (hi - lo) as f32 + wet as f32 * 5.0 - (med as f32 - sea).clamp(0.0, 25.0) * 0.25)
                    }
                    _ => (med, (hi - lo) as f32 + wet as f32 * 5.0),
                };
                let limit = match kind.fit.as_str() {
                    "summit" | "brink" => 14,
                    "seabed" => 6,
                    "cut" | "shore" | "waterfront" => 40,
                    _ => 9,
                };
                // Off the water but for a corner (more, and its foundations would stand a
                // platform out in the sea).
                if hi - lo > limit
                    || (!matches!(kind.fit.as_str(), "shore" | "waterfront" | "seabed") && wet * 20 > cells.len())
                {
                    continue;
                }
                if best.is_none_or(|b| cost < b.0) {
                    best = Some((cost, rot, ox, oz, y));
                }
            }
        }
    }
    if std::env::var("TT_DEBUG_FIT").is_ok() {
        eprintln!("      fit {} at {},{}: best {:?}", kind.id, at[0], at[1], best);
    }
    let (cost, rot, ox, oz, y) = best?;
    // (A cut's cost: 2 at best, with the hill rising behind it and little to fill or dig.)
    if kind.fit == "cut" && cost > 11.0 {
        return None;
    }
    if (kind.fit == "shore" || kind.fit == "waterfront") && cost > 12.0 {
        return None;
    }
    if brink && cost > 50.0 {
        return None;
    }
    if kind.fit == "seabed" && cost > 20.0 {
        return None;
    }
    let mut site = Site::new(ki, at, y);
    site.pieces.push(Piece { t: ti as u16, rot, at: [ox, y, oz] });
    let blend = if kind.fit == "cut" { 4 } else { 7 };
    level(&mut site, t, rot, ox, oz, y, &local, blend, kind.fit.as_str());
    Some(site)
}

/// A bridge (a template running along its local z between two pads, its abutments) fitted over
/// a gorge near (x, z): the two abutments on ground of about one height, levelled to it, and the
/// ground under all that is between them lower than its floor, the deeper the better (a river
/// under it better still). Looked for farther round than a building (the gorge may be off the
/// spot), every way it can turn.
fn fit_span(
    ki: usize,
    ti: usize,
    t: &Template,
    c: &Continent,
    s: &Settings,
    sea: f32,
    at: [i32; 2],
) -> Option<(f32, Site)> {
    if t.pads.len() < 2 {
        return None;
    }
    let (p0, p1) = (t.pads[0], t.pads[1]);
    let (gap0, gap1) = (p0[3].min(p1[3]) + 1, p0[1].max(p1[1]) - 1);
    // Its floor's columns over the gap, with the lowest block of each.
    let deck: Vec<(i32, i32, i32)> = t
        .columns()
        .filter(|&(_, z)| z >= gap0 && z <= gap1)
        .filter_map(|(x, z)| t.lowest(x, z).map(|y| (x, z, y)))
        .collect();
    if deck.is_empty() {
        return None;
    }
    let cells =
        |p: [i32; 4]| -> Vec<(i32, i32)> { (p[1]..=p[3]).flat_map(|z| (p[0]..=p[2]).map(move |x| (x, z))).collect() };
    let (pc0, pc1) = (cells(p0), cells(p1));
    const SPAN: i32 = 48;
    let reach = t.size[0].max(t.size[2]) / 2 + SPAN + 28;
    let local = Local::sample(c, s, sea, at[0] - reach - 8, at[1] - reach - 8, 2 * (reach + 8), 2 * (reach + 8));
    let cx = (t.min[0] + t.x1()) / 2;
    let cz = (t.min[2] + t.z1()) / 2;
    let third = (gap1 - gap0 + 1) / 3;
    let mut best: Option<(f32, u8, i32, i32, i32)> = None;
    let mut why = [0u32; 5];
    for dz in (-SPAN..=SPAN).step_by(3) {
        for dx in (-SPAN..=SPAN).step_by(3) {
            for rot in 0..4u8 {
                let (rcx, rcz) = turn_xz(cx, cz, rot);
                let (ox, oz) = (at[0] + dx - rcx, at[1] + dz - rcz);
                let world = |lx: i32, lz: i32| {
                    let (wx, wz) = turn_xz(lx, lz, rot);
                    (ox + wx, oz + wz)
                };
                let ends: Vec<Option<(i32, i32)>> = [&pc0, &pc1]
                    .iter()
                    .map(|pc| {
                        let mut hs = Vec::with_capacity(pc.len());
                        for &(lx, lz) in pc.iter() {
                            let (x, z) = world(lx, lz);
                            if !local.inside(x, z) || local.wet(x, z) {
                                return None;
                            }
                            hs.push(local.ground(x, z));
                        }
                        hs.sort_unstable();
                        Some((hs[hs.len() / 2], hs[hs.len() - 1] - hs[0]))
                    })
                    .collect();
                let (Some((h0, r0)), Some((h1, r1))) = (ends[0], ends[1]) else {
                    why[0] += 1;
                    continue;
                };
                if (h0 - h1).abs() > 8 {
                    why[1] += 1;
                    continue;
                }
                if r0 > 10 || r1 > 10 {
                    why[2] += 1;
                    continue;
                }
                let y = (h0 + h1 + 1) / 2;
                // Under its floor: air all the way across, deep in its middle third.
                let mut ok = true;
                let (mut clear_sum, mut wet) = (0.0, 0);
                let mut middle_min = i32::MAX;
                for &(lx, lz, low) in &deck {
                    let (x, z) = world(lx, lz);
                    if !local.inside(x, z) {
                        ok = false;
                        break;
                    }
                    let clear = y + low - local.ground(x, z);
                    // (By the banks its floor may run into the lip of the gorge.)
                    let bank = (lz - gap0).min(gap1 - lz) < 3;
                    if clear < if bank { -1 } else { 1 } {
                        ok = false;
                        break;
                    }
                    if lz >= gap0 + third && lz <= gap1 - third {
                        middle_min = middle_min.min(clear);
                    }
                    clear_sum += clear.min(30) as f32;
                    if local.wet(x, z) {
                        wet += 1;
                    }
                }
                if !ok || middle_min < 5 {
                    why[if ok { 4 } else { 3 }] += 1;
                    continue;
                }
                let cost = (h0 - h1).abs() as f32 * 1.5 + (r0 + r1) as f32 * 0.5
                    - clear_sum / deck.len() as f32 * 0.3
                    - if wet > 0 { 3.0 } else { 0.0 };
                if best.is_none_or(|b| cost < b.0) {
                    best = Some((cost, rot, ox, oz, y));
                }
            }
        }
    }
    if std::env::var("TT_DEBUG_FIT").is_ok() {
        eprintln!(
            "      span {} at {},{}: best {:?}; out/wet, ends apart, uneven, ground under, shallow: {:?}",
            t.name, at[0], at[1], best, why
        );
    }
    let (cost, rot, ox, oz, y) = best?;
    let mut site = Site::new(ki, at, y);
    site.pieces.push(Piece { t: ti as u16, rot, at: [ox, y, oz] });
    level(&mut site, t, rot, ox, oz, y, &local, 5, "span");
    Some((cost, site))
}

/// Levels the ground under a placed template: its pads (or its base and a block round it) to y
/// and its earth (the columns it leaves to the land: a lawn, a terrace's walk) to their own
/// heights, all eased back into the land round them over about `blend` blocks (a little more or
/// less from place to place, so the edge isn't drawn with a compass); behind a cut's face the
/// hill stays, and the hill it is cut into is kept or raised over what it covers. Trees are kept
/// off all of it; plants and caves off what it stands on and a block round that.
#[allow(clippy::too_many_arguments)]
pub fn level(site: &mut Site, t: &Template, rot: u8, ox: i32, oz: i32, y: i32, local: &Local, blend: i32, fit: &str) {
    let piece = Piece { t: 0, rot, at: [ox, y, oz] };
    let w = |x: i32, z: i32| piece.world(x, z);
    if fit == "seabed" {
        // On the sea floor as it lies: only the sea's plants kept off it.
        let cols: HashSet<(i32, i32)> = t.columns().map(|(x, z)| w(x, z)).collect();
        let b = piece.bounds(t);
        for z in b[1] - 1..=b[3] + 1 {
            for x in b[0] - 1..=b[2] + 1 {
                if (-1..=1).any(|dz| (-1..=1).any(|dx| cols.contains(&(x + dx, z + dz)))) {
                    let nat = if local.inside(x, z) { local.ground_f(x, z) } else { y as f32 };
                    site.flag(x, z, nat, NO_TREES | NO_PLANTS | NO_CAVES);
                }
            }
        }
        return;
    }
    // A span's gap (local z between its pads): the gorge stays as it is under it.
    let gap = if fit == "span" && t.pads.len() >= 2 {
        Some((t.pads[0][3].min(t.pads[1][3]) + 1, t.pads[0][1].max(t.pads[1][1]) - 1))
    } else {
        None
    };
    // Each levelled column's height (its first air).
    let mut pad: HashMap<(i32, i32), i32> = HashMap::new();
    if !t.pads.is_empty() {
        for p in &t.pads {
            for z in p[1]..=p[3] {
                for x in p[0]..=p[2] {
                    pad.insert(w(x, z), y);
                }
            }
        }
    } else {
        for (x, z) in base_cells(t, rot, ox, oz) {
            for dz in -1..=1 {
                for dx in -1..=1 {
                    pad.insert((x + dx, z + dz), y);
                }
            }
        }
    }
    let mut earth: HashSet<(i32, i32)> = HashSet::new();
    for e in &t.earth {
        pad.insert(w(e[0], e[1]), y + e[2]);
        earth.insert(w(e[0], e[1]));
    }
    let b = piece.bounds(t);
    let cut = fit == "cut";
    let shore = fit == "shore" || fit == "waterfront";
    // Over a cliff's drop the ground isn't filled up to it: its foundations go down instead.
    let brink = fit == "brink";
    let foot: HashSet<(i32, i32)> = base_cells(t, rot, ox, oz).into_iter().collect();
    for (&(x, z), &h) in &pad {
        // Water round it stays water (only what it stands on is filled).
        let wet_rim = local.wet(x, z) && !foot.contains(&(x, z)) && t.pads.is_empty();
        if (shore && local.wet(x, z)) || wet_rim || (brink && local.ground_f(x, z) < h as f32 - 3.0) {
            site.flag(x, z, local.ground_f(x, z), NO_TREES | NO_CAVES);
            continue;
        }
        let soil = if earth.contains(&(x, z)) { SOIL } else { 0 };
        site.set_ground(x, z, h as f32, NO_TREES | NO_CAVES | soil | if local.wet(x, z) { DRY } else { 0 });
    }
    // A cut's face (local z): behind it the hill stays; its sides and its front ease into the land.
    let face = if !t.hill.is_empty() {
        t.hill.iter().map(|h| h[1]).max().unwrap_or(0)
    } else {
        t.anchor("door").map_or(t.z1(), |a| a.pos[2] - 1)
    };
    // Ease the pad back into the land round it: each column round it takes the height of the
    // nearest levelled column, eased to the land's own over a width that grows with the height
    // it bridges (filled ground falls away as an embankment, cut ground slopes back), so
    // levelling never leaves a sheer face; behind a cut's face the hill stays.
    let mut ring: HashMap<(i32, i32), (f32, i32)> = HashMap::new();
    if blend > 0 {
        const REACH: i32 = 24;
        let edge: Vec<((i32, i32), i32)> = pad
            .iter()
            .filter(|(&(x, z), _)| {
                [(1, 0), (-1, 0), (0, 1), (0, -1)].iter().any(|(dx, dz)| !pad.contains_key(&(x + dx, z + dz)))
            })
            .map(|(&c, &h)| (c, h))
            .collect();
        for &((px, pz), h) in &edge {
            for dz in -REACH..=REACH {
                for dx in -REACH..=REACH {
                    let (x, z) = (px + dx, pz + dz);
                    if pad.contains_key(&(x, z)) {
                        continue;
                    }
                    let d = ((dx * dx + dz * dz) as f32).sqrt();
                    if d > REACH as f32 {
                        continue;
                    }
                    // (Of levelled columns equally near, the lower: a template's own ground stands
                    // at several heights, and which of two came first out of the map differs from
                    // one run to the next.)
                    let e = ring.entry((x, z)).or_insert((f32::MAX, h));
                    if d < e.0 || (d == e.0 && h < e.1) {
                        *e = (d, h);
                    }
                }
            }
        }
        let (tx0, tx1) = (t.min[0], t.x1());
        let wobble = terrain_core::noise::Simplex::new(0x51de);
        for (&(x, z), &(d, h)) in &ring {
            if !local.inside(x, z) || local.wet(x, z) {
                continue;
            }
            let nat = local.ground_f(x, z);
            if brink && nat < h as f32 - 3.0 {
                site.flag(x, z, nat, NO_TREES);
                continue;
            }
            let (lx, lz) = piece.local(x, z);
            if gap.is_some_and(|(g0, g1)| lz >= g0 && lz <= g1) {
                continue;
            }
            if cut && nat > h as f32 && lz <= face && (tx0..=tx1).contains(&lx) {
                // Behind a cut's face the hill stays.
                site.flag(x, z, nat, NO_TREES);
                continue;
            }
            let diff = nat - h as f32;
            let width = (blend as f32 * (1.0 + 0.4 * wobble.get(x as f64 / 9.0, z as f64 / 9.0))).max(if diff < 0.0 {
                (-diff * 1.4).min(REACH as f32 - 1.0)
            } else {
                (diff * 0.8).min(12.0)
            });
            if d > width + 1.0 {
                continue;
            }
            let t_ = (d / (width + 1.0)).clamp(0.0, 1.0);
            let s_ = t_ * t_ * (3.0 - 2.0 * t_);
            let mut top = h as f32 + diff * s_;
            if diff < 0.0 {
                // An embankment, not a mound: fill no more than 8 blocks deep at its edge, less
                // farther out; beyond that the land keeps its own fall (a gully stays a gully).
                top = top.min(nat + (8.0 - 0.3 * d).max(0.0));
            }
            site.set_ground(x, z, top, NO_TREES);
        }
    }
    // The hill it is cut into (over a mine's workings, a monastery's rock, terraces): the ground
    // raised to cover it where the land is lower, falling away round it a block in a block, and in
    // front of its face no steeper than that from its yard (so its sides slope down to the yard
    // rather than standing over it). Never lowered: the land where it is higher stays.
    let mut buried: HashSet<(i32, i32)> = HashSet::new();
    if !t.hill.is_empty() {
        let hill: HashMap<(i32, i32), i32> = t.hill.iter().map(|h| ((h[0], h[1]), h[2])).collect();
        let reach = t.hill.iter().map(|h| h[2]).max().unwrap_or(1).max(1);
        let (hx0, hx1) =
            (t.hill.iter().map(|h| h[0]).min().unwrap_or(0), t.hill.iter().map(|h| h[0]).max().unwrap_or(0));
        let hz0 = t.hill.iter().map(|h| h[1]).min().unwrap_or(0);
        for lz in hz0 - reach..=face + reach {
            for lx in hx0 - reach..=hx1 + reach {
                let (x, z) = w(lx, lz);
                if pad.contains_key(&(x, z)) || !local.inside(x, z) || local.wet(x, z) {
                    continue;
                }
                let mut want = match hill.get(&(lx, lz)) {
                    Some(&h) => h as f32,
                    None => hill
                        .iter()
                        .map(|(&(hx, hz), &h)| {
                            h as f32 - (((hx - lx) * (hx - lx) + (hz - lz) * (hz - lz)) as f32).sqrt()
                        })
                        .fold(f32::MIN, f32::max),
                };
                if lz > face {
                    if let Some(&(d, h)) = ring.get(&(x, z)) {
                        want = want.min((h - y) as f32 + d);
                    }
                }
                if want <= 0.0 {
                    continue;
                }
                let nat = local.ground_f(x, z);
                let now = site.ground.get(&(x, z)).filter(|g| g.flags & MOVED != 0).map_or(nat, |g| g.top);
                if let Some(&h) = hill.get(&(lx, lz)) {
                    // Over it the land stands at least as high as it was (a pad's easing may
                    // have cut it down); where nothing of it stands on the hill, plants may grow.
                    if t.cell(lx, h, lz) == 0 && t.cell(lx, h + 1, lz) == 0 {
                        buried.insert((x, z));
                    }
                    let top = (y as f32 + want).max(nat);
                    if (top - now).abs() > 0.05 {
                        site.set_ground(x, z, top, NO_CAVES);
                    }
                } else if y as f32 + want > now + 0.05 {
                    site.set_ground(x, z, y as f32 + want, 0);
                }
            }
        }
    }
    // Faces its cut or its hill leaves (a column standing 3 or more over a neighbour, where the
    // site changed or kept the land) show rock under their turf, not bands of soil.
    let height = |site: &Site, x: i32, z: i32| {
        site.ground.get(&(x, z)).filter(|g| g.flags & MOVED != 0).map_or(local.ground_f(x, z), |g| g.top)
    };
    let touched: Vec<(i32, i32)> =
        site.ground.keys().copied().filter(|&(x, z)| local.inside(x, z) && !pad.contains_key(&(x, z))).collect();
    for (x, z) in touched {
        let h = height(site, x, z);
        if [(1, 0), (-1, 0), (0, 1), (0, -1)]
            .iter()
            .any(|(dx, dz)| local.inside(x + dx, z + dz) && height(site, x + dx, z + dz) < h - 3.0)
        {
            site.flag(x, z, local.ground_f(x, z), BARE);
        }
    }
    // Trees are kept off all it covers and a little round it (their crowns would cut into it);
    // plants and caves only off what it stands on and a block round that (not off the whole
    // box, which would leave a square of bare ground, or of bare seabed in a lagoon; its lawns
    // and terraces are the land's, with the land's own plants).
    let cols: HashSet<(i32, i32)> = t.columns().map(|(x, z)| w(x, z)).filter(|c| !buried.contains(c)).collect();
    for z in b[1] - 3..=b[3] + 3 {
        for x in b[0] - 3..=b[2] + 3 {
            let nat = if local.inside(x, z) { local.ground_f(x, z) } else { y as f32 };
            let near = (-1..=1).any(|dz| (-1..=1).any(|dx| cols.contains(&(x + dx, z + dz))));
            site.flag(x, z, nat, if near { NO_TREES | NO_PLANTS | NO_CAVES } else { NO_TREES });
        }
    }
}
