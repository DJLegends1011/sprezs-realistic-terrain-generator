//! Plans a tour that photographs every continent type of a world: for each, the nearest
//! continent of it, a vista toward its highest ground and an aerial view of the whole of it.
//!
//!     cargo run -p mc-native --release --example showcase_plan -- <world.json | builtin> <seed> <views out> <names out>
//!
//! The views are `viewpack2.sh` lines (`name tick =x =z @y yaw pitch`, a few hundred ticks
//! apart so the generator and Distant Horizons can fill in); the names file maps each view to
//! the continent's name. `builtin` plans the mod's own continents (the ones a new world gets).

use std::fmt::Write as _;

use terrain_native::{builtin_world_json, Gen, WorldDef};

/// Ticks between a continent's two views, and from one continent to the next.
const SECOND_VIEW: i32 = 700;
const NEXT: i32 = 1400;

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let json = if args[1] == "builtin" {
        builtin_world_json()
    } else {
        std::fs::read_to_string(&args[1]).expect("world.json")
    };
    let def: WorldDef = serde_json::from_str(&json).expect("a world definition");
    let seed: i64 = args[2].parse().expect("seed");
    let g = Gen::new(def, seed, -64, 1088);
    let names = g.names().to_vec();
    let sea = 63.0f32;
    let (mut views, mut map) = (String::new(), String::new());
    let mut t = 200;
    for (k, name) in names.iter().enumerate() {
        // The nearest cell holding this continent type.
        let mut found = None;
        'search: for r in 0i32..40 {
            for j in -r..=r {
                for i in -r..=r {
                    if i.abs().max(j.abs()) != r {
                        continue;
                    }
                    if let Some((b, kk)) = g.built_cell_if(i, j, k) {
                        found = Some((b, kk));
                        break 'search;
                    }
                }
            }
        }
        let Some((b, _)) = found else {
            eprintln!("no {name} within reach");
            continue;
        };
        let c = &b.continent;
        let (n, cell) = (c.n, c.cell);
        let at = |x: f32, z: f32| -> f32 {
            let (gx, gz) = (
                ((x / cell) as i64).clamp(0, n as i64 - 1) as usize,
                ((z / cell) as i64).clamp(0, n as i64 - 1) as usize,
            );
            c.height[gz * n + gx].max(sea)
        };
        // The highest land, and the land's middle.
        let (mut peak, mut px, mut pz) = (f32::MIN, 0.0, 0.0);
        let (mut sx, mut sz, mut land) = (0.0f64, 0.0f64, 0usize);
        for k2 in 0..n * n {
            if c.ocean[k2] {
                continue;
            }
            let (x, z) = (((k2 % n) as f32 + 0.5) * cell, ((k2 / n) as f32 + 0.5) * cell);
            sx += x as f64;
            sz += z as f64;
            land += 1;
            if c.height[k2] > peak {
                (peak, px, pz) = (c.height[k2], x, z);
            }
        }
        if land == 0 {
            continue;
        }
        let (mx, mz) = ((sx / land as f64) as f32, (sz / land as f64) as f32);
        let size = b.size as f32;
        // The vista: back from the peak toward the land's middle (or the river's focus), low.
        let [fx, fz] = c.stats.focus;
        let (mut dx, mut dz) = (fx - px, fz - pz);
        let len = (dx * dx + dz * dz).sqrt();
        if len < 1.0 {
            (dx, dz) = (mx - px, mz - pz);
        }
        let len = (dx * dx + dz * dz).sqrt().max(1.0);
        let d = (0.15 * size).clamp(260.0, 700.0);
        let (cx, cz) = (px + dx / len * d, pz + dz / len * d);
        let ground = at(cx, cz);
        let cam_y = ground + 40.0 + 0.25 * (peak - ground).max(0.0);
        let target_y = ground + 0.6 * (peak - ground).max(0.0);
        let yaw = (-(px - cx)).atan2(pz - cz).to_degrees();
        let pitch = (cam_y - target_y).atan2(d).to_degrees() + 4.0;
        let (wx, wz) = (b.ox as f32 + cx, b.oz as f32 + cz);
        let _ = writeln!(
            views,
            "V{k}a {t} ={} ={} @{} {:.0} {:.0}",
            wx.round(),
            wz.round(),
            cam_y.round(),
            yaw,
            pitch.clamp(-10.0, 40.0)
        );
        // The aerial: from the south of the land's middle, looking north over all of it.
        let back = 0.3 * size;
        let air_y = (peak.max(sea) + 0.05 * size).clamp(240.0, 650.0);
        let air_pitch = (air_y - sea).atan2(back).to_degrees();
        let (ax, az) = (b.ox as f32 + mx, b.oz as f32 + mz + back);
        let _ = writeln!(
            views,
            "V{k}b {} ={} ={} @{} 180 {:.0}",
            t + SECOND_VIEW,
            ax.round(),
            az.round(),
            air_y.round(),
            air_pitch.clamp(20.0, 55.0)
        );
        let _ = writeln!(map, "V{k}a\t{name}\t1\nV{k}b\t{name}\t2");
        t += NEXT;
        eprintln!("{name}: cell found, peak Y {peak:.0}, {size} blocks");
    }
    std::fs::write(&args[3], views).expect("views");
    std::fs::write(&args[4], map).expect("names");
}
