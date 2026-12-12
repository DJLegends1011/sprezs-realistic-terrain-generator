//! Trees: every species grows into a well-formed set of blocks (branches that join up,
//! foliage that knows how far it is from wood, nothing past the reach the exporter allows),
//! and forests are planted the same however the world is cut into areas.

use std::collections::HashMap;

use terrain_core::flora::{
    builtin_plants, builtin_species, deadwood, diagonal_fits, ground_cover, grow_one, land_bands, plant, plant_lod,
    species_for, PlacedTree, PlantForm, TreeForm, Voxel, DIAGONALS, GROUND_MARGIN, MAX_REACH,
};
use terrain_core::{builtin, generate_area, generate_area_strided, Continent, Settings};

const DIRS: [[i32; 3]; 6] = [[0, 0, -1], [1, 0, 0], [0, 0, 1], [-1, 0, 0], [0, 1, 0], [0, -1, 0]];

#[test]
fn every_species_grows_well_formed_trees() {
    for sp in builtin_species() {
        for variant in 0..3 {
            let t = grow_one(&sp, 1.0, variant);
            let at: HashMap<[i32; 3], Voxel> =
                t.voxels.iter().map(|(p, v)| ([p[0] as i32, p[1] as i32, p[2] as i32], *v)).collect();
            assert_eq!(at.len(), t.voxels.len(), "{}: two voxels in one place", sp.id);
            // The trunk stands a block into the ground; a mangrove on its roots, which do.
            let bases: &[[i32; 3]] = if sp.form == TreeForm::Mangrove { &[] } else { &[[0, -1, 0], [0, 0, 0]] };
            if sp.form == TreeForm::Mangrove {
                assert!(
                    at.iter().filter(|(p, v)| p[1] == -1 && matches!(v, Voxel::Wood { .. })).count() >= 5,
                    "{}: roots don't reach the ground",
                    sp.id
                );
            }
            for base in bases {
                assert!(
                    matches!(at.get(base), Some(Voxel::Wood { .. } | Voxel::Log | Voxel::Cactus { .. })),
                    "{}: no trunk at {base:?}",
                    sp.id
                );
            }
            let height = t.voxels.iter().map(|(p, _)| p[1] as f32).fold(0.0, f32::max);
            // Each tree varies by up to height_var either way; the top block is often bare.
            let (lo, hi) =
                (sp.shape.height_m * (1.0 - sp.shape.height_var), sp.shape.height_m * (1.0 + sp.shape.height_var));
            // A mangrove's crown stands on its roots, a metre and a half over the deepest water.
            let lift = if sp.form == TreeForm::Mangrove { sp.shape.water_m + 2.0 } else { 0.0 };
            assert!(
                height + 1.5 > 0.65 * lo && height < 1.3 * hi + lift,
                "{} variant {variant}: {height} blocks tall, expected about {}",
                sp.id,
                sp.shape.height_m
            );
            let (mut wood, mut leaves) = (0, 0);
            for (p, v) in &at {
                assert!(p[0].abs() <= MAX_REACH && p[2].abs() <= MAX_REACH, "{}: {p:?} is past the reach", sp.id);
                match *v {
                    Voxel::Wood { thickness, conn, diag } => {
                        wood += 1;
                        assert!(
                            thickness >= 2 && thickness <= 14 && thickness % 2 == 0,
                            "{}: thickness {thickness}",
                            sp.id
                        );
                        // An arm reaches a branch that reaches back, a log, or foliage that took a
                        // twig's place; or the edge of the reach.
                        for (k, d) in DIRS.iter().enumerate().filter(|(k, _)| conn >> k & 1 == 1) {
                            let n = [p[0] + d[0], p[1] + d[1], p[2] + d[2]];
                            let back: u8 = match k {
                                4 => 1 << 5,
                                5 => 1 << 4,
                                _ => 1 << ((k + 2) % 4),
                            };
                            match at.get(&n) {
                                Some(Voxel::Wood { conn: c, .. }) => {
                                    assert!(c & back != 0, "{}: {p:?} joins {n:?}, which doesn't join back", sp.id)
                                }
                                Some(Voxel::Log | Voxel::Leaves { .. } | Voxel::Cactus { .. }) => {}
                                None => assert!(
                                    n[0].abs() > MAX_REACH || n[2].abs() > MAX_REACH,
                                    "{}: {p:?} reaches into nothing at {n:?}",
                                    sp.id
                                ),
                            }
                        }
                        // Diagonal links likewise, and no more than a block can show (one half
                        // arm, or a rod through).
                        assert!(diagonal_fits(diag), "{}: {p:?} has diagonal links {diag:#b}", sp.id);
                        for (k, d) in DIAGONALS.iter().enumerate().filter(|(k, _)| diag >> k & 1 == 1) {
                            let n = [p[0] + d[0], p[1] + d[1], p[2] + d[2]];
                            let back = DIAGONALS.iter().position(|e| *e == [-d[0], -d[1], -d[2]]).unwrap();
                            match at.get(&n) {
                                Some(Voxel::Wood { diag: c, .. }) => assert!(
                                    c >> back & 1 == 1,
                                    "{}: {p:?} reaches diagonally to {n:?}, which doesn't reach back",
                                    sp.id
                                ),
                                Some(Voxel::Log | Voxel::Leaves { .. } | Voxel::Cactus { .. }) => {}
                                None => assert!(
                                    n[0].abs() > MAX_REACH || n[2].abs() > MAX_REACH,
                                    "{}: {p:?} reaches diagonally into nothing at {n:?}",
                                    sp.id
                                ),
                            }
                        }
                    }
                    Voxel::Log => wood += 1,
                    Voxel::Cactus { conn, .. } => {
                        wood += 1;
                        // Cactus joins cactus, both ways.
                        for (k, d) in DIRS.iter().enumerate().filter(|(k, _)| conn >> k & 1 == 1) {
                            let n = [p[0] + d[0], p[1] + d[1], p[2] + d[2]];
                            let back: u8 = match k {
                                4 => 1 << 5,
                                5 => 1 << 4,
                                _ => 1 << ((k + 2) % 4),
                            };
                            assert!(
                                matches!(at.get(&n), Some(Voxel::Cactus { conn: c, .. }) if c & back != 0),
                                "{}: {p:?} joins {n:?}, which doesn't join back",
                                sp.id
                            );
                        }
                    }
                    Voxel::Leaves { distance, facing } => {
                        assert!(facing <= 4, "{}: facing {facing}", sp.id);
                        leaves += 1;
                        assert!((1..=7).contains(&distance), "{}: distance {distance}", sp.id);
                        // As the game counts it: one more than the nearest neighbour.
                        let nearest = DIRS
                            .iter()
                            .filter_map(|d| match at.get(&[p[0] + d[0], p[1] + d[1], p[2] + d[2]]) {
                                Some(Voxel::Leaves { distance, .. }) => Some(*distance),
                                Some(_) => Some(0),
                                None => None,
                            })
                            .min()
                            .unwrap_or(7);
                        assert_eq!(distance, (nearest + 1).min(7), "{}: foliage at {p:?}", sp.id);
                    }
                }
            }
            // Crowns, not bare sticks (cacti have none).
            assert!(
                sp.form == TreeForm::Cactus || 2 * leaves >= wood,
                "{} variant {variant}: {leaves} foliage for {wood} wood",
                sp.id
            );
        }
    }
}

/// A 2 km island of White Mountains.
fn forest() -> (Settings, Continent) {
    let mut b = builtin("white_mountains").unwrap();
    b.engine.erosion_steps = 30.0;
    let mut s = Settings { palette: vec![b], ..Settings::default() };
    s.continent.size_blocks = 2048.0;
    s.continent.cell_blocks = 16.0;
    let c = Continent::build(&s);
    (s, c)
}

fn key(t: &PlacedTree) -> (i32, i32) {
    (t.x, t.z)
}

#[test]
fn forests_are_planted_the_same_however_the_world_is_cut() {
    let (s, c) = forest();
    let [fx, fz] = c.stats.focus;
    let (x0, z0) = (fx as i32 - 160, fz as i32 - 160);
    let a = generate_area(&c, &s, x0, z0, 256, 256);
    let b = generate_area(&c, &s, x0 + 96, z0 + 64, 224, 256);
    let ta = plant(&c, &s, &a);
    let tb = plant(&c, &s, &b);
    assert!(ta.len() > 100, "only {} trees on 256×256 blocks of forest", ta.len());
    assert_eq!(plant(&c, &s, &a).len(), ta.len(), "planting isn't deterministic");
    let by_pos: HashMap<(i32, i32), &PlacedTree> = tb.iter().map(|t| (key(t), t)).collect();
    let mut shared = 0;
    for t in &ta {
        // Inside both areas, a block clear of their edges (where planting can't see the slope).
        let inside = |x0: i32, z0: i32, w: i32, h: i32| t.x > x0 && t.z > z0 && t.x < x0 + w - 1 && t.z < z0 + h - 1;
        if !inside(x0 + 96, z0 + 64, 224, 256) || !inside(x0, z0, 256, 256) {
            continue;
        }
        let u = by_pos.get(&key(t)).unwrap_or_else(|| panic!("tree at {},{} is missing from the other area", t.x, t.z));
        assert_eq!(
            (t.y, t.wood, t.leaf, t.turns, t.mirror),
            (u.y, u.wood, u.leaf, u.turns, u.mirror),
            "tree at {},{}",
            t.x,
            t.z
        );
        assert_eq!(t.model.voxels, u.model.voxels, "tree at {},{} grew differently", t.x, t.z);
        shared += 1;
    }
    assert!(shared > 30, "only {shared} trees in the overlap");
    // Trees stand on dry land, on the ground.
    for t in &ta {
        let i = (t.z - z0) as usize * 256 + (t.x - x0) as usize;
        assert!(!a.water[i].is_finite(), "tree in water at {},{}", t.x, t.z);
        assert_eq!(t.y, a.top[i].ceil() as i32);
    }
}

#[test]
fn more_clearings_open_more_of_the_forest() {
    let (mut s, c) = forest();
    let [fx, fz] = c.stats.focus;
    let a = generate_area(&c, &s, fx as i32 - 256, fz as i32 - 256, 512, 512);
    let mut count = |clearings: f32| {
        s.palette[0].flora.clearings = clearings;
        plant(&c, &s, &a).len() as f32
    };
    let full = count(0.0);
    assert!(full > 500.0, "only {full} trees with no clearings");
    // The share of the forest that goes is about the share asked for (patches a few hundred
    // blocks across, so one area only roughly matches the whole).
    let mut last = full;
    for share in [0.15, 0.3, 0.5, 0.7] {
        let n = count(share);
        assert!(n < last, "{share} clearings left {n} trees, no fewer than {last} with less");
        let gone = 1.0 - n / full;
        assert!((gone - share).abs() < 0.15, "{share} clearings took {gone:.2} of the trees");
        last = n;
    }
    assert_eq!(count(1.0), 0.0, "trees left with nothing but clearings");
}

#[test]
fn trees_follow_the_height_curve_up_the_land() {
    let (mut s, c) = forest();
    let [fx, fz] = c.stats.focus;
    let (x0, z0) = (fx as i32 - 256, fz as i32 - 256);
    let a = generate_area(&c, &s, x0, z0, 512, 512);
    let bands = land_bands(&c);
    // How far up its region's land a tree stands (0 its lowest, 1 its highest).
    let up = |t: &PlacedTree| {
        let i = (t.z as f32 / c.cell) as usize * c.n + (t.x as f32 / c.cell) as usize;
        let (low, high) = bands[c.owner[i] as usize];
        (t.y as f32 - low) / (high - low)
    };
    // Count and mean height of the living trees below and above `split` of the way up.
    let mut stats = |points: [f32; 6], split: f32| {
        let f = &mut s.palette[0].flora;
        [f.height_0, f.height_20, f.height_40, f.height_60, f.height_80, f.height_100] = points;
        let trees: Vec<PlacedTree> = plant(&c, &s, &a).into_iter().filter(|t| t.wood != "pale_oak").collect();
        let part = |below: bool| {
            let h: Vec<f32> =
                trees.iter().filter(|t| (up(t) < split) == below).map(|t| t.model.height as f32).collect();
            (h.len() as f32, h.iter().sum::<f32>() / h.len().max(1) as f32)
        };
        (part(true), part(false))
    };
    // Full height low down, falling to nothing from three fifths of the way up.
    let ((n_low0, h_low0), (n_high0, h_high0)) = stats([1.0; 6], 0.3);
    let ((n_low1, h_low1), _) = stats([1.0, 1.0, 0.6, 0.15, 0.0, 0.0], 0.3);
    assert!(n_high0 > 100.0, "only {n_high0} trees above three tenths of the way up");
    assert!(
        (n_low1 / n_low0 - 1.0).abs() < 0.05 && (h_low1 / h_low0 - 1.0).abs() < 0.12,
        "low trees changed: {n_low0} → {n_low1}, {h_low0:.1} → {h_low1:.1} blocks"
    );
    let (_, (n_top0, h_top0)) = stats([1.0; 6], 0.62);
    let (_, (n_top1, h_top1)) = stats([1.0, 1.0, 0.6, 0.15, 0.0, 0.0], 0.62);
    assert!(n_top1 < 0.6 * n_top0, "{n_top1} trees high up with the curve falling to nothing, {n_top0} without");
    assert!(h_top1 < 0.4 * h_top0, "high trees {h_top1:.1} blocks tall with the curve, {h_top0:.1} without");
    let _ = h_high0;
}

#[test]
fn your_own_species_replace_and_join_the_built_in_ones() {
    let (mut s, c) = forest();
    let mut maple = builtin_species().into_iter().find(|sp| sp.id == "sugar_maple").unwrap();
    maple.shape.height_m = 6.0;
    let mut mine = maple.clone();
    mine.id = "wind_bent".into();
    s.species = vec![maple, mine];
    let all = species_for(&s);
    assert_eq!(all.len(), builtin_species().len() + 1);
    assert_eq!(all.iter().find(|sp| sp.id == "sugar_maple").unwrap().shape.height_m, 6.0);
    assert!(all.iter().any(|sp| sp.id == "wind_bent"));
    // A biome planting only the new species grows it.
    let b = &mut s.palette[0];
    b.trees = vec![terrain_core::flora::TreeChoice { species: "wind_bent".into(), share: 1.0 }];
    let c2 = Continent::build(&s);
    let [fx, fz] = c2.stats.focus;
    let a = generate_area(&c2, &s, fx as i32 - 64, fz as i32 - 64, 128, 128);
    let trees = plant(&c2, &s, &a);
    assert!(!trees.is_empty(), "nothing planted");
    let tallest = trees.iter().map(|t| t.model.height).max().unwrap();
    assert!(tallest <= 10, "trees of a 6 m species up to {tallest} blocks tall");
    let _ = c;
}

#[test]
fn dead_trees_stand_bare_and_whole() {
    let (s, c) = forest();
    let [fx, fz] = c.stats.focus;
    let a = generate_area(&c, &s, fx as i32 - 128, fz as i32 - 128, 256, 256);
    let trees = plant(&c, &s, &a);
    let dead: Vec<&PlacedTree> = trees.iter().filter(|t| t.wood == "pale_oak").collect();
    assert!(!dead.is_empty() && dead.len() * 10 < trees.len(), "{} dead trees of {}", dead.len(), trees.len());
    for t in dead {
        let at: HashMap<[i32; 3], Voxel> =
            t.model.voxels.iter().map(|(p, v)| ([p[0] as i32, p[1] as i32, p[2] as i32], *v)).collect();
        assert!(
            matches!(at.get(&[0, 0, 0]), Some(Voxel::Wood { .. } | Voxel::Log)),
            "dead tree at {},{} has no foot",
            t.x,
            t.z
        );
        for (p, v) in &at {
            match *v {
                Voxel::Wood { conn, diag, .. } => {
                    // Every arm reaches wood that stays.
                    for (k, d) in DIRS.iter().enumerate().filter(|(k, _)| conn >> k & 1 == 1) {
                        let n = [p[0] + d[0], p[1] + d[1], p[2] + d[2]];
                        assert!(
                            matches!(at.get(&n), Some(Voxel::Wood { .. } | Voxel::Log)),
                            "dead tree at {},{}: {p:?} reaches into nothing at {n:?}",
                            t.x,
                            t.z
                        );
                    }
                    assert!(diagonal_fits(diag));
                    for d in DIAGONALS.iter().enumerate().filter(|(k, _)| diag >> k & 1 == 1).map(|(_, d)| d) {
                        assert!(
                            at.contains_key(&[p[0] + d[0], p[1] + d[1], p[2] + d[2]]),
                            "dead tree at {},{}: {p:?} reaches diagonally into nothing",
                            t.x,
                            t.z
                        );
                    }
                }
                Voxel::Log => {}
                _ => panic!("dead tree at {},{} has {v:?}", t.x, t.z),
            }
        }
    }
}

#[test]
fn fallen_logs_lie_in_the_forest_not_in_its_clearings() {
    let (mut s, c) = forest();
    let [fx, fz] = c.stats.focus;
    let mut logs = |clearings: f32| {
        s.palette[0].flora.clearings = clearings;
        let mut a = generate_area(&c, &s, fx as i32 - 256, fz as i32 - 256, 512, 512);
        let trees = plant(&c, &s, &a);
        deadwood(&c, &s, &mut a, &trees).len() as f32
    };
    let (closed, open) = (logs(0.0), logs(0.7));
    assert!(closed > 20.0, "only {closed} fallen logs in a closed forest");
    // Most of the land open, most of the logs gone with the trees.
    assert!(open < 0.5 * closed, "{open} fallen logs with 70% clearings, {closed} without");
}

#[test]
fn fallen_logs_lie_straight_on_dry_ground_clear_of_trees() {
    let (s, c) = forest();
    let [fx, fz] = c.stats.focus;
    let (x0, z0) = (fx as i32 - 128, fz as i32 - 128);
    let mut a = generate_area(&c, &s, x0, z0, 256, 256);
    let before = a.top.clone();
    let trees = plant(&c, &s, &a);
    let logs = deadwood(&c, &s, &mut a, &trees);
    assert!(logs.len() > 5, "only {} fallen logs on 256×256 blocks of forest", logs.len());
    let at = |x: i32, z: i32| (z - z0) as usize * 256 + (x - x0) as usize;
    for l in &logs {
        assert!((3..=7).contains(&l.len) && (3..=7).contains(&l.half), "{l:?}");
        // Bedded: the ground under it lies on a straight line, moved little to get there.
        let tops: Vec<f32> = l.cells().map(|(x, z)| a.top[at(x, z)]).collect();
        for w in tops.windows(3) {
            assert!((w[0] - 2.0 * w[1] + w[2]).abs() < 1e-3, "log at {},{} bends: {tops:?}", l.x, l.z);
        }
        for (x, z) in l.cells() {
            assert!(!a.water[at(x, z)].is_finite(), "log in water at {x},{z}");
            assert!((a.top[at(x, z)] - before[at(x, z)]).abs() < 0.9, "ground under the log at {x},{z} moved too far");
            assert!(!trees.iter().any(|t| (t.x, t.z) == (x, z)), "log through a tree at {x},{z}");
        }
    }
}

#[test]
fn ground_plants_suit_their_ground_however_the_world_is_cut() {
    let (s, c) = forest();
    let plants = builtin_plants();
    let [fx, fz] = c.stats.focus;
    let (x0, z0) = (fx as i32 - 160, fz as i32 - 160);
    let (ax, az, aw, ah) = (x0, z0, 256usize, 256usize);
    let (bx, bz, bw, bh) = (x0 + 80, z0 + 48, 240usize, 256usize);
    let a = generate_area(&c, &s, ax, az, aw, ah);
    let b = generate_area(&c, &s, bx, bz, bw, bh);
    let ga = ground_cover(&c, &s, &a, &plant(&c, &s, &a));
    let gb = ground_cover(&c, &s, &b, &plant(&c, &s, &b));
    // Same plants wherever both areas see the whole neighbourhood: trees' reach for shade,
    // the ground margin for water.
    let m = MAX_REACH + GROUND_MARGIN;
    let mut shared = 0;
    for z in (az.max(bz) + m)..((az + ah as i32).min(bz + bh as i32) - m) {
        for x in (ax.max(bx) + m)..((ax + aw as i32).min(bx + bw as i32) - m) {
            let ia = (z - az) as usize * aw + (x - ax) as usize;
            let ib = (z - bz) as usize * bw + (x - bx) as usize;
            assert_eq!(ga[ia], gb[ib], "ground plant at {x},{z}");
            shared += 1;
        }
    }
    assert!(shared > 10_000, "only {shared} columns compared");

    // Every plant on ground it grows on: dry soil it lists, or still water if it floats.
    let mut count = HashMap::new();
    for (i, g) in ga.iter().enumerate() {
        let Some(g) = g else { continue };
        let p = &plants[g.plant as usize];
        *count.entry(p.id.as_str()).or_insert(0) += 1;
        if p.form == PlantForm::Floating {
            assert!(a.water[i].is_finite(), "{} on dry ground", p.id);
        } else if p.form == PlantForm::Emergent && a.water[i].is_finite() {
            // Reeds wade in a block of water.
            assert_eq!(a.water[i].floor() - a.top[i].round(), 1.0, "{} in deep water", p.id);
        } else {
            assert!(!a.water[i].is_finite(), "{} in water", p.id);
            let soil = terrain_core::MATERIAL_NAMES[a.mat[i] as usize];
            assert!(p.soils.iter().any(|s| s == soil), "{} on {soil}", p.id);
        }
        assert!((1..=4).contains(&g.amount) && g.facing < 4);
    }
    let covered: usize = count.values().sum();
    assert!(covered > aw * ah / 10, "plants on only {covered} of {} columns", aw * ah);
    // The forest floor and the open differ: leaf litter only lies under broadleaf crowns, and
    // ferns favour shade while grass favours sun.
    let trees = plant(&c, &s, &a);
    let mut under = vec![(false, false); aw * ah];
    for t in &trees {
        let broad = !matches!(t.leaf, "spruce" | "pine");
        for (p, v) in t.voxels() {
            let (x, z) = (p[0] - ax, p[2] - az);
            if matches!(v, Voxel::Leaves { .. }) && x >= 0 && z >= 0 && (x as usize) < aw && (z as usize) < ah {
                let e = &mut under[z as usize * aw + x as usize];
                e.0 = true;
                e.1 |= broad;
            }
        }
    }
    let share = |id: &str, shaded: bool| {
        let (mut n, mut of) = (0, 0);
        for (i, g) in ga.iter().enumerate() {
            if let Some(g) = g {
                if under[i].0 == shaded {
                    of += 1;
                    n += (plants[g.plant as usize].id == id) as usize;
                }
            }
        }
        n as f32 / of.max(1) as f32
    };
    for (i, g) in ga.iter().enumerate() {
        if let Some(g) = g {
            if plants[g.plant as usize].id == "leaf_litter" {
                assert!(under[i].1, "leaf litter in the open at column {i}");
            }
        }
    }
    assert!(
        share("lady_fern", true) > 2.0 * share("lady_fern", false),
        "ferns: {} in shade, {} in the open",
        share("lady_fern", true),
        share("lady_fern", false)
    );
    assert!(
        share("meadow_grass", false) > 2.0 * share("meadow_grass", true),
        "grass: {} in the open, {} in shade",
        share("meadow_grass", false),
        share("meadow_grass", true)
    );
}

#[test]
fn trees_seen_from_afar_stand_where_the_real_ones_do() {
    let (s, c) = forest();
    let [fx, fz] = c.stats.focus;
    let (x0, z0) = (fx as i32 - 256, fz as i32 - 256);
    // At full resolution, exactly the real trees: the same sites, species and choices.
    let a = generate_area(&c, &s, x0, z0, 512, 512);
    let real = plant(&c, &s, &a);
    let (kinds, far) = plant_lod(&c, &s, &a);
    let mut rp: Vec<(i32, i32, i32)> = real.iter().map(|t| (t.x, t.y, t.z)).collect();
    let mut fp: Vec<(i32, i32, i32)> = far.iter().map(|t| (t.x, t.y, t.z)).collect();
    rp.sort();
    fp.sort();
    assert_eq!(rp, fp, "far trees stand elsewhere than the real ones");
    for t in &real {
        let f = far.iter().find(|f| (f.x, f.z) == (t.x, t.z)).unwrap();
        assert_eq!(
            (kinds[f.kind as usize].leaf, kinds[f.kind as usize].wood),
            (t.leaf, t.wood),
            "tree at {},{}",
            t.x,
            t.z
        );
        // About as tall as the real one, which varies around its species' height.
        assert!(
            f.dead || (f.height - t.model.height as f32).abs() <= 0.45 * f.height + 3.0,
            "tree at {},{}: {} far, {} real",
            t.x,
            t.z,
            f.height,
            t.model.height
        );
    }
    // From an area at a quarter the resolution, about as many.
    let coarse = generate_area_strided(&c, &s, x0, z0, 128, 128, 4);
    let (_, few) = plant_lod(&c, &s, &coarse);
    let ratio = few.len() as f32 / far.len() as f32;
    assert!((0.75..1.25).contains(&ratio), "{} far trees at stride 4, {} at full resolution", few.len(), far.len());
}
