//! Tauri backend: runs `terrain-core` and ships results to the webview as one binary buffer.

mod export;
mod flora_blocks;
mod presets;
mod textures;
mod world;

use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Instant;

use mc_export::blocks::State;
use mc_export::structures::{
    self,
    plan::{plan_continent, Rates, Site, DRY, MOVED},
};
use serde::Deserialize;
use serde_json::{json, Value};
use tauri::{ipc::Response, AppHandle, Manager};
use terrain_core::flora::{
    builtin_plants, builtin_species, grow_variant, land_bands, plant_lod, FloraRules, GroundRules, Species, TreeShape,
    Voxel, LEAVES, WOODS,
};
use terrain_core::{
    builtin_biomes, continent_key, generate_area, generate_area_strided, Area, Biome, BiomeInputs, CanyonRules,
    CaveRules, ChalkRules, Continent, ContinentRules, DuneRules, EngineConstants, FjordRules, KeysRules, LagoonRules,
    PeatRules, PlacementRules, PlateauRules, RegionCache, SavannaRules, Settings, Stages, WaterRules, WorldRules,
    WorldSettings, BANDS, BAND_NAMES, ENGINE_VERSION, MATERIAL_NAMES,
};

/// The last continent built, keyed by the settings it depends on, and every region's
/// simulation. Most slider moves only touch column-level inputs and reuse the continent; a
/// change to one region's biome re-simulates only that region.
#[derive(Default)]
struct AppState {
    cache: Mutex<Option<(Settings, Arc<Continent>)>>,
    /// The structures of the continent last built (keyed by the continent), planned as the
    /// mod's generator would, once: for the view's ground and its real blocks.
    sites: Mutex<Option<(usize, Arc<Vec<Site>>)>>,
    regions: RegionCache,
    /// Bumped by `cancel_generation`: a generation that started under an older value gives up.
    epoch: AtomicU64,
}

/// What a superseded generation returns, so the webview can tell it from a real failure.
const CANCELLED: &str = "cancelled";

/// One square of the view: `w` × `w` columns from block (x0, z0), each `stride` blocks across
/// (1: real blocks, with the fine erosion pass). The webview lays these out as rings around the
/// camera, finer near it, the way Distant Horizons does.
#[derive(Deserialize, Clone)]
struct Square {
    id: String,
    x0: i32,
    z0: i32,
    w: u32,
    stride: i32,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct View {
    #[serde(default)]
    squares: Vec<Square>,
    want_map: bool,
    /// Plant this square of real blocks (stride 1), for drawing its trees and ground plants.
    #[serde(default)]
    flora: Option<Square>,
    /// Where the camera is, to name the region it's in.
    #[serde(default)]
    here: Option<[f32; 2]>,
    /// Send each square's trees as seen from afar too (`flora::plant_lod`), for drawing
    /// forests beyond the real blocks.
    #[serde(default)]
    far_trees: bool,
    /// Show the continent's structures: its ground levelled for them in every square, and
    /// their blocks with the planted square's.
    #[serde(default)]
    structures: bool,
    /// The continent's name (a recipe's), which some structures go by.
    #[serde(default)]
    name: Option<String>,
}

/// The continent's structures, planned once for each continent built.
fn sites_for(app: &AppHandle, continent: &Arc<Continent>, settings: &Settings, name: Option<&str>) -> Arc<Vec<Site>> {
    let state = app.state::<AppState>();
    let key = Arc::as_ptr(continent) as usize;
    if let Some((k, s)) = state.sites.lock().unwrap().as_ref() {
        if *k == key {
            return s.clone();
        }
    }
    let biomes = continent.region_biomes(settings);
    let mut names: Vec<&str> = name.into_iter().collect();
    names.extend(biomes.iter().map(|b| b.name.as_str()));
    let rates = Rates { enabled: true, rates: Default::default(), generation: 1 };
    let sites = Arc::new(plan_continent(continent, settings, &names, settings.seed as u64, continent.sea, &rates, &[]));
    *state.sites.lock().unwrap() = Some((key, sites.clone()));
    sites
}

/// The sites' levelled ground in an area (every `stride`th column): their heights, and the
/// water they dry. (The view leaves the land's materials as they are.)
fn level_sites(area: &mut Area, sites: &[Site]) {
    let s = area.stride.max(1);
    let (x0, z0) = (area.x0, area.z0);
    let (x1, z1) = (x0 + area.w as i32 * s - 1, z0 + area.h as i32 * s - 1);
    for site in sites.iter().filter(|st| st.touches(x0, z0, x1, z1)) {
        for (&(x, z), g) in &site.ground {
            if g.flags & MOVED == 0 || x < x0 || z < z0 || x > x1 || z > z1 || (x - x0) % s != 0 || (z - z0) % s != 0 {
                continue;
            }
            let k = ((z - z0) / s) as usize * area.w + ((x - x0) / s) as usize;
            area.top[k] = g.top;
            if g.flags & DRY != 0 {
                area.water[k] = f32::NAN;
            }
        }
    }
}

/// The sites' blocks in a square of real blocks (none of their air: the view can't carve its
/// ground), with their foundations down to the ground.
fn site_blocks(sites: &[Site], area: &Area) -> Vec<([i32; 3], State)> {
    let lib = structures::library();
    let (x0, z0, x1, z1) = (area.x0, area.z0, area.x0 + area.w as i32, area.z0 + area.h as i32);
    let mut out = Vec::new();
    for site in sites.iter().filter(|st| st.touches(x0, z0, x1 - 1, z1 - 1)) {
        for (p, st) in &site.blocks {
            if (x0..x1).contains(&p[0]) && (z0..z1).contains(&p[2]) {
                out.push((*p, *st));
            }
        }
        for piece in &site.pieces {
            structures::piece_blocks(lib, piece, x0, z0, x1, z1, &mut out);
            let t = &lib.templates[piece.t as usize];
            let Some(f) = t.foundation else { continue };
            let b = piece.bounds(t);
            for wz in b[1].max(z0)..=b[3].min(z1 - 1) {
                for wx in b[0].max(x0)..=b[2].min(x1 - 1) {
                    let (lx, lz) = piece.local(wx, wz);
                    let Some(low) = t.lowest(lx, lz).filter(|&l| l <= 0) else { continue };
                    let ground = area.top[((wz - z0) as usize) * area.w + (wx - x0) as usize].floor() as i32;
                    for y in ground..low + piece.at[1] {
                        out.push(([wx, y, wz], lib.state(f, 0)));
                    }
                }
            }
        }
    }
    out.retain(|(_, st)| *st != State::AIR);
    out
}

#[tauri::command]
fn schema() -> Value {
    json!({
        "biome": BiomeInputs::schema(),
        "engine": EngineConstants::schema(),
        "water": WaterRules::schema(),
        "canyon": CanyonRules::schema(),
        "dunes": DuneRules::schema(),
        "savanna": SavannaRules::schema(),
        "peat": PeatRules::schema(),
        "chalk": ChalkRules::schema(),
        "fjords": FjordRules::schema(),
        "keys": KeysRules::schema(),
        "lagoon": LagoonRules::schema(),
        "plateau": PlateauRules::schema(),
        "caves": CaveRules::schema(),
        "placement": PlacementRules::schema(),
        "flora": FloraRules::schema(),
        "species": builtin_species(),
        "tree": TreeShape::schema(),
        "woods": WOODS,
        "leaves": LEAVES,
        "ground": GroundRules::schema(),
        "plants": builtin_plants(),
        "continent": ContinentRules::schema(),
        "world": WorldSettings::schema(),
        "worldgen": WorldRules::schema(),
        "stages": Stages::schema(),
        "materials": MATERIAL_NAMES,
        "bands": { "names": BAND_NAMES, "table": BANDS.to_vec() },
        "defaults": Settings::default(),
        "defaultBiome": Biome::default(),
        "builtins": builtin_biomes(),
        "engineVersion": ENGINE_VERSION,
    })
}

/// Generates the requested squares and returns them packed as:
/// `u32 header length | header JSON | pad to 4 | layers... | optional continent map RGBA u8[n*n*4]
/// | with the map: region of every cell u16[n*n] (65535 at sea)`,
/// where each layer (a square, listed in `header.layers`, in order) is
/// `top f32[N] | water f32[N] | mat u8[N] | soil u8[N] | climate u8[2N]`, 12N bytes,
/// and, if `header.flora` (the planted square's trees and plants), after padding to 4, its
/// blocks as `flora_blocks` packs them (`header.flora.blocks` is their header).
#[tauri::command]
async fn generate(app: AppHandle, settings: Settings, view: View) -> Result<Response, String> {
    let epoch = app.state::<AppState>().epoch.load(Ordering::SeqCst);
    tauri::async_runtime::spawn_blocking(move || {
        let cancelled = || app.state::<AppState>().epoch.load(Ordering::SeqCst) != epoch;
        generate_blocking(&app, settings, view, &cancelled).ok_or_else(|| CANCELLED.to_string())
    })
    .await
    .map_err(|e| e.to_string())?
}

/// Makes the generation in progress (if any) give up at its next check: the webview calls
/// this when settings change under it, then asks again with the new ones.
#[tauri::command]
fn cancel_generation(app: AppHandle) {
    app.state::<AppState>().epoch.fetch_add(1, Ordering::SeqCst);
}

/// The continent for these settings: cached if unchanged, otherwise built (and cached).
/// `None` if `cancelled` turned true while building.
fn continent_for(
    app: &AppHandle,
    settings: &Settings,
    cancelled: &(dyn Fn() -> bool + Sync),
) -> Option<(Arc<Continent>, bool)> {
    let state = app.state::<AppState>();
    let key = continent_key(settings);
    let mut cache = state.cache.lock().unwrap_or_else(|p| p.into_inner());
    match cache.as_ref() {
        Some((k, c)) if *k == key => Some((c.clone(), false)),
        _ => {
            let c = Arc::new(Continent::build_with(settings, &state.regions, cancelled)?);
            *cache = Some((key, c.clone()));
            Some((c, true))
        }
    }
}

fn generate_blocking(
    app: &AppHandle,
    settings: Settings,
    view: View,
    cancelled: &(dyn Fn() -> bool + Sync),
) -> Option<Response> {
    let t0 = Instant::now();
    let (continent, rebuilt) = continent_for(app, &settings, cancelled)?;
    let continent_ms = t0.elapsed().as_secs_f64() * 1000.0;

    let sites = view.structures.then(|| sites_for(app, &continent, &settings, view.name.as_deref()));
    let mut layers: Vec<(String, Area)> = Vec::new();
    for sq in &view.squares {
        let w = sq.w.clamp(1, 4096) as usize;
        let mut area = if sq.stride <= 1 {
            generate_area(&continent, &settings, sq.x0, sq.z0, w, w)
        } else {
            generate_area_strided(&continent, &settings, sq.x0, sq.z0, w, w, sq.stride)
        };
        if let Some(sites) = &sites {
            level_sites(&mut area, sites);
        }
        layers.push((sq.id.clone(), area));
        if cancelled() {
            return None;
        }
    }
    // Each square's trees as seen from afar.
    let mut lods = Vec::new();
    if view.far_trees {
        for (_, a) in &layers {
            lods.push(plant_lod(&continent, &settings, a));
            if cancelled() {
                return None;
            }
        }
    }
    let mut flora: Option<(Square, Value, Vec<u8>)> = None;
    if let Some(sq) = view.flora.clone() {
        let w = sq.w.clamp(1, 4096) as usize;
        // The square's blocks, if they were asked for too (they get the needles under conifers
        // as well, as an export's do), otherwise generated here.
        let same = layers.iter().position(|(_, a)| a.stride == 1 && a.x0 == sq.x0 && a.z0 == sq.z0 && a.w == w);
        let mut own = None;
        let area = match same {
            Some(i) => &mut layers[i].1,
            None => {
                let mut a = generate_area(&continent, &settings, sq.x0, sq.z0, w, w);
                if let Some(sites) = &sites {
                    level_sites(&mut a, sites);
                }
                own.insert(a)
            }
        };
        if cancelled() {
            return None;
        }
        let builds = sites.as_ref().map(|s| site_blocks(s, area)).unwrap_or_default();
        // What the structures keep trees and plants off.
        let mut keep_off: std::collections::HashMap<(i32, i32), u8> = std::collections::HashMap::new();
        for site in sites.iter().flat_map(|s| s.iter()) {
            for (&c, g) in &site.ground {
                *keep_off.entry(c).or_default() |= g.flags;
            }
        }
        // As an export plants it: trees, fallen logs, needles under conifers, ground plants; and
        // the structures' blocks.
        let (header, body) = flora_blocks::flora_blocks(&continent, &settings, area, &builds, &keep_off);
        flora = Some((sq, header, body));
        if cancelled() {
            return None;
        }
    }
    let map = (rebuilt || view.want_map).then(|| continent.map_rgba());
    let here_region = view.here.map(|[x, z]| continent.region_at(x, z));

    let header = serde_json::to_vec(&json!({
        "rebuilt": rebuilt,
        "continentMs": continent_ms,
        "continent": continent.stats,
        // The regions as laid out, so the webview can draw, select and edit them.
        // Each with its land, lowest to highest (Y): what its tree height curve runs across.
        "regions": continent.regions.iter().zip(&continent.region_palette).zip(&continent.region_stats).zip(land_bands(&continent)).map(|(((r, p), st), land)| json!({
            "id": r.id, "site": r.site, "weight": r.weight, "palette": p, "name": r.biome.name, "landform": r.biome.landform, "stats": st, "land": [land.0, land.1],
        })).collect::<Vec<_>>(),
        "hereRegion": here_region,
        "layers": layers.iter().enumerate().map(|(k, (id, a))| json!({
            "id": id, "x0": a.x0, "z0": a.z0, "w": a.w, "h": a.h, "stride": a.stride, "stats": a.stats,
            "lod": lods.get(k).map(|(kinds, trees)| json!({ "kinds": kinds, "count": trees.len() })),
        })).collect::<Vec<_>>(),
        "mapN": map.as_ref().map(|_| continent.n),
        "flora": flora.as_ref().map(|(sq, h, b)| json!({ "x0": sq.x0, "z0": sq.z0, "w": sq.w, "bytes": b.len(), "blocks": h })),
        // Where the continent's structures stand (with structures shown).
        "structures": sites.as_ref().map(|s| s.iter().map(|st| json!({ "kind": structures::library().kinds[st.kind].id, "x": st.center[0], "y": st.y, "z": st.center[1] })).collect::<Vec<_>>()),
    }))
    .expect("header serialises");

    let body: usize = layers.iter().map(|(_, a)| 12 * a.w * a.h).sum();
    let mut out = Vec::with_capacity(8 + header.len() + body + map.as_ref().map_or(0, Vec::len));
    out.extend_from_slice(&(header.len() as u32).to_le_bytes());
    out.extend_from_slice(&header);
    while out.len() % 4 != 0 {
        out.push(b' ');
    }
    for (_, a) in &layers {
        for v in &a.top {
            out.extend_from_slice(&v.to_le_bytes());
        }
        for v in &a.water {
            out.extend_from_slice(&v.to_le_bytes());
        }
        out.extend_from_slice(&a.mat);
        out.extend_from_slice(&a.soil);
        out.extend_from_slice(&a.climate);
    }
    if let Some(m) = map {
        out.extend_from_slice(&m);
        // The sea belongs to no region here (u16::MAX), so it is never selected or dimmed.
        for (o, sea) in continent.owner.iter().zip(&continent.ocean) {
            out.extend_from_slice(&(if *sea { u16::MAX } else { *o }).to_le_bytes());
        }
    }
    if let Some((_, _, body)) = &flora {
        while out.len() % 4 != 0 {
            out.push(0);
        }
        out.extend_from_slice(body);
    }
    // Far trees, square by square: x, z i32 | y i16 | kind u8 | tone + 4 × dead u8 | height,
    // crown base u8 (blocks) | crown radius u8 (quarter blocks) | 0.
    while out.len() % 4 != 0 {
        out.push(0);
    }
    for (_, trees) in &lods {
        for t in trees {
            out.extend_from_slice(&t.x.to_le_bytes());
            out.extend_from_slice(&t.z.to_le_bytes());
            out.extend_from_slice(&(t.y.clamp(-32768, 32767) as i16).to_le_bytes());
            out.push(t.kind.min(255) as u8);
            out.push(t.tone | (t.dead as u8) << 2);
            out.push(t.height.round().clamp(1.0, 255.0) as u8);
            out.push(t.crown_base.round().clamp(0.0, 255.0) as u8);
            out.push((t.crown_radius * 4.0).round().clamp(1.0, 255.0) as u8);
            out.push(0);
        }
    }
    Some(Response::new(out))
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct TreeLab {
    species: Species,
    /// The tree size a biome gives its forest (1: as the species describes it).
    size: f32,
    /// Grown in the open (clearings, forest edges) rather than in a forest.
    open: bool,
    /// Size class: 0 young, 1 half-grown, 2 grown.
    class: usize,
    count: usize,
    meters_per_block: f32,
}

/// Grows `count` variants of a species for the tree lab (as forests grow them), packed as
/// `u32 header length | header JSON { trees: [{ voxels, height, reach }] } | pad to 4`, then
/// per tree, per voxel, 12 bytes: `x, y, z i16 | kind u8 (0 branch, 1 log, 2 foliage,
/// 3 cactus) | thickness u8 (px) | conn u8 (faces: north, east, south, west, up, down) |
/// extra u8 (foliage: distance; cactus: 1 for an arm) | diag u16 (see flora::DIAGONALS)`.
#[tauri::command]
async fn grow_trees(lab: TreeLab) -> Result<Response, String> {
    tauri::async_runtime::spawn_blocking(move || {
        let n = lab.count.clamp(1, 8);
        let trees: Vec<_> = (0..n).map(|v| grow_variant(&lab.species, lab.size, lab.meters_per_block, lab.open, lab.class, v)).collect();
        let header = serde_json::to_vec(&json!({
            "trees": trees.iter().map(|t| json!({ "voxels": t.voxels.len(), "height": t.height, "reach": t.reach })).collect::<Vec<_>>(),
        }))
        .expect("header serialises");
        let mut out = Vec::with_capacity(8 + header.len() + trees.iter().map(|t| 12 * t.voxels.len()).sum::<usize>());
        out.extend_from_slice(&(header.len() as u32).to_le_bytes());
        out.extend_from_slice(&header);
        while out.len() % 4 != 0 {
            out.push(b' ');
        }
        for t in &trees {
            for (p, v) in &t.voxels {
                for c in p {
                    out.extend_from_slice(&c.to_le_bytes());
                }
                let (kind, thick, conn, extra, diag) = match *v {
                    Voxel::Wood { thickness, conn, diag } => (0u8, thickness, conn, 0u8, diag),
                    Voxel::Log => (1, 16, 0, 0, 0),
                    Voxel::Leaves { distance, facing } => (2, 16, facing, distance, 0),
                    Voxel::Cactus { conn, thin } => (3, if thin { 8 } else { 10 }, conn, thin as u8, 0),
                };
                out.extend_from_slice(&[kind, thick, conn, extra]);
                out.extend_from_slice(&diag.to_le_bytes());
            }
        }
        Response::new(out)
    })
    .await
    .map_err(|e| e.to_string())
}

/// The weight that puts region `k`'s border through block (x, z) (see `Layout::weight_through`),
/// for dragging a border in the webview. Needs the continent of `settings` to be built already.
#[tauri::command]
fn region_weight_through(app: AppHandle, settings: Settings, k: usize, x: f32, z: f32) -> Result<f32, String> {
    let (c, _) = continent_for(&app, &settings, &|| false).ok_or("cancelled")?;
    c.layout.weight_through(k, x, z).ok_or_else(|| "no such region".into())
}

pub fn run() {
    // Generation leaves an eighth of the cores (at least one) to the rest of the machine, so
    // a big continent or an export keeps the desktop and the game responsive.
    let n = std::thread::available_parallelism().map_or(4, |n| n.get());
    let _ = rayon::ThreadPoolBuilder::new().num_threads((n - (n / 8).max(1)).max(1)).build_global();
    tauri::Builder::default()
        .manage(AppState::default())
        .manage(world::WorldState::default())
        .invoke_handler(tauri::generate_handler![
            schema,
            generate,
            cancel_generation,
            region_weight_through,
            grow_trees,
            textures::load_textures,
            textures::game_assets,
            presets::list_presets,
            presets::save_preset,
            presets::preset_taken,
            presets::roll_continent,
            presets::delete_preset,
            presets::load_state,
            presets::save_state,
            presets::list_references,
            presets::reference_image,
            presets::save_reference,
            presets::delete_reference,
            export::minecraft_info,
            export::export_world,
            world::world_set,
            world::world_layout,
            world::world_cancel,
            world::world_continent,
            world::world_preview,
            world::world_to_minecraft,
        ])
        .run(tauri::generate_context!())
        .expect("error while running the tuner");
}
