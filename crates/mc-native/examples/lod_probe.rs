//! Times the ground seen from afar (`Gen::lod`, what Distant Horizons is fed) at strides from 1 to
//! 64 around the spawn (or x z), and prints a column of each and how many runs (trees and
//! structures at a block a column).
//!
//!     cargo run --release -p mc-native --example lod_probe -- [seed] [x z]

use std::time::Instant;

use terrain_native::{builtin_world_json, Gen, WorldDef};

fn main() {
    let seed: i64 = std::env::args().nth(1).and_then(|s| s.parse().ok()).unwrap_or(1907);
    let cx: i32 = std::env::args().nth(2).and_then(|s| s.parse().ok()).unwrap_or(0);
    let cz: i32 = std::env::args().nth(3).and_then(|s| s.parse().ok()).unwrap_or(0);
    let mut def: WorldDef = serde_json::from_str(&builtin_world_json()).unwrap();
    def.generation = 1;
    let g = Gen::new(def, seed, -64, 1088);
    let n = 64usize;
    let mut out = vec![0i32; n * n * terrain_native::LOD_INTS];
    let mut runs = Vec::new();
    for stride in [1, 2, 4, 8, 16, 32, 64] {
        for pass in 0..2 {
            let t = Instant::now();
            // Aligned as Distant Horizons' sections are.
            let side = n as i32 * stride;
            let (x0, z0) = ((cx - side / 2).div_euclid(side) * side, (cz - side / 2).div_euclid(side) * side);
            g.lod(x0, z0, n, stride, &mut out, &mut runs);
            let ms = t.elapsed().as_secs_f64() * 1000.0;
            let w = terrain_native::LOD_INTS;
            let k = (n / 2) * n + n / 2;
            let c = &out[k * w..k * w + w];
            let trees = (0..n * n).filter(|&k| out[k * w + 10] != i32::MIN || out[k * w + 15] > 0).count();
            println!(
                "stride {stride:>2} pass {pass}: {ms:8.1} ms; middle column {c:?}; {trees} columns with trees; {} runs",
                runs.len() / 3
            );
            if stride == 1 && pass == 1 {
                // What the runs are, by block.
                let mut kinds = std::collections::BTreeMap::<String, usize>::new();
                for r in runs.chunks(3) {
                    let name = terrain_native::state_string(r[2] as usize);
                    *kinds.entry(name.split('[').next().unwrap_or("").to_string()).or_default() += 1;
                }
                let mut v: Vec<_> = kinds.into_iter().collect();
                v.sort_by(|a, b| b.1.cmp(&a.1));
                println!("  runs by block: {:?}", &v[..v.len().min(14)]);
            }
        }
    }
}
