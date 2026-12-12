//! Exports small worlds and reads them back the way Minecraft would: region header → zlib →
//! NBT → section palette + packed indices, then checks the blocks against the generator.
//! Both save formats are covered: 1.21.5 and 26.3 (each matched to a world the game wrote).

use std::collections::HashMap;
use std::fs;
use std::io::Read;
use std::path::{Path, PathBuf};

use flate2::read::{GzDecoder, ZlibDecoder};
use mc_export::blocks::{bits_for, layer_for, layers_for, material, unpack, Block, LAYER_NAMES, STATES};
use mc_export::nbt::Tag;
use mc_export::{export, ExportOptions, ExportReport, McVersion, MIN_Y};
use terrain_core::{builtin, generate_area, Continent, Material, Settings};

/// A 2 km island of one built-in biome.
fn small(biome: &str) -> Settings {
    let mut b = builtin(biome).unwrap();
    b.engine.erosion_steps = 30.0;
    let mut s = Settings { palette: vec![b], ..Settings::default() };
    s.continent.size_blocks = 2048.0;
    s.continent.cell_blocks = 16.0;
    s
}

fn v1_21_5() -> McVersion {
    McVersion { data_version: 4325, name: "1.21.5".into(), pack_format: 71, overworld_dimension: None }
}

/// 26.3, with the mod's own overworld type for the shape of the one its data pack writes (the
/// export sets the height itself).
fn v26_3() -> McVersion {
    McVersion {
        data_version: 5023,
        name: "26.3".into(),
        pack_format: 121,
        overworld_dimension: Some(
            include_str!("../../../mod/common/src/main/resources/data/terraintool/dimension_type/overworld.json")
                .to_string(),
        ),
    }
}

fn temp_saves(tag: &str) -> PathBuf {
    let dir = std::env::temp_dir().join(format!("tt-export-{tag}-{}", std::process::id()));
    fs::create_dir_all(&dir).unwrap();
    dir
}

fn read_nbt_gz(path: &Path) -> Tag {
    let mut raw = Vec::new();
    GzDecoder::new(&fs::read(path).unwrap()[..]).read_to_end(&mut raw).unwrap();
    Tag::from_bytes(&raw).unwrap().1
}

fn read_chunk(region: &Path, cx: i32, cz: i32) -> Tag {
    let buf = fs::read(region).unwrap();
    let i = (cx.rem_euclid(32) + cz.rem_euclid(32) * 32) as usize;
    let loc = u32::from_be_bytes(buf[i * 4..i * 4 + 4].try_into().unwrap());
    let (off, sectors) = ((loc >> 8) as usize * 4096, loc & 255);
    assert!(sectors > 0, "chunk {cx},{cz} missing");
    let len = u32::from_be_bytes(buf[off..off + 4].try_into().unwrap()) as usize;
    assert_eq!(buf[off + 4], 2, "zlib");
    let mut raw = Vec::new();
    ZlibDecoder::new(&buf[off + 5..off + 4 + len]).read_to_end(&mut raw).unwrap();
    Tag::from_bytes(&raw).unwrap().1
}

/// Block name at a position inside a chunk read back from disk. Handles both palette styles:
/// compounds with a Name (1.21.5) and plain strings (26.3).
fn block(chunk: &Tag, x: i32, y: i32, z: i32) -> String {
    block_state(chunk, x, y, z).0
}

/// Block name and `layers` property (if any) at a position, checking that the section's
/// palette is one NBT type, as lists must be.
fn block_state(chunk: &Tag, x: i32, y: i32, z: i32) -> (String, Option<String>) {
    let Tag::List(sections) = chunk.get("sections").unwrap() else { panic!() };
    let Some(sec) = sections.iter().find(|s| s.get("Y") == Some(&Tag::Byte((y >> 4) as i8))) else {
        return ("minecraft:air".into(), None); // missing sections are air
    };
    let states = sec.get("block_states").unwrap();
    let Tag::List(palette) = states.get("palette").unwrap() else { panic!() };
    let strings = palette.iter().filter(|t| matches!(t, Tag::String(_))).count();
    assert!(strings == 0 || strings == palette.len(), "mixed palette {palette:?}");
    let idx = match states.get("data") {
        Some(Tag::LongArray(d)) => {
            unpack(d, bits_for(palette.len(), 4), 4096)[(((y & 15) * 16 + (z & 15)) * 16 + (x & 15)) as usize]
        }
        _ => 0,
    };
    match &palette[idx as usize] {
        Tag::String(s) => (s.clone(), None),
        entry => {
            // 26.3 chunks carry its DataVersion and read {id, properties}; 1.21.5 {Name, Properties}.
            let v26 = matches!(chunk.get("DataVersion"), Some(Tag::Int(v)) if *v >= 5023);
            let (id_key, props_key) = if v26 { ("id", "properties") } else { ("Name", "Properties") };
            let Some(Tag::String(name)) = entry.get(id_key) else {
                panic!("palette entry without {id_key}: {entry:?}")
            };
            let layers = match entry.get(props_key).and_then(|p| p.get("layers")) {
                Some(Tag::String(n)) => Some(n.clone()),
                _ => None,
            };
            (name.clone(), layers)
        }
    }
}

/// Exports a 64×64 square straddling a region boundary and checks its blocks.
fn export_and_check(mc: McVersion, region_dir: &str, tag: &str) -> (ExportReport, PathBuf) {
    let s = small("highlands");
    let c = Continent::build(&s);
    let dir = temp_saves(tag);
    let opts = ExportOptions {
        saves_dir: dir.clone(),
        name: "Test".into(),
        x0: 480,
        z0: 640,
        size: 64,
        creative: true,
        mc: mc.clone(),
        layer_blocks: false,
        trees: false,
        plants: false,
        structures: None,
    };
    let report = export(&c, &s, &opts, &|_, _| {}).unwrap();
    assert_eq!(report.chunks, 16);
    assert_eq!(report.regions, 2);

    let area = generate_area(&c, &s, 480, 640, 64, 64);
    let mut checked = 0;
    for (lx, lz) in [(3, 5), (20, 40), (33, 7), (63, 63), (40, 30)] {
        let (x, z) = (480 + lx, 640 + lz);
        let i = (lz * 64 + lx) as usize;
        let region = report.path.join(region_dir).join(format!("r.{}.{}.mca", (x >> 4) >> 5, (z >> 4) >> 5));
        let chunk = read_chunk(&region, x >> 4, z >> 4);
        let expected_version = if mc.data_version >= 5023 { mc.data_version } else { 4325 };
        assert_eq!(chunk.get("DataVersion"), Some(&Tag::Int(expected_version)));
        assert_eq!(chunk.get("Status"), Some(&Tag::String("minecraft:full".into())));
        let (top, water) = (area.top[i], area.water[i]);
        if area.mat[i] == 2 && top.fract() > 0.0 && !water.is_finite() {
            continue; // snow layers: covered by partial_heights_become_layer_blocks
        }
        let full = top.round() as i32;
        let (surface, _, _) = layers_for(material(area.mat[i]));
        assert_eq!(block(&chunk, x, full - 1, z), STATES[surface as usize].0, "surface at {x},{z}");
        assert_eq!(block(&chunk, x, MIN_Y, z), "minecraft:bedrock");
        if water.is_finite() {
            assert_eq!(block(&chunk, x, water as i32 - 1, z), "minecraft:water");
            assert_eq!(block(&chunk, x, water as i32, z), "minecraft:air");
        } else {
            assert_eq!(block(&chunk, x, full, z), "minecraft:air", "air above {x},{z}");
        }
        checked += 1;
    }
    assert!(checked >= 4);
    assert!(report.path.join("icon.png").is_file());
    let recipe: serde_json::Value =
        serde_json::from_slice(&fs::read(report.path.join("terrain_tool.json")).unwrap()).unwrap();
    let back: Settings = serde_json::from_value(recipe["settings"].clone()).unwrap();
    assert_eq!(back, s, "the saved recipe gives back the settings");
    (report, dir)
}

#[test]
fn v1_21_5_save_matches_the_generator() {
    let (report, dir) = export_and_check(v1_21_5(), "region", "v1215");
    let data = read_nbt_gz(&report.path.join("level.dat"));
    let data = data.get("Data").unwrap();
    assert_eq!(data.get("LevelName"), Some(&Tag::String("Test".into())));
    assert_eq!(data.get("DataVersion"), Some(&Tag::Int(4325)));
    let Some(Tag::Int(sx)) = data.get("SpawnX") else { panic!() };
    assert!((480..544).contains(sx));
    let gen = data.get("WorldGenSettings").unwrap().get("dimensions").unwrap().get("minecraft:overworld").unwrap();
    assert_eq!(gen.get("generator").unwrap().get("type"), Some(&Tag::String("minecraft:flat".into())));
    fs::remove_dir_all(&dir).ok();
}

#[test]
fn v26_3_save_matches_the_generator() {
    let (report, dir) = export_and_check(v26_3(), "dimensions/minecraft/overworld/region", "v263");
    assert!(!report.path.join("region").exists(), "26.3 keeps regions under dimensions/");
    let level = read_nbt_gz(&report.path.join("level.dat"));
    let data = level.get("Data").unwrap();
    assert_eq!(data.get("DataVersion"), Some(&Tag::Int(5023)));
    assert_eq!(data.get("Version").unwrap().get("Name"), Some(&Tag::String("26.3".into())));
    assert!(data.get("WorldGenSettings").is_none(), "26.3 keeps world generation in its own file");
    let Some(Tag::IntArray(pos)) = data.get("spawn").unwrap().get("pos") else { panic!("spawn.pos") };
    assert!((480..544).contains(&pos[0]) && (640..704).contains(&pos[2]));
    assert_eq!(data.get("difficulty_settings").unwrap().get("difficulty"), Some(&Tag::String("easy".into())));
    let gen = read_nbt_gz(&report.path.join("data/minecraft/world_gen_settings.dat"));
    assert_eq!(gen.get("DataVersion"), Some(&Tag::Int(5023)));
    let settings = gen.get("data").unwrap();
    assert_eq!(settings.get("generate_structures"), Some(&Tag::Byte(0)));
    let over = settings.get("dimensions").unwrap().get("minecraft:overworld").unwrap();
    assert_eq!(over.get("generator").unwrap().get("type"), Some(&Tag::String("minecraft:flat".into())));
    fs::remove_dir_all(&dir).ok();
}

/// Terrain above Y 320 needs a datapack, and the datapack must match the version exactly or
/// the game drops it (Safe Mode) and cuts the terrain off.
fn tall_export(mc: McVersion, tag: &str) -> (ExportReport, PathBuf) {
    let mut s = small("rockies");
    s.palette[0].inputs.relief_m = 900.0;
    let c = Continent::build(&s);
    let dir = temp_saves(tag);
    let peak = (0..c.n * c.n).max_by(|&a, &b| c.height[a].total_cmp(&c.height[b])).unwrap();
    let (px, pz) = (((peak % c.n) as f32 * c.cell) as i32, ((peak / c.n) as f32 * c.cell) as i32);
    let opts = ExportOptions {
        saves_dir: dir.clone(),
        name: "Tall".into(),
        x0: px - 32,
        z0: pz - 32,
        size: 64,
        creative: true,
        mc,
        layer_blocks: false,
        trees: false,
        plants: false,
        structures: None,
    };
    let report = export(&c, &s, &opts, &|_, _| {}).unwrap();
    assert!(report.max_y > 320, "test needs terrain above vanilla height, got {}", report.max_y);
    assert!(report.world_height > 384 && report.world_height % 16 == 0);
    (report, dir)
}

#[test]
fn v1_21_5_tall_terrain_gets_a_height_datapack() {
    let (report, dir) = tall_export(v1_21_5(), "tall1215");
    let pack = report.path.join("datapacks/terrain_tool");
    let meta = fs::read_to_string(pack.join("pack.mcmeta")).unwrap();
    assert!(meta.contains("\"pack_format\": 71"), "{meta}");
    let dim = fs::read_to_string(pack.join("data/minecraft/dimension_type/overworld.json")).unwrap();
    assert!(dim.contains(&format!("\"height\":{}", report.world_height)));
    let level = read_nbt_gz(&report.path.join("level.dat"));
    let enabled = level.get("Data").unwrap().get("DataPacks").unwrap().get("Enabled").unwrap();
    assert_eq!(enabled, &Tag::List(vec![Tag::String("vanilla".into()), Tag::String("file/terrain_tool".into())]));
    fs::remove_dir_all(&dir).ok();
}

#[test]
fn v26_3_tall_terrain_gets_a_26_3_datapack() {
    let (report, dir) = tall_export(v26_3(), "tall263");
    let pack = report.path.join("datapacks/terrain_tool");
    let meta = fs::read_to_string(pack.join("pack.mcmeta")).unwrap();
    assert!(meta.contains("\"min_format\": 121") && meta.contains("\"max_format\": 121"), "{meta}");
    assert!(!meta.contains("pack_format"), "26.3 packs declare a range, not pack_format: {meta}");
    let dim = fs::read_to_string(pack.join("data/minecraft/dimension_type/overworld.json")).unwrap();
    // 26.3's own definition, height raised, everything else (attributes, timelines…) kept.
    assert!(dim.contains(&format!("\"height\": {}", report.world_height)), "{dim}");
    assert!(dim.contains(&format!("\"logical_height\": {}", report.world_height)));
    // The branches for older Minecraft carry that version's overworld type in the mod, which has
    // no timelines to keep, so the timelines are checked only where the template is 26.3's own.
    if v26_3().overworld_dimension.unwrap().contains("\"timelines\"") {
        assert!(dim.contains("\"timelines\"") && dim.contains("minecraft:visual/cloud_height\": 192.33"));
    }
    let level = read_nbt_gz(&report.path.join("level.dat"));
    let enabled = level.get("Data").unwrap().get("DataPacks").unwrap().get("Enabled").unwrap();
    assert_eq!(enabled, &Tag::List(vec![Tag::String("vanilla".into()), Tag::String("file/terrain_tool".into())]));
    fs::remove_dir_all(&dir).ok();
}

#[test]
fn unknown_dimension_schema_refuses_instead_of_writing_a_broken_pack() {
    let mut mc = v26_3();
    mc.overworld_dimension = None;
    let mut s = small("rockies");
    s.palette[0].inputs.relief_m = 900.0;
    let c = Continent::build(&s);
    let dir = temp_saves("nodim");
    let peak = (0..c.n * c.n).max_by(|&a, &b| c.height[a].total_cmp(&c.height[b])).unwrap();
    let (px, pz) = (((peak % c.n) as f32 * c.cell) as i32, ((peak / c.n) as f32 * c.cell) as i32);
    let opts = ExportOptions {
        saves_dir: dir.clone(),
        name: "Tall".into(),
        x0: px - 32,
        z0: pz - 32,
        size: 64,
        creative: true,
        mc,
        layer_blocks: false,
        trees: false,
        plants: false,
        structures: None,
    };
    let err = export(&c, &s, &opts, &|_, _| {}).unwrap_err();
    assert!(err.to_string().contains("height datapack"), "{err}");
    fs::remove_dir_all(&dir).ok();
}

#[test]
fn second_export_with_the_same_name_gets_its_own_folder() {
    let s = small("plains");
    let c = Continent::build(&s);
    let dir = temp_saves("dup");
    let opts = ExportOptions {
        saves_dir: dir.clone(),
        name: "Same".into(),
        x0: 900,
        z0: 900,
        size: 16,
        creative: true,
        mc: v26_3(),
        layer_blocks: false,
        trees: false,
        plants: false,
        structures: None,
    };
    let a = export(&c, &s, &opts, &|_, _| {}).unwrap();
    let b = export(&c, &s, &opts, &|_, _| {}).unwrap();
    assert_ne!(a.path, b.path);
    assert_eq!(b.name, "Same (2)");
    fs::remove_dir_all(&dir).ok();
}

/// Exports gentle grassland with and without the mod's layer blocks and checks every
/// column: heights become `layers` = eighths above a whole-block floor (8 at a whole-block
/// height, so all the ground is layers), or round.
fn partial_heights(layer_blocks: bool, tag: &str) -> usize {
    let s = small("plains");
    let c = Continent::build(&s);
    let dir = temp_saves(tag);
    let (x0, z0) = (960, 960);
    let opts = ExportOptions {
        saves_dir: dir.clone(),
        name: "Layers".into(),
        x0,
        z0,
        size: 32,
        creative: true,
        mc: v26_3(),
        layer_blocks,
        trees: false,
        plants: false,
        structures: None,
    };
    let report = export(&c, &s, &opts, &|_, _| {}).unwrap();
    assert_eq!(report.layer_blocks, layer_blocks);
    let area = generate_area(&c, &s, x0, z0, 32, 32);
    let mut layered = 0;
    for i in 0..32 * 32 {
        let (x, z) = (x0 + (i % 32) as i32, z0 + (i / 32) as i32);
        let (top, water) = (area.top[i], area.water[i]);
        if water.is_finite() {
            continue;
        }
        let region =
            report.path.join("dimensions/minecraft/overworld/region").join(format!("r.{}.{}.mca", x >> 9, z >> 9));
        let chunk = read_chunk(&region, x >> 4, z >> 4);
        let mat = material(area.mat[i]);
        let n = (top.fract() * 8.0).round() as u8;
        let (y, n) = if (1..=7).contains(&n) { (top.floor() as i32, n) } else { (top.round() as i32 - 1, 8) };
        let expect_cap = match mat {
            terrain_core::Material::Snow => Some("minecraft:snow".to_string()),
            m if layer_blocks => layer_for(m).map(|l| LAYER_NAMES[l as usize].to_string()),
            _ => None,
        };
        match expect_cap {
            Some(name) => {
                assert_eq!(
                    block_state(&chunk, x, y, z),
                    (name, Some(n.to_string())),
                    "layers at {x},{y},{z} (top {top})"
                );
                assert_eq!(block(&chunk, x, y + 1, z), "minecraft:air");
                let (surface, sub, _) = layers_for(mat);
                let under = if surface == Block::GrassBlock { sub } else { surface };
                assert_eq!(block(&chunk, x, y - 1, z), STATES[under as usize].0, "under the layers at {x},{z}");
                layered += 1;
            }
            None => {
                let full = top.round() as i32;
                assert_eq!(block(&chunk, x, full, z), "minecraft:air", "air above {x},{z}");
                assert!(!block(&chunk, x, full - 1, z).starts_with("terraintool:"));
            }
        }
    }
    fs::remove_dir_all(&dir).ok();
    layered
}

#[test]
fn partial_heights_become_layer_blocks() {
    let layered = partial_heights(true, "layers");
    assert!(layered > 200, "expected most of a gentle 32×32 area to be layered, got {layered}");
}

#[test]
fn without_the_mod_partial_heights_round() {
    partial_heights(false, "nolayers");
}

#[test]
fn canyon_walls_follow_the_beds() {
    let s = small("canyon");
    let c = Continent::build(&s);
    // Find a formation's caprock from a coarse look at the whole island.
    let stride = 8;
    let n = (c.size() as i32 / stride) as usize;
    let coarse = terrain_core::generate_area_strided(&c, &s, 0, 0, n, n, stride);
    let caprock = Material::Caprock as u8;
    let i = (0..n * n).find(|&i| coarse.mat[i] == caprock).expect("no formation on the canyon island");
    // Chunk-aligned, as the exporter writes whole chunks.
    let (x0, z0) = (((i % n) as i32 * stride - 16) & !15, ((i / n) as i32 * stride - 16) & !15);
    let dir = temp_saves("canyon");
    let opts = ExportOptions {
        saves_dir: dir.clone(),
        name: "Canyon".into(),
        x0,
        z0,
        size: 32,
        creative: true,
        mc: v26_3(),
        layer_blocks: false,
        trees: false,
        plants: false,
        structures: None,
    };
    let report = export(&c, &s, &opts, &|_, _| {}).unwrap();
    let area = generate_area(&c, &s, x0, z0, 32, 32);
    let mut walls = 0;
    for j in 0..32 {
        for k in 0..32 {
            let idx = j * 32 + k;
            let m = material(area.mat[idx]);
            let Some(from) = mc_export::blocks::banded_from(m, area.soil[idx] as i32) else { continue };
            let (x, z) = (x0 + k as i32, z0 + j as i32);
            let region = report.path.join("dimensions/minecraft/overworld/region").join(format!(
                "r.{}.{}.mca",
                (x >> 4) >> 5,
                (z >> 4) >> 5
            ));
            let chunk = read_chunk(&region, x >> 4, z >> 4);
            let full = area.top[idx].round() as i32;
            for depth in from..from + 12 {
                let y = full - 1 - depth;
                assert_eq!(
                    block(&chunk, x, y, z),
                    STATES[mc_export::blocks::band_block(Material::Strata, y) as usize].0,
                    "bed at {x},{y},{z}"
                );
            }
            walls += 1;
        }
    }
    assert!(walls > 20, "only {walls} banded columns");
    fs::remove_dir_all(dir).ok();
}

/// Every tree block and ground plant in a chunk: position, name and properties.
fn tree_blocks(chunk: &Tag, out: &mut HashMap<[i32; 3], (String, HashMap<String, String>)>) {
    let plants: Vec<&str> = terrain_core::flora::builtin_plants().iter().map(|p| p.block.as_str()).collect();
    let wanted =
        |n: &str| n.ends_with("_branch") || n.ends_with("_foliage") || n.ends_with("_log") || plants.contains(&n);
    let (Some(Tag::Int(cx)), Some(Tag::Int(cz))) = (chunk.get("xPos"), chunk.get("zPos")) else { panic!() };
    let Tag::List(sections) = chunk.get("sections").unwrap() else { panic!() };
    for sec in sections {
        let Some(Tag::Byte(sy)) = sec.get("Y") else { panic!() };
        let states = sec.get("block_states").unwrap();
        let Tag::List(palette) = states.get("palette").unwrap() else { panic!() };
        let entries: Vec<(String, HashMap<String, String>)> = palette
            .iter()
            .map(|e| match e {
                Tag::String(s) => (s.clone(), HashMap::new()),
                e => {
                    let Some(Tag::String(id)) = e.get("id") else { panic!("{e:?}") };
                    let props = match e.get("properties") {
                        Some(Tag::Compound(p)) => p
                            .iter()
                            .map(|(k, v)| (k.clone(), if let Tag::String(s) = v { s.clone() } else { panic!() }))
                            .collect(),
                        _ => HashMap::new(),
                    };
                    (id.clone(), props)
                }
            })
            .collect();
        if !entries.iter().any(|(n, _)| wanted(n)) {
            continue;
        }
        let idx = match states.get("data") {
            Some(Tag::LongArray(d)) => unpack(d, bits_for(palette.len(), 4), 4096),
            _ => vec![0; 4096],
        };
        for (i, k) in idx.iter().enumerate() {
            let (name, props) = &entries[*k as usize];
            if wanted(name) {
                let (x, y, z) =
                    (cx * 16 + (i % 16) as i32, *sy as i32 * 16 + (i / 256) as i32, cz * 16 + (i / 16 % 16) as i32);
                out.insert([x, y, z], (name.clone(), props.clone()));
            }
        }
    }
}

/// A White Mountains forest exported with the mod: its trees are branch, foliage and log
/// blocks, and branches join up, across chunk and region borders too; ground plants stand on
/// the ground, tall ones whole.
#[test]
fn forests_become_branch_and_foliage_blocks() {
    let s = small("white_mountains");
    let c = Continent::build(&s);
    let [fx, fz] = c.stats.focus;
    // A square around the region corner nearest the focus.
    let corner = |v: f32| (v / 512.0).round() as i32 * 512;
    let (x0, z0, size) = (corner(fx) - 48, corner(fz) - 48, 96);
    let dir = temp_saves("trees");
    let opts = ExportOptions {
        saves_dir: dir.clone(),
        name: "Forest".into(),
        x0,
        z0,
        size,
        creative: true,
        mc: v26_3(),
        layer_blocks: true,
        trees: true,
        plants: true,
        structures: None,
    };
    let report = export(&c, &s, &opts, &|_, _| {}).unwrap();
    assert!(report.trees > 20, "only {} trees", report.trees);
    assert!(report.plants > 500, "only {} ground plants", report.plants);
    let mut blocks = HashMap::new();
    let mut chunks = HashMap::new();
    for cz in (z0 >> 4)..((z0 + size) >> 4) {
        for cx in (x0 >> 4)..((x0 + size) >> 4) {
            let region = report.path.join("dimensions/minecraft/overworld/region").join(format!(
                "r.{}.{}.mca",
                cx >> 5,
                cz >> 5
            ));
            let chunk = read_chunk(&region, cx, cz);
            tree_blocks(&chunk, &mut blocks);
            chunks.insert((cx, cz), chunk);
        }
    }
    let at = |p: [i32; 3]| block(&chunks[&(p[0] >> 4, p[2] >> 4)], p[0], p[1], p[2]);
    let plants = terrain_core::flora::builtin_plants();
    let mut kinds = std::collections::HashSet::new();
    for (p, (name, props)) in &blocks {
        let Some(plant) = plants.iter().find(|q| &q.block == name) else { continue };
        kinds.insert(plant.id.as_str());
        let below = [p[0], p[1] - 1, p[2]];
        let half = props.get("half").map(String::as_str);
        if half == Some("upper") {
            assert_eq!(
                blocks.get(&below).map(|(n, _)| n),
                Some(name),
                "upper half of {name} at {p:?} without its lower half"
            );
            continue;
        }
        if half == Some("lower") {
            assert_eq!(
                blocks.get(&[p[0], p[1] + 1, p[2]]).map(|(n, _)| n),
                Some(name),
                "lower half of {name} at {p:?} without its top"
            );
        }
        let ground = at(below);
        // Not on trees, but mushrooms and seedlings grow on fallen logs.
        let on_log =
            (name == "minecraft:brown_mushroom" || name == "terraintool:seedling") && ground.ends_with("_fallen_log");
        let ok = if name == "minecraft:lily_pad" {
            ground == "minecraft:water"
        } else {
            ground != "minecraft:air" && ground != "minecraft:water" && (!blocks.contains_key(&below) || on_log)
        };
        assert!(ok, "{name} at {p:?} stands on {ground}");
    }
    assert!(kinds.len() >= 5, "only {kinds:?} in a White Mountains forest");
    let count = |suffix: &str| blocks.values().filter(|(n, _)| n.ends_with(suffix)).count();
    assert!(
        count("_branch") > 200 && count("_foliage") > 1000,
        "{} branches, {} foliage",
        count("_branch"),
        count("_foliage")
    );
    // Trunks stand on the ground's top layer, which stays under them (the mod draws a trunk's
    // foot down to the smooth surface), rather than going through it.
    let on_layers = blocks
        .iter()
        .filter(|(p, (n, _))| {
            n.ends_with("_branch")
                && !blocks.contains_key(&[p[0], p[1] - 1, p[2]])
                && at([p[0], p[1] - 1, p[2]]).ends_with("_layer")
        })
        .count();
    assert!(on_layers > 10, "only {on_layers} trunks on the ground's layers");
    // Arms between branches meet. Overlapping trees can break the odd one (a block holds one
    // tree's branch), so allow a few.
    const ARMS: [(&str, &str, [i32; 3]); 6] = [
        ("north", "south", [0, 0, -1]),
        ("south", "north", [0, 0, 1]),
        ("east", "west", [1, 0, 0]),
        ("west", "east", [-1, 0, 0]),
        ("up", "down", [0, 1, 0]),
        ("down", "up", [0, -1, 0]),
    ];
    let (mut joined, mut broken) = (0, 0);
    for (p, (name, props)) in &blocks {
        if !name.ends_with("_branch") {
            continue;
        }
        for (arm, back, d) in ARMS {
            let n = [p[0] + d[0], p[1] + d[1], p[2] + d[2]];
            if props.get(arm).map(String::as_str) != Some("true") {
                continue;
            }
            match blocks.get(&n) {
                Some((m, q)) if m.ends_with("_branch") => {
                    if q.get(back).map(String::as_str) == Some("true") {
                        joined += 1
                    } else {
                        broken += 1
                    }
                }
                _ => {}
            }
        }
    }
    assert!(joined > 200 && broken * 50 < joined, "{joined} arms meet, {broken} don't");
    // Foliage carries its distance from wood, as the game expects.
    for (name, props) in blocks.values().filter(|(n, _)| n.ends_with("_foliage")) {
        let d: u8 =
            props.get("distance").and_then(|d| d.parse().ok()).unwrap_or_else(|| panic!("{name} without distance"));
        assert_eq!(props.get("persistent").map(String::as_str), Some(if d == 7 { "true" } else { "false" }));
    }
    fs::remove_dir_all(&dir).ok();
}
