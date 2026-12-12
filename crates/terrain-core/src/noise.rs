//! Deterministic noise and hashing. Everything here is a pure function of its inputs and
//! seed, so any part of the world comes out the same in whatever order it is generated.

/// 2D simplex noise with a seeded permutation table. Output is roughly in [-1, 1].
#[derive(Clone)]
pub struct Simplex {
    perm: [u8; 512],
}

impl Simplex {
    /// The noise of `seed`: its permutation table shuffled from the seed.
    pub fn new(seed: u32) -> Self {
        let mut p = [0u8; 256];
        for (i, v) in p.iter_mut().enumerate() {
            *v = i as u8;
        }
        let mut s = seed as u64 ^ 0x9E37_79B9_7F4A_7C15;
        for i in (1..256).rev() {
            s = splitmix(s);
            p.swap(i, (s % (i as u64 + 1)) as usize);
        }
        let mut perm = [0u8; 512];
        for (i, v) in perm.iter_mut().enumerate() {
            *v = p[i & 255];
        }
        Self { perm }
    }

    /// The noise at (x, y), roughly in [-1, 1]: a single octave, which varies over a distance
    /// of about 1.
    pub fn get(&self, x: f64, y: f64) -> f32 {
        const F2: f64 = 0.366_025_403_784_438_6; // (sqrt(3) - 1) / 2
        const G2: f64 = 0.211_324_865_405_187_1; // (3 - sqrt(3)) / 6
        let s = (x + y) * F2;
        let (i, j) = ((x + s).floor(), (y + s).floor());
        let t = (i + j) * G2;
        let (x0, y0) = (x - (i - t), y - (j - t));
        let (i1, j1) = if x0 > y0 { (1, 0) } else { (0, 1) };
        let (x1, y1) = (x0 - i1 as f64 + G2, y0 - j1 as f64 + G2);
        let (x2, y2) = (x0 - 1.0 + 2.0 * G2, y0 - 1.0 + 2.0 * G2);
        let ii = (i as i64 & 255) as usize;
        let jj = (j as i64 & 255) as usize;
        let p = &self.perm;
        let g0 = p[ii + p[jj] as usize];
        let g1 = p[ii + i1 + p[jj + j1] as usize];
        let g2 = p[ii + 1 + p[jj + 1] as usize];
        (70.0 * (corner(g0, x0, y0) + corner(g1, x1, y1) + corner(g2, x2, y2))) as f32
    }

    /// Fractal sum of octaves, normalised to roughly [-1, 1].
    pub fn fbm(&self, x: f64, y: f64, octaves: u32) -> f32 {
        let (mut sum, mut amp, mut freq, mut norm) = (0.0f32, 1.0f32, 1.0f64, 0.0f32);
        for o in 0..octaves {
            let off = o as f64 * 17.31;
            sum += amp * self.get(x * freq + off, y * freq - off);
            norm += amp;
            amp *= 0.5;
            freq *= 2.03;
        }
        sum / norm
    }

    /// Ridged multifractal in [0, 1]: sharp crests where the base noise crosses zero.
    pub fn ridged(&self, x: f64, y: f64, octaves: u32) -> f32 {
        let (mut sum, mut amp, mut freq, mut norm, mut prev) = (0.0f32, 1.0f32, 1.0f64, 0.0f32, 1.0f32);
        for o in 0..octaves {
            let off = o as f64 * 31.7;
            let mut v = 1.0 - self.get(x * freq + off, y * freq + off).abs();
            v *= v;
            sum += amp * v * prev;
            prev = v;
            norm += amp;
            amp *= 0.5;
            freq *= 2.03;
        }
        sum / norm
    }
}

fn corner(g: u8, x: f64, y: f64) -> f64 {
    const GX: [f64; 8] = [1.0, -1.0, 1.0, -1.0, 1.0, -1.0, 0.0, 0.0];
    const GY: [f64; 8] = [1.0, 1.0, -1.0, -1.0, 0.0, 0.0, 1.0, -1.0];
    let t = 0.5 - x * x - y * y;
    if t <= 0.0 {
        return 0.0;
    }
    let g = (g & 7) as usize;
    let t2 = t * t;
    t2 * t2 * (GX[g] * x + GY[g] * y)
}

/// A step of the SplitMix64 generator: `z` scrambled into a 64-bit value that looks random.
/// Feeding each result back in gives a stream of them.
pub fn splitmix(mut z: u64) -> u64 {
    z = z.wrapping_add(0x9E37_79B9_7F4A_7C15);
    let mut x = z;
    x = (x ^ (x >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
    x = (x ^ (x >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
    x ^ (x >> 31)
}

/// Integer hash of a lattice point.
pub fn hash(x: i32, z: i32, seed: u32) -> u32 {
    let mut h = (x as u32).wrapping_mul(0x27D4_EB2D)
        ^ (z as u32).wrapping_mul(0x1656_67B1).rotate_left(13)
        ^ seed.wrapping_mul(0x9E37_79B9);
    h ^= h >> 15;
    h = h.wrapping_mul(0x85EB_CA6B);
    h ^= h >> 13;
    h = h.wrapping_mul(0xC2B2_AE35);
    h ^ (h >> 16)
}

/// Hash of a lattice point mapped to [0, 1).
pub fn hash01(x: i32, z: i32, seed: u32) -> f32 {
    (hash(x, z, seed) >> 8) as f32 * (1.0 / 16_777_216.0)
}

/// 0 where `x` is at `a` or on the far side of it from `b`, 1 where it is at `b` or beyond,
/// easing smoothly between (a cubic, flat at both ends). `a` may be the larger of the two.
pub fn smoothstep(a: f32, b: f32, x: f32) -> f32 {
    let t = ((x - a) / (b - a)).clamp(0.0, 1.0);
    t * t * (3.0 - 2.0 * t)
}

/// The smaller of a and b, with the corner between them rounded off over a difference of k.
pub fn smooth_min(a: f32, b: f32, k: f32) -> f32 {
    let h = (k - (a - b).abs()).max(0.0) / k;
    a.min(b) - h * h * k * 0.25
}

/// The value `t` of the way from `a` (at 0) to `b` (at 1); `t` outside that carries on past them.
pub fn lerp(a: f32, b: f32, t: f32) -> f32 {
    a + (b - a) * t
}
