//! The game's generator, as the mod calls it: chunks come out the same in any order, players
//! appear on land, the sea between continents meets each continent's own without a wall,
//! continents a stone's throw apart have that much sea between, and caves keep clear of water.

use std::time::Instant;

use mc_export::blocks::{state_count, State};
use terrain_core::WorldRules;
use terrain_native::{state_string, Gen, WorldDef, TILE_CHUNKS};

const MIN_Y: i32 = -64;
const HEIGHT: i32 = 1088;

fn gen(seed: i64) -> Gen {
    Gen::new(WorldDef::default(), seed, MIN_Y, HEIGHT)
}

/// A world of the generation a new world gets (mod 0.26 on: flooded caves, ravines, springs).
fn gen_new(seed: i64) -> Gen {
    Gen::new(WorldDef { generation: 1, ..Default::default() }, seed, MIN_Y, HEIGHT)
}

#[test]
fn chunks_are_the_same_in_any_order() {
    let (a, b) = (gen(1907), gen(1907));
    let spawn = a.spawn();
    let (cx, cz) = (spawn[0].div_euclid(16), spawn[2].div_euclid(16));
    let mut out1 = vec![0u32; (HEIGHT * 256) as usize];
    let mut out2 = out1.clone();
    let (mut b1, mut b2) = ([0u8; 16], [0u8; 16]);
    // b asks for a neighbouring tile first.
    b.chunk(cx + TILE_CHUNKS, cz, &mut out2, &mut b2);
    let t1 = a.chunk(cx, cz, &mut out1, &mut b1);
    let t2 = b.chunk(cx, cz, &mut out2, &mut b2);
    assert_eq!(t1, t2);
    assert_eq!(b1, b2);
    assert!(out1 == out2, "the same chunk differs");
    assert!(out1.iter().all(|&s| (s as usize) < state_count()));
}

#[test]
fn players_appear_on_dry_land_and_it_is_quick_after_the_first_chunk() {
    let g = gen(1907);
    let t = Instant::now();
    let [x, y, z] = g.spawn();
    let first = t.elapsed().as_secs_f64();
    let (ground, water) = g.ground(x, z);
    assert_eq!(ground, y);
    assert!(water.is_none() && y > 63, "spawn at {x} {y} {z}: ground {ground}, water {water:?}");
    // The chunk players stand in has their ground at their feet.
    let mut out = vec![0u32; (HEIGHT * 256) as usize];
    let mut b = [0u8; 16];
    let (cx, cz) = (x.div_euclid(16), z.div_euclid(16));
    let top = g.chunk(cx, cz, &mut out, &mut b);
    assert!(top > y);
    let at = |y: i32| {
        State::from_index(out[(((y - MIN_Y) * 16 + z.rem_euclid(16)) * 16 + x.rem_euclid(16)) as usize] as usize)
    };
    assert!(at(y - 1) != State::AIR, "nothing under the spawn");
    // More chunks of the same tile come from the cache.
    let t = Instant::now();
    for k in 1..9 {
        g.chunk(
            cx.div_euclid(TILE_CHUNKS) * TILE_CHUNKS + k,
            cz.div_euclid(TILE_CHUNKS) * TILE_CHUNKS,
            &mut out,
            &mut b,
        );
    }
    let per = t.elapsed().as_secs_f64() / 8.0;
    println!("spawn continent and its tile in {first:.2} s; another chunk of the tile {:.1} ms", per * 1000.0);
    assert!(per < 0.25, "{per} s a chunk");
}

/// Around spawn and down to its coast: caves are a few percent of the rock, no cave air or lava
/// touches the water of the sea, lakes and rivers (karst's still streams lie in caves, under the
/// ground), no sand or gravel hangs over one, and nothing stands on a cave's mouth.
#[test]
fn caves_keep_clear_of_water_and_nothing_floats_over_them() {
    let kinds: Vec<u8> = (0..state_count())
        .map(|i| {
            let s = state_string(i);
            let name = s.split('[').next().unwrap_or("");
            match name {
                "minecraft:air" | "minecraft:cave_air" => b'a',
                "minecraft:lava" => b'l',
                "minecraft:water" => b'w',
                "minecraft:sand" | "minecraft:red_sand" | "minecraft:gravel" => b'f',
                _ if s.contains("waterlogged=true")
                    || name.ends_with("kelp")
                    || name.ends_with("kelp_plant")
                    || name.ends_with("seagrass") =>
                {
                    b'w'
                }
                _ if name.ends_with("leaves")
                    || name.ends_with("_log")
                    || name.ends_with("_wood")
                    || name == "minecraft:vine" =>
                {
                    b't'
                }
                _ => b's',
            }
        })
        .collect();
    let mut out = vec![0u32; (HEIGHT * 256) as usize];
    let mut b = [0u8; 16];
    let (mut rock, mut cave, mut mouths) = (0usize, 0usize, 0usize);
    let mut bad: Vec<String> = Vec::new();
    for (seed, g) in [(1907i64, gen(1907)), (4242, gen(4242)), (1907, gen_new(1907))] {
        let [sx, _, sz] = g.spawn();
        // South from spawn to the coast.
        let mut coast = sz;
        while g.ground(sx, coast).1.is_none() && coast < sz + 4000 {
            coast += 16;
        }
        let mut chunks: Vec<(i32, i32)> = Vec::new();
        for (x, z) in [(sx, sz), (sx, coast)] {
            for dz in -2..=2 {
                for dx in -2..=2 {
                    chunks.push((x.div_euclid(16) + dx, z.div_euclid(16) + dz));
                }
            }
        }
        for (cx, cz) in chunks {
            let top = g.chunk(cx, cz, &mut out, &mut b);
            let at = |x: i32, y: i32, z: i32| -> u8 {
                if !(0..16).contains(&x) || !(0..16).contains(&z) || y < MIN_Y || y >= MIN_Y + HEIGHT {
                    return b's';
                }
                kinds[out[(((y - MIN_Y) * 16 + z) * 16 + x) as usize] as usize]
            };
            let grounds: Vec<i32> = (0..256).map(|i| g.ground(cx * 16 + i % 16, cz * 16 + i / 16).0).collect();
            for z in 0..16 {
                for x in 0..16 {
                    let ground = grounds[(z * 16 + x) as usize];
                    // Sand or gravel down from the top: the loose ground (deeper down, gravel
                    // is pockets of it in the rock, which hang over caves as vanilla's do).
                    let mut loose = ground;
                    while at(x, loose - 1, z) == b'f' {
                        loose -= 1;
                    }
                    for y in MIN_Y + 5..ground.min(top) {
                        let k = at(x, y, z);
                        if k != b'a' && k != b'l' {
                            rock += (k == b's') as usize;
                            continue;
                        }
                        cave += 1;
                        for (dx, dy, dz) in [(1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)] {
                            let n = at(x + dx, y + dy, z + dz);
                            let (nx, nz) = (x + dx, z + dz);
                            let surface = n == b'w'
                                && (0..16).contains(&nx)
                                && (0..16).contains(&nz)
                                && y + dy >= grounds[(nz * 16 + nx) as usize];
                            if surface || (n == b'f' && dy == 1 && y + 1 >= loose) {
                                bad.push(format!(
                                    "seed {seed}: cave at {} {y} {} meets {} at {dx} {dy} {dz}",
                                    cx * 16 + x,
                                    cz * 16 + z,
                                    n as char
                                ));
                            }
                        }
                    }
                    // A mouth: the ground's top block opened. Nothing but a tree's canopy over it.
                    if at(x, ground - 1, z) == b'a' && at(x, ground - 2, z) == b'a' {
                        mouths += 1;
                        for y in ground - 1..ground + 3 {
                            let k = at(x, y, z);
                            if k == b's' || k == b'f' {
                                bad.push(format!(
                                    "seed {seed}: {} at {} {y} {} stands on a cave's mouth",
                                    state_string(out[(((y - MIN_Y) * 16 + z) * 16 + x) as usize] as usize),
                                    cx * 16 + x,
                                    cz * 16 + z
                                ));
                            }
                        }
                    }
                }
            }
        }
    }
    let share = cave as f64 / (rock + cave) as f64;
    println!("caves {:.1}% of the rock, {mouths} columns open at the surface, {} problems", share * 100.0, bad.len());
    for l in bad.iter().take(12) {
        println!("  {l}");
    }
    assert!(bad.is_empty());
    assert!((0.015..0.12).contains(&share), "caves are {share:.3} of the rock");
}

/// Spaced 50 m coast to coast: across the strait where the spawn's continent comes nearest a
/// neighbour, each shore is its own continent's land, the water between them is about 50 m
/// wide, and the floor under it steps no more than a few blocks where the two meet.
#[test]
fn a_stones_throw_apart_is_a_stones_throw_of_sea() {
    let rules = WorldRules { continent_scale: 0.25, ocean_km: 0.05, ..Default::default() };
    let g = Gen::new(WorldDef { rules: Some(rules), ..Default::default() }, 1907, MIN_Y, HEIGHT);
    let world = g.world();
    let others = world.within(-6000.0, -6000.0, 6000.0, 6000.0, 50);
    let (other, (a, b, sea)) = others
        .iter()
        .filter(|p| p.cell != [0, 0])
        .filter_map(|p| Some((p.cell, world.closest_coasts([0, 0], p.cell)?)))
        .min_by(|x, y| x.1 .2.total_cmp(&y.1 .2))
        .expect("a neighbour");
    assert!((49.0..80.0).contains(&sea), "nearest neighbour {other:?} {sea} blocks off");
    // From the spawn's side across to the other's, a little past each edge cell.
    let len = ((b[0] - a[0]).powi(2) + (b[1] - a[1]).powi(2)).sqrt();
    let dir = [(b[0] - a[0]) / len, (b[1] - a[1]) / len];
    let cell_of = |x: i32, z: i32| {
        let d = g.describe(x, z);
        d.split("(cell ").nth(1).map(|r| r.split(", seed").next().unwrap_or("").to_string())
    };
    let (mut water, mut worst, mut last): (i32, i32, Option<i32>) = (0, 0, None);
    let (mut first_cell, mut last_cell) = (None, None);
    for t in -48..=(len as i32 + 48) {
        let (x, z) = ((a[0] + dir[0] * t as f32).floor() as i32, (a[1] + dir[1] * t as f32).floor() as i32);
        let (y, w) = g.ground(x, z);
        if w.is_some() {
            water += 1;
        } else {
            let c = cell_of(x, z);
            if first_cell.is_none() {
                first_cell = c.clone();
            }
            last_cell = c;
        }
        if let Some(l) = last {
            if w.is_some() {
                worst = std::cmp::max(worst, (y - l).abs());
            }
        }
        last = Some(y);
    }
    println!(
        "strait to {other:?}: {sea:.0} blocks by the layout, {water} columns of water across, floor steps {worst}"
    );
    assert_eq!(first_cell.as_deref(), Some("0, 0"), "the spawn's own shore");
    assert_eq!(last_cell, Some(format!("{}, {}", other[0], other[1])), "the neighbour's shore");
    assert!((30..=110).contains(&water), "{water} columns of water");
    assert!(worst <= 6, "the floor steps {worst} blocks");
}

/// A continent built ahead (as for a player sailing toward it) is kept: building again finds it,
/// and its first chunk comes without the build's wait.
#[test]
fn continents_built_ahead_are_kept() {
    let g = gen(1907);
    let [x, _, z] = g.spawn();
    let t = Instant::now();
    assert_eq!(g.prepare(x as f32, z as f32, 64.0, 1), 0, "the spawn's continent is built with the spawn");
    // A neighbour's.
    let other = g
        .layout(x as f32 - 40_000.0, z as f32 - 40_000.0, x as f32 + 40_000.0, z as f32 + 40_000.0, 20)
        .into_iter()
        .find(|p| p.cell != [0, 0])
        .expect("a neighbour");
    let (cx, cz) = (other.origin[0] + 0.5 * other.size, other.origin[1] + 0.5 * other.size);
    assert_eq!(g.prepare(cx, cz, 64.0, 1), 1);
    let built = t.elapsed().as_secs_f64();
    assert_eq!(g.prepare(cx, cz, 64.0, 1), 0, "kept");
    let t = Instant::now();
    let mut out = vec![0u32; (HEIGHT * 256) as usize];
    let mut b = [0u8; 16];
    g.chunk((cx as i32).div_euclid(16), (cz as i32).div_euclid(16), &mut out, &mut b);
    let chunk = t.elapsed().as_secs_f64();
    println!("built ahead in {built:.2} s; its first chunk then {:.0} ms", chunk * 1000.0);
    // (Not on the automated checks' shared machines, whose times say nothing.)
    if std::env::var_os("CI").is_none() {
        assert!(chunk < 0.5 * built.max(0.5), "the first chunk took {chunk} s");
    }
}

/// New worlds: beaches on sandy shores, and underground the caves' own biomes (lush caves,
/// dripstone caves, the deep dark) by 4 × 4 × 4 blocks; older worlds keep theirs by column.
#[test]
fn new_worlds_have_beaches_and_cave_biomes() {
    use terrain_native::biome_name;
    let (g, old) = (gen_new(1907), gen(1907));
    let [sx, _, sz] = g.spawn();
    let mut seen = std::collections::BTreeMap::<String, usize>::new();
    let mut old_caves = 0;
    for k in 0..200 {
        // Chunks round the spawn, out to the coast and beyond.
        let (cx, cz) = ((sx >> 4) + (k % 20) * 6 - 60, (sz >> 4) + (k / 20) * 6 - 30);
        for b in g.biomes3d(cx, cz) {
            *seen.entry(biome_name(b as usize).to_string()).or_default() += 1;
        }
        old_caves += old
            .biomes3d(cx, cz)
            .iter()
            .filter(|&&b| biome_name(b as usize).contains("caves") || biome_name(b as usize).contains("deep_dark"))
            .count();
    }
    println!("{seen:?}");
    assert!(seen.keys().any(|b| b.contains("caves") || b.contains("deep_dark")), "no cave biomes");
    assert_eq!(old_caves, 0);
}

#[test]
fn the_open_sea_meets_each_continent_without_a_wall() {
    let g = gen(4242);
    // Across the south edge of the spawn continent's square and on into the open sea: the
    // seam and the shelf. Everything beyond the square is under water, and the floor steps at
    // most a few blocks from one column to the next.
    let [sx, _, _] = g.spawn();
    let edge = g.square(0, 0).expect("spawn continent");
    let z_edge = edge.1 + edge.2;
    let mut last: Option<i32> = None;
    let mut worst = 0;
    for z in z_edge - 64..z_edge + 700 {
        let (y, water) = g.ground(sx, z);
        if z >= z_edge {
            assert!(water.is_some(), "dry at {sx} {z} beyond the square");
        }
        if let Some(l) = last {
            worst = worst.max((y - l).abs());
        }
        last = Some(y);
    }
    assert!(worst <= 6, "the floor steps {worst} blocks");
}

/// A world the tuner sent plants the tree species made or changed in its tree lab (its
/// definition's `species`, as the tuner writes them), and a world of a generation from before
/// definitions carried species plants the built-in ones whatever its definition says, so its
/// chunks still to come match those already made.
#[test]
fn the_tuners_own_tree_species_are_planted_from_their_generation_on() {
    use terrain_core::flora::builtin_species;
    use terrain_native::{builtin_world_json, SPECIES_GENERATION, TREE_INTS};
    // Every built-in species half as tall, as if each had been changed in the tree lab.
    let shorter: Vec<_> = builtin_species()
        .into_iter()
        .map(|mut sp| {
            sp.shape.height_m *= 0.5;
            sp
        })
        .collect();
    let def = |generation: u32, species: bool| {
        let mut v: serde_json::Value = serde_json::from_str(&builtin_world_json()).unwrap();
        v["generation"] = generation.into();
        if species {
            v["species"] = serde_json::to_value(&shorter).unwrap();
        }
        WorldDef::read(&v.to_string()).expect("a definition the generator reads")
    };
    // The far view's trees round the spawn: their heights, in tenths of a block.
    let heights = |d: WorldDef| {
        let g = Gen::new(d, 1907, MIN_Y, HEIGHT);
        let [x, _, z] = g.spawn();
        let mut out = Vec::new();
        g.trees(x - 1024, z - 1024, 128, 16, &mut out);
        out.chunks(TREE_INTS).map(|t| t[3] as i64).collect::<Vec<_>>()
    };
    let (plain, own) = (heights(def(SPECIES_GENERATION, false)), heights(def(SPECIES_GENERATION, true)));
    assert!(plain.len() > 100, "{} trees round the spawn", plain.len());
    let mean = |h: &[i64]| h.iter().sum::<i64>() as f64 / h.len().max(1) as f64;
    assert!(mean(&own) < 0.8 * mean(&plain), "own species {} against built-in {}", mean(&own), mean(&plain));
    let older = SPECIES_GENERATION - 1;
    assert_eq!(heights(def(older, true)), heights(def(older, false)), "an older world's trees changed");
}
