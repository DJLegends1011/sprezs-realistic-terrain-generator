"""A kit for building structures in code: blocks into a grid, with the walls, roofs, windows,
doors and stairs that buildings are made of, turned to any side, and written out as the game's
commands (a preview) or as templates for the generator (`export`).

Coordinates are the build's own: x east, y up, z south, y 0 the ground's first air (the floor of
a ground storey is at y -1). Blocks are vanilla's state strings
("minecraft:oak_stairs[facing=east,half=bottom]"); a bare name is the block's default state.
A cell left empty is *void*: in the world the ground and whatever grows there stay; a cell of
air carves them out. Builds are placed strictly (no block updates, as the generator places
them), so fences, panes, bars and walls are joined here (`connect`), not by the game.

Beyond blocks a build carries *marks* (data for block entities: a chest's loot table, a sign's
words, a shelf's items), *entities* (minecarts, boats, armour stands, animals), *anchors* (named
places: its door, a post somebody could stand at), *piles* (columns carried down
to the ground: stilts, posts) and its *foundation* (what its lowest blocks stand on, carried
down to the ground where the ground falls away).
"""
import json
import os
import random
import re

SIDES = {'north': (0, -1), 'east': (1, 0), 'south': (0, 1), 'west': (-1, 0)}
TURN = {'north': 'east', 'east': 'south', 'south': 'west', 'west': 'north'}
OPPOSITE = {'north': 'south', 'south': 'north', 'east': 'west', 'west': 'east'}
UNTURN = {v: k for k, v in TURN.items()}


def right_of(facing):
    """The side to the right of someone facing `facing`."""
    return TURN[facing]


def left_of(facing):
    return UNTURN[facing]


def facing_of(dx, dz):
    for f, d in SIDES.items():
        if d == (dx, dz):
            return f
    raise ValueError((dx, dz))


PANES = ('glass_pane', 'iron_bars', 'copper_bars')
# Not a full block: what panes, fences and walls don't join to (besides air).
PARTIAL = ('stairs', 'slab', 'fence', 'pane', 'bars', 'wall', 'door', 'trapdoor', 'torch', 'lantern', 'flower', 'pot', 'carpet', 'rail', 'chain',
           'button', 'lever', 'sign', 'bed', 'ladder', 'vine', 'leaves', 'water', 'lava', 'air', 'bell', 'candle', 'rod', 'campfire', 'grass', 'fern',
           'sapling', 'bush', 'petals', 'plate', 'banner', 'head', 'skull', 'cake', 'lichen', 'moss_carpet', 'snow', 'cobweb', 'chest', 'anvil',
           'cauldron', 'lectern', 'grindstone', 'stonecutter', 'hopper', 'brewing', 'enchanting', 'dripleaf', 'scaffolding', 'lily', 'kelp',
           'seagrass', 'cactus', 'bamboo', 'sugar_cane', 'tripwire', 'string', 'frame', 'azalea', 'decorated_pot', 'shelf', 'litter', 'wildflowers',
           'statue', 'daylight', 'pickle', 'conduit', 'heavy_core', 'dried_ghast', 'pointed', 'amethyst_cluster', 'bud', 'roots', 'hanging_moss',
           'tulip', 'poppy', 'daisy', 'orchid', 'allium', 'bluet', 'dandelion', 'cornflower', 'lily_of_the_valley', 'rose', 'peony', 'lilac',
           'sunflower', 'mushroom', 'crop', 'wheat', 'carrots', 'potatoes', 'beetroots', 'berry', 'farmland', 'path', 'dead_bush', 'eyeblossom',
           'glow_lichen', 'composter', 'comparator', 'repeater', 'redstone_wire', 'end_rod', 'lightning', 'chorus', 'turtle_egg', 'frogspawn',
           'sniffer_egg', 'torchflower', 'pitcher', 'spore', 'web', 'fire', 'vault', 'spawner', 'bell', 'jigsaw', 'structure_void', 'light')


def parse(s):
    """A state string as (name, {prop: value})."""
    m = re.match(r'([^\[]+)(?:\[(.*)\])?$', s)
    name, props = m.group(1), m.group(2)
    out = {}
    if props:
        for kv in props.split(','):
            k, v = kv.split('=')
            out[k] = v
    return name if ':' in name else 'minecraft:' + name, out


def state(name, props=None):
    name = name if ':' in name else 'minecraft:' + name
    if not props:
        return name
    return name + '[' + ','.join(f'{k}={v}' for k, v in sorted(props.items())) + ']'


def with_props(s, **kw):
    name, props = parse(s)
    props.update({k: (str(v).lower() if isinstance(v, bool) else str(v)) for k, v in kw.items()})
    return state(name, props)


def short(s):
    """A state's block name without its namespace."""
    return parse(s)[0].split(':', 1)[1] if s else ''


_VALID = None


def valid():
    global _VALID
    if _VALID is None:
        _VALID = json.load(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'blocks_26_3.json'), encoding='utf-8'))
    return _VALID


def check(states):
    """Problems with block states, by the game's own list of blocks and their properties
    (blocks_26_3.json, from its data report): unknown blocks, properties or values."""
    v = valid()
    out = []
    for s in sorted(set(states)):
        name, props = parse(s)
        if name not in v:
            out.append(f'unknown block {name}')
            continue
        for k, val in props.items():
            if k not in v[name]:
                out.append(f'{name} has no property {k}')
            elif val not in v[name][k]:
                out.append(f'{name}: {k}={val} not one of {v[name][k]}')
    return out


def is_full(s):
    if s is None:
        return False
    name = short(s)
    if name in ('barrel', 'bookshelf', 'chiseled_bookshelf', 'glass', 'tinted_glass', 'ice', 'packed_ice', 'blue_ice', 'hay_block', 'melon', 'pumpkin',
                'carved_pumpkin', 'jack_o_lantern', 'sea_lantern', 'glowstone', 'shroomlight', 'mud_bricks', 'target', 'loom', 'smithing_table',
                'fletching_table', 'cartography_table', 'crafting_table', 'furnace', 'smoker', 'blast_furnace', 'dispenser', 'dropper', 'observer',
                'note_block', 'jukebox', 'beehive', 'bee_nest', 'honeycomb_block', 'dried_kelp_block', 'bone_block', 'redstone_lamp', 'sponge',
                'wet_sponge', 'slime_block', 'honey_block', 'tnt', 'lodestone', 'respawn_anchor', 'crafter', 'copper_bulb', 'waxed_copper_bulb'):
        return True
    if name.endswith('_stained_glass') or name.endswith('_glass') or name.endswith('_wool') or name.endswith('_concrete') or name.endswith('_terracotta'):
        return True
    return not any(p in name for p in PARTIAL)


def door_lower(s):
    return s is not None and short(s).endswith('_door') and parse(s)[1].get('half') == 'lower'


class Build:
    def __init__(self, name, seed=0):
        self.name = name
        self.seed = seed
        self.blocks = {}
        self.rnd = random.Random(seed if seed else (sum(map(ord, name)) * 7919) & 0xFFFF)
        # Data for block entities: {(x, y, z): {'loot': table} | {'sign': [4 lines]} | {'items': [...]}}.
        self.marks = {}
        # Entities to bring with it: (x, y, z, id, {nbt}), x and z of a block's corner (+0.5 to centre).
        self.entities = []
        # Named places: name -> [(x, y, z, facing, info)].
        self.anchors = {}
        # Columns carried down to the ground, whatever is under them: (x, z) -> block.
        self.piles = {}
        # What the lowest blocks stand on where the ground falls away under them (None: nothing).
        self.foundation = 'minecraft:cobblestone'
        # Doors, as (x, y, z, facing) of their lower halves, for the checks.
        self.doors = []
        # Where players come to it from: (x, y, z) feet positions; none: the ground round it at y 0.
        self.entries = []
        # Dark inside by design (ruins, mines): the light checks don't apply.
        self.dark_ok = False
        # How it is: 'home' (lit, furnished), 'ruin', 'open' (a camp, a shrine), 'work' (a mill).
        self.kind = 'home'
        # Fill every column's empty cells from y 0 up to its highest block with air on export, so
        # the ground and plants inside are cleared away.
        self.auto_air = True
        # Vanilla features to place after the blocks (showroom only): (x, y, z, feature id).
        self.features = []
        # Where the ground is levelled under it, as (x0, z0, x1, z1) rectangles; none: its footprint.
        self.pads = []
        # The hill it is cut into: (x, z) -> the height (its first air) the ground there is to
        # stand at least, raised where the land is lower (over a mine's tunnel, a monastery's rock).
        self.hill = {}
        self.conflicts = []
        # Feet levels from which a closed-in space (an attic under the roof) needn't be reached.
        self.attic = None

    def hill_over(self, x0, z0, x1, z1, h):
        """The ground over x0..x1, z0..z1 is to stand at least h high (its first air at y h): the
        hill it is cut into. Where the land is lower the generator raises it, falling away round
        it, its face (south) left open."""
        for x in range(min(x0, x1), max(x0, x1) + 1):
            for z in range(min(z0, z1), max(z0, z1) + 1):
                self.hill[(x, z)] = max(self.hill.get((x, z), h), h)

    # --- blocks -----------------------------------------------------------------------------
    def set(self, x, y, z, b):
        if b is None:
            self.blocks.pop((x, y, z), None)
            self.marks.pop((x, y, z), None)
        else:
            self.blocks[(x, y, z)] = state(*parse(b() if callable(b) else b))

    def put(self, x, y, z, b):
        """Sets a block only into an empty cell (or air); returns whether it did."""
        cur = self.blocks.get((x, y, z))
        if cur is None or cur == 'minecraft:air':
            self.set(x, y, z, b)
            return True
        return False

    def get(self, x, y, z):
        return self.blocks.get((x, y, z))

    def is_air(self, x, y, z):
        s = self.blocks.get((x, y, z))
        return s is None or s == 'minecraft:air'

    def fill(self, x0, y0, z0, x1, y1, z1, b, only_air=False):
        for x in range(min(x0, x1), max(x0, x1) + 1):
            for y in range(min(y0, y1), max(y0, y1) + 1):
                for z in range(min(z0, z1), max(z0, z1) + 1):
                    if not only_air or self.is_air(x, y, z):
                        self.set(x, y, z, b() if callable(b) else b)

    def mix(self, *choices):
        """A block picked at random each time, weighted: mix(('stone', 3), ('andesite', 1))."""
        total = sum(w for _, w in choices)

        def pick():
            r = self.rnd.uniform(0, total)
            for b, w in choices:
                r -= w
                if r <= 0:
                    return b
            return choices[-1][0]
        return pick

    def walls(self, x0, z0, x1, z1, y0, y1, b):
        """Four walls round a rectangle (corners included)."""
        for x in range(x0, x1 + 1):
            for y in range(y0, y1 + 1):
                self.set(x, y, z0, b)
                self.set(x, y, z1, b)
        for z in range(z0, z1 + 1):
            for y in range(y0, y1 + 1):
                self.set(x0, y, z, b)
                self.set(x1, y, z, b)

    def clear(self, x0, y0, z0, x1, y1, z1):
        self.fill(x0, y0, z0, x1, y1, z1, 'minecraft:air')

    def column(self, x, z, y0, y1, b):
        for y in range(y0, y1 + 1):
            self.set(x, y, z, b)

    def cylinder(self, cx, cz, r, y0, y1, b, hollow=False, thick=1.0):
        for x in range(int(cx - r - 1), int(cx + r + 2)):
            for z in range(int(cz - r - 1), int(cz + r + 2)):
                d = ((x - cx) ** 2 + (z - cz) ** 2) ** 0.5
                if d <= r + 0.3 and (not hollow or d > r + 0.3 - thick - 0.6):
                    for y in range(y0, y1 + 1):
                        self.set(x, y, z, b)

    def disc_cells(self, cx, cz, r):
        out = []
        for x in range(int(cx - r - 1), int(cx + r + 2)):
            for z in range(int(cz - r - 1), int(cz + r + 2)):
                if ((x - cx) ** 2 + (z - cz) ** 2) ** 0.5 <= r + 0.3:
                    out.append((x, z))
        return out

    # --- marks, anchors ---------------------------------------------------------------------
    def mark(self, x, y, z, **data):
        self.marks.setdefault((x, y, z), {}).update(data)

    def chest(self, x, y, z, facing, loot=None, b='minecraft:chest', kind='single'):
        """A chest (or barrel, b=...) facing `facing`, with a loot table (vanilla's name)."""
        if short(b) == 'barrel':
            self.set(x, y, z, with_props(b, facing=facing, open='false'))
        else:
            self.set(x, y, z, with_props(b, facing=facing, type=kind, waterlogged='false'))
        if loot:
            self.mark(x, y, z, loot=loot if ':' in loot else 'minecraft:chests/' + loot)

    def sign(self, x, y, z, lines, facing=None, rotation=None, wood='spruce', wall=True, colour=None, glow=False):
        """A sign with up to four lines: on a wall facing `facing`, or standing (rotation 0-15)."""
        if wall:
            self.set(x, y, z, f'minecraft:{wood}_wall_sign[facing={facing},waterlogged=false]')
        else:
            self.set(x, y, z, f'minecraft:{wood}_sign[rotation={rotation},waterlogged=false]')
        lines = (list(lines) + ['', '', '', ''])[:4]
        self.mark(x, y, z, sign=lines, colour=colour, glow=glow)

    def anchor(self, name, x, y, z, facing=None, **info):
        self.anchors.setdefault(name, []).append((x, y, z, facing, info))

    def npc(self, role, x, y, z, facing=None):
        """A post somebody could stand at: a marked place, which nothing uses yet."""
        self.anchor('npc', x, y, z, facing, role=role)

    # --- parts of buildings -------------------------------------------------------------------
    def gable_roof(self, x0, z0, x1, z1, y, ridge='x', stairs='minecraft:brick_stairs', slab='minecraft:brick_slab', gable=None, overhang=1,
                   eave=None, under=None, ridge_block=None):
        """A pitched roof over the walls' rectangle, its ridge along x or z, rising a block a block
        from y at the eaves (`overhang` blocks beyond the walls); the gable ends filled with
        `gable` up under it; upside-down `eave` stairs under the eaves' edge if given, `under`
        (upside-down stairs) lining the slope's underside inside. Returns the ridge's height."""
        if ridge == 'z':
            tmp = Build(self.name)
            top = tmp.gable_roof(z0, -x1, z1, -x0, y, 'x', stairs, slab, gable, overhang, eave, under, ridge_block)
            for (x, yy, z), b in tmp.turned(1).blocks.items():
                self.blocks[(x, yy, z)] = b
            return top
        width = z1 - z0 + 1 + 2 * overhang
        steps = width // 2
        for i in range(steps):
            yy = y + i
            for x in range(x0 - overhang, x1 + overhang + 1):
                self.set(x, yy, z0 - overhang + i, with_props(stairs, facing='south', half='bottom', shape='straight'))
                self.set(x, yy, z1 + overhang - i, with_props(stairs, facing='north', half='bottom', shape='straight'))
                if under and i > 0 and x0 <= x <= x1:
                    for zz, f in ((z0 - overhang + i, 'north'), (z1 + overhang - i, 'south')):
                        if z0 < zz < z1:
                            self.put(x, yy - 1, zz, with_props(under, facing=f, half='top', shape='straight'))
            if eave and i == 0:
                for x in range(x0 - overhang, x1 + overhang + 1):
                    self.set(x, yy - 1, z0 - overhang, with_props(eave, facing='north', half='top', shape='straight'))
                    self.set(x, yy - 1, z1 + overhang, with_props(eave, facing='south', half='top', shape='straight'))
            if gable:
                # The gable ends, up under the slopes (from the wall's corners in).
                for z in range(z0 - overhang + i + 1, z1 + overhang - i):
                    if z0 <= z <= z1:
                        for x in (x0, x1):
                            self.set(x, yy, z, gable)
        top = y + steps
        if width % 2:
            mid = z0 - overhang + steps
            for x in range(x0 - overhang, x1 + overhang + 1):
                self.set(x, top, mid, with_props(slab, type='bottom', waterlogged='false'))
            if gable:
                for x in (x0, x1):
                    self.set(x, top, mid, ridge_block or gable)
                    if ridge_block is None:
                        self.set(x, top, mid, with_props(slab, type='bottom', waterlogged='false'))
            if under:
                for x in range(x0, x1 + 1):
                    if z0 < mid < z1:
                        self.put(x, top - 1, mid, with_props(slab, type='top', waterlogged='false'))
        return top

    def hip_roof(self, x0, z0, x1, z1, y, stairs, slab=None, overhang=1, top_block=None, fill=None):
        """A hipped roof: four slopes rising to a ridge (or a point), a block a block."""
        lo_x, hi_x, lo_z, hi_z = x0 - overhang, x1 + overhang, z0 - overhang, z1 + overhang
        i = 0
        while lo_x <= hi_x and lo_z <= hi_z:
            yy = y + i
            for x in range(lo_x, hi_x + 1):
                self.set(x, yy, lo_z, with_props(stairs, facing='south', half='bottom', shape='straight'))
                self.set(x, yy, hi_z, with_props(stairs, facing='north', half='bottom', shape='straight'))
            for z in range(lo_z, hi_z + 1):
                self.set(lo_x, yy, z, with_props(stairs, facing='east', half='bottom', shape='straight'))
                self.set(hi_x, yy, z, with_props(stairs, facing='west', half='bottom', shape='straight'))
            if lo_x == hi_x or lo_z == hi_z:
                # The ridge: a line of slabs (or the stairs meeting) along its top.
                cells = [(x, z) for x in range(lo_x, hi_x + 1) for z in range(lo_z, hi_z + 1)]
                for x, z in cells:
                    self.set(x, yy, z, top_block or with_props(slab or stairs.replace('_stairs', '_slab'), type='bottom', waterlogged='false'))
                return yy
            for x, z, shape, facing in ((lo_x, lo_z, 'outer_left', 'south'), (hi_x, lo_z, 'outer_right', 'south'),
                                        (lo_x, hi_z, 'outer_right', 'north'), (hi_x, hi_z, 'outer_left', 'north')):
                self.set(x, yy, z, with_props(stairs, facing=facing, half='bottom', shape=shape))
            if fill and i > 0:
                for x in range(lo_x + 1, hi_x):
                    for z in range(lo_z + 1, hi_z):
                        self.put(x, yy - 1, z, fill)
            lo_x, hi_x, lo_z, hi_z = lo_x + 1, hi_x - 1, lo_z + 1, hi_z - 1
            i += 1
        return y + i - 1

    def shed_roof(self, x0, z0, x1, z1, y, stairs, slab, facing='south', overhang=1):
        """A lean-to roof falling toward `facing` (its low eave on that side)."""
        dx, dz = SIDES[facing]
        if dz:
            rows = list(range(z0 - overhang, z1 + overhang + 1))
            if dz > 0:
                rows.reverse()
            for i, z in enumerate(rows):
                for x in range(x0 - overhang, x1 + overhang + 1):
                    self.set(x, y + i // 2, z, with_props(stairs, facing=OPPOSITE[facing], half='bottom') if i % 2 == 0 else
                             with_props(slab, type='top'))
            return y + (len(rows) - 1) // 2
        cols = list(range(x0 - overhang, x1 + overhang + 1))
        if dx > 0:
            cols.reverse()
        for i, x in enumerate(cols):
            for z in range(z0 - overhang, z1 + overhang + 1):
                self.set(x, y + i // 2, z, with_props(stairs, facing=OPPOSITE[facing], half='bottom') if i % 2 == 0 else with_props(slab, type='top'))
        return y + (len(cols) - 1) // 2

    def cone_roof(self, cx, cz, r, y, stairs, slab, top_block=None, steep=1, fill=None):
        """A conical roof over a round tower: rings of stairs (their low sides outward) a ring a
        block, each over the solid body of the one below, to a point."""
        rr = r + 0.5
        yy = y
        while rr > 0.4:
            for x in range(int(cx - rr - 1), int(cx + rr + 2)):
                for z in range(int(cz - rr - 1), int(cz + rr + 2)):
                    d = ((x - cx) ** 2 + (z - cz) ** 2) ** 0.5
                    if rr - 1.0 < d <= rr:
                        ax, az = x - cx, z - cz
                        facing = ('east' if ax < 0 else 'west') if abs(ax) >= abs(az) else ('south' if az < 0 else 'north')
                        self.set(x, yy, z, with_props(stairs, facing=facing, half='bottom', shape='straight'))
                    elif d <= rr - 1.0:
                        # Under the next ring up: the cone's body, so it has no gaps.
                        self.set(x, yy, z, fill or solid_of(stairs))
            for _ in range(steep):
                yy += 1
            rr -= 1.0
        self.set(cx, yy, cz, top_block or with_props(slab, type='bottom'))
        return yy

    def flat_roof(self, x0, z0, x1, z1, y, b, parapet=None):
        self.fill(x0, y, z0, x1, y, z1, b)
        if parapet:
            self.walls(x0, z0, x1, z1, y + 1, y + 1, parapet)

    def door(self, x, y, z, facing, b='minecraft:spruce_door', hinge='left', double=False):
        """A door in a wall, opening toward `facing` (its outside); the cells either side of it
        are kept clear (nothing is let into them later: see `window`)."""
        self.set(x, y, z, with_props(b, facing=facing, half='lower', hinge=hinge, open='false', powered='false'))
        self.set(x, y + 1, z, with_props(b, facing=facing, half='upper', hinge=hinge, open='false', powered='false'))
        self.doors.append((x, y, z, facing))
        if double:
            rx, rz = SIDES[right_of(facing)]
            other = 'right' if hinge == 'left' else 'left'
            # A pair: the second leaf to the left of someone walking in.
            lx, lz = x - rx, z - rz
            self.set(lx, y, lz, with_props(b, facing=facing, half='lower', hinge=other, open='false', powered='false'))
            self.set(lx, y + 1, lz, with_props(b, facing=facing, half='upper', hinge=other, open='false', powered='false'))
            self.doors.append((lx, y, lz, facing))

    def near_door(self, x, y, z):
        for (dx, dy, dz, f) in self.doors:
            if max(abs(dx - x), abs(dz - z)) <= 1 and dy - 1 <= y <= dy + 2:
                return True
        return False

    def window(self, x, y, z, facing, pane='minecraft:glass_pane', shutters=None, height=1, sill=None, box=None, width=1):
        """A window in a wall facing `facing` (the outside): panes, open shutters (trapdoors) either
        side of it flat against the wall, a sill under it, and a flower box (a list of flowers)
        under the sill, if given. Shutters and boxes go only into empty cells, never by a door."""
        dx, dz = SIDES[facing]
        rx, rz = SIDES[right_of(facing)]
        cells = [(x + rx * i, z + rz * i) for i in range(width)]
        for cx, cz in cells:
            for dy in range(height):
                self.set(cx, y + dy, cz, pane)
        if shutters:
            for sx, sz, hinge_side in ((cells[0][0] - rx, cells[0][1] - rz, 'l'), (cells[-1][0] + rx, cells[-1][1] + rz, 'r')):
                ox, oz = sx + dx, sz + dz
                for dy in range(height):
                    if not self.near_door(ox, y + dy, oz) and self.is_air(ox, y + dy, oz):
                        self.set(ox, y + dy, oz, with_props(shutters, facing=facing, open='true', half='bottom', powered='false', waterlogged='false'))
        if sill:
            for cx, cz in cells:
                ox, oz = cx + dx, cz + dz
                if not self.near_door(ox, y - 1, oz) and self.is_air(ox, y - 1, oz):
                    if 'slab' in sill:
                        self.set(ox, y - 1, oz, with_props(sill, type='top', waterlogged='false'))
                    elif 'trapdoor' in sill:
                        self.set(ox, y - 1, oz, with_props(sill, facing=facing, half='top', open='false', powered='false', waterlogged='false'))
                    else:
                        self.set(ox, y - 1, oz, with_props(sill, facing=OPPOSITE[facing], half='top'))
        if box:
            for i, (cx, cz) in enumerate(cells):
                ox, oz = cx + dx, cz + dz
                if self.near_door(ox, y - 1, oz) or not self.is_air(ox, y - 1, oz):
                    continue
                self.set(ox, y - 1, oz, 'minecraft:rooted_dirt' if self.rnd.random() < 0.5 else 'minecraft:moss_block')
                self.set(ox, y, oz, self.rnd.choice(box))
                # The box's face: a trapdoor on its front.
                fx, fz = ox + dx, oz + dz
                if self.is_air(fx, y - 1, fz):
                    self.set(fx, y - 1, fz, with_props(box_front(self), facing=facing, open='true', half='bottom', powered='false', waterlogged='false'))

    def bed(self, x, y, z, facing, colour='red'):
        """A bed whose head is at (x, y, z) (against a wall in the direction `facing`), its foot a
        block away the other way."""
        dx, dz = SIDES[facing]
        self.set(x, y, z, f'minecraft:{colour}_bed[facing={facing},occupied=false,part=head]')
        self.set(x - dx, y, z - dz, f'minecraft:{colour}_bed[facing={facing},occupied=false,part=foot]')

    def stairs(self, x, y, z, facing, n, b, width=1, side=None, headroom=3, support=None, keep=()):
        """A straight flight of `n` steps rising toward `facing` from (x, y, z), its first step at
        y (where the feet of someone below are), `width` wide to the `side` (right of the way up
        by default); the space over each step cleared `headroom` high (so a floor above it is cut
        open), and `support` (a block) filled under each step down to y - 1 if given. Returns the
        feet position at its top: the cell beyond the last step, at y + n."""
        dx, dz = SIDES[facing]
        sx, sz = SIDES[side or right_of(facing)]
        for i in range(n):
            for w in range(width):
                px, pz = x + dx * i + sx * w, z + dz * i + sz * w
                self.set(px, y + i, pz, with_props(b, facing=facing, half='bottom', shape='straight', waterlogged='false'))
                for h in range(1, headroom + 1):
                    if (px, y + i + h, pz) not in keep:
                        self.set(px, y + i + h, pz, 'minecraft:air')
                if support:
                    for yy in range(y - 1, y + i):
                        self.set(px, yy, pz, support)
        return (x + dx * n, y + n, z + dz * n)

    def ladder(self, x, z, y0, y1, facing, hatch=None):
        """Ladders from y0 to y1 at (x, z), on the wall behind them (they face `facing`), through
        whatever floors they meet; a trapdoor hatch (open) over the top if given."""
        for y in range(y0, y1 + 1):
            self.set(x, y, z, f'minecraft:ladder[facing={facing},waterlogged=false]')
        self.set(x, y1 + 1, z, 'minecraft:air')
        self.set(x, y1 + 2, z, 'minecraft:air')
        if hatch:
            self.set(x, y1 + 1, z, with_props(hatch, facing=OPPOSITE[facing], half='bottom', open='true', powered='false', waterlogged='false'))

    RING = [(0, -1), (1, -1), (1, 0), (1, 1), (0, 1), (-1, 1), (-1, 0), (-1, -1)]

    def spiral(self, cx, cz, y0, y1, slab, full, post=None, start=0, clockwise=True, clear=True):
        """A spiral stair round a post at (cx, cz) in a 3 by 3 shaft, half a block a step, from
        feet level y0 up to feet level y1 (a step every eighth of a turn: four blocks a turn).
        Returns the ring index (in `RING`) of its top step, beside which the floor at y1 lies."""
        ring = Build.RING if clockwise else [Build.RING[0]] + Build.RING[1:][::-1]
        if clear:
            for (ox, oz) in ring:
                for y in range(y0, y1 + 3):
                    self.set(cx + ox, y, cz + oz, 'minecraft:air')
        steps = 2 * (y1 - y0)
        last = start
        for k in range(steps):
            ox, oz = ring[(start + k) % 8]
            yy = y0 + k // 2
            if k % 2 == 0:
                self.set(cx + ox, yy, cz + oz, with_props(slab, type='bottom', waterlogged='false'))
            else:
                self.set(cx + ox, yy, cz + oz, full if 'slab' not in full else with_props(full, type='top', waterlogged='false'))
            last = (start + k) % 8
        if post:
            self.column(cx, cz, y0 - 1, y1 + 1, post)
        return last

    # --- turning and joining ------------------------------------------------------------------
    def turned(self, quarter_turns):
        """This build turned clockwise (seen from above) by quarter turns about its origin."""
        q = quarter_turns % 4

        def tp(x, z):
            for _ in range(q):
                x, z = -z, x
            return x, z

        def tf(f):
            for _ in range(q):
                f = TURN[f] if f in TURN else f
            return f
        out = Build(self.name, self.seed)
        out.rnd = self.rnd
        for k in ('foundation', 'dark_ok', 'kind', 'auto_air'):
            setattr(out, k, getattr(self, k))
        for (x, y, z), s in self.blocks.items():
            nx, nz = tp(x, z)
            out.blocks[(nx, y, nz)] = turn_state(s, q)
        for (x, y, z), m in self.marks.items():
            nx, nz = tp(x, z)
            out.marks[(nx, y, nz)] = dict(m)
        for (x, y, z, ident, nbt) in self.entities:
            # Entities stand at a block's corner + offsets: turn about block centres.
            nx, nz = tp(x, z)
            out.entities.append((nx, y, nz, ident, nbt))
        for name, lst in self.anchors.items():
            out.anchors[name] = [(*tp(x, z)[:1], y, tp(x, z)[1], tf(f) if f else f, dict(info)) for (x, y, z, f, info) in lst]
        out.piles = {tp(x, z): b_ for (x, z), b_ in self.piles.items()}
        out.piles = {k: turn_state(v, q) for k, v in out.piles.items()}
        out.doors = [(*tp(x, z)[:1], y, tp(x, z)[1], tf(f)) for (x, y, z, f) in self.doors]
        out.entries = [(tp(x, z)[0], y, tp(x, z)[1]) for (x, y, z) in self.entries]
        out.pads = []
        for (x0, z0, x1, z1) in self.pads:
            a, b_ = tp(x0, z0), tp(x1, z1)
            out.pads.append((min(a[0], b_[0]), min(a[1], b_[1]), max(a[0], b_[0]), max(a[1], b_[1])))
        out.features = [(tp(x, z)[0], y, tp(x, z)[1], f) for (x, y, z, f) in self.features]
        out.hill = {tp(x, z): h for (x, z), h in self.hill.items()}
        return out

    def place(self, other, ox, oy, oz, only_air=False):
        for (x, y, z), s in other.blocks.items():
            p = (x + ox, y + oy, z + oz)
            if only_air and not self.is_air(*p):
                continue
            self.blocks[p] = s
        for (x, y, z), m in other.marks.items():
            self.marks[(x + ox, y + oy, z + oz)] = dict(m)
        for (x, y, z, ident, nbt) in other.entities:
            self.entities.append((x + ox, y + oy, z + oz, ident, nbt))
        for name, lst in other.anchors.items():
            # A part's door isn't the whole's (its own front door is): kept apart, the first of
            # them standing in for the whole's only if it has none of its own (export).
            name = 'door_part' if name == 'door' else name
            for (x, y, z, f, info) in lst:
                self.anchors.setdefault(name, []).append((x + ox, y + oy, z + oz, f, dict(info)))
        for (x, z), b in other.piles.items():
            self.piles[(x + ox, z + oz)] = b
        for (x, y, z, f) in other.doors:
            self.doors.append((x + ox, y + oy, z + oz, f))
        for (x, y, z) in other.entries:
            self.entries.append((x + ox, y + oy, z + oz))
        for (x, y, z, f) in other.features:
            self.features.append((x + ox, y + oy, z + oz, f))
        for (x, z), h in other.hill.items():
            self.hill[(x + ox, z + oz)] = max(self.hill.get((x + ox, z + oz), h + oy), h + oy)

    def connect(self):
        """Joins fences, panes, bars and walls to their neighbours, as the game would."""
        for (x, y, z), s in list(self.blocks.items()):
            name, props = parse(s)
            sh = name.split(':')[1]
            fence = sh.endswith('_fence')
            pane = sh.endswith(PANES) or sh.endswith('_stained_glass_pane')
            wall = sh.endswith('_wall') and 'wall_' not in sh
            if not (fence or pane or wall):
                continue
            for side, (dx, dz) in SIDES.items():
                n = self.blocks.get((x + dx, y, z + dz))
                nname = short(n)
                joins = n is not None and n != 'minecraft:air' and (
                    is_full(n) or (fence and (nname.endswith('_fence') or nname.endswith('_fence_gate')))
                    or (pane and (nname.endswith(PANES) or nname.endswith('_stained_glass_pane') or (nname.endswith('_wall') and 'wall_' not in nname)))
                    or (wall and ((nname.endswith('_wall') and 'wall_' not in nname) or nname.endswith('_fence_gate') or nname.endswith(PANES)
                                  or nname.endswith('_stained_glass_pane'))))
                if wall:
                    props[side] = 'low' if joins else 'none'
                else:
                    props[side] = 'true' if joins else 'false'
            if wall:
                straight = (props['north'] != 'none') == (props['south'] != 'none') and (props['east'] != 'none') == (props['west'] != 'none') and \
                    ((props['north'] != 'none') != (props['east'] != 'none'))
                above = self.blocks.get((x, y + 1, z))
                props['up'] = 'false' if straight and (above is None or above == 'minecraft:air') else 'true'
            if 'waterlogged' not in props:
                props['waterlogged'] = 'false'
            self.blocks[(x, y, z)] = state(name, props)

    # --- out --------------------------------------------------------------------------------
    def bounds(self):
        xs = [p[0] for p in self.blocks]
        ys = [p[1] for p in self.blocks]
        zs = [p[2] for p in self.blocks]
        return min(xs), min(ys), min(zs), max(xs), max(ys), max(zs)

    def footprint(self):
        """The columns it stands on: every (x, z) with a block at or above its floor (y -1)."""
        return {(x, z) for (x, y, z), s in self.blocks.items() if y >= -1 and s != 'minecraft:air'}

    def air_columns(self):
        """Fills each column's empty cells from y 0 up to its highest block with air (see `auto_air`)."""
        tops = {}
        for (x, y, z), s in self.blocks.items():
            if s != 'minecraft:air':
                tops[(x, z)] = max(tops.get((x, z), -99), y)
        for (x, z), top in tops.items():
            for y in range(0, top + 1):
                if (x, y, z) not in self.blocks:
                    self.blocks[(x, y, z)] = 'minecraft:air'

    def commands(self, ox, oy, oz):
        """Commands placing it at (ox, oy, oz): runs along x of one block as one fill, strictly;
        solid blocks before what hangs on them."""
        cmds = []
        late = []
        by_row = {}
        for (x, y, z), s in self.blocks.items():
            if (x, y, z) in self.marks:
                continue
            by_row.setdefault((y, z), []).append((x, s))
        for (y, z), row in sorted(by_row.items()):
            row.sort()
            i = 0
            while i < len(row):
                x, s = row[i]
                j = i
                while j + 1 < len(row) and row[j + 1][1] == s and row[j + 1][0] == row[j][0] + 1:
                    j += 1
                attach = not is_full(s) and 'stairs' not in s and 'slab' not in s and 'air' not in s
                target = late if attach else cmds
                if j > i:
                    target.append(f'fill {ox + x} {oy + y} {oz + z} {ox + row[j][0]} {oy + y} {oz + z} {s} strict')
                else:
                    target.append(f'setblock {ox + x} {oy + y} {oz + z} {s} strict')
                i = j + 1
        for (x, y, z), m in sorted(self.marks.items()):
            s = self.blocks.get((x, y, z))
            if s is None:
                continue
            late.append(f'setblock {ox + x} {oy + y} {oz + z} {s}{snbt(s, m)} strict')
        for (x, y, z, ident, nbt) in self.entities:
            late.append(f'summon {ident} {ox + x + 0.5} {oy + y} {oz + z + 0.5}' + (f' {entity_snbt(nbt)}' if nbt else ''))
        for (x, y, z, f) in self.features:
            late.append(f'place feature {f} {ox + x} {oy + y} {oz + z}')
        return cmds + late

    def export(self):
        """The build as a template for the generator's library (see library.py)."""
        if self.auto_air:
            self.air_columns()
        x0, y0, z0, x1, y1, z1 = self.bounds()
        foot = sorted(self.footprint())
        return {
            'name': self.name, 'min': [x0, y0, z0], 'max': [x1, y1, z1],
            'blocks': self.blocks, 'marks': self.marks, 'entities': self.entities, 'anchors': self.anchors,
            'piles': self.piles, 'foundation': self.foundation, 'pads': self.pads, 'footprint': foot,
            'kind': self.kind, 'doors': self.doors,
        }


WOOD_NAMES = ('oak', 'spruce', 'birch', 'jungle', 'acacia', 'dark_oak', 'mangrove', 'cherry', 'pale_oak', 'poplar', 'bamboo', 'crimson', 'warped')
SOLID_OF = {'brick': 'bricks', 'stone_brick': 'stone_bricks', 'mossy_stone_brick': 'mossy_stone_bricks', 'mud_brick': 'mud_bricks',
            'resin_brick': 'resin_bricks', 'tuff_brick': 'tuff_bricks', 'deepslate_brick': 'deepslate_bricks', 'deepslate_tile': 'deepslate_tiles',
            'nether_brick': 'nether_bricks', 'red_nether_brick': 'red_nether_bricks', 'end_stone_brick': 'end_stone_bricks', 'quartz': 'quartz_block',
            'prismarine_brick': 'prismarine_bricks', 'polished_blackstone_brick': 'polished_blackstone_bricks', 'cinnabar_brick': 'cinnabar_bricks',
            'sulfur_brick': 'sulfur_bricks', 'smooth_stone': 'smooth_stone'}


def solid_of(stairs_or_slab):
    """The whole block a stair or slab is cut from."""
    n = short(stairs_or_slab)
    base = n[:-7] if n.endswith('_stairs') else n[:-5] if n.endswith('_slab') else n
    if base in WOOD_NAMES:
        return f'minecraft:{base}_planks'
    if base.endswith('_copper') or base.startswith('cut_') and 'copper' in base:
        return 'minecraft:' + base
    return 'minecraft:' + SOLID_OF.get(base, base)


def box_front(b):
    return b.rnd.choice(('minecraft:spruce_trapdoor', 'minecraft:dark_oak_trapdoor', 'minecraft:oak_trapdoor'))


def _text(t):
    return json.dumps(t)


def snbt(s, m):
    """A block entity's data as the game's SNBT, for a block state `s` and its mark `m`."""
    parts = []
    if 'loot' in m:
        parts.append(f'LootTable:{_text(m["loot"])}')
        if 'seed' in m:
            parts.append(f'LootTableSeed:{int(m["seed"])}L')
    if 'sign' in m:
        lines = ','.join(_text(t) for t in m['sign'])
        colour = m.get('colour') or 'black'
        if colour not in DYES:
            raise ValueError(f'no dye colour {colour!r}')
        glow = '1b' if m.get('glow') else '0b'
        parts.append(f'front_text:{{messages:[{lines}],color:"{colour}",has_glowing_text:{glow}}}')
        parts.append(f'back_text:{{messages:[{lines}],color:"{colour}",has_glowing_text:{glow}}}')
        parts.append('is_waxed:1b')
    if 'items' in m:
        items = []
        for slot, it in enumerate(m['items']):
            if it:
                ident, count = (it, 1) if isinstance(it, str) else it
                items.append(f'{{Slot:{slot}b,id:{_text(ident if ":" in ident else "minecraft:" + ident)},count:{count}}}')
        parts.append('Items:[' + ','.join(items) + ']')
    if 'book' in m:
        parts.append('Book:{id:"minecraft:writable_book",count:1}')
    if 'pot' in m:
        # Its sides (back, left, right, front, as the game's list had them); plain ones left out.
        sides = []
        for side, x in zip(('back', 'left', 'right', 'front'), m['pot']):
            ident = x if ':' in x else 'minecraft:' + x
            if ident != 'minecraft:brick':
                sides.append(f'{side}:{_text(ident)}')
        if sides:
            parts.append('sherds:{' + ','.join(sides) + '}')
    if 'patterns' in m:
        for c, p in m['patterns']:
            if p not in BANNER_PATTERNS:
                raise ValueError(f'no banner pattern {p!r}')
            if c not in DYES:
                raise ValueError(f'no dye colour {c!r}')
        pats = ','.join(f'{{color:"{c}",pattern:"minecraft:{p}"}}' for c, p in m['patterns'])
        parts.append(f'patterns:[{pats}]')
    return '{' + ','.join(parts) + '}' if parts else ''


# The game's dye colours: a sign's text and a banner's patterns take one (written into SNBT
# unquoted by anything else, so nothing else may get through).
DYES = {'white', 'orange', 'magenta', 'light_blue', 'yellow', 'lime', 'pink', 'gray', 'light_gray', 'cyan', 'purple', 'blue',
        'brown', 'green', 'red', 'black'}

# The game's banner patterns (its banner_pattern registry, 26.3).
BANNER_PATTERNS = {
    'base', 'square_bottom_left', 'square_bottom_right', 'square_top_left', 'square_top_right', 'stripe_bottom', 'stripe_top',
    'stripe_left', 'stripe_right', 'stripe_center', 'stripe_middle', 'stripe_downright', 'stripe_downleft', 'small_stripes', 'cross',
    'straight_cross', 'triangle_bottom', 'triangle_top', 'triangles_bottom', 'triangles_top', 'diagonal_left', 'diagonal_up_right',
    'diagonal_up_left', 'diagonal_right', 'circle', 'rhombus', 'half_vertical', 'half_horizontal', 'half_vertical_right',
    'half_horizontal_bottom', 'border', 'curly_border', 'gradient', 'gradient_up', 'bricks', 'globe', 'creeper', 'skull', 'flower',
    'mojang', 'piglin', 'flow', 'guster',
}


def entity_snbt(nbt):
    if isinstance(nbt, str):
        return nbt
    return '{' + ','.join(f'{k}:{v}' for k, v in nbt.items()) + '}'


def turn_props(props):
    """A block's properties turned a quarter clockwise."""
    p = dict(props)
    if 'facing' in p and p['facing'] in TURN:
        p['facing'] = TURN[p['facing']]
    if 'axis' in p and p['axis'] in ('x', 'z'):
        p['axis'] = 'z' if p['axis'] == 'x' else 'x'
    if 'rotation' in p:
        p['rotation'] = str((int(p['rotation']) + 4) % 16)
    if all(k in p for k in ('north', 'east', 'south', 'west')):
        p['east'], p['south'], p['west'], p['north'] = props['north'], props['east'], props['south'], props['west']
    if 'shape' in p:
        rails = {'north_south': 'east_west', 'east_west': 'north_south', 'ascending_north': 'ascending_east', 'ascending_east': 'ascending_south',
                 'ascending_south': 'ascending_west', 'ascending_west': 'ascending_north', 'north_east': 'south_east', 'south_east': 'south_west',
                 'south_west': 'north_west', 'north_west': 'north_east'}
        if p['shape'] in rails:
            p['shape'] = rails[p['shape']]
    return p


def turn_state(s, q=1):
    name, props = parse(s)
    for _ in range(q % 4):
        props = turn_props(props)
    return state(name, props)


# --- terrain for showroom sites --------------------------------------------------------------
def _hash(i, j, seed):
    h = (i * 374761393 + j * 668265263 + seed * 2246822519) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((h ^ (h >> 16)) & 0xFFFF) / 65535.0


def noise(x, z, scale, seed=0):
    """Smooth value noise in [0, 1], features about `scale` blocks across."""
    fx, fz = x / scale, z / scale
    i, j = int(fx // 1), int(fz // 1)
    tx, tz = fx - i, fz - j
    sx, sz = tx * tx * (3 - 2 * tx), tz * tz * (3 - 2 * tz)
    a, b_ = _hash(i, j, seed), _hash(i + 1, j, seed)
    c, d = _hash(i, j + 1, seed), _hash(i + 1, j + 1, seed)
    return (a + (b_ - a) * sx) + ((c + (d - c) * sx) - (a + (b_ - a) * sx)) * sz


def fbm(x, z, scale, seed=0, octaves=3):
    total, amp, norm = 0.0, 1.0, 0.0
    for o in range(octaves):
        total += amp * noise(x, z, scale / (2 ** o), seed + 17 * o)
        norm += amp
        amp *= 0.5
    return total / norm


def edge_fade(x, z, size=64, margin=10):
    """1 inside a plot, falling smoothly to 0 at its edges, so a site meets the flat ground."""
    d = min(x, z, size - 1 - x, size - 1 - z)
    t = max(0.0, min(1.0, d / margin))
    return t * t * (3 - 2 * t)


def ground(b, x, z, h, top, sub='minecraft:dirt', deep='minecraft:stone', soil=3):
    """A column of ground h blocks high from y 0: deep rock, `soil` of sub, `top` on top."""
    for y in range(0, h):
        b.set(x, y, z, top if y == h - 1 else sub if y >= h - 1 - soil else deep() if callable(deep) else deep)
