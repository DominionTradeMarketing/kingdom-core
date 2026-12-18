"""Pictures for the ambient world particles (client/Ambience): fireflies, leaves, motes, mist and birds.

  python3 tools/ambience/particles.py

Writes src/main/resources/assets/kingdom_core/textures/particle/*.png and particles/*.json. Leaves, motes, mist and
birds are drawn light grey/white so the game can tint them (leaf colour of the tree, dust colour, bird shade).
"""
import json
import math
import os
import random

from PIL import Image

REPO = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
TEX = os.path.join(REPO, "src/main/resources/assets/kingdom_core/textures/particle")
DEF = os.path.join(REPO, "src/main/resources/assets/kingdom_core/particles")


def save(img, name):
    img.save(os.path.join(TEX, name + ".png"))


def firefly():
    # bright core, soft halo: reads as a glowing dot at any distance
    im = Image.new("RGBA", (8, 8), (0, 0, 0, 0))
    for y in range(8):
        for x in range(8):
            d = math.hypot(x - 3.5, y - 3.5)
            a = 255 if d < 1.0 else 200 if d < 1.8 else 90 if d < 2.8 else 25 if d < 3.6 else 0
            v = 255 if d < 1.8 else 235
            im.putpixel((x, y), (v, v, v, a))
    save(im, "firefly")


LEAVES = [
    # 8x8 masks: # = leaf, v = vein (darker), . = empty
    ["........",
     "....##..",
     "...###..",
     "..##v#..",
     "..#v##..",
     ".#v##...",
     ".v##....",
     "v......."],
    ["........",
     "...##...",
     "..####..",
     "..#v##..",
     "..#v##..",
     "..##v#..",
     "...##...",
     "....v..."],
    ["........",
     ".##.....",
     ".###....",
     "..#v#...",
     "...#v##.",
     "....###.",
     ".....#..",
     "........"],
]


def leaves():
    for i, mask in enumerate(LEAVES):
        im = Image.new("RGBA", (8, 8), (0, 0, 0, 0))
        for y, row in enumerate(mask):
            for x, c in enumerate(row):
                if c == "#":
                    # light from the top left
                    v = 238 - (x + y) * 4
                    im.putpixel((x, y), (v, v, v, 255))
                elif c == "v":
                    im.putpixel((x, y), (168, 168, 168, 255))
        save(im, "leaf_%d" % i)


def mote():
    im = Image.new("RGBA", (8, 8), (0, 0, 0, 0))
    for y in range(8):
        for x in range(8):
            d = math.hypot(x - 3.5, y - 3.5)
            a = 255 if d < 1.2 else 120 if d < 2.2 else 30 if d < 3.2 else 0
            im.putpixel((x, y), (255, 255, 255, a))
    save(im, "mote")


def mist():
    rnd = random.Random(7)
    for k in range(2):
        n = 32
        im = Image.new("RGBA", (n, n), (0, 0, 0, 0))
        # a few overlapping soft puffs make an uneven cloud
        puffs = [(rnd.uniform(11, 21), rnd.uniform(11, 21), rnd.uniform(6, 10)) for _ in range(5)]
        for y in range(n):
            for x in range(n):
                a = 0.0
                for cx, cy, r in puffs:
                    d = math.hypot(x - cx, y - cy) / r
                    a = max(a, max(0.0, 1 - d * d))
                edge = max(0.0, 1 - (math.hypot(x - 15.5, y - 15.5) / 16) ** 4)
                im.putpixel((x, y), (255, 255, 255, int(255 * a * edge)))
        save(im, "mist_%d" % k)


BIRDS = [
    # wings up
    ["................",
     "................",
     "..##........##..",
     "...##......##...",
     "....##....##....",
     ".....##..##.....",
     "......####......",
     ".......##.......",
     "................"],
    # wings down
    ["................",
     "................",
     "................",
     "................",
     "......####......",
     "....########....",
     "...##..##..##...",
     "..##........##..",
     "................"],
    # gliding
    ["................",
     "................",
     "................",
     "................",
     "...##########...",
     ".####..##..####.",
     ".......##.......",
     "................",
     "................"],
]


def birds():
    for i, mask in enumerate(BIRDS):
        im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
        for y, row in enumerate(mask):
            for x, c in enumerate(row):
                if c == "#":
                    im.putpixel((x, y + 4), (230, 230, 230, 255))
        save(im, "bird_%d" % i)


def defs():
    names = {
        "firefly": ["firefly"],
        "leaf": ["leaf_0", "leaf_1", "leaf_2"],
        "mote": ["mote"],
        "mist": ["mist_0", "mist_1"],
        "bird": ["bird_0", "bird_1", "bird_2"],
    }
    for k, v in names.items():
        with open(os.path.join(DEF, k + ".json"), "w") as f:
            json.dump({"textures": ["kingdom_core:" + t for t in v]}, f, indent=2)
            f.write("\n")


def main():
    os.makedirs(TEX, exist_ok=True)
    os.makedirs(DEF, exist_ok=True)
    firefly()
    leaves()
    mote()
    mist()
    birds()
    defs()


if __name__ == "__main__":
    main()
