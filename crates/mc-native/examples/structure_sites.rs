//! Lists the structures of a world's continents near its origin: each continent's recipe, its
//! sites (kind, centre in world blocks, pieces), and how long planning took.
//!
//!     cargo run --release -p mc-native --example structure_sites -- <seed> [radius in cells] [kind] [recipe]
//!
//! With a recipe's name, the world has only continents of that recipe (or of those recipes,
//! their names separated by `|`).

use std::time::Instant;

use terrain_native::{builtin_world_json, Gen, WorldDef};

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let seed: i64 = args.get(1).and_then(|s| s.parse().ok()).unwrap_or(1907);
    let r: i32 = args.get(2).and_then(|s| s.parse().ok()).unwrap_or(2);
    let only = args.get(3).cloned();
    let mut def: WorldDef = serde_json::from_str(&builtin_world_json()).unwrap();
    let only = only.filter(|o| o != "-");
    // As a world made now has it.
    def.generation = 1;
    if let Some(recipes) = args.get(4) {
        let names: Vec<&str> = recipes.split('|').collect();
        for r in def.recipes.iter_mut() {
            r.weight = if names.contains(&r.name.as_str()) { 1.0 } else { 0.0 };
        }
    }
    let g = Gen::new(def, seed, -64, 1088);
    let lib = mc_export::structures::library();
    println!("library: {} templates, {} kinds, {} states", lib.templates.len(), lib.kinds.len(), lib.palette.len());
    for j in -r..=r {
        for i in -r..=r {
            let t = Instant::now();
            let Some((b, k)) = g.built_cell(i, j) else { continue };
            let ms = t.elapsed().as_millis();
            let name = &g.names()[k];
            if b.sites.is_empty() && only.is_some() {
                continue;
            }
            println!(
                "cell {i},{j}: {name} ({} blocks, origin {},{}) {ms} ms, {} sites",
                b.size,
                b.ox,
                b.oz,
                b.sites.len()
            );
            for s in &b.sites {
                let kind = &lib.kinds[s.kind];
                if only.as_ref().is_some_and(|o| o != &kind.id) {
                    continue;
                }
                let names: Vec<&str> = s.pieces.iter().map(|p| lib.templates[p.t as usize].name.as_str()).collect();
                println!(
                    "   {} at {} {} {} (bounds {}x{} from {},{}): {} pieces, {} ground, {} blocks: {}",
                    kind.id,
                    s.center[0] + b.ox,
                    s.y,
                    s.center[1] + b.oz,
                    s.bounds[2] - s.bounds[0] + 1,
                    s.bounds[3] - s.bounds[1] + 1,
                    s.bounds[0] + b.ox,
                    s.bounds[1] + b.oz,
                    s.pieces.len(),
                    s.ground.len(),
                    s.blocks.len(),
                    names.iter().take(12).copied().collect::<Vec<_>>().join(", ")
                );
                // Where its NPCs would stand (inside, mostly), for views of its rooms.
                for p in &s.pieces {
                    let t = &lib.templates[p.t as usize];
                    for a in t.anchors.iter().filter(|a| a.name != "door") {
                        let (x, z) = p.world(a.pos[0], a.pos[2]);
                        let f = p.facing(a.facing);
                        println!(
                            "      {} {} {} {} {} {} in {}",
                            a.name,
                            a.role.as_deref().unwrap_or("-"),
                            x + b.ox,
                            p.at[1] + a.pos[1],
                            z + b.oz,
                            ["north", "east", "south", "west", "-"][f.min(4) as usize],
                            t.name
                        );
                    }
                }
                // The first piece's door (where its front faces), for views of it.
                if let Some(p) = s.pieces.first() {
                    let t = &lib.templates[p.t as usize];
                    if let Some(a) = t.anchor("door") {
                        let (x, z) = p.world(a.pos[0], a.pos[2]);
                        let f = p.facing(a.facing);
                        println!(
                            "      door {} {} {} {} (turned {}, anchor facing {})",
                            x + b.ox,
                            p.at[1] + a.pos[1],
                            z + b.oz,
                            ["north", "east", "south", "west", "-"][f.min(4) as usize],
                            p.rot,
                            a.facing
                        );
                    }
                }
            }
        }
    }
}
