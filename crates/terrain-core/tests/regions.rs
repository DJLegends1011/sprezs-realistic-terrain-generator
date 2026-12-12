//! Continents cut into biome regions: each region simulated on its own, so editing one leaves
//! the rest alone; borders that blend and drain; and the same guarantees as everywhere else
//! (determinism, areas that match however they are cut, contained water, no tile seams).

use terrain_core::grid::distance_from;
use terrain_core::{builtin, generate_area, Area, Continent, RegionCache, Settings};

/// An 8 km continent of White Mountains and Canyon regions.
fn world() -> Settings {
    let mut s = Settings::default();
    s.continent.size_blocks = 8192.0;
    s.continent.cell_blocks = 64.0;
    s.palette = vec![builtin("white_mountains").unwrap(), builtin("canyon").unwrap()];
    for b in &mut s.palette {
        b.engine.erosion_steps = 40.0;
    }
    s
}

fn spills(a: &Area) -> usize {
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
    spills
}

#[test]
fn layout_mixes_the_palette() {
    let c = Continent::build(&world());
    assert!(c.regions.len() >= 4, "{} regions", c.regions.len());
    let names: Vec<_> = c.stats.biomes.iter().map(|b| b.name.as_str()).collect();
    assert_eq!(names.len(), 2, "expected both biomes, got {names:?}");
    let total: f32 = c.stats.biomes.iter().map(|b| b.share).sum();
    assert!((total - 1.0).abs() < 1e-3, "shares sum to {total}");
}

#[test]
fn blend_weights_are_smooth_and_sum_to_one() {
    let c = Continent::build(&world());
    let mut crossings = 0;
    for z in (512..7680).step_by(512) {
        let mut prev = c.layout.blend(512.0, z as f32);
        for x in (513..7680).step_by(1) {
            let b = c.layout.blend(x as f32, z as f32);
            let sum: f32 = b.iter().map(|(_, w)| w).sum();
            assert!((sum - 1.0).abs() < 1e-4, "weights sum to {sum} at {x},{z}");
            for (k, w) in b.iter() {
                let step = (w - prev.of(k)).abs();
                assert!(step < 0.02, "weight of region {k} jumps by {step} at {x},{z}");
            }
            crossings += (b.main() != prev.main()) as usize;
            prev = b;
        }
    }
    assert!(crossings > 4, "only {crossings} border crossings sampled");
}

#[test]
fn editing_one_region_leaves_the_others_alone() {
    let cache = RegionCache::default();
    let mut s = world();
    let first = Continent::build_with(&s, &cache, &|| false).unwrap();
    // Fix the layout, then change one region's relief and rock.
    s.regions = first.regions.clone();
    let before = Continent::build_with(&s, &cache, &|| false).unwrap();
    assert_eq!(before.stats.regions_simulated, 0, "an unchanged layout should come from the cache");
    let k = 1;
    s.regions[k].biome.inputs.relief_m *= 1.6;
    s.regions[k].biome.inputs.hardness = 0.9;
    let after = Continent::build_with(&s, &cache, &|| false).unwrap();
    assert_eq!(after.stats.regions_simulated, 1, "only the edited region re-simulates");
    // The ground everywhere outside the edited region is untouched (rims around lakes may
    // reach a cell over its border).
    let n = after.n;
    let near_k = |i: usize| {
        let (x, z) = ((i % n) as i64, (i / n) as i64);
        (-2..=2).any(|dz| {
            (-2..=2).any(|dx| {
                let (xx, zz) = (x + dx, z + dz);
                xx >= 0
                    && zz >= 0
                    && xx < n as i64
                    && zz < n as i64
                    && after.owner[(zz * n as i64 + xx) as usize] as usize == k
            })
        })
    };
    let mut changed_inside = 0;
    for i in 0..n * n {
        if near_k(i) {
            changed_inside += (before.height[i] != after.height[i]) as usize;
        } else {
            assert_eq!(
                before.height[i].to_bits(),
                after.height[i].to_bits(),
                "ground changed at cell {i} outside region {k}"
            );
        }
    }
    assert!(changed_inside > 100, "the edited region itself barely changed");
    // So are blocks well inside another region, away from rivers.
    let other = (0..before.regions.len()).find(|&j| j != k && before.region_stats[j].land_km2 > 4.0).unwrap();
    let outside: Vec<bool> = (0..n * n).map(|i| before.owner[i] as usize != other || before.ocean[i]).collect();
    let depth = distance_from(&outside, n);
    let cell = (0..n * n)
        .filter(|&i| !outside[i] && !before.river[i])
        .max_by(|&a, &b| depth[a].total_cmp(&depth[b]).then(a.cmp(&b)))
        .unwrap();
    let (x, z) = (((cell % n) as f32 * after.cell) as i32, ((cell / n) as f32 * after.cell) as i32);
    let a = generate_area(&before, &s, x - 48, z - 48, 96, 96);
    let b = generate_area(&after, &s, x - 48, z - 48, 96, 96);
    assert!(a.top.iter().zip(&b.top).all(|(p, q)| p.to_bits() == q.to_bits()), "blocks changed inside region {other}");
}

#[test]
fn borders_drain_to_the_sea() {
    // Regions meet over a shared lowland that falls to the coast, so water leaving them
    // doesn't pool along their borders.
    let c = Continent::build(&world());
    let n = c.n;
    let (mut border, mut flooded) = (0usize, 0usize);
    for i in 0..n * n {
        if c.ocean[i] {
            continue;
        }
        let (x, z) = (i % n, i / n);
        let on_border = x > 0
            && z > 0
            && x < n - 1
            && z < n - 1
            && [i - 1, i + 1, i - n, i + n].iter().any(|&j| !c.ocean[j] && c.owner[j] != c.owner[i]);
        if on_border {
            border += 1;
            flooded += c.lake[i].is_finite() as usize;
        }
    }
    assert!(border > 50, "{border} border cells");
    assert!((flooded as f32) < 0.03 * border as f32, "{flooded} of {border} border cells under lakes");
}

#[test]
fn world_split_areas_match_whole_area() {
    let s = world();
    let c = Continent::build(&s);
    // Straddles the tile boundary at x = 4096, so pieces use different tile sets.
    let (x0, z0) = (4040, 3900);
    let whole = generate_area(&c, &s, x0, z0, 112, 96);
    for (px, pz, w, h) in [(x0 + 56, z0, 56, 96), (x0, z0, 56, 40), (x0, z0 + 40, 56, 56)] {
        let part = generate_area(&c, &s, px, pz, w, h);
        for j in 0..h {
            for i in 0..w {
                let wi = (pz - z0) as usize * 112 + (px - x0) as usize + j * 112 + i;
                let pi = j * w + i;
                assert_eq!(
                    whole.top[wi].to_bits(),
                    part.top[pi].to_bits(),
                    "top at {},{}",
                    px + i as i32,
                    pz + j as i32
                );
                assert_eq!(whole.water[wi].to_bits(), part.water[pi].to_bits());
            }
        }
    }
}

#[test]
fn world_water_is_contained() {
    let s = world();
    let c = Continent::build(&s);
    let (x0, z0) = ((c.stats.focus[0] as i32 - 384).max(0), (c.stats.focus[1] as i32 - 384).max(0));
    let a = generate_area(&c, &s, x0, z0, 768, 768);
    assert_eq!(spills(&a), 0);
    assert!(a.stats.held_fraction < 0.001, "{:.3}% held", 100.0 * a.stats.held_fraction);
}

/// Height steps across detail-tile boundaries should look like steps anywhere else.
#[test]
fn no_seams_at_detail_tiles() {
    let s = world();
    let c = Continent::build(&s);
    let (x0, z0, size) = (3072, 3072, 2048); // crosses tile boundaries at 4096 both ways
    let a = generate_area(&c, &s, x0, z0, size, size);
    let (mut seam, mut ns, mut other, mut no) = (0.0f64, 0usize, 0.0f64, 0usize);
    for z in 0..size {
        for x in 0..size - 1 {
            let i = z * size + x;
            if a.water[i].is_finite() || a.water[i + 1].is_finite() {
                continue;
            }
            let d = (a.top[i + 1] - a.top[i]).abs() as f64;
            // Tile cores are 1024 wide; the blend spans 256 blocks either side of an edge.
            let wx = x0 + x as i32 + 1;
            if wx.rem_euclid(1024) == 0 {
                seam += d;
                ns += 1;
            } else {
                other += d;
                no += 1;
            }
        }
    }
    let ratio = (seam / ns as f64) / (other / no as f64);
    println!("seam ratio {ratio:.3}");
    assert!(ratio < 1.25, "steps at tile edges are {ratio:.2}× the usual");
}

#[test]
fn world_same_settings_same_blocks() {
    let s = world();
    let a = generate_area(&Continent::build(&s), &s, 4000, 4000, 64, 64);
    let b = generate_area(&Continent::build(&s), &s, 4000, 4000, 64, 64);
    assert!(a.top.iter().zip(&b.top).all(|(x, y)| x.to_bits() == y.to_bits()));
}
