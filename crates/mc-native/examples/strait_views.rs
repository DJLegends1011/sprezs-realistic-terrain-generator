//! Views over the three straits nearest the spawn of the built-in world 50 m apart (seed 1907,
//! ×0.85), as lines for the dev client's `devcustomize.flag` (`DevCustomize`): from beside
//! each and from above.
//!
//!     (echo sea=0.05; cargo run -p mc-native --release --example strait_views) > mod/run/devcustomize.flag
use terrain_core::WorldRules;
use terrain_native::{Gen, WorldDef};

fn main() {
    let rules = WorldRules { ocean_km: 0.05, ..Default::default() };
    let g = Gen::new(WorldDef { rules: Some(rules), ..Default::default() }, 1907, -64, 1088);
    let w = g.world();
    let all = w.within(-12000.0, -12000.0, 12000.0, 12000.0, 100);
    let mut pairs = Vec::new();
    for (k, p) in all.iter().enumerate().take(8) {
        for q in all.iter().skip(k + 1).take(20) {
            if let Some((a, b, sea)) = w.closest_coasts(p.cell, q.cell) {
                if sea < 80.0 {
                    let m = [0.5 * (a[0] + b[0]), 0.5 * (a[1] + b[1])];
                    pairs.push((m[0].hypot(m[1]), p.cell, q.cell, a, b, sea));
                }
            }
        }
    }
    pairs.sort_by(|x, y| x.0.total_cmp(&y.0));
    for (k, (_, pc, qc, a, b, sea)) in pairs.iter().take(3).enumerate() {
        let len = ((b[0] - a[0]).powi(2) + (b[1] - a[1]).powi(2)).sqrt();
        let d = [(b[0] - a[0]) / len, (b[1] - a[1]) / len];
        let m = [0.5 * (a[0] + b[0]), 0.5 * (a[1] + b[1])];
        let n = [-d[1], d[0]];
        let cam = [m[0] + n[0] * 110.0, m[1] + n[1] * 110.0];
        let (dx, dz) = (m[0] - cam[0], m[1] - cam[1]);
        let yaw = (-dx).atan2(dz).to_degrees();
        let pitch = (55.0f32).atan2(110.0).to_degrees();
        eprintln!("strait {k}: {pc:?}-{qc:?} {sea:.0} m at {:.0} {:.0}", m[0], m[1]);
        println!("view=strait{k}_side,{:.1},{},{:.1},{:.1},{:.1}", cam[0], 63 + 55, cam[1], yaw, pitch);
        println!(
            "view=strait{k}_top,{:.1},{},{:.1},{:.1},90",
            m[0],
            63 + 110,
            m[1],
            (-d[0]).atan2(d[1]).to_degrees() + 90.0
        );
    }
}
