//! Where vanilla's villages and pillager outposts may stand, so the world's own structures keep
//! clear of them. Vanilla places them on a grid of regions (34 chunks for villages, 32 for
//! outposts), one candidate chunk a region, picked by Java's random numbers from the level's seed
//! and the set's salt (`RandomSpreadStructurePlacement`); outposts keep only one candidate in five
//! (`legacy_type_1`). The rates a world's creator chose scale them as the mod does
//! (`VanillaStructures.scaled`). Whether a candidate's biome can hold one isn't asked: every
//! candidate is kept clear of, which costs our structures a little room and nothing else.

use std::collections::HashMap;

use serde::{Deserialize, Serialize};

/// The world's choice of vanilla's structures, as its definition has it.
#[derive(Serialize, Deserialize, Clone, Default, Debug)]
#[serde(default)]
pub struct VanillaDef {
    /// "off", "on" or "custom".
    pub mode: String,
    /// A set's rate by id, in custom: 1 as vanilla has it, 0 none.
    pub rates: HashMap<String, f64>,
    /// Fitted to the world (mod 0.26): the ground eased to their pieces, and the world's own
    /// structures kept clear of where they may stand. Worlds made before keep theirs as made.
    pub fit: bool,
}

impl VanillaDef {
    fn rate(&self, id: &str) -> f64 {
        match self.mode.as_str() {
            "off" | "" => 0.0,
            "on" => 1.0,
            _ => self.rates.get(id).copied().unwrap_or(1.0),
        }
    }
}

/// Java's `java.util.Random` (Minecraft's `LegacyRandomSource`).
struct JavaRandom(u64);

impl JavaRandom {
    const MASK: u64 = (1 << 48) - 1;

    fn new(seed: i64) -> Self {
        Self((seed as u64 ^ 0x5DEE_CE66D) & Self::MASK)
    }

    fn next(&mut self, bits: u32) -> i32 {
        self.0 = (self.0.wrapping_mul(0x5DEE_CE66D).wrapping_add(0xB)) & Self::MASK;
        (self.0 >> (48 - bits)) as i64 as i32
    }

    fn next_int(&mut self, bound: i32) -> i32 {
        if bound & -bound == bound {
            return ((bound as i64 * self.next(31) as i64) >> 31) as i32;
        }
        loop {
            let bits = self.next(31);
            let val = bits % bound;
            if bits.wrapping_sub(val).wrapping_add(bound - 1) >= 0 {
                return val;
            }
        }
    }

    fn next_float(&mut self) -> f32 {
        self.next(24) as f32 * 5.960_464_5e-8
    }
}

/// `WorldgenRandom.setLargeFeatureWithSalt`.
fn salted(seed: i64, x: i32, z: i32, blend: i32) -> JavaRandom {
    JavaRandom::new(
        (x as i64)
            .wrapping_mul(341_873_128_712)
            .wrapping_add((z as i64).wrapping_mul(132_897_987_541))
            .wrapping_add(seed)
            .wrapping_add(blend as i64),
    )
}

/// One vanilla structure set's placement (a random spread), and how far its buildings reach
/// from its candidate chunk's corner.
#[derive(Clone, Copy, Debug)]
pub struct Spread {
    spacing: i32,
    separation: i32,
    salt: i32,
    frequency: f32,
    /// Outposts' frequency check (`legacy_type_1`), else vanilla's default.
    legacy_outposts: bool,
    reach: i32,
}

impl Spread {
    /// At a world creator's rate: fewer kept below 1, a denser grid above (as the mod scales it).
    fn at_rate(mut self, r: f64) -> Option<Spread> {
        if r <= 0.0 {
            return None;
        }
        if r < 1.0 {
            self.frequency = (self.frequency as f64 * r) as f32;
        } else if r > 1.0 {
            let k = r.sqrt();
            let round = |v: f64| (v + 0.5).floor() as i32;
            self.spacing = round(self.spacing as f64 / k).max(2);
            self.separation = round(self.separation as f64 / k).min(self.spacing - 1).max(0);
        }
        Some(self)
    }

    /// The candidate chunk of grid region (gx, gz), if its frequency keeps it.
    fn candidate(&self, seed: i64, gx: i32, gz: i32) -> Option<(i32, i32)> {
        let mut r = salted(seed, gx, gz, self.salt);
        let limit = self.spacing - self.separation;
        let (sx, sz) = (r.next_int(limit), r.next_int(limit));
        let (cx, cz) = (gx * self.spacing + sx, gz * self.spacing + sz);
        if self.frequency < 1.0 {
            let keep = if self.legacy_outposts {
                legacy_keep(seed, cx, cz, self.frequency)
            } else {
                salted(seed, self.salt, cx, cz).next_float() < self.frequency
            };
            if !keep {
                return None;
            }
        }
        Some((cx, cz))
    }
}

/// Outposts' frequency check (`legacyPillagerOutpostReducer`).
fn legacy_keep(seed: i64, cx: i32, cz: i32, frequency: f32) -> bool {
    let mut r = JavaRandom::new(((cx >> 4) ^ ((cz >> 4) << 4)) as i64 ^ seed);
    r.next(32);
    r.next_int((1.0 / frequency) as i32) == 0
}

/// The world's vanilla villages' and outposts' placements, if it has them and is fitted to them.
pub fn spreads(def: &Option<VanillaDef>) -> Vec<Spread> {
    let Some(def) = def.as_ref().filter(|d| d.fit) else { return Vec::new() };
    let villages =
        Spread { spacing: 34, separation: 8, salt: 10_387_312, frequency: 1.0, legacy_outposts: false, reach: 96 };
    let outposts =
        Spread { spacing: 32, separation: 8, salt: 165_745_296, frequency: 0.2, legacy_outposts: true, reach: 48 };
    [villages.at_rate(def.rate("minecraft:villages")), outposts.at_rate(def.rate("minecraft:pillager_outposts"))]
        .into_iter()
        .flatten()
        .collect()
}

/// Where vanilla's villages and outposts may stand near the block rectangle [x0, x1] × [z0, z1]:
/// (x, z, radius) in blocks, each candidate chunk's middle and how far its buildings reach.
pub fn keep_out(spreads: &[Spread], seed: i64, x0: i32, z0: i32, x1: i32, z1: i32) -> Vec<[i32; 3]> {
    let mut out = Vec::new();
    for s in spreads {
        let (cx0, cz0) = ((x0 - s.reach).div_euclid(16), (z0 - s.reach).div_euclid(16));
        let (cx1, cz1) = ((x1 + s.reach).div_euclid(16), (z1 + s.reach).div_euclid(16));
        for gz in cz0.div_euclid(s.spacing)..=cz1.div_euclid(s.spacing) {
            for gx in cx0.div_euclid(s.spacing)..=cx1.div_euclid(s.spacing) {
                if let Some((cx, cz)) = s.candidate(seed, gx, gz) {
                    if (cx0..=cx1).contains(&cx) && (cz0..=cz1).contains(&cz) {
                        out.push([cx * 16 + 8, cz * 16 + 8, s.reach]);
                    }
                }
            }
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Java's own numbers for these seeds (java.util.Random, checked with the JDK).
    #[test]
    fn java_random_matches() {
        let mut r = JavaRandom::new(42);
        assert_eq!((r.next_int(100), r.next_int(100), r.next_int(100)), (30, 63, 48));
        assert_eq!(JavaRandom::new(-7).next_int(26), 6);
        assert!((JavaRandom::new(1907).next_float() - 0.609_226_7).abs() < 1e-6);
    }

    /// Vanilla's village candidate of a region and an outpost's frequency check, as Java has them.
    #[test]
    fn placements_match() {
        let villages =
            Spread { spacing: 34, separation: 8, salt: 10_387_312, frequency: 1.0, legacy_outposts: false, reach: 96 };
        assert_eq!(villages.candidate(1907, 3, -2), Some((109, -62)));
        assert!(!legacy_keep(1907, 100, -60, 0.2));
    }
}
