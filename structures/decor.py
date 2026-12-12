"""Furniture and decoration: what makes a house a home and a street lived in. Each piece goes
into a build at a position, most facing a way (the way someone using it looks), in a style.

    st = Style(wood='spruce', stone='stone_brick')
    decor.table(b, 3, 0, 4, st); decor.chair(b, 3, 0, 5, 'north', st)
"""
from kit import SIDES, OPPOSITE, TURN, left_of, right_of, with_props

WOODS = ('oak', 'spruce', 'birch', 'jungle', 'acacia', 'dark_oak', 'mangrove', 'cherry', 'pale_oak', 'poplar', 'bamboo', 'crimson', 'warped')


class Style:
    """The materials of a place: a wood, a stone, colours for cloth, the light it burns."""

    def __init__(self, wood='spruce', stone='stone_brick', cloth='red', bed='red', light='lantern', accent='white', rug=None, metal='iron',
                 wood2=None, flowers=None):
        self.wood = wood
        self.wood2 = wood2 or wood
        self.stone = stone
        self.cloth = cloth
        self.bed_colour = bed
        self.light = light
        self.accent = accent
        self.rug = rug or cloth
        self.metal = metal
        self.flowers = flowers or ['minecraft:potted_red_tulip', 'minecraft:potted_poppy', 'minecraft:potted_azure_bluet',
                                   'minecraft:potted_oxeye_daisy', 'minecraft:potted_fern', 'minecraft:potted_azalea_bush']

    def w(self, part, wood=None):
        """A part of the style's wood: planks, stairs, slab, fence, fence_gate, trapdoor, door, log,
        stripped (log), wood, sign, wall_sign, shelf, button, pressure_plate."""
        wd = wood or self.wood
        if part == 'planks':
            return f'minecraft:{wd}_planks' if wd != 'bamboo' else 'minecraft:bamboo_planks'
        if part == 'log':
            return f'minecraft:{wd}_log' if wd not in ('crimson', 'warped', 'bamboo') else f'minecraft:{wd}_stem' if wd != 'bamboo' else 'minecraft:bamboo_block'
        if part == 'stripped':
            return f'minecraft:stripped_{wd}_log' if wd not in ('crimson', 'warped', 'bamboo') else f'minecraft:stripped_{wd}_stem' if wd != 'bamboo' \
                else 'minecraft:stripped_bamboo_block'
        if part == 'wood':
            return f'minecraft:{wd}_wood' if wd not in ('crimson', 'warped', 'bamboo') else f'minecraft:{wd}_hyphae' if wd != 'bamboo' else 'minecraft:bamboo_block'
        return f'minecraft:{wd}_{part}'

    def s(self, part):
        """A part of the style's stone: block, stairs, slab, wall."""
        st = self.stone
        block = {'stone_brick': 'stone_bricks', 'brick': 'bricks', 'mud_brick': 'mud_bricks', 'tuff_brick': 'tuff_bricks', 'deepslate_brick': 'deepslate_bricks',
                 'deepslate_tile': 'deepslate_tiles', 'polished_blackstone_brick': 'polished_blackstone_bricks', 'end_stone_brick': 'end_stone_bricks',
                 'nether_brick': 'nether_bricks', 'red_nether_brick': 'red_nether_bricks', 'prismarine_brick': 'prismarine_bricks',
                 'resin_brick': 'resin_bricks', 'quartz': 'quartz_block', 'smooth_quartz': 'smooth_quartz', 'sandstone': 'sandstone',
                 'smooth_sandstone': 'smooth_sandstone', 'cobblestone': 'cobblestone', 'mossy_cobblestone': 'mossy_cobblestone', 'stone': 'stone',
                 'andesite': 'andesite', 'polished_andesite': 'polished_andesite', 'granite': 'granite', 'diorite': 'diorite',
                 'polished_diorite': 'polished_diorite', 'blackstone': 'blackstone', 'cobbled_deepslate': 'cobbled_deepslate',
                 'red_sandstone': 'red_sandstone', 'smooth_red_sandstone': 'smooth_red_sandstone', 'cut_sandstone': 'cut_sandstone',
                 'tuff': 'tuff', 'polished_tuff': 'polished_tuff', 'smooth_stone': 'smooth_stone'}.get(st, st)
        if part == 'block':
            return 'minecraft:' + block
        if part == 'wall' and st in ('smooth_quartz', 'quartz', 'smooth_sandstone', 'smooth_stone', 'cut_sandstone', 'polished_andesite',
                                     'polished_diorite', 'polished_granite', 'smooth_red_sandstone'):
            return {'smooth_quartz': 'minecraft:diorite_wall', 'quartz': 'minecraft:diorite_wall', 'smooth_sandstone': 'minecraft:sandstone_wall',
                    'cut_sandstone': 'minecraft:sandstone_wall', 'smooth_stone': 'minecraft:stone_brick_wall', 'polished_andesite': 'minecraft:andesite_wall',
                    'polished_diorite': 'minecraft:diorite_wall', 'polished_granite': 'minecraft:granite_wall',
                    'smooth_red_sandstone': 'minecraft:red_sandstone_wall'}[st]
        if part == 'stairs' and st == 'smooth_stone':
            return 'minecraft:stone_stairs'
        return f'minecraft:{st}_{part}'

    def lamp(self, hanging):
        return f'minecraft:{self.light}[hanging={str(hanging).lower()},waterlogged=false]'


def _d(f):
    return SIDES[f]


def stair(b, x, y, z, facing, block, half='bottom', shape='straight'):
    b.set(x, y, z, with_props(block, facing=facing, half=half, shape=shape, waterlogged='false'))


def trap(b, x, y, z, block, facing='north', half='bottom', open_=False):
    b.set(x, y, z, with_props(block, facing=facing, half=half, open=str(open_).lower(), powered='false', waterlogged='false'))


# --- sitting and eating ------------------------------------------------------------------------
def table(b, x, y, z, st, kind='plate', cloth=None, top=None):
    """A small table: a fence post under a pressure plate (or a cloth of carpet, or a slab top);
    `top`: something set on it (a flower pot, a candle, a cake)."""
    if kind == 'slab':
        b.set(x, y, z, with_props(st.w('slab'), type='top', waterlogged='false'))
        if top:
            b.set(x, y + 1, z, top)
        return
    if kind == 'stool':
        b.set(x, y, z, with_props(st.w('trapdoor'), facing='north', half='top', open='false', powered='false', waterlogged='false'))
        return
    b.set(x, y, z, with_props(st.w('fence'), waterlogged='false'))
    if cloth:
        b.set(x, y + 1, z, f'minecraft:{cloth}_carpet')
    elif top:
        b.set(x, y + 1, z, top)
    else:
        b.set(x, y + 1, z, with_props(st.w('pressure_plate'), powered='false'))


def chair(b, x, y, z, facing, st, wood=None):
    """A chair: a stair whose seat faces `facing` (the way the sitter looks)."""
    stair(b, x, y, z, OPPOSITE[facing], st.w('stairs', wood))


def long_table(b, x0, z0, x1, z1, y, st, chairs=True, cloth=None, things=None):
    """A table along x or z (a row of slab tops on fence legs at its ends), chairs down both sides."""
    along_x = (x1 - x0) >= (z1 - z0)
    cells = [(x, z0) for x in range(x0, x1 + 1)] if along_x else [(x0, z) for z in range(z0, z1 + 1)]
    for i, (x, z) in enumerate(cells):
        if i in (0, len(cells) - 1):
            b.set(x, y, z, with_props(st.w('fence'), waterlogged='false'))
            b.set(x, y + 1, z, f'minecraft:{cloth}_carpet' if cloth else with_props(st.w('pressure_plate'), powered='false'))
        else:
            b.set(x, y, z, with_props(st.w('slab'), type='top', waterlogged='false'))
            if things and b.rnd.random() < 0.6:
                b.set(x, y + 1, z, b.rnd.choice(things))
        if chairs:
            if along_x:
                chair(b, x, y, z - 1, 'south', st)
                chair(b, x, y, z + 1, 'north', st)
            else:
                chair(b, x - 1, y, z, 'east', st)
                chair(b, x + 1, y, z, 'west', st)


def dining(b, x, y, z, st, seats=4, cloth=None, top=None):
    """A table with chairs round it: (x, z) the table; seats 2 (east-west) or 4."""
    table(b, x, y, z, st, cloth=cloth, top=top)
    chair(b, x - 1, y, z, 'east', st)
    chair(b, x + 1, y, z, 'west', st)
    if seats >= 4:
        chair(b, x, y, z - 1, 'south', st)
        chair(b, x, y, z + 1, 'north', st)


def sofa(b, x, y, z, facing, st, length=2, arms=True, colour=None):
    """A settle or sofa: stairs side by side facing `facing` (the way the sitter looks), running
    `length` to the right of someone standing in front of it, trapdoor arms at its ends."""
    rx, rz = SIDES[left_of(facing)]
    for i in range(length):
        stair(b, x + rx * i, y, z + rz * i, OPPOSITE[facing], st.w('stairs'))
    if arms:
        trap(b, x - rx, y, z - rz, st.w('trapdoor'), facing=right_of(facing), open_=True)
        trap(b, x + rx * length, y, z + rz * length, st.w('trapdoor'), facing=left_of(facing), open_=True)


def bench(b, x, y, z, facing, st, length=3, stone=False):
    """A bench along the way to the right of someone sitting on it: stairs (stone or wood), its
    ends closed by trapdoors (wood) or walls (stone)."""
    rx, rz = SIDES[left_of(facing)]
    block = st.s('stairs') if stone else st.w('stairs')
    for i in range(length):
        stair(b, x + rx * i, y, z + rz * i, OPPOSITE[facing], block)
    if not stone:
        for (ex, ez, f) in ((x - rx, z - rz, right_of(facing)), (x + rx * length, z + rz * length, left_of(facing))):
            if b.is_air(ex, y, ez):
                trap(b, ex, y, ez, st.w('trapdoor'), facing=f, open_=True)


# --- sleeping ----------------------------------------------------------------------------------
def bedroom_bed(b, x, y, z, facing, st, colour=None, side='right', stand=True, chest=True, rug=True):
    """A bed whose head is against the wall toward `facing` at (x, y, z), a nightstand with a
    candle or lantern beside its head (`side`), a chest at its foot, a rug beside it."""
    colour = colour or st.bed_colour
    b.bed(x, y, z, facing, colour)
    dx, dz = SIDES[facing]
    sx, sz = SIDES[right_of(facing) if side == 'right' else left_of(facing)]
    if stand and b.is_air(x + sx, y, z + sz):
        nightstand(b, x + sx, y, z + sz, OPPOSITE[facing], st)
    if chest:
        fx, fz = x - 2 * dx, z - 2 * dz
        if b.is_air(fx, y, fz):
            b.chest(fx, y, fz, OPPOSITE[facing], loot=None)
    if rug:
        ox, oz = x - sx - dx, z - sz - dz
        if b.is_air(ox, y, oz) and b.get(ox, y - 1, oz):
            b.set(ox, y, oz, f'minecraft:{st.rug}_carpet')


def nightstand(b, x, y, z, facing, st):
    """A bedside stand: a barrel or a trapdoor-topped log, a candle or a lantern on it."""
    if b.rnd.random() < 0.5:
        b.set(x, y, z, f'minecraft:barrel[facing=up,open=false]')
    else:
        b.set(x, y, z, with_props(st.w('stripped'), axis='y'))
    b.set(x, y + 1, z, b.rnd.choice(('minecraft:candle[candles=2,lit=true,waterlogged=false]', 'minecraft:white_candle[candles=1,lit=true,waterlogged=false]',
                                     st.lamp(False), 'minecraft:potted_azure_bluet', st.lamp(False))))


def bunk(b, x, y, z, facing, st, colour='red', colour2='blue'):
    """Bunk beds: a bed with another over it on a shelf of planks... (two beds stacked, ladder beside)."""
    b.bed(x, y, z, facing, colour)
    dx, dz = SIDES[facing]
    for (px, pz) in ((x, z), (x - dx, z - dz)):
        b.set(px, y + 1, pz, with_props(st.w('slab'), type='bottom', waterlogged='false'))
    b.bed(x, y + 2, z, facing, colour2)


def wardrobe(b, x, y, z, facing, st, width=2):
    """A wardrobe against a wall, opening toward `facing`: planks two high, trapdoor doors on its face."""
    rx, rz = SIDES[left_of(facing)]
    dx, dz = SIDES[facing]
    for i in range(width):
        px, pz = x + rx * i, z + rz * i
        b.column(px, pz, y, y + 1, st.w('planks', st.wood2))
        for yy in (y, y + 1):
            if b.is_air(px + dx, yy, pz + dz):
                trap(b, px + dx, yy, pz + dz, st.w('trapdoor', st.wood2), facing=facing, open_=True)
    b.set(x, y + 2, z, b.rnd.choice(('minecraft:barrel[facing=up,open=false]', f'minecraft:{st.cloth}_carpet', 'minecraft:decorated_pot[cracked=false,facing=north,waterlogged=false]')))


# --- books, work, storage ----------------------------------------------------------------------
def bookcase(b, x, y, z, facing, length=3, height=2, chiseled=0.3, st=None):
    """Shelves of books against a wall, toward `facing`, `length` to the right."""
    rx, rz = SIDES[left_of(facing)]
    for i in range(length):
        for h in range(height):
            px, pz = x + rx * i, z + rz * i
            if b.rnd.random() < chiseled:
                slots = {f'slot_{k}_occupied': 'true' if b.rnd.random() < 0.6 else 'false' for k in range(6)}
                b.set(px, y + h, pz, with_props('minecraft:chiseled_bookshelf', facing=facing, **slots))
            else:
                b.set(px, y + h, pz, 'minecraft:bookshelf')


def shelf(b, x, y, z, facing, st, items=None, wood=None):
    """A wall shelf (the game's shelf block, facing `facing`, against the wall behind it) with up to three things on it."""
    b.set(x, y, z, with_props(st.w('shelf', wood), facing=facing, powered='false', side_chain='unconnected', waterlogged='false'))
    if items:
        b.mark(x, y, z, items=items[:3])


PANTRY = ['bread', 'apple', 'baked_potato', 'carrot', 'beetroot', 'pumpkin_pie', 'cookie', 'honey_bottle', 'glass_bottle', 'bowl', 'potion',
          'melon_slice', 'dried_kelp', 'wheat', 'sugar', 'egg', 'milk_bucket', 'cooked_cod', 'cooked_salmon', 'sweet_berries', 'glow_berries']


def pantry_items(b, n=3, pool=None):
    pool = pool or PANTRY
    return [b.rnd.choice(pool) if b.rnd.random() < 0.85 else None for _ in range(n)]


def kitchen(b, x, y, z, facing, length, st, oven='minecraft:smoker', hood=True, shelves=True, pool=None):
    """A kitchen along a wall: a counter (to the right of `x, z`, `length` long) of oven, sink,
    worktops and cupboards facing `facing`, shelves of food above it, a hood over the oven."""
    rx, rz = SIDES[left_of(facing)]
    parts = ['oven', 'sink', 'top', 'cup', 'craft', 'top', 'cup', 'pot']
    for i in range(length):
        px, pz = x + rx * i, z + rz * i
        part = parts[i % len(parts)] if i else 'oven'
        if part == 'oven':
            b.set(px, y, pz, with_props(oven, facing=facing, lit='true'))
            if hood:
                stair(b, px, y + 2, pz, OPPOSITE[facing], st.s('stairs'), half='top')
        elif part == 'sink':
            b.set(px, y, pz, 'minecraft:water_cauldron[level=3]')
        elif part == 'cup':
            b.set(px, y, pz, f'minecraft:barrel[facing={facing},open=false]')
        elif part == 'craft':
            b.set(px, y, pz, 'minecraft:crafting_table')
        elif part == 'pot':
            b.set(px, y, pz, with_props(st.w('slab'), type='top', waterlogged='false'))
            b.set(px, y + 1, pz, 'minecraft:decorated_pot[cracked=false,facing=north,waterlogged=false]')
        else:
            b.set(px, y, pz, with_props(st.w('slab', st.wood2), type='top', waterlogged='false'))
            if b.rnd.random() < 0.5:
                b.set(px, y + 1, pz, b.rnd.choice(('minecraft:brewing_stand[has_bottle_0=true,has_bottle_1=false,has_bottle_2=true]',
                                                   'minecraft:candle[candles=3,lit=true,waterlogged=false]', 'minecraft:potted_fern',
                                                   'minecraft:cake[bites=2]', 'minecraft:flower_pot')))
        if shelves and part not in ('oven',) and b.is_air(px, y + 2, pz):
            shelf(b, px, y + 2, pz, facing, st, pantry_items(b, 3, pool))


def fireplace(b, x, y, z, facing, st, top, wide=True, chimney=None):
    """A hearth in a wall toward `facing`: a fire in a stone surround, a mantel with things on
    it, the flue carried up to `top` (above the roof) as a chimney of `chimney` (the stone)."""
    rx, rz = SIDES[right_of(facing)]
    dx, dz = SIDES[facing]
    stone = st.s('block')
    chimney = chimney or stone
    b.set(x, y, z, 'minecraft:campfire[facing=%s,lit=true,signal_fire=false,waterlogged=false]' % facing)
    b.set(x, y - 1, z, stone)
    for s in (-1, 1):
        if wide:
            b.column(x + rx * s, z + rz * s, y, y + 1, stone)
            stair(b, x + rx * s, y + 2, z + rz * s, facing, st.s('stairs'), half='top')
    b.set(x, y + 1, z, 'minecraft:air')
    b.set(x, y + 2, z, stone)
    # The flue behind and above, up through the roof.
    for yy in range(y + 1, top + 1):
        b.set(x - dx, yy, z - dz, chimney)
    b.set(x - dx, y, z - dz, stone)
    # On the mantel.
    for s in (-1, 1):
        if wide and b.is_air(x + rx * s, y + 3, z + rz * s):
            b.set(x + rx * s, y + 3, z + rz * s, b.rnd.choice(('minecraft:candle[candles=2,lit=true,waterlogged=false]', 'minecraft:flower_pot',
                                                               'minecraft:potted_azure_bluet', 'minecraft:decorated_pot[cracked=false,facing=north,waterlogged=false]')))


def rug(b, x0, z0, x1, z1, y, colour, border=None):
    """A rug on the floor: carpet in `colour`, its edge in `border`, only on empty floor."""
    for x in range(min(x0, x1), max(x0, x1) + 1):
        for z in range(min(z0, z1), max(z0, z1) + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            if b.is_air(x, y, z) and b.get(x, y - 1, z) and b.get(x, y - 1, z) != 'minecraft:air':
                b.set(x, y, z, f'minecraft:{border if edge and border else colour}_carpet')


# --- light -------------------------------------------------------------------------------------
def ceiling_lamp(b, x, y_ceiling, z, st, drop=1, kind=None):
    """A lantern hung from the ceiling (the block at y_ceiling) on a chain `drop` long."""
    chain = 'minecraft:iron_chain[axis=y,waterlogged=false]' if st.metal == 'iron' else 'minecraft:copper_chain[axis=y,waterlogged=false]'
    for i in range(1, drop):
        b.set(x, y_ceiling - i, z, chain)
    b.set(x, y_ceiling - drop, z, kind or st.lamp(True))


def chandelier(b, x, y_ceiling, z, st, drop=2):
    """A chandelier: a chain down to a cross of fence arms, a lantern under each."""
    chain = 'minecraft:iron_chain[axis=y,waterlogged=false]'
    for i in range(1, drop):
        b.set(x, y_ceiling - i, z, chain)
    yy = y_ceiling - drop
    b.set(x, yy, z, with_props(st.w('fence', 'dark_oak'), waterlogged='false'))
    for dx, dz in SIDES.values():
        b.set(x + dx, yy, z + dz, with_props(st.w('fence', 'dark_oak'), waterlogged='false'))
        b.set(x + dx, yy - 1, z + dz, 'minecraft:candle[candles=3,lit=true,waterlogged=false]' if False else st.lamp(True))


def wall_lamp(b, x, y, z, facing, st, bracket=None):
    """A lantern on a bracket out from a wall: (x, y, z) in front of the wall (toward `facing`),
    the bracket (a fence arm) above it, the lantern hanging under."""
    b.set(x, y + 1, z, with_props(bracket or st.w('fence', 'dark_oak'), waterlogged='false'))
    b.set(x, y, z, st.lamp(True))


def candles(b, x, y, z, n=None, colour=None):
    n = n or b.rnd.randint(1, 4)
    name = f'minecraft:{colour}_candle' if colour else 'minecraft:candle'
    b.set(x, y, z, f'{name}[candles={n},lit=true,waterlogged=false]')


# --- plants and the garden ---------------------------------------------------------------------
GERANIUMS = ['minecraft:red_tulip', 'minecraft:poppy', 'minecraft:pink_tulip', 'minecraft:red_tulip', 'minecraft:allium', 'minecraft:azure_bluet']


def potted(b, x, y, z, choices=None):
    b.set(x, y, z, b.rnd.choice(choices or ['minecraft:potted_red_tulip', 'minecraft:potted_poppy', 'minecraft:potted_fern',
                                            'minecraft:potted_azalea_bush', 'minecraft:potted_flowering_azalea_bush', 'minecraft:potted_pink_tulip',
                                            'minecraft:potted_cactus', 'minecraft:potted_allium']))


def planter(b, x, y, z, st, plant=None, front='all', soil='minecraft:rooted_dirt'):
    """A planter box: a block of earth faced with trapdoors (open, flat against it), a plant in it."""
    b.set(x, y, z, soil)
    for f, (dx, dz) in SIDES.items():
        if front != 'all' and f not in front:
            continue
        if b.is_air(x + dx, y, z + dz):
            trap(b, x + dx, y, z + dz, st.w('trapdoor'), facing=f, open_=True)
    if plant:
        b.set(x, y + 1, z, plant)


def flower_bed(b, x0, z0, x1, z1, y, flowers=None, soil='minecraft:grass_block', density=0.7, edge=None):
    """A bed of flowers on soil at y - 1, edged with `edge` (a slab or a wall) if given."""
    flowers = flowers or GERANIUMS
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if edge and (x in (x0, x1) or z in (z0, z1)):
                b.set(x, y - 1, z, edge)
                continue
            b.set(x, y - 1, z, soil)
            if b.rnd.random() < density:
                f = b.rnd.choice(flowers)
                if f in ('minecraft:rose_bush', 'minecraft:peony', 'minecraft:lilac', 'minecraft:sunflower', 'minecraft:tall_grass'):
                    b.set(x, y, z, f + '[half=lower]')
                    b.set(x, y + 1, z, f + '[half=upper]')
                else:
                    b.set(x, y, z, f)


def crops(b, x0, z0, x1, z1, y, kinds=('wheat', 'carrots', 'potatoes', 'beetroots'), water=True, edge=None):
    """A vegetable patch: rows of crops on farmland at y - 1, a channel of water down its middle
    (held in by its ends), edged with `edge` (logs, a fence) if given."""
    along_x = (x1 - x0) >= (z1 - z0)
    mid = (z0 + z1) // 2 if along_x else (x0 + x1) // 2
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            row = z if along_x else x
            if water and row == mid:
                b.set(x, y - 1, z, 'minecraft:water')
                continue
            b.set(x, y - 1, z, 'minecraft:farmland[moisture=7]')
            kind = kinds[(row - (z0 if along_x else x0)) % len(kinds)]
            age = 7 if kind in ('wheat', 'carrots', 'potatoes') else 3
            b.set(x, y, z, f'minecraft:{kind}[age={b.rnd.randint(age - 3, age)}]')
    if edge:
        for x in range(x0 - 1, x1 + 2):
            for z in (z0 - 1, z1 + 1):
                b.set(x, y - 1, z, edge)
        for z in range(z0 - 1, z1 + 2):
            for x in (x0 - 1, x1 + 1):
                b.set(x, y - 1, z, edge)
    if water:
        # The channel's ends held in.
        if along_x:
            for x in (x0 - 1, x1 + 1):
                if b.is_air(x, y - 1, mid) or not edge:
                    b.set(x, y - 1, mid, 'minecraft:mud_bricks' if not edge else edge)
        else:
            for z in (z0 - 1, z1 + 1):
                if b.is_air(mid, y - 1, z) or not edge:
                    b.set(mid, y - 1, z, 'minecraft:mud_bricks' if not edge else edge)


def pergola(b, x0, z0, x1, z1, y, h, st, leaves='minecraft:azalea_leaves[distance=1,persistent=true,waterlogged=false]', vines=True, posts=None):
    """A pergola: posts at its corners and every third block round its edge, beams (slabs) along
    its edge and across it every other row, leaves over the beams, vines hanging from the edge."""
    post = posts or with_props(st.w('fence'), waterlogged='false')
    xs = sorted(set(list(range(x0, x1 + 1, 3)) + [x1]))
    zs = sorted(set(list(range(z0, z1 + 1, 3)) + [z1]))
    for x in xs:
        for z in zs:
            if x in (x0, x1) or z in (z0, z1):
                b.column(x, z, y, y + h - 1, post)
    beam = with_props(st.w('slab'), type='bottom', waterlogged='false')
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            if edge or (x - x0) % 2 == 0:
                b.set(x, y + h, z, beam)
                if b.rnd.random() < 0.7:
                    b.set(x, y + h + 1, z, leaves)
            elif b.rnd.random() < 0.6:
                b.set(x, y + h, z, leaves)
    if vines:
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if (x in (x0, x1) or z in (z0, z1)) and b.rnd.random() < 0.35 and b.is_air(x, y + h - 1, z):
                    b.set(x, y + h - 1, z, 'minecraft:vine[east=false,north=false,south=false,up=true,west=false]')

def cypress(b, x, y, z, h=8):
    """An Italian cypress: a narrow dark spire of leaves round a trunk."""
    leaf = 'minecraft:spruce_leaves[distance=1,persistent=true,waterlogged=false]'
    for dy in range(h):
        b.set(x, y + dy, z, 'minecraft:spruce_log[axis=y]' if dy < h - 2 else leaf)
        if 1 <= dy < h - 1:
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                if dy < h - 2 or b.rnd.random() < 0.5:
                    b.set(x + dx, y + dy, z + dz, leaf)
    b.set(x, y + h, z, leaf)


def olive(b, x, y, z, big=False):
    """An olive tree: a short, gnarled trunk leaning one way under a broad, silvery crown."""
    log = 'minecraft:oak_log[axis=y]'
    wood = 'minecraft:oak_wood[axis=y]'
    leaf = b.mix(('minecraft:azalea_leaves[distance=1,persistent=true,waterlogged=false]', 3),
                 ('minecraft:birch_leaves[distance=1,persistent=true,waterlogged=false]', 1))
    b.set(x, y, z, wood)
    b.set(x, y + 1, z, log)
    lean = b.rnd.choice(((1, 0), (0, 1), (-1, 0), (0, -1)))
    cx, cz = x + lean[0], z + lean[1]
    b.set(cx, y + 2, cz, log)
    if big:
        b.set(cx, y + 3, cz, log)
    top = y + (3 if big else 2)
    r = 3 if big else 2
    for dx in range(-r, r + 1):
        for dz in range(-r, r + 1):
            for dy in (0, 1, 2):
                rr = r if dy < 2 else r - 1
                if abs(dx) + abs(dz) <= rr + (0 if dy else 1) and b.rnd.random() < 0.85 and (dx, dz) != (0, 0) or (dx, dz) == (0, 0) and dy > 0:
                    if b.is_air(cx + dx, top + dy, cz + dz):
                        b.set(cx + dx, top + dy, cz + dz, leaf)


def lemon_tree(b, x, y, z, st, pot=True):
    """A lemon tree in a big terracotta pot: a trunk, a round crown, lemons (shroomlight? no:
    yellow glazed flecks) among its leaves."""
    if pot:
        b.set(x, y, z, 'minecraft:terracotta')
        b.set(x, y + 1, z, 'minecraft:rooted_dirt')
        y += 1
    b.column(x, z, y + 1, y + 2, 'minecraft:oak_log[axis=y]')
    leaf = 'minecraft:jungle_leaves[distance=1,persistent=true,waterlogged=false]'
    for dx in (-1, 0, 1):
        for dz in (-1, 0, 1):
            for dy in (3, 4):
                if dy == 4 and abs(dx) + abs(dz) > 1:
                    continue
                if (dx, dz) != (0, 0) or dy == 4:
                    b.set(x + dx, y + dy, z + dz, leaf)
    b.set(x, y + 3, z, 'minecraft:oak_log[axis=y]')
    for dx, dz in ((1, 1), (-1, -1)):
        b.set(x + dx, y + 3, z + dz, 'minecraft:yellow_glazed_terracotta[facing=north]' if False else leaf)


def bougainvillea(b, x, y, z, h=3, spread=1, petals=True):
    """Bougainvillea climbing a wall from (x, y, z) up: flowering leaves, pink petals at its foot."""
    leaf = 'minecraft:flowering_azalea_leaves[distance=1,persistent=true,waterlogged=false]'
    for dy in range(h):
        b.set(x, y + dy, z, leaf)
        if dy and spread and b.rnd.random() < 0.6:
            for s in (-1, 1):
                if b.rnd.random() < 0.5 and b.is_air(x + s, y + dy, z):
                    b.set(x + s, y + dy, z, leaf)
    if petals and b.get(x, y - 1, z) in (None, 'minecraft:grass_block', 'minecraft:dirt'):
        b.set(x, y - 1, z, 'minecraft:grass_block')


def ivy(b, x, y0, y1, z, face, density=0.8):
    """Ivy down a wall: vines at (x, y, z) clinging to the block on their `face` side."""
    dx, dz = {'north': (0, -1), 'south': (0, 1), 'east': (1, 0), 'west': (-1, 0)}[face]
    for y in range(y0, y1 + 1):
        wall = b.get(x + dx, y, z + dz)
        if not wall or wall == 'minecraft:air' or 'slab' in wall or 'stairs' in wall or 'wall' in wall.split(':')[1].split('[')[0][-5:]:
            continue
        if b.rnd.random() < density and b.is_air(x, y, z):
            b.set(x, y, z, f'minecraft:vine[east={str(face == "east").lower()},north={str(face == "north").lower()},'
                           f'south={str(face == "south").lower()},up=false,west={str(face == "west").lower()}]')


# --- outside: lamps, wells, stalls, clutter ----------------------------------------------------
def lamp_post(b, x, y, z, st, kind='wall', h=2):
    """A street lamp: a post `h` high of stone wall (or fence, or iron), a lantern on top."""
    post = {'wall': st.s('wall'), 'fence': with_props(st.w('fence', 'dark_oak'), waterlogged='false'), 'iron': 'minecraft:iron_bars'}[kind]
    b.column(x, z, y, y + h - 1, post)
    b.set(x, y + h, z, st.lamp(False))


def hanging_lamp_post(b, x, y, z, facing, st, h=3):
    """A post with an arm out toward `facing` and a lantern hanging from it."""
    post = with_props(st.w('fence', 'dark_oak'), waterlogged='false')
    b.column(x, z, y, y + h, post)
    dx, dz = SIDES[facing]
    b.set(x + dx, y + h, z + dz, post)
    b.set(x + dx, y + h - 1, z + dz, st.lamp(True))


def well(b, x, y, z, st, roof=None, roof_slab=None):
    """A well: a stone ring round water, two posts and a little roof, a chain and a bucket-less pulley."""
    stone = st.s('block')
    b.walls(x - 1, z - 1, x + 1, z + 1, y, y, stone)
    b.walls(x - 1, z - 1, x + 1, z + 1, y - 1, y - 1, stone)
    for dy in (-1, -2, -3):
        b.set(x, y + dy, z, 'minecraft:water')
        for dx, dz in SIDES.values():
            if dy < -1:
                b.set(x + dx, y + dy, z + dz, stone)
    b.set(x, y - 4, z, stone)
    b.set(x, y, z, 'minecraft:water')
    post = with_props(st.w('fence'), waterlogged='false')
    for px in (x - 1, x + 1):
        b.column(px, z, y + 1, y + 2, post)
    b.fill(x - 1, y + 3, z, x + 1, y + 3, z, with_props(st.w('log'), axis='x'))
    roof = roof or st.w('stairs')
    for px in (x - 1, x, x + 1):
        stair(b, px, y + 3, z - 1, 'south', roof)
        stair(b, px, y + 3, z + 1, 'north', roof)
    b.set(x, y + 4, z, with_props(roof_slab or st.w('slab'), type='bottom', waterlogged='false'))
    b.set(x, y + 2, z, 'minecraft:iron_chain[axis=y,waterlogged=false]')
    b.set(x, y + 1, z, 'minecraft:iron_chain[axis=y,waterlogged=false]')


def fountain(b, cx, y, cz, st, r=3, basin=None, spout=None):
    """A fountain: a round basin (its rim at y, water in it) round a column with a spout of
    water falling from its top cup (held by the column's own blocks)."""
    basin = basin or st.s('block')
    rim = st.s('slab')
    for x in range(cx - r - 1, cx + r + 2):
        for z in range(cz - r - 1, cz + r + 2):
            d = ((x - cx) ** 2 + (z - cz) ** 2) ** 0.5
            if d <= r + 0.5:
                b.set(x, y - 2, z, basin)
                if d > r - 0.5:
                    b.set(x, y - 1, z, basin)
                    b.set(x, y, z, with_props(rim, type='bottom', waterlogged='false'))
                else:
                    b.set(x, y - 1, z, 'minecraft:water')
    b.column(cx, cz, y - 1, y + 1, spout or 'minecraft:chiseled_stone_bricks')
    b.set(cx, y + 2, cz, with_props(st.s('slab'), type='top', waterlogged='false'))
    for dx, dz in SIDES.values():
        b.set(cx + dx, y + 2, cz + dz, with_props(st.s('stairs'), facing=OPPOSITE[_facing(dx, dz)], half='top', shape='straight', waterlogged='false'))
    b.set(cx, y + 3, cz, 'minecraft:decorated_pot[cracked=false,facing=south,waterlogged=false]')


def _facing(dx, dz):
    for f, d in SIDES.items():
        if d == (dx, dz):
            return f


def market_stall(b, x, y, z, facing, st, width=3, goods=None, colours=('red', 'white')):
    """A market stall facing `facing` (its customers' side), `width` wide to the right: a counter
    of slabs on barrels with goods on it, posts, an awning of striped wool."""
    rx, rz = SIDES[left_of(facing)]
    dx, dz = SIDES[facing]
    goods = goods or ['minecraft:melon', 'minecraft:pumpkin', 'minecraft:hay_block[axis=y]', 'minecraft:decorated_pot[cracked=false,facing=north,waterlogged=false]',
                      'minecraft:potted_red_tulip', 'minecraft:cake[bites=0]', 'minecraft:barrel[facing=up,open=false]']
    for i in range(width):
        px, pz = x + rx * i, z + rz * i
        b.set(px, y, pz, 'minecraft:barrel[facing=up,open=false]' if i % 2 == 0 else with_props(st.w('planks'), ))
        g = b.rnd.choice(goods)
        b.set(px, y + 1, pz, g)
    # Posts at the corners, back and front, the awning over all.
    for (px, pz) in ((x - rx, z - rz), (x + rx * width, z + rz * width)):
        b.column(px, pz, y, y + 2, with_props(st.w('fence'), waterlogged='false'))
        b.column(px - dx, pz - dz, y, y + 2, with_props(st.w('fence'), waterlogged='false'))
    for i in range(-1, width + 1):
        for k, (ox, oz) in enumerate(((0, 0), (-dx, -dz), (dx, dz))):
            px, pz = x + rx * i + ox, z + rz * i + oz
            yy = y + 3 if k < 2 else y + 3
            b.set(px, yy, pz, f'minecraft:{colours[(i + 1) % len(colours)]}_wool')
    # The stallholder's crate behind.
    b.set(x - dx, y, z - dz, 'minecraft:barrel[facing=up,open=false]')


def crates(b, x, y, z, st, n=3):
    """Barrels and crates stacked: a little heap at (x, y, z), spreading to the east and south."""
    spots = [(0, 0, 0), (1, 0, 0), (0, 0, 1), (0, 1, 0), (1, 0, 1)]
    for i in range(n):
        ox, oy, oz = spots[i]
        if oy and not b.get(x + ox, y, z + oz):
            continue
        b.set(x + ox, y + oy, z + oz, b.rnd.choice(('minecraft:barrel[facing=up,open=false]', 'minecraft:barrel[facing=north,open=false]',
                                                    'minecraft:composter[level=0]', with_props(st.w('planks'), ), 'minecraft:hay_block[axis=y]')))


def woodpile(b, x, y, z, along, length, height, wood='oak'):
    """Firewood stacked: logs on their sides, `length` along x or z, `height` high."""
    axis = 'z' if along == 'x' else 'x'
    for i in range(length):
        for h in range(height):
            px, pz = (x + i, z) if along == 'x' else (x, z + i)
            b.set(px, y + h, pz, f'minecraft:{wood}_log[axis={axis}]')


def amphorae(b, cells, y, sherds=None):
    """Clay jars (decorated pots), some marked with sherds."""
    pats = sherds or ['angler_pottery_sherd', 'arms_up_pottery_sherd', 'heart_pottery_sherd', 'mourner_pottery_sherd', 'plenty_pottery_sherd',
                      'sheaf_pottery_sherd', 'snort_pottery_sherd', 'shelter_pottery_sherd', 'brick', 'brick', 'brick', 'brick']
    for (x, z) in cells:
        b.set(x, y, z, f'minecraft:decorated_pot[cracked={str(b.rnd.random() < 0.15).lower()},facing={b.rnd.choice(list(SIDES))},waterlogged=false]')
        if b.rnd.random() < 0.6:
            b.mark(x, y, z, pot=[b.rnd.choice(pats) for _ in range(4)])


def banner(b, x, y, z, facing, colour, patterns=None, wall=True, rotation=0):
    if wall:
        b.set(x, y, z, f'minecraft:{colour}_wall_banner[facing={facing}]')
    else:
        b.set(x, y, z, f'minecraft:{colour}_banner[rotation={rotation}]')
    if patterns:
        b.mark(x, y, z, patterns=patterns)


def cart(b, x, y, z, facing, st, load='minecraft:hay_block[axis=y]'):
    """A two-wheeled cart: a bed of slabs, its shafts out front, wheels (trapdoors) either side, a load."""
    dx, dz = SIDES[facing]
    rx, rz = SIDES[right_of(facing)]
    for i in (0, 1):
        px, pz = x - dx * i, z - dz * i
        b.set(px, y, pz, with_props(st.w('slab'), type='top', waterlogged='false'))
        b.set(px, y + 1, pz, load if i == 0 or b.rnd.random() < 0.6 else 'minecraft:barrel[facing=up,open=false]')
    for s in (-1, 1):
        px, pz = x + rx * s, z + rz * s
        trap(b, px, y, pz, st.w('trapdoor', 'dark_oak'), facing=right_of(facing) if s > 0 else left_of(facing), open_=True)
    for s in (-1, 1):
        b.set(x + dx + rx * s * 0, y, z + dz, with_props(st.w('fence'), waterlogged='false'))


def boat_hull(b, x, y, z, facing, st, length=7, colour='blue', mast=False, cargo=True):
    """A small wooden boat (a hull of planks, painted strakes, a stern seat), bow toward `facing`,
    standing on the ground or afloat (y: its keel)."""
    dx, dz = SIDES[facing]
    rx, rz = SIDES[right_of(facing)]
    for i in range(length):
        half = 0 if i in (0, length - 1) else 1
        for s in range(-half, half + 1):
            px, pz = x + dx * i + rx * s, z + dz * i + rz * s
            b.set(px, y, pz, st.w('planks'))
            if abs(s) == half:
                b.set(px, y + 1, pz, f'minecraft:{colour}_terracotta' if half else st.w('planks'))
    # Thwarts.
    for i in range(1, length - 1, 2):
        px, pz = x + dx * i, z + dz * i
        b.set(px, y + 1, pz, with_props(st.w('slab'), type='bottom', waterlogged='false'))
    b.set(x + dx * length, y + 1, z + dz * length, with_props(st.w('stairs'), facing=OPPOSITE[facing], half='bottom', shape='straight', waterlogged='false'))
    if cargo:
        b.set(x + dx * (length - 2), y + 1, z + dz * (length - 2), 'minecraft:barrel[facing=up,open=false]')
    if mast:
        mx, mz = x + dx * (length // 2), z + dz * (length // 2)
        b.column(mx, mz, y + 1, y + 5, with_props(st.w('fence'), waterlogged='false'))


def sign_board(b, x, y, z, facing, lines, st):
    """A hanging shop sign out from a wall: a bracket arm, the sign under it."""
    b.set(x, y + 1, z, with_props(st.w('fence', 'dark_oak'), waterlogged='false'))
    rot = {'south': 0, 'west': 4, 'north': 8, 'east': 12}[facing]
    b.set(x, y, z, f'minecraft:{st.wood}_hanging_sign[attached=false,rotation={rot},waterlogged=false]')
    b.mark(x, y, z, sign=(list(lines) + ['', '', '', ''])[:4])
