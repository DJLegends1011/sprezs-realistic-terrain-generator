//! Growing one tree: a skeleton of branch segments with a thickness each, then voxels for the
//! mod's blocks (branches of 2–14 px, full logs for thicker trunks, foliage around the twigs).
//!
//! * Broadleaf trees grow by space colonisation (Runions, Lane & Prusinkiewicz 2007): points
//!   scattered through the crown's envelope attract the nearest branch tip, tips grow toward
//!   what attracts them, and points are used up as branches reach them. The result branches
//!   like a real tree because every twig competes for space.
//! * Conifers are built directly: a straight tapering trunk with whorls of branches, each
//!   shorter toward the top, drooping and turning up at the tips.
//!
//! Thickness follows the pipe model (da Vinci's rule): a branch is as thick as all the twigs
//! it carries put together, `r^2.5 = Σ r_child^2.5`, scaled so the trunk has its species'
//! diameter.

use std::collections::HashMap;

use crate::noise::splitmix;

use super::{diagonal_fits, TreeForm, TreeShape, Voxel, DIAGONALS, MAX_REACH};

/// A small deterministic random source for one tree.
pub(crate) struct Rng(u64);

impl Rng {
    pub fn new(seed: u64) -> Self {
        Self(splitmix(seed ^ 0x7EE5_0000_0000_0001))
    }

    pub fn next(&mut self) -> u64 {
        self.0 = splitmix(self.0);
        self.0
    }

    /// Uniform in [0, 1).
    pub fn f(&mut self) -> f32 {
        (self.next() >> 40) as f32 / (1u64 << 24) as f32
    }

    pub fn range(&mut self, a: f32, b: f32) -> f32 {
        a + (b - a) * self.f()
    }

    /// Uniform in [-1, 1].
    fn sym(&mut self) -> f32 {
        2.0 * self.f() - 1.0
    }
}

type V3 = [f32; 3];

/// Smooth value noise in [0, 1] over 3D, one value per unit lattice point.
fn clump_noise(p: V3, seed: u64) -> f32 {
    let at = |x: i64, y: i64, z: i64| -> f32 {
        let h = splitmix(
            seed ^ (x as u64).wrapping_mul(0x9E37_79B9_7F4A_7C15)
                ^ (y as u64).wrapping_mul(0xC2B2_AE3D_27D4_EB4F)
                ^ (z as u64).wrapping_mul(0x1656_67B1_9E37_79F9),
        );
        (h >> 40) as f32 / (1u64 << 24) as f32
    };
    let (fx, fy, fz) = (p[0].floor(), p[1].floor(), p[2].floor());
    let s = |t: f32| t * t * (3.0 - 2.0 * t);
    let (tx, ty, tz) = (s(p[0] - fx), s(p[1] - fy), s(p[2] - fz));
    let (x, y, z) = (fx as i64, fy as i64, fz as i64);
    let lerp = |a: f32, b: f32, t: f32| a + (b - a) * t;
    let plane =
        |y: i64| lerp(lerp(at(x, y, z), at(x + 1, y, z), tx), lerp(at(x, y, z + 1), at(x + 1, y, z + 1), tx), tz);
    lerp(plane(y), plane(y + 1), ty)
}

fn add(a: V3, b: V3) -> V3 {
    [a[0] + b[0], a[1] + b[1], a[2] + b[2]]
}
fn sub(a: V3, b: V3) -> V3 {
    [a[0] - b[0], a[1] - b[1], a[2] - b[2]]
}
fn scale(a: V3, k: f32) -> V3 {
    [a[0] * k, a[1] * k, a[2] * k]
}
fn len(a: V3) -> f32 {
    (a[0] * a[0] + a[1] * a[1] + a[2] * a[2]).sqrt()
}
fn norm(a: V3) -> V3 {
    let l = len(a).max(1e-6);
    scale(a, 1.0 / l)
}

/// One point of the skeleton. Children always come after their parent.
#[derive(Clone, Copy, Debug)]
struct Node {
    p: V3,
    parent: u32,
    /// Radius in blocks (metres at 1 m per block).
    radius: f32,
    /// Foliage grows around this node.
    leafy: bool,
    /// Its foliage is a flattened clump (conifer sprays) rather than a ball.
    flat: bool,
}

const ROOT: u32 = u32::MAX;

/// The voxels of one tree, with the base of the trunk at (0, 0, 0).
#[derive(Clone, Debug, Default)]
pub struct TreeModel {
    /// Its blocks, each with its (x, y, z) from the base of the trunk.
    pub voxels: Vec<([i16; 3], Voxel)>,
    /// Height of the highest voxel and the furthest any voxel reaches from the trunk.
    pub height: i32,
    /// How far its furthest voxel lies from the trunk's column, along x or z, in blocks.
    pub reach: i32,
    /// The tree in vanilla blocks, each way ([`super::VanillaTrees`]), made once it is asked for.
    pub vanilla: [std::sync::OnceLock<std::sync::Arc<Vec<([i16; 3], super::VBlock)>>>; 4],
}

impl TreeModel {
    /// This tree in vanilla blocks, `style`'s way (see `super::vanilla`).
    pub fn vanilla(&self, style: super::VanillaTrees) -> std::sync::Arc<Vec<([i16; 3], super::VBlock)>> {
        self.vanilla[style.index()].get_or_init(|| std::sync::Arc::new(super::vanilla::convert(self, style))).clone()
    }
}

/// Grows one tree of `form` and `shape`. `blocks_per_m` converts the shape's metres.
pub fn grow(form: TreeForm, shape: &TreeShape, blocks_per_m: f32, seed: u64) -> TreeModel {
    let mut rng = Rng::new(seed);
    // Foliage faces out from the trunk; a palm's from the top of its leaning trunk.
    let (nodes, foot, centre, fronds) = match form {
        TreeForm::Broadleaf => (broadleaf(shape, blocks_per_m, &mut rng), true, [0, 0], false),
        TreeForm::Conifer => (conifer(shape, blocks_per_m, &mut rng), true, [0, 0], false),
        TreeForm::Cactus => return saguaro(shape, blocks_per_m, &mut rng),
        TreeForm::Palm => {
            let (nodes, crown) = palm(shape, blocks_per_m, &mut rng);
            (nodes, true, crown, true)
        }
        // A mangrove stands on its roots, not on a trunk sunk into the ground.
        TreeForm::Mangrove => (mangrove(shape, blocks_per_m, &mut rng), false, [0, 0], false),
    };
    voxelise(&nodes, shape, blocks_per_m, &mut rng, foot, centre, fronds)
}

/// A saguaro: a ribbed column a block into the ground, and arms that grow out from it a block
/// (two on the tallest), turn and rise beside it, staggered up the trunk on different sides.
/// Young ones, under about 4 m, have none; old ones up to four. Blocks are the mod's
/// `saguaro`, trunk thick and arms thin, connected face to face.
fn saguaro(sh: &TreeShape, bpm: f32, rng: &mut Rng) -> TreeModel {
    const SIDES: [[i16; 2]; 4] = [[0, -1], [1, 0], [0, 1], [-1, 0]];
    let height = (sh.height_m * bpm * (1.0 + sh.height_var * rng.sym())).round().max(2.0) as i16;
    let mut cells: std::collections::BTreeMap<[i16; 3], (u8, bool)> = std::collections::BTreeMap::new();
    // Joins two face neighbours (conn bits: north, east, south, west, up, down).
    fn join(cells: &mut std::collections::BTreeMap<[i16; 3], (u8, bool)>, a: [i16; 3], b: [i16; 3]) {
        let d = [b[0] - a[0], b[1] - a[1], b[2] - a[2]];
        let (ab, ba) = match d {
            [0, 0, -1] => (0, 2),
            [1, 0, 0] => (1, 3),
            [0, 0, 1] => (2, 0),
            [-1, 0, 0] => (3, 1),
            [0, 1, 0] => (4, 5),
            _ => (5, 4),
        };
        cells.get_mut(&a).unwrap().0 |= 1 << ab;
        cells.get_mut(&b).unwrap().0 |= 1 << ba;
    }
    for y in -1..height {
        cells.insert([0, y, 0], (0, false));
        if y > -1 {
            join(&mut cells, [0, y - 1, 0], [0, y, 0]);
        }
    }
    let arms = if height < 4 { 0 } else { (((height - 3) as f32 * 0.45) * (0.4 + rng.f())).round().min(4.0) as usize };
    let first = rng.next() as usize;
    for k in 0..arms {
        let [dx, dz] = SIDES[(first + k) % 4];
        let y0 = ((height as f32 * rng.range(0.32, 0.62)).round() as i16).clamp(2, (height - 2).max(2));
        let out = if height >= 9 && rng.f() < 0.3 { 2 } else { 1 };
        let mut p = [0, y0, 0];
        for s in 1..=out {
            let q = [dx * s, y0, dz * s];
            cells.insert(q, (0, true));
            join(&mut cells, p, q);
            p = q;
        }
        // Arms rise most of the way to the top of the trunk, the odd one a little past it.
        let room = (height - 1 - y0).max(1) as f32;
        let rise = (room * rng.range(0.45, 1.05)).round().max(1.0) as i16;
        for y in y0 + 1..=y0 + rise {
            let q = [p[0], y, p[2]];
            cells.insert(q, (0, true));
            join(&mut cells, p, q);
            p = q;
        }
    }
    let reach = cells.keys().map(|p| p[0].abs().max(p[2].abs()) as i32).max().unwrap_or(0);
    let top = cells.keys().map(|p| p[1] as i32).max().unwrap_or(0);
    TreeModel {
        voxels: cells.into_iter().map(|(p, (conn, thin))| (p, Voxel::Cactus { conn, thin })).collect(),
        height: top,
        reach,
        vanilla: Default::default(),
    }
}

/// A palm: a bare trunk that leans out at its foot and curves back up (further the more
/// gnarled), barely tapering, and a crown of fronds that rise from the top, arch out and hang
/// (by Branch droop), foliage along all but their first stretch. *Crown width* sets the
/// fronds' length, *Leaf density* how many, *Reach for light* how far up they spread (a
/// round crown of fronds every way, or a spray that arches out and hangs).
fn palm(sh: &TreeShape, bpm: f32, rng: &mut Rng) -> (Vec<Node>, [i32; 2]) {
    use std::f32::consts::TAU;
    let h = (sh.height_m * bpm * (1.0 + sh.height_var * rng.sym()).max(0.3)).max(3.0);
    let tip = 0.03 * bpm;
    let trunk_r = (0.5 * sh.trunk_cm / 100.0 * bpm).max(tip);
    let az = rng.f() * TAU;
    let lean = sh.gnarl * 0.35 * h * (0.5 + 0.5 * rng.f());
    let mut nodes = vec![Node { p: [0.0, 0.0, 0.0], parent: ROOT, radius: trunk_r, leafy: false, flat: false }];
    let steps = h.ceil() as i32;
    for s in 1..=steps {
        let t = s as f32 / steps as f32;
        let off = lean * (1.0 - (1.0 - t) * (1.0 - t));
        let p = [az.cos() * off, t * h, az.sin() * off];
        nodes.push(Node {
            p,
            parent: (nodes.len() - 1) as u32,
            radius: (trunk_r * (1.0 - 0.25 * t)).max(tip),
            leafy: false,
            flat: false,
        });
    }
    let top = (nodes.len() - 1) as u32;
    let crown = nodes[top as usize].p;
    let count = (8.0 + 10.0 * sh.leaf_density).round() as u32;
    let len = (0.5 * sh.crown_width * h).max(1.5);
    let droop = sh.droop.to_radians();
    for f in 0..count {
        let az = (f as f32 + 0.4 * rng.sym()) * TAU / count as f32;
        // Young fronds stand up near the top; old ones arch out and hang.
        let rise = rng.range(-0.3, 1.1) * (0.5 + sh.upturn);
        let l = len * rng.range(0.75, 1.1);
        let n = (l * 1.2).ceil().max(2.0) as i32;
        let (mut p, mut parent) = (crown, top);
        for s in 1..=n {
            let u = s as f32 / n as f32;
            let elev = rise - (rise + droop) * 1.2 * u * u;
            let d = [az.cos() * elev.cos(), elev.sin(), az.sin() * elev.cos()];
            p = add(p, scale(d, l / n as f32));
            nodes.push(Node { p, parent, radius: tip, leafy: u > 0.12, flat: true });
            parent = (nodes.len() - 1) as u32;
        }
    }
    // The block the crown is in (nodes are shifted half a block in voxelise).
    (nodes, [(crown[0] + 0.5).floor() as i32, (crown[2] + 0.5).floor() as i32])
}

/// A mangrove: a rounded crown (grown as a broadleaf's) on a short trunk that starts where
/// its prop roots meet, a metre and a half above the deepest water it stands in. The roots are
/// branches like the rest of it: five to eight leave the trunk's lowest metre and a half and
/// arch out and down to a block into the ground (or the bed under the water) two to three and
/// a half metres away, half of them forking part way down into a thinner root that reaches
/// further; about half as thick as the trunk, thinning toward the ground.
fn mangrove(sh: &TreeShape, bpm: f32, rng: &mut Rng) -> Vec<Node> {
    use std::f32::consts::TAU;
    let lift = (sh.water_m.max(0.0) * bpm + 1.5 * bpm).round().max(2.0);
    let mut nodes: Vec<Node> =
        broadleaf(sh, bpm, rng).into_iter().map(|n| Node { p: [n.p[0], n.p[1] + lift, n.p[2]], ..n }).collect();
    // The trunk: the first nodes, each a block above the one before.
    let mut top = 0;
    while top + 1 < nodes.len()
        && nodes[top + 1].parent == top as u32
        && (nodes[top + 1].p[1] - nodes[top].p[1] - 1.0).abs() < 1e-3
    {
        top += 1;
    }
    let r0 = (0.5 * nodes[0].radius).clamp(0.07, 0.2);
    let count = 5 + (rng.f() * 4.0) as u32;
    let phase = rng.f() * TAU;
    for k in 0..count {
        let az = phase + (k as f32 + 0.35 * rng.sym()) * TAU / count as f32;
        let from = ((rng.f() * 1.5 * bpm).round() as usize).min(top);
        let reach = rng.range(2.0, 3.5) * bpm;
        let arch = root_arch(&mut nodes, from, az, reach, r0);
        if rng.f() < 0.5 {
            let mid = arch[arch.len() * 2 / 5];
            root_arch(&mut nodes, mid as usize, az + 0.6 * rng.sym(), reach * rng.range(0.5, 0.8), 0.7 * r0);
        }
    }
    nodes
}

/// Pushes a root arching from node `from` out along `az` and down to a block into the ground
/// `reach` away: out at once and down slowly at first, then steeply. Returns its nodes.
fn root_arch(nodes: &mut Vec<Node>, from: usize, az: f32, reach: f32, r: f32) -> Vec<u32> {
    use std::f32::consts::FRAC_PI_2;
    let p0 = nodes[from].p;
    let n = ((reach + p0[1] + 1.0) * 1.6).ceil().max(3.0) as i32;
    let mut parent = from as u32;
    let mut out = Vec::with_capacity(n as usize);
    for s in 1..=n {
        let t = s as f32 / n as f32;
        let o = reach * (t * FRAC_PI_2).sin();
        let y = p0[1] - (p0[1] + 1.0) * (1.0 - (t * FRAC_PI_2).cos());
        nodes.push(Node {
            p: [p0[0] + az.cos() * o, y, p0[2] + az.sin() * o],
            parent,
            radius: r * (1.0 - 0.35 * t),
            leafy: false,
            flat: false,
        });
        parent = (nodes.len() - 1) as u32;
        out.push(parent);
    }
    out
}

/// The crown's outline: its relative radius at relative height `t` in [0, 1] of the crown,
/// widest at `widest`. An egg shape: 0 is a cone standing on its base, 1 an umbrella.
fn profile(t: f32, widest: f32) -> f32 {
    let w = widest.clamp(0.02, 0.98);
    let u = if t < w { (w - t) / w } else { (t - w) / (1.0 - w) };
    // A little fuller than an ellipse: real crowns are round-shouldered.
    (1.0 - u * u).max(0.0).powf(0.35)
}

fn broadleaf(sh: &TreeShape, bpm: f32, rng: &mut Rng) -> Vec<Node> {
    let seed = rng.next();
    let h = sh.height_m * bpm * (1.0 + sh.height_var * rng.sym()).max(0.3);
    let y0 = (sh.crown_base * h).max(1.0);
    let r = (0.5 * sh.crown_width * h).max(1.0);
    // Trees lean a little and their crowns sit a little off centre.
    let lean = [rng.sym() * sh.gnarl * 0.08 * h, 0.0, rng.sym() * sh.gnarl * 0.08 * h];
    // Attraction points through the crown.
    let crown_h = (h - y0).max(1.0);
    let volume = std::f32::consts::PI * r * r * crown_h * 0.55;
    let want = (volume * 0.45).clamp(120.0, 3500.0) as usize;
    let mut pts: Vec<V3> = Vec::with_capacity(want);
    let mut tries = 0;
    while pts.len() < want && tries < want * 30 {
        tries += 1;
        let (x, y, z) = (rng.sym() * r, rng.range(y0, h), rng.sym() * r);
        let t = (y - y0) / crown_h;
        // Slightly ragged outline.
        if (x * x + z * z).sqrt() > r * profile(t, sh.widest) * (0.85 + 0.15 * rng.f()) {
            continue;
        }
        // Clumps: points thin out where a coarse noise is low, so branches gather into
        // separate masses with sky between them.
        // (Not at the very top, which the leader has to reach.)
        if sh.clumping > 0.0 && t < 0.8 {
            let n = clump_noise([x / (0.45 * r), y / (0.45 * r), z / (0.45 * r)], seed);
            let c = sh.clumping * 0.6;
            if rng.f() > ((n - c + 0.15) / 0.3).clamp(0.0, 1.0) {
                continue;
            }
        }
        pts.push([x + lean[0] * t, y, z + lean[2] * t]);
    }
    // The trunk, up to where the crown begins (a little into it).
    let mut nodes = vec![Node { p: [0.0, 0.0, 0.0], parent: ROOT, radius: 0.0, leafy: false, flat: false }];
    let trunk_top = (y0 * 0.85).max(1.0);
    let mut y = 0.0;
    while y + 1.0 <= trunk_top {
        y += 1.0;
        let t = y / trunk_top;
        let wobble = [rng.sym() * sh.gnarl * 0.25, 0.0, rng.sym() * sh.gnarl * 0.25];
        let prev = nodes[nodes.len() - 1].p;
        let p = [lean[0] * t * 0.3 + prev[0] * 0.7 + wobble[0], y, lean[2] * t * 0.3 + prev[2] * 0.7 + wobble[2]];
        nodes.push(Node { p, parent: (nodes.len() - 1) as u32, radius: 0.0, leafy: false, flat: false });
    }
    // Space colonisation.
    // Reach, kill distance and step scale with the crown, so small trees fill out too.
    let di = (r * 0.85).clamp(2.0, 14.0);
    let dk = (0.4 * r).clamp(0.9, 1.7);
    let step = (0.25 * r).clamp(0.5, 0.9);
    let up = (sh.upturn * 0.6).clamp(0.0, 1.0);
    let cell = di;
    let key = |p: V3| ((p[0] / cell).floor() as i32, (p[1] / cell).floor() as i32, (p[2] / cell).floor() as i32);
    let mut grid: HashMap<(i32, i32, i32), Vec<u32>> = HashMap::new();
    for (i, n) in nodes.iter().enumerate() {
        grid.entry(key(n.p)).or_default().push(i as u32);
    }
    for _ in 0..220 {
        if pts.is_empty() {
            break;
        }
        // Each point pulls on its nearest node within reach.
        let mut pull: HashMap<u32, V3> = HashMap::new();
        for p in &pts {
            let (cx, cy, cz) = key(*p);
            let mut best = (di * di, u32::MAX);
            for dz in -1..=1 {
                for dy in -1..=1 {
                    for dx in -1..=1 {
                        if let Some(list) = grid.get(&(cx + dx, cy + dy, cz + dz)) {
                            for &i in list {
                                let d = sub(*p, nodes[i as usize].p);
                                let dd = d[0] * d[0] + d[1] * d[1] + d[2] * d[2];
                                if dd < best.0 {
                                    best = (dd, i);
                                }
                            }
                        }
                    }
                }
            }
            if best.1 != u32::MAX {
                let d = norm(sub(*p, nodes[best.1 as usize].p));
                let e = pull.entry(best.1).or_insert([0.0; 3]);
                *e = add(*e, d);
            }
        }
        if pull.is_empty() {
            // The crown is out of reach: keep growing the leader upward.
            let top = nodes
                .iter()
                .enumerate()
                .filter(|(_, n)| n.p[1] < h)
                .max_by(|a, b| a.1.p[1].total_cmp(&b.1.p[1]))
                .map(|(i, _)| i);
            match top {
                Some(i) => {
                    let p = add(nodes[i].p, [rng.sym() * 0.15, step, rng.sym() * 0.15]);
                    grid.entry(key(p)).or_default().push(nodes.len() as u32);
                    nodes.push(Node { p, parent: i as u32, radius: 0.0, leafy: false, flat: false });
                    continue;
                }
                None => break,
            }
        }
        let mut grew = Vec::new();
        let mut keys: Vec<u32> = pull.keys().copied().collect();
        keys.sort_unstable();
        for i in keys {
            let mut d = norm(pull[&i]);
            d = norm(add(
                d,
                [rng.sym() * sh.gnarl * 0.35, up + rng.sym() * sh.gnarl * 0.2, rng.sym() * sh.gnarl * 0.35],
            ));
            let p = add(nodes[i as usize].p, scale(d, step));
            // Don't grow onto a node that is already there.
            let (cx, cy, cz) = key(p);
            let crowded = grid
                .get(&(cx, cy, cz))
                .is_some_and(|list| list.iter().any(|&j| len(sub(nodes[j as usize].p, p)) < 0.35));
            if crowded {
                continue;
            }
            let idx = nodes.len() as u32;
            nodes.push(Node { p, parent: i, radius: 0.0, leafy: false, flat: false });
            grid.entry(key(p)).or_default().push(idx);
            grew.push(p);
        }
        if grew.is_empty() {
            break;
        }
        pts.retain(|q| grew.iter().all(|g| len(sub(*q, *g)) > dk));
    }
    // The crown's top: if growth stopped short of the tree's height (the top points went to
    // side branches), the highest shoot carries on up.
    if let Some(mut top) = (0..nodes.len()).max_by(|&i, &j| nodes[i].p[1].total_cmp(&nodes[j].p[1])) {
        while nodes[top].p[1] < 0.92 * h - step {
            let p = add(nodes[top].p, [rng.sym() * 0.15, step, rng.sym() * 0.15]);
            nodes.push(Node { p, parent: top as u32, radius: 0.0, leafy: false, flat: false });
            top = nodes.len() - 1;
        }
    }
    // Thickness by the pipe model: a branch is as thick as the twigs it carries, radius
    // growing as a power of their number. The power is chosen so twigs are twig-thin and the
    // trunk is the species' (scaling a fixed power to the trunk instead left the twigs of
    // small trees, which carry few, too thick to hide in foliage).
    let n = nodes.len();
    let mut children = vec![0u32; n];
    for nd in &nodes[1..] {
        children[nd.parent as usize] += 1;
    }
    let tip = 0.03 * bpm; // twig radius: 3 cm
    let trunk_r = (0.5 * sh.trunk_cm / 100.0 * bpm).max(tip);
    // Twigs carried, and the distance out to the nearest twig tip. Parents come before their
    // children, so one backward pass sees every child first.
    let mut twigs = vec![0.0f32; n];
    let mut to_tip = vec![f32::INFINITY; n];
    for i in (0..n).rev() {
        if children[i] == 0 {
            twigs[i] = 1.0;
            to_tip[i] = 0.0;
        }
        if i > 0 {
            let p = nodes[i].parent as usize;
            twigs[p] += twigs[i];
            to_tip[p] = to_tip[p].min(to_tip[i] + len(sub(nodes[i].p, nodes[p].p)));
        }
    }
    let power = (trunk_r / tip).ln() / twigs[0].max(2.0).ln();
    // Leaves grow along the outer ends of the branches, the shell of the crown.
    let shell = 1.2 * sh.leaf_size * bpm;
    for (i, nd) in nodes.iter_mut().enumerate() {
        nd.radius = tip * twigs[i].powf(power);
        nd.leafy = to_tip[i] <= shell;
    }
    nodes
}

fn conifer(sh: &TreeShape, bpm: f32, rng: &mut Rng) -> Vec<Node> {
    let h = (sh.height_m * bpm * (1.0 + sh.height_var * rng.sym()).max(0.3)).max(3.0);
    let y0 = (sh.crown_base * h).max(0.5);
    let r = (0.5 * sh.crown_width * h).max(1.0);
    let trunk_r = 0.5 * sh.trunk_cm / 100.0 * bpm;
    let tip = 0.03 * bpm;
    let mut nodes = vec![Node { p: [0.0, 0.0, 0.0], parent: ROOT, radius: trunk_r, leafy: false, flat: false }];
    // Trunk: straight, tapering to a twig at the top.
    let lean = [rng.sym() * sh.gnarl * 0.03, 0.0, rng.sym() * sh.gnarl * 0.03];
    let mut trunk = vec![0u32];
    let mut y = 0.0;
    while y + 1.0 <= h {
        y += 1.0;
        let t = y / h;
        let p = [lean[0] * y + rng.sym() * sh.gnarl * 0.12, y, lean[2] * y + rng.sym() * sh.gnarl * 0.12];
        // Spruces and firs hold needles all the way in to the trunk.
        let spire = sh.widest < 0.25;
        let leafy = y >= h - 1.5 || (spire && y >= y0);
        nodes.push(Node {
            p,
            parent: *trunk.last().unwrap(),
            radius: (trunk_r * (1.0 - t).powf(0.9)).max(tip),
            leafy,
            flat: false,
        });
        trunk.push((nodes.len() - 1) as u32);
    }
    // Whorls.
    let whorl = (sh.whorl_m * bpm).max(0.4);
    let mut wy = y0 + rng.f() * whorl;
    let droop = sh.droop.to_radians();
    while wy < h - 0.6 {
        let t = ((wy - y0) / (h - y0)).clamp(0.0, 1.0);
        // Spruces and firs are cones; pines with a higher widest point round out.
        let spire = 1.0 - (sh.widest / 0.3).clamp(0.0, 1.0);
        let reach = r * (profile(t, sh.widest) * (1.0 - spire) + (1.0 - t).powf(0.85) * spire);
        let pine = spire < 0.5;
        let count = 3 + (rng.f() * 3.0) as u32;
        let phase = rng.f() * std::f32::consts::TAU;
        for b in 0..count {
            if rng.f() > 0.85 + 0.15 * (1.0 - sh.gnarl) {
                continue; // a gap in the whorl
            }
            let az = phase + (b as f32 + 0.35 * rng.sym()) * std::f32::consts::TAU / count as f32;
            let len_b = reach * rng.range(0.75, 1.15);
            if len_b < 0.4 {
                continue;
            }
            let base = trunk[(wy.round() as usize).min(trunk.len() - 1)];
            let mut parent = base;
            let mut p = nodes[base as usize].p;
            let steps = len_b.ceil().max(1.0) as i32;
            let r0 = (0.035 * bpm + 0.02 * len_b).min(trunk_r * 0.5).max(tip);
            for s in 1..=steps {
                let f = s as f32 / steps as f32;
                // Out and down, then turning up toward the tip.
                let fall = droop * (1.0 - f) - sh.upturn * 0.9 * f * f;
                let d = [az.cos() * fall.cos(), -fall.sin() + 0.06 * rng.sym(), az.sin() * fall.cos()];
                p = add(p, scale(norm(d), len_b / steps as f32));
                // Pines carry their needles in tufts toward the branch ends; spruces and firs
                // all along.
                let leafy = !pine || f > 0.45;
                nodes.push(Node { p, parent, radius: (r0 * (1.0 - 0.8 * f)).max(tip), leafy, flat: true });
                parent = (nodes.len() - 1) as u32;
            }
        }
        wy += whorl * rng.range(0.8, 1.25);
    }
    // Below the living crown, dead branches: thin bare stubs angled down, longer higher up.
    if sh.dead_branches > 0.0 {
        let mut dy = 1.5 * bpm + rng.f() * whorl;
        while dy < y0 - 0.4 {
            let t = dy / y0.max(0.1);
            for _ in 0..(1 + (rng.f() * 3.0) as u32) {
                if rng.f() > sh.dead_branches {
                    continue;
                }
                let az = rng.f() * std::f32::consts::TAU;
                let len_b = rng.range(0.5, 1.2 + 1.6 * t) * bpm;
                let fall = rng.range(0.15, 0.6);
                let base = trunk[(dy.round() as usize).min(trunk.len() - 1)];
                let mut p = nodes[base as usize].p;
                let mut parent = base;
                let steps = len_b.ceil().max(1.0) as i32;
                for s in 1..=steps {
                    let d = [az.cos() * fall.cos(), -fall.sin(), az.sin() * fall.cos()];
                    p = add(p, scale(d, len_b / steps as f32));
                    let f = s as f32 / steps as f32;
                    nodes.push(Node { p, parent, radius: (tip * (2.2 - 1.2 * f)).max(tip), leafy: false, flat: false });
                    parent = (nodes.len() - 1) as u32;
                }
            }
            dy += whorl * rng.range(0.8, 1.3);
        }
    }
    nodes
}

/// Turns a skeleton into voxels: branch voxels along every segment, face to face so they
/// connect, and foliage around the leafy nodes. With `foot` the trunk goes a block into the
/// ground; foliage faces out from the column `centre` (relative to the trunk's foot). With
/// `fronds` (palms) every block along a leafy twig is foliage, so fronds run unbroken.
fn voxelise(
    nodes: &[Node],
    sh: &TreeShape,
    bpm: f32,
    rng: &mut Rng,
    foot: bool,
    centre: [i32; 2],
    fronds: bool,
) -> TreeModel {
    // The trunk stands in the middle of its block, not on a corner where the slightest wobble
    // would step it from one column to the next.
    let shifted: Vec<Node> = nodes.iter().map(|n| Node { p: [n.p[0] + 0.5, n.p[1], n.p[2] + 0.5], ..*n }).collect();
    let nodes = &shifted[..];
    // Radii are in blocks: a block is 16 px.
    // (thickness in px, face connection bits, diagonal connection bits)
    let mut wood: HashMap<[i32; 3], (u8, u8, u16)> = HashMap::new();
    let px = |r: f32| -> u8 {
        // Diameter in pixels (16 per block), even, 2..16 (16 = a full log).
        let d = (2.0 * r * 16.0).round() as i32;
        ((d.clamp(2, 16) + 1) / 2 * 2) as u8
    };
    let cell = |p: V3| [p[0].floor() as i32, p[1].floor() as i32, p[2].floor() as i32];
    const DIRS: [[i32; 3]; 6] = [[0, 0, -1], [1, 0, 0], [0, 0, 1], [-1, 0, 0], [0, 1, 0], [0, -1, 0]];
    let bit = |d: [i32; 3]| DIRS.iter().position(|x| *x == d).map(|i| 1u8 << i).unwrap_or(0);
    let put = |v: [i32; 3], t: u8, wood: &mut HashMap<[i32; 3], (u8, u8, u16)>| {
        let e = wood.entry(v).or_insert((0, 0, 0));
        e.0 = e.0.max(t);
    };
    let link = |a: [i32; 3], b: [i32; 3], wood: &mut HashMap<[i32; 3], (u8, u8, u16)>| {
        let d = [b[0] - a[0], b[1] - a[1], b[2] - a[2]];
        if let Some(e) = wood.get_mut(&a) {
            e.1 |= bit(d);
        }
        if let Some(e) = wood.get_mut(&b) {
            e.1 |= bit([-d[0], -d[1], -d[2]]);
        }
    };
    // Diagonal links, between blocks sharing an edge: a branch at 45° is a chain of rods.
    // A block holds one half arm or one rod (two opposite halves), so a diagonal step that
    // would need more is taken as two face steps instead.
    let dbit = |d: [i32; 3]| DIAGONALS.iter().position(|x| *x == d).map(|i| 1u16 << i).unwrap_or(0);
    let dlink = |a: [i32; 3], b: [i32; 3], wood: &mut HashMap<[i32; 3], (u8, u8, u16)>| -> bool {
        let d = [b[0] - a[0], b[1] - a[1], b[2] - a[2]];
        let (ba, bb) = (dbit(d), dbit([-d[0], -d[1], -d[2]]));
        let fits = |v: &[i32; 3], bit: u16| diagonal_fits(wood.get(v).map_or(0, |e| e.2) | bit);
        if !fits(&a, ba) || !fits(&b, bb) {
            return false;
        }
        wood.entry(a).or_insert((0, 0, 0)).2 |= ba;
        wood.entry(b).or_insert((0, 0, 0)).2 |= bb;
        true
    };
    // The main stem: from the root, always on to the thickest child. Foliage never takes its
    // place, however thin it gets toward the top.
    let mut thickest = vec![u32::MAX; nodes.len()];
    for (i, nd) in nodes.iter().enumerate().skip(1) {
        let p = nd.parent as usize;
        if thickest[p] == u32::MAX || nodes[thickest[p] as usize].radius < nd.radius {
            thickest[p] = i as u32;
        }
    }
    let mut on_stem = vec![false; nodes.len()];
    let mut i = 0;
    on_stem[0] = true;
    while thickest[i] != u32::MAX {
        i = thickest[i] as usize;
        on_stem[i] = true;
    }
    let mut stem: HashMap<[i32; 3], ()> = HashMap::new();
    // The trunk goes a block into the ground so it never floats on a slope.
    if foot {
        put([0, -1, 0], px(nodes[0].radius), &mut wood);
        put([0, 0, 0], px(nodes[0].radius), &mut wood);
        link([0, -1, 0], [0, 0, 0], &mut wood);
        stem.insert([0, -1, 0], ());
        stem.insert([0, 0, 0], ());
    }
    let mut frond_cells: Vec<[i32; 3]> = Vec::new();
    for (k, nd) in nodes.iter().enumerate().skip(1) {
        let a = nodes[nd.parent as usize].p;
        let b = nd.p;
        let t = px(nd.radius);
        let mut cur = cell(a);
        put(cur, t, &mut wood);
        if fronds && nd.leafy {
            frond_cells.push(cur);
        }
        if on_stem[k] {
            stem.insert(cur, ());
        }
        // A segment near 45° in the plane of its two main axes runs diagonally in that plane;
        // face steps catch up on the third axis (so branches rising at an angle are smooth too).
        let d = sub(b, a);
        let mut order = [0usize, 1, 2];
        order.sort_by(|&i, &j| d[j].abs().total_cmp(&d[i].abs()));
        let [big, mid, small] = order;
        let _ = small;
        let diagonal = (d[mid].abs() >= 0.4 * d[big].abs() && d[big].abs() > 0.0).then_some((big, mid));
        let steps = (len(d) * 4.0).ceil().max(1.0) as i32;
        for s in 1..=steps {
            let q = add(a, scale(d, s as f32 / steps as f32));
            let target = cell(q);
            // Walk one axis at a time so neighbouring voxels share a face, or along the
            // diagonal when the segment runs that way.
            while cur != target {
                let mut next = cur;
                let diffs = [target[0] - cur[0], target[1] - cur[1], target[2] - cur[2]];
                if let Some((p, q)) = diagonal.filter(|&(p, q)| diffs[p] != 0 && diffs[q] != 0) {
                    next[p] += diffs[p].signum();
                    next[q] += diffs[q].signum();
                    put(next, t, &mut wood);
                    if fronds && nd.leafy {
                        frond_cells.push(next);
                    }
                    if dlink(cur, next, &mut wood) {
                        if on_stem[k] {
                            stem.insert(next, ());
                        }
                        cur = next;
                        continue;
                    }
                    // No room for another diagonal here: back to face steps.
                    next = cur;
                }
                let axis = (0..3).filter(|&k| diffs[k] != 0).max_by_key(|&k| diffs[k].abs()).unwrap();
                next[axis] += diffs[axis].signum();
                put(next, t, &mut wood);
                link(cur, next, &mut wood);
                if fronds && nd.leafy {
                    frond_cells.push(next);
                }
                if on_stem[k] {
                    stem.insert(next, ());
                }
                cur = next;
            }
        }
    }
    // A trunk over a block and a half thick (a giant's: redwoods) is a disc of logs around the
    // stem, as wide as the trunk at that height.
    for (k, nd) in nodes.iter().enumerate() {
        if !on_stem[k] || nd.radius <= 0.75 {
            continue;
        }
        let c = cell(nd.p);
        let ri = nd.radius.ceil() as i32;
        let ys: &[i32] = if k == 0 { &[-1, 0] } else { &[0] };
        for &dy in ys {
            for dz in -ri..=ri {
                for dx in -ri..=ri {
                    let v = [c[0] + dx, c[1] + dy, c[2] + dz];
                    let (ox, oz) = (v[0] as f32 + 0.5 - nd.p[0], v[2] as f32 + 0.5 - nd.p[2]);
                    if ox * ox + oz * oz <= nd.radius * nd.radius {
                        put(v, 16, &mut wood);
                        stem.insert(v, ());
                    }
                }
            }
        }
    }
    // Foliage: clumps around the leafy nodes. A twig inside a clump is hidden by it (a block
    // can't be both), so foliage takes its place; thicker wood stays.
    let twig = if nodes.iter().any(|n| n.flat) { 4 } else { 2 };
    let mut leaves: HashMap<[i32; 3], ()> = HashMap::new();
    let rad = (sh.leaf_size * bpm).max(0.6);
    for nd in nodes.iter().filter(|n| n.leafy) {
        let c = nd.p;
        // Needles hug a conifer's stem all the way up its crown: around the trunk a clump is
        // at least wide enough to reach the blocks beside it, or a narrow spruce is a bare pole.
        let on_stem = stem.contains_key(&cell(c));
        let r = (rad * rng.range(0.75, 1.15)).max(if on_stem { 1.45 } else { 0.0 });
        let ri = r.ceil() as i32;
        // Conifer sprays are flat, wider than tall, and wrap their branch, a little above it:
        // the spray models droop, and from above the needles should hide the arms.
        let (squash, sag) = if nd.flat { (1.4, -0.35) } else { (1.0, 0.0) };
        for dz in -ri..=ri {
            for dy in -ri..=ri {
                for dx in -ri..=ri {
                    let v = [c[0].floor() as i32 + dx, c[1].floor() as i32 + dy, c[2].floor() as i32 + dz];
                    let centre = [v[0] as f32 + 0.5, v[1] as f32 + 0.5, v[2] as f32 + 0.5];
                    let off = sub(centre, c);
                    let d = len([off[0], (off[1] + sag) * squash, off[2]]) / r;
                    if d > 1.0
                        || leaves.contains_key(&v)
                        || stem.contains_key(&v)
                        || wood.get(&v).is_some_and(|w| w.0 > twig)
                    {
                        continue;
                    }
                    // Solid in the middle of a clump, ragged at its edge.
                    let keep = if d < 0.5 {
                        0.9 + 0.1 * sh.leaf_density
                    } else {
                        sh.leaf_density * 1.25 * (1.0 - (d - 0.5) / 0.5)
                    };
                    if rng.f() < keep {
                        leaves.insert(v, ());
                        wood.remove(&v);
                    }
                }
            }
        }
    }
    // A palm's fronds: foliage all along them, over their twigs.
    for v in frond_cells {
        if !stem.contains_key(&v) && wood.get(&v).is_none_or(|w| w.0 <= twig) {
            wood.remove(&v);
            leaves.insert(v, ());
        }
    }
    // Steps from the wood through the foliage, as the game counts them for leaf decay.
    let mut distance: HashMap<[i32; 3], u8> = HashMap::with_capacity(leaves.len());
    let mut front: Vec<[i32; 3]> = wood.keys().copied().collect();
    for d in 1..7u8 {
        let mut next = Vec::new();
        for v in front {
            for s in DIRS {
                let n = [v[0] + s[0], v[1] + s[1], v[2] + s[2]];
                if leaves.contains_key(&n) && !distance.contains_key(&n) {
                    distance.insert(n, d);
                    next.push(n);
                }
            }
        }
        front = next;
    }
    // Crowns are clipped to the reach the exporter allows for.
    let inside = |v: &[i32; 3]| v[0].abs() <= MAX_REACH && v[2].abs() <= MAX_REACH;
    let mut voxels: Vec<([i16; 3], Voxel)> = Vec::with_capacity(wood.len() + leaves.len());
    for (v, (t, conn, diag)) in wood.iter().filter(|(v, _)| inside(v)) {
        let vox = if *t >= 16 { Voxel::Log } else { Voxel::Wood { thickness: *t, conn: *conn, diag: *diag } };
        voxels.push(([v[0] as i16, v[1] as i16, v[2] as i16], vox));
    }
    for v in leaves.keys().filter(|v| inside(v)) {
        let distance = distance.get(v).copied().unwrap_or(7);
        // Out from the trunk, the way a spray on a branch there would point; up over the trunk.
        let facing = match (v[0] - centre[0], v[2] - centre[1]) {
            (0, 0) => 4,
            (x, z) if x.abs() >= z.abs() => {
                if x > 0 {
                    1
                } else {
                    3
                }
            }
            (_, z) => {
                if z > 0 {
                    2
                } else {
                    0
                }
            }
        };
        voxels.push(([v[0] as i16, v[1] as i16, v[2] as i16], Voxel::Leaves { distance, facing }));
    }
    // Deterministic order, whatever the hash map did.
    voxels.sort_by_key(|(p, _)| (p[1], p[2], p[0]));
    let height = voxels.iter().map(|(p, _)| p[1] as i32).max().unwrap_or(0);
    let reach = voxels.iter().map(|(p, _)| (p[0] as i32).abs().max((p[2] as i32).abs())).max().unwrap_or(0);
    TreeModel { voxels, height, reach, vanilla: Default::default() }
}
