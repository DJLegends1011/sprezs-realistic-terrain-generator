"""Builds made by people in the game, saved with structure blocks, as templates for the library.

A build lives in `builds/` at the root of the repository: `builds/<template>.nbt`, or, for the
few templates wider than a structure block saves (48 blocks), one file per part,
`builds/<template>/<i>_<k>.nbt` (part i along x and k along z, 48 blocks each, from the box's
north-west corner). `builds/builds.json` says, for each, the world generation it is used from,
and for a new building rather than a replacement, which template it is like:

    {"med_house_3": {"since": 2}, "med_house_29": {"since": 2, "like": "med_house_3"}}

A build keeps the box of the template it replaces (or is like), as the preview world's
structure block for it has it (`preview.py --builders`). Within it:

* a block is a block, and air carves the land away;
* a cell left out (structure void) keeps the land as it is;
* lawns, yards of earth and the like (columns of grass, dirt, sand or snow from the box's foot)
  become the land's own ground, as they do in templates made by code;
* a structure block in Data mode is a marker, its cell left to the land: "door" moves the door
  (where a road or a path meets it), "pile" carries the column above it down to the ground
  (stilts), and any other name places one of the template's named places ("npc role=monk").

Everything else (the ground it is levelled to, the hill a build cut into a slope stands in, its
foundation, what sort of place it is) comes from the template it replaces.

    python -I builds.py <file or folder> <template>     # what a build becomes, checked
"""
import json
import math
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import nbt  # noqa: E402
from kit import BANNER_PATTERNS, DYES, Build, parse, state  # noqa: E402

ROOT = os.path.join(HERE, '..')
BUILDS = os.path.join(ROOT, 'builds')
# What a structure block saves at most along each side.
PART = 48
# The game's data version written into structure files made here (26.3); the game reads older
# and newer ones, upgrading them.
DATA_VERSION = 5023
FACINGS = ('north', 'east', 'south', 'west')
# What of an entity's data a build keeps; the rest is the game's own (its health, its motion).
ENTITY_KEYS = ('CustomName', 'Variant', 'Color', 'Age', 'Tame', 'PersistenceRequired', 'Rotation', 'LootTable')
# Kept only where they differ from the game's default.
ENTITY_DEFAULTS = {'Age': 0, 'Tame': 0, 'PersistenceRequired': 0}

# A build is a file from a stranger's pull request that ends up in every player's world, and a
# reviewer sees it only as it looks. So what it can hold is limited to what a building needs, and
# every value is checked before it goes into the block and entity data the generator places.

# Blocks a build may not hold: they run commands, spawn mobs, wall players in unseen, move them
# elsewhere, or are the game's own machinery.
FORBIDDEN_BLOCKS = {
    'minecraft:command_block', 'minecraft:chain_command_block', 'minecraft:repeating_command_block', 'minecraft:barrier',
    'minecraft:spawner', 'minecraft:trial_spawner', 'minecraft:end_portal', 'minecraft:end_gateway', 'minecraft:moving_piston',
    'minecraft:test_block', 'minecraft:test_instance_block',
}
# Items a build's containers may not hold: operator items.
FORBIDDEN_ITEMS = {
    'minecraft:command_block', 'minecraft:chain_command_block', 'minecraft:repeating_command_block',
    'minecraft:command_block_minecart', 'minecraft:structure_block', 'minecraft:structure_void', 'minecraft:jigsaw',
    'minecraft:barrier', 'minecraft:light', 'minecraft:debug_stick', 'minecraft:spawner', 'minecraft:trial_spawner',
    'minecraft:knowledge_book', 'minecraft:test_block', 'minecraft:test_instance_block',
}
# Entities a build may bring: animals that keep to themselves, boats, minecarts, and things that
# hang or stand.
WOODS = ('oak', 'spruce', 'birch', 'jungle', 'acacia', 'cherry', 'dark_oak', 'pale_oak', 'mangrove')
ENTITIES = {f'minecraft:{w}_boat' for w in WOODS} | {f'minecraft:{w}_chest_boat' for w in WOODS} | {
    'minecraft:bamboo_raft', 'minecraft:bamboo_chest_raft', 'minecraft:minecart', 'minecraft:chest_minecart',
    'minecraft:hopper_minecart', 'minecraft:furnace_minecart', 'minecraft:armor_stand', 'minecraft:item_frame',
    'minecraft:glow_item_frame', 'minecraft:painting',
    'minecraft:allay', 'minecraft:armadillo', 'minecraft:axolotl', 'minecraft:camel', 'minecraft:cat', 'minecraft:chicken',
    'minecraft:cod', 'minecraft:cow', 'minecraft:donkey', 'minecraft:fox', 'minecraft:frog', 'minecraft:glow_squid',
    'minecraft:goat', 'minecraft:horse', 'minecraft:llama', 'minecraft:mooshroom', 'minecraft:mule', 'minecraft:ocelot',
    'minecraft:parrot', 'minecraft:pig', 'minecraft:rabbit', 'minecraft:salmon', 'minecraft:sheep', 'minecraft:sniffer',
    'minecraft:squid', 'minecraft:tadpole', 'minecraft:tropical_fish', 'minecraft:turtle', 'minecraft:villager',
    'minecraft:wolf',
}
# Ids (loot tables, items, sherds, variants): a namespace and a path, nothing that could end a
# quoted string.
_ID = re.compile(r'[a-z0-9_.-]+:[a-z0-9_./-]+')
# Blocks that keep loot or items (a shelf shows three things; suspicious sand and gravel hide one).
CONTAINERS = {'minecraft:chest', 'minecraft:trapped_chest', 'minecraft:barrel', 'minecraft:hopper', 'minecraft:dispenser',
              'minecraft:dropper', 'minecraft:decorated_pot', 'minecraft:chiseled_bookshelf', 'minecraft:suspicious_sand',
              'minecraft:suspicious_gravel'}


def newest_generation():
    """The newest world generation this version of the generator makes (NEWEST_GENERATION)."""
    src = open(os.path.join(ROOT, 'crates', 'mc-export', 'src', 'lib.rs'), encoding='utf-8').read()
    return int(re.search(r'pub const NEWEST_GENERATION: u32 = (\d+);', src).group(1))


def box_of(b):
    """The box a build of template `b` keeps: its blocks' bounds once its columns are filled with
    air, as the preview world builds it, and the cells its animals and boats stand in, so its
    structure block saves them too. (x0, y0, z0), (sx, sy, sz)."""
    if b.auto_air:
        b.air_columns()
    x0, y0, z0, x1, y1, z1 = b.bounds()
    for (x, y, z, _, _) in b.entities:
        x0, x1, z0, z1 = min(x0, x), max(x1, x), min(z0, z), max(z1, z)
        y0, y1 = min(y0, math.floor(y)), max(y1, math.floor(y))
    return (x0, y0, z0), (x1 - x0 + 1, y1 - y0 + 1, z1 - z0 + 1)


def parts(size):
    """The parts a box of `size` is saved in: (i, k, x offset, z offset, part size)."""
    sx, sy, sz = size
    out = []
    for i in range(math.ceil(sx / PART)):
        for k in range(math.ceil(sz / PART)):
            out.append((i, k, i * PART, k * PART, (min(PART, sx - i * PART), sy, min(PART, sz - k * PART))))
    return out


def part_name(name, i, k, size):
    """A part's name, as its structure block saves it and as its file is called under builds/."""
    return name if len(parts(size)) == 1 else f'{name}/{i}_{k}'


# --- block entities --------------------------------------------------------------------------

def _plain(text):
    """A line of a sign's text: the game keeps plain text as it is, and styled text as a
    component (a compound, or JSON in older files)."""
    if isinstance(text, dict):
        return str(text.get('text', '')) + ''.join(_plain(x) for x in text.get('extra', []))
    if isinstance(text, list):
        return ''.join(_plain(x) for x in text)
    if isinstance(text, str) and text[:1] in ('{', '"', '['):
        try:
            return _plain(json.loads(text))
        except ValueError:
            pass
    return str(text)


def _id(v, what):
    """`v` as an id (namespace:path), or ValueError saying what it was meant to be."""
    if not isinstance(v, str) or not _ID.fullmatch(v):
        raise ValueError(f'{what} {str(v)[:60]!r} is not an id')
    return v


def _int(v, lo, hi, what):
    """`v` as a whole number from lo to hi, or ValueError."""
    if not isinstance(v, int) or isinstance(v, bool) or not lo <= v <= hi:
        raise ValueError(f'{what} {str(v)[:30]!r} is not a whole number from {lo} to {hi}')
    return int(v)


def _dye(v, what):
    if v not in DYES:
        raise ValueError(f'{what} {str(v)[:60]!r} is not one of the 16 dye colours')
    return str(v)


# The kinds of data a mark has, by the key that brings them (a seed goes with loot, a colour and a
# glow with a sign's text).
MARK_OF = {'seed': 'loot', 'colour': 'sign', 'glow': 'sign'}


def holds(ident):
    """Which kinds of a mark's data the block `ident` holds ({kind: bool}); every kind for an
    empty ident."""
    short = ident.split(':')[-1]
    container = ident in CONTAINERS or short.endswith('shulker_box')
    return {
        'loot': not ident or container,
        'sign': not ident or short.endswith('sign'),
        'items': not ident or container or short.endswith('shelf'),
        'book': not ident or short == 'lectern',
        'pot': not ident or short == 'decorated_pot',
        'patterns': not ident or short.endswith('banner'),
    }


def mark_of(data, ident='', notes=None):
    """A block entity's data as the game saves it, as the kit's mark for that block (see
    `kit.snbt`): a container's loot or items, a sign's lines, a shelf's items, a lectern's book,
    a pot's sherds, a banner's patterns, each only on a block that holds it (`ident`; any block if
    empty, for files written here). Data the kit doesn't place is left out, data on the wrong
    block is left out with a note, and a value that isn't what it should be (an id that isn't
    one, a colour that isn't a dye) raises ValueError: those can only come from a file made to
    get something into the game."""
    notes = [] if notes is None else notes
    can = holds(ident)
    m = {}
    if 'LootTable' in data:
        m['loot'] = _id(data['LootTable'], 'a loot table')
        if 'LootTableSeed' in data and data['LootTableSeed'] != 0:
            m['seed'] = _int(data['LootTableSeed'], -2 ** 63, 2 ** 63 - 1, 'a loot seed')
    front = data.get('front_text')
    if isinstance(front, dict):
        lines = [_plain(t) for t in front.get('messages', [])]
        if len(lines) > 4 or any(len(t) > 384 for t in lines):
            raise ValueError('a sign with more text than a sign holds')
        m['sign'] = (lines + ['', '', '', ''])[:4]
        if front.get('color', 'black') != 'black':
            m['colour'] = _dye(front['color'], "a sign's colour")
        if front.get('has_glowing_text'):
            m['glow'] = True
    if isinstance(data.get('Items'), list) and data['Items']:
        slots = {}
        for it in data['Items']:
            if isinstance(it, dict) and 'id' in it:
                ident_ = _id(it['id'], 'an item')
                if ident_ in FORBIDDEN_ITEMS:
                    raise ValueError(f'an operator item, {ident_}, in a container')
                n = _int(it.get('count', it.get('Count', 1)), 1, 99, 'an item count')
                slots[_int(it.get('Slot', len(slots)), 0, 53, 'a slot')] = ident_ if n == 1 else [ident_, n]
        if slots:
            m['items'] = [slots.get(s) for s in range(max(slots) + 1)]
    if isinstance(data.get('Book'), dict):
        m['book'] = True
    sherds = data.get('sherds')
    if isinstance(sherds, dict):
        # 26.3 keeps each side as an item ({id: ...}); earlier versions as its id.
        sides = [sherds.get(side, 'minecraft:brick') for side in ('back', 'left', 'right', 'front')]
        m['pot'] = [_id(x.get('id', 'minecraft:brick') if isinstance(x, dict) else x, 'a sherd') for x in sides]
    elif isinstance(sherds, list) and sherds:
        m['pot'] = ([_id(s, 'a sherd') for s in sherds] + ['minecraft:brick'] * 4)[:4]
    if isinstance(data.get('patterns'), list) and data['patterns']:
        pats = []
        for p in data['patterns']:
            if isinstance(p, dict):
                name = _id(str(p.get('pattern', '')), 'a banner pattern').split(':')[-1]
                if name not in BANNER_PATTERNS:
                    raise ValueError(f'no banner pattern {name!r}')
                pats.append((_dye(p.get('color', 'white'), "a banner pattern's colour"), name))
        m['patterns'] = pats
    for what in list(m):
        if not can[MARK_OF.get(what, what)]:
            notes.append(f'{what} on {ident} left out: that block holds none')
            del m[what]
    return m


def data_of(m):
    """The kit's mark for a block as the block entity data a structure file holds (`mark_of`
    turned round): as the game writes it."""
    d = {}
    if 'loot' in m:
        d['LootTable'] = m['loot']
        if 'seed' in m:
            d['LootTableSeed'] = nbt.Long(m['seed'])
    if 'sign' in m:
        text = {'messages': [str(t) for t in (list(m['sign']) + ['', '', '', ''])[:4]],
                'color': m.get('colour') or 'black', 'has_glowing_text': nbt.Byte(1 if m.get('glow') else 0)}
        d['front_text'] = text
        d['back_text'] = dict(text)
        d['is_waxed'] = nbt.Byte(1)
    if 'items' in m:
        d['Items'] = []
        for slot, it in enumerate(m['items']):
            if it:
                ident, count = (it, 1) if isinstance(it, str) else it
                d['Items'].append({'Slot': nbt.Byte(slot), 'id': ident if ':' in ident else 'minecraft:' + ident, 'count': count})
    if 'book' in m:
        d['Book'] = {'id': 'minecraft:writable_book', 'count': 1}
    if 'pot' in m:
        d['sherds'] = {side: {'id': x if ':' in x else 'minecraft:' + x} for side, x in zip(('back', 'left', 'right', 'front'), m['pot'])}
    if 'patterns' in m:
        d['patterns'] = [{'color': c, 'pattern': 'minecraft:' + p} for c, p in m['patterns']]
    return d


# --- entities --------------------------------------------------------------------------------

def _snbt(v):
    """A number, a string or a list of numbers read from a structure file, as the kit writes an
    entity's data (SNBT). Strings are quoted and escaped; nothing else is written."""
    if isinstance(v, nbt.Int):
        return f'{int(v)}' + {nbt.BYTE: 'b', nbt.SHORT: 's', nbt.LONG: 'L'}.get(v.tag, '')
    if isinstance(v, nbt.Real):
        if not math.isfinite(v):
            raise ValueError('a number that is not finite')
        num = f'{float(v):g}'
        return num + ('f' if v.tag == nbt.FLOAT else 'd')
    if isinstance(v, str):
        return json.dumps(v)
    if isinstance(v, list) and all(isinstance(x, (nbt.Int, nbt.Real)) for x in v):
        return '[' + ','.join(_snbt(x) for x in v) + ']'
    raise ValueError(f'a value an entity can\'t keep: {str(v)[:60]!r}')


def entity_data(data, notes):
    """What of an entity's data (as the game saves it) a build keeps, as SNBT by key: its name as
    plain text, its looks, its age, whether it is tame or stays, which way it faces, a minecart's
    loot. A value of the wrong kind is left out with a note."""
    keep = {}
    for key, v in data.items():
        if key not in ENTITY_KEYS or ENTITY_DEFAULTS.get(key, object()) == v:
            continue
        try:
            if key == 'CustomName':
                text = _plain(v)
                if len(text) > 64:
                    raise ValueError('a name longer than 64 characters')
                keep[key] = json.dumps(text)
            elif key == 'LootTable':
                keep[key] = json.dumps(_id(v, key))
            elif key == 'Variant':
                if isinstance(v, str):
                    keep[key] = json.dumps(_id(v, key))
                else:
                    _int(v, -2 ** 31, 2 ** 31 - 1, key)
                    keep[key] = _snbt(v)
            elif key == 'Color':
                keep[key] = _snbt(nbt.Byte(_int(v, 0, 15, key)))
            elif key == 'Age':
                keep[key] = _snbt(nbt.Int(_int(v, -100000, 100000, key)))
            elif key in ('Tame', 'PersistenceRequired'):
                keep[key] = _snbt(nbt.Byte(_int(v, 0, 1, key)))
            elif key == 'Rotation':
                if not (isinstance(v, list) and len(v) == 2 and all(isinstance(x, nbt.Real) and math.isfinite(x) for x in v)):
                    raise ValueError('a rotation that is not two numbers')
                keep[key] = _snbt(v)
        except ValueError as e:
            notes.append(f'an entity\'s {key} left out: {e}')
    return keep


def _value(s):
    """An entity's data as the kit writes it (SNBT: 1b, 90f, "text", [..]) as a value to write
    into a structure file."""
    s = s.strip()
    if s.startswith('['):
        inner = s[1:-1].strip()
        return [_value(x) for x in inner.split(',')] if inner else []
    if s.startswith('"'):
        return json.loads(s)
    m = re.fullmatch(r'(-?[0-9.]+)([bBsSlLfFdD]?)', s)
    if not m:
        return s
    num, suffix = m.group(1), m.group(2).lower()
    if suffix == 'f':
        return nbt.Float(float(num))
    if suffix == 'd' or '.' in num:
        return nbt.Real(float(num))
    return {'b': nbt.Byte, 's': nbt.Short, 'l': nbt.Long}.get(suffix, nbt.Int)(int(num))


def _y(v):
    v = round(v, 3)
    return int(v) if v == int(v) else v


# --- reading a build -------------------------------------------------------------------------

def read(where, name, base):
    """The build saved at `where` (a file, or a folder of parts) as a template like `base`, the
    template it replaces or is like, built fresh. Returns (the Build, notes for the person who
    made it); raises ValueError where the file can't be used."""
    _, size = box_of(base)
    files = {}
    if os.path.isdir(where):
        for i, k, _, _, _ in parts(size):
            p = os.path.join(where, f'{i}_{k}.nbt')
            if not os.path.exists(p):
                raise ValueError(f'{name}: part {i}_{k}.nbt is missing (the box is {size[0]}x{size[1]}x{size[2]}, '
                                 f'saved in {len(parts(size))} parts)')
            files[(i, k)] = nbt.load(p)
    elif len(parts(size)) > 1:
        raise ValueError(f'{name}: its box is {size[0]}x{size[1]}x{size[2]}, more than a structure block saves; '
                         f'save it in parts as builds/{name}/<i>_<k>.nbt')
    else:
        files[(0, 0)] = nbt.load(where)
    return from_structures(files, name, base)


def from_structures(files, name, base):
    """A build from its structure files' contents ({(i, k): root compound}); see `read`."""
    origin, size = box_of(base)
    x0, y0, z0 = origin
    b = Build(name)
    for attr in ('foundation', 'dark_ok', 'kind', 'auto_air', 'pads', 'hill', 'entries', 'attic'):
        setattr(b, attr, getattr(base, attr))
    notes = []
    markers = []
    for i, k, ox, oz, psize in parts(size):
        root = files[(i, k)]
        got = [int(v) for v in root.get('size', [])]
        if got != list(psize):
            what = 'its box' if len(files) == 1 else f'part {i}_{k}'
            raise ValueError(f'{name}: {what} is {"x".join(map(str, got))}, but has to be {"x".join(map(str, psize))} '
                             f'(the box of the template it replaces; use the structure block in the preview world)')
        palette = root.get('palette')
        if palette is None and root.get('palettes'):
            palette = root['palettes'][0]
        palette = palette or []
        states = []
        for p in palette:
            # 26.3 writes a palette entry as id and properties; earlier versions as Name and
            # Properties.
            props = {str(k_): str(v) for k_, v in (p.get('properties') or p.get('Properties') or {}).items()}
            states.append(state(str(p.get('id', p.get('Name', 'minecraft:air'))), props))
        for blk in root.get('blocks', []):
            pos = [int(v) for v in blk.get('pos', [])]
            si = int(blk.get('state', -1))
            if len(pos) != 3 or not all(0 <= pos[a] < psize[a] for a in range(3)) or not 0 <= si < len(states):
                raise ValueError(f'{name}: a block outside its box, or of a state it has no entry for')
            x, y, z = x0 + ox + pos[0], y0 + pos[1], z0 + oz + pos[2]
            s = states[si]
            data = blk.get('nbt') or {}
            ident = parse(s)[0]
            if ident == 'minecraft:structure_block':
                mode = str(data.get('mode', '')).upper()
                if mode == 'DATA':
                    markers.append((x, y, z, str(data.get('metadata', ''))))
                else:
                    notes.append(f'a structure block in {mode.lower() or "some"} mode at {x} {y} {z} is left out')
                continue
            if ident in ('minecraft:jigsaw', 'minecraft:structure_void'):
                if ident == 'minecraft:jigsaw':
                    notes.append(f'a jigsaw block at {x} {y} {z} is left out')
                continue
            if ident in FORBIDDEN_BLOCKS:
                raise ValueError(f'{name}: a build can\'t hold {ident} (at {x} {y} {z})')
            b.blocks[(x, y, z)] = s
            try:
                m = mark_of(data, ident, notes)
            except ValueError as e:
                raise ValueError(f'{name}: the {ident} at {x} {y} {z}: {e}') from None
            if m:
                b.marks[(x, y, z)] = m
            if ident.endswith('_door') and dict(parse(s)[1]).get('half') == 'lower':
                b.doors.append((x, y, z, dict(parse(s)[1]).get('facing', 'south')))
        for e in root.get('entities', []):
            data = e.get('nbt') or {}
            pos = e.get('pos') or []
            if len(pos) != 3 or 'id' not in data:
                continue
            ex, ey, ez = float(pos[0]), float(pos[1]), float(pos[2])
            if not all(math.isfinite(v) for v in (ex, ey, ez)) or not (0 <= ex <= psize[0] and 0 <= ey <= psize[1] and 0 <= ez <= psize[2]):
                continue
            ident = str(data['id'])
            if ident not in ENTITIES:
                raise ValueError(f'{name}: a build can\'t bring a {ident} (animals, boats, minecarts, armor stands, frames '
                                 f'and paintings only)')
            keep = entity_data(data, notes)
            b.entities.append((math.floor(x0 + ox + ex), _y(y0 + ey), math.floor(z0 + oz + ez), ident, keep))

    # Named places: the template's own, but for those the build marks again.
    anchors = {n: list(lst) for n, lst in base.anchors.items()}
    marked = {}
    piles = dict(base.piles)
    for (x, y, z, text) in markers:
        words = text.split()
        if not words:
            notes.append(f'a data marker at {x} {y} {z} says nothing; left out')
            continue
        what = words[0]
        facing = next((w for w in words[1:] if w in FACINGS), None)
        info = dict(w.split('=', 1) for w in words[1:] if '=' in w)
        if what == 'pile':
            above = sorted(y_ for (xx, y_, zz), s in b.blocks.items() if xx == x and zz == z and y_ > y and s != 'minecraft:air')
            if not above:
                notes.append(f'a pile marker at {x} {y} {z} has nothing above it; left out')
                continue
            piles[(x, z)] = b.blocks[(x, above[0], z)]
            continue
        # Markers of a name take the place of all the template's places of that name; one that
        # doesn't say which way it faces faces as the template's first did.
        old = base.anchors.get(what) or []
        marked.setdefault(what, []).append((x, y, z, facing or (old[0][3] if old else None), info))
    # In the template's order where a marker stands at one of its places, as the game writes
    # blocks in an order of its own.
    for what, lst in marked.items():
        old = [(x, y, z) for (x, y, z, f, info) in base.anchors.get(what) or []]
        lst.sort(key=lambda a: (old.index(a[:3]) if a[:3] in old else len(old), a[1], a[2], a[0]))
    anchors.update(marked)
    b.anchors = anchors
    # Stilts carried down only where the build still has a column.
    columns = {(x, z) for (x, y, z), s in b.blocks.items() if s != 'minecraft:air'}
    b.piles = {c: s for c, s in piles.items() if c in columns}
    for c in sorted(set(piles) - set(b.piles)):
        notes.append(f'the template carried the column at {c[0]} {c[1]} down to the ground; the build has nothing there')
    return b, notes


# --- writing a build -------------------------------------------------------------------------

def to_structures(b, name):
    """Template `b` (as built, before export) as the structure files its structure blocks in the
    preview world save: {part name: root compound}. What the game would save, so builds made here
    and saved there read the same."""
    b = _copy(b)
    origin, size = box_of(b)
    x0, y0, z0 = origin
    out = {}
    for i, k, ox, oz, (sx, sy, sz) in parts(size):
        palette, index, blocks, entities = [], {}, [], []
        for (x, y, z), s in sorted(b.blocks.items(), key=lambda kv: (kv[0][1], kv[0][2], kv[0][0])):
            lx, ly, lz = x - x0 - ox, y - y0, z - z0 - oz
            if not (0 <= lx < sx and 0 <= lz < sz):
                continue
            if s not in index:
                index[s] = len(palette)
                ident, props = parse(s)
                entry = {'id': ident}
                if props:
                    entry['properties'] = dict(props)
                palette.append(entry)
            blk = {'pos': [lx, ly, lz], 'state': index[s]}
            if (x, y, z) in b.marks:
                data = data_of(b.marks[(x, y, z)])
                if data:
                    blk['nbt'] = data
            blocks.append(blk)
        for (x, y, z, text) in markers_of(b):
            lx, ly, lz = x - x0 - ox, y - y0, z - z0 - oz
            if 0 <= lx < sx and 0 <= lz < sz:
                if 'structure_block' not in index:
                    index['structure_block'] = len(palette)
                    palette.append({'id': 'minecraft:structure_block', 'properties': {'mode': 'data'}})
                blocks.append({'pos': [lx, ly, lz], 'state': index['structure_block'], 'nbt': {'mode': 'DATA', 'metadata': text}})
        for (x, y, z, ident, data) in b.entities:
            lx, lz = x - x0 - ox, z - z0 - oz
            if 0 <= lx < sx and 0 <= lz < sz:
                d = {'id': ident}
                for key, v in (data.items() if isinstance(data, dict) else []):
                    d[key] = _value(v)
                entities.append({'pos': [lx + 0.5, float(y - y0), lz + 0.5], 'blockPos': [lx, math.floor(y - y0), lz], 'nbt': d})
        out[part_name(name, i, k, size)] = {'DataVersion': DATA_VERSION, 'size': [sx, sy, sz], 'palette': palette,
                                            'blocks': blocks, 'entities': entities}
    return out


def markers_of(b):
    """The data markers the preview world shows for template `b`'s named places, as (x, y, z,
    text): a name's places where every one of them is in a cell the template leaves to the land
    (so a marker can stand there), the others not shown. Read back, they give the same places."""
    box_of(b)
    out, taken = [], set()
    for name, lst in sorted(b.anchors.items()):
        cells = [(x, y, z) for (x, y, z, f, info) in lst]
        if any(c in b.blocks or c in taken for c in cells) or len(set(cells)) < len(cells):
            continue
        for (x, y, z, f, info) in lst:
            words = [name] + ([f] if f else []) + [f'{k}={v}' for k, v in sorted(info.items())]
            out.append((x, y, z, ' '.join(words)))
            taken.add((x, y, z))
    return out


def _copy(b):
    out = Build(b.name, b.seed)
    for attr, v in vars(b).items():
        if attr != 'rnd':
            setattr(out, attr, _deep(v))
    return out


def _deep(v):
    if isinstance(v, dict):
        return {k: _deep(x) for k, x in v.items()}
    if isinstance(v, list):
        return [_deep(x) for x in v]
    return v


# --- the builds folder -----------------------------------------------------------------------

def collect(fns, root=BUILDS):
    """Every build in `root` as (name, since, the template it replaces or None, Build, notes),
    by name. `fns` are the templates made by code, by name (their builders). Raises SystemExit
    for a build that can't go in."""
    spec_path = os.path.join(root, 'builds.json')
    spec = json.load(open(spec_path, encoding='utf-8')) if os.path.exists(spec_path) else {}
    found = {}
    if os.path.isdir(root):
        for entry in sorted(os.listdir(root)):
            p = os.path.join(root, entry)
            if os.path.islink(p):
                raise SystemExit(f'builds/{entry} is a link: a build is a file of its own')
            if entry.endswith('.nbt') and os.path.isfile(p):
                found[entry[:-4]] = p
            elif os.path.isdir(p) and any(f.endswith('.nbt') for f in os.listdir(p)):
                found[entry] = p
    newest = newest_generation()
    out, errors = [], []
    for name in sorted(set(found) | set(spec)):
        if name not in found:
            errors.append(f'{name}: named in builds/builds.json, but there is no builds/{name}.nbt')
            continue
        if name not in spec:
            errors.append(f'{name}: builds/builds.json has no entry for it (the generation it comes in)')
            continue
        entry = spec[name]
        since, like = entry.get('since'), entry.get('like')
        if not isinstance(since, int) or not 1 <= since <= newest + 1:
            errors.append(f'{name}: "since" has to be a world generation from 1 to {newest + 1} (the next one), not {since!r}')
            continue
        if name in fns:
            if like:
                errors.append(f'{name}: replaces the template of that name, so it can\'t also be "like" another')
                continue
            base_name, replaces = name, name
        else:
            if like not in fns:
                errors.append(f'{name}: is a new building, so "like" has to name the template it starts from')
                continue
            base_name, replaces = like, None
        base = fns[base_name]()
        base.name = name
        try:
            b, notes = read(found[name], name, base)
        except (ValueError, OSError) as e:
            errors.append(str(e))
            continue
        except Exception as e:  # noqa: BLE001  (a file made to break the reader is reported, not a crash)
            errors.append(f'{name}: can\'t be read ({type(e).__name__}: {str(e)[:100]})')
            continue
        out.append((name, since, replaces, b, notes))
    if errors:
        raise SystemExit('builds/ has builds that can\'t go in:\n  ' + '\n  '.join(errors))
    return out


def main():
    if len(sys.argv) != 3:
        raise SystemExit(__doc__)
    sys.path.insert(0, os.path.join(HERE, 'pieces'))
    import checks
    import library
    templates, _ = library.collect()
    fns = dict(templates)
    where, name = sys.argv[1], sys.argv[2]
    if name not in fns:
        raise SystemExit(f'no template {name}')
    base = fns[name]()
    base.name = name
    b, notes = read(where, name, base)
    for n in notes:
        print('note:', n)
    for lv, t in checks.run(b):
        print(f'{lv}: {t}')
    print(f'{name}: {len(b.blocks)} blocks, {len(b.marks)} block entities, {len(b.entities)} entities, '
          f'{sum(len(v) for v in b.anchors.values())} named places')


if __name__ == '__main__':
    main()
