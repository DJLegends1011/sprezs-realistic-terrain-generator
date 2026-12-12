//! How many of each block a continent has: chunks across the spawn's continent (every `stride`th
//! in each direction), the blocks in them counted by name (properties left off), the commonest
//! first, or only those whose names hold one of the words asked for.
//!
//!     cargo run -p mc-native --release --example census -- "<continent>" [scale] [stride] [seed] [word ...]

use std::collections::HashMap;

use terrain_core::WorldRules;
use terrain_native::{state_string, Gen, WorldDef};

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let name = args.get(1).cloned().unwrap_or_else(|| "Big Sur".into());
    let scale: f32 = args.get(2).and_then(|a| a.parse().ok()).unwrap_or(0.4);
    let stride: i32 = args.get(3).and_then(|a| a.parse().ok()).unwrap_or(8);
    let seed: i64 = args.get(4).and_then(|a| a.parse().ok()).unwrap_or(1907);
    let words: Vec<String> = args.iter().skip(5).cloned().collect();
    let rules = WorldRules { continent_scale: scale, ..Default::default() };
    // A world as a new one is made (its generation's caves and ores).
    let g = Gen::new(
        WorldDef { rules: Some(rules), spawn: Some(name.clone()), generation: 1, ..Default::default() },
        seed,
        -64,
        1088,
    );
    let (x0, z0, side) = g.square(0, 0).expect("the spawn's continent");
    let names: Vec<String> = (0..mc_export::blocks::state_count())
        .map(|i| state_string(i).split('[').next().unwrap_or("").to_string())
        .collect();
    let mut count: HashMap<&str, u64> = HashMap::new();
    let mut out = vec![0u32; 1088 * 256];
    let mut b = [0u8; 16];
    let t = std::time::Instant::now();
    let mut chunks = 0;
    for cz in (z0.div_euclid(16)..(z0 + side).div_euclid(16)).step_by(stride as usize) {
        for cx in (x0.div_euclid(16)..(x0 + side).div_euclid(16)).step_by(stride as usize) {
            let top = g.chunk(cx, cz, &mut out, &mut b);
            for &s in &out[..((top + 64).clamp(0, 1088) as usize) * 256] {
                *count.entry(names[s as usize].as_str()).or_default() += 1;
            }
            chunks += 1;
        }
    }
    let mut v: Vec<(&str, u64)> =
        count.into_iter().filter(|(n, _)| words.is_empty() || words.iter().any(|w| n.contains(w.as_str()))).collect();
    v.sort_by(|a, b| b.1.cmp(&a.1));
    println!("{name} at x{scale}: {chunks} chunks in {:.1} s", t.elapsed().as_secs_f64());
    for (n, c) in v.iter().take(60) {
        println!("{c:>12} {n}");
    }
}
