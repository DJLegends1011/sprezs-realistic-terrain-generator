//! A structure's ground comes out the same every time it is planned.
//!
//! A chunk is made whenever the game asks for it, often in another session than its neighbour,
//! and the structure reaching across both is planned anew each time. So nothing in the planning
//! may depend on what differs from one run to the next: the order a hash map hands back its
//! entries is one such thing (each map has its own). These tests level the ground under every
//! template of the library several times over and compare.

use std::collections::BTreeMap;

use mc_export::structures::plan::{level, Local, Site};
use mc_export::structures::{library, Template};

/// The height the templates are placed at.
const Y: i32 = 80;

/// Dry land sloping gently two ways, 192 columns square round the origin, so the easing of a
/// structure's ground back into the land has heights to bridge on every side.
fn land() -> Local {
    let half = 96;
    let side = 2 * half;
    let mut top = Vec::with_capacity((side * side) as usize);
    for z in 0..side {
        for x in 0..side {
            top.push(Y as f32 + 0.07 * (x - half) as f32 - 0.04 * (z - half) as f32);
        }
    }
    Local { x0: -half, z0: -half, w: side, h: side, top, water: vec![f32::NAN; (side * side) as usize], sea: 40.0 }
}

/// What levelling template `t` at the origin does to the ground: each column's height (its bits,
/// to compare exactly) and flags.
fn levelled(t: &Template, rot: u8, fit: &str, local: &Local) -> BTreeMap<(i32, i32), (u32, u8)> {
    let mut site = Site::new(0, [0, 0], Y);
    level(&mut site, t, rot, 0, 0, Y, local, 5, fit);
    site.ground.iter().map(|(&column, g)| (column, (g.top.to_bits(), g.flags))).collect()
}

#[test]
fn every_templates_ground_is_levelled_the_same_each_time() {
    let lib = library();
    let local = land();
    // Each template the way its kind fits it to the ground, and every one as a levelled pad too
    // (as a village's and a cluster's are).
    let mut cases: Vec<(usize, String)> = (0..lib.templates.len()).map(|ti| (ti, "pad".to_string())).collect();
    for kind in &lib.kinds {
        if kind.fit != "pad" && kind.fit != "span" {
            cases.extend(kind.templates.iter().map(|&ti| (ti, kind.fit.clone())));
        }
    }
    cases.sort();
    cases.dedup();

    let (mut levelled_ground, mut with_earth, mut differing) = (0, 0, Vec::new());
    for (ti, fit) in &cases {
        let t = &lib.templates[*ti];
        // Turned each way where it has ground at heights of its own (a lawn, a terrace's walk),
        // which is where two levelled columns at different heights can be equally near.
        let raised = t.earth.iter().any(|e| e[2] != 0);
        with_earth += raised as usize;
        for rot in 0..if raised { 4 } else { 1 } {
            let first = levelled(t, rot, fit, &local);
            levelled_ground += first.len();
            for again in 0..4 {
                let now = levelled(t, rot, fit, &local);
                if now != first {
                    let columns = first.iter().filter(|(c, g)| now.get(*c) != Some(*g)).count();
                    differing.push(format!(
                        "  {} (fit {fit}, turned {rot}): {columns} columns differ on try {}",
                        t.name,
                        again + 2
                    ));
                    break;
                }
            }
        }
    }
    assert!(
        levelled_ground > 0 && with_earth > 0,
        "nothing was levelled: {} templates, {with_earth} with ground of their own",
        lib.templates.len()
    );
    assert!(differing.is_empty(), "the same template's ground came out differently:\n{}", differing.join("\n"));
}
