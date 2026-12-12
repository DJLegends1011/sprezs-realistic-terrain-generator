//! A world's continents round its spawn, as a picture: each continent's thumbnail where the
//! layout puts it, the spawn's square outlined. Prints how far apart their coasts are.
//!
//!     cargo run -p terrain-core --release --example world_map -- <out.png> [scale] [sea km] [seed] [span km] [coast spacing 0/1]

use std::time::Instant;

use terrain_core::{builtin_biomes, preview, ContinentRecipe, World, WorldRules};

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let out = args.get(1).cloned().unwrap_or_else(|| "world_map.png".into());
    let arg = |k: usize, d: f32| args.get(k).and_then(|a| a.parse().ok()).unwrap_or(d);
    let (scale, sea_km, seed, span_km, coasts) =
        (arg(2, 0.85), arg(3, 0.05), arg(4, 1907.0) as u32, arg(5, 60.0), arg(6, 1.0));
    let recipes: Vec<ContinentRecipe> = builtin_biomes()
        .into_iter()
        .filter_map(|b| {
            Some(ContinentRecipe {
                biome: b.biome,
                continent: b.continent?,
                world: b.world.unwrap_or_default(),
                ranges: b.ranges,
                example: None,
            })
        })
        .collect();
    let rules = WorldRules { continent_scale: scale, ocean_km: sea_km, coast_spacing: coasts, ..Default::default() };
    let world = World::new(seed, rules, recipes, &[]);
    let h = span_km * 500.0;
    let t = Instant::now();
    let placed = world.within(-h, -h, h, h, 2000);
    println!("{} continents laid out in {:.2} s (pitch {:.0})", placed.len(), t.elapsed().as_secs_f64(), world.pitch());
    let t = Instant::now();
    let travel = world.travel(3);
    println!(
        "travel: continent {:.0}, sea {:.0} ({} continents) in {:.2} s",
        travel.continent,
        travel.sea,
        travel.continents,
        t.elapsed().as_secs_f64()
    );
    let near = world.coast_seas(-h, -h, h, h);
    for (p, s) in &near {
        if *s < 0.9 * sea_km * 1000.0 {
            println!(
                "too near: cell {:?} (recipe {}, square {:?} side {:.0}): {:.0}",
                p.cell, p.recipe, p.origin, p.size, s
            );
        }
    }
    let mut seas: Vec<f32> = near.into_iter().map(|(_, s)| s).filter(|s| s.is_finite()).collect();
    seas.sort_by(f32::total_cmp);
    if !seas.is_empty() {
        let q = |f: f32| seas[((seas.len() - 1) as f32 * f) as usize];
        println!(
            "nearest coast to coast: min {:.0} p10 {:.0} median {:.0} p90 {:.0} max {:.0}",
            q(0.0),
            q(0.1),
            q(0.5),
            q(0.9),
            q(1.0)
        );
    }
    let px = 1024usize;
    let k = px as f32 / (2.0 * h);
    let mut img = vec![[30u8, 60, 120]; px * px];
    let mut land = vec![false; px * px];
    let t = Instant::now();
    for p in &placed {
        let side = (p.size * k).round().max(1.0) as usize;
        let w = side.clamp(32, 256);
        let Some(pv) = preview(&world.settings(p), w, &|| false) else { continue };
        let (ax, az) = (((p.origin[0] + h) * k).floor() as i64, ((p.origin[1] + h) * k).floor() as i64);
        for y in 0..side as i64 {
            for x in 0..side as i64 {
                let (sx, sz) = (ax + x, az + y);
                if sx < 0 || sz < 0 || sx >= px as i64 || sz >= px as i64 {
                    continue;
                }
                let (u, v) = ((x as usize * pv.w / side).min(pv.w - 1), (y as usize * pv.w / side).min(pv.w - 1));
                let o = 4 * (v * pv.w + u);
                let c = [pv.rgba[o], pv.rgba[o + 1], pv.rgba[o + 2]];
                let sea = c[0] == 44 && c[1] <= 84 && c[2] >= 128;
                let i = sz as usize * px + sx as usize;
                if sea {
                    continue;
                }
                img[i] = c;
                land[i] = true;
            }
        }
        if p.cell == [0, 0] {
            let (x0, z0, x1, z1) =
                (ax.max(0), az.max(0), (ax + side as i64).min(px as i64 - 1), (az + side as i64).min(px as i64 - 1));
            for x in x0..=x1 {
                img[z0 as usize * px + x as usize] = [255, 255, 255];
                img[z1 as usize * px + x as usize] = [255, 255, 255];
            }
            for z in z0..=z1 {
                img[z as usize * px + x0 as usize] = [255, 255, 255];
                img[z as usize * px + x1 as usize] = [255, 255, 255];
            }
        }
    }
    println!("painted in {:.1} s", t.elapsed().as_secs_f64());
    let file = std::fs::File::create(&out).expect("create the picture");
    let mut enc = png::Encoder::new(std::io::BufWriter::new(file), px as u32, px as u32);
    enc.set_color(png::ColorType::Rgb);
    enc.set_depth(png::BitDepth::Eight);
    let mut wr = enc.write_header().expect("png header");
    let flat: Vec<u8> = img.iter().flatten().copied().collect();
    wr.write_image_data(&flat).expect("png data");
    println!("wrote {out}");
}
