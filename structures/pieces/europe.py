"""Structures of the European continents (and two from the far north and the Andes): the
Dolomites' alpine chapel, Apuseni's wooden church and sheepfold, the Colchian fortress and tea
hamlet, the Swallow's Nest and the cave monastery of Crimea, El Rocio and the bird hide of Las
Marismas, the Arctic whaling station, the Inca ruins of the Apurimac."""
from kit import Build, SIDES, OPPOSITE, with_props
import decor
from decor import Style
import parts
from medi import low_roof, frame_window


def alpine_chapel(seed=601):
    """A little chapel of the passes: whitewashed walls under a steep roof of shingles, a
    pointed spire over its gable with a bell, a porch roof over the door, benches inside before
    the altar, a wooden cross on the rock beside it."""
    b = Build('alpine_chapel', seed)
    st = Style(wood='spruce', stone='cobblestone', cloth='red')
    W, D = 7, 10
    x1, z1 = W - 1, D - 1
    b.fill(0, -1, 0, x1, -1, z1, 'minecraft:cobblestone')
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, 'minecraft:spruce_planks')
    b.walls(0, 0, x1, z1, 0, 4, b.mix(('minecraft:white_concrete', 3), ('minecraft:calcite', 2)))
    b.walls(0, 0, x1, z1, 0, 0, 'minecraft:cobblestone')
    b.clear(1, 0, 1, x1 - 1, 9, z1 - 1)
    ridge = b.gable_roof(0, 0, x1, z1, 5, 'z', 'minecraft:dark_oak_stairs', 'minecraft:dark_oak_slab', gable='minecraft:white_concrete', overhang=1)
    b.door(3, 0, z1, 'south', 'minecraft:spruce_door')
    for z in (3, 6):
        b.window(0, 2, z, 'west', height=2)
        b.window(x1, 2, z, 'east', height=2)
    for y in (2, 3):
        b.set(3, y, 0, 'minecraft:yellow_stained_glass_pane')
    # The spire over the south gable: a square belfry, then a needle of shingles.
    for y in range(ridge, ridge + 3):
        for (x, z) in ((2, z1 - 1), (4, z1 - 1), (2, z1 - 3), (4, z1 - 3)):
            b.set(x, y, z, 'minecraft:spruce_log[axis=y]')
    b.set(3, ridge + 1, z1 - 2, 'minecraft:bell[attachment=ceiling,facing=south,powered=false]')
    b.fill(2, ridge + 2, z1 - 3, 4, ridge + 2, z1 - 1, 'minecraft:spruce_planks')
    b.set(3, ridge + 1, z1 - 2, 'minecraft:bell[attachment=ceiling,facing=south,powered=false]')
    b.hip_roof(2, z1 - 3, 4, z1 - 1, ridge + 3, 'minecraft:dark_oak_stairs', 'minecraft:dark_oak_slab', overhang=0)
    b.column(3, z1 - 2, ridge + 4, ridge + 6, 'minecraft:dark_oak_fence')
    b.set(2, ridge + 5, z1 - 2, 'minecraft:dark_oak_fence')
    b.set(4, ridge + 5, z1 - 2, 'minecraft:dark_oak_fence')
    # Inside: the altar, candles, flowers, benches.
    b.set(3, 0, 1, 'minecraft:spruce_planks')
    b.set(3, 1, 1, 'minecraft:candle[candles=3,lit=true,waterlogged=false]')
    for x in (2, 4):
        b.set(x, 0, 1, 'minecraft:potted_azure_bluet' if x == 2 else 'minecraft:potted_oxeye_daisy')
    b.column(3, 1, 2, 3, 'minecraft:stripped_dark_oak_log[axis=y]') if False else None
    for z in range(3, z1 - 1, 2):
        for x in (1, 2, 4, 5):
            decor.chair(b, x, 0, z, 'north', st)
    for z in (2, 7):
        for x in range(1, 6):
            b.set(x, 4, z, 'minecraft:stripped_spruce_log[axis=x]')
        b.set(3, 3, z, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.set(1, 0, z1 - 1, 'minecraft:water_cauldron[level=3]')
    for z in (3, 6):
        b.set(1, 1, z, 'minecraft:candle[candles=2,lit=true,waterlogged=false]') if False else None
    b.set(5, 0, z1 - 1, 'minecraft:spruce_trapdoor[facing=north,half=top,open=false,powered=false,waterlogged=false]')
    b.set(5, 1, z1 - 1, 'minecraft:potted_azalea_bush')
    b.set(1, 0, 2, 'minecraft:spruce_fence')
    b.set(1, 1, 2, 'minecraft:candle[candles=3,lit=true,waterlogged=false]')
    b.set(5, 0, 2, 'minecraft:spruce_fence')
    b.set(5, 1, 2, 'minecraft:candle[candles=3,lit=true,waterlogged=false]')
    decor.banner(b, 2, 3, 1, 'south', 'white', [('red', 'cross')])
    decor.banner(b, 4, 3, 1, 'south', 'white', [('red', 'cross')])
    # The porch roof, a bench by the door, the cross on its rock.
    for x in range(1, 6):
        b.set(x, 3, z1 + 1, 'minecraft:dark_oak_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
    for x in (1, 5):
        b.column(x, z1 + 1, 0, 2, 'minecraft:dark_oak_fence')
    for (x, z) in b.disc_cells(-3, 4, 1.5):
        b.set(x, 0, z, 'minecraft:cobblestone')
    b.column(-3, 4, 1, 4, 'minecraft:stripped_dark_oak_log[axis=y]')
    b.set(-4, 3, 4, 'minecraft:stripped_dark_oak_log[axis=x]')
    b.set(-2, 3, 4, 'minecraft:stripped_dark_oak_log[axis=x]')
    b.npc('mountain_guide', 3, 0, z1 + 2, 'south')
    b.anchor('door', 3, 0, z1 + 2, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.attic = 5
    b.connect()
    return b


def wooden_church(seed=611):
    """A wooden church of the Carpathians: walls of dark logs on a stone footing, a roof far too
    steep and tall for it with a skirt of shingles at the eaves, a very tall slender spire over
    its west end, a porch of carved posts; icons and candles inside, a graveyard of wooden
    crosses round it, a carved gate."""
    b = Build('wooden_church', seed)
    st = Style(wood='dark_oak', stone='cobblestone', cloth='red')
    W, D = 7, 13
    x1, z1 = W - 1, D - 1
    b.fill(0, -1, 0, x1, -1, z1, 'minecraft:cobblestone')
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, 'minecraft:spruce_planks')
    parts.log_walls(b, 0, 0, x1, z1, 0, 3, 'dark_oak', stripes=False)
    b.clear(1, 0, 1, x1 - 1, 14, z1 - 1)
    # The skirt roof round the walls, then the steep main roof.
    for x in range(-1, W + 1):
        for z in (-1, D):
            b.set(x, 3, z, 'minecraft:spruce_stairs[facing=%s,half=bottom,shape=straight,waterlogged=false]' % ('south' if z < 0 else 'north'))
    for z in range(0, D):
        for x in (-1, W):
            b.set(x, 3, z, 'minecraft:spruce_stairs[facing=%s,half=bottom,shape=straight,waterlogged=false]' % ('east' if x < 0 else 'west'))
    ridge = b.gable_roof(0, 0, x1, z1, 4, 'z', 'minecraft:spruce_stairs', 'minecraft:spruce_slab', gable='minecraft:dark_oak_planks', overhang=0)
    # The spire over the south (west) end: a tall square tower, its gallery, a needle.
    tz0 = z1 - 2
    for y in range(4, ridge + 6):
        for (x, z) in ((2, tz0), (4, tz0), (2, tz0 + 2), (4, tz0 + 2)):
            b.set(x, y, z, 'minecraft:dark_oak_log[axis=y]')
        for (x, z) in ((3, tz0), (3, tz0 + 2), (2, tz0 + 1), (4, tz0 + 1)):
            b.set(x, y, z, 'minecraft:dark_oak_planks' if y < ridge + 3 else 'minecraft:air')
    b.set(3, ridge + 4, tz0 + 1, 'minecraft:bell[attachment=ceiling,facing=south,powered=false]')
    b.fill(2, ridge + 5, tz0, 4, ridge + 5, tz0 + 2, 'minecraft:dark_oak_planks')
    for (x, z) in ((1, tz0 - 1), (5, tz0 - 1), (1, tz0 + 3), (5, tz0 + 3)):
        b.set(x, ridge + 5, z, 'minecraft:spruce_stairs[facing=%s,half=bottom,shape=outer_left,waterlogged=false]' % ('south' if z < tz0 else 'north'))
    for x in range(1, 6):
        for z in (tz0 - 1, tz0 + 3):
            b.set(x, ridge + 5, z, 'minecraft:spruce_stairs[facing=%s,half=bottom,shape=straight,waterlogged=false]' % ('south' if z < tz0 else 'north'))
    for z in range(tz0, tz0 + 3):
        for x in (1, 5):
            b.set(x, ridge + 5, z, 'minecraft:spruce_stairs[facing=%s,half=bottom,shape=straight,waterlogged=false]' % ('east' if x == 1 else 'west'))
    for i in range(0, 6):
        b.set(3, ridge + 6 + i, tz0 + 1, 'minecraft:dark_oak_planks' if i < 2 else 'minecraft:spruce_fence')
        if i < 2:
            for (dx, dz, f) in ((-1, 0, 'east'), (1, 0, 'west'), (0, -1, 'south'), (0, 1, 'north')):
                b.set(3 + dx, ridge + 6 + i, tz0 + 1 + dz, f'minecraft:spruce_stairs[facing={f},half=bottom,shape=straight,waterlogged=false]')
    b.set(2, ridge + 10, tz0 + 1, 'minecraft:spruce_fence')
    b.set(4, ridge + 10, tz0 + 1, 'minecraft:spruce_fence')
    b.set(3, ridge + 12, tz0 + 1, 'minecraft:lightning_rod[facing=up,powered=false,waterlogged=false]')
    # The porch on the south side, its carved posts.
    b.door(3, 0, z1, 'south', 'minecraft:dark_oak_door')
    for x in range(0, W):
        b.set(x, -1, z1 + 1, 'minecraft:dark_oak_slab[type=top,waterlogged=false]')
    for x in (0, 2, 4, 6):
        b.set(x, 0, z1 + 1, 'minecraft:stripped_dark_oak_log[axis=y]') if x in (0, 6) else None
    for z in (3, 7):
        b.set(0, 1, z, 'minecraft:glass_pane')
        b.set(x1, 1, z, 'minecraft:glass_pane')
    # Inside: the iconostasis (banners), candles, the altar, benches.
    for x in range(1, x1):
        b.set(x, 0, 3, 'minecraft:dark_oak_fence' if x != 3 else 'minecraft:air')
    for x in (1, 2, 4, 5):
        decor.banner(b, x, 2, 3, 'south', 'yellow' if x % 2 else 'red', [('brown', 'circle'), ('yellow', 'border')]) if False else None
    for x in (1, 5):
        b.set(x, 1, 3, 'minecraft:candle[candles=4,lit=true,waterlogged=false]') if False else None
    b.set(3, 0, 1, 'minecraft:spruce_planks')
    b.set(3, 1, 1, 'minecraft:candle[candles=3,lit=true,waterlogged=false]')
    for x in (2, 4):
        b.set(x, 0, 1, 'minecraft:candle[candles=4,lit=true,waterlogged=false]')
    for z in range(5, z1 - 3, 2):
        for x in (1, 5):
            decor.chair(b, x, 0, z, 'north', st)
    for z in (5, 8):
        for x in range(1, 6):
            b.set(x, 3, z, 'minecraft:stripped_dark_oak_log[axis=x]')
        b.set(3, 2, z, 'minecraft:lantern[hanging=true,waterlogged=false]')
    for z in range(4, z1):
        b.set(3, 0, z, 'minecraft:red_carpet')
    # The graveyard: wooden crosses, a fence of palings, the carved gate.
    for (x, z) in ((-3, 2), (-3, 5), (-3, 8), (9, 3), (9, 6), (9, 9), (-2, 11), (8, 12)):
        b.column(x, z, 0, 1, 'minecraft:dark_oak_fence')
        b.set(x - 1, 1, z, 'minecraft:dark_oak_fence') if False else None
    for x in range(-5, W + 5):
        for z in range(-3, D + 6):
            if b.get(x, -1, z) is None:
                b.set(x, -1, z, 'minecraft:grass_block')
            if x in (-5, W + 4) or z in (-3, D + 5):
                if not (z == D + 5 and 2 <= x <= 4):
                    b.set(x, 0, z, 'minecraft:spruce_fence')
    for x in (2, 4):
        b.column(x, D + 5, 0, 3, 'minecraft:dark_oak_log[axis=y]')
    b.fill(1, 4, D + 5, 5, 4, D + 5, 'minecraft:dark_oak_slab[type=bottom,waterlogged=false]')
    b.npc('woodworker', 3, 0, z1 + 3, 'north')
    b.anchor('door', 3, 0, D + 6, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.attic = 4
    b.connect()
    return b


def stana(seed=621):
    """A shepherds' stana: the hut of logs where the cheese is made (barrels and the cauldron),
    the pen of wattle for the sheep, the shepherds' bench by the fire."""
    b = Build('stana', seed)
    hut = parts.log_cabin(seed, 7, 5, wood='spruce', roof='shingle', porch=False, chimney=True, name='stana_hut', bed='white', cloth='white')
    b.place(hut, 0, 0, 0)
    b.anchors = hut.anchors
    b.doors = hut.doors
    for x in range(10, 22):
        for z in range(-2, 9):
            b.set(x, -1, z, 'minecraft:grass_block' if b.rnd.random() < 0.8 else 'minecraft:coarse_dirt')
            if x in (10, 21) or z in (-2, 8):
                if not (x == 10 and z == 3):
                    b.set(x, 0, z, 'minecraft:spruce_fence')
    b.set(10, 0, 3, 'minecraft:spruce_fence_gate[facing=west,in_wall=false,open=false,powered=false]')
    for i in range(6):
        b.entities.append((12 + (i * 3) % 8, 0, (i * 2) % 8, 'minecraft:sheep', {'PersistenceRequired': '1b'}))
    for x in (12, 13):
        b.set(x, 0, -1, 'minecraft:water_cauldron[level=3]')
    b.set(8, 0, 8, 'minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]')
    b.set(8, -1, 8, 'minecraft:cobblestone')
    decor.bench(b, 6, 0, 9, 'north', Style(wood='spruce'), length=3)
    for (x, z) in ((1, 1), (2, 1)):
        pass
    b.set(5, 0, 3, 'minecraft:barrel[facing=up,open=false]')
    b.set(4, 0, 3, 'minecraft:cauldron') if b.is_air(4, 0, 3) else None
    b.npc('shepherd', 7, 0, 7, 'north')
    b.foundation = 'minecraft:cobblestone'
    b.attic = hut.attic
    b.connect()
    return b


def colchian_fortress(seed=631):
    """The ruins of a Colchian fortress on its hill: curtain walls of rough stone with round
    towers, broken; a gate; inside, the shell of a domed church and the ground of old houses."""
    b = Build('colchian_fortress', seed)
    m = b.mix(('minecraft:cobblestone', 3), ('minecraft:stone', 2), ('minecraft:mossy_cobblestone', 2), ('minecraft:andesite', 1), ('minecraft:tuff', 1))
    S = 28
    for x in range(-2, S + 3):
        for z in range(-2, S + 3):
            b.set(x, -1, z, 'minecraft:grass_block' if b.rnd.random() < 0.8 else 'minecraft:coarse_dirt')
    for x in range(0, S + 1):
        for z in range(0, S + 1):
            if x in (0, S) or z in (0, S):
                gap = (z == S and 12 <= x <= 15) or (x == 0 and 8 <= z <= 11)
                h = (6 if not gap else 1) - (1 if b.rnd.random() < 0.35 else 0) - (2 if b.rnd.random() < 0.1 else 0)
                b.column(x, z, 0, max(0, h), m)
    for (tx, tz) in ((0, 0), (S, 0), (0, S), (S, S), (S // 2, 0)):
        b.cylinder(tx, tz, 2.5, 0, 8 - (2 if (tx + tz) % 3 == 0 else 0), m, hollow=True)
    b.set(13, -1, S, 'minecraft:cobblestone')
    # The church: a cross plan, its drum and dome partly fallen.
    cx, cz = 14, 12
    for x in range(cx - 4, cx + 5):
        for z in range(cz - 6, cz + 7):
            arm = abs(x - cx) <= 2 or abs(z - cz) <= 2
            edge = (abs(x - cx) in (2,) and abs(z - cz) > 2) or (abs(z - cz) in (2,) and abs(x - cx) > 2) or abs(x - cx) == 4 and abs(z - cz) <= 2 or abs(z - cz) == 6 and abs(x - cx) <= 2
            if arm and edge:
                b.column(x, z, 0, 5 - (1 if b.rnd.random() < 0.3 else 0), m)
    b.cylinder(cx, cz, 2.0, 6, 8, m, hollow=True)
    for y in (2, 3):
        b.set(cx, y, cz - 6, 'minecraft:air')
        b.set(cx, y, cz + 6, 'minecraft:air')
    for y in (0, 1, 2):
        b.set(cx, y, cz + 6, 'minecraft:air')
    b.set(cx, 0, cz - 5, 'minecraft:chiseled_stone_bricks')
    b.set(cx, 1, cz - 5, 'minecraft:candle[candles=2,lit=false,waterlogged=false]')
    for (x, z) in ((5, 20), (8, 22), (20, 21), (22, 6), (6, 5)):
        for dx in range(0, 4):
            for dz in range(0, 3):
                if dx in (0, 3) or dz in (0, 2):
                    if b.rnd.random() < 0.7:
                        b.set(x + dx, 0, z + dz, m())
    b.set(7, 0, 6, 'minecraft:suspicious_gravel[dusted=0]')
    b.mark(7, 0, 6, loot='minecraft:archaeology/trail_ruins_common')
    b.set(21, 0, 22, 'minecraft:suspicious_gravel[dusted=0]')
    b.mark(21, 0, 22, loot='minecraft:archaeology/trail_ruins_rare')
    for i in range(5):
        decor.ivy(b, 3 + i * 5, 1, 5, -1, 'south')
    b.npc('gold_washer', 13, 0, S + 2, 'north')
    b.anchor('door', 13, 0, S + 2, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.kind = 'ruin'
    b.connect()
    return b


def georgian_house(seed=641):
    """A house of the tea hills: stone below, a wooden storey above with a long carved balcony
    on posts, a hipped roof of tin; the family's room and its long table, the beds above."""
    b = Build('georgian_house', seed)
    st = Style(wood='spruce', stone='cobblestone', cloth='red', bed='red')
    W, D, H = 9, 7, 4
    x1, z1 = W - 1, D - 1
    stone = b.mix(('minecraft:cobblestone', 2), ('minecraft:stone_bricks', 2), ('minecraft:andesite', 1))
    b.fill(0, -1, 0, x1, -1, z1, stone)
    b.walls(0, 0, x1, z1, 0, H - 1, stone)
    b.walls(0, 0, x1, z1, H, 2 * H - 1, 'minecraft:spruce_planks')
    for x, z in ((0, 0), (x1, 0), (0, z1), (x1, z1)):
        b.column(x, z, H, 2 * H - 1, 'minecraft:spruce_log[axis=y]')
    b.clear(1, 0, 1, x1 - 1, 2 * H - 2, z1 - 1)
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, 'minecraft:spruce_planks')
    b.fill(1, H - 1, 1, x1 - 1, H - 1, z1 - 1, 'minecraft:spruce_planks')
    b.fill(1, 2 * H - 1, 1, x1 - 1, 2 * H - 1, z1 - 1, 'minecraft:spruce_planks')
    b.door(4, 0, z1, 'south', 'minecraft:spruce_door')
    for x in (2, 6):
        b.window(x, 1, z1, 'south')
        b.window(x, H + 1, 0, 'north', height=2)
    b.door(4, H, z1, 'south', 'minecraft:spruce_door')
    for x in (2, 6):
        b.window(x, H + 1, z1, 'south', height=2)
    # The balcony along the whole front, on posts, its rail of carved trapdoors.
    for x in range(-1, W + 1):
        for z in (z1 + 1, z1 + 2):
            b.set(x, H - 1, z, 'minecraft:spruce_slab[type=top,waterlogged=false]')
        b.set(x, H, z1 + 2, 'minecraft:spruce_fence')
    for x in (-1, W):
        b.set(x, H, z1 + 1, 'minecraft:spruce_fence')
        b.column(x, z1 + 2, 0, H - 2, 'minecraft:spruce_fence')
    for x in (3, 5):
        b.column(x, z1 + 2, 0, H - 2, 'minecraft:spruce_fence')
    b.hip_roof(-1, -1, W, z1 + 2, 2 * H, 'minecraft:waxed_exposed_cut_copper_stairs', 'minecraft:waxed_exposed_cut_copper_slab', overhang=0, fill='minecraft:spruce_planks')
    b.ladder(x1 - 1, 1, 0, H - 1, 'south')
    decor.long_table(b, 2, 3, 6, 3, 0, st, chairs=True, cloth='white', things=['minecraft:candle[candles=3,lit=true,waterlogged=false]', 'minecraft:flower_pot'])
    b.set(1, 0, 1, 'minecraft:smoker[facing=south,lit=true]')
    decor.amphorae(b, [(2, 1), (3, 1)], 0)
    decor.ceiling_lamp(b, 4, H - 1, 3, st)
    b.bed(1, H, 1, 'north', 'red')
    b.bed(3, H, 1, 'north', 'red')
    b.chest(5, H, 1, 'south', loot='village/village_plains_house')
    decor.rug(b, 2, H + 0, 5, H + 0, H, 'red') if False else None
    decor.rug(b, 2, 3, 5, 4, H, 'red', 'white')
    decor.ceiling_lamp(b, 4, 2 * H - 1, 3, st)
    for x in range(-1, W + 1, 3):
        b.set(x, H + 1, z1 + 2, 'minecraft:potted_red_tulip') if b.get(x, H, z1 + 2) and 'fence' in b.get(x, H, z1 + 2) else None
    b.npc('tea_planter', 4, 0, 4, 'south')
    b.anchor('door', 4, 0, z1 + 3, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.attic = 2 * H
    b.connect()
    return b


def tea_rows(seed=642, rows=4, length=10):
    """Rows of tea bushes (round clipped shrubs) along the slope."""
    b = Build('tea_rows', seed)
    for r in range(rows):
        z = r * 2
        for x in range(length):
            b.set(x, -1, z, 'minecraft:grass_block')
            b.set(x, -1, z + 1, 'minecraft:coarse_dirt')
            b.set(x, 0, z, 'minecraft:azalea_leaves[distance=1,persistent=true,waterlogged=false]')
    b.kind = 'open'
    b.foundation = 'minecraft:dirt'
    return b


def marani(seed=643):
    """A marani, the wine cellar: a low stone hall whose floor holds the qvevri (great jars) sunk
    to their necks, a press of stone, barrels."""
    b = Build('marani', seed)
    W, D = 9, 7
    x1, z1 = W - 1, D - 1
    stone = b.mix(('minecraft:cobblestone', 2), ('minecraft:stone_bricks', 2), ('minecraft:mossy_cobblestone', 1))
    b.fill(0, -1, 0, x1, -1, z1, stone)
    b.walls(0, 0, x1, z1, 0, 3, stone)
    b.clear(1, 0, 1, x1 - 1, 6, z1 - 1)
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, 'minecraft:packed_mud')
    for (x, z) in ((2, 2), (4, 2), (6, 2), (2, 4), (6, 4)):
        b.set(x, -1, z, 'minecraft:decorated_pot[cracked=false,facing=north,waterlogged=false]')
        b.set(x, -2, z, 'minecraft:packed_mud')
    b.door(4, 0, z1, 'south', 'minecraft:spruce_door')
    b.set(1, 0, 1, 'minecraft:barrel[facing=up,open=false]')
    b.set(7, 0, 1, 'minecraft:barrel[facing=up,open=false]')
    b.set(4, 0, 4, 'minecraft:smooth_stone')
    b.gable_roof(0, 0, x1, z1, 4, 'x', 'minecraft:waxed_exposed_cut_copper_stairs', 'minecraft:waxed_exposed_cut_copper_slab', gable=stone, overhang=1)
    for x in range(1, x1):
        b.set(x, 3, 3, 'minecraft:stripped_spruce_log[axis=x]')
    b.set(4, 2, 3, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.npc('winemaker', 4, 0, 5, 'north')
    b.anchor('door', 4, 0, z1 + 1, 'south')
    b.kind = 'work'
    b.attic = 4
    b.connect()
    return b


def swallows_nest(seed=651):
    """The Swallow's Nest: a little castle of grey stone in the Gothic manner, a tower of
    pointed windows over a hall, turrets and battlements at its corners, a terrace wall at its
    front where the cliff falls to the sea."""
    b = Build('swallows_nest', seed)
    st = Style(wood='dark_oak', stone='stone_brick', cloth='red', bed='red')
    m = b.mix(('minecraft:stone_bricks', 3), ('minecraft:polished_andesite', 2), ('minecraft:andesite', 1))
    for x in range(-2, 15):
        for z in range(-2, 16):
            b.set(x, -1, z, 'minecraft:stone_bricks' if z > 9 else 'minecraft:grass_block')
    # The hall: 11 by 9, one storey; the tower over its south half, three more.
    b.walls(0, 0, 10, 8, 0, 4, m)
    b.clear(1, 0, 1, 9, 3, 7)
    b.fill(1, -1, 1, 9, -1, 7, 'minecraft:polished_andesite')
    b.fill(0, 4, 0, 10, 4, 8, 'minecraft:stone_bricks')
    for x in range(0, 11):
        for z in range(0, 9):
            if (x in (0, 10) or z in (0, 8)) and (x + z) % 2 == 0:
                b.set(x, 5, z, m())
    tx0, tz0, tx1, tz1 = 2, 4, 8, 8
    for y in range(5, 15):
        b.walls(tx0, tz0, tx1, tz1, y, y, m)
    b.clear(tx0 + 1, 4, tz0 + 1, tx1 - 1, 13, tz1 - 1)
    for y in (8, 12):
        b.fill(tx0 + 1, y - 1, tz0 + 1, tx1 - 1, y - 1, tz1 - 1, 'minecraft:dark_oak_planks')
    b.fill(tx0, 15, tz0, tx1, 15, tz1, 'minecraft:stone_bricks')
    for (x, z) in ((tx0, tz0), (tx1, tz0), (tx0, tz1), (tx1, tz1)):
        b.cylinder(x, z, 1.0, 13, 17, m)
        b.cone_roof(x, z, 1.4, 18, 'minecraft:deepslate_tile_stairs', 'minecraft:deepslate_tile_slab')
    for x in range(tx0, tx1 + 1):
        for z in range(tz0, tz1 + 1):
            if (x in (tx0, tx1) or z in (tz0, tz1)) and (x + z) % 2 == 0:
                b.set(x, 16, z, m())
    # Pointed windows: two-high panes under a peak of stairs.
    for (y0,) in ((1,), (5,), (9,)):
        for (x, z, f) in ((5, tz1, 'south'), (tx0, 6, 'west'), (tx1, 6, 'east')):
            for y in (y0, y0 + 1):
                b.set(x, y, z, 'minecraft:glass_pane')
    for x in (2, 8):
        for y in (1, 2):
            b.set(x, y, 0, 'minecraft:glass_pane')
    b.door(5, 0, 8, 'south', 'minecraft:dark_oak_door')
    # The stair up the tower: a ladder in its corner through its floors to the roof.
    b.ladder(tx0 + 1, tz0 + 1, 4, 14, 'south')
    b.set(tx0 + 1, 15, tz0 + 1, 'minecraft:dark_oak_trapdoor[facing=north,half=top,open=false,powered=false,waterlogged=false]')
    b.set(tx0 + 1, 4, tz0 + 1, 'minecraft:ladder[facing=south,waterlogged=false]')
    b.ladder(tx0 + 1, tz0 + 1, 0, 3, 'south') if False else None
    for y in range(0, 4):
        b.set(tx0 + 1, y, tz0 + 1, 'minecraft:ladder[facing=south,waterlogged=false]')
        b.set(tx0 + 1, y, tz0, 'minecraft:stone_bricks')
    # Inside: the hall's table and fire, the tower rooms.
    decor.long_table(b, 2, 2, 7, 2, 0, st, chairs=True, cloth='red', things=['minecraft:candle[candles=3,lit=true,waterlogged=false]'])
    decor.fireplace(b, 9, 0, 4, 'west', st, 16, wide=True) if False else None
    b.set(9, 0, 1, 'minecraft:barrel[facing=up,open=false]')
    decor.ceiling_lamp(b, 5, 4, 3, st)
    decor.ceiling_lamp(b, 8, 4, 5, st)
    b.bed(tx0 + 4, 8, tz0 + 1, 'north', 'red')
    b.chest(tx1 - 1, 8, tz1 - 1, 'west', loot='woodland_mansion')
    decor.bookcase(b, tx0 + 3, 4, tz1 - 1, 'north', length=2, height=2)
    b.set(5, 6, 6, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.set(5, 10, 6, 'minecraft:lantern[hanging=true,waterlogged=false]')
    # The terrace at its front, its wall over the drop.
    for x in range(-2, 13):
        b.set(x, 0, 14, 'minecraft:stone_brick_wall')
    decor.bench(b, 2, 0, 12, 'south', st, length=3, stone=True)
    b.npc('winemaker', 5, 0, 11, 'south')
    b.anchor('door', 5, 0, 9, 'south')
    b.foundation = 'minecraft:stone_bricks'
    b.attic = 16
    b.connect()
    return b


def cave_monastery(seed=661):
    """A cave monastery cut into a cliff: a face of rock with its cells' windows and doors, a
    gallery of stone along it, the chapel deep inside with its icons and candles, the cells, a
    bell hung in a frame outside; stairs cut in the rock. Its back into the hill."""
    b = Build('cave_monastery', seed)
    st = Style(wood='dark_oak', stone='stone_brick', cloth='red')
    rock = b.mix(('minecraft:calcite', 2), ('minecraft:diorite', 2), ('minecraft:stone', 2), ('minecraft:andesite', 1))
    # The cliff face: rock 9 high, 22 wide, cut 9 deep at the bottom, the cells behind.
    for x in range(-2, 22):
        for z in range(-14, 1):
            for y in range(-1, 9):
                b.set(x, y, z, rock())
    # The chapel: a hall carved deep in.
    for x in range(6, 14):
        for z in range(-12, -4):
            for y in range(0, 5):
                b.set(x, y, z, 'minecraft:air')
            b.set(x, -1, z, 'minecraft:polished_diorite')
    for z in range(-4, 1):
        for x in (9, 10):
            for y in (0, 1, 2):
                b.set(x, y, z, 'minecraft:air')
            b.set(x, -1, z, 'minecraft:polished_diorite')
    b.door(9, 0, 0, 'south', 'minecraft:dark_oak_door', double=True)
    b.set(10, 0, -12, 'minecraft:chiseled_stone_bricks') if False else None
    b.set(9, 0, -12, 'minecraft:gold_block') if False else None
    b.set(10, 0, -11, 'minecraft:chiseled_stone_bricks')
    b.set(10, 1, -11, 'minecraft:candle[candles=3,lit=true,waterlogged=false]')
    b.set(9, 0, -11, 'minecraft:chiseled_stone_bricks')
    b.set(9, 1, -11, 'minecraft:candle[candles=3,lit=true,waterlogged=false]')
    for x in range(7, 13):
        decor.banner(b, x, 2, -12 + 0, 'south', 'yellow' if x % 2 else 'red', [('brown', 'circle'), ('yellow', 'border')]) if False else None
    for (x, z) in ((7, -6), (12, -6), (7, -10), (12, -10)):
        b.set(x, 4, z, 'minecraft:lantern[hanging=true,waterlogged=false]')
    for z in range(-9, -5, 2):
        for x in (7, 8, 11, 12):
            decor.chair(b, x, 0, z, 'north', st)
    # The cells either side, each a room with a window and a bed, off the gallery.
    for cx in (1, 15):
        for x in range(cx, cx + 4):
            for z in range(-5, -1):
                for y in range(0, 3):
                    b.set(x, y, z, 'minecraft:air')
                b.set(x, -1, z, 'minecraft:polished_diorite')
        b.door(cx + 1, 0, -1, 'south', 'minecraft:dark_oak_door')
        b.set(cx + 1, 0, 0, 'minecraft:air')
        b.set(cx + 1, 1, 0, 'minecraft:air')
        b.set(cx + 3, 1, -1, 'minecraft:glass_pane')
        b.set(cx + 3, 1, 0, 'minecraft:air')
        b.bed(cx, 0, -5, 'north', 'red') if False else b.bed(cx, 0, -4, 'north', 'brown')
        b.set(cx + 3, 0, -5, 'minecraft:lectern[facing=west,has_book=true,powered=false]')
        b.mark(cx + 3, 0, -5, book=True)
        b.set(cx + 2, 2, -3, 'minecraft:lantern[hanging=true,waterlogged=false]')
    # The gallery along the face, its rail, the bell frame, stairs cut up to an upper cell.
    for x in range(-2, 22):
        b.set(x, -1, 1, 'minecraft:stone_bricks')
        b.set(x, -1, 2, 'minecraft:stone_bricks')
        b.set(x, 0, 3, 'minecraft:stone_brick_wall') if x % 6 else None
    for x in (17, 19):
        b.column(x, 2, 0, 3, 'minecraft:dark_oak_log[axis=y]')
    b.fill(17, 4, 2, 19, 4, 2, 'minecraft:dark_oak_log[axis=x]')
    b.set(18, 3, 2, 'minecraft:bell[attachment=ceiling,facing=south,powered=false]')
    b.set(4, 2, 1, 'minecraft:lantern[hanging=false,waterlogged=false]') if False else None
    b.set(5, 1, 1, 'minecraft:lantern[hanging=false,waterlogged=false]')
    b.set(5, 0, 1, 'minecraft:stone_brick_wall')
    b.set(14, 1, 1, 'minecraft:lantern[hanging=false,waterlogged=false]')
    b.set(14, 0, 1, 'minecraft:stone_brick_wall')
    b.npc('monk', 10, 0, -8, 'north')
    b.pads = [(-2, 1, 21, 3)]
    # Its rock is the hill's: the ground over it stands a block over the rock's top.
    b.hill_over(-2, -14, 21, 0, 10)
    b.anchor('door', 9, 0, 3, 'south')
    b.foundation = 'minecraft:stone_bricks'
    b.auto_air = False
    b.connect()
    return b


# --- Las Marismas: El Rocio -----------------------------------------------------------------
ROCIO = 'minecraft:white_concrete'


def rocio_house(seed=671, w=9, d=7, name='rocio_house', colour=None):
    """A house of El Rocio: white walls bordered in ochre, a roof of red tiles, a porch on wooden
    posts along its front with its hitching rail for the horses, a lantern; inside the family's
    room and its fireplace, the bedroom behind."""
    b = Build(name, seed)
    st = Style(wood='spruce', stone='stone_brick', cloth='red', bed='red')
    x1, z1 = w - 1, d - 1
    trim = colour or b.rnd.choice(['minecraft:yellow_terracotta', 'minecraft:yellow_terracotta', 'minecraft:light_blue_terracotta', 'minecraft:green_terracotta'])
    b.fill(0, -1, 0, x1, -1, z1, 'minecraft:smooth_sandstone')
    b.walls(0, 0, x1, z1, 0, 3, ROCIO)
    b.walls(0, 0, x1, z1, 0, 0, trim)
    for x, z in ((0, 0), (x1, 0), (0, z1), (x1, z1)):
        b.column(x, z, 0, 3, trim)
    b.clear(1, 0, 1, x1 - 1, 6, z1 - 1)
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, 'minecraft:terracotta')
    for x in range(1, x1):
        for z in range(1, z1):
            b.set(x, 3, z, 'minecraft:spruce_planks' if x % 3 else 'minecraft:stripped_spruce_log[axis=z]')
    b.door(w // 2, 0, z1, 'south', 'minecraft:spruce_door')
    for x in (2, w - 3):
        b.window(x, 1, z1, 'south', shutters='minecraft:spruce_trapdoor', height=2)
    b.window(w // 2, 1, 0, 'north', shutters='minecraft:spruce_trapdoor')
    # The porch: posts, a tiled lean-to, the hitching rail.
    for x in range(0, w):
        for z in (z1 + 1, z1 + 2):
            b.set(x, -1, z, 'minecraft:smooth_sandstone')
    for x in (0, w // 2 - 2, w // 2 + 2, x1):
        b.column(x, z1 + 2, 0, 2, 'minecraft:spruce_fence')
    for x in range(-1, w + 1):
        b.set(x, 3, z1 + 1, 'minecraft:resin_brick_slab[type=bottom,waterlogged=false]')
        b.set(x, 3, z1 + 2, 'minecraft:resin_brick_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
    for x in range(1, x1):
        if abs(x - w // 2) > 1:
            b.set(x, 0, z1 + 3, 'minecraft:spruce_fence')
    b.set(w // 2 + 1, 2, z1 + 1, 'minecraft:lantern[hanging=true,waterlogged=false]')
    decor.potted(b, 1, 0, z1 + 1, ['minecraft:potted_red_tulip', 'minecraft:potted_flowering_azalea_bush'])
    decor.potted(b, x1 - 1, 0, z1 + 1, ['minecraft:potted_red_tulip', 'minecraft:potted_flowering_azalea_bush'])
    low_roof(b, 0, 0, x1, z1, 4, 'x', ROCIO, overhang=1)
    for y in range(4, 8):
        b.set(1, y, 1, 'minecraft:bricks')
    # Inside.
    b.set(1, 0, 1, 'minecraft:campfire[facing=south,lit=true,signal_fire=false,waterlogged=false]')
    b.set(1, 1, 1, 'minecraft:air')
    b.set(1, 2, 1, 'minecraft:bricks')
    b.set(2, 0, 1, 'minecraft:bricks')
    decor.table(b, 4, 0, 3, st, cloth='red')
    decor.chair(b, 3, 0, 3, 'east', st)
    decor.chair(b, 5, 0, 3, 'west', st)
    b.bed(x1 - 1, 0, 1, 'north', 'red')
    b.chest(x1 - 2, 0, 1, 'south', loot='village/village_plains_house')
    decor.rug(b, 3, 4, 5, 4, 0, 'yellow')
    decor.ceiling_lamp(b, 3, 3, 3, st)
    b.anchor('door', w // 2, 0, z1 + 4, 'south')
    b.foundation = 'minecraft:smooth_sandstone'
    b.attic = 4
    b.connect()
    return b


def ermita(seed=681):
    """The Ermita del Rocio: a great white church, its tall façade crowned in curves with a bell
    gable, its nave under red tiles, the altar of the Virgin bright with candles and flowers."""
    from medi_big import church
    from medi import Scheme
    sc = Scheme('rocio', [('minecraft:white_concrete', 4), ('minecraft:calcite', 2)], 'minecraft:yellow_terracotta', 'minecraft:spruce_trapdoor',
                'minecraft:spruce_door', 'spruce', 'red', 'red')
    b = church(seed, sc)
    b.name = 'ermita'
    return b


def bird_hide(seed=691):
    """A bird hide on the marsh's edge: a hut of boards on stilts, its viewing slits under
    flaps, benches inside, a boardwalk out to it, a sign of the birds."""
    b = Build('bird_hide', seed)
    st = Style(wood='spruce')
    F = 1
    for x in range(0, 7):
        for z in range(0, 5):
            b.set(x, F - 1, z, 'minecraft:spruce_planks')
    for (x, z) in ((0, 0), (6, 0), (0, 4), (6, 4)):
        b.piles[(x, z)] = 'minecraft:spruce_log[axis=y]'
    b.walls(0, 0, 6, 4, F, F + 2, 'minecraft:spruce_planks')
    b.clear(1, F, 1, 5, F + 3, 3)
    for x in range(1, 6):
        b.set(x, F + 1, 0, 'minecraft:spruce_trapdoor[facing=north,half=top,open=true,powered=false,waterlogged=false]') if False else None
        b.set(x, F + 1, 0, 'minecraft:air')
        b.set(x, F + 2, -1, 'minecraft:spruce_trapdoor[facing=north,half=top,open=false,powered=false,waterlogged=false]')
    decor.bench(b, 1, F, 1, 'north', st, length=5)
    b.shed_roof(0, 0, 6, 4, F + 3, 'minecraft:spruce_stairs', 'minecraft:spruce_slab', facing='north', overhang=1)
    b.door(3, F, 4, 'south', 'minecraft:spruce_door')
    for z in range(5, 13):
        for x in (2, 3, 4):
            b.set(x, F - 1, z, 'minecraft:spruce_planks')
        if z % 3 == 0:
            b.piles[(1, z)] = 'minecraft:spruce_log[axis=y]'
            b.set(1, F - 1, z, 'minecraft:spruce_log[axis=y]')
            b.set(1, F, z, 'minecraft:spruce_fence')
    b.set(5, F - 1, 11, 'minecraft:spruce_fence')
    b.sign(5, F, 11, ['Spoonbill', 'Flamingo', 'Purple heron', 'Glossy ibis'], rotation=0, wall=False)
    b.set(3, F + 2, 2, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.set(3, F + 3, 2, 'minecraft:spruce_planks') if b.is_air(3, F + 3, 2) else None
    b.npc('ranger', 3, F, 7, 'north')
    b.anchor('door', 3, 0, 13, 'south')
    b.foundation = None
    b.kind = 'open'
    b.connect()
    return b


# --- the Arctic: a whaling station -----------------------------------------------------------
def whaling_station(seed=701):
    """An abandoned whaling station: its slipway of stone down into the sea, the flensing plate,
    great tanks gone green with rust, the boiler house roofless, bunkhouses of black boards, a
    whale's bones on the shingle, broken boats."""
    b = Build('whaling_station', seed)
    st = Style(wood='dark_oak', stone='cobblestone', cloth='gray', bed='gray')
    for x in range(-2, 32):
        for z in range(-4, 26):
            b.set(x, -1, z, b.mix(('minecraft:gravel', 3), ('minecraft:cobblestone', 1), ('minecraft:snow_block', 1))())
    # The slipway: a ramp of stone down to the sea to the south.
    for z in range(16, 26):
        for x in (12, 13, 14, 15):
            b.set(x, -1 - (z - 16) // 3, z, 'minecraft:stone_bricks')
    for x in range(10, 18):
        for z in range(10, 16):
            b.set(x, -1, z, 'minecraft:smooth_stone')
    # The tanks.
    for (tx, tz) in ((3, 3), (3, 10), (24, 4)):
        b.cylinder(tx, tz, 2.5, 0, 6, 'minecraft:waxed_oxidized_copper', hollow=True)
        b.cylinder(tx, tz, 2.5, 7, 7, 'minecraft:waxed_weathered_cut_copper_slab[type=bottom,waterlogged=false]')
        for (x, z) in b.disc_cells(tx, tz, 1.2):
            for y in range(0, 7):
                b.set(x, y, z, 'minecraft:air') if b.get(x, y, z) is None else None
    # The boiler house: roofless walls of brick, its stack.
    b.walls(19, 12, 27, 19, 0, 4, b.mix(('minecraft:bricks', 3), ('minecraft:cracked_stone_bricks', 1)))
    for (x, z) in ((19, 15), (27, 16), (23, 19)):
        b.column(x, z, 0, 2, 'minecraft:air')
    b.cylinder(25, 14, 1.0, 0, 12, 'minecraft:bricks', hollow=True)
    b.set(22, 0, 15, 'minecraft:blast_furnace[facing=south,lit=false]')
    b.set(23, 0, 15, 'minecraft:iron_block')
    # Bunkhouses of black boards.
    for (hx, hz) in ((8, -3), (16, -3)):
        h = parts.log_cabin(seed + hx, 7, 5, wood='dark_oak', roof='tin_green', porch=False, chimney=False, name='whalers_bunkhouse', bed='gray', cloth='gray', stripes=False)
        b.place(h, hx, 0, hz)
    # The whale's bones: a spine and ribs of bone blocks on the shingle.
    for x in range(2, 16):
        b.set(x, 0, 20, 'minecraft:bone_block[axis=x]')
        if x % 2 == 0 and 4 <= x <= 12:
            for dz, dy in ((-1, 1), (-2, 1), (1, 1), (2, 1), (-2, 2), (2, 2)):
                b.set(x, dy - 1 if dy == 1 else dy - 1, 20 + dz, 'minecraft:bone_block[axis=y]')
    for (x, z) in ((0, 20), (1, 19), (1, 21)):
        b.set(x, 0, z, 'minecraft:bone_block[axis=y]')
    b.set(0, 1, 20, 'minecraft:bone_block[axis=y]')
    decor.boat_hull(b, 20, 0, 21, 'east', Style(wood='dark_oak'), length=6, colour='gray', cargo=False)
    b.chest(17, 0, 11, 'west', loot='shipwreck_supply')
    b.npc('trapper', 12, 0, 8, 'south')
    b.anchor('door', 14, 0, 9, 'north')
    b.foundation = 'minecraft:cobblestone'
    b.kind = 'ruin'
    b.dark_ok = True
    b.connect()
    return b


# --- the Apurimac: Inca ruins ---------------------------------------------------------------
INCA = ('minecraft:stone_bricks', 'minecraft:andesite', 'minecraft:polished_andesite', 'minecraft:cobblestone', 'minecraft:tuff_bricks')


def inca_ruins(seed=711):
    """Inca ruins on a mountainside (after Choquequirao): terraces (andenes) stepping down in
    curves of fitted stone, a stair running down them; on the top terrace the roofless halls of
    fine masonry, their doorways narrowing to their lintels, niches in their walls; a sun temple
    platform; llamas grazing; finds in the soil for those who dig. Its back into the slope."""
    b = Build('inca_ruins', seed)
    m = b.mix(*[(s, w) for s, w in zip(INCA, (3, 2, 2, 1, 1))])
    W = 30
    levels = [(0, 0), (3, -6), (6, -12), (9, -18)]

    def front(li, x):
        # Each terrace's front wall, curving back into the slope at its ends.
        bend = (2, 1)
        k = min(x, W - 1 - x)
        return levels[li][1] - (bend[k] if k < len(bend) else 0)
    # The terraces: each a walk of earth (left to the land, as the generator levels it) held by
    # its wall of fitted stone, the next terrace's wall at its back; the top one's back wall holds
    # the mountainside behind it.
    top_back = levels[-1][1] - 7
    for li, (y0, z0) in enumerate(levels):
        for x in range(0, W):
            zf = front(li, x)
            zb = front(li + 1, x) if li + 1 < len(levels) else top_back
            for z in range(zb + 1, zf + 1):
                for y in range(-1, y0):
                    b.set(x, y, z, m() if z == zf else 'minecraft:dirt')
                b.set(x, y0 - 1, z, 'minecraft:grass_block' if z < zf else m())
            # The front wall stands a block proud as a parapet.
            if li > 0:
                b.set(x, y0, zf, m())
    ty = levels[-1][0]
    for x in range(0, W):
        for y in range(-1, ty + 3):
            b.set(x, y, top_back, m())
    # The stair down the terraces at their middle.
    for li in range(len(levels) - 1):
        y0, z0 = levels[li]
        b.stairs(14, y0, z0 - 1, 'north', 3, 'minecraft:stone_brick_stairs', width=2, side='east', support='minecraft:stone_bricks')
        ny, nz = levels[li + 1]
        for x in (14, 15):
            b.set(x, ny, nz, 'minecraft:air')
    # The halls on the top terrace: roofless, trapezoidal doors, niches.
    ty, tz = levels[-1]
    for (hx0, hx1) in ((2, 10), (19, 27)):
        z0, z1 = tz - 6, tz - 1
        for x in range(hx0, hx1 + 1):
            for z in range(z0, z1 + 1):
                if x in (hx0, hx1) or z in (z0, z1):
                    h = 4 - (1 if b.rnd.random() < 0.35 else 0)
                    b.column(x, z, ty, ty + h - 1, m)
        dx = (hx0 + hx1) // 2
        b.set(dx, ty, z1, 'minecraft:air')
        b.set(dx, ty + 1, z1, 'minecraft:air')
        b.set(dx, ty + 2, z1, 'minecraft:polished_andesite_slab[type=top,waterlogged=false]')
        for x in range(hx0 + 2, hx1 - 1, 2):
            b.set(x, ty + 1, z0, 'minecraft:air')
        b.set(hx0 + 2, ty - 1, z0 + 2, 'minecraft:suspicious_gravel[dusted=0]')
        b.mark(hx0 + 2, ty - 1, z0 + 2, loot='minecraft:archaeology/trail_ruins_rare' if hx0 > 10 else 'minecraft:archaeology/trail_ruins_common')
        b.set(hx1 - 2, ty, z0 + 1, 'minecraft:decorated_pot[cracked=true,facing=south,waterlogged=false]')
    # The sun temple: a platform of fine stone, a carved stone (intihuatana) on it.
    for x in range(12, 18):
        for z in range(tz - 6, tz - 2):
            b.set(x, ty, z, 'minecraft:polished_andesite')
    b.set(14, ty + 1, tz - 4, 'minecraft:chiseled_stone_bricks')
    b.set(15, ty + 1, tz - 4, 'minecraft:polished_andesite_stairs[facing=west,half=bottom,shape=straight,waterlogged=false]')
    b.set(14, ty + 2, tz - 4, 'minecraft:stone_brick_wall')
    for (x, z, li) in ((5, -3, 0), (22, -9, 1), (8, -15, 2)):
        y0 = levels[li][0]
        b.entities.append((x, y0, z, 'minecraft:llama', {'PersistenceRequired': '1b'}))
    b.set(25, 2, -3, 'minecraft:suspicious_gravel[dusted=0]') if False else None
    b.set(25, -1, -3, 'minecraft:suspicious_gravel[dusted=0]')
    b.mark(25, -1, -3, loot='minecraft:archaeology/trail_ruins_common')
    b.npc('archaeologist', 14, ty, tz - 1, 'south')
    b.npc('bridge_master', 16, 0, 1, 'south')
    b.pads = [(0, 1, W - 1, 3)]
    # (No hill raised round it: its walks are the land's own, levelled, and it is set only where
    # the mountainside rises behind it of itself.)
    for x in range(0, W):
        for z in range(1, 4):
            b.set(x, -1, z, 'minecraft:grass_block')
    b.anchor('door', 14, 0, 4, 'south')
    b.foundation = 'minecraft:stone_bricks'
    b.kind = 'ruin'
    b.auto_air = False
    b.connect()
    return b


# --- the Apurimac: the grass rope bridge -----------------------------------------------------

def qeswachaka(seed=721, span=20):
    """The Q'eswachaka, the last Inca rope bridge, woven anew of grass every year: over a gorge
    from a stone abutment on either side, its floor of woven rope sagging between them, the
    hand ropes on either side joined to the floor by a net of cords. A pile of new rope and the
    bridge master's post at its north end.

    The bridge runs along z: the north abutment at z 0..4, the floor over the gorge from z 5 for
    `span` blocks, the south abutment after it. y 0 is the abutments' ground (the first air);
    the floor sags below it in half blocks (a slab a step, so it is walked without jumping)."""
    b = Build('qeswachaka' if span == 20 else f'qeswachaka_{span}', seed)
    L = span + 10
    z_s0, z_s1 = 5, 5 + span - 1
    stone = b.mix(('minecraft:stone_bricks', 3), ('minecraft:cobblestone', 2), ('minecraft:mossy_cobblestone', 1), ('minecraft:andesite', 1))
    deck = 'minecraft:bamboo_mosaic_slab'
    rail = 'minecraft:bamboo_fence'
    # The abutments: platforms of fitted stone, their ground levelled; the ropes' anchor posts.
    for (z0, z1) in ((0, 4), (L - 5, L - 1)):
        for z in range(z0, z1 + 1):
            for x in range(-3, 4):
                b.set(x, -1, z, stone())
                b.set(x, -2, z, stone())
        zz = z0 + 1 if z0 == 0 else z1 - 1
        for x in (-2, 2):
            b.set(x, 0, zz, 'minecraft:stone_bricks')
            b.set(x, 1, zz, 'minecraft:stone_brick_wall')
        # The floor's foot on the abutment.
        for z in range(z0, z1 + 1):
            b.set(0, -1, z, 'minecraft:hay_block[axis=z]')
    # The floor: its surface s(z) sagging from 0 at the abutments by a parabola.
    sag = max(2.0, span / 7.0)
    mid = (z_s0 + z_s1) / 2.0
    half = (z_s1 - z_s0) / 2.0 + 1.0
    for z in range(z_s0, z_s1 + 1):
        u = (z - mid) / half
        s = -sag * (1.0 - u * u)
        s2 = round(2 * s)
        if s2 % 2:
            # A bottom slab: the floor half a block over its cell's foot.
            y = (s2 - 1) // 2
            kind = 'bottom'
        else:
            y = s2 // 2 - 1
            kind = 'top'
        b.set(0, y, z, with_props(deck, type=kind, waterlogged='false'))
        # The ropes under the floor's edges.
        for x in (-1, 1):
            b.set(x, y, z, with_props(deck, type=kind, waterlogged='false'))
        # The side nets and hand ropes, to a person's waist, over the floor's edges.
        for x in (-1, 1):
            b.set(x, y + 1, z, rail)
    # Rails along the abutments to the anchor posts.
    for (z0, z1) in ((0, 4), (L - 5, L - 1)):
        near = (z1 - 1, z1) if z0 == 0 else (z0, z0 + 1)
        for z in near:
            for x in (-1, 1):
                b.set(x, 0, z, rail)
    # New rope: bundles of grass at the north end, the bridge master's post.
    for (x, z) in ((-3, 1), (-3, 2), (3, 1)):
        b.set(x, 0, z, 'minecraft:hay_block[axis=x]')
    b.set(-3, 1, 1, 'minecraft:hay_block[axis=z]')
    b.npc('bridge_master', 1, 0, 2, 'south')
    b.anchor('north_end', 0, 0, 1, 'south')
    b.anchor('south_end', 0, 0, L - 2, 'north')
    b.pads = [(-3, 0, 3, 4), (-3, L - 5, 3, L - 1)]
    b.entries = [(0, 0, 0), (0, 0, L - 1)]
    b.foundation = None
    b.kind = 'open'
    b.dark_ok = True
    b.connect()
    return b


# --- Apuseni: the Scarisoara ice cave and its keeper ------------------------------------------

def ice_cave(seed=625):
    """The Scarisoara ice cave: a great shaft in the karst, fenced round its rim, wooden stairs
    going down its walls in three flights to the Great Hall below, where a block of ice thousands
    of years old fills the floor, columns of ice rising from it and icicles over it, a walk of
    planks along it lit by lamps; the keeper's cabin by the shaft, where the lamps are kept."""
    b = Build('ice_cave', seed)
    rock = b.mix(('minecraft:stone', 5), ('minecraft:andesite', 2), ('minecraft:tuff', 1), ('minecraft:cobblestone', 1))
    mossy = b.mix(('minecraft:mossy_cobblestone', 2), ('minecraft:stone', 2), ('minecraft:moss_block', 1))
    R, BOTTOM = 5, -21
    # The shaft: 11 by 11 inside, walls of rock round it (mossy near the top), open to the sky.
    for y in range(BOTTOM - 1, 0):
        for x in range(-R - 1, R + 2):
            for z in range(-R - 1, R + 2):
                if abs(x) == R + 1 or abs(z) == R + 1:
                    b.set(x, y, z, mossy() if y > -5 else rock())
                else:
                    b.set(x, y, z, 'minecraft:air')
    for x in range(-R, R + 1):
        for z in range(-R, R + 1):
            for y in range(0, 4):
                b.set(x, y, z, 'minecraft:air')
    # The stairs: three flights down the north, west and south walls, landings at the corners.
    plank = 'minecraft:spruce_planks'
    st = 'minecraft:spruce_stairs'
    # The top landing (north-east corner) at the ground: the way in from the rim.
    for x in (R - 1, R):
        for z in (-R, -R + 1):
            b.set(x, -1, z, plank)
    b.stairs(-3, -7, -R, 'east', 7, st, width=2, side='south', headroom=3)
    for x in (-R, -R + 1):
        for z in (-R, -R + 1):
            b.set(x, -8, z, plank)
    b.stairs(-R, -14, 3, 'north', 7, st, width=2, side='east', headroom=3)
    for x in (-R, -R + 1):
        for z in (R - 1, R):
            b.set(x, -15, z, plank)
    b.stairs(3, -21, R, 'west', 7, st, width=2, side='north', headroom=3)
    # Hand rails on the open side of every flight and landing.
    for i in range(7):
        b.set(-3 + i, -7 + i + 1, -R + 2, 'minecraft:spruce_fence')
        b.set(-R + 2, -14 + i + 1, 3 - i, 'minecraft:spruce_fence')
        b.set(3 - i, -21 + i + 1, R - 2, 'minecraft:spruce_fence')
    for (x, y, z) in ((R - 2, 0, -R + 2), (R - 1, 0, -R + 2), (R, 0, -R + 2), (-R + 2, -7, -R + 2), (-R + 2, -14, R - 2)):
        b.set(x, y, z, 'minecraft:spruce_fence')
    # Lamps at the landings.
    b.set(-R, -7, -R, 'minecraft:spruce_fence')
    b.set(-R, -6, -R, 'minecraft:lantern[hanging=false,waterlogged=false]')
    b.set(-R, -14, R, 'minecraft:spruce_fence')
    b.set(-R, -13, R, 'minecraft:lantern[hanging=false,waterlogged=false]')
    b.set(R, 0, -R, 'minecraft:spruce_fence')
    b.set(R, 1, -R, 'minecraft:lantern[hanging=false,waterlogged=false]')
    # The Great Hall: south of the shaft, a dome of rock over a floor of ice.
    hx, hz0, hz1, H = 10, R + 1, 34, 10
    cz = (hz0 + hz1) / 2.0
    hr = (hz1 - hz0) / 2.0 + 0.5
    for x in range(-hx - 2, hx + 3):
        for z in range(hz0 - 1, hz1 + 3):
            u = (x / (hx + 0.5)) ** 2 + ((z - cz) / hr) ** 2
            inside = u < 1.0 or (abs(x) <= R and z <= hz0 + 2)
            if not inside:
                # Its shell of rock, where it borders the hall.
                if u < 1.3:
                    for y in range(BOTTOM - 3, BOTTOM + H + 3):
                        if b.get(x, y, z) is None:
                            b.set(x, y, z, rock())
                continue
            h = int(round(H * max(0.4, (1.0 - min(u, 1.0)) ** 0.5)))
            for y in range(BOTTOM, BOTTOM + h + 1):
                b.set(x, y, z, 'minecraft:air')
            b.set(x, BOTTOM + h + 1, z, rock())
            b.set(x, BOTTOM + h + 2, z, rock())
            # The ice block, two deep over the rock.
            b.set(x, BOTTOM - 1, z, b.mix(('minecraft:packed_ice', 5), ('minecraft:ice', 2), ('minecraft:blue_ice', 1))())
            b.set(x, BOTTOM - 2, z, 'minecraft:packed_ice')
            b.set(x, BOTTOM - 3, z, rock())
            # Icicles from the roof.
            if h >= 6 and b.rnd.random() < 0.05:
                for k in range(b.rnd.randint(1, 3)):
                    b.set(x, BOTTOM + h - k, z, 'minecraft:ice')
    # The opening from the shaft's south side into the hall.
    for x in range(-R, R + 1):
        for y in range(BOTTOM, BOTTOM + 7):
            b.set(x, y, R + 1, 'minecraft:air')
        b.set(x, BOTTOM - 1, R + 1, 'minecraft:packed_ice')
    # The shaft's floor: ice too.
    for x in range(-R, R + 1):
        for z in range(-R, R + 1):
            if b.get(x, BOTTOM - 1, z) in (None, 'minecraft:air'):
                b.set(x, BOTTOM - 1, z, 'minecraft:packed_ice')
    # Columns and stalagmites of ice.
    for _ in range(16):
        x, z = b.rnd.randint(-hx + 2, hx - 2), b.rnd.randint(hz0 + 4, hz1 - 3)
        if abs(x) <= 2:
            continue
        top = BOTTOM + b.rnd.randint(1, 5)
        for y in range(BOTTOM, top + 1):
            if b.get(x, y, z) == 'minecraft:air':
                b.set(x, y, z, 'minecraft:ice' if y < top else 'minecraft:packed_ice')
    # The walk: planks down the hall's middle, lamps on posts beside it.
    for z in range(R + 1, hz1 - 3):
        for x in (-1, 0, 1):
            b.set(x, BOTTOM - 1, z, plank)
            b.set(x, BOTTOM, z, 'minecraft:air')
        if z % 5 == 0:
            for x in (-2, 2):
                b.set(x, BOTTOM, z, 'minecraft:spruce_fence')
                b.set(x, BOTTOM + 1, z, 'minecraft:lantern[hanging=false,waterlogged=false]')
    b.anchor('ice_hall', 0, BOTTOM, hz1 - 6, 'north')
    # The rim: a fence round the shaft, its gate at the stairs' top.
    for x in range(-R - 2, R + 3):
        for z in range(-R - 2, R + 3):
            if max(abs(x), abs(z)) == R + 2:
                b.set(x, -1, z, 'minecraft:grass_block')
                b.set(x, 0, z, 'minecraft:spruce_fence')
            elif max(abs(x), abs(z)) == R + 1:
                b.set(x, -1, z, mossy())
    for z in (-R, -R + 1):
        b.set(R + 2, 0, z, 'minecraft:spruce_fence_gate[facing=east,in_wall=false,open=false,powered=false]')
    b.sign(R + 3, 0, -R - 1, ['', 'Ghetarul de la', 'Scarisoara', ''], wall=False, rotation=12)
    # The keeper's cabin east of the shaft, its door to the path.
    hut = parts.log_cabin(seed, 7, 5, wood='spruce', roof='shingle', porch=False, chimney=True, name='ice_cave_hut', bed='white', cloth='white')
    ox, oz = R + 6, -R - 6
    b.place(hut, ox, 0, oz)
    b.doors = [(x + ox, y, z + oz, f) for (x, y, z, f) in hut.doors]
    for k, v in hut.anchors.items():
        b.anchors[k] = [(a[0] + ox, a[1], a[2] + oz) + tuple(a[3:]) for a in v]
    for z in range(-R - 1, -R + 2):
        for x in range(R + 3, R + 11):
            b.set(x, -1, z, 'minecraft:coarse_dirt' if b.rnd.random() < 0.6 else 'minecraft:dirt_path')
    # Lamps for the cave by the door.
    b.set(R + 12, 0, -R + 1, 'minecraft:barrel[facing=up,open=false]')
    b.set(R + 12, 1, -R + 1, 'minecraft:lantern[hanging=false,waterlogged=false]')
    b.npc('cave_keeper', R + 10, 0, -R + 1, 'west')
    # The hall kept under the hill.
    b.hill_over(-hx - 2, R + 3, hx + 2, hz1 + 2, -6)
    b.foundation = 'minecraft:cobblestone'
    b.kind = 'open'
    b.attic = hut.attic
    b.connect()
    return b
