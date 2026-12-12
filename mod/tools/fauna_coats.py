"""Coats for the animals drawn on vanilla's bodies (bears, cats, wild dogs, goats and sheep, pigs,
cattle, fowl), painted from nothing: no pixel comes from the game's own textures.

Only the bodies' shapes come from the game. `gradlew :common:bodyShapes` writes them to
mod/common/build/body-shapes.json: every face of every box, where it lies in the texture and where
on the animal at rest. So each pixel here knows where it is on the animal, and a coat is painted by
place (a dark back, a pale belly, a white rump, spots on the flanks), the same on an adult and on
its young, whose body has another shape.

fauna_textures.py calls this for each such animal. A coat's colours are the animal's in
fauna/fauna.json (`coat.ramp`, dark to light); what is particular to it is in COATS below.

Places on the animal, as the game's models have them: x to its left, y down (24 is the ground),
z toward its tail.
"""
import hashlib
import json
import math

from PIL import Image, ImageDraw


# ---- Colours and noise.

def rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def mix(a, b, t):
    t = min(max(t, 0.0), 1.0)
    return tuple(a[k] + (b[k] - a[k]) * t for k in range(3))


def ramp_at(ramp, t):
    """The colour a fraction t (0 dark to 1 light) along a ramp of colours."""
    t = min(max(t, 0.0), 1.0) * (len(ramp) - 1)
    i = min(int(t), len(ramp) - 2)
    return mix(ramp[i], ramp[i + 1], t - i)


def hash01(*key):
    """A number from 0 to 1, always the same for the same key."""
    return int.from_bytes(hashlib.md5(repr(key).encode()).digest()[:4], 'big') / 2 ** 32


def smooth(a, b, x):
    t = min(max((x - a) / (b - a), 0.0), 1.0)
    return t * t * (3 - 2 * t)


def noise(p, size, seed):
    """Smooth noise from 0 to 1 over the animal, its lumps about size pixels across."""
    q = [c / size for c in p]
    base = [math.floor(c) for c in q]
    f = [smooth(0, 1, c - b) for c, b in zip(q, base)]
    v = 0.0
    for k in range(8):
        corner = [(k >> a) & 1 for a in range(3)]
        weight = math.prod(f[a] if corner[a] else 1 - f[a] for a in range(3))
        v += weight * hash01(seed, *(base[a] + corner[a] for a in range(3)))
    return v


def nearest_spot(p, size, seed):
    """How far p is from the nearest of spots scattered about size pixels apart, and that spot's own number."""
    base = [math.floor(c / size) for c in p]
    best = (1e9, 0)
    for dx in (-1, 0, 1):
        for dy in (-1, 0, 1):
            for dz in (-1, 0, 1):
                cell = (base[0] + dx, base[1] + dy, base[2] + dz)
                at = [(cell[a] + 0.15 + 0.7 * hash01(seed, a, cell)) * size for a in range(3)]
                d = math.dist(p, at)
                if d < best[0]:
                    best = (d, hash01(seed, 'id', cell))
    return best


# ---- Bodies.

def older(body, size):
    """Whether a body is a cow's or a pig's from before Minecraft 1.21.5, with neither a muzzle of
    its own (a cow) nor a shaggy coat, its texture half as high."""
    return body.split('/')[0] in ('cow', 'pig') and size == (64, 32)


def zone_of(body, part, box, size):
    """What a box of a body is: head, muzzle, ear, horn, body, coat (a shaggy one over the body), leg..."""
    name = part.split('/')[-1]
    young = body.endswith('_baby')
    kind = body.replace('_baby', '').split('/')[0]
    if 'leg' in name:
        return 'leg'
    if name in ('tail1', 'tail2'):
        return name
    if 'tail' in name:
        return 'tail1'
    if 'horn' in name:
        return 'horn'
    if 'ear' in name and name != 'head':
        return 'ear'
    if 'wing' in name:
        return 'wing'
    if name == 'beak':
        return 'beak'
    if name == 'red_thing':
        return 'wattle'
    if name == 'fan':
        return 'fan'
    if kind == 'chicken':
        if name == 'head':
            return ('head', 'crest')[box]
        return ('body', 'beak')[box] if young else ('body', 'fan')[box]
    if name == 'hump':
        return 'body' if older(body, size) else ('coat', 'body')[box]
    if kind == 'cow' and older(body, size):
        # (The little horns on its head: ours stand where they do.)
        return ('head', 'stub', 'stub')[box] if name == 'head' else ('body', 'udder')[box]
    if name in ('head', 'real_head', 'nose', 'HeadMain'):
        order = {
            'polar_bear': ('head', 'muzzle', 'ear', 'ear'),
            'ocelot': ('head', 'ear', 'ear', 'muzzle') if young else ('head', 'muzzle', 'ear', 'ear'),
            'wolf': ('head', 'muzzle') if young else ('head', 'ear', 'ear', 'muzzle'),
            'goat': ('head',) if young or name == 'nose' else ('ear', 'ear', 'beard'),
            'pig': ('head', 'muzzle'),
            'cow': ('head', 'horn', 'horn', 'muzzle') if young else ('head', 'muzzle', 'horn', 'horn', 'horn', 'horn'),
        }[kind]
        return order[box]
    if name == 'upper_body':
        return 'mane'
    if name == 'body':
        order = {
            'polar_bear': ('rump', 'body') if not young else ('body',),
            'goat': ('coat', 'body') if young else ('body', 'coat'),
            'pig': ('body', 'coat'),
            'cow': ('body',) if young else ('coat', 'body', 'udder') if body != 'cow/warm' else ('body', 'udder'),
        }.get(kind, ('body',))
        return order[box]
    raise ValueError(f'{body}: what is {part} {box}?')


TRUNK = ('body', 'rump', 'mane', 'coat')


class Texel:
    """A pixel of a body's texture and where it is on the animal."""

    __slots__ = ('x', 'y', 'zone', 'part', 'box', 'face', 'side', 'p', 's', 't', 'w', 'h', 'down', 'back', 'hind')


def load_bodies(path):
    with open(path, encoding='utf-8') as f:
        # (Not the mod's own body plans and deer: fauna_textures.py paints those on their own
        # layouts, and their shapes are there for its templates.)
        return {name: Body(name, shape) for name, shape in json.load(f).items() if not name.startswith(('plan/', 'deer/'))}


class Body:
    def __init__(self, name, shape):
        self.name = name
        self.size = tuple(shape['texture'])
        self.quads = []    # for pictures: every texel of every face, with its corners on the animal
        self.texels = []   # for painting: one for each pixel of the texture in use
        boxes = {}
        for face in shape['faces']:
            boxes.setdefault((face['part'], face['box']), []).append(face)
        # (Two parts may share a name's box numbers only if the game repeats them, which it doesn't.)
        seen = set()
        hidden = []
        for (part, box), faces in boxes.items():
            zone = zone_of(name, part, box, self.size)
            for face, side in zip(faces, self._sides(faces)):
                if zone == 'muzzle' and side == 'back':
                    # (Against the head, where it is never seen: last, if nothing else has those pixels.)
                    hidden.append((part, box, zone, face, side))
                else:
                    self._face(part, box, zone, face, side, seen)
        for h in hidden:
            self._face(*h, seen)
        if name.startswith('cow') and older(name, self.size):
            # A muzzle painted on, the lower part of its face.
            for t in self.texels:
                if t.zone == 'head' and t.side == 'front' and t.t > 0.6:
                    t.zone, t.t = 'muzzle', (t.t - 0.6) / 0.4
        self.shaggy = any(t.zone == 'coat' for t in self.texels)
        self._places()

    @staticmethod
    def _rect(face):
        u = [c[3] for c in face['corners']]
        v = [c[4] for c in face['corners']]
        return round(min(u)), round(min(v)), round(max(u)), round(max(v))

    def _sides(self, faces):
        """Which side of its box each face is (top, bottom, right, front, left, back), by its place
        in the texture: a box's faces always lie the same way there, however the box is turned."""
        rects = [self._rect(f) for f in faces]
        top = min(r[1] for r in rects)
        # The top row holds the top and the bottom, and is as high as the box is deep. It is
        # there unless the box is flat; the rest lie below it.
        low = max(r[3] for r in rects)
        upper = [i for i, r in enumerate(rects) if r[1] == top and r[3] < low]
        lower = [i for i in range(len(rects)) if i not in upper]
        out = [''] * len(rects)
        for names, group in ((('top', 'bottom'), upper), (('right', 'front', 'left', 'back'), lower)):
            group.sort(key=lambda i: (rects[i][0], rects[i][2]))
            for k, i in enumerate(group):
                out[i] = names[min(k, len(names) - 1)]
        return out

    def _face(self, part, box, zone, face, side, seen):
        u0, v0, u1, v1 = self._rect(face)
        if u1 <= u0 or v1 <= v0:
            return
        corners = face['corners']

        def at(u, v):
            return next(c[:3] for c in corners if round(c[3]) == u and round(c[4]) == v)

        a, b, c = at(u0, v0), at(u1, v0), at(u0, v1)
        w, h = u1 - u0, v1 - v0

        def place(s, t):
            return [a[k] + (b[k] - a[k]) * s + (c[k] - a[k]) * t for k in range(3)]

        n = face['normal']
        axis = max(range(3), key=lambda k: abs(n[k]))
        way = (('right', 'left'), ('top', 'bottom'), ('front', 'back'))[axis][n[axis] > 0]
        for j in range(h):
            for i in range(w):
                x, y = u0 + i, v0 + j
                if not (0 <= x < self.size[0] and 0 <= y < self.size[1]):
                    continue
                quad = [place((i + di) / w, (j + dj) / h) for di, dj in ((0, 0), (1, 0), (1, 1), (0, 1))]
                self.quads.append((x, y, quad, n))
                if (x, y) in seen:
                    continue
                seen.add((x, y))
                t = Texel()
                t.x, t.y, t.zone, t.part, t.box, t.face, t.side = x, y, zone, part, box, way, side
                t.s, t.t, t.w, t.h = (i + 0.5) / w, (j + 0.5) / h, w, h
                t.p = place(t.s, t.t)
                t.down = t.back = 0.0
                t.hind = 'hind' in part
                self.texels.append(t)

    def _places(self):
        """How far down (0 its back or top, 1 its belly or foot) and how far back (0 its front, 1 its
        rear) each texel is on its part: the whole trunk, or its own leg, head or tail."""
        groups = {}
        for t in self.texels:
            key = 'trunk' if t.zone in TRUNK else (t.zone, t.part) if t.zone == 'leg' else t.zone
            groups.setdefault(key, []).append(t)
        for key, ts in groups.items():
            inner = [t for t in ts if t.zone != 'coat'] or ts
            y0, y1 = min(t.p[1] for t in inner), max(t.p[1] for t in inner)
            z0, z1 = min(t.p[2] for t in inner), max(t.p[2] for t in inner)
            for t in ts:
                t.down = (t.p[1] - y0) / max(y1 - y0, 1e-6)
                t.back = (t.p[2] - z0) / max(z1 - z0, 1e-6)


# ---- Painting.

class Painter:
    """One animal's coat on one body."""

    def __init__(self, animal, body, young):
        self.id = animal['id']
        self.body = body
        self.young = young
        self.kind = body.name.replace('_baby', '').split('/')[0]
        self.ramp = [rgb(c) for c in animal['coat']['ramp']]
        self.look = dict(BODY_LOOKS[self.kind])
        self.look.update(COATS.get(self.id, {}))
        if young:
            self.look.update(COATS.get(self.id, {}).get('young', {}))
        # On a grown body with no shaggy coat, the coat's hair is painted on the body itself.
        self.on_body = None if young or body.shaggy else self.look.get('coat')

    def outer(self, t):
        """Whether a texel is in its outermost hair: the shaggy coat, or the body if it has none."""
        return t.zone == 'coat' or t.zone == 'body' and not self.young and not self.body.shaggy

    def grain(self, t):
        """How a coat's hair varies from pixel to pixel: short strands, and broad soft patches."""
        strand = hash01(self.id, 'strand', t.x, t.y // 2)
        speck = hash01(self.id, 'speck', t.x, t.y)
        patch = noise(t.p, 4.0, self.id)
        return 0.45 * strand + 0.3 * speck + 0.25 * patch - 0.5

    def shade(self, c, t, amount=0.14):
        """A plain colour with the coat's grain in it."""
        k = 1 + amount * 2 * self.grain(t)
        return tuple(ch * k for ch in c)

    def fur(self, t, light=0.0):
        """The coat itself: darker along the back, paler below."""
        lo, hi = self.look['back'], self.look['below']
        k = lo + (hi - lo) * smooth(0.1, 0.95, t.down)
        if t.face == 'bottom':
            k = hi + 0.05
        k += light + self.look['rough'] * 2 * self.grain(t)
        return ramp_at(self.ramp, round(k * 10) / 10)

    def base(self, t):
        """A texel's colour before its markings, or None to leave it empty."""
        look, z = self.look, t.zone
        if z in look.get('hide', ()):
            return None
        colour = look.get(z)
        if callable(colour):
            return colour(self, t)
        if colour is not None:
            return self.shade(rgb(colour), t)
        if z == 'leg':
            feet = look['feet']
            # (The sole, and as many rows up from it.)
            if t.face == 'bottom' or t.p[1] > 24 - look['foot_height']:
                return self.shade(rgb(feet), t, 0.08) if feet else self.fur(t, -0.12)
            return self.fur(t, look['legs'])
        if z == 'ear':
            if t.side == 'front':
                return self.shade(rgb(look['ear_inside']), t, 0.1)
            return self.fur(t, -0.1)
        if z in ('horn', 'beak', 'wattle', 'udder'):
            c = rgb(look[z + '_colour'])
            if z == 'beak' and (t.face == 'bottom' or t.face != 'top' and t.t > 0.5):
                c = mix(c, (0, 0, 0), 0.22)
            return self.shade(c, t, 0.1)
        return self.fur(t)

    def paint(self):
        im = Image.new('RGBA', self.body.size, (0, 0, 0, 0))
        px = im.load()
        for t in self.body.texels:
            c = self.base(t)
            if c is None:
                continue
            if t.zone == 'body' and callable(self.on_body):
                c = self.on_body(self, t) or c
            for mark in self.look.get('marks', ()):
                made = mark(self, t)
                if made is CLEAR:
                    c = None
                    break
                if made is not None:
                    c = made
            if c is not None:
                px[t.x, t.y] = (*(max(0, min(255, round(ch))) for ch in c), 255)
        for feature in self.look.get('features', ()):
            feature(self, px)
        return im

    def nearest(self, zone, sides, s, t):
        """The texels nearest to (s, t) (across and down, 0 to 1) on each of these sides of a zone's box."""
        out = []
        for side in sides:
            # (On the right side the front edge is at its right, on the left side at its left.)
            across = {'right': 1 - s, 'left': s}.get(side, s)
            here = [q for q in self.body.texels if q.zone == zone and q.side == side]
            if here:
                out.append(min(here, key=lambda q: ((q.s - across) * q.w) ** 2 + ((q.t - t) * q.h) ** 2))
        return out

    def dot(self, px, zone, sides, s, t, colour):
        for q in self.nearest(zone, sides, s, t):
            px[q.x, q.y] = (*rgb(colour), 255)


CLEAR = object()


# Features: eyes, noses, tusks.

def eyes(colour='#14100c', s=0.2, t=0.4, glint=None, sides=('front',)):
    """Eyes s in from each edge of the face and t down it (on the sides of the head: s back from its front)."""
    def feature(p, px):
        if sides == ('front',):
            for at, inner in ((s, 1), (1 - s, -1)):
                for q in p.nearest('head', ('front',), at, t):
                    px[q.x, q.y] = (*rgb(colour), 255)
                    if glint:
                        # (Its outer corner, of another colour.)
                        px[q.x - inner, q.y] = (*rgb(glint), 255)
        else:
            p.dot(px, 'head', sides, s, t, colour)
            if glint:
                for q in p.nearest('head', sides, s, t):
                    px[q.x + (1 if q.side == 'left' else -1), q.y] = (*rgb(glint), 255)
    return feature


def brows(amount=0.45):
    """The fur over each eye, paler (a cat's)."""
    def feature(p, px):
        for at in (0.3, 0.7):
            for q in p.nearest('head', ('front',), at, 0.1):
                px[q.x, q.y] = (*(round(v) for v in mix(px[q.x, q.y][:3], (244, 236, 220), amount)), 255)
    return feature


def nose(colour='#181210', rows=1, width=0.5, zone='muzzle'):
    """A nose at the top of the muzzle's front, width of it across."""
    def feature(p, px):
        for q in p.body.texels:
            if q.zone == zone and q.side == 'front' and q.t * q.h < rows and abs(q.s - 0.5) <= width / 2 + 1e-6:
                px[q.x, q.y] = (*rgb(colour), 255)
    return feature


def nostrils(colour='#241616', s=0.1, t=0.5):
    def feature(p, px):
        for at in (s, 1 - s):
            p.dot(px, 'muzzle', ('front',), at, t, colour)
    return feature


def tusks(colour='#e8e0cc'):
    def feature(p, px):
        p.dot(px, 'muzzle', ('right', 'left'), 0.0, 0.9, colour)
    return feature


# Marks: each gives a texel's colour where it applies, else None (or CLEAR for nothing there).

def mark(where, colour, amount=0.12):
    """colour (one, or a coat's shade from 0 to 1) wherever where(painter, texel) says."""
    def m(p, t):
        if where(p, t):
            return p.shade(rgb(colour), t, amount) if isinstance(colour, str) else ramp_at(p.ramp, colour + 0.3 * p.grain(t))
        return None
    return m


def wavy(p, t, size=2.2):
    """From -0.5 to 0.5, to make a marking's edge wander."""
    return noise(t.p, size, p.id + 'edge') - 0.5


def belly(colour, above=0.78):
    """A pale belly and underside, its edge wavering."""
    return mark(lambda p, t: t.zone in ('body', 'rump', 'mane') and (t.face == 'bottom' or t.down + 0.12 * wavy(p, t) > above), colour)


def rump(colour, size=0.86):
    return mark(lambda p, t: t.zone in ('body', 'rump') and (t.face == 'back' or t.back > size and t.down > 0.1), colour)


def muzzle(colour):
    return mark(lambda p, t: t.zone == 'muzzle', colour)


def chin(colour):
    return mark(lambda p, t: t.zone == 'muzzle' and (t.face == 'bottom' or t.t > 0.6 and t.face not in ('top',)), colour)


def socks(colour, above=0.5):
    """Legs of another colour from a fraction of the way down (but for the hooves)."""
    return mark(lambda p, t: t.zone == 'leg' and t.down > above and not (t.face == 'bottom' or t.p[1] > 24 - p.look['foot_height']) , colour)


def ridge(colour, width=1.1):
    """A stripe down the middle of the back."""
    return mark(lambda p, t: t.zone in ('body', 'rump', 'mane', 'coat') and t.face == 'top' and abs(t.p[0] - p.look.get('middle', 0.0)) < width, colour)


def flank(colour, at=0.66, width=0.1):
    """A stripe along the flanks."""
    return mark(lambda p, t: t.zone in ('body', 'coat') and t.face in ('left', 'right') and abs(t.down - at + 0.06 * wavy(p, t)) < width, colour)


def tail_tip(colour, zone='tail2', above=0.5):
    return mark(lambda p, t: t.zone == zone and t.down > above, colour)


def head(colour, where=lambda t: True):
    return mark(lambda p, t: t.zone == 'head' and where(t), colour)


def spots(colour, size=3.2, r=1.0, zones=('body',), gap=0.0):
    def m(p, t):
        # (None on the face itself, where one would hide an eye.)
        if t.zone in zones and t.face != 'bottom' and not (t.zone == 'head' and t.side == 'front'):
            d, own = nearest_spot(t.p, size, p.id)
            if d < r * (0.7 + 0.6 * own) and own >= gap:
                return rgb(colour)
        return None
    return m


def rosettes(dark, inside, size=3.4):
    """A big cat's: broken rings, darker within than the coat."""
    def m(p, t):
        if t.zone not in ('body', 'mane') or t.face == 'bottom' or t.down > 0.85:
            return None
        d, own = nearest_spot(t.p, size, p.id)
        if d < 0.7:
            return p.shade(rgb(inside), t, 0.1)
        if d < 1.4 and hash01(p.id, 'ring', t.x, t.y) < 0.6:
            return p.shade(rgb(dark), t, 0.1)
        return None
    return m


def bars(colour, zones, every=2.0, axis=2, share=0.4):
    """Bars across feathers."""
    def m(p, t):
        if t.zone in zones and t.face != 'bottom':
            at = (t.p[axis] + 0.8 * wavy(p, t)) / every
            if at - math.floor(at) < share:
                return p.shade(rgb(colour), t, 0.1)
        return None
    return m


def flecks(colour, zones=('body', 'wing'), share=0.16):
    return mark(lambda p, t: t.zone in zones and hash01(p.id, 'fleck', t.x, t.y) < share, colour, 0.05)


def fringe(length=0.22, zones=('coat',)):
    """A shaggy coat's ragged hem, and nothing under it."""
    def m(p, t):
        if t.zone not in zones:
            return None
        if t.face == 'bottom':
            return CLEAR
        if t.face in ('left', 'right', 'front', 'back') and t.t > 1 - length * hash01(p.id, 'hem', t.x, t.zone):
            return CLEAR
        return None
    return m


# ---- Looks.

# What an animal on each body has unless its own coat says otherwise.
BODY_LOOKS = {
    'polar_bear': dict(back=0.35, below=0.4, rough=0.3, legs=-0.1, feet=None, foot_height=1.2, ear_inside='#3a2a22',
                       features=[eyes('#0c0908', 0.22, 0.36), nose('#0e0b0a', 1, 0.45)]),
    'ocelot': dict(back=0.5, below=0.78, rough=0.13, legs=0.02, feet=None, foot_height=0.6, ear_inside='#c8a898',
                   features=[eyes('#1a160c', 0.3, 0.4), brows(), nose('#7a4a46', 1, 0.34)]),
    'wolf': dict(back=0.35, below=0.75, rough=0.22, legs=0.05, feet=None, foot_height=0.6, ear_inside='#6a4e3e',
                 features=[eyes('#120e0a', 0.25, 0.42, '#b88a3a'), nose('#141010', 1, 0.34)]),
    'goat': dict(back=0.35, below=0.7, rough=0.16, legs=0.0, feet='#241e1a', foot_height=1.4, ear_inside='#8a6a5a', horn_colour='#6a5c4a', middle=0.5,
                 features=[eyes('#17120c', 0.5, 0.3, '#b48c3a', ('right', 'left'))]),
    'pig': dict(back=0.3, below=0.6, rough=0.24, legs=-0.15, feet='#1c1614', foot_height=1.2,
                features=[eyes('#0e0a08', 0.18, 0.44), nostrils()]),
    'cow': dict(hide=('stub',), back=0.35, below=0.5, rough=0.22, legs=-0.1, feet='#141210', foot_height=1.6, horn_colour='#8a8070', udder_colour='#3a2e2a',
                features=[eyes('#0c0a08', 0.18, 0.44), nostrils('#0a0808')]),
    'chicken': dict(back=0.4, below=0.6, rough=0.16, legs=0.0, feet=None, foot_height=0.4, beak_colour='#7a6a4a', wattle_colour='#9a2a22',
                    hide=('crest',), features=[eyes('#0c0a08', 0.28, 0.25, None, ('right', 'left'))]),
}


def horn(dark, light, ringed=True):
    """A horn, ringed and darker toward its tip."""
    d, l = rgb(dark), rgb(light)

    def colour(p, t):
        ring = 0.35 if ringed and t.t * t.h % 2 < 1 else 0.0
        return p.shade(mix(l, d, smooth(0.0, 1.0, 1 - t.t) * 0.5 + ring), t, 0.08)
    return colour


def ragged_mane(p, t):
    """The bristles along a pig's back: a strip down the middle, its edges torn, nothing else of its shaggy coat."""
    edge = abs(t.p[0]) + 2.2 * (hash01(p.id, 'bristle', t.x, t.y) - 0.5)
    if t.face == 'top' and edge < 2.6:
        return ramp_at(p.ramp, 0.05 + 0.3 * hash01(p.id, t.x, t.y))
    return None


def cape(p, t):
    """A bison's: the shaggy coat over its front half only, darker than the rest, its edge torn."""
    if t.face == 'bottom' or t.back + 0.22 * (hash01(p.id, 'cape', t.x, t.y // 2) - 0.5) > 0.52:
        return None
    if t.face in ('left', 'right') and t.t > 1 - 0.2 * hash01(p.id, 'hem', t.x):
        return None
    return ramp_at(p.ramp, 0.38 + 0.5 * p.grain(t))


def shank(colour):
    """A fowl's leg: a thin shank at the back of its box, and three toes flat on the ground."""
    c = rgb(colour)

    def made(p, t):
        middle = abs(t.s - 0.5) * t.w < 0.6
        if t.side == 'back' and middle:
            return p.shade(c, t, 0.08)
        if t.side == 'bottom' and (t.t < 0.4 and not t.w == 1 and (t.s < 0.34 or t.s > 0.66 or middle) or 0.3 < t.t < 0.7 or t.t >= 0.6 and middle):
            return p.shade(mix(c, (0, 0, 0), 0.15), t, 0.08)
        return None
    return made


def fan(dark, tip):
    """A fowl's tail feathers, pale at their tips, the fan's upper corner cut away."""
    def colour(p, t):
        if t.t * t.h + (1 - t.s) * 1.5 < 0.8:
            return None
        return p.shade(rgb(tip if t.t < 0.25 else dark), t, 0.12)
    return colour


def chick(dark, light):
    """A chick's down, with dark stripes along its back and through its eye."""
    d, l = rgb(dark), rgb(light)

    def colour(p, t):
        stripe = t.face == 'top' and abs(t.p[0]) < 1.1 and t.p[0] * 2 % 2 < 1.2 or t.face in ('left', 'right') and t.t < 0.3 and t.s < 0.8
        return p.shade(d if stripe or t.face == 'back' and t.t < 0.5 else l, t, 0.1)
    return colour


def piglet(dark, light):
    """A wild piglet's stripes, along its flanks."""
    d, l = rgb(dark), rgb(light)

    def m(p, t):
        if t.zone == 'body' and t.face in ('left', 'right', 'top') and (t.face == 'top' or t.down < 0.75):
            at = t.p[1] if t.face != 'top' else t.p[0] + 0.5
            return p.shade(l if math.floor(at + 0.35 * wavy(p, t)) % 2 == 0 else d, t, 0.1)
        return None
    return m


def chick_look(dark, light, leg='#a07a4a'):
    return dict(body=chick(dark, light), wing=light, leg=leg, marks=[], back=0.5, below=0.6,
                features=[lambda p, px: [p.dot(px, 'body', ('front',), s, 0.4, '#0c0a08') for s in (0.1, 0.9)]])


# Each animal's own. (A key that is a part of the animal gives that part's colour; `young` is laid
# over the rest for its young.)
COATS = {
    # Bears.
    'brown_bear': dict(muzzle='#7a5c3c', back=0.6, below=0.25, rough=0.34, legs=-0.25, feet='#1a1210', foot_height=1.0, marks=[
        # Grizzled over the shoulders.
        mark(lambda p, t: t.zone == 'body' and t.down < 0.45 and hash01(p.id, 'tip', t.x, t.y) < 0.22, '#9a7246')]),
    'black_bear': dict(muzzle='#6a4c30', rough=0.2, features=[eyes('#4a3020', 0.22, 0.36), nose('#0e0b0a', 1, 0.45)], feet='#0c0a09', foot_height=1.0, marks=[
        mark(lambda p, t: t.zone == 'body' and t.face == 'front' and t.down > 0.55 and abs(t.p[0]) < 4.2 - 9 * abs(t.down - 0.7), '#8a7a62')], young=dict(marks=[])),
    'spectacled_bear': dict(muzzle='#b89a6a', rough=0.2, feet='#0c0a09', foot_height=1.0, marks=[
        # Rings round the eyes, and a bib.
        mark(lambda p, t: t.zone == 'head' and t.side == 'front' and 0.12 < t.t < 0.72 and 0.2 < abs(t.s - 0.5) * 2 < 0.95 and not (0.28 < t.t < 0.45 and abs(t.s - 0.5) * 2 > 0.8), '#c8ac7a'),
        mark(lambda p, t: t.zone == 'head' and (t.face == 'bottom' or t.face in ('left', 'right') and t.t > 0.8), '#b89a6a'),
        mark(lambda p, t: t.zone == 'body' and t.face == 'front' and t.down > 0.4 and abs(t.p[0]) < (2.2 if p.young else 3.6), '#a88a5c')]),

    # Wild pigs.
    'wild_boar': dict(muzzle='#2c2422', coat=ragged_mane, rough=0.34, features=[eyes('#0a0806', 0.18, 0.44), nostrils('#0e0a0a'), tusks()], marks=[
        # Grizzled cheeks.
        mark(lambda p, t: t.zone == 'head' and t.face in ('left', 'right', 'front') and t.t > 0.55 and hash01(p.id, 'cheek', t.x, t.y) < 0.4, '#6e5e4c')],
        young=dict(marks=[piglet('#6a4a2c', '#b89868')], back=0.6, below=0.8, features=[eyes('#0a0806', 0.18, 0.44), nostrils('#0e0a0a')])),
    'red_river_hog': dict(muzzle='#2a1a18', rough=0.16, back=0.5, below=0.7, marks=[
        ridge('#e8e0d0', 0.9),
        # A black face with white round the eyes and down the cheeks.
        head('#1c1412', lambda t: t.side == 'front' or t.side in ('right', 'left') and (1 - t.s if t.side == 'right' else t.s) < 0.3),
        mark(lambda p, t: t.zone == 'head' and t.side == 'front' and 0.26 < t.t < 0.6 and abs(t.s - 0.5) > 0.3, '#e6dccb'),
        mark(lambda p, t: t.zone == 'head' and t.side in ('right', 'left') and 0.55 < t.t < 0.8 and 0.15 < (1 - t.s if t.side == 'right' else t.s) < 0.7, '#e0d4c0'),
        socks('#1c1412', 0.45)], young=dict(marks=[piglet('#6e2a14', '#d8a468')])),
    'javelina': dict(muzzle='#2c2626', coat=ragged_mane, rough=0.5, marks=[
        # A pale collar over the shoulders.
        mark(lambda p, t: t.zone == 'body' and t.face != 'bottom' and abs(t.back - 0.16 - 0.1 * t.down) < 0.055, '#b8b0a2')],
        young=dict(back=0.5, below=0.7)),
    'polynesian_pig': dict(muzzle='#463430', rough=0.2, marks=[spots('#8a7664', 5.0, 1.5, ('body', 'head'), 0.35)]),

    # Wild cats.
    'lynx': dict(hide=('tail2',), marks=[belly('#e2d8c6'), chin('#ece4d6'), spots('#5e4c3a', 2.8, 0.7, ('body', 'leg'), 0.3),
        head('#e2d8c6', lambda t: t.face in ('left', 'right') and t.t > 0.6), mark(lambda p, t: t.zone == 'ear' and (t.face == 'top' or t.face == 'back'), '#1a1512'),
        tail_tip('#1a1512', 'tail1', 0.6)]),
    'iberian_lynx': dict(hide=('tail2',), marks=[belly('#e6dac2'), chin('#efe6d4'), spots('#2e2014', 2.6, 0.85, ('body', 'leg', 'head'), 0.1),
        head('#e6dac2', lambda t: t.face in ('left', 'right') and t.t > 0.6), mark(lambda p, t: t.zone == 'ear' and (t.face == 'top' or t.face == 'back'), '#14100c'),
        tail_tip('#14100c', 'tail1', 0.6)]),
    'cougar': dict(rough=0.09, back=0.45, below=0.75, marks=[belly('#e0cdb0', 0.82), chin('#efe4d2'), tail_tip('#33241a', 'tail2', 0.6),
        mark(lambda p, t: t.zone == 'ear' and t.face == 'back', '#33241a'), mark(lambda p, t: t.zone == 'muzzle' and t.side in ('right', 'left') and t.s > 0.2 and t.t < 0.5, '#4a3424')],
        young=dict(marks=[belly('#e0cdb0', 0.82), chin('#efe4d2'), spots('#5a4028', 2.4, 0.8)])),
    'snow_leopard': dict(rough=0.08, back=0.68, below=0.92, marks=[belly('#f0ede6', 0.82), chin('#f4f2ec'), rosettes('#4a4a48', '#a8a69e', 3.5), spots('#3e3e3e', 2.4, 0.75, ('leg', 'head'), 0.35),
        bars('#4a4a48', ('tail1', 'tail2'), 2.6, 1, 0.4)]),
    'leopard': dict(rough=0.08, back=0.66, below=0.88, marks=[belly('#f0e4c8', 0.82), chin('#f4ecd8'), rosettes('#22180e', '#a06c1c', 3.1), spots('#1c140c', 2.2, 0.75, ('leg', 'head'), 0.3),
        bars('#1c140c', ('tail2',), 2.2, 1, 0.45)]),

    # Wild dogs.
    'coyote': dict(marks=[belly('#d8cbb2', 0.8), chin('#e2d8c4'), tail_tip('#1c1814', 'tail1', 0.72), mark(lambda p, t: t.zone == 'leg' and t.down > 0.2, '#a07a50'),
        mark(lambda p, t: t.zone == 'ear' and t.side != 'front', '#8a5e38'), mark(lambda p, t: t.zone == 'mane' and t.face == 'front' and t.down > 0.35, '#d8cbb2'),
        mark(lambda p, t: t.zone in ('body', 'mane') and t.face == 'top' and hash01(p.id, 'guard', t.x, t.y) < 0.3, '#3a3028')]),
    'golden_jackal': dict(back=0.4, below=0.8, marks=[belly('#e6d4ac', 0.82), chin('#ecdfc2'), tail_tip('#20180f', 'tail1', 0.7), mark(lambda p, t: t.zone == 'leg', '#b88a50'),
        mark(lambda p, t: t.zone == 'ear' and t.side != 'front', '#a8743a'),
        # A dark saddle.
        mark(lambda p, t: t.zone in ('body', 'mane') and t.face == 'top' and hash01(p.id, 'saddle', t.x, t.y) < 0.6, '#3e3020'),
        mark(lambda p, t: t.zone == 'mane' and t.face == 'front' and t.down > 0.4, '#e6d4ac')]),

    # Goats, sheep and antelopes.
    'ibex': dict(horn=horn('#3a3026', '#7a6a52'), beard='#3a2e22', marks=[fringe(0.1), belly('#b8a890', 0.86), socks('#2c231a', 0.3), ridge('#33291f', 0.8)]),
    'chamois': dict(horn=horn('#0e0b09', '#1c1714', False), hide=('coat', 'beard'), marks=[
        head('#e6dac4'), mark(lambda p, t: t.zone == 'head' and t.side in ('right', 'left') and 0.2 < t.t < 0.5, '#2a1e14'), rump('#d8cab0', 0.95), ridge('#1a130c', 0.9), socks('#1a130c', 0.25)]),
    'bighorn_sheep': dict(horn=horn('#5a4630', '#a88a60'), hide=('beard',), marks=[fringe(0.06), rump('#ece2d0', 0.88), belly('#ded2bc', 0.88),
        head('#e4d8c4', lambda t: t.side == 'front' or t.side in ('right', 'left') and (1 - t.s if t.side == 'right' else t.s) < 0.22)]),
    'dall_sheep': dict(horn=horn('#8a6a3a', '#c8a868'), hide=('beard',), back=0.75, below=0.65, rough=0.14, legs=0.1, feet='#3a342c', marks=[fringe(0.08)]),
    'barbary_sheep': dict(horn=horn('#4a3a28', '#8a7250'), hide=('beard',), rough=0.12, marks=[fringe(0.45),
        # The mane down its throat and chest.
        mark(lambda p, t: t.zone == 'coat' and t.face == 'front', '#d0b080'), belly('#d8c096', 0.88)]),
    'himalayan_tahr': dict(horn=horn('#1c1610', '#3a3026', False), hide=('beard',), rough=0.3, marks=[fringe(0.35),
        lambda p, t: p.shade(mix(rgb('#a88252'), p.ramp[2], smooth(0.0, 0.42, t.back)), t, 0.16) if t.zone == 'coat' and t.back < 0.42 else None, socks('#1c130b', 0.3)]),
    'bharal': dict(horn=horn('#3a362e', '#6a6254', False), hide=('beard',), rough=0.1, marks=[fringe(0.06), belly('#e4e2de', 0.84), flank('#26262a', 0.76, 0.06), rump('#e8e6e2', 0.93),
        mark(lambda p, t: t.zone == 'leg' and t.face == 'front', '#2a2a2e'), head('#2e2e32', lambda t: t.side == 'front'), head('#e0deda', lambda t: t.side == 'front' and t.t > 0.75)]),
    'mouflon': dict(horn=horn('#4a3a28', '#8e7654'), hide=('beard',), rough=0.12, back=0.3, below=0.55, marks=[fringe(0.06), belly('#e6dac6', 0.86), rump('#e6dac6', 0.93), socks('#e0d4be', 0.55),
        # A pale saddle.
        mark(lambda p, t: t.zone in ('body', 'coat') and t.face in ('left', 'right') and abs(t.back - 0.5 + 0.12 * wavy(p, t)) < 0.15 - 0.1 * t.down and t.down < 0.8, '#cbbca0'),
        head('#e2d6c0', lambda t: t.side == 'front')]),
    'pronghorn': dict(horn=horn('#0c0a08', '#1a1612', False), hide=('coat', 'beard'), rough=0.08, back=0.45, below=0.65, marks=[belly('#f4ece0', 0.62), rump('#f6f0e6', 0.88),
        # White bands across the throat, a black cheek.
        mark(lambda p, t: t.zone == 'body' and t.face == 'front' and t.p[1] % 4 < 1.6, '#f0e6d6'),
        head('#2a1c10', lambda t: t.side == 'front' or t.side in ('right', 'left') and t.t > 0.6 and (1 - t.s if t.side == 'right' else t.s) > 0.6), head('#f0e6d6', lambda t: t.side == 'bottom')]),
    'dorcas_gazelle': dict(horn=horn('#1c1610', '#3e3224'), hide=('coat', 'beard'), rough=0.08, back=0.55, below=0.65, marks=[belly('#f6eee0', 0.72), flank('#5e4224', 0.66, 0.06), rump('#f4ecdc', 0.94),
        # Pale and dark stripes down its face.
        head('#efe4d0', lambda t: t.side in ('right', 'left') and 0.15 < t.t < 0.4), head('#6a4c2c', lambda t: t.side in ('right', 'left') and 0.4 < t.t < 0.6 and (1 - t.s if t.side == 'right' else t.s) < 0.55)]),

    # Wild cattle.
    'bison': dict(features=[eyes('#0a0605', 0.18, 0.44), nostrils('#050404')], horn=horn('#2a241e', '#6a5e50', False), muzzle='#16110e', coat=cape, udder='#2e1e12', back=0.85, below=0.7, rough=0.18, marks=[
        head('#2a1a10'), socks('#180f09', 0.15)], young=dict(marks=[], back=0.95, below=1.0, rough=0.16, muzzle='#3a2a20', horn='#5e3e26')),
    'muskox': dict(muzzle='#4a4036', horn=horn('#2a241c', '#a89a80', False), udder='#1c1611', rough=0.3, marks=[
        fringe(0.12), mark(lambda p, t: p.outer(t) and t.face == 'top' and abs(t.back - 0.45 + 0.1 * wavy(p, t)) < 0.11 and abs(t.p[0]) < 4.5 + 2 * wavy(p, t, 1.6), '#6e604a'),
        mark(lambda p, t: t.zone == 'leg' and t.down > 0.45 and t.p[1] < 22.4, '#b0a288'),
        # The boss of its horns.
        mark(lambda p, t: t.zone == 'head' and t.side == 'top' and t.t > 0.2, '#9a8c72'), mark(lambda p, t: t.zone == 'head' and t.side == 'front' and t.t < 0.2, '#b0a288')]),
    'yak': dict(features=[eyes('#4a3426', 0.18, 0.44), nostrils('#0a0808')], muzzle='#8a8076', horn=horn('#16120f', '#4a4238', False), udder='#181412', rough=0.26, marks=[fringe(0.14), head('#14100e')]),
    'water_buffalo': dict(features=[eyes('#0a0a0c', 0.18, 0.44, '#4c4c54'), nostrils('#0a0808')], muzzle='#3a3a40', horn=horn('#222226', '#4e4e56', False), udder='#38383e', rough=0.14, back=0.4, below=0.5, marks=[
        mark(lambda p, t: t.zone == 'leg' and t.down > 0.55 and t.p[1] < 22.4, '#6e6e74'), mark(lambda p, t: t.zone == 'body' and t.face == 'front' and 0.5 < t.down < 0.62, '#707076')]),
    'forest_buffalo': dict(muzzle='#241a18', horn=horn('#14100e', '#2e2620', False), udder='#4a2814', rough=0.16, back=0.45, below=0.65, marks=[socks('#1e120c', 0.35), head('#4a2412', lambda t: t.side == 'front')],
        young=dict(horn='#6a3a1e')),

    # Fowl.
    'wild_turkey': dict(rough=0.2, leg=shank('#8a5a4a'), beak_colour='#b8a080', wattle_colour='#a82820', head='#6a8296', marks=[
        mark(lambda p, t: t.zone == 'head' and t.down > 0.5, '#9a3a32'), bars('#c8baa0', ('wing',), 2.0, 2, 0.4), flecks('#7a5a2c', ('body',), 0.18),
        mark(lambda p, t: t.zone == 'body' and t.face == 'back', '#9a6a3a')], young=chick_look('#4a3420', '#c0a070')),
    'ptarmigan': dict(rough=0.08, back=0.85, below=0.95, leg=shank('#e4e0d8'), beak_colour='#5a564e', wattle_colour='#e8e6e0', marks=[
        mark(lambda p, t: t.zone == 'body' and t.face == 'back' and t.t > 0.5, '#1c1a18'), mark(lambda p, t: t.zone == 'head' and t.side in ('right', 'left') and t.t < 0.17, '#b8302a'),
        flecks('#b4a890', ('body',), 0.05)], young=chick_look('#6a5238', '#d8c08a', '#c8b898')),
    'capercaillie': dict(rough=0.14, leg=shank('#5a5248'), beak_colour='#d8d0b4', wattle_colour='#1c1c20', fan=fan('#16161a', '#16161a'), wing='#4a3424', marks=[
        mark(lambda p, t: t.zone == 'body' and t.face == 'front', '#1e4238'), mark(lambda p, t: t.zone == 'head' and t.side in ('right', 'left') and t.t < 0.17, '#b8281e'),
        flecks('#8a8880', ('fan',), 0.14), mark(lambda p, t: t.zone == 'wing' and t.s < 0.2 and t.t < 0.4, '#e0dccf'), flecks('#6a5038', ('wing',), 0.2)], young=chick_look('#4a3826', '#b89460')),
    'pheasant': dict(rough=0.14, back=0.5, below=0.65, leg=shank('#8a7a6a'), beak_colour='#c8bc9a', wattle_colour='#b02820', head='#16352c', marks=[
        mark(lambda p, t: t.zone == 'head' and t.side in ('right', 'left') and t.t < 0.5 and (1 - t.s if t.side == 'right' else t.s) < 0.7, '#b02820'),
        mark(lambda p, t: t.zone == 'head' and t.down > 0.82, '#ece6d8'), spots('#1a1410', 2.0, 0.6, ('body',), 0.2), bars('#d8b070', ('wing',), 2.4, 2, 0.4),
        mark(lambda p, t: t.zone == 'body' and t.face == 'back', '#b88a50')], young=chick_look('#5a3c20', '#d0ac70')),
    'grouse': dict(rough=0.14, leg=shank('#b0a488'), beak_colour='#3a342c', wattle_colour='#5a4028', marks=[
        bars('#3a2616', ('body', 'wing'), 2.0, 2, 0.4), flecks('#d8ccb4', ('body', 'wing'), 0.1), mark(lambda p, t: t.zone == 'head' and t.side in ('right', 'left') and t.t < 0.17, '#b03828')],
        young=chick_look('#4a3420', '#c0a068')),
    'guineafowl': dict(rough=0.06, leg=shank('#4a4846'), beak_colour='#b8a068', wattle_colour='#2e6ea8', head='#b4c6cc', fan=fan('#2a3036', '#3a424a'), marks=[
        flecks('#dfe5ea', ('body', 'wing', 'fan'), 0.2), mark(lambda p, t: t.zone == 'head' and t.side == 'top', '#8a6a44'), mark(lambda p, t: t.zone == 'head' and t.down > 0.7, '#2a3e58')],
        young=chick_look('#5a4028', '#c8a878')),
    'quail': dict(rough=0.14, leg=shank('#b89a78'), beak_colour='#4a4238', wattle_colour='#3a2c20', marks=[
        mark(lambda p, t: t.zone == 'head' and t.side in ('right', 'left') and t.t < 0.2, '#e8dcc2'), head('#4a3422', lambda t: t.side == 'top'),
        bars('#e0d2b4', ('wing',), 3.0, 1, 0.3), mark(lambda p, t: t.zone == 'body' and t.face == 'top' and abs(abs(t.p[0]) - 1.5) < 0.55, '#e4d8bc'),
        mark(lambda p, t: t.zone == 'body' and t.face == 'front', '#b08458'), flecks('#2e2216', ('body', 'wing'), 0.12)], young=chick_look('#4a3220', '#d4b27a')),
    'partridge': dict(rough=0.1, leg=shank('#b8402c'), beak_colour='#c0392b', wattle_colour='#e8e2d6', marks=[
        head('#8a7a6a', lambda t: t.side == 'top'), mark(lambda p, t: t.zone == 'head' and t.side == 'front', '#ece6da'), mark(lambda p, t: t.zone == 'head' and t.side in ('right', 'left') and t.t > 0.45, '#ece6da'),
        mark(lambda p, t: t.zone == 'head' and t.down > 0.82, '#1c1814'), bars('#7a3420', ('wing',), 2.0, 2, 0.34), bars('#f0e8d8', ('wing',), 2.0, 2, 0.14),
        mark(lambda p, t: t.zone == 'body' and t.face == 'bottom', '#c08a54')], young=chick_look('#6a4c30', '#d8bc8c', '#c08068')),
    'sandgrouse': dict(rough=0.1, back=0.5, below=0.6, leg=shank('#d8c8a4'), beak_colour='#8a8470', wattle_colour='#c08a40', marks=[
        mark(lambda p, t: t.zone == 'head' and t.down > 0.6, '#c08a40'), mark(lambda p, t: t.zone == 'body' and t.face in ('left', 'right', 'front') and abs(t.down - 0.7) < 0.1, '#2a2018'),
        flecks('#5a4428', ('body', 'wing'), 0.18), mark(lambda p, t: t.zone == 'body' and t.face == 'bottom', '#33261a')], young=chick_look('#8a6a40', '#e2cc9c')),
    'wild_duck': dict(rough=0.16, leg=shank('#c8742a'), beak_colour='#c88a34', wattle_colour='#6a543c', marks=[
        flecks('#2a1e14', ('body', 'wing'), 0.22), mark(lambda p, t: t.zone == 'head' and t.side in ('right', 'left') and 0.14 < t.t < 0.36, '#33261a'), head('#3a2a1c', lambda t: t.side == 'top'),
        # The blue on its wing.
        mark(lambda p, t: t.zone == 'wing' and t.side in ('right', 'left') and t.t > 0.6 and abs(t.s - 0.5) < 0.25, '#2e4c9a'),
        mark(lambda p, t: t.zone == 'wing' and t.side in ('right', 'left') and t.t > 0.6 and 0.25 <= abs(t.s - 0.5) < 0.4, '#e8e4da')], young=chick_look('#4a3a22', '#d8b850', '#8a6a34')),
}


def paint(animal, bodies, young):
    """An animal's coat: its body, or its young's, and the texture for it. None for both if its
    young have no body of their own (before Minecraft 1.21.5: they wear their parents' coat)."""
    name = animal['base'] + ('/' + animal['model'] if animal.get('model') else '')
    if 'hump' in (animal.get('show') or []) and not young:
        name = 'cow/humped'
    body = bodies.get(name + '_baby' if young else name)
    return (body, Painter(animal, body, young).paint()) if body else (None, None)


# ---- Pictures of the painted animals, to look them over without the game.

def picture(body, texture, size=220, turn=35.0, tilt=18.0):
    """The animal as it stands, seen from in front of its left side and a little above."""
    a, b = math.radians(turn), math.radians(tilt)
    px = texture.load()

    def seen(p):
        x, y, z = p
        x, z = x * math.cos(a) - z * math.sin(a), x * math.sin(a) + z * math.cos(a)
        y, z = y * math.cos(b) - z * math.sin(b), y * math.sin(b) + z * math.cos(b)
        return x, y, z

    drawn = []
    for x, y, quad, n in body.quads:
        c = px[x, y]
        if c[3] < 26:
            continue
        pts = [seen(q) for q in quad]
        # The game's light: brightest from above, the ends darker than the sides.
        light = 0.62 + 0.38 * max(0.0, -n[1]) + 0.12 * abs(n[0]) - 0.1 * max(0.0, n[1])
        drawn.append((sum(q[2] for q in pts) / 4, pts, tuple(round(v * min(light, 1.0)) for v in c[:3])))
    # (Where two faces meet, the one nearer the eye is drawn last.)
    drawn.sort(key=lambda d: -d[0])
    xs = [q[0] for d in drawn for q in d[1]]
    ys = [q[1] for d in drawn for q in d[1]]
    k = (size - 16) / max(max(xs) - min(xs), max(ys) - min(ys))
    ox, oy = size / 2 - k * (max(xs) + min(xs)) / 2, size / 2 - k * (max(ys) + min(ys)) / 2
    im = Image.new('RGB', (size, size), (126, 142, 118))
    draw = ImageDraw.Draw(im)
    for _, pts, c in drawn:
        draw.polygon([(ox + k * q[0], oy + k * q[1]) for q in pts], fill=c)
    return im


def sheet(animals, bodies, columns=6, size=220):
    """Every animal and its young, labelled."""
    cells = []
    for a in animals:
        for young in (False, True):
            body, texture = paint(a, bodies, young)
            if not body:
                continue
            im = picture(body, texture, size)
            ImageDraw.Draw(im).text((6, 4), a['id'] + (' (young)' if young else ''), fill=(255, 255, 255))
            cells.append(im)
    rows = -(-len(cells) // columns)
    out = Image.new('RGB', (columns * size, rows * size))
    for i, im in enumerate(cells):
        out.paste(im, (i % columns * size, i // columns * size))
    return out
