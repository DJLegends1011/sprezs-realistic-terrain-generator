"""Pictures of a build, for looking it over without the game: isometric views from two sides and
plans of each storey, in the blocks' own colours (their textures' averages, from the game's jar).

    python -I render.py out.png module.function [args...]
    render.sheet(build, 'out.png', storeys=[0, 4, 8])
"""
import io
import math
import os
import sys
import zipfile

from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, 'pieces'))

from kit import parse, short  # noqa: E402

# Where Loom keeps 26.3's client jar: in Gradle's home, which GRADLE_USER_HOME moves (as the automated checks do).
JAR = os.path.join(os.environ.get('GRADLE_USER_HOME') or os.path.expanduser('~/.gradle'), 'caches', 'fabric-loom', '26.3', 'minecraft-client.jar')
_jar = None
_tex = {}
_col = {}

TINT = {'grass_block_top': (124, 189, 107), 'short_grass': (110, 170, 90), 'tall_grass': (110, 170, 90), 'fern': (100, 160, 85),
        'large_fern': (100, 160, 85), 'vine': (90, 150, 70), 'oak_leaves': (80, 140, 60), 'spruce_leaves': (60, 100, 60), 'birch_leaves': (110, 150, 80),
        'jungle_leaves': (70, 150, 50), 'acacia_leaves': (100, 140, 50), 'dark_oak_leaves': (60, 120, 40), 'mangrove_leaves': (90, 140, 50),
        'water_still': (60, 90, 200), 'lily_pad': (40, 120, 40), 'sugar_cane': (130, 180, 100), 'poplar_leaves': (100, 150, 70)}
NAMED = {'water': (50, 80, 190), 'lava': (220, 100, 20), 'air': None, 'glass': (200, 225, 235), 'glass_pane': (200, 225, 235),
         'campfire': (150, 80, 40), 'soul_campfire': (80, 120, 140), 'decorated_pot': (150, 85, 60), 'chest': (160, 110, 40), 'trapped_chest': (160, 110, 40),
         'bell': (230, 190, 60), 'lectern': (170, 130, 80), 'brewing_stand': (120, 110, 90), 'water_cauldron': (70, 80, 150), 'cauldron': (70, 70, 75),
         'iron_chain': (60, 65, 75), 'lantern': (230, 180, 90), 'soul_lantern': (90, 190, 210), 'end_rod': (240, 235, 220), 'cake': (240, 225, 210),
         'shulker_box': (150, 110, 150), 'moving_piston': (150, 150, 150), 'composter': (130, 90, 50), 'conduit': (160, 140, 110), 'bamboo': (110, 160, 50)}


def jar():
    global _jar
    if _jar is None:
        _jar = zipfile.ZipFile(JAR)
    return _jar


def texture_colour(name):
    if name in _tex:
        return _tex[name]
    try:
        data = jar().read(f'assets/minecraft/textures/block/{name}.png')
    except KeyError:
        _tex[name] = None
        return None
    img = Image.open(io.BytesIO(data)).convert('RGBA')
    img = img.crop((0, 0, img.width, img.width))
    px = [p for p in img.getdata() if p[3] > 128]
    if not px:
        _tex[name] = None
        return None
    r = sum(p[0] for p in px) / len(px)
    g = sum(p[1] for p in px) / len(px)
    b = sum(p[2] for p in px) / len(px)
    c = (r, g, b)
    if name in TINT:
        t = TINT[name]
        lum = (r + g + b) / 3 / 160
        c = (t[0] * lum, t[1] * lum, t[2] * lum)
    _tex[name] = tuple(int(min(255, v)) for v in c)
    return _tex[name]


def base_names(n):
    """Texture names to try for block n, best first."""
    out = [n, n + '_top', n + '_side', n + '_front']
    s = n
    for suf in ('_stairs', '_slab', '_wall', '_fence_gate', '_fence', '_pressure_plate', '_button', '_wall_sign', '_wall_hanging_sign', '_hanging_sign',
                '_sign', '_door', '_trapdoor', '_carpet', '_wall_banner', '_banner', '_bed', '_shelf', '_pane', '_wall_torch'):
        if s.endswith(suf):
            s = s[: -len(suf)]
            break
    if n.endswith('_carpet'):
        out.insert(0, s + '_wool')
    if n.endswith('_bed') or n.endswith('_banner'):
        out.insert(0, s + '_wool')
    wood = ('oak', 'spruce', 'birch', 'jungle', 'acacia', 'dark_oak', 'mangrove', 'cherry', 'bamboo', 'crimson', 'warped', 'pale_oak', 'poplar')
    if s in wood:
        out += [s + '_planks', s + '_log']
        if n.endswith('_door'):
            out.insert(0, s + '_door_top')
        if n.endswith('_trapdoor'):
            out.insert(0, s + '_trapdoor')
    if n.endswith('_stained_glass_pane'):
        out.insert(0, s.replace('_stained_glass_pane', '') + '_stained_glass')
        out.insert(0, n.replace('_pane', ''))
    out += [s, s + 's', s + '_block', s + '_top', s + '_side', s + '_planks', s.replace('brick', 'bricks'), s.replace('_tile', '_tiles'),
            s + '_bricks', 'quartz_block_side' if 'quartz' in s else s, 'sandstone_top' if 'sandstone' in s else s]
    if s.startswith('smooth_'):
        out += [s[7:] + '_top', s[7:] + '_bottom', s[7:]]
    if s.startswith('polished_'):
        out += [s, s[9:]]
    if s.startswith('cut_'):
        out += [s, s[4:] + '_top']
    if s.startswith('waxed_'):
        out += [s[6:]] + [x for x in base_names(s[6:])]
    if n.startswith('potted_'):
        out = [n[7:], n[7:] + '_top', n[7:] + '_front', n[7:].replace('_bush', ''), 'flower_pot'] + out
    if n.endswith('_shelf'):
        out.insert(0, s + '_planks')
    if n.endswith('_bed'):
        out.insert(0, n[:-4] + '_wool')
    if n.endswith('candle'):
        out.insert(0, n)
    if n.endswith('_wall_banner') or n.endswith('_banner'):
        out.insert(0, n.replace('_wall_banner', '_wool').replace('_banner', '_wool'))
    if n.startswith('stripped_') and n.endswith('_wood'):
        out.insert(0, n[:-5] + '_log')
    if n.endswith('_wood'):
        out.insert(0, n[:-5] + '_log')
    if n == 'snow_block':
        out.insert(0, 'snow')
    return out


def colour(s):
    if s in _col:
        return _col[s]
    n = short(s)
    if n in NAMED:
        _col[s] = NAMED[n]
        return _col[s]
    c = None
    for t in base_names(n):
        c = texture_colour(t)
        if c:
            break
    if c is None:
        c = (255, 0, 255)
    _col[s] = c
    return c


def box_of(s):
    """A block's rough box for drawing: (x0, y0, z0, x1, y1, z1) within the unit cube."""
    name, p = parse(s)
    n = name.split(':')[1]
    if n.endswith('_slab'):
        t = p.get('type', 'bottom')
        return (0, 0, 0, 1, 0.5, 1) if t == 'bottom' else (0, 0.5, 0, 1, 1, 1) if t == 'top' else (0, 0, 0, 1, 1, 1)
    if n.endswith('_stairs'):
        return (0, 0, 0, 1, 0.75, 1) if p.get('half') == 'bottom' else (0, 0.25, 0, 1, 1, 1)
    if n.endswith('_carpet') or n in ('moss_carpet', 'leaf_litter', 'pink_petals', 'wildflowers') or n.endswith('pressure_plate'):
        return (0, 0, 0, 1, 0.08, 1)
    if n == 'snow':
        k = int(p.get('layers', '1'))
        return (0, 0, 0, 1, k / 8, 1)
    if n.endswith('_fence') or (n.endswith('_wall') and 'wall_' not in n):
        return (0.35, 0, 0.35, 0.65, 1.0, 0.65)
    if n.endswith('_pane') or n.endswith('_bars'):
        if p.get('east') == 'true' or p.get('west') == 'true':
            return (0, 0, 0.42, 1, 1, 0.58)
        return (0.42, 0, 0, 0.58, 1, 1)
    if n.endswith('_door'):
        f = p.get('facing', 'north')
        return (0, 0, 0.8, 1, 1, 1) if f == 'north' else (0, 0, 0, 1, 1, 0.2) if f == 'south' else (0.8, 0, 0, 1, 1, 1) if f == 'west' else (0, 0, 0, 0.2, 1, 1)
    if n.endswith('_trapdoor'):
        if p.get('open') == 'true':
            f = p.get('facing', 'north')
            return (0, 0, 0.8, 1, 1, 1) if f == 'north' else (0, 0, 0, 1, 1, 0.2) if f == 'south' else (0.8, 0, 0, 1, 1, 1) if f == 'west' else (0, 0, 0, 0.2, 1, 1)
        return (0, 0, 0, 1, 0.2, 1) if p.get('half') == 'bottom' else (0, 0.8, 0, 1, 1, 1)
    if n.endswith('_bed'):
        return (0, 0, 0, 1, 0.56, 1)
    if n in ('chest', 'trapped_chest', 'ender_chest'):
        return (0.06, 0, 0.06, 0.94, 0.88, 0.94)
    if n.endswith('torch') or n.endswith('lantern') and n not in ('sea_lantern', 'jack_o_lantern') or n.endswith('candle') or n.startswith('potted_') \
            or n in ('flower_pot', 'end_rod', 'lightning_rod', 'iron_chain') or n.endswith('_chain') or n.endswith('_button'):
        return (0.3, 0, 0.3, 0.7, 0.6, 0.7)
    if n in ('ladder',) or n.endswith('_sign') or n.endswith('_banner') or n == 'vine':
        return (0.1, 0, 0.1, 0.9, 0.9, 0.9)
    if n in ('short_grass', 'fern', 'dead_bush', 'bush', 'firefly_bush') or n.endswith('_sapling') or n.endswith('_tulip') or n in (
            'poppy', 'dandelion', 'allium', 'azure_bluet', 'oxeye_daisy', 'cornflower', 'lily_of_the_valley', 'blue_orchid', 'wheat', 'carrots',
            'potatoes', 'beetroots', 'sweet_berry_bush', 'sugar_cane', 'tall_grass', 'large_fern', 'rose_bush', 'peony', 'lilac', 'sunflower'):
        return (0.2, 0, 0.2, 0.8, 0.7, 0.8)
    if n.endswith('campfire'):
        return (0, 0, 0, 1, 0.45, 1)
    return (0, 0, 0, 1, 1, 1)


def opaque(s):
    if s is None:
        return False
    return box_of(s) == (0, 0, 0, 1, 1, 1) and 'glass' not in s and 'leaves' not in s and short(s) not in ('water', 'air')


def iso(b, scale=8, side='se', cut=None, cutaway=None):
    """An isometric picture from the south-east (or 'nw'); `cut`: only blocks at or below that y;
    `cutaway`: leave out blocks with x + z (or -x - z) beyond that, to see in."""
    blocks = {p: s for p, s in b.blocks.items() if s and s != 'minecraft:air' and colour(s) is not None}
    if cut is not None:
        blocks = {p: s for p, s in blocks.items() if p[1] <= cut}
    if side == 'nw':
        blocks = {(-x, y, -z): s for (x, y, z), s in blocks.items()}
    if cutaway is not None:
        blocks = {p: s for p, s in blocks.items() if p[0] + p[2] <= cutaway}
    if not blocks:
        return Image.new('RGB', (10, 10), (30, 30, 30))
    c30, s30 = math.cos(math.radians(30)), 0.5
    xs = [p[0] for p in blocks]
    ys = [p[1] for p in blocks]
    zs = [p[2] for p in blocks]

    def proj(x, y, z):
        return ((x - z) * c30 * scale, (x + z) * s30 * scale - y * scale)
    corners = [proj(x, y, z) for x in (min(xs), max(xs) + 1) for y in (min(ys), max(ys) + 1) for z in (min(zs), max(zs) + 1)]
    minx = min(c[0] for c in corners)
    miny = min(c[1] for c in corners)
    W = int(max(c[0] for c in corners) - minx) + 4
    H = int(max(c[1] for c in corners) - miny) + 4
    img = Image.new('RGB', (W, H), (34, 38, 44))
    d = ImageDraw.Draw(img)

    def P(x, y, z):
        px, py = proj(x, y, z)
        return (px - minx + 2, py - miny + 2)
    order = sorted(blocks.items(), key=lambda kv: (kv[0][0] + kv[0][2], kv[0][1], kv[0][0]))
    for (x, y, z), s in order:
        bx0, by0, bz0, bx1, by1, bz1 = box_of(s)
        r, g, bb = colour(s)
        full = (bx0, by0, bz0, bx1, by1, bz1) == (0, 0, 0, 1, 1, 1)
        X0, X1, Y0, Y1, Z0, Z1 = x + bx0, x + bx1, y + by0, y + by1, z + bz0, z + bz1
        # Top.
        if not (full and opaque(blocks.get((x, y + 1, z)))):
            d.polygon([P(X0, Y1, Z0), P(X1, Y1, Z0), P(X1, Y1, Z1), P(X0, Y1, Z1)], fill=(r, g, bb))
        # South face (+z).
        if not (full and opaque(blocks.get((x, y, z + 1)))):
            d.polygon([P(X0, Y0, Z1), P(X1, Y0, Z1), P(X1, Y1, Z1), P(X0, Y1, Z1)], fill=(int(r * 0.78), int(g * 0.78), int(bb * 0.78)))
        # East face (+x).
        if not (full and opaque(blocks.get((x + 1, y, z)))):
            d.polygon([P(X1, Y0, Z0), P(X1, Y0, Z1), P(X1, Y1, Z1), P(X1, Y1, Z0)], fill=(int(r * 0.62), int(g * 0.62), int(bb * 0.62)))
    return img


def plan(b, y, scale=10, label=None):
    """A storey seen from above at feet level y: its floor (y - 1), what stands on it (y) and walls
    (blocks at y + 1) drawn darker; doors, beds, stairs and light marked."""
    x0, y0, z0, x1, y1, z1 = b.bounds()
    W, H = (x1 - x0 + 1) * scale, (z1 - z0 + 1) * scale + 14
    img = Image.new('RGB', (W, H), (34, 38, 44))
    d = ImageDraw.Draw(img)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            px, pz = (x - x0) * scale, (z - z0) * scale + 14
            here = b.blocks.get((x, y, z))
            head = b.blocks.get((x, y + 1, z))
            floor = b.blocks.get((x, y - 1, z))
            c = None
            if head and head != 'minecraft:air' and opaque(head):
                c = tuple(int(v * 0.55) for v in colour(head))
            elif here and here != 'minecraft:air':
                c = colour(here)
            elif floor and floor != 'minecraft:air':
                c = tuple(int(v * 0.85) for v in colour(floor))
            if c:
                d.rectangle([px, pz, px + scale - 1, pz + scale - 1], fill=c)
            n = short(here) if here else ''
            mark = None
            if n.endswith('_door'):
                mark = (255, 255, 255)
            elif n.endswith('_stairs'):
                mark = (255, 220, 0)
            elif n.endswith('_bed'):
                mark = (255, 60, 60)
            elif n == 'ladder':
                mark = (0, 220, 255)
            elif 'lantern' in n or 'torch' in n or 'candle' in n:
                mark = (255, 255, 120)
            if mark:
                d.rectangle([px + scale // 3, pz + scale // 3, px + scale - scale // 3, pz + scale - scale // 3], fill=mark)
    d.text((2, 1), label or f'y {y}', fill=(230, 230, 230))
    return img


def sheet(b, out, storeys=None, scale=None, cutaways=True):
    """Two isometric views, a cutaway, and plans of each storey (feet levels), side by side."""
    x0, y0, z0, x1, y1, z1 = b.bounds()
    span = max(x1 - x0, z1 - z0, y1 - y0)
    scale = scale or max(3, min(12, int(420 / max(10, span))))
    pics = [iso(b, scale, 'se'), iso(b, scale, 'nw')]
    if cutaways:
        mid = (x0 + x1 + z0 + z1) // 2
        pics.append(iso(b, scale, 'se', cutaway=mid))
    storeys = storeys if storeys is not None else guess_storeys(b)
    ps = max(4, min(12, int(300 / max(10, x1 - x0 + 1))))
    plans = [plan(b, y, ps) for y in storeys]
    W = sum(p.width for p in pics) + 10 * len(pics)
    W = max(W, sum(p.width for p in plans) + 10 * len(plans))
    H = max(p.height for p in pics) + 10 + (max(p.height for p in plans) if plans else 0) + 10
    img = Image.new('RGB', (W, H), (20, 22, 26))
    x = 0
    for p in pics:
        img.paste(p, (x, 0))
        x += p.width + 10
    x = 0
    yy = max(p.height for p in pics) + 10
    for p in plans:
        img.paste(p, (x, yy))
        x += p.width + 10
    img.save(out)
    return out


def guess_storeys(b):
    """Feet levels with many floor cells (cells with something standable under air)."""
    counts = {}
    for (x, y, z), s in b.blocks.items():
        if s != 'minecraft:air' and opaque(s) and y >= -1:
            above = b.blocks.get((x, y + 1, z))
            if above is None or above == 'minecraft:air' or not opaque(above):
                counts[y + 1] = counts.get(y + 1, 0) + 1
    if not counts:
        return [0]
    best = sorted(counts.items(), key=lambda kv: -kv[1])
    out = []
    for y, n in best:
        if n < 6:
            continue
        if all(abs(y - o) >= 3 for o in out):
            out.append(y)
        if len(out) >= 5:
            break
    return sorted(out) or [0]


if __name__ == '__main__':
    out = sys.argv[1]
    mod, fn = sys.argv[2].split('.')
    args = [int(a) if a.lstrip('-').isdigit() else a for a in sys.argv[3:]]
    m = __import__(mod)
    b = getattr(m, fn)(*args)
    print(sheet(b, out))
