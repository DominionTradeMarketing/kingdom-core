"""Tiny NBT writer for structure templates (gzipped, big endian)."""
import gzip
import struct


class Int(int):
    pass


class Byte(int):
    pass


def _head(out, t, name):
    out.append(t)
    nb = name.encode()
    out.extend(struct.pack(">H", len(nb)))
    out.extend(nb)


def _str(out, v):
    b = v.encode()
    out.extend(struct.pack(">H", len(b)))
    out.extend(b)


def _tag_type(v):
    if isinstance(v, Byte) or isinstance(v, bool):
        return 1
    if isinstance(v, int):
        return 3
    if isinstance(v, float):
        return 6
    if isinstance(v, str):
        return 8
    if isinstance(v, list):
        return 9
    if isinstance(v, dict):
        return 10
    raise TypeError(type(v))


def _payload(out, v):
    t = _tag_type(v)
    if t == 1:
        out.append(int(v) & 0xFF)
    elif t == 3:
        out.extend(struct.pack(">i", int(v)))
    elif t == 6:
        out.extend(struct.pack(">d", v))
    elif t == 8:
        _str(out, v)
    elif t == 9:
        et = _tag_type(v[0]) if v else 10
        out.append(et)
        out.extend(struct.pack(">i", len(v)))
        for e in v:
            _payload(out, e)
    else:
        for k, e in v.items():
            _head(out, _tag_type(e), k)
            _payload(out, e)
        out.append(0)


def write(path, root):
    out = bytearray()
    _head(out, 10, "")
    _payload(out, root)
    with open(path, "wb") as raw, gzip.GzipFile(fileobj=raw, mode="wb", mtime=0) as f:
        f.write(bytes(out))
