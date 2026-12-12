"""Every template, saved as its structure blocks in the preview world would save it and read
back as a build, goes into the library exactly as the template made by code does: a build that
changes nothing changes nothing. Also checks that the files written here are what the reader
expects of the game's (sizes, parts, markers), that a build can't go in with the wrong box, and
that a file made to get commands, operator blocks or other entities into players' worlds through
a build is refused.

    python -I test_builds.py            # about a minute
"""
import gzip
import json
import os
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, 'pieces'))

import builds  # noqa: E402
import library  # noqa: E402
import nbt  # noqa: E402
from kit import parse  # noqa: E402


def exported(name, b):
    """What the library would hold of build `b`: its entry and cells, palette indices as states."""
    palette, index = [], {}
    t, cells = library.export_template(name, b, palette, index)
    t = dict(t)
    t['piles'] = [[x, z, palette[i]] for x, z, i in t['piles']]
    t['foundation'] = palette[t['foundation']] if t['foundation'] >= 0 else None
    return t, [palette[c - 1] if c else None for c in cells]


def through_files(fn, name):
    """Template `name` written to structure files and read back as a build of itself."""
    files = builds.to_structures(fn(), name)
    # As the game does: bytes on disk, read back.
    parsed = {}
    for part, root in files.items():
        data = nbt.loads(nbt.dumps(root))
        i, k = (0, 0) if '/' not in part else map(int, part.split('/')[1].split('_'))
        parsed[(i, k)] = data
    base = fn()
    base.name = name
    return builds.from_structures(parsed, name, base)


def as_the_game_keeps(b):
    """Template `b` without mark data its blocks can't hold (loot on a composter), which the game
    drops when it places them and a build therefore never has. Returns how much it took out."""
    gone = 0
    for pos, m in list(b.marks.items()):
        can = builds.holds(parse(b.blocks.get(pos, 'minecraft:air'))[0])
        for what in [w for w in m if not can[builds.MARK_OF.get(w, w)] and w in builds.MARK_OF.keys() | set(can)]:
            del m[what]
            gone += 1
        if not m:
            del b.marks[pos]
    return gone


# Files made to get something into players' worlds through a build. Each must be refused (with
# the words given) or come out harmless.
INJECTED = 'red"}],Command:"say injected",auto:1b,q:[{color:"red'


def hostile_files(name, fn):
    """(what, a build's file contents with something added, words its refusal must contain, or
    None if it must go in harmless)."""
    def with_block(state, props=None, data=None, entity=None):
        root = next(iter(builds.to_structures(fn(), name).values()))
        root['palette'].append({'id': state, **({'properties': props} if props else {})})
        if entity is not None:
            root['entities'].append({'pos': [0.5, 1.0, 0.5], 'blockPos': [0, 1, 0], 'nbt': entity})
        else:
            blk = {'pos': [0, 1, 0], 'state': len(root['palette']) - 1}
            if data is not None:
                blk['nbt'] = data
            root['blocks'] = [b for b in root['blocks'] if b['pos'] != [0, 1, 0]] + [blk]
        return root
    yield 'a command block', with_block('minecraft:command_block', {'facing': 'up', 'conditional': 'false'},
                                        {'Command': 'say hi', 'auto': nbt.Byte(1)}), "can't hold minecraft:command_block"
    yield 'a spawner', with_block('minecraft:spawner'), "can't hold minecraft:spawner"
    yield 'a sign colour that ends its string', with_block(
        'minecraft:oak_sign', {'rotation': '0', 'waterlogged': 'false'},
        {'front_text': {'messages': ['a', '', '', ''], 'color': INJECTED}}), 'dye colours'
    yield 'a banner colour that ends its string', with_block(
        'minecraft:white_banner', {'rotation': '0'}, {'patterns': [{'color': INJECTED, 'pattern': 'minecraft:cross'}]}), 'dye colours'
    yield 'a loot table that ends its string', with_block(
        'minecraft:chest', {'facing': 'north', 'type': 'single', 'waterlogged': 'false'},
        {'LootTable': 'minecraft:chests/x",Command:"say hi'}), 'is not an id'
    yield 'an operator item in a chest', with_block(
        'minecraft:chest', {'facing': 'north', 'type': 'single', 'waterlogged': 'false'},
        {'Items': [{'Slot': nbt.Byte(0), 'id': 'minecraft:command_block', 'count': 1}]}), 'operator item'
    yield 'a minecart with a command block', with_block('minecraft:air', entity={'id': 'minecraft:command_block_minecart', 'Command': 'say hi'}), "can't bring"
    yield 'lit TNT', with_block('minecraft:air', entity={'id': 'minecraft:tnt', 'fuse': nbt.Short(80)}), "can't bring"
    yield 'a horse whose name carries a key', with_block('minecraft:air', entity={
        'id': 'minecraft:horse', 'CustomName': {'text': 'x', 'Command': 'say hi', 'extra': [{'text': 'y'}]}}), None


def check_hostile(templates):
    """Every hostile file is refused, or goes in with nothing but plain data; a file that unpacks
    huge is refused before it is unpacked. Returns what went wrong."""
    failed = []
    name, fn = next((n, f) for n, f in templates if len(builds.parts(builds.box_of(f())[1])) == 1)
    for what, root, words in hostile_files(name, fn):
        try:
            b, _ = builds.from_structures({(0, 0): nbt.loads(nbt.dumps(root))}, name, fn())
        except ValueError as e:
            if words is None or words not in str(e):
                failed.append(f'{what}: refused, but not as expected: {e}')
            continue
        if words is not None:
            failed.append(f'{what}: went in')
            continue
        t, _ = library.export_template(name, b, [], {})
        data = json.dumps([t['marks'], t['entities']])
        if 'Command' in data or INJECTED in data:
            failed.append(f'{what}: went in with what it carried: {data[:200]}')
    bomb = gzip.compress(b'\x0a\x00\x00' + b'\x00' * (nbt.MAX_BYTES + 10))
    try:
        nbt.loads(bomb)
        failed.append(f'a file of {len(bomb)} bytes that unpacks to {nbt.MAX_BYTES // 2 ** 20} MB and more was read')
    except ValueError:
        pass
    return failed


def main():
    t0 = time.time()
    templates, _ = library.collect()
    failed, parted, dropped = [], 0, 0
    for name, fn in templates:
        original = fn()
        here = as_the_game_keeps(original)
        dropped += here
        want = exported(name, original)
        b, notes = through_files(fn, name)
        # The files written here still carry what the game would have dropped, and saying so is right.
        notes = [n for n in notes if not (here and n.endswith('that block holds none'))]
        got = exported(name, b)
        if len(builds.parts(builds.box_of(fn())[1])) > 1:
            parted += 1
        if got != want:
            diff = [k for k in want[0] if want[0][k] != got[0].get(k)] + (['cells'] if want[1] != got[1] else [])
            failed.append(f'{name}: differs in {", ".join(diff)}')
        elif notes:
            failed.append(f'{name}: notes for a build that changed nothing: {notes[:2]}')
    # A build in a box of another size is refused, and says what size it has to be.
    name, fn = templates[0]
    files = builds.to_structures(fn(), name)
    root = next(iter(files.values()))
    root['size'] = [root['size'][0] + 1] + root['size'][1:]
    try:
        builds.from_structures({(0, 0): root}, name, fn())
        failed.append('a build in a box one block wider went in')
    except ValueError as e:
        if 'has to be' not in str(e):
            failed.append(f'a build in the wrong box was refused without saying why: {e}')
    failed += check_hostile(templates)
    if failed:
        print('\n'.join(failed))
        raise SystemExit(f'{len(failed)} of {len(templates)} templates don\'t come back as they were')
    print(f'{len(templates)} templates written and read back unchanged ({parted} in parts; {dropped} pieces of block data '
          f'their blocks can\'t hold left out, as the game leaves them out), {time.time() - t0:.0f} s')


if __name__ == '__main__':
    main()
