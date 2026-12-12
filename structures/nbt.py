"""Minecraft's NBT, read and written: enough for the structure files a structure block saves
(gzipped, big-endian, a nameless root compound).

Read, a compound is a dict, a list a list, a string a str, and every number an int or float
that remembers its tag (`Num.tag`), so it is written back as it was read. To write a number as
anything but an int or a double, give it as `Byte(1)`, `Short(3)`, `Long(5)` or `Float(0.5)`.
"""
import gzip
import struct
import zlib

END, BYTE, SHORT, INT, LONG, FLOAT, DOUBLE, BYTES, STRING, LIST, COMPOUND, INTS, LONGS = range(13)
_FORMAT = {BYTE: 'b', SHORT: 'h', INT: 'i', LONG: 'q', FLOAT: 'f', DOUBLE: 'd'}
# Nesting deeper than this is refused: a structure file is a few levels deep.
_MAX_DEPTH = 64
# The most a file may hold unpacked, and the most values in it. A structure block's biggest box
# (48 blocks each way) saves a few MB with a value or two for each block; a file past these is
# one made to use up the memory of whoever reads it (a few hundred bytes can unpack to a GB).
MAX_BYTES = 16 * 1024 * 1024
MAX_VALUES = 4_000_000


class Int(int):
    """An integer that remembers its tag (BYTE, SHORT, INT or LONG)."""
    tag = INT

    def __new__(cls, value, tag=INT):
        v = super().__new__(cls, value)
        v.tag = tag
        return v


class Real(float):
    """A number with a fraction that remembers its tag (FLOAT or DOUBLE)."""
    tag = DOUBLE

    def __new__(cls, value, tag=DOUBLE):
        v = super().__new__(cls, value)
        v.tag = tag
        return v


def Byte(v):
    return Int(v, BYTE)


def Short(v):
    return Int(v, SHORT)


def Long(v):
    return Int(v, LONG)


def Float(v):
    return Real(v, FLOAT)


class _Reader:
    def __init__(self, data):
        self.data, self.at = data, 0
        self.values = 0

    def take(self, n):
        if n < 0 or self.at + n > len(self.data):
            raise ValueError('the file ends in the middle of a value')
        v = self.data[self.at:self.at + n]
        self.at += n
        return v

    def num(self, fmt):
        return struct.unpack('>' + fmt, self.take(struct.calcsize(fmt)))[0]

    def text(self):
        return self.take(self.num('H')).decode('utf-8', 'surrogatepass')

    def value(self, t, depth=0):
        if depth > _MAX_DEPTH:
            raise ValueError('nested too deep')
        self.values += 1
        if self.values > MAX_VALUES:
            raise ValueError(f'more than {MAX_VALUES} values')
        if t in (BYTE, SHORT, INT, LONG):
            return Int(self.num(_FORMAT[t]), t)
        if t in (FLOAT, DOUBLE):
            return Real(self.num(_FORMAT[t]), t)
        if t == STRING:
            return self.text()
        if t == BYTES:
            return list(struct.unpack(f'>{self.count(1)}b', self.take(self.last * 1)))
        if t == INTS:
            return [Int(v) for v in struct.unpack(f'>{self.count(4)}i', self.take(self.last * 4))]
        if t == LONGS:
            return [Long(v) for v in struct.unpack(f'>{self.count(8)}q', self.take(self.last * 8))]
        if t == LIST:
            inner = self.num('b')
            n = self.count(1)
            return [self.value(inner, depth + 1) for _ in range(n)]
        if t == COMPOUND:
            out = {}
            while True:
                tt = self.num('b')
                if tt == END:
                    return out
                name = self.text()
                out[name] = self.value(tt, depth + 1)
        raise ValueError(f'unknown tag {t}')

    def count(self, size):
        """A length, checked against what is left of the file (each item at least `size` bytes)."""
        n = self.num('i')
        if n < 0 or n * size > len(self.data) - self.at:
            raise ValueError('a length runs past the end of the file')
        self.last = n
        return n


def loads(data):
    """The root compound of NBT bytes, gzipped or not. Raises ValueError for anything that isn't
    NBT, or unpacks to more than MAX_BYTES or holds more than MAX_VALUES values."""
    if data[:2] == b'\x1f\x8b':
        d = zlib.decompressobj(16 + zlib.MAX_WBITS)
        try:
            out = d.decompress(data, MAX_BYTES + 1)
        except zlib.error as e:
            raise ValueError(f'not a gzipped file: {e}') from None
        if len(out) > MAX_BYTES:
            raise ValueError(f'unpacks to more than {MAX_BYTES // (1024 * 1024)} MB')
        data = out
    elif len(data) > MAX_BYTES:
        raise ValueError(f'more than {MAX_BYTES // (1024 * 1024)} MB')
    r = _Reader(data)
    if r.num('b') != COMPOUND:
        raise ValueError('not NBT: the root is not a compound')
    r.text()
    return r.value(COMPOUND)


def load(path):
    with open(path, 'rb') as f:
        return loads(f.read())


def _tag(v):
    if isinstance(v, bool):
        return BYTE
    if isinstance(v, Int) or isinstance(v, Real):
        return v.tag
    if isinstance(v, int):
        return INT
    if isinstance(v, float):
        return DOUBLE
    if isinstance(v, str):
        return STRING
    if isinstance(v, dict):
        return COMPOUND
    if isinstance(v, list):
        return LIST
    raise TypeError(f'no NBT tag for {type(v).__name__}')


def _write(out, t, v):
    if t in _FORMAT:
        out += struct.pack('>' + _FORMAT[t], v)
    elif t == STRING:
        b = v.encode('utf-8', 'surrogatepass')
        out += struct.pack('>H', len(b)) + b
    elif t == LIST:
        inner = _tag(v[0]) if v else END
        out += struct.pack('>bi', inner, len(v))
        for x in v:
            _write(out, inner, x)
    elif t == COMPOUND:
        for name, x in v.items():
            tt = _tag(x)
            out += struct.pack('>b', tt)
            _write(out, STRING, name)
            _write(out, tt, x)
        out += b'\x00'
    else:
        raise TypeError(f'cannot write tag {t}')


def dumps(root):
    """A compound as gzipped NBT, as the game writes a structure file."""
    out = bytearray(b'\x0a\x00\x00')
    _write(out, COMPOUND, root)
    return gzip.compress(bytes(out), 9, mtime=0)
