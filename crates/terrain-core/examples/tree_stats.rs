//! Prints block counts of grown trees, per species and variant, to spot sparse or bare ones.
//!
//!     cargo run -p terrain-core --release --example tree_stats -- [species ...]

use terrain_core::flora::{builtin_species, grow_one, Voxel};

fn main() {
    let only: Vec<String> = std::env::args().skip(1).collect();
    for sp in builtin_species().into_iter().filter(|sp| only.is_empty() || only.contains(&sp.id)) {
        let mut line = format!("{:20}", sp.id);
        for v in 0..8 {
            let t = grow_one(&sp, 1.0, v);
            let leaves = t.voxels.iter().filter(|(_, v)| matches!(v, Voxel::Leaves { .. })).count();
            line += &format!(" {:>3}m {:>4}/{:<4}", t.height, leaves, t.voxels.len() - leaves);
        }
        println!("{line}");
    }
}
