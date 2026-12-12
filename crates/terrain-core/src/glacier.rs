//! Glaciers: ice gathers where it is cold enough for more snow to fall than melts, and flows
//! down the valleys, along the drainage, until melt takes it. A simple mass balance on the
//! continent's grid: each cell above the equilibrium line (half a degree warmer than the
//! snowline, as the biome's climate puts it, cooling with height) adds ice in proportion to
//! how much colder it is, each cell below takes some away; what is left flows on to the cell
//! downhill. Thickness grows with the ice that flows through (a big valley glacier a few dozen
//! blocks), and the surface spreads across its valley to a smooth level. Where little ice
//! flows there is none: the snowfields on the heights are the snowline's snow. A glacier that
//! reaches the sea ends in an ice cliff standing out of it.

/// How far the equilibrium line (where a glacier gathers as much as melts) lies above the
/// snowline's temperature, °C.
pub(crate) const ELA_ABOVE_SNOWLINE_C: f32 = 0.5;

/// The ice surface on each cell of the continent (NaN where there is none), for biomes with
/// glaciers. `order` is the cells from low to high (the drainage's), `recv` where each drains;
/// `cell` is the cells' size in blocks.
#[allow(clippy::too_many_arguments)]
pub(crate) fn glaciers(
    height: &[f32],
    ocean: &[bool],
    recv: &[u32],
    order: &[u32],
    n: usize,
    cell: f32,
    sea: f32,
    mpb: f32,
    climate: &dyn Fn(usize) -> (f32, f32, f32, f32),
) -> Vec<f32> {
    let len = n * n;
    let _ = cell;
    let mut surface = vec![f32::NAN; len];
    // Each cell's balance: (sea-level temperature, lapse °C/km, snowline °C, amount).
    let balance: Vec<f32> = (0..len)
        .map(|c| {
            let (t0, lapse, snowline, amount) = climate(c);
            if ocean[c] || amount <= 0.0 {
                return 0.0;
            }
            let t = t0 - lapse * (height[c] - sea) * mpb / 1000.0;
            // Below the line ice melts faster than it gathers above it.
            let d = snowline + ELA_ABOVE_SNOWLINE_C - t;
            amount * if d < 0.0 { (2.0 * d).max(-12.0) } else { d.min(4.0) }
        })
        .collect();
    if balance.iter().all(|b| *b <= 0.0) {
        return surface;
    }
    // Flux: the ice reaching each cell, high to low.
    let mut flux = vec![0.0f32; len];
    let mut tide = vec![0.0f32; len];
    for &c in order.iter().rev() {
        let c = c as usize;
        if ocean[c] {
            continue;
        }
        flux[c] = (flux[c] + balance[c]).max(0.0);
        let r = recv[c] as usize;
        if r != c && flux[c] > 0.0 {
            if ocean[r] {
                tide[r] = tide[r].max(flux[c]);
            } else {
                flux[r] += flux[c];
            }
        }
    }
    // Thickness from the flux; too little flux makes no glacier.
    let thick = |f: f32| 3.2 * f.powf(0.45) / mpb;
    for c in 0..len {
        if ocean[c] {
            if tide[c] > 0.0 {
                // A tidewater front: an ice cliff out of the sea.
                surface[c] = sea + (0.45 * thick(tide[c])).clamp(4.0 / mpb, 40.0 / mpb);
            }
            continue;
        }
        let h = if flux[c] > 0.0 { thick(flux[c]) } else { 0.0 };
        if h >= 4.0 / mpb {
            surface[c] = height[c] + h;
        }
    }
    // Across the valley: the ice spreads sideways over ground below its surface, as a valley
    // glacier fills its trough. Its surface falls with distance, the faster the thinner the
    // ice: a big glacier spreads across its valley floor (and out in a lobe where it leaves
    // the mountains), a thin snowfield hardly at all.
    let nb8 = |c: usize| {
        let (x, z) = ((c % n) as i64, (c / n) as i64);
        [
            (-1, 0, 1.0),
            (1, 0, 1.0),
            (0, -1, 1.0),
            (0, 1, 1.0),
            (-1, -1, 1.414),
            (1, -1, 1.414),
            (-1, 1, 1.414),
            (1, 1, 1.414),
        ]
        .into_iter()
        .filter_map(move |(dx, dz, d)| {
            let (nx, nz) = (x + dx, z + dz);
            (nx >= 0 && nz >= 0 && nx < n as i64 && nz < n as i64).then(|| (nz as usize * n + nx as usize, d as f32))
        })
    };
    let nb = |c: usize| nb8(c).map(|(j, _)| j);
    for _ in 0..8 {
        let prev = surface.clone();
        for c in 0..len {
            let s = prev[c];
            if !s.is_finite() || ocean[c] {
                continue;
            }
            let t = (s - height[c]) * mpb;
            let fall = (2.0 + 12.0 * (1.0 - (t / 30.0).clamp(0.0, 1.0))) / mpb;
            for (j, d) in nb8(c) {
                if ocean[j] {
                    continue;
                }
                // Across the valley and up its walls, never down a mountainside (the ice that
                // goes downhill is the flux's): only onto ground about as high or higher.
                let want = s - fall * d;
                if height[j] < want - 1.0 / mpb && height[j] >= height[c] - 3.0 * d / mpb && !(surface[j] >= want) {
                    surface[j] = want;
                }
            }
        }
    }
    // A smooth surface: averaged with its icy neighbours, never below the ground.
    for _ in 0..2 {
        let prev = surface.clone();
        for c in 0..len {
            if !prev[c].is_finite() || ocean[c] {
                continue;
            }
            let (mut sum, mut k) = (prev[c] * 2.0, 2.0);
            for j in nb(c) {
                if prev[j].is_finite() && !ocean[j] {
                    sum += prev[j];
                    k += 1.0;
                }
            }
            let s = sum / k;
            surface[c] = if s > height[c] + 0.5 / mpb { s } else { f32::NAN };
        }
    }
    surface
}
