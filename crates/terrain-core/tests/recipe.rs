//! Continent recipes: a new continent rolls each ranged setting within its range and keeps the
//! rest as tuned, the same way every time for the same seed; and the tuned continent opens
//! again exactly.

use terrain_core::recipe::rangeable;
use terrain_core::{builtin, Continent, ContinentRecipe, Example, Settings};

fn recipe() -> ContinentRecipe {
    let mut biome = builtin("white_mountains").unwrap();
    biome.engine.erosion_steps = 20.0;
    let mut r = ContinentRecipe { biome, ..ContinentRecipe::default() };
    r.continent.size_blocks = 4096.0;
    r.continent.cell_blocks = 32.0;
    r.ranges.insert("continent.size_blocks".into(), [1000.0, 8000.0]);
    r.ranges.insert("inputs.relief_m".into(), [80.0, 160.0]);
    r.ranges.insert("continent.land_fraction".into(), [0.5, 0.5]);
    r
}

#[test]
fn a_roll_draws_ranged_settings_within_their_ranges_and_keeps_the_rest() {
    let r = recipe();
    let spec = |key: &str| rangeable().into_iter().find(|(k, _)| k == key).unwrap().1;
    let (size_step, relief_step) = (spec("continent.size_blocks").step, spec("inputs.relief_m").step);
    let mut sizes = std::collections::BTreeSet::new();
    for seed in 1..60u32 {
        let s = r.roll(seed);
        assert_eq!(s.seed, seed);
        let size = s.continent.size_blocks;
        assert!((1000.0..=8000.0).contains(&size), "size {size}");
        assert!(((size / size_step).round() * size_step - size).abs() < 1e-3, "size {size} is off its step");
        let relief = s.palette[0].inputs.relief_m;
        assert!(
            (80.0..=160.0).contains(&relief) && ((relief / relief_step).round() * relief_step - relief).abs() < 1e-3,
            "relief {relief}"
        );
        // A range of one value is that value; settings without a range stay as tuned.
        assert_eq!(s.continent.land_fraction, 0.5);
        assert_eq!(s.palette[0].inputs.temperature_c, r.biome.inputs.temperature_c);
        assert_eq!(s.continent.cell_blocks, 32.0);
        // One region of the biome over the whole continent.
        assert_eq!(s.regions.len(), 1);
        assert_eq!(s.regions[0].biome, s.palette[0]);
        sizes.insert(size as i32);
    }
    assert!(sizes.len() >= 8, "only {} different sizes in 59 rolls", sizes.len());
    // The same seed rolls the same continent.
    assert_eq!(serde_json::to_string(&r.roll(7)).unwrap(), serde_json::to_string(&r.roll(7)).unwrap());
}

#[test]
fn a_new_range_leaves_the_others_rolls_alone() {
    let r = recipe();
    let mut more = r.clone();
    more.ranges.insert("water.lake_density".into(), [0.5, 4.0]);
    for seed in [3u32, 41, 977] {
        let (a, b) = (r.roll(seed), more.roll(seed));
        assert_eq!(a.continent.size_blocks, b.continent.size_blocks);
        assert_eq!(a.palette[0].inputs.relief_m, b.palette[0].inputs.relief_m);
        assert!((0.5..=4.0).contains(&b.palette[0].water.lake_density));
    }
}

#[test]
fn the_tuned_continent_opens_again_exactly() {
    let r = recipe();
    // Tune a continent: lay it out and keep its regions, as the tuner does.
    let tuned = Settings {
        seed: 4242,
        continent: r.continent.clone(),
        world: r.world.clone(),
        palette: vec![r.biome.clone()],
        ..Settings::default()
    };
    let first = Continent::build(&tuned);
    let mut kept = r.clone();
    kept.example = Some(Example { seed: 4242, regions: first.regions.clone() });
    let again = Continent::build(&kept.tuned());
    assert_eq!(first.height, again.height, "the tuned continent came out different");
    assert_eq!(
        first.lake.iter().filter(|l| l.is_finite()).count(),
        again.lake.iter().filter(|l| l.is_finite()).count()
    );
}
