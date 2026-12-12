"""Structures of the islands and of Africa: the Polynesian village and its marae; the Bateke
savanna village and research camp; Ghoufi's cliff houses and the fortified granary of the
Abiod; the Assekrem hermitage and a Tuareg camp in the Ahaggar; Karisoke's gorilla camp and a
fishing village on Lake Kivu."""
from kit import Build, SIDES, OPPOSITE, with_props
import decor
from decor import Style
import parts
from asia import curved_hip

THATCH = ('minecraft:bamboo_mosaic_stairs', 'minecraft:bamboo_mosaic_slab')


# --- Polynesia ------------------------------------------------------------------------------
def fale(seed=501, w=7, d=5, name='fale', big=False):
    """A fale: a platform of coral stone a step high, posts all round it (no walls: its sides
    open to the breeze, mats rolled under the eaves), a high hipped roof of thatch; mats and
    tapa cloth inside, a chest, a lamp; for the meeting house, a ring of posts and its kava bowl."""
    b = Build(name, seed)
    st = Style(wood='jungle', cloth='brown')
    x1, z1 = w - 1, d - 1
    for x in range(-1, w + 1):
        for z in range(-1, d + 1):
            b.set(x, -1, z, b.mix(('minecraft:smooth_sandstone', 3), ('minecraft:calcite', 1), ('minecraft:bone_block[axis=y]', 1))())
    for x in range(0, w):
        for z in range(0, d):
            b.set(x, 0, z, 'minecraft:smooth_sandstone_slab[type=bottom,waterlogged=false]')
    for x in range(0, w, 2 if not big else 2):
        for z in (0, z1):
            b.column(x, z, 0, 3, 'minecraft:stripped_jungle_log[axis=y]')
    for z in range(0, d, 2):
        for x in (0, x1):
            b.column(x, z, 0, 3, 'minecraft:stripped_jungle_log[axis=y]')
    for x in range(0, w):
        for z in (0, z1):
            b.set(x, 4, z, 'minecraft:jungle_log[axis=x]')
    for z in range(0, d):
        for x in (0, x1):
            b.set(x, 4, z, 'minecraft:jungle_log[axis=z]')
    top = curved_hip(b, 0, 0, x1, z1, 5, THATCH[0], THATCH[1], overhang=1, body='minecraft:hay_block[axis=y]', lift=False)
    for x in range(1, x1):
        b.set(x, 4, d // 2, 'minecraft:stripped_jungle_log[axis=x]')
    # Mats rolled under the eaves (between some posts), mats and tapa inside.
    for x in range(1, x1, 2):
        b.set(x, 3, 0, 'minecraft:brown_wool' if b.rnd.random() < 0.5 else 'minecraft:air')
    for x in range(1, x1):
        for z in range(1, z1):
            b.set(x, 1, z, 'minecraft:air')
    decor.rug(b, 1, 1, x1 - 1, z1 - 1, 1, 'brown', 'orange') if False else None
    for x in range(1, x1):
        for z in range(1, z1):
            b.set(x, 1, z, 'minecraft:brown_carpet' if (x + z) % 2 else 'minecraft:orange_carpet')
    if big:
        b.set(w // 2, 1, d // 2, 'minecraft:water_cauldron[level=2]')
        for (x, z) in ((2, 1), (w - 3, 1), (2, z1 - 1), (w - 3, z1 - 1)):
            b.set(x, 1, z, 'minecraft:jungle_stairs[facing=%s,half=bottom,shape=straight,waterlogged=false]' % ('south' if z == 1 else 'north'))
        decor.banner(b, 1, 3, 2, 'east', 'brown', [('white', 'triangles_bottom'), ('black', 'rhombus')])
        b.npc('chief', w // 2, 1, 1, 'south')
    else:
        b.bed(x1 - 1, 1, 1, 'north', 'white')
        b.chest(1, 1, 1, 'south')
        b.set(1, 1, z1 - 1, 'minecraft:decorated_pot[cracked=false,facing=south,waterlogged=false]')
    b.set(w // 2, 3, d // 2, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.anchor('door', w // 2, 0, d + 1, 'south')
    b.foundation = 'minecraft:smooth_sandstone'
    b.kind = 'open'
    b.attic = 4
    b.connect()
    return b


def outrigger(seed=502):
    """An outrigger canoe drawn up on the beach: its hull, the float out to one side on its booms,
    a paddle."""
    b = Build('outrigger', seed)
    for z in range(0, 9):
        b.set(0, 0, z, 'minecraft:stripped_jungle_log[axis=z]' if z in (0, 8) else 'minecraft:jungle_slab[type=bottom,waterlogged=false]')
        b.set(0, -1, z, None)
    for z in (2, 6):
        for x in (1, 2, 3):
            b.set(x, 1, z, 'minecraft:jungle_fence')
    for z in range(1, 8):
        b.set(3, 0, z, 'minecraft:stripped_bamboo_block[axis=z]')
    b.set(0, 1, 4, 'minecraft:jungle_fence')
    b.kind = 'open'
    b.foundation = None
    b.connect()
    return b


def tiki(seed=503):
    """A tiki: a carved figure of wood, its face cut in."""
    b = Build('tiki', seed)
    b.set(0, -1, 0, 'minecraft:smooth_sandstone')
    b.set(0, 0, 0, 'minecraft:stripped_jungle_log[axis=y]')
    b.set(0, 1, 0, 'minecraft:jungle_wood[axis=y]')
    b.set(0, 2, 0, 'minecraft:carved_pumpkin[facing=south]')
    b.set(0, 3, 0, 'minecraft:jungle_trapdoor[facing=south,half=bottom,open=false,powered=false,waterlogged=false]')
    b.kind = 'open'
    return b


def umu(seed=504):
    """An umu, the earth oven: a ring of stones, the fire in its pit, baskets of food beside it."""
    b = Build('umu', seed)
    for (x, z) in b.disc_cells(1, 1, 1.5):
        b.set(x, 0, z, 'minecraft:cobblestone_slab[type=bottom,waterlogged=false]' if (x, z) != (1, 1) else 'minecraft:campfire[facing=north,lit=true,signal_fire=false,waterlogged=false]')
    b.set(3, 0, 1, 'minecraft:composter[level=0]')
    b.set(3, 0, 2, 'minecraft:barrel[facing=up,open=false]')
    b.kind = 'open'
    b.foundation = None
    return b


def palm_piece(seed=505, h=7):
    return parts.tree_piece(f'coconut_palm_{h}', seed, parts.palm, h, lean=(1, 0), ground='minecraft:sand')


def marae(seed=511):
    """A marae: the ahu (a platform of black volcanic stone in steps) at its head, upright stones
    standing before it, a paved court bounded by a low wall, a tiki at its corners, offerings."""
    b = Build('marae', seed)
    bas = b.mix(('minecraft:polished_basalt[axis=y]', 2), ('minecraft:basalt[axis=y]', 2), ('minecraft:blackstone', 1), ('minecraft:tuff', 1))
    W, D = 17, 13
    x1, z1 = W - 1, D - 1
    for x in range(0, W):
        for z in range(0, D):
            b.set(x, -1, z, b.mix(('minecraft:gravel', 2), ('minecraft:smooth_basalt', 1), ('minecraft:tuff', 1))())
            if x in (0, x1) or z in (0, z1):
                if not (z == z1 and 7 <= x <= 9):
                    b.set(x, 0, z, bas())
    # The ahu: three steps of stone along the north end.
    for k, (z0, z1_) in enumerate(((1, 3), (1, 2), (1, 1))):
        for x in range(2 + k, x1 - 1 - k):
            for z in range(z0, z1_ + 1):
                b.set(x, k, z, bas())
    for x in range(3, x1 - 2, 3):
        b.column(x, 4, 0, 1, 'minecraft:polished_basalt[axis=y]')
        b.set(x, 2, 4, 'minecraft:polished_blackstone_slab[type=bottom,waterlogged=false]')
    for (x, z) in ((1, 1), (x1 - 1, 1)):
        b.set(x, 0, z, 'minecraft:stripped_jungle_log[axis=y]')
        b.set(x, 1, z, 'minecraft:carved_pumpkin[facing=south]')
    for x in (6, 10):
        b.set(x, 3, 1, 'minecraft:flower_pot') if False else None
    b.set(8, 3, 1, 'minecraft:candle[candles=3,lit=false,waterlogged=false]')
    for (x, z) in ((5, 8), (11, 8), (8, 6)):
        b.set(x, 0, z, 'minecraft:decorated_pot[cracked=false,facing=north,waterlogged=false]')
    b.npc('wayfinder', 8, 0, 9, 'north')
    b.anchor('door', 8, 0, D, 'south')
    b.foundation = 'minecraft:blackstone'
    b.kind = 'open'
    b.connect()
    return b


# --- Bateke: the savanna village and the research camp -------------------------------------
def bateke_hut(seed=521):
    return parts.round_hut(seed, 3.0, roof='thatch', name='bateke_hut', colour='orange',
                           plaster=Build('x', seed).mix(('minecraft:packed_mud', 2), ('minecraft:mud_bricks', 1), ('minecraft:terracotta', 1)))


def granary_hut(seed=522):
    return parts.round_hut(seed, 2.0, roof='thatch', name='raised_granary', inside='store', hearth=False, stilts=2)


def palaver_tree(seed=523):
    """The palaver tree: a great spreading tree at the village's heart, benches of logs round
    it, where the elders sit."""
    b = Build('palaver_tree', seed)
    b.set(0, -1, 0, 'minecraft:grass_block')
    for y in range(0, 4):
        for (dx, dz) in ((0, 0), (1, 0), (0, 1), (1, 1)):
            b.set(dx, y, dz, 'minecraft:acacia_wood[axis=y]' if y < 3 else 'minecraft:acacia_log[axis=y]')
    leaf = 'minecraft:acacia_leaves[distance=1,persistent=true,waterlogged=false]'
    for dx in range(-5, 7):
        for dz in range(-5, 7):
            r = ((dx - 0.5) ** 2 + (dz - 0.5) ** 2) ** 0.5
            if r <= 6:
                b.set(dx, 5, dz, leaf if b.rnd.random() < 0.9 else 'minecraft:air')
            if r <= 4:
                b.set(dx, 6, dz, leaf)
    for (dx, dz) in ((2, 2), (-1, -1), (2, -1), (-1, 2)):
        b.set(dx, 4, dz, 'minecraft:acacia_log[axis=y]')
    st = Style(wood='acacia')
    for (x, z, f) in ((-2, 0, 'east'), (-2, 1, 'east'), (3, 0, 'west'), (3, 1, 'west'), (0, -2, 'south'), (1, -2, 'south'), (0, 3, 'north'), (1, 3, 'north')):
        b.set(x, 0, z, 'minecraft:stripped_acacia_log[axis=%s]' % ('z' if f in ('east', 'west') else 'x'))
    b.npc('elder', 0, 0, 4, 'north')
    b.kind = 'open'
    b.foundation = 'minecraft:dirt'
    b.auto_air = False
    return b


def drying_rack(seed=524):
    b = Build('drying_rack', seed)
    for x in (0, 4):
        b.column(x, 0, 0, 1, 'minecraft:bamboo_fence')
    for x in range(0, 5):
        b.set(x, 2, 0, 'minecraft:bamboo_slab[type=bottom,waterlogged=false]')
    for x in range(1, 4):
        b.set(x, 1, 0, 'minecraft:hanging_roots')
    b.kind = 'open'
    b.foundation = None
    return b


def cassava(seed=525):
    return __import__('americas').garden_patch(seed, name='cassava_field', kinds=('potatoes', 'beetroots', 'carrots'), fence='minecraft:bamboo_fence')


def research_tent(seed=531, colour='green', name='field_tent'):
    b = parts.ridge_tent(seed, 5, colour, name=name)
    return b


def lab_tent(seed=532):
    """The field lab: a big tent of khaki over benches of samples and a microscope, crates."""
    b = parts.flat_tent(seed, 9, 7, colour='lime', name='lab_tent', open_sides=('south',), rugs=('green', 'lime'))
    b.set(2, 0, 2, 'minecraft:spruce_slab[type=top,waterlogged=false]')
    b.set(2, 1, 2, 'minecraft:brewing_stand[has_bottle_0=true,has_bottle_1=false,has_bottle_2=true]')
    b.set(3, 0, 2, 'minecraft:spruce_slab[type=top,waterlogged=false]')
    b.set(3, 1, 2, 'minecraft:spyglass') if False else None
    b.set(6, 0, 2, 'minecraft:cartography_table')
    b.set(6, 0, 4, 'minecraft:barrel[facing=up,open=false]')
    b.set(7, 0, 4, 'minecraft:barrel[facing=up,open=false]')
    b.npc('ecologist', 4, 0, 3, 'south')
    b.connect()
    return b


def weather_mast(seed=533):
    b = Build('weather_mast', seed)
    b.column(0, 0, 0, 6, 'minecraft:iron_bars')
    b.set(0, 7, 0, 'minecraft:lightning_rod[facing=up,powered=false,waterlogged=false]')
    b.set(-1, 6, 0, 'minecraft:end_rod[facing=west]')
    b.set(1, 6, 0, 'minecraft:end_rod[facing=east]')
    b.set(1, 0, 1, 'minecraft:daylight_detector[inverted=false,power=0]')
    b.set(-1, 0, 1, 'minecraft:daylight_detector[inverted=false,power=0]')
    b.kind = 'open'
    b.foundation = None
    return b


# --- Abiod: Ghoufi and the granary ------------------------------------------------------------
def ghoufi(seed=541):
    """Ghoufi's cliff houses: dwellings of stone and mud brick stacked up the gorge's wall on
    terraces, flat-roofed behind parapets, their doors and little windows dark; stairs of stone
    from terrace to terrace; palms and gardens by the stream below. Its back into the slope."""
    b = Build('ghoufi', seed)
    stone = b.mix(('minecraft:mud_bricks', 2), ('minecraft:packed_mud', 2), ('minecraft:cobblestone', 1), ('minecraft:terracotta', 1))
    st = Style(wood='jungle', stone='mud_brick', cloth='red', bed='red')
    # Three terraces, each 4 higher and set back (north) 6 from the one below.
    levels = [(0, 0), (4, -6), (8, -12)]
    for li, (y0, z0) in enumerate(levels):
        # The terrace: its walk of beaten earth, the wall holding it, air above.
        for x in range(-1, 24):
            for z in range(z0 - 5, z0 + 2):
                for y in range(-1, y0):
                    b.set(x, y, z, stone())
                b.set(x, y0 - 1, z, 'minecraft:packed_mud' if z > z0 - 5 else stone())
                for y in range(y0, y0 + 7):
                    if b.get(x, y, z) is None:
                        b.set(x, y, z, 'minecraft:air')
        # Houses on it.
        for hi, hx in enumerate((1, 9, 16)):
            if li == 2 and hi == 2:
                continue
            x0, x1 = hx, hx + 5
            zb0, zb1 = z0 - 5, z0 - 1
            b.walls(x0, zb0, x1, zb1, y0, y0 + 2, stone)
            b.clear(x0 + 1, y0, zb0 + 1, x1 - 1, y0 + 2, zb1 - 1)
            b.fill(x0, y0 + 3, zb0, x1, y0 + 3, zb1, 'minecraft:packed_mud')
            b.walls(x0, zb0, x1, zb1, y0 + 4, y0 + 4, 'minecraft:mud_brick_slab[type=bottom,waterlogged=false]')
            for y in range(y0 + 5, y0 + 7):
                for x in range(x0, x1 + 1):
                    for z in range(zb0, zb1 + 1):
                        if b.get(x, y, z) == 'minecraft:air' and li < 2:
                            pass
            for x in range(x0 + 1, x1):
                for z in range(zb0 + 1, zb1):
                    b.set(x, y0 + 4, z, 'minecraft:air') if b.get(x, y0 + 4, z) is None else None
            b.door(x0 + 2, y0, zb1, 'south', 'minecraft:jungle_door')
            b.set(x0 + 4, y0 + 1, zb1, 'minecraft:jungle_trapdoor[facing=south,half=bottom,open=true,powered=false,waterlogged=false]') if False else None
            b.set(x0 + 4, y0 + 1, zb1, 'minecraft:air')
            b.set(x0 + 4, y0 + 2, zb1, 'minecraft:iron_bars')
            b.set(x0 + 4, y0 + 1, zb1, 'minecraft:mud_bricks')
            b.set(x0 + 1, y0, zb0 + 1, 'minecraft:red_bed[facing=north,occupied=false,part=head]')
            b.set(x0 + 1, y0, zb0 + 2, 'minecraft:red_bed[facing=north,occupied=false,part=foot]')
            b.set(x1 - 1, y0, zb0 + 1, 'minecraft:loom[facing=west]' if hi == 0 else 'minecraft:barrel[facing=up,open=false]')
            decor.amphorae(b, [(x1 - 1, zb0 + 2)], y0)
            b.set(x0 + 3, y0, zb0 + 2, 'minecraft:red_carpet')
            b.set(x0 + 2, y0, zb0 + 2, 'minecraft:orange_carpet')
            b.set(x0 + 3, y0 + 2, zb0 + 2, 'minecraft:lantern[hanging=true,waterlogged=false]')
        # Stairs up to the next terrace at its east end.
        if li < 2:
            ny, nz = levels[li + 1]
            b.stairs(22, y0, z0 - 1, 'north', 4, 'minecraft:mud_brick_stairs', support='minecraft:mud_bricks')
    # Below the first terrace: the palm garden by the stream.
    for x in range(-1, 24):
        for z in range(2, 9):
            b.set(x, -1, z, 'minecraft:grass_block' if z < 7 else 'minecraft:coarse_dirt')
    for (x, z) in ((3, 5), (10, 4), (16, 6), (21, 4)):
        parts.date_palm(b, x, 0, z, 7)
    decor.crops(b, 6, 4, 8, 6, 0, kinds=('wheat', 'carrots'), water=False) if False else None
    b.npc('chaoui_farmer', 4, 0, 1, 'south')
    b.npc('beekeeper', 12, 4, -5, 'south')
    b.npc('carpet_weaver', 4, 8, -11, 'south')
    b.anchor('door', 11, 0, 9, 'south')
    b.pads = [(-1, 1, 23, 8)]
    # The gorge's wall the terraces are cut into, rising on behind the top one.
    for (y0, z0) in levels[1:]:
        b.hill_over(-1, z0 - 5, 23, z0 + 1, y0)
    b.hill_over(-1, levels[-1][1] - 8, 23, levels[-1][1] - 6, levels[-1][0] + 4)
    b.foundation = 'minecraft:mud_bricks'
    b.auto_air = False
    b.connect()
    return b


def agadir(seed=551):
    """A fortified granary (agadir, guelaa): a great square of mud brick round a court, its
    storerooms in tiers in the thickness of its walls (each its own little door of palm wood on
    the court), walks of beams along each tier, ladders up to them, a gate, crenels."""
    b = Build('agadir', seed)
    mud = b.mix(('minecraft:mud_bricks', 3), ('minecraft:packed_mud', 2), ('minecraft:terracotta', 1))
    S = 17
    x1 = z1 = S - 1
    H = 3
    tiers = 3
    top = tiers * H
    for x in range(0, S):
        for z in range(0, S):
            b.set(x, -1, z, 'minecraft:packed_mud')
            ring = min(x, z, x1 - x, z1 - z)
            if ring <= 3:
                for y in range(0, top + 1):
                    b.set(x, y, z, mud())
                if ring == 0 and (x + z) % 2 == 0:
                    b.set(x, top + 1, z, mud())
            else:
                for y in range(0, top + 2):
                    b.set(x, y, z, 'minecraft:air')
    # Storerooms: a door in ring 3 onto the court, the room in ring 2, its jar or barrel in ring 1.
    spots = [(5, 'n'), (8, 'n'), (11, 'n'), (5, 's'), (11, 's'), (5, 'w'), (11, 'w'), (5, 'e'), (11, 'e')]
    for tier in range(tiers):
        y0 = tier * H
        for (k, side) in spots:
            if side == 'n':
                door, room, back, f = (k, 3), (k, 2), (k, 1), 'south'
            elif side == 's':
                door, room, back, f = (k, z1 - 3), (k, z1 - 2), (k, z1 - 1), 'north'
            elif side == 'w':
                door, room, back, f = (3, k), (2, k), (1, k), 'east'
            else:
                door, room, back, f = (x1 - 3, k), (x1 - 2, k), (x1 - 1, k), 'west'
            b.door(door[0], y0, door[1], f, 'minecraft:jungle_door')
            b.set(room[0], y0, room[1], 'minecraft:air')
            b.set(room[0], y0 + 1, room[1], 'minecraft:air')
            if (k + tier) % 2:
                b.chest(back[0], y0, back[1], f, loot='village/village_desert_house' if tier == 0 else None, b='minecraft:barrel')
            else:
                b.set(back[0], y0, back[1], 'minecraft:decorated_pot[cracked=false,facing=north,waterlogged=false]')
    # Walks of palm beams round the court at each upper tier, ladders up to them.
    for tier in range(1, tiers):
        y0 = tier * H
        for x in range(4, x1 - 3):
            for z in range(4, z1 - 3):
                if min(x - 4, z - 4, x1 - 4 - x, z1 - 4 - z) == 0:
                    b.set(x, y0 - 1, z, 'minecraft:jungle_planks')
        b.ladder(7, 4 if tier == 1 else z1 - 4, y0 - H, y0 - 1, 'south' if tier == 1 else 'north')
    # The gate through the south wall.
    for z in range(z1 - 3, z1 + 1):
        for y in (0, 1, 2):
            b.set(8, y, z, 'minecraft:air')
    b.door(8, 0, z1, 'south', 'minecraft:jungle_door')
    b.set(8, 0, z1 - 3, 'minecraft:air')
    # The court: water jars, a lamp on each walk.
    b.set(6, 0, 6, 'minecraft:water_cauldron[level=3]')
    b.set(10, 0, 10, 'minecraft:water_cauldron[level=3]')
    for tier in range(tiers):
        b.set(5, tier * H, 4 if tier else 5, 'minecraft:lantern[hanging=false,waterlogged=false]') if tier == 0 else \
            b.set(6, tier * H, 4, 'minecraft:lantern[hanging=false,waterlogged=false]')
    # Its corner towers, a block proud of the walls and two over them, crenellated all round.
    for (cx, cz) in ((0, 0), (x1, 0), (0, z1), (x1, z1)):
        for x in range(cx - 1, cx + 2):
            for z in range(cz - 1, cz + 2):
                for y in range(-1, top + 3):
                    b.set(x, y, z, mud() if y >= 0 else 'minecraft:packed_mud')
                if (x, z) != (cx, cz):
                    b.set(x, top + 3, z, mud())
    # Palm beams through the walls, their ends jutting from the faces (as the Saharan granaries'
    # torons), in rows at each tier.
    for y in (2, 5, 8):
        for i in range(3, S - 3, 3):
            b.set(i, y, -1, 'minecraft:stripped_jungle_log[axis=z]')
            b.set(i, y, z1 + 1, 'minecraft:stripped_jungle_log[axis=z]') if i != 8 else None
            b.set(-1, y, i, 'minecraft:stripped_jungle_log[axis=x]')
            b.set(x1 + 1, y, i, 'minecraft:stripped_jungle_log[axis=x]')
    # Over the gate a lintel of palm wood; by it date palms and jars.
    b.fill(7, 3, z1 + 1, 9, 3, z1 + 1, 'minecraft:stripped_jungle_log[axis=x]')
    for (x, z, h) in ((3, z1 + 4, 7), (14, z1 + 5, 8)):
        b.set(x, -1, z, 'minecraft:coarse_dirt')
        parts.date_palm(b, x, 0, z, h)
    for (x, z) in ((6, z1 + 1), (10, z1 + 1), (11, z1 + 2)):
        b.set(x, 0, z, 'minecraft:decorated_pot[cracked=false,facing=south,waterlogged=false]')
        b.set(x, -1, z, 'minecraft:packed_mud')
    b.npc('granary_keeper', 8, 0, 9, 'south')
    b.anchor('door', 8, 0, z1 + 1, 'south')
    b.foundation = 'minecraft:mud_bricks'
    b.kind = 'work'
    b.dark_ok = True
    b.connect()
    return b


# --- the Ahaggar ----------------------------------------------------------------------------
def assekrem(seed=561):
    """The Assekrem hermitage: Charles de Foucauld's little house of dry stone on the summit, its
    chapel with a cross over the door, a terrace walled for the view of the peaks, a cairn."""
    b = Build('assekrem_hermitage', seed)
    st = Style(wood='spruce', stone='cobblestone', cloth='brown', bed='brown')
    rock = b.mix(('minecraft:andesite', 2), ('minecraft:cobblestone', 2), ('minecraft:tuff', 1), ('minecraft:basalt[axis=y]', 1), ('minecraft:granite', 1))
    for x in range(-3, 17):
        for z in range(-3, 12):
            b.set(x, -1, z, rock())
    # The house: two rooms under a flat roof.
    b.walls(0, 0, 8, 5, 0, 3, rock)
    b.clear(1, 0, 1, 7, 2, 4)
    b.fill(0, 3, 0, 8, 3, 5, 'minecraft:mud_bricks')
    b.fill(1, -1, 1, 7, -1, 4, 'minecraft:packed_mud')
    for z in range(1, 5):
        b.set(4, 0, z, rock()) if z != 3 else None
        b.set(4, 1, z, rock()) if z != 3 else None
        b.set(4, 2, z, rock())
    b.door(4, 0, 3, 'east', 'minecraft:spruce_door')
    b.door(2, 0, 5, 'south', 'minecraft:spruce_door')
    b.window(6, 1, 5, 'south')
    b.window(0, 1, 2, 'west')
    b.bed(1, 0, 1, 'north', 'brown')
    b.set(3, 0, 1, 'minecraft:lectern[facing=south,has_book=true,powered=false]')
    b.mark(3, 0, 1, book=True)
    decor.bookcase(b, 5, 0, 1, 'south', length=3, height=2)
    decor.table(b, 6, 0, 3, st, top='minecraft:candle[candles=1,lit=true,waterlogged=false]')
    decor.chair(b, 6, 0, 4, 'north', st)
    b.set(2, 2, 3, 'minecraft:lantern[hanging=true,waterlogged=false]')
    b.set(6, 2, 2, 'minecraft:lantern[hanging=true,waterlogged=false]')
    # The chapel beside it, a cross over its door.
    b.walls(10, 0, 14, 5, 0, 3, rock)
    b.clear(11, 0, 1, 13, 2, 4)
    b.fill(10, 3, 0, 14, 3, 5, 'minecraft:mud_bricks')
    b.fill(11, -1, 1, 13, -1, 4, 'minecraft:packed_mud')
    b.door(12, 0, 5, 'south', 'minecraft:spruce_door')
    b.column(12, 5, 4, 6, 'minecraft:spruce_fence') if False else None
    b.set(12, 4, 5, 'minecraft:stripped_spruce_log[axis=y]')
    b.set(12, 5, 5, 'minecraft:stripped_spruce_log[axis=y]')
    b.set(11, 5, 5, 'minecraft:stripped_spruce_log[axis=x]')
    b.set(13, 5, 5, 'minecraft:stripped_spruce_log[axis=x]')
    b.set(12, 6, 5, 'minecraft:stripped_spruce_log[axis=y]')
    b.set(12, 0, 1, 'minecraft:stone_bricks')
    b.set(12, 1, 1, 'minecraft:candle[candles=3,lit=true,waterlogged=false]')
    b.set(12, 2, 0, 'minecraft:yellow_stained_glass_pane')
    for z in (3,):
        decor.chair(b, 11, 0, z, 'north', st)
        decor.chair(b, 13, 0, z, 'north', st)
    b.set(12, 2, 3, 'minecraft:lantern[hanging=true,waterlogged=false]')
    # The terrace, its low wall, a bench for the sunrise.
    for x in range(-2, 16):
        b.set(x, 0, 10, 'minecraft:cobblestone_wall' if x % 5 else 'minecraft:cobblestone')
    decor.bench(b, 4, 0, 9, 'south', st, length=3, stone=True)
    for (x, z) in b.disc_cells(15, 8, 1.2):
        b.set(x, 0, z, rock())
    b.set(15, 1, 8, 'minecraft:cobblestone')
    b.npc('hermit', 2, 0, 3, 'south')
    b.anchor('door', 7, 0, 11, 'south')
    b.foundation = 'minecraft:cobblestone'
    b.connect()
    return b


def tuareg_tent(seed=571, colour='brown'):
    b = parts.flat_tent(seed, 7, 5, colour=colour, name='tuareg_tent', open_sides=('south', 'east'), rugs=('red', 'orange', 'yellow', 'black'))
    b.npc('tuareg_trader', 3, 0, 2, 'south')
    return b


def camel_pen(seed=572):
    b = Build('camel_lines', seed)
    for x in range(0, 9):
        b.set(x, 0, 0, 'minecraft:jungle_fence' if x % 4 == 0 else 'minecraft:air')
    for x in (0, 4, 8):
        b.column(x, 0, 0, 1, 'minecraft:jungle_fence')
    for x in range(0, 9):
        b.set(x, 2, 0, 'minecraft:jungle_slab[type=bottom,waterlogged=false]') if False else None
    for (x, z) in ((2, 2), (6, 2)):
        b.entities.append((x, 0, z, 'minecraft:camel', {'PersistenceRequired': '1b'}))
    b.set(3, 0, 1, 'minecraft:hay_block[axis=y]')
    b.set(7, 0, 1, 'minecraft:water_cauldron[level=3]')
    b.kind = 'open'
    b.foundation = None
    b.connect()
    return b


def desert_well(seed=573):
    b = Build('desert_well', seed)
    st = Style(wood='jungle', stone='sandstone')
    decor.well(b, 1, 0, 1, st, roof='minecraft:sandstone_stairs', roof_slab='minecraft:sandstone_slab')
    b.kind = 'open'
    return b


# --- Lake Kivu --------------------------------------------------------------------------------
def karisoke_hut(seed=581, name='research_hut'):
    """A hut of the gorilla research camp: green-painted boards under a tin roof, a desk of
    notebooks and maps, a cot, a stove, boots and rain gear."""
    b = parts.log_cabin(seed, 7, 5, wood='jungle', roof='tin_green', porch=True, chimney=False, name=name, bed='green', cloth='green', stripes=False)
    b.set(5, 0, 3, 'minecraft:lectern[facing=west,has_book=true,powered=false]')
    b.mark(5, 0, 3, book=True)
    b.npc('primatologist', 3, 0, 3, 'south')
    return b


def isambaza_boat(seed=582):
    """A fishing trimaran of Lake Kivu: three hulls lashed side by side, its long poles reaching
    out fore and aft for the nets, a lamp for night fishing."""
    b = Build('isambaza_boat', seed)
    for x in (0, 3, 6):
        for z in range(0, 9):
            b.set(x, -1, z, 'minecraft:jungle_planks' if z not in (0, 8) else 'minecraft:jungle_slab[type=top,waterlogged=false]')
    for z in (2, 6):
        for x in range(0, 7):
            b.set(x, 0, z, 'minecraft:jungle_fence')
    for z in range(-5, 14):
        if z < 0 or z > 8:
            b.set(3, -1, z, 'minecraft:stripped_bamboo_block[axis=z]')
    b.set(3, 1, 4, 'minecraft:lantern[hanging=false,waterlogged=false]')
    b.set(3, 0, 4, 'minecraft:jungle_planks')
    b.kind = 'open'
    b.foundation = None
    b.auto_air = False
    b.connect()
    return b


def lake_jetty(seed=583):
    b = parts.jetty(seed, 9, 3, wood='jungle', name='lake_jetty', boat=False)
    boat = isambaza_boat(seed + 1)
    b.place(boat, 4, 0, 2)
    b.npc('fisher', 1, 0, 6, 'east')
    return b
