"""Writes every template of the library into a showroom world as a datapack: a row of plots for
each kind of structure (its templates side by side), a road along the front of each row, a sign
at each plot naming the kind and the template. In the game, `function showroom:start` builds the
rows one after another (each row's chunks force-loaded while it is built; `strict`: no block
updates, as the generator places them), then says SAVE (the dev client's DevShots saves the
world on it).

The ground is flat, so what the generator fits to the land shows here as built: terraces and
a mine's tunnel stand on the grass, stilts and piles reach down to it.

With --builders it is a world to build replacements in (docs/BUILDING.md): each plot is its
template's box, with structure void wherever the template leaves the land as it is, a structure
block in Data mode at each of its named places shown (its door), and above its north-west corner
the structure block that saves it (several for a box wider than 48 blocks, a part each), named
for builds/. Stilts aren't carried down to the ground (the generator does that), animals stand
still, and nothing grows, melts or spawns.

usage: python -I preview.py <world folder> [--builders] [--save-at <tick>] [kind ...]
"""
import json
import os
import shutil
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, 'pieces'))

import builds as build_files  # noqa: E402
from kit import Build, check  # noqa: E402
import library  # noqa: E402

GROUND = 63  # the showroom's first air above its grass
GAP = 8  # between plots
ROW_GAP = 14  # between rows (the road and the signs)
MAX_W = 520  # a row wraps past this


def rows(only=(), once=False):
    """The showroom's rows: (title, [(template name, build)]), a kind's templates in a row of
    their own (a big kind's over several), in the library's order. With `once`, a template two
    kinds share is only in the first one's row, so it has one plot."""
    templates, kinds = library.collect()
    fns = dict(templates)
    used = set()
    out = []
    for k in kinds:
        if only and k['id'] not in only:
            continue
        names = []
        for n in library.kind_refs(k):
            if n in fns and n not in names and not (once and n in used):
                names.append(n)
        used.update(names)
        if names:
            out.append((k['name'], names))
    rest = [n for n, _ in templates if n not in used]
    if rest and not only:
        out.append(('Other pieces', rest))
    return out, fns


def piles(b):
    """Its stilts and piles carried down to the flat ground (y -1), as the generator does."""
    low = {}
    for (x, y, z), s in b.blocks.items():
        if s != 'minecraft:air':
            low[(x, z)] = min(low.get((x, z), y), y)
    for (x, z), s in b.piles.items():
        for y in range(-1, low.get((x, z), -1)):
            if (x, y, z) not in b.blocks:
                b.blocks[(x, y, z)] = s


def main():
    world = sys.argv[1]
    args = sys.argv[2:]
    save_at = 0
    builders = '--builders' in args
    if builders:
        args.remove('--builders')
    if '--save-at' in args:
        i = args.index('--save-at')
        save_at = int(args[i + 1])
        del args[i:i + 2]
    only = set(args)
    pack = os.path.join(world, 'datapacks', 'showroom')
    shutil.rmtree(pack, ignore_errors=True)
    fdir = os.path.join(pack, 'data', 'showroom', 'function')
    os.makedirs(fdir)
    with open(os.path.join(pack, 'pack.mcmeta'), 'w') as f:
        f.write('{"pack":{"description":"Terrain Tool structures showroom","min_format":121,"max_format":121}}')
    layout, fns = rows(only, once=builders)
    start = ['gamerule advance_time false', 'gamerule advance_weather false', 'time set noon',
             'weather clear', 'forceload remove all']
    if builders:
        # Nothing grows, melts or spreads, and nothing spawns, so a plot saved is the plot built.
        start += ['difficulty peaceful', 'gamerule random_tick_speed 0', 'gamerule spawn_mobs false']
    t = 20
    count = 0
    # Each kind's templates as one or more lines of plots.
    blocks = []
    for title, names in layout:
        builds = []
        for n in names:
            b = fns[n]()
            b.name = n
            bad = check(b.blocks.values())
            if bad:
                raise SystemExit(f'{n}: ' + '; '.join(bad[:4]))
            if builders:
                (bx, by, bz), (sx, sy, sz) = build_files.box_of(b)
                b.box = (bx, by, bz, bx + sx - 1, by + sy - 1, bz + sz - 1)
                # Animals and boats stay where they stand until the plot is saved.
                b.entities = [(x, y, z, ident, {**(nbt if isinstance(nbt, dict) else {}), 'NoAI': '1b', 'NoGravity': '1b'})
                              for (x, y, z, ident, nbt) in b.entities]
            else:
                if b.auto_air:
                    b.air_columns()
                piles(b)
                b.box = b.bounds()
            builds.append((n, b))
        lines = [[]]
        w = 0
        for n, b in builds:
            x0, _, z0, x1, _, z1 = b.box
            sx = x1 - x0 + 1
            if lines[-1] and w + sx > MAX_W:
                lines.append([])
                w = 0
            lines[-1].append((n, b))
            w += sx + GAP
        for li, line in enumerate(lines):
            depth = max(b.box[5] - b.box[2] + 1 for _, b in line)
            width = sum(b.box[3] - b.box[0] + 1 + GAP for _, b in line)
            blocks.append((title + (f' ({li + 1})' if len(lines) > 1 else ''), line, width, depth))
    # Shelves: the lines side by side (a shelf as deep as its deepest), a road along each.
    shelves = [[]]
    x = 0
    for blk in blocks:
        if shelves[-1] and x + blk[2] > MAX_W:
            shelves.append([])
            x = 0
        shelves[-1].append((x, blk))
        x += blk[2] + 2 * GAP
    z = 0
    spawn = None
    for shelf in shelves:
        depth = max(blk[3] for _, blk in shelf)
        width = max(sx + blk[2] for sx, blk in shelf)
        rz = z + depth + 2
        spawn = spawn or (0, rz + 3)
        cmds = []
        if builders:
            # Animals the world spawned are no part of any plot: those over this shelf's plots and
            # road go, and no further (the shelf before has its own animals by now).
            cmds.append(f'kill @e[type=!minecraft:player,x=-16,y=-64,z={z},dx={width + 32},dy=400,dz={depth + 10}]')
        road = Build('road')
        for x in range(-6, width + 6):
            for dz in range(0, 7):
                road.set(x, -1, rz + dz, 'minecraft:gravel' if 1 <= dz <= 5 else 'minecraft:stone_bricks')
            if x % 16 == 0:
                road.column(x, rz + 7, 0, 2, 'minecraft:spruce_fence')
                road.set(x, 3, rz + 7, 'minecraft:lantern[hanging=false,waterlogged=false]')
        road.connect()
        cmds += road.commands(0, GROUND, 0)
        for sx0, (title, line, bw, bd) in shelf:
            x = sx0
            for n, b in line:
                x0, y0, z0, x1, y1, z1 = b.box
                sx, sz = x1 - x0 + 1, z1 - z0 + 1
                # Its front (south) toward the road.
                ox, oz = x - x0, z + (depth - sz) - z0
                if builders:
                    cmds += builders_plot(n, b, ox, oz)
                else:
                    cmds += b.commands(ox, GROUND, oz)
                msg = []
                for wd in (title, n.replace('_', ' ')):
                    while wd:
                        msg.append(wd[:15])
                        wd = wd[15:]
                msg = (msg + ['', '', '', ''])[:4]
                texts = ','.join('"' + m.replace('"', "'") + '"' for m in msg)
                cmds.append(f'setblock {x + sx // 2} {GROUND} {rz + 1} minecraft:oak_sign[rotation=8,waterlogged=false]'
                            f'{{front_text:{{messages:[{texts}]}}}} strict')
                x += sx + GAP
                count += 1
        # Chunks: load the shelf, build it a moment later, let it go after.
        box = f'-16 {z - 16} {width + 16} {rz + 24}'
        name = f'shelf{len(start)}'
        parts = [cmds[k:k + 30000] for k in range(0, len(cmds), 30000)]
        for pi, part in enumerate(parts):
            write(fdir, f'{name}_{pi}', part)
        start.append(f'schedule function showroom:{name}_load {t}t')
        write(fdir, name + '_load', [f'forceload add {box}'] + [f'schedule function showroom:{name}_{pi} {60 + 2 * pi}t' for pi in range(len(parts))])
        write(fdir, name + '_done', [f'forceload remove {box}'])
        start.append(f'schedule function showroom:{name}_done {t + 160}t')
        t += 180
        print(f'shelf at z {z}: {", ".join(blk[0] for _, blk in shelf)} ({width} x {depth}, {len(cmds)} commands)')
        if builders:
            print(f'  plots over x -16..{width + 16}, z {z - 16}..{rz + 24}')
        z = rz + ROW_GAP
    # Players come in on the first road, facing the first row, in creative.
    start.insert(0, f'setworldspawn {spawn[0]} {GROUND} {spawn[1]}')
    start.append(f'schedule function showroom:save {max(t + 40, save_at)}t')
    write(fdir, 'save', ['gamemode creative @a', f'tp @a {spawn[0]} {GROUND} {spawn[1]} 180 10', 'say SAVE'])
    write(fdir, 'start', start)
    print(f'{count} templates in {len(layout)} kinds; built over {t // 20} s; rows to z {z}')


def builders_plot(name, b, ox, oz):
    """Commands building template `b`'s plot for builders at offset (ox, GROUND, oz): its box
    filled with structure void, the template over it, markers at its named places, and the
    structure blocks that save it (see the top)."""
    x0, y0, z0, x1, y1, z1 = b.box
    cmds = []
    for y in range(y0, y1 + 1):
        cmds.append(f'fill {ox + x0} {GROUND + y} {oz + z0} {ox + x1} {GROUND + y} {oz + z1} minecraft:structure_void strict')
    cmds += b.commands(ox, GROUND, oz)
    for (x, y, z, text) in build_files.markers_of(b):
        cmds.append(f'setblock {ox + x} {GROUND + y} {oz + z} minecraft:structure_block[mode=data]'
                    f'{{mode:"DATA",metadata:{json.dumps(text)}}} strict')
    size = (x1 - x0 + 1, y1 - y0 + 1, z1 - z0 + 1)
    for i, k, px, pz, (sx, sy, sz) in build_files.parts(size):
        part = build_files.part_name(name, i, k, size)
        cmds.append(f'setblock {ox + x0 + px} {GROUND + y1 + 1} {oz + z0 + pz} minecraft:structure_block[mode=save]'
                    f'{{name:"builds:{part}",author:"",posX:0,posY:{-sy},posZ:0,sizeX:{sx},sizeY:{sy},sizeZ:{sz},'
                    f'mode:"SAVE",ignoreEntities:0b,showboundingbox:1b}} strict')
    return cmds


def write(fdir, name, lines):
    with open(os.path.join(fdir, name + '.mcfunction'), 'w', newline='\n') as f:
        f.write('\n'.join(lines) + '\n')


if __name__ == '__main__':
    main()
