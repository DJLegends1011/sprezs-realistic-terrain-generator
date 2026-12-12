//! The same functions as [`crate::ffi`], for Java's native interface (JNI): the mod's builds for
//! Minecraft versions whose Java has no final foreign function API (Java 17 and 21, Minecraft
//! 1.20.1 and 1.21.1) call these, through `dev.terraintool.world.NativeJni`. Each takes what its
//! C function takes, with pointers as direct `ByteBuffer`s (their memory is passed on as it is,
//! nothing copied) and strings in and out as `byte[]` (UTF-8). A world is its `tt_open` pointer
//! as a `long`. Failures are the C functions' own (FAILED, null, and `tt_last_error`); a buffer
//! that isn't direct counts as null.

use jni::objects::{JByteArray, JByteBuffer, JClass, JFloatArray, JIntArray};
use jni::sys::{jbyteArray, jfloat, jint, jlong};
use jni::JNIEnv;

use crate::ffi::*;
use crate::Gen;

/// A direct buffer's memory (null if it is null or not direct), and its size in bytes.
fn address(env: &JNIEnv, buf: &JByteBuffer) -> (*mut u8, usize) {
    if buf.as_raw().is_null() {
        return (std::ptr::null_mut(), 0);
    }
    match (env.get_direct_buffer_address(buf), env.get_direct_buffer_capacity(buf)) {
        (Ok(p), Ok(n)) => (p, n),
        _ => (std::ptr::null_mut(), 0),
    }
}

/// A string function's answer (asked once for its length, then for it) as a Java `byte[]`.
fn string(env: &mut JNIEnv, f: impl Fn(*mut u8, usize) -> usize) -> jbyteArray {
    let n = f(std::ptr::null_mut(), 0);
    let mut buf = vec![0u8; n];
    let n = f(buf.as_mut_ptr(), n).min(buf.len());
    env.byte_array_from_slice(&buf[..n]).map(|a| a.into_raw()).unwrap_or(std::ptr::null_mut())
}

fn gen(g: jlong) -> *const Gen {
    g as usize as *const Gen
}

fn ints_out(env: &mut JNIEnv, arr: &JIntArray, v: &[i32]) {
    if !arr.as_raw().is_null() {
        let n = env.get_array_length(arr).unwrap_or(0).max(0) as usize;
        let _ = env.set_int_array_region(arr, 0, &v[..n.min(v.len())]);
    }
}

/// [`tt_api_version`] for Java: the library's `API_VERSION`, for the mod to check against its
/// own.
///
/// # Safety
/// Nothing for the caller to guarantee.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_apiVersion(_env: JNIEnv, _c: JClass) -> jint {
    tt_api_version() as jint
}

/// [`tt_open`] for Java: opens a world from its definition (`json`, UTF-8; null or empty for the
/// built-in continents), the game's seed and its dimension (lowest y, height). Returns the world
/// as a `long` for the other functions to take, 0 if it couldn't be opened.
///
/// # Safety
/// Nothing for the caller to guarantee.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_open(
    env: JNIEnv,
    _c: JClass,
    json: JByteArray,
    seed: jlong,
    min_y: jint,
    height: jint,
) -> jlong {
    let bytes = if json.as_raw().is_null() { Vec::new() } else { env.convert_byte_array(&json).unwrap_or_default() };
    unsafe { tt_open(bytes.as_ptr(), bytes.len(), seed, min_y, height) as usize as jlong }
}

/// [`tt_close`] for Java: frees a world.
///
/// # Safety
/// `g` must come from `open` (or be 0) and not be used again, with no call on it still under way.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_close(_env: JNIEnv, _c: JClass, g: jlong) {
    unsafe { tt_close(g as usize as *mut Gen) }
}

/// [`tt_state_count`] for Java: how many block states the generator has (state indices run
/// below this).
///
/// # Safety
/// Nothing for the caller to guarantee.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_stateCount(_env: JNIEnv, _c: JClass) -> jint {
    tt_state_count() as jint
}

/// [`tt_state_string`] for Java: block state `i` as a command writes it (`name[key=value,…]`);
/// empty for an index that is no state's.
///
/// # Safety
/// Nothing for the caller to guarantee.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_stateString(
    mut env: JNIEnv,
    _c: JClass,
    i: jint,
) -> jbyteArray {
    string(&mut env, |b, n| unsafe { tt_state_string(i as u32, b, n) })
}

/// [`tt_biome_count`] for Java: how many biomes the generator hands out (biome indices run below
/// this).
///
/// # Safety
/// Nothing for the caller to guarantee.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_biomeCount(_env: JNIEnv, _c: JClass) -> jint {
    tt_biome_count() as jint
}

/// [`tt_biome_name`] for Java: biome `i`'s name as the game knows it (`minecraft:plains` for an
/// index that is no biome's).
///
/// # Safety
/// Nothing for the caller to guarantee.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_biomeName(
    mut env: JNIEnv,
    _c: JClass,
    i: jint,
) -> jbyteArray {
    string(&mut env, |b, n| unsafe { tt_biome_name(i as u32, b, n) })
}

/// [`tt_builtin_world`] for Java: the built-in world's definition as JSON (its rules and every
/// built-in continent).
///
/// # Safety
/// Nothing for the caller to guarantee.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_builtinWorld(mut env: JNIEnv, _c: JClass) -> jbyteArray {
    string(&mut env, |b, n| unsafe { tt_builtin_world(b, n) })
}

/// [`tt_last_error`] for Java: the last failure's message on this thread.
///
/// # Safety
/// Nothing for the caller to guarantee.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_lastError(mut env: JNIEnv, _c: JClass) -> jbyteArray {
    string(&mut env, |b, n| unsafe { tt_last_error(b, n) })
}

/// [`tt_structure_kinds`] for Java: every kind of structure the library has, as JSON, for the
/// game's world customization.
///
/// # Safety
/// Nothing for the caller to guarantee.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_structureKinds(mut env: JNIEnv, _c: JClass) -> jbyteArray {
    string(&mut env, |b, n| unsafe { tt_structure_kinds(b, n) })
}

/// [`tt_describe`] for Java: what is at block (x, z), for the debug screen.
///
/// # Safety
/// `g` from `open`, not yet closed.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_describe(
    mut env: JNIEnv,
    _c: JClass,
    g: jlong,
    x: jint,
    z: jint,
) -> jbyteArray {
    string(&mut env, |b, n| unsafe { tt_describe(gen(g), x, z, b, n) })
}

/// [`tt_fauna`] for Java: block column (x, z)'s animals, as JSON.
///
/// # Safety
/// `g` from `open`, not yet closed.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_fauna(
    mut env: JNIEnv,
    _c: JClass,
    g: jlong,
    x: jint,
    z: jint,
) -> jbyteArray {
    string(&mut env, |b, n| unsafe { tt_fauna(gen(g), x, z, b, n) })
}

/// [`tt_marks`] for Java: chunk (cx, cz)'s structures' block entity data and entities, as JSON.
///
/// # Safety
/// `g` from `open`, not yet closed.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_marks(
    mut env: JNIEnv,
    _c: JClass,
    g: jlong,
    cx: jint,
    cz: jint,
) -> jbyteArray {
    string(&mut env, |b, n| unsafe { tt_marks(gen(g), cx, cz, b, n) })
}

/// [`tt_sites`] for Java: the structures within `r` blocks of block (x, z), nearest first, as
/// JSON.
///
/// # Safety
/// `g` from `open`, not yet closed.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_sites(
    mut env: JNIEnv,
    _c: JClass,
    g: jlong,
    x: jint,
    z: jint,
    r: jint,
) -> jbyteArray {
    string(&mut env, |b, n| unsafe { tt_sites(gen(g), x, z, r, b, n) })
}

/// [`tt_chunk`] for Java: chunk (cx, cz)'s blocks into `states` (the world's height × 256 state
/// indices, ints in the machine's byte order, y then z then x) and its biomes into `biomes` (16
/// indices, z then x, one per 4 × 4 columns). Returns the y above its highest block, or `FAILED`.
///
/// # Safety
/// `g` from `open`, not yet closed; `states` with room for the world's height × 256 ints and
/// `biomes` for 16 bytes (their sizes aren't checked here).
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_chunk(
    env: JNIEnv,
    _c: JClass,
    g: jlong,
    cx: jint,
    cz: jint,
    states: JByteBuffer,
    biomes: JByteBuffer,
) -> jint {
    let (s, _) = address(&env, &states);
    let (b, _) = address(&env, &biomes);
    if s.is_null() || b.is_null() {
        return FAILED;
    }
    unsafe { tt_chunk(gen(g), cx, cz, s as *mut u32, b) }
}

/// [`tt_biomes`] for Java: chunk (cx, cz)'s biomes only, 16 bytes into `biomes` (as `chunk`
/// gives them). Returns 0, or `FAILED`.
///
/// # Safety
/// `g` from `open`, not yet closed; `biomes` with room for 16 bytes (its size isn't checked here).
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_biomes(
    env: JNIEnv,
    _c: JClass,
    g: jlong,
    cx: jint,
    cz: jint,
    biomes: JByteBuffer,
) -> jint {
    let (b, _) = address(&env, &biomes);
    if b.is_null() {
        return FAILED;
    }
    unsafe { tt_biomes(gen(g), cx, cz, b) }
}

/// [`tt_biomes3d`] for Java: chunk (cx, cz)'s biomes by 4 × 4 × 4 blocks, from the world's bottom
/// up (y, then z, then x), into `out`: the world's height / 4 × 16 bytes, or as many as it has
/// room for. Returns how many, or `FAILED`.
///
/// # Safety
/// `g` from `open`, not yet closed.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_biomes3d(
    env: JNIEnv,
    _c: JClass,
    g: jlong,
    cx: jint,
    cz: jint,
    out: JByteBuffer,
) -> jint {
    let (o, cap) = address(&env, &out);
    if o.is_null() {
        return FAILED;
    }
    unsafe { tt_biomes3d(gen(g), cx, cz, o, cap) }
}

/// [`tt_ground`] for Java: the y above block column (x, z)'s ground, and into `water[0]` the y
/// above its water (the same as the ground's if it is dry; `water` may be null). Returns the
/// ground's, or `FAILED`.
///
/// # Safety
/// `g` from `open`, not yet closed.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_ground(
    mut env: JNIEnv,
    _c: JClass,
    g: jlong,
    x: jint,
    z: jint,
    water: JIntArray,
) -> jint {
    let mut w = 0i32;
    let y = unsafe { tt_ground(gen(g), x, z, &mut w) };
    ints_out(&mut env, &water, &[w]);
    y
}

/// [`tt_spawn`] for Java: where players first appear, x, y, z into `out`. Returns 0, or `FAILED`.
///
/// # Safety
/// `g` from `open`, not yet closed.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_spawn(
    mut env: JNIEnv,
    _c: JClass,
    g: jlong,
    out: JIntArray,
) -> jint {
    let mut v = [0i32; 3];
    let r = unsafe { tt_spawn(gen(g), v.as_mut_ptr()) };
    ints_out(&mut env, &out, &v);
    r
}

/// [`tt_layout`] for Java: the continents whose squares reach into a block rectangle, nearest
/// its middle first, at most `limit`: seven ints each into `out` (cell i, cell j, recipe, seed as
/// bits, x, z, side), as many as it has room for. Returns how many it found, or `FAILED`.
///
/// # Safety
/// `g` from `open`, not yet closed.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_layout(
    mut env: JNIEnv,
    _c: JClass,
    g: jlong,
    x0: jfloat,
    z0: jfloat,
    x1: jfloat,
    z1: jfloat,
    limit: jint,
    out: JIntArray,
) -> jint {
    let mut v = vec![0i32; 7 * limit.max(1) as usize];
    let n = unsafe { tt_layout(gen(g), x0, z0, x1, z1, limit, v.as_mut_ptr()) };
    ints_out(&mut env, &out, &v);
    n
}

/// [`tt_partners`] for Java: the recipes mixed into cell (i, j)'s continent, as their indices
/// into the world's recipes, into `out` (as many as it has room for; null for none). Returns how
/// many there are (0 where no continent stands, or in a world of one biome per continent), or
/// `FAILED`.
///
/// # Safety
/// `g` from `open`, not yet closed.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_partners(
    mut env: JNIEnv,
    _c: JClass,
    g: jlong,
    i: jint,
    j: jint,
    out: JIntArray,
) -> jint {
    let cap = if out.as_raw().is_null() { 0 } else { env.get_array_length(&out).unwrap_or(0).max(0) };
    let mut v = vec![0i32; cap as usize];
    let p = if v.is_empty() { std::ptr::null_mut() } else { v.as_mut_ptr() };
    let n = unsafe { tt_partners(gen(g), i, j, p, cap) };
    ints_out(&mut env, &out, &v);
    n
}

/// [`tt_preview_cell`] for Java: a thumbnail of cell (i, j)'s continent, `w` × `w` RGBA into
/// `rgba` (`w` from 32 to 512). Returns its peak (y), or `FAILED` (also when no continent stands
/// there, for a width outside those, or when `rgba` has no room for 4 × `w` × `w` bytes).
///
/// # Safety
/// `g` from `open`, not yet closed.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_previewCell(
    env: JNIEnv,
    _c: JClass,
    g: jlong,
    i: jint,
    j: jint,
    w: jint,
    rgba: JByteBuffer,
) -> jint {
    let (o, cap) = address(&env, &rgba);
    if o.is_null() || cap < 4 * (w.max(0) as usize).pow(2) {
        return FAILED;
    }
    unsafe { tt_preview_cell(gen(g), i, j, w, o) }
}

/// [`tt_preview_recipe`] for Java: a thumbnail of a continent of recipe `k` rolled with `seed` at
/// the world's scale, `w` × `w` RGBA into `rgba` (`w` from 32 to 512), and its side (blocks) into
/// `size[0]`. Returns its peak (y), or `FAILED` (also for a recipe the world hasn't, for a width
/// outside those, or when `rgba` has no room for 4 × `w` × `w` bytes).
///
/// # Safety
/// `g` from `open`, not yet closed.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_previewRecipe(
    mut env: JNIEnv,
    _c: JClass,
    g: jlong,
    k: jint,
    seed: jint,
    w: jint,
    rgba: JByteBuffer,
    size: JIntArray,
) -> jint {
    let (o, cap) = address(&env, &rgba);
    if o.is_null() || cap < 4 * (w.max(0) as usize).pow(2) {
        return FAILED;
    }
    let mut s = 0i32;
    let r = unsafe { tt_preview_recipe(gen(g), k, seed, w, o, &mut s) };
    ints_out(&mut env, &size, &[s]);
    r
}

/// [`tt_prepare`] for Java: builds the continents whose squares come within `r` blocks of block
/// (x, z), nearest first, `most` at most, ahead of a player heading for them. Returns how many
/// were built, or `FAILED`.
///
/// # Safety
/// `g` from `open`, not yet closed.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_prepare(
    _env: JNIEnv,
    _c: JClass,
    g: jlong,
    x: jint,
    z: jint,
    r: jint,
    most: jint,
) -> jint {
    unsafe { tt_prepare(gen(g), x, z, r, most) }
}

/// [`tt_travel`] for Java: what travelling in the world is like, four floats into `out` (the
/// typical continent's side and sea to its nearest neighbour, in blocks; the grid's pitch; how
/// many continents were sampled). Returns 0, or `FAILED`.
///
/// # Safety
/// `g` from `open`, not yet closed.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_travel(
    env: JNIEnv,
    _c: JClass,
    g: jlong,
    out: JFloatArray,
) -> jint {
    let mut v = [0f32; 4];
    let r = unsafe { tt_travel(gen(g), v.as_mut_ptr()) };
    if !out.as_raw().is_null() {
        let _ = env.set_float_array_region(&out, 0, &v);
    }
    r
}

/// [`tt_lod`] for Java: the world's ground seen from afar, `n` × `n` columns from block (x0, z0),
/// each `stride` blocks across: `LOD_INTS` (16) ints each into `out`, and their runs (3 ints
/// each) into `runs`, all in the machine's byte order. Returns how many ints the runs take (if
/// more than `runs` has room for, none were written: call again with room for them), or `FAILED`
/// (also if `out` has no room for its columns).
///
/// # Safety
/// `g` from `open`, not yet closed.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_lod(
    env: JNIEnv,
    _c: JClass,
    g: jlong,
    x0: jint,
    z0: jint,
    n: jint,
    stride: jint,
    out: JByteBuffer,
    runs: JByteBuffer,
) -> jint {
    let (o, ocap) = address(&env, &out);
    let (r, rcap) = address(&env, &runs);
    let side = n.clamp(1, 512) as usize;
    if o.is_null() || ocap < side * side * crate::LOD_INTS * 4 {
        return FAILED;
    }
    unsafe { tt_lod(gen(g), x0, z0, n, stride, o as *mut i32, r as *mut i32, rcap / 4) }
}

/// [`tt_trees`] for Java: the trees the far view draws in `n` × `n` samples a `stride` apart from
/// block (x0, z0), `TREE_INTS` (10) ints each into `out`, in the machine's byte order. Returns
/// how many ints they take (if more than `out` has room for, none were written: call again with
/// room for them), or `FAILED`.
///
/// # Safety
/// `g` from `open`, not yet closed.
#[no_mangle]
pub extern "system" fn Java_dev_terraintool_world_NativeJni_trees(
    env: JNIEnv,
    _c: JClass,
    g: jlong,
    x0: jint,
    z0: jint,
    n: jint,
    stride: jint,
    out: JByteBuffer,
) -> jint {
    let (o, cap) = address(&env, &out);
    unsafe { tt_trees(gen(g), x0, z0, n, stride, o as *mut i32, cap / 4) }
}
