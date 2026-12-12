//! Times chunk generation on one thread round the spawn (or round block x z): planning the
//! tiles, then each chunk's blocks and its biomes, as the game asks for them. Prints a digest of
//! every block and biome made, which a change meant to be only faster must leave as it was.
//!
//!     cargo run --release -p mc-native --example chunk_bench -- [seed] [chunks across] [x z]

use std::time::Instant;

use terrain_native::{builtin_world_json, Gen, WorldDef, TILE_CHUNKS};

/// FNV-1a over 32-bit words.
fn digest(h: &mut u64, words: impl Iterator<Item = u32>) {
    for w in words {
        *h = (*h ^ w as u64).wrapping_mul(0x0100_0000_01B3);
    }
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let seed: i64 = args.get(1).and_then(|s| s.parse().ok()).unwrap_or(1907);
    let across: i32 = args.get(2).and_then(|s| s.parse().ok()).unwrap_or(32);
    let mut def: WorldDef = serde_json::from_str(&builtin_world_json()).unwrap();
    def.generation = 1;
    let (min_y, height) = (-64, 1088);
    let g = Gen::new(def, seed, min_y, height);
    let (sx, sz) = match (args.get(3).and_then(|s| s.parse().ok()), args.get(4).and_then(|s| s.parse().ok())) {
        (Some(x), Some(z)) => (x, z),
        _ => {
            let [x, _, z] = g.spawn();
            (x, z)
        }
    };
    let (cx0, cz0) = (sx.div_euclid(16) - across / 2, sz.div_euclid(16) - across / 2);
    println!("round {sx} {sz}: {across} × {across} chunks from {cx0}, {cz0}");

    let t = Instant::now();
    let (tx0, tz0) = (cx0.div_euclid(TILE_CHUNKS), cz0.div_euclid(TILE_CHUNKS));
    let (tx1, tz1) = ((cx0 + across - 1).div_euclid(TILE_CHUNKS), (cz0 + across - 1).div_euclid(TILE_CHUNKS));
    let mut tiles = 0;
    for tz in tz0..=tz1 {
        for tx in tx0..=tx1 {
            g.tile(tx, tz);
            tiles += 1;
        }
    }
    let tile_ms = t.elapsed().as_secs_f64() * 1000.0;

    let mut out = vec![0u32; (height * 256) as usize];
    let mut biomes = [0u8; 16];
    let (mut chunk_ms, mut biomes_ms, mut tops) = (0.0, 0.0, 0i64);
    let mut hash = 0xCBF2_9CE4_8422_2325u64;
    for pass in 0..2 {
        let (mut c_ms, mut b_ms) = (0.0, 0.0);
        for cz in cz0..cz0 + across {
            for cx in cx0..cx0 + across {
                let t = Instant::now();
                let b3 = std::hint::black_box(g.biomes3d(cx, cz));
                b_ms += t.elapsed().as_secs_f64() * 1000.0;
                let t = Instant::now();
                let top = g.chunk(cx, cz, &mut out, &mut biomes);
                c_ms += t.elapsed().as_secs_f64() * 1000.0;
                if pass == 0 {
                    tops += top as i64;
                    digest(&mut hash, out[..((top - min_y).max(0) * 256) as usize].iter().copied());
                    digest(&mut hash, b3.iter().chain(biomes.iter()).map(|&b| b as u32));
                    digest(&mut hash, std::iter::once(top as u32));
                }
            }
        }
        (chunk_ms, biomes_ms) = (c_ms, b_ms);
        let n = (across * across) as f64;
        println!("pass {pass}: blocks {:.3} ms, biomes {:.3} ms a chunk", c_ms / n, b_ms / n);
    }
    let n = (across * across) as f64;
    println!(
        "{tiles} tiles in {tile_ms:.0} ms ({:.3} ms a chunk); blocks {:.3} ms, biomes {:.3} ms a chunk; mean top {:.0}; digest {hash:016x}",
        tile_ms / (tiles * TILE_CHUNKS * TILE_CHUNKS) as f64,
        chunk_ms / n,
        biomes_ms / n,
        tops as f64 / n
    );
}
