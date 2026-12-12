//! Structures: buildings and the places they make (a village, a lighthouse, a mine), from a
//! library of templates built in code (`structures/library.py`) and embedded here, planned at
//! sites on each continent ([`plan`]) and written into its tiles.
//!
//! A continent's structures are planned once, deterministically from its seed: each kind of
//! structure its recipe holds (by the recipe's name) is counted by the kind's rules and the
//! world's rates, its sites found by the ground they need, and laid out there: a single template
//! fitted to the ground, or a village of many ([`village`]). A planned site is plain data: the
//! ground it levels (per column), the blocks it lays loose (paving, steps, terrace walls) and its
//! templates' placements. A tile applies the ground before it plans its columns (so trees and
//! plants see it, and keep off it) and lays the blocks over everything else.
//!
//! Template cells hold indices into the library's palette of block states (0: void, the ground
//! and what grows there left as they are). Those states follow the exporter's own in the dense
//! state table ([`crate::blocks::State::structure`]).

pub mod plan;
pub mod village;

use std::collections::HashMap;
use std::io::Read;
use std::sync::OnceLock;

use serde_json::Value;

use crate::blocks::State;

const BYTES: &[u8] = include_bytes!("library.bin");

/// Facings, as numbers: north, east, south, west (a quarter turn clockwise adds one).
pub const NORTH: u8 = 0;
/// The facing toward +x: a quarter turn clockwise from north.
pub const EAST: u8 = 1;
/// The facing toward +z: a half turn from north.
pub const SOUTH: u8 = 2;
/// The facing toward -x: a quarter turn anticlockwise from north.
pub const WEST: u8 = 3;

/// A facing's number from its name as block states write it ("north", "east", "south", "west"),
/// if it is one.
pub fn facing_index(s: &str) -> Option<u8> {
    match s {
        "north" => Some(NORTH),
        "east" => Some(EAST),
        "south" => Some(SOUTH),
        "west" => Some(WEST),
        _ => None,
    }
}

/// The step one block toward a facing.
pub fn step(f: u8) -> (i32, i32) {
    match f & 3 {
        NORTH => (0, -1),
        EAST => (1, 0),
        SOUTH => (0, 1),
        _ => (-1, 0),
    }
}

/// (x, z) turned `r` quarter turns clockwise (seen from above) about the origin.
pub fn turn_xz(x: i32, z: i32, r: u8) -> (i32, i32) {
    match r & 3 {
        0 => (x, z),
        1 => (-z, x),
        2 => (-x, -z),
        _ => (z, -x),
    }
}

/// A named place in a template: its door, or a post somebody could stand at.
#[derive(Clone, Debug)]
pub struct Anchor {
    /// What the place is: "door" (the cell in front of its door, where a road or a path meets
    /// it), "npc" (an NPC's post), or a name of the template's own.
    pub name: String,
    /// Where it is (x, y, z), in the template's own coordinates.
    pub pos: [i32; 3],
    /// A facing (see [`NORTH`]), or 255.
    pub facing: u8,
    /// The role of the NPC whose post it is ("harbour_master", "monk"), if it is one's.
    pub role: Option<String>,
}

/// A template: a box of cells (0 void, else a palette index + 1) in its own coordinates, its door
/// to the south, the feet of its ground floor at y 0.
pub struct Template {
    /// What the library calls it ("med_house_3"): kinds and styles list their templates by it.
    pub name: String,
    /// The lowest corner of its box (x, y, z), in its own coordinates.
    pub min: [i32; 3],
    /// Its box's size in blocks (x, y, z).
    pub size: [i32; 3],
    /// Its cells from `min` up, y then z then x: 0 void, else a palette index + 1.
    pub cells: Vec<u16>,
    /// Block entity data (SNBT) at cells.
    pub marks: Vec<([i32; 3], String)>,
    /// Entities: where (a block's corner), their id, their SNBT.
    pub entities: Vec<([f32; 3], String, String)>,
    /// Its named places (several may share a name).
    pub anchors: Vec<Anchor>,
    /// Columns carried down to the ground (stilts, piles): their palette index.
    pub piles: Vec<([i32; 2], u16)>,
    /// What its lowest blocks stand on where the ground falls away under them.
    pub foundation: Option<u16>,
    /// Where the ground is levelled under it (none: under its base).
    pub pads: Vec<[i32; 4]>,
    /// The columns it stands on (solid at y -1 to 1).
    pub base: Vec<[i32; 2]>,
    /// The hill it is cut into: (x, z, h), the ground there to stand at least h high.
    pub hill: Vec<[i32; 3]>,
    /// Its earth: columns it leaves to the land (a lawn, a terrace's walk), (x, z, h), the
    /// ground there levelled to h (its first air).
    pub earth: Vec<[i32; 3]>,
    /// What sort of place its builder marked it: "home" (lit and furnished), "ruin", "open" (a
    /// camp, a shrine) or "work" (a mill). The builder's checks go by it; placing it doesn't.
    pub kind: String,
    /// The world generation it is used from (0: every world). Worlds of an older generation plan
    /// without it, so their continents still to be made come out as they always did.
    pub since: u32,
    /// The lowest cell with a block in each column (for foundations), by (x, z).
    lowest: HashMap<(i32, i32), i32>,
}

impl Template {
    /// Its cell at local (x, y, z): 0 outside it or where it is void.
    pub fn cell(&self, x: i32, y: i32, z: i32) -> u16 {
        let (lx, ly, lz) = (x - self.min[0], y - self.min[1], z - self.min[2]);
        if lx < 0 || ly < 0 || lz < 0 || lx >= self.size[0] || ly >= self.size[1] || lz >= self.size[2] {
            return 0;
        }
        self.cells[((ly * self.size[2] + lz) * self.size[0] + lx) as usize]
    }

    /// Its first anchor called `name`, if it has one.
    pub fn anchor(&self, name: &str) -> Option<&Anchor> {
        self.anchors.iter().find(|a| a.name == name)
    }

    /// The columns (local x, z) it has any block in.
    pub fn columns(&self) -> impl Iterator<Item = (i32, i32)> + '_ {
        self.lowest.keys().copied()
    }

    /// Its local box's corners in x and z.
    pub fn x1(&self) -> i32 {
        self.min[0] + self.size[0] - 1
    }

    /// The last z of its local box (inclusive), as [`x1`](Self::x1) is its last x.
    pub fn z1(&self) -> i32 {
        self.min[2] + self.size[2] - 1
    }

    /// The lowest y with a block (not air) in local column (x, z), if any.
    pub fn lowest(&self, x: i32, z: i32) -> Option<i32> {
        self.lowest.get(&(x, z)).copied()
    }
}

/// A kind of structure: what it is, which continents have it, how many, where, and how it is laid out.
pub struct Kind {
    /// Its identifier ("mediterranean_village"): what a world's rates name it by, and what its
    /// planning is seeded from.
    pub id: String,
    /// Its name as players read it ("Mediterranean Village").
    pub name: String,
    /// A sentence or two describing it, for the game's world customization.
    pub blurb: String,
    /// Continents (recipe names) that have it; "*" any.
    pub continents: Vec<String>,
    /// Continents that never have it (where `continents` is "*").
    pub exclude: Vec<String>,
    /// How many a continent has, and how far apart.
    pub rules: Rules,
    /// Where one may stand: one of the rules over a continent's ground that
    /// [`plan::candidates`] scores, by name ("coast_town", "summit", "gorge", "open_sea").
    pub site: String,
    /// How it is laid out: "single" (one template fitted to the ground), or "village" or
    /// "cluster" (many, laid out by its `style`: see [`village`]).
    pub layout: String,
    /// Its templates, for a single structure (one is picked at each site).
    pub templates: Vec<usize>,
    /// How a single structure meets the ground: "pad" (levelled), "summit" (on top, foundations
    /// under it), "cut" (into a hillside), "shore" (at the sea's edge, its front over the sea),
    /// "waterfront" (its front over a river's, a lake's or the sea's water), "brink" (on a cliff's
    /// edge, its front over the drop), "seabed" (on the sea floor, under the water) or "span"
    /// (across a gorge, from one side to the other).
    pub fit: String,
    /// "blend" (the ground eased back to its own height) or "walls" (terraces walled in stone).
    pub edge: String,
    /// What a village or a cluster is made of; none for a single structure.
    pub style: Option<village::Style>,
    /// Its style as the library gives it, before `style` is read from it (JSON; null for a kind
    /// without one).
    pub raw_style: Value,
    /// The world generation it came in (`Rates::generation`): older worlds go without it, so
    /// their continents still to be made are planned as they always were.
    pub since: u32,
}

impl Kind {
    /// This kind as a world of `generation` has it: each template it and its style name swapped
    /// for the one that world uses ([`Library::in_generation`]), and those from later
    /// generations left out, so older worlds plan with exactly the lists they always had.
    pub fn in_generation(&self, lib: &Library, generation: u32) -> Kind {
        let lookup = |name: &str| lib.template(name).and_then(|t| lib.in_generation(t, generation));
        Kind {
            id: self.id.clone(),
            name: self.name.clone(),
            blurb: self.blurb.clone(),
            continents: self.continents.clone(),
            exclude: self.exclude.clone(),
            rules: self.rules,
            site: self.site.clone(),
            layout: self.layout.clone(),
            templates: self.templates.iter().filter_map(|&t| lib.in_generation(t, generation)).collect(),
            fit: self.fit.clone(),
            edge: self.edge.clone(),
            style: self.style.as_ref().map(|_| village::Style::parse_with(&self.raw_style, lib, &lookup)),
            raw_style: self.raw_style.clone(),
            since: self.since,
        }
    }
}

/// How many of a kind a continent has, and how far apart they stand. The world's rate for the
/// kind multiplies its chance and its numbers by area.
#[derive(Clone, Copy, Debug)]
pub struct Rules {
    /// The chance a continent has one at all (with `min` 0).
    pub chance: f32,
    /// How many a continent always has.
    pub min: u32,
    /// More by land area and coastline: on average this many more per km² and per km of coast.
    pub per_km2: f32,
    /// On average this many more per km of coastline (added to those by area, in one Poisson
    /// draw).
    pub per_km_coast: f32,
    /// The most a continent has (times the world's rate for the kind, where that is above 1).
    pub max: u32,
    /// The least distance between two of them (blocks).
    pub spacing: f32,
}

/// The library of structures: every template and every kind, and the palette of block states
/// their cells index, as `structures/library.py` wrote them.
pub struct Library {
    /// Every block state it uses, as the game writes them (`name[key=value,…]`).
    pub palette: Vec<String>,
    props: Vec<(String, Vec<(String, String)>)>,
    /// For each palette entry, the entry it becomes turned a quarter turn clockwise.
    pub turn: Vec<u16>,
    /// Every template; pieces, kinds and styles refer to them by index.
    pub templates: Vec<Template>,
    /// Each template's index, by its name. A replacement (see `replacements`) shares the name of
    /// the template it replaces and isn't in it.
    pub by_name: HashMap<String, usize>,
    /// Every kind of structure; sites refer to them by index.
    pub kinds: Vec<Kind>,
    by_state: HashMap<String, u16>,
    /// For each template, the templates that take its place in worlds of later generations, as
    /// (generation, index), earliest first: builds made by people (`builds/`) in place of those
    /// made by code.
    replacements: Vec<Vec<(u32, usize)>>,
    /// Whether any template is used from a later generation than 0. Without one, every world
    /// plans with the kinds as they are.
    has_generations: bool,
}

impl Library {
    /// The state of palette entry `p` (0-based) turned `r` quarter turns clockwise.
    pub fn state(&self, p: u16, r: u8) -> State {
        let mut i = p;
        for _ in 0..(r & 3) {
            i = self.turn[i as usize];
        }
        State::structure(i as usize)
    }

    /// The palette entry of a state string, if the library has it.
    pub fn index(&self, s: &str) -> Option<u16> {
        self.by_state.get(s).copied()
    }

    /// A state string's state (the library's), or air.
    pub fn named(&self, s: &str) -> State {
        self.index(s).map_or(State::AIR, |i| State::structure(i as usize))
    }

    /// The index of the template called `name`, if the library has it.
    pub fn template(&self, name: &str) -> Option<usize> {
        self.by_name.get(name).copied()
    }

    /// The template a world of `generation` uses where a kind names template `t`: `t`'s latest
    /// replacement from that generation or earlier, else `t` itself. None if `t` itself came in a
    /// later generation than the world's.
    pub fn in_generation(&self, t: usize, generation: u32) -> Option<usize> {
        if self.templates[t].since > generation {
            return None;
        }
        Some(self.replacements[t].iter().rev().find(|(g, _)| *g <= generation).map_or(t, |&(_, r)| r))
    }

    /// Whether any template is used from a later generation than 0: if none is, a kind is the
    /// same in every world and [`Kind::in_generation`] needn't be asked.
    pub fn has_generations(&self) -> bool {
        self.has_generations
    }

    /// Palette entry `i`'s block name and properties.
    pub fn name_props(&self, i: usize) -> (&str, Vec<(&str, &str)>) {
        let (n, p) = &self.props[i];
        (n.as_str(), p.iter().map(|(k, v)| (k.as_str(), v.as_str())).collect())
    }

    /// The index of the kind whose id is `id`, if the library has it.
    pub fn kind(&self, id: &str) -> Option<usize> {
        self.kinds.iter().position(|k| k.id == id)
    }
}

/// The library, read from the embedded file on first use.
pub fn library() -> &'static Library {
    static LIB: OnceLock<Library> = OnceLock::new();
    LIB.get_or_init(|| load(BYTES).expect("the embedded structure library reads"))
}

fn parse_state(s: &str) -> (String, Vec<(String, String)>) {
    match s.find('[') {
        Some(i) => {
            let name = s[..i].to_string();
            let props = s[i + 1..s.len() - 1]
                .split(',')
                .filter_map(|kv| kv.split_once('=').map(|(k, v)| (k.to_string(), v.to_string())))
                .collect();
            (name, props)
        }
        None => (s.to_string(), Vec::new()),
    }
}

fn ints<const N: usize>(v: &Value) -> [i32; N] {
    let mut out = [0; N];
    if let Some(a) = v.as_array() {
        for (i, x) in a.iter().take(N).enumerate() {
            out[i] = x.as_i64().unwrap_or(0) as i32;
        }
    }
    out
}

fn load(bytes: &[u8]) -> Result<Library, String> {
    let mut raw = Vec::new();
    flate2::read::GzDecoder::new(bytes).read_to_end(&mut raw).map_err(|e| e.to_string())?;
    if raw.len() < 12 || &raw[..4] != b"TTSL" {
        return Err("not a structure library".into());
    }
    let hlen = u32::from_le_bytes(raw[8..12].try_into().unwrap()) as usize;
    let header: Value = serde_json::from_slice(&raw[12..12 + hlen]).map_err(|e| e.to_string())?;
    let body = &raw[12 + hlen..];
    let cells_all: Vec<u16> = body.chunks_exact(2).map(|c| u16::from_le_bytes([c[0], c[1]])).collect();
    let palette: Vec<String> = header["palette"]
        .as_array()
        .ok_or("no palette")?
        .iter()
        .map(|v| v.as_str().unwrap_or("minecraft:air").to_string())
        .collect();
    let turn: Vec<u16> =
        header["turn"].as_array().ok_or("no turn")?.iter().map(|v| v.as_u64().unwrap_or(0) as u16).collect();
    let props = palette.iter().map(|s| parse_state(s)).collect();
    let by_state = palette.iter().enumerate().map(|(i, s)| (s.clone(), i as u16)).collect();
    let mut templates = Vec::new();
    // The name of the template each replaces, if it is a replacement.
    let mut replaces: Vec<Option<String>> = Vec::new();
    for t in header["templates"].as_array().ok_or("no templates")? {
        let size: [i32; 3] = ints(&t["size"]);
        let at = t["at"].as_u64().unwrap_or(0) as usize;
        let n = (size[0] * size[1] * size[2]) as usize;
        let cells = cells_all.get(at..at + n).ok_or("cells out of range")?.to_vec();
        let min: [i32; 3] = ints(&t["min"]);
        let marks = t["marks"].as_array().map_or(Vec::new(), |a| {
            a.iter()
                .map(|m| {
                    (
                        [
                            m[0].as_i64().unwrap_or(0) as i32,
                            m[1].as_i64().unwrap_or(0) as i32,
                            m[2].as_i64().unwrap_or(0) as i32,
                        ],
                        m[3].as_str().unwrap_or("").to_string(),
                    )
                })
                .collect()
        });
        let entities = t["entities"].as_array().map_or(Vec::new(), |a| {
            a.iter()
                .map(|e| {
                    (
                        [
                            e[0].as_f64().unwrap_or(0.0) as f32,
                            e[1].as_f64().unwrap_or(0.0) as f32,
                            e[2].as_f64().unwrap_or(0.0) as f32,
                        ],
                        e[3].as_str().unwrap_or("").to_string(),
                        e[4].as_str().unwrap_or("").to_string(),
                    )
                })
                .collect()
        });
        let anchors = t["anchors"].as_array().map_or(Vec::new(), |a| {
            a.iter()
                .map(|v| Anchor {
                    name: v[0].as_str().unwrap_or("").to_string(),
                    pos: [
                        v[1].as_i64().unwrap_or(0) as i32,
                        v[2].as_i64().unwrap_or(0) as i32,
                        v[3].as_i64().unwrap_or(0) as i32,
                    ],
                    facing: facing_index(v[4].as_str().unwrap_or("")).unwrap_or(255),
                    role: v[5].get("role").and_then(|r| r.as_str()).map(String::from),
                })
                .collect()
        });
        let piles = t["piles"].as_array().map_or(Vec::new(), |a| {
            a.iter()
                .map(|p| {
                    (
                        [p[0].as_i64().unwrap_or(0) as i32, p[1].as_i64().unwrap_or(0) as i32],
                        p[2].as_u64().unwrap_or(0) as u16,
                    )
                })
                .collect()
        });
        let foundation = t["foundation"].as_i64().filter(|f| *f >= 0).map(|f| f as u16);
        let pads = t["pads"].as_array().map_or(Vec::new(), |a| a.iter().map(ints::<4>).collect());
        let base = t["base"].as_array().map_or(Vec::new(), |a| a.iter().map(ints::<2>).collect());
        let hill = t["hill"].as_array().map_or(Vec::new(), |a| a.iter().map(ints::<3>).collect());
        let earth = t["earth"].as_array().map_or(Vec::new(), |a| a.iter().map(ints::<3>).collect());
        let mut tpl = Template {
            name: t["name"].as_str().unwrap_or("").to_string(),
            min,
            size,
            cells,
            marks,
            entities,
            anchors,
            piles,
            foundation,
            pads,
            base,
            hill,
            earth,
            kind: t["kind"].as_str().unwrap_or("home").to_string(),
            since: t["since"].as_u64().unwrap_or(0) as u32,
            lowest: HashMap::new(),
        };
        let air = palette.iter().position(|s| s == "minecraft:air").map(|i| i as u16 + 1);
        for ly in 0..size[1] {
            for lz in 0..size[2] {
                for lx in 0..size[0] {
                    let v = tpl.cells[((ly * size[2] + lz) * size[0] + lx) as usize];
                    if v != 0 && Some(v) != air {
                        tpl.lowest.entry((lx + min[0], lz + min[2])).or_insert(ly + min[1]);
                    }
                }
            }
        }
        replaces.push(t["replaces"].as_str().map(String::from));
        templates.push(tpl);
    }
    // Replacements share the name of the template they replace, which keeps it.
    let by_name: HashMap<String, usize> = templates
        .iter()
        .enumerate()
        .filter(|(i, _)| replaces[*i].is_none())
        .map(|(i, t)| (t.name.clone(), i))
        .collect();
    let mut replacements = vec![Vec::new(); templates.len()];
    for (i, of) in replaces.iter().enumerate() {
        if let Some(of) = of {
            let &o =
                by_name.get(of).ok_or_else(|| format!("template {i} replaces {of}, which isn't in the library"))?;
            if templates[i].since <= templates[o].since {
                return Err(format!("the replacement for {of} must come in a later generation than {of} itself"));
            }
            replacements[o].push((templates[i].since, i));
        }
    }
    for list in &mut replacements {
        list.sort();
    }
    let has_generations = templates.iter().any(|t| t.since > 0);
    let mut lib = Library {
        palette,
        props,
        turn,
        templates,
        by_name,
        kinds: Vec::new(),
        by_state,
        replacements,
        has_generations,
    };
    let mut kinds = Vec::new();
    for k in header["kinds"].as_array().ok_or("no kinds")? {
        let r = &k["rules"];
        let f = |key: &str, d: f64| r[key].as_f64().unwrap_or(d) as f32;
        let rules = Rules {
            chance: f("chance", 1.0),
            min: r["min"].as_u64().unwrap_or(0) as u32,
            per_km2: f("per_km2", 0.0),
            per_km_coast: f("per_km_coast", 0.0),
            max: r["max"].as_u64().unwrap_or(1) as u32,
            spacing: f("spacing", 400.0),
        };
        let names = |v: &Value| -> Vec<usize> {
            v.as_array()
                .map_or(Vec::new(), |a| a.iter().filter_map(|x| x.as_str().and_then(|s| lib.template(s))).collect())
        };
        let layout = k["layout"].as_str().unwrap_or("single").to_string();
        let style = if layout == "village" || layout == "cluster" {
            Some(village::Style::parse(&k["style"], &lib))
        } else {
            None
        };
        kinds.push(Kind {
            id: k["id"].as_str().unwrap_or("").to_string(),
            name: k["name"].as_str().unwrap_or("").to_string(),
            blurb: k["blurb"].as_str().unwrap_or("").to_string(),
            continents: k["continents"]
                .as_array()
                .map_or(Vec::new(), |a| a.iter().filter_map(|x| x.as_str().map(String::from)).collect()),
            exclude: k["exclude"]
                .as_array()
                .map_or(Vec::new(), |a| a.iter().filter_map(|x| x.as_str().map(String::from)).collect()),
            rules,
            site: k["site"].as_str().unwrap_or("flat").to_string(),
            layout,
            templates: names(&k["templates"]),
            fit: k["fit"].as_str().unwrap_or("pad").to_string(),
            edge: k["edge"].as_str().unwrap_or("blend").to_string(),
            style,
            raw_style: k["style"].clone(),
            since: k["since"].as_u64().unwrap_or(0) as u32,
        });
    }
    lib.kinds = kinds;
    Ok(lib)
}

/// A template placed: its cells turned `rot` quarter turns clockwise, then moved by `at`.
#[derive(Clone, Copy, Debug)]
pub struct Piece {
    /// Its template: an index into [`Library::templates`].
    pub t: u16,
    /// Quarter turns clockwise (seen from above), 0 to 3.
    pub rot: u8,
    /// Where the template's origin goes: x, y (the feet of its ground floor) and z.
    pub at: [i32; 3],
}

impl Piece {
    /// Local (x, z) to the world's.
    pub fn world(&self, x: i32, z: i32) -> (i32, i32) {
        let (rx, rz) = turn_xz(x, z, self.rot);
        (rx + self.at[0], rz + self.at[2])
    }

    /// The world's (x, z) to local.
    pub fn local(&self, x: i32, z: i32) -> (i32, i32) {
        turn_xz(x - self.at[0], z - self.at[2], (4 - (self.rot & 3)) & 3)
    }

    /// Its box in the world: (x0, z0, x1, z1), inclusive.
    pub fn bounds(&self, t: &Template) -> [i32; 4] {
        let (ax, az) = self.world(t.min[0], t.min[2]);
        let (bx, bz) = self.world(t.x1(), t.z1());
        [ax.min(bx), az.min(bz), ax.max(bx), az.max(bz)]
    }

    /// The facing `f` (of the template's own) as placed.
    pub fn facing(&self, f: u8) -> u8 {
        if f > 3 {
            f
        } else {
            (f + self.rot) & 3
        }
    }
}

/// Every block a piece lays in world columns [x0, x1) × [z0, z1): (x, y, z, state); air carves.
pub fn piece_blocks(lib: &Library, p: &Piece, x0: i32, z0: i32, x1: i32, z1: i32, out: &mut Vec<([i32; 3], State)>) {
    let t = &lib.templates[p.t as usize];
    let b = p.bounds(t);
    if b[2] < x0 || b[0] >= x1 || b[3] < z0 || b[1] >= z1 {
        return;
    }
    for ly in 0..t.size[1] {
        for lz in 0..t.size[2] {
            for lx in 0..t.size[0] {
                let v = t.cells[((ly * t.size[2] + lz) * t.size[0] + lx) as usize];
                if v == 0 {
                    continue;
                }
                let (wx, wz) = p.world(lx + t.min[0], lz + t.min[2]);
                if wx < x0 || wx >= x1 || wz < z0 || wz >= z1 {
                    continue;
                }
                out.push(([wx, ly + t.min[1] + p.at[1], wz], lib.state(v - 1, p.rot)));
            }
        }
    }
}

/// A placed site's block entity data and entities in world columns [x0, x1) × [z0, z1).
#[allow(clippy::too_many_arguments)]
pub fn piece_marks(
    lib: &Library,
    p: &Piece,
    x0: i32,
    z0: i32,
    x1: i32,
    z1: i32,
    marks: &mut Vec<([i32; 3], String)>,
    ents: &mut Vec<([f32; 3], String, String)>,
) {
    let t = &lib.templates[p.t as usize];
    for (pos, nbt) in &t.marks {
        let (wx, wz) = p.world(pos[0], pos[2]);
        if (x0..x1).contains(&wx) && (z0..z1).contains(&wz) {
            marks.push(([wx, pos[1] + p.at[1], wz], nbt.clone()));
        }
    }
    for (pos, id, nbt) in &t.entities {
        // An entity stands at its block's centre; blocks turn about the centre of block (0, 0).
        let (cx, cz) = turn_xz(pos[0].floor() as i32, pos[2].floor() as i32, p.rot);
        let (wx, wz) = (cx as f32 + 0.5 + p.at[0] as f32, cz as f32 + 0.5 + p.at[2] as f32);
        if (x0 as f32..x1 as f32).contains(&wx) && (z0 as f32..z1 as f32).contains(&wz) {
            ents.push(([wx, pos[1] + p.at[1] as f32, wz], id.clone(), nbt.clone()));
        }
    }
}

/// A small deterministic random source (SplitMix64).
#[derive(Clone)]
pub struct Rng(u64);

impl Rng {
    /// A source for `seed`: the same seed always gives the same draws.
    pub fn new(seed: u64) -> Rng {
        Rng(seed ^ 0x9E37_79B9_7F4A_7C15)
    }

    /// The next 64 random bits.
    pub fn next_u64(&mut self) -> u64 {
        self.0 = self.0.wrapping_add(0x9E37_79B9_7F4A_7C15);
        let mut z = self.0;
        z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
        z ^ (z >> 31)
    }

    /// Uniform in [0, 1).
    pub fn f(&mut self) -> f32 {
        (self.next_u64() >> 40) as f32 / (1u64 << 24) as f32
    }

    /// Uniform in [lo, hi] (inclusive).
    pub fn range(&mut self, lo: i32, hi: i32) -> i32 {
        if hi <= lo {
            return lo;
        }
        lo + (self.next_u64() % (hi - lo + 1) as u64) as i32
    }

    /// One of `v`, each as likely as the next; none if it is empty.
    pub fn pick<'a, T>(&mut self, v: &'a [T]) -> Option<&'a T> {
        if v.is_empty() {
            None
        } else {
            Some(&v[(self.next_u64() % v.len() as u64) as usize])
        }
    }

    /// A Poisson draw with mean `m`.
    pub fn poisson(&mut self, m: f32) -> u32 {
        if m <= 0.0 {
            return 0;
        }
        let l = (-m).exp();
        let (mut k, mut p) = (0u32, 1.0f32);
        loop {
            p *= self.f();
            if p <= l || k > 64 {
                return k;
            }
            k += 1;
        }
    }
}

/// A weighted choice of states.
#[derive(Clone, Debug, Default)]
pub struct Weighted {
    /// The states and their weights: each is picked as often as its weight's share of the total.
    pub items: Vec<(State, f32)>,
}

impl Weighted {
    /// Reads a choice from a style's JSON: one state string, or a list of state strings (weight
    /// 1 each) and `[state, weight]` pairs. A state the library doesn't have counts as air.
    pub fn parse(v: &Value, lib: &Library) -> Weighted {
        let mut items = Vec::new();
        if let Some(a) = v.as_array() {
            for x in a {
                if let Some(s) = x.as_str() {
                    items.push((lib.named(s), 1.0));
                } else if let Some(p) = x.as_array() {
                    let s = p.first().and_then(|s| s.as_str()).unwrap_or("minecraft:stone");
                    items.push((lib.named(s), p.get(1).and_then(|w| w.as_f64()).unwrap_or(1.0) as f32));
                }
            }
        } else if let Some(s) = v.as_str() {
            items.push((lib.named(s), 1.0));
        }
        Weighted { items }
    }

    /// The pick for column (x, z): a hash of it, so the same column always gets the same.
    pub fn at(&self, x: i32, z: i32, salt: u32) -> State {
        if self.items.is_empty() {
            return State::AIR;
        }
        let total: f32 = self.items.iter().map(|i| i.1).sum();
        let mut r = terrain_core::noise::hash01(x, z, salt) * total;
        for (s, w) in &self.items {
            r -= w;
            if r <= 0.0 {
                return *s;
            }
        }
        self.items[self.items.len() - 1].0
    }
}

#[cfg(test)]
mod tests {
    //! A template replaced from a later generation, and one added in it, leave the plans of older
    //! worlds exactly as they were, and are what newer worlds plan with.

    use std::io::Write;

    use super::*;
    use crate::NEWEST_GENERATION;
    use terrain_core::{builtin, Continent, Settings};

    /// The embedded library with template `name` replaced from generation `later` by a copy with
    /// one block changed, and a new template `{name}_later` (also from `later`) named beside it
    /// wherever a kind or a style names `name`.
    fn with_later_builds(name: &str, later: u32) -> Library {
        let mut raw = Vec::new();
        flate2::read::GzDecoder::new(BYTES).read_to_end(&mut raw).unwrap();
        let hlen = u32::from_le_bytes(raw[8..12].try_into().unwrap()) as usize;
        let mut header: Value = serde_json::from_slice(&raw[12..12 + hlen]).unwrap();
        let mut cells: Vec<u16> = raw[12 + hlen..].chunks_exact(2).map(|c| u16::from_le_bytes([c[0], c[1]])).collect();
        let stone =
            header["palette"].as_array().unwrap().iter().position(|s| s == "minecraft:stone").unwrap() as u16 + 1;

        let original = header["templates"].as_array().unwrap().iter().find(|t| t["name"] == name).unwrap().clone();
        let size: [i32; 3] = ints(&original["size"]);
        let at = original["at"].as_u64().unwrap() as usize;
        let own: Vec<u16> = cells[at..at + (size[0] * size[1] * size[2]) as usize].to_vec();
        let mut changed = own.clone();
        *changed.iter_mut().find(|c| **c != 0 && **c != stone).unwrap() = stone;
        let mut add = |mut t: Value, body: Vec<u16>| {
            t["at"] = cells.len().into();
            t["since"] = later.into();
            cells.extend(body);
            header["templates"].as_array_mut().unwrap().push(t);
        };
        let mut replacement = original.clone();
        replacement["replaces"] = name.into();
        add(replacement, changed);
        let mut new = original.clone();
        new["name"] = format!("{name}_later").into();
        add(new, own);

        fn name_beside(v: &mut Value, name: &str) {
            match v {
                Value::Array(a) => {
                    let mut i = 0;
                    while i < a.len() {
                        let later = match &a[i] {
                            Value::String(s) if s == name => Some(Value::String(format!("{name}_later"))),
                            Value::Array(p) if p.first().is_some_and(|f| f == name) => {
                                let mut p = p.clone();
                                p[0] = format!("{name}_later").into();
                                Some(Value::Array(p))
                            }
                            _ => None,
                        };
                        name_beside(&mut a[i], name);
                        if let Some(later) = later {
                            a.insert(i + 1, later);
                            i += 1;
                        }
                        i += 1;
                    }
                }
                Value::Object(o) => o.values_mut().for_each(|x| name_beside(x, name)),
                _ => {}
            }
        }
        name_beside(&mut header["kinds"], name);

        let header = serde_json::to_vec(&header).unwrap();
        let mut file = b"TTSL".to_vec();
        file.extend(1u32.to_le_bytes());
        file.extend((header.len() as u32).to_le_bytes());
        file.extend(header);
        cells.iter().for_each(|c| file.extend(c.to_le_bytes()));
        let mut gz = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::fast());
        gz.write_all(&file).unwrap();
        load(&gz.finish().unwrap()).unwrap()
    }

    /// A generation after every one the embedded library has builds for, and after the newest
    /// worlds are made in.
    fn next_generation() -> u32 {
        library().templates.iter().map(|t| t.since).max().unwrap_or(0).max(NEWEST_GENERATION) + 1
    }

    /// Every template a kind may place: its own and its style's.
    fn every_template(k: &Kind) -> Vec<usize> {
        let mut out = k.templates.clone();
        if let Some(s) = &k.style {
            for list in [&s.center, &s.corner, &s.landmark, &s.houses, &s.trees, &s.harbour_with] {
                out.extend(list);
            }
            for p in s.specials.iter().chain(&s.outliers).chain(&s.harbour) {
                out.extend(&p.t);
            }
            out.extend(s.outskirts.iter().map(|o| o.0));
            out.extend(s.lamp.iter().chain(&s.bench));
        }
        out
    }

    #[test]
    fn older_worlds_have_every_kind_as_it_always_was() {
        let lib = library();
        let next = next_generation();
        let later = with_later_builds("med_house_3", next);
        assert!(later.has_generations());
        for (k, changed) in lib.kinds.iter().zip(&later.kinds) {
            for generation in 0..next {
                let (was, now) = (k.in_generation(lib, generation), changed.in_generation(&later, generation));
                assert_eq!(was.templates, now.templates, "{} in generation {generation}", k.id);
                assert_eq!(
                    format!("{:?}", was.style),
                    format!("{:?}", now.style),
                    "{} in generation {generation}",
                    k.id
                );
            }
        }
    }

    #[test]
    fn newer_worlds_have_the_replacement_and_the_new_template() {
        let next = next_generation();
        let later = with_later_builds("med_house_3", next);
        let original = later.template("med_house_3").unwrap();
        let replacement = later.replacements[original].iter().find(|(g, _)| *g == next).unwrap().1;
        let new = later.template("med_house_3_later").unwrap();
        let before = library().in_generation(original, next - 1);
        assert_eq!(later.templates[replacement].name, "med_house_3");
        assert_eq!(later.in_generation(original, next - 1), before);
        assert_eq!(later.in_generation(original, next), Some(replacement));
        assert_eq!(later.in_generation(new, next - 1), None);
        let mut named = 0;
        for k in &later.kinds {
            let now = every_template(&k.in_generation(&later, next));
            if every_template(k).contains(&original) {
                named += 1;
                assert!(now.contains(&replacement) && now.contains(&new) && !now.contains(&original), "{}", k.id);
            }
        }
        assert!(named > 0, "no kind names med_house_3");
    }

    /// A Mediterranean continent's sites, as (kind, centre, height, bounds, pieces), planned with
    /// `lib` by a world of `generation`.
    fn mediterranean_sites(lib: &Library, generation: u32) -> Vec<String> {
        let mut s = Settings { palette: vec![builtin("mediterranean_coast").unwrap()], ..Settings::default() };
        s.continent.size_blocks = 2048.0;
        s.continent.cell_blocks = 16.0;
        let c = Continent::build(&s);
        let rates = plan::Rates { enabled: true, rates: HashMap::new(), generation };
        plan::plan_continent_in(lib, &c, &s, &["Mediterranean Coast"], s.seed as u64, c.sea, &rates, &[])
            .iter()
            .map(|st| {
                let pieces: Vec<_> =
                    st.pieces.iter().map(|p| (lib.templates[p.t as usize].name.as_str(), p.t, p.at, p.rot)).collect();
                format!(
                    "{} {:?} {} {:?} {} {} {:?}",
                    lib.kinds[st.kind].id,
                    st.center,
                    st.y,
                    st.bounds,
                    st.ground.len(),
                    st.blocks.len(),
                    pieces
                )
            })
            .collect()
    }

    #[test]
    fn a_continent_is_planned_the_same_until_its_generation_has_the_new_builds() {
        let lib = library();
        let next = next_generation();
        let was = mediterranean_sites(lib, next - 1);
        // A house the village has, replaced and given a new neighbour in the next generation.
        let house = was
            .iter()
            .flat_map(|s| s.split('"').skip(1).step_by(2))
            .find(|n| n.starts_with("med_house"))
            .map(String::from)
            .expect("a Mediterranean village with a house");
        let later = with_later_builds(&house, next);
        assert_eq!(was, mediterranean_sites(&later, next - 1), "older worlds' plans changed");
        let original = later.template(&house).unwrap();
        let now = mediterranean_sites(&later, next);
        assert_ne!(was, now, "the next generation's plans didn't change");
        assert!(
            !now.iter().any(|s| s.contains(&format!("(\"{house}\", {original},"))),
            "the next generation still places the replaced {house}"
        );
    }
}
