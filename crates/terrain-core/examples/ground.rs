//! The ground plants of one biome from above, with how much of the ground each covers, to tune
//! plant habitats without a game.
//!
//!     cargo run -p terrain-core --release --example ground -- <biome> out.png [size] [plant:share[:hardy],...]
//!
//! Takes a built-in biome's id and draws a `size` square (256 by default) around the middle of
//! its test continent: a 2 km island of that biome. Plants listed after the size are set to
//! those shares (added if the biome hasn't them; `hardy` as the Customize screen adds them). Bare ground is grey (darker for rock),
//! water blue, tree crowns dark green, and each plant its own colour.

use std::fs::File;
use std::io::BufWriter;

use terrain_core::flora::{builtin_plants, ground_cover, plant, Voxel, MAX_REACH};
use terrain_core::{builtin, generate_area, Continent, Material, Settings};

/// A colour per plant id, roughly its own.
fn colour(id: &str) -> [u8; 3] {
    match id {
        "short_grass" => [120, 170, 70],
        "tall_grass" => [90, 150, 50],
        "fern" => [40, 120, 60],
        "large_fern" => [20, 95, 45],
        "bush" => [70, 110, 40],
        "leaf_litter" => [170, 110, 50],
        "moss_carpet" => [100, 140, 40],
        "brown_mushroom" => [140, 100, 80],
        "firefly_bush" => [230, 230, 90],
        "wildflowers" => [240, 200, 60],
        "poppy" => [220, 40, 40],
        "oxeye_daisy" => [250, 250, 250],
        "cornflower" => [70, 100, 230],
        "dandelion" => [250, 220, 30],
        "short_dry_grass" => [200, 180, 110],
        "tall_dry_grass" => [180, 150, 80],
        "dead_bush" => [130, 90, 50],
        "heather" => [170, 90, 160],
        "cotton_grass" => [235, 235, 225],
        "lily_pad" => [40, 160, 70],
        "meadow_grass" => [110, 165, 65],
        "tall_meadow_grass" => [85, 145, 50],
        "golden_grass" => [205, 185, 110],
        "tall_golden_grass" => [185, 160, 90],
        "bracken" => [60, 130, 50],
        "dead_bracken" => [165, 110, 55],
        "bilberry" => [45, 90, 60],
        "sedge" => [75, 105, 60],
        "reeds" => [150, 160, 90],
        "lupine" => [120, 100, 220],
        "water_lily" => [235, 235, 235],
        _ => [255, 0, 255],
    }
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let id = args.get(1).expect("biome id");
    let out = args.get(2).cloned().unwrap_or_else(|| "ground.png".into());
    let size: usize = args.get(3).and_then(|a| a.parse().ok()).unwrap_or(256);
    let mut b = builtin(id).expect("no such built-in biome");
    b.engine.erosion_steps = 30.0;
    for spec in args.get(4).map(|a| a.split(',').collect::<Vec<_>>()).unwrap_or_default() {
        let parts: Vec<&str> = spec.split(':').collect();
        let share: f32 = parts.get(1).and_then(|v| v.parse().ok()).unwrap_or(0.01);
        let hardy = parts.get(2) == Some(&"hardy");
        match b.plants.iter_mut().find(|c| c.plant == parts[0]) {
            Some(c) => c.share = share,
            None => b.plants.push(terrain_core::flora::PlantChoice { plant: parts[0].into(), share, hardy }),
        }
    }
    let mut s = Settings { palette: vec![b], ..Settings::default() };
    s.continent.size_blocks = 2048.0;
    s.continent.cell_blocks = 16.0;
    let c = Continent::build(&s);
    let [fx, fz] = c.stats.focus;
    let m = MAX_REACH + 2;
    let (x0, z0) = (fx as i32 - size as i32 / 2 - m, fz as i32 - size as i32 / 2 - m);
    let gw = size + 2 * m as usize;
    let area = generate_area(&c, &s, x0, z0, gw, gw);
    let trees = plant(&c, &s, &area);
    let cover = ground_cover(&c, &s, &area, &trees);
    let plants = builtin_plants();

    let mut crowns = vec![false; gw * gw];
    for t in &trees {
        for (p, v) in t.voxels() {
            let (x, z) = (p[0] - x0, p[2] - z0);
            if matches!(v, Voxel::Leaves { .. }) && x >= 0 && z >= 0 && (x as usize) < gw && (z as usize) < gw {
                crowns[z as usize * gw + x as usize] = true;
            }
        }
    }
    const PX: usize = 3;
    let w = size * PX;
    let mut img = vec![255u8; w * w * 4];
    let mut counts = vec![0usize; plants.len()];
    let (mut dry, mut covered) = (0usize, 0usize);
    for z in 0..size {
        for x in 0..size {
            let i = (z + m as usize) * gw + x + m as usize;
            let mat = Material::from_u8(area.mat[i]);
            let mut col = match mat {
                Material::Grass
                | Material::Downs
                | Material::Moor
                | Material::Marsh
                | Material::CoarseDirt
                | Material::Mud => [150, 140, 120],
                Material::Sand | Material::RedSand => [210, 190, 150],
                _ => [110, 110, 110],
            };
            if area.water[i].is_finite() {
                col = [60, 100, 180];
            } else {
                dry += 1;
            }
            if let Some(g) = cover[i] {
                col = colour(&plants[g.plant as usize].id);
                counts[g.plant as usize] += 1;
                covered += 1;
            }
            // Crowns over the ground, half see-through.
            if crowns[i] {
                col = [col[0] / 3, col[1] / 3 + 40, col[2] / 3];
            }
            for dy in 0..PX {
                for dx in 0..PX {
                    let o = ((z * PX + dy) * w + x * PX + dx) * 4;
                    img[o..o + 3].copy_from_slice(&col);
                }
            }
        }
    }
    println!("{id}: {} trees, {covered} plants on {dry} dry columns", trees.len());
    let mut mats = vec![0usize; terrain_core::MATERIAL_NAMES.len()];
    for z in 0..size {
        for x in 0..size {
            let i = (z + m as usize) * gw + x + m as usize;
            if !area.water[i].is_finite() {
                mats[area.mat[i] as usize] += 1;
            }
        }
    }
    let ground: Vec<String> = (0..mats.len())
        .filter(|&k| mats[k] > 0)
        .map(|k| format!("{} {:.0}%", terrain_core::MATERIAL_NAMES[k], 100.0 * mats[k] as f32 / dry.max(1) as f32))
        .collect();
    println!("  ground: {}", ground.join(", "));
    let mut order: Vec<usize> = (0..plants.len()).filter(|&k| counts[k] > 0).collect();
    order.sort_by_key(|&k| std::cmp::Reverse(counts[k]));
    for k in order {
        println!(
            "  {:16} {:6} ({:.1}% of dry ground)",
            plants[k].id,
            counts[k],
            100.0 * counts[k] as f32 / dry.max(1) as f32
        );
    }
    let mut enc = png::Encoder::new(BufWriter::new(File::create(&out).unwrap()), w as u32, w as u32);
    enc.set_color(png::ColorType::Rgba);
    enc.set_depth(png::BitDepth::Eight);
    enc.write_header().unwrap().write_image_data(&img).unwrap();
}
