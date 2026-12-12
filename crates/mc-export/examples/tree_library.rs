//! Writes the mod's sapling tree library: for each built-in species, grown trees as block
//! lists the mod's saplings place when they grow (`mod/common/src/main/resources/tree_library/
//! <species>.json`). Run after changing the species or how trees grow:
//!
//!   cargo run -p mc-export --release --example tree_library
//!
//! Each file: {"species", "name", "variants": [{"palette": ["block[props]", ...], "blocks":
//! [x, y, z, palette index, ...]}]}, positions relative to the sapling (y 0), the trunk's
//! buried block at y -1. They sit outside `data/` (which gen-resources.mjs rebuilds) and are read
//! from the jar.

use std::fs;
use std::path::Path;

use mc_export::blocks::State;
use terrain_core::flora::{builtin_species, grow_one, Species, Voxel, LEAVES, WOODS};

/// Trees per species: half-grown and grown, three of each.
const SIZES: [f32; 2] = [0.7, 1.0];
const VARIANTS: u64 = 3;

fn state_string(s: State) -> String {
    let (name, props) = s.name_props();
    if props.is_empty() {
        name.to_string()
    } else {
        let p: Vec<String> = props.iter().map(|(k, v)| format!("{k}={v}")).collect();
        format!("{name}[{}]", p.join(","))
    }
}

fn main() {
    // The mod's resources: mod/common's where the loaders are subprojects, else mod's own.
    let out = if Path::new("mod/common").exists() {
        Path::new("mod/common/src/main/resources/tree_library")
    } else {
        Path::new("mod/src/main/resources/tree_library")
    };
    fs::create_dir_all(out).expect("library folder");
    let mut total = 0usize;
    for sp in builtin_species() {
        let wood = WOODS.iter().position(|w| *w == sp.wood).unwrap_or(0);
        let leaf = LEAVES.iter().position(|l| *l == sp.leaf).unwrap_or(0);
        let mut variants = Vec::new();
        for (c, &k) in SIZES.iter().enumerate() {
            for v in 0..VARIANTS {
                let mut sized: Species = sp.clone();
                sized.shape.height_m *= k;
                sized.shape.trunk_cm *= k.powf(1.3);
                let t = grow_one(&sized, 1.0, c as u64 * 100 + v);
                let mut palette: Vec<String> = Vec::new();
                let mut blocks: Vec<i32> = Vec::new();
                for (p, vox) in &t.voxels {
                    let state = match *vox {
                        Voxel::Wood { thickness, conn, diag } => State::branch(wood, thickness, conn, diag),
                        Voxel::Log => State::log(wood),
                        Voxel::Leaves { distance, facing } => State::foliage(leaf, distance, 0, facing),
                        Voxel::Cactus { conn, thin } => State::saguaro(conn, thin),
                    };
                    let s = state_string(state);
                    let i = palette.iter().position(|q| *q == s).unwrap_or_else(|| {
                        palette.push(s);
                        palette.len() - 1
                    });
                    blocks.extend([p[0] as i32, p[1] as i32, p[2] as i32, i as i32]);
                }
                total += t.voxels.len();
                variants.push(serde_json::json!({ "palette": palette, "blocks": blocks }));
            }
        }
        let file = serde_json::json!({ "species": sp.id, "name": sp.name, "variants": variants });
        fs::write(out.join(format!("{}.json", sp.id)), serde_json::to_string(&file).unwrap()).expect("write");
    }
    println!("wrote {} species, {total} blocks", builtin_species().len());
}
