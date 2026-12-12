//! Grid statistics of a world's continents, for tuning structure sites: for land cells near the
//! coast, how high and how steep they come.
//!
//!     cargo run --release -p mc-native --example site_stats -- <seed> <recipe>

use terrain_native::{builtin_world_json, Gen, WorldDef};

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let seed: i64 = args.get(1).and_then(|s| s.parse().ok()).unwrap_or(1907);
    let recipe = args.get(2).cloned().unwrap_or_else(|| "Crimean Peninsula".into());
    let mut def: WorldDef = serde_json::from_str(&builtin_world_json()).unwrap();
    for r in def.recipes.iter_mut() {
        r.weight = if r.name == recipe { 1.0 } else { 0.0 };
    }
    let g = Gen::new(def, seed, -64, 1088);
    let Some((b, _)) = g.built_cell(0, 0) else { return };
    let c = &b.continent;
    let n = c.n;
    let sea = 63.0;
    println!("n {} cell {:.1} size {}", n, c.cell, c.size());
    let mut buckets = [0usize; 10];
    let (mut max_slope, mut max_rel) = (0.0f32, 0.0f32);
    for j in 1..n - 1 {
        for i in 1..n - 1 {
            let k = j * n + i;
            if c.ocean[k] || c.height[k] < sea + 1.0 {
                continue;
            }
            let mut lo = f32::MAX;
            let mut hi = f32::MIN;
            for dj in -1i32..=1 {
                for di in -1i32..=1 {
                    let kk = ((j as i32 + dj) as usize) * n + (i as i32 + di) as usize;
                    lo = lo.min(c.height[kk]);
                    hi = hi.max(c.height[kk]);
                }
            }
            let rel = (hi - lo) / (2.0 * c.cell);
            if c.coast_dist[k] < 130.0 {
                max_slope = max_slope.max(c.slope[k]);
                max_rel = max_rel.max(rel);
                let bkt = ((rel * 10.0) as usize).min(9);
                buckets[bkt] += 1;
            }
        }
    }
    println!("coastal land: max slope {max_slope:.2}, max relief {max_rel:.2}; relief tenths {buckets:?}");
    let mut by_coast = [0usize; 8];
    let mut high_near = 0;
    for k in 0..n * n {
        if c.ocean[k] || c.height[k] < sea + 1.0 {
            continue;
        }
        let b_ = ((c.coast_dist[k] / 30.0) as usize).min(7);
        by_coast[b_] += 1;
        if c.coast_dist[k] < 90.0 && c.height[k] - sea > 6.0 {
            high_near += 1;
        }
    }
    println!("land cells by coast distance (30-block bins): {by_coast:?}; within 90 and over 6 high: {high_near}");
    // The ground itself near the sea, every 16 blocks: how high does it stand within two samples of the sea?
    let st = 16;
    let m = (c.size() as i32 / st) as usize;
    let a = terrain_core::generate_area_strided(c, &b.settings, 0, 0, m, m, st);
    let mut hist = [0usize; 8];
    let mut best = (0.0f32, 0, 0);
    for j in 2..m - 2 {
        for i in 2..m - 2 {
            let k = j * m + i;
            let wet = |k: usize| !a.water[k].is_nan() && a.water[k] > a.top[k];
            if wet(k) {
                continue;
            }
            let near = (0..25).any(|q| {
                let (di, dj) = (q % 5, q / 5);
                wet((j + dj - 2) * m + i + di - 2)
            });
            if near {
                let h = a.top[k] - sea;
                hist[((h / 10.0).max(0.0) as usize).min(7)] += 1;
                if h > best.0 {
                    best = (h, i as i32 * st, j as i32 * st);
                }
            }
        }
    }
    println!("coastal ground heights (10-block bins): {hist:?}; highest {:.0} at {},{}", best.0, best.1, best.2);
}
