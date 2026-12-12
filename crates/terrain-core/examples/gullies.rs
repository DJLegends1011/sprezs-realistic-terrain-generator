//! Measures the fine erosion pass: renders the steepest area of a small world with gullies
//! off and on, prints how much the surface changes and writes both as hillshaded PNGs.
//!
//!     cargo run -p terrain-core --release --example gullies -- out_dir

use std::fs::File;
use std::io::BufWriter;
use std::path::Path;

use terrain_core::{default_palette, generate_area, Continent, Settings};

fn hillshade(top: &[f32], n: usize) -> Vec<u8> {
    let mut img = vec![0u8; n * n * 4];
    for z in 0..n {
        for x in 0..n {
            let at = |x: usize, z: usize| top[z.min(n - 1) * n + x.min(n - 1)];
            let gx = at(x + 1, z) - at(x.saturating_sub(1), z);
            let gz = at(x, z + 1) - at(x, z.saturating_sub(1));
            let v = (150.0 - 40.0 * (gx + gz)).clamp(0.0, 255.0) as u8;
            img[(z * n + x) * 4..][..4].copy_from_slice(&[v, v, v, 255]);
        }
    }
    img
}

fn write_png(path: &Path, n: usize, rgba: &[u8]) {
    let mut enc = png::Encoder::new(BufWriter::new(File::create(path).unwrap()), n as u32, n as u32);
    enc.set_color(png::ColorType::Rgba);
    enc.write_header().unwrap().write_image_data(rgba).unwrap();
}

fn main() {
    let out = std::env::args().nth(1).unwrap_or_else(|| ".".into());
    let out = Path::new(&out);
    std::fs::create_dir_all(out).unwrap();
    let mut s = Settings { palette: default_palette(), ..Settings::default() };
    s.continent.size_blocks = 16384.0;
    let gullies = |s: &mut Settings, v: f32| s.palette.iter_mut().for_each(|b| b.engine.gullies = v);
    let c = Continent::build(&s);
    let land: Vec<usize> = (0..c.n * c.n).filter(|&i| !c.ocean[i]).collect();
    // The steepest land cell, and a typical hillside of about 25°.
    let steep = *land.iter().max_by(|&&a, &&b| c.slope[a].total_cmp(&c.slope[b])).unwrap();
    let typical =
        *land.iter().min_by(|&&a, &&b| (c.slope[a] - 0.47).abs().total_cmp(&(c.slope[b] - 0.47).abs())).unwrap();
    let size = 384usize;
    for (label, cell) in [("steep", steep), ("typical", typical)] {
        let (x0, z0) = (((cell % c.n) as f32 * c.cell) as i32 - 192, ((cell / c.n) as f32 * c.cell) as i32 - 192);
        gullies(&mut s, 0.0);
        let off = generate_area(&c, &s, x0, z0, size, size);
        gullies(&mut s, 1.0);
        let on = generate_area(&c, &s, x0, z0, size, size);
        let diffs: Vec<f32> = off.top.iter().zip(&on.top).map(|(a, b)| b - a).collect();
        let rms = (diffs.iter().map(|d| d * d).sum::<f32>() / diffs.len() as f32).sqrt();
        let max = diffs.iter().fold(0.0f32, |m, d| m.max(d.abs()));
        println!(
            "{label} at ({x0},{z0}) slope {:.1}°: gully change rms {rms:.2} blocks, max {max:.1}",
            off.stats.mean_slope_deg
        );
        write_png(&out.join(format!("{label}_off.png")), size, &hillshade(&off.top, size));
        write_png(&out.join(format!("{label}_on.png")), size, &hillshade(&on.top, size));
        // The change itself: dark where gullies cut down, light where spurs stand up.
        let mut img = vec![0u8; size * size * 4];
        for (i, d) in diffs.iter().enumerate() {
            let v = (128.0 + d * 12.0).clamp(0.0, 255.0) as u8;
            img[i * 4..][..4].copy_from_slice(&[v, v, v, 255]);
        }
        write_png(&out.join(format!("{label}_change.png")), size, &img);
    }
}
