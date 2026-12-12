//! River diagnostics for a saved tuner settings file: generates block areas along rivers and
//! at river mouths, prints how often water is held up by walls or rivers raise the ground,
//! and writes top-down pictures of a few of the areas.
//!
//!     cargo run -p terrain-core --release --example rivers -- settings.json [out_dir] [x0,z0 ...]
//!
//! With corners given, only those `SIZE`² areas are drawn (to compare the same places across
//! changes); otherwise areas at river mouths and along rivers are picked automatically.
//!
//! `settings.json` is a `Settings` value, or any JSON with one under `"settings"`, e.g. the tuner's
//! `%APPDATA%\dev.terraintool.tuner\state.json`.

use std::fs::File;
use std::io::BufWriter;
use std::path::Path;

use terrain_core::{generate_area, Area, Continent, Settings};

const SIZE: usize = 160;

fn picture(a: &Area, sea: f32) -> Vec<u8> {
    // Material colours roughly as they look in game; water blue, darker with depth.
    let colours: [[f32; 3]; 18] = [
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
    ];
    let (w, h) = (a.w, a.h);
    let mut px = vec![0u8; w * h * 4];
    for z in 0..h {
        for x in 0..w {
            let i = z * w + x;
            let t = a.top[i];
            let at = |dx: i64, dz: i64| {
                let (xx, zz) =
                    ((x as i64 + dx).clamp(0, w as i64 - 1) as usize, (z as i64 + dz).clamp(0, h as i64 - 1) as usize);
                let j = zz * w + xx;
                if a.water[j].is_finite() {
                    a.water[j]
                } else {
                    a.top[j]
                }
            };
            let here = if a.water[i].is_finite() { a.water[i] } else { t };
            let shade = (1.0 + 0.25 * ((here - at(-1, 0)) + (here - at(0, -1)))).clamp(0.5, 1.6);
            let c = if a.held[i] != 0 {
                [255.0, 30.0, 30.0] // ground raised to hold water in: a wall
            } else if a.water[i].is_finite() {
                let d = ((a.water[i] - t) / 8.0).clamp(0.0, 1.0);
                let ocean = a.water[i] <= sea;
                if ocean {
                    [40.0, 80.0 - 30.0 * d, 170.0 - 40.0 * d]
                } else {
                    [50.0, 110.0 - 30.0 * d, 210.0 - 40.0 * d]
                }
            } else {
                let b = colours[(a.mat[i] as usize).min(colours.len() - 1)];
                [b[0] * shade, b[1] * shade, b[2] * shade]
            };
            px[i * 4..i * 4 + 4].copy_from_slice(&[
                c[0].clamp(0.0, 255.0) as u8,
                c[1].clamp(0.0, 255.0) as u8,
                c[2].clamp(0.0, 255.0) as u8,
                255,
            ]);
        }
    }
    px
}

fn write_png(path: &Path, w: usize, h: usize, rgba: &[u8]) {
    let mut enc = png::Encoder::new(BufWriter::new(File::create(path).unwrap()), w as u32, h as u32);
    enc.set_color(png::ColorType::Rgba);
    enc.set_depth(png::BitDepth::Eight);
    enc.write_header().unwrap().write_image_data(rgba).unwrap();
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let v: serde_json::Value =
        serde_json::from_str(&std::fs::read_to_string(&args[1]).expect("settings file")).expect("JSON");
    let s: Settings = serde_json::from_value(v.get("settings").cloned().unwrap_or(v)).expect("settings");
    let out = args.get(2).map(Path::new);
    if let Some(o) = out {
        std::fs::create_dir_all(o).unwrap();
    }
    let c = Continent::build(&s);
    println!(
        "continent {}² × {} in {:.1} s, {} river segments, {} lake cells, lakes {} of {} placed, {} at river sources",
        c.n,
        c.cell,
        c.stats.ms / 1000.0,
        c.segs.len(),
        c.stats.lake_cells,
        c.stats.lakes_placed,
        c.stats.lakes_requested,
        c.stats.source_lakes
    );
    if let Some(o) = out {
        write_png(&o.join("continent.png"), c.n, c.n, &c.map_rgba());
    }
    let corners: Vec<(f32, f32)> = args
        .iter()
        .skip(3)
        .filter_map(|a| a.split_once(","))
        .map(|(x, z)| (x.parse::<f32>().unwrap() + SIZE as f32 / 2.0, z.parse::<f32>().unwrap() + SIZE as f32 / 2.0))
        .collect();

    // Mouths: segments ending at sea level on an ocean cell. Elsewhere: every k-th segment.
    let ocean_at = |x: f32, z: f32| {
        let (cx, cz) = ((x / c.cell) as usize, (z / c.cell) as usize);
        cx < c.n && cz < c.n && c.ocean[cz * c.n + cx]
    };
    let mouths: Vec<(f32, f32)> =
        c.segs.iter().filter(|g| g.sb <= c.sea + 0.01 && ocean_at(g.bx, g.bz)).map(|g| (g.bx, g.bz)).collect();
    let step = (c.segs.len() / 12).max(1);
    let along: Vec<(f32, f32)> =
        c.segs.iter().step_by(step).map(|g| (0.5 * (g.ax + g.bx), 0.5 * (g.az + g.bz))).collect();
    let pick = |v: &[(f32, f32)], k: usize| -> Vec<(f32, f32)> {
        v.iter().step_by((v.len() / k).max(1)).take(k).copied().collect()
    };

    // Headwaters: the highest river surfaces, a few cells apart.
    let mut by_height: Vec<&terrain_core::continent::RiverSeg> = c.segs.iter().collect();
    by_height.sort_by(|a, b| b.sa.total_cmp(&a.sa));
    let mut heads: Vec<(f32, f32)> = Vec::new();
    for g in by_height {
        if heads.len() < 6 && heads.iter().all(|(x, z)| (x - g.ax).hypot(z - g.az) > 600.0) {
            heads.push((g.ax, g.az));
        }
    }
    let groups = if corners.is_empty() {
        let outlets: Vec<(f32, f32)> = c.lake_outlets.iter().map(|p| (p[0], p[1])).collect();
        vec![("mouth", pick(&mouths, 6)), ("river", pick(&along, 12)), ("head", heads), ("lake", pick(&outlets, 10))]
    } else {
        vec![("spot", corners)]
    };
    for (label, spots) in groups {
        let (mut held, mut lifted, mut cols) = (0.0f64, 0.0f64, 0usize);
        let mut raises = [0usize; 4]; // held columns raised 1, 2, 3–5, 6+ blocks
        for (k, (x, z)) in spots.iter().enumerate() {
            let (x0, z0) = (*x as i32 - SIZE as i32 / 2, *z as i32 - SIZE as i32 / 2);
            let a = generate_area(&c, &s, x0, z0, SIZE, SIZE);
            held += a.stats.held_fraction as f64;
            for &r in &a.held {
                match r {
                    0 => {}
                    1 => raises[0] += 1,
                    2 => raises[1] += 1,
                    3..=5 => raises[2] += 1,
                    _ => raises[3] += 1,
                }
            }
            lifted += a.stats.lifted_fraction as f64;
            cols += 1;
            if let Some(o) = out {
                write_png(&o.join(format!("{label}_{k}_{x0}_{z0}.png")), SIZE, SIZE, &picture(&a, c.sea));
            }
        }
        let n = cols.max(1) as f64;
        println!(
            "{label}: {} areas, held up {:.2}% (raised 1 / 2 / 3-5 / 6+ blocks: {:?}), lifted {:.2}%",
            cols,
            100.0 * held / n,
            raises,
            100.0 * lifted / n
        );
    }
}
