//! Trees of vanilla blocks, for worlds built from vanilla blocks alone (the world's terrain
//! `vanilla`): a grown tree's branches become logs (along the way they run, or bark all
//! round where they turn), fences or leaves by how thick they are, its foliage vanilla leaves.
//! The same skeleton, so a species keeps its shape: a spruce its whorls and spire, an oak its
//! spreading limbs, a palm its leaning trunk.

use std::collections::{HashMap, HashSet};

use serde::{Deserialize, Serialize};

use super::{TreeModel, Voxel, DIAGONALS};

/// How a tree's branches are made of vanilla blocks.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum VanillaTrees {
    /// Every branch a log (bark all round where it turns), however thin.
    Logs,
    /// Limbs half a block or thicker, and the trunk, as logs; thinner branches in the crown turn
    /// to leaves, bare ones (dead branches' stubs) are fences. What the definitions of worlds of
    /// vanilla blocks say, made [`VanillaTrees::Pruned`] from generation 2 on.
    #[default]
    Leafy,
    /// Limbs half a block or thicker, and the trunk, as logs; thinner branches as fences.
    Fences,
    /// Leafy without fences, what worlds of vanilla blocks have from generation 2 on
    /// ([`VanillaTrees::in_generation`]): a bare branch that leads on to leaves turns to leaves
    /// too, and a bare stub that leads nowhere is left off. A definition can't name it.
    #[serde(skip)]
    Pruned,
}

impl VanillaTrees {
    /// Every style, each at its [`VanillaTrees::index`].
    pub const ALL: [VanillaTrees; 4] =
        [VanillaTrees::Logs, VanillaTrees::Leafy, VanillaTrees::Fences, VanillaTrees::Pruned];

    /// Its place in [`VanillaTrees::ALL`], and its slot among a tree model's vanilla versions.
    pub fn index(self) -> usize {
        self as usize
    }

    /// The style a world of `generation` makes when its definition says this one: leafy trees
    /// lose their fences from generation 2 on ([`VanillaTrees::Pruned`]), and worlds made before
    /// keep them, so their chunks still to come match those made.
    pub fn in_generation(self, generation: u32) -> VanillaTrees {
        match self {
            VanillaTrees::Leafy if generation >= 2 => VanillaTrees::Pruned,
            other => other,
        }
    }
}

/// A block of a vanilla tree.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum VBlock {
    /// A log lying along an axis: 0 upright (y), 1 east–west (x), 2 north–south (z).
    Log(u8),
    /// The tree's wood with bark all round (`<wood>_wood`), where a branch turns or runs
    /// diagonally.
    Bark,
    /// A fence of the tree's wood joined through these faces (bits: north, east, south, west).
    Fence(u8),
    /// Leaves, steps through leaves from the nearest log (1–7; at 7 written persistent).
    Leaves(u8),
    /// A cactus block: a saguaro's trunk (vanilla cacti have no arms).
    Cactus,
    /// Sand under a saguaro's foot, so the cactus stands where the game lets one.
    Sand,
    /// Mangrove roots: a mangrove's prop roots.
    Roots,
}

/// Branches at least this thick (px) are logs in the styles that thin the rest.
const LIMB_PX: u8 = 8;
const DIRS: [[i16; 3]; 6] = [[0, 0, -1], [1, 0, 0], [0, 0, 1], [-1, 0, 0], [0, 1, 0], [0, -1, 0]];

fn add(p: [i16; 3], d: [i16; 3]) -> [i16; 3] {
    [p[0] + d[0], p[1] + d[1], p[2] + d[2]]
}

/// A grown tree in vanilla blocks, `style`'s way (positions as the model's).
pub fn convert(m: &TreeModel, style: VanillaTrees) -> Vec<([i16; 3], VBlock)> {
    // A saguaro: its trunk as a column of cactus on sand; arms can't be (cacti beside each other break).
    if m.voxels.iter().any(|(_, v)| matches!(v, Voxel::Cactus { .. })) {
        let mut out: Vec<([i16; 3], VBlock)> = m
            .voxels
            .iter()
            .filter(|(p, v)| matches!(v, Voxel::Cactus { .. }) && p[0] == 0 && p[2] == 0)
            .map(|(p, _)| (*p, if p[1] < 0 { VBlock::Sand } else { VBlock::Cactus }))
            .collect();
        out.sort_by_key(|(p, _)| (p[1], p[2], p[0]));
        return out;
    }
    // Wood: (px, faces, diagonals); full logs 16 px with no arms said (they're upright).
    let mut wood: HashMap<[i16; 3], (u8, u8, u16)> = HashMap::new();
    let mut leaves: HashSet<[i16; 3]> = HashSet::new();
    for (p, v) in &m.voxels {
        match *v {
            Voxel::Wood { thickness, conn, diag } => {
                wood.insert(*p, (thickness, conn, diag));
            }
            Voxel::Log => {
                wood.insert(*p, (16, 0b11_0000, 0));
            }
            Voxel::Leaves { .. } => {
                leaves.insert(*p);
            }
            Voxel::Cactus { .. } => {}
        }
    }
    // Joined neighbours of a wood voxel: through its arms, across its edges, and a full log to any wood beside it.
    let joined = |p: [i16; 3], wood: &HashMap<[i16; 3], (u8, u8, u16)>| -> Vec<[i16; 3]> {
        let Some(&(px, conn, diag)) = wood.get(&p) else { return Vec::new() };
        let mut out = Vec::new();
        for (b, d) in DIRS.iter().enumerate() {
            let q = add(p, *d);
            if let Some(&(qpx, qconn, _)) = wood.get(&q) {
                let back = [2usize, 3, 0, 1, 5, 4][b];
                if conn >> b & 1 == 1 || qconn >> back & 1 == 1 || px >= 16 || qpx >= 16 {
                    out.push(q);
                }
            }
        }
        for (b, d) in DIAGONALS.iter().enumerate() {
            if diag >> b & 1 == 1 {
                let q = add(p, [d[0] as i16, d[1] as i16, d[2] as i16]);
                if wood.contains_key(&q) {
                    out.push(q);
                }
            }
        }
        out
    };
    // A tree on prop roots (a mangrove) has no trunk at its foot: its trunk starts higher.
    let column: Vec<i16> = wood.keys().filter(|p| p[0] == 0 && p[2] == 0).map(|p| p[1]).collect();
    let on_roots = !wood.contains_key(&[0, 0, 0]) && !column.is_empty();
    let base = if on_roots {
        column.iter().copied().min().unwrap_or(0)
    } else if wood.contains_key(&[0, -1, 0]) {
        -1
    } else {
        0
    };
    // The main stem: from the foot, on to the thickest wood joined above (or level), as the
    // leader grows; it stays wood however thin it gets toward the top.
    let mut stem: HashSet<[i16; 3]> = HashSet::new();
    let mut at = [0i16, base, 0];
    if wood.contains_key(&at) {
        stem.insert(at);
        loop {
            let next = joined(at, &wood)
                .into_iter()
                .filter(|q| q[1] >= at[1] && !stem.contains(q))
                .max_by_key(|q| (q[1] > at[1], wood[q].0, -(q[0].abs() + q[2].abs())));
            match next {
                Some(q) => {
                    stem.insert(q);
                    at = q;
                }
                None => break,
            }
        }
    }
    let roots: HashSet<[i16; 3]> = if on_roots {
        wood.iter()
            .filter(|(p, w)| !stem.contains(*p) && (p[1] < base || (p[1] <= base + 2 && w.0 <= 6)))
            .map(|(p, _)| *p)
            .collect()
    } else {
        HashSet::new()
    };
    let leafy_near = |p: [i16; 3]| {
        (-1..=1).any(|dy| (-1..=1).any(|dz| (-1..=1).any(|dx| leaves.contains(&[p[0] + dx, p[1] + dy, p[2] + dz]))))
    };
    let mut out: HashMap<[i16; 3], VBlock> = HashMap::new();
    let mut fences: Vec<[i16; 3]> = Vec::new();
    let mut twigs: Vec<[i16; 3]> = Vec::new();
    for (&p, &(px, conn, diag)) in &wood {
        if roots.contains(&p) {
            out.insert(p, VBlock::Roots);
            continue;
        }
        let limb = stem.contains(&p) || px >= LIMB_PX || style == VanillaTrees::Logs;
        if !limb {
            if matches!(style, VanillaTrees::Leafy | VanillaTrees::Pruned) && leafy_near(p) {
                twigs.push(p);
            } else {
                fences.push(p);
                out.insert(p, VBlock::Fence(0));
            }
            continue;
        }
        out.insert(p, log_for(px, conn, diag));
    }
    // Twigs in the crown turn to leaves (asked of the foliage as grown, whatever order they came in).
    leaves.extend(twigs);
    // Only fences joined face to face to a log, directly or through other fences: a bare twig
    // whose branch turned to leaves would hang in the air off the crown (and stay when the tree
    // is felled), and one meeting its branch only at an edge would look unjoined.
    let is_log = |b: Option<&VBlock>| matches!(b, Some(VBlock::Log(_) | VBlock::Bark));
    let mut held: HashSet<[i16; 3]> = HashSet::new();
    let mut stack: Vec<[i16; 3]> =
        fences.iter().copied().filter(|p| DIRS.iter().any(|d| is_log(out.get(&add(*p, *d))))).collect();
    while let Some(p) = stack.pop() {
        if held.insert(p) {
            stack.extend(
                DIRS.iter()
                    .map(|d| add(p, *d))
                    .filter(|q| matches!(out.get(q), Some(VBlock::Fence(_))) && !held.contains(q)),
            );
        }
    }
    fences.retain(|p| {
        let keep = held.contains(p);
        if !keep {
            out.remove(p);
        }
        keep
    });
    // Pruned, no fences. A piece of bare branch that leads on to leaves (through the twigs that
    // turned to them) turns to leaves as well: the crown keeps its outline, and the leaves it
    // leads to stay joined to the tree, so they fall when it is felled. As logs, thin branches
    // leaving the trunk side by side (a pine's whorl) would make a lump of wood. A stub that
    // leads nowhere (a dead branch's) is left off, so a pine's trunk is bare below its crown.
    if style == VanillaTrees::Pruned {
        let leafy = |p: &[i16; 3]| {
            DIRS.iter().any(|d| {
                let q = add(*p, *d);
                leaves.contains(&q) && !out.contains_key(&q)
            })
        };
        let mut carrying: HashSet<[i16; 3]> = HashSet::new();
        let mut stack: Vec<[i16; 3]> = fences.iter().copied().filter(|p| leafy(p)).collect();
        while let Some(p) = stack.pop() {
            if carrying.insert(p) {
                stack.extend(
                    DIRS.iter()
                        .map(|d| add(p, *d))
                        .filter(|q| matches!(out.get(q), Some(VBlock::Fence(_))) && !carrying.contains(q)),
                );
            }
        }
        for p in fences.drain(..) {
            out.remove(&p);
            if carrying.contains(&p) {
                leaves.insert(p);
            }
        }
    }
    // Fences join what a fence joins in the game beside them: fences and logs.
    for p in fences {
        let mut faces = 0u8;
        for b in 0..4 {
            if matches!(out.get(&add(p, DIRS[b])), Some(VBlock::Log(_) | VBlock::Bark | VBlock::Fence(_))) {
                faces |= 1 << b;
            }
        }
        out.insert(p, VBlock::Fence(faces));
    }
    // Leaves: steps from the logs through leaves, as the game counts them for leaf decay (it
    // counts only logs: fences and roots hold no leaves up).
    let mut front: Vec<[i16; 3]> =
        out.iter().filter(|(_, b)| matches!(b, VBlock::Log(_) | VBlock::Bark)).map(|(p, _)| *p).collect();
    let mut distance: HashMap<[i16; 3], u8> = HashMap::new();
    for d in 1..7u8 {
        let mut next = Vec::new();
        for p in front {
            for s in DIRS {
                let n = add(p, s);
                if leaves.contains(&n) && !out.contains_key(&n) && !distance.contains_key(&n) {
                    distance.insert(n, d);
                    next.push(n);
                }
            }
        }
        front = next;
    }
    for p in &leaves {
        if !out.contains_key(p) {
            out.insert(*p, VBlock::Leaves(distance.get(p).copied().unwrap_or(7)));
        }
    }
    let mut v: Vec<([i16; 3], VBlock)> = out.into_iter().collect();
    v.sort_by_key(|(p, _)| (p[1], p[2], p[0]));
    v
}

/// A branch as a log: along the way it runs, or bark all round where it turns or runs
/// diagonally (a log's end grain would show).
fn log_for(px: u8, conn: u8, diag: u16) -> VBlock {
    if px >= 16 {
        return VBlock::Log(0);
    }
    let (ns, ew, ud) = (conn & 0b0101, conn & 0b1010, conn & 0b11_0000);
    if ud == 0b11_0000 {
        return VBlock::Log(0);
    }
    if diag == 0 {
        match (ns != 0, ew != 0, ud != 0) {
            (false, false, _) => return VBlock::Log(0),
            (false, true, false) => return VBlock::Log(1),
            (true, false, false) => return VBlock::Log(2),
            _ => {}
        }
        if ew == 0b1010 {
            return VBlock::Log(1);
        }
        if ns == 0b0101 {
            return VBlock::Log(2);
        }
    }
    VBlock::Bark
}

/// Turns a vanilla tree block to match a tree turned `turns` quarter turns and mirrored.
pub fn turn(b: VBlock, turns: u8, mirror: bool) -> VBlock {
    match b {
        VBlock::Log(axis) if axis > 0 && turns % 2 == 1 => VBlock::Log(3 - axis),
        VBlock::Fence(faces) => {
            let mut c = faces;
            if mirror {
                let (e, w) = ((c >> 1) & 1, (c >> 3) & 1);
                c = (c & !0b1010) | (w << 1) | (e << 3);
            }
            for _ in 0..turns % 4 {
                c = ((c << 1) & 0b1111) | (c >> 3);
            }
            VBlock::Fence(c)
        }
        other => other,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::flora::{builtin_species, grow_one};

    #[test]
    fn vanilla_trees_keep_their_trunks_and_hold_their_leaves() {
        for sp in builtin_species() {
            let m = grow_one(&sp, 1.0, 3);
            for style in VanillaTrees::ALL {
                let v = convert(&m, style);
                assert!(!v.is_empty(), "{} {:?}: nothing", sp.id, style);
                let at: HashMap<[i16; 3], VBlock> = v.iter().copied().collect();
                // The foot stands: a log, cactus or sand at the trunk's base (mangroves on roots).
                let foot = at.get(&[0, 0, 0]).or_else(|| at.get(&[0, -1, 0]));
                if sp.form != crate::flora::TreeForm::Mangrove {
                    assert!(
                        matches!(foot, Some(VBlock::Log(_) | VBlock::Bark | VBlock::Cactus | VBlock::Sand)),
                        "{} {:?}: foot {:?}",
                        sp.id,
                        style,
                        foot
                    );
                }
                // Every fence is joined to a log, face to face through fences: none hangs off the crown.
                for (p, b) in &v {
                    if let VBlock::Fence(_) = b {
                        let (mut seen, mut stack, mut joined) = (HashSet::new(), vec![*p], false);
                        while let Some(q) = stack.pop() {
                            if !seen.insert(q) {
                                continue;
                            }
                            for d in DIRS {
                                match at.get(&add(q, d)) {
                                    Some(VBlock::Log(_) | VBlock::Bark) => joined = true,
                                    Some(VBlock::Fence(_)) => stack.push(add(q, d)),
                                    _ => {}
                                }
                            }
                        }
                        assert!(joined, "{} {:?}: a fence at {:?} joined to no log", sp.id, style, p);
                    }
                }
                // A leaf's distance is never less than its true steps from a log.
                for (p, b) in &v {
                    if let VBlock::Leaves(d) = b {
                        if *d < 7 {
                            let near = DIRS.iter().any(|s| match at.get(&add(*p, *s)) {
                                Some(VBlock::Log(_) | VBlock::Bark) => *d == 1,
                                Some(VBlock::Leaves(e)) => *e + 1 == *d,
                                _ => false,
                            });
                            assert!(
                                near,
                                "{} {:?}: leaf at {:?} says {} with no way to a log that short",
                                sp.id, style, p, d
                            );
                        }
                    }
                }
            }
        }
    }

    /// Worlds of generation 2 on have leafy trees without fences, and worlds made before keep the
    /// fences their trees have had, so their chunks still to come match those made. A style the
    /// definition names otherwise stays itself.
    #[test]
    fn leafy_trees_lose_their_fences_from_generation_2_on() {
        for generation in [0, 1] {
            assert_eq!(VanillaTrees::Leafy.in_generation(generation), VanillaTrees::Leafy);
        }
        assert_eq!(VanillaTrees::Leafy.in_generation(2), VanillaTrees::Pruned);
        for style in [VanillaTrees::Logs, VanillaTrees::Fences] {
            for generation in 0..=2 {
                assert_eq!(style.in_generation(generation), style);
            }
        }
        // No fence in any species' trees, each size grown in forests and in the open, and the rest
        // as leafy has it: each fence turned to leaves or left off, nothing else moved.
        for sp in builtin_species() {
            for class in 0..crate::flora::SIZES.len() {
                for open in [false, true] {
                    let m = crate::flora::grow_variant(&sp, 1.0, 1.0, open, class, 0);
                    let pruned: HashMap<[i16; 3], VBlock> = convert(&m, VanillaTrees::Pruned).into_iter().collect();
                    let leafy: HashMap<[i16; 3], VBlock> = convert(&m, VanillaTrees::Leafy).into_iter().collect();
                    let fence = pruned.iter().find(|(_, b)| matches!(b, VBlock::Fence(_)));
                    assert!(fence.is_none(), "{} size {class}: a fence at {:?}", sp.id, fence);
                    for (p, b) in &leafy {
                        let ok = match (b, pruned.get(p)) {
                            (VBlock::Fence(_), None | Some(VBlock::Leaves(_))) => true,
                            (VBlock::Leaves(_), Some(VBlock::Leaves(_))) => true,
                            (b, Some(c)) => b == c,
                            (_, None) => false,
                        };
                        assert!(ok, "{} size {class}: {:?} at {:?} became {:?}", sp.id, b, p, pruned.get(p));
                    }
                    assert!(pruned.keys().all(|p| leafy.contains_key(p)), "{} size {class}: a block added", sp.id);
                }
            }
        }
    }

    #[test]
    fn turning_keeps_axes_and_fence_faces_with_the_tree() {
        assert_eq!(turn(VBlock::Log(1), 1, false), VBlock::Log(2));
        assert_eq!(turn(VBlock::Log(0), 1, false), VBlock::Log(0));
        assert_eq!(turn(VBlock::Log(2), 2, true), VBlock::Log(2));
        // North (bit 0) turns east, then south.
        assert_eq!(turn(VBlock::Fence(0b0001), 1, false), VBlock::Fence(0b0010));
        assert_eq!(turn(VBlock::Fence(0b0001), 2, false), VBlock::Fence(0b0100));
        // Mirrored, east and west swap.
        assert_eq!(turn(VBlock::Fence(0b0010), 0, true), VBlock::Fence(0b1000));
    }
}
