//! The world view: the world's continents laid out (`terrain_core::World`, as the game will
//! lay them out) and a thumbnail of each, built on a thread pool of its own, a quarter of the
//! machine at most, so the rest stays free however many are asked for.

use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Instant;

use serde_json::{json, Value};
use tauri::{ipc::Response, AppHandle, Manager};
use terrain_core::flora::Species;
use terrain_core::{preview, ContinentRecipe, Placed, World, WorldRules};

#[derive(Default)]
pub struct WorldState {
    world: Mutex<Option<Arc<World>>>,
    /// Bumped whenever the world changes or the webview gives up on what it asked for:
    /// thumbnails started under an older value stop.
    epoch: AtomicU64,
}

/// The thumbnails' threads: a quarter of the machine, between 2 and 8.
fn pool() -> &'static rayon::ThreadPool {
    static POOL: OnceLock<rayon::ThreadPool> = OnceLock::new();
    POOL.get_or_init(|| {
        let n = std::thread::available_parallelism().map_or(4, |n| n.get());
        rayon::ThreadPoolBuilder::new()
            .num_threads((n / 4).clamp(2, 8))
            .thread_name(|k| format!("world-preview-{k}"))
            .build()
            .expect("thread pool")
    })
}

/// Sets the world: its seed, rules and the recipes its continents are rolled from (each
/// `weights` to one, missing ones 1). Returns the grid's pitch (blocks) and what travelling in
/// it takes: the typical continent's side and sea to its neighbour (blocks, from the cells
/// around the spawn), and minutes on foot, sprinting and by boat.
#[tauri::command]
pub fn world_set(
    app: AppHandle,
    seed: u32,
    rules: WorldRules,
    recipes: Vec<ContinentRecipe>,
    weights: Vec<f32>,
) -> Value {
    let st = app.state::<WorldState>();
    st.epoch.fetch_add(1, Ordering::SeqCst);
    let world = World::new(seed, rules, recipes, &weights);
    let pitch = world.pitch();
    let travel = world.travel(6);
    *st.world.lock().unwrap_or_else(|p| p.into_inner()) = Some(Arc::new(world));
    json!({ "pitch": pitch, "travel": travel, "minutes": travel.minutes() })
}

/// The continents whose squares reach into a block rectangle, nearest its centre first, at
/// most `limit` (none if the rectangle holds far more cells than that: zoomed too far out).
#[tauri::command]
pub fn world_layout(app: AppHandle, x0: f32, z0: f32, x1: f32, z1: f32, limit: usize) -> Vec<Placed> {
    let st = app.state::<WorldState>();
    let world = st.world.lock().unwrap_or_else(|p| p.into_inner()).clone();
    world.map_or_else(Vec::new, |w| w.within(x0, z0, x1, z1, limit.min(2000)))
}

/// Stops the thumbnails being built (the webview moved on).
#[tauri::command]
pub fn world_cancel(app: AppHandle) {
    app.state::<WorldState>().epoch.fetch_add(1, Ordering::SeqCst);
}

/// A cell's continent as the continent view shows it: its recipe rolled with its seed, at the
/// world's scale.
#[tauri::command]
pub fn world_continent(app: AppHandle, cell: [i32; 2]) -> Result<Value, String> {
    let st = app.state::<WorldState>();
    let world = st.world.lock().unwrap_or_else(|p| p.into_inner()).clone().ok_or("no world set")?;
    let p = world.cell(cell[0], cell[1]).ok_or("no continent there")?;
    Ok(json!({ "placed": p, "settings": world.settings(&p) }))
}

/// A continent sent to the game: its name, whole recipe, how often it turns up, and what it is
/// like (for the game's Customize).
#[derive(serde::Deserialize)]
pub struct GameRecipe {
    name: String,
    recipe: ContinentRecipe,
    #[serde(default = "one")]
    weight: f32,
    #[serde(default)]
    description: Option<String>,
}

fn one() -> f32 {
    1.0
}

/// The world's definition as the game reads it (`mc-native`'s `WorldDef`): its rules, the
/// continents in it, each with its whole recipe, its rate and what it is like, and the tree
/// species of the tuner's own (made or changed in the tree lab), which every continent plants.
fn world_definition(rules: &WorldRules, recipes: Vec<GameRecipe>, species: &[Species]) -> Value {
    let list: Vec<Value> = recipes
        .into_iter()
        .map(|g| {
            let mut v = serde_json::to_value(&g.recipe).unwrap_or(Value::Null);
            if let Some(o) = v.as_object_mut() {
                o.insert("name".into(), json!(g.name));
                o.insert("weight".into(), json!(g.weight.max(0.0)));
                if let Some(d) = g.description.filter(|d| !d.trim().is_empty()) {
                    o.insert("description".into(), json!(d));
                }
            }
            v
        })
        .collect();
    let mut def = json!({ "rules": rules, "recipes": list });
    if !species.is_empty() {
        def["species"] = json!(species);
    }
    def
}

/// Sends the world to Minecraft ([`world_definition`]) as `.minecraft/config/terraintool/world.json`.
/// A new world of SRTG's world type takes it (and keeps its own copy); worlds already made keep
/// theirs. Returns the file's path.
#[tauri::command]
pub fn world_to_minecraft(
    rules: WorldRules,
    recipes: Vec<GameRecipe>,
    species: Vec<Species>,
) -> Result<String, String> {
    let root = crate::export::minecraft_root()
        .ok_or("No Minecraft installation found (looked for a client jar under .minecraft/versions)")?;
    let dir = root.join("config").join("terraintool");
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    let path = dir.join("world.json");
    let text = serde_json::to_string_pretty(&world_definition(&rules, recipes, &species)).map_err(|e| e.to_string())?;
    std::fs::write(&path, text).map_err(|e| e.to_string())?;
    Ok(path.display().to_string())
}

/// A thumbnail of cell `cell`'s continent, `w` pixels across, packed as
/// `u32 header length | header JSON | pad to 4 | RGBA u8[w*w*4]`. Fails with "cancelled" if
/// the world changed (or `world_cancel` came) before it was done.
#[tauri::command]
pub async fn world_preview(app: AppHandle, cell: [i32; 2], w: usize) -> Result<Response, String> {
    let (world, epoch) = {
        let st = app.state::<WorldState>();
        let world = st.world.lock().unwrap_or_else(|p| p.into_inner()).clone().ok_or("no world set")?;
        (world, st.epoch.load(Ordering::SeqCst))
    };
    tauri::async_runtime::spawn_blocking(move || {
        let cancelled = || app.state::<WorldState>().epoch.load(Ordering::SeqCst) != epoch;
        if cancelled() {
            return Err("cancelled".to_string());
        }
        let p = world.cell(cell[0], cell[1]).ok_or("no continent there")?;
        let s = world.settings(&p);
        let t = Instant::now();
        let pv = pool().install(|| preview(&s, w, &cancelled)).ok_or("cancelled")?;
        let header = serde_json::to_vec(&json!({
            "placed": p,
            "w": pv.w,
            "landKm2": pv.land_km2,
            "peakY": pv.peak_y,
            "ms": t.elapsed().as_secs_f64() * 1000.0,
        }))
        .expect("header serialises");
        let mut out = Vec::with_capacity(8 + header.len() + pv.rgba.len());
        out.extend_from_slice(&(header.len() as u32).to_le_bytes());
        out.extend_from_slice(&header);
        while out.len() % 4 != 0 {
            out.push(b' ');
        }
        out.extend_from_slice(&pv.rgba);
        Ok(Response::new(out))
    })
    .await
    .map_err(|e| e.to_string())?
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Use in Minecraft carries the species made or changed in the tree lab to the game, with
    /// the continents that plant them, under the name the game's definition reads them by.
    #[test]
    fn the_world_sent_to_the_game_carries_the_tree_labs_species() {
        let mut own = terrain_core::flora::builtin_species()[0].clone();
        own.id = "wind_bent_pine".into();
        own.name = "Wind-bent pine".into();
        own.shape.height_m = 9.0;
        let mut recipe = ContinentRecipe::default();
        recipe.biome.trees = vec![terrain_core::flora::TreeChoice { species: own.id.clone(), share: 1.0 }];
        let continent = GameRecipe { name: "Windy Isle".into(), recipe, weight: 2.0, description: None };
        let def = world_definition(&WorldRules::default(), vec![continent], std::slice::from_ref(&own));
        assert_eq!(def["species"][0]["id"], "wind_bent_pine");
        assert_eq!(def["species"][0]["shape"]["height_m"], 9.0);
        assert_eq!(def["recipes"][0]["biome"]["trees"][0]["species"], "wind_bent_pine");
        assert_eq!(def["recipes"][0]["name"], "Windy Isle");
        let read: Vec<Species> = serde_json::from_value(def["species"].clone()).expect("species the game reads");
        assert_eq!(read, vec![own]);
        // Without species of its own, the definition says nothing of them.
        let plain = world_definition(&WorldRules::default(), Vec::new(), &[]);
        assert!(plain.get("species").is_none());
    }
}
