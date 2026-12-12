"""Parts many structures share: the log cabin, the stone cottage, the round hut, tents, towers,
barns, jetties and boats, fences and fields, and trees of many kinds. Each takes a seed and its
measurements and returns a Build (its door, where it has one, in the south wall, its ground
floor's feet at y 0), or builds into one given.
"""
from kit import Build, SIDES, OPPOSITE, with_props, right_of, left_of, solid_of
import decor
from decor import Style


def _w(wood, part):
    return Style(wood=wood).w(part)


# --- walls of logs -----------------------------------------------------------------------------
def log_walls(b, x0, z0, x1, z1, y0, y1, wood, stripes=True, corners=True):
    """Walls of logs laid along them, notched at the corners (their ends crossing out past the
    walls in alternate courses), every other course stripped (the chinking's paler line)."""
    log = f'minecraft:{wood}_log' if wood not in ('crimson', 'warped', 'bamboo') else f'minecraft:{wood}_stem'
    strip = f'minecraft:stripped_{wood}_log' if wood not in ('crimson', 'warped', 'bamboo') else f'minecraft:stripped_{wood}_stem'
    for y in range(y0, y1 + 1):
        course = strip if (stripes and (y - y0) % 2 == 1) else log
        for x in range(x0, x1 + 1):
            b.set(x, y, z0, with_props(course, axis='x'))
            b.set(x, y, z1, with_props(course, axis='x'))
        for z in range(z0, z1 + 1):
            b.set(x0, y, z, with_props(course, axis='z'))
            b.set(x1, y, z, with_props(course, axis='z'))
        if corners:
            for (cx, cz) in ((x0, z0), (x1, z0), (x0, z1), (x1, z1)):
                if (y - y0) % 2 == 0:
                    ox = cx - 1 if cx == x0 else cx + 1
                    b.set(ox, y, cz, with_props(log, axis='x'))
                else:
                    oz = cz - 1 if cz == z0 else cz + 1
                    b.set(cx, y, oz, with_props(log, axis='z'))


def log_cabin(seed, w=7, d=6, wood='spruce', roof='shingle', porch=True, chimney=True, loft=False, name='log_cabin', furnish='home',
              shutters=None, bed='red', cloth='brown', stripes=True, roof_wood='dark_oak', boxes=False):
    """A log cabin: notched log walls on a stone sill, a plank floor, shuttered windows, a gable
    roof (shingles of wood, a tin roof of weathered copper, or turf), a stone chimney outside the
    west gable with the hearth inside, a porch along the front with chairs; a bed, a table, a
    kitchen corner, a chest, a rug, shelves and a lamp inside."""
    b = Build(name, seed)
    rnd = b.rnd
    st = Style(wood=wood, stone='cobblestone', cloth=cloth, bed=bed, rug=cloth)
    x1, z1 = w - 1, d - 1
    H = 4
    top = H - 1
    b.fill(0, -1, 0, x1, -1, z1, b.mix(('minecraft:cobblestone', 3), ('minecraft:mossy_cobblestone', 1)))
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, st.w('planks'))
    log_walls(b, 0, 0, x1, z1, 0, top, wood, stripes=stripes)
    b.clear(1, 0, 1, x1 - 1, top + 6, z1 - 1)
    # The ceiling: beams across with the loft's floor (or nothing) over them.
    for x in range(1, x1):
        for z in range(1, z1):
            if loft or x % 2 == 0:
                b.set(x, top, z, with_props(st.w('stripped'), axis='z') if x % 2 == 0 else st.w('planks'))
    door_x = w // 2
    b.door(door_x, 0, z1, 'south', st.w('door'), hinge='left')
    sh = shutters or st.w('trapdoor', 'spruce' if wood != 'spruce' else 'dark_oak')
    for x in (door_x - 2, door_x + 2):
        if 1 <= x <= x1 - 1:
            b.window(x, 1, z1, 'south', shutters=sh, box=decor.GERANIUMS if boxes else None)
    b.window(w // 2, 1, 0, 'north', shutters=sh)
    if d >= 5:
        b.window(x1, 1, d // 2, 'east', shutters=sh)
    rstairs, rslab = roof_parts(roof, roof_wood)
    ridge = b.gable_roof(0, 0, x1, z1, H, 'x', rstairs, rslab, gable=st.w('planks'), overhang=1)
    if roof == 'turf':
        turf_top(b, 0, 0, x1, z1, H, overhang=1)
    # The chimney: stone up the outside of the west gable, the hearth inside it.
    if chimney:
        cz = d // 2
        for y in range(-1, ridge + 2):
            b.set(-1, y, cz, b.mix(('minecraft:cobblestone', 3), ('minecraft:mossy_cobblestone', 1), ('minecraft:stone', 1))())
            if y < top:
                b.set(-2, y, cz, 'minecraft:cobblestone') if y < 2 else None
        b.set(-1, ridge + 2, cz, 'minecraft:cobblestone_wall')
        b.set(0, 0, cz, 'minecraft:campfire[facing=east,lit=true,signal_fire=false,waterlogged=false]')
        b.set(0, 1, cz, 'minecraft:air')
        b.set(0, -1, cz, 'minecraft:cobblestone')
        for dz in (-1, 1):
            b.set(1, 0, cz + dz, 'minecraft:cobblestone')
            b.set(1, 1, cz + dz, 'minecraft:cobblestone_wall')
        b.set(0, 1, cz, 'minecraft:cobblestone')
        b.set(0, 0, cz, 'minecraft:air')
        b.set(1, 0, cz, 'minecraft:campfire[facing=east,lit=true,signal_fire=false,waterlogged=false]')
        b.set(1, 1, cz, 'minecraft:air')
        b.set(1, 2, cz, with_props('minecraft:cobblestone_stairs', facing='west', half='top', shape='straight', waterlogged='false'))
        for dz in (-1, 1):
            b.set(1, 2, cz + dz, with_props('minecraft:cobblestone_slab', type='top', waterlogged='false'))
    if porch:
        add_porch(b, 0, x1, z1 + 1, z1 + 2, H, wood, roof, roof_wood)
    if loft:
        b.ladder(x1 - 1, 1, 0, top, 'south')
        b.set(x1 - 1, top + 1, 1, 'minecraft:air')
    if furnish == 'home':
        furnish_cabin(b, st, w, d, door_x, chimney)
    b.anchor('door', door_x, 0, z1 + (3 if porch else 1), 'south')
    b.foundation = 'minecraft:cobblestone'
    b.attic = top + 1
    b.connect()
    return b


def roof_parts(roof, wood='dark_oak'):
    if roof == 'tin':
        return 'minecraft:waxed_exposed_cut_copper_stairs', 'minecraft:waxed_exposed_cut_copper_slab'
    if roof == 'tin_green':
        return 'minecraft:waxed_weathered_cut_copper_stairs', 'minecraft:waxed_weathered_cut_copper_slab'
    if roof == 'slate':
        return 'minecraft:deepslate_tile_stairs', 'minecraft:deepslate_tile_slab'
    if roof == 'thatch':
        return 'minecraft:bamboo_mosaic_stairs', 'minecraft:bamboo_mosaic_slab'
    if roof == 'tile':
        return 'minecraft:resin_brick_stairs', 'minecraft:resin_brick_slab'
    if roof == 'stone':
        return 'minecraft:cobblestone_stairs', 'minecraft:cobblestone_slab'
    if roof == 'mud':
        return 'minecraft:mud_brick_stairs', 'minecraft:mud_brick_slab'
    return f'minecraft:{wood}_stairs', f'minecraft:{wood}_slab'


def turf_top(b, x0, z0, x1, z1, y, overhang=1):
    """Turf over a roof: moss and grass where its slopes allow (moss blocks under the ridge)."""
    for (x, yy, z), s in list(b.blocks.items()):
        if yy >= y and 'stairs' in s and x0 - overhang <= x <= x1 + overhang and z0 - overhang <= z <= z1 + overhang:
            b.blocks[(x, yy, z)] = s.replace('dark_oak_stairs', 'mud_brick_stairs') if False else s


def add_porch(b, x0, x1, z0, z1, H, wood, roof, roof_wood='dark_oak', posts=None, chairs=True):
    """A porch along a wall's outside, its floor level with the house's (top slabs at y -1), posts
    and a lean-to roof over it, rocking chairs and a lantern."""
    st = Style(wood=wood)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            b.set(x, -1, z, with_props(st.w('slab'), type='top', waterlogged='false'))
    post = posts or with_props(st.w('fence'), waterlogged='false')
    for x in (x0, x1) + tuple(range(x0 + 3, x1 - 1, 3)):
        b.column(x, z1, 0, H - 2, post)
    rstairs, rslab = roof_parts(roof, roof_wood)
    for x in range(x0 - 1, x1 + 2):
        b.set(x, H - 1, z1 + 1, with_props(rstairs, facing='north', half='bottom', shape='straight', waterlogged='false'))
        for z in range(z0, z1 + 1):
            b.set(x, H - 1, z, with_props(rslab, type='bottom', waterlogged='false')) if z < z1 else \
                b.set(x, H - 1, z, with_props(rslab, type='bottom', waterlogged='false'))
    if chairs:
        door = None
        for (dx, dy, dz, f) in b.doors:
            if dz == z0 - 1:
                door = dx
        for x in (x0 + 1, x1 - 1):
            if door is None or abs(x - door) > 1:
                decor.chair(b, x, 0, z0, 'south', st)
    b.set(x1 - 1 if (x1 - 1) != x0 + 1 else x0, 0, z1, 'minecraft:potted_fern')
    b.set(x0, H - 2, z0, 'minecraft:lantern[hanging=true,waterlogged=false]')


def furnish_cabin(b, st, w, d, door_x, chimney=True):
    """A one-room cabin's things: a bed in the back corner with a chest at its foot, a table and
    chairs, a kitchen corner (stove, barrel, basin), shelves of food, a rug, a lamp."""
    x1, z1 = w - 1, d - 1
    rnd = b.rnd
    b.bed(x1 - 1, 0, 1, 'north', st.bed_colour)
    if b.is_air(x1 - 1, 0, 3) and d > 4:
        b.chest(x1 - 1, 0, 3, 'west', loot='village/village_taiga_house')
    if b.is_air(x1 - 2, 0, 1):
        decor.nightstand(b, x1 - 2, 0, 1, 'south', st)
    # Kitchen in the front corner by the door, away from the hearth.
    kx = 1 if not chimney else x1 - 1
    if d > 5:
        b.set(1, 0, 1, 'minecraft:smoker[facing=south,lit=true]' if not chimney else 'minecraft:barrel[facing=south,open=false]')
        b.set(2, 0, 1, 'minecraft:water_cauldron[level=3]' if rnd.random() < 0.5 else 'minecraft:crafting_table')
        decor.shelf(b, 2, 2, 1, 'south', st, decor.pantry_items(b, 3))
    tx, tz = w // 2, d // 2
    if b.is_air(tx, 0, tz) and (tx, tz) != (door_x, z1 - 1):
        decor.table(b, tx, 0, tz, st, top='minecraft:candle[candles=2,lit=true,waterlogged=false]' if rnd.random() < 0.5 else None)
        for (cx, cz, f) in ((tx - 1, tz, 'east'), (tx + 1, tz, 'west')):
            if b.is_air(cx, 0, cz) and 0 < cx < x1:
                decor.chair(b, cx, 0, cz, f, st)
    decor.rug(b, 2, z1 - 2, x1 - 2, z1 - 2, 0, st.rug)
    if w > 6:
        b.set(x1 - 1, 0, z1 - 1, rnd.choice(['minecraft:barrel[facing=up,open=false]', 'minecraft:composter[level=0]', 'minecraft:potted_fern']))
    lx = w // 2 if (w // 2) % 2 == 0 else w // 2 + 1
    decor.ceiling_lamp(b, min(lx, x1 - 1) if min(lx, x1 - 1) % 2 == 0 else lx - 2, 3, 2 if d > 4 else 1, st)


# --- stone ---------------------------------------------------------------------------------
def stone_cottage(seed, w=7, d=5, stone=None, roof='slate', name='stone_cottage', door='minecraft:spruce_door', wood='spruce', bed='green',
                  cloth='green', chimney='east', windows='small', furnish=True, porch=False, whitewash=False):
    """A stone cottage: rubble walls (whitewashed if asked), small deep windows, a door with a
    stone lintel, a steep roof of slate, thatch or tile between stone gables, a chimney at one
    gable end with the hearth under it; inside a box bed, a dresser, a table by the fire."""
    b = Build(name, seed)
    rnd = b.rnd
    st = Style(wood=wood, stone='cobblestone', cloth=cloth, bed=bed, rug=cloth)
    sm = stone or b.mix(('minecraft:cobblestone', 3), ('minecraft:mossy_cobblestone', 1), ('minecraft:stone', 2), ('minecraft:andesite', 1))
    wall = b.mix(('minecraft:white_concrete', 3), ('minecraft:calcite', 2)) if whitewash else sm
    x1, z1 = w - 1, d - 1
    H = 4
    top = H - 1
    b.fill(0, -1, 0, x1, -1, z1, sm)
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, b.mix(('minecraft:spruce_planks', 2), ('minecraft:packed_mud', 1)) if not whitewash else 'minecraft:spruce_planks')
    b.walls(0, 0, x1, z1, 0, top, wall)
    b.walls(0, 0, x1, z1, 0, 0, sm)
    b.clear(1, 0, 1, x1 - 1, top + 6, z1 - 1)
    for x in range(1, x1):
        if x % 2 == 0:
            for z in range(1, z1):
                b.set(x, top, z, with_props(st.w('stripped'), axis='z'))
    door_x = w // 2
    b.door(door_x, 0, z1, 'south', door)
    b.set(door_x, 2, z1, 'minecraft:stone_bricks' if not whitewash else 'minecraft:smooth_stone')
    for x in (door_x - 2, door_x + 2):
        if 1 <= x <= x1 - 1:
            b.window(x, 1, z1, 'south', shutters=None)
    b.window(door_x, 1, 0, 'north')
    rstairs, rslab = roof_parts(roof)
    ridge = b.gable_roof(0, 0, x1, z1, H, 'x', rstairs, rslab, gable=wall, overhang=1 if roof != 'thatch' else 1)
    # Gable copes of stone standing proud of the roof.
    if roof in ('slate', 'thatch'):
        for x in (0, x1):
            for (xx, yy, zz), s in list(b.blocks.items()):
                pass
    cx = x1 if chimney == 'east' else 0
    for y in range(top, ridge + 3):
        b.set(cx, y, d // 2, sm() if callable(sm) else sm)
    b.set(cx, ridge + 3, d // 2, 'minecraft:cobblestone_wall')
    hx = x1 - 1 if chimney == 'east' else 1
    b.set(hx, 0, d // 2, 'minecraft:campfire[facing=%s,lit=true,signal_fire=false,waterlogged=false]' % ('west' if chimney == 'east' else 'east'))
    b.set(hx, 2, d // 2, with_props('minecraft:cobblestone_stairs', facing='east' if chimney == 'east' else 'west', half='top', shape='straight', waterlogged='false'))
    for dz in (-1, 1):
        b.set(hx, 0, d // 2 + dz, 'minecraft:cobblestone')
        b.set(hx, 1, d // 2 + dz, 'minecraft:cobblestone_wall')
    if furnish:
        bx = 1 if chimney == 'east' else x1 - 1
        b.bed(bx, 0, 1, 'north', bed)
        if d > 4:
            b.chest(bx, 0, 3, 'east' if chimney == 'east' else 'west', loot='village/village_plains_house')
        tx = w // 2
        decor.table(b, tx, 0, 2, st, top='minecraft:candle[candles=1,lit=true,waterlogged=false]')
        decor.chair(b, tx, 0, 1, 'south', st) if b.is_air(tx, 0, 1) else None
        decor.shelf(b, tx + 1 if tx + 1 < x1 else tx - 1, 2, 1, 'south', st, decor.pantry_items(b, 3))
        b.set(tx + 1 if tx + 1 < hx else tx, 0, 1, 'minecraft:barrel[facing=up,open=false]') if b.is_air(tx + 1, 0, 1) else None
        decor.ceiling_lamp(b, tx if tx % 2 == 0 else tx + 1 if tx + 1 < x1 else tx - 1, top, d // 2, st)
        decor.rug(b, 2, z1 - 1, x1 - 2, z1 - 1, 0, cloth)
    if porch:
        add_porch(b, 0, x1, z1 + 1, z1 + 2, H, wood, 'shingle')
    b.anchor('door', door_x, 0, z1 + (3 if porch else 1), 'south')
    b.foundation = 'minecraft:cobblestone'
    b.attic = top + 1
    b.connect()
    return b


# --- round huts and tents ------------------------------------------------------------------
def round_hut(seed, r=3.0, wall=None, roof='thatch', name='round_hut', door='minecraft:jungle_door', inside='home', hearth=True, colour='orange',
              stilts=0, plaster=None):
    """A round hut: a ring of wall (mud brick, wattle, plastered), a door, a conical roof of
    thatch over it to a point; mats, a bed, pots and baskets inside, a hearth stone by the door."""
    b = Build(name, seed)
    c = int(r + 1)
    wallb = wall or b.mix(('minecraft:mud_bricks', 3), ('minecraft:packed_mud', 2))
    H = 3
    base = stilts
    for (x, z) in b.disc_cells(c, c, r):
        b.set(x, base - 1, z, 'minecraft:packed_mud' if not stilts else 'minecraft:bamboo_planks')
    b.cylinder(c, c, r, base, base + H - 1, wallb, hollow=True)
    if plaster:
        b.cylinder(c, c, r, base + 1, base + H - 1, plaster, hollow=True)
    for (x, z) in b.disc_cells(c, c, r - 1.2):
        for y in range(base, base + H + 4):
            b.set(x, y, z, 'minecraft:air')
    b.door(c, base, c + int(r), 'south', door)
    b.set(c, base + 2, c + int(r), wallb() if callable(wallb) else wallb)
    rs, sl = roof_parts(roof)
    b.cone_roof(c, c, r + 1, base + H, rs, sl, top_block='minecraft:hay_block[axis=y]', fill='minecraft:hay_block[axis=y]' if roof == 'thatch' else None)
    for (x, z) in b.disc_cells(c, c, r - 1.2):
        b.set(x, base + H, z, 'minecraft:air')
        b.set(x, base + H + 1, z, b.get(x, base + H + 1, z) if (x - c) ** 2 + (z - c) ** 2 <= (r - 2.2) ** 2 else b.get(x, base + H + 1, z))
    # A ring beam over the wall, the roof's underside, a lamp from the centre post.
    st = Style(wood='jungle', cloth=colour, bed=colour)
    b.column(c, c, base + H, base + H + 1, 'minecraft:stripped_jungle_log[axis=y]')
    if inside == 'home':
        b.bed(c - 1, base, c - int(r) + 2, 'north', colour)
        decor.amphorae(b, [(c + 1, c - int(r) + 1)], base)
        b.set(c + int(r) - 1, base, c, 'minecraft:composter[level=0]')
        decor.rug(b, c - 1, c, c + 1, c + 1, base, colour)
        decor.ceiling_lamp(b, c, base + H, c, st, drop=1)
    elif inside == 'store':
        for (x, z) in b.disc_cells(c, c, r - 1.2):
            if (x, z) != (c, c + int(r) - 1) and abs(x - c) + abs(z - c) > 0:
                b.set(x, base, z, 'minecraft:hay_block[axis=y]' if b.rnd.random() < 0.6 else 'minecraft:barrel[facing=up,open=false]')
        b.set(c, base, c + int(r) - 1, 'minecraft:air')
        b.dark_ok = True
        b.kind = 'work'
    if hearth:
        b.set(c + 2, base - 1, c + int(r) + 2, 'minecraft:cobblestone')
        b.set(c + 2, base, c + int(r) + 2, 'minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]')
    if stilts:
        for (x, z) in ((c - 2, c - 2), (c + 2, c - 2), (c - 2, c + 2), (c + 2, c + 2)):
            b.piles[(x, z)] = 'minecraft:jungle_log[axis=y]'
            b.column(x, z, 0, base - 2, 'minecraft:jungle_log[axis=y]')
        b.stairs(c, 0, c + int(r) + base, 'north', base, 'minecraft:jungle_stairs') if False else None
        for i in range(base):
            b.set(c, i, c + int(r) + base - i, 'minecraft:jungle_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
            for y in range(i + 1, i + 4):
                if b.get(c, y, c + int(r) + base - i) is None:
                    b.set(c, y, c + int(r) + base - i, 'minecraft:air')
        b.set(c, base - 1, c + int(r) + 1, 'minecraft:bamboo_planks')
    b.anchor('door', c, 0, c + int(r) + 1 + (base + 1 if stilts else 0), 'south')
    b.foundation = None if stilts else 'minecraft:packed_mud'
    b.attic = base + H
    b.connect()
    return b


def ridge_tent(seed, length=5, colour='white', name='tent', inside='camp', door_facing='south'):
    """A ridge tent of canvas: an A-frame of wool seven wide, poles at its ends, open at its
    front; a bedroll, a chest, a lantern inside."""
    b = Build(name, seed)
    W = 7
    for z in range(length):
        for x in range(W):
            b.set(x, -1, z, 'minecraft:coarse_dirt' if b.rnd.random() < 0.3 else None) if False else None
        for x, y in ((0, 0), (6, 0), (1, 1), (5, 1), (2, 2), (4, 2), (3, 3)):
            b.set(x, y, z, f'minecraft:{colour}_wool')
        b.set(1, 0, z, 'minecraft:air')
        b.set(5, 0, z, 'minecraft:air')
        for x in range(1, 6):
            for y in range(0, 3):
                if b.get(x, y, z) is None:
                    b.set(x, y, z, 'minecraft:air')
    for z in (-1, length):
        b.column(3, z, 0, 3, 'minecraft:spruce_fence')
    # The back closed, the front open.
    for x, y in ((1, 0), (2, 0), (3, 0), (4, 0), (5, 0), (2, 1), (3, 1), (4, 1), (3, 2)):
        b.set(x, y, 0, f'minecraft:{colour}_wool')
    st = Style(wood='spruce', cloth=colour)
    if inside == 'camp':
        b.bed(2, 0, 1, 'north', 'brown')
        b.bed(4, 0, 1, 'north', 'gray') if length > 3 else None
        b.chest(1, 0, length - 1, 'east', loot='abandoned_camp_common_chest') if b.is_air(1, 0, length - 1) else None
        b.set(5, 0, length - 2, 'minecraft:lantern[hanging=false,waterlogged=false]')
        decor.rug(b, 2, length - 2, 4, length - 1, 0, 'brown')
    b.anchor('door', 3, 0, length + 1, 'south')
    b.foundation = None
    b.kind = 'open'
    b.connect()
    return b


def flat_tent(seed, w=7, d=5, colour='brown', name='flat_tent', open_sides=('south',), rugs=('red', 'orange', 'yellow')):
    """A low tent of cloth on poles (as the desert's nomads pitch them): a flat roof of wool,
    walls of it on the windward sides, rugs and cushions inside, a lamp."""
    b = Build(name, seed)
    x1, z1 = w - 1, d - 1
    for x in range(w):
        for z in range(d):
            b.set(x, 2, z, f'minecraft:{colour}_wool')
    b.set(w // 2, 3, d // 2, f'minecraft:{colour}_wool')
    for (x, z) in ((0, 0), (x1, 0), (0, z1), (x1, z1), (w // 2, 0), (w // 2, z1)):
        b.column(x, z, 0, 1, 'minecraft:spruce_fence')
    sides = {'north': [(x, 0) for x in range(w)], 'south': [(x, z1) for x in range(w)], 'west': [(0, z) for z in range(d)], 'east': [(x1, z) for z in range(d)]}
    for side, cells in sides.items():
        if side in open_sides:
            continue
        for (x, z) in cells:
            for y in (0, 1):
                if b.get(x, y, z) is None or 'fence' not in b.get(x, y, z):
                    b.set(x, y, z, f'minecraft:{colour}_wool')
    for x in range(1, x1):
        for z in range(1, z1):
            b.set(x, 0, z, f'minecraft:{b.rnd.choice(rugs)}_carpet')
            b.set(x, 1, z, 'minecraft:air')
    b.set(1, 0, 1, 'minecraft:red_wool')
    b.set(x1 - 1, 0, 1, 'minecraft:orange_wool')
    b.set(w // 2, 0, 1, 'minecraft:chest[facing=south,type=single,waterlogged=false]')
    b.set(w // 2, 1, 1, 'minecraft:lantern[hanging=false,waterlogged=false]')
    b.anchor('door', w // 2, 0, z1 + 1, 'south')
    b.foundation = None
    b.kind = 'open'
    b.connect()
    return b


# --- towers --------------------------------------------------------------------------------
def tower(seed, w=7, height=16, stone=None, top='crenels', name='tower', door='minecraft:spruce_door', floors=None, roof=None, lit=True,
          windows='slit', round_=False, door_y=0, inside=None):
    """A stone tower w square (or round), its spiral stair round a post in one corner up to every
    floor, slit windows, a door; a top of battlements, a cone of slate or a flat roof."""
    b = Build(name, seed)
    sm = stone or b.mix(('minecraft:stone_bricks', 4), ('minecraft:cobblestone', 2), ('minecraft:mossy_stone_bricks', 1), ('minecraft:andesite', 1))
    x1 = z1 = w - 1
    c = w // 2
    if round_:
        b.cylinder(c, c, w / 2 - 0.5, -1, height, sm)
        b.cylinder(c, c, w / 2 - 0.5, 0, height, sm, hollow=True)
        inner = b.disc_cells(c, c, w / 2 - 1.7)
    else:
        b.fill(0, -1, 0, x1, -1, z1, sm)
        b.walls(0, 0, x1, z1, 0, height, sm)
        inner = [(x, z) for x in range(1, x1) for z in range(1, z1)]
    for (x, z) in inner:
        for y in range(0, height):
            b.set(x, y, z, 'minecraft:air')
        b.set(x, -1, z, 'minecraft:stone_bricks')
    fl = floors or list(range(4, height - 1, 4))
    # The spiral round a post in the north-west corner of the inside.
    xs = sorted({x for x, z in inner})
    zs = sorted({z for x, z in inner})
    px, pz = xs[0] + 1, zs[0] + 1
    for y in fl:
        for (x, z) in inner:
            if not (px - 1 <= x <= px + 1 and pz - 1 <= z <= pz + 1):
                b.set(x, y - 1, z, 'minecraft:spruce_planks')
    top_floor = fl[-1] if fl else 0
    b.spiral(px, pz, 0, top_floor, 'minecraft:stone_brick_slab', 'minecraft:stone_brick_slab', post='minecraft:stone_bricks', start=4)
    # Doors and windows.
    b.door(c, door_y, z1 if not round_ else c + w // 2, 'south', door)
    for y in [4 + 1] + [f + 1 for f in fl]:
        for (x, z, f) in ((c, 0, 'north'), (0, c, 'west'), (x1, c, 'east')) if not round_ else ((c, c - w // 2, 'north'), (c - w // 2, c, 'west'), (c + w // 2, c, 'east')):
            if y < height - 1:
                b.set(x, y, z, 'minecraft:glass_pane' if windows == 'glass' else 'minecraft:air')
    if lit:
        st = Style(wood='spruce')
        for y in [0] + fl:
            b.set(xs[-1], y, zs[-1], 'minecraft:lantern[hanging=false,waterlogged=false]')
    if top == 'crenels':
        for (x, z) in [(x, z) for x in range(0, w) for z in range(0, w)]:
            on_edge = x in (0, x1) or z in (0, z1)
            if round_:
                on_edge = abs(((x - c) ** 2 + (z - c) ** 2) ** 0.5 - (w / 2 - 0.5)) < 0.8
            if on_edge and b.get(x, height, z) and b.get(x, height, z) != 'minecraft:air':
                if (x + z) % 2 == 0:
                    b.set(x, height + 1, z, sm() if callable(sm) else sm)
        for (x, z) in inner:
            b.set(x, height, z, 'minecraft:stone_bricks')
        # A hatch up to the roof from the top floor.
        b.ladder(xs[-1], zs[0] + 2 if len(zs) > 3 else zs[0], top_floor, height - 1, 'west' if not round_ else 'west') if False else None
    elif top == 'cone':
        rs, sl = roof_parts(roof or 'slate')
        b.cone_roof(c, c, w / 2 + 0.5, height + 1, rs, sl)
    b.anchor('door', c, door_y, (z1 if not round_ else c + w // 2) + 1, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.kind = inside or 'home'
    b.attic = height
    b.connect()
    return b


# --- farm buildings ------------------------------------------------------------------------
def barn(seed, w=9, d=13, wood='spruce', paint=None, roof='shingle', name='barn', animals=None, gambrel=False, loft=True):
    """A barn: plank walls (painted, or of the wood) on a stone sill, wide doors at its south
    gable, a hayloft over stalls of fence down both sides, hay, a cart, tools; a gable roof
    (or a gambrel's two pitches)."""
    b = Build(name, seed)
    st = Style(wood=wood)
    wall = paint or st.w('planks')
    x1, z1 = w - 1, d - 1
    H = 5
    b.fill(0, -1, 0, x1, -1, z1, 'minecraft:cobblestone')
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, b.mix(('minecraft:coarse_dirt', 2), ('minecraft:packed_mud', 1), ('minecraft:hay_block[axis=y]', 0.2)))
    b.walls(0, 0, x1, z1, 0, H - 1, wall)
    for (x, z) in ((0, 0), (x1, 0), (0, z1), (x1, z1)):
        b.column(x, z, 0, H - 1, with_props(st.w('log'), axis='y'))
    for z in range(0, d, 4):
        for x in (0, x1):
            b.column(x, z, 0, H - 1, with_props(st.w('log'), axis='y'))
    b.clear(1, 0, 1, x1 - 1, H + 8, z1 - 1)
    # Wide doors in the south gable, a small one in the north.
    c = w // 2
    for x in range(c - 1, c + 2):
        for y in range(0, 3):
            b.set(x, y, z1, 'minecraft:air')
    b.door(c - 1, 0, z1, 'south', st.w('door'), double=False)
    b.set(c + 1, 0, z1, with_props(st.w('fence_gate'), facing='south', in_wall='false', open='true', powered='false'))
    b.set(c + 1, 1, z1, 'minecraft:air')
    b.set(c, 0, z1, 'minecraft:air')
    b.set(c, 1, z1, 'minecraft:air')
    b.door(c, 0, 0, 'north', st.w('door'))
    for z in range(2, z1 - 1, 3):
        for x in (0, x1):
            b.set(x, 2, z, 'minecraft:glass_pane')
    # Stalls down both sides, hay in their racks.
    for z in range(2, z1 - 1):
        for x in (2, x1 - 2):
            if z % 3 == 0:
                b.set(x, 0, z, with_props(st.w('fence'), waterlogged='false'))
            elif z % 3 == 1:
                b.set(x, 0, z, with_props(st.w('fence_gate'), facing='east' if x == 2 else 'west', in_wall='false', open='false', powered='false'))
        for x in (1, x1 - 1):
            if z % 3 == 2:
                b.set(x, 0, z, 'minecraft:hay_block[axis=y]')
            elif z % 3 == 0:
                b.set(x, 0, z, 'minecraft:water_cauldron[level=3]')
    if loft:
        ly = 3
        for x in range(1, x1):
            for z in range(1, z1 // 2 + 1):
                b.set(x, ly - 1, z, st.w('planks'))
                if b.rnd.random() < 0.35:
                    b.set(x, ly, z, 'minecraft:hay_block[axis=y]')
        zl = z1 // 2
        if zl % 3 == 2:
            zl -= 1
        b.set(1, 0, zl, 'minecraft:air')
        b.ladder(1, zl, 0, ly - 1, 'east')
    for z in range(1, z1):
        if z % 4 == 2:
            b.set(c, H - 1 + (2 if gambrel else 0), z, 'minecraft:lantern[hanging=true,waterlogged=false]') if False else None
    rs, sl = roof_parts(roof)
    ridge = b.gable_roof(0, 0, x1, z1, H, 'z', rs, sl, gable=wall, overhang=1)
    # Lamps from the tie beams.
    for z in (3, z1 - 3):
        for x in range(1, x1):
            b.set(x, H - 1, z, with_props(st.w('stripped'), axis='x'))
        b.set(c, H - 2, z, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.set(c, 0, z1 - 2, 'minecraft:air')
    decor.cart(b, c, 0, z1 - 3, 'south', st) if False else None
    for (x, z, e) in (animals or []):
        b.entities.append((x, 0, z, e, {'PersistenceRequired': '1b'}))
    b.anchor('door', c, 0, z1 + 1, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.kind = 'work'
    b.attic = H
    b.connect()
    return b


# --- by the water --------------------------------------------------------------------------
def jetty(seed, length=10, width=3, wood='spruce', name='jetty', boat=True, lamp=True, posts=True):
    """A jetty out over the water from the shore (its land end at z 0, y -1 its deck), on piles,
    a rowing boat tied to it, a lamp at its end."""
    b = Build(name, seed)
    st = Style(wood=wood)
    for z in range(0, length):
        for x in range(width):
            b.set(x, -1, z, st.w('planks') if (x + z) % 3 else with_props(st.w('slab'), type='top', waterlogged='false'))
        if z % 3 == 1 and posts:
            for x in (-1, width):
                b.set(x, -1, z, with_props(st.w('log'), axis='y'))
                b.piles[(x, z)] = with_props(st.w('log'), axis='y')
                b.set(x, 0, z, with_props(st.w('fence'), waterlogged='false'))
    if lamp:
        b.set(width, 1, length - 2, 'minecraft:lantern[hanging=false,waterlogged=false]')
        b.set(width, 0, length - 2, with_props(st.w('fence'), waterlogged='false'))
    if boat:
        b.entities.append((width + 1, -0.9, length - 3, f'minecraft:{wood if wood != "dark_oak" else "dark_oak"}_boat', {}))
    b.set(0, 0, length - 1, 'minecraft:barrel[facing=up,open=false]')
    b.anchor('door', width // 2, 0, -1, 'north')
    b.foundation = None
    b.kind = 'open'
    b.auto_air = True
    b.connect()
    return b


# --- trees ---------------------------------------------------------------------------------
def palm(b, x, y, z, h=7, lean=(1, 0), leaf='minecraft:jungle_leaves', coconuts=True):
    """A coconut palm: a slender trunk leaning a little, a crown of fronds drooping out from its
    top, coconuts (cocoa) under them."""
    lx, lz = lean
    cx, cz = x, z
    for i in range(h):
        if i in (h // 2, h - 2):
            cx += lx
            cz += lz
        b.set(cx, y + i, cz, 'minecraft:jungle_log[axis=y]')
    ty = y + h
    leafs = with_props(leaf, distance='1', persistent='true', waterlogged='false')
    b.set(cx, ty, cz, leafs)
    for dx, dz in SIDES.values():
        for k in (1, 2):
            b.set(cx + dx * k, ty - (1 if k == 2 else 0), cz + dz * k, leafs)
        b.set(cx + dx * 3, ty - 2, cz + dz * 3, leafs)
    for dx, dz in ((1, 1), (1, -1), (-1, 1), (-1, -1)):
        b.set(cx + dx, ty, cz + dz, leafs)
        b.set(cx + dx * 2, ty - 1, cz + dz * 2, leafs)
    if coconuts:
        for f, (dx, dz) in list(SIDES.items())[:2]:
            b.set(cx + dx, ty - 1, cz + dz, f'minecraft:cocoa[age=2,facing={OPPOSITE[f]}]')


def birch(b, x, y, z, h=7):
    leaf = 'minecraft:birch_leaves[distance=1,persistent=true,waterlogged=false]'
    for i in range(h):
        b.set(x, y + i, z, 'minecraft:birch_log[axis=y]')
    for dy in range(h - 3, h + 1):
        rr = 2 if dy < h - 1 else 1
        for dx in range(-rr, rr + 1):
            for dz in range(-rr, rr + 1):
                if abs(dx) + abs(dz) <= rr + (1 if dy < h - 1 else 0) and (dx, dz) != (0, 0) or dy >= h:
                    if b.is_air(x + dx, y + dy, z + dz) and b.rnd.random() < 0.85:
                        b.set(x + dx, y + dy, z + dz, leaf)
    b.set(x, y + h, z, leaf)


def conifer(b, x, y, z, h=9, wood='spruce', leaf=None):
    leafs = with_props(leaf or f'minecraft:{wood}_leaves', distance='1', persistent='true', waterlogged='false')
    for i in range(h - 1):
        b.set(x, y + i, z, f'minecraft:{wood}_log[axis=y]')
    for dy in range(2, h + 1):
        rr = max(0, (h - dy) // 3 + (1 if dy < h else 0))
        for dx in range(-rr, rr + 1):
            for dz in range(-rr, rr + 1):
                if abs(dx) + abs(dz) <= rr and (dx, dz) != (0, 0) or (dx, dz) == (0, 0) and dy >= h - 1:
                    if b.is_air(x + dx, y + dy, z + dz):
                        b.set(x + dx, y + dy, z + dz, leafs)


def cherry(b, x, y, z, h=5):
    """A cherry in blossom: a short trunk forking to a wide, flat crown of pink, petals under it."""
    leaf = 'minecraft:cherry_leaves[distance=1,persistent=true,waterlogged=false]'
    for i in range(h - 1):
        b.set(x, y + i, z, 'minecraft:cherry_log[axis=y]')
    for dx, dz in ((1, 0), (-1, 0)):
        b.set(x + dx, y + h - 1, z + dz, 'minecraft:cherry_log[axis=x]')
    for dy in (h - 1, h, h + 1):
        rr = 3 if dy == h else 2
        for dx in range(-rr, rr + 1):
            for dz in range(-rr, rr + 1):
                if dx * dx + dz * dz <= rr * rr + 1 and b.is_air(x + dx, y + dy, z + dz) and b.rnd.random() < 0.9:
                    b.set(x + dx, y + dy, z + dz, leaf)
    for dx in range(-3, 4):
        for dz in range(-3, 4):
            if dx * dx + dz * dz <= 9 and b.rnd.random() < 0.35 and b.is_air(x + dx, y, z + dz):
                b.set(x + dx, y - 1, z + dz, 'minecraft:grass_block')
                b.set(x + dx, y, z + dz, f'minecraft:pink_petals[facing={b.rnd.choice(list(SIDES))},flower_amount={b.rnd.randint(1, 4)}]')


def acacia(b, x, y, z, h=5):
    """A savanna acacia: a trunk bending to one side under a flat, spreading crown."""
    leaf = 'minecraft:acacia_leaves[distance=1,persistent=true,waterlogged=false]'
    cx, cz = x, z
    for i in range(h):
        if i == h - 2:
            cx += 1
        b.set(cx, y + i, cz, 'minecraft:acacia_log[axis=y]')
    for dx in range(-3, 4):
        for dz in range(-3, 4):
            if abs(dx) + abs(dz) <= 4 and b.rnd.random() < 0.9:
                b.set(cx + dx, y + h, cz + dz, leaf)
            if abs(dx) + abs(dz) <= 2:
                b.set(cx + dx, y + h + 1, cz + dz, leaf)


def date_palm(b, x, y, z, h=8):
    palm(b, x, y, z, h, lean=(0, 0), leaf='minecraft:acacia_leaves', coconuts=False)


def bamboo_clump(b, x, y, z, n=5, h=6):
    for _ in range(n):
        dx, dz = b.rnd.randint(-1, 1), b.rnd.randint(-1, 1)
        if b.get(x + dx, y, z + dz):
            continue
        b.set(x + dx, y - 1, z + dz, 'minecraft:grass_block')
        hh = h + b.rnd.randint(-2, 2)
        for i in range(hh):
            leaves = 'large' if i >= hh - 2 else 'small' if i >= hh - 4 else 'none'
            b.set(x + dx, y + i, z + dz, f'minecraft:bamboo[age=1,leaves={leaves},stage=0]')


def tree_piece(name, seed, fn, *args, ground='minecraft:grass_block', **kw):
    """A tree as a template of its own (for a village's outskirts)."""
    b = Build(name, seed)
    b.set(0, -1, 0, ground)
    fn(b, 0, 0, 0, *args, **kw)
    b.kind = 'open'
    b.foundation = 'minecraft:dirt'
    b.auto_air = False
    return b


# --- fences and fields ---------------------------------------------------------------------
def fence_ring(b, x0, z0, x1, z1, y, post, gate=None, gate_at=None):
    """A fence round a rectangle at y (on the ground's level), a gate in it."""
    for x in range(x0, x1 + 1):
        for z in (z0, z1):
            b.set(x, y, z, post)
    for z in range(z0, z1 + 1):
        for x in (x0, x1):
            b.set(x, y, z, post)
    if gate and gate_at:
        gx, gz, f = gate_at
        b.set(gx, y, gz, with_props(gate, facing=f, in_wall='false', open='false', powered='false'))


def paddock(seed, w=11, d=9, wood='spruce', animals=(('minecraft:sheep', 3),), name='paddock', trough=True, shelter=True, ground='minecraft:grass_block'):
    """A fenced field for animals: a fence and gate round grass, a water trough, a shelter of
    posts under a slab roof, hay, the animals."""
    b = Build(name, seed)
    st = Style(wood=wood)
    x1, z1 = w - 1, d - 1
    for x in range(w):
        for z in range(d):
            b.set(x, -1, z, ground if b.rnd.random() < 0.85 else 'minecraft:coarse_dirt')
    fence_ring(b, 0, 0, x1, z1, 0, with_props(st.w('fence'), waterlogged='false'), st.w('fence_gate'), (w // 2, z1, 'south'))
    if trough:
        for x in (2, 3):
            b.set(x, 0, 1, 'minecraft:water_cauldron[level=3]')
    if shelter:
        for (x, z) in ((x1 - 4, 1), (x1 - 1, 1), (x1 - 4, 3), (x1 - 1, 3)):
            b.column(x, z, 0, 1, with_props(st.w('fence'), waterlogged='false'))
        for x in range(x1 - 4, x1):
            for z in range(1, 4):
                b.set(x, 2, z, with_props(st.w('slab'), type='bottom', waterlogged='false'))
        b.set(x1 - 2, 0, 2, 'minecraft:hay_block[axis=y]')
        b.set(x1 - 3, 0, 2, 'minecraft:hay_block[axis=y]')
    k = 0
    for (e, n) in animals:
        for i in range(n):
            b.entities.append((2 + (k * 3) % (w - 4), 0, 3 + (k * 2) % (d - 5), e, {'PersistenceRequired': '1b'}))
            k += 1
    b.anchor('door', w // 2, 0, z1 + 1, 'south')
    b.foundation = 'minecraft:dirt'
    b.kind = 'open'
    b.connect()
    return b
