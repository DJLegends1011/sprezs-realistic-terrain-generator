//! The Customize screen's map previews stay cheap however big the world's continents are.
//!
//! In a file of its own because it times itself: Cargo runs one test file at a time, so here the
//! preview isn't sharing the machine with the heavy world tests, which on a four-core CI machine
//! made it take over a hundred times longer than it does alone.

use terrain_core::{builtin_biomes, preview, ContinentRecipe, World, WorldRules};

/// Recipes from the built-in starters and wonders (those with a continent of their own).
fn recipes() -> Vec<ContinentRecipe> {
    builtin_biomes()
        .into_iter()
        .filter_map(|b| {
            Some(ContinentRecipe {
                biome: b.biome,
                continent: b.continent?,
                world: b.world.unwrap_or_default(),
                ranges: b.ranges,
                example: None,
            })
        })
        .collect()
}

#[test]
fn previews_cost_the_same_at_any_scale() {
    let w = World::new(
        1907,
        WorldRules { continent_scale: 2.5, ocean_km: 4.0, coast_spacing: 0.0, ..Default::default() },
        recipes(),
        &[],
    );
    let p = w.cell(0, 0).unwrap();
    let s = w.settings(&p);
    let t = std::time::Instant::now();
    let pv = preview(&s, 128, &|| false).expect("not cancelled");
    let ms = t.elapsed().as_millis();
    assert_eq!(pv.rgba.len(), 128 * 128 * 4);
    assert!(pv.land_km2 > 1.0, "land {}", pv.land_km2);
    // Generous for debug builds; release takes about a tenth of a second.
    assert!(ms < 20_000, "{ms} ms");
}
