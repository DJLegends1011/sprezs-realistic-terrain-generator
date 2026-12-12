//! A top-down picture of a whole world, with statistics, to compare generations side by side.
//!
//!     cargo run -p terrain-core --release --example overview -- settings.json out.png [stride] [area=x0,z0,size] [roll=seed] [path=value ...]
//!
//! `settings.json` is a `Settings` value, or any JSON with one under `"settings"` (an
//! export's `terrain_tool.json`, the tuner's state file), or a biome blueprint (its own
//! continent if it starts one, else its test continent, with only that biome), or `default`
//! for a new world. Overrides use the settings
//! JSON paths, e.g. `continent.size_blocks=4096 palette.0.inputs.relief_m=300`. `roll=seed` draws
//! a blueprint's continent as a new one of it on that seed (its ranges rolled, as the tuner's
//! new continents are). Region borders are drawn darker.

use std::fs::File;
use std::io::BufWriter;

use serde_json::Value;
use terrain_core::{default_palette, generate_area_strided, Continent, ContinentRecipe, Settings};

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let mut s = if args[1] == "default" {
        Settings::default()
    } else {
        let v: Value = serde_json::from_str(&std::fs::read_to_string(&args[1]).expect("settings file")).expect("JSON");
        if let (Some(b), Some(t)) = (v.get("biome"), v.get("test")) {
            let mut s =
                Settings { palette: vec![serde_json::from_value(b.clone()).expect("biome")], ..Settings::default() };
            if let (Some(seed), Some(cont)) = (args.iter().find_map(|a| a.strip_prefix("roll=")), v.get("continent")) {
                let recipe = ContinentRecipe {
                    biome: serde_json::from_value(b.clone()).expect("biome"),
                    continent: serde_json::from_value(cont.clone()).expect("continent"),
                    world: v
                        .get("world")
                        .map(|w| serde_json::from_value(w.clone()).expect("world"))
                        .unwrap_or_default(),
                    ranges: v
                        .get("ranges")
                        .map(|r| serde_json::from_value(r.clone()).expect("ranges"))
                        .unwrap_or_default(),
                    example: None,
                };
                s = recipe.roll(seed.parse().expect("roll=seed"));
            } else if let Some(cont) = v.get("continent") {
                s.continent = serde_json::from_value(cont.clone()).expect("continent");
                if let Some(w) = v.get("world") {
                    s.world = serde_json::from_value(w.clone()).expect("world");
                }
                s.seed = v["seed"].as_u64().unwrap_or(1907) as u32;
            } else {
                s.seed = t["seed"].as_u64().unwrap_or(1907) as u32;
                s.continent.size_blocks = t["size_blocks"].as_f64().unwrap_or(2048.0) as f32;
                s.continent.land_fraction = t["land_fraction"].as_f64().unwrap_or(0.5) as f32;
            }
            s
        } else {
            serde_json::from_value(v.get("settings").cloned().unwrap_or(v)).expect("settings")
        }
    };
    let stride: i32 = args.get(3).and_then(|a| a.parse().ok()).unwrap_or(2);
    if s.palette.is_empty() && s.regions.is_empty() {
        s.palette = default_palette();
    }
    let mut json = serde_json::to_value(&s).unwrap();
    let mut area: Option<(i32, i32, f32)> = None;
    for o in args.iter().skip(4) {
        if o.starts_with("roll=") {
            continue;
        }
        if let Some(a) = o.strip_prefix("area=") {
            let v: Vec<f32> = a.split(',').map(|p| p.parse().expect("area=x0,z0,size")).collect();
            area = Some((v[0] as i32, v[1] as i32, v[2]));
            continue;
        }
        let (path, value) = o.split_once('=').expect("override is path=value");
        let mut at = &mut json;
        for key in path.split('.') {
            at = match key.parse::<usize>() {
                Ok(i) if at.is_array() => at.get_mut(i),
                _ => at.get_mut(key),
            }
            .unwrap_or_else(|| panic!("no setting {path}"));
        }
        *at = serde_json::from_str(value).unwrap_or(Value::String(value.into()));
    }
    s = serde_json::from_value(json).expect("settings after overrides");
    let c = Continent::build(&s);
    let (x0, z0, size) = area.unwrap_or((0, 0, c.size()));
    let w = (size / stride as f32).ceil() as usize;
    let a = generate_area_strided(&c, &s, x0, z0, w, w, stride);
    let st = &c.stats;
    println!(
        "continent {}² × {} in {:.1} s · peak Y {:.0} · {} river segments · lakes {} of {} ({} smaller), {} at river sources, {} lake cells",
        c.n, c.cell, st.ms / 1000.0, st.max_y, st.river_segments, st.lakes_placed, st.lakes_requested, st.lakes_reduced, st.source_lakes, st.lake_cells
    );
    for r in &c.region_stats {
        println!(
            "  region {} {}: {:.1} km², lakes {} of {} ({} smaller), {} sources, {:.0} ms",
            r.id, r.name, r.land_km2, r.lakes_placed, r.lakes_requested, r.lakes_reduced, r.source_lakes, r.ms
        );
    }
    println!(
        "area {}² at stride {stride}: Y {:.0}–{:.0}, mean slope {:.1}°, water {:.1}%, held {:.3}%, lifted {:.3}%",
        w,
        a.stats.min_y,
        a.stats.max_y,
        a.stats.mean_slope_deg,
        100.0 * a.stats.water_fraction,
        100.0 * a.stats.held_fraction,
        100.0 * a.stats.lifted_fraction
    );
    // Material colours roughly as they look in game; water blue, darker with depth.
    let colours: [[f32; 3]; 24] = [
        [96.0, 150.0, 70.0],
        [128.0, 128.0, 128.0],
        [240.0, 240.0, 245.0],
        [218.0, 205.0, 160.0],
        [190.0, 110.0, 60.0],
        [140.0, 134.0, 128.0],
        [60.0, 58.0, 60.0],
        [100.0, 84.0, 64.0],
        [120.0, 96.0, 80.0],
        [110.0, 128.0, 70.0],
        [130.0, 100.0, 70.0],
        [110.0, 112.0, 112.0],
        [104.0, 110.0, 96.0],
        [170.0, 90.0, 50.0],
        [150.0, 70.0, 40.0],
        [235.0, 235.0, 228.0],
        [90.0, 140.0, 64.0],
        [160.0, 110.0, 95.0],
        [222.0, 218.0, 205.0],
        [150.0, 150.0, 146.0],
        [252.0, 252.0, 250.0],
        [150.0, 185.0, 235.0],
        [225.0, 110.0, 140.0],
        [214.0, 196.0, 140.0],
    ];
    let owner: Vec<usize> = (0..w * w)
        .map(|i| c.region_at((x0 + (i % w) as i32 * stride) as f32, (z0 + (i / w) as i32 * stride) as f32))
        .collect();
    let mut px = vec![0u8; w * w * 4];
    let surf = |i: usize| if a.water[i].is_finite() { a.water[i] } else { a.top[i] };
    for z in 0..w {
        for x in 0..w {
            let i = z * w + x;
            let (west, north) = (if x > 0 { i - 1 } else { i }, if z > 0 { i - w } else { i });
            let shade =
                (1.0 + 0.6 / stride as f32 * ((surf(i) - surf(west)) + (surf(i) - surf(north)))).clamp(0.45, 1.7);
            let c = if a.water[i].is_finite() {
                let d = ((a.water[i] - a.top[i]) / 10.0).clamp(0.0, 1.0);
                if a.water[i] <= c.sea {
                    [40.0, 80.0 - 30.0 * d, 170.0 - 40.0 * d]
                } else {
                    [50.0, 115.0 - 30.0 * d, 215.0 - 40.0 * d]
                }
            } else {
                let b = colours[(a.mat[i] as usize).min(colours.len() - 1)];
                let edge = (x > 0 && owner[i - 1] != owner[i]) || (z > 0 && owner[i - w] != owner[i]);
                let k = if edge { 0.55 } else { 1.0 };
                [b[0] * shade * k, b[1] * shade * k, b[2] * shade * k]
            };
            px[i * 4..i * 4 + 4].copy_from_slice(&[
                c[0].clamp(0.0, 255.0) as u8,
                c[1].clamp(0.0, 255.0) as u8,
                c[2].clamp(0.0, 255.0) as u8,
                255,
            ]);
        }
    }
    let mut enc = png::Encoder::new(BufWriter::new(File::create(&args[2]).unwrap()), w as u32, w as u32);
    enc.set_color(png::ColorType::Rgba);
    enc.set_depth(png::BitDepth::Eight);
    enc.write_header().unwrap().write_image_data(&px).unwrap();
}
