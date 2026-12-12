//! Writes an empty flat save (a showroom: deep stone under grass) for previewing builds in the
//! dev client or a player's game.
//!
//!     cargo run -p mc-native --release --example flat_world -- <saves dir> <name>

use std::path::PathBuf;

use mc_export::{write_flat_world, McVersion};

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let saves = PathBuf::from(args.get(1).expect("saves dir"));
    let name = args.get(2).cloned().unwrap_or_else(|| "Showroom".into());
    let mc = McVersion {
        data_version: 5023,
        name: "26.3".into(),
        pack_format: 121,
        overworld_dimension: Some(
            include_str!("../../../mod/common/src/main/resources/data/terraintool/dimension_type/overworld.json")
                .to_string(),
        ),
    };
    // Ground at Y 63 (the top of the grass at 62): bedrock, 116 of stone (deep enough for a
    // mine), 9 of dirt, grass.
    let layers =
        [("minecraft:bedrock", 1), ("minecraft:stone", 116), ("minecraft:dirt", 9), ("minecraft:grass_block", 1)];
    let dir = write_flat_world(&saves, &name, true, &mc, &layers, "minecraft:plains").expect("write the save");
    println!("{}", dir.display());
}
