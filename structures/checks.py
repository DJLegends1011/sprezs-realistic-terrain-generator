"""Checks a build the way a player would find it: can you walk in at the door and up to every
floor (without jumping, as stairs should let you), are the doors clear, do the beds stand inside
the walls, does everything that hangs or stands have something to hang or stand on (placed
strictly, a block without its support stays only until something near it changes), is the
water held in, is it lit inside (monsters spawn at block light 0), does anything float; and how
furnished it is.

    problems = checks.run(build)      # [(level, text)], level 'error' | 'warn' | 'info'
    checks.report(build)              # prints them; returns the number of errors
"""
import collections
import math

from kit import SIDES, OPPOSITE, parse, short

INF = 1e9
PLAYER = 1.8
STEP = 0.6
JUMP = 1.25
DROP = 3.0

# Blocks a player walks through.
_PASS_EXACT = {
    'air', 'cave_air', 'void_air', 'light', 'structure_void', 'short_grass', 'tall_grass', 'fern', 'large_fern', 'dead_bush', 'bush', 'firefly_bush',
    'vine', 'glow_lichen', 'sugar_cane', 'kelp', 'kelp_plant', 'seagrass', 'tall_seagrass', 'redstone_wire', 'tripwire', 'string', 'fire', 'soul_fire',
    'pink_petals', 'wildflowers', 'leaf_litter', 'cobweb', 'hanging_roots', 'pale_hanging_moss', 'spore_blossom', 'cave_vines', 'cave_vines_plant',
    'weeping_vines', 'weeping_vines_plant', 'twisting_vines', 'twisting_vines_plant', 'nether_sprouts', 'crimson_roots', 'warped_roots',
    'small_dripleaf', 'sweet_berry_bush', 'wheat', 'carrots', 'potatoes', 'beetroots', 'melon_stem', 'pumpkin_stem', 'attached_melon_stem',
    'attached_pumpkin_stem', 'torchflower_crop', 'pitcher_crop', 'nether_wart', 'tripwire_hook', 'lever', 'resin_clump', 'sculk_vein', 'moss_carpet_none',
    'bubble_column', 'frogspawn', 'big_dripleaf_stem', 'cactus_flower', 'short_dry_grass', 'tall_dry_grass',
}
_PASS_SUFFIX = ('_sapling', '_tulip', '_button', '_pressure_plate', '_rail', 'rail', '_sign', '_banner', '_torch', 'torch', '_mushroom',
                '_coral', '_coral_fan', '_propagule', 'eyeblossom')
_FLOWERS = {'dandelion', 'golden_dandelion', 'poppy', 'blue_orchid', 'allium', 'azure_bluet', 'oxeye_daisy', 'cornflower', 'lily_of_the_valley',
            'wither_rose', 'torchflower', 'sunflower', 'lilac', 'rose_bush', 'peony', 'pitcher_plant', 'open_eyeblossom', 'closed_eyeblossom'}
_SOIL = ('dirt', 'grass_block', 'podzol', 'coarse_dirt', 'rooted_dirt', 'moss_block', 'mud', 'muddy_mangrove_roots', 'farmland', 'mycelium',
         'pale_moss_block', 'dirt_path')
_FULL_FLOOR = 1.0

LIGHT = {'torch': 14, 'wall_torch': 14, 'soul_torch': 10, 'soul_wall_torch': 10, 'redstone_torch': 7, 'redstone_wall_torch': 7, 'copper_torch': 14,
         'copper_wall_torch': 14, 'lantern': 15, 'soul_lantern': 10, 'glowstone': 15, 'sea_lantern': 15, 'shroomlight': 15, 'ochre_froglight': 15,
         'verdant_froglight': 15, 'pearlescent_froglight': 15, 'jack_o_lantern': 15, 'end_rod': 14, 'beacon': 15, 'conduit': 15, 'lava': 15,
         'fire': 15, 'soul_fire': 10, 'glow_lichen': 7, 'magma_block': 3, 'brewing_stand': 1, 'enchanting_table': 7, 'ender_chest': 7,
         'amethyst_cluster': 5, 'crying_obsidian': 10, 'firefly_bush': 2, 'sea_pickle': 6, 'creaking_heart': 0}


def _lit(name, props):
    if name in LIGHT:
        return LIGHT[name]
    if name.endswith('copper_lantern'):
        return 15
    if name.endswith('campfire'):
        return (15 if name == 'campfire' else 10) if props.get('lit') == 'true' else 0
    if name.endswith('candle') or name.endswith('candle_cake'):
        return 3 * int(props.get('candles', '1')) if props.get('lit') == 'true' else 0
    if name in ('furnace', 'smoker', 'blast_furnace'):
        return 13 if props.get('lit') == 'true' else 0
    if name == 'redstone_lamp':
        return 15 if props.get('lit') == 'true' else 0
    if name.endswith('copper_bulb'):
        if props.get('lit') != 'true':
            return 0
        return 4 if 'oxidized' in name else 8 if 'weathered' in name else 12 if 'exposed' in name else 15
    if name in ('cave_vines', 'cave_vines_plant'):
        return 14 if props.get('berries') == 'true' else 0
    if name == 'light':
        return int(props.get('level', '15'))
    if name == 'respawn_anchor':
        return [0, 3, 7, 11, 15][int(props.get('charges', '0'))]
    return 0


class Shape:
    """A block as a player meets it: what of its height obstructs (intervals within it, in blocks
    from its bottom), whether it can be climbed, whether it stops light, what it needs to stand."""
    __slots__ = ('boxes', 'climb', 'opaque', 'light', 'support', 'hazard', 'door', 'stair_low')

    def __init__(self, boxes=(), climb=False, opaque=False, light=0, support=None, hazard=False, door=False, stair_low=False):
        self.boxes = boxes
        self.climb = climb
        self.opaque = opaque
        self.light = light
        self.support = support
        self.hazard = hazard
        self.door = door
        self.stair_low = stair_low


_cache = {}


def shape(s):
    if s in _cache:
        return _cache[s]
    name, props = parse(s)
    n = name.split(':', 1)[1]
    light = _lit(n, props)
    sh = _shape(n, props)
    sh.light = light
    _cache[s] = sh
    return sh


def _shape(n, p):
    full = ((0.0, 1.0),)
    if n in ('water', 'bubble_column'):
        return Shape((), climb=True)
    if n == 'lava':
        return Shape(full, hazard=True)
    if n.startswith('potted_') or n == 'flower_pot':
        return Shape(((0.0, 0.375),))
    if n in _PASS_EXACT or n in _FLOWERS or n.endswith(_PASS_SUFFIX):
        sup = 'below'
        if n.endswith('_wall_sign') or n.endswith('_wall_banner') or n.endswith('wall_torch') or n.endswith('_wall_hanging_sign'):
            sup = 'behind'
        elif n.endswith('_wall_hanging_sign'):
            sup = None
        elif n.endswith('_hanging_sign') or n in ('pale_hanging_moss', 'hanging_roots', 'spore_blossom', 'cave_vines', 'cave_vines_plant',
                                                 'weeping_vines', 'weeping_vines_plant'):
            sup = 'above'
        elif n in ('vine', 'glow_lichen', 'resin_clump', 'sculk_vein'):
            sup = 'face'
        elif n.endswith('_button') or n == 'lever':
            sup = 'attached'
        elif n in ('air', 'cave_air', 'void_air', 'light', 'structure_void', 'fire', 'soul_fire', 'cobweb', 'tripwire', 'string', 'kelp', 'kelp_plant',
                   'seagrass', 'tall_seagrass', 'bubble_column', 'tripwire_hook', 'frogspawn'):
            sup = None
        elif n in _FLOWERS or n.endswith('_sapling') or n.endswith('_tulip') or n in ('short_grass', 'tall_grass', 'fern', 'large_fern', 'bush',
                                                                                     'firefly_bush', 'sweet_berry_bush', 'pink_petals', 'wildflowers',
                                                                                     'dead_bush', 'short_dry_grass', 'tall_dry_grass', 'sugar_cane',
                                                                                     'eyeblossom', 'open_eyeblossom', 'closed_eyeblossom'):
            sup = 'soil'
        elif n in ('wheat', 'carrots', 'potatoes', 'beetroots', 'melon_stem', 'pumpkin_stem', 'torchflower_crop', 'pitcher_crop'):
            sup = 'farmland'
        climb = n in ('vine', 'twisting_vines', 'twisting_vines_plant', 'weeping_vines', 'weeping_vines_plant', 'cave_vines', 'cave_vines_plant')
        return Shape((), climb=climb, support=sup, hazard=n in ('fire', 'soul_fire', 'sweet_berry_bush'))
    if n == 'ladder':
        return Shape((), climb=True, support='behind')
    if n == 'scaffolding':
        return Shape(((0.875, 1.0),), climb=True)
    if n.endswith('_carpet') or n == 'moss_carpet':
        return Shape(((0.0, 0.0625),), support='below')
    if n == 'snow':
        k = int(p.get('layers', '1'))
        return Shape(((0.0, (k - 1) / 8),) if k > 1 else (), support='below', opaque=k == 8)
    if n.endswith('_slab'):
        t = p.get('type', 'bottom')
        return Shape(((0.0, 0.5),) if t == 'bottom' else ((0.5, 1.0),) if t == 'top' else full, opaque=t == 'double')
    if n.endswith('_stairs'):
        if p.get('half') == 'top':
            return Shape(full)
        # Walked as a ramp: its lower half underfoot, and its upper half to step on to.
        return Shape(((0.0, 0.5),), stair_low=True)
    if n.endswith('_door'):
        sup = 'below' if p.get('half') == 'lower' else None
        if n == 'iron_door':
            return Shape((), door=True, support=sup)
        return Shape((), door=True, support=sup)
    if n.endswith('_trapdoor'):
        if p.get('open') == 'true':
            return Shape(())
        return Shape(((0.0, 0.1875),) if p.get('half') == 'bottom' else ((0.8125, 1.0),))
    if n.endswith('_fence_gate'):
        return Shape((), door=True)
    if n.endswith('_fence') or (n.endswith('_wall') and 'wall_' not in n):
        return Shape(((0.0, 1.5),))
    if n.endswith('_pane') or n.endswith('_bars') or n in ('iron_chain', 'end_rod', 'lightning_rod') or n.endswith('_chain'):
        sup = None
        if n == 'end_rod' or n == 'lightning_rod':
            sup = None
        return Shape(full, support=sup)
    if n.endswith('_bed'):
        return Shape(((0.0, 0.5625),))
    if n in ('chest', 'trapped_chest', 'ender_chest'):
        return Shape(((0.0, 0.875),))
    if n in ('lectern',):
        return Shape(((0.0, 0.875),), support=None)
    if n.endswith('lantern') and n not in ('sea_lantern', 'jack_o_lantern'):
        return Shape(((0.0, 0.5625),) if p.get('hanging') != 'true' else ((0.0625, 0.625),), support='above' if p.get('hanging') == 'true' else 'below_center')
    if n.endswith('campfire'):
        return Shape(((0.0, 0.4375),), hazard=p.get('lit') == 'true')
    if n.endswith('candle'):
        return Shape(((0.0, 0.375),), support='below_center')
    if n.startswith('potted_') or n == 'flower_pot':
        return Shape(((0.0, 0.375),))
    if n in ('stonecutter',):
        return Shape(((0.0, 0.5625),))
    if n in ('enchanting_table',):
        return Shape(((0.0, 0.75),))
    if n in ('daylight_detector',):
        return Shape(((0.0, 0.375),))
    if n in ('cake',) or n.endswith('candle_cake'):
        return Shape(((0.0, 0.5),), support='below')
    if n.endswith('_head') or n.endswith('_skull'):
        return Shape(((0.0, 0.5),))
    if n.endswith('_wall_head') or n.endswith('_wall_skull'):
        return Shape(((0.25, 0.75),))
    if n in ('farmland', 'dirt_path'):
        return Shape(((0.0, 0.9375),), opaque=False)
    if n in ('soul_sand', 'mud'):
        return Shape(((0.0, 0.875),), opaque=True)
    if n == 'bell':
        return Shape(((0.25, 1.0),), support='bell')
    if n in ('brewing_stand',):
        return Shape(((0.0, 0.875),), support=None)
    if n in ('lily_pad',):
        return Shape(((0.0, 0.09),), support='water')
    if n in ('sea_pickle', 'turtle_egg'):
        return Shape(((0.0, 0.4),))
    if n == 'pointed_dripstone':
        return Shape(full)
    if n.endswith('_shelf'):
        return Shape(full, support=None)
    if n.endswith('leaves'):
        return Shape(full, opaque=False)
    if 'glass' in n or n in ('ice', 'glowstone', 'sea_lantern', 'beacon', 'honey_block', 'slime_block', 'barrier', 'spawner', 'mangrove_roots',
                             'heavy_core', 'decorated_pot', 'composter', 'cauldron', 'water_cauldron', 'lava_cauldron', 'powder_snow_cauldron',
                             'hopper', 'grindstone', 'anvil', 'chipped_anvil', 'damaged_anvil', 'conduit', 'dragon_egg', 'bamboo', 'cactus',
                             'chorus_plant', 'chorus_flower', 'big_dripleaf', 'dried_ghast', 'copper_golem_statue', 'vault', 'trial_spawner',
                             'amethyst_cluster', 'large_amethyst_bud', 'medium_amethyst_bud', 'small_amethyst_bud', 'azalea', 'flowering_azalea',
                             'pitcher_plant', 'sniffer_egg', 'end_portal_frame', 'cocoa', 'sculk_sensor', 'calibrated_sculk_sensor', 'sculk_shrieker',
                             'lightning_rod', 'tinted_glass') or n.endswith('_golem_statue'):
        return Shape(full, opaque=False, hazard=n == 'cactus')
    return Shape(full, opaque=True)


class Model:
    """A build as columns of obstruction, the ground under it where it left the cells empty (void
    below y 0 is ground), light, and the stand points of a player's feet."""

    def __init__(self, b):
        self.b = b
        self.blocks = b.blocks
        x0, y0, z0, x1, y1, z1 = b.bounds()
        self.x0, self.y0, self.z0, self.x1, self.y1, self.z1 = x0 - 2, min(y0, -1) - 1, z0 - 2, x1 + 2, y1 + 3, z1 + 2
        self.cols = {}

    def cell(self, x, y, z):
        """The state there; below y 0 an empty cell is ground (stone)."""
        s = self.blocks.get((x, y, z))
        if s is None and y < 0:
            return 'minecraft:stone'
        return s

    def column(self, x, z):
        """Obstruction intervals [lo, hi) up the column, merged, and its climbable spans."""
        key = (x, z)
        if key in self.cols:
            return self.cols[key]
        iv = []
        climb = []
        lows = set()
        # Ground below the build's lowest cell.
        iv.append((-INF, self.y0 + 0.0))
        for y in range(self.y0, self.y1 + 1):
            s = self.cell(x, y, z)
            if s is None:
                continue
            sh = shape(s)
            if 'trapdoor' in s and 'ladder' in (self.cell(x, y - 1, z) or ''):
                # A hatch over a ladder: opened, it is climbed like the ladder.
                climb.append(y)
                continue
            for lo, hi in sh.boxes:
                iv.append((y + lo, y + hi))
            if sh.climb:
                climb.append(y)
            if sh.stair_low:
                lows.add(y + 1.0)
        iv.sort()
        merged = []
        for lo, hi in iv:
            if merged and lo <= merged[-1][1] + 1e-9:
                merged[-1] = (merged[-1][0], max(merged[-1][1], hi))
            else:
                merged.append((lo, hi))
        # Stand points: on top of each obstruction (and on a stair's lower half), with room for a
        # player above.
        stands = []
        tops = [hi for lo, hi in merged] + sorted(lows)
        for h in sorted(set(round(t, 4) for t in tops)):
            if h > self.y1 + 1:
                continue
            if self.clear(merged, h, h + PLAYER):
                stands.append(h)
        res = (merged, stands, set(climb))
        self.cols[key] = res
        return res

    @staticmethod
    def clear(merged, lo, hi):
        for a, b in merged:
            if a < hi - 1e-6 and b > lo + 1e-6:
                return False
        return True

    def free(self, x, z, lo, hi):
        return self.clear(self.column(x, z)[0], lo, hi)


def walk(m, starts, jump):
    """Every stand point reachable from `starts` ((x, z, h)), walking (steps of up to 0.6), and with
    `jump` also jumping up to 1.25; down drops of up to 3; up and down ladders and vines."""
    seen = set()
    q = collections.deque()
    for s in starts:
        if s not in seen:
            seen.add(s)
            q.append(s)
    while q:
        x, z, h = q.popleft()
        merged, stands, climb = m.column(x, z)
        nexts = []
        # Climbing: within a climbable cell feet can rise and fall a block at a time.
        fy = math.floor(h + 1e-6)
        if fy in climb or (fy - 1) in climb or math.floor(h - 0.5) in climb:
            for dy in (1, -1):
                hh = float(fy + dy)
                if (math.floor(hh) in climb or math.floor(hh) - 1 in climb) and m.free(x, z, hh, hh + PLAYER):
                    nexts.append((x, z, hh))
            # And off the top of a ladder onto the floor beside it, or up onto this column's own top.
            for hs in stands:
                if fy <= hs <= fy + 1.25:
                    nexts.append((x, z, hs))
        for dx, dz in SIDES.values():
            nx, nz = x + dx, z + dz
            if not (m.x0 <= nx <= m.x1 and m.z0 <= nz <= m.z1):
                continue
            nmerged, nstands, nclimb = m.column(nx, nz)
            cand = list(nstands)
            # Onto a ladder or vine beside: at this height, if there is room.
            for cy in nclimb:
                if abs(cy - h) <= 1.25 and m.clear(nmerged, float(cy), cy + PLAYER):
                    cand.append(float(cy))
            for h2 in cand:
                up = h2 - h
                if up > (JUMP if jump else STEP) + 1e-6 or -up > DROP:
                    continue
                top = max(h, h2) + PLAYER
                if m.clear(merged, h, top) and m.clear(nmerged, h2, top):
                    nexts.append((nx, nz, h2))
        # Up or down a step within the column (a stair's lower half to its upper).
        for h2 in stands:
            if h2 != h and abs(h2 - h) <= STEP + 1e-6 and m.clear(merged, min(h, h2), max(h, h2) + PLAYER):
                nexts.append((x, z, h2))
        for n in nexts:
            if n not in seen:
                seen.add(n)
                q.append(n)
    return seen


def outdoor_air(m):
    """Cells of open air connected to the outside of the build's box (doors, panes and the like
    are walls to it)."""
    out = set()
    q = collections.deque()
    for x in range(m.x0, m.x1 + 1):
        for z in range(m.z0, m.z1 + 1):
            for y in (m.y1,):
                q.append((x, y, z))
    for x in range(m.x0, m.x1 + 1):
        for y in range(0, m.y1 + 1):
            q.append((x, y, m.z0))
            q.append((x, y, m.z1))
    for z in range(m.z0, m.z1 + 1):
        for y in range(0, m.y1 + 1):
            q.append((m.x0, y, z))
            q.append((m.x1, y, z))
    while q:
        p = q.popleft()
        if p in out:
            continue
        x, y, z = p
        if not (m.x0 <= x <= m.x1 and m.z0 <= z <= m.z1 and -1 <= y <= m.y1):
            continue
        s = m.cell(x, y, z)
        if s is not None:
            sh = shape(s)
            if sh.boxes or sh.door or 'pane' in s or 'bars' in s or 'trapdoor' in s:
                continue
        out.add(p)
        for d in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            q.append((x + d[0], y + d[1], z + d[2]))
    return out


def block_light(m):
    """Block light at each cell of the box, from what glows in the build, through all but opaque blocks."""
    lv = {}
    q = collections.deque()
    for p, s in m.blocks.items():
        lt = shape(s).light
        if lt > 0:
            lv[p] = lt
            q.append(p)
    while q:
        x, y, z = q.popleft()
        l = lv[(x, y, z)] - 1
        if l <= 0:
            continue
        for d in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            p = (x + d[0], y + d[1], z + d[2])
            if not (m.x0 <= p[0] <= m.x1 and m.y0 <= p[1] <= m.y1 and m.z0 <= p[2] <= m.z1):
                continue
            s = m.cell(*p)
            if s is not None and shape(s).opaque:
                continue
            if lv.get(p, 0) < l:
                lv[p] = l
                q.append(p)
    return lv


def covered(m, x, z, h):
    """Whether something stands over feet at height h in column (x, z) (within 16 blocks; not
    leaves, which a tree holds over the ground outdoors)."""
    for y in range(math.floor(h + 1e-6) + 1, math.floor(h) + 17):
        s = m.blocks.get((x, y, z))
        if s and s != 'minecraft:air' and shape(s).boxes and 'leaves' not in s:
            return True
    return False


def clusters(points):
    """Stand points grouped where a player could step between them (next to each other, within 0.6)."""
    by = collections.defaultdict(list)
    for p in points:
        by[(p[0], p[1])].append(p)
    left = set(points)
    out = []
    while left:
        p = left.pop()
        group = [p]
        q = [p]
        while q:
            x, z, h = q.pop()
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1), (0, 0)):
                for o in by.get((x + dx, z + dz), ()):
                    if o in left and abs(o[2] - h) <= 0.6:
                        left.discard(o)
                        group.append(o)
                        q.append(o)
        out.append(group)
    return out


FURNITURE = ('_bed', 'chest', 'barrel', 'bookshelf', 'lectern', 'crafting_table', 'furnace', 'smoker', 'cauldron', 'potted_', 'flower_pot',
             'candle', 'lantern', 'carpet', 'banner', 'decorated_pot', '_shelf', 'loom', 'cartography_table', 'fletching_table', 'smithing_table',
             'stonecutter', 'grindstone', 'brewing_stand', 'anvil', 'composter', 'jukebox', 'note_block', 'bell', 'campfire', 'cake', '_head', 'skull',
             'hay_block', 'beehive', 'enchanting_table', 'chiseled_bookshelf', 'armor_stand', 'painting', 'pressure_plate', 'end_rod', 'trapdoor')


def run(b, quiet_info=True):
    m = Model(b)
    out = []
    x0, y0, z0, x1, y1, z1 = b.bounds()
    # Where a player comes from: the build's own entries, or the ground round it at y 0.
    if b.entries:
        starts = []
        for (x, y, z) in b.entries:
            st = m.column(x, z)[1]
            near = [h for h in st if abs(h - y) <= 0.6]
            if not near:
                out.append(('error', f'entry {x},{y},{z}: nowhere to stand there'))
            starts += [(x, z, h) for h in near]
    else:
        starts = []
        for x in range(x0 - 2, x1 + 3):
            for z in (z0 - 2, z1 + 2):
                starts += [(x, z, h) for h in m.column(x, z)[1] if abs(h) <= 0.6]
        for z in range(z0 - 2, z1 + 3):
            for x in (x0 - 2, x1 + 2):
                starts += [(x, z, h) for h in m.column(x, z)[1] if abs(h) <= 0.6]
    reach = walk(m, starts, jump=False)
    reach_j = walk(m, starts, jump=True)
    foot = b.footprint()
    # Every stand point indoors: over the footprint, roofed, and shut off from the open air
    # outside (by walls, doors and windows; a porch or an arcade is outdoors).
    air_out = outdoor_air(m)
    indoor = []
    for (x, z) in foot:
        for h in m.column(x, z)[1]:
            if h >= -0.5 and covered(m, x, z, h) and (x, math.floor(h + 1e-6), z) not in air_out and                     (x, math.floor(h + 1e-6) + 1, z) not in air_out:
                indoor.append((x, z, h))
    lost = [p for p in indoor if p not in reach and (b.attic is None or p[2] < b.attic)]
    if lost:
        for g in clusters(lost):
            jumpable = all(p in reach_j for p in g)
            # A few places out of reach are the tops of furniture and beams; a room is more.
            if len(g) <= 3:
                continue
            gx, gz, gh = sorted(g, key=lambda p: (p[2], p[0], p[1]))[0]
            level = 'info' if jumpable else ('warn' if len(g) < 8 else 'error')
            how = 'only by jumping' if jumpable else 'not at all'
            out.append((level, f'{len(g)} places to stand at y {gh:g} (from {gx},{gz}) reached {how}'))
    # Doors: clear on both sides, somewhere to stand on both.
    for (x, y, z, f) in b.doors:
        s = b.get(x, y, z)
        if not s or not s.endswith(']') or '_door' not in s:
            out.append(('error', f'door at {x},{y},{z} is gone'))
            continue
        dx, dz = SIDES[f]
        for side, (sx, sz) in (('outside', (x + dx, z + dz)), ('inside', (x - dx, z - dz))):
            for yy in (y, y + 1):
                c = m.cell(sx, yy, sz)
                if c and shape(c).boxes and not (yy == y and shape(c).boxes[-1][1] <= 0.2):
                    out.append(('error', f'door at {x},{y},{z}: {short(c)} in the way {side} at {sx},{yy},{sz}'))
            st = m.column(sx, sz)[1]
            if not any(y - 1.05 <= h <= y + 0.6 for h in st):
                out.append(('error', f'door at {x},{y},{z}: nowhere to stand {side} ({sx},{sz})'))
            elif not any((sx, sz, h) in reach_j for h in st if y - 1.05 <= h <= y + 0.6):
                out.append(('warn', f'door at {x},{y},{z}: its {side} can\'t be reached'))
        if 'iron_door' in s:
            out.append(('warn', f'iron door at {x},{y},{z} needs redstone to open'))
    # Beds inside the walls.
    for (x, y, z), s in b.blocks.items():
        n = short(s)
        if n.endswith('_bed') and b.kind == 'home':
            for dx, dz in SIDES.values():
                if (x + dx, y, z + dz) in air_out or (x + dx, y + 1, z + dz) in air_out:
                    out.append(('error', f'bed at {x},{y},{z} is open to the outside ({x + dx},{z + dz}): through a wall?'))
                    break
    # Supports.
    for (x, y, z), s in b.blocks.items():
        sh = shape(s)
        if not sh.support:
            continue
        name, props = parse(s)
        n = name.split(':')[1]
        below = m.cell(x, y - 1, z)
        above = m.cell(x, y + 1, z)
        ok = True
        why = ''
        if sh.support == 'below':
            ok = below is not None and below != 'minecraft:air' and not _unsupporting(below)
            why = 'nothing under it'
        elif sh.support == 'below_center':
            ok = below is not None and below != 'minecraft:air' and not _unsupporting(below, center=True)
            why = 'nothing under it'
        elif sh.support == 'above':
            ok = above is not None and above != 'minecraft:air' and short(above) not in ('short_grass',)
            why = 'nothing over it'
        elif sh.support == 'soil':
            bn = short(below)
            ok = bn in _SOIL or (n == 'sugar_cane' and bn in ('sand', 'red_sand', 'sugar_cane') or bn == 'sugar_cane') or \
                (n in ('dead_bush', 'short_dry_grass', 'tall_dry_grass', 'cactus_flower') and bn in ('sand', 'red_sand', 'terracotta') or
                 bn.endswith('terracotta')) or (props.get('half') == 'upper' and short(below) == n)
            why = f'not on soil ({bn or "nothing"})'
        elif sh.support == 'farmland':
            ok = short(below) == 'farmland'
            why = 'not on farmland'
        elif sh.support == 'behind':
            f = props.get('facing')
            if f in SIDES:
                dx, dz = SIDES[f]
                behind = m.cell(x - dx, y, z - dz)
                ok = behind is not None and behind != 'minecraft:air' and (is_solid_face(behind) or n.endswith('_wall_hanging_sign'))
                why = f'nothing behind it ({x - dx},{y},{z - dz})'
        elif sh.support == 'face':
            faces = [k for k in ('north', 'east', 'south', 'west', 'up', 'down') if props.get(k) == 'true']
            for k in faces:
                d = {'north': (0, 0, -1), 'south': (0, 0, 1), 'east': (1, 0, 0), 'west': (-1, 0, 0), 'up': (0, 1, 0), 'down': (0, -1, 0)}[k]
                nb = m.cell(x + d[0], y + d[1], z + d[2])
                if not (nb and face_full(nb, k)) and not (k == 'up' and nb and short(nb) == 'vine'):
                    ok = False
                    why = f'no wall at its {k} face'
        elif sh.support == 'attached':
            face = props.get('face', 'wall')
            if face == 'floor':
                ok = below is not None and is_solid_face(below)
            elif face == 'ceiling':
                ok = above is not None and is_solid_face(above)
            else:
                dx, dz = SIDES[props.get('facing', 'north')]
                bh = m.cell(x - dx, y, z - dz)
                ok = bh is not None and is_solid_face(bh)
            why = 'nothing to hang on'
        elif sh.support == 'bell':
            att = props.get('attachment')
            if att == 'ceiling':
                ok = above is not None and above != 'minecraft:air'
            elif att == 'floor':
                ok = below is not None and below != 'minecraft:air'
            why = 'nothing to hang on'
        elif sh.support == 'water':
            ok = short(below) == 'water'
            why = 'not on water'
        if not ok:
            out.append(('error', f'{n} at {x},{y},{z}: {why}'))
    # Water held in.
    for (x, y, z), s in b.blocks.items():
        if short(s) not in ('water', 'lava'):
            continue
        for d in ((1, 0, 0), (-1, 0, 0), (0, 0, 1), (0, 0, -1), (0, -1, 0)):
            p = (x + d[0], y + d[1], z + d[2])
            c = b.blocks.get(p)
            if c == 'minecraft:air' or (c is None and p[1] >= 0):
                out.append(('warn' if c is None else 'error', f'{short(s)} at {x},{y},{z} runs out at {p[0]},{p[1]},{p[2]}'))
                break
    # Light inside.
    if not b.dark_ok and indoor:
        lv = block_light(m)
        dark, dim = [], []
        for (x, z, h) in indoor:
            if (x, z, h) not in reach_j:
                continue
            l = lv.get((x, math.floor(h + 1e-6), z), 0)
            if l == 0:
                dark.append((x, z, h))
            elif l < 7:
                dim.append((x, z, h))
        for g in clusters(dark):
            gx, gz, gh = g[0]
            out.append(('error' if b.kind == 'home' else 'warn', f'dark (monsters could spawn): {len(g)} places at y {gh:g} from {gx},{gz}'))
        if dim and len(dim) > 0.25 * len(indoor):
            out.append(('warn', f'dim: {len(dim)} of {len(indoor)} places inside under light 7'))
    # Floating blocks: clusters not joined (through any blocks) to the ground.
    solid = {p for p, s in b.blocks.items() if s != 'minecraft:air'}
    grounded = set()
    q = collections.deque(p for p in solid if p[1] <= -1 or p[1] == 0 and (p[0], -1, p[2]) not in b.blocks)
    for p in q:
        grounded.add(p)
    near = [(dx, dy, dz) for dx in (-1, 0, 1) for dy in (-1, 0, 1) for dz in (-1, 0, 1) if (dx, dy, dz) != (0, 0, 0)]
    while q:
        x, y, z = q.popleft()
        for d in near:
            p = (x + d[0], y + d[1], z + d[2])
            if p in solid and p not in grounded:
                grounded.add(p)
                q.append(p)
    floating = solid - grounded
    if floating:
        fl = sorted(floating)
        out.append(('error', f'{len(fl)} blocks float, e.g. {fl[0]} {short(b.blocks[fl[0]])}'))
    # How furnished.
    if b.kind == 'home' and indoor:
        floor_cells = {(x, z) for (x, z, h) in indoor if (x, z, h) in reach_j}
        decor = 0
        for (x, y, z), s in b.blocks.items():
            if (x, z) in foot and y >= 0 and any(k in short(s) for k in FURNITURE):
                decor += 1
        density = decor / max(1, len(floor_cells))
        out.append(('info', f'furnishing: {decor} things over {len(floor_cells)} floor cells ({density:.2f} a cell)'))
        if density < 0.25:
            out.append(('warn', f'sparse inside: {density:.2f} things a floor cell'))
    for c in b.conflicts:
        out.append(('warn', c))
    return out


def _unsupporting(s, center=False):
    """A block nothing can stand on (for plants, carpets, lanterns)."""
    n = short(s)
    if n in ('air', 'water', 'lava') or n.endswith('_carpet') and not center:
        return True
    sh = shape(s)
    if not sh.boxes:
        return True
    return False


def is_solid_face(s):
    n = short(s)
    if not s or n in ('air', 'water'):
        return False
    sh = shape(s)
    return bool(sh.boxes) and sh.boxes[-1][1] >= 0.99 and sh.boxes[0][0] <= 0.01 and not n.endswith(('_fence', '_pane', '_bars', '_chain')) and \
        not (n.endswith('_wall') and 'wall_' not in n) and n not in ('iron_chain', 'end_rod', 'lightning_rod') and not n.endswith('_stairs') or \
        n.endswith('_stairs') or (n.endswith('_slab') and parse(s)[1].get('type') == 'double') or n.endswith('leaves')


def face_full(s, side):
    """Whether block s shows a whole face toward something on its `side` (that something being
    on the s's opposite side: 'up' means s is above it, so s's bottom face counts)."""
    n = short(s)
    if not s or n in ('air', 'water'):
        return False
    if n.endswith('leaves'):
        return True
    name, p = parse(s)
    if n.endswith('_slab'):
        t = p.get('type')
        return t == 'double' or (side == 'up' and t == 'bottom') or (side == 'down' and t == 'top')
    if n.endswith('_stairs'):
        half = p.get('half')
        if side == 'up':
            return half == 'bottom'
        if side == 'down':
            return half == 'top'
        f = p.get('facing')
        opp = {'north': 'south', 'south': 'north', 'east': 'west', 'west': 'east'}
        # The stair's tall back faces its `facing`; it is on the vine's `side`, so its face
        # toward the vine is the one on the opposite side.
        return f == opp.get(side)
    sh = shape(s)
    return bool(sh.boxes) and sh.boxes[0][0] <= 0.01 and sh.boxes[-1][1] >= 0.99 and not n.endswith(('_fence', '_pane', '_bars', '_chain', '_wall'))         and n not in ('iron_chain', 'end_rod', 'lightning_rod', 'cauldron', 'water_cauldron', 'composter', 'hopper', 'decorated_pot')


def report(b, show_info=True):
    probs = run(b)
    errors = [p for p in probs if p[0] == 'error']
    warns = [p for p in probs if p[0] == 'warn']
    print(f'== {b.name}: {len(b.blocks)} blocks, {len(errors)} errors, {len(warns)} warnings')
    for level, text in probs:
        if level == 'info' and not show_info:
            continue
        print(f'  {level:5} {text}')
    return len(errors)
