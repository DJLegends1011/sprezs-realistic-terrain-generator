//! Block files for drawing: vanilla ones read from the user's own Minecraft jar (nothing from Mojang
//! is bundled), the mod's own built into the tuner.

use std::collections::BTreeMap;
use std::fs::File;
use std::io::Read;
use std::path::PathBuf;

use serde::Serialize;

#[derive(Serialize)]
pub struct TextureBundle {
    /// Path of the jar the textures came from, if one was found.
    jar: Option<String>,
    /// Texture path (relative to assets/minecraft/textures, no extension) → PNG bytes.
    textures: BTreeMap<String, Vec<u8>>,
}

#[tauri::command]
pub async fn load_textures(names: Vec<String>) -> Result<TextureBundle, String> {
    tauri::async_runtime::spawn_blocking(move || {
        let Some(jar) = find_jar() else {
            return Ok(TextureBundle { jar: None, textures: BTreeMap::new() });
        };
        let mut zip = zip::ZipArchive::new(File::open(&jar).map_err(|e| e.to_string())?).map_err(|e| e.to_string())?;
        let mut textures = BTreeMap::new();
        for name in names {
            if let Ok(mut f) = zip.by_name(&format!("assets/minecraft/textures/{name}.png")) {
                let mut buf = Vec::new();
                if f.read_to_end(&mut buf).is_ok() {
                    textures.insert(name, buf);
                }
            }
        }
        Ok(TextureBundle { jar: Some(jar.display().to_string()), textures })
    })
    .await
    .map_err(|e| e.to_string())?
}

// The mod's block files, built into the program by build.rs: `MOD_ASSETS`, (path, bytes) sorted
// by path, art made by people taking the place of the generated files as in the jars.
include!(concat!(env!("OUT_DIR"), "/mod_assets.rs"));

/// One of the mod's block files built into the tuner, by its path (`assets/terraintool/...`).
fn mod_asset(path: &str) -> Option<&'static [u8]> {
    MOD_ASSETS.binary_search_by(|(p, _)| (*p).cmp(path)).ok().map(|i| MOD_ASSETS[i].1)
}

/// Game files by path, for drawing blocks with their own models: vanilla ones
/// (`assets/minecraft/...`) from the jar, the mod's (`assets/terraintool/...`) from the copies
/// built into the tuner. Path → bytes, for those found.
#[tauri::command]
pub async fn game_assets(paths: Vec<String>) -> Result<BTreeMap<String, Vec<u8>>, String> {
    tauri::async_runtime::spawn_blocking(move || {
        let mut out = BTreeMap::new();
        let mut zip = find_jar().and_then(|jar| zip::ZipArchive::new(File::open(jar).ok()?).ok());
        for path in paths {
            if path.contains("..") {
                continue;
            }
            if path.starts_with("assets/terraintool/") {
                if let Some(buf) = mod_asset(&path) {
                    out.insert(path, buf.to_vec());
                }
            } else if path.starts_with("assets/minecraft/") {
                if let Some(Ok(mut f)) = zip.as_mut().map(|z| z.by_name(&path)) {
                    let mut buf = Vec::new();
                    if f.read_to_end(&mut buf).is_ok() {
                        out.insert(path, buf);
                    }
                }
            }
        }
        Ok(out)
    })
    .await
    .map_err(|e| e.to_string())?
}

/// Newest release-numbered client jar in the standard launcher folder (see [`client_jars`]).
pub(crate) fn find_jar() -> Option<PathBuf> {
    client_jars().into_iter().next().map(|(_, jar)| jar)
}

/// The folders the official launcher keeps the game in, on Windows, macOS and Linux.
fn launcher_roots() -> Vec<PathBuf> {
    let mut roots = Vec::new();
    if let Some(appdata) = std::env::var_os("APPDATA") {
        roots.push(PathBuf::from(appdata).join(".minecraft"));
    }
    if let Some(home) = std::env::var_os("HOME") {
        let home = PathBuf::from(home);
        roots.push(home.join("Library/Application Support/minecraft"));
        roots.push(home.join(".minecraft"));
    }
    roots
}

/// The client jars in the standard launcher folders ([`client_jars_in`]).
pub(crate) fn client_jars() -> Vec<(Vec<u32>, PathBuf)> {
    client_jars_in(&launcher_roots())
}

/// The client jars under `roots` (`<root>/versions/<v>/<v>.jar`), each with its release number
/// (1.21.5 is [1, 21, 5]; empty for a snapshot or a modded profile): releases newest first, then
/// the rest, as they were found.
pub(crate) fn client_jars_in(roots: &[PathBuf]) -> Vec<(Vec<u32>, PathBuf)> {
    let mut jars = Vec::new();
    for root in roots {
        let Ok(entries) = std::fs::read_dir(root.join("versions")) else { continue };
        for entry in entries.flatten() {
            let name = entry.file_name().to_string_lossy().to_string();
            let jar = entry.path().join(format!("{name}.jar"));
            if !jar.is_file() {
                continue;
            }
            // Release ids look like 1.21.5; snapshots and modded profiles rank below them.
            let version: Vec<u32> = if name.chars().all(|c| c.is_ascii_digit() || c == '.') {
                name.split('.').filter_map(|p| p.parse().ok()).collect()
            } else {
                Vec::new()
            };
            jars.push((version, jar));
        }
    }
    // Stable, so jars of the same rank stay in the order found.
    jars.sort_by(|a, b| b.0.cmp(&a.0));
    jars
}

/// Reads one file from the jar, e.g. `version.json`.
pub(crate) fn read_jar_entry(jar: &std::path::Path, name: &str) -> Option<Vec<u8>> {
    let mut zip = zip::ZipArchive::new(File::open(jar).ok()?).ok()?;
    let mut f = zip.by_name(name).ok()?;
    let mut buf = Vec::new();
    f.read_to_end(&mut buf).ok()?;
    Some(buf)
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The mod's blocks are drawn with their own files wherever the tuner runs: the files are in
    /// the program, each found by its path, with no repository beside it.
    #[test]
    fn the_mods_block_files_are_built_in() {
        assert!(MOD_ASSETS.windows(2).all(|w| w[0].0 < w[1].0), "sorted, each path once");
        let state = mod_asset("assets/terraintool/blockstates/acacia_foliage.json").expect("a blockstate");
        assert!(state.starts_with(b"{"));
        assert!(MOD_ASSETS.iter().any(|(p, _)| p.starts_with("assets/terraintool/models/block/")));
        assert!(MOD_ASSETS
            .iter()
            .any(|(p, b)| p.starts_with("assets/terraintool/textures/block/") && b.starts_with(b"\x89PNG")));
        assert!(mod_asset("assets/terraintool/blockstates/no_such_block.json").is_none());
    }
}
