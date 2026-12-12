//! Steep loose-ground slopes in an area, for walking tests: `steep -- settings.json x0 z0 size
//! [min] [max]` prints spots whose ground (soil, sand, gravel: what the mod lays as smooth
//! layers) climbs between `min` and `max` blocks per block (default 0.6 to 1.1) for 12 blocks
//! uphill, with the direction to run (Minecraft yaw).
use terrain_core::{generate_area, Continent, Settings, MATERIAL_NAMES};

fn main() {
    let a: Vec<String> = std::env::args().collect();
    let v: serde_json::Value = serde_json::from_str(&std::fs::read_to_string(&a[1]).unwrap()).unwrap();
    let s: Settings = serde_json::from_value(v.get("settings").cloned().unwrap_or(v)).unwrap();
    let (x0, z0, size): (i32, i32, usize) = (a[2].parse().unwrap(), a[3].parse().unwrap(), a[4].parse().unwrap());
    let lo: f32 = a.get(5).map_or(0.6, |v| v.parse().unwrap());
    let hi: f32 = a.get(6).map_or(1.1, |v| v.parse().unwrap());
    let c = Continent::build(&s);
    let area = generate_area(&c, &s, x0, z0, size, size);
    let w = area.w;
    let loose = |i: usize| {
        matches!(
            MATERIAL_NAMES[area.mat[i] as usize],
            "grass" | "downs" | "sand" | "red_sand" | "gravel" | "mud" | "moor" | "marsh" | "coarse_dirt"
        ) && !area.water[i].is_finite()
    };
    const RUN: i32 = 12;
    let mut found: Vec<(i32, i32, f32, f32)> = Vec::new();
    for z in (RUN as usize..size - RUN as usize).step_by(4) {
        for x in (RUN as usize..size - RUN as usize).step_by(4) {
            let i = z * w + x;
            let (gx, gz) = ((area.top[i + 1] - area.top[i - 1]) / 2.0, (area.top[i + w] - area.top[i - w]) / 2.0);
            let g = (gx * gx + gz * gz).sqrt();
            if g < lo || g > hi || !loose(i) {
                continue;
            }
            // The whole run uphill must be loose ground on a steady slope.
            let (ux, uz) = (gx / g, gz / g);
            let ok = (0..=RUN).all(|t| {
                let (px, pz) =
                    ((x as f32 + ux * t as f32).round() as usize, (z as f32 + uz * t as f32).round() as usize);
                let j = pz * w + px;
                let rise = area.top[j] - area.top[i];
                loose(j) && (rise - g * t as f32).abs() < 0.35 * t as f32 + 1.0
            });
            if ok && found.iter().all(|&(fx, fz, _, _)| (fx - x as i32).abs() + (fz - z as i32).abs() > 60) {
                // Minecraft yaw: 0 faces +z (south), 90 faces -x (west).
                let yaw = (-ux).atan2(uz).to_degrees();
                found.push((x as i32, z as i32, g, yaw));
            }
        }
    }
    for (x, z, g, yaw) in found.iter().take(40) {
        println!(
            "{} {} top {:.2} slope {:.2} yaw {:.0}",
            x0 + x,
            z0 + z,
            area.top[*z as usize * w + *x as usize],
            g,
            yaw
        );
    }
    println!("{} spots", found.len());
}
