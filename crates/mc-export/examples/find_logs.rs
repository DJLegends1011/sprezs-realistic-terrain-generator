//! Prints where fallen logs lie and dead trees stand near a point of a one-biome island (for looking at them in game):
//! `TT_BIOME=white_mountains cargo run -p mc-export --example find_logs -- x z`
use terrain_core::{builtin, flora, generate_area, Continent, Settings};

fn main() {
    let a: Vec<String> = std::env::args().collect();
    let (x, z): (i32, i32) = (a[1].parse().unwrap(), a[2].parse().unwrap());
    let id = std::env::var("TT_BIOME").unwrap_or("white_mountains".into());
    let mut s = Settings { palette: vec![builtin(&id).expect("biome")], ..Settings::default() };
    s.continent.size_blocks = 2048.0;
    s.continent.cell_blocks = 16.0;
    let c = Continent::build(&s);
    let mut area = generate_area(&c, &s, x - 64, z - 64, 128, 128);
    let trees = flora::plant(&c, &s, &area);
    let logs = flora::deadwood(&c, &s, &mut area, &trees);
    println!("{} trees, {} logs", trees.len(), logs.len());
    for t in trees.iter().filter(|t| std::env::var("TT_TREES").is_ok() && t.wood != "pale_oak") {
        let base =
            t.model.voxels.iter().find(|(p, _)| *p == [0, 0, 0]).map(|(_, v)| format!("{v:?}")).unwrap_or_default();
        let top = area.top[(t.z - area.z0) as usize * area.w + (t.x - area.x0) as usize];
        println!("tree at {} {} {} ground {:.3} {} base {}", t.x, t.y, t.z, top, t.wood, base);
    }
    for t in trees.iter().filter(|t| t.wood == "pale_oak") {
        println!("snag at {} {} {} height {} voxels {}", t.x, t.y, t.z, t.model.height, t.model.voxels.len());
    }
    for l in &logs {
        let top = area.top[(l.z - area.z0) as usize * area.w + (l.x - area.x0) as usize];
        println!(
            "log at {} {:.2} {} length {} along {} half {} moss {:07b} mushrooms {:07b} seedlings {:07b} {}",
            l.x,
            top,
            l.z,
            l.len,
            if l.along_z { "z" } else { "x" },
            l.half,
            l.moss,
            l.mushrooms,
            l.seedlings,
            l.wood
        );
    }
}
