//! Biome blueprints (`biomes/*.json` at the repository root) are recipes for terrain we liked.
//! Each stores a fingerprint of its test continent, and this fails when that continent generates
//! differently. If you edited the blueprint on purpose (its look, say), put the fingerprint printed
//! in its `fingerprint`: a world already made keeps a copy of the old recipe in its save, so only
//! new worlds change. If the blueprint is as it was and its fingerprint moved, a change to the code
//! altered the terrain of every world made from it, those players already have too: stop
//! (`crates/mc-native/tests/golden.rs` says why).

use std::path::Path;

use serde_json::Value;
use terrain_core::{generate_area, Biome, Continent, Settings};

/// The blueprint's test continent: only its own biome.
pub fn test_settings(bp: &Value) -> Settings {
    let biome: Biome = serde_json::from_value(bp["biome"].clone()).expect("blueprint biome");
    let t = &bp["test"];
    let mut s = Settings { palette: vec![biome], ..Settings::default() };
    s.seed = t["seed"].as_u64().unwrap_or(1907) as u32;
    s.continent.size_blocks = t["size_blocks"].as_f64().unwrap_or(2048.0) as f32;
    s.continent.land_fraction = t["land_fraction"].as_f64().unwrap_or(0.5) as f32;
    s
}

/// A 64 × 64 grid of columns across the whole simulated square, hashed.
fn fingerprint(s: &Settings) -> u64 {
    let c = Continent::build(s);
    let size = c.size() as i32;
    let mut h: u64 = 0xcbf2_9ce4_8422_2325;
    let mut eat = |bytes: &[u8]| {
        for b in bytes {
            h ^= *b as u64;
            h = h.wrapping_mul(0x0100_0000_01b3);
        }
    };
    for i in 0..64 * 64 {
        let x = (((i % 64) as f32 + 0.5) * size as f32 / 64.0) as i32;
        let z = (((i / 64) as f32 + 0.5) * size as f32 / 64.0) as i32;
        let a = generate_area(&c, s, x, z, 1, 1);
        eat(&a.top[0].to_bits().to_le_bytes());
        eat(&a.water[0].to_bits().to_le_bytes());
        eat(&[a.mat[0]]);
    }
    h
}

#[test]
fn blueprints_unchanged() {
    let dir = Path::new(env!("CARGO_MANIFEST_DIR")).join("../../biomes");
    let mut checked = 0;
    let mut wrong = Vec::new();
    for entry in std::fs::read_dir(&dir).expect("biomes folder") {
        let path = entry.unwrap().path();
        if path.extension().and_then(|e| e.to_str()) != Some("json") {
            continue;
        }
        let bp: Value = serde_json::from_str(&std::fs::read_to_string(&path).unwrap()).unwrap();
        let fp = format!("{:#018x}", fingerprint(&test_settings(&bp)));
        if bp["fingerprint"].as_str() != Some(fp.as_str()) {
            wrong.push(format!(
                "{} ({}) generates differently now (fingerprint {fp})",
                bp["name"].as_str().unwrap_or("?"),
                path.display()
            ));
        }
        checked += 1;
    }
    assert!(checked > 0, "no blueprints in {}", dir.display());
    assert!(
        wrong.is_empty(),
        "{}\nIf you edited these blueprints on purpose, put each fingerprint printed in its file's \
         `fingerprint`. If you didn't (you changed code), the change alters worlds players already \
         have: stop (see crates/mc-native/tests/golden.rs).",
        wrong.join("\n")
    );
}

/// Every blueprint keeps its water in: bog pools, fjords, lakes and rivers never spill and
/// are almost never held up by walls, and splitting an area changes nothing.
#[test]
fn blueprints_hold_their_water() {
    let dir = Path::new(env!("CARGO_MANIFEST_DIR")).join("../../biomes");
    for entry in std::fs::read_dir(&dir).expect("biomes folder") {
        let path = entry.unwrap().path();
        if path.extension().and_then(|e| e.to_str()) != Some("json") {
            continue;
        }
        let bp: Value = serde_json::from_str(&std::fs::read_to_string(&path).unwrap()).unwrap();
        let s = test_settings(&bp);
        let name = bp["name"].as_str().unwrap_or("?");
        let c = Continent::build(&s);
        let [fx, fz] = c.stats.focus;
        for (x0, z0) in [(fx as i32 - 192, fz as i32 - 192), (c.size() as i32 / 2 - 192, c.size() as i32 / 2 - 192)] {
            let a = generate_area(&c, &s, x0, z0, 384, 384);
            let w = a.w;
            let mut spills = 0;
            for z in 1..a.h - 1 {
                for x in 1..w - 1 {
                    let i = z * w + x;
                    if a.water[i].is_finite() {
                        for j in [i - 1, i + 1, i - w, i + w] {
                            if !a.water[j].is_finite() && a.top[j] < a.water[i] {
                                spills += 1;
                            }
                        }
                    }
                }
            }
            assert_eq!(spills, 0, "{name}: water open to air near {x0},{z0}");
            assert!(
                a.stats.held_fraction < 0.001,
                "{name}: {:.3}% held up near {x0},{z0}",
                100.0 * a.stats.held_fraction
            );
            assert_eq!(a.stats.lifted_fraction, 0.0, "{name}: rivers raised ground near {x0},{z0}");
            let part = generate_area(&c, &s, x0 + 100, z0 + 60, 77, 91);
            for j in 0..91 {
                for i in 0..77 {
                    let (wi, pi) = ((j + 60) * 384 + i + 100, j * 77 + i);
                    assert_eq!(a.top[wi].to_bits(), part.top[pi].to_bits(), "{name}: a piece differs from the whole");
                    assert_eq!(a.water[wi].to_bits(), part.water[pi].to_bits(), "{name}: a piece's water differs");
                }
            }
        }
    }
}
