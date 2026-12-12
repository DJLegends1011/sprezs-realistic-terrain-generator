"""The Mediterranean village's parts: its common materials and the house, in all its variety.
Each house is a template for the generator: its door in the south wall (z = d - 1) opening onto
the street, the ground floor's feet at y 0.

A house has a stone plinth and plastered walls (white, cream, ochre, salmon or Pompeian red),
corners and window frames picked out in white, tall shuttered windows with flower boxes, a low
roof of terracotta tiles (or a flat roof terrace with a pergola); inside a kitchen with its oven
and hood, a table laid for supper, stairs up to the bedrooms, a balcony over the street, lamps,
rugs, shelves of food and flowers on the sills.
"""
from kit import Build, SIDES, OPPOSITE, with_props, right_of, left_of
import decor
from decor import Style

TILE_STAIRS = 'minecraft:resin_brick_stairs'
TILE_SLAB = 'minecraft:resin_brick_slab'


class Scheme:
    def __init__(self, name, walls, trim, shutters, door, wood='spruce', cloth='red', bed='light_blue'):
        self.name = name
        self.walls = walls
        self.trim = trim
        self.shutters = shutters
        self.door = door
        self.wood = wood
        self.cloth = cloth
        self.bed = bed


SCHEMES = [
    Scheme('white', [('minecraft:calcite', 4), ('minecraft:white_concrete', 3), ('minecraft:diorite', 1)], 'minecraft:smooth_quartz',
           'minecraft:warped_trapdoor', 'minecraft:spruce_door', 'spruce', 'blue', 'light_blue'),
    Scheme('cream', [('minecraft:smooth_sandstone', 5), ('minecraft:end_stone', 1), ('minecraft:white_terracotta', 1)], 'minecraft:calcite',
           'minecraft:warped_trapdoor', 'minecraft:dark_oak_door', 'dark_oak', 'green', 'lime'),
    Scheme('ochre', [('minecraft:yellow_terracotta', 6), ('minecraft:smooth_sandstone', 1), ('minecraft:orange_terracotta', 1)], 'minecraft:calcite',
           'minecraft:warped_trapdoor', 'minecraft:spruce_door', 'spruce', 'red', 'red'),
    Scheme('salmon', [('minecraft:white_terracotta', 5), ('minecraft:terracotta', 1), ('minecraft:smooth_sandstone', 1)], 'minecraft:calcite',
           'minecraft:dark_oak_trapdoor', 'minecraft:dark_oak_door', 'dark_oak', 'orange', 'orange'),
    Scheme('red', [('minecraft:red_terracotta', 5), ('minecraft:terracotta', 2)], 'minecraft:smooth_sandstone',
           'minecraft:dark_oak_trapdoor', 'minecraft:spruce_door', 'spruce', 'yellow', 'yellow'),
    Scheme('pale', [('minecraft:end_stone', 3), ('minecraft:smooth_sandstone', 3), ('minecraft:calcite', 1)], 'minecraft:calcite',
           'minecraft:spruce_trapdoor', 'minecraft:spruce_door', 'spruce', 'cyan', 'cyan'),
]

FLOWERS = ['minecraft:red_tulip', 'minecraft:poppy', 'minecraft:pink_tulip', 'minecraft:red_tulip', 'minecraft:allium', 'minecraft:orange_tulip']
POTS = ['minecraft:potted_red_tulip', 'minecraft:potted_poppy', 'minecraft:potted_pink_tulip', 'minecraft:potted_orange_tulip',
        'minecraft:potted_flowering_azalea_bush', 'minecraft:potted_azalea_bush', 'minecraft:potted_fern', 'minecraft:potted_cactus']
FOOD = ['bread', 'bread', 'apple', 'melon_slice', 'baked_potato', 'honey_bottle', 'cooked_cod', 'beetroot', 'carrot', 'glass_bottle', 'potion',
        'sweet_berries', 'egg', 'wheat', 'bowl', 'cookie']


def style(sc):
    return Style(wood=sc.wood, stone='stone_brick', cloth=sc.cloth, bed=sc.bed, rug=sc.cloth)


def stone(b):
    return b.mix(('minecraft:stone_bricks', 5), ('minecraft:mossy_stone_bricks', 1), ('minecraft:cracked_stone_bricks', 1), ('minecraft:andesite', 1))


def tile_floor(b):
    return b.mix(('minecraft:terracotta', 4), ('minecraft:white_terracotta', 1), ('minecraft:brown_terracotta', 1))


def low_roof(b, x0, z0, x1, z1, y, ridge, gable, overhang=1, eave=None, stairs=TILE_STAIRS, slab=TILE_SLAB):
    """A low-pitched tile roof over the rectangle, rising half a block a row from its eaves at y
    (a bottom slab row, then a top slab row, a block higher every two rows) to its ridge; its
    gable ends walled with `gable` up under it; a cornice of upside-down `eave` stairs under the
    eaves. Returns the y of its highest row."""
    if ridge == 'z':
        tmp = Build(b.name, b.seed)
        tmp.rnd = b.rnd
        top = low_roof(tmp, z0, -x1, z1, -x0, y, 'x', gable, overhang, eave, stairs, slab)
        for p, s in tmp.turned(1).blocks.items():
            b.blocks[p] = s
        return top
    rows = list(range(z0 - overhang, z1 + overhang + 1))
    n = len(rows)
    top = y
    for i in range(n):
        k = min(i, n - 1 - i)  # rows from the nearer eave
        yy = y + k // 2
        top = max(top, yy)
        z = rows[i]
        half = 'bottom' if k % 2 == 0 else 'top'
        for x in range(x0 - overhang, x1 + overhang + 1):
            if k == 0:
                # The eave row: stairs, their low edge outward.
                b.set(x, yy, z, with_props(stairs, facing='south' if i < n / 2 else 'north', half='bottom', shape='straight', waterlogged='false'))
            elif (n % 2 == 1 and i == n // 2):
                b.set(x, yy, z, with_props(slab, type='bottom' if k % 2 == 0 else 'double', waterlogged='false'))
            else:
                b.set(x, yy, z, with_props(slab, type=half, waterlogged='false'))
        # The gable walls up under this row; under a row of top slabs the wall's last half block
        # is the roof's own (a whole block of tile at the gable's edge).
        if z0 <= z <= z1:
            for x in (x0, x1):
                for gy in range(y, yy):
                    b.set(x, gy, z, gable)
                if half == 'top' and k > 0 and not (n % 2 == 1 and i == n // 2):
                    b.set(x, yy, z, with_props(slab, type='double', waterlogged='false'))
    if eave:
        for x in range(x0 - overhang, x1 + overhang + 1):
            b.set(x, y - 1, z0 - overhang, with_props(eave, facing='south', half='top', shape='straight', waterlogged='false'))
            b.set(x, y - 1, z1 + overhang, with_props(eave, facing='north', half='top', shape='straight', waterlogged='false'))
        for z in range(z0 - overhang, z1 + overhang + 1):
            if z0 - overhang < z < z1 + overhang:
                b.put(x0 - overhang, y - 1, z, with_props(eave, facing='east', half='top', shape='straight', waterlogged='false'))
                b.put(x1 + overhang, y - 1, z, with_props(eave, facing='west', half='top', shape='straight', waterlogged='false'))
    return top


def frame_window(b, x, y, z, facing, sc, height=2, box=False, sill=True, shutters=True):
    """A tall window with a white frame's lintel over it, shutters open either side, and a sill
    or a flower box under it on the outside."""
    b.window(x, y, z, facing, pane='minecraft:glass_pane', shutters=sc.shutters if shutters else None, height=height,
             sill=('minecraft:smooth_quartz_slab' if sill and not box else None), box=FLOWERS if box else None)
    b.set(x, y + height, z, sc.trim)


def chimney(b, x, z, y0, y1, cap='minecraft:stone_brick_slab'):
    """A chimney stack from y0 up to y1, its pot on top, smoke curling from it."""
    for y in range(y0, y1 + 1):
        b.set(x, y, z, 'minecraft:bricks')
    b.set(x, y1 + 1, z, 'minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]')
    b.set(x, y1 + 2, z, with_props(cap, type='bottom', waterlogged='false'))
    for dx, dz in SIDES.values():
        b.set(x + dx, y1 + 1, z + dz, with_props('minecraft:brick_slab', type='top', waterlogged='false'))


def house(seed, w=7, d=8, floors=2, roof='low', scheme=None, balcony=True, stairs_side=None, shop=None):
    """A village house, w by d, `floors` storeys, its door in the south wall."""
    b = Build(f'med_house_{seed}', seed)
    rnd = b.rnd
    sc = scheme or SCHEMES[rnd.randrange(len(SCHEMES))]
    st = style(sc)
    p = b.mix(*sc.walls)
    H = 4
    top = floors * H - 1          # the top storey's ceiling (the walls' top course)
    x1, z1 = w - 1, d - 1
    door_x = w // 2 if w % 2 else w // 2 - (rnd.random() < 0.5)
    side = stairs_side or ('west' if door_x > (w - 1) / 2 or rnd.random() < 0.5 else 'east')
    sx = 1 if side == 'west' else w - 2   # the stairs' column
    # Foundations, plinth, walls, quoins.
    b.fill(0, -1, 0, x1, -1, z1, stone(b))
    b.walls(0, 0, x1, z1, 0, 0, stone(b))
    b.walls(0, 0, x1, z1, 1, top, p)
    for x, z in ((0, 0), (x1, 0), (0, z1), (x1, z1)):
        for y in range(1, top + 1):
            b.set(x, y, z, sc.trim if (y // 2) % 2 == 0 else p())
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, tile_floor(b))
    b.clear(1, 0, 1, x1 - 1, top - 1, z1 - 1)
    # Upper floors: planks with beams under them.
    for k in range(1, floors):
        fy = k * H - 1
        for x in range(1, x1):
            for z in range(1, z1):
                b.set(x, fy, z, 'minecraft:stripped_spruce_log[axis=x]' if z % 3 == 0 else st.w('planks'))
        # A string course of trim round the outside at each floor.
        for x in range(0, w):
            for z in (0, z1):
                if not (x in (0, x1)):
                    b.set(x, fy, z, sc.trim)
        for z in range(0, d):
            for x in (0, x1):
                if not (z in (0, z1)):
                    b.set(x, fy, z, sc.trim)
    # The top ceiling.
    if roof != 'terrace':
        for x in range(1, x1):
            for z in range(1, z1):
                b.set(x, top, z, 'minecraft:stripped_spruce_log[axis=z]' if x % 3 == 0 else st.w('planks'))
    else:
        b.fill(1, top, 1, x1 - 1, top, z1 - 1, 'minecraft:smooth_stone')
    # The door: a white frame, a lintel, a lamp beside it, a step of stone.
    b.door(door_x, 0, z1, 'south', sc.door, hinge='left' if door_x < w / 2 else 'right')
    b.set(door_x, 2, z1, sc.trim)
    b.set(door_x, 3, z1 + 1, with_props('minecraft:smooth_quartz_stairs', facing='north', half='top', shape='straight', waterlogged='false')) if floors > 1 and not balcony else None
    # Stairs up to the first floor along the side wall, rising north to land at z 1, a rail
    # round their well; ladders on up from there (in the corner by the front wall).
    zs = z1 - 1 - (d - 3 - H)
    rx = sx + (1 if side == 'west' else -1)
    for k in range(floors - 1):
        y0 = k * H
        if k == 0 and d - 3 >= H:
            b.stairs(sx, y0, zs, 'north', H, st.w('stairs'))
            for z in range(zs - 2, zs + 1):
                b.set(rx, y0 + H, z, with_props(st.w('fence'), waterlogged='false'))
            if zs + 1 < z1 and floors == 2:
                b.set(sx, y0 + H, zs + 1, with_props(st.w('fence'), waterlogged='false'))
        else:
            b.ladder(sx, z1 - 1, y0, y0 + H - 1, 'east' if side == 'west' else 'west')
    # A balcony over the street on the first floor: a door out to it, iron railings, pots.
    if floors > 1 and balcony:
        y = H
        b.door(door_x, y, z1, 'south', sc.door, hinge='right')
        b.set(door_x, y + 2, z1, sc.trim)
        for x in range(door_x - 2, door_x + 3):
            for z in (z1 + 1, z1 + 2):
                b.set(x, y - 1, z, 'minecraft:smooth_stone_slab[type=top,waterlogged=false]')
            b.set(x, y, z1 + 2, 'minecraft:iron_bars')
        for x in (door_x - 2, door_x + 2):
            b.set(x, y, z1 + 1, 'minecraft:iron_bars')
        for x in (door_x - 2, door_x + 2):
            b.set(x, y, z1 + 2, rnd.choice(POTS))
        for x in (door_x - 1, door_x + 1):
            decor.stair(b, x, y - 2, z1 + 1, 'north', 'minecraft:smooth_quartz_stairs', half='top')
        # Bougainvillea up the wall beside the door, over the balcony's edge.
        bx = door_x - 2 if door_x - 2 > 0 else door_x + 2
        if b.is_air(bx, 0, z1 + 1) and b.is_air(bx, 1, z1 + 1):
            decor.bougainvillea(b, bx, 0, z1 + 1, h=3, spread=0, petals=False)
            b.set(bx, -1, z1 + 1, 'minecraft:grass_block')
            b.set(bx, 0, z1 + 1, 'minecraft:flowering_azalea')
    # Windows: two to a wall a storey, tall, framed, shuttered; flower boxes above the ground.
    cols = [x for x in (door_x - 2, door_x + 2) if 1 <= x <= x1 - 1]
    back = [2, w - 3] if w >= 7 else [w // 2]
    rows = [2, d - 3] if d >= 7 else [d // 2]
    for k in range(floors):
        y = k * H + 1
        upper = k > 0
        for x in cols:
            frame_window(b, x, y, z1, 'south', sc, box=upper and rnd.random() < 0.8, sill=upper)
        for x in back:
            frame_window(b, x, y, 0, 'north', sc, box=upper and rnd.random() < 0.4, sill=upper)
        for z in rows:
            for x, f in ((0, 'west'), (x1, 'east')):
                # Not where the stairs run along the wall, below the floor above.
                if (x == sx - (1 if side == 'west' else -1)) and k < floors - 1:
                    continue
                frame_window(b, x, y, z, f, sc, box=upper and rnd.random() < 0.5, sill=upper)
    # A lamp by the door.
    for lx in (door_x + 1, door_x - 1):
        if 0 < lx < x1 and b.is_air(lx, 2, z1 + 1) and b.is_air(lx, 3, z1 + 1):
            decor.wall_lamp(b, lx, 2, z1 + 1, 'south', st)
            break
    # The roof.
    if roof == 'low':
        ridge = 'x' if w >= d else 'z'
        rt = low_roof(b, 0, 0, x1, z1, top + 1, ridge, p, overhang=1, eave='minecraft:smooth_quartz_stairs')
        cx, cz = (x1 - 1, 1) if side == 'west' else (1, 1)
        chimney(b, cx, cz, top + 1, rt + 1)
    elif roof == 'gable':
        ridge = 'x' if w >= d else 'z'
        rt = b.gable_roof(0, 0, x1, z1, top + 1, ridge, TILE_STAIRS, TILE_SLAB, gable=p, overhang=1, eave='minecraft:smooth_quartz_stairs')
        cx, cz = (x1 - 1, 1) if side == 'west' else (1, 1)
        chimney(b, cx, cz, top + 1, rt)
    else:
        terrace(b, sc, st, w, d, top, side)
    b.attic = top + 1 if roof != 'terrace' else None
    # Inside.
    furnish(b, sc, st, w, d, floors, side, sx, door_x, balcony and floors > 1, roof)
    b.anchor('door', door_x, 0, z1 + 1, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.connect()
    return b


def terrace(b, sc, st, w, d, top, side):
    """A flat roof terrace: a parapet, a pergola of vines over a table, pots, a water tank, the
    hatch of the ladder up from below."""
    x1, z1 = w - 1, d - 1
    y = top + 1
    rnd = b.rnd
    b.walls(0, 0, x1, z1, y, y, sc.trim)
    for x in range(0, w):
        for z in (0, z1):
            if (x + z) % 3 == 1 and 0 < x < x1:
                b.set(x, y, z, with_props('minecraft:smooth_quartz_slab', type='bottom', waterlogged='false'))
    b.fill(1, top, 1, x1 - 1, top, z1 - 1, tile_floor(b))
    # The pergola over the front half.
    pz0 = z1 // 2 + 1
    decor.pergola(b, 1, pz0, x1 - 1, z1 - 1, y, 2, st, vines=False)
    decor.dining(b, w // 2, y, (pz0 + z1 - 1) // 2 + (0 if z1 - 1 - pz0 >= 2 else 0), st, seats=2, top='minecraft:candle[candles=3,lit=true,waterlogged=false]')
    for x, z in ((1, 1), (x1 - 1, 1)):
        b.set(x, y, z, rnd.choice(POTS))
    # A water tank (a cauldron) and a lemon tree in a pot at the back.
    b.set(w // 2, y, 1, 'minecraft:water_cauldron[level=3]')
    # The hatch: a ladder from the top storey (over the stairs' landing), a trapdoor in the floor.
    hx = 1 if side == 'west' else x1 - 1
    b.ladder(hx, 1, top - 3, top - 1, 'south')
    b.set(hx, top, 1, with_props(st.w('trapdoor'), facing='north', half='top', open='false', powered='false', waterlogged='false'))
    b.set(hx, y, 1, 'minecraft:air')
    b.set(hx, y + 1, 1, 'minecraft:air')
    b.set(w // 2 + (1 if w // 2 + 1 < x1 else -1), y, 1, 'minecraft:lantern[hanging=false,waterlogged=false]')


def furnish(b, sc, st, w, d, floors, side, sx, door_x, balcony, roof):
    """The rooms: a kitchen and dining room below, bedrooms above."""
    rnd = b.rnd
    H = 4
    x1, z1 = w - 1, d - 1
    inner = [x for x in range(1, x1) if x != sx]
    # Ground floor: the kitchen along the north wall (away from the stairs' landing), facing south.
    kx0 = 1 if side == 'east' else 2
    kx1 = x1 - 2 if side == 'east' else x1 - 1
    length = max(2, kx1 - kx0 + 1)
    decor.kitchen(b, kx0, 0, 1, 'south', length, st, pool=FOOD)
    # A dining table in the middle, laid; a dresser of pots and plates by the door.
    tx = (inner[0] + inner[-1]) // 2
    tz = (2 + z1 - 2) // 2 + 1
    if tz >= z1 - 1:
        tz = z1 - 2
    decor.table(b, tx, 0, tz, st, cloth='white' if rnd.random() < 0.5 else None)
    for (cx, cz, f) in ((tx - 1, tz, 'east'), (tx + 1, tz, 'west'), (tx, tz - 1, 'south')):
        if b.is_air(cx, 0, cz) and cx != sx and 0 < cx < x1:
            decor.chair(b, cx, 0, cz, f, st)
    if b.is_air(tx, 1, tz):
        pass
    # A barrel of wine and amphorae in a corner by the door.
    corner_x = x1 - 1 if side == 'west' else 1
    if b.is_air(corner_x, 0, z1 - 1) and abs(corner_x - door_x) > 0:
        decor.amphorae(b, [(corner_x, z1 - 1)], 0)
    lx = (1 + x1 - 1) // 2
    decor.ceiling_lamp(b, lx, H - 1, (1 + z1 - 1) // 2, st)
    # Upper floors.
    for k in range(1, floors):
        y = k * H
        last = k == floors - 1
        # A bed against the north wall on the side away from the stairs.
        bx = x1 - 1 if side == 'west' else 1
        if rnd.random() < 0.5 or w < 7:
            decor.bedroom_bed(b, bx, y, 1, 'north', st, colour=sc.bed, side='right' if side == 'east' else 'left', chest=True, rug=False)
        else:
            # A double bed: two side by side.
            ox = -1 if side == 'west' else 1
            b.bed(bx, y, 1, 'north', sc.bed)
            b.bed(bx + ox, y, 1, 'north', sc.bed)
            decor.nightstand(b, bx + 2 * ox, y, 1, 'south', st)
        # A wardrobe on the side wall at the front, a rug, a lamp, a chair by the window.
        wx = x1 - 1 if side == 'west' else 1
        wz = z1 - 2 if not balcony or abs(wx - door_x) > 1 else z1 - 3
        if b.is_air(wx, y, wz) and b.is_air(wx, y, wz + 1):
            decor.wardrobe(b, wx, y, wz, 'west' if side == 'west' else 'east', st, width=1)
        decor.rug(b, 2, 3, x1 - 2, z1 - 3, y, sc.cloth, border='white')
        decor.ceiling_lamp(b, (1 + x1 - 1) // 2, y + H - 1, (1 + z1 - 1) // 2, st)
        # A desk with a book, or a chest of drawers with a basin, under the back window.
        dx_ = 2 if side == 'east' else x1 - 2
        if b.is_air(dx_, y, 1) and not (dx_ == bx):
            b.set(dx_, y, 1, 'minecraft:lectern[facing=south,has_book=false,powered=false]' if rnd.random() < 0.4 else 'minecraft:barrel[facing=south,open=false]')
        # Flowers on the inside sills.
        for z in (2, d - 3):
            for x in (1, x1 - 1):
                if b.is_air(x, y, z) and rnd.random() < 0.3 and x != sx:
                    b.set(x, y, z, rnd.choice(POTS))
        if not last and roof == 'terrace':
            pass
    # Every storey's last free corner: a potted plant.
    for k in range(floors):
        y = k * H
        for (x, z) in ((1, z1 - 1), (x1 - 1, z1 - 1)):
            if b.is_air(x, y, z) and x != sx and b.get(x, y - 1, z) and abs(x - door_x) > 0 and rnd.random() < 0.6:
                b.set(x, y, z, rnd.choice(POTS))
