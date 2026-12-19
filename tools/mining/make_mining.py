"""Makes everything the mining blocks and items need: textures, block and item models, blockstates, loot tables,
smelting recipes, tags, ore world generation and English names.

Usage: python3 tools/mining/make_mining.py [preview.png]   (needs Pillow)
Re-run after changing a gem or ore below; it overwrites only mining files (and merges the shared tag/lang files).
Ore textures are a transparent overlay drawn on top of the resource pack's own stone or deepslate
(models/block/ore_overlay.json), so ores match whatever texture pack the server sends.
Numbers here (vein size, veins per chunk, heights) are Draft, like the prices in kingdom_settings/mining.json.
"""
import json
import math
import os
import random
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(HERE, "..", "..", "src", "main", "resources")
ASSETS = os.path.join(RES, "assets", "kingdom_core")
DATA = os.path.join(RES, "data", "kingdom_core")
MOD = "kingdom_core"

# gem: (name, colour, highlight, shadow, biomes, veins per chunk, vein size, min Y, max Y)
GEMS = {
    "ruby": ("Ruby", 0xC8203A, 0xFF8A9A, 0x5A0816, ["#c:is_desert", "#c:is_badlands"], 7, 5, -48, 80),
    "sapphire": ("Sapphire", 0x2850C8, 0x8AB4FF, 0x0C1A5A, ["#c:is_snowy", "#c:is_icy"], 7, 5, -48, 96),
    "topaz": ("Topaz", 0xE89A18, 0xFFE07A, 0x6A3A06, ["#c:is_plains", "#c:is_savanna", "#c:is_forest"], 5, 5, -48, 80),
    "jade": ("Jade", 0x23A060, 0x9AF0BA, 0x0A4A26, ["#c:is_jungle", "#c:is_swamp"], 7, 5, -48, 80),
    "onyx": ("Onyx", 0x2E2A38, 0xB8A8E0, 0x0E0C14, ["#minecraft:is_overworld"], 4, 5, -64, 0),
    "moonstone": ("Moonstone", 0xB8C8E8, 0xFFFFFF, 0x5A6A8A, ["#c:is_mountain", "#minecraft:is_mountain"], 7, 5, -16, 160),
}
QUALITIES = [("rough", "Rough"), ("polished", "Polished"), ("flawless", "Flawless"), ("royal", "Royal")]
# metal: (name, colour, highlight, shadow, veins per chunk, vein size, min Y, max Y, stone too?)
METALS = {
    "silver": ("Silver", 0xC8CCD4, 0xFFFFFF, 0x6A6E78, 8, 8, -32, 64, True),
    "deepsteel": ("Deepsteel", 0x3A4A6A, 0x7ADCFF, 0x141A2A, 5, 6, -64, -8, False),
}


def rgb(h, a=255):
    return ((h >> 16) & 255, (h >> 8) & 255, h & 255, a)


def mix(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3)) + (255,)


def write_json(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        json.dump(obj, f, indent=2)
        f.write("\n")


# ---------------------------------------------------------------- pixel art

def shape_mask(kind, rnd):
    """Pixels covered by a gem of this quality, as a set of (x, y)."""
    pts = set()
    if kind == "rough":
        # a lumpy rock: overlapping blobs, jagged edge
        for cx, cy, r in ((7, 9, 3.6), (9.5, 8, 3.2), (6, 7, 2.6), (9, 10.5, 2.6)):
            for y in range(16):
                for x in range(16):
                    if math.hypot(x - cx, (y - cy) * 1.1) <= r + rnd.uniform(-0.45, 0.3):
                        pts.add((x, y))
    elif kind == "polished":
        # a smooth oval cabochon
        for y in range(16):
            for x in range(16):
                if ((x - 7.5) / 5.6) ** 2 + ((y - 8.5) / 4.6) ** 2 <= 1:
                    pts.add((x, y))
    elif kind == "flawless":
        # a cut brilliant: flat table on top, pointed bottom (side view)
        for y in range(3, 14):
            if y <= 6:
                half = 3 + (y - 3) * 1.4
            else:
                half = 7.2 - (y - 6) * 1.0
            for x in range(16):
                if abs(x - 7.5) <= half:
                    pts.add((x, y))
    else:
        # royal: a big octagon cut, edge to edge
        for y in range(1, 15):
            for x in range(1, 15):
                dx, dy = abs(x - 7.5), abs(y - 7.5)
                if dx + dy <= 9.6 and dx <= 6.5 and dy <= 6.5:
                    pts.add((x, y))
    return pts


def rough_image(colour, light, dark, seed):
    """A rough gem: crystal points growing out of a lump of grey rock."""
    rnd = random.Random(seed)
    base, hi, lo = rgb(colour), rgb(light), rgb(dark)
    rock, rock_hi, rock_lo = (118, 112, 108, 255), (160, 154, 148, 255), (66, 62, 60, 255)
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    # rock base
    rpts = set()
    for cx, cy, r in ((5.5, 12, 3.0), (10, 12.5, 3.0), (8, 11, 2.6)):
        for y in range(16):
            for x in range(16):
                if math.hypot(x - cx, (y - cy) * 1.3) <= r + rnd.uniform(-0.4, 0.2):
                    rpts.add((x, y))
    for (x, y) in rpts:
        edge = (x + 1, y) not in rpts or (x, y + 1) not in rpts
        t = (x + y - 10) / 14.0
        c = mix(rock_hi, rock_lo, min(1, max(0, t + rnd.uniform(-0.15, 0.15))))
        px[x, y] = mix(c, rock_lo, 0.6) if edge else c
    # three crystal points: (foot x, foot y, height, half width, lean)
    for fx, fy, h, w, lean in ((6, 11, 8, 1.6, -0.25), (9.5, 11, 10, 1.9, 0.12), (12, 12, 6, 1.3, 0.35)):
        for k in range(int(h)):
            y = int(fy - k)
            half = w if k < h - 2 else w * (h - k) / 2.0
            mid = fx + lean * k
            for x in range(int(math.floor(mid - half)), int(math.ceil(mid + half)) + 1):
                if 0 <= x < 16 and 0 <= y < 16 and abs(x - mid) <= half + 0.01:
                    left = x < mid
                    c = mix(base, hi if left else lo, 0.45)
                    if abs(x - mid) > half - 0.9:
                        c = mix(c, lo, 0.5)
                    px[x, y] = c
        tip_y = int(fy - h + 1)
        if 0 <= tip_y < 16:
            px[int(round(fx + lean * (h - 1))), tip_y] = mix(hi, (255, 255, 255, 255), 0.3)
    return im


def gem_image(colour, light, dark, kind, seed):
    if kind == "rough":
        return rough_image(colour, light, dark, seed)
    rnd = random.Random(seed)
    base, hi, lo = rgb(colour), rgb(light), rgb(dark)
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    pts = shape_mask(kind, rnd)
    for (x, y) in pts:
        # light from the top left
        edge = any((x + dx, y + dy) not in pts for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))
        t = ((x - 2) + (y - 2)) / 24.0
        if kind == "polished":
            c = mix(hi, lo, min(1, max(0, t)))
            c = mix(c, base, 0.35)
        elif kind == "flawless":
            # crown (top) facets fan out from the table, pavilion (bottom) facets point down
            if y <= 6:
                facet = int((x - 7.5) / 2.2 + 10) % 2 == 0
                c = mix(base, hi if facet else lo, 0.5 if y == 3 else 0.38)
            else:
                facet = (x < 7.5)
                c = mix(base, hi if facet else lo, 0.3 + 0.03 * (y - 7))
        else:
            dx, dy = x - 7.5, y - 7.5
            ring = abs(dx) + abs(dy)
            if ring <= 3.2:
                c = mix(base, hi, 0.45)          # table
            else:
                ang = math.atan2(dy, dx)
                facet = int((ang + math.pi) / (math.pi / 4)) % 2 == 0
                c = mix(base, hi if facet else lo, 0.4)
        if edge:
            c = mix(c, lo, 0.65)
        px[x, y] = c
    if kind == "polished":
        for x, y in ((5, 6), (6, 5), (5, 7), (7, 5)):
            px[x, y] = (255, 255, 255, 255)
    elif kind == "flawless":
        for x, y in ((5, 4), (6, 4), (4, 5)):
            px[x, y] = (255, 255, 255, 255)
    else:
        for x, y in ((6, 5), (5, 6), (6, 6)):
            px[x, y] = (255, 255, 255, 255)
        # gold setting at the four points and a sparkle
        gold, gold_d = (240, 200, 70, 255), (150, 100, 20, 255)
        for x, y in ((7, 1), (8, 1), (1, 7), (1, 8), (14, 7), (14, 8), (7, 14), (8, 14)):
            px[x, y] = gold if (x + y) % 2 else gold_d
        for x, y in ((13, 2), (12, 2), (13, 1), (14, 2), (13, 3)):
            px[x, y] = (255, 255, 230, 255) if (x, y) == (13, 2) else (255, 240, 160, 200)
    return im


# Every ore has its own SHAPE as well as its own colour (like vanilla's ores since 1.17), so two ores of a similar
# colour (silver, moonstone and diamond; ruby and redstone; sapphire and lapis; jade and emerald; topaz and gold)
# can still be told apart at a glance, also by a colour-blind player. 16 rows of 16:
# . nothing, B the ore's colour, H highlight, L half way to the highlight, D shadow or rim.
ORE_SHAPES = {
    # silver: white streaks running down to the right
    "silver": """
................
.HH.............
.DBHH....HH.....
..DBBH...DBHH...
...DDBH...DBBH..
.....DD....DDBH.
.............DD.
................
..HH......HH....
..DBHH....DBHH..
...DBBH....DBBH.
....DDBH....DDB.
......DD......D.
................
.......HH.......
.......DBH......""",
    # deepsteel: dark flat bars with a glowing blue top edge
    "deepsteel": """
................
.HHHHH..........
.BBBBD....HHHH..
.DDDDD....BBBD..
..........DDDD..
................
....HHHHHH......
....BBBBBD......
....DDDDDD......
...........HHHH.
.HHHH......BBBD.
.BBBD......DDDD.
.DDDD...........
......HHHHH.....
......BBBBD.....
......DDDDD.....""",
    # ruby: one big cut stone standing on its point, two chips
    "ruby": """
................
.......H........
......HLB.......
.....HLBBB......
....HLBBBBB.....
...HLBBBBBBD....
....BBBBBBD.....
.....BBBBD......
......BBD.......
.......D........
................
..H.........H...
.HBD.......HBD..
..D.........D...
................
................""",
    # sapphire: tall thin crystals
    "sapphire": """
................
...H............
..HBD.....H.....
..HBD....HBD....
..HBD....HBD....
..HBD....HBD....
..BBD....HBD....
...D.....BBD....
..........D.....
......H.......H.
.....HBD.....HBD
.....HBD.....HBD
.....HBD.....BBD
.....BBD......D.
......D.........
................""",
    # topaz: triangles
    "topaz": """
................
....H...........
...HBD..........
..HBBBD....H....
.HBBBBBD..HBD...
.DDDDDDD.HBBBD..
........HBBBBBD.
........DDDDDDD.
................
......H.........
.....HBD........
....HBBBD....H..
...HBBBBBD..HBD.
...DDDDDDD.HBBBD
...........DDDDD
................""",
    # jade: smooth round beads
    "jade": """
..........DBBD..
.........DBHLBD.
.........BHLBBB.
...BB....BLBBBB.
..BHLB...DBBBBD.
..BLBB....DBBD..
...BB...........
................
................
..DBBD..........
.DBHLBD....BB...
.BHLBBB...BHLB..
.BLBBBB...BLBB..
.DBBBBD....BB...
..DBBD..........
................""",
    # onyx: black cut stones in a pale violet frame (it lives in dark deepslate)
    "onyx": """
................
.......DDDDDD...
.......DBBBBD...
.DDDD..DBBHBD...
.DBBD..DBBBBD...
.DBHD..DDDDDD...
.DDDD...........
................
................
.........DDDDDD.
.........DBBBBD.
.DDDDD...DBBHBD.
.DBBBD...DBBBBD.
.DBHBD...DDDDDD.
.DBBBD..........
.DDDDD..........""",
    # moonstone: crescent moons
    "moonstone": """
................
...HHH..........
..HBBD..........
.HBD........HH..
.HBD.......HBD..
.HBD.......HBD..
..HBBD......BBD.
...BBBD.........
................
........HHH.....
.......HBBD.....
......HBD.......
..HH..HBD.......
.HBD..HBD.......
.HBD...HBBD.....
..BBD...BBBD....""",
}
# the colours of the ore BLOCK where they differ from the item's (colour, highlight, shadow or rim):
# onyx gets a pale violet frame, jade a milkier green than emerald, sapphire a brighter blue than lapis,
# ruby a pinker red than redstone, moonstone a bluer white than silver
ORE_COLOURS = {
    "onyx": (0x16121E, 0xD8CCFF, 0x9A8AC8),
    "jade": (0x58C890, 0xD8FFE8, 0x0E5A30),
    "sapphire": (0x3A6CF0, 0xB0D0FF, 0x0C1A5A),
    "ruby": (0xE0245A, 0xFFB0C8, 0x5A0816),
    "moonstone": (0xA8C0F8, 0xFFFFFF, 0x4A5C98),
    "silver": (0xD0D2D6, 0xFFFFFF, 0x5E6066),
}


def ore_rows(name):
    rows = ORE_SHAPES[name].strip().split("\n")
    assert len(rows) == 16 and all(len(r) == 16 for r in rows), f"{name}: the shape must be 16 rows of 16"
    return rows


def ore_overlay(name, colour, light, dark):
    """Transparent 16x16 with the ore's own shape (ORE_SHAPES), drawn over the pack's stone or deepslate."""
    colour, light, dark = ORE_COLOURS.get(name, (colour, light, dark))
    ink = {"B": rgb(colour), "H": rgb(light), "D": rgb(dark), "L": mix(rgb(colour), rgb(light), 0.5)}
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    for y, row in enumerate(ore_rows(name)):
        for x, ch in enumerate(row):
            if ch != ".":
                px[x, y] = ink[ch]
    return im


def check_ore_looks(overlays):
    """Fails when two ores could be mixed up: nearly the same pixels (more than 55% shared), or pixels AND colour both
    close. Also every ore needs enough pixels to be seen at all."""
    def mask(im):
        return {(x, y) for x in range(16) for y in range(16) if im.getpixel((x, y))[3]}

    def colour(im):
        pts = [im.getpixel(p)[:3] for p in mask(im)]
        return [sum(c[i] for c in pts) / len(pts) for i in range(3)]
    names = sorted(overlays)
    for n in names:
        if len(mask(overlays[n])) < 40:
            raise SystemExit(f"ore look: {n} has only {len(mask(overlays[n]))} pixels, too faint to notice")
    for i, a in enumerate(names):
        for b in names[i + 1:]:
            ma, mb = mask(overlays[a]), mask(overlays[b])
            same = len(ma & mb) / len(ma | mb)
            far = math.dist(colour(overlays[a]), colour(overlays[b]))
            if same > 0.55 or (same > 0.35 and far < 80):
                raise SystemExit(f"ore look: {a} and {b} look alike (shape {same:.0%} the same, colours {far:.0f} apart)")


def raw_image(colour, light, dark, seed):
    rnd = random.Random(seed)
    base, hi, lo = rgb(colour), rgb(light), rgb(dark)
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    pts = set()
    for cx, cy, r in ((6, 9, 3.4), (10, 8, 3.0), (8, 6, 2.6), (9, 11, 2.4), (4, 11, 1.8)):
        for y in range(16):
            for x in range(16):
                if math.hypot(x - cx, y - cy) <= r + rnd.uniform(-0.4, 0.2):
                    pts.add((x, y))
    for (x, y) in pts:
        edge = any((x + dx, y + dy) not in pts for dx, dy in ((1, 0), (0, 1)))
        t = ((x - 2) + (y - 3)) / 22.0
        c = mix(mix(hi, lo, min(1, max(0, t + rnd.uniform(-0.15, 0.15)))), base, 0.45)
        # rock bits
        if rnd.random() < 0.12:
            c = mix(c, (110, 100, 95, 255), 0.6)
        px[x, y] = mix(c, lo, 0.6) if edge else c
    return im


def ingot_image(colour, light, dark):
    base, hi, lo = rgb(colour), rgb(light), rgb(dark)
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    for y in range(4, 12):
        inset = max(0, 7 - y)
        for x in range(1 + inset, 15 - inset):
            if y <= 6:
                c = mix(base, hi, 0.45)
            elif y == 11:
                c = lo
            else:
                c = mix(base, lo, 0.3) if x >= 12 else base
            px[x, y] = c
    for x in range(4, 12):
        px[x, 4] = mix(base, hi, 0.8)
    px[5, 5] = hi
    px[6, 5] = hi
    return im


# ---------------------------------------------------------------- data

def geode_image():
    """A round grey rock, cracked open on the front to show a ring of purple and blue crystals."""
    rnd = random.Random(77)
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    rock_hi, rock, rock_lo = (172, 164, 156, 255), (128, 120, 114, 255), (70, 64, 62, 255)
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, (y - 8.5) * 1.08)
            if d <= 6.6 + rnd.uniform(-0.3, 0.2):
                t = min(1, max(0, (x + y - 6) / 18.0 + rnd.uniform(-0.1, 0.1)))
                c = mix(rock_hi, rock_lo, t)
                if d > 5.8:
                    c = mix(c, rock_lo, 0.6)
                px[x, y] = c
    # the open hollow: crystal ring, dark middle
    crystals = [(0x9A5AE0, 0xE0C0FF), (0x5A8AF0, 0xC0E0FF), (0xC060D0, 0xF8C8F8)]
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 8.5, y - 9.0)
            if d <= 3.6:
                if d <= 1.6:
                    px[x, y] = (40, 24, 60, 255)
                else:
                    base, hi = crystals[(x * 3 + y) % 3]
                    px[x, y] = mix(rgb(base), rgb(hi), 0.6 if (x + y) % 2 else 0.1)
    for x, y in ((6, 7), (11, 8), (8, 12)):
        px[x, y] = (255, 255, 255, 255)
    return im


def pickaxe_image():
    """A Deepsteel pickaxe head with a ruby set in it, on a dark wood handle (16x16, handle bottom-left)."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    wood, wood_d = rgb(0x6A4A2E), rgb(0x3A2616)
    for i in range(10):  # handle from (2,13) up to (11,4)
        x, y = 2 + i, 13 - i
        img.putpixel((x, y), wood)
        img.putpixel((x + 1, y), wood_d) if x + 1 < 16 else None
    head = [(4, 2), (5, 1), (6, 1), (7, 1), (8, 1), (9, 1), (10, 2), (11, 3), (12, 4), (13, 5), (14, 6), (14, 7), (14, 8), (14, 9),
            (5, 2), (6, 2), (7, 2), (8, 2), (9, 2), (10, 3), (11, 4), (12, 5), (13, 6), (13, 7), (13, 8), (13, 9), (3, 3), (14, 10)]
    steel, light, dark = rgb(0x4A5A72), rgb(0x7ADCFF), rgb(0x1A2232)
    for x, y in head:
        img.putpixel((x, y), steel)
    for x, y in ((5, 1), (6, 1), (7, 1), (14, 6), (14, 7)):
        img.putpixel((x, y), light)
    for x, y in ((3, 3), (14, 10), (9, 2), (13, 9)):
        img.putpixel((x, y), dark)
    for x, y, c in ((10, 4, 0xFF5A7A), (11, 5, 0xC8203A), (10, 5, 0x8A1020), (11, 4, 0xFFB0C0)):
        img.putpixel((x, y), rgb(c))
    return img


def ore_ids():
    out = []
    for g in GEMS:
        out.append((g + "_ore", g, False, "gem"))
        out.append(("deepslate_" + g + "_ore", g, True, "gem"))
    for m, spec in METALS.items():
        if spec[8]:
            out.append((m + "_ore", m, False, "metal"))
        out.append(("deepslate_" + m + "_ore" if spec[8] else m + "_ore", m, True, "metal"))
    return out


def silk_or(drop_item, ore_id):
    return {
        "type": "minecraft:block",
        "pools": [{
            "rolls": 1.0, "bonus_rolls": 0.0,
            "entries": [{
                "type": "minecraft:alternatives",
                "children": [
                    {"type": "minecraft:item", "name": f"{MOD}:{ore_id}",
                     "conditions": [{"condition": "minecraft:match_tool", "predicate": {
                         "predicates": {"minecraft:enchantments": [{"enchantments": "minecraft:silk_touch",
                                                                    "levels": {"min": 1}}]}}}]},
                    {"type": "minecraft:item", "name": drop_item,
                     "functions": [
                         {"function": "minecraft:apply_bonus", "enchantment": "minecraft:fortune",
                          "formula": "minecraft:ore_drops"},
                         {"function": "minecraft:explosion_decay"}]}]}]}],
        "random_sequence": f"{MOD}:blocks/{ore_id}",
    }


def cooking(kind, ingredient, result, xp, time):
    return {"type": f"minecraft:{kind}", "category": "misc", "cookingtime": time, "experience": xp,
            "ingredient": {"item": ingredient}, "result": {"id": result}, "group": result.split(":")[1]}


def merge_tag(path, values):
    have = {"replace": False, "values": []}
    if os.path.exists(path):
        with open(path) as f:
            have = json.load(f)
    for v in values:
        if v not in have["values"]:
            have["values"].append(v)
    write_json(path, have)


def main():
    tex_block = os.path.join(ASSETS, "textures", "block")
    tex_item = os.path.join(ASSETS, "textures", "item")
    os.makedirs(tex_block, exist_ok=True)
    os.makedirs(tex_item, exist_ok=True)
    lang = {}
    items_made = []
    preview = []

    # shared parent: the pack's stone/deepslate with our overlay on top (like vanilla grass block sides)
    faces = lambda tex: {d: {"texture": tex, "cullface": d} for d in ("down", "up", "north", "south", "west", "east")}
    write_json(os.path.join(ASSETS, "models", "block", "ore_overlay.json"), {
        "parent": "minecraft:block/block",
        "render_type": "minecraft:cutout",
        "textures": {"particle": "#base"},
        "elements": [
            {"from": [0, 0, 0], "to": [16, 16, 16], "faces": faces("#base")},
            {"from": [0, 0, 0], "to": [16, 16, 16], "faces": faces("#ore")},
        ],
    })

    overlays = {}
    for g, spec in GEMS.items():
        overlays[g] = ore_overlay(g, spec[1], spec[2], spec[3])
    for m, spec in METALS.items():
        overlays[m] = ore_overlay(m, spec[1], spec[2], spec[3])
    check_ore_looks(overlays)
    for name, im in overlays.items():
        im.save(os.path.join(tex_block, name + "_ore_overlay.png"))

    pickaxe, iron = [], []
    loot_dir = os.path.join(DATA, "loot_table", "blocks")
    for ore_id, what, deep, kind in ore_ids():
        base = "minecraft:block/deepslate" if deep else "minecraft:block/stone"
        write_json(os.path.join(ASSETS, "models", "block", ore_id + ".json"), {
            "parent": f"{MOD}:block/ore_overlay",
            "textures": {"base": base, "ore": f"{MOD}:block/{what}_ore_overlay"}})
        write_json(os.path.join(ASSETS, "blockstates", ore_id + ".json"), {"variants": {"": {"model": f"{MOD}:block/{ore_id}"}}})
        write_json(os.path.join(ASSETS, "models", "item", ore_id + ".json"), {"parent": f"{MOD}:block/{ore_id}"})
        drop = f"{MOD}:rough_{what}" if kind == "gem" else f"{MOD}:raw_{what}"
        write_json(os.path.join(loot_dir, ore_id + ".json"), silk_or(drop, ore_id))
        nice = GEMS[what][0] if kind == "gem" else METALS[what][0]
        lang[f"block.{MOD}.{ore_id}"] = ("Deepslate " if deep and ore_id.startswith("deepslate_") else "") + nice + " Ore"
        pickaxe.append(f"{MOD}:{ore_id}")
        iron.append(f"{MOD}:{ore_id}")
        items_made.append(f"{MOD}:{ore_id}")

    for i, (g, spec) in enumerate(GEMS.items()):
        row = []
        for j, (q, qn) in enumerate(QUALITIES):
            item = f"{q}_{g}"
            im = gem_image(spec[1], spec[2], spec[3], q, 1000 + i * 10 + j)
            im.save(os.path.join(tex_item, item + ".png"))
            write_json(os.path.join(ASSETS, "models", "item", item + ".json"),
                       {"parent": "minecraft:item/generated", "textures": {"layer0": f"{MOD}:item/{item}"}})
            lang[f"item.{MOD}.{item}"] = f"{qn} {spec[0]}"
            items_made.append(f"{MOD}:{item}")
            row.append(im)
        preview.append(row + [overlays[g], overlays[g]])

    recipes = os.path.join(DATA, "recipe")
    for i, (m, spec) in enumerate(METALS.items()):
        raw = raw_image(spec[1], spec[2], spec[3], 300 + i)
        ingot = ingot_image(spec[1], spec[2], spec[3])
        raw.save(os.path.join(tex_item, f"raw_{m}.png"))
        ingot.save(os.path.join(tex_item, f"{m}_ingot.png"))
        for item in (f"raw_{m}", f"{m}_ingot"):
            write_json(os.path.join(ASSETS, "models", "item", item + ".json"),
                       {"parent": "minecraft:item/generated", "textures": {"layer0": f"{MOD}:item/{item}"}})
            items_made.append(f"{MOD}:{item}")
        lang[f"item.{MOD}.raw_{m}"] = "Raw " + spec[0]
        lang[f"item.{MOD}.{m}_ingot"] = spec[0] + " Ingot"
        result = f"{MOD}:{m}_ingot"
        sources = [f"{MOD}:raw_{m}"] + [f"{MOD}:{o}" for o, w, _, _ in ore_ids() if w == m]
        for src in sources:
            short = src.split(":")[1]
            write_json(os.path.join(recipes, f"{m}_ingot_from_smelting_{short}.json"), cooking("smelting", src, result, 0.7, 200))
            write_json(os.path.join(recipes, f"{m}_ingot_from_blasting_{short}.json"), cooking("blasting", src, result, 0.7, 100))
        preview.append([raw, ingot, overlays[m], overlays[m]])

    geode = geode_image()
    geode.save(os.path.join(tex_item, "geode.png"))
    write_json(os.path.join(ASSETS, "models", "item", "geode.json"),
               {"parent": "minecraft:item/generated", "textures": {"layer0": f"{MOD}:item/geode"}})
    lang[f"item.{MOD}.geode"] = "Geode"
    items_made.append(f"{MOD}:geode")
    preview.append([geode])

    # tags
    gem_ores = [f"{MOD}:{o}" for o, w, _, k in ore_ids() if k == "gem"]
    merge_tag(os.path.join(DATA, "tags", "block", "gem_ores.json"), gem_ores)
    tags = os.path.join(RES, "data", "minecraft", "tags", "block")
    merge_tag(os.path.join(tags, "mineable", "pickaxe.json"), pickaxe)
    merge_tag(os.path.join(tags, "needs_iron_tool.json"), iron)
    pouch = [i for i in items_made if not i.endswith("_ore")]
    merge_tag(os.path.join(DATA, "tags", "item", "pouch.json"), pouch)
    c_ores = os.path.join(RES, "data", "c", "tags")
    merge_tag(os.path.join(c_ores, "block", "ores.json"), pickaxe)
    merge_tag(os.path.join(c_ores, "item", "ores.json"), pickaxe)

    # world generation: one vein feature per gem and metal, stone and deepslate kinds
    for what, spec, biomes, count, size, lo, hi, stone in (
            [(g, s, s[4], s[5], s[6], s[7], s[8], True) for g, s in GEMS.items()]
            + [(m, s, ["#minecraft:is_overworld"], s[4], s[5], s[6], s[7], s[8]) for m, s in METALS.items()]):
        targets = []
        deep_id = f"deepslate_{what}_ore" if stone else f"{what}_ore"
        if stone:
            targets.append({"target": {"predicate_type": "minecraft:tag_match", "tag": "minecraft:stone_ore_replaceables"},
                            "state": {"Name": f"{MOD}:{what}_ore"}})
        targets.append({"target": {"predicate_type": "minecraft:tag_match", "tag": "minecraft:deepslate_ore_replaceables"},
                        "state": {"Name": f"{MOD}:{deep_id}"}})
        write_json(os.path.join(DATA, "worldgen", "configured_feature", f"ore_{what}.json"), {
            "type": "minecraft:ore", "config": {"size": size, "discard_chance_on_air_exposure": 0.0, "targets": targets}})
        write_json(os.path.join(DATA, "worldgen", "placed_feature", f"ore_{what}.json"), {
            "feature": f"{MOD}:ore_{what}",
            "placement": [
                {"type": "minecraft:count", "count": count},
                {"type": "minecraft:in_square"},
                {"type": "minecraft:height_range", "height": {"type": "minecraft:trapezoid",
                                                              "min_inclusive": {"absolute": lo},
                                                              "max_inclusive": {"absolute": hi}}},
                {"type": "minecraft:biome"}]})
        holder = biomes[0] if len(biomes) == 1 else {"type": "neoforge:or", "values": biomes}
        write_json(os.path.join(DATA, "neoforge", "biome_modifier", f"mining_{what}.json"), {
            "type": "neoforge:add_features", "biomes": holder, "features": f"{MOD}:ore_{what}", "step": "underground_ores"})

    # Gemforged set (part 3): armor painted with the class gear painter, a gem-tipped pickaxe, and recipes
    sys.path.insert(0, os.path.join(HERE, "..", "gear"))
    import make_gear  # noqa: E402
    look = dict(head="great", base="#4a5a72", trim="#7adcff", blade="#c9d0d8", grip="#3a2a1e", gem="#ff5a7a", pattern="plates")
    row = []
    for slot in make_gear.SLOTS:
        item = "gemforged_" + slot
        img = make_gear.armor_icon(look, slot, random.Random(item))
        img.save(os.path.join(ASSETS, "textures", "item", item + ".png"))
        write_json(os.path.join(ASSETS, "models", "item", item + ".json"),
                   {"parent": "minecraft:item/generated", "textures": {"layer0": f"{MOD}:item/{item}"}})
        row.append(img)
        lang[f"item.{MOD}.{item}"] = "Gemforged " + slot.capitalize()
    armor_dir = os.path.join(ASSETS, "textures", "models", "armor")
    os.makedirs(armor_dir, exist_ok=True)
    for i, img in enumerate(make_gear.worn("gemforged", look)):
        img.save(os.path.join(armor_dir, "gemforged_layer_%d.png" % (i + 1)))
    pick = pickaxe_image()
    pick.save(os.path.join(ASSETS, "textures", "item", "gemforged_pickaxe.png"))
    write_json(os.path.join(ASSETS, "models", "item", "gemforged_pickaxe.json"),
               {"parent": "minecraft:item/handheld", "textures": {"layer0": f"{MOD}:item/gemforged_pickaxe"}})
    lang[f"item.{MOD}.gemforged_pickaxe"] = "Gemforged Pickaxe"
    row.append(pick)
    preview.append(row)
    polished = [f"{MOD}:polished_{g}" for g in GEMS]
    write_json(os.path.join(DATA, "tags", "item", "polished_gems.json"), {"values": polished})
    D = {"item": f"{MOD}:deepsteel_ingot"}
    G = {"tag": f"{MOD}:polished_gems"}
    S = {"item": "minecraft:stick"}
    for item, pattern, keys in (
            ("gemforged_helmet", ["DGD", "D D"], {"D": D, "G": G}),
            ("gemforged_chestplate", ["D D", "DGD", "DDD"], {"D": D, "G": G}),
            ("gemforged_leggings", ["DGD", "D D", "D D"], {"D": D, "G": G}),
            ("gemforged_boots", ["G  ", "D D", "D D"], {"D": D, "G": G}),
            ("gemforged_pickaxe", ["DGD", " S ", " S "], {"D": D, "G": G, "S": S})):
        write_json(os.path.join(DATA, "recipe", item + ".json"), {
            "type": "minecraft:crafting_shaped", "category": "equipment", "pattern": pattern, "key": keys,
            "result": {"id": f"{MOD}:{item}", "count": 1}})
    merge_tag(os.path.join(RES, "data", "minecraft", "tags", "item", "pickaxes.json"), [f"{MOD}:gemforged_pickaxe"])
    for slot, tag in (("helmet", "head_armor"), ("chestplate", "chest_armor"), ("leggings", "leg_armor"), ("boots", "foot_armor")):
        merge_tag(os.path.join(RES, "data", "minecraft", "tags", "item", tag + ".json"), [f"{MOD}:gemforged_{slot}"])

    # English names, merged into the shared lang file (sorted keys are not used there, so append)
    lang_path = os.path.join(ASSETS, "lang", "en_us.json")
    with open(lang_path) as f:
        have = json.load(f)
    for k, v in lang.items():
        have[k] = v
    with open(lang_path, "w") as f:
        json.dump(have, f, indent=2, ensure_ascii=False)
        f.write("\n")

    if len(sys.argv) > 1:
        scale = 8
        cols = max(len(r) for r in preview)
        sheet = Image.new("RGBA", (cols * 18 * scale, len(preview) * 18 * scale), (52, 52, 60, 255))
        stone = Image.new("RGBA", (16, 16), (125, 125, 125, 255))
        deep = Image.new("RGBA", (16, 16), (77, 77, 80, 255))
        for ry, row in enumerate(preview):
            for cx, im in enumerate(row):
                tile = im
                if cx >= len(row) - 2 and len(row) > 1:
                    tile = (stone if cx == len(row) - 2 else deep).copy()
                    tile.alpha_composite(im)
                sheet.alpha_composite(tile.resize((16 * scale, 16 * scale), Image.NEAREST), ((cx * 18 + 1) * scale, (ry * 18 + 1) * scale))
        sheet.save(sys.argv[1])
    print("mining: %d blocks, %d items" % (len(ore_ids()), len([i for i in items_made if not i.endswith('_ore')])))


if __name__ == "__main__":
    main()
