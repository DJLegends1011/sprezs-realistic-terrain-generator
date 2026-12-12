//! Heights and materials along a line of a world: `profile -- settings.json x0 z x1 [step]`
//! (an export's terrain_tool.json or the tuner's state), for looking at transitions.
use terrain_core::{generate_area, Continent, Settings, MATERIAL_NAMES};

fn main() {
    let a: Vec<String> = std::env::args().collect();
    let v: serde_json::Value = serde_json::from_str(&std::fs::read_to_string(&a[1]).unwrap()).unwrap();
    let s: Settings = serde_json::from_value(v.get("settings").cloned().unwrap_or(v)).unwrap();
    let (x0, z, x1): (i32, i32, i32) = (a[2].parse().unwrap(), a[3].parse().unwrap(), a[4].parse().unwrap());
    let step: usize = a.get(5).map_or(8, |s| s.parse().unwrap());
    let c = Continent::build(&s);
    let area = generate_area(&c, &s, x0, z, (x1 - x0) as usize, 1);
    for i in (0..area.w).step_by(step) {
        let k = c.region_at((x0 + i as i32) as f32, z as f32);
        let water = if area.water[i].is_finite() { format!(" water {:.0}", area.water[i]) } else { String::new() };
        println!(
            "x {:5} top {:7.2} {:10} region {}{water}",
            x0 + i as i32,
            area.top[i],
            MATERIAL_NAMES[area.mat[i] as usize],
            c.regions[k].biome.name
        );
    }
}
