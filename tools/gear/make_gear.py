"""Paints class gear: item icons, worn armor layers, and the item model files.

Run: python3 tools/gear/make_gear.py [preview.png]   (needs Pillow)
Reads data/kingdom_core/kingdom_gear/*.json and writes
  textures/item/<item>.png                      icons (16x16; bows also get _pulling_0..2)
  textures/models/armor/<set>_layer_1.png, _2   worn armor (64x32)
  models/item/<item>.json
To add a set: add its data file, then a look in LOOKS.
"""
import json
import os
import random
import sys

from PIL import Image

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "src", "main", "resources"))
if os.name == "nt":
    ROOT = "\\\\?\\" + ROOT  # allow long paths on Windows
ASSETS = os.path.join(ROOT, "assets", "kingdom_core")
GEAR = os.path.join(ROOT, "data", "kingdom_core", "kingdom_gear")
SLOTS = ("helmet", "chestplate", "leggings", "boots")


def hexc(h):
    h = h.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), 255)


def shade(c, f):
    return tuple(max(0, min(255, int(v * f))) for v in c[:3]) + (c[3],)


# head: helm (open face), great (full face), hood. blade = weapon's main colour, gem = staff tip / pommel.
LOOKS = {
    "levy": dict(head="helm", base="#9aa0a8", trim="#9c2f2a", blade="#c9d0d8", grip="#5a3a22", gem="#9c2f2a"),
    "alley": dict(head="hood", base="#3d3a44", trim="#7a5fa0", blade="#aab2bc", grip="#2a2630", gem="#7a5fa0"),
    "fletcher": dict(head="hood", base="#5c6b35", trim="#b98a4a", blade="#8a5a30", grip="#4a3220", gem="#e8e0cc"),
    "gatekeeper": dict(head="great", base="#7d858c", trim="#c07840", blade="#8d959c", grip="#5a4028", gem="#c07840"),
    "hedge": dict(head="hood", base="#3f5a8c", trim="#d8c070", blade="#7a5632", grip="#5c3f24", gem="#5a9cf0"),
    # tier 2: pattern = chest pattern (fur, scales, leaf, plates); teeth = jagged blade; big = larger staff tip
    "trollhewn": dict(head="horned", base="#6c7462", trim="#e0d6b8", blade="#d9d2bb", grip="#4a3522", gem="#5f8a3a", pattern="fur", teeth=True),
    "mirefang": dict(head="hood", base="#2f4028", trim="#9ccf4a", blade="#dfe6c0", grip="#2b2a1e", gem="#9ccf4a", pattern="scales", teeth=True),
    "greenwood": dict(head="hood", base="#2f6b45", trim="#e3c766", blade="#b07c44", grip="#2f6b45", gem="#f3efdc", pattern="leaf"),
    "shaleguard": dict(head="great", base="#5d6168", trim="#b9c2c9", blade="#6d727a", grip="#3d3a3a", gem="#b9c2c9", pattern="plates"),
    "gloomspun": dict(head="hood", base="#2a2036", trim="#b65cf0", blade="#3a2c3c", grip="#3a2c3c", gem="#c86cff", pattern="scales", big=True),
}

# Left half of each 16x16 icon; the right half is its mirror.
# o outline, b base, h highlight, d dark, t trim, x deep shadow
HALF = {
    "helm": (3, ["....oooo", "...ohhbt", "..ohhbbt", "..ohbbbt", "..obbbbt", "..tttttt", "..obdoot",
                 "..obdo.o", "..obdo..", "..oddo..", "...oo..."]),
    "horned": (2, [".t......", ".tt.oooo", ".ttohhbb", "..thhbbb", "..ohbbbb", "..obbbbb", "..tttttt", "..obdoot",
                   "..obdo.t", "..obdo..", "..oddo..", "...oo..."]),
    "great": (2, ["...ooooo", "..ohhhbt", "..ohbbbt", "..obbbbt", "..oxxxxt", "..obbbbt", "..obxbxt",
                  "..obbbbt", "..obxbxt", "..oddddt", "...ooooo"]),
    "hood": (2, ["......oo", "....oohh", "...ohhbb", "..ohbbbb", "..ohbbtt", "..obbtxx", "..obbtxx",
                 "..obbtxx", "..obbbtx", "..obbbbt", "..otbbbb", "..oootbb", ".....ooo"]),
    "chestplate": (2, [".oooo...", "ohhbo...", "ohbbtooo", "obbbbttt", "obdbbbbt", "oooobbbt", "...obbbt",
                       "...obbbt", "...otttt", "...obbbb", "...obbdd", "....oooo"]),
    "leggings": (2, ["...ooooo", "..ottttt", "..ohbbbb", "..ohbbbd", "..obbbdo", "..obbdo.", "..obbdo.",
                     "..otbdo.", "..obbdo.", "..obbdo.", "..odddo.", "...ooo.."]),
    "boots": (5, ["..oooo..", "..ottto.", "..ohbdo.", "..ohbdo.", "..obbdo.", ".ohbbdo.", "ohbbbdo.",
                  "odddddo.", "ooooooo."]),
}


def palette(look):
    b = hexc(look["base"])
    return {"o": shade(b, 0.3), "b": b, "h": shade(b, 1.3), "d": shade(b, 0.7), "t": hexc(look["trim"]), "x": (18, 16, 22, 255)}


def new(w=16, h=16):
    return Image.new("RGBA", (w, h), (0, 0, 0, 0))


def jitter(img, rnd, amount=0.05):
    for y in range(img.height):
        for x in range(img.width):
            c = img.getpixel((x, y))
            if c[3]:
                img.putpixel((x, y), shade(c, 1 + rnd.uniform(-amount, amount)))


def armor_icon(look, slot, rnd):
    top, rows = HALF[look["head"] if slot == "helmet" else slot]
    pal, img = palette(look), new()
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".":
                img.putpixel((x, top + y), pal[ch])
                img.putpixel((15 - x, top + y), shade(pal[ch], 0.92))
    jitter(img, rnd)
    return img


def outline(img, c=(28, 22, 20, 255)):
    src = img.copy()
    for y in range(16):
        for x in range(16):
            if src.getpixel((x, y))[3] == 0 and any(
                    0 <= x + dx < 16 and 0 <= y + dy < 16 and src.getpixel((x + dx, y + dy))[3]
                    for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                img.putpixel((x, y), c)


def dots(img, points, c):
    for x, y in points:
        if 0 <= x < 16 and 0 <= y < 16:
            img.putpixel((x, y), c)


def weapon_icon(look, kind, rnd):
    img = new()
    blade, grip, trim, gem = (hexc(look[k]) for k in ("blade", "grip", "trim", "gem"))
    hi, lo = shade(blade, 1.25), shade(blade, 0.72)
    if kind in ("longsword", "dagger"):
        # the handle sits bottom left, the point top right
        start, length = ((5, 10), 9) if kind == "longsword" else ((6, 9), 6)
        sx, sy = start
        for i in range(length):
            dots(img, [(sx + i, sy - i)], blade)
            if i < length - 1:
                dots(img, [(sx + i, sy - i - 1)], hi)
                dots(img, [(sx + i + 1, sy - i)], lo)
        if look.get("teeth"):
            dots(img, [(sx + i, sy - i - 2) for i in range(1, length - 2, 2)], hi)
        reach = 2 if kind == "longsword" else 1
        dots(img, [(sx - 1 + d, sy + 1 + d) for d in range(-reach, reach + 1)], trim)
        dots(img, [(sx - 2, sy + 2), (sx - 3, sy + 3)], grip)
        dots(img, [(sx - 4, sy + 4)], gem)
    elif kind == "hammer":
        dots(img, [(2 + i, 13 - i) for i in range(8)], grip)
        dots(img, [(3 + i, 13 - i) for i in range(6)], shade(grip, 0.75))
        for a in range(-3, 4):      # along the head, across the handle
            for b in range(0, 4):   # along the handle
                x, y = 9 + (a + b) // 2 + (a + b) % 2, 6 + (a - b) // 2
                dots(img, [(x, y)], trim if abs(a) == 3 else hi if b == 3 else lo if b == 0 else blade)
    elif kind == "staff":
        dots(img, [(2 + i, 13 - i) for i in range(9)], grip)
        dots(img, [(3 + i, 13 - i) for i in range(8)], shade(grip, 0.75))
        dots(img, [(9, 4), (10, 3), (12, 6), (11, 6), (13, 5)], trim)
        dots(img, [(11, 3), (12, 3), (11, 4), (12, 4), (13, 4), (12, 5)], gem)
        if look.get("big"):
            dots(img, [(10, 4), (12, 2), (13, 3), (13, 2)], gem)
            dots(img, [(12, 2), (9, 3), (11, 7)], trim)
        dots(img, [(11, 3), (12, 3)], shade(gem, 1.35))
    jitter(img, rnd)
    outline(img)
    return img


def bow_icon(look, pull, rnd):
    """pull 0 = at rest, 1 to 3 = drawing."""
    img = new()
    wood, grip, trim, string = hexc(look["blade"]), hexc(look["grip"]), hexc(look["trim"]), hexc(look["gem"])
    limb = [(3, 2), (4, 2), (5, 2), (6, 3), (7, 3), (8, 4), (9, 5), (10, 6), (11, 7), (12, 8), (12, 9), (13, 10), (13, 11), (13, 12)]
    dots(img, [(x - 1, y + 1) for x, y in limb[3:11]], shade(wood, 0.75))
    dots(img, limb, wood)
    dots(img, [(9, 5), (10, 6), (8, 6), (9, 7)], grip)
    dots(img, [(3, 2), (4, 2), (13, 11), (13, 12)], trim)
    jitter(img, rnd)
    outline(img)
    nock = (8 - 2 * pull, 7 + 2 * pull)
    for (x0, y0) in ((3, 3), (12, 12)):
        steps = max(abs(nock[0] - x0), abs(nock[1] - y0), 1)
        dots(img, [(round(x0 + (nock[0] - x0) * i / steps), round(y0 + (nock[1] - y0) * i / steps)) for i in range(steps + 1)], string)
    if pull:
        shaft = (150, 110, 70, 255)
        tip = (14 - pull, 1 + pull)
        n = tip[0] - nock[0]
        dots(img, [(nock[0] + i, nock[1] - i) for i in range(n + 1)], shaft)
        dots(img, [tip, (tip[0] - 1, tip[1]), (tip[0], tip[1] + 1)], (200, 205, 212, 255))
    return img


# ------------------------------------------------------------------ worn armor
class Layer:
    def __init__(self, look, seed):
        self.img, self.pal, self.rnd = new(64, 32), palette(look), random.Random(seed)

    def put(self, x, y, ch, f=1.0):
        self.img.putpixel((x, y), shade(self.pal[ch], f * (1 + self.rnd.uniform(-0.06, 0.06))))

    def box(self, u, v, w, h, d, fn):
        """fn(face, x, y, face_width) gives a palette letter, or None for a hole. y counts down the side."""
        faces = {"right": (u, v + d, d, h), "front": (u + d, v + d, w, h), "left": (u + d + w, v + d, d, h),
                 "back": (u + 2 * d + w, v + d, w, h), "top": (u + d, v, w, d), "bottom": (u + d + w, v, w, d)}
        light = {"front": 1.0, "right": 0.9, "left": 0.9, "back": 0.85, "top": 1.1, "bottom": 0.7}
        for face, (x0, y0, fw, fh) in faces.items():
            for y in range(fh):
                for x in range(fw):
                    ch = fn(face, x, y, fw)
                    if ch:
                        self.put(x0 + x, y0 + y, ch, light[face])


def head(style):
    def fn(face, x, y, w):
        mid = x in (3, 4)
        if face == "bottom":
            return None
        if face == "top":
            return "t" if mid and style != "hood" else "h" if style != "hood" else "b"
        if style == "great":
            if face == "front":
                if y == 3 and x not in (0, 7):
                    return "x"
                if mid:
                    return "t"
                if y in (5, 6) and x in (1, 2, 5, 6):
                    return "x" if (x + y) % 2 else "b"
            return "t" if y == 7 else "h" if y == 0 else "b"
        if style in ("helm", "horned"):
            if face == "front":
                if y <= 1:
                    return "t" if mid else "b"
                if y == 2:
                    return "t"
                if mid and y <= 4:
                    return "t"
                return "b" if x in (0, 7) and y <= 6 else None
            return "t" if y == 2 else "b" if y <= 6 else None
        # hood: frames the face, covers the rest
        if face == "front":
            if y == 0:
                return "b"
            if y == 1:
                return "t"
            if x in (0, 7):
                return "t"
            return None
        return "d" if y == 7 or (face == "back" and x in (0, 7)) else "b"
    return fn


def patterned(pattern, face, x, y):
    """Extra chest detail for higher tiers, or None to fall back to the plain look."""
    if y > 8 or face in ("top", "bottom"):
        return None
    if pattern == "fur":
        return "t" if y == 0 or (y == 1 and x % 2 == 0) else "d" if (x * 3 + y * 5) % 7 == 0 else None
    if pattern == "scales":
        return "h" if (x + (y // 2) * 2) % 4 == 0 and y % 2 == 0 else "d" if y % 2 else "b"
    if pattern == "leaf":
        return "t" if face == "front" and abs(x - 3.5) + 0.5 == 8 - y else "h" if (x + y) % 4 == 0 else "b"
    if pattern == "plates":
        return "x" if y in (3, 6) else "t" if y in (1, 4, 7) and x in (1, 6) else "h" if y in (0, 4, 7) else "b"
    return None


def body(style, pattern=None):
    def fn(face, x, y, w):
        extra = patterned(pattern, face, x, y)
        if extra:
            return extra
        if face in ("top", "bottom"):
            return "b"
        if y == 9:
            return "t"
        if y > 9:
            return "d" if style == "hood" or face in ("front", "back") else None
        if face == "front":
            if style == "hood":
                return "t" if x == y // 2 + 1 else "d" if x in (3, 4) else "b"
            if x in (3, 4):
                return "t" if y > 1 else "h"
            return "h" if y in (1, 2) else "d" if y in (5, 8) else "b"
        return "d" if (x + y) % 5 == 0 else "b"
    return fn


def arm(style):
    def fn(face, x, y, w):
        if face == "bottom":
            return None
        if face == "top":
            return "h"
        if style == "hood":
            return "t" if y == 5 else "b" if y < 5 else None
        return "t" if y == 3 else "h" if y == 0 else "b" if y < 3 else ("d" if 4 <= y < 6 else None)
    return fn


def boot(face, x, y, w):
    if face == "top":
        return None
    if face == "bottom":
        return "d"
    return None if y < 7 else "t" if y == 7 else "d" if y == 11 else "b"


def leg(face, x, y, w):
    if face in ("top", "bottom"):
        return None
    if y > 9:
        return None
    if face == "front" and y in (4, 5) and x in (1, 2):
        return "t"
    return "d" if y in (3, 6, 9) else "b"


def waist(face, x, y, w):
    if face in ("top", "bottom") or y < 7:
        return None
    return "t" if y == 8 else "b"


def worn(set_id, look):
    style = look["head"]
    one = Layer(look, set_id + "1")
    one.box(0, 0, 8, 8, 8, head(style))
    one.box(16, 16, 8, 12, 4, body(style, look.get("pattern")))
    one.box(40, 16, 4, 12, 4, arm(style))
    one.box(0, 16, 4, 12, 4, boot)
    two = Layer(look, set_id + "2")
    two.box(16, 16, 8, 12, 4, waist)
    two.box(0, 16, 4, 12, 4, leg)
    return one.img, two.img


# ------------------------------------------------------------------ output
def save(img, *parts):
    path = os.path.join(ASSETS, "textures", *parts)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path)


def model(item, parent, layer, overrides=None):
    data = {"parent": parent, "textures": {"layer0": "kingdom_core:item/" + layer}}
    if overrides:
        data["overrides"] = overrides
    with open(os.path.join(ASSETS, "models", "item", item + ".json"), "w", newline="\n") as f:
        json.dump(data, f, indent=2)
        f.write("\n")


def main():
    sheet = []
    for name in sorted(os.listdir(GEAR)):
        set_id = os.path.splitext(name)[0]
        with open(os.path.join(GEAR, name), encoding="utf-8") as f:
            weapon = json.load(f)["weapon"]
        look, icons = LOOKS[set_id], []
        for slot in SLOTS:
            item = set_id + "_" + slot
            img = armor_icon(look, slot, random.Random(item))
            save(img, "item", item + ".png")
            model(item, "minecraft:item/generated", item)
            icons.append(img)
        item, kind = weapon["id"], weapon["type"]
        if kind == "bow":
            frames = [bow_icon(look, p, random.Random(item)) for p in range(4)]
            save(frames[0], "item", item + ".png")
            overrides = []
            for i in range(3):
                name = "%s_pulling_%d" % (item, i)
                save(frames[i + 1], "item", name + ".png")
                model(name, "minecraft:item/bow", name)
                when = {"pulling": 1}
                if i:
                    when["pull"] = (0.65, 0.9)[i - 1]
                overrides.append({"predicate": when, "model": "kingdom_core:item/" + name})
            model(item, "minecraft:item/bow", item, overrides)
            icons += frames
        else:
            img = weapon_icon(look, kind, random.Random(item))
            save(img, "item", item + ".png")
            model(item, "minecraft:item/handheld", item)
            icons.append(img)
        layers = worn(set_id, look)
        for i, img in enumerate(layers):
            save(img, "models", "armor", "%s_layer_%d.png" % (set_id, i + 1))
        sheet.append((icons, layers))
    if len(sys.argv) > 1:
        out = Image.new("RGBA", (18 * 8 + 132, 36 * len(sheet)), (139, 139, 139, 255))
        for r, (icons, layers) in enumerate(sheet):
            for c, img in enumerate(icons):
                out.paste(img, (1 + c * 18, r * 36 + 9), img)
            for c, img in enumerate(layers):
                out.paste(img, (18 * 8 + c * 66, r * 36 + 2), img)
        out.resize((out.width * 5, out.height * 5), Image.NEAREST).save(sys.argv[1])
    print("wrote", len(sheet), "sets")


if __name__ == "__main__":
    main()
