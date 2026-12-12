"""Pictures of each kind of structure for the Customize screen's Structures page: its main
template (a single's first, a hamlet's or village's landmark) drawn from the south-east as the
reviews draw them, on a clear ground, shrunk to a thumbnail.

    python -I thumbs.py            # every kind, into the mod's GUI textures
    python -I thumbs.py lighthouse # only those named

Written to the mod's resources, assets/terraintool/textures/gui/structures/<kind>.png.
"""
import os
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, 'pieces'))

import render  # noqa: E402
from library import collect  # noqa: E402

# The mod's resources: mod/common's where the loaders are subprojects, else mod's own.
MOD = os.path.join(HERE, '..', 'mod')
RESOURCES = os.path.join(MOD, 'common', 'src', 'main', 'resources') if os.path.isdir(os.path.join(MOD, 'common')) else os.path.join(MOD, 'src', 'main', 'resources')
OUT = os.path.join(RESOURCES, 'assets', 'terraintool', 'textures', 'gui', 'structures')
W, H = 96, 64
# Drawn this many times larger, then shrunk (so edges are smooth).
SUPER = 4
BG = (34, 38, 44)


def main_template(kind):
    if kind.get('layout') in ('village', 'cluster'):
        style = kind.get('style', {})
        return (style.get('landmark') or style.get('houses', {}).get('t') or [None])[0]
    return (kind.get('templates') or [None])[0]


def picture(b, keep_from):
    """The build drawn from the south-east, its background clear, fitted to W x H."""
    kept = {p: s for p, s in b.blocks.items() if p[1] >= keep_from}
    b.blocks, full = kept, b.blocks
    try:
        x0, y0, z0, x1, y1, z1 = b.bounds()
        span = max(x1 - x0 + z1 - z0, 2 * (y1 - y0), 8)
        img = render.iso(b, scale=max(2, int(SUPER * 1.4 * W / span)), side='se').convert('RGBA')
    finally:
        b.blocks = full
    # The renderer's backdrop made clear.
    px = img.load()
    for y in range(img.height):
        for x in range(img.width):
            if px[x, y][:3] == BG:
                px[x, y] = (0, 0, 0, 0)
    img.thumbnail((W * SUPER, H * SUPER), Image.LANCZOS)
    img = img.resize((max(1, img.width // SUPER), max(1, img.height // SUPER)), Image.LANCZOS)
    out = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    out.paste(img, ((W - img.width) // 2, (H - img.height) // 2), img)
    return out


def main():
    only = set(sys.argv[1:])
    templates, kinds = collect()
    builders = dict(templates)
    os.makedirs(OUT, exist_ok=True)
    for kind in kinds:
        if only and kind['id'] not in only:
            continue
        name = main_template(kind)
        if name not in builders:
            print(f'{kind["id"]}: no template to draw')
            continue
        b = builders[name]()
        # Above the ground, but for what is meant to be seen below it (a wreck's hull, a bridge's floor).
        keep_from = -40 if kind.get('fit') in ('seabed', 'span') else -1
        path = os.path.join(OUT, f'{kind["id"]}.png')
        picture(b, keep_from).save(path)
        print(f'{kind["id"]}: {name}')


if __name__ == '__main__':
    main()
