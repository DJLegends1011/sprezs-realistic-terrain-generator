//! Side and top views of grown trees, to judge species shapes without a game.
//!
//!     cargo run -p terrain-core --release --example trees -- out.png [species ...] [variants]
//!
//! With no species, every built-in species. Each row is one species: several variants side
//! by side, seen from the south, at six pixels a block (branch blocks drawn at their thickness), bark brown and
//! foliage green, nearer voxels lighter.

use std::fs::File;
use std::io::BufWriter;

use terrain_core::flora::{builtin_species, grow_one, Voxel};

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let out = args.get(1).cloned().unwrap_or_else(|| "trees.png".into());
    let variants: usize = args.last().and_then(|a| a.parse().ok()).unwrap_or(5);
    let wanted: Vec<&String> = args.iter().skip(2).filter(|a| a.parse::<usize>().is_err()).collect();
    let all = builtin_species();
    let species: Vec<_> = all.iter().filter(|s| wanted.is_empty() || wanted.iter().any(|w| **w == s.id)).collect();
    const PX: i32 = 6; // pixels per block
    let (cell_w, cell_h) = (44 * PX, 40 * PX);
    let (w, h) = (cell_w as usize * variants, cell_h as usize * species.len());
    let mut img = vec![0u8; w * h * 4];
    for p in img.chunks_mut(4) {
        p.copy_from_slice(&[176, 204, 228, 255]);
    }
    for (row, sp) in species.iter().enumerate() {
        for v in 0..variants {
            let t = grow_one(sp, 1.0, v as u64 + 1);
            println!("{} #{v}: {} voxels, {} high, reach {}", sp.id, t.voxels.len(), t.height, t.reach);
            // Draw far to near (south is +z, toward the viewer).
            let mut vox = t.voxels.clone();
            vox.sort_by_key(|(p, _)| p[2]);
            let (ox, oy) = (v as i32 * cell_w + cell_w / 2, (row as i32 + 1) * cell_h - 3 * PX);
            for (p, kind) in vox {
                let near = ((p[2] as f32 + 12.0) / 24.0).clamp(0.0, 1.0);
                let (x0, y0) = (ox + p[0] as i32 * PX, oy - (p[1] as i32 + 1) * PX);
                let mut fill = |xa: i32, ya: i32, xb: i32, yb: i32, col: [f32; 3]| {
                    for yy in ya..yb {
                        for xx in xa..xb {
                            if xx >= 0 && yy >= 0 && (xx as usize) < w && (yy as usize) < h {
                                let i = (yy as usize * w + xx as usize) * 4;
                                img[i..i + 3].copy_from_slice(&[col[0] as u8, col[1] as u8, col[2] as u8]);
                            }
                        }
                    }
                };
                match kind {
                    Voxel::Leaves { .. } => {
                        fill(x0, y0, x0 + PX, y0 + PX, [60.0 + 50.0 * near, 110.0 + 60.0 * near, 50.0 + 30.0 * near])
                    }
                    Voxel::Log => fill(x0, y0, x0 + PX, y0 + PX, [95.0, 70.0, 50.0]),
                    Voxel::Cactus { .. } => fill(
                        x0 + PX / 8,
                        y0,
                        x0 + PX - PX / 8,
                        y0 + PX,
                        [70.0 + 30.0 * near, 115.0 + 30.0 * near, 65.0],
                    ),
                    Voxel::Wood { thickness, conn, .. } => {
                        // The branch block's core and its arms in the plane of the view.
                        let col = [110.0 + 30.0 * near, 80.0 + 20.0 * near, 55.0];
                        let c = (thickness as i32 * PX / 16).max(1);
                        let (cx, cy) = (x0 + (PX - c) / 2, y0 + (PX - c) / 2);
                        fill(cx, cy, cx + c, cy + c, col);
                        if conn & 2 != 0 {
                            fill(cx + c, cy, x0 + PX, cy + c, col);
                        }
                        if conn & 8 != 0 {
                            fill(x0, cy, cx, cy + c, col);
                        }
                        if conn & 16 != 0 {
                            fill(cx, y0, cx + c, cy, col);
                        }
                        if conn & 32 != 0 {
                            fill(cx, cy + c, cx + c, y0 + PX, col);
                        }
                    }
                }
            }
            // Ground line.
            for xx in (v as i32 * cell_w)..((v as i32 + 1) * cell_w) {
                for yy in oy..(oy + 2) {
                    let i = (yy as usize * w + xx as usize) * 4;
                    img[i..i + 3].copy_from_slice(&[90, 120, 60]);
                }
            }
        }
    }
    let mut enc = png::Encoder::new(BufWriter::new(File::create(&out).unwrap()), w as u32, h as u32);
    enc.set_color(png::ColorType::Rgba);
    enc.set_depth(png::BitDepth::Eight);
    enc.write_header().unwrap().write_image_data(&img).unwrap();
}
