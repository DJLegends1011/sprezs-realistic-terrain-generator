//! Builds every continent within a distance of a place, each on its own (a panic caught), and
//! times them: which fail, and how long the rest take.
//!
//!     cargo run --release -p mc-native --example build_probe -- <world.json> <seed> x z [radius]

use std::time::Instant;

use terrain_core::continent::Continent;
use terrain_native::{Gen, WorldDef, LOD_INTS};

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let def: WorldDef =
        serde_json::from_str(&std::fs::read_to_string(&args[1]).expect("a world.json")).expect("a world definition");
    let seed: i64 = args[2].parse().unwrap_or(1907);
    let x: f32 = args[3].parse().unwrap_or(0.0);
    let z: f32 = args[4].parse().unwrap_or(0.0);
    let r: f32 = args.get(5).and_then(|s| s.parse().ok()).unwrap_or(8192.0);
    let g = Gen::new(def, seed, -64, 1088);
    std::panic::set_hook(Box::new(|_| {}));
    let placed = g.layout(x - r, z - r, x + r, z + r, 100_000);
    println!("{} continents within {r} blocks of {x} {z}", placed.len());
    let mut failed = 0;
    for p in &placed {
        let s = g.world().settings(p);
        let t = Instant::now();
        let ok = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| Continent::build(&s))).is_ok();
        let ms = t.elapsed().as_secs_f64() * 1000.0;
        if !ok {
            failed += 1;
            println!(
                "  FAILED cell {:?} recipe {} ({}) at {:?} size {:.0}: {ms:.0} ms",
                p.cell,
                p.recipe,
                g.names().get(p.recipe).map_or("?", |s| s.as_str()),
                p.origin,
                p.size
            );
        } else if ms > 2000.0 {
            println!(
                "  slow cell {:?} recipe {} ({}): {ms:.0} ms",
                p.cell,
                p.recipe,
                g.names().get(p.recipe).map_or("?", |s| s.as_str())
            );
        }
    }
    println!("{failed} failed");
    // The far view's own requests round the place: a band group, and a level tile at each stride.
    let mut runs = Vec::new();
    for (stride, n) in [(1, 288usize), (8, 34), (32, 34), (128, 34), (512, 34)] {
        for (dx, dz) in [(0, -1), (0, 1), (-1, 0), (1, 0)] {
            let span = n as i32 * stride;
            let (x0, z0) = (x as i32 + dx * span - span / 2, z as i32 + dz * span - span / 2);
            let (x0, z0) = if stride == 1 { (x0.div_euclid(16) * 16, z0.div_euclid(16) * 16) } else { (x0, z0) };
            let mut out = vec![0i32; n * n * LOD_INTS];
            let ok = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
                g.lod(x0, z0, n, stride, &mut out, &mut runs)
            }))
            .is_ok();
            if !ok {
                println!("  lod FAILED stride {stride} at {x0} {z0} ({n} square)");
            }
        }
    }
    println!("lod checked");
}
