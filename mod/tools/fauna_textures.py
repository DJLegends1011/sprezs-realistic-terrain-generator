"""Coats for the mod's own animals (fauna/fauna.json, those with "built"), into mod/common's
textures/entity/fauna/<id>.png and <id>_baby.png, and their spawn eggs. Every one is painted from
nothing: none of Minecraft's own textures is read.

* An animal on a vanilla body (a bear, a goat...) is painted by fauna_coats.py onto that body's
  shape, which comes from the game: run `gradlew :common:bodyShapes` first, in mod/.
* A deer is painted onto the deer model's own layout (DeerModel.java): darker back, paler belly,
  a pale rump, black nose and hooves, antlers in bone.
* One with a body plan of its own (a seal, an eagle...) is painted onto that (fauna/bodies.json).

usage: python -I fauna_textures.py [--sheet picture.png | --templates folder]

With --sheet it paints the animals on vanilla bodies, writes a picture of them all and changes
nothing else. With --templates it writes each animal's texture layout into the folder for artists
to paint over (docs/ART.md), and changes nothing else.
"""
import colorsys
import json
import os
import random
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import fauna_coats  # noqa: E402
from written import Written  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, '..', '..'))
BODY_SHAPES = os.path.join(ROOT, 'mod', 'common', 'build', 'body-shapes.json')


def hex_rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def ramp_at(ramp, t):
    """The colour a fraction t (0 dark to 1 light) along a ramp of hex colours."""
    t = min(max(t, 0.0), 1.0) * (len(ramp) - 1)
    i = min(int(t), len(ramp) - 2)
    f = t - i
    a, b = hex_rgb(ramp[i]), hex_rgb(ramp[i + 1])
    return tuple(round(a[k] + (b[k] - a[k]) * f) for k in range(3))


# The deer model's boxes (DeerModel.java): name -> (u, v, w, h, d). The snout and the moose's
# bell differ by kind.
def deer_boxes(antlers):
    moose = antlers == 'moose'
    boxes = {
        'body': (0, 34, 7, 7, 16),
        'tail': (48, 34, 2, 4, 1),
        'neck': (0, 0, 3, 10, 4),
        'skull': (14, 0, 4, 4, 6),
        'snout': (34, 0, 4, 4, 4) if moose else (34, 0, 3, 3, 3),
        'ear_l': (50, 0, 2, 2, 1),
        'ear_r': (50, 4, 2, 2, 1),
        'leg': (0, 16, 2, 11, 2),
    }
    if moose:
        boxes['bell'] = (58, 0, 1, 3, 2)
    return boxes


def faces(u, v, w, h, d):
    """A box's six faces in its texture: name -> (x, y, width, height)."""
    return {
        'top': (u + d, v, w, d), 'bottom': (u + d + w, v, w, d),
        'right': (u, v + d, d, h), 'front': (u + d, v + d, w, h),
        'left': (u + d + w, v + d, d, h), 'back': (u + d + w + d, v + d, w, h),
    }


def paint_deer(a, size=64):
    coat = a['coat']
    ramp = coat['ramp']
    rump = hex_rgb(coat['rump']) if 'rump' in coat else None
    rnd = random.Random(a['id'])
    im = Image.new('RGBA', (size, size), (0, 0, 0, 0))
    px = im.load()

    def put(x, y, c, jitter=0.06):
        k = 1 + rnd.uniform(-jitter, jitter)
        px[x, y] = (*(max(0, min(255, round(ch * k))) for ch in c), 255)

    def fill(rect, colour_at):
        x0, y0, w, h = rect
        for y in range(h):
            for x in range(w):
                put(x0 + x, y0 + y, colour_at(x, y, w, h))

    side = lambda x, y, w, h: ramp_at(ramp, 0.35 + 0.35 * y / max(h - 1, 1))
    boxes = deer_boxes(a.get('antlers', ''))
    for name, (u, v, w, h, d) in boxes.items():
        f = faces(u, v, w, h, d)
        if name == 'leg':
            # Darker below, black hooves.
            for fn, rect in f.items():
                fill(rect, lambda x, y, w, h: (20, 16, 14) if y == h - 1 and fn not in ('top', 'bottom') else ramp_at(ramp, 0.45 - 0.3 * y / max(h - 1, 1)))
            continue
        fill(f['top'], lambda x, y, w, h: ramp_at(ramp, 0.2))
        fill(f['bottom'], lambda x, y, w, h: ramp_at(ramp, 1.0 if rump else 0.8))
        for fn in ('right', 'left', 'front', 'back'):
            fill(f[fn], side)
        if name == 'body' and rump:
            # The rump: the back face and the rear of the flanks.
            fill(f['back'], lambda x, y, w, h: rump)
            for fn, near_rear in (('right', lambda x, w: x < 3), ('left', lambda x, w: x >= w - 3)):
                rx, ry, rw, rh = f[fn]
                for y in range(rh):
                    for x in range(rw):
                        if near_rear(x, rw) and y >= 1:
                            put(rx + x, ry + y, rump)
        if name == 'body' and 'spots' in coat:
            spot = hex_rgb(coat['spots'])
            for fn in ('right', 'left', 'top'):
                rx, ry, rw, rh = f[fn]
                for _ in range(rw * rh // 9):
                    put(rx + rnd.randrange(rw), ry + rnd.randrange(max(rh - 2, 1)), spot)
        if name == 'tail':
            fill(f['back'], lambda x, y, w, h: rump or ramp_at(ramp, 0.3))
            fill(f['bottom'], lambda x, y, w, h: rump or ramp_at(ramp, 0.6))
        if name == 'neck' and a.get('antlers') in ('red', 'reindeer'):
            # A darker mane (red deer, elk) or a pale one (reindeer).
            mane = ramp_at(ramp, 0.1) if a['antlers'] == 'red' else ramp_at(ramp, 1.0)
            fill(f['front'], lambda x, y, w, h: mane)
        if name == 'skull':
            # Eyes: a black pixel near the front of each side, a little above the middle.
            for fn, ex in (('right', lambda w: w - 2), ('left', lambda w: 1)):
                rx, ry, rw, rh = f[fn]
                put(rx + ex(rw), ry + 1, (16, 12, 10), 0)
        if name == 'snout':
            # A black nose at the front's bottom; a pale band behind it on white-tails.
            rx, ry, rw, rh = f['front']
            for x in range(rw):
                put(rx + x, ry + rh - 1, (22, 18, 16), 0.02)
            if a.get('antlers') == 'white_tailed':
                for fn in ('right', 'left', 'top'):
                    rx, ry, rw, rh = f[fn]
                    for y in range(rh):
                        put(rx + (rw - 1 if fn == 'right' else 0) if fn != 'top' else rx, ry + y, (232, 226, 214))
        if name.startswith('ear'):
            fill(f['front'], lambda x, y, w, h: ramp_at(ramp, 0.9))
    # Antlers: bone, darker toward the base, over the whole antler region.
    for y in range(12, 32):
        for x in range(40, 64):
            put(x, y, ramp_at(['#5e4a36', '#8a7458', '#b4a284', '#d6cab0'], 0.3 + 0.7 * (y - 12) / 20), 0.08)
    return im


def paint_plan(a, plan):
    """A coat painted onto a body plan's layout (fauna/bodies.json): each box's faces by its
    paint, fur darker on top and paler below, eyes and teeth where the plan marks them."""
    coat = a['coat']
    ramp = coat['ramp']
    rnd = random.Random(a['id'])
    tw, th = plan['texture']
    im = Image.new('RGBA', (tw, th), (0, 0, 0, 0))
    px = im.load()
    speckle = hex_rgb(coat['speckle']) if 'speckle' in coat else None

    def put(x, y, c, jitter=0.06):
        if 0 <= x < tw and 0 <= y < th:
            k = 1 + rnd.uniform(-jitter, jitter)
            px[x, y] = (*(max(0, min(255, round(ch * k))) for ch in c), 255)

    def fill(rect, colour_at, spots=False):
        x0, y0, w, h = rect
        for y in range(h):
            for x in range(w):
                c = colour_at(x, y, w, h)
                put(x0 + x, y0 + y, speckle if spots and speckle and rnd.random() < 0.1 else c)

    def flat(c, lo=0.9, hi=1.05):
        """A plain colour, a little darker toward each face's bottom."""
        return lambda x, y, w, h: tuple(round(ch * (hi - (hi - lo) * y / max(h - 1, 1))) for ch in c)

    for part in plan['parts']:
        name = part['name']
        for box in part['boxes']:
            (u, v), (w, h, d) = box['uv'], [round(s) for s in box['size']]
            f = faces(u, v, w, h, d)
            paint = box.get('paint', 'fur')
            if paint == 'fur' and name == 'head' and 'face' in coat:
                paint = 'face'
            special = {
                'skin': coat.get('skin'), 'limb': coat.get('limbs'), 'neck': coat.get('neck'), 'horn': coat.get('horn', '#e8e0c8'),
                'beak': coat.get('beak', '#d8c070'), 'dark': '#181818', 'face': coat.get('face'),
            }.get(paint)
            if special:
                for rect in f.values():
                    fill(rect, flat(hex_rgb(special)))
            else:
                fill(f['top'], lambda x, y, w, h: ramp_at(ramp, 0.2), True)
                fill(f['bottom'], lambda x, y, w, h: hex_rgb(coat['belly']) if 'belly' in coat else ramp_at(ramp, 0.85))
                for fn in ('right', 'left', 'front', 'back'):
                    fill(f[fn], lambda x, y, w, h: ramp_at(ramp, 0.3 + 0.4 * y / max(h - 1, 1)), True)
                if name == 'body' and 'saddle' in coat:
                    fill(f['top'], flat(hex_rgb(coat['saddle'])))
            if box.get('eyes'):
                eye = hex_rgb(coat.get('eye', '#141010'))
                for fn, ex in (('right', lambda w: w - 2), ('left', lambda w: 1)):
                    rx, ry, rw, rh = f[fn]
                    put(rx + max(0, min(rw - 1, ex(rw))), ry + min(1, rh - 1), eye, 0)
            if box.get('teeth'):
                for fn in ('right', 'left'):
                    rx, ry, rw, rh = f[fn]
                    for x in range(0, rw, 2):
                        put(rx + x, ry + rh - 1, (236, 232, 214), 0.02)
    return im


def paint_egg(a):
    """A spawn egg in the animal's colours: the shell its coat's middle shade, speckled with its
    darkest and its belly's (or lightest), a highlight up its left side, a darker rim."""
    coat = a['coat']
    ramp = [hex_rgb(c) for c in coat['ramp']]
    shell = ramp[2]
    spot = [ramp[0], hex_rgb(coat['belly']) if 'belly' in coat else ramp[4]]
    rnd = random.Random(a['id'] + '_egg')
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    px = im.load()
    inside = set()
    for y in range(1, 16):
        t = (y - 9.0) / 7.0
        half = 5.4 * max(0.0, 1 - t * t) ** 0.5 * (0.78 + 0.22 * (y - 1) / 14)
        for x in range(16):
            if abs(x + 0.5 - 8) <= half:
                inside.add((x, y))
    for (x, y) in inside:
        edge = any((x + dx, y + dy) not in inside for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))
        c = tuple(round(v * 0.62) for v in shell) if edge else shell
        px[x, y] = (*c, 255)
    for _ in range(9):
        x, y = rnd.randint(4, 11), rnd.randint(3, 14)
        c = spot[rnd.randint(0, 1)]
        for dx, dy in ((0, 0), (1, 0), (0, 1)) if rnd.random() < 0.5 else ((0, 0),):
            p = (x + dx, y + dy)
            if p in inside and not any((p[0] + ex, p[1] + ey) not in inside for ex, ey in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                px[p] = (*c, 255)
    for (x, y) in ((5, 4), (5, 5), (4, 6), (4, 7)):
        if (x, y) in inside:
            px[x, y] = (*tuple(min(255, round(v * 1.35 + 20)) for v in shell), 255)
    return im


def body_of(a, plans, young=False):
    """The name of the body an animal wears in body-shapes.json (its young's, if they have one)."""
    if a['base'] == 'deer':
        return 'deer/' + (a.get('antlers') or 'red')
    if a['base'] in plans:
        return 'plan/' + a['base']
    name = a['base'] + ('/' + a['model'] if a.get('model') else '')
    if 'hump' in (a.get('show') or []) and not young:
        name = 'cow/humped'
    return name + ('_baby' if young else '')


# Which way a face looks, from its normal (y down, the front toward -z, x to the animal's left).
SIDES = {(0, -1, 0): 'top', (0, 1, 0): 'bottom', (0, 0, -1): 'front', (0, 0, 1): 'back', (1, 0, 0): 'left', (-1, 0, 0): 'right'}


def templates(animals, plans, shapes, folder):
    """For artists: each animal's texture laid out as its body uses it (docs/ART.md). <id>.png is the
    texture's size, each face of each box filled with its part's colour (lighter on top, darker
    underneath), to paint over; <id>_guide.png is the same eight times as big, each face outlined and
    named by its part and the way it looks. Only for artists' own machines: the shapes of vanilla's
    bodies are the game's, so templates are never kept in the repository."""
    from PIL import ImageDraw, ImageFont
    os.makedirs(folder, exist_ok=True)
    font = ImageFont.load_default()
    made = 0
    for a in animals:
        for young in (False, True):
            name = body_of(a, plans, young)
            shape = shapes.get(name)
            if shape is None:
                continue
            tw, th = shape['texture']
            im = Image.new('RGBA', (tw, th), (0, 0, 0, 0))
            big = Image.new('RGBA', (tw * 8, th * 8), (32, 32, 32, 255))
            draw, guide = ImageDraw.Draw(im), ImageDraw.Draw(big)
            for f in shape['faces']:
                us = [c[3] for c in f['corners']]
                vs = [c[4] for c in f['corners']]
                u0, u1, v0, v1 = round(min(us)), round(max(us)), round(min(vs)), round(max(vs))
                if u1 <= u0 or v1 <= v0:
                    continue
                part = f['part'].rsplit('/', 1)[-1] or 'root'
                side = SIDES.get(tuple(round(n) for n in f['normal']), '')
                hue = fauna_coats.hash01(part, 7)
                light = {'top': 1.0, 'bottom': 0.55}.get(side, 0.8)
                colour = tuple(round(255 * light * v) for v in colorsys.hsv_to_rgb(hue, 0.55, 0.9)) + (255,)
                draw.rectangle([u0, v0, u1 - 1, v1 - 1], fill=colour)
                guide.rectangle([u0 * 8, v0 * 8, u1 * 8 - 1, v1 * 8 - 1], fill=colour, outline=(16, 16, 16, 255))
                label = f'{part} {side}'.strip()
                if guide.textlength(label, font=font) < (u1 - u0) * 8 - 2 and (v1 - v0) * 8 >= 12:
                    guide.text((u0 * 8 + 2, v0 * 8 + 1), label, fill=(16, 16, 16, 255), font=font)
            stem = a['id'] + ('_baby' if young else '')
            im.save(os.path.join(folder, stem + '.png'))
            big.save(os.path.join(folder, stem + '_guide.png'))
            made += 1
    print(made, 'templates in', folder)


def main():
    animals = json.load(open(os.path.join(ROOT, 'fauna', 'fauna.json'), encoding='utf-8'))
    plans = json.load(open(os.path.join(ROOT, 'fauna', 'bodies.json'), encoding='utf-8'))
    animals = [a for a in animals if a.get('built')]
    if not os.path.exists(BODY_SHAPES):
        sys.exit(f"No {os.path.relpath(BODY_SHAPES, ROOT)}: run `gradlew :common:bodyShapes` in mod/ first")
    if '--templates' in sys.argv:
        templates(animals, plans, json.load(open(BODY_SHAPES, encoding='utf-8')), sys.argv[sys.argv.index('--templates') + 1])
        return
    bodies = fauna_coats.load_bodies(BODY_SHAPES)
    if '--sheet' in sys.argv:
        vanilla = [a for a in animals if a['base'] in fauna_coats.BODY_LOOKS]
        fauna_coats.sheet(vanilla, bodies).save(sys.argv[sys.argv.index('--sheet') + 1])
        return
    # (Not those art/ has, drawn by hand; and a baby's coat taken out where there's no baby body
    # to wear it: tools/written.py.)
    written = Written('fauna_textures')
    coats, eggs = 'assets/terraintool/textures/entity/fauna', 'assets/terraintool/textures/item'
    for a in animals:
        written.save(f"{eggs}/{a['id']}_spawn_egg.png", paint_egg(a))
        if a['base'] in plans:
            adult = young = paint_plan(a, plans[a['base']])
        elif a['base'] == 'deer':
            adult = young = paint_deer(a)
        else:
            adult, young = (fauna_coats.paint(a, bodies, y)[1] for y in (False, True))
        written.save(f"{coats}/{a['id']}.png", adult)
        if young:
            written.save(f"{coats}/{a['id']}_baby.png", young)
    written.finish()
    print(len(animals), 'coats')


if __name__ == '__main__':
    main()
