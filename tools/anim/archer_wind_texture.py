"""Deterministic seamless mask for scrolling Archer ribbons. No build-time dependencies."""
from math import sin, tau, exp
from pathlib import Path
from struct import pack
import zlib


def chunk(kind, data):
    return pack(">I", len(data)) + kind + data + pack(">I", zlib.crc32(kind + data))


def mask():
    rows = bytearray()
    for y in range(32):
        rows.append(0)
        for x in range(64):
            phase = x * tau / 64
            v = (y-15.5)/15.5
            filament = .42 + .09*sin(phase*2) + .035*sin(phase*5)
            a = .78*exp(-24*v*v) + .21*exp(-4*v*v)
            a += .23*exp(-240*(abs(v)-filament)**2)*(.5+.5*sin(phase*3+v))
            rows.extend((255, 255, 255, round(255*a*(1-v*v))))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", pack(">IIBBBBB", 64, 32, 8, 6, 0, 0, 0)) +
            chunk(b"IDAT", zlib.compress(rows, 9)) + chunk(b"IEND", b""))


if __name__ == "__main__":
    path = Path("src/main/resources/assets/kingdom_core/textures/effect/archer_wind.png")
    path.parent.mkdir(exist_ok=True)
    path.write_bytes(mask())
