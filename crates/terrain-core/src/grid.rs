//! Square-grid algorithms used by the continent pass: depression filling, flow routing,
//! implicit diffusion, blurs, distance transforms and interpolation.

use std::cmp::Ordering;
use std::collections::{BinaryHeap, VecDeque};

const SQRT2: f32 = std::f32::consts::SQRT_2;

/// The 8 neighbours with their distance in cells.
pub const D8: [(i32, i32, f32); 8] = [
    (1, 0, 1.0),
    (-1, 0, 1.0),
    (0, 1, 1.0),
    (0, -1, 1.0),
    (1, 1, SQRT2),
    (-1, 1, SQRT2),
    (1, -1, SQRT2),
    (-1, -1, SQRT2),
];

#[derive(PartialEq)]
struct Item {
    h: f32,
    i: u32,
}
impl Eq for Item {}
impl Ord for Item {
    // Reversed so BinaryHeap pops the lowest height first; ties break on index for determinism.
    fn cmp(&self, o: &Self) -> Ordering {
        o.h.total_cmp(&self.h).then_with(|| o.i.cmp(&self.i))
    }
}
impl PartialOrd for Item {
    fn partial_cmp(&self, o: &Self) -> Option<Ordering> {
        Some(self.cmp(o))
    }
}

/// What [`priority_flood`] makes of a height field: the filled heights, and its cells in the
/// order the flood reached them.
pub struct Flood {
    /// Heights with every depression raised to its spill level (plus `eps` per step).
    pub filled: Vec<f32>,
    /// Cells from the outlets upward. A cell's downhill receiver always comes before it.
    pub order: Vec<u32>,
}

/// Priority-flood (Barnes et al. 2014). With `eps > 0` every non-outlet cell ends up with a
/// strictly lower neighbour, so flow can be routed across lakes and flats.
pub fn priority_flood(h: &[f32], n: usize, outlet: &[bool], eps: f32) -> Flood {
    let len = n * n;
    let mut filled = vec![0.0f32; len];
    let mut seen = vec![false; len];
    let mut order = Vec::with_capacity(len);
    let mut heap = BinaryHeap::with_capacity(len / 4);
    for i in 0..len {
        if outlet[i] {
            seen[i] = true;
            filled[i] = h[i];
            heap.push(Item { h: h[i], i: i as u32 });
        }
    }
    while let Some(Item { i, .. }) = heap.pop() {
        let c = i as usize;
        order.push(i);
        let (cx, cz) = ((c % n) as i32, (c / n) as i32);
        for &(dx, dz, _) in &D8 {
            let (x, z) = (cx + dx, cz + dz);
            if x < 0 || z < 0 || x >= n as i32 || z >= n as i32 {
                continue;
            }
            let j = z as usize * n + x as usize;
            if seen[j] {
                continue;
            }
            seen[j] = true;
            let f = filled[c] + eps;
            filled[j] = if h[j] < f { f } else { h[j] };
            heap.push(Item { h: filled[j], i: j as u32 });
        }
    }
    Flood { filled, order }
}

/// Steepest-descent (D8) receiver of every cell and the distance to it, in cells.
/// Outlets, and any cell without a lower neighbour, receive themselves.
pub fn receivers(h: &[f32], n: usize, outlet: &[bool]) -> (Vec<u32>, Vec<f32>) {
    receivers_impl(h, n, outlet, None)
}

/// Like [`receivers`], but each slope is scaled by a hashed factor in [0.75, 1.25]. On
/// planar slopes plain D8 sends every cell the same way and carves long parallel valleys
/// along the grid axes; the jitter breaks those ties while still only flowing downhill.
pub fn receivers_jittered(h: &[f32], n: usize, outlet: &[bool], seed: u32) -> (Vec<u32>, Vec<f32>) {
    receivers_impl(h, n, outlet, Some(seed))
}

fn receivers_impl(h: &[f32], n: usize, outlet: &[bool], jitter: Option<u32>) -> (Vec<u32>, Vec<f32>) {
    let len = n * n;
    let mut recv = vec![0u32; len];
    let mut dist = vec![1.0f32; len];
    for c in 0..len {
        recv[c] = c as u32;
        if outlet[c] {
            continue;
        }
        let (cx, cz) = ((c % n) as i32, (c / n) as i32);
        let mut best = 0.0f32;
        for (k, &(dx, dz, d)) in D8.iter().enumerate() {
            let (x, z) = (cx + dx, cz + dz);
            if x < 0 || z < 0 || x >= n as i32 || z >= n as i32 {
                continue;
            }
            let j = z as usize * n + x as usize;
            let mut s = (h[c] - h[j]) / d;
            if let Some(seed) = jitter {
                s *= 0.75 + 0.5 * crate::noise::hash01(c as i32, k as i32, seed);
            }
            if s > best {
                best = s;
                recv[c] = j as u32;
                dist[c] = d;
            }
        }
    }
    (recv, dist)
}

/// Implicit linear diffusion, one tridiagonal solve along every row and then every column.
/// Unconditionally stable, so `alpha = D * dt / dx^2` can be large. `alpha` is per cell (the
/// coefficient between two cells is their mean). Fixed cells don't move.
pub fn diffuse_implicit(h: &mut [f32], n: usize, fixed: &[bool], alpha: &[f32]) {
    let mut cp = vec![0.0f32; n];
    let mut dp = vec![0.0f32; n];
    let mut line = vec![0.0f32; n];
    for pass in 0..2 {
        for l in 0..n {
            let idx = |k: usize| if pass == 0 { l * n + k } else { k * n + l };
            for (k, v) in line.iter_mut().enumerate() {
                *v = h[idx(k)];
            }
            // Thomas algorithm. Ends are zero-flux; fixed cells are identity rows.
            for k in 0..n {
                let (a, c, b) = if fixed[idx(k)] {
                    (0.0, 0.0, 1.0)
                } else {
                    let ak = alpha[idx(k)];
                    let a = if k > 0 { -0.5 * (ak + alpha[idx(k - 1)]) } else { 0.0 };
                    let c = if k + 1 < n { -0.5 * (ak + alpha[idx(k + 1)]) } else { 0.0 };
                    (a, c, 1.0 - a - c)
                };
                if k == 0 {
                    cp[0] = c / b;
                    dp[0] = line[0] / b;
                } else {
                    let m = b - a * cp[k - 1];
                    cp[k] = c / m;
                    dp[k] = (line[k] - a * dp[k - 1]) / m;
                }
            }
            line[n - 1] = dp[n - 1];
            for k in (0..n - 1).rev() {
                line[k] = dp[k] - cp[k] * line[k + 1];
            }
            for (k, v) in line.iter().enumerate() {
                h[idx(k)] = *v;
            }
        }
    }
}

/// Two passes of a separable box blur with clamped edges (close to a Gaussian).
pub fn box_blur(src: &[f32], n: usize, r: usize) -> Vec<f32> {
    if r == 0 {
        return src.to_vec();
    }
    let w = (2 * r + 1) as f32;
    let clamp = |v: i64| v.clamp(0, n as i64 - 1) as usize;
    let mut a = src.to_vec();
    let mut tmp = vec![0.0f32; n * n];
    for _ in 0..2 {
        for z in 0..n {
            let row = z * n;
            let mut sum: f32 = (-(r as i64)..=r as i64).map(|x| a[row + clamp(x)]).sum();
            for x in 0..n {
                tmp[row + x] = sum / w;
                sum += a[row + clamp(x as i64 + r as i64 + 1)] - a[row + clamp(x as i64 - r as i64)];
            }
        }
        for x in 0..n {
            let mut sum: f32 = (-(r as i64)..=r as i64).map(|z| tmp[clamp(z) * n + x]).sum();
            for z in 0..n {
                a[z * n + x] = sum / w;
                sum += tmp[clamp(z as i64 + r as i64 + 1) * n + x] - tmp[clamp(z as i64 - r as i64) * n + x];
            }
        }
    }
    a
}

/// Separable running maximum over a (2r+1)² window, clamped at the edges. Each line uses
/// the van Herk / Gil-Werman scheme (block prefix and suffix maxima), so the cost doesn't
/// grow with r: large radii on big grids stay fast.
pub fn max_filter(src: &[f32], n: usize, r: usize) -> Vec<f32> {
    let w = 2 * r + 1;
    let len = n + 2 * r;
    // Lines are padded with r cells of -inf each side, so every window is exactly w long and
    // the clamped edge windows come out the same as unpadded ones.
    let mut buf = vec![f32::MIN; len];
    let mut pre = vec![0.0f32; len];
    let mut suf = vec![0.0f32; len];
    let mut line_max = |line: &mut dyn FnMut(usize) -> f32, out: &mut dyn FnMut(usize, f32)| {
        for k in 0..n {
            buf[r + k] = line(k);
        }
        for j in 0..len {
            pre[j] = if j % w == 0 { buf[j] } else { pre[j - 1].max(buf[j]) };
        }
        for j in (0..len).rev() {
            suf[j] = if (j + 1) % w == 0 || j == len - 1 { buf[j] } else { suf[j + 1].max(buf[j]) };
        }
        for k in 0..n {
            out(k, suf[k].max(pre[k + 2 * r]));
        }
    };
    let mut tmp = vec![0.0f32; n * n];
    for l in 0..n {
        line_max(&mut |k| src[l * n + k], &mut |k, v| tmp[l * n + k] = v);
    }
    let mut out = vec![0.0f32; n * n];
    for l in 0..n {
        line_max(&mut |k| tmp[k * n + l], &mut |k, v| out[k * n + l] = v);
    }
    out
}

#[cfg(test)]
mod max_filter_tests {
    use super::max_filter;

    #[test]
    fn matches_brute_force() {
        let n = 23;
        let src: Vec<f32> = (0..n * n).map(|i| ((i * 7919) % 101) as f32 - 50.0).collect();
        for r in [0, 1, 2, 5, 11, 30] {
            let fast = max_filter(&src, n, r);
            for z in 0..n {
                for x in 0..n {
                    let mut m = f32::MIN;
                    for zz in z.saturating_sub(r)..=(z + r).min(n - 1) {
                        for xx in x.saturating_sub(r)..=(x + r).min(n - 1) {
                            m = m.max(src[zz * n + xx]);
                        }
                    }
                    assert_eq!(fast[z * n + x], m, "r {r} at {x},{z}");
                }
            }
        }
    }
}

/// Approximate Euclidean distance (in cells) from every `source` cell, by label-correcting
/// search over the 8 neighbours.
pub fn distance_from(source: &[bool], n: usize) -> Vec<f32> {
    let mut dist = vec![f32::INFINITY; n * n];
    let mut q = VecDeque::new();
    for (i, &s) in source.iter().enumerate() {
        if s {
            dist[i] = 0.0;
            q.push_back(i);
        }
    }
    while let Some(c) = q.pop_front() {
        let (cx, cz) = ((c % n) as i32, (c / n) as i32);
        for &(dx, dz, d) in &D8 {
            let (x, z) = (cx + dx, cz + dz);
            if x < 0 || z < 0 || x >= n as i32 || z >= n as i32 {
                continue;
            }
            let j = z as usize * n + x as usize;
            if dist[c] + d < dist[j] - 1e-4 {
                dist[j] = dist[c] + d;
                q.push_back(j);
            }
        }
    }
    dist
}

#[inline]
fn at(g: &[f32], n: usize, x: i64, z: i64) -> f32 {
    let x = x.clamp(0, n as i64 - 1) as usize;
    let z = z.clamp(0, n as i64 - 1) as usize;
    g[z * n + x]
}

/// Bilinear sample at fractional cell coordinates (cell centres sit on integers).
pub fn bilinear(g: &[f32], n: usize, x: f32, z: f32) -> f32 {
    let (xf, zf) = (x.floor(), z.floor());
    let (tx, tz) = (x - xf, z - zf);
    let (xi, zi) = (xf as i64, zf as i64);
    let a = at(g, n, xi, zi) * (1.0 - tx) + at(g, n, xi + 1, zi) * tx;
    let b = at(g, n, xi, zi + 1) * (1.0 - tx) + at(g, n, xi + 1, zi + 1) * tx;
    a * (1.0 - tz) + b * tz
}

#[inline]
fn catmull(p0: f32, p1: f32, p2: f32, p3: f32, t: f32) -> f32 {
    p1 + 0.5 * t * (p2 - p0 + t * (2.0 * p0 - 5.0 * p1 + 4.0 * p2 - p3 + t * (3.0 * (p1 - p2) + p3 - p0)))
}

/// Catmull-Rom bicubic sample. Smooth across cell borders, unlike bilinear.
pub fn bicubic(g: &[f32], n: usize, x: f32, z: f32) -> f32 {
    let (xf, zf) = (x.floor(), z.floor());
    let (tx, tz) = (x - xf, z - zf);
    let (xi, zi) = (xf as i64, zf as i64);
    let mut col = [0.0f32; 4];
    for (k, c) in col.iter_mut().enumerate() {
        let zz = zi - 1 + k as i64;
        *c = catmull(at(g, n, xi - 1, zz), at(g, n, xi, zz), at(g, n, xi + 1, zz), at(g, n, xi + 2, zz), tx);
    }
    catmull(col[0], col[1], col[2], col[3], tz)
}
