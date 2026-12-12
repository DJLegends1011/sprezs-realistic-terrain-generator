//! The C ABI the mod calls (Java's foreign function API, `dev.terraintool.world.Native`).
//! Every function catches panics: a failure returns an error value and leaves its message for
//! `tt_last_error`, so a bug here shows as a message in the game's log, never a crash.

use std::cell::RefCell;
use std::panic::{catch_unwind, AssertUnwindSafe};

use crate::{biome_name, builtin_world_json, state_string, Gen, WorldDef};
use mc_export::blocks::{state_count, BIOMES};

/// Bumped when a function's signature or meaning changes; the mod checks it.
pub const API_VERSION: u32 = 10;
/// What an `i32` function returns when it failed.
pub const FAILED: i32 = i32::MIN;

thread_local! {
    static LAST_ERROR: RefCell<String> = const { RefCell::new(String::new()) };
}

fn guard<T>(failed: T, f: impl FnOnce() -> T) -> T {
    match catch_unwind(AssertUnwindSafe(f)) {
        Ok(v) => v,
        Err(e) => {
            let msg = e
                .downcast_ref::<String>()
                .cloned()
                .or_else(|| e.downcast_ref::<&str>().map(|s| s.to_string()))
                .unwrap_or_else(|| "panic".into());
            LAST_ERROR.with(|l| *l.borrow_mut() = msg);
            failed
        }
    }
}

/// Copies `s` into `buf` (up to `cap` bytes, UTF-8, no terminator). Returns its full length.
unsafe fn put(s: &str, buf: *mut u8, cap: usize) -> usize {
    if !buf.is_null() {
        let n = s.len().min(cap);
        std::ptr::copy_nonoverlapping(s.as_ptr(), buf, n);
    }
    s.len()
}

/// The world behind a handle. A null handle (a world that didn't open, or was never opened) is a
/// failure like any other, reported through `tt_last_error`, where reading through it would take
/// the game down.
///
/// # Safety
/// `g` must be null or come from `tt_open` and not have been closed.
unsafe fn world<'a>(g: *const Gen) -> &'a Gen {
    match g.as_ref() {
        Some(g) => g,
        None => panic!("no world: the handle is null"),
    }
}

/// The narrowest and the widest preview there is (pixels).
const PREVIEW_WIDTHS: std::ops::RangeInclusive<i32> = 32..=512;

/// A preview's width as asked for, which must be one previews are made at. The caller's buffer
/// has room for `4 * w * w` bytes and no more, so a preview is never drawn at another width
/// than the one asked for: a narrower ask would be written past its buffer's end.
fn preview_width(w: i32) -> usize {
    if !PREVIEW_WIDTHS.contains(&w) {
        panic!(
            "a preview {w} pixels wide was asked for: previews are {} to {} wide",
            PREVIEW_WIDTHS.start(),
            PREVIEW_WIDTHS.end()
        );
    }
    w as usize
}

/// Copies a preview's pixels into the caller's buffer, which has room for one `w` wide.
unsafe fn put_preview(px: &[u8], w: usize, rgba: *mut u8) {
    assert_eq!(px.len(), 4 * w * w, "a preview {w} wide came out as {} bytes", px.len());
    assert!(!rgba.is_null(), "a preview needs a buffer to be drawn into");
    std::ptr::copy_nonoverlapping(px.as_ptr(), rgba, px.len());
}

/// The library's `API_VERSION`, for the mod to check against its own before it calls anything
/// else.
///
/// # Safety
/// Nothing for the caller to guarantee: it takes no pointers.
#[no_mangle]
pub extern "C" fn tt_api_version() -> u32 {
    API_VERSION
}

/// Opens a world: its definition as JSON (`len` bytes, UTF-8; empty for the built-in continents),
/// the game's seed and its dimension (lowest y, height). Null if it couldn't be read or is of a
/// newer generation than this version makes (`WorldDef::read`), `tt_last_error` saying why.
///
/// # Safety
/// `json` must point to `len` readable bytes (or be null with `len` 0).
#[no_mangle]
pub unsafe extern "C" fn tt_open(json: *const u8, len: usize, seed: i64, min_y: i32, height: i32) -> *mut Gen {
    guard(std::ptr::null_mut(), || {
        let text = if json.is_null() || len == 0 {
            ""
        } else {
            match std::str::from_utf8(std::slice::from_raw_parts(json, len)) {
                Ok(text) => text,
                Err(e) => panic!("the world definition couldn't be read: it isn't UTF-8 ({e})"),
            }
        };
        let def = WorldDef::read(text).unwrap_or_else(|why| panic!("{why}"));
        // Generation leaves half the machine to the game, and gives way to it.
        let n = processors();
        let _ = rayon::ThreadPoolBuilder::new()
            .num_threads((n / 2).max(2))
            .thread_name(|k| format!("terrain-{k}"))
            .start_handler(|_| below_normal())
            .build_global();
        Box::into_raw(Box::new(Gen::new(def, seed, min_y, height)))
    })
}

#[cfg(windows)]
#[link(name = "kernel32")]
extern "system" {
    fn GetCurrentThread() -> isize;
    fn SetThreadPriority(thread: isize, priority: i32) -> i32;
    fn GetCurrentProcess() -> isize;
    fn GetProcessAffinityMask(process: isize, mask: *mut usize, system_mask: *mut usize) -> i32;
}

/// Lowers the calling thread's priority a step: a continent being built takes seconds of half the
/// machine, and the game's render thread should never wait on it for a frame.
fn below_normal() {
    #[cfg(windows)]
    {
        const THREAD_PRIORITY_BELOW_NORMAL: i32 = -1;
        unsafe {
            SetThreadPriority(GetCurrentThread(), THREAD_PRIORITY_BELOW_NORMAL);
        }
    }
}

/// How many processors the game may run on: on Windows those its process is allowed (as Java
/// counts them), else all the machine's.
fn processors() -> usize {
    let all = std::thread::available_parallelism().map_or(4, |n| n.get());
    #[cfg(windows)]
    {
        let (mut mask, mut system) = (0usize, 0usize);
        if unsafe { GetProcessAffinityMask(GetCurrentProcess(), &mut mask, &mut system) } != 0 && mask != 0 {
            return (mask.count_ones() as usize).min(all);
        }
    }
    all
}

/// Closes a world `tt_open` opened and frees it (null does nothing).
///
/// # Safety
/// `g` must come from `tt_open` and not be used again.
#[no_mangle]
pub unsafe extern "C" fn tt_close(g: *mut Gen) {
    if !g.is_null() {
        drop(Box::from_raw(g));
    }
}

/// How many block states the generator has: the state indices `tt_chunk` writes and
/// `tt_state_string` takes run below this.
///
/// # Safety
/// Nothing for the caller to guarantee: it takes no pointers.
#[no_mangle]
pub extern "C" fn tt_state_count() -> u32 {
    state_count() as u32
}

/// Block state `i` as a command writes it (`name[key=value,…]`) into `buf`. Returns its length.
///
/// # Safety
/// `buf` must have room for `cap` bytes (or be null).
#[no_mangle]
pub unsafe extern "C" fn tt_state_string(i: u32, buf: *mut u8, cap: usize) -> usize {
    guard(0, || put(&state_string(i as usize), buf, cap))
}

/// How many biomes the generator hands out: the biome indices it writes and `tt_biome_name`
/// takes run below this.
///
/// # Safety
/// Nothing for the caller to guarantee: it takes no pointers.
#[no_mangle]
pub extern "C" fn tt_biome_count() -> u32 {
    BIOMES.len() as u32
}

/// Biome `i`'s id as the game names it (`minecraft:plains`) into `buf`. Returns its length.
///
/// # Safety
/// `buf` must have room for `cap` bytes (or be null).
#[no_mangle]
pub unsafe extern "C" fn tt_biome_name(i: u32, buf: *mut u8, cap: usize) -> usize {
    guard(0, || put(biome_name(i as usize), buf, cap))
}

/// Chunk (cx, cz): its blocks into `states` (the world's height × 256 state indices, y then z
/// then x) and its biomes into `biomes` (16 indices, z then x, one per 4 × 4 columns). Returns
/// the y above its highest block, or `FAILED`.
///
/// # Safety
/// `g` from `tt_open`; `states` with room for height × 256 `u32`s, `biomes` for 16 bytes.
#[no_mangle]
pub unsafe extern "C" fn tt_chunk(g: *const Gen, cx: i32, cz: i32, states: *mut u32, biomes: *mut u8) -> i32 {
    guard(FAILED, || {
        let g = world(g);
        let out = std::slice::from_raw_parts_mut(states, (g.height * 256) as usize);
        let mut b = [0u8; 16];
        let top = g.chunk(cx, cz, out, &mut b);
        std::ptr::copy_nonoverlapping(b.as_ptr(), biomes, 16);
        top
    })
}

/// Chunk (cx, cz)'s biomes only (16 bytes, as `tt_chunk`). Returns 0, or `FAILED`.
///
/// # Safety
/// `g` from `tt_open`; `biomes` with room for 16 bytes.
#[no_mangle]
pub unsafe extern "C" fn tt_biomes(g: *const Gen, cx: i32, cz: i32, biomes: *mut u8) -> i32 {
    guard(FAILED, || {
        let b = world(g).biomes(cx, cz);
        std::ptr::copy_nonoverlapping(b.as_ptr(), biomes, 16);
        0
    })
}

/// Chunk (cx, cz)'s biomes by 4 × 4 × 4 blocks, from the world's bottom up (y, then z, then x),
/// into `out` (room for `cap` bytes; the world's height / 4 × 16 of them). Returns how many, or
/// `FAILED`.
///
/// # Safety
/// `g` from `tt_open`; `out` with room for `cap` bytes.
#[no_mangle]
pub unsafe extern "C" fn tt_biomes3d(g: *const Gen, cx: i32, cz: i32, out: *mut u8, cap: usize) -> i32 {
    guard(FAILED, || {
        let b = world(g).biomes3d(cx, cz);
        let n = b.len().min(cap);
        std::ptr::copy_nonoverlapping(b.as_ptr(), out, n);
        n as i32
    })
}

/// Block column (x, z): the y above its ground, and in `water` the y above its water (the same
/// as the ground's if it is dry). Returns the ground's, or `FAILED`.
///
/// # Safety
/// `g` from `tt_open`; `water` writable (or null).
#[no_mangle]
pub unsafe extern "C" fn tt_ground(g: *const Gen, x: i32, z: i32, water: *mut i32) -> i32 {
    guard(FAILED, || {
        let (y, w) = world(g).ground(x, z);
        if !water.is_null() {
            *water = w.unwrap_or(y);
        }
        y
    })
}

/// Where players first appear: x, y, z into `out`. Returns 0, or `FAILED`.
///
/// # Safety
/// `g` from `tt_open`; `out` with room for 3 `i32`s.
#[no_mangle]
pub unsafe extern "C" fn tt_spawn(g: *const Gen, out: *mut i32) -> i32 {
    guard(FAILED, || {
        let s = world(g).spawn();
        std::ptr::copy_nonoverlapping(s.as_ptr(), out, 3);
        0
    })
}

/// What is at block (x, z), for the debug screen, into `buf`. Returns its length.
///
/// # Safety
/// `g` from `tt_open`; `buf` with room for `cap` bytes.
#[no_mangle]
pub unsafe extern "C" fn tt_describe(g: *const Gen, x: i32, z: i32, buf: *mut u8, cap: usize) -> usize {
    guard(0, || put(&world(g).describe(x, z), buf, cap))
}

/// Block column (x, z)'s animals, as JSON into `buf`: `{"key": k, "spawns": [{"entity",
/// "category", "weight", "min", "max"}, ...]}` (the key the same wherever the fauna is), or
/// `{"key": -1}` where vanilla's spawns by biome hold. Returns its length.
///
/// # Safety
/// `g` from `tt_open`; `buf` with room for `cap` bytes.
#[no_mangle]
pub unsafe extern "C" fn tt_fauna(g: *const Gen, x: i32, z: i32, buf: *mut u8, cap: usize) -> usize {
    guard(0, || {
        let json = match world(g).fauna(x, z) {
            Some((key, spawns)) => serde_json::json!({ "key": key, "spawns": spawns }),
            None => serde_json::json!({ "key": -1 }),
        };
        put(&json.to_string(), buf, cap)
    })
}

/// The continents whose squares reach into a block rectangle, nearest its middle first, at most
/// `limit`: seven `i32`s each into `out` (cell i, cell j, recipe, seed as bits, x, z, side).
/// Returns how many.
///
/// # Safety
/// `g` from `tt_open`; `out` with room for `7 * limit` `i32`s.
#[no_mangle]
pub unsafe extern "C" fn tt_layout(
    g: *const Gen,
    x0: f32,
    z0: f32,
    x1: f32,
    z1: f32,
    limit: i32,
    out: *mut i32,
) -> i32 {
    guard(FAILED, || {
        let placed = world(g).layout(x0, z0, x1, z1, limit.max(0) as usize);
        for (k, p) in placed.iter().enumerate() {
            let v = [
                p.cell[0],
                p.cell[1],
                p.recipe as i32,
                p.seed as i32,
                p.origin[0].round() as i32,
                p.origin[1].round() as i32,
                p.size.round() as i32,
            ];
            std::ptr::copy_nonoverlapping(v.as_ptr(), out.add(7 * k), 7);
        }
        placed.len() as i32
    })
}

/// The recipes mixed into cell (i, j)'s continent (`Gen::partners`), as their indices into the
/// world's recipes, at most `cap` of them into `out`. Returns how many there are (0 where none
/// stands, or in a world of one biome per continent).
///
/// # Safety
/// `g` from `tt_open`; `out` with room for `cap` `i32`s (or null with `cap` 0).
#[no_mangle]
pub unsafe extern "C" fn tt_partners(g: *const Gen, i: i32, j: i32, out: *mut i32, cap: i32) -> i32 {
    guard(FAILED, || {
        let partners = world(g).partners(i, j);
        if !out.is_null() {
            for (k, &p) in partners.iter().take(cap.max(0) as usize).enumerate() {
                *out.add(k) = p as i32;
            }
        }
        partners.len() as i32
    })
}

/// A thumbnail of cell (i, j)'s continent, `w` × `w` RGBA into `rgba` (`w` from 32 to 512).
/// Returns its peak (y), or `FAILED` (also when no continent stands there, or for a width
/// outside those, when nothing is drawn).
///
/// # Safety
/// `g` from `tt_open`; `rgba` with room for `4 * w * w` bytes.
#[no_mangle]
pub unsafe extern "C" fn tt_preview_cell(g: *const Gen, i: i32, j: i32, w: i32, rgba: *mut u8) -> i32 {
    guard(FAILED, || {
        let w = preview_width(w);
        match world(g).preview_cell(i, j, w) {
            Some((px, peak)) => {
                put_preview(&px, w, rgba);
                peak.round() as i32
            }
            None => FAILED,
        }
    })
}

/// A thumbnail of a continent of recipe `k` rolled with `seed` at the world's scale, `w` × `w`
/// RGBA into `rgba` (`w` from 32 to 512), and its side (blocks) into `size`. Returns its peak
/// (y), or `FAILED` (for a recipe the world hasn't, or a width outside those: nothing is drawn).
///
/// # Safety
/// `g` from `tt_open`; `rgba` with room for `4 * w * w` bytes; `size` writable.
#[no_mangle]
pub unsafe extern "C" fn tt_preview_recipe(
    g: *const Gen,
    k: i32,
    seed: i32,
    w: i32,
    rgba: *mut u8,
    size: *mut i32,
) -> i32 {
    guard(FAILED, || {
        let w = preview_width(w);
        // (A recipe that isn't there, one below the first among them, has no preview.)
        let Ok(k) = usize::try_from(k) else { return FAILED };
        match world(g).preview_recipe(k, seed as u32, w) {
            Some((px, peak, side)) => {
                put_preview(&px, w, rgba);
                if !size.is_null() {
                    *size = side.round() as i32;
                }
                peak.round() as i32
            }
            None => FAILED,
        }
    })
}

/// Builds the continents whose squares come within `r` blocks of block (x, z), nearest first,
/// `most` at most, ahead of a player heading for them. Returns how many were built, or `FAILED`.
///
/// # Safety
/// `g` from `tt_open`.
#[no_mangle]
pub unsafe extern "C" fn tt_prepare(g: *const Gen, x: i32, z: i32, r: i32, most: i32) -> i32 {
    guard(FAILED, || world(g).prepare(x as f32, z as f32, r.max(0) as f32, most.max(0) as usize) as i32)
}

/// What travelling in the world is like: four floats into `out` (the typical continent's side and
/// sea to its nearest neighbour, in blocks; the grid's pitch; how many continents were sampled).
/// Returns 0, or `FAILED`.
///
/// # Safety
/// `g` from `tt_open`; `out` with room for four `f32`s.
#[no_mangle]
pub unsafe extern "C" fn tt_travel(g: *const Gen, out: *mut f32) -> i32 {
    guard(FAILED, || {
        let t = world(g).travel();
        let v = [t.continent, t.sea, world(g).pitch(), t.continents as f32];
        std::ptr::copy_nonoverlapping(v.as_ptr(), out, 4);
        0
    })
}

/// The built-in world's definition as JSON (its rules and every built-in continent), into
/// `buf`. Returns its length (call with a null `buf` to learn it).
///
/// # Safety
/// `buf` with room for `cap` bytes (or null).
#[no_mangle]
pub unsafe extern "C" fn tt_builtin_world(buf: *mut u8, cap: usize) -> usize {
    guard(0, || put(&builtin_world_json(), buf, cap))
}

/// Chunk (cx, cz)'s structures' block entity data and entities, as JSON into `buf` (see
/// `Gen::marks`). Returns its length.
///
/// # Safety
/// `g` from `tt_open`; `buf` with room for `cap` bytes (or null).
#[no_mangle]
pub unsafe extern "C" fn tt_marks(g: *const Gen, cx: i32, cz: i32, buf: *mut u8, cap: usize) -> usize {
    guard(0, || put(&world(g).marks(cx, cz), buf, cap))
}

/// The structures within `r` blocks of block (x, z) (any of them), nearest first, as JSON into
/// `buf`: `[{"id", "name", "x", "y", "z", "bounds": [x0, z0, x1, z1]}, ...]` (the columns each
/// covers, inclusive). Returns its length.
///
/// # Safety
/// `g` from `tt_open`; `buf` with room for `cap` bytes (or null).
#[no_mangle]
pub unsafe extern "C" fn tt_sites(g: *const Gen, x: i32, z: i32, r: i32, buf: *mut u8, cap: usize) -> usize {
    guard(0, || {
        let v: Vec<serde_json::Value> =
            world(g).sites_near(x, z, r).into_iter().map(|s| serde_json::json!({"id": s.id, "name": s.name, "x": s.at[0], "y": s.at[1], "z": s.at[2], "bounds": s.bounds})).collect();
        put(&serde_json::Value::Array(v).to_string(), buf, cap)
    })
}

/// Every kind of structure the library has, as JSON into `buf`: `[{"id", "name", "blurb",
/// "continents"}, ...]`, for the game's world customization. Returns its length.
///
/// # Safety
/// `buf` with room for `cap` bytes (or null).
#[no_mangle]
pub unsafe extern "C" fn tt_structure_kinds(buf: *mut u8, cap: usize) -> usize {
    guard(0, || {
        let lib = mc_export::structures::library();
        let v: Vec<serde_json::Value> = lib
            .kinds
            .iter()
            .map(|k| serde_json::json!({"id": k.id, "name": k.name, "blurb": k.blurb, "continents": k.continents}))
            .collect();
        put(&serde_json::Value::Array(v).to_string(), buf, cap)
    })
}

/// The world's ground seen from afar (Distant Horizons): `n` x `n` columns from block (x0, z0),
/// each `stride` blocks across, `LOD_INTS` (16) ints each into `out`, and their runs (3 ints
/// each) into `runs` (see `Gen::lod`). Returns how many ints the runs take (if more than `cap`,
/// none were written: call again with room for them), or FAILED.
///
/// # Safety
/// `g` from `tt_open`; `out` with room for `n * n * 16` ints, `runs` for `cap`.
#[no_mangle]
pub unsafe extern "C" fn tt_lod(
    g: *const Gen,
    x0: i32,
    z0: i32,
    n: i32,
    stride: i32,
    out: *mut i32,
    runs: *mut i32,
    cap: usize,
) -> i32 {
    guard(FAILED, || {
        let g = world(g);
        // Up to 512 a side: the mod's far view asks 288 (4 by 4 of its 64-block tiles and a chunk round them).
        let n = n.clamp(1, 512) as usize;
        let out = std::slice::from_raw_parts_mut(out, n * n * crate::LOD_INTS);
        let mut all = Vec::new();
        g.lod(x0, z0, n, stride, out, &mut all);
        if all.len() <= cap && !runs.is_null() {
            std::ptr::copy_nonoverlapping(all.as_ptr(), runs, all.len());
        }
        all.len() as i32
    })
}

/// The trees the far view draws in `n` x `n` samples a `stride` apart from block (x0, z0),
/// `TREE_INTS` (10) ints each into `out` (see `Gen::trees`). Returns how many ints they take (if
/// more than `cap`, none were written: call again with room for them), or FAILED.
///
/// # Safety
/// `g` from `tt_open`; `out` with room for `cap` ints.
#[no_mangle]
pub unsafe extern "C" fn tt_trees(
    g: *const Gen,
    x0: i32,
    z0: i32,
    n: i32,
    stride: i32,
    out: *mut i32,
    cap: usize,
) -> i32 {
    guard(FAILED, || {
        let g = world(g);
        let mut all = Vec::new();
        g.trees(x0, z0, n.clamp(1, 256) as usize, stride, &mut all);
        if all.len() <= cap && !out.is_null() {
            std::ptr::copy_nonoverlapping(all.as_ptr(), out, all.len());
        }
        all.len() as i32
    })
}

/// The last failure's message on this thread, into `buf`. Returns its length.
///
/// # Safety
/// `buf` with room for `cap` bytes (or null).
#[no_mangle]
pub unsafe extern "C" fn tt_last_error(buf: *mut u8, cap: usize) -> usize {
    LAST_ERROR.with(|l| put(&l.borrow(), buf, cap))
}
