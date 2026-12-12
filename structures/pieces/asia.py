"""Structures of the Asian continents: the rice hamlet of the Cherry Valleys, the river village
and the pagoda of Kweilin, the cliff monastery and base camp of the Himalayas, the Yakut
village and the ferry of the Lena."""
from kit import Build, SIDES, OPPOSITE, with_props
import decor
from decor import Style
import parts

GREEN_ROOF = ('minecraft:waxed_oxidized_cut_copper_stairs', 'minecraft:waxed_oxidized_cut_copper_slab')
GREY_ROOF = ('minecraft:deepslate_tile_stairs', 'minecraft:deepslate_tile_slab')


def curved_hip(b, x0, z0, x1, z1, y, stairs, slab, overhang=2, body='minecraft:spruce_planks', lift=True):
    """An East Asian hipped roof: four slopes rising from wide eaves, the corners turned up."""
    i = 0
    last = y
    while True:
        lo_x, hi_x, lo_z, hi_z = x0 - overhang + i, x1 + overhang - i, z0 - overhang + i, z1 + overhang - i
        if lo_x > hi_x or lo_z > hi_z:
            break
        yy = y + i
        last = yy
        for x in range(lo_x, hi_x + 1):
            b.set(x, yy, lo_z, with_props(stairs, facing='south', half='bottom', shape='straight', waterlogged='false'))
            b.set(x, yy, hi_z, with_props(stairs, facing='north', half='bottom', shape='straight', waterlogged='false'))
        for z in range(lo_z, hi_z + 1):
            b.set(lo_x, yy, z, with_props(stairs, facing='east', half='bottom', shape='straight', waterlogged='false'))
            b.set(hi_x, yy, z, with_props(stairs, facing='west', half='bottom', shape='straight', waterlogged='false'))
        for x, z, f, shp in ((lo_x, lo_z, 'south', 'outer_left'), (hi_x, lo_z, 'south', 'outer_right'), (lo_x, hi_z, 'north', 'outer_right'), (hi_x, hi_z, 'north', 'outer_left')):
            b.set(x, yy, z, with_props(stairs, facing=f, half='bottom', shape=shp, waterlogged='false'))
            if i == 0 and lift:
                b.set(x, yy + 1, z, with_props(slab, type='bottom', waterlogged='false'))
        if i > 0:
            for x in range(lo_x + 1, hi_x):
                for z in range(lo_z + 1, hi_z):
                    b.put(x, yy - 1, z, body)
        if lo_x == hi_x or lo_z == hi_z:
            for x in range(lo_x, hi_x + 1):
                for z in range(lo_z, hi_z + 1):
                    b.set(x, yy, z, with_props(slab, type='bottom', waterlogged='false'))
            break
        i += 1
    return last


def minka(seed=401, w=9, d=7, name='minka', roof='thatch', colour='white'):
    """A farmhouse of the hamlet (minka): timber frame and white plaster walls on a stone base, a
    deep hipped roof of thatch (or grey tiles), an engawa (veranda) of boards along the front;
    inside, tatami (carpets), the irori hearth sunk in the floor, futon (beds), low tables."""
    b = Build(name, seed)
    st = Style(wood='spruce', stone='cobblestone', cloth='lime', bed='white')
    x1, z1 = w - 1, d - 1
    b.fill(0, -1, 0, x1, -1, z1, 'minecraft:cobblestone')
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, 'minecraft:spruce_planks')
    b.walls(0, 0, x1, z1, 0, 2, f'minecraft:{colour}_concrete' if colour != 'mud' else 'minecraft:packed_mud')
    for x in range(0, w, 2):
        for z in (0, z1):
            b.column(x, z, 0, 2, 'minecraft:dark_oak_log[axis=y]')
    for z in range(0, d, 2):
        for x in (0, x1):
            b.column(x, z, 0, 2, 'minecraft:dark_oak_log[axis=y]')
    for x in range(0, w):
        for z in (0, z1):
            b.set(x, 3, z, 'minecraft:stripped_dark_oak_log[axis=x]')
    for z in range(0, d):
        for x in (0, x1):
            b.set(x, 3, z, 'minecraft:stripped_dark_oak_log[axis=z]')
    b.clear(1, 0, 1, x1 - 1, 6, z1 - 1)
    for x in range(1, x1):
        for z in range(1, z1):
            b.set(x, 3, z, 'minecraft:spruce_planks' if x % 2 else 'minecraft:stripped_spruce_log[axis=z]')
    # Sliding doors: the front's middle opens (doors), paper screens (white panes) either side.
    b.door(w // 2, 0, z1, 'south', 'minecraft:spruce_door')
    for x in range(1, x1):
        if abs(x - w // 2) > 0 and x % 2:
            b.set(x, 1, z1, 'minecraft:white_stained_glass_pane')
    for x in (2, x1 - 2):
        b.set(x, 1, 0, 'minecraft:white_stained_glass_pane')
    for z in (2, z1 - 2):
        b.set(0, 1, z, 'minecraft:white_stained_glass_pane')
        b.set(x1, 1, z, 'minecraft:white_stained_glass_pane')
    # The engawa: a veranda of boards along the front under the eaves.
    for x in range(0, w):
        b.set(x, -1, z1 + 1, 'minecraft:spruce_slab[type=top,waterlogged=false]')
    rs, sl = ('minecraft:bamboo_mosaic_stairs', 'minecraft:bamboo_mosaic_slab') if roof == 'thatch' else GREY_ROOF
    curved_hip(b, 0, 0, x1, z1, 4, rs, sl, overhang=2, body='minecraft:hay_block[axis=y]' if roof == 'thatch' else 'minecraft:spruce_planks',
               lift=roof != 'thatch')
    # Inside: tatami, the irori hearth, futon, low tables, a tansu chest.
    decor.rug(b, 1, 1, x1 - 1, z1 - 1, 0, 'lime', 'brown')
    cx, cz = w // 2, d // 2
    b.set(cx, -1, cz, 'minecraft:cobblestone')
    b.set(cx, 0, cz, 'minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]')
    b.set(cx, 2, cz, 'minecraft:iron_chain[axis=y,waterlogged=false]')
    b.set(cx, 1, cz, 'minecraft:air')
    b.set(1, 0, 1, 'minecraft:white_bed[facing=east,occupied=false,part=foot]')
    b.set(2, 0, 1, 'minecraft:white_bed[facing=east,occupied=false,part=head]')
    b.set(x1 - 1, 0, 1, 'minecraft:barrel[facing=south,open=false]')
    b.set(x1 - 1, 1, 1, 'minecraft:decorated_pot[cracked=false,facing=south,waterlogged=false]')
    b.set(x1 - 2, 0, 1, 'minecraft:spruce_trapdoor[facing=north,half=top,open=false,powered=false,waterlogged=false]')
    b.set(x1 - 2, 1, 1, 'minecraft:candle[candles=1,lit=true,waterlogged=false]')
    b.set(1, 0, z1 - 1, 'minecraft:spruce_trapdoor[facing=north,half=top,open=false,powered=false,waterlogged=false]')
    b.set(1, 1, z1 - 1, 'minecraft:potted_bamboo')
    b.set(cx + 2, 2, cz, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.anchor('door', w // 2, 0, z1 + 2, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.attic = 4
    b.connect()
    return b


def kura(seed=402):
    """A storehouse (kura): thick white walls on a base of stone, a heavy door, a tiled roof,
    rice in sacks inside."""
    b = Build('kura', seed)
    W, D = 5, 6
    x1, z1 = W - 1, D - 1
    b.fill(0, -1, 0, x1, -1, z1, 'minecraft:stone_bricks')
    b.walls(0, 0, x1, z1, 0, 0, 'minecraft:stone_bricks')
    b.walls(0, 0, x1, z1, 1, 4, 'minecraft:white_concrete')
    for x, z in ((0, 0), (x1, 0), (0, z1), (x1, z1)):
        b.column(x, z, 0, 4, 'minecraft:dark_oak_log[axis=y]')
    b.clear(1, 0, 1, x1 - 1, 6, z1 - 1)
    b.door(2, 0, z1, 'south', 'minecraft:dark_oak_door')
    b.set(2, 3, 0, 'minecraft:iron_bars')
    b.fill(1, 4, 1, x1 - 1, 4, z1 - 1, 'minecraft:spruce_planks')
    b.gable_roof(0, 0, x1, z1, 5, 'z', GREY_ROOF[0], GREY_ROOF[1], gable='minecraft:white_concrete', overhang=1)
    for (x, z) in ((1, 1), (2, 1), (3, 1), (1, 2), (3, 2), (1, 3)):
        b.set(x, 0, z, 'minecraft:hay_block[axis=y]' if (x + z) % 2 else 'minecraft:white_wool')
    b.set(3, 0, 3, 'minecraft:barrel[facing=up,open=false]')
    b.set(2, 3, 3, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.anchor('door', 2, 0, z1 + 1, 'south')
    b.kind = 'work'
    b.attic = 5
    b.connect()
    return b


def paddy(seed=403, w=9, d=7, name='rice_paddy'):
    """A rice paddy: a terrace of shallow water held by low earth banks, the rice standing in it."""
    b = Build(name, seed)
    x1, z1 = w - 1, d - 1
    for x in range(w):
        for z in range(d):
            edge = x in (0, x1) or z in (0, z1)
            if edge:
                b.set(x, -1, z, 'minecraft:grass_block')
                b.set(x, -2, z, 'minecraft:dirt')
            else:
                b.set(x, -1, z, 'minecraft:water')
                b.set(x, -2, z, 'minecraft:mud')
                if b.rnd.random() < 0.85:
                    b.set(x, 0, z, 'minecraft:short_grass') if False else None
    for x in range(1, x1):
        for z in range(1, z1):
            if (x + z) % 2 == 0:
                b.set(x, -1, z, 'minecraft:seagrass') if False else None
    # The rice: tall seagrass stands in water a block deep; here, sugar cane-like tufts on mud islets.
    for x in range(1, x1):
        for z in range(1, z1):
            if (x % 2 == 1) and (z % 2 == 1):
                b.set(x, -1, z, 'minecraft:mud')
                b.set(x, 0, z, 'minecraft:short_grass') if False else None
    b.kind = 'open'
    b.foundation = 'minecraft:dirt'
    return b


def hamlet_shrine(seed=404):
    """A small roadside shrine of the hamlet: a red torii, a stone lantern, a little hokora."""
    from classic import torii, stone_lantern
    b = Build('hokora', seed)
    torii(b, 2, 4, 0, 5, 4)
    stone_lantern(b, 0, 0, 2)
    b.set(2, -1, 0, 'minecraft:stone_bricks')
    b.set(2, 0, 0, 'minecraft:stone_bricks')
    b.set(2, 1, 0, 'minecraft:spruce_planks')
    b.set(2, 2, 0, 'minecraft:waxed_oxidized_cut_copper_slab[type=bottom,waterlogged=false]')
    b.set(2, 1, 1, 'minecraft:candle[candles=2,lit=true,waterlogged=false]') if False else None
    b.set(1, 0, 1, 'minecraft:potted_red_tulip')
    b.set(3, 0, 1, 'minecraft:potted_white_tulip')
    b.anchor('door', 2, 0, 5, 'south')
    b.kind = 'open'
    b.connect()
    return b


# --- Kweilin --------------------------------------------------------------------------------
def guilin_house(seed=411, w=7, d=6, floors=2, name='guilin_house'):
    """A Guilin village house: white walls on a grey stone base, dark timber balconies, grey
    tiles on a roof whose ridge curls up at its ends; a lantern of red at its door."""
    b = Build(name, seed)
    st = Style(wood='dark_oak', stone='stone_brick', cloth='red', bed='red')
    x1, z1 = w - 1, d - 1
    H = 4
    top = floors * H - 1
    b.fill(0, -1, 0, x1, -1, z1, 'minecraft:stone_bricks')
    b.walls(0, 0, x1, z1, 0, 0, 'minecraft:stone_bricks')
    b.walls(0, 0, x1, z1, 1, top, b.mix(('minecraft:white_concrete', 3), ('minecraft:calcite', 1)))
    for x, z in ((0, 0), (x1, 0), (0, z1), (x1, z1)):
        b.column(x, z, 0, top, 'minecraft:stone_bricks')
    b.clear(1, 0, 1, x1 - 1, top - 1, z1 - 1)
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, 'minecraft:dark_oak_planks')
    for k in range(1, floors):
        b.fill(1, k * H - 1, 1, x1 - 1, k * H - 1, z1 - 1, 'minecraft:dark_oak_planks')
    b.fill(1, top, 1, x1 - 1, top, z1 - 1, 'minecraft:dark_oak_planks')
    b.door(w // 2, 0, z1, 'south', 'minecraft:dark_oak_door')
    for k in range(floors):
        for x in (1, x1 - 1):
            b.window(x, k * H + 1, z1, 'south', pane='minecraft:dark_oak_trapdoor[facing=south,half=bottom,open=true,powered=false,waterlogged=false]' if False else 'minecraft:glass_pane', height=2)
        b.window(w // 2, k * H + 1, 0, 'north', height=2)
    if floors > 1:
        y = H
        for x in range(0, w):
            b.set(x, y - 1, z1 + 1, 'minecraft:dark_oak_slab[type=top,waterlogged=false]')
            b.set(x, y, z1 + 1, 'minecraft:dark_oak_fence')
        b.door(w // 2, y, z1, 'south', 'minecraft:dark_oak_door')
        b.set(w // 2, y, z1 + 1, 'minecraft:air')
        b.set(w // 2 - 1, y, z1 + 1, 'minecraft:air')
        b.set(w // 2 + 1, y, z1 + 1, 'minecraft:air')
        b.ladder(x1 - 1, z1 - 1, 0, H - 1, 'west')
        b.bed(1, y, 1, 'north', 'red')
        b.chest(x1 - 1, y, 1, 'south', loot='village/village_plains_house')
        b.set(2, y + 2, 2, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.gable_roof(0, 0, x1, z1, top + 1, 'x', GREY_ROOF[0], GREY_ROOF[1], gable='minecraft:white_concrete', overhang=1)
    for (xx, yy, zz), s in list(b.blocks.items()):
        pass
    # The ridge's ends curl up.
    ridge_y = max(y for (x, y, z) in b.blocks if b.blocks[(x, y, z)].startswith('minecraft:deepslate_tile_slab') or 'deepslate_tile_stairs' in b.blocks[(x, y, z)])
    for x in (-1, w):
        b.set(x, ridge_y + 1, d // 2, 'minecraft:deepslate_tile_stairs[facing=%s,half=bottom,shape=straight,waterlogged=false]' % ('east' if x < 0 else 'west'))
    b.set(w // 2 + 1, 2, z1 + 1, 'minecraft:red_wool') if False else None
    b.set(w // 2 + 1, 2, z1 + 1, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.set(w // 2 + 1, 3, z1 + 1, 'minecraft:dark_oak_fence')
    decor.table(b, 2, 0, 2, st)
    decor.chair(b, 2, 0, 3, 'north', st)
    b.set(x1 - 1, 0, 1, 'minecraft:smoker[facing=south,lit=true]')
    b.set(x1 - 2, 0, 1, 'minecraft:barrel[facing=south,open=false]')
    b.set(1, 0, z1 - 1, 'minecraft:potted_bamboo')
    b.set(3, 2, 3, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.anchor('door', w // 2, 0, z1 + 1, 'south')
    b.foundation = 'minecraft:stone_bricks'
    b.attic = top + 1
    b.connect()
    return b


def bamboo_raft(seed=412):
    """A bamboo raft of the Li river: a deck of bamboo logs, its pole, a cormorant fisher's
    lantern and basket."""
    b = Build('bamboo_raft', seed)
    for x in range(0, 3):
        for z in range(0, 8):
            b.set(x, -1, z, 'minecraft:bamboo_block[axis=z]')
    b.set(1, 0, 6, 'minecraft:bamboo_fence')
    b.set(1, 1, 6, 'minecraft:bamboo_fence')
    b.set(1, 2, 6, 'minecraft:lantern[hanging=false,waterlogged=false]')
    b.set(1, 0, 2, 'minecraft:barrel[facing=up,open=false]')
    b.set(0, 0, 4, 'minecraft:bamboo_fence')
    b.kind = 'open'
    b.foundation = None
    b.auto_air = False
    b.connect()
    return b


def river_pier(seed=413):
    """A stone pier at the river's edge (its water side south) with steps down and a raft tied."""
    b = Build('river_pier', seed)
    for x in range(0, 7):
        for z in range(0, 6):
            b.set(x, -1, z, 'minecraft:stone_bricks' if (x + z) % 3 else 'minecraft:polished_andesite')
        b.piles[(x, 5)] = 'minecraft:stone_bricks'
    for x in (0, 6):
        b.set(x, 0, 5, 'minecraft:stone_brick_wall')
        b.set(x, 1, 5, 'minecraft:lantern[hanging=false,waterlogged=false]')
    raft = bamboo_raft(seed + 1)
    b.place(raft, 2, 0, 7)
    b.npc('cormorant_fisher', 3, 0, 4, 'south')
    b.anchor('door', 3, 0, -1, 'north')
    b.kind = 'open'
    b.foundation = 'minecraft:stone_bricks'
    b.connect()
    return b


def pagoda(seed=421, tiers=5, w=7):
    """A pagoda: tiers of white walls and red pillars, each under its own grey roof with curled
    eaves, a stair climbing inside from tier to tier, a finial on top; a little temple hall at
    its foot with incense burning."""
    b = Build('pagoda', seed)
    st = Style(wood='dark_oak', stone='stone_brick', cloth='red')
    c = w // 2
    x1 = z1 = w - 1
    b.fill(-1, -1, -1, w, -1, w, 'minecraft:stone_bricks')
    H = 4
    for t in range(tiers):
        y0 = t * H
        inset = t // 2
        lo, hi = inset, x1 - inset
        if hi - lo < 4:
            break
        for x in range(lo, hi + 1):
            for z in range(lo, hi + 1):
                edge = x in (lo, hi) or z in (lo, hi)
                corner = x in (lo, hi) and z in (lo, hi)
                for y in range(y0, y0 + H):
                    if corner:
                        b.set(x, y, z, 'minecraft:polished_cinnabar')
                    elif edge:
                        b.set(x, y, z, 'minecraft:white_concrete')
                    else:
                        b.set(x, y, z, 'minecraft:air')
                b.set(x, y0 - 1, z, 'minecraft:dark_oak_planks') if not edge else None
        for (x, z, f) in ((c, hi, 'south'), (c, lo, 'north'), (lo, c, 'west'), (hi, c, 'east')):
            b.set(x, y0 + 1, z, 'minecraft:glass_pane' if t else 'minecraft:air')
        # Its roof: eaves out beyond it, corners lifted.
        ry = y0 + H - 1
        for x in range(lo - 2, hi + 3):
            for z in range(lo - 2, hi + 3):
                ring = max(abs(x - c), abs(z - c))
                if ring == hi - c + 2:
                    f = 'south' if z < lo else 'north' if z > hi else 'east' if x < lo else 'west'
                    b.set(x, ry, z, f'minecraft:deepslate_tile_stairs[facing={f},half=bottom,shape=straight,waterlogged=false]')
                elif ring == hi - c + 1:
                    b.set(x, ry, z, 'minecraft:deepslate_tile_slab[type=top,waterlogged=false]')
        for (x, z) in ((lo - 2, lo - 2), (hi + 2, lo - 2), (lo - 2, hi + 2), (hi + 2, hi + 2)):
            b.set(x, ry + 1, z, 'minecraft:deepslate_tile_slab[type=bottom,waterlogged=false]')
            b.set(x, ry - 1, z, 'minecraft:lantern[hanging=true,waterlogged=false]') if t % 2 == 0 else None
    tiers_built = t if hi - lo < 4 else tiers
    # The central pillar through every tier, a ladder up its south face through the floors.
    top_y = tiers_built * H - 1
    b.column(c, c, 0, top_y - 1, 'minecraft:stripped_dark_oak_log[axis=y]')
    b.ladder(c, c + 1, 0, top_y - H - 1, 'south')
    b.set(c, top_y - H, c + 1, 'minecraft:air')
    inset = (tiers_built - 1) // 2
    b.column(c, c, top_y, top_y + 3, 'minecraft:gold_block' if False else 'minecraft:polished_blackstone_wall')
    b.set(c, top_y + 4, c, 'minecraft:lightning_rod[facing=up,powered=false,waterlogged=false]')
    # Inside the ground tier: a statue's plinth, candles, incense.
    b.set(c, 0, c - 2, 'minecraft:chiseled_stone_bricks')
    b.set(c, 1, c - 2, 'minecraft:gold_block')
    b.set(c - 1, 0, c - 2, 'minecraft:candle[candles=3,lit=true,waterlogged=false]')
    b.set(c + 1, 0, c - 2, 'minecraft:candle[candles=3,lit=true,waterlogged=false]')
    # The top tier's ceiling; a lamp hung in each tier.
    tl = (tiers_built - 1) // 2
    for x in range(tl + 1, x1 - tl):
        for z in range(tl + 1, x1 - tl):
            if (x, z) != (c, c):
                b.set(x, top_y, z, 'minecraft:dark_oak_planks')
    for t in range(tiers_built):
        if b.is_air(c + 1, t * H + 3, c - 1):
            b.set(c + 1, t * H + 3, c - 1, 'minecraft:dark_oak_planks')
        b.set(c + 1, t * H + 2, c - 1, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.set(c, -1, w + 1, 'minecraft:stone_bricks')
    b.set(c, 0, w + 1, 'minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]')
    b.npc('monk', c, 0, c + 2, 'south')
    b.anchor('door', c, 0, w + 2, 'south')
    b.foundation = 'minecraft:stone_bricks'
    b.attic = top_y
    b.connect()
    return b


# --- Himalayas ------------------------------------------------------------------------------
def cliff_monastery(seed=431):
    """A cliff monastery (after Taktsang, the Tiger's Nest): white halls stepping up a terrace,
    their roofs of red and gold, windows framed in red and black; prayer wheels along the walk,
    prayer flags strung on poles, the butter lamps lit in the shrine room, the monks' cells."""
    b = Build('cliff_monastery', seed)
    st = Style(wood='dark_oak', stone='stone_brick', cloth='red', bed='red')
    wall = b.mix(('minecraft:white_concrete', 4), ('minecraft:calcite', 2))
    gold = 'minecraft:gold_block'
    halls = [(0, 0, 9, 7, 0, 2), (10, 2, 16, 7, 0, 1), (3, -8, 12, -3, 4, 2)]
    for x in range(-3, 21):
        for z in range(-11, 12):
            b.set(x, -1, z, 'minecraft:stone_bricks' if b.rnd.random() < 0.7 else 'minecraft:cobblestone')
    # The upper terrace: a platform of stone four high behind the lower halls.
    for x in range(1, 19):
        for z in range(-10, 0):
            for y in range(0, 4):
                b.set(x, y, z, b.mix(('minecraft:stone_bricks', 2), ('minecraft:cobblestone', 2), ('minecraft:andesite', 1))())
    for x in range(1, 19):
        b.set(x, 4, -1, 'minecraft:stone_brick_wall') if x < 17 else None
    b.stairs(17, 0, 3, 'north', 4, 'minecraft:stone_brick_stairs', width=2, side='east', support='minecraft:stone_bricks')
    for (x0, z0, x1, z1, y0, floors) in halls:
        top = y0 + floors * 4 - 1
        b.walls(x0, z0, x1, z1, y0, top, wall)
        b.clear(x0 + 1, y0, z0 + 1, x1 - 1, top - 1, z1 - 1)
        b.fill(x0 + 1, y0 - 1, z0 + 1, x1 - 1, y0 - 1, z1 - 1, 'minecraft:dark_oak_planks')
        for k in range(1, floors):
            b.fill(x0 + 1, y0 + k * 4 - 1, z0 + 1, x1 - 1, y0 + k * 4 - 1, z1 - 1, 'minecraft:dark_oak_planks')
        # A band of red under the eaves, windows framed in black.
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if x in (x0, x1) or z in (z0, z1):
                    b.set(x, top, z, 'minecraft:red_terracotta')
        for k in range(floors):
            for x in range(x0 + 2, x1 - 1, 3):
                b.set(x, y0 + k * 4 + 1, z1, 'minecraft:glass_pane')
                b.set(x, y0 + k * 4 + 2, z1, 'minecraft:black_concrete')
                b.set(x - 1, y0 + k * 4 + 1, z1, 'minecraft:red_concrete') if b.get(x - 1, y0 + k * 4 + 1, z1) else None
        b.fill(x0 + 1, top, z0 + 1, x1 - 1, top, z1 - 1, 'minecraft:dark_oak_planks')
        hy = curved_hip(b, x0, z0, x1, z1, top + 1, 'minecraft:red_nether_brick_stairs', 'minecraft:red_nether_brick_slab', overhang=1, body='minecraft:red_nether_bricks')
        cx, cz = (x0 + x1) // 2, (z0 + z1) // 2
        b.set(cx, hy + 1, cz, gold)
        b.set(cx, hy + 2, cz, 'minecraft:gold_block' if False else 'minecraft:lightning_rod[facing=up,powered=false,waterlogged=false]')
    # Doors, the shrine room's butter lamps and the Buddha, cells with beds.
    b.door(4, 0, 7, 'south', 'minecraft:dark_oak_door')
    b.door(13, 0, 7, 'south', 'minecraft:dark_oak_door')
    b.door(7, 4, -3, 'south', 'minecraft:dark_oak_door')
    b.ladder(1, 6, 0, 3, 'east')
    b.set(5, 0, 1, 'minecraft:chiseled_stone_bricks')
    b.set(5, 1, 1, gold)
    for x in (3, 4, 6, 7):
        b.set(x, 0, 1, 'minecraft:yellow_candle[candles=4,lit=true,waterlogged=false]')
    for z in (3, 5):
        for x in (2, 8):
            b.set(x, 0, z, 'minecraft:red_carpet')
    decor.banner(b, 1, 2, 3, 'east', 'red', [('yellow', 'border'), ('yellow', 'circle')])
    decor.banner(b, 8, 2, 3, 'west', 'yellow', [('red', 'border'), ('red', 'circle')])
    for (lx, lz) in ((3, 4), (7, 4)):
        decor.ceiling_lamp(b, lx, 3, lz, st)
    for x in (11, 13, 15):
        b.bed(x, 0, 3, 'north', 'red')
    b.set(12, 2, 5, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.set(12, 3, 5, b.get(12, 3, 5) or 'minecraft:dark_oak_planks')
    for x in (5, 9):
        b.bed(x, 4, -7, 'north', 'red')
    decor.bookcase(b, 4, 4, -7, 'south', length=1, height=2)
    b.set(10, 4, -7, 'minecraft:lectern[facing=south,has_book=true,powered=false]')
    b.mark(10, 4, -7, book=True)
    b.set(7, 6, -5, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.ladder(11, -4, 4, 7, 'north') if False else None
    decor.rug(b, 6, -6, 8, -4, 4, 'red', 'yellow')
    b.ladder(4, -4, 4, 7, 'east')
    for x in (6, 9):
        b.bed(x, 8, -7, 'north', 'red')
    b.chest(11, 8, -7, 'west', loot='stronghold_library')
    b.set(7, 10, -5, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.set(4, 8, -5, 'minecraft:potted_bamboo') if False else None
    b.set(4, 6, 3, 'minecraft:lantern[hanging=true,waterlogged=false]')
    # Prayer wheels along the front walk, prayer flags on poles.
    for x in range(0, 17, 2):
        b.set(x, 0, 9, 'minecraft:stripped_spruce_log[axis=y]')
        b.set(x, 1, 9, 'minecraft:waxed_cut_copper')
    for (x, z) in ((-2, 10), (18, 10), (-2, -7), (18, -7)):
        b.column(x, z, 0, 5, 'minecraft:stripped_birch_log[axis=y]')
    for i, c in enumerate(['blue', 'white', 'red', 'green', 'yellow']):
        for x in (-1, 17):
            pass
    for i, c in enumerate(['blue', 'white', 'red', 'green', 'yellow'] * 4):
        x = -1 + i
        if x > 17:
            break
        b.set(x, 5, 10, 'minecraft:iron_chain[axis=x,waterlogged=false]')
        decor.banner(b, x, 4, 11, 'south', c) if False else None
    b.npc('lama', 5, 0, 3, 'south')
    b.anchor('door', 8, 0, 11, 'south')
    b.foundation = 'minecraft:stone_bricks'
    b.attic = 20
    b.connect()
    return b


def prayer_flags(seed=432, length=11):
    """A line of prayer flags (wool on a cord) between two poles, a stone cairn (lhatse) under it."""
    b = Build('prayer_flags', seed)
    for x in (0, length - 1):
        b.column(x, 0, 0, 5, 'minecraft:stripped_birch_log[axis=y]')
    cols = ['blue', 'white', 'red', 'green', 'yellow']
    for x in range(1, length - 1):
        y = 5 - (1 if 2 <= x <= length - 3 else 0)
        b.set(x, y, 0, f'minecraft:{cols[x % 5]}_wool')
    for (x, z) in b.disc_cells(length // 2, 2, 1.4):
        b.set(x, 0, z, b.mix(('minecraft:cobblestone', 2), ('minecraft:stone', 2), ('minecraft:andesite', 1))())
    b.set(length // 2, 1, 2, 'minecraft:cobblestone')
    b.set(length // 2, 2, 2, 'minecraft:cobblestone_slab[type=bottom,waterlogged=false]')
    b.kind = 'open'
    b.foundation = None
    return b


def everest_tent(seed=433, colour='orange'):
    t = parts.ridge_tent(seed, 5, colour, name='expedition_tent')
    for x in range(-1, 8):
        for z in (-2, 6):
            t.set(x, 0, z, 'minecraft:cobblestone' if (x + z) % 2 else 'minecraft:stone')
    t.set(8, 0, 2, 'minecraft:barrel[facing=up,open=false]')
    t.set(8, 0, 3, 'minecraft:light_blue_concrete') if False else None
    t.connect()
    return t


def puja_altar(seed=434):
    """The base camp's puja altar: a cairn of stone with juniper smoke (a campfire), flags
    radiating out on cords to poles."""
    b = Build('puja_altar', seed)
    for (x, z) in b.disc_cells(3, 3, 2.2):
        b.set(x, 0, z, b.mix(('minecraft:cobblestone', 2), ('minecraft:stone_bricks', 1))())
    for (x, z) in b.disc_cells(3, 3, 1.2):
        b.set(x, 1, z, 'minecraft:cobblestone')
    b.set(3, 2, 3, 'minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]')
    b.column(3, 6, 0, 6, 'minecraft:stripped_birch_log[axis=y]') if False else None
    cols = ['blue', 'white', 'red', 'green', 'yellow']
    b.column(3, 3, 3, 7, 'minecraft:stripped_birch_log[axis=y]') if False else None
    for i in range(6):
        b.set(3, 3 + i, -2, 'minecraft:stripped_birch_log[axis=y]') if False else None
    b.set(3, 1, 0, 'minecraft:chest[facing=south,type=single,waterlogged=false]') if False else None
    for k, (dx, dz) in enumerate(SIDES.values()):
        for i in range(1, 5):
            b.set(3 + dx * (2 + i), 3, 3 + dz * (2 + i), f'minecraft:{cols[(i + k) % 5]}_wool')
        b.column(3 + dx * 7, 3 + dz * 7, 0, 3, 'minecraft:stripped_birch_log[axis=y]')
    b.kind = 'open'
    b.foundation = None
    return b


# --- Lena: the Yakut village and the ferry --------------------------------------------------
def balagan(seed=441):
    """A Yakut balagan: walls of upright logs leaning in, a low flat roof of earth, the chuval
    hearth (a clay stove) inside, benches round the walls, hides; a hitching post (serge) out front."""
    b = Build('balagan', seed)
    st = Style(wood='spruce', stone='cobblestone', cloth='brown', bed='brown')
    W, D = 9, 7
    x1, z1 = W - 1, D - 1
    b.fill(0, -1, 0, x1, -1, z1, 'minecraft:packed_mud')
    b.walls(0, 0, x1, z1, 0, 2, 'minecraft:spruce_log[axis=y]')
    b.walls(-1, -1, x1 + 1, z1 + 1, 0, 0, 'minecraft:spruce_log[axis=y]')
    b.clear(1, 0, 1, x1 - 1, 4, z1 - 1)
    b.fill(-1, 3, -1, x1 + 1, 3, z1 + 1, 'minecraft:spruce_planks')
    b.fill(-1, 4, -1, x1 + 1, 4, z1 + 1, 'minecraft:dirt')
    for x in range(-1, W + 1):
        for z in range(-1, D + 1):
            if b.rnd.random() < 0.6:
                b.set(x, 4, z, 'minecraft:grass_block')
                if b.rnd.random() < 0.2:
                    b.set(x, 5, z, 'minecraft:short_grass')
    b.door(4, 0, z1, 'south', 'minecraft:spruce_door')
    b.set(4, 0, z1 + 1, 'minecraft:air')
    b.set(4, 1, z1 + 1, 'minecraft:air')
    b.window(2, 1, z1, 'south')
    b.window(6, 1, z1, 'south')
    b.set(4, 0, 2, 'minecraft:furnace[facing=south,lit=true]')
    b.set(4, 1, 2, 'minecraft:mud_bricks')
    b.set(4, 2, 2, 'minecraft:mud_bricks')
    b.column(4, 2, 3, 6, 'minecraft:mud_bricks')
    b.set(4, 7, 2, 'minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]')
    for z in range(1, z1):
        decor.chair(b, 1, 0, z, 'east', st)
    b.bed(x1 - 1, 0, 1, 'north', 'brown')
    b.chest(x1 - 1, 0, 3, 'west', loot='village/village_snowy_house')
    decor.rug(b, 2, 4, 6, 5, 0, 'brown', 'white')
    b.set(4, 2, 4, 'minecraft:lantern[hanging=true,waterlogged=false]')
    # The serge: a carved hitching post, its horse.
    b.column(7, z1 + 3, 0, 3, 'minecraft:stripped_spruce_log[axis=y]')
    b.set(7, 4, z1 + 3, 'minecraft:spruce_trapdoor[facing=north,half=bottom,open=false,powered=false,waterlogged=false]')
    b.entities.append((8, 0, z1 + 3, 'minecraft:horse', {'PersistenceRequired': '1b'}))
    b.anchor('door', 4, 0, z1 + 2, 'south')
    b.foundation = 'minecraft:packed_mud'
    b.attic = 3
    b.connect()
    return b


def izba(seed=442):
    return parts.log_cabin(seed, 9, 7, wood='spruce', roof='shingle', porch=True, chimney=True, name='izba', bed='red', cloth='red', boxes=False)


def ferry_station(seed=443):
    """A ferry station on the Lena (the river south): a landing stage of logs on piles, the ferry
    (a flat deck of planks with rails and its wheelhouse) moored to it, the ferryman's hut, a
    signal mast with a lamp."""
    b = Build('ferry_station', seed)
    for x in range(0, 12):
        for z in range(0, 5):
            b.set(x, -1, z, 'minecraft:spruce_planks' if z < 4 else 'minecraft:spruce_log[axis=x]')
        if x % 3 == 0:
            b.piles[(x, 4)] = 'minecraft:spruce_log[axis=y]'
    for x in range(1, 11):
        for z in range(6, 12):
            b.set(x, -1, z, 'minecraft:spruce_planks')
            if x in (1, 10):
                b.set(x, 0, z, 'minecraft:spruce_fence')
    b.walls(7, 9, 9, 11, 0, 2, 'minecraft:white_concrete')
    b.set(8, 1, 9, 'minecraft:glass_pane')
    b.fill(7, 3, 9, 9, 3, 11, 'minecraft:red_concrete')
    b.set(8, 0, 9, 'minecraft:spruce_door[facing=north,half=lower,hinge=left,open=false,powered=false]')
    b.set(8, 1, 9, 'minecraft:spruce_door[facing=north,half=upper,hinge=left,open=false,powered=false]')
    b.doors.append((8, 0, 9, 'north'))
    b.set(8, 0, 10, 'minecraft:air')
    b.set(8, 1, 10, 'minecraft:air')
    b.set(8, 2, 10, 'minecraft:lantern[hanging=true,waterlogged=false]')
    for x in (3, 4, 5):
        b.set(x, -1, 5, 'minecraft:spruce_planks')
    hut = parts.log_cabin(seed + 1, 5, 5, wood='spruce', roof='shingle', porch=False, chimney=False, name='ferry_hut')
    b.place(hut, 1, 0, -6)
    b.column(11, -1, 0, 7, 'minecraft:stripped_spruce_log[axis=y]')
    b.set(11, 8, -1, 'minecraft:lantern[hanging=false,waterlogged=false]')
    b.npc('ferryman', 5, 0, 8, 'north')
    b.anchor('door', 3, 0, -7, 'north')
    b.foundation = None
    b.kind = 'open'
    b.connect()
    return b
