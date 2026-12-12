//! Times what the mod's far view waits on as a world opens: the continents' builds round a place
//! (in full, and as the tuner's thumbnails build them), a full-detail band tile (96 blocks square
//! at a block a column, as `FarBand` asks), a whole planned tile, and the levels' strided samples.
//!
//!     cargo run --release -p mc-native --example fill_probe -- <world.json> <seed> [x z]

use std::time::Instant;

use terrain_core::continent::Continent;
use terrain_native::{Gen, WorldDef, LOD_INTS};

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let def: WorldDef =
        serde_json::from_str(&std::fs::read_to_string(&args[1]).expect("a world.json")).expect("a world definition");
    let seed: i64 = args.get(2).and_then(|s| s.parse().ok()).unwrap_or(1907);
    let x: i32 = args.get(3).and_then(|s| s.parse().ok()).unwrap_or(0);
    let z: i32 = args.get(4).and_then(|s| s.parse().ok()).unwrap_or(0);
    let g = Gen::new(def, seed, -64, 1088);
    let (xf, zf) = (x as f32, z as f32);

    for r in [1024.0f32, 2048.0, 4096.0, 8192.0, 16384.0] {
        let n = g.layout(xf - r, zf - r, xf + r, zf + r, 100_000).len();
        println!("continents within {r} blocks (square): {n}");
    }

    // The nearest dozen's builds, in full and as thumbnails.
    let near = g.layout(xf - 4096.0, zf - 4096.0, xf + 4096.0, zf + 4096.0, 12);
    let (mut full_ms, mut thumb_ms) = (0.0, 0.0);
    for p in &near {
        let s = g.world().settings(p);
        let t = Instant::now();
        let c = Continent::build(&s);
        let full = t.elapsed().as_secs_f64() * 1000.0;
        let t = Instant::now();
        let pv = terrain_core::world::preview(&s, 64, &|| false);
        let thumb = t.elapsed().as_secs_f64() * 1000.0;
        full_ms += full;
        thumb_ms += thumb;
        println!(
            "  cell {:?} {:>5.0} blocks, {:>3} cells across: full build {full:7.1} ms, thumbnail (64) {thumb:6.1} ms, peak {:.0} / {:.0}",
            p.cell,
            p.size,
            c.n,
            c.stats.max_y,
            pv.map_or(f32::NAN, |v| v.peak_y)
        );
    }
    println!("  mean: full {:.0} ms, thumbnail {:.0} ms", full_ms / near.len() as f64, thumb_ms / near.len() as f64);

    // Band tiles: 96 blocks square at a block a column (a 64-block tile and a chunk round it).
    let mut out = vec![0i32; 96 * 96 * LOD_INTS];
    let mut runs = Vec::new();
    // Warm: the continents built.
    g.prepare(xf, zf, 1200.0, 4);
    let mut times = Vec::new();
    for k in 0..12 {
        let (tx, tz) = ((x + 600).div_euclid(64) + k % 4, z.div_euclid(64) + k / 4);
        let t = Instant::now();
        g.lod(tx * 64 - 16, tz * 64 - 16, 96, 1, &mut out, &mut runs);
        times.push(t.elapsed().as_secs_f64() * 1000.0);
    }
    println!(
        "band tiles (96 square, cold): {:?} ms",
        times.iter().map(|t| (t * 10.0).round() / 10.0).collect::<Vec<_>>()
    );

    // Band tiles on 1 to 16 threads at once, each its own ring of tiles (as the far view asks).
    for threads in [1usize, 2, 4, 8, 16] {
        let per = 12usize;
        let t = Instant::now();
        let total: f64 = std::thread::scope(|sc| {
            let hs: Vec<_> = (0..threads)
                .map(|k| {
                    let g = &g;
                    sc.spawn(move || {
                        let mut out = vec![0i32; 96 * 96 * LOD_INTS];
                        let mut runs = Vec::new();
                        let mut ms = 0.0;
                        for i in 0..per {
                            // A ring 700 blocks out, a fresh tile each time (none planned before).
                            let a =
                                (k * per + i) as f64 / (threads * per) as f64 * std::f64::consts::TAU + threads as f64;
                            let (bx, bz) = (x + (700.0 * a.cos()) as i32, z + (700.0 * a.sin()) as i32);
                            let (tx, tz) = (bx.div_euclid(64), bz.div_euclid(64));
                            let t = Instant::now();
                            g.lod(tx * 64 - 16, tz * 64 - 16, 96, 1, &mut out, &mut runs);
                            ms += t.elapsed().as_secs_f64() * 1000.0;
                        }
                        ms
                    })
                })
                .collect();
            hs.into_iter().map(|h| h.join().unwrap()).sum()
        });
        let wall = t.elapsed().as_secs_f64() * 1000.0;
        println!(
            "{threads:>2} threads: {} band tiles, {:.1} ms each on its thread, {:.0} ms in all ({:.1} tiles a second)",
            threads * per,
            total / (threads * per) as f64,
            wall,
            (threads * per) as f64 / wall * 1000.0
        );
    }

    // Planned at once, as the far view keeps them: 64, 128 and 256 blocks square (fresh places
    // 700 blocks out, continents built), each with what the band's tiles take of it per 64.
    for side in [64usize, 128, 256] {
        let mut out = vec![0i32; side * side * LOD_INTS];
        let mut ms = Vec::new();
        for k in 0..6 {
            let a = k as f64 / 6.0 * std::f64::consts::TAU + side as f64;
            let (bx, bz) = (x + (720.0 * a.cos()) as i32, z + (720.0 * a.sin()) as i32);
            let (ax, az) = (bx.div_euclid(side as i32) * side as i32, bz.div_euclid(side as i32) * side as i32);
            let t = Instant::now();
            g.lod(ax, az, side, 1, &mut out, &mut runs);
            ms.push(t.elapsed().as_secs_f64() * 1000.0);
        }
        ms.sort_by(|a, b| a.total_cmp(b));
        let med = ms[ms.len() / 2];
        println!(
            "planned {side} square: median {med:.1} ms, {:.1} ms a 64-block tile; all {:?}",
            med / ((side / 64) * (side / 64)) as f64,
            ms.iter().map(|t| t.round()).collect::<Vec<_>>()
        );
    }

    // A whole planned tile (256 blocks), then band tiles within it.
    let (gx, gz) = ((x - 900).div_euclid(256), z.div_euclid(256));
    let t = Instant::now();
    let _tile = g.tile(gx, gz);
    println!("a planned tile (256 square): {:.1} ms", t.elapsed().as_secs_f64() * 1000.0);
    let mut times = Vec::new();
    for k in 0..4 {
        let (tx, tz) = (gx * 4 + 1 + k % 2, gz * 4 + 1 + k / 2);
        let t = Instant::now();
        g.lod(tx * 64 - 16, tz * 64 - 16, 96, 1, &mut out, &mut runs);
        times.push(t.elapsed().as_secs_f64() * 1000.0);
    }
    println!("band tiles within it: {:?} ms", times.iter().map(|t| (t * 10.0).round() / 10.0).collect::<Vec<_>>());

    // The levels' tiles: 34 samples square at strides 8 to 128, near (built) and far.
    let mut out = vec![0i32; 34 * 34 * LOD_INTS];
    for stride in [8, 16, 32, 64, 128] {
        for (label, dx) in [("near", 0), ("far", 3 * 34 * stride)] {
            let t = Instant::now();
            g.lod(x + dx, z, 34, stride, &mut out, &mut runs);
            let cold = t.elapsed().as_secs_f64() * 1000.0;
            let t = Instant::now();
            g.lod(x + dx, z, 34, stride, &mut out, &mut runs);
            let span = 34.0 * stride as f32;
            let (fx, fz) = ((x + dx) as f32, z as f32);
            let touching = g.layout(fx, fz, fx + span, fz + span, 1000).len();
            println!("level tile stride {stride:>3} {label}: {cold:.1} ms, again {:.1} ms; {touching} continents' squares reach into it", t.elapsed().as_secs_f64() * 1000.0);
        }
    }
}
