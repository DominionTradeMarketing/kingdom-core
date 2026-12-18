"""Extra parts drawn on top of the kingdom slimes (shale shards, bog lily pad + cattail, sand cactus, gloom horns).

The part list here must match client/SlimeDecor.java (Java model coords: y points DOWN, the slime's top is y=16).
Each part: (texU, texV, pivot xyz, box (x, y, z, w, h, d) relative to the pivot, rotation xyz in radians, inflate).
Writes textures/entity/enemy/<slime>_decor.png (32x32).
"""
from PIL import Image

from make_enemies import faces, out
import paint as P  # noqa: E402

PARTS = {
    "shale_slime": [
        (0, 0, (-2, 16, -1), (-1, -6, -1, 2, 6, 2), (0, 0, 0.2), 0),
        (8, 0, (2, 16, 0), (-1, -4, -1, 2, 4, 2), (0.15, 0, -0.25), 0),
        (16, 0, (0, 16, 2), (0, -3, -1, 1, 3, 1), (-0.2, 0, 0), 0),
    ],
    "bog_slime": [
        (0, 0, (0, 15.9, 0), (-3, 0, -4, 5, 0, 5), (0, 0.3, 0), 0),
        (0, 8, (2, 16, 1), (0, -8, 0, 1, 8, 1), (0.1, 0, -0.08), 0),
        (4, 8, (2, 16, 1), (0, -10, 0, 1, 3, 1), (0.1, 0, -0.08), 0.3),
    ],
    "sand_slime": [
        (0, 0, (0, 16, 0), (-1, -6, -1, 2, 6, 2), (0, 0, 0.05), 0),
        (8, 0, (0, 16, 0), (1, -4, 0, 2, 1, 1), (0, 0, 0.05), 0),
        (16, 0, (0, 16, 0), (2, -6, 0, 1, 2, 1), (0, 0, 0.05), 0),
    ],
    "gloom_slime": [
        (0, 0, (-3, 16, -2), (0, -3, 0, 1, 3, 1), (0, 0, -0.35), 0),
        (4, 0, (2, 16, -2), (0, -3, 0, 1, 3, 1), (0, 0, 0.35), 0),
    ],
    # Mother Gloam: a crown of rotten antler-branches, a drowned skull half sunk in her brow, moss hanging over the
    # front, a lily pad, and two sickly glowing eyes (also in GLOW, drawn again full-bright).
    "mother_gloam": [
        (0, 0, (0, 16, 1), (-1, -7, -1, 2, 7, 2), (0.1, 0, 0.08), 0),
        (8, 0, (-2, 16, 1), (0, -6, 0, 1, 6, 1), (0.15, 0, -0.6), 0),
        (12, 0, (2, 16, 1), (-1, -6, 0, 1, 6, 1), (0.15, 0, 0.6), 0),
        (16, 0, (-1, 11, 1), (-1, -3, 0, 1, 3, 1), (0, 0, -0.9), 0),
        (0, 10, (-2, 16.5, -3), (-1.5, -2, -1.5, 3, 3, 3), (0.25, 0.45, 0), 0),
        (0, 18, (0, 16, -4.05), (-4, 0, 0, 8, 4, 0), (0, 0, 0), 0),
        (14, 18, (2, 15.9, 1), (-2, 0, -2, 4, 0, 4), (0, 0.4, 0), 0),
        (24, 0, (0, 0, 0), (-3.25, 18, -4.1, 2, 2, 0), (0, 0, 0), 0),
        (28, 0, (0, 0, 0), (1.25, 18, -4.1, 2, 2, 0), (0, 0, 0), 0),
    ],
}

# parts drawn again full-bright (RenderType.eyes) from <slime>_decor_glow.png: indices into PARTS[name]
GLOW = {"mother_gloam": [7, 8]}

# paint per part, same order as PARTS
PAINT = {
    "shale_slime": [P.mat("6a6c78", "plates", cell=2, cell_h=3), P.mat("5a5c68", "plates", cell=2, cell_h=2),
                    P.mat("7a7c88")],
    "bog_slime": [P.detail(P.mat("4a8a2a"), ("top", 2, 2, "f0c0d8"), ("top", 2, 1, "f8e0ec"), ("top", 4, 0, "2e5a1a")),
                  P.mat("5a7a2a", "fur"), P.mat("6a4220", "fur")],
    "sand_slime": [P.detail(P.mat("4a8a3a", "fur"), ("top", 0, 0, "f070a0"), ("top", 1, 1, "f8a0c0")),
                   P.mat("4a8a3a"), P.mat("4a8a3a")],
    "gloom_slime": [P.detail(P.mat("2a1838"), ("north", 0, 0, "e090ff"), ("top", 0, 0, "e090ff")),
                    P.detail(P.mat("2a1838"), ("north", 0, 0, "e090ff"), ("top", 0, 0, "e090ff"))],
    "mother_gloam": [P.mat("3e2c1a", "strands"), P.mat("4a3420", "strands"), P.mat("4a3420", "strands"),
                     P.mat("3e2c1a"),
                     P.detail(P.mat("cfc6aa"), ("north", 0, 1, "140e0a"), ("north", 2, 1, "140e0a"),
                              ("north", 1, 2, "3a3020"), ("north", 0, 0, "e8e0c8"), ("north", 2, 0, "e8e0c8")),
                     P.mat("3e5a24", "strands"), P.detail(P.mat("3e7a24"), ("top", 1, 1, "f0c0d8"), ("top", 2, 1, "f8e0ec")),
                     P.detail(P.mat("c8f040", rim=False), ("north", 1, 0, "f4ffb0")),
                     P.detail(P.mat("c8f040", rim=False), ("north", 0, 0, "f4ffb0"))],
}


class _Img:
    def __init__(self):
        self.img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))


def make_all():
    done = {}
    for name, parts in PARTS.items():
        g = _Img()
        for (u, v, _p, box, _r, _i), paint in zip(parts, PAINT[name]):
            w, h, d = int(box[3]), int(box[4]), int(box[5])
            paint(g, faces(u, v, w, h, d))
        g.img.save(out("textures", "entity", "enemy", name + "_decor.png"))
        if name in GLOW:
            glow = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
            for i in GLOW[name]:
                u, v, _p, box, _r, _i = parts[i]
                for fx, fy, w, h in faces(u, v, int(box[3]), int(box[4]), int(box[5])).values():
                    for y in range(fy, fy + h):
                        for x in range(fx, fx + w):
                            glow.putpixel((x, y), g.img.getpixel((x, y)))
            glow.save(out("textures", "entity", "enemy", name + "_decor_glow.png"))
        done[name] = g.img
    return done


if __name__ == "__main__":
    make_all()
