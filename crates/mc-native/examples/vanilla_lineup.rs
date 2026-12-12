//! A flat showroom save of trees side by side, to compare worlds of vanilla blocks with the mod's:
//! for each species, its tree as SRTG builds it, then the same tree in vanilla blocks each way
//! (`VanillaTrees`: logs, leafy, fences, and pruned, leafy as worlds of generation 2 on make it), in
//! one row along x, a little more than a crown apart. The trees are placed by a data pack's
//! functions (one `/function` a tree, the area force-loaded first), and a DevTour flag shoots each
//! species' five trees from the south.
//!
//!     cargo run -p mc-native --release --example vanilla_lineup -- <saves dir> <name> <devtour.flag> [species …]

use std::fmt::Write as _;
use std::fs;
use std::path::PathBuf;

use mc_export::blocks::{self, State};
use mc_export::{write_flat_world, McVersion};
use terrain_core::flora::{builtin_species, grow_one, VBlock, VanillaTrees, Voxel, LEAVES, WOODS};

/// Species shot close up too, each of their four trees.
const CLOSE: [&str; 5] = ["red_oak", "scots_pine", "norway_spruce", "umbrella_acacia", "white_willow"];
/// The trees' foot: the first block above the grass (the grass's top block is at 62).
const GROUND: i32 = 63;

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let saves = PathBuf::from(args.get(1).expect("saves dir"));
    let name = args.get(2).cloned().unwrap_or_else(|| "Vanilla Trees".into());
    let flag = PathBuf::from(args.get(3).expect("devtour flag path"));
    let wanted: Vec<String> = if args.len() > 4 {
        args[4..].to_vec()
    } else {
        [
            "red_oak",
            "sugar_maple",
            "paper_birch",
            "european_beech",
            "norway_spruce",
            "scots_pine",
            "balsam_fir",
            "umbrella_acacia",
            "white_willow",
            "japanese_cherry",
            "coast_redwood",
            "coconut_palm",
            "red_mangrove",
            "saguaro",
        ]
        .iter()
        .map(|s| s.to_string())
        .collect()
    };
    let mc = McVersion {
        data_version: 5023,
        name: "26.3".into(),
        pack_format: 121,
        overworld_dimension: Some(
            include_str!("../../../mod/common/src/main/resources/data/terraintool/dimension_type/overworld.json")
                .to_string(),
        ),
    };
    let layers =
        [("minecraft:bedrock", 1), ("minecraft:stone", 116), ("minecraft:dirt", 9), ("minecraft:grass_block", 1)];
    let dir = write_flat_world(&saves, &name, true, &mc, &layers, "minecraft:plains").expect("write the save");
    let pack = dir.join("datapacks/lineup");
    let funcs = pack.join("data/lineup/function");
    fs::create_dir_all(&funcs).unwrap();
    fs::write(pack.join("pack.mcmeta"), "{\n  \"pack\": {\n    \"description\": \"SRTG trees in vanilla blocks, side by side\",\n    \"min_format\": 121,\n    \"max_format\": 121\n  }\n}\n").unwrap();

    let species = builtin_species();
    let mut all = String::new();
    let mut tour = String::from(
        "# SRTG trees in vanilla blocks: each species as SRTG builds it, then logs, leafy, fences, pruned (west to east)\n",
    );
    let mut x = 16;
    let mut views = String::new();
    for id in &wanted {
        let Some(sp) = species.iter().find(|s| &s.id == id) else {
            eprintln!("no species {id}");
            continue;
        };
        let model = grow_one(sp, 1.0, 5);
        let wood = WOODS.iter().position(|w| *w == sp.wood).unwrap_or(0);
        let leaf = LEAVES.iter().position(|l| *l == sp.leaf).unwrap_or(0);
        let (vw, vl) = (blocks::VANILLA_WOOD_OF[wood], blocks::vanilla_leaf(&sp.leaf));
        let step = (2 * model.reach + 6).max(16);
        let mut xs = Vec::new();
        for (k, style) in [None].into_iter().chain(VanillaTrees::ALL.map(Some)).enumerate() {
            let mut f = String::new();
            let cmd = |f: &mut String, p: [i32; 3], s: State| {
                writeln!(f, "setblock {} {} {} {}", x + p[0], GROUND + p[1], p[2], s.to_command_string()).unwrap();
            };
            match style {
                None => {
                    for &(p, v) in &model.voxels {
                        let s = match v {
                            Voxel::Wood { thickness, conn, diag } => State::branch(wood, thickness, conn, diag),
                            Voxel::Log => State::log(wood),
                            Voxel::Leaves { distance, facing } => State::foliage(leaf, distance, 1, facing),
                            Voxel::Cactus { conn, thin } => State::saguaro(conn, thin),
                        };
                        cmd(&mut f, [p[0] as i32, p[1] as i32, p[2] as i32], s);
                    }
                }
                Some(style) => {
                    for &(p, b) in model.vanilla(style).iter() {
                        let s = match b {
                            VBlock::Log(axis) => State::vanilla_log(vw, axis),
                            VBlock::Bark => State::vanilla_bark(vw),
                            VBlock::Fence(faces) => State::vanilla_fence(blocks::VANILLA_FENCE_OF[vw], faces, false),
                            VBlock::Leaves(d) => State::vanilla_leaves(vl, d),
                            VBlock::Roots => State::vanilla_roots(false),
                            VBlock::Cactus => State::plant(
                                terrain_core::flora::builtin_plants().iter().position(|q| q.id == "cactus").unwrap(),
                                false,
                                false,
                                1,
                                0,
                            ),
                            VBlock::Sand => mc_export::blocks::Block::Sand.into(),
                        };
                        cmd(&mut f, [p[0] as i32, p[1] as i32, p[2] as i32], s);
                    }
                }
            }
            let fname = format!("{}_{}", sp.id, k);
            fs::write(funcs.join(format!("{fname}.mcfunction")), f).unwrap();
            writeln!(all, "function lineup:{fname}").unwrap();
            xs.push(x);
            x += step;
        }
        // From the south: the five together, filling the frame (16:9 at the game's 70 degrees
        // a side 1.24 times as wide as it is far), then close up each in turn for the main ones.
        let (h, r) = (model.height as f32, model.reach as f32);
        let last = xs[xs.len() - 1];
        let mid = (xs[0] + last) as f32 / 2.0;
        let half = (last - xs[0]) as f32 / 2.0 + r + 3.0;
        let back = (half / 1.2).max(h * 0.8).max(18.0);
        let eye = GROUND as f32 + h * 0.5;
        writeln!(views, "{} {:.1} {:.1} {:.1} 180 0", sp.id, mid, eye, back).unwrap();
        if CLOSE.contains(&sp.id.as_str()) {
            let near = (h * 0.75).max((2.0 * r + 4.0) * 0.9).max(12.0);
            for (k, label) in ["srtg", "logs", "leafy", "fences", "pruned"].iter().enumerate() {
                writeln!(views, "{}_{} {}.5 {:.1} {:.1} 180 0", sp.id, label, xs[k], GROUND as f32 + h * 0.45, near)
                    .unwrap();
            }
        }
        x += 24;
    }
    fs::write(funcs.join("all.mcfunction"), &all).unwrap();
    // Force-load the row (at most 256 chunks a command), then place the trees once loaded.
    let (cx1, mut cx) = (x >> 4, 0);
    while cx <= cx1 {
        let to = (cx + 47).min(cx1);
        writeln!(tour, "/forceload add {} -32 {} 32", cx * 16, to * 16 + 15).unwrap();
        cx = to + 1;
    }
    // Each tree its own call: a call runs at most 65536 commands.
    for line in all.lines() {
        writeln!(tour, "!/{line}").unwrap();
    }
    tour.push_str(&views);
    fs::write(&flag, tour).unwrap();
    println!("{} ({} blocks of row), tour in {}", dir.display(), x, flag.display());
}
