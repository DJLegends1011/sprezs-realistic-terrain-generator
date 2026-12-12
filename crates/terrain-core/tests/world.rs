//! The world of continents: the layout keeps its promises (deterministic, never closer than
//! the ocean asked for, coast to coast or between squares, scale multiplying every continent's
//! size), previews are cheap, and continents of mixed biomes are mixes of the world's types.

use terrain_core::world::{gap, MIXED_REGION_KM, MIXED_REGION_KM_MIN};
use terrain_core::{builtin_biomes, preview, Continent, ContinentRecipe, World, WorldRules};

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

/// A world spaced by its continents' squares (made before mod 0.25).
fn world(scale: f32, ocean_km: f32) -> World {
    World::new(
        1907,
        WorldRules { continent_scale: scale, ocean_km, coast_spacing: 0.0, ..Default::default() },
        recipes(),
        &[],
    )
}

/// A world spaced by its continents' coasts.
fn coasts(seed: u32, scale: f32, ocean_km: f32) -> World {
    World::new(seed, WorldRules { continent_scale: scale, ocean_km, ..Default::default() }, recipes(), &[])
}

#[test]
fn coasts_are_the_sea_apart() {
    for (scale, km) in [(0.4f32, 0.05f32), (0.4, 2.0)] {
        let sea = km * 1000.0;
        let w = coasts(1907, scale, km);
        assert!(w.coast_spaced());
        let h = 15_000.0;
        let seas = w.coast_seas(-h, -h, h, h);
        assert!(seas.len() > 20, "{} continents", seas.len());
        // None nearer than the sea asked for (a block or two of rounding), and most just that.
        let mut near: Vec<f32> = seas.iter().map(|&(_, s)| s).collect();
        near.sort_by(f32::total_cmp);
        assert!(near[0] >= sea - 2.0, "{:?}", &near[..3]);
        let median = near[near.len() / 2];
        assert!((sea - 1.0..sea + 20.0).contains(&median), "median {median} for {sea}");
        assert!(w.travel(2).sea >= sea - 1.0);
        // The same, laid out again, asked for in another order, or a cell at a time.
        let all = w.within(-h, -h, h, h, 1000);
        let other = coasts(1907, scale, km);
        let first = all.last().unwrap();
        assert_eq!(other.cell(first.cell[0], first.cell[1]).as_ref(), Some(first));
        assert_eq!(other.within(-h, -h, h, h, 1000), all);
        for p in all.iter().step_by(5) {
            assert_eq!(w.cell(p.cell[0], p.cell[1]).as_ref(), Some(p));
        }
        // The spawn stands, its square on whole chunks like every one.
        assert!(w.cell(0, 0).is_some());
        assert!(all.iter().all(|p| p.origin[0] % 16.0 == 0.0 && p.origin[1] % 16.0 == 0.0));
    }
}

#[test]
fn layout_is_deterministic_and_keeps_its_ocean() {
    let w = world(1.0, 3.0);
    let a = w.within(-60_000.0, -60_000.0, 60_000.0, 60_000.0, 400);
    let b = world(1.0, 3.0).within(-60_000.0, -60_000.0, 60_000.0, 60_000.0, 400);
    assert!(a.len() > 20, "{} continents", a.len());
    assert_eq!(a, b);
    // Every two squares are at least half the sea apart, and most neighbours about the sea.
    let mut nearest = Vec::new();
    for (k, p) in a.iter().enumerate() {
        let mut best = f32::INFINITY;
        for (m, q) in a.iter().enumerate() {
            if m == k {
                continue;
            }
            let g = gap(p, q);
            assert!(g >= 1500.0 - 0.5, "{:?} and {:?} are {} apart", p.cell, q.cell, g);
            best = best.min(g);
        }
        nearest.push(best);
    }
    nearest.sort_by(f32::total_cmp);
    let median = nearest[nearest.len() / 2];
    assert!((1500.0..9000.0).contains(&median), "median sea to the nearest neighbour {median}");
    // The spawn always stands.
    assert!(w.cell(0, 0).is_some());
    // The same cell, asked for alone.
    for p in a.iter().take(10) {
        assert_eq!(w.cell(p.cell[0], p.cell[1]).as_ref(), Some(p));
    }
}

#[test]
fn a_tour_has_every_continent_once() {
    let n = recipes().len();
    let w = World::new(1907, WorldRules { continent_scale: 0.4, ocean_km: 0.5, ..Default::default() }, recipes(), &[])
        .touring();
    let all = w.within(-60_000.0, -60_000.0, 60_000.0, 60_000.0, 1000);
    let mut kinds: Vec<usize> = all.iter().map(|p| p.recipe).collect();
    kinds.sort();
    assert_eq!(kinds, (0..n).collect::<Vec<_>>(), "each recipe once");
    for (k, p) in all.iter().enumerate() {
        for q in &all[k + 1..] {
            assert!(gap(p, q) >= 500.0 - 0.5, "{:?} and {:?} are {} apart", p.cell, q.cell, gap(p, q));
        }
    }
    // The spawn's first, and the one asked for if one is.
    assert_eq!(w.cell(0, 0).map(|p| p.recipe), Some(0));
    let w = World::new(1907, WorldRules::default(), recipes(), &[]).starting_on(Some(5)).touring();
    assert_eq!(w.cell(0, 0).map(|p| p.recipe), Some(5));
}

#[test]
fn small_continents_have_lower_land() {
    let r = &recipes()[0];
    let at = |scale: f32, follow: f32| {
        let s = WorldRules { continent_scale: scale, heights_follow_scale: follow, ..Default::default() }.roll(r, 7);
        (
            s.regions[0].biome.inputs.relief_m,
            s.continent.lowland_m,
            s.continent.size_blocks,
            s.regions[0].biome.engine.lapse_c_per_km,
        )
    };
    let (relief, lowland, size, lapse) = at(0.85, 1.0);
    // At the tuned scale and above, as the recipe has them; below, times √(scale / 0.85).
    assert_eq!(at(1.5, 1.0).0, relief);
    let (small_relief, small_lowland, small_size, small_lapse) = at(0.25, 1.0);
    let f = (0.25f32 / 0.85).sqrt();
    assert!((small_relief - relief * f).abs() < 1e-3, "{small_relief} against {relief}");
    assert!((small_lowland - lowland * f).abs() < 1e-3);
    // The air cools faster with height to match: the same climate at the same share of the heights.
    assert!((small_lapse - lapse / f).abs() < 1e-3);
    assert!((small_size - size * 0.25 / 0.85).abs() < 1.0);
    // A world made before keeps its heights at any scale.
    assert_eq!(at(0.25, 0.0).0, relief);
}

#[test]
fn the_spawn_starts_on_the_recipe_asked_for() {
    let n = recipes().len();
    for seed in [1u32, 1907, 424_242] {
        for k in [0, n / 2, n - 1] {
            let w = World::new(seed, WorldRules::default(), recipes(), &[]).starting_on(Some(k));
            assert_eq!(w.cell(0, 0).map(|p| p.recipe), Some(k), "seed {seed}");
        }
        // Only the spawn: the rest are rolled as they were.
        let squares = WorldRules { coast_spacing: 0.0, ..Default::default() };
        let (a, b) = (
            World::new(seed, squares.clone(), recipes(), &[]),
            World::new(seed, squares, recipes(), &[]).starting_on(Some(0)),
        );
        assert_eq!(a.cell(3, 1).map(|p| p.recipe), b.cell(3, 1).map(|p| p.recipe));
    }
}

#[test]
fn scale_multiplies_every_continent_and_keeps_the_recipes() {
    let (one, two) = (world(1.0, 4.0), world(2.0, 4.0));
    // A cell may be open sea (its continent gave way to a neighbour); those that stand in both.
    let mut compared = 0;
    for j in -4..=4 {
        for i in -4..=4 {
            let (Some(a), Some(b)) = (one.cell(i, j), two.cell(i, j)) else { continue };
            assert_eq!((a.recipe, a.seed), (b.recipe, b.seed));
            assert!((b.size - 2.0 * a.size).abs() < 1.0, "{} vs {}", a.size, b.size);
            assert_eq!(two.settings(&b).continent.size_blocks, b.size);
            compared += 1;
        }
    }
    assert!(compared > 20, "{compared}");
    assert_eq!(one.recipes, two.recipes);
}

#[test]
fn previews_cost_the_same_at_any_scale() {
    let w = world(2.5, 4.0);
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

#[test]
fn one_continent_is_alone_in_the_sea() {
    let w = World::new(1907, WorldRules { one_continent: 1.0, ..Default::default() }, recipes(), &[]);
    let all = w.within(-80_000.0, -80_000.0, 80_000.0, 80_000.0, 400);
    assert_eq!(all.len(), 1, "{all:?}");
    assert_eq!(all[0].cell, [0, 0]);
}

#[test]
fn a_stones_throw_apart_never_overlaps() {
    let w = world(1.0, 0.05);
    let a = w.within(-40_000.0, -40_000.0, 40_000.0, 40_000.0, 400);
    assert!(a.len() > 20, "{} continents", a.len());
    for (k, p) in a.iter().enumerate() {
        for q in a.iter().skip(k + 1) {
            assert!(gap(p, q) >= 25.0 - 0.5, "{:?} and {:?} are {} apart", p.cell, q.cell, gap(p, q));
        }
    }
}

/// A world of mixed biomes on `seed`, spaced by coasts, at the default scale.
fn mixed(seed: u32) -> World {
    World::new(seed, WorldRules { mixed_biomes: 1.0, ..Default::default() }, recipes(), &[])
}

#[test]
fn a_mixed_continents_partners_are_the_same_every_time_and_never_a_whole_coast_type() {
    let all = recipes();
    let whole = |k: usize| all[k].biome.landform.whole_continent();
    // The types shaped from their whole coast: the keys and the two lagoons.
    let mut named: Vec<&str> = (0..all.len()).filter(|&k| whole(k)).map(|k| all[k].biome.name.as_str()).collect();
    named.sort();
    assert_eq!(named, ["Bora Bora", "Florida Keys", "Moorea"]);
    let (w, again) = (mixed(1907), mixed(1907));
    let (mut one, mut two, mut of_whole) = (0, 0, 0);
    for j in -6..=6 {
        for i in -6..=6 {
            let Some(p) = w.cell(i, j) else { continue };
            let partners = w.partners(&p);
            // Laid out again, a cell at a time, the same partners.
            assert_eq!(again.cell(i, j).map(|q| again.partners(&q)), Some(partners.clone()), "cell {i},{j}");
            if whole(p.recipe) {
                assert!(partners.is_empty(), "{} has partners {partners:?}", all[p.recipe].biome.name);
                of_whole += 1;
                continue;
            }
            assert!(partners.len() <= 2, "{partners:?}");
            for (n, &k) in partners.iter().enumerate() {
                assert!(k != p.recipe && !whole(k) && !partners[..n].contains(&k), "cell {i},{j}: {partners:?}");
            }
            // The continent is its own type, its size and coast its own recipe's: it stands
            // where it would alone.
            let s = w.settings(&p);
            assert_eq!(s.palette.len(), 1 + partners.len());
            assert_eq!(s.palette[0].name, all[p.recipe].biome.name);
            assert_eq!(s.continent.size_blocks, p.size);
            one += (partners.len() == 1) as usize;
            two += (partners.len() == 2) as usize;
        }
    }
    assert!(one > 10 && two > 10 && of_whole > 0, "one partner {one}, two {two}, of whole types {of_whole}");
    // A world of one biome per continent has none, and its continents are their recipes alone.
    let plain = World::new(1907, WorldRules::default(), recipes(), &[]);
    let p = plain.cell(0, 0).unwrap();
    assert!(plain.partners(&p).is_empty());
    assert_eq!(plain.settings(&p), plain.rules.roll(&plain.recipes[p.recipe], p.seed));
    // With one continent, whose type alone has a weight, the others are mixed into it alike.
    let mut weights = vec![0.0; all.len()];
    weights[1] = 1.0;
    let one = World::new(
        1907,
        WorldRules { mixed_biomes: 1.0, one_continent: 1.0, ..Default::default() },
        recipes(),
        &weights,
    );
    let p = one.cell(0, 0).unwrap();
    assert_eq!(p.recipe, 1);
    assert!(!one.partners(&p).is_empty(), "the one continent has no partners");
}

#[test]
fn a_mixed_continent_has_its_biomes_in_regions_a_few_kilometres_across() {
    let w = mixed(1907);
    let mut built = 0;
    for p in w.within(-20_000.0, -20_000.0, 20_000.0, 20_000.0, 40) {
        let partners = w.partners(&p);
        if partners.is_empty() || built == 6 {
            continue;
        }
        let s = w.settings(&p);
        let km = s.continent.region_km;
        assert!((MIXED_REGION_KM_MIN..=MIXED_REGION_KM).contains(&km), "regions {km} km");
        let c = Continent::build(&s);
        let names: Vec<&str> = c.stats.biomes.iter().map(|b| b.name.as_str()).collect();
        let own = &w.recipes[p.recipe].biome.name;
        assert!(names.contains(&own.as_str()), "{own} isn't on its own continent: {names:?}");
        assert!(names.len() >= 2, "{own} with {partners:?} came out as {names:?}");
        // A layout's regions are about as far apart as they are wide.
        let spacing_km = c.stats.region_spacing * s.world.meters_per_block / 1000.0;
        assert!((0.7 * km..1.3 * km).contains(&spacing_km), "regions {spacing_km} km apart, {km} km asked for");
        built += 1;
    }
    assert_eq!(built, 6);
}
