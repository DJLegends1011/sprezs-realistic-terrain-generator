//! Villages, laid out anew at every site on the ground as it is: a plaza on the most level spot
//! near the site, its landmark (a church) facing it; main roads out from the plaza, wandering
//! and following the ground (with steps where it climbs), lanes branching off them; houses and
//! the village's special buildings along both sides, their doors on the road; a harbour where
//! the sea is near, outliers (a windmill on the highest ground, a press at the edge), gardens
//! and groves round about, lamps and trees along the roads. Where the levelled ground steps by
//! more than a block, the step is walled in stone, as terraces are.
//!
//! [`cluster`] lays out the simpler places: huts round a centre, paths to it, no roads.

use std::collections::HashSet;

use serde_json::Value;
use terrain_core::{Continent, Settings};

use super::plan::{base_cells, Local, Site, DRY, NO_CAVES, NO_PLANTS, NO_TREES};
use super::{step, turn_xz, Kind, Library, Piece, Rng, Weighted, NORTH, SOUTH};
use crate::blocks::State;

/// Some of a style's buildings: which templates, how many of them, and (for outliers) where.
#[derive(Clone, Debug, Default)]
pub struct Pick {
    /// The templates one is picked from each time (indices into the library's).
    pub t: Vec<usize>,
    /// How many: a number drawn from the first to the second, inclusive.
    pub n: [u32; 2],
    /// Where an outlier goes: "high" (the highest ground round the village), "road_end" (beside
    /// the end of a road), anything else at the village's edge. Read for outliers only.
    pub near: String,
}

/// What a village or a cluster is made of and how it is laid out. Templates are indices into
/// the library's; a pair is the lowest and the highest a number is drawn between (inclusive).
#[derive(Clone, Debug)]
pub struct Style {
    /// A village's radius (blocks): its roads end this far from the plaza's middle (main roads
    /// 6 farther), and its outliers and outskirts are set out by it.
    pub radius: [i32; 2],
    /// The plaza's sides, each drawn on its own and made odd (blocks).
    pub plaza: [i32; 2],
    /// The plaza's paving.
    pub paving: Weighted,
    /// The plaza's outermost row of paving; air for the same as the rest.
    pub border: State,
    /// What stands in the plaza's middle (a fountain, a well): one is picked. A cluster without
    /// a landmark has one of these at its centre.
    pub center: Vec<usize>,
    /// What stands in the plaza's four corners (a tree, a bench, a lamp).
    pub corner: Vec<usize>,
    /// The landmark (a church): one is picked. A village's stands on one side of its plaza,
    /// its door to it; a cluster's is its centre.
    pub landmark: Vec<usize>,
    /// The special buildings (an inn, a bakery): along a village's roads, those nearest the
    /// plaza first; in a cluster, among its huts.
    pub specials: Vec<Pick>,
    /// The houses (a cluster's huts), dealt from a shuffled bag: every one comes up before any
    /// comes up again.
    pub houses: Vec<usize>,
    /// How many houses are wanted. Where fewer than half the lowest fit, the site is given up.
    pub house_n: [u32; 2],
    /// How many main roads leave the plaza.
    pub main: [u32; 2],
    /// How long a main road may run (blocks).
    pub length: [i32; 2],
    /// A main road's width (blocks).
    pub width: i32,
    /// How many lanes branch off the main roads.
    pub lanes: [u32; 2],
    /// How long a lane may run (blocks).
    pub lane_length: [i32; 2],
    /// A lane's width (blocks).
    pub lane_width: i32,
    /// What main roads are surfaced with.
    pub surface: Weighted,
    /// What lanes and doorsteps are surfaced with.
    pub lane_surface: Weighted,
    /// The stairs of steps, by facing (north, east, south, west).
    pub steps: Option<[State; 4]>,
    /// How far a road's height may part from the ground under it (blocks): it ends where it
    /// would be more.
    pub max_climb: i32,
    /// The street lamp, if the roads have lamps.
    pub lamp: Option<usize>,
    /// How far apart the lamps stand along a road (blocks; 4 at least).
    pub lamp_every: i32,
    /// A bench for the streets, if the style names one. No layout places it.
    pub bench: Option<usize>,
    /// The trees along the main roads: one is picked each time.
    pub trees: Vec<usize>,
    /// How far apart the trees stand along a main road (blocks; 6 at least).
    pub tree_every: i32,
    /// What terrace walls are built of: the faces where a village's levelled ground and the
    /// ground beside it stand two or more blocks apart.
    pub wall: Weighted,
    /// A block to cap the terrace walls with, if the style names one. No layout lays it.
    pub cap: Option<State>,
    /// What stands round about (gardens, groves, single trees): templates and their weights.
    pub outskirts: Vec<(usize, f32)>,
    /// How many of them.
    pub outskirts_n: [u32; 2],
    /// How far beyond a village's radius, or a cluster's ring, they may stand (blocks).
    pub reach: i32,
    /// Buildings that stand apart from a village (a windmill on high ground, a shrine at a
    /// road's end).
    pub outliers: Vec<Pick>,
    /// The harbour's quay, for a village with the sea near: one of its templates is picked (how
    /// many it says isn't read).
    pub harbour: Option<Pick>,
    /// What stands beside the lane up from the quay (a fish store): each once, where it fits.
    pub harbour_with: Vec<usize>,
    /// How far from the plaza's middle the sea may be for a village to have a harbour (blocks).
    pub harbour_reach: i32,
    /// Its animals: an entity's id, and the fewest and the most of it. A village's stand on its
    /// roads, a cluster's near its centre.
    pub animals: Vec<(String, u32, u32)>,
    /// Cluster layouts: huts round the centre at this distance.
    pub ring: [i32; 2],
    /// What a cluster's paths, from its huts' doors to its centre, are surfaced with; none for
    /// no paths.
    pub path: Weighted,
}

fn range2(v: &Value, d: [i32; 2]) -> [i32; 2] {
    match v.as_array() {
        Some(a) if a.len() == 2 => {
            [a[0].as_i64().unwrap_or(d[0] as i64) as i32, a[1].as_i64().unwrap_or(d[1] as i64) as i32]
        }
        _ => v.as_i64().map_or(d, |x| [x as i32, x as i32]),
    }
}

fn urange2(v: &Value, d: [u32; 2]) -> [u32; 2] {
    let r = range2(v, [d[0] as i32, d[1] as i32]);
    [r[0].max(0) as u32, r[1].max(0) as u32]
}

/// The templates named by `v` (a name or a list of names), each looked up with `find`; a name it
/// doesn't find is left out.
fn names(v: &Value, find: &dyn Fn(&str) -> Option<usize>) -> Vec<usize> {
    match v {
        Value::String(s) => find(s).into_iter().collect(),
        Value::Array(a) => a.iter().filter_map(|x| x.as_str().and_then(find)).collect(),
        _ => Vec::new(),
    }
}

fn pick(v: &Value, find: &dyn Fn(&str) -> Option<usize>) -> Pick {
    Pick { t: names(&v["t"], find), n: urange2(&v["n"], [1, 1]), near: v["near"].as_str().unwrap_or("").to_string() }
}

impl Style {
    /// Reads a kind's style from its JSON in the library, looking its templates and blocks up in
    /// `lib`: a template the library doesn't have is left out, a block it doesn't have counts as
    /// air. What the JSON leaves out takes a default.
    pub fn parse(v: &Value, lib: &Library) -> Style {
        Style::parse_with(v, lib, &|name| lib.template(name))
    }

    /// Reads a style as [`parse`](Self::parse) does, but looks its templates up with `find`
    /// (the template a world of some generation uses for a name, or none to leave it out).
    pub fn parse_with(v: &Value, lib: &Library, find: &dyn Fn(&str) -> Option<usize>) -> Style {
        let r = &v["roads"];
        let st = &v["street"];
        let p = &v["plaza"];
        let steps = r["steps"].as_str().map(|s| {
            let f = |face: &str| lib.named(&format!("{s}[facing={face},half=bottom,shape=straight,waterlogged=false]"));
            [f("north"), f("east"), f("south"), f("west")]
        });
        Style {
            radius: range2(&v["radius"], [40, 56]),
            plaza: range2(&p["size"], [11, 15]),
            paving: Weighted::parse(&p["paving"], lib),
            border: p["border"].as_str().map_or(State::AIR, |s| lib.named(s)),
            center: names(&p["center"], find),
            corner: names(&p["corner"], find),
            landmark: names(&v["landmark"], find),
            specials: v["specials"].as_array().map_or(Vec::new(), |a| a.iter().map(|x| pick(x, find)).collect()),
            houses: names(&v["houses"]["t"], find),
            house_n: urange2(&v["houses"]["n"], [10, 20]),
            main: urange2(&r["main"], [3, 4]),
            length: range2(&r["length"], [24, 44]),
            width: r["width"].as_i64().unwrap_or(3) as i32,
            lanes: urange2(&r["lanes"], [2, 5]),
            lane_length: range2(&r["lane_length"], [10, 20]),
            lane_width: r["lane_width"].as_i64().unwrap_or(2) as i32,
            surface: Weighted::parse(&r["surface"], lib),
            lane_surface: Weighted::parse(&r["lane_surface"], lib),
            steps,
            max_climb: r["max_climb"].as_i64().unwrap_or(5) as i32,
            lamp: st["lamp"].as_str().and_then(|s| find(s)),
            lamp_every: st["every"].as_i64().unwrap_or(10) as i32,
            bench: st["bench"].as_str().and_then(|s| find(s)),
            trees: names(&st["trees"], find),
            tree_every: st["tree_every"].as_i64().unwrap_or(14) as i32,
            wall: Weighted::parse(&v["edge"]["wall"], lib),
            cap: v["edge"]["cap"].as_str().map(|s| lib.named(s)),
            outskirts: v["outskirts"]["t"].as_array().map_or(Vec::new(), |a| {
                a.iter()
                    .filter_map(|x| {
                        x.as_array().and_then(|p| {
                            p[0].as_str()
                                .and_then(|s| find(s))
                                .map(|t| (t, p.get(1).and_then(|w| w.as_f64()).unwrap_or(1.0) as f32))
                        })
                    })
                    .collect()
            }),
            outskirts_n: urange2(&v["outskirts"]["n"], [0, 0]),
            reach: v["outskirts"]["reach"].as_i64().unwrap_or(16) as i32,
            outliers: v["outliers"].as_array().map_or(Vec::new(), |a| a.iter().map(|x| pick(x, find)).collect()),
            harbour: v.get("harbour").filter(|h| h.is_object()).map(|h| pick(h, find)),
            harbour_with: names(&v["harbour"]["with"], find),
            harbour_reach: v["harbour"]["reach"].as_i64().unwrap_or(60) as i32,
            animals: v["animals"].as_array().map_or(Vec::new(), |a| {
                a.iter()
                    .filter_map(|x| {
                        x.as_array().map(|p| {
                            (
                                p[0].as_str().unwrap_or("").to_string(),
                                p.get(1).and_then(|n| n.as_u64()).unwrap_or(0) as u32,
                                p.get(2).and_then(|n| n.as_u64()).unwrap_or(0) as u32,
                            )
                        })
                    })
                    .collect()
            }),
            ring: range2(&v["ring"], [10, 22]),
            path: Weighted::parse(&v["path"], lib),
        }
    }
}

const FREE: u8 = 0;
const PLAZA: u8 = 1;
const ROAD: u8 = 2;
const BUILT: u8 = 4;
const MARGIN: u8 = 5;
const DECOR: u8 = 6;
const DOOR: u8 = 7;

struct Road {
    pts: Vec<(f32, f32)>,
    dirs: Vec<f32>,
    h: Vec<i32>,
    width: i32,
    main: bool,
}

/// The working state of a layout over its window of ground.
struct Plan<'a> {
    lib: &'a Library,
    style: &'a Style,
    l: Local,
    occ: Vec<u8>,
    /// The levelled ground's height (first air) where it is levelled, else i32::MIN.
    h: Vec<i32>,
    /// Road cells' surface: 1 main road, 2 lane, 3 plaza, 4 doorstep.
    surf: Vec<u8>,
    site: Site,
    roads: Vec<Road>,
    center: (i32, i32),
    radius: i32,
    used: Vec<usize>,
}

impl<'a> Plan<'a> {
    fn k(&self, x: i32, z: i32) -> Option<usize> {
        self.l.inside(x, z).then(|| ((z - self.l.z0) * self.l.w + (x - self.l.x0)) as usize)
    }

    fn occ(&self, x: i32, z: i32) -> u8 {
        self.k(x, z).map_or(255, |k| self.occ[k])
    }

    fn height(&self, x: i32, z: i32) -> i32 {
        match self.k(x, z) {
            Some(k) if self.h[k] != i32::MIN => self.h[k],
            _ => self.l.ground(x, z),
        }
    }

    fn set(&mut self, x: i32, z: i32, occ: u8, h: i32) {
        if let Some(k) = self.k(x, z) {
            self.occ[k] = occ;
            self.h[k] = h;
        }
    }

    /// Places template `ti` turned `rot` with its local origin at (ox, oz), its feet at y: marks
    /// its base built, a block round it margin, levels both.
    fn put(&mut self, ti: usize, rot: u8, ox: i32, oz: i32, y: i32) {
        let t = &self.lib.templates[ti];
        let base = base_cells(t, rot, ox, oz);
        for &(x, z) in &base {
            self.set(x, z, BUILT, y);
        }
        for &(x, z) in &base {
            for (dx, dz) in [(1, 0), (-1, 0), (0, 1), (0, -1), (1, 1), (1, -1), (-1, 1), (-1, -1)] {
                let (nx, nz) = (x + dx, z + dz);
                if self.occ(nx, nz) == FREE {
                    self.set(nx, nz, MARGIN, y);
                }
            }
        }
        self.site.pieces.push(Piece { t: ti as u16, rot, at: [ox, y, oz] });
        self.used.push(ti);
    }

    /// Whether template `ti` turned `rot` at (ox, oz) with its feet at y fits: its base on free,
    /// dry ground within `climb` of y, inside the window.
    fn fits(&self, ti: usize, rot: u8, ox: i32, oz: i32, y: i32, climb: i32) -> bool {
        self.fits_by(ti, rot, ox, oz, y, climb, false)
    }

    /// As `fits`; `plaza`: it may stand against the plaza (a landmark facing it).
    #[allow(clippy::too_many_arguments)]
    fn fits_by(&self, ti: usize, rot: u8, ox: i32, oz: i32, y: i32, climb: i32, plaza: bool) -> bool {
        let t = &self.lib.templates[ti];
        let base = base_cells(t, rot, ox, oz);
        if base.is_empty() {
            return false;
        }
        for &(x, z) in &base {
            if self.occ(x, z) != FREE || self.l.wet(x, z) || (self.l.ground(x, z) - y).abs() > climb {
                return false;
            }
            if (((x - self.center.0).pow(2) + (z - self.center.1).pow(2)) as f32).sqrt()
                > (self.radius + self.style.reach + 30) as f32
            {
                return false;
            }
        }
        // Its margin may touch roads and other margins, not buildings or the plaza.
        for &(x, z) in &base {
            for (dx, dz) in [(1, 0), (-1, 0), (0, 1), (0, -1)] {
                let o = self.occ(x + dx, z + dz);
                if o == BUILT || (o == PLAZA && !plaza) || o == 255 {
                    return false;
                }
            }
        }
        true
    }

    /// Puts template `ti` with its door's outside cell at (dx, dz) facing `f` (out of the
    /// door), its feet at y, if it fits.
    fn put_by_door(&mut self, ti: usize, door: (i32, i32), f: u8, y: i32, climb: i32) -> bool {
        let t = &self.lib.templates[ti];
        let Some(a) = t.anchor("door") else { return false };
        let af = if a.facing > 3 { SOUTH } else { a.facing };
        let rot = (f + 4 - af) & 3;
        let (ax, az) = turn_xz(a.pos[0], a.pos[2], rot);
        let (ox, oz) = (door.0 - ax, door.1 - az);
        let yy = y - a.pos[1];
        if self.occ(door.0, door.1) == BUILT {
            return false;
        }
        if !self.fits(ti, rot, ox, oz, yy, climb) {
            return false;
        }
        self.put(ti, rot, ox, oz, yy);
        if let Some(k) = self.k(door.0, door.1) {
            if self.occ[k] != ROAD && self.occ[k] != PLAZA {
                self.occ[k] = DOOR;
                self.h[k] = y;
                self.surf[k] = 4;
            }
        }
        true
    }
}

fn snap(dx: f32, dz: f32) -> u8 {
    if dx.abs() >= dz.abs() {
        if dx > 0.0 {
            1
        } else {
            3
        }
    } else if dz > 0.0 {
        2
    } else {
        0
    }
}

/// A village at (x, z), if the ground there takes one.
#[allow(clippy::too_many_arguments)]
pub fn layout(
    lib: &Library,
    ki: usize,
    kind: &Kind,
    c: &Continent,
    s: &Settings,
    sea: f32,
    at: [i32; 2],
    rng: &mut Rng,
) -> Option<Site> {
    let style = kind.style.as_ref()?;
    let radius = rng.range(style.radius[0], style.radius[1]);
    let half = radius + style.reach.max(style.harbour_reach) + 24;
    let l = Local::sample(c, s, sea, at[0] - half, at[1] - half, 2 * half, 2 * half);
    let n = (l.w * l.h) as usize;
    let mut p = Plan {
        lib,
        style,
        l,
        occ: vec![FREE; n],
        h: vec![i32::MIN; n],
        surf: vec![0; n],
        site: Site::new(ki, at, 0),
        roads: Vec::new(),
        center: (at[0], at[1]),
        radius,
        used: Vec::new(),
    };
    // The plaza: on the most level spot near the site.
    let pw = rng.range(style.plaza[0], style.plaza[1]) | 1;
    let pd = rng.range(style.plaza[0], style.plaza[1]) | 1;
    let mut best: Option<(i32, i32, i32, i32)> = None;
    for dz in (-14..=14).step_by(2) {
        for dx in (-14..=14).step_by(2) {
            let (cx, cz) = (at[0] + dx, at[1] + dz);
            let mut hs = Vec::new();
            let mut wet = false;
            for z in cz - pd / 2..=cz + pd / 2 {
                for x in cx - pw / 2..=cx + pw / 2 {
                    hs.push(p.l.ground(x, z));
                    wet |= p.l.wet(x, z);
                }
            }
            if wet {
                continue;
            }
            hs.sort();
            let range = hs[hs.len() - 1] - hs[0];
            let cost = range * 4 + dx.abs() + dz.abs();
            if best.is_none_or(|b| cost < b.0) {
                best = Some((cost, cx, cz, hs[hs.len() / 2]));
            }
        }
    }
    let (cost, cx, cz, yp) = best?;
    if cost > 4 * 7 + 28 {
        return None;
    }
    p.center = (cx, cz);
    p.site.center = [cx, cz];
    p.site.y = yp;
    let (px0, pz0, px1, pz1) = (cx - pw / 2, cz - pd / 2, cx + pw / 2, cz + pd / 2);
    for z in pz0..=pz1 {
        for x in px0..=px1 {
            p.set(x, z, PLAZA, yp);
            if let Some(k) = p.k(x, z) {
                p.surf[k] = 3;
            }
        }
    }
    // The landmark, on one side of the plaza, facing it.
    let mut sides: Vec<u8> = vec![0, 1, 2, 3];
    for i in (1..4).rev() {
        let j = rng.range(0, i as i32) as usize;
        sides.swap(i, j);
    }
    let mut landmark_side = None;
    if let Some(&ti) = rng.pick(&style.landmark) {
        for &side in &sides {
            let (sx, sz) = step(side);
            // The cell on the plaza's edge at that side's middle; the door faces back into the plaza.
            let (ex, ez) = match side {
                NORTH => (cx + rng.range(-1, 1), pz0),
                1 => (px1, cz + rng.range(-1, 1)),
                SOUTH => (cx + rng.range(-1, 1), pz1),
                _ => (px0, cz + rng.range(-1, 1)),
            };
            let f = (side + 2) & 3;
            // The door's outside cell is the plaza's edge: allow it.
            let t = &lib.templates[ti];
            let Some(a) = t.anchor("door") else { break };
            let rot = (f + 4 - if a.facing > 3 { SOUTH } else { a.facing }) & 3;
            let (ax, az) = turn_xz(a.pos[0], a.pos[2], rot);
            let (ox, oz) = (ex - ax, ez - az);
            let _ = (sx, sz);
            if p.fits_by(ti, rot, ox, oz, yp, 6, true) {
                p.put(ti, rot, ox, oz, yp);
                landmark_side = Some(side);
                break;
            }
        }
    }
    // The plaza's centre piece and its corners.
    if let Some(&ti) = rng.pick(&style.center) {
        let t = &lib.templates[ti];
        let (mx, mz) = ((t.min[0] + t.x1()) / 2, (t.min[2] + t.z1()) / 2);
        for c_ in base_cells(t, 0, cx - mx, cz - mz) {
            p.set(c_.0, c_.1, FREE, yp);
        }
        p.site.pieces.push(Piece { t: ti as u16, rot: 0, at: [cx - mx, yp, cz - mz] });
        for c_ in base_cells(t, 0, cx - mx, cz - mz) {
            p.set(c_.0, c_.1, DECOR, yp);
        }
    }
    for (i, (x, z)) in
        [(px0 + 1, pz0 + 1), (px1 - 1, pz0 + 1), (px0 + 1, pz1 - 1), (px1 - 1, pz1 - 1)].into_iter().enumerate()
    {
        if let Some(&ti) = style.corner.get((i + rng.range(0, 3) as usize) % style.corner.len().max(1)) {
            let rot = [2u8, 2, 0, 0][i];
            if p.occ(x, z) == PLAZA {
                p.site.pieces.push(Piece { t: ti as u16, rot, at: [x, yp, z] });
                p.set(x, z, DECOR, yp);
            }
        }
    }
    // Main roads out from the other sides.
    let mains = rng.range(style.main[0] as i32, style.main[1] as i32) as usize;
    let mut starts: Vec<u8> = sides.iter().copied().filter(|s| Some(*s) != landmark_side).collect();
    while starts.len() < mains {
        let s_ = starts[rng.range(0, starts.len() as i32 - 1) as usize];
        starts.push(s_);
    }
    for (i, side) in starts.into_iter().take(mains).enumerate() {
        let (sx, sz) = step(side);
        let off = rng.range(-(pw.min(pd) / 2 - 2), pw.min(pd) / 2 - 2) as f32;
        let (x, z) = match side {
            NORTH => (cx as f32 + off, pz0 as f32 - 1.0),
            1 => (px1 as f32 + 1.0, cz as f32 + off),
            SOUTH => (cx as f32 + off, pz1 as f32 + 1.0),
            _ => (px0 as f32 - 1.0, cz as f32 + off),
        };
        let a = (sz as f32).atan2(sx as f32) + (rng.f() - 0.5) * 0.6;
        let len = rng.range(style.length[0], style.length[1]);
        if let Some(r) = walk(&mut p, (x, z), a, len, yp, style.width, true, rng, i as u32) {
            p.roads.push(r);
        }
    }
    // Lanes off the main roads.
    let lanes = rng.range(style.lanes[0] as i32, style.lanes[1] as i32);
    for li in 0..lanes {
        if p.roads.is_empty() {
            break;
        }
        let ri = rng.range(0, p.roads.iter().filter(|r| r.main).count() as i32 - 1).max(0) as usize;
        let (pts, dirs, hs, w) = {
            let r = &p.roads[ri.min(p.roads.len() - 1)];
            (r.pts.clone(), r.dirs.clone(), r.h.clone(), r.width)
        };
        if pts.len() < 12 {
            continue;
        }
        let k = rng.range(6, pts.len() as i32 - 4) as usize;
        let side = if rng.f() < 0.5 { 1.0 } else { -1.0 };
        let a = dirs[k] + side * std::f32::consts::FRAC_PI_2 + (rng.f() - 0.5) * 0.5;
        let start = (pts[k].0 + a.cos() * (w as f32 / 2.0 + 0.6), pts[k].1 + a.sin() * (w as f32 / 2.0 + 0.6));
        let len = rng.range(style.lane_length[0], style.lane_length[1]);
        if let Some(r) = walk(&mut p, start, a, len, hs[k], style.lane_width, false, rng, 100 + li as u32) {
            p.roads.push(r);
        }
    }
    // Frontage: the cells just off each road's edge, every other step, both sides.
    let mut slots: Vec<(i32, i32, u8, i32, bool)> = Vec::new();
    for r in &p.roads {
        for k in (1..r.pts.len()).step_by(2) {
            for side in [-1.0f32, 1.0] {
                let a = r.dirs[k];
                let (nx, nz) = (-a.sin() * side, a.cos() * side);
                let d = r.width as f32 / 2.0 + 0.9;
                let (x, z) = ((r.pts[k].0 + nx * d).round() as i32, (r.pts[k].1 + nz * d).round() as i32);
                let f = snap(-nx, -nz);
                slots.push((x, z, f, r.h[k], r.main && k < 16));
            }
        }
    }
    // The special buildings first, near the plaza; then houses.
    let mut near: Vec<usize> = (0..slots.len()).filter(|&i| slots[i].4).collect();
    let mut far: Vec<usize> = (0..slots.len()).filter(|&i| !slots[i].4).collect();
    shuffle(&mut near, rng);
    shuffle(&mut far, rng);
    let order: Vec<usize> = near.iter().chain(far.iter()).copied().collect();
    for sp in &style.specials {
        let want = rng.range(sp.n[0] as i32, sp.n[1] as i32);
        let mut got = 0;
        for &i in &order {
            if got >= want {
                break;
            }
            let Some(&ti) = rng.pick(&sp.t) else { break };
            let (x, z, f, y, _) = slots[i];
            if p.occ(x, z) != FREE && p.occ(x, z) != MARGIN {
                continue;
            }
            if p.put_by_door(ti, (x, z), f, y, 5) {
                got += 1;
            }
        }
    }
    let want = rng.range(style.house_n[0] as i32, style.house_n[1] as i32);
    let mut houses = 0;
    let mut bag: Vec<usize> = Vec::new();
    for &i in &order {
        if houses >= want {
            break;
        }
        let (x, z, f, y, _) = slots[i];
        if p.occ(x, z) != FREE && p.occ(x, z) != MARGIN {
            continue;
        }
        // Each house once before any twice.
        if bag.is_empty() {
            bag = style.houses.clone();
            shuffle(&mut bag, rng);
        }
        for tries in 0..4 {
            if bag.is_empty() {
                break;
            }
            let j = (tries * 7) % bag.len();
            let ti = bag[j];
            if p.put_by_door(ti, (x, z), f, y, 5) {
                bag.remove(j);
                houses += 1;
                break;
            }
        }
    }
    if houses < style.house_n[0] as i32 / 2 {
        return None;
    }
    // The harbour, where the sea is near.
    if let Some(h) = &style.harbour {
        harbour(&mut p, h, rng);
    }
    // Outliers.
    for o in &style.outliers {
        let want = rng.range(o.n[0] as i32, o.n[1] as i32);
        for _ in 0..want {
            let Some(&ti) = rng.pick(&o.t) else { break };
            outlier(&mut p, ti, &o.near, rng);
        }
    }
    // Lamps and trees along the roads, benches.
    street(&mut p, rng);
    // Outskirts: gardens, groves, single trees.
    let want = rng.range(style.outskirts_n[0] as i32, style.outskirts_n[1] as i32);
    let total: f32 = style.outskirts.iter().map(|o| o.1).sum();
    let mut placed = 0;
    for _ in 0..want * 8 {
        if placed >= want || total <= 0.0 {
            break;
        }
        let mut r = rng.f() * total;
        let mut ti = style.outskirts[0].0;
        for (t, w) in &style.outskirts {
            r -= w;
            if r <= 0.0 {
                ti = *t;
                break;
            }
        }
        let a = rng.f() * std::f32::consts::TAU;
        let d = p.radius as f32 * (0.55 + 0.45 * rng.f()) + rng.f() * style.reach as f32;
        let (x, z) = ((p.center.0 as f32 + a.cos() * d) as i32, (p.center.1 as f32 + a.sin() * d) as i32);
        let rot = rng.range(0, 3) as u8;
        let y = p.l.ground(x, z);
        if p.fits(ti, rot, x, z, y, 2) {
            p.put(ti, rot, x, z, y);
            placed += 1;
        }
    }
    // Animals in the lanes.
    for (id, lo, hi) in &style.animals {
        let n = rng.range(*lo as i32, *hi as i32);
        for _ in 0..n {
            if let Some(r) = p.roads.get(rng.range(0, p.roads.len() as i32 - 1).max(0) as usize) {
                if r.pts.is_empty() {
                    continue;
                }
                let k = rng.range(0, r.pts.len() as i32 - 1) as usize;
                let nbt = if id == "minecraft:cat" {
                    let v = ["tabby", "black", "red", "siamese", "british_shorthair", "calico", "white", "jellie"]
                        [rng.range(0, 7) as usize];
                    format!("{{PersistenceRequired:1b,variant:\"minecraft:{v}\"}}")
                } else {
                    "{PersistenceRequired:1b}".to_string()
                };
                p.site.entities.push(([r.pts[k].0.round(), r.h[k] as f32, r.pts[k].1.round()], id.clone(), nbt));
            }
        }
    }
    finish(&mut p);
    Some(p.site)
}

fn shuffle<T>(v: &mut [T], rng: &mut Rng) {
    for i in (1..v.len()).rev() {
        let j = rng.range(0, i as i32) as usize;
        v.swap(i, j);
    }
}

/// A road from `start` heading `a` (radians, x then z), up to `len` blocks, its height starting
/// at y and following the ground a block a step at most; stopped by water, buildings, the
/// village's edge, a climb beyond the style's, or (after leaving) another road it joins.
#[allow(clippy::too_many_arguments)]
fn walk(
    p: &mut Plan,
    start: (f32, f32),
    mut a: f32,
    len: i32,
    y: i32,
    width: i32,
    main: bool,
    rng: &mut Rng,
    salt: u32,
) -> Option<Road> {
    let mut pts = Vec::new();
    let mut dirs = Vec::new();
    let (mut x, mut z) = start;
    let mut turn = 0.0f32;
    let r_max = p.radius as f32 + if main { 6.0 } else { 0.0 };
    for k in 0..len {
        let (ix, iz) = (x.round() as i32, z.round() as i32);
        let o = p.occ(ix, iz);
        if o == 255 || p.l.wet(ix, iz) || o == BUILT || (k > 2 && (o == ROAD || o == PLAZA)) {
            if k > 2 && (o == ROAD || o == PLAZA) {
                pts.push((x, z));
                dirs.push(a);
            }
            break;
        }
        let d = (((ix - p.center.0).pow(2) + (iz - p.center.1).pow(2)) as f32).sqrt();
        if d > r_max {
            break;
        }
        pts.push((x, z));
        dirs.push(a);
        // Steer: a slow wander, and away from steep climbs.
        turn = turn * 0.8 + (rng.f() - 0.5) * 0.12;
        let ahead = |aa: f32| -> i32 {
            let (fx, fz) = (x + aa.cos() * 4.0, z + aa.sin() * 4.0);
            (p.l.ground(fx.round() as i32, fz.round() as i32) - p.l.ground(ix, iz)).abs()
        };
        let (cl, cr, cs) = (ahead(a - 0.35), ahead(a + 0.35), ahead(a));
        if cs > 2 {
            turn += if cl < cr { -0.12 } else { 0.12 };
        }
        a += turn;
        x += a.cos();
        z += a.sin();
    }
    if pts.len() < 6 {
        return None;
    }
    // Heights: the ground's, smoothed, a block a step at most from the start's.
    let raw: Vec<i32> = pts.iter().map(|&(x, z)| p.l.ground(x.round() as i32, z.round() as i32)).collect();
    let mut h = Vec::with_capacity(raw.len());
    let mut cur = y;
    let mut cut = raw.len();
    for k in 0..raw.len() {
        let lo = k.saturating_sub(3);
        let hi = (k + 3).min(raw.len() - 1);
        let avg = raw[lo..=hi].iter().sum::<i32>() as f32 / (hi - lo + 1) as f32;
        let target = avg.round() as i32;
        if k > 0 {
            cur += (target - cur).clamp(-1, 1);
        }
        if (cur - raw[k]).abs() > p.style.max_climb {
            cut = k;
            break;
        }
        h.push(cur);
    }
    pts.truncate(cut);
    dirs.truncate(cut);
    if pts.len() < 6 {
        return None;
    }
    let _ = salt;
    // Lay it: a brush of the road's width along it.
    let rad = width as f32 / 2.0;
    for (k, &(x, z)) in pts.iter().enumerate() {
        let r = rad.ceil() as i32;
        for dz in -r..=r {
            for dx in -r..=r {
                let (cx, cz) = ((x + dx as f32).round() as i32, (z + dz as f32).round() as i32);
                let ddx = cx as f32 - x;
                let ddz = cz as f32 - z;
                if ddx * ddx + ddz * ddz > rad * rad + 0.25 {
                    continue;
                }
                if let Some(i) = p.k(cx, cz) {
                    match p.occ[i] {
                        FREE | MARGIN | DOOR => {
                            p.occ[i] = ROAD;
                            p.h[i] = h[k];
                            p.surf[i] = if main { 1 } else { 2 };
                        }
                        _ => {}
                    }
                }
            }
        }
    }
    Some(Road { pts, dirs, h, width, main })
}

/// A harbour at the shore nearest the plaza, if the sea is within reach and the shore low.
fn harbour(p: &mut Plan, h: &Pick, rng: &mut Rng) {
    let Some(&ti) = rng.pick(&h.t) else { return };
    let reach = p.style.harbour_reach;
    let (cx, cz) = p.center;
    let mut best: Option<(i32, i32, i32)> = None;
    for z in cz - reach..=cz + reach {
        for x in cx - reach..=cx + reach {
            if p.l.inside(x, z) && p.l.sea_at(x, z) {
                let d = (x - cx).pow(2) + (z - cz).pow(2);
                if best.is_none_or(|b| d < b.0) {
                    best = Some((d, x, z));
                }
            }
        }
    }
    let Some((_, sx, sz)) = best else { return };
    let f = snap((sx - cx) as f32, (sz - cz) as f32);
    let (fx, fz) = step(f);
    // Back from the water to the last dry cell.
    let (mut lx, mut lz) = (sx, sz);
    for _ in 0..40 {
        if !p.l.wet(lx, lz) {
            break;
        }
        lx -= fx;
        lz -= fz;
    }
    if p.l.wet(lx, lz) {
        return;
    }
    let sea_y = p.l.sea as i32 + 1;
    let t = &p.lib.templates[ti];
    let rot = (f + 4 - SOUTH) & 3;
    // The quay's edge row (local z 4) over the first water; its door (local back) landward.
    let jx = (t.min[0] + t.x1()) / 2;
    let (ax, az) = turn_xz(jx, 3, rot);
    let (ox, oz) = (lx - ax, lz - az);
    // Its land part low enough to meet.
    let cells = base_cells(t, rot, ox, oz);
    for &(x, z) in &cells {
        if p.occ(x, z) != FREE && p.occ(x, z) != MARGIN || p.occ(x, z) == 255 {
            return;
        }
        if !p.l.wet(x, z) && (p.l.ground(x, z) - sea_y).abs() > 4 {
            return;
        }
    }
    for &(x, z) in &cells {
        if p.l.wet(x, z) {
            if let Some(k) = p.k(x, z) {
                p.occ[k] = BUILT;
            }
        } else {
            p.set(x, z, BUILT, sea_y);
        }
    }
    p.site.pieces.push(Piece { t: ti as u16, rot, at: [ox, sea_y, oz] });
    // A lane from its back up to the nearest road.
    let door = t.anchor("door").map(|a| a.pos).unwrap_or([jx, 0, -1]);
    let (dx, dz) = turn_xz(door[0], door[2], rot);
    let start = ((ox + dx) as f32, (oz + dz) as f32);
    let a = ((cz as f32 - start.1).atan2(cx as f32 - start.0)) + (rng.f() - 0.5) * 0.3;
    let width = p.style.lane_width;
    if let Some(r) = walk(p, start, a, reach + 20, sea_y, width, false, rng, 999) {
        // The fishermen's store beside the lane, near the quay.
        for &wi in &p.style.harbour_with.clone() {
            for k in (2..r.pts.len().min(14)).step_by(2) {
                let mut done = false;
                for side in [1.0f32, -1.0] {
                    let aa = r.dirs[k];
                    let (nx, nz) = (-aa.sin() * side, aa.cos() * side);
                    let dd = r.width as f32 / 2.0 + 0.9;
                    let (x, z) = ((r.pts[k].0 + nx * dd).round() as i32, (r.pts[k].1 + nz * dd).round() as i32);
                    if p.put_by_door(wi, (x, z), snap(-nx, -nz), r.h[k], 4) {
                        done = true;
                        break;
                    }
                }
                if done {
                    break;
                }
            }
        }
        p.roads.push(r);
    }
}

/// An outlier: on the highest ground round the village, at its edge, or at a road's end.
fn outlier(p: &mut Plan, ti: usize, near: &str, rng: &mut Rng) {
    let (cx, cz) = p.center;
    let r = p.radius;
    let mut cands: Vec<(i32, i32, i32)> = Vec::new();
    match near {
        "high" => {
            for _ in 0..80 {
                let a = rng.f() * std::f32::consts::TAU;
                let d = r as f32 * (0.6 + 0.6 * rng.f());
                let (x, z) = ((cx as f32 + a.cos() * d) as i32, (cz as f32 + a.sin() * d) as i32);
                if p.l.inside(x, z) {
                    cands.push((-p.l.ground(x, z), x, z));
                }
            }
            cands.sort();
        }
        "road_end" => {
            for rd in &p.roads {
                if let (Some(&(x, z)), Some(&a)) = (rd.pts.last(), rd.dirs.last()) {
                    let side = if rng.f() < 0.5 { 1.0 } else { -1.0 };
                    let (nx, nz) = (-a.sin() * side, a.cos() * side);
                    cands.push((0, (x + nx * 2.5).round() as i32, (z + nz * 2.5).round() as i32));
                }
            }
            shuffle(&mut cands, rng);
        }
        _ => {
            for _ in 0..60 {
                let a = rng.f() * std::f32::consts::TAU;
                let d = r as f32 * (0.85 + 0.35 * rng.f());
                cands.push((0, (cx as f32 + a.cos() * d) as i32, (cz as f32 + a.sin() * d) as i32));
            }
        }
    }
    let t = &p.lib.templates[ti];
    let (mx, mz) = ((t.min[0] + t.x1()) / 2, (t.min[2] + t.z1()) / 2);
    for (_, x, z) in cands.into_iter().take(40) {
        // Its door toward the village.
        let f = snap((cx - x) as f32, (cz - z) as f32);
        let rot = (f + 4 - SOUTH) & 3;
        let (rmx, rmz) = turn_xz(mx, mz, rot);
        let (ox, oz) = (x - rmx, z - rmz);
        let cells = base_cells(t, rot, ox, oz);
        if cells.is_empty() {
            continue;
        }
        let mut hs: Vec<i32> = cells.iter().map(|&(a, b)| p.l.ground(a, b)).collect();
        hs.sort();
        let y = hs[hs.len() / 2];
        if hs[hs.len() - 1] - hs[0] <= 5 && p.fits(ti, rot, ox, oz, y, 4) {
            p.put(ti, rot, ox, oz, y);
            return;
        }
    }
}

/// Lamps along the roads, trees between them.
fn street(p: &mut Plan, rng: &mut Rng) {
    let every = p.style.lamp_every.max(4) as usize;
    let tree_every = p.style.tree_every.max(6) as usize;
    let mut puts: Vec<(usize, i32, i32, i32)> = Vec::new();
    for (ri, r) in p.roads.iter().enumerate() {
        let side0 = if ri % 2 == 0 { 1.0f32 } else { -1.0 };
        for k in (every / 2..r.pts.len()).step_by(every) {
            let side = if (k / every) % 2 == 0 { side0 } else { -side0 };
            let a = r.dirs[k];
            let (nx, nz) = (-a.sin() * side, a.cos() * side);
            let d = r.width as f32 / 2.0 + 0.6;
            let (x, z) = ((r.pts[k].0 + nx * d).round() as i32, (r.pts[k].1 + nz * d).round() as i32);
            if let Some(ti) = p.style.lamp {
                puts.push((ti, x, z, r.h[k]));
            }
        }
        if r.main {
            for k in (tree_every / 2..r.pts.len()).step_by(tree_every) {
                let a = r.dirs[k];
                let side = if rng.f() < 0.5 { 1.0 } else { -1.0 };
                let (nx, nz) = (-a.sin() * side, a.cos() * side);
                let d = r.width as f32 / 2.0 + 1.6;
                let (x, z) = ((r.pts[k].0 + nx * d).round() as i32, (r.pts[k].1 + nz * d).round() as i32);
                if let Some(&ti) = rng.pick(&p.style.trees) {
                    puts.push((ti, x, z, r.h[k]));
                }
            }
        }
    }
    for (ti, x, z, y) in puts {
        if p.occ(x, z) == FREE && !p.l.wet(x, z) && (p.l.ground(x, z) - y).abs() <= 2 {
            p.site.pieces.push(Piece { t: ti as u16, rot: 0, at: [x, y, z] });
            p.set(x, z, DECOR, y);
        }
    }
}

/// Writes the plan into its site: the levelled ground, paving and steps, terrace walls.
fn finish(p: &mut Plan) {
    let lib = p.lib;
    let (x0, z0, w, hh) = (p.l.x0, p.l.z0, p.l.w, p.l.h);
    let style = p.style;
    let mut edited: HashSet<(i32, i32)> = HashSet::new();
    for z in z0..z0 + hh {
        for x in x0..x0 + w {
            let k = ((z - z0) * w + (x - x0)) as usize;
            if p.h[k] == i32::MIN {
                continue;
            }
            edited.insert((x, z));
            let flags = NO_TREES | NO_PLANTS | NO_CAVES | if p.l.wet(x, z) { DRY } else { 0 };
            p.site.set_ground(x, z, p.h[k] as f32, flags);
        }
    }
    // Terrace walls: where levelled ground meets ground two or more blocks off its height, the
    // higher column's face is walled.
    let mut walls: Vec<([i32; 3], State)> = Vec::new();
    for &(x, z) in &edited {
        let he = p.height(x, z);
        for (dx, dz) in [(1, 0), (-1, 0), (0, 1), (0, -1)] {
            let (nx, nz) = (x + dx, z + dz);
            if !p.l.inside(nx, nz) || p.l.wet(nx, nz) {
                continue;
            }
            let hn = p.height(nx, nz);
            let (hx, hz, lo, hi) = if he > hn { (x, z, hn, he) } else { (nx, nz, he, hn) };
            if hi - lo < 2 {
                continue;
            }
            for y in lo..hi {
                walls.push(([hx, y, hz], style.wall.at(hx, hz * 7 + y, 77)));
            }
            if !edited.contains(&(hx, hz)) {
                let nat = p.l.ground_f(hx, hz);
                p.site.flag(hx, hz, nat, NO_PLANTS | NO_TREES);
            }
        }
    }
    p.site.blocks.extend(walls);
    // Surfaces: the plaza's paving and border, the roads', doorsteps.
    let mut steps: Vec<([i32; 3], State)> = Vec::new();
    for &(x, z) in &edited {
        let k = ((z - z0) * w + (x - x0)) as usize;
        let y = p.h[k];
        let st = match p.surf[k] {
            1 => style.surface.at(x, z, 11),
            2 | 4 => style.lane_surface.at(x, z, 12),
            3 => {
                let edge = [(1, 0), (-1, 0), (0, 1), (0, -1)].iter().any(|&(dx, dz)| {
                    let o = p.occ(x + dx, z + dz);
                    o != PLAZA && o != DECOR
                });
                if edge && style.border != State::AIR {
                    style.border
                } else {
                    style.paving.at(x, z, 13)
                }
            }
            _ => continue,
        };
        p.site.blocks.push(([x, y - 1, z], st));
        // A step up to a road cell a block higher beside it.
        if let Some(stairs) = style.steps {
            if p.surf[k] == 1 || p.surf[k] == 2 {
                for (f, (dx, dz)) in [(0u8, (0, -1)), (1, (1, 0)), (2, (0, 1)), (3, (-1, 0))] {
                    let o = p.occ(x + dx, z + dz);
                    if (o == ROAD || o == PLAZA || o == DOOR) && p.height(x + dx, z + dz) == y + 1 {
                        steps.push(([x, y, z], stairs[f as usize]));
                        break;
                    }
                }
            }
        }
    }
    p.site.blocks.extend(steps);
    let _ = lib;
}

/// A cluster: a centre piece, huts round it at the style's distance (doors toward it), paths
/// from their doors to it, things round about.
#[allow(clippy::too_many_arguments)]
pub fn cluster(
    lib: &Library,
    ki: usize,
    kind: &Kind,
    c: &Continent,
    s: &Settings,
    sea: f32,
    at: [i32; 2],
    rng: &mut Rng,
) -> Option<Site> {
    let style = kind.style.as_ref()?;
    let ring = style.ring;
    // Round its ring of huts: their own size and the widest easing of their ground (24).
    let half = ring[1] + style.reach + 24 + 28;
    let l = Local::sample(c, s, sea, at[0] - half, at[1] - half, 2 * half, 2 * half);
    let n = (l.w * l.h) as usize;
    let mut p = Plan {
        lib,
        style,
        l,
        occ: vec![FREE; n],
        h: vec![i32::MIN; n],
        surf: vec![0; n],
        site: Site::new(ki, at, 0),
        roads: Vec::new(),
        center: (at[0], at[1]),
        radius: ring[1],
        used: Vec::new(),
    };
    if p.l.wet(at[0], at[1]) {
        return None;
    }
    let y0 = p.l.ground(at[0], at[1]);
    p.site.y = y0;
    // The centre.
    if let Some(&ti) = rng.pick(&style.landmark).or_else(|| rng.pick(&style.center)) {
        let t = &lib.templates[ti];
        let (mx, mz) = ((t.min[0] + t.x1()) / 2, (t.min[2] + t.z1()) / 2);
        let rot = rng.range(0, 3) as u8;
        let (rmx, rmz) = turn_xz(mx, mz, rot);
        let cells = base_cells(t, rot, at[0] - rmx, at[1] - rmz);
        let mut hs: Vec<i32> = cells.iter().map(|&(a, b)| p.l.ground(a, b)).collect();
        hs.sort();
        let y = hs.get(hs.len() / 2).copied().unwrap_or(y0);
        if hs.is_empty() || hs[hs.len() - 1] - hs[0] > 6 || !p.fits(ti, rot, at[0] - rmx, at[1] - rmz, y, 6) {
            return None;
        }
        p.put(ti, rot, at[0] - rmx, at[1] - rmz, y);
    }
    // Huts round it.
    let want = rng.range(style.house_n[0] as i32, style.house_n[1] as i32);
    let mut got = 0;
    let mut doors: Vec<(i32, i32, i32)> = Vec::new();
    let mut bag: Vec<usize> = Vec::new();
    for attempt in 0..want * 10 {
        if got >= want {
            break;
        }
        if bag.is_empty() {
            bag = style.houses.clone();
            shuffle(&mut bag, rng);
        }
        let Some(ti) = bag.pop() else { break };
        let a = rng.f() * std::f32::consts::TAU;
        let d = rng.range(ring[0], ring[1]) as f32 + (attempt / want.max(1)) as f32;
        let (x, z) = ((at[0] as f32 + a.cos() * d).round() as i32, (at[1] as f32 + a.sin() * d).round() as i32);
        let f = snap((at[0] - x) as f32, (at[1] - z) as f32);
        let y = p.l.ground(x, z);
        if p.put_by_door(ti, (x, z), f, y, 3) {
            doors.push((x, z, y));
            got += 1;
        }
    }
    // Specials as huts too.
    for sp in &style.specials {
        let n = rng.range(sp.n[0] as i32, sp.n[1] as i32);
        for _ in 0..n {
            let Some(&ti) = rng.pick(&sp.t) else { break };
            for _ in 0..20 {
                let a = rng.f() * std::f32::consts::TAU;
                let d = rng.range(ring[0], ring[1] + 6) as f32;
                let (x, z) = ((at[0] as f32 + a.cos() * d).round() as i32, (at[1] as f32 + a.sin() * d).round() as i32);
                let f = snap((at[0] - x) as f32, (at[1] - z) as f32);
                let y = p.l.ground(x, z);
                if p.put_by_door(ti, (x, z), f, y, 3) {
                    doors.push((x, z, y));
                    break;
                }
            }
        }
    }
    if got < (style.house_n[0] as i32 + 1) / 2 {
        return None;
    }
    // Paths from the doors toward the centre, on the ground as it lies.
    for &(dx, dz, _) in &doors {
        let len = (((dx - at[0]).pow(2) + (dz - at[1]).pow(2)) as f32).sqrt();
        let steps = len as i32;
        for i in 0..steps {
            let t_ = i as f32 / steps.max(1) as f32;
            let x = (dx as f32 + (at[0] - dx) as f32 * t_).round() as i32;
            let z = (dz as f32 + (at[1] - dz) as f32 * t_).round() as i32;
            let o = p.occ(x, z);
            if o == BUILT || o == 255 || p.l.wet(x, z) {
                if i > 2 {
                    break;
                }
                continue;
            }
            if style.path.items.is_empty() {
                break;
            }
            let y = p.l.ground(x, z);
            p.site.blocks.push(([x, y - 1, z], style.path.at(x, z, 21)));
            let nat = p.l.ground_f(x, z);
            p.site.flag(x, z, nat, NO_PLANTS | NO_TREES);
        }
    }
    // Things round about.
    let want = rng.range(style.outskirts_n[0] as i32, style.outskirts_n[1] as i32);
    let total: f32 = style.outskirts.iter().map(|o| o.1).sum();
    let mut placed = 0;
    for _ in 0..want * 8 {
        if placed >= want || total <= 0.0 {
            break;
        }
        let mut r = rng.f() * total;
        let mut ti = style.outskirts[0].0;
        for (t, w) in &style.outskirts {
            r -= w;
            if r <= 0.0 {
                ti = *t;
                break;
            }
        }
        let a = rng.f() * std::f32::consts::TAU;
        let d = rng.range(ring[0] / 2, ring[1] + style.reach) as f32;
        let (x, z) = ((at[0] as f32 + a.cos() * d) as i32, (at[1] as f32 + a.sin() * d) as i32);
        let rot = rng.range(0, 3) as u8;
        let y = p.l.ground(x, z);
        if p.fits(ti, rot, x, z, y, 2) {
            p.put(ti, rot, x, z, y);
            placed += 1;
        }
    }
    // Level each piece's own ground, easing back into the land (no terrace walls here).
    let pieces = p.site.pieces.clone();
    let local =
        std::mem::replace(&mut p.l, Local { x0: 0, z0: 0, w: 1, h: 1, top: vec![0.0], water: vec![f32::NAN], sea });
    for pc in &pieces {
        let t = &lib.templates[pc.t as usize];
        super::plan::level(&mut p.site, t, pc.rot, pc.at[0], pc.at[2], pc.at[1], &local, 4, "pad");
    }
    p.l = local;
    // A clearing round it, as a camp or a farm clears the land: no trees within its ring and a
    // few blocks beyond, its edge ragged.
    let r = ring[1] as f32 + 6.0;
    let ri = r as i32 + 3;
    for dz in -ri..=ri {
        for dx in -ri..=ri {
            let (x, z) = (at[0] + dx, at[1] + dz);
            let edge = r + 4.0 * (terrain_core::noise::hash01(x >> 2, z >> 2, 0x0c1e) - 0.5);
            if ((dx * dx + dz * dz) as f32).sqrt() <= edge && p.l.inside(x, z) {
                let nat = p.l.ground_f(x, z);
                p.site.flag(x, z, nat, NO_TREES);
            }
        }
    }
    for (id, lo, hi) in &style.animals {
        let n = rng.range(*lo as i32, *hi as i32);
        for _ in 0..n {
            let a = rng.f() * std::f32::consts::TAU;
            let d = rng.range(2, ring[0].max(3)) as f32;
            let (x, z) = ((at[0] as f32 + a.cos() * d).round(), (at[1] as f32 + a.sin() * d).round());
            let y = p.l.ground(x as i32, z as i32) as f32;
            p.site.entities.push(([x, y, z], id.clone(), "{PersistenceRequired:1b}".to_string()));
        }
    }
    Some(p.site)
}
