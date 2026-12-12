//! "Export to Minecraft": writes an area of the current world into the user's saves folder.

use std::io::Read;
use std::path::{Path, PathBuf};

use mc_export::{export, ExportOptions, McVersion, DATA_VERSION_1_21_5};
use serde::Deserialize;
use serde_json::{json, Value};
use tauri::{AppHandle, Emitter};
use terrain_core::Settings;

use crate::textures::{client_jars, find_jar, read_jar_entry};

/// The game's folder (`.minecraft`, where its newest client jar is), which holds its saves, mods
/// and config, whichever version of the game it is.
pub(crate) fn minecraft_root() -> Option<PathBuf> {
    root_of(&find_jar()?)
}

/// The game's folder a client jar is in: `<root>/versions/<v>/<v>.jar`.
fn root_of(jar: &Path) -> Option<PathBuf> {
    Some(jar.parent()?.parent()?.parent()?.to_path_buf())
}

/// A client jar's Minecraft version, read from its `version.json`.
fn version_of(jar: &Path) -> Option<McVersion> {
    let info: Value = serde_json::from_slice(&read_jar_entry(jar, "version.json")?).ok()?;
    let data_version = info.get("world_version")?.as_i64()? as i32;
    let name = info.get("name").or(info.get("id"))?.as_str()?.to_string();
    // `pack_version` is {data_major, data_minor, …} since 26.x, {resource, data} before that,
    // and a plain number in old versions.
    let pv = info.get("pack_version")?;
    let pack_format =
        pv.get("data_major").and_then(Value::as_i64).or(pv.get("data").and_then(Value::as_i64)).or(pv.as_i64())? as i32;
    let overworld_dimension =
        read_jar_entry(jar, "data/minecraft/dimension_type/overworld.json").and_then(|b| String::from_utf8(b).ok());
    Some(McVersion { data_version, name, pack_format, overworld_dimension })
}

/// What exports are written for, of the installed Minecraft: the newest release the exporter
/// can write a save for (1.21.5 or newer) and its saves folder; or, if every release installed
/// is older, the newest one's name, since a save for 1.21.5 is one those versions can't read.
/// Snapshots and modded profiles count only where no release is installed. None if no client
/// jar can be read.
fn minecraft() -> Option<Result<(McVersion, PathBuf), String>> {
    export_target(&client_jars())
}

/// [`minecraft`] of these client jars, ranked as [`client_jars`] ranks them.
fn export_target(jars: &[(Vec<u32>, PathBuf)]) -> Option<Result<(McVersion, PathBuf), String>> {
    let releases = jars.iter().any(|(release, _)| !release.is_empty());
    let versions: Vec<(McVersion, &PathBuf)> = jars
        .iter()
        .filter(|(release, _)| !releases || !release.is_empty())
        .filter_map(|(_, jar)| Some((version_of(jar)?, jar)))
        .collect();
    let newest = versions.first()?.0.name.clone();
    Some(
        versions
            .into_iter()
            .find(|(mc, _)| mc.data_version >= DATA_VERSION_1_21_5)
            .and_then(|(mc, jar)| Some((mc, root_of(jar)?.join("saves"))))
            .ok_or(newest),
    )
}

/// Why there is nothing to export for: every release installed is older than 1.21.5.
fn too_old(newest: &str) -> String {
    format!(
        "Exporting needs Minecraft 1.21.5 or newer, and the newest release installed is {newest}. Install a newer one with the launcher and run it once."
    )
}

/// The mod's id, which its jar for every loader declares.
const MOD_ID: &str = "terraintool";

/// The mod's jar in `<root>/mods`, if installed, and the version it says it is: the first (by
/// file name) that declares the mod's id, whatever the jar is called (srtg-*.jar, or
/// terraintool-*.jar in early builds) and whichever loader it is for ([`srtg_version`]).
/// Exports use its layer blocks for partial heights only when it is there, since worlds
/// containing them need the mod.
fn layer_mod(saves: &Path) -> Option<(String, String)> {
    let mods = saves.parent()?.join("mods");
    let mut jars: Vec<PathBuf> = std::fs::read_dir(mods)
        .ok()?
        .flatten()
        .map(|e| e.path())
        .filter(|p| p.extension().is_some_and(|x| x.eq_ignore_ascii_case("jar")))
        .collect();
    jars.sort();
    jars.into_iter().find_map(|p| Some((p.file_name()?.to_string_lossy().into_owned(), srtg_version(&p)?)))
}

/// The version of SRTG a jar is, or None if it isn't SRTG: the jar for Fabric says so in its
/// `fabric.mod.json`, NeoForge's in `META-INF/neoforge.mods.toml` and Forge's in
/// `META-INF/mods.toml`. Each file is read up to 1 MB, as a jar in the mods folder may be anyone's.
fn srtg_version(jar: &Path) -> Option<String> {
    let mut zip = zip::ZipArchive::new(std::fs::File::open(jar).ok()?).ok()?;
    let mut text = |name: &str| {
        let mut s = String::new();
        zip.by_name(name).ok()?.take(1 << 20).read_to_string(&mut s).ok()?;
        Some(s)
    };
    if let Some(info) = text("fabric.mod.json").and_then(|t| serde_json::from_str::<Value>(&t).ok()) {
        if info.get("id").and_then(Value::as_str) == Some(MOD_ID) {
            return Some(info.get("version").and_then(Value::as_str).unwrap_or("0").to_string());
        }
    }
    ["META-INF/neoforge.mods.toml", "META-INF/mods.toml"].into_iter().find_map(|f| toml_mod_version(&text(f)?, MOD_ID))
}

/// The version a Forge or NeoForge mods.toml gives the mod `id`: the `version` of the `[[mods]]`
/// table whose `modId` is `id` ("0" if it gives none), or None if no table names it. Only plain
/// `key = "value"` lines are read, which is how these files name a mod and its version, and
/// multi-line strings (a mod's description) are passed over, whatever they hold.
fn toml_mod_version(toml: &str, id: &str) -> Option<String> {
    let unquote = |v: &str| {
        let q = v.chars().next().filter(|c| *c == '"' || *c == '\'')?;
        v[1..].split(q).next().map(str::to_string)
    };
    let (mut in_mods, mut mod_id, mut version) = (false, None::<String>, None::<String>);
    let mut multi: Option<&str> = None;
    for line in toml.lines() {
        let line = line.trim();
        if let Some(end) = multi {
            if line.contains(end) {
                multi = None;
            }
            continue;
        }
        if line.starts_with('[') {
            if in_mods && mod_id.as_deref() == Some(id) {
                break;
            }
            let header: String = line.split('#').next().unwrap_or("").chars().filter(|c| !c.is_whitespace()).collect();
            (in_mods, mod_id, version) = (header == "[[mods]]", None, None);
            continue;
        }
        let Some((key, value)) = line.split_once('=') else { continue };
        let value = value.trim();
        if let Some(q) = ["'''", "\"\"\""].into_iter().find(|q| value.starts_with(q)) {
            if !value[3..].contains(q) {
                multi = Some(q);
            }
            continue;
        }
        match key.trim() {
            "modId" if in_mods => mod_id = unquote(value),
            "version" if in_mods => version = unquote(value),
            _ => {}
        }
    }
    (in_mods && mod_id.as_deref() == Some(id)).then(|| version.unwrap_or_else(|| "0".into()))
}

/// Whether a version of the mod is at least `version`: a world can't load under a mod older
/// than the blocks it uses. Trees and ground plants as exported now need 0.6 (foliage tones,
/// spray facings, diagonal branches and plants from 0.4; saguaros and the desert plants from
/// 0.5; fallen logs, wall moss, seedlings, moss, leaf litter and bushes of our own from 0.6).
fn mod_at_least(installed: &str, version: [u32; 2]) -> bool {
    let parts: Vec<u32> = installed.split(['.', '-', '+']).map_while(|p| p.parse().ok()).collect();
    parts.as_slice() >= version.as_slice()
}

#[tauri::command]
pub fn minecraft_info() -> Value {
    match minecraft() {
        Some(Ok((mc, saves))) => {
            // Layer blocks need the mod and a 26.3 save; trees and plants the mod from 0.6.
            let native = mc.save_format() == mc_export::SaveFormat::V26_3;
            let installed = layer_mod(&saves).filter(|_| native);
            let flora = installed.as_ref().is_some_and(|(_, v)| mod_at_least(v, [0, 6]));
            json!({
                "found": true,
                "version": mc.name,
                "dataVersion": mc.data_version,
                "native": native || mc.data_version == mc_export::DATA_VERSION_1_21_5,
                "savesDir": saves.display().to_string(),
                "layerMod": installed.map(|(jar, _)| jar),
                "trees": flora,
                "plants": flora,
            })
        }
        // A game, but none exports can be written for.
        Some(Err(newest)) => json!({ "found": true, "tooOld": too_old(&newest), "version": newest }),
        None => json!({ "found": false }),
    }
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ExportRequest {
    name: String,
    x0: i32,
    z0: i32,
    size: i32,
    creative: bool,
    /// The continent's name (a recipe's), which some structures go by.
    #[serde(default)]
    continent: Option<String>,
}

/// Exports the square and reports progress as `export-progress` events ({done, total}).
#[tauri::command]
pub async fn export_world(app: AppHandle, settings: Settings, request: ExportRequest) -> Result<Value, String> {
    tauri::async_runtime::spawn_blocking(move || {
        let (mc, saves) = minecraft()
            .ok_or("No Minecraft installation found (looked for a client jar under .minecraft/versions)")?
            .map_err(|newest| too_old(&newest))?;
        std::fs::create_dir_all(&saves).map_err(|e| e.to_string())?;
        let (continent, _) = crate::continent_for(&app, &settings, &|| false).ok_or("continent build was cancelled")?;
        let installed = layer_mod(&saves);
        let layer_blocks = installed.is_some();
        let trees = installed.as_ref().is_some_and(|(_, v)| mod_at_least(v, [0, 6]));
        let plants = trees;
        let opts = ExportOptions {
            saves_dir: saves,
            name: request.name,
            x0: request.x0,
            z0: request.z0,
            size: request.size.clamp(16, 16384),
            creative: request.creative,
            mc: mc.clone(),
            layer_blocks,
            trees,
            plants,
            structures: Some(request.continent.into_iter().collect()),
        };
        let progress = |done: usize, total: usize| {
            let _ = app.emit("export-progress", json!({ "done": done, "total": total }));
        };
        let r = export(&continent, &settings, &opts, &progress).map_err(|e| e.to_string())?;
        Ok(json!({
            "name": r.name,
            "path": r.path.display().to_string(),
            "chunks": r.chunks,
            "regions": r.regions,
            "megabytes": r.bytes as f64 / 1e6,
            "worldHeight": r.world_height,
            "maxY": r.max_y,
            "spawn": r.spawn,
            "seconds": r.ms / 1000.0,
            "version": mc.name,
            "layerBlocks": r.layer_blocks,
            "trees": r.trees,
            "plants": r.plants,
            "structures": r.structures,
        }))
    })
    .await
    .map_err(|e| e.to_string())?
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::textures::client_jars_in;
    use std::io::Write;

    /// A folder of its own under the system's temporary folder, emptied first.
    fn scratch(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!("tuner-export-test-{name}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    /// Writes a jar (a zip) holding `files`, (path in the jar, text).
    fn jar(path: &Path, files: &[(&str, &str)]) {
        std::fs::create_dir_all(path.parent().unwrap()).unwrap();
        let mut zip = zip::ZipWriter::new(std::fs::File::create(path).unwrap());
        for (name, text) in files {
            zip.start_file(*name, zip::write::SimpleFileOptions::default()).unwrap();
            zip.write_all(text.as_bytes()).unwrap();
        }
        zip.finish().unwrap();
    }

    /// The mods.toml of SRTG's jar for NeoForge or Forge, as the build writes it: the mod's
    /// description is a multi-line string, which here also holds lines that look like keys.
    fn mods_toml(version: &str) -> String {
        format!(
            "modLoader = \"javafml\"\nloaderVersion = \"[1,)\"\n\n[[mods]]\nmodId = \"terraintool\"\nversion = \"{version}\"\n\
             description = '''Realistic continents.\n[[mods]]\nmodId = \"other\"\n'''\n\n[[mixins]]\nconfig = \"terraintool.mixins.json\"\n\n\
             [[dependencies.terraintool]]\nmodId = \"neoforge\"\nversionRange = \"[26.3,)\"\n"
        )
    }

    /// SRTG's jar is recognised in the mods folder whichever loader it is for, with the version
    /// it says it is, so NeoForge and Forge players' exports get the mod's layer blocks and
    /// trees as Fabric players' do; other mods' jars are not taken for it.
    #[test]
    fn srtg_is_recognised_for_every_loader() {
        let root = scratch("loaders");
        let saves = root.join("saves");
        let fabric = root.join("fabric").join("srtg-1.0.0+26.3-fabric.jar");
        jar(&fabric, &[("fabric.mod.json", r#"{"schemaVersion": 1, "id": "terraintool", "version": "1.0.0+26.3"}"#)]);
        let neoforge = root.join("neoforge").join("srtg-1.0.0+26.3-neoforge.jar");
        jar(&neoforge, &[("META-INF/neoforge.mods.toml", &mods_toml("1.0.0+26.3"))]);
        let forge = root.join("forge").join("srtg-1.0.0+1.20.1-forge.jar");
        jar(&forge, &[("META-INF/mods.toml", &mods_toml("1.0.0+1.20.1"))]);
        let other = root.join("other").join("sodium.jar");
        jar(
            &other,
            &[
                ("fabric.mod.json", r#"{"id": "sodium", "version": "0.9"}"#),
                ("META-INF/neoforge.mods.toml", "[[mods]]\nmodId = \"sodium\"\nversion = \"0.9\"\n"),
            ],
        );
        assert_eq!(srtg_version(&fabric).as_deref(), Some("1.0.0+26.3"));
        assert_eq!(srtg_version(&neoforge).as_deref(), Some("1.0.0+26.3"));
        assert_eq!(srtg_version(&forge).as_deref(), Some("1.0.0+1.20.1"));
        assert_eq!(srtg_version(&other), None);
        // In a mods folder among other mods: found by what it declares, not by its name.
        let mods = root.join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        std::fs::copy(&other, mods.join("a-sodium.jar")).unwrap();
        assert_eq!(layer_mod(&saves), None);
        std::fs::copy(&neoforge, mods.join("terrain.jar")).unwrap();
        let (name, version) = layer_mod(&saves).expect("SRTG for NeoForge");
        assert_eq!((name.as_str(), version.as_str()), ("terrain.jar", "1.0.0+26.3"));
        assert!(mod_at_least(&version, [0, 6]));
        assert!(!mod_at_least("0.5.2+26.3", [0, 6]));
        let _ = std::fs::remove_dir_all(&root);
    }

    /// A client jar of version `id` in a Minecraft folder, as the launcher installs it.
    fn client(root: &Path, id: &str, world_version: i32, pack_version: &str) {
        let info = format!(
            r#"{{"id": "{id}", "name": "{id}", "world_version": {world_version}, "pack_version": {pack_version}}}"#
        );
        jar(&root.join("versions").join(id).join(format!("{id}.jar")), &[("version.json", &info)]);
    }

    /// Exports are written for the newest release installed that the exporter supports, never
    /// for a version older than 1.21.5, whose game couldn't read the save: with only those
    /// installed, there is nothing to export for, and the reason names the newest of them.
    /// Snapshots don't stand in for a release.
    #[test]
    fn exports_are_for_the_newest_release_that_can_read_them() {
        let root = scratch("versions");
        client(&root, "1.20.1", 3465, r#"{"resource": 15, "data": 15}"#);
        client(&root, "1.21.1", 3955, r#"{"resource": 34, "data": 48}"#);
        client(&root, "25w14craftmine", 4400, r#"{"resource": 60, "data": 75}"#);
        let target = || export_target(&client_jars_in(std::slice::from_ref(&root)));
        assert_eq!(target().expect("a game").err().as_deref(), Some("1.21.1"));
        assert!(too_old("1.21.1").contains("1.21.5 or newer"));
        client(&root, "1.21.5", 4325, r#"{"resource": 55, "data": 71}"#);
        let (mc, saves) = target().expect("a game").expect("one exports can be written for");
        assert_eq!((mc.name.as_str(), mc.pack_format), ("1.21.5", 71));
        assert_eq!(saves, root.join("saves"));
        client(
            &root,
            "26.3",
            5023,
            r#"{"resource_major": 97, "resource_minor": 1, "data_major": 121, "data_minor": 0}"#,
        );
        let (mc, _) = target().unwrap().unwrap();
        assert_eq!((mc.name.as_str(), mc.data_version, mc.pack_format), ("26.3", 5023, 121));
        assert_eq!(mc.save_format(), mc_export::SaveFormat::V26_3);
        // A folder without a game in it.
        assert!(export_target(&client_jars_in(&[root.join("nothing")])).is_none());
        let _ = std::fs::remove_dir_all(&root);
    }

    /// Only the table of the mod asked for counts, wherever it is in the file.
    #[test]
    fn a_mods_toml_names_its_mods_by_their_tables() {
        let two = "[[mods]]\nmodId=\"sprezfarview\"\nversion=\"1.1.0\"\n[[mods]] # the mod\nmodId = 'terraintool'\nversion = '1.2.3' # its version\n";
        assert_eq!(toml_mod_version(two, "terraintool").as_deref(), Some("1.2.3"));
        assert_eq!(toml_mod_version(two, "sprezfarview").as_deref(), Some("1.1.0"));
        assert_eq!(toml_mod_version("[[dependencies.terraintool]]\nmodId = \"terraintool\"\n", "terraintool"), None);
        assert_eq!(toml_mod_version("[[mods]]\nmodId = \"terraintool\"\n", "terraintool").as_deref(), Some("0"));
    }
}
