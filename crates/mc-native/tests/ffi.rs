//! The library's C functions, called the way the mod calls them, with what a caller could get
//! wrong: no world, a preview of a width its buffer has no room for, a recipe that isn't there.
//! Each must fail and say why. None may write outside what it was given, or take the game down.

use terrain_native::ffi::*;

/// The game's seed and dimension for the worlds opened here.
const SEED: i64 = 1907;
const MIN_Y: i32 = -64;
const HEIGHT: i32 = 1088;
/// What every byte of a buffer holds before a call, to see which the call wrote.
const UNTOUCHED: u8 = 0xA5;

/// The built-in world, opened as the mod opens it.
fn open() -> *mut terrain_native::Gen {
    let g = unsafe { tt_open(std::ptr::null(), 0, SEED, MIN_Y, HEIGHT) };
    assert!(!g.is_null(), "the built-in world didn't open: {}", last_error());
    g
}

fn last_error() -> String {
    let mut buf = vec![0u8; 512];
    let n = unsafe { tt_last_error(buf.as_mut_ptr(), buf.len()) };
    String::from_utf8_lossy(&buf[..n.min(buf.len())]).into_owned()
}

/// How many bytes from the start of `buf` a call wrote (up to the last one it changed).
fn written(buf: &[u8]) -> usize {
    buf.iter().rposition(|&b| b != UNTOUCHED).map_or(0, |i| i + 1)
}

/// A world opened from `json`, or null; closed again at once.
fn opens(json: &[u8]) -> bool {
    let g = unsafe { tt_open(json.as_ptr(), json.len(), SEED, MIN_Y, HEIGHT) };
    unsafe { tt_close(g) };
    !g.is_null()
}

/// A world made by a later version, of a generation this one doesn't make, isn't opened (its
/// chunks still to come would be made differently from those already there), and neither is one
/// whose definition can't be read; each says why. The newest generation this version makes opens.
#[test]
fn a_world_this_version_cant_generate_isnt_opened_and_says_why() {
    let newest = terrain_native::NEWEST_GENERATION;
    assert!(opens(format!("{{\"generation\": {newest}}}").as_bytes()), "{}", last_error());
    assert!(!opens(format!("{{\"generation\": {}}}", newest + 1).as_bytes()));
    assert!(last_error().contains("newer version"), "{}", last_error());
    for unreadable in
        [&b"{\"rules\": "[..], b"{\"generation\": \"one\"}", b"{\"recipes\": [{\"name\": 5}]}", b"[1, 2]", b"{\xff}"]
    {
        assert!(!opens(unreadable), "{}", String::from_utf8_lossy(unreadable));
        assert!(last_error().contains("couldn't be read"), "{}", last_error());
    }
    // As a world made in Rust is.
    let def = terrain_native::WorldDef { generation: newest + 1, ..Default::default() };
    assert!(def.check().is_err() && terrain_native::WorldDef::read("{}").is_ok());
}

#[test]
fn a_call_without_a_world_fails_and_says_so() {
    let none: *const terrain_native::Gen = std::ptr::null();
    let mut ints = [0i32; 4];
    let mut bytes = [0u8; 64];
    unsafe {
        assert_eq!(tt_spawn(none, ints.as_mut_ptr()), FAILED);
        assert!(last_error().contains("no world"), "{}", last_error());
        assert_eq!(tt_ground(none, 0, 0, ints.as_mut_ptr()), FAILED);
        assert_eq!(tt_biomes(none, 0, 0, bytes.as_mut_ptr()), FAILED);
        assert_eq!(tt_prepare(none, 0, 0, 100, 1), FAILED);
        assert_eq!(tt_preview_cell(none, 0, 0, 64, bytes.as_mut_ptr()), FAILED);
        assert_eq!(tt_partners(none, 0, 0, ints.as_mut_ptr(), 4), FAILED);
        // Those that answer with text answer with none.
        assert_eq!(tt_describe(none, 0, 0, bytes.as_mut_ptr(), bytes.len()), 0);
        assert_eq!(tt_sites(none, 0, 0, 100, bytes.as_mut_ptr(), bytes.len()), 0);
        // And closing no world does nothing.
        tt_close(std::ptr::null_mut());
    }
}

/// The types mixed into a continent come through as their recipes' indices, never more of them than
/// the caller has room for; a world of one biome to a continent, or of a generation before mixed
/// continents, has none.
#[test]
fn the_types_mixed_into_a_continent_come_through_and_no_more_than_asked() {
    let open_json = |json: &str| {
        let g = unsafe { tt_open(json.as_ptr(), json.len(), SEED, MIN_Y, HEIGHT) };
        assert!(!g.is_null(), "{json}: {}", last_error());
        g
    };
    let mixed = open_json(r#"{"generation": 2, "rules": {"mixed_biomes": 1.0}}"#);
    let recipes = terrain_native::builtin_recipes().len() as i32;
    let (mut two, mut cells) = (None, 0);
    for j in -3..=3 {
        for i in -3..=3 {
            let n = unsafe { tt_partners(mixed, i, j, std::ptr::null_mut(), 0) };
            assert!((0..=2).contains(&n), "cell {i},{j}: {n}");
            cells += (n > 0) as usize;
            if n == 2 {
                two = Some((i, j));
            }
        }
    }
    assert!(cells > 10, "only {cells} cells have partners");
    let (i, j) = two.expect("a continent with two partners");
    let mut out = [i32::MIN; 4];
    assert_eq!(unsafe { tt_partners(mixed, i, j, out.as_mut_ptr(), 1) }, 2);
    assert!((0..recipes).contains(&out[0]) && out[1..].iter().all(|&v| v == i32::MIN), "{out:?}");
    assert_eq!(unsafe { tt_partners(mixed, i, j, out.as_mut_ptr(), 4) }, 2);
    assert!(out[..2].iter().all(|v| (0..recipes).contains(v)) && out[0] != out[1] && out[2] == i32::MIN, "{out:?}");
    unsafe { tt_close(mixed) };
    for json in [r#"{"generation": 2}"#, r#"{"generation": 1, "rules": {"mixed_biomes": 1.0}}"#] {
        let g = open_json(json);
        for (i, j) in [(i, j), (0, 0)] {
            assert_eq!(unsafe { tt_partners(g, i, j, out.as_mut_ptr(), 4) }, 0, "{json}");
        }
        unsafe { tt_close(g) };
    }
}

#[test]
fn a_preview_is_drawn_at_the_width_asked_for_or_not_at_all() {
    let g = open();
    let mut size = 0i32;
    // Room for the widest preview there is, so a call that draws wider than it was asked to
    // shows here instead of writing over something else.
    let mut buf = vec![UNTOUCHED; 4 * 512 * 512];

    // A width previews are made at: exactly 4 x w x w bytes, and the continent's side.
    let peak = unsafe { tt_preview_recipe(g, 0, 7, 64, buf.as_mut_ptr(), &mut size) };
    assert_ne!(peak, FAILED, "{}", last_error());
    assert!(size > 0);
    assert!(written(&buf) <= 4 * 64 * 64, "a 64-pixel preview wrote {} bytes", written(&buf));
    assert!(written(&buf) > 4 * 64 * 32, "a 64-pixel preview wrote only {} bytes", written(&buf));

    // Narrower than any preview is made: the caller's buffer holds 4 x 16 x 16 bytes, so
    // drawing the narrowest there is (32) would write past its end. Nothing is drawn.
    for w in [16, 31, 0, -5, 513, 600, i32::MAX] {
        buf.fill(UNTOUCHED);
        assert_eq!(unsafe { tt_preview_recipe(g, 0, 7, w, buf.as_mut_ptr(), &mut size) }, FAILED, "a preview {w} wide");
        assert_eq!(written(&buf), 0, "a preview {w} wide wrote {} bytes", written(&buf));
        assert!(last_error().contains("wide"), "{}", last_error());
        assert_eq!(unsafe { tt_preview_cell(g, 0, 0, w, buf.as_mut_ptr()) }, FAILED, "a cell's preview {w} wide");
        assert_eq!(written(&buf), 0, "a cell's preview {w} wide wrote {} bytes", written(&buf));
    }
    unsafe { tt_close(g) };
}

#[test]
fn a_recipe_that_is_not_there_has_no_preview() {
    let g = open();
    let mut size = 0i32;
    let mut buf = vec![UNTOUCHED; 4 * 32 * 32];
    for k in [-1, i32::MIN, 100_000] {
        assert_eq!(unsafe { tt_preview_recipe(g, k, 7, 32, buf.as_mut_ptr(), &mut size) }, FAILED, "recipe {k}");
        assert_eq!(written(&buf), 0);
    }
    unsafe { tt_close(g) };
}
