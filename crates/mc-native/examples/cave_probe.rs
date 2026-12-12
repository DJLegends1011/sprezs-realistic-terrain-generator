//! Finds cave mouths and the biome caves near spawn (or CAVE_AT=x,z), for dev-client views;
//! usage: cave_probe <seed> <radius in chunks> (a negative radius: only name the spawn continent)
use std::collections::BTreeMap;

use terrain_native::{state_string, Gen, WorldDef};

const MIN_Y: i32 = -64;
const HEIGHT: i32 = 1088;

fn main() {
    let seed: i64 = std::env::args().nth(1).and_then(|s| s.parse().ok()).unwrap_or(1907);
    let r: i32 = std::env::args().nth(2).and_then(|s| s.parse().ok()).unwrap_or(12);
    let g = Gen::new(WorldDef::default(), seed, MIN_Y, HEIGHT);
    let [sx, sy, sz] = g.spawn();
    println!("spawn {sx} {sy} {sz} in {}", g.describe(sx, sz).lines().next().unwrap_or(""));
    if r < 0 {
        return;
    }
    // CAVE_FIND=<block>: every 4th chunk of the spawn continent's square, where that block is
    // the top (or under a snow layer), and how many.
    if let Ok(want) = std::env::var("CAVE_FIND") {
        let (x0, z0, size) = g.square(0, 0).expect("spawn continent");
        let mut out = vec![0u32; (HEIGHT * 256) as usize];
        let mut b = [0u8; 16];
        let (mut n, mut spots, mut thick, mut deep) = (0, Vec::new(), 0, 0);
        for cz in (z0.div_euclid(16)..(z0 + size).div_euclid(16)).step_by(4) {
            for cx in (x0.div_euclid(16)..(x0 + size).div_euclid(16)).step_by(4) {
                g.chunk(cx, cz, &mut out, &mut b);
                let mut here = 0;
                for i in 0..256 {
                    let (x, z) = (i % 16, i / 16);
                    let (ground, _) = g.ground(cx * 16 + x, cz * 16 + z);
                    let at = |y: i32| state_string(out[(((y - MIN_Y) * 16 + z) * 16 + x) as usize] as usize);
                    if at(ground - 1).starts_with(&want) || at(ground - 2).starts_with(&want) {
                        here += 1;
                        // Packed ice under it: a glacier's firn.
                        let firn = (3..300)
                            .take_while(|d| {
                                at(ground - *d).starts_with("minecraft:packed_ice")
                                    || at(ground - *d).starts_with("minecraft:blue_ice")
                            })
                            .count();
                        thick = thick.max(firn);
                        deep += (firn >= 7) as usize;
                    }
                }
                n += here;
                if here > 0 {
                    spots.push((here, cx * 16 + 8, cz * 16 + 8));
                }
            }
        }
        spots.sort_by(|a, b| b.cmp(a));
        println!(
            "{want}: {n} columns in sampled chunks ({deep} over 7 blocks of ice, at most {thick}); best chunks {:?}",
            &spots[..spots.len().min(8)]
        );
        return;
    }
    let names: Vec<String> = (0..mc_export::blocks::state_count()).map(state_string).collect();
    let short: Vec<&str> =
        names.iter().map(|n| n.split('[').next().unwrap_or("").trim_start_matches("minecraft:")).collect();
    let mut out = vec![0u32; (HEIGHT * 256) as usize];
    let mut b = [0u8; 16];
    // CAVE_AT=x,z: around there instead of spawn.
    let (sx, sz) = std::env::var("CAVE_AT")
        .ok()
        .and_then(|v| v.split_once(',').and_then(|(a, b)| Some((a.parse().ok()?, b.parse().ok()?))))
        .unwrap_or((sx, sz));
    let (scx, scz) = (sx.div_euclid(16), sz.div_euclid(16));
    let mut counts: BTreeMap<&str, usize> = BTreeMap::new();
    // Per feature: (most in one column, x, y, z) for a view.
    let mut best: BTreeMap<&str, (i32, i32, i32, i32)> = BTreeMap::new();
    let mut mouths: Vec<(i32, i32, i32)> = Vec::new();
    let (mut cave, mut all) = (0usize, 0usize);
    for cz in scz - r..=scz + r {
        for cx in scx - r..=scx + r {
            g.chunk(cx, cz, &mut out, &mut b);
            let at = |x: i32, y: i32, z: i32| -> &str {
                if !(0..16).contains(&x) || !(0..16).contains(&z) || y < MIN_Y || y >= MIN_Y + HEIGHT {
                    return "stone";
                }
                short[out[(((y - MIN_Y) * 16 + z) * 16 + x) as usize] as usize]
            };
            for z in 0..16 {
                for x in 0..16 {
                    let (wx, wz) = (cx * 16 + x, cz * 16 + z);
                    let (ground, _) = g.ground(wx, wz);
                    if at(x, ground - 1, z) == "air" && at(x, ground - 2, z) == "air" && at(x, ground - 3, z) == "air" {
                        mouths.push((wx, ground, wz));
                    }
                    if at(x, ground - 1, z) == "packed_ice" || at(x, ground - 2, z) == "packed_ice" {
                        *counts.entry("glacier columns").or_default() += 1;
                        best.insert("glacier columns", (1, wx, ground, wz));
                    }
                    let rocky = matches!(at(x, ground - 1, z), "stone" | "andesite" | "calcite" | "diorite" | "tuff");
                    if rocky {
                        *counts.entry("bare rock columns").or_default() += 1;
                        best.insert("bare rock columns", (1, wx, ground, wz));
                    }
                    let mut column: BTreeMap<&str, i32> = BTreeMap::new();
                    for y in MIN_Y + 6..ground - 1 {
                        let k = at(x, y, z);
                        all += 1;
                        cave += matches!(
                            k,
                            "air"
                                | "lava"
                                | "water"
                                | "pointed_dripstone"
                                | "cave_vines"
                                | "cave_vines_plant"
                                | "glow_lichen"
                                | "moss_carpet"
                        ) as usize;
                        let (above, below) = (at(x, y + 1, z), at(x, y - 1, z));
                        let feature = match k {
                            "pointed_dripstone" => Some("dripstone"),
                            "cave_vines" | "cave_vines_plant" => Some("glow berries"),
                            "water" if y < ground - 8 => Some("cave water"),
                            "air" if above == "basalt" || below == "smooth_basalt" => Some("lava tube"),
                            "air" if above == "blue_ice" || above == "packed_ice" => Some("ice cave"),
                            "moss_carpet" => Some("moss carpet"),
                            "glow_lichen" => Some("glow lichen"),
                            _ => None,
                        };
                        if let Some(f) = feature {
                            *counts.entry(f).or_default() += 1;
                            let c = column.entry(f).or_default();
                            *c += 1;
                            let e = best.entry(f).or_insert((0, 0, 0, 0));
                            if *c > e.0 {
                                *e = (*c, wx, y, wz);
                            }
                        }
                    }
                }
            }
        }
    }
    println!("cave {:.1}% of the rock below ground, {} mouth columns", 100.0 * cave as f64 / all as f64, mouths.len());
    for (f, n) in &counts {
        let (s, x, y, z) = best[f];
        println!("{f}: {n} blocks; most in one column ({s}) at {x} {y} {z}");
    }
    for m in mouths.iter().step_by((mouths.len() / 4).max(1)).take(4) {
        println!("mouth at {} {} {}", m.0, m.1, m.2);
    }
}
