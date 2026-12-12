//! Draws what a structure site does to the ground round it, for checking how it blends: a map of
//! the levelled height against the land's own, a character a block (its pieces' boxes outlined).
//!
//!     cargo run --release -p mc-native --example site_ground -- <seed> <x> <z> [recipes] [cell i,j]
//!
//! (x, z) is a point in the world near the site (the site whose centre is nearest is drawn).
//! With recipes (names separated by `|`) the world has only continents of those; with a cell
//! (as structure_sites lists them) only that continent is built (else those round the origin).

use terrain_native::{builtin_world_json, Gen, WorldDef};

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let seed: i64 = args.get(1).and_then(|s| s.parse().ok()).unwrap_or(1907);
    let x: i32 = args.get(2).and_then(|s| s.parse().ok()).unwrap_or(0);
    let z: i32 = args.get(3).and_then(|s| s.parse().ok()).unwrap_or(0);
    let mut def: WorldDef = serde_json::from_str(&builtin_world_json()).unwrap();
    if let Some(recipes) = args.get(4).filter(|r| !r.is_empty() && r.as_str() != "-") {
        let names: Vec<&str> = recipes.split('|').collect();
        for r in def.recipes.iter_mut() {
            r.weight = if names.contains(&r.name.as_str()) { 1.0 } else { 0.0 };
        }
    }
    let g = Gen::new(def, seed, -64, 1088);
    let lib = mc_export::structures::library();
    // The site nearest (x, z) on the continents round it.
    let mut best: Option<(i64, std::sync::Arc<terrain_native::Built>, usize)> = None;
    let cells: Vec<(i32, i32)> = match args.get(5).and_then(|c| c.split_once(',')) {
        Some((i, j)) => vec![(i.parse().unwrap_or(0), j.parse().unwrap_or(0))],
        None => (-6..=6).flat_map(|j| (-6..=6).map(move |i| (i, j))).collect(),
    };
    for &(i, j) in &cells {
        {
            let Some((b, _)) = g.built_cell(i, j) else { continue };
            for (si, s) in b.sites.iter().enumerate() {
                let (sx, sz) = (s.center[0] + b.ox, s.center[1] + b.oz);
                let d = ((sx - x) as i64).pow(2) + ((sz - z) as i64).pow(2);
                if best.as_ref().is_none_or(|bb| d < bb.0) {
                    best = Some((d, b.clone(), si));
                }
            }
        }
    }
    let Some((_, b, si)) = best else {
        println!("no site near {x},{z}");
        return;
    };
    let s = &b.sites[si];
    let kind = &lib.kinds[s.kind];
    let [x0, z0, x1, z1] = s.bounds;
    let (w, h) = ((x1 - x0 + 1) as usize, (z1 - z0 + 1) as usize);
    let area = terrain_core::generate_area(&b.continent, &b.settings, x0, z0, w, h);
    println!("{} at {} {} {} (y {}), {}x{}", kind.id, s.center[0] + b.ox, s.y, s.center[1] + b.oz, s.y, w, h);
    let mut boxes = vec![false; w * h];
    for p in &s.pieces {
        let pb = p.bounds(&lib.templates[p.t as usize]);
        for zz in pb[1].max(z0)..=pb[3].min(z1) {
            for xx in pb[0].max(x0)..=pb[2].min(x1) {
                let k = (zz - z0) as usize * w + (xx - x0) as usize;
                if xx == pb[0] || xx == pb[2] || zz == pb[1] || zz == pb[3] {
                    boxes[k] = true;
                }
            }
        }
    }
    let mut rows = Vec::new();
    for zz in 0..h {
        let mut row = String::new();
        for xx in 0..w {
            let k = zz * w + xx;
            let nat = area.top[k];
            let gnd = s.ground.get(&(x0 + xx as i32, z0 + zz as i32));
            let top = gnd.filter(|g| g.flags & mc_export::structures::plan::MOVED != 0).map(|g| g.top);
            let d = top.map(|t| t - nat).unwrap_or(0.0);
            let c = match top {
                None => '.',
                Some(_) if d.abs() < 0.5 => '=',
                Some(_) if d > 0.0 => {
                    let n = (d / 2.0).ceil() as u32;
                    if n >= 10 {
                        '#'
                    } else {
                        char::from_digit(n, 10).unwrap()
                    }
                }
                Some(_) => {
                    let n = (-d / 2.0).ceil() as u32;
                    if n >= 26 {
                        '@'
                    } else {
                        (b'a' + n as u8 - 1) as char
                    }
                }
            };
            row.push(if boxes[k] && c == '.' { '+' } else { c });
        }
        rows.push(row);
    }
    println!("(. the land's own, + its pieces' boxes; = levelled within half a block of the land; 1-9 raised by 2s, # more; a-z lowered by 2s)");
    for r in rows {
        println!("{r}");
    }
}
