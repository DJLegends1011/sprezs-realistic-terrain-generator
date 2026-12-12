//! A world's terrain (the definition's `terrain`): blocky worlds hold none of the mod's layer
//! blocks and no snow layers, under its own trees and plants; worlds of vanilla blocks hold
//! nothing of the mod's at all, their far ground and far trees included, and their trees no
//! fences from generation 2 on; and in both nothing that stands on the ground floats.

use std::collections::BTreeMap;

use mc_export::blocks::{state_count, State};
use terrain_core::flora::builtin_plants;
use terrain_native::{builtin_world_json, state_string, Gen, Terrain, WorldDef, LOD_INTS, TREE_INTS};

const MIN_Y: i32 = -64;
const HEIGHT: i32 = 1088;

/// The built-in world (structures on), new worlds' generation, with this terrain.
fn world(seed: i64, terrain: Terrain) -> Gen {
    let mut def: WorldDef = serde_json::from_str(&builtin_world_json()).unwrap();
    def.generation = 1;
    def.terrain = terrain;
    Gen::new(def, seed, MIN_Y, HEIGHT)
}

/// Blocks that stand on what is under them: plants and their stand-ins, leaf litter, carpets.
fn stands(name: &str) -> bool {
    let plants: Vec<&str> = builtin_plants()
        .iter()
        .filter(|p| !matches!(p.form, terrain_core::flora::PlantForm::Floating))
        .map(|p| p.block.as_str())
        .collect();
    plants.contains(&name)
        || name.ends_with("_carpet")
        || matches!(
            name,
            "minecraft:leaf_litter"
                | "minecraft:bush"
                | "minecraft:lilac"
                | "minecraft:lily_of_the_valley"
                | "minecraft:azure_bluet"
                | "minecraft:sugar_cane"
                | "minecraft:carrots"
                | "minecraft:potatoes"
                | "minecraft:beetroots"
                | "minecraft:wheat"
        )
}

/// Whether a block (its full state as text) may be in a world of this terrain.
fn allowed(terrain: Terrain, text: &str) -> bool {
    let name = text.split('[').next().unwrap_or("");
    match terrain {
        Terrain::Vanilla => !name.starts_with("terraintool:"),
        // Whole blocks: no layer of the mod's, no snow layer.
        Terrain::Blocky => !name.ends_with("_layer") && name != "minecraft:snow",
        Terrain::Smooth => true,
    }
}

fn check_chunk(g: &Gen, terrain: Terrain, cx: i32, cz: i32, out: &mut [u32], seen: &mut BTreeMap<String, usize>) {
    let mut b = [0u8; 16];
    let top = g.chunk(cx, cz, out, &mut b);
    let at = |x: usize, y: i32, z: usize| out[((y - MIN_Y) as usize * 16 + z) * 16 + x] as usize;
    for y in MIN_Y..top.min(MIN_Y + HEIGHT) {
        for z in 0..16 {
            for x in 0..16 {
                let s = at(x, y, z);
                if s == State::AIR.index() {
                    continue;
                }
                let text = state_string(s);
                let name = text.split('[').next().unwrap_or("").to_string();
                assert!(allowed(terrain, &text), "{terrain:?}: chunk {cx} {cz} has {text} at {x} {y} {z}");
                if stands(&name) && y > MIN_Y {
                    let below = state_string(at(x, y - 1, z));
                    assert!(below != "minecraft:air", "{terrain:?}: chunk {cx} {cz}: {text} at {x} {y} {z} floats");
                }
                *seen.entry(name).or_default() += 1;
            }
        }
    }
}

/// Round two spawns and the structures nearest them, and (vanilla) the far ground and trees.
fn check_world(terrain: Terrain) -> BTreeMap<String, usize> {
    let mut out = vec![0u32; (HEIGHT * 256) as usize];
    let mut seen = BTreeMap::new();
    for seed in [1907i64, 77] {
        let g = world(seed, terrain);
        let [sx, _, sz] = g.spawn();
        for dz in -4..4 {
            for dx in -4..4 {
                check_chunk(&g, terrain, (sx >> 4) + dx, (sz >> 4) + dz, &mut out, &mut seen);
            }
        }
        for site in g.sites_near(sx, sz, 3000).iter().take(6) {
            let [x0, z0, x1, z1] = site.bounds;
            for cz in (z0 >> 4)..=(z1 >> 4) {
                for cx in (x0 >> 4)..=(x1 >> 4) {
                    check_chunk(&g, terrain, cx, cz, &mut out, &mut seen);
                }
            }
        }
        // The far ground's columns, crowns and trunks (Distant Horizons', the far view's).
        for stride in [1, 4] {
            let n = 32usize;
            let mut cols = vec![0i32; n * n * LOD_INTS];
            let mut runs = Vec::new();
            g.lod((sx >> 4) * 16 - 256, (sz >> 4) * 16 - 256, n, stride, &mut cols, &mut runs);
            let states = cols
                .chunks(LOD_INTS)
                .flat_map(|c| [c[1], c[4], c[5], c[6], c[11], c[12]])
                .chain(runs.chunks(3).map(|r| r[2]));
            for i in states.filter(|&i| i >= 0) {
                assert!(
                    allowed(terrain, &state_string(i as usize)),
                    "{terrain:?}: the far ground at stride {stride} has {}",
                    state_string(i as usize)
                );
            }
        }
        // The far view's trees.
        let mut trees = Vec::new();
        g.trees(sx - 256, sz - 256, 64, 8, &mut trees);
        for t in trees.chunks(TREE_INTS) {
            for &i in &t[7..9] {
                assert!(
                    allowed(terrain, &state_string(i as usize)),
                    "{terrain:?}: a far tree of {}",
                    state_string(i as usize)
                );
            }
        }
    }
    seen
}

#[test]
fn vanilla_worlds_hold_no_blocks_of_the_mods_and_nothing_floats() {
    let seen = check_world(Terrain::Vanilla);
    println!("{seen:?}");
    // Trees, plants and fallen logs came, as vanilla blocks.
    assert!(seen.keys().any(|n| n.ends_with("_leaves")), "no leaves");
    assert!(seen.keys().any(|n| n.ends_with("_log")), "no logs");
    assert!(seen.contains_key("minecraft:short_grass"), "no grass");
}

/// Vanilla Only's trees have no fences in worlds of generation 2 on, and keep them in worlds of
/// generations 0 and 1, made before, whose chunks still to come have to meet those made. Without
/// structures, so every fence is a tree's; round seed 1907's spawn, in Lake Country's pines.
#[test]
fn vanilla_trees_have_no_fences_from_generation_2_on_and_keep_them_before() {
    let fence: Vec<bool> =
        (0..state_count()).map(|s| state_string(s).split('[').next().unwrap_or("").ends_with("_fence")).collect();
    let mut out = vec![0u32; (HEIGHT * 256) as usize];
    let fences = |generation: u32, out: &mut [u32]| {
        let mut def: WorldDef = serde_json::from_str(&builtin_world_json()).unwrap();
        def.generation = generation;
        def.terrain = Terrain::Vanilla;
        def.structures = None;
        let g = Gen::new(def, 1907, MIN_Y, HEIGHT);
        let [sx, _, sz] = g.spawn();
        let mut fences = 0;
        for dz in -4..4 {
            for dx in -4..4 {
                let mut b = [0u8; 16];
                let top = g.chunk((sx >> 4) + dx, (sz >> 4) + dz, out, &mut b);
                fences += out[..((top - MIN_Y).max(0) * 256) as usize].iter().filter(|&&s| fence[s as usize]).count();
            }
        }
        fences
    };
    for generation in [0, 1] {
        let n = fences(generation, &mut out);
        assert!(n > 0, "generation {generation}: no fences in its trees, where worlds already made have them");
    }
    assert_eq!(fences(2, &mut out), 0, "generation 2: fences in Vanilla Only's trees");
}

#[test]
fn blocky_worlds_are_whole_blocks_under_the_mods_trees_and_plants() {
    let seen = check_world(Terrain::Blocky);
    println!("{seen:?}");
    // The mod's own trees and plants, as in a smooth world.
    assert!(seen.keys().any(|n| n.ends_with("_branch")), "no branches");
    assert!(seen.keys().any(|n| n.starts_with("terraintool:") && n.ends_with("_foliage")), "no foliage of the mod's");
    assert!(
        seen.contains_key("terraintool:meadow_grass") || seen.contains_key("terraintool:tall_meadow_grass"),
        "no plants of the mod's"
    );
}

#[test]
fn the_structures_are_vanilla_blocks() {
    let lib = mc_export::structures::library();
    let ours: Vec<String> = (0..lib.palette.len())
        .map(|p| State::structure(p).to_command_string())
        .filter(|s| s.starts_with("terraintool:"))
        .collect();
    assert!(ours.is_empty(), "structures hold the mod's blocks: {ours:?}");
}
