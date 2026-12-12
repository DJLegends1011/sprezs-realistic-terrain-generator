//! Exports the default continent around its main river and prints timings.
//!
//!     cargo run -p mc-export --release --example export_world -- <saves_dir> [size] [1.21.5|26.3] [layers|mod] [name]
//!
//! `layers` writes partial heights as SRTG's layer blocks (26.3 only); `mod`
//! does that and plants the biomes' trees and ground plants too.
//! `TT_SETTINGS=settings.json` uses saved settings instead of the default world,
//! `TT_BIOME=white_mountains` a 2 km island of one built-in biome, and `TT_AT=lake` centres
//! the export on the first lake the water rules made, `TT_AT=x,z` on that block.

use std::path::PathBuf;

use mc_export::{export, ExportOptions, McVersion};
use terrain_core::{builtin, generate_area, Continent, Settings};

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let saves = PathBuf::from(args.get(1).expect("saves dir"));
    let size: i32 = args.get(2).map(|s| s.parse().unwrap()).unwrap_or(1024);
    let mc = match args.get(3).map(String::as_str) {
        Some("26.3") => McVersion {
            data_version: 5023,
            name: "26.3".into(),
            pack_format: 121,
            overworld_dimension: Some(
                include_str!("../../../mod/common/src/main/resources/data/terraintool/dimension_type/overworld.json")
                    .to_string(),
            ),
        },
        _ => McVersion { data_version: 4325, name: "1.21.5".into(), pack_format: 71, overworld_dimension: None },
    };
    let layer_blocks = args.get(4).is_some_and(|a| a == "layers" || a == "mod");
    let trees = args.get(4).is_some_and(|a| a == "mod");
    let s: Settings = match std::env::var("TT_SETTINGS") {
        Ok(path) => {
            let v: serde_json::Value =
                serde_json::from_str(&std::fs::read_to_string(path).expect("settings file")).expect("JSON");
            serde_json::from_value(v.get("settings").cloned().unwrap_or(v)).expect("settings")
        }
        Err(_) => match std::env::var("TT_BIOME") {
            Ok(id) => {
                let mut s =
                    Settings { palette: vec![builtin(&id).expect("no such built-in biome")], ..Settings::default() };
                s.continent.size_blocks = 2048.0;
                s.continent.cell_blocks = 16.0;
                s
            }
            Err(_) => Settings::default(),
        },
    };
    let t = std::time::Instant::now();
    let c = Continent::build(&s);
    println!("continent {:.1} s", t.elapsed().as_secs_f64());
    let [fx, fz] = match std::env::var("TT_AT").as_deref() {
        Ok("lake") => *c.lake_outlets.first().expect("no lakes"),
        Ok(at) if at.contains(',') => {
            let v: Vec<f32> = at.split(',').map(|p| p.trim().parse().expect("TT_AT=x,z")).collect();
            [v[0], v[1]]
        }
        _ => c.stats.focus,
    };
    let opts = ExportOptions {
        saves_dir: saves,
        name: args.get(5).cloned().unwrap_or_else(|| "TerrainToolTest".into()),
        x0: fx as i32 - size / 2,
        z0: fz as i32 - size / 2,
        size,
        creative: true,
        mc,
        layer_blocks,
        trees,
        plants: trees,
        // TT_STRUCTURES=<recipe name> (or "-" for its biomes' names only) builds its structures.
        structures: std::env::var("TT_STRUCTURES").ok().map(|n| if n == "-" { Vec::new() } else { vec![n] }),
    };
    let r = export(&c, &s, &opts, &|d, t| eprint!("\rregion {d}/{t}")).unwrap();
    eprintln!();
    if let Some(recipes) = &opts.structures {
        // Where they stand (planned again, as the export did), for a look at them.
        let biomes = c.region_biomes(&s);
        let mut names: Vec<&str> = recipes.iter().map(|n| n.as_str()).collect();
        names.extend(biomes.iter().map(|b| b.name.as_str()));
        let rates = mc_export::structures::plan::Rates { enabled: true, rates: Default::default(), generation: 1 };
        let lib = mc_export::structures::library();
        for site in mc_export::structures::plan::plan_continent(&c, &s, &names, s.seed as u64, c.sea, &rates, &[]) {
            let b = site.bounds;
            println!(
                "structure {} at {} {} {} (bounds {},{} to {},{})",
                lib.kinds[site.kind].id, site.center[0], site.y, site.center[1], b[0], b[1], b[2], b[3]
            );
        }
    }
    println!("{r:#?}");
    println!("{:.1} MB, {:.1} s", r.bytes as f64 / 1e6, r.ms / 1000.0);

    // A spot to look at partial blocks from: the grass column nearest the middle whose
    // 9×9 surroundings are all dry, layered grass, within 256 blocks of it (the whole area at
    // once took 11 GB for an 8 km export).
    let n = size.min(512) as usize;
    let (sx0, sz0) = (opts.x0 + (size - n as i32) / 2, opts.z0 + (size - n as i32) / 2);
    let a = generate_area(&c, &s, sx0, sz0, n, n);
    let layered = |i: usize| a.mat[i] == 0 && !a.water[i].is_finite() && a.top[i].fract() != 0.0;
    let spot = (4..n - 4)
        .flat_map(|z| (4..n - 4).map(move |x| (x, z)))
        .filter(|&(x, z)| (z - 4..=z + 4).all(|zz| (x - 4..=x + 4).all(|xx| layered(zz * n + xx))))
        .min_by_key(|&(x, z)| (x as i64 - n as i64 / 2).pow(2) + (z as i64 - n as i64 / 2).pow(2));
    if let Some((x, z)) = spot {
        println!("layered grass at {} {:.3} {}", sx0 + x as i32, a.top[z * n + x], sz0 + z as i32);
    }
    // And the tallest tree near the middle, to look at.
    if trees {
        let (mx, mz) = (opts.x0 + size / 2, opts.z0 + size / 2);
        let near = terrain_core::flora::plant(&c, &s, &generate_area(&c, &s, mx - 48, mz - 48, 96, 96));
        if let Some(t) = near.iter().max_by_key(|t| t.model.height) {
            println!(
                "tallest tree near the middle: {} {} {} ({} wood, {} leaves, {} blocks tall)",
                t.x, t.y, t.z, t.wood, t.leaf, t.model.height
            );
        }
    }
}
