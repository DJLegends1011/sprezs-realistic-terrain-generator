//! Times the far view's trees (`Gen::trees`) in 256-block squares round the spawn (or x z) at
//! strides 2 to 8, and prints how many there are and the first few.
//!
//!     cargo run --release -p mc-native --example tree_probe -- [seed] [x z]

use std::time::Instant;

use terrain_native::{builtin_world_json, Gen, WorldDef, TREE_INTS};

fn main() {
    let seed: i64 = std::env::args().nth(1).and_then(|s| s.parse().ok()).unwrap_or(1907);
    let cx: i32 = std::env::args().nth(2).and_then(|s| s.parse().ok()).unwrap_or(0);
    let cz: i32 = std::env::args().nth(3).and_then(|s| s.parse().ok()).unwrap_or(0);
    let mut def: WorldDef = serde_json::from_str(&builtin_world_json()).unwrap();
    def.generation = 1;
    let g = Gen::new(def, seed, -64, 1088);
    let mut out = Vec::new();
    for stride in [2, 4, 8] {
        for pass in 0..2 {
            let n = (256 / stride) as usize;
            let (x0, z0) = (cx.div_euclid(256) * 256, cz.div_euclid(256) * 256);
            let t = Instant::now();
            g.trees(x0, z0, n, stride, &mut out);
            let ms = t.elapsed().as_secs_f64() * 1000.0;
            println!(
                "stride {stride} pass {pass}: {:.1} ms, {} trees; first {:?}",
                ms,
                out.len() / TREE_INTS,
                &out[..out.len().min(TREE_INTS)]
            );
        }
    }
}
