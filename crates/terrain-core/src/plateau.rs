//! Plateau country: high, flat-lying ground that its rivers have cut into gorges. The land is
//! the simulated terrain lifted by the plateau's height everywhere but along its rivers, which
//! run on the floors of gorges cut down to them: sheer walls, stepped by ledges where the rock
//! is bedded, over a skirt of talus, their line bitten back here and there into rounded
//! amphitheatres. A gorge's head is an amphitheatre of its own, the walls turning around the
//! river's source. Pillars stand off the walls where they have been worn apart, and the
//! plateau ends at the sea in cliffs, or, if it doesn't, in a long slope.

use crate::canyon::Part;
use crate::noise::{hash01, lerp, smoothstep, Simplex};
use crate::params::PlateauRules;

/// The walls' layout for a plateau `h` blocks high: the talus's height and width, how many
/// cliffs step up to the top, each one's height, and the width of a cliff face and a ledge.
struct Walls {
    th: f32,
    tw: f32,
    steps: i32,
    step: f32,
    face: f32,
    ledge: f32,
}

impl Walls {
    fn new(pr: &PlateauRules, h: f32) -> Self {
        let th = pr.talus.clamp(0.0, 0.9) * h;
        let steps = pr.ledges.round().clamp(0.0, 8.0) as i32 + 1;
        let step = (h - th) / steps as f32;
        Self {
            th,
            tw: 1.5 * th,
            steps,
            step,
            face: (0.15 * step).max(1.0),
            ledge: if steps > 1 { (0.1 * h).clamp(3.0, 24.0) } else { 0.0 },
        }
    }

    /// From the foot of the talus to the top.
    fn width(&self) -> f32 {
        self.tw + self.steps as f32 * self.face + (self.steps - 1) as f32 * self.ledge
    }

    /// The rise `e` blocks beyond the gorge floor's edge, and which part of the walls it is.
    fn profile(&self, h: f32, e: f32) -> (f32, Part) {
        if e <= 0.0 {
            return (0.0, Part::Floor);
        }
        if e < self.tw {
            // Talus, concave at its foot.
            return (self.th * (e / self.tw).powf(1.4), Part::Talus);
        }
        let e = e - self.tw;
        let pitch = self.face + self.ledge;
        let i = (e / pitch).floor() as i32;
        if i >= self.steps {
            return (h, Part::Floor);
        }
        let f = e - i as f32 * pitch;
        let base = self.th + self.step * i as f32;
        if f < self.face {
            (base + self.step * f / self.face, Part::Rock)
        } else if i == self.steps - 1 {
            (h, Part::Floor)
        } else {
            (base + self.step, Part::Talus) // a ledge
        }
    }
}

/// Size of the amphitheatres (blocks).
fn bay_size(pr: &PlateauRules, h: f32, mpb: f32) -> f32 {
    (0.7 * h + 0.5 * pr.floor_m / mpb).max(10.0)
}

/// How far from a river's centre line a plateau's gorge can reach, in blocks: the widest
/// floor, its amphitheatres, the walls and room for pillars.
pub(crate) fn reach(pr: &PlateauRules, mpb: f32) -> f32 {
    let h = pr.height_m / mpb;
    0.5 * pr.floor_m / mpb
        + 16.0
        + 1.6 * pr.amphitheatres * bay_size(pr, h, mpb)
        + 0.15 * h.min(40.0)
        + Walls::new(pr, h).width()
        + 8.0
}

/// The plateau at block (x, z): how far it rises above its rivers' level (the simulated
/// ground) and which part of a gorge this is. `river` is the nearest river within reach: the
/// distance from its centre line and its width (blocks); `coast` the distance inland from the
/// coast (blocks, negative at sea); `lake` the distance from the nearest lake cell's centre,
/// `cell` the cells' size (blocks).
#[allow(clippy::too_many_arguments)]
pub(crate) fn at(
    pr: &PlateauRules,
    mpb: f32,
    noise: &Simplex,
    seed: u32,
    x: f32,
    z: f32,
    river: Option<(f32, f32)>,
    coast: f32,
    lake: f32,
    cell: f32,
) -> (f32, Part) {
    let h = pr.height_m / mpb;
    if h <= 0.0 {
        return (0.0, Part::Floor);
    }
    let w = Walls::new(pr, h);
    let width = w.width();
    let (xd, zd) = (x as f64, z as f64);
    // Amphitheatres: the walls' foot pushed back in rounded bays, the walls ribbed by gullies;
    // and nowhere ruler-straight.
    let bay = bay_size(pr, h, mpb) as f64;
    let bays = pr.amphitheatres
        * 1.6
        * bay as f32
        * smoothstep(0.0, 0.55, noise.fbm(xd / (1.3 * bay) + 17.0, zd / (1.3 * bay) - 41.0, 2));
    let rib = pr.amphitheatres * (0.05 * h).min(5.0) * noise.fbm(xd / 6.0 - 3.0, zd / 6.0 + 9.0, 2);
    let wander = 0.15 * h.min(40.0) * noise.fbm(xd / 40.0 + 70.0, zd / 40.0, 2);
    let off = bays + rib + wander;
    // Beyond the gorge floor's edge: big rivers' floors full width, small streams' narrower.
    let e_river = river.map_or(f32::INFINITY, |(d, wr)| {
        d - (0.5 * wr + 1.5 + 0.5 * pr.floor_m / mpb * (0.3 + 0.7 * smoothstep(1.0, 12.0, wr))) - off
    });
    // The coast as another floor's edge, its walls drawn out into a slope where the plateau
    // doesn't end in cliffs.
    let e_coast = (coast - 4.0 / mpb - off) * (0.04 + 0.96 * pr.coast.clamp(0.0, 1.0));
    // Lakes lie in basins with walls of their own, a little way back from their shores.
    let e_lake = lake - (0.5 * cell + 6.0) - off;
    let mut e = e_river.min(e_coast).min(e_lake);

    // Pillars: rock left standing off the walls as they were worn back, each in a pit of its
    // own opening into the gorge.
    let g = (0.6 * h).clamp(10.0, 48.0);
    if pr.pillars > 0.0 && e < width + 6.0 && e > -1.5 * g {
        let (ci, cj) = ((x / g).floor() as i32, (z / g).floor() as i32);
        let mut best: Option<(f32, f32, f32)> = None;
        for j in cj - 1..=cj + 1 {
            for i in ci - 1..=ci + 1 {
                let u = |k: i32| hash01(i * 7 + k, j * 13 - k, seed ^ 0x9111);
                if u(0) >= pr.pillars {
                    continue;
                }
                let (px, pz) = ((i as f32 + 0.15 + 0.7 * u(1)) * g, (j as f32 + 0.15 + 0.7 * u(2)) * g);
                let r = g * (0.1 + 0.12 * u(3));
                let d = ((x - px).powi(2) + (z - pz).powi(2)).sqrt() - r;
                if best.is_none_or(|b| d < b.0) {
                    best = Some((d, r, u(4)));
                }
            }
        }
        if let Some((d, r, tall)) = best {
            let near = 1.0 - smoothstep(0.5 * width, width + 6.0, e);
            let clear_of_river = river.is_none_or(|(rd, wr)| rd > 0.5 * wr + 3.0);
            if d < 0.0 && near > 0.5 && clear_of_river {
                let top = h * (0.72 + 0.28 * tall) - 2.0 * (1.0 + d / r).max(0.0);
                return (top, Part::Rock);
            }
            if near > 0.0 {
                e = e.min(lerp(e, d - (0.6 * r + 3.0), near));
            }
        }
    }
    w.profile(h, e)
}
