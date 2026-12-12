//! Dumps a box of an exported world's blocks as JSON lines, for debugging what the game draws:
//! `cargo run -p mc-export --example dump_blocks -- <world> x0 z0 x1 z1 y0 y1 > out.jsonl`
//! Each line: {"x":..,"z":..,"y0":..,"col":["name[:layers][:snowy]", ...]} from y0 up.

use std::fs;
use std::io::Read;
use std::path::Path;

use flate2::read::ZlibDecoder;
use mc_export::blocks::{bits_for, unpack};
use mc_export::nbt::Tag;

fn read_chunk(region: &Path, cx: i32, cz: i32) -> Option<Tag> {
    let buf = fs::read(region).ok()?;
    let i = (cx.rem_euclid(32) + cz.rem_euclid(32) * 32) as usize;
    let loc = u32::from_be_bytes(buf[i * 4..i * 4 + 4].try_into().unwrap());
    let (off, sectors) = ((loc >> 8) as usize * 4096, loc & 255);
    if sectors == 0 {
        return None;
    }
    let len = u32::from_be_bytes(buf[off..off + 4].try_into().unwrap()) as usize;
    let mut raw = Vec::new();
    ZlibDecoder::new(&buf[off + 5..off + 4 + len]).read_to_end(&mut raw).ok()?;
    Some(Tag::from_bytes(&raw).unwrap().1)
}

fn block(chunk: &Tag, x: i32, y: i32, z: i32) -> String {
    let Some(Tag::List(sections)) = chunk.get("sections") else { return "?".into() };
    let Some(sec) = sections.iter().find(|s| s.get("Y") == Some(&Tag::Byte((y >> 4) as i8))) else {
        return "minecraft:air".into();
    };
    let states = sec.get("block_states").unwrap();
    let Tag::List(palette) = states.get("palette").unwrap() else { panic!() };
    let idx = match states.get("data") {
        Some(Tag::LongArray(d)) => {
            unpack(d, bits_for(palette.len(), 4), 4096)[(((y & 15) * 16 + (z & 15)) * 16 + (x & 15)) as usize]
        }
        _ => 0,
    };
    match &palette[idx as usize] {
        Tag::String(s) => s.clone(),
        entry => {
            // Written by the exporter: {id, properties}; the game wraps plain names in a mixed
            // list as {"": name}.
            let Some(Tag::String(name)) = entry.get("id").or(entry.get("Name")).or(entry.get("")) else {
                return "?".into();
            };
            let props = entry.get("properties").or(entry.get("Properties"));
            let snowy = matches!(props.and_then(|p| p.get("snowy")), Some(Tag::String(v)) if v == "true");
            let name = match props.and_then(|p| p.get("layers")) {
                Some(Tag::String(n)) => format!("{name}:{n}"),
                _ => name.clone(),
            };
            if snowy {
                format!("{name}:snowy")
            } else {
                name
            }
        }
    }
}

fn main() {
    let a: Vec<String> = std::env::args().collect();
    let world = Path::new(&a[1]);
    let n = |i: usize| a[i].parse::<i32>().unwrap();
    let (x0, z0, x1, z1, y0, y1) = (n(2), n(3), n(4), n(5), n(6), n(7));
    let region = world.join("dimensions/minecraft/overworld/region");
    let mut cache: std::collections::HashMap<(i32, i32), Option<Tag>> = Default::default();
    for z in z0..=z1 {
        for x in x0..=x1 {
            let (cx, cz) = (x >> 4, z >> 4);
            let chunk = cache
                .entry((cx, cz))
                .or_insert_with(|| read_chunk(&region.join(format!("r.{}.{}.mca", cx >> 5, cz >> 5)), cx, cz));
            let col: Vec<String> =
                (y0..=y1).map(|y| chunk.as_ref().map_or("?".into(), |c| block(c, x, y, z))).collect();
            println!("{{\"x\":{x},\"z\":{z},\"y0\":{y0},\"col\":{}}}", serde_json::to_string(&col).unwrap());
        }
    }
}
