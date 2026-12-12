"""Structures of the northern continents: Lake Country's lakeside sauna and log farmstead, the
Highland bothy, the ruins of the Ben Nevis observatory, and Killarney's tower house and abbey."""
from kit import Build, SIDES, with_props
import decor
from decor import Style
import parts

FALU = 'minecraft:red_terracotta'  # the Nordic red of farm buildings


def sauna(seed=201):
    """A lakeside sauna: a little log cabin, its dressing room and the hot room behind (benches
    in tiers, the stove of stones, a bucket and ladle), a porch, a jetty out into the lake with a
    ladder down into the water, a woodpile, birch whisks hung up."""
    b = Build('lake_sauna', seed)
    st = Style(wood='spruce', stone='cobblestone', cloth='white', bed='white')
    W, D = 7, 6
    x1, z1 = W - 1, D - 1
    b.fill(0, -1, 0, x1, -1, z1, 'minecraft:cobblestone')
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, 'minecraft:spruce_planks')
    parts.log_walls(b, 0, 0, x1, z1, 0, 3, 'spruce')
    b.clear(1, 0, 1, x1 - 1, 8, z1 - 1)
    # A partition: the dressing room (south), the hot room (north).
    for x in range(1, x1):
        b.column(x, 3, 0, 2, 'minecraft:spruce_planks')
    b.door(3, 0, 3, 'north', 'minecraft:spruce_door')
    b.door(3, 0, z1, 'south', 'minecraft:spruce_door')
    b.window(1, 1, z1, 'south')
    b.window(5, 1, z1, 'south')
    b.window(x1, 1, 1, 'east')
    for x in range(1, x1):
        b.set(x, 3, 1, 'minecraft:spruce_planks')
        b.set(x, 3, 2, 'minecraft:spruce_planks')
        b.set(x, 3, 3, 'minecraft:spruce_planks')
        b.set(x, 3, 4, 'minecraft:stripped_spruce_log[axis=z]' if x % 2 else 'minecraft:spruce_planks')
    # The hot room: tiered benches, the stove of stones, a bucket.
    for x in (2, 3, 4, 5):
        b.set(x, 0, 1, 'minecraft:spruce_slab[type=top,waterlogged=false]')
    b.set(1, 0, 1, 'minecraft:blast_furnace[facing=east,lit=true]')
    b.set(1, 1, 1, 'minecraft:cobblestone')
    b.set(1, 2, 1, 'minecraft:cobblestone_wall')
    b.set(1, 0, 2, 'minecraft:water_cauldron[level=2]')
    b.set(5, 0, 2, 'minecraft:spruce_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
    b.set(2, 2, 2, 'minecraft:lantern[hanging=true,waterlogged=false]')
    # The dressing room: a bench, pegs (fences) with towels (wool), a lamp, a chest.
    decor.bench(b, 1, 0, 4, 'south', st, length=2)
    b.set(5, 0, 4, 'minecraft:chest[facing=west,type=single,waterlogged=false]')
    b.set(5, 1, 4, 'minecraft:white_carpet') if False else None
    b.set(4, 2, 4, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.set(x1, 2, 4, 'minecraft:spruce_fence') if False else None
    b.gable_roof(0, 0, x1, z1, 4, 'x', 'minecraft:dark_oak_stairs', 'minecraft:dark_oak_slab', gable='minecraft:spruce_planks', overhang=1)
    b.column(1, 0, 4, 7, 'minecraft:cobblestone')
    b.set(1, 8, 0, 'minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]')
    # The porch and the jetty out from it (the lake to the south).
    for x in range(0, W):
        for z in (z1 + 1, z1 + 2):
            b.set(x, -1, z, 'minecraft:spruce_planks')
    for z in range(z1 + 3, z1 + 14):
        for x in (2, 3, 4):
            b.set(x, -1, z, 'minecraft:spruce_planks' if (x + z) % 4 else 'minecraft:spruce_slab[type=top,waterlogged=false]')
        if z % 3 == 0:
            for x in (1, 5):
                b.set(x, -1, z, 'minecraft:spruce_log[axis=y]')
                b.piles[(x, z)] = 'minecraft:spruce_log[axis=y]'
    for y in (-2, -3, -4):
        b.set(3, y, z1 + 14, 'minecraft:ladder[facing=north,waterlogged=false]') if False else None
    b.set(5, 0, z1 + 13, 'minecraft:spruce_fence')
    b.set(5, 1, z1 + 13, 'minecraft:lantern[hanging=false,waterlogged=false]')
    b.entities.append((6, -0.9, z1 + 11, 'minecraft:spruce_boat', {}))
    decor.woodpile(b, -1, 0, 0, 'z', 4, 2, 'birch')
    b.set(x1 + 1, 0, 1, 'minecraft:chopping_block') if False else None
    decor.bench(b, 0, 0, z1 + 2, 'south', st, length=2)
    b.npc('sauna_keeper', 4, 0, z1 + 1, 'south')
    b.anchor('door', 3, 0, z1 + 3, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.attic = 4
    b.connect()
    return b


def farmhouse(seed=202):
    """A Nordic farmhouse: red-painted boards and white corners and frames, two storeys under a
    gable roof of dark tile, a porch; the kitchen with its great hearth below, bedrooms above."""
    b = Build('nordic_farmhouse', seed)
    st = Style(wood='spruce', stone='cobblestone', cloth='blue', bed='blue', wood2='birch')
    W, D, H = 9, 7, 4
    x1, z1 = W - 1, D - 1
    top = 2 * H - 1
    b.fill(0, -1, 0, x1, -1, z1, 'minecraft:cobblestone')
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, 'minecraft:spruce_planks')
    b.walls(0, 0, x1, z1, 0, top, FALU)
    for x, z in ((0, 0), (x1, 0), (0, z1), (x1, z1)):
        b.column(x, z, 0, top, 'minecraft:white_concrete')
    b.clear(1, 0, 1, x1 - 1, top - 1, z1 - 1)
    for x in range(1, x1):
        for z in range(1, z1):
            b.set(x, H - 1, z, 'minecraft:spruce_planks' if z % 3 else 'minecraft:stripped_spruce_log[axis=x]')
            b.set(x, top, z, 'minecraft:spruce_planks')
    b.door(4, 0, z1, 'south', 'minecraft:spruce_door')
    for k in range(2):
        y = k * H + 1
        for x in (2, 6):
            b.window(x, y, z1, 'south', height=2)
            b.set(x, y + 2, z1, 'minecraft:white_concrete')
            b.window(x, y, 0, 'north', height=2)
        for z in (3,):
            b.window(0, y, z, 'west', height=2)
            b.window(x1, y, z, 'east', height=2)
    # The porch over the door, a bench.
    for x in (3, 4, 5):
        b.set(x, -1, z1 + 1, 'minecraft:spruce_slab[type=top,waterlogged=false]')
    for x in (3, 5):
        b.column(x, z1 + 1, 0, 2, 'minecraft:spruce_fence')
    for x in range(2, 7):
        b.set(x, 3, z1 + 1, 'minecraft:dark_oak_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
    b.gable_roof(0, 0, x1, z1, top + 1, 'x', 'minecraft:deepslate_tile_stairs', 'minecraft:deepslate_tile_slab', gable=FALU, overhang=1)
    for y in range(top + 1, top + 6):
        b.set(4, y, 3, 'minecraft:bricks')
    # Downstairs: the hearth, the kitchen, the long table; stairs up at the back.
    decor.fireplace(b, 2, 0, 1, 'south', st, top + 2, wide=True) if False else None
    b.set(1, 0, 1, 'minecraft:smoker[facing=south,lit=true]')
    b.set(2, 0, 1, 'minecraft:water_cauldron[level=3]')
    b.set(3, 0, 1, 'minecraft:barrel[facing=south,open=false]')
    decor.shelf(b, 2, 2, 1, 'south', st, ['bread', 'milk_bucket', 'cooked_salmon'])
    decor.shelf(b, 3, 2, 1, 'south', st, ['sweet_berries', 'honey_bottle', 'apple'])
    decor.long_table(b, 2, 3, 5, 3, 0, st, chairs=True, cloth=None, things=['minecraft:candle[candles=2,lit=true,waterlogged=false]', 'minecraft:flower_pot'])
    b.stairs(x1 - 1, 0, 5, 'north', H, 'minecraft:spruce_stairs')
    for z in range(2, 6):
        if b.is_air(x1 - 2, H, z):
            b.set(x1 - 2, H, z, 'minecraft:spruce_fence')
    b.set(1, 0, z1 - 1, 'minecraft:loom[facing=east]')
    b.set(5, 0, z1 - 1, 'minecraft:potted_fern')
    for lx in (3, 5):
        decor.ceiling_lamp(b, lx, H - 1, 3, st)
    # Upstairs: two beds, a cradle (a small bed), a chest, a rug.
    y = H
    b.bed(1, y, 1, 'north', 'blue')
    b.bed(2, y, 1, 'north', 'blue')
    b.bed(5, y, 1, 'north', 'white')
    b.chest(1, y, 3, 'east', loot='village/village_taiga_house')
    b.chest(6, y, 1, 'south')
    decor.rug(b, 2, 3, 5, 4, y, 'blue', 'white')
    decor.ceiling_lamp(b, 3, top, 3, st)
    b.npc('farmer', 3, 0, 5, 'north')
    b.anchor('door', 4, 0, z1 + 2, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.attic = top + 1
    b.connect()
    return b


def log_barn(seed=203):
    b = parts.barn(seed, 9, 11, wood='spruce', paint=FALU, roof='slate', name='nordic_barn',
                   animals=[(2, 4, 'minecraft:cow'), (6, 4, 'minecraft:cow'), (2, 7, 'minecraft:sheep')])
    return b


def hay_shed(seed=204):
    """A hay shed of open slats on a stone footing, hay piled within under its roof."""
    b = Build('hay_shed', seed)
    W, D = 7, 5
    x1, z1 = W - 1, D - 1
    b.fill(0, -1, 0, x1, -1, z1, 'minecraft:coarse_dirt')
    for x in range(W):
        for z in range(D):
            if x in (0, x1) or z in (0, z1):
                if (x + z) % 2 == 0:
                    b.column(x, z, 0, 3, 'minecraft:spruce_log[axis=y]')
                else:
                    b.column(x, z, 0, 3, 'minecraft:spruce_fence')
            elif b.rnd.random() < 0.8:
                for y in range(0, b.rnd.randint(1, 3)):
                    b.set(x, y, z, 'minecraft:hay_block[axis=y]')
    for x in (2, 3, 4):
        b.column(x, z1, 0, 2, 'minecraft:air')
    b.gable_roof(0, 0, x1, z1, 4, 'x', 'minecraft:spruce_stairs', 'minecraft:spruce_slab', gable='minecraft:spruce_planks', overhang=1)
    b.anchor('door', 3, 0, z1 + 1, 'south')
    b.kind = 'open'
    b.connect()
    return b


def bothy(seed=211):
    """A Highland bothy: a low stone shelter under a turf-dark slate roof, a fire, bunks, a table,
    a candle in the window; a fank (a stone sheepfold) beside it with sheep in it."""
    b = parts.stone_cottage(seed, 7, 5, roof='slate', name='bothy', door='minecraft:spruce_door', wood='spruce', bed='brown', cloth='brown', chimney='east')
    for x in range(-12, -1):
        for z in range(-1, 9):
            b.set(x, -1, z, 'minecraft:grass_block' if b.rnd.random() < 0.85 else 'minecraft:coarse_dirt')
            edge = x in (-12, -2) or z in (-1, 8)
            if edge and not (x == -7 and z == 8):
                b.set(x, 0, z, b.mix(('minecraft:cobblestone', 2), ('minecraft:mossy_cobblestone', 2), ('minecraft:stone', 1))())
                if b.rnd.random() < 0.5:
                    b.set(x, 1, z, 'minecraft:cobblestone_slab[type=bottom,waterlogged=false]' if b.rnd.random() < 0.5 else 'minecraft:mossy_cobblestone')
    b.set(-7, 0, 8, 'minecraft:spruce_fence_gate[facing=south,in_wall=false,open=false,powered=false]')
    for i in range(4):
        b.entities.append((-10 + i * 2, 0, 2 + (i % 2) * 3, 'minecraft:sheep', {'PersistenceRequired': '1b'}))
    b.npc('shepherd', 2, 0, 3, 'south')
    b.name = 'bothy'
    b.connect()
    return b


def observatory_ruins(seed=221):
    """The ruins of the Ben Nevis summit observatory (1883 to 1904): roofless walls of granite
    rubble, the stub of its tower, rooms full of fallen stone and snow, its weather vane still up;
    beside them the summit's little emergency shelter of steel on a stone base, and the trig
    pillar on its cairn."""
    b = Build('observatory_ruins', seed)
    gr = b.mix(('minecraft:granite', 2), ('minecraft:polished_granite', 1), ('minecraft:cobblestone', 2), ('minecraft:andesite', 2), ('minecraft:stone', 2))
    for x in range(-2, 22):
        for z in range(-2, 16):
            b.set(x, -1, z, b.mix(('minecraft:gravel', 2), ('minecraft:stone', 2), ('minecraft:andesite', 1), ('minecraft:snow_block', 1))())
    # The main block: rooms of broken walls.
    for (x0, z0, x1, z1, h) in ((0, 0, 9, 7, 3), (9, 2, 14, 7, 2), (0, 7, 5, 12, 2)):
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if x in (x0, x1) or z in (z0, z1):
                    hh = max(0, h - (1 if b.rnd.random() < 0.4 else 0) - (1 if b.rnd.random() < 0.2 else 0))
                    for y in range(0, hh):
                        b.set(x, y, z, gr())
    for (x, z) in ((3, 0), (6, 0), (0, 3), (9, 5), (12, 7), (3, 12)):
        b.set(x, 0, z, 'minecraft:air')
        b.set(x, 1, z, 'minecraft:air')
    # Fallen stone and drifted snow in the rooms.
    for x in range(1, 13):
        for z in range(1, 11):
            if b.get(x, 0, z) is None and b.rnd.random() < 0.25:
                b.set(x, 0, z, b.rnd.choice(['minecraft:cobblestone', 'minecraft:snow[layers=2]', 'minecraft:snow[layers=1]', 'minecraft:gravel']))
    # The tower's stub.
    b.cylinder(3, 3, 1.6, 0, 5, gr, hollow=True)
    b.set(3, 0, 3, 'minecraft:air')
    b.column(3, 3, 0, 4, 'minecraft:air')
    b.set(3, 6, 2, 'minecraft:iron_bars')
    b.set(3, 7, 2, 'minecraft:lightning_rod[facing=up,powered=false,waterlogged=false]')
    # The shelter: a steel box on a stone base with a door and a bench, a lamp.
    sx, sz = 15, 9
    b.fill(sx, -1, sz, sx + 4, 0, sz + 4, gr)
    b.walls(sx, sz, sx + 4, sz + 4, 1, 3, 'minecraft:iron_block')
    b.fill(sx, 4, sz, sx + 4, 4, sz + 4, 'minecraft:smooth_stone_slab[type=bottom,waterlogged=false]')
    b.clear(sx + 1, 1, sz + 1, sx + 3, 3, sz + 3)
    b.door(sx + 2, 1, sz + 4, 'south', 'minecraft:iron_door') if False else b.door(sx + 2, 1, sz + 4, 'south', 'minecraft:spruce_door')
    b.set(sx + 2, 0, sz + 5, 'minecraft:stone_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
    b.set(sx + 1, 1, sz + 1, 'minecraft:chest[facing=south,type=single,waterlogged=false]')
    b.mark(sx + 1, 1, sz + 1, loot='minecraft:chests/igloo_chest')
    b.set(sx + 3, 1, sz + 1, 'minecraft:red_bed[facing=south,occupied=false,part=head]')
    b.set(sx + 3, 1, sz + 2, 'minecraft:red_bed[facing=south,occupied=false,part=foot]')
    b.set(sx + 2, 3, sz + 2, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.sign(sx + 1, 2, sz + 3, ['EMERGENCY', 'SHELTER', 'Ben Nevis', '1345 m'], facing='east', wall=True)
    # The trig pillar on its cairn.
    for (x, z) in b.disc_cells(18, 2, 1.6):
        b.set(x, 0, z, gr())
    b.set(18, 1, 2, 'minecraft:smooth_stone')
    b.set(18, 2, 2, 'minecraft:smooth_stone')
    b.set(18, 3, 2, 'minecraft:smooth_stone_slab[type=bottom,waterlogged=false]')
    b.npc('mountain_rescue_warden', sx + 2, 1, sz + 2, 'south')
    b.anchor('door', 6, 0, 13, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.kind = 'ruin'
    b.auto_air = True
    b.connect()
    return b


def tower_house(seed=231):
    """A Killarney tower house (after Ross Castle): a tall square keep of limestone, five
    storeys round a spiral stair, its bawn (a walled yard) with round towers at its corners, a
    boat drawn up by the water gate."""
    t = parts.tower(seed, 9, 22, stone=None, top='crenels', name='tower_house', door='minecraft:dark_oak_door', floors=[5, 9, 13, 17], windows='glass')
    b = Build('tower_house', seed)
    b.place(t, 6, 0, 4)
    st = Style(wood='dark_oak', stone='stone_brick', cloth='green', bed='green')
    lime = b.mix(('minecraft:stone_bricks', 3), ('minecraft:cobblestone', 2), ('minecraft:andesite', 2), ('minecraft:mossy_stone_bricks', 1))
    # Furnish its floors: a kitchen, the hall, the lord's chamber, a store.
    ox, oz = 6, 4
    b.set(ox + 6, 0, oz + 6, 'minecraft:smoker[facing=north,lit=true]')
    b.set(ox + 5, 0, oz + 6, 'minecraft:barrel[facing=north,open=false]')
    decor.long_table(b, ox + 4, oz + 3, ox + 6, oz + 3, 5, st, chairs=False, things=['minecraft:candle[candles=3,lit=true,waterlogged=false]'])
    b.set(ox + 6, 5, oz + 6, 'minecraft:chest[facing=north,type=single,waterlogged=false]')
    b.bed(ox + 6, 9, oz + 6, 'south', 'green')
    b.set(ox + 4, 9, oz + 6, 'minecraft:lectern[facing=north,has_book=true,powered=false]')
    b.mark(ox + 4, 9, oz + 6, book=True)
    decor.bookcase(b, ox + 4, 13, oz + 7, 'north', length=3, height=2)
    b.chest(ox + 6, 17, oz + 6, 'north', loot='woodland_mansion')
    # The bawn wall round the yard, round towers at two corners.
    X1, Z1 = 24, 22
    for x in range(0, X1 + 1):
        for z in range(0, Z1 + 1):
            if b.get(x, -1, z) is None:
                b.set(x, -1, z, 'minecraft:grass_block')
            if x in (0, X1) or z in (0, Z1):
                if not (z == Z1 and 10 <= x <= 12):
                    b.column(x, z, 0, 4, lime)
                    if (x + z) % 2 == 0:
                        b.set(x, 5, z, lime())
    for (tx, tz) in ((X1, 0), (0, Z1), (X1, Z1)):
        b.cylinder(tx, tz, 2.2, -1, 7, lime, hollow=False)
    b.set(11, -1, Z1, 'minecraft:cobblestone')
    b.set(10, -1, Z1, 'minecraft:cobblestone')
    b.set(12, -1, Z1, 'minecraft:cobblestone')
    decor.boat_hull(b, 18, -1, 12, 'south', Style(wood='oak'), length=5, colour='green', cargo=False)
    b.npc('boatman', 18, 0, 18, 'north')
    b.npc('scribe', ox + 5, 13, oz + 4, 'north')
    b.anchor('door', 11, 0, Z1 + 1, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.attic = 22
    b.connect()
    return b


def abbey_ruins(seed=241):
    """The ruins of an abbey (after Muckross): a roofless church of grey stone, its tall gothic
    east window, a tower over its crossing; the cloister walk round a court with a great yew in
    it; old graves in the grass."""
    b = Build('abbey_ruins', seed)
    m = b.mix(('minecraft:stone_bricks', 3), ('minecraft:mossy_stone_bricks', 3), ('minecraft:cracked_stone_bricks', 2), ('minecraft:cobblestone', 1))
    for x in range(-2, 30):
        for z in range(-2, 22):
            b.set(x, -1, z, 'minecraft:grass_block' if b.rnd.random() < 0.85 else 'minecraft:moss_block')
    # The church: a nave along x, walls 7 high, ragged at the top.
    cx0, cz0, cx1, cz1 = 0, 0, 22, 7
    for x in range(cx0, cx1 + 1):
        for z in range(cz0, cz1 + 1):
            if x in (cx0, cx1) or z in (cz0, cz1):
                h = 7 - (1 if b.rnd.random() < 0.3 else 0) - (2 if b.rnd.random() < 0.1 else 0)
                b.column(x, z, 0, h, m)
    for x in range(cx0 + 1, cx1):
        for z in range(cz0 + 1, cz1):
            b.set(x, -1, z, 'minecraft:mossy_cobblestone' if b.rnd.random() < 0.5 else 'minecraft:grass_block')
    # The tall east window: a lancet of empty tracery.
    for y in range(2, 7):
        for z in (3, 4):
            b.set(cx1, y, z, 'minecraft:air')
    b.set(cx1, 7, 3, 'minecraft:stone_brick_stairs[facing=south,half=top,shape=straight,waterlogged=false]')
    b.set(cx1, 7, 4, 'minecraft:stone_brick_stairs[facing=north,half=top,shape=straight,waterlogged=false]')
    b.column(cx1, 3, 2, 6, 'minecraft:stone_brick_wall') if False else None
    for x in range(4, 20, 4):
        for y in (2, 3, 4):
            b.set(x, y, cz0, 'minecraft:air')
            b.set(x, y, cz1, 'minecraft:air') if x > 12 else None
    for y in (0, 1, 2):
        b.set(cx0, y, 3, 'minecraft:air')
        b.set(cx0, y, 4, 'minecraft:air')
    # The tower over the crossing, square, its top broken.
    for x in range(9, 14):
        for z in range(cz0, cz1 + 1):
            if x in (9, 13):
                b.column(x, z, 0, 13 - (1 if (x + z) % 3 == 0 else 0), m)
    for x in range(9, 14):
        for z in (cz0, cz1):
            b.column(x, z, 0, 13, m)
    for x in range(10, 13):
        for z in range(1, 7):
            for y in range(0, 13):
                b.set(x, y, z, 'minecraft:air') if b.get(x, y, z) is None else None
    for y in (0, 1, 2):
        for z in (3, 4):
            b.set(9, y, z, 'minecraft:air')
            b.set(13, y, z, 'minecraft:air')
    # The cloister: arcades round a court south of the church, the yew in its middle.
    kx0, kz0, kx1, kz1 = 2, 8, 12, 18
    for x in range(kx0, kx1 + 1):
        for z in range(kz0, kz1 + 1):
            outer = x in (kx0, kx1) or z in (kz0, kz1)
            inner = x in (kx0 + 2, kx1 - 2) and kz0 + 2 <= z <= kz1 - 2 or z in (kz0 + 2, kz1 - 2) and kx0 + 2 <= x <= kx1 - 2
            if outer:
                b.column(x, z, 0, 4, m)
            if inner:
                if (x + z) % 2 == 0:
                    b.column(x, z, 0, 2, m)
                    b.set(x, 3, z, m())
                else:
                    b.set(x, 3, z, 'minecraft:stone_brick_slab[type=top,waterlogged=false]')
    for (x, z) in ((7, kz1), (kx0, 13)):
        b.column(x, z, 0, 2, 'minecraft:air')
    parts.conifer(b, 7, 0, 13, 9, wood='dark_oak', leaf='minecraft:spruce_leaves')
    # Graves in the grass outside: headstones and a Celtic cross.
    for (x, z) in ((16, 11), (18, 11), (20, 11), (16, 14), (19, 14), (22, 13), (17, 17), (21, 17)):
        b.set(x, 0, z, 'minecraft:mossy_stone_brick_wall' if b.rnd.random() < 0.5 else 'minecraft:stone_brick_wall')
        b.set(x, 1, z, 'minecraft:stone_brick_slab[type=bottom,waterlogged=false]') if b.rnd.random() < 0.4 else None
    b.column(24, 15, 0, 3, 'minecraft:stone_brick_wall')
    b.set(23, 2, 15, 'minecraft:stone_brick_wall')
    b.set(25, 2, 15, 'minecraft:stone_brick_wall')
    for i in range(6):
        decor.ivy(b, 4 + i * 3, 1, 6, -1, 'south')
    b.npc('scribe', 16, 0, 4, 'west')
    b.anchor('door', 7, 0, 19, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.kind = 'ruin'
    b.connect()
    return b
