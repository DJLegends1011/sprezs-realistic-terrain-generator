//! Lakes along rivers and ragged coasts: long lakes that lie on the rivers and hold their
//! water, and a coast that breaks up while the land stays the share asked for.

use terrain_core::{builtin, generate_area, Area, Continent, Settings};

/// A 6 km continent of White Mountains with a ragged coast, so it has long rivers.
fn world(river_lakes: f32) -> Settings {
    let mut b = builtin("white_mountains").unwrap();
    b.engine.erosion_steps = 60.0;
    b.water.river_lakes = river_lakes;
    b.water.lake_size_m = 500.0;
    let mut s = Settings { palette: vec![b], ..Settings::default() };
    s.continent.size_blocks = 6144.0;
    s.continent.cell_blocks = 32.0;
    s.continent.land_fraction = 0.55;
    s.continent.coast_shape = 0.5;
    s
}

/// Water faces open to the air (water beside lower dry ground).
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
fn lakes_along_rivers_lie_on_the_rivers_and_hold_their_water() {
    let none = Continent::build(&world(0.0));
    let c = Continent::build(&world(0.6));
    assert_eq!(none.stats.river_lakes, 0);
    assert!(c.stats.river_lakes >= 2, "only {} lakes along rivers", c.stats.river_lakes);
    let lake_cells = |c: &Continent| c.lake.iter().filter(|l| l.is_finite()).count() as f32;
    assert!(
        lake_cells(&c) > 1.1 * lake_cells(&none),
        "{} lake cells with lakes along rivers, {} without",
        lake_cells(&c),
        lake_cells(&none)
    );
    // Each lake's outlet is beside its water, and the water leaves it down a river.
    let n = c.n;
    let along = &c.lake_outlets[c.lake_outlets.len() - c.stats.river_lakes..];
    for &[x, z] in along {
        let i = (z / c.cell) as usize * n + (x / c.cell) as usize;
        let near = [i - 1, i + 1, i - n, i + n, i - n - 1, i - n + 1, i + n - 1, i + n + 1];
        assert!(near.iter().any(|&j| c.lake[j].is_finite()), "outlet at {x},{z} isn't beside a lake");
        assert!(
            near.iter().any(|&j| c.river[j] && !c.lake[j].is_finite()) || c.river[i],
            "no river leaves the lake at {x},{z}"
        );
    }
    // In blocks, the water stays in: no water beside lower dry ground.
    let [x, z] = along[0];
    let a = generate_area(&c, &world(0.6), x as i32 - 192, z as i32 - 192, 384, 384);
    assert!(a.water.iter().filter(|w| w.is_finite()).count() > 2000, "little water around the first lake");
    assert_eq!(spills(&a), 0, "water faces open to the air around the lake at {x},{z}");
}

#[test]
fn a_ragged_coast_keeps_the_land_share_and_breaks_up_the_outline() {
    let mut s = world(0.0);
    s.palette[0].engine.erosion_steps = 0.0;
    // Coastline length per square root of land: a round blob has the least.
    let mut outline = |shape: f32, land: f32| {
        s.continent.coast_shape = shape;
        s.continent.land_fraction = land;
        let c = Continent::build(&s);
        let n = c.n;
        let land_cells = c.ocean.iter().filter(|o| !**o).count();
        let mut coast = 0;
        for i in n..n * n - n {
            if !c.ocean[i] && (c.ocean[i - 1] || c.ocean[i + 1] || c.ocean[i - n] || c.ocean[i + n]) {
                coast += 1;
            }
        }
        (land_cells as f32 / (n * n) as f32, coast as f32 / (land_cells as f32).sqrt())
    };
    let (_, round) = outline(0.0, 0.45);
    for land in [0.3, 0.45, 0.6] {
        for shape in [0.3, 1.0] {
            let (share, _) = outline(shape, land);
            assert!((share - land).abs() < 0.01, "coast shape {shape}: {share:.3} land for {land}");
        }
    }
    let (_, ragged) = outline(1.0, 0.45);
    assert!(ragged > 1.5 * round, "coastline {ragged:.1} ragged, {round:.1} round");
}
