//! The user's own biomes, the tuner's last session and reference photos, as files in the app
//! data folder.

use std::fs;
use std::path::{Path, PathBuf};
use std::time::{SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::BTreeMap;
use tauri::{ipc::Response, AppHandle, Manager};

use terrain_core::{Biome, ContinentRecipe, ContinentRules, Example, Settings, WorldSettings, ENGINE_VERSION};

/// The oldest format still read: 2, a whole biome recipe. (1 held only the physical inputs;
/// those files are skipped.)
const FORMAT: u32 = 2;
/// The format written: 3, a continent recipe (the biome, the continent and world it was tuned
/// on, ranges for new continents of it, and the tuned continent itself). A format-2 file is
/// the biome alone.
const FORMAT_WRITTEN: u32 = 3;

#[derive(Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SavedPreset {
    pub format: u32,
    pub name: String,
    pub engine_version: String,
    /// Unix seconds.
    pub saved_at: u64,
    pub biome: Biome,
    #[serde(default)]
    pub notes: String,
    /// The continent rules it was tuned with (one biome to a continent).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub continent: Option<ContinentRules>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub world: Option<WorldSettings>,
    /// `group.id` → [lowest, highest]: how far a new continent of it may stray (see
    /// `terrain_core::recipe`).
    #[serde(default, skip_serializing_if = "BTreeMap::is_empty")]
    pub ranges: BTreeMap<String, [f32; 2]>,
    /// The continent it was tuned on: its seed and regions, to open it again exactly.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub example: Option<Example>,
}

/// The tuner's data folder: the app's own, or the folder `TERRAIN_TUNER_DATA` names (so a test
/// can run the tuner on a copy of the user's session and leave the real one alone).
fn data_dir(app: &AppHandle) -> Result<PathBuf, String> {
    let dir = match std::env::var_os("TERRAIN_TUNER_DATA") {
        Some(d) => PathBuf::from(d),
        None => app.path().app_data_dir().map_err(|e| e.to_string())?,
    };
    fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    Ok(dir)
}

/// Copies of the last session kept at startup, newest last: `backups/state-<unix seconds>.json`.
const STATE_BACKUPS: usize = 20;

/// Keeps a copy of the session as it was when the tuner started (unless the newest copy is the
/// same), so a session overwritten or broken later can be got back. The oldest copies go once
/// there are more than [`STATE_BACKUPS`]; copies named any other way are left alone.
fn back_up_state(dir: &std::path::Path, text: &str) -> Result<(), String> {
    let backups = dir.join("backups");
    fs::create_dir_all(&backups).map_err(|e| e.to_string())?;
    let mut kept: Vec<PathBuf> = fs::read_dir(&backups)
        .map_err(|e| e.to_string())?
        .flatten()
        .map(|e| e.path())
        .filter(|p| {
            let name = p.file_name().and_then(|n| n.to_str()).unwrap_or("");
            name.strip_prefix("state-")
                .and_then(|n| n.strip_suffix(".json"))
                .is_some_and(|n| !n.is_empty() && n.bytes().all(|b| b.is_ascii_digit()))
        })
        .collect();
    kept.sort_by_key(|p| {
        p.file_name().and_then(|n| n.to_str()).and_then(|n| n[6..n.len() - 5].parse::<u64>().ok()).unwrap_or(0)
    });
    if kept.last().is_some_and(|p| fs::read_to_string(p).is_ok_and(|t| t == text)) {
        return Ok(());
    }
    let now = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0);
    fs::write(backups.join(format!("state-{now}.json")), text).map_err(|e| e.to_string())?;
    kept.push(backups.join(format!("state-{now}.json")));
    while kept.len() > STATE_BACKUPS {
        let _ = fs::remove_file(kept.remove(0));
    }
    Ok(())
}

fn presets_dir(app: &AppHandle) -> Result<PathBuf, String> {
    let dir = data_dir(app)?.join("presets");
    fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    Ok(dir)
}

/// File name for a preset name: lowercase letters and digits joined by dashes.
fn slug(name: &str) -> String {
    let mut s = String::new();
    for ch in name.trim().chars() {
        if ch.is_ascii_alphanumeric() {
            s.push(ch.to_ascii_lowercase());
        } else if !s.ends_with('-') {
            s.push('-');
        }
    }
    let s = s.trim_matches('-').to_string();
    if s.is_empty() {
        "preset".into()
    } else {
        s
    }
}

/// Biomes saved before the tree height curve had "Size with altitude"
/// (`flora.altitude_size`, a): trees 2^(a(1 − 2u)) as tall u of the way up their land. The
/// curve's six points take it over, as the webview does for the biomes in a saved session.
fn migrate_biome(biome: &mut Value) {
    let Some(flora) = biome.get_mut("flora").and_then(Value::as_object_mut) else { return };
    let Some(a) = flora.remove("altitude_size").and_then(|v| v.as_f64()) else { return };
    if a > 0.0 && !flora.contains_key("height_0") {
        for p in [0, 20, 40, 60, 80, 100] {
            let h = (2f64.powf(a * (1.0 - p as f64 / 50.0)) * 100.0).round() / 100.0;
            flora.insert(format!("height_{p}"), serde_json::json!(h.min(1.5)));
        }
    }
}

#[tauri::command]
pub fn list_presets(app: AppHandle) -> Result<Vec<SavedPreset>, String> {
    let mut out = Vec::new();
    for entry in fs::read_dir(presets_dir(&app)?).map_err(|e| e.to_string())? {
        let path = entry.map_err(|e| e.to_string())?.path();
        if path.extension().is_some_and(|x| x == "json") {
            let read = fs::read_to_string(&path).ok().and_then(|t| serde_json::from_str::<Value>(&t).ok()).and_then(
                |mut v| {
                    if let Some(b) = v.get_mut("biome") {
                        migrate_biome(b);
                    }
                    serde_json::from_value::<SavedPreset>(v).ok()
                },
            );
            if let Some(p) = read {
                if p.format >= FORMAT {
                    out.push(p);
                }
            }
        }
    }
    out.sort_by_key(|p: &SavedPreset| p.name.to_lowercase());
    Ok(out)
}

#[tauri::command]
#[allow(clippy::too_many_arguments)]
pub fn save_preset(
    app: AppHandle,
    name: String,
    mut biome: Biome,
    notes: Option<String>,
    continent: Option<ContinentRules>,
    world: Option<WorldSettings>,
    ranges: Option<BTreeMap<String, [f32; 2]>>,
    example: Option<Example>,
) -> Result<SavedPreset, String> {
    let name = name.trim().to_string();
    if name.is_empty() {
        return Err("The biome needs a name".into());
    }
    biome.name = name.clone();
    // The tuned continent's regions carry the biome under its new name too.
    let example = example.map(|mut e| {
        for r in &mut e.regions {
            r.biome.name = name.clone();
        }
        e
    });
    let preset = SavedPreset {
        format: FORMAT_WRITTEN,
        engine_version: ENGINE_VERSION.into(),
        saved_at: SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0),
        biome,
        notes: notes.unwrap_or_default(),
        name,
        continent,
        world,
        ranges: ranges.unwrap_or_default(),
        example,
    };
    let path = presets_dir(&app)?.join(format!("{}.json", slug(&preset.name)));
    fs::write(path, serde_json::to_string_pretty(&preset).map_err(|e| e.to_string())?).map_err(|e| e.to_string())?;
    Ok(preset)
}

/// The saved continent that saving under `name` would replace: the one in the file that name is
/// saved in, by the name it was saved under. Names that differ only in case or punctuation share
/// a file ([`slug`]), so "Glen Etive" and "glen etive!" are one continent. None if the file isn't
/// there. The webview asks before saving over one that isn't the continent open.
#[tauri::command]
pub fn preset_taken(app: AppHandle, name: String) -> Result<Option<String>, String> {
    Ok(taken_in(&presets_dir(&app)?, &name))
}

/// [`preset_taken`] in the presets folder `dir`: the name in the file, or the file's own name
/// if it can't be read (it is replaced all the same).
fn taken_in(dir: &Path, name: &str) -> Option<String> {
    let file = format!("{}.json", slug(name));
    let path = dir.join(&file);
    if !path.is_file() {
        return None;
    }
    let saved = fs::read_to_string(&path)
        .ok()
        .and_then(|t| serde_json::from_str::<Value>(&t).ok())
        .and_then(|v| v.get("name")?.as_str().map(str::to_string));
    Some(saved.unwrap_or(file))
}

/// A new continent of a recipe, for `seed`: its ranged settings drawn within their ranges,
/// the rest as tuned (`ContinentRecipe::roll`).
#[tauri::command]
pub fn roll_continent(recipe: ContinentRecipe, seed: u32, scale: Option<f32>, follow: Option<f32>) -> Settings {
    // As a new world has it at that scale: below ×0.85 its relief and lowlands lowered.
    terrain_core::WorldRules {
        continent_scale: scale.unwrap_or(1.0),
        heights_follow_scale: follow.unwrap_or(1.0),
        ..Default::default()
    }
    .roll(&recipe, seed)
}

#[tauri::command]
pub fn delete_preset(app: AppHandle, name: String) -> Result<(), String> {
    let path = presets_dir(&app)?.join(format!("{}.json", slug(&name)));
    fs::remove_file(path).map_err(|e| e.to_string())
}

#[tauri::command]
pub fn load_state(app: AppHandle) -> Option<Value> {
    let dir = data_dir(&app).ok()?;
    let text = fs::read_to_string(dir.join("state.json")).ok()?;
    let _ = back_up_state(&dir, &text);
    serde_json::from_str(&text).ok()
}

#[tauri::command]
pub fn save_state(app: AppHandle, state: Value) -> Result<(), String> {
    let path = data_dir(&app)?.join("state.json");
    fs::write(path, serde_json::to_string_pretty(&state).map_err(|e| e.to_string())?).map_err(|e| e.to_string())
}

/// Reference photos the user pins to tune toward: JPEGs (shrunk in the webview) in
/// `references/`, newest first.
fn references_dir(app: &AppHandle) -> Result<PathBuf, String> {
    let dir = data_dir(app)?.join("references");
    fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    Ok(dir)
}

/// A reference's file, by the name the webview has (never a path out of the folder).
fn reference_path(app: &AppHandle, name: &str) -> Result<PathBuf, String> {
    let file = std::path::Path::new(name).file_name().ok_or("bad name")?;
    Ok(references_dir(app)?.join(file))
}

#[tauri::command]
pub fn list_references(app: AppHandle) -> Result<Vec<String>, String> {
    let mut files: Vec<(SystemTime, String)> = fs::read_dir(references_dir(&app)?)
        .map_err(|e| e.to_string())?
        .flatten()
        .filter(|e| e.path().extension().is_some_and(|x| x == "jpg"))
        .map(|e| {
            (
                e.metadata().and_then(|m| m.modified()).unwrap_or(UNIX_EPOCH),
                e.file_name().to_string_lossy().into_owned(),
            )
        })
        .collect();
    files.sort_by(|a, b| b.0.cmp(&a.0));
    Ok(files.into_iter().map(|(_, n)| n).collect())
}

#[tauri::command]
pub fn reference_image(app: AppHandle, name: String) -> Result<Response, String> {
    fs::read(reference_path(&app, &name)?).map(Response::new).map_err(|e| e.to_string())
}

/// Saves a photo under its name (made unique), returning the file name.
#[tauri::command]
pub fn save_reference(app: AppHandle, name: String, data: Vec<u8>) -> Result<String, String> {
    let dir = references_dir(&app)?;
    let base = slug(&name);
    let mut file = format!("{base}.jpg");
    for n in 2.. {
        if !dir.join(&file).exists() {
            break;
        }
        file = format!("{base}-{n}.jpg");
    }
    fs::write(dir.join(&file), data).map_err(|e| e.to_string())?;
    Ok(file)
}

#[tauri::command]
pub fn delete_reference(app: AppHandle, name: String) -> Result<(), String> {
    fs::remove_file(reference_path(&app, &name)?).map_err(|e| e.to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Saving under a name you already have, or one that differs from it only in capitals or
    /// punctuation, would write over that continent's file: the tuner can tell which continent
    /// that is before it saves, and a new name replaces nothing.
    #[test]
    fn a_name_that_shares_a_saved_continents_file_is_caught() {
        let dir = std::env::temp_dir().join(format!("tuner-presets-test-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        fs::write(dir.join("glen-etive.json"), r#"{"format": 3, "name": "Glen Etive"}"#).unwrap();
        assert_eq!(taken_in(&dir, "Glen Etive").as_deref(), Some("Glen Etive"));
        assert_eq!(taken_in(&dir, "glen etive!").as_deref(), Some("Glen Etive"));
        assert_eq!(taken_in(&dir, "  GLEN-ETIVE ").as_deref(), Some("Glen Etive"));
        assert_eq!(taken_in(&dir, "Glen Coe"), None);
        // A file that can't be read is still there to be replaced.
        fs::write(dir.join("broken.json"), "not json").unwrap();
        assert_eq!(taken_in(&dir, "Broken").as_deref(), Some("broken.json"));
        let _ = fs::remove_dir_all(&dir);
    }
}
