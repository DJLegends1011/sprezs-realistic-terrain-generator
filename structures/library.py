"""Builds every structure template and writes the generator's library of them:
crates/mc-export/src/structures/library.bin, which the generator embeds.

Each piece module (in pieces/) lists its templates (`templates()`: names and builders) and its
kinds of structure (`KINDS`: what a structure is made of, where it goes, how many there are).
Every template is checked (checks.py) and must have no errors to go in.

Builds made by people in the game (`builds/`, read by builds.py) go in beside them, each from the
world generation `builds/builds.json` gives it: a replacement takes the place of the template of
its name in worlds of that generation and later, which keeps the code-made one. They are judged
by eye, so what the checks find in them is shown and nothing more.

    python -I library.py            # build, check and write the library
    python -I library.py --check    # is library.bin what this makes? (the automated checks ask)
    python -I library.py --list     # what is in it
    python -I library.py --only med_house_3 --render out.png

The file: gzip of b'TTSL', u32 version, u32 header length, the header (JSON: the palette of
block states, each state turned a quarter clockwise, the templates, the kinds), then every
template's cells as u16 (0: void, i: palette[i - 1]), y then z then x.
"""
import gzip
import json
import os
import struct
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, 'pieces'))

import builds  # noqa: E402
import checks  # noqa: E402
from kit import check, snbt, entity_snbt, turn_state, short, parse, state  # noqa: E402

OUT = os.path.join(HERE, '..', 'crates', 'mc-export', 'src', 'structures', 'library.bin')
VERSION = 1
MODULES = ['medi_set', 'more_sets']


def collect():
    templates, kinds = [], []
    for name in MODULES:
        try:
            m = __import__(name)
        except ImportError as e:
            if name == 'more_sets':
                continue
            raise
        templates += m.templates()
        kinds += m.KINDS
    return templates, kinds


def base_cells(b):
    """The columns it stands on at the ground: solid blocks at y -1 to 1 (not plants)."""
    out = set()
    for (x, y, z), s in b.blocks.items():
        if -1 <= y <= 1 and s != 'minecraft:air' and checks.shape(s).boxes:
            out.add((x, z))
    return out


# Ground that is the land's own: where a column of a template is nothing but these from its foot
# up (a lawn, a terrace's fill, a pad of snow, the desert floor), the generator levels the land
# itself there instead of laying them, so the ground keeps the land's blocks, layers and plants.
NATURAL = ('minecraft:grass_block', 'minecraft:dirt', 'minecraft:snow_block', 'minecraft:sand', 'minecraft:red_sand')


def take_earth(b):
    """Takes out its columns of natural ground (from the column's foot, at y -1 or below, up
    through nothing else) and gives each column's height for the land (its first air)."""
    foot = {}
    for (x, y, z) in b.blocks:
        foot[(x, z)] = min(foot.get((x, z), y), y)
    earth = {}
    for (x, z), y0 in foot.items():
        if y0 > -1:
            continue
        y = y0
        while (x, y, z) in b.blocks and b.blocks[(x, y, z)].split('[')[0] in NATURAL and (x, y, z) not in b.marks:
            y += 1
        if y - 1 < -1 or y == y0:
            continue
        for yy in range(y0, y):
            del b.blocks[(x, yy, z)]
        earth[(x, z)] = y
    return earth


def export_template(name, b, palette, index):
    # Its base (the columns it stands on) as built, lawns and all: what it is fitted by.
    base = sorted(base_cells(b))
    earth = take_earth(b)
    if b.auto_air:
        b.air_columns()
    x0, y0, z0, x1, y1, z1 = b.bounds()
    sx, sy, sz = x1 - x0 + 1, y1 - y0 + 1, z1 - z0 + 1
    cells = [0] * (sx * sy * sz)
    for (x, y, z), s in b.blocks.items():
        if s not in index:
            index[s] = len(palette)
            palette.append(s)
        cells[((y - y0) * sz + (z - z0)) * sx + (x - x0)] = index[s] + 1
    marks = []
    for (x, y, z), m in sorted(b.marks.items()):
        s = b.blocks.get((x, y, z))
        if s:
            data = snbt(s, m)
            if data:
                marks.append([x, y, z, data])
    ents = [[x, y, z, ident, entity_snbt(nbt) if nbt else ''] for (x, y, z, ident, nbt) in b.entities]
    anchors = []
    if 'door' not in b.anchors and b.anchors.get('door_part'):
        b.anchors['door'] = b.anchors['door_part'][:1]
    for aname, lst in sorted(b.anchors.items()):
        for (x, y, z, f, info) in lst:
            anchors.append([aname, x, y, z, f or '', info])
    piles = []
    for (x, z), s in sorted(b.piles.items()):
        if s not in index:
            index[s] = len(palette)
            palette.append(s)
        piles.append([x, z, index[s]])
    found = -1
    if b.foundation:
        if b.foundation not in index:
            index[b.foundation] = len(palette)
            palette.append(b.foundation)
        found = index[b.foundation]
    t = {
        'name': name, 'min': [x0, y0, z0], 'size': [sx, sy, sz], 'marks': marks, 'entities': ents, 'anchors': anchors,
        'piles': piles, 'foundation': found, 'pads': [list(p) for p in b.pads], 'kind': b.kind,
        'base': [list(c) for c in base], 'hill': [[x, z, h] for (x, z), h in sorted(b.hill.items())],
        'earth': [[x, z, h] for (x, z), h in sorted(earth.items())],
    }
    return t, cells


def close_turns(palette, index):
    """Every state's quarter turn, added to the palette as needed (so turning stays in it)."""
    i = 0
    turn = []
    while i < len(palette):
        t = turn_state(palette[i], 1)
        if t not in index:
            index[t] = len(palette)
            palette.append(t)
        turn.append(index[t])
        i += 1
    return turn


def main():
    args = sys.argv[1:]
    only = None
    if '--only' in args:
        only = set(args[args.index('--only') + 1].split(','))
    render_to = args[args.index('--render') + 1] if '--render' in args else None
    templates, kinds = collect()
    made = builds.collect(dict(templates))
    if '--list' in args:
        for n, _ in templates:
            print(n)
        for n, since, replaces, _, _ in made:
            print(n, 'from generation', since, f'(in place of {replaces})' if replaces else '(new)')
        for k in kinds:
            print('kind', k['id'], k['name'], k.get('continents'))
        return
    # New buildings (not replacements) are templates kinds may name.
    names = {n for n, _ in templates} | {n for n, _, replaces, _, _ in made if not replaces}
    # Every template a kind names must exist.
    for k in kinds:
        for ref in kind_refs(k):
            if ref not in names:
                raise SystemExit(f'kind {k["id"]} names a template that is not built: {ref}')
    palette, index = [], {}
    out_t, out_cells = [], []
    failed = []
    t0 = time.time()
    for name, fn in templates:
        if only and name not in only:
            continue
        b = fn()
        b.name = name
        bad = check(b.blocks.values())
        if bad:
            failed.append((name, ['invalid: ' + x for x in bad[:5]]))
            continue
        probs = checks.run(b)
        errs = [t for (lv, t) in probs if lv == 'error']
        if errs:
            failed.append((name, errs[:6]))
        if render_to:
            import render
            render.sheet(b, render_to if len(only or ()) <= 1 else render_to.replace('.png', f'_{name}.png'))
        t, cells = export_template(name, b, palette, index)
        t['at'] = sum(len(c) for c in out_cells)
        out_t.append(t)
        out_cells.append(cells)
    for name, since, replaces, b, notes in made:
        if only and name not in only:
            continue
        bad = check(b.blocks.values())
        if bad:
            failed.append((f'builds/{name}', ['invalid: ' + x for x in bad[:5]]))
            continue
        for note in notes + [t for (_, t) in checks.run(b)]:
            print(f'builds/{name}: {note}')
        if render_to:
            import render
            render.sheet(b, render_to.replace('.png', f'_build_{name}.png'))
        t, cells = export_template(name, b, palette, index)
        t['since'] = since
        if replaces:
            t['replaces'] = replaces
        t['at'] = sum(len(c) for c in out_cells)
        out_t.append(t)
        out_cells.append(cells)
    if failed:
        for name, errs in failed:
            print(f'{name}:')
            for e in errs:
                print('   ', e)
        raise SystemExit(f'{len(failed)} templates have errors; library not written')
    # Every block a kind names (paving, road surfaces, walls, steps in each facing): in the
    # palette, in its canonical form, so the generator finds it.
    names_set = names

    def canon(v):
        if isinstance(v, str) and v.startswith('minecraft:') and v not in names_set:
            c = state(*parse(v))
            if c not in index:
                index[c] = len(palette)
                palette.append(c)
            return c
        if isinstance(v, list):
            return [canon(x) for x in v]
        if isinstance(v, dict):
            out = {}
            for k_, x in v.items():
                if k_ in ('animals', 'continents', 'exclude', 'name', 'blurb', 'id'):
                    out[k_] = x
                    continue
                if k_ == 'steps' and isinstance(x, str):
                    for f in ('north', 'east', 'south', 'west'):
                        canon(f'{x}[facing={f},half=bottom,shape=straight,waterlogged=false]')
                out[k_] = canon(x)
            return out
        return v
    kinds = [canon(k) for k in kinds]
    turn = close_turns(palette, index)
    bad = check(palette)
    if bad:
        raise SystemExit('invalid states: ' + '; '.join(bad[:8]))
    header = json.dumps({'palette': palette, 'turn': turn, 'templates': out_t, 'kinds': kinds}, separators=(',', ':')).encode('utf-8')
    body = b''.join(struct.pack(f'<{len(c)}H', *c) for c in out_cells)
    raw = b'TTSL' + struct.pack('<II', VERSION, len(header)) + header + body
    if '--check' in args:
        # Unpacked, so a different zlib's compression of the same library doesn't count.
        try:
            kept = gzip.decompress(open(OUT, 'rb').read())
        except (OSError, EOFError):
            kept = b''
        if kept != raw:
            raise SystemExit('crates/mc-export/src/structures/library.bin is not what structures/library.py makes from this '
                             'tree: make it with library.py, never by hand (the generator places whatever it holds)')
        print('library.bin is what library.py makes')
        return
    if only:
        print(f'{len(out_t)} templates built and checked ({time.time() - t0:.1f}s); not written (--only)')
        return
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, 'wb') as f:
        f.write(gzip.compress(raw, 9, mtime=0))
    total = sum(len(c) for c in out_cells)
    print(f'{len(out_t)} templates, {len(kinds)} kinds, {len(palette)} states, {total} cells: {os.path.getsize(OUT) // 1024} KB ({time.time() - t0:.1f}s)')


def kind_refs(k):
    out = []

    def walk(v):
        if isinstance(v, dict):
            for key, x in v.items():
                if key in ('t', 'templates', 'landmark', 'center', 'with', 'lamp', 'bench', 'trees', 'piece'):
                    if isinstance(x, str):
                        out.append(x)
                    elif isinstance(x, list):
                        for y in x:
                            if isinstance(y, str):
                                out.append(y)
                            elif isinstance(y, list) and y and isinstance(y[0], str):
                                out.append(y[0])
                else:
                    walk(x)
        elif isinstance(v, list):
            for x in v:
                walk(x)
    walk({k_: v for k_, v in k.items() if k_ not in ('name', 'blurb', 'continents', 'id', 'site')})
    return out


if __name__ == '__main__':
    main()
