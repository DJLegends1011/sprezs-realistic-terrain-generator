//! Prints the largest drainage flows on a continent against the river thresholds (debugging
//! continents that come out without rivers): `flowcheck -- settings.json`
use terrain_core::{Continent, Settings};

fn main() {
    let path = std::env::args().nth(1).expect("settings.json");
    let v: serde_json::Value = serde_json::from_str(&std::fs::read_to_string(path).unwrap()).unwrap();
    let s: Settings = serde_json::from_value(v.get("settings").cloned().unwrap_or(v)).unwrap();
    let c = Continent::build(&s);
    let land = c.ocean.iter().filter(|o| !**o).count();
    let mut flows: Vec<(f32, usize)> = c.flow_km2.iter().copied().zip(0..).filter(|(_, i)| !c.ocean[*i]).collect();
    flows.sort_by(|a, b| b.0.total_cmp(&a.0));
    println!(
        "n {} cell {} land cells {} ({:.2} km²), rivers {}",
        c.n,
        c.cell,
        land,
        land as f32 * c.cell * c.cell / 1e6,
        c.river.iter().filter(|r| **r).count()
    );
    for (f, i) in flows.iter().take(8) {
        let k = c.owner[*i] as usize;
        let b = &c.regions[k].biome;
        println!(
            "flow {:.3} km² at cell {} ({}), threshold {:.3} km², precip {:.0} mm",
            f,
            i,
            b.name,
            b.engine.river_area_km2 / b.water.rivers.max(0.05),
            c.precip_mm[*i]
        );
    }
}
