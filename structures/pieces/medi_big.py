"""The Mediterranean village's larger buildings: the church and its campanile, a palazzo, the
osteria, the bakery, the market loggia, the olive press, a windmill, the harbour's quay and
fishermen's store; and the small things of its streets (a fountain, a well, a wayside shrine,
lamps, benches, planters, trees, gardens, carts). Every one a template whose door (or open
side) faces south, its ground floor's feet at y 0.
"""
from kit import Build, SIDES, OPPOSITE, with_props, right_of, left_of
import decor
from decor import Style
from medi import SCHEMES, POTS, FLOWERS, FOOD, TILE_STAIRS, TILE_SLAB, stone, tile_floor, low_roof, frame_window, chimney, style, Scheme

WHITE = SCHEMES[0]
CREAM = SCHEMES[1]
OCHRE = SCHEMES[2]
QUARTZ_STAIRS = 'minecraft:smooth_quartz_stairs'


def plaster(b, sc):
    return b.mix(*sc.walls)


def stained(colour):
    return f'minecraft:{colour}_stained_glass_pane'


def church(seed=11, sc=None):
    """A village church: a nave under a timber roof, a raised façade with a portico and a rose
    window, a chancel with the altar, pews either side of a red aisle, chandeliers; a campanile
    beside the façade with a spiral stair up to its bells."""
    b = Build('med_church', seed)
    sc = sc or (WHITE if seed % 2 else CREAM)
    st = Style(wood='dark_oak', stone='stone_brick', cloth='red', bed='red')
    p = plaster(b, sc)
    W, D, Hn = 11, 19, 9
    x1, z1 = W - 1, D - 1
    b.fill(0, -1, 0, x1, -1, z1, stone(b))
    b.walls(0, 0, x1, z1, 0, 0, stone(b))
    b.walls(0, 0, x1, z1, 1, Hn - 1, p)
    b.clear(1, 0, 1, x1 - 1, Hn + 4, z1 - 1)
    for x in range(1, x1):
        for z in range(1, z1):
            b.set(x, -1, z, 'minecraft:polished_andesite' if (x + z) % 2 else 'minecraft:polished_diorite')
    # Pilasters and a cornice outside.
    for z in range(0, D, 3):
        for x in (0, x1):
            b.column(x, z, 1, Hn - 1, 'minecraft:quartz_pillar[axis=y]')
    for z in range(-1, D + 1):
        decor.stair(b, -1, Hn - 1, z, 'east', QUARTZ_STAIRS, half='top')
        decor.stair(b, x1 + 1, Hn - 1, z, 'west', QUARTZ_STAIRS, half='top')
    # The roof: low, its ridge down the nave, open inside to its timbers.
    low_roof(b, 0, 0, x1, z1, Hn, 'z', p, overhang=1)
    # The façade raised over the roof in a pediment, a cross on top.
    for x in range(0, W):
        tall = Hn + 4 - abs(x - 5) // 2
        for y in range(Hn, tall + 1):
            b.set(x, y, z1, p)
        decor.stair(b, x, tall + 1, z1, 'west' if x < 5 else 'east' if x > 5 else 'north', 'minecraft:stone_brick_stairs') if x != 5 else \
            b.set(x, tall + 1, z1, 'minecraft:chiseled_stone_bricks')
    b.column(5, z1, Hn + 6, Hn + 8, 'minecraft:stone_brick_wall')
    b.set(4, Hn + 7, z1, 'minecraft:stone_brick_wall')
    b.set(6, Hn + 7, z1, 'minecraft:stone_brick_wall')
    # The rose window.
    for (x, y, c) in ((5, Hn + 1, 'yellow'), (4, Hn + 1, 'orange'), (6, Hn + 1, 'orange'), (5, Hn, 'red'), (5, Hn + 2, 'red')):
        b.set(x, y, z1, stained(c))
    for (x, y) in ((4, Hn), (6, Hn), (4, Hn + 2), (6, Hn + 2)):
        b.set(x, y, z1, 'minecraft:chiseled_quartz_block')
    # The portal under a portico of two columns and a pediment; a lantern either side.
    b.door(5, 0, z1, 'south', 'minecraft:dark_oak_door')
    for x in (4, 6):
        b.column(x, z1, 0, 3, 'minecraft:quartz_pillar[axis=y]')
    b.set(5, 2, z1, 'minecraft:chiseled_quartz_block')
    b.set(5, 3, z1, 'minecraft:quartz_block')
    for x in (3, 7):
        b.column(x, z1 + 1, 0, 3, 'minecraft:quartz_pillar[axis=y]')
    for x in range(2, 9):
        b.set(x, 4, z1 + 1, with_props('minecraft:smooth_quartz_slab', type='double', waterlogged='false'))
        b.set(x, 4, z1, with_props('minecraft:smooth_quartz_slab', type='double', waterlogged='false'))
    for x in range(2, 9):
        h = 5 + (2 - abs(x - 5) // 1 if abs(x - 5) <= 2 else 0) // 2
        b.set(x, 5, z1 + 1, with_props(QUARTZ_STAIRS, facing='east' if x < 5 else 'west', half='bottom', shape='straight', waterlogged='false') if x != 5
              else 'minecraft:smooth_quartz')
    b.set(5, 6, z1 + 1, with_props('minecraft:smooth_quartz_slab', type='bottom', waterlogged='false'))
    for x in (4, 5, 6):
        b.set(x, -1, z1 + 1, 'minecraft:smooth_stone')
    for x in (2, 8):
        decor.wall_lamp(b, x, 2, z1 + 1, 'south', st)
    # Tall windows of coloured glass down both sides.
    for z in (2, 5, 8, 11, 14):
        for x, f in ((0, 'west'), (x1, 'east')):
            for y in range(2, 6):
                b.set(x, y, z, stained('white' if y < 5 else 'light_blue') if z % 2 else stained('yellow' if y < 5 else 'orange'))
            b.set(x, 6, z, 'minecraft:chiseled_quartz_block')
    # Inside: the chancel raised a step at the north end, the altar, a cross, candles.
    for x in range(1, x1):
        for z in range(1, 5):
            b.set(x, -1, z, 'minecraft:polished_diorite')
            b.set(x, 0, z, 'minecraft:smooth_quartz_slab[type=bottom,waterlogged=false]')
    for x in range(3, 8):
        decor.stair(b, x, 0, 5, 'north', QUARTZ_STAIRS)
    for x in (4, 5, 6):
        b.set(x, 0, 2, 'minecraft:quartz_block' if x == 5 else 'minecraft:chiseled_quartz_block')
        b.set(x, 1, 2, 'minecraft:white_candle[candles=3,lit=true,waterlogged=false]' if x != 5 else 'minecraft:gold_block')
    b.set(5, 2, 2, 'minecraft:white_candle[candles=1,lit=true,waterlogged=false]')
    b.column(5, 1, 1, 6, 'minecraft:stripped_dark_oak_log[axis=y]')
    b.set(4, 5, 1, 'minecraft:stripped_dark_oak_log[axis=x]')
    b.set(6, 5, 1, 'minecraft:stripped_dark_oak_log[axis=x]')
    for y in range(2, 6):
        b.set(5, y, 0, stained('yellow' if y > 3 else 'white'))
    b.set(2, 0, 4, 'minecraft:lectern[facing=south,has_book=true,powered=false]')
    b.mark(2, 0, 4, book=True)
    for x in (1, x1 - 1):
        b.set(x, 0, 1, 'minecraft:smooth_quartz')
        b.set(x, 1, 1, 'minecraft:candle[candles=4,lit=true,waterlogged=false]')
        decor.potted(b, x, 0, 3, ['minecraft:potted_white_tulip', 'minecraft:potted_lily_of_the_valley', 'minecraft:potted_oxeye_daisy'])
    # The aisle and the pews, a font by the door, banners on the walls.
    for z in range(5, z1):
        b.set(5, 0, z, 'minecraft:red_carpet')
    for z in range(7, z1 - 2, 2):
        for x in (1, 2, 3, 7, 8, 9):
            decor.chair(b, x, 0, z, 'north', st)
    b.set(1, 0, z1 - 1, 'minecraft:water_cauldron[level=3]')
    b.set(x1 - 1, 0, z1 - 1, 'minecraft:water_cauldron[level=3]')
    for z in (6, 12):
        for x, f in ((1, 'east'), (x1 - 1, 'west')):
            decor.banner(b, x, 4, z, f, 'white', [('yellow', 'cross'), ('red', 'border')])
    for z in (3, 9, 15):
        for x in (1, x1 - 1):
            b.set(x, 5, z, with_props('minecraft:dark_oak_fence', waterlogged='false'))
            b.set(x, 4, z, 'minecraft:lantern[hanging=true,waterlogged=false]')
    for z in (7, 11, 15):
        decor.ceiling_lamp(b, 5, Hn + 3, z, st, drop=5)
    b.npc('priest', 5, 1, 4, 'south')
    # The campanile, beside the façade on the east: 7 by 7, its spiral stair round a post in its
    # north-west corner, the belfry open on all four sides, a pyramid of tiles over it.
    tx0, tz0 = x1, z1 - 6
    tx1, tz1 = tx0 + 6, z1
    th = 26
    belfry = 19
    b.fill(tx0, -1, tz0, tx1, -1, tz1, stone(b))
    b.walls(tx0, tz0, tx1, tz1, 0, th, p)
    b.walls(tx0, tz0, tx1, tz1, 0, 0, stone(b))
    for x, z in ((tx0, tz0), (tx1, tz0), (tx0, tz1), (tx1, tz1)):
        b.column(x, z, 1, th, 'minecraft:quartz_pillar[axis=y]')
    b.clear(tx0 + 1, 0, tz0 + 1, tx1 - 1, th - 1, tz1 - 1)
    b.fill(tx0 + 1, -1, tz0 + 1, tx1 - 1, -1, tz1 - 1, 'minecraft:polished_andesite')
    cx, cz = tx0 + 2, tz0 + 2
    b.spiral(cx, cz, 0, belfry + 1, 'minecraft:stone_brick_slab', 'minecraft:stone_brick_slab', post='minecraft:stone_bricks', start=5)
    # A door from the nave, slit windows up the shaft, lamps on the way.
    b.door(x1, 0, tz0 + 4, 'east', 'minecraft:dark_oak_door')
    for y in range(4, belfry - 1, 5):
        for (x, z, f) in ((tx1, tz0 + 3, 'east'), (tx0 + 3, tz0, 'north')):
            b.set(x, y, z, 'minecraft:glass_pane')
            b.set(x, y + 1, z, 'minecraft:glass_pane')
        b.set(tx1 - 1, y + 1, tz1 - 1, 'minecraft:lantern[hanging=false,waterlogged=false]')
        b.set(tx1 - 1, y, tz1 - 1, with_props('minecraft:stone_brick_wall'))
        for yy in range(1, y):
            pass
    # Landings round the shaft every five blocks for the lamps' posts to stand on.
    for y in range(3, belfry - 1, 5):
        for x in range(tx0 + 4, tx1):
            for z in range(tz0 + 1, tz1):
                b.set(x, y, z, 'minecraft:stone_brick_slab[type=top,waterlogged=false]')
        for x in range(tx0 + 1, tx0 + 4):
            for z in range(tz0 + 4, tz1):
                b.set(x, y, z, 'minecraft:stone_brick_slab[type=top,waterlogged=false]')
    # The belfry's floor, open over the stair, a rail round it.
    by = belfry
    for x in range(tx0 + 1, tx1):
        for z in range(tz0 + 1, tz1):
            if not (cx - 1 <= x <= cx + 1 and cz - 1 <= z <= cz + 1):
                b.set(x, by, z, 'minecraft:polished_andesite')
    for x in range(cx - 1, cx + 2):
        if b.is_air(x, by + 1, cz + 2):
            pass
    for z in range(cz - 1, cz + 2):
        b.set(cx + 2, by + 1, z, 'minecraft:dark_oak_fence')
    b.set(cx + 2, by + 1, cz + 2, 'minecraft:dark_oak_fence')
    b.set(cx - 1, by + 1, cz + 2, 'minecraft:dark_oak_fence')
    b.set(cx + 1, by + 1, cz + 2, 'minecraft:dark_oak_fence')
    for side in ('n', 's', 'e', 'w'):
        for i in range(2, 5):
            for y in range(by + 1, by + 4):
                if side == 'n':
                    b.set(tx0 + i, y, tz0, 'minecraft:air' if y > by + 1 else 'minecraft:stone_brick_wall')
                elif side == 's':
                    b.set(tx0 + i, y, tz1, 'minecraft:air' if y > by + 1 else 'minecraft:stone_brick_wall')
                elif side == 'e':
                    b.set(tx1, y, tz0 + i, 'minecraft:air' if y > by + 1 else 'minecraft:stone_brick_wall')
                else:
                    b.set(tx0, y, tz0 + i, 'minecraft:air' if y > by + 1 else 'minecraft:stone_brick_wall')
        for (x, z, f) in ((tx0 + 2, tz0, 'east'), (tx0 + 4, tz0, 'west'), (tx0 + 2, tz1, 'east'), (tx0 + 4, tz1, 'west')):
            decor.stair(b, x, by + 4, z, f, QUARTZ_STAIRS, half='top')
        for (x, z, f) in ((tx0, tz0 + 2, 'south'), (tx0, tz0 + 4, 'north'), (tx1, tz0 + 2, 'south'), (tx1, tz0 + 4, 'north')):
            decor.stair(b, x, by + 4, z, f, QUARTZ_STAIRS, half='top')
    ceil = by + 5
    b.fill(tx0 + 1, ceil, tz0 + 1, tx1 - 1, ceil, tz1 - 1, 'minecraft:smooth_stone')
    for x in range(tx0, tx1 + 1):
        for z in range(tz0, tz1 + 1):
            b.set(x, ceil, z, b.get(x, ceil, z) or p)
    b.set(tx0 + 4, ceil - 1, tz0 + 4, 'minecraft:bell[attachment=ceiling,facing=north,powered=false]')
    b.set(tx0 + 3, ceil - 1, tz0 + 5, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.set(tx0 + 5, ceil - 1, tz0 + 3, 'minecraft:lantern[hanging=true,waterlogged=false]')
    for y in range(ceil + 1, th + 1):
        b.walls(tx0, tz0, tx1, tz1, y, y, p)
    b.hip_roof(tx0, tz0, tx1, tz1, th + 1, TILE_STAIRS, TILE_SLAB, overhang=1, fill='minecraft:smooth_stone')
    b.column(tx0 + 3, tz0 + 3, th + 4, th + 6, 'minecraft:iron_bars')
    b.set(tx0 + 3, th + 7, tz0 + 3, 'minecraft:lightning_rod[facing=up,powered=false,waterlogged=false]')
    b.clear(tx0 + 1, ceil + 1, tz0 + 1, tx1 - 1, th, tz1 - 1)
    b.fill(tx0 + 1, th, tz0 + 1, tx1 - 1, th, tz1 - 1, 'minecraft:smooth_stone')
    b.anchor('door', 5, 0, z1 + 2, 'south')
    b.attic = Hn + 1
    b.kind = 'home'
    b.connect()
    return b


def osteria(seed=21, sc=None):
    """The village inn: a dining room of tables and a bar of barrels and jars below, rooms for
    travellers above; a terrace under a vine pergola in front, its sign hung out."""
    b = Build('med_osteria', seed)
    sc = sc or OCHRE
    st = Style(wood='spruce', stone='stone_brick', cloth='red', bed='red')
    p = plaster(b, sc)
    W, D, H = 11, 9, 4
    x1, z1 = W - 1, D - 1
    top = 2 * H - 1
    b.fill(0, -1, 0, x1, -1, z1, stone(b))
    b.walls(0, 0, x1, z1, 0, 0, stone(b))
    b.walls(0, 0, x1, z1, 1, top, p)
    for x, z in ((0, 0), (x1, 0), (0, z1), (x1, z1)):
        b.column(x, z, 0, top, 'minecraft:stone_bricks')
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, tile_floor(b))
    b.clear(1, 0, 1, x1 - 1, top - 1, z1 - 1)
    for x in range(1, x1):
        for z in range(1, z1):
            b.set(x, H - 1, z, 'minecraft:stripped_spruce_log[axis=x]' if z % 3 == 0 else 'minecraft:spruce_planks')
            b.set(x, top, z, 'minecraft:spruce_planks')
    # The door, wide windows either side of it.
    b.door(5, 0, z1, 'south', 'minecraft:spruce_door', double=True)
    for x in (2, 8):
        b.window(x, 1, z1, 'south', shutters=sc.shutters, height=2, width=1)
        b.set(x, 3, z1, sc.trim)
    for x in (2, 5, 8):
        frame_window(b, x, H + 1, z1, 'south', sc, box=True)
        frame_window(b, x, H + 1, 0, 'north', sc, box=False)
    for z in (3, 6):
        for x, f in ((0, 'west'), (x1, 'east')):
            frame_window(b, x, 1, z, f, sc, sill=False)
            frame_window(b, x, H + 1, z, f, sc, box=z == 3)
    # Inside: the bar along the back wall, barrels of wine racked on the west wall, tables.
    for x in range(2, 9):
        if x in (4, 7):
            b.set(x, 0, 2, 'minecraft:spruce_planks')
        else:
            b.set(x, 0, 2, 'minecraft:barrel[facing=south,open=false]')
        b.set(x, 1, 2, b.rnd.choice(['minecraft:brewing_stand[has_bottle_0=true,has_bottle_1=true,has_bottle_2=false]',
                                     'minecraft:decorated_pot[cracked=false,facing=south,waterlogged=false]', 'minecraft:candle[candles=2,lit=true,waterlogged=false]',
                                     'minecraft:flower_pot', 'minecraft:air', 'minecraft:air']))
    for x in range(2, 9):
        decor.shelf(b, x, 2, 1, 'south', st, decor.pantry_items(b, 3, ['potion', 'glass_bottle', 'honey_bottle', 'bread', 'apple', 'melon_slice', 'cooked_cod']))
    for z in range(4, 8):
        b.set(1, 0, z, 'minecraft:barrel[facing=east,open=false]')
        b.set(1, 1, z, 'minecraft:barrel[facing=east,open=false]')
    decor.amphorae(b, [(9, 3), (9, 4)], 0)
    for (tx, tz) in ((4, 5), (7, 5)):
        decor.dining(b, tx, 0, tz, st, seats=4, cloth='white', top=None)
        b.set(tx, 2, tz, 'minecraft:air')
    b.set(9, 0, 7, 'minecraft:spruce_stairs[facing=west,half=bottom,shape=straight,waterlogged=false]')
    b.set(9, 0, 6, with_props(st.w('fence'), waterlogged='false'))
    b.set(9, 1, 6, 'minecraft:candle[candles=3,lit=true,waterlogged=false]')
    for (lx, lz) in ((4, 5), (7, 5), (5, 3)):
        decor.ceiling_lamp(b, lx, H - 1, lz, st)
    b.set(1, 0, 3, 'minecraft:smoker[facing=east,lit=true]')
    b.set(1, 1, 3, 'minecraft:smoker[facing=east,lit=true]')
    b.npc('innkeeper', 5, 0, 3, 'south')
    # Stairs up from the back, east side, to the guest rooms.
    b.stairs(x1 - 1, 0, 7, 'north', H, 'minecraft:spruce_stairs')
    for z in range(4, 8):
        b.set(x1 - 2, H, z, 'minecraft:spruce_fence')
    for x in range(1, x1):
        if x != x1 - 1:
            b.set(x, H, 4, b.get(x, H, 4) if x == x1 - 2 else 'minecraft:spruce_planks')
    # Upstairs: a partition with doors, two rooms, a bed and a chest each.
    for z in range(1, z1):
        b.set(5, H, z, 'minecraft:spruce_planks' if z != 4 else 'minecraft:air')
        b.set(5, H + 1, z, 'minecraft:spruce_planks' if z != 4 else 'minecraft:air')
        b.set(5, H + 2, z, 'minecraft:spruce_planks')
    b.door(5, H, 4, 'west', 'minecraft:spruce_door')
    for x in range(1, x1):
        b.set(x, H, 4, 'minecraft:air') if x not in (5, x1 - 2) else None
    for (bx, f) in ((1, 'north'), (3, 'north')):
        decor.bedroom_bed(b, bx, H, 1, 'north', st, colour='red', chest=False, rug=False)
    decor.bedroom_bed(b, x1 - 3, H, 1, 'north', st, colour='white', chest=False, rug=False)
    b.chest(1, H, z1 - 1, 'north')
    b.chest(x1 - 3, H, z1 - 1, 'north')
    decor.rug(b, 2, 5, 4, 7, H, 'red', 'white')
    for (lx, lz) in ((3, 4), (8, 3), (8, 6)):
        decor.ceiling_lamp(b, lx, top, lz, st)
    # The roof, a chimney.
    rt = low_roof(b, 0, 0, x1, z1, top + 1, 'x', p, overhang=1, eave=QUARTZ_STAIRS)
    chimney(b, 1, 3, top + 1, rt + 1)
    # The terrace in front: a stone floor, a pergola of vines, tables, the sign.
    for x in range(0, W):
        for z in range(z1 + 1, z1 + 6):
            b.set(x, -1, z, b.mix(('minecraft:stone_bricks', 3), ('minecraft:polished_andesite', 1))())
    decor.pergola(b, 0, z1 + 2, x1, z1 + 5, 0, 3, st, vines=True)
    for tx in (2, 8):
        decor.dining(b, tx, 0, z1 + 3, st, seats=2, top='minecraft:candle[candles=1,lit=true,waterlogged=false]')
    for (x, z) in ((0, z1 + 1), (x1, z1 + 1)):
        decor.potted(b, x, 0, z, POTS)
    decor.sign_board(b, 3, 2, z1 + 1, 'south', ['', 'OSTERIA', '~', ''], st)
    for x in (4, 6):
        b.set(x, 0, z1 + 1, 'minecraft:air')
    decor.wall_lamp(b, 7, 2, z1 + 1, 'south', st)
    b.anchor('door', 5, 0, z1 + 6, 'south')
    b.attic = top + 1
    b.connect()
    return b


def bakery(seed=31, sc=None):
    """The bakery: a shop of bread behind a counter, the great oven of brick in the back, sacks
    of flour; the baker's rooms above."""
    b = Build('med_bakery', seed)
    sc = sc or CREAM
    st = Style(wood='oak', stone='brick', cloth='yellow', bed='yellow')
    p = plaster(b, sc)
    W, D, H = 9, 9, 4
    x1, z1 = W - 1, D - 1
    top = 2 * H - 1
    b.fill(0, -1, 0, x1, -1, z1, stone(b))
    b.walls(0, 0, x1, z1, 0, 0, stone(b))
    b.walls(0, 0, x1, z1, 1, top, p)
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, tile_floor(b))
    b.clear(1, 0, 1, x1 - 1, top - 1, z1 - 1)
    for x in range(1, x1):
        for z in range(1, z1):
            b.set(x, H - 1, z, 'minecraft:oak_planks' if z % 3 else 'minecraft:stripped_oak_log[axis=x]')
            b.set(x, top, z, 'minecraft:oak_planks')
    b.door(4, 0, z1, 'south', 'minecraft:oak_door')
    # A shop window of two panes, an awning of banners over it, the sign.
    for x in (1, 2, 6, 7):
        b.set(x, 1, z1, 'minecraft:glass_pane')
        b.set(x, 2, z1, 'minecraft:glass_pane')
    for x in range(1, 8):
        if x != 4:
            decor.banner(b, x, 3, z1 + 1, 'south', 'white' if x % 2 else 'red')
    decor.sign_board(b, 4, 4, z1 + 1, 'south', ['', 'FORNO', '', ''], st)
    for x in (2, 6):
        frame_window(b, x, H + 1, z1, 'south', sc, box=True)
        frame_window(b, x, H + 1, 0, 'north', sc)
    for x, f in ((0, 'west'), (x1, 'east')):
        frame_window(b, x, H + 1, 4, f, sc, box=True)
        frame_window(b, x, 1, 4, f, sc, sill=False)
    # The counter across the shop, bread on shelves behind it.
    for x in range(1, 8):
        if x == 4:
            continue
        b.set(x, 0, 5, 'minecraft:oak_planks' if x % 2 else 'minecraft:barrel[facing=south,open=false]')
        b.set(x, 1, 5, b.rnd.choice(['minecraft:cake[bites=0]', 'minecraft:air', 'minecraft:hay_block[axis=x]', 'minecraft:flower_pot']))
    b.set(4, 0, 5, with_props('minecraft:oak_fence_gate', facing='south', in_wall='false', open='false', powered='false'))
    for x in range(1, 8):
        decor.shelf(b, x, 2, 4, 'south', st, ['bread', 'bread', 'cookie' if x % 3 == 0 else 'bread'])
    # The oven: a dome of brick on the back wall, its mouth (a lit furnace), its flue.
    for x in range(2, 7):
        for y in (0, 1):
            b.set(x, y, 1, 'minecraft:bricks')
    for x in range(3, 6):
        b.set(x, 2, 1, 'minecraft:bricks')
        b.set(x, 0, 2, 'minecraft:bricks')
    b.set(4, 0, 2, 'minecraft:furnace[facing=south,lit=true]')
    b.set(3, 0, 2, 'minecraft:smoker[facing=south,lit=true]')
    b.set(5, 0, 2, 'minecraft:blast_furnace[facing=south,lit=true]')
    b.set(4, 1, 2, 'minecraft:brick_slab[type=bottom,waterlogged=false]')
    for y in range(3, top + 5):
        b.set(4, y, 1, 'minecraft:bricks')
    b.set(4, top + 5, 1, 'minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]')
    # Flour sacks and wood for the oven.
    for (x, z) in ((1, 1), (1, 2), (7, 1)):
        b.set(x, 0, z, 'minecraft:white_wool')
    b.set(1, 1, 1, 'minecraft:white_wool')
    decor.woodpile(b, 7, 0, 2, 'z', 2, 2, 'oak')
    for (lx, lz) in ((2, 3), (6, 3), (4, 7)):
        decor.ceiling_lamp(b, lx, H - 1, lz, st)
    b.npc('baker', 4, 0, 3, 'south')
    # The baker's rooms above, by a ladder in the shop's corner.
    b.ladder(7, 7, 0, H - 1, 'west')
    decor.bedroom_bed(b, 2, H, 1, 'north', st, colour='yellow')
    decor.kitchen(b, 4, H, 1, 'south', 3, st, oven='minecraft:furnace', hood=False)
    decor.dining(b, 4, H, 5, st, seats=2, cloth='yellow')
    decor.wardrobe(b, 1, H, 5, 'east', st, width=2)
    for (lx, lz) in ((3, 3), (5, 6)):
        decor.ceiling_lamp(b, lx, top, lz, st)
    rt = low_roof(b, 0, 0, x1, z1, top + 1, 'x', p, overhang=1, eave=QUARTZ_STAIRS)
    b.anchor('door', 4, 0, z1 + 1, 'south')
    b.attic = top + 1
    b.connect()
    return b


def loggia(seed=41):
    """The market loggia: an open hall of round arches on stone columns under a tile roof, its
    stalls of fruit, flowers, fish and pots."""
    b = Build('med_loggia', seed)
    st = Style(wood='spruce', stone='stone_brick')
    W, D, H = 13, 7, 5
    x1, z1 = W - 1, D - 1
    b.fill(0, -1, 0, x1, -1, z1, b.mix(('minecraft:polished_andesite', 2), ('minecraft:stone_bricks', 2), ('minecraft:smooth_stone', 1)))
    # Columns every three, arches between them on all sides.
    cols = [(x, z) for x in range(0, W, 3) for z in (0, z1)] + [(x, z) for x in (0, x1) for z in range(0, D, 3)]
    for (x, z) in set(cols):
        b.column(x, z, 0, H - 2, 'minecraft:stone_bricks' if (x, z) in ((0, 0), (x1, 0), (0, z1), (x1, z1)) else 'minecraft:quartz_pillar[axis=y]')
        b.set(x, 0, z, 'minecraft:stone_bricks')
    for x in range(0, W):
        for z in (0, z1):
            b.set(x, H - 1, z, 'minecraft:stone_bricks')
            if x % 3 == 1:
                decor.stair(b, x, H - 2, z, 'east', 'minecraft:stone_brick_stairs', half='top')
            elif x % 3 == 2:
                decor.stair(b, x, H - 2, z, 'west', 'minecraft:stone_brick_stairs', half='top')
    for z in range(0, D):
        for x in (0, x1):
            b.set(x, H - 1, z, 'minecraft:stone_bricks')
            if z % 3 == 1:
                decor.stair(b, x, H - 2, z, 'south', 'minecraft:stone_brick_stairs', half='top')
            elif z % 3 == 2:
                decor.stair(b, x, H - 2, z, 'north', 'minecraft:stone_brick_stairs', half='top')
    b.fill(1, H - 1, 1, x1 - 1, H - 1, z1 - 1, 'minecraft:spruce_planks')
    for x in range(1, x1):
        b.set(x, H - 1, 3, 'minecraft:stripped_spruce_log[axis=x]')
    low_roof(b, 0, 0, x1, z1, H, 'x', 'minecraft:stone_bricks', overhang=1, eave='minecraft:stone_brick_stairs')
    # Stalls inside, their awnings striped.
    goods = [
        ['minecraft:melon', 'minecraft:pumpkin', 'minecraft:hay_block[axis=y]'],
        ['minecraft:potted_red_tulip', 'minecraft:potted_poppy', 'minecraft:potted_azure_bluet', 'minecraft:potted_allium'],
        ['minecraft:decorated_pot[cracked=false,facing=north,waterlogged=false]', 'minecraft:flower_pot', 'minecraft:barrel[facing=up,open=false]'],
        ['minecraft:dried_kelp_block', 'minecraft:barrel[facing=up,open=false]', 'minecraft:prismarine'],
    ]
    for i, x in enumerate((2, 7)):
        for j, (z, f) in enumerate(((2, 'south'),)):
            g = goods[(i * 2 + j) % len(goods)]
            for k in range(3):
                b.set(x + k, 0, 2, 'minecraft:barrel[facing=up,open=false]' if k != 1 else 'minecraft:spruce_planks')
                b.set(x + k, 1, 2, b.rnd.choice(g))
            b.set(x + 1, 0, 1, 'minecraft:spruce_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
            b.npc('merchant', x + 1, 0, 1, 'south')
    for x in (2, 3, 4):
        b.set(x, 0, 4, with_props('minecraft:spruce_slab', type='top', waterlogged='false'))
        b.set(x, 1, 4, b.rnd.choice(goods[1]))
    for x in (8, 9, 10):
        b.set(x, 0, 4, with_props('minecraft:spruce_slab', type='top', waterlogged='false'))
        b.set(x, 1, 4, b.rnd.choice(goods[3]))
    for (x, z) in ((3, 3), (6, 3), (9, 3)):
        decor.ceiling_lamp(b, x, H - 1, z, st, drop=1)
    decor.crates(b, 11, 0, 1, st, n=3)
    b.anchor('door', 6, 0, z1 + 1, 'south')
    b.kind = 'open'
    b.attic = H
    b.connect()
    return b


def olive_press(seed=51):
    """The olive press: a barn of stone, the round basin of the mill with its stone wheel and the
    beam its donkey turns, the presses, the oil in jars and barrels."""
    b = Build('med_press', seed)
    st = Style(wood='spruce', stone='stone_brick')
    W, D, H = 13, 11, 6
    x1, z1 = W - 1, D - 1
    r = b.mix(('minecraft:stone_bricks', 3), ('minecraft:cobblestone', 2), ('minecraft:andesite', 2), ('minecraft:mossy_cobblestone', 1))
    b.fill(0, -1, 0, x1, -1, z1, r)
    b.walls(0, 0, x1, z1, 0, H - 1, r)
    b.clear(1, 0, 1, x1 - 1, H + 3, z1 - 1)
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, b.mix(('minecraft:packed_mud', 2), ('minecraft:coarse_dirt', 1), ('minecraft:cobblestone', 1)))
    b.door(6, 0, z1, 'south', 'minecraft:spruce_door', double=True)
    for x in (2, 10):
        b.set(x, 2, z1, 'minecraft:iron_bars')
        b.set(x, 3, z1, 'minecraft:iron_bars')
    for z in (3, 7):
        for x in (0, x1):
            b.set(x, 3, z, 'minecraft:iron_bars')
    # The mill: a round basin, the upright wheel in it, the beam out to the donkey's path.
    cx, cz = 6, 4
    for (x, z) in b.disc_cells(cx, cz, 2):
        b.set(x, 0, z, 'minecraft:smooth_stone_slab[type=bottom,waterlogged=false]' if ((x - cx) ** 2 + (z - cz) ** 2) <= 1 else 'minecraft:smooth_stone')
    for y in range(1, 4):
        b.set(cx, y, cz, 'minecraft:stripped_spruce_log[axis=y]')
    for (x, y) in ((cx - 1, 1), (cx - 1, 2), (cx - 1, 3), (cx - 2, 2)):
        b.set(x, y, cz, 'minecraft:smooth_stone')
    b.set(cx, 4, cz, 'minecraft:spruce_planks')
    b.fill(cx + 1, 3, cz, cx + 4, 3, cz, 'minecraft:stripped_spruce_log[axis=x]')
    # The presses: a beam over a stack of mats, a screw; jars and barrels along the walls.
    for x in (2, 10):
        b.set(x, 0, 1, 'minecraft:smooth_stone')
        b.set(x, 1, 1, 'minecraft:hay_block[axis=y]')
        b.set(x, 2, 1, 'minecraft:spruce_planks')
        b.column(x, 1, 3, H - 1, 'minecraft:spruce_fence')
    decor.amphorae(b, [(x, 1) for x in (3, 4, 8, 9)] + [(1, z) for z in range(3, 8)], 0)
    for z in range(3, 8):
        b.set(x1 - 1, 0, z, 'minecraft:barrel[facing=west,open=false]')
        if z % 2:
            b.set(x1 - 1, 1, z, 'minecraft:barrel[facing=west,open=false]')
    b.fill(1, H - 1, 1, x1 - 1, H - 1, z1 - 1, 'minecraft:air')
    for x in range(1, x1):
        for z in (3, 7):
            b.set(x, H - 1, z, 'minecraft:stripped_spruce_log[axis=x]')
    for (lx, lz) in ((3, 3), (9, 3), (4, 7), (8, 7)):
        decor.ceiling_lamp(b, lx, H - 1, lz, st, drop=1)
    b.gable_roof(0, 0, x1, z1, H, 'x', TILE_STAIRS, TILE_SLAB, gable=r, overhang=1)
    b.entities.append((9, 0, 7, 'minecraft:donkey', {'PersistenceRequired': '1b', 'Tame': '1b', 'Rotation': '[90f,0f]'}))
    b.npc('olive_grower', 6, 0, 8, 'south')
    b.anchor('door', 6, 0, z1 + 1, 'south')
    b.kind = 'work'
    b.attic = H
    b.connect()
    return b


def windmill(seed=61):
    """A windmill of the islands: a round white tower of three floors, a cap of timber, its sails
    of canvas on a hub; millstones and sacks inside, a ladder up through it."""
    b = Build('med_windmill', seed)
    st = Style(wood='spruce', stone='stone_brick')
    cx, cz, r = 4, 4, 3.6
    H = 4
    floors = 3
    top = floors * H
    wall = b.mix(('minecraft:calcite', 3), ('minecraft:white_concrete', 2))
    for (x, z) in b.disc_cells(cx, cz, r):
        b.set(x, -1, z, 'minecraft:stone_bricks')
    b.cylinder(cx, cz, r, 0, top, wall, hollow=True)
    b.cylinder(cx, cz, r, 0, 0, 'minecraft:stone_bricks', hollow=True)
    inner = [(x, z) for (x, z) in b.disc_cells(cx, cz, r - 1.2)]
    for (x, z) in inner:
        for y in range(0, top + 1):
            b.set(x, y, z, 'minecraft:air')
        b.set(x, -1, z, 'minecraft:spruce_planks')
    for k in range(1, floors):
        for (x, z) in inner:
            b.set(x, k * H - 1, z, 'minecraft:spruce_planks')
    # Door to the south, windows round, a ladder up the north side through every floor.
    b.door(cx, 0, cz + 3, 'south', 'minecraft:spruce_door')
    for k in range(floors):
        y = k * H + 1
        for (x, z, f) in ((cx + 3, cz, 'east'), (cx - 3, cz, 'west'), (cx + 2, cz - 3, 'north')) if k else ((cx + 3, cz, 'east'), (cx - 3, cz, 'west')):
            b.set(x, y, z, 'minecraft:glass_pane')
            b.set(x, y + 1, z, 'minecraft:glass_pane')
    b.ladder(cx, cz - 2, 0, top - 1, 'south')
    # Millstones on the middle floor, sacks, the gears overhead.
    y = H
    for (x, z) in ((cx - 1, cz), (cx, cz), (cx + 1, cz), (cx, cz + 1), (cx, cz - 1)):
        pass
    b.set(cx, y, cz, 'minecraft:smooth_stone')
    for dx, dz in SIDES.values():
        b.set(cx + dx, y, cz + dz, 'minecraft:smooth_stone_slab[type=bottom,waterlogged=false]')
    b.set(cx, y + 1, cz, 'minecraft:grindstone[face=floor,facing=north]')
    b.column(cx, cz, y + 2, top - 1, 'minecraft:stripped_spruce_log[axis=y]')
    for (x, z) in ((cx + 2, cz + 1), (cx + 2, cz - 1), (cx - 2, cz + 1)):
        b.set(x, y, z, 'minecraft:white_wool')
    b.set(cx - 2, y, cz - 1, 'minecraft:barrel[facing=up,open=false]')
    for (x, z) in ((cx - 2, cz + 1), (cx + 2, cz + 1)):
        b.set(x, 0, z, 'minecraft:hay_block[axis=y]')
    b.set(cx + 2, 0, cz - 1, 'minecraft:barrel[facing=up,open=false]')
    b.set(cx - 2, 0, cz - 1, 'minecraft:chest[facing=east,type=single,waterlogged=false]')
    for k in range(floors):
        decor.ceiling_lamp(b, cx + 1, (k + 1) * H - 1 if k < floors - 1 else top, cz + 1, st)
    # The cap: a cone of timber over the tower.
    b.cone_roof(cx, cz, 4, top + 1, 'minecraft:spruce_stairs', 'minecraft:spruce_slab', top_block='minecraft:spruce_planks')
    for (x, z) in inner:
        b.set(x, top, z, 'minecraft:spruce_planks')
    # The sails: a hub out from the cap to the south, four arms of fence with canvas on them.
    hy = top + 1
    hz = cz + 5
    b.set(cx, hy, cz + 4, 'minecraft:stripped_spruce_log[axis=z]')
    b.set(cx, hy, hz, 'minecraft:spruce_log[axis=z]')
    for i in range(1, 8):
        for (dx, dy) in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            x, y = cx + dx * i, hy + dy * i
            if y < 1:
                continue
            b.set(x, y, hz, 'minecraft:spruce_fence')
            if i >= 2:
                ox, oy = (0, 1) if dx else (1, 0)
                sx_, sy_ = x + ox * (1 if dx > 0 or dy < 0 else -1), y + oy * (1 if dy > 0 or dx > 0 else -1)
                if sy_ >= 1:
                    b.set(sx_ if dy else x, sy_ if dx else y, hz, 'minecraft:white_wool')
    b.npc('miller', cx + 1, 0, cz, 'south')
    b.anchor('door', cx, 0, cz + 4, 'south')
    b.kind = 'work'
    b.attic = top + 1
    b.connect()
    return b


def fountain_piece(seed=71):
    """The piazza's fountain: a round basin, a column with a cup, water falling into it."""
    b = Build('med_fountain', seed)
    st = Style(stone='stone_brick')
    decor.fountain(b, 3, 0, 3, st, r=3)
    for (x, z) in ((3, -1), (3, 7), (-1, 3), (7, 3)):
        b.set(x, -1, z, 'minecraft:smooth_stone')
    b.anchor('door', 3, 0, 8, 'south')
    b.kind = 'open'
    b.auto_air = True
    return b


def well_piece(seed=72):
    b = Build('med_well', seed)
    st = Style(wood='spruce', stone='stone_brick')
    decor.well(b, 1, 0, 1, st, roof=TILE_STAIRS, roof_slab=TILE_SLAB)
    b.kind = 'open'
    return b


def shrine(seed=73):
    """A wayside shrine (an edicola): a niche of white stone under a little tiled roof, a candle
    and flowers before the figure in it."""
    b = Build('med_edicola', seed)
    b.fill(0, -1, 0, 2, -1, 1, 'minecraft:stone_bricks')
    b.fill(0, 0, 0, 2, 3, 0, 'minecraft:calcite')
    b.set(1, 1, 0, 'minecraft:air')
    b.set(1, 2, 0, 'minecraft:air')
    b.set(1, 0, 0, 'minecraft:calcite')
    b.set(1, 1, 0, 'minecraft:white_candle[candles=2,lit=true,waterlogged=false]')
    b.set(1, 2, 0, 'minecraft:air')
    b.set(0, 1, 1, 'minecraft:potted_white_tulip')
    b.set(2, 1, 1, 'minecraft:potted_red_tulip')
    b.set(0, 0, 1, 'minecraft:smooth_quartz_slab[type=double,waterlogged=false]')
    b.set(2, 0, 1, 'minecraft:smooth_quartz_slab[type=double,waterlogged=false]')
    for x in (0, 1, 2):
        b.set(x, 4, 0, with_props(TILE_STAIRS, facing='north', half='bottom', shape='straight', waterlogged='false') if x != 1 else with_props(TILE_SLAB, type='double', waterlogged='false'))
    b.set(1, 3, 0, 'minecraft:chiseled_quartz_block')
    b.set(1, 2, 0, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.kind = 'open'
    return b


def lamp(seed=74):
    b = Build('med_lamp', seed)
    st = Style(wood='dark_oak', stone='stone_brick')
    decor.hanging_lamp_post(b, 0, 0, 0, 'south', st, h=3)
    b.set(0, -1, 0, 'minecraft:stone_bricks')
    b.kind = 'open'
    return b


def bench_piece(seed=75):
    b = Build('med_bench', seed)
    st = Style(wood='spruce', stone='stone_brick')
    decor.bench(b, 0, 0, 0, 'south', st, length=3, stone=True)
    b.set(-1, 0, 0, 'minecraft:potted_red_tulip')
    b.set(3, 0, 0, 'minecraft:potted_azalea_bush')
    b.set(-1, -1, 0, 'minecraft:stone_bricks')
    b.set(3, -1, 0, 'minecraft:stone_bricks')
    b.kind = 'open'
    return b


def cypress_piece(seed=76, h=9):
    b = Build(f'med_cypress_{h}', seed)
    b.set(0, -1, 0, 'minecraft:grass_block')
    decor.cypress(b, 0, 0, 0, h)
    b.kind = 'open'
    b.foundation = 'minecraft:dirt'
    return b


def olive_piece(seed=77, big=False):
    b = Build('med_olive' + ('_big' if big else ''), seed)
    b.set(0, -1, 0, 'minecraft:grass_block')
    decor.olive(b, 0, 0, 0, big=big)
    b.kind = 'open'
    b.foundation = 'minecraft:dirt'
    b.auto_air = False
    return b


def garden(seed=78, w=7, d=5):
    """A kitchen garden: rows of vegetables on farmland with a channel of water, a low stone
    wall round it, a gate, a scarecrow of fence and pumpkin."""
    b = Build('med_garden', seed)
    st = Style(wood='spruce', stone='cobblestone')
    x1, z1 = w - 1, d - 1
    for x in range(0, w):
        for z in range(0, d):
            b.set(x, -1, z, 'minecraft:grass_block')
    decor.crops(b, 1, 1, x1 - 1, z1 - 1, 0, kinds=('wheat', 'carrots', 'potatoes', 'beetroots'), water=True)
    for x in range(0, w):
        for z in (0, z1):
            b.set(x, 0, z, 'minecraft:mossy_cobblestone_wall' if b.rnd.random() < 0.3 else 'minecraft:cobblestone_wall')
    for z in range(0, d):
        for x in (0, x1):
            b.set(x, 0, z, 'minecraft:cobblestone_wall')
    b.set(w // 2, 0, z1, 'minecraft:spruce_fence_gate[facing=south,in_wall=true,open=false,powered=false]')
    b.set(w // 2, -1, z1, 'minecraft:coarse_dirt')
    b.set(x1, 1, 0, 'minecraft:potted_red_tulip')
    b.set(0, 1, 0, 'minecraft:lantern[hanging=false,waterlogged=false]')
    b.kind = 'open'
    b.auto_air = True
    b.connect()
    return b


def vines(seed=79, rows=4, length=9):
    """A vineyard's rows: fences strung with leaves (the vines), grapes (sweet berries) at their feet."""
    b = Build('med_vineyard', seed)
    for r in range(rows):
        z = r * 3
        for x in range(length):
            b.set(x, -1, z, 'minecraft:coarse_dirt' if b.rnd.random() < 0.4 else 'minecraft:grass_block')
            if x % 4 == 0:
                b.column(x, z, 0, 1, 'minecraft:spruce_fence')
            else:
                b.set(x, 0, z, 'minecraft:sweet_berry_bush[age=3]' if b.rnd.random() < 0.5 else 'minecraft:spruce_fence')
                b.set(x, 1, z, 'minecraft:oak_leaves[distance=1,persistent=true,waterlogged=false]')
            b.set(x, -1, z + 1, 'minecraft:grass_block')
            b.set(x, -1, z + 2, 'minecraft:grass_block')
    b.kind = 'open'
    b.connect()
    return b


def quay(seed=81, length=21):
    """The harbour: a stone quay along the shore (its edge at z 4, the sea beyond), bollards, steps
    down to the water, a jetty on piles out to sea, boats; crates, barrels, nets, lamps; the
    fishermen's store at its back. Its y 0 stands a block over the sea."""
    b = Build('med_quay', seed)
    st = Style(wood='spruce', stone='stone_brick')
    x1 = length - 1
    # The quay: stone at y -1 from z 0 to 4, its face down into the water to the sea floor.
    for x in range(0, length):
        for z in range(0, 5):
            b.set(x, -1, z, b.mix(('minecraft:stone_bricks', 3), ('minecraft:polished_andesite', 1), ('minecraft:cracked_stone_bricks', 1))())
        for y in range(-6, -1):
            b.set(x, y, 4, 'minecraft:stone_bricks' if y > -4 else 'minecraft:mossy_stone_bricks')
        b.piles[(x, 4)] = 'minecraft:stone_bricks'
        if x % 5 == 2:
            b.set(x, 0, 4, 'minecraft:stone_brick_wall')
    # Steps down to the water at the west end.
    for i in range(3):
        b.set(2 + i, -2 - i, 5, with_props('minecraft:stone_brick_stairs', facing='east', half='bottom', shape='straight', waterlogged='true'))
    # The jetty, out from the middle of the quay on piles of logs.
    jx = length // 2
    for z in range(5, 15):
        for x in (jx - 1, jx, jx + 1):
            b.set(x, -1, z, 'minecraft:spruce_planks' if x != jx else 'minecraft:spruce_slab[type=top,waterlogged=false]')
        if z % 3 == 1:
            for x in (jx - 2, jx + 2):
                b.set(x, -1, z, 'minecraft:spruce_log[axis=y]')
                b.piles[(x, z)] = 'minecraft:spruce_log[axis=y]'
                b.set(x, 0, z, 'minecraft:spruce_fence')
    b.set(jx + 2, 1, 13, 'minecraft:lantern[hanging=false,waterlogged=false]')
    b.set(jx - 2, 1, 13, 'minecraft:lantern[hanging=false,waterlogged=false]')
    # Boats moored either side, a crate of fish on the jetty.
    decor.boat_hull(b, jx - 5, -2, 7, 'south', Style(wood='spruce'), length=6, colour='blue', mast=True)
    decor.boat_hull(b, jx + 5, -2, 7, 'south', Style(wood='spruce'), length=5, colour='red', mast=False)
    b.entities.append((jx + 3, -0.9, 16, 'minecraft:spruce_boat', {}))
    b.set(jx - 1, 0, 11, 'minecraft:barrel[facing=up,open=false]')
    b.set(jx + 1, 0, 9, 'minecraft:composter[level=0]')
    # On the quay: crates and barrels, nets on a frame, a crane of timber, lamps.
    decor.crates(b, 1, 0, 1, st, n=4)
    decor.crates(b, x1 - 2, 0, 1, st, n=5)
    for x in (5, 6, 7):
        b.set(x, 0, 1, 'minecraft:spruce_fence')
        b.set(x, 1, 1, 'minecraft:cobweb' if False else 'minecraft:spruce_fence')
    for x in (5, 6, 7):
        b.set(x, 2, 1, 'minecraft:spruce_slab[type=bottom,waterlogged=false]')
    for x in (4, 9, 14, 19):
        if x < length:
            decor.lamp_post(b, x, 0, 3, st, kind='wall', h=2)
    b.column(x1 - 4, 2, 0, 4, 'minecraft:spruce_log[axis=y]')
    b.fill(x1 - 4, 5, 2, x1 - 4, 5, 5, 'minecraft:stripped_spruce_log[axis=z]')
    b.set(x1 - 4, 4, 5, 'minecraft:iron_chain[axis=y,waterlogged=false]')
    b.set(x1 - 4, 3, 5, 'minecraft:iron_chain[axis=y,waterlogged=false]')
    b.set(x1 - 4, 2, 5, 'minecraft:barrel[facing=up,open=false]')
    b.npc('harbour_master', jx, 0, 3, 'south')
    b.npc('fisher', jx, 0, 14, 'north')
    b.anchor('door', jx, 0, -1, 'north')
    b.kind = 'open'
    b.foundation = 'minecraft:stone_bricks'
    b.connect()
    return b


def fish_store(seed=82):
    """A fishermen's store at the harbour: a stone boathouse with wide doors to the sea, nets and
    oars and barrels inside, a loft."""
    b = Build('med_fish_store', seed)
    st = Style(wood='spruce', stone='stone_brick', cloth='blue')
    W, D, H = 7, 8, 5
    x1, z1 = W - 1, D - 1
    r = b.mix(('minecraft:stone_bricks', 3), ('minecraft:cobblestone', 1), ('minecraft:andesite', 1))
    b.fill(0, -1, 0, x1, -1, z1, r)
    b.walls(0, 0, x1, z1, 0, H - 1, r)
    b.clear(1, 0, 1, x1 - 1, H + 2, z1 - 1)
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, 'minecraft:spruce_planks')
    b.door(3, 0, z1, 'south', 'minecraft:spruce_door', double=True)
    for x in (1, 5):
        b.set(x, 2, z1, 'minecraft:glass_pane')
    b.set(0, 2, 4, 'minecraft:glass_pane')
    b.set(x1, 2, 4, 'minecraft:glass_pane')
    b.gable_roof(0, 0, x1, z1, H, 'z', TILE_STAIRS, TILE_SLAB, gable=r, overhang=1)
    for (x, z) in ((1, 1), (1, 2), (5, 1)):
        b.set(x, 0, z, 'minecraft:barrel[facing=up,open=false]')
    b.chest(5, 0, 2, 'west', loot='village/village_fisher')
    decor.boat_hull(b, 3, -1, 1, 'south', st, length=4, colour='white', mast=False, cargo=False)
    for z in (4, 5):
        decor.shelf(b, 1, 2, z, 'east', st, ['cod', 'salmon', 'fishing_rod'])
        decor.shelf(b, x1 - 1, 2, z, 'west', st, ['tropical_fish', 'cod', 'oak_boat' if z == 4 else 'string'])
    for z in (3, 6):
        for x in range(1, x1):
            b.set(x, H - 1, z, 'minecraft:stripped_spruce_log[axis=x]')
        decor.ceiling_lamp(b, 3, H - 1, z, st, drop=1)
    b.set(1, 0, 6, 'minecraft:barrel[facing=east,open=false]')
    b.set(5, 0, 6, 'minecraft:barrel[facing=west,open=false]')
    b.npc('fisher', 3, 0, z1 + 1, 'north')
    b.anchor('door', 3, 0, z1 + 1, 'south')
    b.kind = 'work'
    b.attic = H
    b.connect()
    return b


def palazzo(seed=91, sc=None):
    """A palazzo: three storeys, rusticated stone below and plaster above, a stair hall up the
    middle (a flight up each side, turning at a landing), rooms either side of it: the
    steward's office and the stores below, a salon and a dining room on the piano nobile, a
    bedroom and a library above; a balcony over the portal, a hipped roof of tiles."""
    b = Build('med_palazzo', seed)
    sc = sc or OCHRE
    st = Style(wood='dark_oak', stone='stone_brick', cloth='red', bed='red', wood2='spruce')
    p = plaster(b, sc)
    W, D, H, floors = 15, 11, 5, 3
    x1, z1 = W - 1, D - 1
    top = floors * H - 1
    rust = b.mix(('minecraft:stone_bricks', 4), ('minecraft:polished_andesite', 1), ('minecraft:chiseled_stone_bricks', 1))
    b.fill(0, -1, 0, x1, -1, z1, rust)
    b.walls(0, 0, x1, z1, 0, H - 1, rust)
    b.walls(0, 0, x1, z1, H, top, p)
    for x, z in ((0, 0), (x1, 0), (0, z1), (x1, z1)):
        b.column(x, z, H, top, 'minecraft:smooth_quartz')
    b.clear(1, 0, 1, x1 - 1, top - 1, z1 - 1)
    for x in range(1, x1):
        for z in range(1, z1):
            b.set(x, -1, z, 'minecraft:polished_diorite' if (x + z) % 2 else 'minecraft:polished_andesite')
            for k in range(1, floors):
                b.set(x, k * H - 1, z, 'minecraft:dark_oak_planks' if (x + z) % 4 else 'minecraft:spruce_planks')
            b.set(x, top, z, 'minecraft:spruce_planks')
    # String courses and a cornice.
    for k in range(1, floors):
        for x in range(1, x1):
            b.set(x, k * H - 1, 0, sc.trim)
            b.set(x, k * H - 1, z1, sc.trim)
        for z in range(1, z1):
            b.set(0, k * H - 1, z, sc.trim)
            b.set(x1, k * H - 1, z, sc.trim)
    for x in range(-1, W + 1):
        decor.stair(b, x, top, -1, 'south', QUARTZ_STAIRS, half='top')
        decor.stair(b, x, top, z1 + 1, 'north', QUARTZ_STAIRS, half='top')
    for z in range(0, D):
        decor.stair(b, -1, top, z, 'east', QUARTZ_STAIRS, half='top')
        decor.stair(b, x1 + 1, top, z, 'west', QUARTZ_STAIRS, half='top')
    # The stair hall: x 6 to 9 between walls at 5 and 10, double height over the entrance; a
    # flight up the west side to a landing at the back, another up the east side to the top.
    hx0, hx1 = 5, 10
    for k in range(floors):
        y0 = k * H
        for z in range(1, z1):
            for x in (hx0, hx1):
                for yy in range(y0, y0 + H - 1):
                    b.set(x, yy, z, 'minecraft:stone_bricks' if k == 0 else p)
    for x in range(hx0 + 1, hx1):
        for z in (8, 9):
            b.set(x, H - 1, z, 'minecraft:air')
    b.stairs(6, 0, 8, 'north', H, 'minecraft:dark_oak_stairs', width=2, side='east')
    b.stairs(8, H, 4, 'south', H, 'minecraft:dark_oak_stairs', width=2, side='east')
    for z in range(5, 8):
        b.set(7, 2 * H, z, 'minecraft:dark_oak_fence')
    for x in (8, 9):
        b.set(x, 2 * H, 4, 'minecraft:dark_oak_fence')
    # Doors from the hall into the rooms.
    for (y0, z) in ((0, 9), (H, 2), (2 * H, 9)):
        b.door(hx0, y0, z, 'west', 'minecraft:dark_oak_door')
        b.door(hx1, y0, z, 'east', 'minecraft:dark_oak_door')
    # The portal under a rusticated arch; the balcony over it on the top floor.
    b.door(7, 0, z1, 'south', 'minecraft:dark_oak_door', double=True)
    for y in range(0, 4):
        b.set(6, y, z1, 'minecraft:chiseled_stone_bricks' if y == 3 else 'minecraft:stone_bricks')
        b.set(9, y, z1, 'minecraft:chiseled_stone_bricks' if y == 3 else 'minecraft:stone_bricks')
    decor.stair(b, 7, 2, z1, 'east', 'minecraft:stone_brick_stairs', half='top')
    decor.stair(b, 8, 2, z1, 'west', 'minecraft:stone_brick_stairs', half='top')
    b.set(7, 3, z1, 'minecraft:chiseled_stone_bricks')
    b.set(8, 3, z1, 'minecraft:chiseled_stone_bricks')
    for x in (5, 10):
        decor.wall_lamp(b, x, 2, z1 + 1, 'south', st)
    by = 2 * H
    b.door(8, by, z1, 'south', 'minecraft:dark_oak_door', double=True)
    for x in range(5, 11):
        for z in (z1 + 1, z1 + 2):
            b.set(x, by - 1, z, 'minecraft:smooth_quartz_slab[type=top,waterlogged=false]')
        b.set(x, by, z1 + 2, 'minecraft:iron_bars')
    for x in (5, 10):
        b.set(x, by, z1 + 1, 'minecraft:iron_bars')
        b.set(x, by, z1 + 2, 'minecraft:potted_red_tulip')
    for x in (6, 9):
        decor.stair(b, x, by - 2, z1 + 1, 'north', QUARTZ_STAIRS, half='top')
    # Windows: barred below, tall and framed above.
    for x in (2, 12):
        for z in (z1, 0):
            b.set(x, 2, z, 'minecraft:iron_bars')
            b.set(x, 1, z, 'minecraft:iron_bars')
    for z in (3, 7):
        for x in (0, x1):
            b.set(x, 2, z, 'minecraft:iron_bars')
    for k in (1, 2):
        y = k * H + 1
        for x in (2, 4, 11, 13):
            frame_window(b, x, y, z1, 'south', sc, box=True, height=3 if k == 1 else 2)
        for x in (2, 4, 7, 8, 11, 13):
            frame_window(b, x, y, 0, 'north', sc, height=3 if k == 1 else 2)
        for z in (3, 7):
            frame_window(b, 0, y, z, 'west', sc, height=3 if k == 1 else 2, box=k == 2)
            frame_window(b, x1, y, z, 'east', sc, height=3 if k == 1 else 2, box=k == 2)
    for x in (7, 8):
        frame_window(b, x, 1, 0, 'north', sc, sill=False)
    # Ground floor: the steward's office (west), the stores (east).
    decor.long_table(b, 2, 3, 2, 5, 0, st, chairs=False)
    decor.chair(b, 3, 0, 4, 'west', st)
    decor.bookcase(b, 1, 0, 1, 'south', length=3, height=2)
    b.chest(1, 0, 8, 'east', loot='village/village_plains_house')
    b.set(1, 0, 6, 'minecraft:lectern[facing=east,has_book=true,powered=false]')
    b.mark(1, 0, 6, book=True)
    for z in range(1, 9):
        b.set(x1 - 1, 0, z, 'minecraft:barrel[facing=west,open=false]')
        if z % 2:
            b.set(x1 - 1, 1, z, 'minecraft:barrel[facing=west,open=false]')
    decor.amphorae(b, [(11, 1), (12, 1), (11, 2)], 0)
    b.chest(11, 0, 8, 'east', loot='village/village_plains_house')
    for (lx, lz) in ((2, 5), (12, 5), (8, 2)):
        decor.ceiling_lamp(b, lx, H - 1, lz, st, drop=1)
    decor.ceiling_lamp(b, 7, 2 * H - 1, 9, st, drop=3)
    b.npc('steward', 3, 0, 5, 'west')
    # Piano nobile: the salon (west), the dining room (east).
    y = H
    decor.sofa(b, 2, y, 1, 'south', st, length=2)
    decor.table(b, 2, y, 3, st, cloth='red')
    decor.chair(b, 1, y, 4, 'north', st)
    decor.chair(b, 3, y, 4, 'north', st)
    decor.rug(b, 1, 5, 4, 8, y, 'red', 'yellow')
    decor.chandelier(b, 3, 2 * H - 1, 6, st, drop=1)
    for z in (6, 8):
        decor.banner(b, 1, y + 2, z, 'east', 'red', [('yellow', 'border'), ('yellow', 'flower')])
    decor.potted(b, 4, y, 1, ['minecraft:potted_azalea_bush', 'minecraft:potted_fern'])
    decor.long_table(b, 12, 3, 12, 6, y, st, chairs=False, things=['minecraft:candle[candles=3,lit=true,waterlogged=false]', 'minecraft:cake[bites=0]', 'minecraft:flower_pot'])
    for z in range(3, 7):
        decor.chair(b, 13, y, z, 'west', st)
    decor.chandelier(b, 12, 2 * H - 1, 5, st, drop=1)
    decor.kitchen(b, 13, y, 9, 'north', 3, st, oven='minecraft:smoker', hood=True)
    for (lx, lz) in ((7, 2), (8, 2)):
        decor.ceiling_lamp(b, lx, 2 * H - 1, lz, st, drop=1)
    # Under the upper flight: a cupboard of barrels.
    for x in (8, 9):
        for z in (5, 6, 7, 8):
            b.set(x, H, z, 'minecraft:barrel[facing=up,open=false]' if (x + z) % 2 else 'minecraft:chest[facing=north,type=single,waterlogged=false]')
    b.npc('noble', 2, y, 2, 'south')
    # The top floor: the bedroom (west), the library (east); a seat on the gallery.
    y = 2 * H
    decor.bedroom_bed(b, 2, y, 1, 'north', st, colour='red', side='right')
    decor.wardrobe(b, 1, y, 6, 'east', st, width=2)
    decor.rug(b, 2, 4, 4, 8, y, 'white')
    decor.bookcase(b, 11, y, 1, 'south', length=3, height=3, chiseled=0.4)
    decor.bookcase(b, x1 - 1, y, 3, 'west', length=5, height=2, chiseled=0.4)
    decor.table(b, 12, y, 5, st, top='minecraft:candle[candles=2,lit=true,waterlogged=false]')
    decor.chair(b, 12, y, 6, 'north', st)
    b.set(11, y, 4, 'minecraft:lectern[facing=east,has_book=true,powered=false]')
    b.mark(11, y, 4, book=True)
    b.set(11, y, 8, 'minecraft:cartography_table')
    decor.sofa(b, 6, y, 1, 'south', st, length=2)
    decor.potted(b, 9, y, 1, ['minecraft:potted_azalea_bush', 'minecraft:potted_flowering_azalea_bush'])
    for (lx, lz) in ((3, 5), (12, 6), (7, 3), (8, 9)):
        decor.ceiling_lamp(b, lx, top, lz, st)
    b.npc('scholar', 12, y, 7, 'north')
    b.hip_roof(0, 0, x1, z1, top + 1, TILE_STAIRS, TILE_SLAB, overhang=1, fill='minecraft:spruce_planks')
    b.anchor('door', 7, 0, z1 + 1, 'south')
    b.attic = top + 1
    b.connect()
    return b
