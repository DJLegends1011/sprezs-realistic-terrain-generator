//! Every block state the generator can write is one the game has: a vanilla block of the branch's
//! Minecraft with properties and values it knows (the game's own list,
//! `structures/blocks_<version>.json`, the version from `mod/gradle.properties`), or one of the
//! mod's (a blockstate file in its resources). A name the game doesn't know turns into stone in
//! the world (`TerrainWorld.state`).
//!
//! The generator writes the newest Minecraft's blocks on every branch; a branch for an older one
//! swaps those it lacks as the mod does (`terraintool/substitutes.json`'s "blocks", in
//! `world/Substitutes.java`), so a swapped block is checked as it is swapped to. The swap keeps the
//! properties both blocks have and drops the rest, so only the stand-in's own are checked.

use std::collections::{BTreeMap, BTreeSet};
use std::path::{Path, PathBuf};

use mc_export::blocks::{state_count, State};

type Blocks = BTreeMap<String, BTreeMap<String, Vec<String>>>;

/// The branch's Minecraft version, as `mod/gradle.properties` says it.
fn minecraft_version(root: &Path) -> String {
    let props = std::fs::read_to_string(root.join("mod/gradle.properties")).expect("mod/gradle.properties");
    props
        .lines()
        .find_map(|l| l.trim().strip_prefix("minecraft_version="))
        .expect("minecraft_version in mod/gradle.properties")
        .trim()
        .to_string()
}

/// The mod's resources: mod/common's where the loaders are subprojects, else mod's own.
fn resources(root: &Path) -> PathBuf {
    let common = root.join("mod/common/src/main/resources");
    if common.exists() {
        common
    } else {
        root.join("mod/src/main/resources")
    }
}

/// A block state as text ("minecraft:x[k=v,...]"): its name and properties.
fn parse(text: &str) -> (String, Vec<(String, String)>) {
    let Some((name, rest)) = text.split_once('[') else {
        return (text.to_string(), Vec::new());
    };
    let props = rest
        .trim_end_matches(']')
        .split(',')
        .filter_map(|kv| kv.split_once('=').map(|(k, v)| (k.trim().to_string(), v.trim().to_string())))
        .collect();
    (name.to_string(), props)
}

fn check(
    name: &str,
    props: &[(String, String)],
    vanilla: &Blocks,
    ours: &Path,
    version: &str,
    bad: &mut BTreeSet<String>,
) {
    if let Some(path) = name.strip_prefix("terraintool:") {
        if !ours.join(format!("{path}.json")).exists() {
            bad.insert(format!("{name}: no such block of the mod's"));
        }
        return;
    }
    let Some(known) = vanilla.get(name) else {
        bad.insert(format!("{name}: no such block in {version}"));
        return;
    };
    for (k, v) in props {
        match known.get(k) {
            None => {
                bad.insert(format!("{name}: no property {k}"));
            }
            Some(values) if !values.iter().any(|x| x == v) => {
                bad.insert(format!("{name}: {k} can't be {v}"));
            }
            _ => {}
        }
    }
}

#[test]
fn every_state_the_generator_writes_is_a_block_the_game_has() {
    let root = Path::new(env!("CARGO_MANIFEST_DIR")).join("../..");
    let version = minecraft_version(&root);
    let list = root.join(format!("structures/blocks_{}.json", version.replace('.', "_")));
    let vanilla: Blocks =
        serde_json::from_str(&std::fs::read_to_string(&list).expect("the game's block list")).expect("its JSON");
    let res = resources(&root);
    let ours = res.join("assets/terraintool/blockstates");
    let swaps: BTreeMap<String, String> = std::fs::read_to_string(res.join("terraintool/substitutes.json"))
        .ok()
        .and_then(|t| serde_json::from_str::<serde_json::Value>(&t).ok())
        .and_then(|v| v.get("blocks").cloned())
        .and_then(|b| serde_json::from_value(b).ok())
        .unwrap_or_default();
    let mut bad = BTreeSet::new();
    for i in 0..state_count() {
        let s = State::from_index(i);
        let (name, props) = s.name_props();
        match swaps.get(name) {
            Some(to) => {
                let (to, own) = parse(to);
                check(&to, &own, &vanilla, &ours, &version, &mut bad);
            }
            None => {
                let props: Vec<(String, String)> = props.iter().map(|(k, v)| (k.to_string(), v.to_string())).collect();
                check(name, &props, &vanilla, &ours, &version, &mut bad);
            }
        }
    }
    assert!(
        bad.is_empty(),
        "{} states {version} hasn't:\n{}",
        bad.len(),
        bad.into_iter().collect::<Vec<_>>().join("\n")
    );
}
