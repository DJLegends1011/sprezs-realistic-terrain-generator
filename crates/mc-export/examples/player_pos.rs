//! Prints where the players of a saved world are: `player_pos -- <world>`
use std::io::Read;

use flate2::read::GzDecoder;
use mc_export::nbt::Tag;

fn read(path: &std::path::Path) -> Option<Tag> {
    let mut raw = Vec::new();
    GzDecoder::new(std::fs::File::open(path).ok()?).read_to_end(&mut raw).ok()?;
    Some(Tag::from_bytes(&raw).ok()?.1)
}

fn show(what: &str, t: &Tag) {
    let pos = match t.get("Pos") {
        Some(Tag::List(p)) => p
            .iter()
            .map(|v| if let Tag::Double(d) = v { format!("{d:.2}") } else { "?".into() })
            .collect::<Vec<_>>()
            .join(" "),
        _ => "?".into(),
    };
    let rot = match t.get("Rotation") {
        Some(Tag::List(p)) => p
            .iter()
            .map(|v| if let Tag::Float(d) = v { format!("{d:.1}") } else { "?".into() })
            .collect::<Vec<_>>()
            .join(" "),
        _ => "?".into(),
    };
    println!("{what}: pos {pos} rot {rot}");
}

fn main() {
    let world = std::path::PathBuf::from(std::env::args().nth(1).expect("world"));
    if let Some(level) = read(&world.join("level.dat")) {
        if let Some(p) = level.get("Data").and_then(|d| d.get("Player")) {
            show("level.dat player", p);
        }
    }
    for dir in ["players/data", "playerdata", "players"] {
        if let Ok(entries) = std::fs::read_dir(world.join(dir)) {
            for e in entries.flatten() {
                if e.path().extension().is_some_and(|x| x == "dat") {
                    if let Some(t) = read(&e.path()) {
                        show(&e.file_name().to_string_lossy(), &t);
                    }
                }
            }
        }
    }
}
