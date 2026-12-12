//! The trees and plants of a square, as the blocks an export would place, for the view to draw
//! with the game's own block models.
//!
//! Trees come from a few dozen grown variants per species, so each distinct tree is sent once
//! (its blocks, relative to the base of its trunk) and every tree standing in the square as a
//! reference to one, with its turn, mirror and tone. Ground plants, fallen logs and what grows
//! on them are placements on a column. Block states are names with properties
//! (`name|key=value,...`), in a palette.

use std::collections::HashMap;
use std::sync::Arc;

use mc_export::blocks::State;
use serde_json::{json, Value};
use terrain_core::flora::{
    builtin_plants, deadwood, ground_cover, needle_floor, plant, PlantForm, TreeModel, Voxel, LEAVES, WOODS,
};
use terrain_core::{Area, Continent, Settings};

/// What a plant placement stands on: the ground, or the water's surface.
const ON_GROUND: u8 = 0;
const ON_WATER: u8 = 1;

#[derive(Default)]
struct Palette {
    names: Vec<String>,
    index: HashMap<usize, u16>,
}

impl Palette {
    fn of(&mut self, s: State) -> u16 {
        if let Some(&i) = self.index.get(&s.index()) {
            return i;
        }
        let (name, props) = s.name_props();
        let props: Vec<String> = props.iter().map(|(k, v)| format!("{k}={v}")).collect();
        self.names.push(format!("{name}|{}", props.join(",")));
        let i = (self.names.len() - 1) as u16;
        self.index.insert(s.index(), i);
        i
    }
}

/// Plants the square `area` covers as an export would, and packs its blocks: returns the
/// header (`palette`, voxels per tree `models`, counts of `trees` and `placements`) and the
/// body, little-endian:
/// per model, per block `x, y, z i16 | state u16`;
/// per tree `x, y, z i32 | model u32 | turns u8 | mirror u8 | tone u8 | 0 u8`;
/// per placement `dx, dz u16 (from the square's corner) | dy i8 | on u8 (0 ground, 1 water) | state u16`;
/// per structure block (`builds`) `dx, dz u16 | y i16 | state u16`.
pub fn flora_blocks(
    c: &Continent,
    s: &Settings,
    area: &mut Area,
    builds: &[([i32; 3], State)],
    keep_off: &HashMap<(i32, i32), u8>,
) -> (Value, Vec<u8>) {
    use mc_export::structures::plan::{NO_PLANTS, NO_TREES};
    let off = |x: i32, z: i32, flag: u8| keep_off.get(&(x, z)).is_some_and(|f| f & flag != 0);
    let mut trees = plant(c, s, area);
    // None where a structure stands (as the generator keeps them off it).
    trees.retain(|t| !off(t.x, t.z, NO_TREES));
    let fallen = deadwood(c, s, area, &trees);
    needle_floor(area, &trees);
    let cover = ground_cover(c, s, area, &trees);
    let mut pal = Palette::default();
    let (x0, z0, w, h) = (area.x0, area.z0, area.w as i32, area.h as i32);
    let inside = |x: i32, z: i32| x >= x0 && z >= z0 && x < x0 + w && z < z0 + h;

    // Each distinct grown tree once, with tone 0 (the tone is the tree's own).
    let mut models: Vec<(Arc<TreeModel>, usize, usize)> = Vec::new();
    let mut model_of: HashMap<*const TreeModel, u32> = HashMap::new();
    let mut tree_rows: Vec<u8> = Vec::new();
    let mut n_trees = 0;
    for t in &trees {
        if !inside(t.x, t.z) {
            continue;
        }
        let wood = WOODS.iter().position(|x| *x == t.wood).unwrap_or(0);
        let leaf = LEAVES.iter().position(|x| *x == t.leaf).unwrap_or(0);
        let key = Arc::as_ptr(&t.model);
        let k = *model_of.entry(key).or_insert_with(|| {
            models.push((t.model.clone(), wood, leaf));
            (models.len() - 1) as u32
        });
        for v in [t.x, t.y, t.z] {
            tree_rows.extend_from_slice(&v.to_le_bytes());
        }
        tree_rows.extend_from_slice(&k.to_le_bytes());
        tree_rows.extend_from_slice(&[t.turns & 3, t.mirror as u8, t.tone & 3, 0]);
        n_trees += 1;
    }
    let mut body = Vec::new();
    let mut counts = Vec::with_capacity(models.len());
    for (m, wood, leaf) in &models {
        counts.push(m.voxels.len());
        for &(p, v) in &m.voxels {
            let state = match v {
                Voxel::Wood { thickness, conn, diag } => State::branch(*wood, thickness, conn, diag),
                Voxel::Log => State::log(*wood),
                Voxel::Leaves { distance, facing } => State::foliage(*leaf, distance, 0, facing),
                Voxel::Cactus { conn, thin } => State::saguaro(conn, thin),
            };
            for c in p {
                body.extend_from_slice(&c.to_le_bytes());
            }
            body.extend_from_slice(&pal.of(state).to_le_bytes());
        }
    }
    body.extend_from_slice(&tree_rows);

    // Ground plants, by the export's rules: on the ground, floating on still water, or (reeds)
    // rooted under a block of it; tall ones in two halves, cacti in stacks.
    let mut placements: Vec<u8> = Vec::new();
    let mut n_place = 0;
    let mut put = |x: i32, z: i32, dy: i8, on: u8, st: u16| {
        placements.extend_from_slice(&((x - x0) as u16).to_le_bytes());
        placements.extend_from_slice(&((z - z0) as u16).to_le_bytes());
        placements.extend_from_slice(&[dy as u8, on]);
        placements.extend_from_slice(&st.to_le_bytes());
        n_place += 1;
    };
    let trunks: std::collections::HashSet<(i32, i32)> = trees.iter().map(|t| (t.x, t.z)).collect();
    let plants = builtin_plants();
    for z in 0..h {
        for x in 0..w {
            let i = (z * w + x) as usize;
            let Some(g) = cover[i] else { continue };
            let (bx, bz) = (x0 + x, z0 + z);
            if trunks.contains(&(bx, bz)) || off(bx, bz, NO_PLANTS) {
                continue;
            }
            let p = &plants[g.plant as usize];
            let id = g.plant as usize;
            let water = area.water[i];
            let depth = if water.is_finite() { water - area.top[i] } else { 0.0 };
            let wet = depth > 0.0;
            match p.form {
                PlantForm::Floating if wet => put(bx, bz, 0, ON_WATER, pal.of(State::plant(id, false, false, 1, 0))),
                PlantForm::Floating => {}
                PlantForm::Submerged if depth >= 1.0 => {
                    put(bx, bz, 0, ON_GROUND, pal.of(State::plant(id, false, false, 1, 0)))
                }
                PlantForm::SubmergedTall if depth >= 2.0 => {
                    put(bx, bz, 0, ON_GROUND, pal.of(State::plant(id, false, false, 1, 0)));
                    put(bx, bz, 1, ON_GROUND, pal.of(State::plant(id, true, false, 1, 0)));
                }
                PlantForm::Kelp if depth >= 3.0 => {
                    let tall = (g.amount.max(1) as f32).min(depth - 2.0).max(1.0) as i8;
                    for k in 0..tall {
                        put(bx, bz, k, ON_GROUND, pal.of(State::plant(id, false, false, 1, 0)));
                    }
                    put(bx, bz, tall, ON_GROUND, pal.of(State::plant(id, true, false, 1, 0)));
                }
                PlantForm::Submerged | PlantForm::SubmergedTall | PlantForm::Kelp => {}
                PlantForm::Emergent if wet && (depth - 1.0).abs() > 0.5 => {}
                _ if wet && p.form != PlantForm::Emergent => {}
                PlantForm::Column => {
                    let tall = g.amount.max(1) as i8;
                    for k in 0..tall {
                        put(bx, bz, k, ON_GROUND, pal.of(State::plant(id, false, false, 1, 0)));
                    }
                    if g.facing & 1 == 1 {
                        put(bx, bz, tall, ON_GROUND, pal.of(State::plant(id, true, false, 1, 0)));
                    }
                }
                PlantForm::Double | PlantForm::Emergent => {
                    put(bx, bz, 0, ON_GROUND, pal.of(State::plant(id, false, wet, g.amount, g.facing)));
                    put(bx, bz, 1, ON_GROUND, pal.of(State::plant(id, true, false, 1, 0)));
                }
                _ => put(bx, bz, 0, ON_GROUND, pal.of(State::plant(id, false, wet, g.amount, g.facing))),
            }
        }
    }
    // Fallen logs on the forest floor, and the mushrooms and seedlings on them.
    let mushroom = plants.iter().position(|p| p.id == "brown_mushroom");
    let seedling = plants.iter().position(|p| p.id == "seedling");
    for log in &fallen {
        let wood = WOODS.iter().position(|x| *x == log.wood).unwrap_or(0);
        for (d, (bx, bz)) in log.cells().enumerate() {
            if !inside(bx, bz) || area.water[((bz - z0) * w + bx - x0) as usize].is_finite() || off(bx, bz, NO_TREES) {
                continue;
            }
            put(bx, bz, 0, ON_GROUND, pal.of(State::fallen(wood, log.along_z, log.half, log.moss >> d & 1 == 1)));
            let on_top = if log.mushrooms >> d & 1 == 1 {
                mushroom
            } else if log.seedlings >> d & 1 == 1 {
                seedling
            } else {
                None
            };
            if let Some(m) = on_top {
                put(bx, bz, 1, ON_GROUND, pal.of(State::plant(m, false, false, 1, 0)));
            }
        }
    }
    body.extend_from_slice(&placements);
    for (p, st) in builds {
        body.extend_from_slice(&((p[0] - x0) as u16).to_le_bytes());
        body.extend_from_slice(&((p[2] - z0) as u16).to_le_bytes());
        body.extend_from_slice(&(p[1] as i16).to_le_bytes());
        body.extend_from_slice(&pal.of(*st).to_le_bytes());
    }
    let header = json!({ "palette": pal.names, "models": counts, "trees": n_trees, "placements": n_place, "builds": builds.len() });
    (header, body)
}
