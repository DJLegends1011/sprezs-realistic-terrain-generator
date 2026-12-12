"""A save's level.dat (gzipped NBT), read and written back as it was but for what is changed:
enough for bench.py to take SRTG's data pack out of a copied save (`copy --without-srtg`), so the
far view can open it alone."""

import gzip
import struct

END, BYTE, SHORT, INT, LONG, FLOAT, DOUBLE, BYTES, STRING, LIST, COMPOUND, INTS, LONGS = range(13)


class _Reader:
    def __init__(self, data):
        self.data, self.at = data, 0

    def take(self, n):
        v = self.data[self.at:self.at + n]
        self.at += n
        return v

    def num(self, fmt):
        return struct.unpack(">" + fmt, self.take(struct.calcsize(fmt)))[0]

    def text(self):
        return self.take(self.num("H")).decode("utf-8", "surrogatepass")


_NUMS = {BYTE: "b", SHORT: "h", INT: "i", LONG: "q", FLOAT: "f", DOUBLE: "d"}


def _read(r, t):
    if t in _NUMS:
        return r.num(_NUMS[t])
    if t == BYTES:
        return r.take(r.num("i"))
    if t == STRING:
        return r.text()
    if t == LIST:
        et, n = r.num("b"), r.num("i")
        return [et, [_read(r, et) for _ in range(n)]]
    if t == COMPOUND:
        out = []
        while (et := r.num("b")) != END:
            name = r.text()
            out.append([name, et, _read(r, et)])
        return out
    if t in (INTS, LONGS):
        n, f = r.num("i"), "i" if t == INTS else "q"
        return list(struct.unpack(f">{n}{f}", r.take(struct.calcsize(f) * n)))
    raise ValueError(f"tag {t}")


def _text(v):
    b = v.encode("utf-8", "surrogatepass")
    return struct.pack(">H", len(b)) + b


def _write(t, v):
    if t in _NUMS:
        return struct.pack(">" + _NUMS[t], v)
    if t == BYTES:
        return struct.pack(">i", len(v)) + v
    if t == STRING:
        return _text(v)
    if t == LIST:
        return struct.pack(">bi", v[0], len(v[1])) + b"".join(_write(v[0], x) for x in v[1])
    if t == COMPOUND:
        return b"".join(struct.pack(">b", et) + _text(name) + _write(et, x) for name, et, x in v) + b"\0"
    if t in (INTS, LONGS):
        return struct.pack(f">i{len(v)}{'i' if t == INTS else 'q'}", len(v), *v)
    raise ValueError(f"tag {t}")


def _child(compound, name):
    return next(e for e in compound if e[0] == name)


def drop_data_pack(path, prefix):
    """Moves the data packs whose names start with prefix from the enabled to the disabled; returns those moved."""
    r = _Reader(gzip.decompress(open(path, "rb").read()))
    root_type, root_name = r.num("b"), r.text()
    root = _read(r, root_type)
    packs = _child(_child(root, "Data")[2], "DataPacks")[2]
    enabled, disabled = _child(packs, "Enabled"), _child(packs, "Disabled")
    gone = [p for p in enabled[2][1] if p.startswith(prefix)]
    enabled[2][1] = [p for p in enabled[2][1] if p not in gone]
    disabled[2] = [STRING, disabled[2][1] + gone]
    open(path, "wb").write(gzip.compress(struct.pack(">b", root_type) + _text(root_name) + _write(root_type, root)))
    return gone


def allow_commands(path):
    """Turns on commands (cheats) in a save, as Open to LAN's "Allow Commands" would: for the dev tests."""
    r = _Reader(gzip.decompress(open(path, "rb").read()))
    root_type, root_name = r.num("b"), r.text()
    root = _read(r, root_type)
    data = _child(root, "Data")[2]
    entry = next((e for e in data if e[0] == "allowCommands"), None)
    if entry is None:
        data.append(["allowCommands", BYTE, 1])
    else:
        entry[2] = 1
    open(path, "wb").write(gzip.compress(struct.pack(">b", root_type) + _text(root_name) + _write(root_type, root)))
