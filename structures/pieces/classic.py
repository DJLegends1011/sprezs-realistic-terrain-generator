"""The structures first shown in the showroom, rebuilt as templates for the generator, their
faults mended: the fire lookout (a stair that climbs its tower in a square spiral to the cab),
the alpine rifugio, the Highland castle (a spiral stair up its tower house to the roof walk),
the mountain shrine, the Arctic research station (steps that meet its doors), the abandoned
mine and the lighthouses.
"""
from kit import Build, SIDES, OPPOSITE, with_props, right_of, left_of
import decor
from decor import Style
import parts


# --- the fire lookout ------------------------------------------------------------------------
def fire_lookout(seed=103, cabin=True):
    """A fire lookout on a summit: a timber tower 7 square, its legs braced in stages; a stair
    climbing its inside in a square spiral (three steps a side, a landing at each corner) to the
    cab on top: windows all round under propped shutters, a catwalk outside, the fire finder on
    its stand in the middle, a cot, a stove, a desk with the radio and the log; a hipped roof
    with a lightning rod. The ranger's cabin at its foot."""
    b = Build('fire_lookout', seed)
    st = Style(wood='spruce', stone='cobblestone', cloth='green', bed='green')
    leg = 'minecraft:stripped_spruce_log[axis=y]'
    girt_x = 'minecraft:stripped_spruce_log[axis=x]'
    girt_z = 'minecraft:stripped_spruce_log[axis=z]'
    N = 6  # the tower's legs on a 7 by 7 square, x and z 0 to 6
    cab = 15  # the cab's floor (feet at 15: its floor blocks at 14)
    for x, z in ((0, 0), (N, 0), (0, N), (N, N)):
        b.set(x, -1, z, 'minecraft:stone_bricks')
        b.column(x, z, 0, cab - 1, leg)
    for gy in (3, 7, 11):
        for i in range(1, N):
            b.set(i, gy, 0, girt_x)
            b.set(i, gy, N, girt_x)
            b.set(0, gy, i, girt_z)
            b.set(N, gy, i, girt_z)
    # Braces: fences climbing each face between the girts.
    for (y0, y1) in ((0, 3), (3, 7), (7, 11), (11, 14)):
        for i in range(1, 3):
            yy = y0 + i
            if yy < y1:
                for (x, z) in ((i, 0), (N - i, N), (0, N - i), (N, i)):
                    if b.is_air(x, yy, z):
                        b.set(x, yy, z, 'minecraft:spruce_fence')
    # The stair: round the inside ring (x, z 1 to 5), three steps a side, a landing at each
    # corner, turning clockwise (seen from above) from the south-west corner.
    sides = [((2, 5), (3, 5), (4, 5), 'east', (5, 5)), ((5, 4), (5, 3), (5, 2), 'north', (5, 1)),
             ((4, 1), (3, 1), (2, 1), 'west', (1, 1)), ((1, 2), (1, 3), (1, 4), 'south', (1, 5))]
    y = 0
    k = 0
    landings = []
    while y + 3 <= cab:
        a, bb, c, f, corner = sides[k % 4]
        for i, (x, z) in enumerate((a, bb, c)):
            b.set(x, y + i, z, f'minecraft:spruce_stairs[facing={f},half=bottom,shape=straight,waterlogged=false]')
            for h in range(1, 3):
                if b.get(x, y + i + h, z) is None:
                    b.set(x, y + i + h, z, 'minecraft:air')
            # A rail on the well's side.
            wx, wz = x + (0 if f in ('east', 'west') else (1 if x == 1 else -1)), z + ((1 if z == 1 else -1) if f in ('east', 'west') else 0)
            if 2 <= wx <= 4 and 2 <= wz <= 4 and b.is_air(wx, y + i + 1, wz):
                b.set(wx, y + i + 1, wz, 'minecraft:spruce_fence')
        y += 3
        cx, cz = corner
        b.set(cx, y - 1, cz, 'minecraft:spruce_planks')
        landings.append((cx, y, cz))
        k += 1
    top_y = y  # the last landing's feet
    # The cab's floor at the landing's level, and the catwalk round it.
    fy = top_y - 1
    for x in range(-2, N + 3):
        for z in range(-2, N + 3):
            if b.get(x, fy, z) is None or 'stairs' not in b.get(x, fy, z):
                b.set(x, fy, z, 'minecraft:spruce_planks')
    for x in range(-2, N + 3, 4):
        for z in (-2, N + 2):
            decor.stair(b, x, fy - 1, z, 'south' if z < 0 else 'north', 'minecraft:spruce_stairs', half='top')
    # The well's opening for the last flight, railed.
    # The floor is open over the last flight's first steps and the landing below them (else
    # its edge is in the way of a head stepping up), a rail round the opening.
    last_side = sides[(k - 1) % 4]
    a, bb, c, f, corner = last_side
    before = sides[(k - 2) % 4][4]
    dx, dz = SIDES[f]
    for (x, z) in (before, a, bb):
        b.set(x, fy, z, 'minecraft:air')
    for (x, z) in (before, a, bb):
        ix, iz = x + (0 if dx else (1 if x == 1 else -1)), z + ((1 if z == 1 else -1) if dx else 0)
        if b.get(ix, fy, iz) and b.is_air(ix, top_y, iz):
            b.set(ix, top_y, iz, 'minecraft:spruce_fence')
    cy = top_y
    for x in range(-2, N + 3):
        for z in range(-2, N + 3):
            if x in (-2, N + 2) or z in (-2, N + 2):
                b.set(x, cy, z, 'minecraft:spruce_fence')
    # The cab: walls of plank to the sill, windows all round, the door out to the catwalk.
    b.walls(0, 0, N, N, cy, cy, 'minecraft:spruce_planks')
    b.walls(0, 0, N, N, cy + 1, cy + 2, 'minecraft:glass_pane')
    for x, z in ((0, 0), (N, 0), (0, N), (N, N)):
        b.column(x, z, cy, cy + 2, leg)
    b.walls(0, 0, N, N, cy + 3, cy + 3, 'minecraft:spruce_planks')
    b.door(N, cy, 3, 'east', 'minecraft:spruce_door')
    for x in range(1, N):
        b.set(x, cy + 3, -1, 'minecraft:spruce_trapdoor[facing=north,half=top,open=false,powered=false,waterlogged=false]')
        b.set(x, cy + 3, N + 1, 'minecraft:spruce_trapdoor[facing=south,half=top,open=false,powered=false,waterlogged=false]')
        b.set(-1, cy + 3, x, 'minecraft:spruce_trapdoor[facing=west,half=top,open=false,powered=false,waterlogged=false]')
        b.set(N + 1, cy + 3, x, 'minecraft:spruce_trapdoor[facing=east,half=top,open=false,powered=false,waterlogged=false]')
    for x in range(1, N):
        for z in range(1, N):
            b.set(x, cy + 3, z, 'minecraft:spruce_planks')
    b.hip_roof(0, 0, N, N, cy + 4, 'minecraft:dark_oak_stairs', 'minecraft:dark_oak_slab', overhang=1, fill='minecraft:dark_oak_planks')
    b.set(3, cy + 8, 3, 'minecraft:lightning_rod[facing=up,powered=false,waterlogged=false]') if b.get(3, cy + 7, 3) else None
    # Inside the cab: the fire finder on its stand, a stool, a cot, a stove and its flue, the desk.
    b.set(3, cy, 3, 'minecraft:cartography_table')
    b.set(3, cy, 2, 'minecraft:spruce_trapdoor[facing=north,half=top,open=false,powered=false,waterlogged=false]')
    b.bed(5, cy, 1, 'north', 'green')
    b.set(1, cy, 1, 'minecraft:furnace[facing=south,lit=true]')
    b.set(1, cy + 1, 1, 'minecraft:iron_bars')
    b.set(1, cy + 2, 1, 'minecraft:iron_bars')
    b.set(1, cy, 5, 'minecraft:lectern[facing=east,has_book=true,powered=false]')
    b.mark(1, cy, 5, book=True)
    b.set(5, cy, 4, 'minecraft:barrel[facing=up,open=false]')
    b.set(5, cy + 1, 4, 'minecraft:lever[face=floor,facing=north,powered=false]')
    b.set(1, cy, 3, 'minecraft:water_cauldron[level=3]')
    decor.ceiling_lamp(b, 3, cy + 3, 4, st)
    b.npc('lookout_ranger', 3, cy, 4, 'north')
    # A lamp at each landing.
    for (lx, ly, lz) in landings[:-1]:
        b.set(lx, ly + 2, lz, 'minecraft:lantern[hanging=false,waterlogged=false]') if False else None
    for gy in (3, 7, 11):
        b.set(3, gy - 1, 0, 'minecraft:lantern[hanging=true,waterlogged=false]')
        b.set(3, gy - 1, N, 'minecraft:lantern[hanging=true,waterlogged=false]')
    # The ranger's cabin at the foot, its porch facing the tower's way in.
    if cabin:
        c = parts.log_cabin(seed + 1, 7, 6, wood='spruce', roof='tin_green', porch=True, chimney=True, name='ranger_cabin')
        b.place(c, 10, 0, -2)
        b.sign(9, 0, 4, ['', 'FIRE LOOKOUT', 'Elev. 1240 m', ''], rotation=12, wall=False)
        b.set(9, -1, 4, 'minecraft:coarse_dirt')
    # A path of gravel from the cabin's porch to the stair's foot.
    for x in range(1, 13):
        b.set(x, -1, 7, 'minecraft:gravel' if b.rnd.random() < 0.8 else 'minecraft:coarse_dirt')
    b.set(1, -1, 6, 'minecraft:gravel')
    b.anchor('door', 3, 0, 8, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.kind = 'open'
    b.attic = cy + 4
    b.connect()
    return b


# --- the alpine rifugio ---------------------------------------------------------------------
def rifugio(seed=97):
    """A rifugio on a high pass: a ground floor of rough stone under two storeys of timber, a
    broad shingled roof, balconies of geraniums all along the front; the stube within (long
    tables, the great tiled stove, the bar of barrels), stairs up to the dormitories of bunks;
    a terrace of tables in front, a flagpole, a trough, firewood under the eaves, the sign."""
    b = Build('rifugio', seed)
    st = Style(wood='spruce', stone='cobblestone', cloth='red', bed='red', wood2='dark_oak')
    rough = b.mix(('minecraft:cobblestone', 3), ('minecraft:stone', 2), ('minecraft:andesite', 2), ('minecraft:mossy_cobblestone', 1))
    W, D, H = 13, 9, 4
    x1, z1 = W - 1, D - 1
    top = 3 * H - 1
    b.fill(0, -1, 0, x1, -1, z1, rough)
    b.walls(0, 0, x1, z1, 0, H - 1, rough)
    for k in (1, 2):
        y = k * H
        b.walls(0, 0, x1, z1, y - 1, y - 1, 'minecraft:dark_oak_planks')
        b.walls(0, 0, x1, z1, y, y + H - 2, 'minecraft:spruce_planks')
        for x, z in ((0, 0), (x1, 0), (0, z1), (x1, z1)):
            b.column(x, z, y - 1, y + H - 2, 'minecraft:spruce_log[axis=y]')
        for x in range(0, W, 4):
            b.column(x, 0, y, y + H - 2, 'minecraft:spruce_log[axis=y]')
            b.column(x, z1, y, y + H - 2, 'minecraft:spruce_log[axis=y]')
    b.clear(1, 0, 1, x1 - 1, top - 1, z1 - 1)
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, 'minecraft:spruce_planks')
    for k in (1, 2):
        for x in range(1, x1):
            for z in range(1, z1):
                b.set(x, k * H - 1, z, 'minecraft:dark_oak_planks' if z % 3 else 'minecraft:stripped_dark_oak_log[axis=x]')
    for x in range(1, x1):
        for z in range(1, z1):
            b.set(x, top, z, 'minecraft:spruce_planks')
    # The door and windows: small and deep in the stone, wider in the timber, boxes of geraniums.
    b.door(6, 0, z1, 'south', 'minecraft:dark_oak_door', double=False)
    b.set(6, 2, z1, 'minecraft:stone_bricks')
    for x in (2, 4, 9, 11):
        b.window(x, 1, z1, 'south', shutters='minecraft:dark_oak_trapdoor', height=1)
        b.window(x, 1, 0, 'north', shutters='minecraft:dark_oak_trapdoor', height=1)
    for z in (3, 5):
        b.window(0, 1, z, 'west', shutters='minecraft:dark_oak_trapdoor')
        b.window(x1, 1, z, 'east', shutters='minecraft:dark_oak_trapdoor')
    for k in (1, 2):
        y = k * H + 1
        for x in (2, 5, 7, 10):
            b.window(x, y, 0, 'north', shutters='minecraft:dark_oak_trapdoor', height=2)
        for z in (2, 6):
            b.window(0, y, z, 'west', shutters='minecraft:dark_oak_trapdoor', height=2, box=decor.GERANIUMS)
            b.window(x1, y, z, 'east', shutters='minecraft:dark_oak_trapdoor', height=2, box=decor.GERANIUMS)
    # The balconies along the front: a floor on brackets, a rail of fence, boxes of geraniums on it.
    for k in (1, 2):
        y = k * H
        for x in range(1, x1):
            b.set(x, y - 1, z1 + 1, 'minecraft:spruce_slab[type=top,waterlogged=false]')
            b.set(x, y, z1 + 2, 'minecraft:spruce_fence') if False else None
        for x in range(0, W):
            b.set(x, y - 1, z1 + 2, 'minecraft:spruce_slab[type=top,waterlogged=false]')
            b.set(x, y, z1 + 2, 'minecraft:spruce_fence')
            if x % 2 == 1:
                b.set(x, y + 1, z1 + 2, b.rnd.choice(['minecraft:potted_red_tulip', 'minecraft:potted_poppy', 'minecraft:potted_red_tulip']))
        for x in (0, x1):
            b.set(x, y, z1 + 1, 'minecraft:spruce_fence')
        for x in range(1, x1, 3):
            decor.stair(b, x, y - 2, z1 + 1, 'north', 'minecraft:spruce_stairs', half='top')
        b.door(6, y, z1, 'south', 'minecraft:spruce_door')
        for x in (3, 9):
            b.window(x, y + 1, z1, 'south', shutters='minecraft:dark_oak_trapdoor', height=2)
    # The roof: broad and shallow, its eaves far out; a chimney from the stove.
    b.gable_roof(0, 0, x1, z1, top + 1, 'x', 'minecraft:dark_oak_stairs', 'minecraft:dark_oak_slab', gable='minecraft:spruce_planks', overhang=2)
    for y in range(0, top + 7):
        b.set(2, y, 2, 'minecraft:bricks') if y >= top else None
    b.set(2, top + 7, 2, 'minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]')
    # The stube: long tables and benches, the tiled stove in the corner, the bar by the stairs.
    for (z0,) in ((2,), (5,)):
        decor.long_table(b, 3, z0, 7, z0, 0, st, chairs=True, cloth=None, things=['minecraft:candle[candles=2,lit=true,waterlogged=false]', 'minecraft:flower_pot', 'minecraft:cake[bites=1]'])
    for y in (0, 1):
        for (x, z) in ((1, 1), (2, 1), (1, 2), (2, 2)):
            b.set(x, y, z, 'minecraft:white_glazed_terracotta[facing=north]' if y == 1 else 'minecraft:bricks')
    b.set(2, 2, 2, 'minecraft:bricks')
    b.set(3, 0, 1, 'minecraft:campfire[facing=south,lit=true,signal_fire=false,waterlogged=false]') if False else None
    for y in range(2, top):
        b.set(2, y, 2, 'minecraft:bricks')
    b.set(1, 0, 3, 'minecraft:smoker[facing=east,lit=true]')
    for z in range(1, 5):
        b.set(x1 - 3, 0, z, 'minecraft:barrel[facing=west,open=false]' if z % 2 else 'minecraft:spruce_planks')
        b.set(x1 - 3, 1, z, b.rnd.choice(['minecraft:brewing_stand[has_bottle_0=true,has_bottle_1=false,has_bottle_2=true]', 'minecraft:candle[candles=3,lit=true,waterlogged=false]', 'minecraft:air']))
    decor.shelf(b, x1 - 1, 2, 2, 'west', st, ['bread', 'cooked_porkchop', 'honey_bottle'])
    decor.shelf(b, x1 - 1, 2, 3, 'west', st, ['milk_bucket', 'potion', 'glass_bottle'])
    b.npc('hut_keeper', x1 - 2, 0, 3, 'west')
    for (lx, lz) in ((4, 3), (8, 3), (5, 6)):
        decor.ceiling_lamp(b, lx, H - 1, lz, st)
    # Stairs up at the east end, a rail round their well, rooms above.
    for k in range(2):
        y0 = k * H
        b.stairs(x1 - 1, y0, 7 - 0, 'north', H, 'minecraft:spruce_stairs') if k == 0 else b.stairs(x1 - 2, y0, 7, 'north', H, 'minecraft:spruce_stairs')
    for z in range(4, 8):
        if b.is_air(x1 - 2, H, z):
            b.set(x1 - 2, H, z, 'minecraft:spruce_fence')
    for z in range(4, 8):
        if b.is_air(x1 - 3, 2 * H, z):
            b.set(x1 - 3, 2 * H, z, 'minecraft:spruce_fence')
    # The dormitories: bunks along the back, lockers (barrels), a washstand, lamps.
    for k in (1, 2):
        y = k * H
        for bx in range(1, x1 - 3, 2):
            if b.is_air(bx, y, 1) and b.is_air(bx, y, 2):
                b.bed(bx, y, 1, 'north', 'red' if k == 1 else 'white')
                if b.is_air(bx, y, 3):
                    b.set(bx, y, 3, 'minecraft:barrel[facing=south,open=false]' if bx % 4 == 1 else 'minecraft:chest[facing=south,type=single,waterlogged=false]')
        decor.rug(b, 2, 5, x1 - 5, 6, y, 'red' if k == 1 else 'green', 'white')
        b.set(1, y, z1 - 1, 'minecraft:water_cauldron[level=3]')
        for (lx, lz) in ((3, 3), (7, 3), (5, 6)):
            decor.ceiling_lamp(b, lx, y + H - 1 if k == 1 else top, lz, st)
    # The terrace in front: flagstones, tables under umbrellas, the flagpole, the trough.
    for x in range(-3, W + 3):
        for z in range(z1 + 1, z1 + 8):
            b.set(x, -1, z, b.mix(('minecraft:stone_bricks', 2), ('minecraft:cobblestone', 2), ('minecraft:andesite', 1))())
    for tx in (1, 5, 9):
        decor.dining(b, tx, 0, z1 + 5, st, seats=4, top=None)
        b.set(tx, 1, z1 + 5, 'minecraft:spruce_fence')
        b.set(tx, 2, z1 + 5, 'minecraft:spruce_fence')
        for dx, dz in ((0, 0), (1, 0), (-1, 0), (0, 1), (0, -1)):
            b.set(tx + dx, 3, z1 + 5 + dz, 'minecraft:red_wool' if (dx + dz) % 2 == 0 else 'minecraft:white_wool')
    b.column(W + 1, z1 + 2, 0, 7, 'minecraft:stripped_birch_log[axis=y]')
    b.set(W + 1, 8, z1 + 2, 'minecraft:lightning_rod[facing=up,powered=false,waterlogged=false]')
    for y, c in ((6, 'green'), (5, 'white'), (4, 'red')):
        pass
    b.set(W + 1, 7, z1 + 3, 'minecraft:green_wall_banner[facing=south]') if False else None
    decor.banner(b, W + 1, 6, z1 + 3, 'south', 'white', [('green', 'stripe_left'), ('red', 'stripe_right')])
    for x in (-3, -2, -1):
        b.set(x, 0, z1 + 2, 'minecraft:stripped_spruce_log[axis=x]')
    b.set(-2, 0, z1 + 2, 'minecraft:water_cauldron[level=3]')
    decor.woodpile(b, -2, 0, 1, 'z', 6, 2, 'spruce')
    b.sign(6, 0, z1 + 7, ['RIFUGIO', 'Passo Lagazuoi', '2752 m', ''], rotation=0, wall=False)
    b.npc('mountain_guide', 3, 0, z1 + 3, 'south')
    b.anchor('door', 6, 0, z1 + 8, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.attic = top + 1
    b.connect()
    return b


# --- the Highland castle ---------------------------------------------------------------------
def loch_castle(seed=73):
    """A Highland castle (after Eilean Donan): a curtain wall round a courtyard, broken here and
    there, ivy on it; a gatehouse; a tower house of five storeys, a spiral stair in its corner
    turret from the kitchen up through the great hall and the laird's chamber to the roof walk
    behind its battlements; crow-stepped gables, slate roof; a well, a stable, a garden."""
    b = Build('loch_castle', seed)
    st = Style(wood='dark_oak', stone='stone_brick', cloth='blue', bed='blue')
    m = b.mix(('minecraft:stone_bricks', 5), ('minecraft:mossy_stone_bricks', 2), ('minecraft:cracked_stone_bricks', 2), ('minecraft:cobblestone', 1),
              ('minecraft:andesite', 1))
    # The curtain wall: 25 by 23, 6 high with a walk on it.
    X1, Z1 = 24, 22
    for x in range(0, X1 + 1):
        for z in range(0, Z1 + 1):
            b.set(x, -1, z, 'minecraft:grass_block' if b.rnd.random() < 0.7 else 'minecraft:mossy_cobblestone')
    for x in range(0, X1 + 1):
        for z in range(0, Z1 + 1):
            if x in (0, X1) or z in (0, Z1):
                gap = (z == 0 and 15 <= x <= 17) or (x == X1 and 6 <= z <= 8)
                hgt = 6 if not gap else 2 + (x + z) % 2
                b.column(x, z, -1, hgt - 1, m)
                if not gap:
                    b.set(x, hgt, z, m() if (x + z) % 2 == 0 else 'minecraft:stone_brick_slab[type=bottom,waterlogged=false]')
    for (x, z) in ((15, -1), (16, -2), (17, -1), (X1 + 1, 7), (X1 + 2, 6)):
        b.set(x, -1, z, 'minecraft:cobblestone')
        b.set(x, 0, z, 'minecraft:cobblestone_slab[type=bottom,waterlogged=false]')
    for x in range(2, X1 - 1, 5):
        decor.ivy(b, x, 1, 5, -1, 'south')
        decor.ivy(b, x + 2, 1, 5, Z1 + 1, 'north')
    for z in range(3, Z1 - 1, 6):
        decor.ivy(b, -1, 1, 5, z, 'east')
    # The gatehouse in the south wall: an arch, a portcullis half raised, towers either side.
    gx = 12
    for x in range(gx - 3, gx + 4):
        for z in range(Z1 - 1, Z1 + 2):
            b.column(x, z, -1, 8, m)
    for x in range(gx - 1, gx + 2):
        for z in range(Z1 - 1, Z1 + 2):
            b.column(x, z, 0, 3, 'minecraft:air')
            b.set(x, -1, z, 'minecraft:cobblestone')
    for x in range(gx - 1, gx + 2):
        b.set(x, 3, Z1, 'minecraft:iron_bars')
    decor.stair(b, gx - 1, 3, Z1 + 1, 'east', 'minecraft:stone_brick_stairs', half='top')
    decor.stair(b, gx + 1, 3, Z1 + 1, 'west', 'minecraft:stone_brick_stairs', half='top')
    for x in range(gx - 3, gx + 4):
        if (x - gx) % 2 == 0:
            b.set(x, 9, Z1 - 1, m())
            b.set(x, 9, Z1 + 1, m())
    for x in (gx - 2, gx + 2):
        decor.wall_lamp(b, x, 1, Z1 + 2, 'south', st) if False else None
    b.set(gx - 2, 2, Z1 + 2, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.set(gx - 2, 3, Z1 + 2, 'minecraft:dark_oak_fence')
    b.set(gx + 2, 2, Z1 + 2, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.set(gx + 2, 3, Z1 + 2, 'minecraft:dark_oak_fence')
    decor.banner(b, gx, 5, Z1 + 2, 'south', 'blue', [('white', 'cross'), ('yellow', 'border')])
    # The tower house: 11 by 9 at the court's north-west, five storeys.
    kx0, kz0, kx1, kz1 = 2, 2, 12, 10
    H = 4
    floors = 5
    top = floors * H
    for x in range(kx0, kx1 + 1):
        for z in range(kz0, kz1 + 1):
            if x in (kx0, kx1) or z in (kz0, kz1):
                b.column(x, z, -1, top, m)
            else:
                b.column(x, z, 0, top, 'minecraft:air')
                b.set(x, -1, z, 'minecraft:stone_bricks')
    for k in range(1, floors):
        for x in range(kx0 + 1, kx1):
            for z in range(kz0 + 1, kz1):
                b.set(x, k * H - 1, z, 'minecraft:dark_oak_planks' if k < 3 else 'minecraft:spruce_planks')
    for x in range(kx0 + 1, kx1):
        for z in range(kz0 + 1, kz1):
            b.set(x, top, z, 'minecraft:stone_bricks')
    # The stair turret: a spiral round a post inside the tower's south-east corner.
    sx, sz = kx1 - 2, kz1 - 2
    b.spiral(sx, sz, 0, top + 1, 'minecraft:stone_brick_slab', 'minecraft:stone_brick_slab', post='minecraft:stone_bricks', start=6)
    for y in range(0, top + 1):
        for (x, z) in ((sx - 1, sz - 1), (sx, sz - 1), (sx + 1, sz - 1), (sx - 1, sz), (sx - 1, sz + 1)):
            pass
    # Rails round the stair's shaft on each floor.
    for k in range(1, floors):
        y = k * H
        for (x, z) in ((sx - 2, sz - 1), (sx - 2, sz), (sx - 2, sz + 1), (sx - 1, sz - 2), (sx, sz - 2), (sx + 1, sz - 2)):
            if b.is_air(x, y, z) and b.get(x, y - 1, z) and 'planks' in b.get(x, y - 1, z):
                b.set(x, y, z, 'minecraft:dark_oak_fence')
    # Open the rails where the stair lands on each floor: the step at the floor's height.
    for k in range(1, floors + 1):
        y = k * H
        for (x, z) in ((sx - 2, sz - 1), (sx - 2, sz), (sx - 2, sz + 1), (sx - 1, sz - 2), (sx, sz - 2), (sx + 1, sz - 2)):
            # The ring cell beside it, at this floor's height.
            rx, rz = x + (1 if x == sx - 2 else 0), z + (1 if z == sz - 2 else 0)
            s = b.get(rx, y - 1, rz)
            if s and 'slab' in s and 'type=top' in s:
                b.set(x, y, z, 'minecraft:air')
    b.door(6, 0, kz1, 'south', 'minecraft:dark_oak_door')
    b.set(6, 2, kz1, 'minecraft:chiseled_stone_bricks')
    for k in range(floors):
        y = k * H + 1
        for x in (4, 8):
            b.set(x, y, kz0, 'minecraft:glass_pane')
            b.set(x, y + 1, kz0, 'minecraft:glass_pane' if k else 'minecraft:iron_bars')
            if not (k == 0):
                b.set(x, y, kz1, 'minecraft:glass_pane')
                b.set(x, y + 1, kz1, 'minecraft:glass_pane')
        for z in (5,):
            b.set(kx0, y, z, 'minecraft:glass_pane')
            b.set(kx0, y + 1, z, 'minecraft:glass_pane')
    # The battlements and the roof walk; a slate roof between crow-stepped gables over its middle.
    for x in range(kx0, kx1 + 1):
        for z in range(kz0, kz1 + 1):
            if (x in (kx0, kx1) or z in (kz0, kz1)) and (x + z) % 2 == 0:
                b.set(x, top + 1, z, m())
    rz0, rz1 = kz0 + 2, kz1 - 3
    ridge = b.gable_roof(kx0 + 2, rz0, kx1 - 4, rz1, top + 1, 'x', 'minecraft:deepslate_tile_stairs', 'minecraft:deepslate_tile_slab', gable=m, overhang=0)
    for x in (kx0 + 2, kx1 - 4):
        for i in range(0, ridge - top):
            b.set(x, top + 2 + i, rz0 + i, 'minecraft:stone_brick_slab[type=bottom,waterlogged=false]')
            b.set(x, top + 2 + i, rz1 - i, 'minecraft:stone_brick_slab[type=bottom,waterlogged=false]')
        b.column(x, (rz0 + rz1) // 2, ridge, ridge + 2, 'minecraft:stone_bricks')
    for x in range(kx0 + 3, kx1 - 4):
        for z in range(rz0 + 1, rz1):
            for y in range(top + 1, ridge):
                if b.get(x, y, z) is None:
                    b.set(x, y, z, 'minecraft:air')
    # The stair's cap house on the roof: walls round its head, a door out onto the walk, a roof.
    for x in range(sx - 2, sx + 3):
        for z in range(sz - 2, sz + 3):
            edge = x in (sx - 2, sx + 2) or z in (sz - 2, sz + 2)
            for y in range(top + 1, top + 4):
                if edge and x <= kx1 and z <= kz1:
                    b.set(x, y, z, m())
            if x <= kx1 and z <= kz1:
                b.set(x, top + 4, z, 'minecraft:deepslate_tile_slab[type=bottom,waterlogged=false]')
    b.door(sx - 2, top + 1, sz, 'west', 'minecraft:dark_oak_door')
    b.set(sx, top + 3, sz, 'minecraft:lantern[hanging=true,waterlogged=false]') if False else None
    # Corner turrets corbelled out, conical slate caps.
    for (tx, tz) in ((kx0, kz0), (kx1, kz0), (kx0, kz1)):
        b.cylinder(tx, tz, 1, top - 3, top + 1, m)
        b.set(tx, top - 4, tz, 'minecraft:stone_brick_stairs[facing=north,half=top,shape=straight,waterlogged=false]')
        b.cone_roof(tx, tz, 1.6, top + 2, 'minecraft:deepslate_tile_stairs', 'minecraft:deepslate_tile_slab')
    # Inside: the vaulted kitchen below, the great hall, the laird's chamber, a solar, a store.
    y = 0
    b.set(kx0 + 1, 0, kz0 + 1, 'minecraft:smoker[facing=south,lit=true]')
    decor.fireplace(b, kx0 + 4, 0, kz0 + 1, 'south', st, top + 2, wide=True)
    decor.long_table(b, kx0 + 2, 6, kx0 + 5, 6, 0, st, chairs=False, things=['minecraft:cake[bites=3]', 'minecraft:flower_pot', 'minecraft:barrel[facing=up,open=false]'])
    for x in (kx0 + 1, kx0 + 2):
        b.set(x, 0, kz1 - 1, 'minecraft:barrel[facing=north,open=false]')
    decor.shelf(b, kx0 + 1, 2, kz0 + 3, 'east', st, ['bread', 'cooked_mutton', 'cooked_salmon'])
    y = H
    decor.long_table(b, kx0 + 2, 5, kx0 + 6, 5, y, st, chairs=True, cloth=None, things=['minecraft:candle[candles=3,lit=true,waterlogged=false]', 'minecraft:flower_pot'])
    decor.fireplace(b, kx0 + 4, y, kz0 + 1, 'south', st, top + 2, wide=True)
    for z in (4, 7):
        decor.banner(b, kx0 + 1, y + 2, z, 'east', 'blue', [('white', 'cross')])
    decor.ceiling_lamp(b, kx0 + 3, 2 * H - 1, 5, st)
    decor.ceiling_lamp(b, kx0 + 6, 2 * H - 1, 5, st)
    b.npc('laird', kx0 + 4, y, 7, 'north')
    y = 2 * H
    decor.bedroom_bed(b, kx0 + 1, y, kz0 + 1, 'north', st, colour='blue', side='right')
    decor.wardrobe(b, kx0 + 1, y, kz1 - 2, 'east', st, width=1)
    decor.rug(b, kx0 + 2, kz0 + 4, kx0 + 5, kz1 - 2, y, 'blue', 'white')
    decor.bookcase(b, kx0 + 4, y, kz0 + 1, 'south', length=3, height=2)
    y = 3 * H
    decor.bookcase(b, kx0 + 1, y, kz0 + 1, 'south', length=4, height=2)
    decor.table(b, kx0 + 3, y, kz0 + 4, st, top='minecraft:candle[candles=2,lit=true,waterlogged=false]')
    decor.chair(b, kx0 + 3, y, kz0 + 5, 'north', st)
    b.set(kx0 + 1, y, kz1 - 1, 'minecraft:loom[facing=east]')
    y = 4 * H
    for x in range(kx0 + 1, kx0 + 5):
        b.set(x, y, kz0 + 1, 'minecraft:barrel[facing=up,open=false]' if x % 2 else 'minecraft:chest[facing=south,type=single,waterlogged=false]')
    b.chest(kx0 + 1, y, kz1 - 1, 'north', loot='woodland_mansion')
    for k in range(floors):
        decor.ceiling_lamp(b, kx0 + 3, (k + 1) * H - 1 if k < floors - 1 else top, kz1 - 2, st)
    # The court: a well, a stable along the east wall, a herb garden.
    decor.well(b, 18, 0, 14, Style(wood='dark_oak', stone='cobblestone'), roof='minecraft:deepslate_tile_stairs', roof_slab='minecraft:deepslate_tile_slab')
    for z in range(2, 9):
        b.set(X1 - 1, 0, z, 'minecraft:hay_block[axis=y]' if z % 3 == 0 else 'minecraft:air')
        b.set(X1 - 4, 0, z, 'minecraft:dark_oak_fence' if z % 3 else 'minecraft:air')
        for x in range(X1 - 4, X1):
            b.set(x, 3, z, 'minecraft:dark_oak_slab[type=bottom,waterlogged=false]')
    b.column(X1 - 4, 2, 0, 2, 'minecraft:dark_oak_fence')
    b.column(X1 - 4, 8, 0, 2, 'minecraft:dark_oak_fence')
    b.entities.append((X1 - 2, 0, 5, 'minecraft:horse', {'PersistenceRequired': '1b'}))
    decor.flower_bed(b, 15, 3, 19, 6, 0, flowers=['minecraft:lilac', 'minecraft:allium', 'minecraft:blue_orchid', 'minecraft:oxeye_daisy'], edge='minecraft:stone_brick_slab[type=bottom,waterlogged=false]')
    b.anchor('door', gx, 0, Z1 + 2, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.attic = top + 2
    b.connect()
    return b


# --- the mountain shrine ---------------------------------------------------------------------
TORII = 'minecraft:polished_cinnabar'


def torii(b, x, z, y=0, w=5, h=5):
    """A torii gate across x - w//2 .. x + w//2 at z: two vermilion pillars, the tie beam (nuki),
    the black top beam (kasagi) with its ends lifted."""
    l, r = x - w // 2, x + w // 2
    for px in (l + 1, r - 1):
        b.column(px, z, y, y + h - 1, TORII)
    for px in range(l, r + 1):
        b.set(px, y + h - 2, z, 'minecraft:polished_cinnabar_slab[type=top,waterlogged=false]' if l < px < r else 'minecraft:air')
        b.set(px, y + h, z, 'minecraft:polished_blackstone_slab[type=bottom,waterlogged=false]' if l < px < r else
              'minecraft:polished_blackstone_stairs[facing=%s,half=top,shape=straight,waterlogged=false]' % ('east' if px == l else 'west'))
    b.set(x, y + h - 1, z, TORII)


def stone_lantern(b, x, y, z):
    """A stone lantern (toro): a post on a base, its lamp box, a cap."""
    b.set(x, y, z, 'minecraft:stone_brick_wall')
    b.set(x, y + 1, z, 'minecraft:stone_brick_wall')
    b.set(x, y + 2, z, 'minecraft:lantern[hanging=false,waterlogged=false]')
    b.set(x, y + 3, z, 'minecraft:stone_slab[type=bottom,waterlogged=false]')


def shrine(seed=88):
    """A mountain shrine: a path of stone up through vermilion torii between stone lanterns, the
    purifying basin under its little roof, guardian lions, the hall of worship raised on stone,
    its roof of green copper sweeping up at the eaves, the inner sanctuary behind; the offering
    box, the rope and bell at its front; cherries in blossom round about."""
    b = Build('mountain_shrine', seed)
    st = Style(wood='spruce', stone='stone_brick', cloth='red')
    for x in range(-6, 17):
        for z in range(-2, 30):
            b.set(x, -1, z, 'minecraft:grass_block' if b.rnd.random() < 0.85 else 'minecraft:moss_block')
    # The approach: a path of flagstones from the south, three torii along it.
    for z in range(10, 30):
        for x in range(4, 7):
            b.set(x, -1, z, b.mix(('minecraft:stone_bricks', 3), ('minecraft:mossy_stone_bricks', 1), ('minecraft:andesite', 1))())
    for z in (27, 21, 15):
        torii(b, 5, z, 0, 7, 5)
    for z in (25, 19, 13):
        for x in (2, 8):
            stone_lantern(b, x, 0, z)
    # The basin (chozuya): water in a stone trough under a roof on four posts, a bamboo pipe.
    for x in range(10, 13):
        b.set(x, 0, 18, 'minecraft:stone_bricks' if x != 11 else 'minecraft:water_cauldron[level=3]')
    for (x, z) in ((9, 17), (13, 17), (9, 19), (13, 19)):
        b.column(x, z, 0, 2, 'minecraft:dark_oak_fence')
    for x in range(8, 15):
        for z in (16, 20):
            b.set(x, 3, z, 'minecraft:waxed_oxidized_cut_copper_slab[type=bottom,waterlogged=false]')
        b.set(x, 3, 17, 'minecraft:waxed_oxidized_cut_copper_slab[type=bottom,waterlogged=false]')
        b.set(x, 3, 19, 'minecraft:waxed_oxidized_cut_copper_slab[type=bottom,waterlogged=false]')
        b.set(x, 3, 18, 'minecraft:waxed_oxidized_cut_copper[]'.replace('[]', ''))
    b.set(11, 1, 17, 'minecraft:bamboo[age=1,leaves=none,stage=0]') if False else None
    # Guardian lions either side of the steps.
    for x in (3, 7):
        b.set(x, 0, 11, 'minecraft:chiseled_stone_bricks')
        b.set(x, 1, 11, 'minecraft:stone_brick_stairs[facing=south,half=bottom,shape=straight,waterlogged=false]')
    # The hall raised on a plinth of stone, steps up to it.
    hx0, hz0, hx1, hz1 = 1, 1, 9, 8
    for x in range(hx0 - 1, hx1 + 2):
        for z in range(hz0 - 1, hz1 + 2):
            b.set(x, 0, z, 'minecraft:stone_bricks')
    for x in range(4, 7):
        decor.stair(b, x, 0, hz1 + 2, 'north', 'minecraft:stone_brick_stairs')
    y0 = 1
    for x in range(hx0, hx1 + 1):
        for z in range(hz0, hz1 + 1):
            b.set(x, y0 - 1, z, 'minecraft:spruce_planks' if (x + z) % 2 else 'minecraft:stripped_spruce_log[axis=x]')
    # Pillars round the veranda, walls of white plaster and dark timber within.
    for x in range(hx0, hx1 + 1):
        for z in range(hz0, hz1 + 1):
            if x in (hx0, hx1) or z in (hz0, hz1):
                if x == 5 and z == hz1:
                    continue
                if (x - hx0) % 2 == 0 and (z - hz0) % 7 == 0 or (z - hz0) % 7 == 0 and x in (hx0, hx1) or x in (hx0, hx1) and (z - hz0) % 2 == 0:
                    b.column(x, z, y0, y0 + 3, TORII)
    ix0, iz0, ix1, iz1 = hx0 + 1, hz0 + 1, hx1 - 1, hz1 - 1
    b.walls(ix0, iz0, ix1, iz1, y0, y0 + 3, 'minecraft:white_concrete')
    for x, z in ((ix0, iz0), (ix1, iz0), (ix0, iz1), (ix1, iz1)):
        b.column(x, z, y0, y0 + 3, 'minecraft:dark_oak_log[axis=y]')
    b.clear(ix0 + 1, y0, iz0 + 1, ix1 - 1, y0 + 5, iz1 - 1)
    for x in range(ix0 + 1, ix1):
        b.set(x, y0, iz1, 'minecraft:air')
        b.set(x, y0 + 1, iz1, 'minecraft:air')
        b.set(x, y0 + 2, iz1, 'minecraft:dark_oak_trapdoor[facing=south,half=top,open=false,powered=false,waterlogged=false]')
    for z in (iz0 + 2,):
        for x in (ix0, ix1):
            b.set(x, y0 + 1, z, 'minecraft:dark_oak_trapdoor[facing=%s,half=bottom,open=true,powered=false,waterlogged=false]' % ('west' if x == ix0 else 'east'))
    b.door(5, y0, iz1, 'south', 'minecraft:dark_oak_door')
    # The roof: green copper, its eaves turned up at the corners, a ridge of dark stone.
    ry = y0 + 4
    for i in range(0, 4):
        lo_x, hi_x, lo_z, hi_z = hx0 - 2 + i, hx1 + 2 - i, hz0 - 2 + i, hz1 + 2 - i
        if lo_x >= hi_x or lo_z >= hi_z:
            break
        y = ry + i
        for x in range(lo_x, hi_x + 1):
            b.set(x, y, lo_z, 'minecraft:waxed_oxidized_cut_copper_stairs[facing=south,half=bottom,shape=straight,waterlogged=false]')
            b.set(x, y, hi_z, 'minecraft:waxed_oxidized_cut_copper_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
        for z in range(lo_z, hi_z + 1):
            b.set(lo_x, y, z, 'minecraft:waxed_oxidized_cut_copper_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]')
            b.set(hi_x, y, z, 'minecraft:waxed_oxidized_cut_copper_stairs[facing=west,half=bottom,shape=straight,waterlogged=false]')
        for x, z, f, shp in ((lo_x, lo_z, 'south', 'outer_left'), (hi_x, lo_z, 'south', 'outer_right'), (lo_x, hi_z, 'north', 'outer_right'), (hi_x, hi_z, 'north', 'outer_left')):
            b.set(x, y, z, f'minecraft:waxed_oxidized_cut_copper_stairs[facing={f},half=bottom,shape={shp},waterlogged=false]')
            if i == 0:
                # The corners lifted.
                b.set(x, y + 1, z, 'minecraft:waxed_oxidized_cut_copper_slab[type=bottom,waterlogged=false]')
        for x in range(lo_x + 1, hi_x):
            for z in range(lo_z + 1, hi_z):
                if i > 0:
                    b.put(x, y - 1, z, 'minecraft:spruce_planks')
    top = ry + 3
    for x in range(hx0 + 1, hx1):
        b.set(x, top + 1, (hz0 + hz1) // 2, 'minecraft:polished_blackstone_slab[type=bottom,waterlogged=false]')
    for x in range(hx0 + 1, hx1):
        for z in range(hz0 + 1, hz1):
            if b.get(x, top, z) is None:
                b.set(x, top, z, 'minecraft:spruce_planks')
    # The offering box, the bell rope, the sacred rope over the door, lamps under the eaves.
    b.set(4, y0, hz1 + 1, 'minecraft:barrel[facing=up,open=false]') if False else None
    b.set(5, y0, hz1, 'minecraft:spruce_planks') if False else None
    b.set(6, y0, hz1, 'minecraft:chest[facing=south,type=single,waterlogged=false]')
    b.set(5, y0 + 3, hz1, 'minecraft:bell[attachment=ceiling,facing=south,powered=false]')
    for x in range(ix0 + 1, ix1):
        b.set(x, y0 + 3, iz1 + 1, 'minecraft:white_wool') if False else None
    for (x, z) in ((hx0, hz1), (hx1, hz1)):
        b.set(x, y0 + 3, z + 1, 'minecraft:lantern[hanging=true,waterlogged=false]')
        b.set(x, y0 + 4, z + 1, b.get(x, y0 + 4, z + 1) or 'minecraft:dark_oak_fence')
    # Inside: the altar of offerings, the mirror (a gold block), sake barrels, lamps.
    b.set(5, y0, iz0 + 1, 'minecraft:gold_block')
    for x in (4, 6):
        b.set(x, y0, iz0 + 1, 'minecraft:spruce_planks')
        b.set(x, y0 + 1, iz0 + 1, 'minecraft:candle[candles=3,lit=true,waterlogged=false]')
    for x in (ix0 + 1, ix1 - 1):
        b.set(x, y0, iz1 - 1, 'minecraft:barrel[facing=up,open=false]')
        b.set(x, y0 + 1, iz1 - 1, 'minecraft:white_candle[candles=2,lit=true,waterlogged=false]')
    decor.ceiling_lamp(b, 5, y0 + 4, iz0 + 3, st, drop=1)
    decor.rug(b, 4, iz0 + 2, 6, iz1 - 2, y0, 'red')
    b.npc('shrine_priest', 5, y0, iz0 + 3, 'south')
    b.npc('shrine_maiden', 9, 0, 14, 'west')
    # Cherries round about, petals under them.
    for (x, z) in ((-3, 4), (13, 3), (-4, 14), (14, 24), (-3, 24), (13, 11)):
        parts.cherry(b, x, 0, z, 5)
    b.anchor('door', 5, 0, 30, 'south')
    b.foundation = 'minecraft:stone_bricks'
    b.kind = 'open'
    b.attic = ry
    b.connect()
    return b


# --- the Arctic research station ------------------------------------------------------------
def research_station(seed=31):
    """An Arctic research station: red and white modules raised on steel legs above the drifts,
    joined by heated walkways; a straight flight of steps to a landing at its door; inside, the
    mess and galley, the radio room, the lab with its ice cores in their freezers, the bunk room;
    outside a radome, a radio mast, fuel tanks, a weather station, solar panels, a snowcat and
    sledges, containers, flags."""
    b = Build('research_station', seed)
    st = Style(wood='birch', stone='polished_deepslate', cloth='light_gray', bed='red', light='lantern')
    red, white = 'minecraft:red_concrete', 'minecraft:white_concrete'
    for x in range(0, 54):
        for z in range(0, 40):
            b.set(x, -1, z, 'minecraft:snow_block')
            if b.rnd.random() < 0.25:
                b.set(x, 0, z, f'minecraft:snow[layers={b.rnd.choice((1, 1, 2))}]')
    F = 3  # the modules' floor (feet at F + 1)
    bulb = 'minecraft:waxed_copper_bulb[lit=true,powered=false]'

    def module(x0, z0, w, d, colour, stripe):
        x1, z1 = x0 + w - 1, z0 + d - 1
        for x in list(range(x0, x1 + 1, 3)) + [x1]:
            for z in (z0, z1):
                b.column(x, z, -1, F - 1, 'minecraft:polished_deepslate_wall')
        b.fill(x0, F, z0, x1, F, z1, 'minecraft:gray_concrete')
        b.walls(x0, z0, x1, z1, F + 1, F + 4, colour)
        b.walls(x0, z0, x1, z1, F + 2, F + 2, stripe)
        b.clear(x0 + 1, F + 1, z0 + 1, x1 - 1, F + 4, z1 - 1)
        b.fill(x0 + 1, F, z0 + 1, x1 - 1, F, z1 - 1, 'minecraft:light_gray_concrete')
        b.fill(x0, F + 5, z0, x1, F + 5, z1, 'minecraft:light_gray_concrete')
        b.fill(x0, F + 6, z0, x1, F + 6, z1, 'minecraft:snow[layers=2]')
        for x in range(x0 + 2, x1 - 1, 3):
            b.set(x, F + 3, z0, 'minecraft:glass_pane')
            b.set(x, F + 3, z1, 'minecraft:glass_pane')
        for x in range(x0 + 2, x1 - 1, 4):
            b.set(x, F + 4, (z0 + z1) // 2, bulb)
        return x1, z1

    # Main module (mess, galley, radio room), the lab, the bunk house.
    module(10, 6, 15, 8, red, white)
    module(30, 6, 11, 8, white, red)
    module(10, 20, 13, 8, red, white)
    # Walkways: main to lab, main to bunk house.
    for x in range(25, 30):
        b.fill(x, F, 8, x, F, 11, 'minecraft:gray_concrete')
        for z in (8, 11):
            b.fill(x, F + 1, z, x, F + 3, z, white)
            b.set(x, F + 2, z, 'minecraft:glass_pane')
        b.fill(x, F + 4, 8, x, F + 4, 11, 'minecraft:light_gray_concrete')
        b.fill(x, F + 1, 9, x, F + 3, 10, 'minecraft:air')
        b.set(x, F + 3, 9, 'minecraft:air')
    b.column(27, 8, -1, F - 1, 'minecraft:polished_deepslate_wall')
    b.column(27, 11, -1, F - 1, 'minecraft:polished_deepslate_wall')
    for x in (24, 30):
        b.fill(x, F + 1, 9, x, F + 2, 10, 'minecraft:air')
    b.door(24, F + 1, 9, 'east', 'minecraft:birch_door')
    for z in range(14, 20):
        b.fill(14, F, z, 17, F, z, 'minecraft:gray_concrete')
        for x in (14, 17):
            b.fill(x, F + 1, z, x, F + 3, z, white)
            b.set(x, F + 2, z, 'minecraft:glass_pane')
        b.fill(14, F + 4, z, 17, F + 4, z, 'minecraft:light_gray_concrete')
        b.fill(15, F + 1, z, 16, F + 3, z, 'minecraft:air')
    for z in (13, 20):
        b.fill(15, F + 1, z, 16, F + 2, z, 'minecraft:air')
    b.door(15, F + 1, 20, 'south', 'minecraft:birch_door')
    b.set(16, F + 1, 20, 'minecraft:air')
    b.set(16, F + 2, 20, 'minecraft:air')
    b.set(16, F + 1, 13, 'minecraft:air')
    b.set(16, F + 2, 13, 'minecraft:air')
    # The way in: steps up from the snow to a landing at the main module's west door.
    b.door(10, F + 1, 9, 'west', 'minecraft:birch_door')
    for z in (8, 9, 10):
        b.set(9, F, z, 'minecraft:polished_deepslate_slab[type=top,waterlogged=false]')
    for z in (8, 10):
        b.set(9, F + 1, z, 'minecraft:iron_bars')
    b.set(8, F + 1, 8, 'minecraft:iron_bars')
    b.set(8, F + 1, 10, 'minecraft:iron_bars')
    b.set(8, F, 8, 'minecraft:polished_deepslate_slab[type=top,waterlogged=false]')
    b.set(8, F, 10, 'minecraft:polished_deepslate_slab[type=top,waterlogged=false]')
    b.set(8, F, 9, 'minecraft:polished_deepslate_slab[type=top,waterlogged=false]')
    b.stairs(4, 0, 9, 'east', F + 1, 'minecraft:polished_deepslate_stairs', support='minecraft:polished_deepslate')
    for x in range(4, 8):
        b.set(x, x - 4 + 1, 8, 'minecraft:iron_bars') if False else None
    b.column(8, 8, -1, F - 1, 'minecraft:polished_deepslate_wall')
    b.column(8, 10, -1, F - 1, 'minecraft:polished_deepslate_wall')
    b.set(9, F + 3, 8, 'minecraft:lantern[hanging=false,waterlogged=false]') if False else None
    # The main module: the mess table, the galley, the radio room at its east end.
    y = F + 1
    for x in range(13, 18):
        b.set(x, y, 9, with_props('minecraft:birch_slab', type='top', waterlogged='false'))
        b.set(x, y, 10, with_props('minecraft:birch_slab', type='top', waterlogged='false'))
        decor.chair(b, x, y, 8, 'south', st)
        decor.chair(b, x, y, 11, 'north', st)
    for x in (14, 16):
        b.set(x, y + 1, 9, 'minecraft:flower_pot') if False else None
    decor.kitchen(b, 11, y, 12, 'north', 5, st, oven='minecraft:smoker', hood=False, pool=['bread', 'cooked_cod', 'baked_potato', 'honey_bottle', 'cookie'])
    b.set(11, y, 7, 'minecraft:barrel[facing=south,open=false]')
    b.set(12, y, 7, 'minecraft:barrel[facing=south,open=false]')
    for x in range(19, 24):
        b.set(x, y, 7, 'minecraft:gray_concrete')
        b.set(x, y + 1, 7, 'minecraft:dropper[facing=south,triggered=false]' if x % 2 else 'minecraft:observer[facing=north,powered=false]')
    b.set(21, y, 8, 'minecraft:birch_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
    b.set(23, y, 12, 'minecraft:lectern[facing=north,has_book=true,powered=false]')
    b.mark(23, y, 12, book=True)
    b.set(20, y, 12, 'minecraft:cartography_table')
    b.npc('radio_operator', 21, y, 8, 'north')
    decor.shelf(b, 11, y + 2, 7, 'south', st, ['compass', 'map', 'clock'])
    decor.shelf(b, 12, y + 2, 7, 'south', st, ['spyglass', 'book', 'paper'])
    b.set(18, y, 7, 'minecraft:potted_fern')
    b.set(18, y, 12, 'minecraft:potted_azalea_bush')
    decor.rug(b, 19, 9, 23, 11, y, 'light_gray')
    b.set(22, y, 12, 'minecraft:chest[facing=north,type=single,waterlogged=false]')
    # The lab: ice cores in their freezers, benches of instruments, a fume hood.
    for x in range(32, 39, 2):
        b.set(x, y, 7, 'minecraft:blue_ice')
        b.set(x, y + 1, 7, 'minecraft:glass')
        b.set(x + 1, y, 7, 'minecraft:packed_ice')
    for x in range(32, 39):
        b.set(x, y, 12, 'minecraft:smooth_stone_slab[type=top,waterlogged=false]' if x % 3 else 'minecraft:smooth_stone')
    b.set(33, y + 1, 12, 'minecraft:brewing_stand[has_bottle_0=true,has_bottle_1=true,has_bottle_2=false]')
    b.set(35, y + 1, 12, 'minecraft:amethyst_cluster[facing=up,waterlogged=false]')
    b.set(37, y + 1, 12, 'minecraft:brewing_stand[has_bottle_0=false,has_bottle_1=true,has_bottle_2=true]')
    b.set(39, y, 9, 'minecraft:smithing_table')
    b.set(39, y, 10, 'minecraft:cauldron')
    b.chest(39, y, 11, 'west', loot='igloo_chest')
    b.npc('glaciologist', 35, y, 10, 'north')
    decor.shelf(b, 31, y + 2, 12, 'north', st, ['glass_bottle', 'potion', 'experience_bottle'])
    decor.shelf(b, 32, y + 2, 12, 'north', st, ['prismarine_crystals', 'amethyst_shard', 'glass_bottle'])
    for x in (32, 34, 36):
        decor.chair(b, x, y, 11, 'north', st)
    b.set(31, y, 10, 'minecraft:potted_cactus')
    decor.rug(b, 33, 9, 37, 10, y, 'white')
    # The bunk house: bunks with lockers, a stove, a sofa round a table.
    for x in (11, 13, 18):
        decor.bunk(b, x, y, 21, 'north', st, 'red', 'blue')
    for x in (12, 19):
        b.set(x, y, 21, 'minecraft:barrel[facing=south,open=false]')
        b.set(x, y + 1, 21, 'minecraft:barrel[facing=south,open=false]')
    b.set(21, y, 21, 'minecraft:blast_furnace[facing=west,lit=true]')
    decor.sofa(b, 12, y, 26, 'north', st, length=3)
    decor.table(b, 13, y, 24, st, cloth='light_gray')
    b.chest(21, y, 26, 'west', loot='igloo_chest')
    b.set(21, y, 24, 'minecraft:jukebox[has_record=false]')
    b.set(11, y, 26, 'minecraft:potted_fern')
    decor.rug(b, 11, 23, 15, 25, y, 'red', 'white')
    decor.shelf(b, 21, y + 2, 23, 'west', st, ['book', 'writable_book', 'cookie'])
    # The radome: a white sphere on a frame.
    cx, cy, cz, r = 47, 7, 26, 4
    for x in range(cx - r, cx + r + 1):
        for yy in range(cy - r, cy + r + 1):
            for z in range(cz - r, cz + r + 1):
                dd = ((x - cx) ** 2 + (yy - cy) ** 2 + (z - cz) ** 2) ** 0.5
                if dd <= r + 0.2 and yy >= cy - 2:
                    b.set(x, yy, z, 'minecraft:white_concrete' if dd > r - 0.9 else 'minecraft:light_gray_concrete')
    for x, z in ((cx - 2, cz - 2), (cx + 2, cz - 2), (cx - 2, cz + 2), (cx + 2, cz + 2)):
        b.column(x, z, -1, cy - 4, 'minecraft:polished_deepslate_wall')
    b.fill(cx - 2, cy - 3, cz - 2, cx + 2, cy - 3, cz + 2, 'minecraft:light_gray_concrete')
    # The mast: red and white bands, a lamp on top.
    mx, mz = 4, 22
    for yy in range(0, 26):
        for x, z in ((mx, mz), (mx + 2, mz), (mx, mz + 2), (mx + 2, mz + 2)):
            b.set(x, yy, z, 'minecraft:iron_bars')
        if yy % 4 == 0:
            for x in range(mx, mx + 3):
                b.set(x, yy, mz, 'minecraft:iron_bars')
                b.set(x, yy, mz + 2, 'minecraft:iron_bars')
        b.set(mx + 1, yy, mz + 1, 'minecraft:red_concrete' if (yy // 3) % 2 == 0 else 'minecraft:white_concrete')
    b.set(mx + 1, 26, mz + 1, 'minecraft:ochre_froglight[axis=y]')
    b.set(mx + 1, 27, mz + 1, 'minecraft:lightning_rod[facing=up,powered=false,waterlogged=false]')
    # Fuel tanks, a weather station, solar panels, a snowcat, sledges, containers, flags.
    for tx in (36, 42):
        b.cylinder(tx, 34, 2, 0, 4, 'minecraft:light_gray_concrete')
        b.cylinder(tx, 34, 2, 5, 5, 'minecraft:smooth_stone_slab[type=bottom,waterlogged=false]')
    b.column(50, 12, 0, 6, 'minecraft:iron_bars')
    b.set(50, 7, 12, 'minecraft:lightning_rod[facing=up,powered=false,waterlogged=false]')
    b.set(49, 6, 12, 'minecraft:end_rod[facing=west]')
    b.set(51, 6, 12, 'minecraft:end_rod[facing=east]')
    for x, z in ((46, 14), (47, 14), (46, 15), (47, 15)):
        b.column(x, z, 0, 1, 'minecraft:birch_fence')
    b.fill(46, 2, 14, 47, 3, 15, 'minecraft:white_concrete')
    b.fill(46, 4, 14, 47, 4, 15, 'minecraft:birch_slab[type=bottom,waterlogged=false]')
    for x in range(28, 38):
        b.set(x, 0, 1, 'minecraft:iron_bars')
        b.set(x, 1, 1, 'minecraft:daylight_detector[inverted=false,power=0]')
    sx, sz = 44, 2
    for z in range(sz, sz + 6):
        for x in (sx, sx + 3):
            b.set(x, 0, z, 'minecraft:black_concrete')
        b.set(sx + 1, 0, z, 'minecraft:orange_concrete')
        b.set(sx + 2, 0, z, 'minecraft:orange_concrete')
    b.fill(sx, 1, sz + 1, sx + 3, 2, sz + 4, 'minecraft:orange_concrete')
    b.fill(sx, 2, sz + 1, sx + 3, 2, sz + 1, 'minecraft:light_blue_stained_glass')
    b.fill(sx, 3, sz + 1, sx + 3, 3, sz + 4, 'minecraft:white_concrete')
    for (x0, z0, c, y0) in ((2, 30, 'minecraft:orange_concrete', 0), (2, 34, 'minecraft:blue_concrete', 0), (2, 32, 'minecraft:green_concrete', 3)):
        b.fill(x0, y0, z0, x0 + 7, y0 + 2, z0 + 2, c)
        b.set(x0 + 7, y0, z0 + 1, 'minecraft:iron_block')
        b.set(x0 + 7, y0 + 1, z0 + 1, 'minecraft:iron_block')
    for x, c in ((2, 'red'), (4, 'white'), (6, 'blue')):
        b.column(x, 4, 0, 4, 'minecraft:stripped_birch_log[axis=y]')
        decor.banner(b, x, 3, 5, 'south', c)
    b.anchor('door', 3, 0, 9, 'west')
    b.foundation = 'minecraft:packed_ice'
    b.attic = F + 5
    b.connect()
    return b


# --- the abandoned mine ---------------------------------------------------------------------
ORES = ['minecraft:coal_ore', 'minecraft:iron_ore', 'minecraft:copper_ore', 'minecraft:gold_ore', 'minecraft:coal_ore', 'minecraft:iron_ore']


def timber_set(b, x0, x1, top, z, wood='spruce', broken=False):
    """A set of timbers across a tunnel: a post either side, a cap over them, lagging above."""
    b.column(x0, z, 0, top - 1, f'minecraft:{wood}_log[axis=y]')
    if not broken:
        b.column(x1, z, 0, top - 1, f'minecraft:{wood}_log[axis=y]')
    b.fill(x0, top, z, x1, top, z, f'minecraft:stripped_{wood}_log[axis=x]')


def mine(seed=47):
    """An abandoned mine: a timbered portal into the hillside, the haulage way running in
    (3 wide, timber sets every three, rails, lamps long out and a few still lit), ore showing in
    its walls, a side gallery where the roof fell in, the stope at its end (a chamber with a cart
    and a chest), cobwebs; outside the yard: a spoil heap, the tracks out to a tipped cart, the
    miners' shack, a powder magazine, a water tank on stilts."""
    b = Build('abandoned_mine', seed)
    st = Style(wood='spruce', stone='cobblestone', light='lantern')
    rock = b.mix(('minecraft:stone', 6), ('minecraft:andesite', 2), ('minecraft:tuff', 1), ('minecraft:cobblestone', 1))
    # The tunnel runs north into the hill from the portal at z 0.
    L = 34
    for z in range(-L, 1):
        for x in range(-2, 3):
            for y in range(-1, 5):
                edge = x in (-2, 2) or y in (-1, 4)
                if edge:
                    if b.rnd.random() < 0.06:
                        b.set(x, y, z, b.rnd.choice(ORES))
                    elif y == -1:
                        b.set(x, y, z, b.mix(('minecraft:gravel', 2), ('minecraft:coarse_dirt', 1), ('minecraft:stone', 1))())
                    else:
                        b.set(x, y, z, rock())
                else:
                    b.set(x, y, z, 'minecraft:air')
    for z in range(-L, 1, 3):
        timber_set(b, -1, 1, 3, z, broken=(z == -L + 9))
        b.set(0, 4, z, 'minecraft:spruce_planks')
    for z in range(-L + 1, 1):
        if b.get(0, 0, z) == 'minecraft:air':
            b.set(0, 0, z, 'minecraft:rail[shape=north_south,waterlogged=false]')
    for z in range(-L + 2, 0, 6):
        b.set(1, 2, z, 'minecraft:lantern[hanging=true,waterlogged=false]' if z % 12 == 2 else 'minecraft:cobweb')
        b.set(1, 3, z, 'minecraft:stripped_spruce_log[axis=x]')
    # A side gallery to the east, fallen in at its end.
    for x in range(3, 14):
        for z in (-16, -15, -14):
            for y in range(-1, 4):
                if y in (-1, 3) or z in (-16, -14):
                    b.set(x, y, z, rock() if b.rnd.random() > 0.08 else b.rnd.choice(ORES))
                else:
                    b.set(x, y, z, 'minecraft:air')
    for x in range(2, 4):
        b.set(x, 0, -15, 'minecraft:air')
        b.set(x, 1, -15, 'minecraft:air')
    for x in range(10, 14):
        for y in range(0, 3):
            if b.rnd.random() < 0.8:
                b.set(x, y, -15, b.mix(('minecraft:gravel', 2), ('minecraft:cobblestone', 1), ('minecraft:stone', 1))())
    for x in (5, 8):
        b.column(x, -16, 0, 1, 'minecraft:spruce_log[axis=y]') if False else None
    b.set(6, 0, -15, 'minecraft:rail[shape=east_west,waterlogged=false]')
    b.set(7, 0, -15, 'minecraft:rail[shape=east_west,waterlogged=false]')
    b.set(9, 1, -16, 'minecraft:cobweb')
    # The stope at the end: a chamber, a cart, a chest, ore in its walls, pillars of timber.
    for x in range(-6, 7):
        for z in range(-L - 9, -L):
            for y in range(-1, 6):
                edge = x in (-6, 6) or z in (-L - 9, -L - 1) or y in (-1, 5)
                if edge:
                    b.set(x, y, z, b.rnd.choice(ORES) if b.rnd.random() < 0.12 else rock())
                else:
                    b.set(x, y, z, 'minecraft:air')
    for x in (-3, 3):
        for z in (-L - 6, -L - 3):
            b.column(x, z, 0, 4, 'minecraft:spruce_log[axis=y]')
    for z in range(-L - 8, -L):
        b.set(0, 0, z, 'minecraft:rail[shape=north_south,waterlogged=false]')
    b.entities.append((0, 0, -L - 4, 'minecraft:chest_minecart', {'LootTable': '"minecraft:chests/abandoned_mineshaft"'}))
    b.chest(-5, 0, -L - 7, 'east', loot='abandoned_mineshaft')
    b.set(5, 0, -L - 7, 'minecraft:barrel[facing=up,open=false]')
    b.set(5, 1, -L - 7, 'minecraft:lantern[hanging=false,waterlogged=false]')
    for (x, y, z) in ((-4, 4, -L - 2), (4, 3, -L - 5), (-2, 4, -L - 8), (2, 2, -L - 1)):
        b.set(x, y, z, 'minecraft:cobweb')
    b.set(-5, 0, -L - 2, 'minecraft:anvil[facing=east]')
    b.npc('prospector', 0, 0, -L - 6, 'south')
    # The portal: big timbers framing the mouth, a sign.
    for x in (-2, 2):
        b.column(x, 1, -1, 4, 'minecraft:spruce_log[axis=y]')
    b.fill(-3, 5, 1, 3, 5, 1, 'minecraft:spruce_log[axis=x]')
    b.fill(-2, 6, 1, 2, 6, 1, 'minecraft:spruce_planks')
    b.sign(0, 4, 2, ['', 'NO ADMITTANCE', 'Danger', ''], facing='south', wall=True)
    b.set(0, 4, 1, 'minecraft:spruce_planks')
    # The yard: the tracks out to a tipped cart on the spoil heap, the shack, the magazine.
    # Worn ground and spoil by the tracks and spread from the portal, thinning out into the
    # land's own ground (the yard's other cells are left to the land).
    spoil = b.mix(('minecraft:gravel', 2), ('minecraft:coarse_dirt', 3))
    for x in range(-12, 14):
        for z in range(2, 16):
            near = max(0.0, 1.0 - abs(x) / 5.0) + 0.7 * max(0.0, 1.0 - (z - 2) / 7.0)
            if b.rnd.random() < min(0.95, 0.12 + 0.75 * near):
                b.set(x, -1, z, spoil())
    for z in range(1, 12):
        b.set(0, 0, z, 'minecraft:rail[shape=north_south,waterlogged=false]')
    for (x, z, h) in ((-1, 12, 1), (0, 13, 2), (1, 12, 1), (0, 14, 1), (-2, 13, 1), (2, 14, 1), (0, 12, 1)):
        for y in range(0, h):
            b.set(x, y, z, b.mix(('minecraft:gravel', 3), ('minecraft:cobblestone', 1))())
    b.set(0, 0, 11, 'minecraft:rail[shape=north_south,waterlogged=false]')
    b.entities.append((0, 0, 10, 'minecraft:minecart', {}))
    shack = parts.log_cabin(seed + 1, 7, 5, wood='spruce', roof='tin', porch=False, chimney=False, name='miners_shack', bed='brown', cloth='gray')
    b.place(shack.turned(3), -5, 0, 12)
    for x in range(8, 13):
        for z in range(8, 12):
            b.set(x, -1, z, 'minecraft:cobblestone')
    b.walls(8, 8, 12, 11, 0, 2, 'minecraft:stone_bricks')
    b.clear(9, 0, 9, 11, 2, 10)
    b.fill(8, 3, 8, 12, 3, 11, 'minecraft:stone_brick_slab[type=bottom,waterlogged=false]')
    b.door(10, 0, 11, 'south', 'minecraft:spruce_door')
    b.set(9, 0, 9, 'minecraft:tnt[unstable=false]')
    b.set(9, 1, 9, 'minecraft:tnt[unstable=false]')
    b.chest(11, 0, 9, 'west', loot='abandoned_mineshaft')
    b.set(11, 0, 10, 'minecraft:barrel[facing=up,open=false]')
    b.set(10, 2, 9, 'minecraft:lantern[hanging=true,waterlogged=false]')
    for (x, z) in ((-10, 4), (-8, 4), (-10, 6), (-8, 6)):
        b.column(x, z, 0, 3, 'minecraft:spruce_log[axis=y]')
    b.cylinder(-9, 5, 1.5, 4, 6, 'minecraft:spruce_planks')
    b.set(-9, 7, 5, 'minecraft:spruce_slab[type=bottom,waterlogged=false]')
    b.set(4, 0, 4, 'minecraft:lantern[hanging=false,waterlogged=false]')
    b.set(4, -1, 4, 'minecraft:cobblestone')
    b.pads = [(-12, 2, 13, 15)]
    # The hill it runs into: over the haulage way, the side gallery and the stope, a block of
    # ground over their rock at least.
    b.hill_over(-3, -L, 3, 0, 6)
    b.hill_over(3, -17, 14, -13, 5)
    b.hill_over(-7, -L - 10, 7, -L - 1, 7)
    b.anchor('door', 0, 0, 16, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.dark_ok = True
    b.kind = 'ruin'
    b.auto_air = False
    b.connect()
    return b


# --- lighthouses ------------------------------------------------------------------------------
def lighthouse(seed=55, bands=('white', 'red'), name='lighthouse', keeper='white', height=20, roof='minecraft:black_concrete'):
    """A lighthouse on a headland: a round tower of bands of colour, a spiral stair round its
    post (lamps on brackets beside it) up to the lantern room at its top (glass all round, the
    light on the post's head), a gallery with a rail outside it, a dome; the keeper's cottage
    beside it, a wall round both."""
    b = Build(name, seed)
    st = Style(wood='spruce', stone='stone_brick', cloth='blue', bed='blue')
    c = 4
    r = 3.5
    for (x, z) in b.disc_cells(c, c, r):
        b.set(x, -1, z, 'minecraft:stone_bricks')
    for y in range(0, height):
        band = bands[(y // 4) % len(bands)]
        b.cylinder(c, c, r, y, y, f'minecraft:{band}_concrete', hollow=True)
    inner = b.disc_cells(c, c, r - 1.3)
    for (x, z) in inner:
        for y in range(0, height + 3):
            b.set(x, y, z, 'minecraft:air')
    # Its last step to the south of the post, by the lantern room's door.
    b.spiral(c, c, 0, height, 'minecraft:stone_brick_slab', 'minecraft:stone_brick_slab', post='minecraft:stone_bricks', start=(5 - 2 * height) % 8)
    b.door(c, 0, c + 3, 'south', 'minecraft:spruce_door')
    for y in range(3, height - 2, 4):
        for (x, z) in ((c + 3, c), (c - 3, c), (c, c - 3)):
            b.set(x, y, z, 'minecraft:glass_pane')
            b.set(x, y + 1, z, 'minecraft:glass_pane')
    # Lamps on brackets in the shaft's corners, out of the stair's way.
    ring = {(c + dx, c + dz) for dx, dz in Build.RING} | {(c, c)}
    spots = [(x, z) for (x, z) in inner if (x, z) not in ring]
    for k, y in enumerate(range(2, height - 1, 4)):
        x, z = spots[(k * 3) % len(spots)]
        b.set(x, y - 1, z, 'minecraft:stone_bricks')
        b.set(x, y, z, 'minecraft:lantern[hanging=false,waterlogged=false]')
    # The lantern room's floor round the stair's head, a rail round the opening.
    fy = height - 1
    for (x, z) in inner:
        if (x, z) not in ring:
            b.set(x, fy, z, 'minecraft:stone_bricks')
    # Its walls: glass in the tower's own ring; the light on the post's head.
    for y in (height, height + 1, height + 2):
        for (x, z) in b.disc_cells(c, c, r):
            d = ((x - c) ** 2 + (z - c) ** 2) ** 0.5
            if d > r - 1.3:
                b.set(x, y, z, 'minecraft:glass_pane' if y < height + 2 else 'minecraft:yellow_stained_glass_pane')
    b.set(c, height + 1, c, 'minecraft:sea_lantern')
    b.set(c, height + 2, c, 'minecraft:glowstone')
    b.door(c, height, c + 3, 'south', 'minecraft:spruce_door')
    # The gallery outside, its rail.
    for (x, z) in b.disc_cells(c, c, r + 1.5):
        d = ((x - c) ** 2 + (z - c) ** 2) ** 0.5
        if d > r + 0.2:
            b.set(x, fy, z, 'minecraft:stone_bricks')
            if d > r + 1.0:
                b.set(x, height, z, 'minecraft:iron_bars')
    for (x, z) in b.disc_cells(c, c, r + 1.5):
        d = ((x - c) ** 2 + (z - c) ** 2) ** 0.5
        if d > r + 1.0:
            b.set(x, fy - 1, z, 'minecraft:stone_brick_stairs[facing=%s,half=top,shape=straight,waterlogged=false]' % (
                'north' if z > c and abs(z - c) >= abs(x - c) else 'south' if z < c and abs(z - c) >= abs(x - c) else 'west' if x > c else 'east'))
    # The dome.
    for (x, z) in b.disc_cells(c, c, r):
        b.set(x, height + 3, z, roof)
    for (x, z) in b.disc_cells(c, c, r - 1.2):
        b.set(x, height + 4, z, roof)
    b.set(c, height + 5, c, roof)
    b.set(c, height + 6, c, 'minecraft:lightning_rod[facing=up,powered=false,waterlogged=false]')
    # The keeper's cottage, the wall round the grounds.
    cot = parts.stone_cottage(seed + 1, 7, 5, roof='slate', name='keepers_cottage', whitewash=keeper == 'white', chimney='east')
    b.place(cot, 10, 0, 2)
    for x in range(-3, 20):
        for z in range(-3, 13):
            if x in (-3, 19) or z in (-3, 12):
                if not (z == 12 and 3 <= x <= 5):
                    b.set(x, 0, z, 'minecraft:cobblestone_wall' if b.rnd.random() < 0.8 else 'minecraft:mossy_cobblestone_wall')
            if b.get(x, -1, z) is None:
                b.set(x, -1, z, 'minecraft:grass_block')
    for z in range(c + 4, 12):
        b.set(c, -1, z, 'minecraft:gravel')
    b.set(4, 0, 12, 'minecraft:air')
    b.npc('lighthouse_keeper', 12, 0, 8, 'west')
    b.anchor('door', 4, 0, 13, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.attic = height + 3
    b.kind = 'home'
    b.connect()
    return b


def formentor_lighthouse(seed=56):
    """Cape Formentor's light: a white tower over the keepers' house of pale stone, its gallery
    and dome, on its headland."""
    b = lighthouse(seed, bands=('white',), name='formentor_lighthouse', keeper='white', height=17, roof='minecraft:waxed_oxidized_copper')
    return b


def talaia(seed=57):
    """A Mallorcan watchtower (talaia): a round tower of rough stone, its door high in its wall
    (a stair of stone up to it), a room inside, a parapet on top for the signal fire."""
    b = Build('talaia', seed)
    rough = b.mix(('minecraft:cobblestone', 2), ('minecraft:stone', 2), ('minecraft:andesite', 1), ('minecraft:smooth_sandstone', 1))
    c, r = 3, 3.2
    H = 10
    for (x, z) in b.disc_cells(c, c, r):
        b.set(x, -1, z, 'minecraft:cobblestone')
        for y in range(0, 4):
            b.set(x, y, z, rough())
    b.cylinder(c, c, r, 4, H, rough, hollow=True)
    inner = b.disc_cells(c, c, r - 1.3)
    for (x, z) in inner:
        for y in range(4, H):
            b.set(x, y, z, 'minecraft:air')
        b.set(x, 3, z, 'minecraft:spruce_planks')
        b.set(x, H, z, 'minecraft:stone_bricks')
    b.door(c, 4, c + 3, 'south', 'minecraft:spruce_door')
    # The stair up the outside to the door.
    b.stairs(c - 4, 0, c + 4, 'east', 4, 'minecraft:cobblestone_stairs', support='minecraft:cobblestone') if False else None
    for i in range(4):
        b.set(c - 3 + i, i, c + 4, 'minecraft:cobblestone_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]')
        for y in range(0, i):
            b.set(c - 3 + i, y, c + 4, 'minecraft:cobblestone')
    b.set(c + 1, 3, c + 4, 'minecraft:cobblestone')
    b.set(c, 3, c + 4, 'minecraft:cobblestone')
    b.set(c + 1, 4, c + 5, 'minecraft:cobblestone_wall') if False else None
    # Inside: a ladder to the roof, a bed, a chest, the fire's wood.
    b.ladder(c + 1, c - 1, 4, H - 1, 'west') if False else b.ladder(c - 1, c - 1, 4, H - 1, 'south')
    b.set(c - 1, H, c - 1, 'minecraft:spruce_trapdoor[facing=north,half=top,open=false,powered=false,waterlogged=false]')
    b.set(c + 1, 4, c - 1, 'minecraft:chest[facing=south,type=single,waterlogged=false]')
    b.set(c + 1, 4, c, 'minecraft:barrel[facing=up,open=false]')
    b.set(c, 7, c, 'minecraft:lantern[hanging=true,waterlogged=false]') if False else None
    b.set(c, H - 1, c, 'minecraft:lantern[hanging=true,waterlogged=false]')
    for (x, z) in b.disc_cells(c, c, r):
        d = ((x - c) ** 2 + (z - c) ** 2) ** 0.5
        if d > r - 1.0 and (x + z) % 2 == 0:
            b.set(x, H + 1, z, rough())
    b.set(c, H + 1, c, 'minecraft:campfire[facing=north,lit=false,signal_fire=true,waterlogged=false]')
    b.set(c + 1, H + 1, c, 'minecraft:oak_log[axis=x]')
    b.npc('watchman', c, 4, c, 'south')
    b.anchor('door', c, 0, c + 6, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.kind = 'home'
    b.connect()
    return b


# --- the open sea: shipwrecks --------------------------------------------------------------------

def shipwreck(seed=81, length=24, wood='dark_oak', broken=False):
    """A sailing ship sunk to the sea floor: its hull of planks settled into the sand to its
    waterline, the deck holed and sprung, the mainmast snapped and lying beside it, the
    foremast's stump; the captain's cabin at the stern with its chest of maps, the hold's
    supplies and, in the stern hold, the treasure. Left void inside, so the sea fills it (and
    the sea floor its bilge).

    The ship lies along z, its bow at z 0; y 0 is the sea floor's first water."""
    b = Build(f'shipwreck_{wood}' + ('_broken' if broken else ''), seed)
    rnd = b.rnd
    W = with_props
    planks = f'minecraft:{wood}_planks'
    log = f'minecraft:{wood}_log'
    hull = b.mix((planks, 6), (f'minecraft:stripped_{wood}_log[axis=z]', 1), ('minecraft:spruce_planks', 1))
    wet = dict(waterlogged='true')
    L = length
    keel, deck = -2, 3

    def half_width(z):
        # Narrow at the bow, full amidships, a little in at the stern.
        if z < 5:
            return 1 + z * 2 // 5
        if z > L - 4:
            return 2
        return 3

    def side(y, w):
        # The hull's curve: narrower toward the keel.
        return max(0, min(w, w - (keel + 2 - y))) if y < keel + 2 else w

    # Where the stern has broken away (a broken wreck): nothing of it past here.
    end = L - 6 if broken else L
    for z in range(0, end):
        w = half_width(z)
        b.set(0, keel - 1, z, W(log, axis='z'))
        for y in range(keel, deck + 1):
            hw = side(y, w)
            for x in (-hw, hw):
                if broken and z == end - 1 and rnd.random() < 0.5:
                    continue
                b.set(x, y, z, hull())
            if y == keel:
                for x in range(-hw + 1, hw):
                    b.set(x, y, z, planks)
        # The deck, holed.
        for x in range(-w + 1, w):
            if rnd.random() < (0.22 if 6 < z < end - 6 else 0.1):
                continue
            b.set(x, deck, z, planks)
        # The gunwale.
        for x in (-w, w):
            if rnd.random() < 0.85:
                b.set(x, deck + 1, z, W(f'minecraft:{wood}_fence', **wet))
    # The bow's stem post and bowsprit.
    b.set(0, deck + 1, 0, W(log, axis='y'))
    for k in range(1, 4):
        b.set(0, deck + 1 + k // 2, -k, W(log, axis='z'))
    # The captain's cabin at the stern: walls, a roof, its door to the deck.
    if not broken:
        z0, z1 = L - 6, L - 1
        for z in range(z0, z1 + 1):
            for x in (-2, 2):
                for y in range(deck + 1, deck + 4):
                    b.set(x, y, z, hull())
        for x in range(-2, 3):
            for y in range(deck + 1, deck + 4):
                if not (x == 0 and y < deck + 3):
                    b.set(x, y, z0, hull())
                b.set(x, y, z1, hull())
            b.set(x, deck + 4, z0, planks)
            for z in range(z0, z1 + 1):
                if rnd.random() < 0.85:
                    b.set(x, deck + 4, z, planks)
        b.set(0, deck + 1, z0, W(f'minecraft:{wood}_trapdoor', facing='north', half='bottom', open='true', powered='false', **wet))
        b.chest(1, deck + 1, z1 - 1, 'west', loot='shipwreck_map', b='minecraft:chest')
        b.set(-1, deck + 1, z1 - 1, W(f'minecraft:{wood}_stairs', facing='east', half='bottom', shape='straight', **wet))
        b.set(-1, deck + 1, z1 - 2, W(f'minecraft:{wood}_slab', type='bottom', **wet))
    # The hold's supplies amidships, the treasure in the stern hold.
    b.chest(1, keel + 1, L // 2, 'west', loot='shipwreck_supply', b='minecraft:chest')
    b.set(-1, keel + 1, L // 2 + 1, 'minecraft:barrel[facing=up,open=false]')
    b.set(-1, keel + 1, L // 2 - 2, 'minecraft:barrel[facing=east,open=false]')
    tz = min(end - 3, L - 4)
    b.chest(0, keel + 1, tz, 'north', loot='shipwreck_treasure', b='minecraft:chest')
    # Masts: the foremast a stump; the mainmast snapped, lying on the sea floor to port.
    for y in range(deck + 1, deck + 4):
        b.set(0, y, 5, W(log, axis='y'))
    for y in range(deck + 1, deck + 3):
        b.set(0, y, L // 2, W(log, axis='y'))
    for z in range(L // 2 - 6, L // 2 + 9):
        b.set(-5, 0, z, W(log, axis='z'))
    b.set(-6, 0, L // 2 + 2, W(log, axis='x'))
    b.set(-4, 0, L // 2 + 2, W(log, axis='x'))
    # Its lower hull in the sand: the sea floor fills the bilge (left void).
    for c in list(b.blocks):
        s = b.blocks[c]
        if ('stairs' in s or 'slab' in s or 'fence' in s or 'trapdoor' in s) and 'waterlogged=false' in s:
            b.blocks[c] = s.replace('waterlogged=false', 'waterlogged=true')
    for (pos, m) in list(b.marks.items()):
        s = b.blocks.get(pos)
        if s and 'chest' in s:
            b.blocks[pos] = s.replace('waterlogged=false', 'waterlogged=true')
    b.foundation = None
    b.auto_air = False
    b.kind = 'ruin'
    b.dark_ok = True
    b.entries = [(0, deck + 1, L // 2 - 3)]
    b.anchor('wreck', 0, deck + 1, L // 2, 'north')
    b.connect()
    return b
