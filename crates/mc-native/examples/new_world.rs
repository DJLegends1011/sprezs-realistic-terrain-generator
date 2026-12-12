//! Writes an empty save whose overworld is the mod's world of continents, for testing it in the
//! dev client (the game generates every chunk as players come near it).
//!
//!     cargo run -p mc-native --release --example new_world -- <saves dir> <name> [seed] [survival] [vanilla] [builtin]
//!
//! With `builtin` the save keeps the built-in continents as its definition; without, the game
//! gives it the tuner's (the dev client's `config/terraintool/world.json`) if there is one.
//! With `only=<recipe name>` (and `builtin`) its continents are all of that recipe (or of
//! those recipes, their names separated by `|`). With `terrain=blocky` or `terrain=vanilla` (and
//! `builtin`) its terrain is that (vanilla blocks' trees `trees=logs|leafy|fences`, the
//! definition's `vanilla_trees`).
//! Also prints where players will appear (the generator's spawn), so a tour can look there.

use std::path::PathBuf;

use mc_export::{write_world_with, McVersion};
use terrain_native::{builtin_world_json, Gen, WorldDef, NEWEST_GENERATION};

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let saves = PathBuf::from(args.get(1).expect("saves dir"));
    let name = args.get(2).cloned().unwrap_or_else(|| "Continents".into());
    let seed: i64 = args.get(3).and_then(|s| s.parse().ok()).unwrap_or(1907);
    let creative = !args.iter().any(|a| a == "survival");
    let vanilla = args.iter().any(|a| a == "vanilla");
    let mc = McVersion {
        data_version: 5023,
        name: "26.3".into(),
        pack_format: 121,
        overworld_dimension: Some(
            include_str!("../../../mod/common/src/main/resources/data/terraintool/dimension_type/overworld.json")
                .to_string(),
        ),
    };
    let dir = write_world_with(&saves, &name, seed, creative, &mc, vanilla).expect("write the save");
    if args.iter().any(|a| a == "builtin") {
        std::fs::create_dir_all(dir.join("terraintool")).expect("the save's terraintool folder");
        let mut def: WorldDef = serde_json::from_str(&builtin_world_json()).expect("the built-in world");
        // As a world made now has it.
        def.generation = NEWEST_GENERATION;
        if let Some(t) = args.iter().find_map(|a| a.strip_prefix("terrain=")) {
            def.terrain = serde_json::from_str(&format!("\"{t}\"")).expect("terrain=smooth, blocky or vanilla");
            def.vanilla_trees = args
                .iter()
                .find_map(|a| a.strip_prefix("trees="))
                .map(|t| serde_json::from_str(&format!("\"{t}\"")).expect("trees=logs, leafy or fences"));
        }
        if let Some(only) = args.iter().find_map(|a| a.strip_prefix("only=")) {
            let names: Vec<&str> = only.split('|').collect();
            for r in def.recipes.iter_mut() {
                r.weight = if names.contains(&r.name.as_str()) { 1.0 } else { 0.0 };
            }
        }
        std::fs::write(dir.join("terraintool").join("world.json"), serde_json::to_string(&def).unwrap())
            .expect("the save's definition");
    }
    let def: WorldDef = match std::fs::read_to_string(dir.join("terraintool").join("world.json")) {
        Ok(t) => serde_json::from_str(&t).unwrap_or_default(),
        Err(_) => WorldDef::default(),
    };
    let g = Gen::new(def, seed, -64, 1088);
    let s = g.spawn();
    println!("{}", dir.display());
    println!("spawn {} {} {}", s[0], s[1], s[2]);
    println!("{}", g.describe(s[0], s[2]));
}
