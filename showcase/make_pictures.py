"""The continents' pictures for the game's Customize screen, from the screenshots picked in
picks.json: each cropped to 16:9, scaled to 960 x 540 and saved as a JPEG in the mod's resources
(assets/terraintool/continents/<slug>_<n>.jpg; the mod reads them with ImageIO). Pictures of
continents no longer picked, or beyond a continent's count, are removed.

    python -I make_pictures.py [screenshots dir]
"""
import json
import os
import re
import sys
import unicodedata

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, '..', 'mod', 'common', 'src', 'main', 'resources', 'assets', 'terraintool', 'continents')
W, H, QUALITY = 960, 540, 85


def slug(name):
    """As the mod has it (CustomizeContinentsScreen.slug): accents dropped, lower case, runs of anything else to _."""
    plain = ''.join(c for c in unicodedata.normalize('NFD', name) if unicodedata.category(c) != 'Mn')
    return re.sub(r'^_+|_+$', '', re.sub(r'[^a-z0-9]+', '_', plain.lower()))


def main():
    shots = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.environ['APPDATA'], '.minecraft', 'screenshots')
    with open(os.path.join(HERE, 'picks.json'), encoding='utf-8') as f:
        picks = {k: v for k, v in json.load(f).items() if not k.startswith('_')}
    os.makedirs(OUT, exist_ok=True)
    wanted = set()
    total = 0
    for name, files in picks.items():
        for n, rel in enumerate(files, 1):
            out = os.path.join(OUT, f'{slug(name)}_{n}.jpg')
            wanted.add(os.path.basename(out))
            im = Image.open(os.path.join(shots, rel)).convert('RGB')
            w, h = im.size
            if w * 9 > h * 16:
                cw = h * 16 // 9
                im = im.crop(((w - cw) // 2, 0, (w - cw) // 2 + cw, h))
            elif w * 9 < h * 16:
                ch = w * 9 // 16
                im = im.crop((0, (h - ch) // 2, w, (h - ch) // 2 + ch))
            im.resize((W, H), Image.LANCZOS).save(out, quality=QUALITY, optimize=True, progressive=True)
            total += os.path.getsize(out)
        print(f'{name}: {len(files)} pictures ({slug(name)})')
    for f in os.listdir(OUT):
        if f.endswith('.jpg') and f not in wanted:
            os.remove(os.path.join(OUT, f))
            print(f'removed {f}')
    print(f'{len(wanted)} pictures, {total / 1e6:.1f} MB')


if __name__ == '__main__':
    main()
