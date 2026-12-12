"""Structures of the American continents: the Blue Ridge homestead, the Redwood logging camp,
Florida's sea fort and stilt village, Mormon Row and the log chapel of the Tetons, Big Sur's
lighthouse and cliff cabin, Death Valley's ghost town and borax works, the Dells' mill and
riverboat landing, the Everglades' chickee camp and ranger station, Muldrow's base camp and
claim cabin."""
from kit import Build, SIDES, OPPOSITE, with_props
import decor
from decor import Style
import parts


# --- Blue Ridge: a homestead -----------------------------------------------------------------
def homestead_cabin(seed=301):
    b = parts.log_cabin(seed, 9, 7, wood='spruce', roof='tin', porch=True, chimney=True, loft=True, name='homestead_cabin', bed='red', cloth='red', boxes=True)
    b.npc('fiddler', 5, 0, 8, 'south')
    return b


def springhouse(seed=302):
    """A springhouse: a little stone hut over a spring, the water running through a trough in
    its floor, crocks of milk and butter cooling in it."""
    b = Build('springhouse', seed)
    st = Style(wood='oak', stone='cobblestone')
    W, D = 5, 5
    b.fill(0, -1, 0, 4, -1, 4, 'minecraft:cobblestone')
    b.walls(0, 0, 4, 4, 0, 2, b.mix(('minecraft:cobblestone', 3), ('minecraft:mossy_cobblestone', 2)))
    b.clear(1, 0, 1, 3, 4, 3)
    for z in (1, 2, 3):
        b.set(1, -1, z, 'minecraft:water')
        b.set(1, -2, z, 'minecraft:cobblestone')
        b.set(0, -1, z, 'minecraft:cobblestone')
    decor.amphorae(b, [(3, 1), (3, 2)], 0)
    b.set(2, 0, 1, 'minecraft:barrel[facing=up,open=false]')
    b.door(2, 0, 4, 'south', 'minecraft:oak_door')
    b.gable_roof(0, 0, 4, 4, 3, 'x', 'minecraft:oak_stairs', 'minecraft:oak_slab', gable='minecraft:oak_planks', overhang=1)
    for x in range(1, 4):
        b.set(x, 3, 2, 'minecraft:stripped_oak_log[axis=x]')
    b.set(2, 2, 2, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.anchor('door', 2, 0, 5, 'south')
    b.kind = 'work'
    b.attic = 3
    b.connect()
    return b


def smokehouse(seed=303):
    b = parts.log_cabin(seed, 5, 5, wood='oak', roof='shingle', porch=False, chimney=False, name='smokehouse', furnish='none')
    b.set(2, 0, 2, 'minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]')
    for (x, z) in ((2, 1), (2, 3)):
        b.set(x, 2, z, 'minecraft:hanging_roots')
    b.set(1, 0, 1, 'minecraft:barrel[facing=up,open=false]')
    b.kind = 'work'
    b.connect()
    return b


def corn_crib(seed=304):
    """A corn crib: a slatted box of fence on stone piers, full of corn (hay)."""
    b = Build('corn_crib', seed)
    for (x, z) in ((0, 0), (4, 0), (0, 3), (4, 3)):
        b.set(x, 0, z, 'minecraft:cobblestone')
    for x in range(0, 5):
        for z in range(0, 4):
            b.set(x, 1, z, 'minecraft:oak_planks')
            edge = x in (0, 4) or z in (0, 3)
            for y in (2, 3, 4):
                b.set(x, y, z, 'minecraft:oak_fence' if edge else 'minecraft:hay_block[axis=y]')
    b.gable_roof(0, 0, 4, 3, 5, 'x', 'minecraft:waxed_exposed_cut_copper_stairs', 'minecraft:waxed_exposed_cut_copper_slab', gable='minecraft:oak_planks', overhang=1)
    b.anchor('door', 2, 0, 4, 'south')
    b.kind = 'open'
    b.foundation = None
    b.connect()
    return b


def moonshine_still(seed=305):
    """A still in the laurel thicket: a copper pot over a fire, its worm, jugs, barrels of mash."""
    b = Build('moonshine_still', seed)
    b.set(1, 0, 1, 'minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]')
    b.set(1, 1, 1, 'minecraft:waxed_cut_copper')
    b.set(1, 2, 1, 'minecraft:waxed_cut_copper_slab[type=bottom,waterlogged=false]')
    b.set(2, 1, 1, 'minecraft:waxed_copper_grate[waterlogged=false]')
    b.set(3, 1, 1, 'minecraft:water_cauldron[level=3]')
    b.set(3, 2, 1, 'minecraft:brewing_stand[has_bottle_0=true,has_bottle_1=true,has_bottle_2=false]')
    b.set(0, 0, 2, 'minecraft:barrel[facing=up,open=false]')
    b.set(0, 0, 0, 'minecraft:barrel[facing=up,open=false]')
    decor.amphorae(b, [(3, 2)], 0)
    b.chest(2, 0, 2, 'south', loot='village/village_tannery')
    b.kind = 'open'
    b.foundation = None
    return b


def garden_patch(seed=306, name='homestead_garden', kinds=('carrots', 'potatoes', 'beetroots', 'wheat'), fence='minecraft:oak_fence'):
    b = Build(name, seed)
    for x in range(0, 9):
        for z in range(0, 7):
            b.set(x, -1, z, 'minecraft:grass_block')
    decor.crops(b, 1, 1, 7, 5, 0, kinds=kinds, water=True)
    parts.fence_ring(b, 0, 0, 8, 6, 0, fence, 'minecraft:oak_fence_gate', (4, 6, 'south'))
    b.set(8, 1, 0, 'minecraft:carved_pumpkin[facing=south]')
    b.set(8, 0, 0, 'minecraft:oak_fence')
    b.anchor('door', 4, 0, 7, 'south')
    b.kind = 'open'
    b.connect()
    return b


def apple_tree(seed=307):
    b = Build('apple_tree', seed)
    b.set(0, -1, 0, 'minecraft:grass_block')
    for y in range(0, 3):
        b.set(0, y, 0, 'minecraft:oak_log[axis=y]')
    leaf = b.mix(('minecraft:oak_leaves[distance=1,persistent=true,waterlogged=false]', 5), ('minecraft:flowering_azalea_leaves[distance=1,persistent=true,waterlogged=false]', 1))
    for dx in range(-2, 3):
        for dz in range(-2, 3):
            for dy in (2, 3, 4):
                if abs(dx) + abs(dz) <= (3 if dy == 3 else 2) and (dx, dz, dy) != (0, 0, 2) and b.rnd.random() < 0.9:
                    b.set(dx, dy, dz, leaf())
    b.kind = 'open'
    b.foundation = 'minecraft:dirt'
    b.auto_air = False
    return b


def homestead_barn(seed=308):
    return parts.barn(seed, 9, 11, wood='oak', paint=None, roof='tin', name='homestead_barn',
                      animals=[(2, 4, 'minecraft:cow'), (6, 4, 'minecraft:pig'), (6, 7, 'minecraft:chicken')])


# --- Redwood Coast: a logging camp -----------------------------------------------------------
def bunkhouse(seed=311):
    """A loggers' bunkhouse: a long board-and-batten shed, bunks down both walls, a stove in the
    middle, boots and axes by the door."""
    b = Build('bunkhouse', seed)
    st = Style(wood='spruce', stone='cobblestone', cloth='gray', bed='gray')
    W, D = 13, 7
    x1, z1 = W - 1, D - 1
    b.fill(0, -1, 0, x1, -1, z1, 'minecraft:spruce_planks')
    b.walls(0, 0, x1, z1, 0, 3, 'minecraft:spruce_planks')
    for x in range(0, W, 2):
        b.column(x, 0, 0, 3, 'minecraft:stripped_spruce_log[axis=y]')
        b.column(x, z1, 0, 3, 'minecraft:stripped_spruce_log[axis=y]')
    b.clear(1, 0, 1, x1 - 1, 7, z1 - 1)
    b.door(6, 0, z1, 'south', 'minecraft:spruce_door')
    for x in (2, 4, 8, 10):
        b.window(x, 1, z1, 'south')
        b.window(x, 1, 0, 'north')
    for bx in (1, 3, 5, 7, 9, 11):
        b.bed(bx, 0, 1, 'north', 'gray' if bx % 4 == 1 else 'brown')
    b.set(6, 0, 3, 'minecraft:blast_furnace[facing=south,lit=true]')
    b.column(6, 3, 1, 3, 'minecraft:iron_bars')
    decor.long_table(b, 2, 4, 4, 4, 0, st, chairs=False)
    b.set(10, 0, 4, 'minecraft:chest[facing=north,type=single,waterlogged=false]')
    b.set(11, 0, 5, 'minecraft:barrel[facing=up,open=false]')
    b.set(1, 0, 5, 'minecraft:grindstone[face=floor,facing=north]')
    for x in range(1, x1):
        b.set(x, 3, 3, 'minecraft:stripped_spruce_log[axis=x]')
    for lx in (3, 9):
        b.set(lx, 2, 3, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.gable_roof(0, 0, x1, z1, 4, 'x', 'minecraft:spruce_stairs', 'minecraft:spruce_slab', gable='minecraft:spruce_planks', overhang=1)
    b.column(6, 3, 4, 9, 'minecraft:iron_bars')
    b.anchor('door', 6, 0, z1 + 1, 'south')
    b.attic = 4
    b.connect()
    return b


def cookhouse(seed=312):
    b = parts.log_cabin(seed, 11, 8, wood='spruce', roof='shingle', porch=True, chimney=True, name='cookhouse', furnish='none')
    st = Style(wood='spruce', stone='cobblestone')
    decor.long_table(b, 3, 3, 8, 3, 0, st, chairs=True, things=['minecraft:cake[bites=2]', 'minecraft:candle[candles=3,lit=true,waterlogged=false]', 'minecraft:flower_pot'])
    decor.kitchen(b, 9, 0, 6, 'north', 1, st, oven='minecraft:smoker', hood=False) if False else None
    b.set(9, 0, 6, 'minecraft:smoker[facing=north,lit=true]')
    b.set(8, 0, 6, 'minecraft:water_cauldron[level=3]')
    b.set(7, 0, 6, 'minecraft:barrel[facing=north,open=false]')
    b.set(9, 0, 1, 'minecraft:barrel[facing=south,open=false]')
    decor.shelf(b, 8, 2, 6, 'north', st, ['bread', 'cooked_beef', 'baked_potato'])
    b.set(5, 2, 4, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.set(5, 3, 4, 'minecraft:stripped_spruce_log[axis=z]')
    b.npc('camp_cook', 5, 0, 5, 'north')
    b.connect()
    return b


def saw_shed(seed=313):
    """The saw shed: an open shed on posts, the big circular saw (a stonecutter's blade) on its
    bench, a log on the carriage rails, slabs and sawdust."""
    b = Build('saw_shed', seed)
    W, D = 11, 7
    x1, z1 = W - 1, D - 1
    b.fill(0, -1, 0, x1, -1, z1, b.mix(('minecraft:coarse_dirt', 2), ('minecraft:spruce_planks', 2)))
    for x in range(0, W, 5):
        for z in (0, z1):
            b.column(x, z, 0, 3, 'minecraft:spruce_log[axis=y]')
    for z in (2, 3, 4):
        for x in range(1, x1):
            b.set(x, 0, z, 'minecraft:rail[shape=east_west,waterlogged=false]' if z == 3 else 'minecraft:air')
    b.set(5, 0, 2, 'minecraft:stonecutter[facing=south]')
    for x in range(2, 5):
        b.set(x, 1, 3, 'minecraft:spruce_log[axis=x]')
        b.set(x, 0, 3, 'minecraft:spruce_planks')
    b.set(7, 0, 5, 'minecraft:spruce_slab[type=bottom,waterlogged=false]')
    b.set(8, 0, 5, 'minecraft:spruce_slab[type=bottom,waterlogged=false]')
    for x in range(-1, W + 1):
        for z in range(-1, D + 1):
            b.set(x, 4, z, 'minecraft:spruce_slab[type=bottom,waterlogged=false]')
    b.set(5, 3, 3, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.set(5, 4, 3, 'minecraft:spruce_planks')
    b.npc('sawyer', 6, 0, 1, 'south')
    b.anchor('door', 5, 0, z1 + 1, 'south')
    b.kind = 'work'
    b.connect()
    return b


def log_deck(seed=314):
    """A log deck: redwood logs cut and piled, each two blocks thick, the bark rough."""
    b = Build('log_deck', seed)
    for (y, z0) in ((0, 0), (0, 2), (0, 4), (2, 1), (2, 3)):
        for x in range(0, 10):
            for dy in (0, 1):
                for dz in (0, 1):
                    b.set(x, y + dy, z0 + dz, 'minecraft:mangrove_wood[axis=x]' if x in (0, 9) else 'minecraft:mangrove_log[axis=x]')
    b.kind = 'open'
    b.foundation = None
    return b


def steam_donkey(seed=315):
    """A steam donkey: the boiler on its log sled, its stack, the drum of cable."""
    b = Build('steam_donkey', seed)
    for x in range(0, 6):
        for z in (0, 3):
            b.set(x, 0, z, 'minecraft:spruce_log[axis=x]')
    for x in range(0, 3):
        for z in (1, 2):
            b.set(x, 0, z, 'minecraft:iron_block')
            b.set(x, 1, z, 'minecraft:iron_block')
    b.set(1, 2, 1, 'minecraft:iron_bars')
    b.set(1, 3, 1, 'minecraft:iron_bars')
    b.set(1, 4, 1, 'minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]')
    b.set(0, 0, 1, 'minecraft:blast_furnace[facing=west,lit=true]')
    for z in (1, 2):
        b.set(4, 1, z, 'minecraft:stripped_spruce_log[axis=z]')
    b.set(4, 0, 1, 'minecraft:spruce_fence')
    b.set(4, 0, 2, 'minecraft:spruce_fence')
    b.set(5, 1, 1, 'minecraft:iron_chain[axis=x,waterlogged=false]')
    b.kind = 'open'
    b.foundation = None
    b.connect()
    return b


def big_stump(seed=316):
    b = Build('redwood_stump', seed)
    for (x, z) in b.disc_cells(1, 1, 1.6):
        b.set(x, 0, z, 'minecraft:mangrove_wood[axis=y]')
        if (x, z) == (1, 1):
            b.set(x, 0, z, 'minecraft:stripped_mangrove_log[axis=y]')
    b.set(1, 1, 1, 'minecraft:spruce_slab[type=bottom,waterlogged=false]') if False else None
    b.kind = 'open'
    b.foundation = None
    return b


# --- Florida Keys ---------------------------------------------------------------------------------
def sea_fort(seed=321):
    """A brick sea fort (after Fort Jefferson): its curtain walls two tiers of arched casemates,
    their guns (anvils on iron) at the embrasures, bastions at the corners, a moat round it held
    by its counterscarp wall; inside, the parade ground of grass, palms, the magazine, the
    little iron lighthouse on the wall."""
    b = Build('sea_fort', seed)
    brick = b.mix(('minecraft:bricks', 5), ('minecraft:red_terracotta', 1), ('minecraft:terracotta', 1), ('minecraft:granite', 1))
    S = 26
    # The moat, held between the walls and the counterscarp.
    for x in range(-4, S + 5):
        for z in range(-4, S + 5):
            ring = -4 <= x <= S + 4 and -4 <= z <= S + 4 and not (-1 <= x <= S + 1 and -1 <= z <= S + 1)
            if ring:
                outer = x in (-4, S + 4) or z in (-4, S + 4)
                if outer:
                    b.column(x, z, -3, 0, 'minecraft:stone_bricks')
                else:
                    b.set(x, -3, z, 'minecraft:sand')
                    b.set(x, -2, z, 'minecraft:water')
                    b.set(x, -1, z, 'minecraft:water')
    # The walls: two tiers of casemates, 9 high, with a walk on top behind a parapet.
    for x in range(0, S + 1):
        for z in range(0, S + 1):
            if x in (0, S) or z in (0, S):
                b.column(x, z, -3, 8, brick)
            elif x in (1, S - 1) or z in (1, S - 1):
                b.column(x, z, -3, -1, brick)
            else:
                b.set(x, -1, z, 'minecraft:grass_block')
    for x in range(-1, S + 2):
        for z in range(-1, S + 2):
            if x in (-1, S + 1) or z in (-1, S + 1):
                b.column(x, z, -3, -1, brick)
    # Arched embrasures in both tiers, every three.
    for i in range(2, S - 1, 3):
        for (x, z, f) in ((i, 0, 'north'), (i, S, 'south'), (0, i, 'west'), (S, i, 'east')):
            for y0 in (1, 5):
                b.set(x, y0, z, 'minecraft:air')
                b.set(x, y0 + 1, z, 'minecraft:air')
                b.set(x, y0 + 2, z, f'minecraft:brick_stairs[facing={f},half=top,shape=straight,waterlogged=false]' if False else 'minecraft:bricks')
    # Gun galleries inside the walls: an inner wall, the casemates' floors.
    for x in range(2, S - 1):
        for z in range(2, S - 1):
            if x in (2, S - 2) or z in (2, S - 2):
                b.column(x, z, 0, 8, brick)
    for x in range(1, S):
        for z in range(1, S):
            if 1 <= x <= S - 1 and 1 <= z <= S - 1 and (x in (1, S - 1) or z in (1, S - 1)):
                for y in range(0, 8):
                    b.set(x, y, z, 'minecraft:air')
                b.set(x, 3, z, 'minecraft:spruce_planks')
                b.set(x, 8, z, 'minecraft:bricks')
    for i in range(3, S - 2, 6):
        for (x, z) in ((i, 1), (i, S - 1), (1, i), (S - 1, i)):
            b.set(x, 0, z, 'minecraft:anvil[facing=north]')
            b.set(x, 4, z, 'minecraft:anvil[facing=east]')
    for i in range(4, S - 2, 6):
        for (x, z) in ((i, 1), (i, S - 1), (1, i), (S - 1, i)):
            b.set(x, 2, z, 'minecraft:lantern[hanging=true,waterlogged=false]')
            b.set(x, 7, z, 'minecraft:lantern[hanging=true,waterlogged=false]')
    # Stairs up to the upper gallery and on to the wall walk, in the north-east corner.
    b.stairs(S - 1, 0, 6, 'north', 4, 'minecraft:brick_stairs')
    for y in range(4, 9):
        b.set(S - 1, y, 9, 'minecraft:ladder[facing=west,waterlogged=false]')
    for x in range(0, S + 1):
        for z in range(0, S + 1):
            if (x in (0, S) or z in (0, S)) and (x + z) % 2 == 0:
                b.set(x, 9, z, brick())
    # The sally port: a gate through the south wall over a drawbridge across the moat.
    g = S // 2
    for z in (0, 1, 2):
        for y in range(0, 3):
            b.set(g, y, z if False else S - z, 'minecraft:air')
    b.door(g, 0, S, 'south', 'minecraft:dark_oak_door')
    for z in range(S + 1, S + 5):
        b.set(g, -1, z, 'minecraft:spruce_planks')
        b.set(g - 1, -1, z, 'minecraft:spruce_planks')
        b.set(g + 1, -1, z, 'minecraft:spruce_planks')
    # The parade ground: palms, the magazine, the officers' quarters (ruined), the lighthouse.
    for (x, z) in ((7, 7), (19, 8), (8, 18), (17, 19)):
        parts.palm(b, x, 0, z, 7, lean=(1, 0) if x < 13 else (-1, 0))
    for x in range(10, 16):
        for z in range(10, 15):
            if x in (10, 15) or z in (10, 14):
                b.column(x, z, 0, 2, 'minecraft:bricks')
    b.fill(10, 3, 10, 15, 3, 14, 'minecraft:brick_slab[type=bottom,waterlogged=false]')
    b.clear(11, 0, 11, 14, 2, 13)
    b.door(12, 0, 14, 'south', 'minecraft:iron_door') if False else b.door(12, 0, 14, 'south', 'minecraft:dark_oak_door')
    b.chest(11, 0, 11, 'south', loot='buried_treasure')
    b.set(14, 0, 11, 'minecraft:tnt[unstable=false]')
    b.set(13, 0, 11, 'minecraft:barrel[facing=up,open=false]')
    b.set(12, 2, 12, 'minecraft:lantern[hanging=true,waterlogged=false]')
    lx, lz = 2, 2
    b.column(lx, lz, 9, 13, 'minecraft:black_concrete')
    for (x, z) in ((lx - 1, lz), (lx + 1, lz), (lx, lz - 1), (lx, lz + 1)):
        b.set(x, 14, z, 'minecraft:iron_bars')
    b.set(lx, 14, lz, 'minecraft:sea_lantern')
    b.set(lx, 15, lz, 'minecraft:black_concrete')
    b.npc('historian', 12, 0, 16, 'south')
    b.npc('salvage_diver', g, 0, S + 3, 'north')
    b.anchor('door', g, 0, S + 5, 'south')
    b.foundation = 'minecraft:stone_bricks'
    b.kind = 'ruin'
    b.dark_ok = True
    b.connect()
    return b


def stilt_village(seed=322):
    """Stilt shacks over the shallows of the Keys: three shacks of weathered boards on piles,
    tin roofs, porches, joined by a boardwalk from the shore; skiffs tied up, crab traps, nets
    hung to dry, a fish house with its scale."""
    b = Build('stilt_village', seed)
    st = Style(wood='spruce', cloth='light_blue', bed='light_blue')
    walk = 'minecraft:spruce_planks'
    # The boardwalk from the shore (z 0) out over the water (south), branching to the shacks.
    for z in range(0, 26):
        for x in (8, 9):
            b.set(x, -1, z, walk)
        if z % 3 == 0:
            for x in (7, 10):
                b.set(x, -1, z, 'minecraft:spruce_log[axis=y]')
                b.piles[(x, z)] = 'minecraft:spruce_log[axis=y]'
    for x in range(0, 18):
        for z in (14, 15):
            b.set(x, -1, z, walk)
    for (x0, z0, colour) in ((0, 7, 'light_blue'), (12, 7, 'yellow'), (3, 18, 'white')):
        shack(b, x0, z0, colour, seed + x0 + z0)
    for z in range(16, 18):
        for x in (4, 5):
            b.set(x, -1, z, walk)
    for z in range(9, 14):
        for x in (4, 13):
            b.set(x, -1, z, walk)
    b.entities.append((11, -0.9, 20, 'minecraft:oak_boat', {}))
    b.entities.append((15, -0.9, 18, 'minecraft:spruce_boat', {}))
    for (x, z) in ((10, 3), (10, 6), (7, 24)):
        b.set(x, 0, z, 'minecraft:spruce_fence')
        b.set(x, 1, z, 'minecraft:lantern[hanging=false,waterlogged=false]')
    for (x, z) in ((16, 15), (0, 15)):
        b.set(x, 0, z, 'minecraft:barrel[facing=up,open=false]')
    b.set(17, 0, 14, 'minecraft:composter[level=0]')
    b.npc('conch_fisher', 9, 0, 22, 'north')
    b.anchor('door', 8, 0, -1, 'north')
    b.foundation = None
    b.kind = 'open'
    b.connect()
    return b


def shack(b, x0, z0, colour, seed):
    """A stilt shack into b at (x0, z0): 5 by 5 of painted boards on piles, a tin roof, a door
    on the walk, a window, a bed, a stove, nets."""
    W = 5
    x1, z1 = x0 + W - 1, z0 + W - 1
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            b.set(x, -1, z, 'minecraft:spruce_planks')
    for (x, z) in ((x0, z0), (x1, z0), (x0, z1), (x1, z1)):
        b.piles[(x, z)] = 'minecraft:spruce_log[axis=y]'
    b.walls(x0, z0, x1, z1, 0, 2, f'minecraft:{colour}_terracotta' if colour != 'white' else 'minecraft:white_terracotta')
    b.clear(x0 + 1, 0, z0 + 1, x1 - 1, 3, z1 - 1)
    dz = z1 if z0 < 14 else z0
    f = 'south' if z0 < 14 else 'north'
    b.door(x0 + 1, 0, dz, f, 'minecraft:spruce_door')
    b.window(x0 + 3, 1, dz, f)
    b.window(x1, 1, z0 + 2, 'east')
    b.gable_roof(x0, z0, x1, z1, 3, 'x', 'minecraft:waxed_exposed_cut_copper_stairs', 'minecraft:waxed_exposed_cut_copper_slab', gable='minecraft:spruce_planks', overhang=1)
    inner_z = z0 + 1 if f == 'south' else z1 - 1
    b.bed(x1 - 1, 0, inner_z, 'north' if f == 'south' else 'south', 'light_blue')
    b.set(x0 + 1, 0, inner_z, 'minecraft:smoker[facing=%s,lit=true]' % f)
    b.set(x0 + 2, 0, inner_z, 'minecraft:barrel[facing=up,open=false]')
    for x in range(x0 + 1, x1):
        b.set(x, 3, z0 + 2, 'minecraft:stripped_spruce_log[axis=x]')
    b.set(x0 + 2, 2, z0 + 2, 'minecraft:lantern[hanging=true,waterlogged=false]')


# --- the Tetons ----------------------------------------------------------------------------------
def moulton_barn(seed=331):
    """The Moulton barn of Mormon Row: a tall gable barn of weathered boards, a lean-to shed down
    each side under its long roof, the hay door high in its gable, horses in its stalls."""
    b = parts.barn(seed, 11, 15, wood='spruce', paint='minecraft:stripped_spruce_wood[axis=y]', roof='shingle', name='moulton_barn',
                   animals=[(2, 5, 'minecraft:horse'), (8, 5, 'minecraft:horse'), (2, 9, 'minecraft:cow')])
    for z in range(-1, 16):
        for x in (-3, -2, -1):
            b.set(x, -1, z, 'minecraft:coarse_dirt')
        for x in (11, 12, 13):
            b.set(x, -1, z, 'minecraft:coarse_dirt')
        b.set(-3, 0, z, 'minecraft:spruce_fence') if z % 3 == 0 else None
        b.set(13, 0, z, 'minecraft:spruce_fence') if z % 3 == 0 else None
        b.set(-3, 3, z, 'minecraft:spruce_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]')
        b.set(-2, 3, z, 'minecraft:spruce_slab[type=top,waterlogged=false]')
        b.set(-1, 4, z, 'minecraft:spruce_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]')
        b.set(13, 3, z, 'minecraft:spruce_stairs[facing=west,half=bottom,shape=straight,waterlogged=false]')
        b.set(12, 3, z, 'minecraft:spruce_slab[type=top,waterlogged=false]')
        b.set(11, 4, z, 'minecraft:spruce_stairs[facing=west,half=bottom,shape=straight,waterlogged=false]')
    for (x, z) in ((-3, 0), (-3, 15), (13, 0), (13, 15)):
        b.column(x, z, 0, 2, 'minecraft:spruce_fence')
    for z in range(1, 15, 4):
        b.set(-2, 0, z, 'minecraft:hay_block[axis=y]')
        b.set(12, 0, z, 'minecraft:barrel[facing=up,open=false]')
    b.npc('rancher', 5, 0, 16, 'north')
    b.connect()
    return b


def homestead_house(seed=332):
    """A homestead house of the Row: pink stucco walls, a hipped roof, a porch and a picket fence."""
    b = parts.stone_cottage(seed, 9, 7, stone=Build('x', seed).mix(('minecraft:pink_terracotta', 1), ('minecraft:white_terracotta', 3)), roof='shingle',
                            name='homestead_house', door='minecraft:oak_door', wood='oak', bed='pink', cloth='pink', chimney='west', porch=True)
    return b


def hay_derrick(seed=333):
    """A beaverslide hay stacker: a ramp of poles leaning on a frame, a great stack of hay beside it."""
    b = Build('hay_derrick', seed)
    for i in range(7):
        for x in (0, 3):
            b.set(x, i, i, 'minecraft:spruce_fence')
    for i in range(0, 7, 2):
        for x in (1, 2):
            b.set(x, i, i, 'minecraft:spruce_slab[type=top,waterlogged=false]')
    for (x, z) in ((0, 6), (3, 6)):
        b.column(x, z, 0, 6, 'minecraft:spruce_log[axis=y]')
    for x in range(-1, 5):
        for z in range(7, 12):
            h = 5 - abs(z - 9) - (1 if x in (-1, 4) else 0)
            for y in range(0, max(1, h)):
                b.set(x, y, z, 'minecraft:hay_block[axis=y]')
    b.kind = 'open'
    b.foundation = None
    b.connect()
    return b


def log_chapel(seed=341):
    """A log chapel (after the Chapel of the Transfiguration): a little church of logs, its bell
    hung in a log frame by the gate, a great window behind the altar framing the mountains,
    pews, a fence of rails round it."""
    b = Build('log_chapel', seed)
    st = Style(wood='spruce', stone='cobblestone', cloth='red', bed='red')
    W, D = 9, 13
    x1, z1 = W - 1, D - 1
    b.fill(0, -1, 0, x1, -1, z1, 'minecraft:cobblestone')
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, 'minecraft:spruce_planks')
    parts.log_walls(b, 0, 0, x1, z1, 0, 4, 'spruce')
    b.clear(1, 0, 1, x1 - 1, 10, z1 - 1)
    b.gable_roof(0, 0, x1, z1, 5, 'z', 'minecraft:dark_oak_stairs', 'minecraft:dark_oak_slab', gable='minecraft:spruce_planks', overhang=1)
    # The great window over the altar (north gable).
    for x in range(2, 7):
        for y in range(1, 5):
            b.set(x, y, 0, 'minecraft:glass_pane')
    for y in range(5, 8):
        for x in range(3 + (y - 5), 6 - (y - 5)):
            b.set(x, y, 0, 'minecraft:glass_pane')
    b.door(4, 0, z1, 'south', 'minecraft:spruce_door', double=False)
    for z in (4, 8):
        b.window(0, 2, z, 'west')
        b.window(x1, 2, z, 'east')
    # The altar, a cross, candles; pews down both sides, a red runner.
    b.set(4, 0, 1, 'minecraft:spruce_planks')
    b.set(3, 0, 1, 'minecraft:spruce_stairs[facing=east,half=top,shape=straight,waterlogged=false]')
    b.set(5, 0, 1, 'minecraft:spruce_stairs[facing=west,half=top,shape=straight,waterlogged=false]')
    b.set(4, 1, 1, 'minecraft:candle[candles=3,lit=true,waterlogged=false]')
    b.column(4, 2, 0, 0, 'minecraft:lectern[facing=south,has_book=true,powered=false]')
    b.mark(4, 0, 2, book=True)
    for z in range(4, z1 - 1, 2):
        for x in (1, 2, 6, 7):
            decor.chair(b, x, 0, z, 'north', st)
    for z in range(3, z1):
        b.set(4, 0, z, 'minecraft:red_carpet')
    for z in (3, 7, 10):
        decor.ceiling_lamp(b, 4, 8, z, st, drop=2) if False else None
    for z in (3, 7, 10):
        b.set(1, 3, z, 'minecraft:lantern[hanging=false,waterlogged=false]') if False else None
    for (x, z) in ((1, 3), (7, 3), (1, 9), (7, 9)):
        b.set(x, 2, z, 'minecraft:lantern[hanging=true,waterlogged=false]')
        b.set(x, 3, z, 'minecraft:spruce_fence')
    # The bell gate: a frame of logs over the path, the bell hung in it.
    for x in (2, 6):
        b.column(x, z1 + 5, 0, 4, 'minecraft:spruce_log[axis=y]')
    b.fill(1, 5, z1 + 5, 7, 5, z1 + 5, 'minecraft:spruce_log[axis=x]')
    b.set(4, 4, z1 + 5, 'minecraft:bell[attachment=ceiling,facing=south,powered=false]')
    for z in range(z1 + 1, z1 + 9):
        b.set(4, -1, z, 'minecraft:gravel')
    for x in range(-3, W + 3):
        for z in range(-3, z1 + 9):
            if x in (-3, W + 2) or z in (-3, z1 + 8):
                if not (z == z1 + 8 and 3 <= x <= 5):
                    b.set(x, 0, z, 'minecraft:spruce_fence')
            if b.get(x, -1, z) is None:
                b.set(x, -1, z, 'minecraft:grass_block')
    b.set(1, 0, z1 - 1, 'minecraft:water_cauldron[level=3]')
    for (x, z) in ((1, 2), (7, 2)):
        b.set(x, 0, z, 'minecraft:spruce_fence')
        b.set(x, 1, z, 'minecraft:candle[candles=3,lit=true,waterlogged=false]')
    for (x, z) in ((2, 1), (6, 1)):
        decor.potted(b, x, 0, z, ['minecraft:potted_white_tulip', 'minecraft:potted_azure_bluet', 'minecraft:potted_oxeye_daisy'])
    b.set(7, 0, z1 - 1, 'minecraft:note_block[instrument=harp,note=5,powered=false]')
    b.set(7, 0, z1 - 2, 'minecraft:spruce_stairs[facing=west,half=bottom,shape=straight,waterlogged=false]')
    b.sign(7, 2, 5, ['HYMNS', '23  104', '8  121', ''], facing='west', wall=True)
    b.npc('pastor', 4, 0, 3, 'south')
    b.anchor('door', 4, 0, z1 + 9, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.attic = 6
    b.connect()
    return b


# --- Big Sur -------------------------------------------------------------------------------------
def cliff_cabin(seed=351):
    """A cabin at the cliff's edge: redwood boards and big windows to the sea, a deck all round
    on its posts, a hot tub of redwood steaming, a painter's easel."""
    b = Build('cliff_cabin', seed)
    st = Style(wood='mangrove', stone='cobblestone', cloth='cyan', bed='cyan', wood2='spruce')
    W, D = 9, 7
    x1, z1 = W - 1, D - 1
    for x in range(-2, W + 2):
        for z in range(-2, D + 4):
            b.set(x, -1, z, 'minecraft:spruce_planks' if (x + z) % 5 else 'minecraft:spruce_slab[type=top,waterlogged=false]')
    for x in range(-2, W + 2):
        for z in range(-2, D + 4):
            if x in (-2, W + 1) or z in (-2, D + 3):
                b.set(x, 0, z, 'minecraft:spruce_fence')
    b.walls(0, 0, x1, z1, 0, 3, 'minecraft:mangrove_planks')
    for x, z in ((0, 0), (x1, 0), (0, z1), (x1, z1)):
        b.column(x, z, 0, 3, 'minecraft:mangrove_log[axis=y]')
    b.clear(1, 0, 1, x1 - 1, 6, z1 - 1)
    for x in range(1, x1):
        for y in (1, 2):
            b.set(x, y, z1, 'minecraft:glass_pane')
    b.door(4, 0, z1, 'south', 'minecraft:mangrove_door')
    b.window(0, 1, 3, 'west', height=2)
    b.window(x1, 1, 3, 'east', height=2)
    b.shed_roof(0, 0, x1, z1, 4, 'minecraft:mangrove_stairs', 'minecraft:mangrove_slab', facing='north', overhang=1)
    b.fill(1, 3, 1, x1 - 1, 3, z1 - 1, 'minecraft:spruce_planks')
    b.bed(1, 0, 1, 'north', 'cyan')
    decor.nightstand(b, 2, 0, 1, 'south', st)
    decor.sofa(b, 5, 0, 1, 'south', st, length=2)
    decor.table(b, 6, 0, 3, st, cloth='cyan')
    b.set(x1 - 1, 0, 1, 'minecraft:smoker[facing=south,lit=true]')
    decor.bookcase(b, 1, 0, 4, 'east', length=1, height=2)
    decor.ceiling_lamp(b, 4, 3, 3, st)
    # The hot tub: water in a box of redwood, the easel by the rail.
    for x in range(W - 1, W + 1):
        for z in range(D + 1, D + 3):
            b.set(x, -1, z, 'minecraft:water')
            b.set(x, -2, z, 'minecraft:mangrove_planks')
    for x in range(W - 2, W + 2):
        for z in range(D, D + 4):
            if x in (W - 2, W + 1) or z in (D, D + 3):
                b.set(x, -1, z, 'minecraft:mangrove_planks')
                b.set(x, 0, z, 'minecraft:mangrove_slab[type=bottom,waterlogged=false]') if x in (W - 2,) else None
    b.set(1, 0, D + 1, 'minecraft:lectern[facing=south,has_book=false,powered=false]')
    b.set(2, 0, D + 1, 'minecraft:spruce_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
    b.set(-1, 1, -1, 'minecraft:lantern[hanging=false,waterlogged=false]')
    b.set(-1, 0, -1, 'minecraft:spruce_fence')
    for (x, z) in ((-2, -2), (W + 1, -2), (-2, D + 3), (W + 1, D + 3)):
        b.piles[(x, z)] = 'minecraft:spruce_log[axis=y]'
    b.npc('painter', 2, 0, D + 2, 'north')
    b.anchor('door', 4, 0, D + 4, 'south')
    b.foundation = 'minecraft:spruce_log[axis=y]'
    b.attic = 4
    b.connect()
    return b


def point_sur(seed=352):
    """Point Sur's light: a tower of granite and its gallery on the rock, the keepers' houses."""
    b = Build('point_sur_light', seed)
    from classic import lighthouse
    t = lighthouse(seed, bands=('light_gray', 'white'), name='point_sur_tower', keeper='stone', height=14, roof='minecraft:black_concrete')
    b.place(t, 0, 0, 0)
    b.name = 'point_sur_light'
    b.anchors = t.anchors
    b.attic = t.attic
    b.connect()
    return b


# --- Death Valley -------------------------------------------------------------------------------
def false_front(seed, w=7, d=9, name='false_front', wood='spruce', sign=('', '', '', ''), colour=None, ruin=0.15, kind='store', porch=True):
    """A false-front building of a western town: a tall square front hiding its gable, a
    boardwalk and a porch roof on posts, its sign; inside a counter and shelves (the store), a
    bar (the saloon), a cell (the jail). `ruin`: how much of it has fallen away."""
    b = Build(name, seed)
    st = Style(wood=wood, stone='cobblestone', cloth='brown', bed='brown')
    wall = colour or st.w('planks')
    x1, z1 = w - 1, d - 1
    b.fill(0, -1, 0, x1, -1, z1, st.w('planks'))
    b.walls(0, 0, x1, z1, 0, 3, wall)
    b.clear(1, 0, 1, x1 - 1, 8, z1 - 1)
    # The false front, two higher than the walls, square-topped.
    for x in range(0, w):
        for y in range(4, 7):
            b.set(x, y, z1, wall)
        b.set(x, 7, z1, with_props(st.w('slab'), type='bottom', waterlogged='false'))
    b.gable_roof(0, 0, x1, z1 - 1, 4, 'z', 'minecraft:waxed_exposed_cut_copper_stairs', 'minecraft:waxed_exposed_cut_copper_slab', gable=wall, overhang=0)
    b.door(w // 2, 0, z1, 'south', st.w('door'), double=w >= 9)
    for x in (1, x1 - 1):
        b.set(x, 1, z1, 'minecraft:glass_pane')
        b.set(x, 2, z1, 'minecraft:glass_pane')
    for z in (3, 6):
        b.set(0, 1, z, 'minecraft:glass_pane')
        b.set(x1, 1, z, 'minecraft:glass_pane')
    b.sign(w // 2, 5, z1 + 1, sign, facing='south', wall=True)
    if porch:
        for x in range(0, w):
            for z in (z1 + 1, z1 + 2):
                b.set(x, -1, z, with_props(st.w('slab'), type='top', waterlogged='false'))
        for x in (0, x1):
            b.column(x, z1 + 2, 0, 2, with_props(st.w('fence'), waterlogged='false'))
        for x in range(0, w):
            b.set(x, 3, z1 + 1, with_props(st.w('slab'), type='bottom', waterlogged='false'))
            b.set(x, 3, z1 + 2, with_props(st.w('slab'), type='bottom', waterlogged='false'))
        b.set(1, 0, z1 + 2, 'minecraft:barrel[facing=up,open=false]')
    y = 0
    if kind == 'store':
        for x in range(1, x1):
            b.set(x, 0, 3, 'minecraft:barrel[facing=south,open=false]' if x % 2 else with_props(st.w('planks')))
        for x in range(1, x1):
            decor.shelf(b, x, 1, 1, 'south', st, decor.pantry_items(b, 3, ['bread', 'apple', 'leather', 'string', 'iron_nugget', 'flint', 'gunpowder', 'glass_bottle']))
            b.set(x, 0, 1, 'minecraft:barrel[facing=south,open=false]')
        b.set(x1 - 1, 0, 5, 'minecraft:chest[facing=west,type=single,waterlogged=false]')
        b.mark(x1 - 1, 0, 5, loot='minecraft:chests/village/village_desert_house')
    elif kind == 'saloon':
        for x in range(1, x1):
            b.set(x, 0, 2, 'minecraft:dark_oak_planks' if x % 3 else 'minecraft:barrel[facing=south,open=false]')
            b.set(x, 1, 2, b.rnd.choice(['minecraft:brewing_stand[has_bottle_0=true,has_bottle_1=false,has_bottle_2=true]', 'minecraft:air', 'minecraft:air', 'minecraft:candle[candles=1,lit=false,waterlogged=false]']))
        for x in range(1, x1):
            decor.shelf(b, x, 2, 1, 'south', st, ['potion', 'glass_bottle', 'honey_bottle'])
        for (tx, tz) in ((2, 5), (w - 3, 6)):
            if 1 <= tx <= x1 - 1:
                decor.dining(b, tx, 0, tz, st, seats=2)
        b.set(1, 0, z1 - 1, 'minecraft:note_block[instrument=harp,note=0,powered=false]')
        b.set(1, 1, z1 - 1, 'minecraft:jukebox[has_record=false]') if False else None
    elif kind == 'jail':
        for x in range(1, x1):
            b.set(x, 0, 4, 'minecraft:iron_bars')
            b.set(x, 1, 4, 'minecraft:iron_bars')
            b.set(x, 2, 4, 'minecraft:iron_bars')
        b.set(2, 0, 4, 'minecraft:iron_door[facing=south,half=lower,hinge=left,open=false,powered=false]')
        b.set(2, 1, 4, 'minecraft:iron_door[facing=south,half=upper,hinge=left,open=false,powered=false]')
        b.set(1, 0, 1, 'minecraft:white_bed[facing=north,occupied=false,part=head]')
        b.set(1, 0, 2, 'minecraft:white_bed[facing=north,occupied=false,part=foot]')
        decor.table(b, 4, 0, 6, st)
        decor.chair(b, 4, 0, 7, 'north', st)
    elif kind == 'house':
        b.bed(1, 0, 1, 'north', 'brown')
        decor.table(b, 4, 0, 4, st)
        decor.chair(b, 4, 0, 5, 'north', st)
        b.set(x1 - 1, 0, 1, 'minecraft:furnace[facing=south,lit=false]')
    elif kind == 'bank':
        for x in range(1, x1):
            b.set(x, 0, 4, 'minecraft:dark_oak_planks')
            b.set(x, 1, 4, 'minecraft:iron_bars' if x % 2 else 'minecraft:air')
        b.set(x1 - 1, 0, 1, 'minecraft:iron_block')
        b.set(x1 - 2, 0, 1, 'minecraft:chest[facing=south,type=single,waterlogged=false]')
        b.mark(x1 - 2, 0, 1, loot='minecraft:chests/desert_pyramid')
    for x in range(1, x1):
        b.set(x, 3, d // 2, with_props(st.w('stripped'), axis='x'))
    b.set(w // 2, 2, d // 2, 'minecraft:lantern[hanging=true,waterlogged=false]')
    # Ruin: boards gone from the walls, cobwebs, a tumbleweed.
    for (x, yy, z), s in list(b.blocks.items()):
        if (x in (0, x1) or z == 0) and yy in (1, 2) and b.rnd.random() < ruin and 'planks' in s:
            b.set(x, yy, z, 'minecraft:air')
    for _ in range(3):
        cx, cz = b.rnd.choice((1, x1 - 1)), b.rnd.randint(1, z1 - 1)
        if b.is_air(cx, 2, cz) and b.rnd.random() < 0.6:
            b.set(cx, 2, cz, 'minecraft:cobweb')
    b.anchor('door', w // 2, 0, z1 + (3 if porch else 1), 'south')
    b.foundation = 'minecraft:cobblestone'
    b.kind = 'ruin'
    b.dark_ok = True
    b.attic = 4
    b.connect()
    return b


def water_tower(seed=362):
    """A water tower: a wooden tank on a trestle of posts, a ladder up, a spout."""
    b = Build('water_tower', seed)
    for (x, z) in ((0, 0), (4, 0), (0, 4), (4, 4)):
        b.column(x, z, 0, 6, 'minecraft:spruce_log[axis=y]')
    for y in (2, 5):
        for i in range(1, 4):
            b.set(i, y, 0, 'minecraft:spruce_fence')
            b.set(i, y, 4, 'minecraft:spruce_fence')
            b.set(0, y, i, 'minecraft:spruce_fence')
            b.set(4, y, i, 'minecraft:spruce_fence')
    b.cylinder(2, 2, 2.4, 7, 7, 'minecraft:spruce_planks')
    b.cylinder(2, 2, 2.4, 8, 11, 'minecraft:spruce_planks', hollow=True)
    for (x, z) in b.disc_cells(2, 2, 1.3):
        for y in (8, 9):
            b.set(x, y, z, 'minecraft:water')
        b.set(x, 10, z, 'minecraft:air')
        b.set(x, 11, z, 'minecraft:air')
    b.cone_roof(2, 2, 3.0, 12, 'minecraft:spruce_stairs', 'minecraft:spruce_slab')
    b.attic = 8
    b.set(5, 7, 2, 'minecraft:iron_bars')
    b.set(5, 6, 2, 'minecraft:iron_chain[axis=y,waterlogged=false]')
    b.kind = 'open'
    b.connect()
    return b


def boot_hill(seed=363):
    b = Build('boot_hill', seed)
    for x in range(0, 9):
        for z in range(0, 7):
            b.set(x, -1, z, 'minecraft:coarse_dirt' if b.rnd.random() < 0.6 else 'minecraft:red_sand')
    for (x, z) in ((1, 1), (3, 1), (5, 1), (7, 1), (2, 4), (4, 4), (6, 4)):
        b.set(x, 0, z, 'minecraft:spruce_fence')
        b.set(x, 1, z, 'minecraft:spruce_fence')
        b.set(x - 1, 1, z, 'minecraft:spruce_fence') if False else None
        b.set(x, -1, z + 1, 'minecraft:gravel')
    for x in range(0, 9):
        b.set(x, 0, 6, 'minecraft:spruce_fence' if x != 4 else 'minecraft:air')
    b.set(8, 0, 0, 'minecraft:dead_bush')
    b.kind = 'open'
    b.connect()
    return b


def wagon(seed=364, load='minecraft:white_concrete_powder'):
    """A big freight wagon of the borax teams: a box of boards on wheels (trapdoors), loaded."""
    b = Build('borax_wagon', seed)
    for x in range(0, 7):
        for z in range(0, 3):
            b.set(x, 1, z, 'minecraft:spruce_planks')
            if x in (0, 6) or z in (0, 2):
                b.set(x, 2, z, 'minecraft:spruce_planks')
            else:
                b.set(x, 2, z, load)
    for x in (1, 5):
        for (z, f) in ((-1, 'north'), (3, 'south')):
            b.set(x, 0, z, f'minecraft:dark_oak_trapdoor[facing={f},half=bottom,open=true,powered=false,waterlogged=false]')
            b.set(x, 1, z, f'minecraft:dark_oak_trapdoor[facing={f},half=bottom,open=true,powered=false,waterlogged=false]')
        b.set(x, 0, 1, 'minecraft:spruce_fence')
    b.set(7, 1, 1, 'minecraft:spruce_fence')
    b.set(8, 1, 1, 'minecraft:spruce_fence')
    b.kind = 'open'
    b.foundation = None
    b.connect()
    return b


def borax_works(seed=365):
    """The Harmony borax works: roofless adobe walls of the refinery, its boiler and vats, piles
    of white borax, the twenty-mule team's wagons waiting, the track out across the flats."""
    b = Build('borax_works', seed)
    adobe = b.mix(('minecraft:mud_bricks', 3), ('minecraft:packed_mud', 2), ('minecraft:terracotta', 1))
    for x in range(-2, 30):
        for z in range(-2, 22):
            b.set(x, -1, z, b.mix(('minecraft:sand', 2), ('minecraft:red_sand', 1), ('minecraft:coarse_dirt', 1))())
    for x in range(0, 16):
        for z in range(0, 10):
            if x in (0, 15) or z in (0, 9) or x == 7:
                h = 5 - (1 if b.rnd.random() < 0.3 else 0) - (2 if b.rnd.random() < 0.1 else 0)
                b.column(x, z, 0, h, adobe)
    for (x, z) in ((4, 9), (11, 9), (7, 5), (0, 4), (15, 4)):
        b.column(x, z, 0, 2, 'minecraft:air')
    b.cylinder(3, 4, 1.5, 0, 3, 'minecraft:iron_block')
    b.column(3, 4, 4, 9, 'minecraft:iron_bars')
    b.set(3, 10, 4, 'minecraft:campfire[facing=north,lit=false,signal_fire=false,waterlogged=false]')
    for (x, z) in ((10, 3), (12, 3), (10, 6), (12, 6)):
        b.set(x, 0, z, 'minecraft:cauldron')
    b.set(11, 0, 4, 'minecraft:water_cauldron[level=1]')
    for (x0, z0) in ((18, 2), (22, 4)):
        for dx in range(-2, 3):
            for dz in range(-2, 3):
                h = 3 - abs(dx) - abs(dz)
                for y in range(0, max(0, h)):
                    b.set(x0 + dx, y, z0 + dz, 'minecraft:white_concrete_powder' if y > 0 else 'minecraft:calcite')
    w1 = wagon(seed + 1)
    b.place(w1, 4, 0, 14)
    w2 = wagon(seed + 2, load='minecraft:calcite')
    b.place(w2, 13, 0, 14)
    for x in range(0, 30):
        b.set(x, -1, 19, 'minecraft:coarse_dirt')
    b.chest(1, 0, 1, 'south', loot='village/village_desert_house')
    b.npc('borax_teamster', 12, 0, 18, 'north')
    b.anchor('door', 7, 0, 20, 'south')
    b.foundation = 'minecraft:packed_mud'
    b.kind = 'ruin'
    b.dark_ok = True
    b.connect()
    return b


# --- the Dells: the mill and the landing --------------------------------------------------------
def river_mill(seed=371):
    """A grist mill by the river: a mill of stone below and boards above, its great water wheel
    on the river side turning in the race, the race walled in stone; inside the millstones, the
    hopper, sacks of flour, the miller's ledger; a sign."""
    b = Build('river_mill', seed)
    st = Style(wood='oak', stone='stone_brick', cloth='white', bed='white')
    W, D, H = 9, 9, 4
    x1, z1 = W - 1, D - 1
    stone = b.mix(('minecraft:cobblestone', 3), ('minecraft:stone_bricks', 2), ('minecraft:mossy_cobblestone', 1))
    b.fill(0, -1, 0, x1, -1, z1, stone)
    b.walls(0, 0, x1, z1, 0, H - 1, stone)
    b.walls(0, 0, x1, z1, H, 2 * H - 1, 'minecraft:oak_planks')
    for x, z in ((0, 0), (x1, 0), (0, z1), (x1, z1)):
        b.column(x, z, H, 2 * H - 1, 'minecraft:oak_log[axis=y]')
    b.clear(1, 0, 1, x1 - 1, 2 * H + 4, z1 - 1)
    b.fill(1, -1, 1, x1 - 1, -1, z1 - 1, 'minecraft:oak_planks')
    for x in range(1, x1):
        for z in range(1, z1):
            b.set(x, H - 1, z, 'minecraft:oak_planks')
            b.set(x, 2 * H - 1, z, 'minecraft:oak_planks')
    b.door(4, 0, z1, 'south', 'minecraft:oak_door')
    for k in range(2):
        for x in (2, 6):
            b.window(x, k * H + 1, z1, 'south', height=2)
            b.window(x, k * H + 1, 0, 'north', height=2)
        b.window(0, k * H + 1, 4, 'west', height=2)
    b.gable_roof(0, 0, x1, z1, 2 * H, 'z', 'minecraft:spruce_stairs', 'minecraft:spruce_slab', gable='minecraft:oak_planks', overhang=1)
    # The race on the east side: water between walls; the wheel standing in it.
    for z in range(-2, D + 2):
        b.set(W, -2, z, 'minecraft:stone_bricks')
        b.set(W + 3, -1, z, 'minecraft:stone_bricks')
        b.set(W + 3, -2, z, 'minecraft:stone_bricks')
        for x in (W + 1, W + 2):
            b.set(x, -1, z, 'minecraft:water')
            b.set(x, -2, z, 'minecraft:stone_bricks')
    for x in range(W, W + 4):
        b.set(x, -1, -3, 'minecraft:stone_bricks')
        b.set(x, -1, D + 2, 'minecraft:stone_bricks')
    cx, cy, cz = W + 1, 3, 4
    for y in range(cy - 4, cy + 5):
        for z in range(cz - 4, cz + 5):
            d = ((y - cy) ** 2 + (z - cz) ** 2) ** 0.5
            if 3.5 < d <= 4.4:
                for x in (cx, cx + 1):
                    if y >= -1:
                        b.set(x, y, z, 'minecraft:oak_planks' if (y + z) % 2 else 'minecraft:stripped_oak_log[axis=x]')
            elif d <= 3.5 and (y == cy or z == cz) and y >= -1:
                b.set(cx, y, z, 'minecraft:oak_fence')
    b.set(cx, cy, cz, 'minecraft:oak_log[axis=x]')
    b.set(x1, cy, cz, 'minecraft:oak_log[axis=x]')
    # Inside: the millstones (and gears above), the hopper, flour sacks, a ledger.
    b.set(4, 0, 4, 'minecraft:smooth_stone')
    b.set(4, 1, 4, 'minecraft:grindstone[face=floor,facing=east]')
    b.set(4, 2, 4, 'minecraft:hopper[enabled=true,facing=down]')
    for (x, z) in ((1, 1), (1, 2), (2, 1), (6, 7), (7, 7)):
        b.set(x, 0, z, 'minecraft:white_wool')
    b.set(1, 1, 1, 'minecraft:white_wool')
    for (x, z) in ((6, 1), (1, 6), (2, 6)):
        b.set(x, 0, z, 'minecraft:barrel[facing=up,open=false]')
    b.set(1, 0, 4, 'minecraft:hay_block[axis=y]')
    b.set(1, 1, 4, 'minecraft:hay_block[axis=y]')
    b.set(6, 0, 4, 'minecraft:composter[level=0]')
    decor.shelf(b, 7, 2, 4, 'west', Style(wood='oak'), ['bread', 'wheat', 'bread'])
    decor.shelf(b, 7, 2, 5, 'west', Style(wood='oak'), ['sugar', 'egg', 'wheat_seeds'])
    b.set(3, 0, 1, 'minecraft:crafting_table')
    b.set(7, 0, 1, 'minecraft:lectern[facing=west,has_book=true,powered=false]')
    b.mark(7, 0, 1, book=True)
    b.chest(7, 0, 2, 'west', loot='village/village_plains_house')
    b.ladder(1, 7, 0, H - 1, 'east')
    decor.ceiling_lamp(b, 3, H - 1, 6, st)
    b.set(2, H, 2, 'minecraft:barrel[facing=up,open=false]')
    b.set(3, H, 2, 'minecraft:hay_block[axis=y]')
    b.bed(6, H, 1, 'north', 'white')
    decor.ceiling_lamp(b, 4, 2 * H - 1, 4, st)
    b.sign(4, 3, z1 + 1, ['MILL', 'Flour & Feed', '', ''], facing='south', wall=True)
    b.npc('miller', 4, 0, 6, 'north')
    b.anchor('door', 4, 0, z1 + 1, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.attic = 2 * H
    b.connect()
    return b


def riverboat_landing(seed=372):
    """A riverboat landing: a dock of planks on piles along the bank (its river side south), a
    sternwheeler moored at it: two white decks, its pilot house, its twin stacks, the red wheel
    at its stern; a ticket booth, benches, lamps."""
    b = Build('riverboat_landing', seed)
    st = Style(wood='spruce', cloth='red')
    L = 24
    for x in range(0, L):
        for z in (0, 1, 2):
            b.set(x, -1, z, 'minecraft:spruce_planks')
        if x % 4 == 0:
            b.set(x, -1, 3, 'minecraft:spruce_log[axis=y]')
            b.piles[(x, 3)] = 'minecraft:spruce_log[axis=y]'
            b.set(x, 0, 3, 'minecraft:spruce_fence')
    # The ticket booth and benches.
    b.walls(1, -2, 3, 0, 0, 2, 'minecraft:spruce_planks')
    b.set(2, 1, 0, 'minecraft:glass_pane')
    b.fill(0, 3, -3, 4, 3, 1, 'minecraft:spruce_slab[type=bottom,waterlogged=false]')
    b.door(2, 0, -2, 'north', 'minecraft:spruce_door')
    b.set(2, 0, -1, 'minecraft:air')
    decor.bench(b, 8, 0, 0, 'south', st, length=3)
    decor.bench(b, 14, 0, 0, 'south', st, length=3)
    for x in (6, 12, 18):
        decor.lamp_post(b, x, 0, 0, Style(wood='dark_oak', stone='stone_brick'), kind='fence', h=2)
    # The boat: a hull of white, two decks, the wheel at its stern (west end).
    bx0, bz0 = 3, 5
    BL, BW = 18, 5
    for x in range(bx0, bx0 + BL):
        for z in range(bz0, bz0 + BW):
            b.set(x, -2, z, 'minecraft:white_concrete')
            b.set(x, -1, z, 'minecraft:spruce_planks')
            if z in (bz0, bz0 + BW - 1) or x in (bx0 + BL - 1,):
                b.set(x, 0, z, 'minecraft:white_concrete' if x % 2 else 'minecraft:spruce_fence')
    for z in range(bz0 + 1, bz0 + BW - 1):
        b.set(bx0 + BL, -1, z, 'minecraft:white_concrete')
    for x in range(bx0 + 2, bx0 + BL - 3):
        for z in range(bz0, bz0 + BW):
            b.set(x, 3, z, 'minecraft:white_concrete' if z in (bz0, bz0 + BW - 1) else 'minecraft:spruce_planks')
    for x in range(bx0 + 2, bx0 + BL - 3, 3):
        for z in (bz0, bz0 + BW - 1):
            b.column(x, z, 0, 2, 'minecraft:white_concrete')
    for x in range(bx0 + 2, bx0 + BL - 3):
        for z in (bz0, bz0 + BW - 1):
            b.set(x, 4, z, 'minecraft:white_concrete' if x % 2 else 'minecraft:iron_bars')
    b.walls(bx0 + 6, bz0 + 1, bx0 + 9, bz0 + 3, 4, 5, 'minecraft:white_concrete')
    b.walls(bx0 + 6, bz0 + 1, bx0 + 9, bz0 + 3, 5, 5, 'minecraft:glass_pane')
    b.fill(bx0 + 6, 6, bz0 + 1, bx0 + 9, 6, bz0 + 3, 'minecraft:red_concrete')
    b.door(bx0 + 7, 4, bz0 + 3, 'north', 'minecraft:spruce_door') if False else None
    for z in (bz0 + 1, bz0 + 3):
        b.column(bx0 + 12, z, 4, 9, 'minecraft:black_concrete')
        b.set(bx0 + 12, 10, z, 'minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]')
    # The wheel at the stern.
    wx = bx0 - 1
    for y in range(-2, 4):
        for z in range(bz0, bz0 + BW):
            b.set(wx, y, z, 'minecraft:red_concrete' if (y + z) % 2 == 0 or y in (-2, 3) else 'minecraft:air')
            b.set(wx - 1, y, z, 'minecraft:red_concrete' if y in (-2, 3) else 'minecraft:air')
    b.set(bx0 + 4, 0, bz0 + 2, 'minecraft:barrel[facing=up,open=false]')
    b.set(bx0 + 14, 0, bz0 + 2, 'minecraft:chest[facing=north,type=single,waterlogged=false]')
    b.set(bx0 + 10, 2, bz0 + 2, 'minecraft:lantern[hanging=true,waterlogged=false]')
    for x in range(bx0, bx0 + 3):
        b.set(x, -1, 3, 'minecraft:spruce_planks')
        b.set(x, -1, 4, 'minecraft:spruce_planks')
    b.npc('riverboat_captain', bx0 + 7, 0, bz0 + 2, 'north')
    b.npc('photographer', 10, 0, 1, 'south')
    b.anchor('door', 12, 0, -4, 'north')
    b.foundation = None
    b.kind = 'open'
    b.auto_air = True
    b.connect()
    return b


# --- the Everglades ---------------------------------------------------------------------------
def chickee(seed=381, name='chickee', cook=False, w=6, d=5):
    """A chickee: a platform raised a block on cypress posts, open on all sides under its roof of
    palmetto thatch; mats and a hammock on it (or, for the cook chickee, its log fire)."""
    b = Build(name, seed)
    st = Style(wood='jungle', cloth='orange')
    x1, z1 = w - 1, d - 1
    for (x, z) in ((0, 0), (x1, 0), (0, z1), (x1, z1), (w // 2, 0), (w // 2, z1)):
        b.column(x, z, 0, 3, 'minecraft:stripped_spruce_log[axis=y]')
    if not cook:
        for x in range(0, w):
            for z in range(0, d):
                if b.get(x, 0, z) is None:
                    b.set(x, 0, z, 'minecraft:bamboo_slab[type=top,waterlogged=false]')
        b.set(1, 1, 1, 'minecraft:orange_carpet')
        b.set(2, 1, 1, 'minecraft:red_carpet')
        b.set(1, 1, 2, 'minecraft:yellow_carpet')
        b.set(x1 - 1, 1, z1 - 1, 'minecraft:barrel[facing=up,open=false]')
        b.bed(x1 - 1, 1, 1, 'north', 'orange')
        b.set(w // 2, 0, z1 + 1, 'minecraft:bamboo_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
    else:
        for x in range(1, x1):
            for z in range(1, z1):
                b.set(x, -1, z, 'minecraft:coarse_dirt')
        b.set(w // 2, 0, d // 2, 'minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]')
        for dx in (-1, 1):
            b.set(w // 2 + dx, 0, d // 2, 'minecraft:spruce_log[axis=x]')
        b.set(1, 0, 1, 'minecraft:barrel[facing=up,open=false]')
        decor.amphorae(b, [(x1 - 1, 1)], 0)
    for i in range(0, 3):
        lo_x, hi_x = -1 + i, w - i
        yy = 4 + i
        for x in range(lo_x, hi_x + 1):
            b.set(x, yy, -1 + i, 'minecraft:bamboo_mosaic_stairs[facing=south,half=bottom,shape=straight,waterlogged=false]')
            b.set(x, yy, d - i, 'minecraft:bamboo_mosaic_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
        for z in range(-1 + i, d - i + 1):
            if z0_ok(i, z, d):
                b.set(lo_x, yy, z, 'minecraft:bamboo_mosaic_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]')
                b.set(hi_x, yy, z, 'minecraft:bamboo_mosaic_stairs[facing=west,half=bottom,shape=straight,waterlogged=false]')
    for x in range(1, w - 1):
        b.set(x, 7, d // 2, 'minecraft:hay_block[axis=x]')
    for x in range(0, w):
        for z in range(0, d):
            if b.get(x, 4, z) is None:
                b.set(x, 4, z, 'minecraft:bamboo_planks') if x in (0, x1) or z in (0, z1) else None
    for z in range(0, d):
        b.set(w // 2, 4, z, 'minecraft:stripped_spruce_log[axis=z]')
    b.set(w // 2, 3, d // 2, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.anchor('door', w // 2, 0, d + 1, 'south')
    b.foundation = None
    b.kind = 'open'
    b.connect()
    return b


def z0_ok(i, z, d):
    return True


def dugout(seed=382):
    b = Build('dugout_canoe', seed)
    for z in range(0, 7):
        b.set(0, 0, z, 'minecraft:stripped_spruce_log[axis=z]' if z in (0, 6) else 'minecraft:spruce_slab[type=bottom,waterlogged=false]')
    b.set(0, 0, 3, 'minecraft:spruce_trapdoor[facing=north,half=bottom,open=false,powered=false,waterlogged=false]')
    b.set(1, 0, 4, 'minecraft:spruce_fence')
    b.kind = 'open'
    b.foundation = None
    b.connect()
    return b


def ranger_station(seed=383):
    """A ranger station on stilts over the marsh's edge (its water side south): a board house
    with a screened porch round it, the radio mast, a dock with an airboat (its great fan
    behind it), a boardwalk out, a sign."""
    b = Build('ranger_station', seed)
    st = Style(wood='spruce', stone='cobblestone', cloth='green', bed='green')
    W, D = 9, 7
    x1, z1 = W - 1, D - 1
    F = 2
    for x in range(-1, W + 1):
        for z in range(-1, D + 1):
            b.set(x, F - 1, z, 'minecraft:spruce_planks')
    for (x, z) in ((-1, -1), (W, -1), (-1, D), (W, D), (3, -1), (3, D)):
        b.column(x, z, -1, F - 2, 'minecraft:spruce_log[axis=y]')
        b.piles[(x, z)] = 'minecraft:spruce_log[axis=y]'
    for x in range(-1, W + 1):
        for z in range(-1, D + 1):
            if x in (-1, W) or z in (-1, D):
                b.set(x, F, z, 'minecraft:spruce_fence')
    b.walls(0, 0, x1, z1, F, F + 2, 'minecraft:green_terracotta')
    for x, z in ((0, 0), (x1, 0), (0, z1), (x1, z1)):
        b.column(x, z, F, F + 2, 'minecraft:spruce_log[axis=y]')
    b.clear(1, F, 1, x1 - 1, F + 5, z1 - 1)
    b.door(4, F, z1, 'south', 'minecraft:spruce_door')
    b.set(4, F, D, 'minecraft:air')
    for x in (2, 6):
        b.window(x, F + 1, z1, 'south')
        b.window(x, F + 1, 0, 'north')
    b.window(0, F + 1, 3, 'west')
    b.gable_roof(-1, -1, W, D, F + 3, 'x', 'minecraft:waxed_weathered_cut_copper_stairs', 'minecraft:waxed_weathered_cut_copper_slab', gable='minecraft:spruce_planks', overhang=0)
    b.fill(1, F + 2, 1, x1 - 1, F + 2, z1 - 1, 'minecraft:air')
    for x in range(1, x1):
        b.set(x, F + 2, 3, 'minecraft:stripped_spruce_log[axis=x]')
    # The steps up from the ground at the back (north), the inside.
    for i in range(F):
        b.set(4, i, -2 - (F - 1 - i), 'minecraft:spruce_stairs[facing=south,half=bottom,shape=straight,waterlogged=false]')
    b.set(4, F, -1, 'minecraft:air')
    b.bed(1, F, 1, 'north', 'green')
    b.set(7, F, 1, 'minecraft:lectern[facing=south,has_book=true,powered=false]')
    b.mark(7, F, 1, book=True)
    b.set(6, F, 1, 'minecraft:cartography_table')
    b.set(7, F, 4, 'minecraft:barrel[facing=west,open=false]')
    b.set(7, F + 1, 4, 'minecraft:dropper[facing=west,triggered=false]')
    decor.table(b, 3, F, 3, st)
    decor.chair(b, 2, F, 3, 'east', st)
    b.set(4, F + 1, 3, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.set(1, F, 5, 'minecraft:potted_fern')
    b.column(W + 2, 0, 0, 12, 'minecraft:iron_bars')
    b.set(W + 2, 13, 0, 'minecraft:lightning_rod[facing=up,powered=false,waterlogged=false]')
    # The dock and the airboat.
    for z in range(D + 1, D + 9):
        for x in (3, 4, 5):
            b.set(x, F - 1, z, 'minecraft:spruce_planks')
        if z % 3 == 0:
            b.piles[(2, z)] = 'minecraft:spruce_log[axis=y]'
            b.set(2, F - 1, z, 'minecraft:spruce_log[axis=y]')
    for x in range(6, 10):
        for z in range(D + 2, D + 6):
            b.set(x, F - 2, z, 'minecraft:light_gray_concrete')
    b.set(7, F - 1, D + 3, 'minecraft:spruce_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]')
    b.column(8, D + 5, F - 1, F + 1, 'minecraft:iron_bars')
    for (dy, dx) in ((1, 0), (0, 1), (2, 1), (1, 2)):
        b.set(7 + dx, F - 1 + dy, D + 6, 'minecraft:iron_bars')
    b.set(8, F, D + 6, 'minecraft:dark_oak_slab[type=bottom,waterlogged=false]')
    b.sign(4, F, D + 9, ['EVERGLADES', 'Ranger Station', '', ''], rotation=0, wall=False) if False else None
    b.npc('airboat_guide', 4, F, D + 6, 'east')
    b.npc('ranger', 3, F, 4, 'south')
    b.anchor('door', 4, 0, -4, 'north')
    b.foundation = None
    b.attic = F + 2
    b.connect()
    return b


# --- Muldrow Glacier --------------------------------------------------------------------------
def base_camp_tent(seed, colour='yellow', name='climber_tent'):
    """A climbers' tent on the ice: a ridge tent, a wall of snow blocks on its windward side,
    ice axes and skis stuck in the snow."""
    t = parts.ridge_tent(seed, 5, colour, name=name)
    b = Build(name, seed)
    b.place(t, 0, 0, 0)
    for z in range(-1, 6):
        b.set(-1, 0, z, 'minecraft:snow_block')
        if z % 2 == 0:
            b.set(-1, 1, z, 'minecraft:snow_block')
    for x in range(-1, 8):
        b.set(x, 0, -2, 'minecraft:snow_block')
    b.set(8, 0, 2, 'minecraft:end_rod[facing=up]')
    b.set(8, 0, 4, 'minecraft:end_rod[facing=up]')
    b.anchors = t.anchors
    b.kind = 'open'
    b.foundation = 'minecraft:packed_ice'
    b.connect()
    return b


def cook_tent(seed=391):
    """The cook tent: a big dome of canvas over a table and stoves, supplies stacked round."""
    b = Build('cook_tent', seed)
    W = 7
    for x in range(0, W):
        for z in range(0, W):
            dx, dz = x - 3, z - 3
            d = (dx * dx + dz * dz) ** 0.5
            if d <= 3.4:
                b.set(x, -1, z, 'minecraft:white_wool' if d > 2.4 else 'minecraft:light_gray_carpet') if False else None
                h = 3 if d < 1.5 else 2 if d < 2.5 else 1
                if d > 2.4:
                    for y in range(0, h):
                        b.set(x, y, z, 'minecraft:red_wool')
                else:
                    for y in range(0, h + 1):
                        b.set(x, y, z, 'minecraft:air')
                b.set(x, h, z, 'minecraft:red_wool') if d <= 2.4 else None
    b.set(3, 0, 6, 'minecraft:air')
    b.set(3, 1, 6, 'minecraft:air')
    b.set(3, 0, 5, 'minecraft:air')
    b.set(2, 0, 2, 'minecraft:furnace[facing=south,lit=true]')
    b.set(4, 0, 2, 'minecraft:barrel[facing=up,open=false]')
    b.set(3, 0, 3, 'minecraft:spruce_fence')
    b.set(3, 1, 3, 'minecraft:spruce_pressure_plate[powered=false]')
    b.set(2, 0, 4, 'minecraft:spruce_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]')
    b.set(4, 0, 4, 'minecraft:chest[facing=west,type=single,waterlogged=false]')
    b.mark(4, 0, 4, loot='minecraft:chests/igloo_chest')
    b.set(3, 2, 3, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.anchor('door', 3, 0, 7, 'south')
    b.kind = 'open'
    b.foundation = 'minecraft:packed_ice'
    b.connect()
    return b


def ski_plane(seed=392):
    """A bush pilot's ski plane parked on the glacier: a red fuselage, white wings, skis."""
    b = Build('ski_plane', seed)
    for z in range(0, 8):
        b.set(3, 1, z, 'minecraft:red_concrete')
        if 1 <= z <= 3:
            b.set(3, 2, z, 'minecraft:light_blue_stained_glass' if z < 3 else 'minecraft:red_concrete')
    for x in range(0, 7):
        b.set(x, 3, 2, 'minecraft:white_concrete')
    for x in range(2, 5):
        b.set(x, 2, 7, 'minecraft:white_concrete')
    b.set(3, 3, 7, 'minecraft:red_concrete')
    b.set(3, 1, -1, 'minecraft:iron_block')
    b.set(3, 2, -1, 'minecraft:dark_oak_fence')
    for x in (2, 4):
        b.set(x, 0, 2, 'minecraft:iron_bars')
        b.set(x, -1, 1, 'minecraft:smooth_quartz_slab[type=top,waterlogged=false]') if False else None
    b.kind = 'open'
    b.foundation = None
    b.connect()
    return b


def supply_cache(seed=393):
    b = Build('supply_cache', seed)
    for (x, y, z) in ((0, 0, 0), (1, 0, 0), (0, 0, 1), (0, 1, 0)):
        b.set(x, y, z, 'minecraft:barrel[facing=up,open=false]')
    b.chest(1, 0, 1, 'south', loot='igloo_chest')
    b.set(2, 0, 0, 'minecraft:red_banner[rotation=0]')
    b.kind = 'open'
    b.foundation = 'minecraft:packed_ice'
    return b


def claim_cabin(seed=394):
    """A gold-claim cabin: a tiny log cabin under a sod roof, its cache on stilts (a box of logs
    on four poles, its ladder), the sluice box in the creek, a rocker, a sled."""
    b = parts.log_cabin(seed, 5, 5, wood='spruce', roof='shingle', porch=False, chimney=False, name='claim_cabin', bed='brown', cloth='brown')
    for (x, yy, z), s in list(b.blocks.items()):
        if yy >= 4 and 'dark_oak_stairs' in s:
            pass
    # The cache on stilts.
    for (x, z) in ((8, 0), (10, 0), (8, 2), (10, 2)):
        b.column(x, z, 0, 3, 'minecraft:spruce_log[axis=y]')
    for x in range(8, 11):
        for z in range(0, 3):
            b.set(x, 4, z, 'minecraft:spruce_planks')
            b.set(x, 5, z, 'minecraft:spruce_log[axis=x]' if z in (0, 2) else 'minecraft:barrel[facing=up,open=false]')
    b.set(9, 6, 1, 'minecraft:spruce_slab[type=bottom,waterlogged=false]')
    for x in range(8, 11):
        for z in range(0, 3):
            b.put(x, 6, z, 'minecraft:spruce_slab[type=bottom,waterlogged=false]')
    for y in range(0, 4):
        b.set(9, y, 3, 'minecraft:ladder[facing=south,waterlogged=false]') if False else None
    # The sluice: a trough of planks with water in it, riffles of slabs.
    for x in range(-6, -1):
        b.set(x, -1, 3, 'minecraft:water')
        b.set(x, -2, 3, 'minecraft:spruce_planks')
        b.set(x, -1, 2, 'minecraft:spruce_planks')
        b.set(x, -1, 4, 'minecraft:spruce_planks')
    b.set(-7, -1, 3, 'minecraft:spruce_planks')
    b.set(-1, -1, 3, 'minecraft:spruce_planks')
    b.set(-4, 0, 1, 'minecraft:cauldron')
    b.set(-2, 0, 6, 'minecraft:spruce_trapdoor[facing=south,half=bottom,open=false,powered=false,waterlogged=false]')
    b.npc('prospector', 2, 0, 6, 'north')
    b.connect()
    return b
