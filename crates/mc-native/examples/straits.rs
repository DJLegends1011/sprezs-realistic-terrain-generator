//! How wide the straits are in the game's blocks where the layout puts continents 50 m apart
//! coast to coast: for pairs near the spawn (none with a lagoon or formations), the narrowest
//! water between the two continents' land, against the distance between their land masks'
//! nearest edge cells (what `spacing::COAST_REACH` is fitted to).
//!
//!     cargo run -p mc-native --release --example straits -- [scale] [half span] [pairs]
//!
//! Prints a line `DATA scale cells edge-centres narrowest layout` a pair (blocks; cells is the
//! two masks' cells added).

use terrain_core::spacing::{offshore_reach, Footprint};
use terrain_core::WorldRules;
use terrain_native::{Gen, WorldDef};

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let scale: f32 = args.get(1).and_then(|a| a.parse().ok()).unwrap_or(0.25);
    let span: f32 = args.get(2).and_then(|a| a.parse().ok()).unwrap_or(12000.0);
    let count: usize = args.get(3).and_then(|a| a.parse().ok()).unwrap_or(16);
    let rules = WorldRules { continent_scale: scale, ocean_km: 0.05, ..Default::default() };
    let g = Gen::new(WorldDef { rules: Some(rules), ..Default::default() }, 1907, -64, 1088);
    let w = g.world();
    let all = w.within(-span, -span, span, span, 400);
    let mut pairs = Vec::new();
    for (k, p) in all.iter().enumerate().take(16) {
        for q in all.iter().skip(k + 1).take(40) {
            if let Some((a, b, sea)) = w.closest_coasts(p.cell, q.cell) {
                let (fp, fq) =
                    (Footprint::new(&w.settings(p), 50.0).unwrap(), Footprint::new(&w.settings(q), 50.0).unwrap());
                let extra = offshore_reach(&w.settings(p)) + offshore_reach(&w.settings(q));
                if sea < 100.0 && extra == 0.0 {
                    pairs.push((p.cell, q.cell, a, b, sea, fp.cell + fq.cell));
                }
            }
        }
    }
    for (pc, qc, a, b, sea, cells) in pairs.iter().take(count) {
        let mid = [0.5 * (a[0] + b[0]), 0.5 * (a[1] + b[1])];
        let r = 96;
        let (x0, z0) = (mid[0] as i32 - r, mid[1] as i32 - r);
        let n = (2 * r) as usize;
        let tag_p = format!("cell {}, {}", pc[0], pc[1]);
        let tag_q = format!("cell {}, {}", qc[0], qc[1]);
        let (mut pa, mut qa) = (Vec::new(), Vec::new());
        for i in 0..n * n {
            let (x, z) = (x0 + (i % n) as i32, z0 + (i / n) as i32);
            if g.ground(x, z).1.is_some() {
                continue;
            }
            let d = g.describe(x, z);
            if d.contains(&tag_p) {
                pa.push((x, z));
            } else if d.contains(&tag_q) {
                qa.push((x, z));
            }
        }
        let mut best = f32::MAX;
        for &(x, z) in &pa {
            for &(u, v) in &qa {
                best = best.min((((x - u) * (x - u) + (z - v) * (z - v)) as f32).sqrt() - 1.0);
            }
        }
        if best > 1e6 {
            continue;
        }
        let centres = ((b[0] - a[0]).powi(2) + (b[1] - a[1]).powi(2)).sqrt();
        println!("DATA {scale} {cells:.1} {centres:.1} {best:.1} {sea:.1}");
    }
}
