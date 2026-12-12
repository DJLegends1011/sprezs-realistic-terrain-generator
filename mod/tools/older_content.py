"""Rewrites the mod's own resources for an older Minecraft that lacks some of the newest one's
blocks, textures and data formats (run from mod/ on an mc/* branch, after tools/gen-resources.mjs):
    python -I tools/older_content.py [resources dir, default common/src/main/resources, else src/main/resources]
It reads terraintool/substitutes.json there:
* "textures" are swapped in the block and item models, "ids" in the loot tables, recipes, tags and the mod's catalogues in assets
  ("blocks" are swapped as the game runs, by dev.terraintool.world.Substitutes);
* "item_tints" gives items a constant tint (item name: ARGB), for those the older version draws from
  another's texture (26.2's poplar leaves are birch's, so their items need colouring);
* "dimension_attributes_removed" takes attributes the older version doesn't know out of the mod's
  dimension types (26.3's straw beds, say);
* "own_files" holds this version's own copy of a file the generator writes in the newest one's
  form (its path in the resources: its JSON), written over it (1.21.1's dimension type, say);
* "formats" names the older data formats to write:
  - "loot_conditions": loot tables as before 26.3 ("conditions" and "functions" lists, conditions
    named by "condition", tool predicates spelled out, match_block as block_state_property);
  - "recipe_ingredients": recipe ingredients as {"item": ...} or {"tag": ...} (before 1.21.2);
  - "item_models": an item model (models/item/<id>.json) for each item definition in items/
    (before 1.21.4, the game read only those);
  - "loot_1_20": loot predicates as before 1.20.5 (match_tool's items as a list, enchantments by
    name, looting_enchant, the killer named "killer" and not "attacker"), after loot_conditions
    (it finds plural folders too: the one step to run again on a branch already converted);
  - "recipe_result_item": recipe results as {"item": ...} (before 1.20.5);
  - "plural_folders": data folders as before 1.21 (loot_tables, recipes, tags/blocks...), last.
On a branch whose data folders are already plural, the steps that look for loot_table and recipe
find nothing: run it on main's resources (a fresh copy) to redo them.
Running it twice changes nothing more."""
import json, os, shutil, sys

# The mod's resources: mod/common's where the loaders are subprojects, else mod's own.
DEFAULT = os.path.join('common', 'src', 'main', 'resources') if os.path.isdir('common') else os.path.join('src', 'main', 'resources')
root = sys.argv[1] if len(sys.argv) > 1 else DEFAULT
table = json.load(open(os.path.join(root, 'terraintool', 'substitutes.json'), encoding='utf-8'))
formats = set(table.get('formats', []))


def rewrite(folder, swaps):
    changed = 0
    for dirpath, _, files in os.walk(folder):
        for f in files:
            if not f.endswith('.json'):
                continue
            p = os.path.join(dirpath, f)
            s = open(p, encoding='utf-8').read()
            t = s
            for a, b in swaps.items():
                t = t.replace('"' + a + '"', '"' + b + '"')
            if t != s:
                open(p, 'w', encoding='utf-8', newline='\n').write(t)
                changed += 1
    return changed


# ---- What the older version lacks, put right by name.
def write_json(p, o):
    """Writes o as tools/gen-resources.mjs writes JSON, if it differs: whether it did."""
    text = json.dumps(o, indent=2, ensure_ascii=False) + '\n'
    if os.path.exists(p) and open(p, encoding='utf-8').read() == text:
        return False
    open(p, 'w', encoding='utf-8', newline='\n').write(text)
    return True


def item_tints(assets, tints):
    n = 0
    for name, value in tints.items():
        p = os.path.join(assets, 'terraintool', 'items', name + '.json')
        if os.path.exists(p):
            o = json.load(open(p, encoding='utf-8'))
            o['model']['tints'] = [{'type': 'minecraft:constant', 'value': value}]
            n += write_json(p, o)
    return n


def dimension_attributes_removed(data, names):
    n = 0
    folder = os.path.join(data, 'terraintool', 'dimension_type')
    for f in sorted(os.listdir(folder)) if os.path.isdir(folder) else []:
        p = os.path.join(folder, f)
        o = json.load(open(p, encoding='utf-8'))
        attributes = o.get('attributes', {})
        for k in names:
            attributes.pop(k, None)
        n += write_json(p, o)
    return n


# ---- Loot tables: 26.3's format to the one before it.
NAMED = {
    'minecraft:tool/can_shear': {'condition': 'minecraft:match_tool', 'predicate': {'items': 'minecraft:shears'}},
    'minecraft:tool/can_silk_touch': {'condition': 'minecraft:match_tool', 'predicate': {
        'predicates': {'minecraft:enchantments': [{'enchantments': 'minecraft:silk_touch', 'levels': {'min': 1}}]}}},
}


def condition(c):
    if isinstance(c, str):
        if c not in NAMED:
            raise SystemExit(f'no older form for the predicate {c}')
        return json.loads(json.dumps(NAMED[c]))
    if 'condition' in c and 'type' not in c:
        return c  # already older
    c = dict(c)
    t = c.pop('type')
    out = {'condition': t}
    if t == 'minecraft:match_block':
        out['condition'] = 'minecraft:block_state_property'
        out['block'] = c.pop('blocks')
        if 'state' in c:
            out['properties'] = c.pop('state')
    elif t in ('minecraft:any_of', 'minecraft:all_of'):
        out['terms'] = [condition(x) for x in c.pop('terms')]
    elif t == 'minecraft:inverted':
        out['term'] = condition(c.pop('term'))
    elif t == 'minecraft:entity_properties':
        # Entity predicates' parts lost their namespace before 26.3 ("flags", "equipment").
        pred = c.pop('predicate')
        out['predicate'] = {k.split(':', 1)[1] if k.startswith('minecraft:') else k: v for k, v in pred.items()}
    out.update(c)
    return out


def with_conditions(o):
    """A pool's, entry's or function's one condition (26.3) as a list of them (before)."""
    o = dict(o)
    if 'condition' in o:
        o['conditions'] = [condition(o.pop('condition'))]
    return o


def function(f):
    if 'function' in f:
        return f
    f = with_conditions(f)
    out = {'function': f.pop('type')}
    out.update(f)
    return out


def entry(e):
    e = with_conditions(e)
    if 'children' in e:
        e['children'] = [entry(x) for x in e['children']]
    if 'modifier' in e:
        e['functions'] = [function(x) for x in e.pop('modifier')]
    return e


def pool(p):
    p = with_conditions(p)
    p['entries'] = [entry(x) for x in p['entries']]
    if 'modifier' in p:
        p['functions'] = [function(x) for x in p.pop('modifier')]
    return p


def loot(folder):
    n = 0
    for dirpath, _, files in os.walk(folder):
        for f in files:
            if not f.endswith('.json'):
                continue
            p = os.path.join(dirpath, f)
            d = json.load(open(p, encoding='utf-8'))
            d2 = dict(d)
            d2['pools'] = [pool(x) for x in d.get('pools', [])]
            if 'modifier' in d2:
                d2['functions'] = [function(x) for x in d2.pop('modifier')]
            if d2 != d:
                open(p, 'w', encoding='utf-8', newline='\n').write(json.dumps(d2, indent=2) + '\n')
                n += 1
    return n


def recipes(folder):
    n = 0
    def ing(x):
        if isinstance(x, str):
            return {'tag': x[1:]} if x.startswith('#') else {'item': x}
        if isinstance(x, list):
            return [ing(y) for y in x]
        return x
    for dirpath, _, files in os.walk(folder):
        for f in files:
            if not f.endswith('.json'):
                continue
            p = os.path.join(dirpath, f)
            d = json.load(open(p, encoding='utf-8'))
            d2 = dict(d)
            if 'ingredients' in d2:
                d2['ingredients'] = [ing(x) for x in d2['ingredients']]
            if 'ingredient' in d2:
                d2['ingredient'] = ing(d2['ingredient'])
            if 'key' in d2:
                d2['key'] = {k: ing(v) for k, v in d2['key'].items()}
            if d2 != d:
                open(p, 'w', encoding='utf-8', newline='\n').write(json.dumps(d2, indent=2) + '\n')
                n += 1
    return n


def item_models(assets):
    n = 0
    for ns in os.listdir(assets):
        items = os.path.join(assets, ns, 'items')
        if not os.path.isdir(items):
            continue
        out = os.path.join(assets, ns, 'models', 'item')
        os.makedirs(out, exist_ok=True)
        for f in os.listdir(items):
            d = json.load(open(os.path.join(items, f), encoding='utf-8'))
            m = d['model']
            if m.get('type') != 'minecraft:model':
                raise SystemExit(f'{f}: no older form for an item model of type {m.get("type")}')
            target = m['model']
            if target == f'{ns}:item/{f[:-5]}':
                continue  # the item model file itself
            p = os.path.join(out, f)
            text = json.dumps({'parent': target}, indent=2) + '\n'
            if not os.path.exists(p) or open(p, encoding='utf-8').read() != text:
                open(p, 'w', encoding='utf-8', newline='\n').write(text)
                n += 1
    return n


# ---- 1.20.1: older still (after the loot_conditions form above).
def item_predicate(p):
    """An item predicate as before 1.20.5: items as a list, enchantments by name."""
    p = dict(p)
    if isinstance(p.get('items'), str):
        p['items'] = [p['items']]
    preds = p.pop('predicates', None)
    if preds and 'minecraft:enchantments' in preds:
        out = []
        for e in preds['minecraft:enchantments']:
            name = e.get('enchantments')
            # 1.21's tag of what smelts drops is fire aspect's on 1.20.1.
            name = 'minecraft:fire_aspect' if name == '#minecraft:smelts_loot' else name
            x = {'enchantment': name}
            if 'levels' in e:
                x['levels'] = e['levels']
            out.append(x)
        p['enchantments'] = out
    return p


# Who a condition or function looks at, as before 1.20.5.
TARGETS_1_20 = {'attacker': 'killer', 'direct_attacker': 'direct_killer', 'attacking_player': 'killer_player'}


def loot_1_20(o):
    if isinstance(o, list):
        return [loot_1_20(x) for x in o]
    if not isinstance(o, dict):
        return o
    o = {k: loot_1_20(v) for k, v in o.items()}
    if 'condition' in o or 'function' in o:
        for k in ('entity', 'source'):
            if o.get(k) in TARGETS_1_20:
                o[k] = TARGETS_1_20[o[k]]
    if o.get('condition') == 'minecraft:match_tool' and 'predicate' in o:
        o['predicate'] = item_predicate(o['predicate'])
    if o.get('condition') == 'minecraft:entity_properties':
        eq = o.get('predicate', {}).get('equipment')
        if eq:
            o['predicate']['equipment'] = {slot: item_predicate(p) for slot, p in eq.items()}
    if o.get('function') == 'minecraft:enchanted_count_increase':
        out = {'function': 'minecraft:looting_enchant', 'count': o['count']}
        if 'limit' in o:
            out['limit'] = o['limit']
        if 'conditions' in o:
            out['conditions'] = o['conditions']
        o = out
    return o


def loot_tables_1_20(folder):
    n = 0
    for dirpath, _, files in os.walk(folder):
        for f in files:
            if f.endswith('.json'):
                p = os.path.join(dirpath, f)
                d = json.load(open(p, encoding='utf-8'))
                d2 = loot_1_20(d)
                if d2 != d:
                    open(p, 'w', encoding='utf-8', newline='\n').write(json.dumps(d2, indent=2) + '\n')
                    n += 1
    return n


def recipes_1_20(folder):
    n = 0
    for dirpath, _, files in os.walk(folder):
        for f in files:
            if f.endswith('.json'):
                p = os.path.join(dirpath, f)
                d = json.load(open(p, encoding='utf-8'))
                r = d.get('result')
                if isinstance(r, dict) and 'id' in r:
                    d['result'] = {('item' if k == 'id' else k): v for k, v in r.items()}
                    open(p, 'w', encoding='utf-8', newline='\n').write(json.dumps(d, indent=2) + '\n')
                    n += 1
    return n


PLURAL = {'loot_table': 'loot_tables', 'recipe': 'recipes', 'advancement': 'advancements', 'structure': 'structures',
          os.path.join('tags', 'block'): os.path.join('tags', 'blocks'), os.path.join('tags', 'item'): os.path.join('tags', 'items'),
          os.path.join('tags', 'entity_type'): os.path.join('tags', 'entity_types'), os.path.join('tags', 'fluid'): os.path.join('tags', 'fluids')}


def plural_folders(data):
    """Data folders as 1.20.1 names them (1.21 made them singular). Where both are there (the
    generator run again on a branch already converted), the singular one is what it has just
    written: it takes the plural one's place. Every file under data/ is the generator's."""
    n = 0
    for ns in os.listdir(data):
        for a, b in PLURAL.items():
            src, dst = os.path.join(data, ns, a), os.path.join(data, ns, b)
            if os.path.isdir(src):
                if os.path.isdir(dst):
                    shutil.rmtree(dst)
                os.rename(src, dst)
                n += 1
    return n


n = rewrite(os.path.join(root, 'assets'), table.get('textures', {}))
# Ids also name blocks in the mod's own catalogues in assets (plants.json, fauna.json).
m = rewrite(os.path.join(root, 'data'), table.get('ids', {})) + rewrite(os.path.join(root, 'assets'), table.get('ids', {}))
print(f'{n} model files, {m} data files rewritten')
data = os.path.join(root, 'data')
own = 0
for path, contents in table.get('own_files', {}).items():
    if path.startswith(('/', '\\')) or '..' in path.split('/') or ':' in path:
        raise SystemExit(f'own_files: "{path}" isn\'t a path inside the resources')
    own += write_json(os.path.join(root, *path.split('/')), contents)
print(own, "files of this version's own,", item_tints(os.path.join(root, 'assets'), table.get('item_tints', {})), 'items tinted,',
      dimension_attributes_removed(data, table.get('dimension_attributes_removed', [])), 'dimension types without what this version lacks')
for ns in os.listdir(data):
    if 'loot_conditions' in formats and os.path.isdir(os.path.join(data, ns, 'loot_table')):
        print(ns, loot(os.path.join(data, ns, 'loot_table')), 'loot tables in the older format')
    if 'recipe_ingredients' in formats and os.path.isdir(os.path.join(data, ns, 'recipe')):
        print(ns, recipes(os.path.join(data, ns, 'recipe')), 'recipes with older ingredients')
if 'item_models' in formats:
    print(item_models(os.path.join(root, 'assets')), 'item models written')
for ns in os.listdir(data):
    for folder in ('loot_table', 'loot_tables'):
        if 'loot_1_20' in formats and os.path.isdir(os.path.join(data, ns, folder)):
            print(ns, loot_tables_1_20(os.path.join(data, ns, folder)), "loot tables with 1.20.1's predicates")
    if 'recipe_result_item' in formats and os.path.isdir(os.path.join(data, ns, 'recipe')):
        print(ns, recipes_1_20(os.path.join(data, ns, 'recipe')), "recipes with 1.20.1's results")
if 'plural_folders' in formats:
    print(plural_folders(data), 'data folders given their 1.20.1 names')
