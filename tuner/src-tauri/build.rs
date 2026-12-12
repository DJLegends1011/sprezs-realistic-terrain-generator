//! Tauri's build step, and the table of the mod's block files built into the tuner.
//!
//! The tuner draws the mod's blocks with the mod's own blockstates, models and textures. They are
//! built into the program, so it needs nothing from this repository once it is built and can be
//! copied anywhere. Only their bytes go in: `include_bytes!` reads each file when the tuner is
//! compiled and keeps no path.

use std::fmt::Write as _;
use std::fs;
use std::path::{Path, PathBuf};

/// Where the files come from, first match winning: art made by people (`art/`, which the jars
/// also take over the generated files), then the mod's resources. Relative to this crate.
const ROOTS: [&str; 2] = ["../../art", "../../mod/common/src/main/resources"];

/// The folders under each root the tuner reads blocks from (see `blocks.js`: a block's
/// blockstate, its models and their parents, and the textures they name, all under `block/`).
const FOLDERS: [&str; 3] =
    ["assets/terraintool/blockstates", "assets/terraintool/models/block", "assets/terraintool/textures/block"];

fn main() {
    write_mod_assets();
    tauri_build::build()
}

/// Writes `mod_assets.rs` into OUT_DIR: `MOD_ASSETS`, every file of FOLDERS as (path from the
/// root with forward slashes, its bytes), sorted by path for a binary search.
fn write_mod_assets() {
    let crate_dir = PathBuf::from(std::env::var_os("CARGO_MANIFEST_DIR").expect("Cargo sets CARGO_MANIFEST_DIR"));
    let mut files: Vec<(String, PathBuf)> = Vec::new();
    for root in ROOTS {
        let root = crate_dir.join(root);
        // A root that isn't there (art/ holds no blocks yet) is watched as a whole, since Cargo
        // would rerun this script on every build for a watched path that doesn't exist.
        println!("cargo:rerun-if-changed={}", root.display());
        for folder in FOLDERS {
            let dir = root.join(folder);
            if dir.is_dir() {
                println!("cargo:rerun-if-changed={}", dir.display());
            }
            collect(&root, &dir, &mut files);
        }
    }
    // Sorted, and then each path kept from its first root only: the sort is stable, so art/
    // stays ahead of the mod's resources.
    files.sort_by(|a, b| a.0.cmp(&b.0));
    files.dedup_by(|later, first| later.0 == first.0);
    if !files.iter().any(|(path, _)| path.starts_with("assets/terraintool/blockstates/")) {
        panic!("no blockstates under {}: the tuner would draw none of the mod's blocks", ROOTS[1]);
    }

    let mut out = String::from("/// The mod's block files: (path, bytes), sorted by path. Written by build.rs.\n");
    out.push_str("pub(crate) static MOD_ASSETS: &[(&str, &[u8])] = &[\n");
    for (path, file) in &files {
        let file = file.to_str().expect("the repository's paths are UTF-8");
        writeln!(out, "    ({path:?}, include_bytes!({file:?})),").unwrap();
    }
    out.push_str("];\n");
    let dest = PathBuf::from(std::env::var_os("OUT_DIR").expect("Cargo sets OUT_DIR")).join("mod_assets.rs");
    fs::write(dest, out).expect("write mod_assets.rs");
}

/// Adds every file under `dir` to `out`, named by its path from `root`.
fn collect(root: &Path, dir: &Path, out: &mut Vec<(String, PathBuf)>) {
    let Ok(entries) = fs::read_dir(dir) else { return };
    for entry in entries.flatten() {
        let path = entry.path();
        if path.is_dir() {
            collect(root, &path, out);
        } else if let Ok(rel) = path.strip_prefix(root) {
            let name = rel.components().map(|c| c.as_os_str().to_string_lossy()).collect::<Vec<_>>().join("/");
            // An absolute path (CARGO_MANIFEST_DIR is one), so `include_bytes!` finds it from OUT_DIR.
            out.push((name, path));
        }
    }
}
