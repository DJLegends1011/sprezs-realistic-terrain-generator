//! Caves: winding tunnels everywhere under the ground and, deeper, caverns, carved out of the
//! rock when a chunk is filled, with lava in what is carved at the bottom of the world; and the
//! kinds a continent's biome asks for besides (`CaveRules`): karst, lava tubes, ice caves and
//! lush caves.
//!
//! The shapes are smooth noise, the same at a block whoever asks, so a cave runs on across
//! chunks: a tunnel where two noise fields are both near zero (their zero surfaces cross in a
//! line), a cavern where a third is high. As vanilla does, the fields are sampled every four
//! blocks and filled in between. How much a region is riddled varies over a few hundred blocks.
//!
//! Each column says how high caves may reach in it (`Column::cave_top`, worked out when the
//! tile is planned, from its neighbours): a few blocks under the ground, deeper under water and
//! beside it, so no water ever meets a cave; under loose sand and gravel, so nothing falls in;
//! and through the surface only on bare rock and steep turf away from water and trees, where
//! caves open in cliffs and hillsides.
//!
//! * **Karst** adds passages along the rock's beds (a third field's nearly flat zero surface
//!   crossing a tunnel field's), caverns up to ten blocks under the ground, stalactites and
//!   stalagmites of pointed dripstone over patches of dripstone block, and still streams on
//!   passage floors deep down.
//! * **Lava tubes** run a few blocks under the ground smoothed over a dozen blocks (so they
//!   follow the slopes), round with a flat floor, lined with basalt; where they pass a column
//!   caves may open, their roof is gone: a skylight.
//! * **Ice caves** are arched meltwater tunnels along a glacier's bed, in its blue ice, opening
//!   where the ice thins at its edge.
//! * **Lush caves** have moss floors with moss carpet and glow berries hanging from their roofs.
//!
//! Every cave has a little glow lichen on its roof.
//!
//! Worlds from mod 0.26 (`Kinds::generation` 1) have more:
//!
//! * **Ravines**: tall narrow clefts a few hundred blocks long, up to fifty blocks high, lens
//!   shaped across, opening at the surface where caves may.
//! * **Flooded caves** near the sea: within 40 blocks of the coast (or under the sea) caves below
//!   the sea's level are full of water up to it, a flat pool; a band of rock round them keeps
//!   the dry caves inland apart, so water never stands beside open air.
//! * **Springs** in cave walls, water up high and lava deep down, and **karst streams** on every
//!   deep passage floor, both set flowing once the chunk is in the world (the game's side marks
//!   them), so water runs down the passages.
//! * **Glow lichen on walls** too, and in the **deep dark** (under high land, below Y −20, in
//!   regions a few hundred blocks across) sculk over the floors, with sensors and shriekers.
//! * Underground **biomes**: lush caves, dripstone caves (karst) and the deep dark, by 4 × 4 × 4
//!   blocks, so their mobs and sounds are the caves' own ([`cave_biome`]).

use crate::Column;
use terrain_core::noise::smoothstep;

/// Carved blocks at or below this are lava, as vanilla's are below Y −55.
const LAVA_Y: i32 = -55;
/// The lowest carved block (bedrock is ragged up to Y −60).
const FLOOR_Y: i32 = -58;
/// Lattice spacing (blocks) the fields are sampled at.
const CELL: i32 = 4;

// What a cave makes of a block (`CaveMask` values). Up to `MOSS`, blocks that replace rock
// (and only rock); from `MOSS_CARPET`, blocks in carved space.
pub(crate) const AIR: u8 = 1;
pub(crate) const LAVA: u8 = 2;
pub(crate) const WATER: u8 = 3;
pub(crate) const DRIPSTONE: u8 = 4;
pub(crate) const BASALT: u8 = 5;
pub(crate) const SMOOTH_BASALT: u8 = 6;
pub(crate) const MOSS: u8 = 7;
pub(crate) const MOSS_CARPET: u8 = 8;
pub(crate) const LICHEN: u8 = 9;
/// Pointed dripstone hanging down: tip, frustum, middle, base.
pub(crate) const DRIP_DOWN: u8 = 10;
/// Pointed dripstone standing up: tip, frustum, middle, base.
pub(crate) const DRIP_UP: u8 = 14;
/// Cave vines' last block (without, with glow berries), then the vine above it (the same).
pub(crate) const VINES: u8 = 18;
/// Glow lichen on a wall north, east, south or west of it.
pub(crate) const LICHEN_WALL: u8 = 22;
/// A spring in the rock: water, lava (set flowing once in the world).
pub(crate) const SPRING: u8 = 26;
pub(crate) const LAVA_SPRING: u8 = 27;
/// A karst stream's water, set flowing once in the world.
pub(crate) const FLOW: u8 = 28;
/// The deep dark: sculk over the rock of a floor, a vein on it, a sensor, a shrieker.
pub(crate) const SCULK: u8 = 29;
pub(crate) const SCULK_VEIN: u8 = 30;
pub(crate) const SENSOR: u8 = 31;
pub(crate) const SHRIEKER: u8 = 32;
/// Lush caves' more: a spore blossom under the roof, an azalea or a flowering one on the moss.
pub(crate) const SPORE_BLOSSOM: u8 = 33;
pub(crate) const AZALEA: u8 = 34;
pub(crate) const FLOWERING_AZALEA: u8 = 35;
pub(crate) const CODES: usize = 36;

/// Whether a mask value is open (carved) space rather than rock (or rock made over: dripstone,
/// basalt, moss, sculk, a spring).
pub(crate) fn opens(k: u8) -> bool {
    k != 0 && !matches!(k, DRIPSTONE | BASALT | SMOOTH_BASALT | MOSS | SPRING | LAVA_SPRING | SCULK)
}

/// What a world's caves have, by the generation of the world (`PlanOptions::generation`: 0 as
/// before mod 0.26, 1 since), and its sea level.
#[derive(Clone, Copy, Debug)]
pub(crate) struct Kinds {
    pub generation: u32,
    pub sea: i32,
}

impl Kinds {
    #[cfg(test)]
    pub(crate) const OLD: Kinds = Kinds { generation: 0, sea: 63 };
}

/// The deep dark lies below this.
pub(crate) const DEEP_DARK_Y: i32 = -20;

/// Whether column (x, z) is over the deep dark: regions a few hundred blocks across under high
/// land (its ground well above the sea).
pub(crate) fn deep_dark(x: i32, z: i32, full: i32, sea: i32, seed: u32) -> bool {
    full > sea + 16 && noise2(x as f64, z as f64, 640.0, seed ^ 0xDEAD) > 0.3
}

/// The biome block (x, y, z) is underground in a world from mod 0.26, if it has one of its own:
/// lush caves, dripstone caves (karst) or the deep dark; deep enough under the ground only.
pub(crate) fn cave_biome(c: &Column, x: i32, y: i32, z: i32, k: Kinds, seed: u32) -> Option<&'static str> {
    if k.generation < 1 || y >= c.full - 12 || c.cave.amount <= 0.0 {
        return None;
    }
    if c.cave.lush > 0.0 {
        Some("minecraft:lush_caves")
    } else if c.cave.karst > 0.0 {
        Some("minecraft:dripstone_caves")
    } else if y < DEEP_DARK_Y && deep_dark(x, z, c.full, k.sea, seed) {
        Some("minecraft:deep_dark")
    } else {
        None
    }
}

/// A ravine's cross-section in column (x, z), if one passes: how near its middle the column is
/// (0 at its edge, 1 on its line), its middle's height and its half height.
fn ravine(x: i32, z: i32, seed: u32) -> Option<(f64, f64, f64)> {
    // A few hundred blocks long now and then, each its own line through the rock.
    let gate = noise2(x as f64, z as f64, 380.0, seed ^ 0x2A71) - 0.3;
    if gate <= 0.0 {
        return None;
    }
    let grow = smoothstep(0.0, 0.12, gate as f32) as f64;
    let w = 0.045 * grow;
    let p = noise2(x as f64, z as f64, 140.0, seed ^ 0x2A72);
    if p.abs() >= w {
        return None;
    }
    let e = 1.0 - (p / w).powi(2);
    let mid = 12.0 + 24.0 * noise2(x as f64, z as f64, 260.0, seed ^ 0x2A73);
    Some((e, mid, 10.0 + 16.0 * grow))
}

/// What caves a column has: its biome's `CaveRules`, and what planning worked out for it.
#[derive(Clone, Copy, Debug)]
pub(crate) struct CaveCol {
    pub amount: f32,
    pub karst: f32,
    pub tubes: f32,
    pub ice: f32,
    pub lush: f32,
    /// The ground smoothed over a dozen blocks, which lava tubes follow (NaN without tubes).
    pub tube_ground: f32,
    /// How high a lava tube may reach: 2 blocks under dry ground, above it where caves may
    /// open (a skylight), as other caves near water and under loose ground.
    pub tube_top: i32,
    /// The glacier ice an ice cave may hollow: from `ice_lo` up to below `ice_hi`.
    pub ice_lo: i32,
    pub ice_hi: i32,
}

impl CaveCol {
    pub(crate) const NONE: CaveCol = CaveCol {
        amount: 1.0,
        karst: 0.0,
        tubes: 0.0,
        ice: 0.0,
        lush: 0.0,
        tube_ground: f32::NAN,
        tube_top: i32::MIN,
        ice_lo: 0,
        ice_hi: 0,
    };

    pub(crate) fn of(r: &terrain_core::CaveRules) -> CaveCol {
        CaveCol { amount: r.amount, karst: r.karst, tubes: r.tubes, ice: r.ice, lush: r.lush, ..CaveCol::NONE }
    }
}

/// What caves make of a chunk's blocks: by block (y from [`crate::MIN_Y`], then z, then x),
/// 0 for rock left alone, else one of the values above.
pub(crate) struct CaveMask {
    top: i32,
    cells: Vec<u8>,
}

impl CaveMask {
    pub(crate) fn none() -> Self {
        Self { top: crate::MIN_Y, cells: Vec::new() }
    }

    /// What block (lx, y, lz) of the chunk becomes: 0 unchanged, else a value above.
    pub(crate) fn at(&self, lx: i32, y: i32, lz: i32) -> u8 {
        if y <= crate::MIN_Y || y >= self.top {
            return 0;
        }
        self.cells[((y - crate::MIN_Y) * 256 + lz * 16 + lx) as usize]
    }

    fn set(&mut self, lx: i32, y: i32, lz: i32, v: u8) {
        if y > crate::MIN_Y && y < self.top {
            self.cells[((y - crate::MIN_Y) * 256 + lz * 16 + lx) as usize] = v;
        }
    }
}

fn mix(a: u64) -> u64 {
    terrain_core::noise::splitmix(a)
}

/// A block's own random number in [0, 1), for one purpose (`salt`).
fn hash01(x: i32, y: i32, z: i32, salt: u32) -> f64 {
    let h = mix((x as u64).wrapping_mul(0x9E37_79B9_7F4A_7C15)
        ^ (y as u64).wrapping_mul(0xC2B2_AE3D_27D4_EB4F)
        ^ (z as u64).wrapping_mul(0x1656_67B1_9E37_79F9)
        ^ ((salt as u64) << 32));
    (h >> 11) as f64 / (1u64 << 53) as f64
}

/// The twelve edge directions of a cube, by a lattice point's hash.
const GRADS: [[f64; 3]; 12] = [
    [1.0, 1.0, 0.0],
    [-1.0, 1.0, 0.0],
    [1.0, -1.0, 0.0],
    [-1.0, -1.0, 0.0],
    [1.0, 0.0, 1.0],
    [-1.0, 0.0, 1.0],
    [1.0, 0.0, -1.0],
    [-1.0, 0.0, -1.0],
    [0.0, 1.0, 1.0],
    [0.0, -1.0, 1.0],
    [0.0, 1.0, -1.0],
    [0.0, -1.0, -1.0],
];

/// A lattice point's gradient (one of the twelve edge directions of a cube), dotted with the
/// offset to it. Looked up rather than chosen by a branch, which the random hash would make the
/// processor guess wrong most of the time; the sums come out the same (a zero term adds
/// nothing).
fn grad(x: i64, y: i64, z: i64, seed: u32, dx: f64, dy: f64, dz: f64) -> f64 {
    let h = mix((x as u64).wrapping_mul(0x9E37_79B9_7F4A_7C15)
        ^ (y as u64).wrapping_mul(0xC2B2_AE3D_27D4_EB4F)
        ^ (z as u64).wrapping_mul(0x1656_67B1_9E37_79F9)
        ^ seed as u64);
    let g = &GRADS[(h % 12) as usize];
    g[0] * dx + g[1] * dy + g[2] * dz
}

/// Gradient (Perlin) noise in three dimensions, about −1 to 1.
pub(crate) fn noise3(x: f64, y: f64, z: f64, seed: u32) -> f64 {
    let (x0, y0, z0) = (x.floor(), y.floor(), z.floor());
    let (fx, fy, fz) = (x - x0, y - y0, z - z0);
    let (xi, yi, zi) = (x0 as i64, y0 as i64, z0 as i64);
    let fade = |t: f64| t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
    let (u, v, w) = (fade(fx), fade(fy), fade(fz));
    let lerp = |a: f64, b: f64, t: f64| a + (b - a) * t;
    let g = |i: i64, j: i64, k: i64| grad(xi + i, yi + j, zi + k, seed, fx - i as f64, fy - j as f64, fz - k as f64);
    lerp(
        lerp(lerp(g(0, 0, 0), g(1, 0, 0), u), lerp(g(0, 1, 0), g(1, 1, 0), u), v),
        lerp(lerp(g(0, 0, 1), g(1, 0, 1), u), lerp(g(0, 1, 1), g(1, 1, 1), u), v),
        w,
    )
}

/// Smooth noise over the ground (a slice through `noise3`).
fn noise2(x: f64, z: f64, scale: f64, seed: u32) -> f64 {
    noise3(x / scale, 0.37, z / scale, seed)
}

/// Smooth noise in [0, 1] over the ground, for how riddled a region is.
fn region(x: f64, z: f64, seed: u32) -> f64 {
    (0.5 + 0.9 * noise2(x, z, 320.0, seed ^ 0x5EC7)).clamp(0.0, 1.0)
}

/// The fields at a block: two for tunnels, one for caverns, and (for karst) one whose zero
/// surface lies nearly flat, along the beds.
fn fields(x: f64, y: f64, z: f64, seed: u32, karst: bool) -> [f64; 4] {
    [
        noise3(x / 52.0, y / 30.0, z / 52.0, seed ^ 0x7A11),
        noise3(x / 52.0, y / 30.0, z / 52.0, seed ^ 0x7A12),
        noise3(x / 70.0, y / 34.0, z / 70.0, seed ^ 0xCA7E),
        if karst { noise3(x / 64.0, y / 20.0, z / 64.0, seed ^ 0xBEDD) } else { 0.0 },
    ]
}

/// Whether the fields carve a block (tunnel, bedding passage or cavern), given how riddled the
/// region is, how close the block is to the highest caves may reach in its column, whether they
/// may open through its surface there, and its caves.
fn carves(f: &[f64; 4], r: f64, y: i32, below_top: i32, open: bool, c: &CaveCol, full: i32) -> bool {
    let (a, k) = (c.amount as f64, c.karst as f64);
    // Tunnels narrow as they near a top they may not pass, so they end in a rounded tip rather
    // than a flat ceiling; where they may open they keep their width, out into a mouth.
    let taper = if open { 1.0 } else { (below_top as f64 / 6.0).clamp(0.3, 1.0) };
    let w = 0.06 * (0.45 + 0.9 * r) * taper * a.sqrt();
    if f[0] * f[0] + f[1] * f[1] < w * w {
        return true;
    }
    // Karst passages along the beds, a level every 20 blocks or so: about 4 blocks high and 5
    // wide.
    if k > 0.0 {
        let (sw, tw) = (0.2 * k.sqrt() * taper, 0.035 * k.sqrt() * taper);
        if (f[3] / sw).powi(2) + (f[0] / tw).powi(2) < 1.0 {
            return true;
        }
    }
    // Caverns in the deep rock, more of them low down and where the region is riddled; in
    // karst, up to ten blocks under the ground.
    let reach = if k > 0.0 { (full - 10).max(40) } else { 40 };
    if y < reach && below_top > 4 {
        let deep = ((40 - y) as f64 / 80.0).clamp(0.0, 1.0);
        // Fewer of the karst's caverns above Y 40.
        let high = if y > 40 { 0.08 } else { 0.0 };
        return f[2] > 0.62 - 0.12 * deep - 0.16 * r - 0.03 * k + high + 0.15 * (1.0 - a);
    }
    false
}

/// Chunk (cx, cz)'s caves. `seed` is the world's.
pub(crate) fn chunk_caves(cx: i32, cz: i32, cols: &[Column; 256], seed: u32, kinds: Kinds) -> CaveMask {
    let top_of = |c: &Column| {
        let k = &c.cave;
        if k.amount <= 0.0 {
            return crate::MIN_Y;
        }
        let ice = if k.ice > 0.0 && k.ice_hi > k.ice_lo { k.ice_hi } else { crate::MIN_Y };
        let tube = if k.tubes > 0.0 { k.tube_top } else { crate::MIN_Y };
        c.cave_top.max(ice).max(tube)
    };
    let reach = cols.iter().map(top_of).max().unwrap_or(crate::MIN_Y);
    let new = kinds.generation >= 1;
    // Under the sea's level by the coast caves are flooded; a band of rock round them.
    let carved = |col: &Column, y: i32| -> u8 {
        let under = new && y < kinds.sea;
        if y <= LAVA_Y {
            LAVA
        } else if under && col.flood == 1 {
            WATER
        } else if under && col.flood == 2 {
            0
        } else {
            AIR
        }
    };
    if reach <= FLOOR_Y + 1 {
        return CaveMask::none();
    }
    // Room for the cap above a carved surface block, and dripstone over the highest roof.
    let top = reach + 2;
    let mut mask = CaveMask { top, cells: vec![0u8; ((top - crate::MIN_Y) * 256) as usize] };
    let (x0, z0) = (cx * 16, cz * 16);
    let karst = cols.iter().any(|c| c.cave.karst > 0.0);
    // The fields on the lattice: x and z every CELL blocks across the chunk and its far edge,
    // y every CELL blocks from below the floor to above the highest reach.
    let yb = FLOOR_Y.div_euclid(CELL) * CELL;
    let ny = ((reach - yb) / CELL + 2) as usize;
    let n = (16 / CELL + 1) as usize;
    let mut lattice = vec![[0.0f64; 4]; n * n * ny];
    for k in 0..ny {
        for j in 0..n {
            for i in 0..n {
                let (x, y, z) = (x0 + i as i32 * CELL, yb + k as i32 * CELL, z0 + j as i32 * CELL);
                lattice[(k * n + j) * n + i] = fields(x as f64, y as f64, z as f64, seed, karst);
            }
        }
    }
    let at = |i: usize, j: usize, k: usize| lattice[(k * n + j) * n + i];
    for lz in 0..16 {
        for lx in 0..16 {
            let col = &cols[(lz * 16 + lx) as usize];
            let cave = &col.cave;
            if cave.amount <= 0.0 {
                continue;
            }
            let ceiling = col.cave_top;
            let open = ceiling > col.full;
            let (x, z) = (x0 + lx, z0 + lz);
            if ceiling > FLOOR_Y {
                let r = region(x as f64, z as f64, seed);
                let (i, tx) = ((lx / CELL) as usize, (lx % CELL) as f64 / CELL as f64);
                let (j, tz) = ((lz / CELL) as usize, (lz % CELL) as f64 / CELL as f64);
                // The fields at the column on each layer of the lattice, between which each block's
                // lie (worked out once a layer rather than once a block).
                let (mut layer, mut below, mut above) = (usize::MAX, [0.0; 4], [0.0; 4]);
                for y in FLOOR_Y..ceiling.min(top) {
                    let (k, ty) = (((y - yb) / CELL) as usize, ((y - yb) % CELL) as f64 / CELL as f64);
                    if k != layer {
                        layer = k;
                        for q in 0..4 {
                            let c = |di: usize, dj: usize, dk: usize| at(i + di, j + dj, k + dk)[q];
                            let lx0 = c(0, 0, 0) + (c(1, 0, 0) - c(0, 0, 0)) * tx;
                            let lx1 = c(0, 1, 0) + (c(1, 1, 0) - c(0, 1, 0)) * tx;
                            let lx2 = c(0, 0, 1) + (c(1, 0, 1) - c(0, 0, 1)) * tx;
                            let lx3 = c(0, 1, 1) + (c(1, 1, 1) - c(0, 1, 1)) * tx;
                            below[q] = lx0 + (lx1 - lx0) * tz;
                            above[q] = lx2 + (lx3 - lx2) * tz;
                        }
                    }
                    let mut f = [0.0; 4];
                    for (q, v) in f.iter_mut().enumerate() {
                        *v = below[q] + (above[q] - below[q]) * ty;
                    }
                    if carves(&f, r, y, ceiling - y, open, cave, col.full) {
                        mask.set(lx, y, lz, carved(col, y));
                    }
                }
                if new {
                    if let Some((e, mid, half)) = ravine(x, z, seed) {
                        // A lens across: widest at its middle height, closing above and below.
                        for y in FLOOR_Y.max((mid - half).floor() as i32)
                            ..ceiling.min(top).min((mid + half).ceil() as i32 + 1)
                        {
                            let v = (y as f64 + 0.5 - mid) / half;
                            if v * v < e {
                                mask.set(lx, y, lz, carved(col, y));
                            }
                        }
                    }
                }
                if cave.tubes > 0.0 && cave.tube_ground.is_finite() {
                    lava_tube(&mut mask, lx, lz, x, z, col, seed);
                }
            }
            if cave.ice > 0.0 && cave.ice_hi > cave.ice_lo {
                ice_cave(&mut mask, lx, lz, x, z, col, seed);
            }
            // A mouth through the surface takes the partial block on it too.
            if open && mask.at(lx, col.full - 1, lz) == AIR {
                mask.set(lx, col.full, lz, AIR);
            }
        }
    }
    decorate(&mut mask, cx, cz, cols, seed, kinds);
    mask
}

/// A lava tube's cross-section in column (lx, lz), if one passes: round, with a flat floor,
/// lined with basalt, under the ground the column follows.
fn lava_tube(mask: &mut CaveMask, lx: i32, lz: i32, x: i32, z: i32, col: &Column, seed: u32) {
    let c = &col.cave;
    // Tubes come and go in stretches a few hundred blocks long; more of them with more `tubes`.
    let gate = noise2(x as f64, z as f64, 420.0, seed ^ 0x7B0F) + (c.tubes as f64 - 0.5) * 0.6;
    if gate <= 0.0 {
        return;
    }
    let wt = 0.05 * smoothstep(0.0, 0.15, gate as f32) as f64;
    let p = noise2(x as f64, z as f64, 120.0, seed ^ 0x7B0E);
    let lined = 1.4 * wt;
    if p.abs() >= lined {
        return;
    }
    let depth = 8.0 + 3.0 * noise2(x as f64, z as f64, 90.0, seed ^ 0x7B10);
    let mid = c.tube_ground as f64 - depth;
    // Inside: an ellipse 3.6 blocks up and down (its bottom half filled flat); the lining, a
    // block around it.
    let inner = if p.abs() < wt { (1.0 - (p / wt).powi(2)).sqrt() } else { 0.0 };
    let outer = (1.0 - (p / lined).powi(2)).sqrt();
    let (floor, mut roof) = (mid - 3.6 * 0.45 * inner, mid + 3.6 * inner);
    // Skylights: here and there along it, where caves may open, its roof has fallen in.
    let open = c.tube_top > col.full;
    if open && inner > 0.3 && noise2(x as f64, z as f64, 24.0, seed ^ 0x5C1) > 0.4 {
        roof = (col.full + 1) as f64;
    }
    let (lo, hi) = (
        (mid - 3.6 * 0.45 * outer - 1.0).floor() as i32,
        ((mid + 3.6 * outer + 1.0).ceil() as i32).max(roof.ceil() as i32),
    );
    for y in lo.max(FLOOR_Y + 1)..hi {
        let yf = y as f64 + 0.5;
        if inner > 0.0 && yf > floor && yf < roof {
            // Inside the tube, as high as it may reach (up into a skylight where it may open).
            if y < c.tube_top {
                if y > LAVA_Y {
                    mask.set(lx, y, lz, AIR);
                }
                continue;
            }
        }
        if y < col.full - 1 && !opens(mask.at(lx, y, lz)) {
            mask.set(lx, y, lz, if yf < mid { SMOOTH_BASALT } else { BASALT });
        }
    }
}

/// An ice cave's cross-section in glacier column (lx, lz), if one passes: an arch along the
/// glacier's bed.
fn ice_cave(mask: &mut CaveMask, lx: i32, lz: i32, x: i32, z: i32, col: &Column, seed: u32) {
    let c = &col.cave;
    let gate = noise2(x as f64, z as f64, 300.0, seed ^ 0x1CE1) + (c.ice as f64 - 0.5) * 0.6;
    if gate <= 0.0 {
        return;
    }
    let wi = 0.05 * smoothstep(0.0, 0.15, gate as f32) as f64;
    let q = noise2(x as f64, z as f64, 80.0, seed ^ 0x1CE0);
    if q.abs() >= wi {
        return;
    }
    let e = (1.0 - (q / wi).powi(2)).sqrt();
    let height = (2.0 + 3.5 * e).round() as i32;
    for y in c.ice_lo..(c.ice_lo + height).min(c.ice_hi) {
        mask.set(lx, y, lz, AIR);
    }
}

/// Dripstone, streams, moss, glow berries and glow lichen on the carved chunk; in worlds from mod
/// 0.26, lichen on walls, springs and the deep dark's sculk too.
fn decorate(mask: &mut CaveMask, cx: i32, cz: i32, cols: &[Column; 256], seed: u32, kinds: Kinds) {
    let new = kinds.generation >= 1;
    let (x0, z0) = (cx * 16, cz * 16);
    let top = mask.top;
    // Solid ground there, not carved (above a column's ground is open air).
    let solid =
        |m: &CaveMask, lx: i32, y: i32, lz: i32| y < cols[(lz * 16 + lx) as usize].full && !opens(m.at(lx, y, lz));
    for lz in 0..16 {
        for lx in 0..16 {
            let col = &cols[(lz * 16 + lx) as usize];
            let c = col.cave;
            if c.amount <= 0.0 {
                continue;
            }
            let (x, z) = (x0 + lx, z0 + lz);
            let (k, l) = (c.karst as f64, c.lush as f64);
            let stream = k > 0.0 && noise2(x as f64, z as f64, 150.0, seed ^ 0x57EA) > 0.1;
            let dark = new && deep_dark(x, z, col.full, kinds.sea, seed);
            let in_ice = |y: i32| c.ice_hi > c.ice_lo && y >= c.ice_lo;
            let hi = top.min(col.full + 1);
            let mut y = FLOOR_Y + 1;
            while y < hi {
                if mask.at(lx, y, lz) != AIR {
                    y += 1;
                    continue;
                }
                let floor = solid(mask, lx, y - 1, lz);
                let roof = solid(mask, lx, y + 1, lz);
                let h = |salt: u32| hash01(x, y, z, salt ^ seed);
                // Open air above (dir 1) or below (−1) this block, up to 6.
                let run = |m: &CaveMask, dir: i32| {
                    (1..=6).take_while(|d| m.at(lx, y + dir * d, lz) == AIR && y + dir * d < hi).count() as i32
                };
                if floor {
                    // A stream on a deep karst passage's floor. Still, where each side is rock
                    // or more floor at the same level (beyond the chunk's edge, assumed); in
                    // worlds from 0.26 on every floor of it, set flowing: it runs down the
                    // passage.
                    if stream && y > 0 && y < col.full - 12 {
                        let level = new
                            || [(1, 0), (-1, 0), (0, 1), (0, -1)].iter().all(|&(dx, dz)| {
                                let (nx, nz) = (lx + dx, lz + dz);
                                if !(0..16).contains(&nx) || !(0..16).contains(&nz) {
                                    return true;
                                }
                                solid(mask, nx, y, nz) || solid(mask, nx, y - 1, nz)
                            });
                        if level {
                            mask.set(lx, y, lz, if new { FLOW } else { WATER });
                            y += 1;
                            continue;
                        }
                    }
                    if dark
                        && y < DEEP_DARK_Y
                        && noise3(x as f64 / 7.0, y as f64 / 7.0, z as f64 / 7.0, seed ^ 0x5C01) > -0.25
                    {
                        // The deep dark's floors: sculk, veins over it, now and then a sensor or a
                        // shrieker (one that can call the warden, as vanilla's own).
                        mask.set(lx, y - 1, lz, SCULK);
                        let r = h(0x5C02);
                        mask.set(
                            lx,
                            y,
                            lz,
                            if r < 0.0025 {
                                SHRIEKER
                            } else if r < 0.014 {
                                SENSOR
                            } else if r < 0.18 {
                                SCULK_VEIN
                            } else {
                                AIR
                            },
                        );
                        y += 1;
                        continue;
                    }
                    if k > 0.0 && h(0xD1) < 0.07 * k {
                        // A stalagmite, 1 to 3 blocks, on dripstone; never touching the roof.
                        let len = (1 + (h(0xD2) * 3.0) as i32).min(run(mask, 1) - 1);
                        if len >= 1 {
                            put_dripstone(mask, lx, y, lz, len, DRIP_UP, 1);
                            mask.set(lx, y - 1, lz, DRIPSTONE);
                        }
                    } else if k > 0.0 && h(0xD3) < 0.2 * k {
                        mask.set(lx, y - 1, lz, DRIPSTONE);
                    } else if l > 0.0 && h(0x105) < 0.6 * l {
                        mask.set(lx, y - 1, lz, MOSS);
                        let r = h(0x106);
                        if new && r < 0.035 && run(mask, 1) >= 2 {
                            mask.set(lx, y, lz, if r < 0.012 { FLOWERING_AZALEA } else { AZALEA });
                        } else if r < 0.3 {
                            mask.set(lx, y, lz, MOSS_CARPET);
                        }
                    }
                }
                if roof && mask.at(lx, y, lz) == AIR {
                    if new && k > 0.0 && h(0xD7) < 0.03 * k && run(mask, -1) >= 6 {
                        // In a tall cavern now and then a long one, 5 to 10 blocks, its stalagmite
                        // under it.
                        let len = (5 + (h(0xD8) * 6.0) as i32).min(run(mask, -1) - 3);
                        put_dripstone(mask, lx, y, lz, len, DRIP_DOWN, -1);
                        mask.set(lx, y + 1, lz, DRIPSTONE);
                        let below = y - run(mask, -1).max(len) - 1;
                        let fall = (y - len) - below - 2;
                        if fall >= 2 && solid(mask, lx, below, lz) {
                            put_dripstone(mask, lx, below + 1, lz, (fall / 2).min(6), DRIP_UP, 1);
                            mask.set(lx, below, lz, DRIPSTONE);
                        }
                    } else if k > 0.0 && h(0xD4) < 0.1 * k {
                        // A stalactite, 1 to 4 blocks, under dripstone; never touching the floor.
                        let len = (1 + (h(0xD5) * 4.0) as i32).min(run(mask, -1));
                        if len >= 1 {
                            put_dripstone(mask, lx, y, lz, len, DRIP_DOWN, -1);
                            mask.set(lx, y + 1, lz, DRIPSTONE);
                        }
                    } else if k > 0.0 && h(0xD6) < 0.15 * k {
                        mask.set(lx, y + 1, lz, DRIPSTONE);
                    } else if l > 0.0 && h(0x107) < 0.08 * l {
                        // Glow berries: cave vines 1 to 4 long, a third of them in fruit.
                        let len = (1 + (h(0x108) * 4.0) as i32).min(run(mask, -1));
                        for d in 0..len {
                            let berries = (hash01(x, y - d, z, seed ^ 0x109) < 0.35) as u8;
                            mask.set(lx, y - d, lz, VINES + berries + if d + 1 < len { 2 } else { 0 });
                        }
                    } else if new && l > 0.0 && h(0x10A) < 0.012 * l {
                        mask.set(lx, y, lz, SPORE_BLOSSOM);
                    } else if !in_ice(y) && h(0x11C) < 0.012 + 0.03 * l {
                        mask.set(lx, y, lz, LICHEN);
                    }
                }
                if new && !floor && !roof && mask.at(lx, y, lz) == AIR && !in_ice(y) {
                    // Glow lichen on a wall; now and then a spring in it, water up high, lava
                    // deep down (only in plain rock, a few blocks in from the ground).
                    for (n, (dx, dz)) in [(0, -1), (1, 0), (0, 1), (-1, 0)].into_iter().enumerate() {
                        let (nx, nz) = (lx + dx, lz + dz);
                        if !(0..16).contains(&nx) || !(0..16).contains(&nz) || !solid(mask, nx, y, nz) {
                            continue;
                        }
                        let r = h(0x1C0 + n as u32);
                        let deep_rock = y < cols[(nz * 16 + nx) as usize].full - 4 && mask.at(nx, y, nz) == 0;
                        if deep_rock && y > 0 && r < 0.003 {
                            mask.set(nx, y, nz, SPRING);
                        } else if deep_rock && y < -8 && y > LAVA_Y + 2 && r < 0.004 {
                            mask.set(nx, y, nz, LAVA_SPRING);
                        } else if r < 0.025 + 0.03 * l {
                            mask.set(lx, y, lz, LICHEN_WALL + n as u8);
                        } else {
                            continue;
                        }
                        break;
                    }
                }
                y += 1;
            }
        }
    }
}

/// Pointed dripstone `len` blocks long from (lx, y, lz) on, toward `dir` (down −1, up 1): base,
/// middle, frustum, tip, as long ones run (`codes` + 0 tip, 1 frustum, 2 middle, 3 base).
fn put_dripstone(mask: &mut CaveMask, lx: i32, y: i32, lz: i32, len: i32, codes: u8, dir: i32) {
    for d in 0..len {
        let from_tip = len - 1 - d;
        let part = match from_tip {
            0 => 0,
            1 => 1,
            _ if d == 0 => 3,
            _ => 2,
        };
        mask.set(lx, y + dir * d, lz, codes + part);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn count(m: &CaveMask, y0: i32, y1: i32, pred: impl Fn(u8) -> bool) -> usize {
        let mut n = 0;
        for y in y0..y1 {
            for i in 0..256 {
                n += pred(m.at(i % 16, y, i / 16)) as usize;
            }
        }
        n
    }

    /// About as much of the rock is cave as vanilla's (a few percent), with lava at the bottom.
    #[test]
    fn caves_fill_a_few_percent() {
        let mut col: Column = crate::tests::stone_column(200);
        col.cave_top = 190;
        let cols = [col; 256];
        let (mut open, mut lava, mut all) = (0usize, 0usize, 0usize);
        for c in 0..16 {
            let m = chunk_caves(c % 4, c / 4, &cols, 7, Kinds::OLD);
            open += count(&m, FLOOR_Y, 190, opens);
            lava += count(&m, FLOOR_Y, 190, |k| k == LAVA);
            all += ((190 - FLOOR_Y) * 256) as usize;
        }
        let share = open as f64 / all as f64;
        eprintln!("cave share {:.3}, lava blocks {lava}", share);
        assert!((0.02..0.12).contains(&share), "caves are {share:.3} of the rock");
        assert!(lava > 0);
        // Seamless across chunks: neighbouring blocks on either side of an edge agree about as
        // often as neighbours inside a chunk do.
        let (a, b) = (chunk_caves(0, 0, &cols, 7, Kinds::OLD), chunk_caves(1, 0, &cols, 7, Kinds::OLD));
        let (mut across, mut inside) = (0usize, 0usize);
        for y in FLOOR_Y..190 {
            for lz in 0..16 {
                across += (opens(a.at(15, y, lz)) != opens(b.at(0, y, lz))) as usize;
                inside += (opens(a.at(14, y, lz)) != opens(a.at(15, y, lz))) as usize;
            }
        }
        assert!(across <= inside * 2 + 20, "{across} changes across the edge, {inside} inside");
        // None at all where the biome says so.
        let mut none = col;
        none.cave.amount = 0.0;
        let m = chunk_caves(0, 0, &[none; 256], 7, Kinds::OLD);
        assert_eq!(count(&m, FLOOR_Y, 190, opens), 0);
    }

    /// Karst has more cave, dripstone hanging from roofs and standing on floors (whole, tip
    /// outward, never touching), and still water on deep floors.
    #[test]
    fn karst_has_dripstone_and_streams() {
        let mut col: Column = crate::tests::stone_column(200);
        col.cave_top = 190;
        let plain = [col; 256];
        col.cave.karst = 1.0;
        let karst = [col; 256];
        let (mut open_p, mut open_k, mut down, mut up, mut water, mut blocks) = (0, 0, 0, 0, 0, 0);
        for c in 0..16 {
            let (cx, cz) = (c % 4, c / 4);
            open_p += count(&chunk_caves(cx, cz, &plain, 7, Kinds::OLD), FLOOR_Y, 190, opens);
            let m = chunk_caves(cx, cz, &karst, 7, Kinds::OLD);
            open_k += count(&m, FLOOR_Y, 190, opens);
            down += count(&m, FLOOR_Y, 190, |k| k == DRIP_DOWN);
            up += count(&m, FLOOR_Y, 190, |k| k == DRIP_UP);
            water += count(&m, FLOOR_Y, 190, |k| k == WATER);
            blocks += count(&m, FLOOR_Y, 192, |k| k == DRIPSTONE);
            let drip = |k: u8| (DRIP_DOWN..DRIP_UP + 4).contains(&k);
            for y in FLOOR_Y..190 {
                for i in 0..256 {
                    let (lx, lz) = (i % 16, i / 16);
                    let k = m.at(lx, y, lz);
                    // Tips point into open air; the root of each is on dripstone.
                    if k == DRIP_DOWN {
                        assert_eq!(m.at(lx, y - 1, lz), AIR, "a stalactite's tip at {lx} {y} {lz} touches something");
                    }
                    if k == DRIP_UP {
                        assert_eq!(m.at(lx, y + 1, lz), AIR, "a stalagmite's tip at {lx} {y} {lz} touches something");
                    }
                    if (DRIP_DOWN..DRIP_DOWN + 4).contains(&k) && !drip(m.at(lx, y + 1, lz)) {
                        assert_eq!(
                            m.at(lx, y + 1, lz),
                            DRIPSTONE,
                            "a stalactite at {lx} {y} {lz} hangs from no dripstone"
                        );
                    }
                    if (DRIP_UP..DRIP_UP + 4).contains(&k) && !drip(m.at(lx, y - 1, lz)) {
                        assert_eq!(
                            m.at(lx, y - 1, lz),
                            DRIPSTONE,
                            "a stalagmite at {lx} {y} {lz} stands on no dripstone"
                        );
                    }
                    // Water lies on rock.
                    if k == WATER {
                        assert!(!opens(m.at(lx, y - 1, lz)), "water at {lx} {y} {lz} over a hole");
                    }
                }
            }
        }
        eprintln!("karst: {open_k} open against {open_p}; {down} stalactites, {up} stalagmites, {water} water, {blocks} dripstone blocks");
        assert!(open_k as f64 > open_p as f64 * 1.3);
        assert!(down > 50 && up > 50 && water > 20 && blocks > 200);
    }

    /// A lava tube runs a few blocks under the ground it follows, lined with basalt, and opens
    /// only where its column lets caves through the surface.
    #[test]
    fn lava_tubes_follow_the_ground_lined_with_basalt() {
        let mut col: Column = crate::tests::stone_column(120);
        col.cave_top = 114;
        col.cave.amount = 0.0001;
        col.cave.tubes = 1.0;
        col.cave.tube_ground = 120.0;
        col.cave.tube_top = 118;
        let cols = [col; 256];
        let (mut tube, mut lining, mut high) = (0, 0, 0);
        for c in 0..36 {
            let m = chunk_caves(c % 6, c / 6, &cols, 11, Kinds::OLD);
            tube += count(&m, 100, 120, |k| k == AIR);
            lining += count(&m, 90, 120, |k| k == BASALT || k == SMOOTH_BASALT);
            high += count(&m, 118, 130, |k| k == AIR);
        }
        eprintln!("tubes: {tube} air, {lining} basalt");
        assert!(tube > 500 && lining > tube / 2);
        assert_eq!(high, 0, "a tube went through its columns' cave top");
    }

    /// Where caves may open, a lava tube's roof has fallen in here and there: skylights.
    #[test]
    fn lava_tubes_have_skylights_where_caves_may_open() {
        let mut col: Column = crate::tests::stone_column(120);
        col.cave_top = 121;
        col.cave.amount = 0.0001;
        col.cave.tubes = 1.0;
        col.cave.tube_ground = 120.0;
        col.cave.tube_top = 121;
        let cols = [col; 256];
        let mut sky = 0;
        for c in 0..36 {
            let m = chunk_caves(c % 6, c / 6, &cols, 11, Kinds::OLD);
            sky += count(&m, 119, 120, |k| k == AIR);
        }
        eprintln!("skylights: {sky} columns open");
        assert!(sky > 20);
    }

    /// Ice caves hollow a glacier's ice above its bed and nothing else.
    #[test]
    fn ice_caves_stay_in_the_ice() {
        let mut col: Column = crate::tests::stone_column(160);
        col.cave_top = 100;
        col.cave.amount = 0.0001;
        col.cave.ice = 1.0;
        (col.cave.ice_lo, col.cave.ice_hi) = (140, 156);
        let cols = [col; 256];
        let (mut inside, mut outside) = (0, 0);
        for c in 0..36 {
            let m = chunk_caves(c % 6, c / 6, &cols, 5, Kinds::OLD);
            inside += count(&m, 140, 156, |k| k == AIR);
            outside += count(&m, 100, 140, |k| k == AIR) + count(&m, 156, 162, |k| k == AIR);
        }
        eprintln!("ice caves: {inside} air in the ice");
        assert!(inside > 300);
        assert_eq!(outside, 0);
    }

    /// Lush caves have moss floors and glow berries hanging from roofs, never to the floor.
    #[test]
    fn lush_caves_have_moss_and_glow_berries() {
        let mut col: Column = crate::tests::stone_column(200);
        col.cave_top = 190;
        col.cave.lush = 1.0;
        let cols = [col; 256];
        let (mut moss, mut vines) = (0, 0);
        for c in 0..4 {
            let m = chunk_caves(c, 0, &cols, 3, Kinds::OLD);
            moss += count(&m, FLOOR_Y, 190, |k| k == MOSS);
            vines += count(&m, FLOOR_Y, 190, |k| (VINES..VINES + 4).contains(&k));
            for y in FLOOR_Y..190 {
                for i in 0..256 {
                    let (lx, lz) = (i % 16, i / 16);
                    if (VINES..VINES + 2).contains(&m.at(lx, y, lz)) {
                        assert_eq!(m.at(lx, y - 1, lz), AIR, "cave vines at {lx} {y} {lz} reach the floor");
                    }
                }
            }
        }
        eprintln!("lush: {moss} moss, {vines} vines");
        assert!(moss > 300 && vines > 30);
    }

    /// Worlds from 0.26: ravines (tall clefts), springs and glow lichen on walls, and the deep
    /// dark's sculk under high land; none of it in older worlds.
    #[test]
    fn new_worlds_have_ravines_springs_lichen_and_sculk() {
        let mut col: Column = crate::tests::stone_column(200);
        col.cave_top = 190;
        let cols = [col; 256];
        let new = Kinds { generation: 1, sea: 63 };
        let (mut tall, mut springs, mut lichen, mut sculk, mut old_extra) = (0usize, 0usize, 0usize, 0usize, 0usize);
        for c in 0..48 {
            // Chunks spread over a few kilometres, to meet ravines and the deep dark.
            let (cx, cz) = ((c % 8) * 23, (c / 8) * 29);
            let m = chunk_caves(cx, cz, &cols, 7, new);
            for i in 0..256 {
                let (lx, lz) = (i % 16, i / 16);
                let mut run = 0;
                for y in FLOOR_Y..190 {
                    let k = m.at(lx, y, lz);
                    run = if opens(k) { run + 1 } else { 0 };
                    tall += (run == 30) as usize;
                    springs += matches!(k, SPRING | LAVA_SPRING) as usize;
                    lichen += (LICHEN_WALL..LICHEN_WALL + 4).contains(&k) as usize;
                    sculk += (k == SCULK) as usize;
                }
            }
            let o = chunk_caves(cx, cz, &cols, 7, Kinds::OLD);
            old_extra += count(&o, FLOOR_Y, 190, |k| {
                matches!(k, SPRING | LAVA_SPRING | SCULK | FLOW) || (LICHEN_WALL..LICHEN_WALL + 4).contains(&k)
            });
        }
        eprintln!("columns open 30 blocks up {tall}, springs {springs}, wall lichen {lichen}, sculk {sculk}");
        assert!(tall > 20, "ravines: {tall}");
        assert!(springs > 0 && lichen > 100 && sculk > 100, "springs {springs}, lichen {lichen}, sculk {sculk}");
        assert_eq!(old_extra, 0);
    }

    /// By the coast caves under the sea's level are water up to it; the band round them is rock.
    #[test]
    fn caves_by_the_sea_are_flooded_with_a_band_of_rock_round_them() {
        let new = Kinds { generation: 1, sea: 63 };
        let mut col: Column = crate::tests::stone_column(80);
        col.cave_top = 74;
        let (mut wet, mut flooded, mut band) = (col, col, col);
        wet.flood = 1;
        band.flood = 2;
        flooded.flood = 1;
        let (mut water, mut dry_below, mut band_open) = (0usize, 0usize, 0usize);
        for c in 0..16 {
            let m = chunk_caves(c, 3, &[wet; 256], 7, new);
            water += count(&m, LAVA_Y + 1, 63, |k| k == WATER);
            dry_below += count(&m, LAVA_Y + 1, 63, |k| k == AIR);
            let b = chunk_caves(c, 3, &[band; 256], 7, new);
            band_open += count(&b, LAVA_Y + 1, 63, |k| k == AIR || k == WATER);
        }
        let _ = flooded;
        assert!(water > 1000, "{water} flooded");
        assert_eq!(dry_below, 0, "air below the sea's level by the coast");
        assert_eq!(band_open, 0, "the band is open below the sea's level");
    }
}
