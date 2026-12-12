//! The guarantees the mod relies on: identical output for identical settings, and areas
//! that line up exactly no matter how the world is cut into pieces.

use terrain_core::{builtin, continent_key, generate_area, Area, Continent, Settings};

/// A 1 km island of one biome, quick to build.
fn small(biome: &str) -> Settings {
    let mut b = builtin(biome).unwrap_or_else(|| panic!("no built-in biome {biome}"));
    b.engine.erosion_steps = 30.0;
    // A 1 km island drains outward in many small basins (the largest is ~0.04 km²), so
    // lower the threshold for rivers to form.
    b.engine.river_area_km2 = 0.01;
    let mut s = Settings { palette: vec![b], ..Settings::default() };
    s.continent.size_blocks = 1024.0;
    s
}

fn fingerprint(a: &Area) -> u64 {
    let mut h: u64 = 0xcbf2_9ce4_8422_2325;
    let mut eat = |bytes: &[u8]| {
        for b in bytes {
            h ^= *b as u64;
            h = h.wrapping_mul(0x0100_0000_01b3);
        }
    };
    for i in 0..a.top.len() {
        eat(&a.top[i].to_bits().to_le_bytes());
        eat(&a.water[i].to_bits().to_le_bytes());
        eat(&[a.mat[i], a.soil[i], a.climate[2 * i], a.climate[2 * i + 1]]);
    }
    h
}

#[test]
fn same_settings_same_blocks() {
    let s = small("highlands");
    let a = generate_area(&Continent::build(&s), &s, 300, 300, 96, 96);
    let b = generate_area(&Continent::build(&s), &s, 300, 300, 96, 96);
    assert_eq!(fingerprint(&a), fingerprint(&b));
}

#[test]
fn split_areas_match_whole_area() {
    for biome in ["highlands", "hawaii", "marsh", "canyon"] {
        let s = small(biome);
        let c = Continent::build(&s);
        let whole = generate_area(&c, &s, 400, 380, 96, 80);
        // Generate the same rectangle as four uneven pieces, in a scrambled order.
        let pieces = [(437, 411, 59, 49), (400, 380, 37, 31), (437, 380, 59, 31), (400, 411, 37, 49)];
        for (x0, z0, w, h) in pieces {
            let part = generate_area(&c, &s, x0, z0, w, h);
            for j in 0..h {
                for i in 0..w {
                    let (wi, pi) = ((z0 - 380) as usize * 96 + (x0 - 400) as usize + j * 96 + i, j * w + i);
                    assert_eq!(
                        whole.top[wi].to_bits(),
                        part.top[pi].to_bits(),
                        "{biome} top at {},{}",
                        x0 + i as i32,
                        z0 + j as i32
                    );
                    assert_eq!(whole.water[wi].to_bits(), part.water[pi].to_bits(), "{biome} water");
                    assert_eq!(whole.mat[wi], part.mat[pi], "{biome} material");
                }
            }
        }
    }
}

/// Water faces open to air: water columns with a dry 4-neighbour lower than the surface.
pub fn spills(a: &Area) -> usize {
    let (w, h) = (a.w, a.h);
    let mut spills = 0;
    for z in 1..h - 1 {
        for x in 1..w - 1 {
            let i = z * w + x;
            if !a.water[i].is_finite() {
                continue;
            }
            for j in [i - 1, i + 1, i - w, i + w] {
                if !a.water[j].is_finite() && a.top[j] < a.water[i] {
                    spills += 1;
                }
            }
        }
    }
    spills
}

#[test]
fn water_is_contained() {
    // Every water column's 4-neighbours are water or solid up to the surface.
    for biome in ["highlands", "lakeland", "hawaii", "rainforest", "white_mountains", "canyon"] {
        let s = small(biome);
        let c = Continent::build(&s);
        let a = generate_area(&c, &s, 0, 0, 1024, 1024);
        assert_eq!(spills(&a), 0, "{biome}: water faces open to air");
    }
}

#[test]
fn rivers_flow_downhill() {
    let s = small("highlands");
    let c = Continent::build(&s);
    let max_flow = c.flow_km2.iter().zip(&c.ocean).filter(|(_, o)| !**o).map(|(f, _)| *f).fold(0.0, f32::max);
    assert!(!c.segs.is_empty(), "expected some rivers: {:?}, max flow {max_flow} km²", c.stats);
    for sg in &c.segs {
        assert!(sg.sb <= sg.sa + 1e-4, "river surface rises from {} to {}", sg.sa, sg.sb);
        assert!(sg.sb >= c.sea - 1e-4, "river surface below sea level");
    }
}

#[test]
fn rivers_only_cut_into_the_ground() {
    // River water lies in channels: carving never raises the ground (no levees or causeways
    // out to sea), and water is almost never held up by walls of raised ground.
    for biome in ["highlands", "newengland", "hawaii", "plains", "white_mountains"] {
        let s = small(biome);
        let c = Continent::build(&s);
        let a = generate_area(&c, &s, 0, 0, 1024, 1024);
        assert_eq!(a.stats.lifted_fraction, 0.0, "{biome}: river carving raised ground");
        assert!(
            a.stats.held_fraction < 0.001,
            "{biome}: {:.3}% of dry ground holds water up",
            100.0 * a.stats.held_fraction
        );
    }
}

#[test]
fn lakes_come_as_asked() {
    // The density is honoured, bigger lakes cover more ground, and no lake needs walls.
    let mut s = small("lakeland");
    s.continent.size_blocks = 4096.0;
    s.palette[0].water.lake_density = 0.0;
    s.palette[0].water.source_lakes = 0.0;
    let none = Continent::build(&s);
    s.palette[0].water.lake_density = 1.0;
    s.palette[0].water.lake_size_m = 120.0;
    let small_lakes = Continent::build(&s);
    s.palette[0].water.lake_size_m = 240.0;
    let big_lakes = Continent::build(&s);
    assert_eq!(none.stats.lakes_placed, 0);
    let land_km2: f32 = small_lakes.region_stats.iter().map(|r| r.land_km2).sum();
    assert_eq!(small_lakes.stats.lakes_requested, land_km2.round() as usize);
    assert!(small_lakes.stats.lakes_requested >= 4, "{:?}", small_lakes.stats);
    for c in [&small_lakes, &big_lakes] {
        assert_eq!(c.stats.lakes_placed, c.stats.lakes_requested, "{:?}", c.stats);
    }
    assert!(small_lakes.stats.lake_cells > none.stats.lake_cells);
    assert!(
        big_lakes.stats.lake_cells > small_lakes.stats.lake_cells,
        "{} vs {}",
        big_lakes.stats.lake_cells,
        small_lakes.stats.lake_cells
    );
    for c in [&small_lakes, &big_lakes] {
        for o in &c.lake_outlets {
            let a = generate_area(c, &s, o[0] as i32 - 96, o[1] as i32 - 96, 192, 192);
            assert_eq!(a.stats.lifted_fraction, 0.0);
            assert!(a.stats.held_fraction < 0.001, "lake at {o:?}: {:.2}% held up", 100.0 * a.stats.held_fraction);
        }
    }
}

#[test]
fn rivers_start_at_lakes() {
    let mut s = small("lakeland");
    s.continent.size_blocks = 4096.0;
    s.palette[0].water.lake_density = 0.0;
    s.palette[0].water.source_lakes = 1.0;
    let c = Continent::build(&s);
    assert!(c.stats.source_lakes >= 3, "{:?}", c.stats);
}

#[test]
fn cancelled_build_stops() {
    let s = small("highlands");
    assert!(Continent::build_cancellable(&s, &|| true).is_none());
    assert!(Continent::build_cancellable(&s, &|| false).is_some());
}

#[test]
fn continent_key_ignores_column_only_inputs() {
    let a = small("highlands");
    let mut b = a.clone();
    b.palette[0].inputs.temperature_c += 5.0;
    b.palette[0].engine.detail_amp *= 2.0;
    b.palette[0].canyon.coverage = 0.5;
    b.stages.partial_blocks = false;
    b.world.warp_amp = 3.0;
    assert_eq!(continent_key(&a), continent_key(&b));
    b.palette[0].inputs.relief_m += 10.0;
    assert_ne!(continent_key(&a), continent_key(&b));
}

#[test]
fn schema_matches_structs() {
    use terrain_core::{
        BiomeInputs, CanyonRules, ContinentRules, EngineConstants, PlacementRules, WaterRules, WorldSettings,
    };
    for (schema, json) in [
        (WaterRules::schema(), serde_json::to_value(WaterRules::default()).unwrap()),
        (ContinentRules::schema(), serde_json::to_value(ContinentRules::default()).unwrap()),
        (BiomeInputs::schema(), serde_json::to_value(BiomeInputs::default()).unwrap()),
        (EngineConstants::schema(), serde_json::to_value(EngineConstants::default()).unwrap()),
        (WorldSettings::schema(), serde_json::to_value(WorldSettings::default()).unwrap()),
        (CanyonRules::schema(), serde_json::to_value(CanyonRules::default()).unwrap()),
        (PlacementRules::schema(), serde_json::to_value(PlacementRules::default()).unwrap()),
    ] {
        assert_eq!(schema.len(), json.as_object().unwrap().len());
        for p in schema {
            assert!(json.get(p.id).is_some(), "{} missing from struct", p.id);
            assert!(p.min <= p.default && p.default <= p.max, "{} default out of range", p.id);
        }
    }
}

/// The terrain of a small continent of the built-in `newengland` biome, as a number. It moves
/// when that biome's own numbers (`presets.rs`) are edited on purpose: then put the value printed
/// in its place. If it moves after a change to the code, the change alters the terrain of every
/// world, those players already have too: stop (`crates/mc-native/tests/golden.rs` says why).
#[test]
fn golden() {
    let s = small("newengland");
    let a = generate_area(&Continent::build(&s), &s, 256, 256, 128, 128);
    let fp = fingerprint(&a);
    println!("golden fingerprint: {fp:#018x}");
    assert_eq!(
        fp, 0xdeb9_30e7_2c25_6f6c,
        "the terrain changed. If you edited the newengland biome's numbers on purpose, put the value \
         printed above in this test. If you changed code, the change alters worlds players already \
         have: stop (see crates/mc-native/tests/golden.rs)"
    );
}
