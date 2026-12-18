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

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import weapons  # noqa: E402  (newer weapon icons: every bow, and the sets in weapons.NEW_ART)
import held3d  # noqa: E402  (3D held models for melee weapons)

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
    # tier 3: grand = its own, richer shapes (icons, weapons and worn detail)
    "kingsward": dict(head="crown", base="#a9b4c6", trim="#e8b93c", blade="#dfe9f5", grip="#7a1f2b", gem="#d8303c", pattern="tabard", grand=True),
    "duskwoven": dict(head="circlet", base="#232339", trim="#8fa8ff", blade="#8e9be0", grip="#16162a", gem="#c9d4ff", pattern="weave", grand=True),
    "starfall": dict(head="circlet", base="#24406e", trim="#ffe9a0", blade="#dfe3ee", grip="#24406e", gem="#9fe8ff", pattern="stars", grand=True),
    "dawnwall": dict(head="winged", base="#d9cfb6", trim="#f0a830", blade="#f0e6c8", grip="#6a3b1e", gem="#ffcf5a", pattern="sun", grand=True),
    "emberveil": dict(head="circlet", base="#5a1620", trim="#ff9a3c", blade="#2d1a18", grip="#2d1a18", gem="#ff6a2a", pattern="embers", grand=True),
}

# The 10-tier ladder (tools/gear/make_tiers.py) adds 7 tiers per class. Each tier has one palette that every class
# shares, mixed with a little of the class's own tier 1 colour; the class keeps its head shape and grip.
TIER_PALETTES = {
    "steel": dict(base="#b4bcc6", trim="#4f5a6a", blade="#e3e9f0", gem="#6f8fb0"),
    "lichbound": dict(base="#5f7a78", trim="#7affd0", blade="#cfe8e0", gem="#b8fff0", pattern="weave"),
    "silverthorn": dict(base="#e4e9ee", trim="#3f8f2a", blade="#f4f8fb", gem="#7fe04a", pattern="leaf"),
    "deepsteel": dict(base="#3a4150", trim="#5ab0ff", blade="#9fb4cc", gem="#6fd0ff", pattern="plates", grand=True),
    "ghastglass": dict(base="#4a1a22", trim="#ff4f5a", blade="#f0c8c8", gem="#ff8a8a", pattern="embers", grand=True),
    "frostforged": dict(base="#9fcfe8", trim="#f4fbff", blade="#e8f8ff", gem="#6ff0ff", pattern="stars", grand=True),
    "crown": dict(base="#e2bd52", trim="#8a1c2c", blade="#fff3c8", gem="#ffffff", pattern="sun", grand=True),
}
TIER_CLASSES = {  # class: (tier 1 set, head for tiers 2-5, head for the grand tiers 7-10)
    "warrior": ("levy", "helm", "crown"), "assassin": ("alley", "hood", "circlet"), "archer": ("fletcher", "hood", "circlet"),
    "mage": ("hedge", "hood", "circlet"), "bastion": ("gatekeeper", "great", "winged"),
}


def _mix(a, b, t):
    a, b = a.lstrip("#"), b.lstrip("#")
    return "#" + "".join("%02x" % round(int(a[i:i + 2], 16) * (1 - t) + int(b[i:i + 2], 16) * t) for i in (0, 2, 4))


for _tier, _pal in TIER_PALETTES.items():
    for _cls, (_t1, _head, _grand_head) in TIER_CLASSES.items():
        _own = LOOKS[_t1]
        _look = dict(_pal)
        _look["head"] = _grand_head if _pal.get("grand") else _head
        _look["base"] = _mix(_pal["base"], _own["base"], 0.25)
        _look["grip"] = _own["grip"]
        if _cls == "archer":  # bows are wood: tint the tier colour into the class's wood
            _look["blade"] = _mix(_own["blade"], _pal["trim"], 0.35)
        LOOKS[_tier + "_" + _cls] = _look

# Left half of each 16x16 icon; the right half is its mirror.
# o outline, b base, h highlight, d dark, t trim, x deep shadow, g gem
HALF = {
    "helm": (3, ["....oooo", "...ohhbt", "..ohhbbt", "..ohbbbt", "..obbbbt", "..tttttt", "..obdoot",
                 "..obdo.o", "..obdo..", "..oddo..", "...oo..."]),
    "horned": (2, [".t......", ".tt.oooo", ".ttohhbb", "..thhbbb", "..ohbbbb", "..obbbbb", "..tttttt", "..obdoot",
                   "..obdo.t", "..obdo..", "..oddo..", "...oo..."]),
    "crown": (2, ["..t....t", "..tt..tt", "..tttttt", "..ohhbbt", "..ohbbbt", "..obbbbt", "..tttttt", "..obdoot",
                  "..obdo.t", "..obdo..", "..oddo..", "...oo..."]),
    "great": (2, ["...ooooo", "..ohhhbt", "..ohbbbt", "..obbbbt", "..oxxxxt", "..obbbbt", "..obxbxt",
                  "..obbbbt", "..obxbxt", "..oddddt", "...ooooo"]),
    "hood": (2, ["......oo", "....oohh", "...ohhbb", "..ohbbbb", "..ohbbtt", "..obbtxx", "..obbtxx",
                 "..obbtxx", "..obbbtx", "..obbbbt", "..otbbbb", "..oootbb", ".....ooo"]),
    "circlet": (1, ["......oo", ".....ohh", "....ohhb", "..oohhbb", "..ohbbtg", "..obbttt", "..obttxx", "..obtxxx",
                    "..obtxxx", "..obbtxx", "..otbbtx", "..ottbbt", "...ootbb", ".....ooo"]),
    "winged": (1, ["t.......", "tt.....t", "ttoooott", "ottohhbt", "otohbbbt", ".oobbbbg", "..oxxxxt", "..obbbbt",
                   "..obxbxt", "..obbbbt", "..obxbxt", "..oddddt", "...ooooo"]),
    "grand_plate": (2, ["ooooo...", "otttto..", "ohhhbtoo", "ohbbbttt", "odbbbbht", "otttobhg", ".ooodbbt", "...obbbt",
                        "...otttt", "...obhbt", "..obbddt", "..oooooo"]),
    "grand_robe": (1, ["..ooo...", ".otttoo.", "ohhbbttt", "ohbbbbtg", "obbdbbbt", "obbdobbt", "ottoobbt", ".oo.obbt",
                       "...otttt", "...obbbt", "..ohbbbt", "..obbbdt", "..ottttt", "..oooooo"]),
    "grand_leggings": (2, ["...ooooo", "..ottttg", "..ohbbht", "..ohbbbd", "..obbbdo", "..otttdo", "..ohgtdo", "..otttdo",
                           "..obbdo.", "..obbdo.", "..odddo.", "...ooo.."]),
    "grand_boots": (4, ["..oooo..", ".otttto.", "..ogtto.", "..ohbdo.", "..ohbdo.", ".otttdo.", ".ohbbdo.", "ohbbbdo.",
                        "ottttto.", "ooooooo."]),
    "chestplate": (2, [".oooo...", "ohhbo...", "ohbbtooo", "obbbbttt", "obdbbbbt", "oooobbbt", "...obbbt",
                       "...obbbt", "...otttt", "...obbbb", "...obbdd", "....oooo"]),
    "leggings": (2, ["...ooooo", "..ottttt", "..ohbbbb", "..ohbbbd", "..obbbdo", "..obbdo.", "..obbdo.",
                     "..otbdo.", "..obbdo.", "..obbdo.", "..odddo.", "...ooo.."]),
    "boots": (5, ["..oooo..", "..ottto.", "..ohbdo.", "..ohbdo.", "..obbdo.", ".ohbbdo.", "ohbbbdo.",
                  "odddddo.", "ooooooo."]),
}


def palette(look):
    b = hexc(look["base"])
    return {"o": shade(b, 0.3), "b": b, "h": shade(b, 1.3), "d": shade(b, 0.7), "t": hexc(look["trim"]), "x": (18, 16, 22, 255),
            "g": hexc(look["gem"])}


def new(w=16, h=16):
    return Image.new("RGBA", (w, h), (0, 0, 0, 0))


def jitter(img, rnd, amount=0.05):
    for y in range(img.height):
        for x in range(img.width):
            c = img.getpixel((x, y))
            if c[3]:
                img.putpixel((x, y), shade(c, 1 + rnd.uniform(-amount, amount)))


def armor_icon(look, slot, rnd):
    shape = look["head"] if slot == "helmet" else slot
    if look.get("grand") and slot != "helmet":
        shape = "grand_" + (slot if slot != "chestplate" else "robe" if look["head"] == "circlet" else "plate")
    top, rows = HALF[shape]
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


def grand_weapon(img, look, kind):
    """Tier 3 weapon shapes; bottom left is the hand, top right the business end."""
    blade, grip, trim, gem = (hexc(look[k]) for k in ("blade", "grip", "trim", "gem"))
    hi, lo = shade(blade, 1.2), shade(blade, 0.7)
    if kind == "longsword":
        dots(img, [(6 + i, 9 - i) for i in range(9)], blade)
        dots(img, [(6 + i, 8 - i) for i in range(8)], hi)
        dots(img, [(7 + i, 9 - i) for i in range(8)], lo)
        dots(img, [(6, 9), (8, 7), (10, 5)], gem)
        dots(img, [(2, 7), (3, 7), (4, 8), (5, 9), (6, 10), (7, 11), (8, 12), (8, 13), (5, 10)], trim)
        dots(img, [(4, 11), (3, 12)], grip)
        dots(img, [(2, 13), (1, 13), (2, 14)], trim)
        dots(img, [(5, 10)], gem)
    elif kind == "dagger":
        dots(img, [(7 + i, 8 - i) for i in range(7)], hi)
        dots(img, [(8 + i, 8 - i) for i in range(5)], lo)
        dots(img, [(4, 7), (5, 7), (6, 8), (7, 9), (8, 10), (8, 11)], trim)
        dots(img, [(6, 9)], gem)
        dots(img, [(5, 10), (4, 11), (3, 12)], grip)
        dots(img, [(2, 13), (1, 13), (2, 14)], trim)
    elif kind == "hammer":
        dots(img, [(1 + i, 14 - i) for i in range(9)], grip)
        dots(img, [(2 + i, 14 - i) for i in range(7)], shade(grip, 0.75))
        dots(img, [(1, 14), (4, 11), (5, 11)], trim)
        for y in range(1, 13):
            for x in range(4, 15):
                along, across = x - y, x + y        # along the handle, along the head
                if 1 <= along <= 6 and 9 <= across <= 21:
                    edge = across in (9, 10, 20, 21)
                    dots(img, [(x, y)], trim if edge else hi if along >= 5 else lo if along <= 2 else blade)
        dots(img, [(9, 6), (9, 5), (10, 6), (10, 5)], gem)
    elif kind == "staff":
        dots(img, [(1 + i, 14 - i) for i in range(9)], grip)
        dots(img, [(2 + i, 14 - i) for i in range(8)], shade(grip, 0.75))
        dots(img, [(1, 14), (4, 11), (5, 11)], trim)
        dots(img, [(8, 7), (7, 6), (7, 5), (7, 4), (8, 3), (9, 2), (9, 8), (10, 8), (11, 8), (12, 7), (13, 6)], trim)
        dots(img, [(10, 5), (11, 5), (10, 4), (11, 4), (12, 4), (11, 3), (12, 3), (12, 5), (13, 3), (12, 2), (13, 2)], gem)
        dots(img, [(11, 4), (12, 3)], shade(gem, 1.5))


def weapon_icon(look, kind, rnd):
    img = new()
    if look.get("grand"):
        grand_weapon(img, look, kind)
        jitter(img, rnd)
        outline(img)
        return img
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
            cloth = style in ("hood", "circlet")
            return "t" if mid and not cloth else "b" if cloth else "h"
        if style == "winged" and face in ("right", "left") and (x + y in (6, 7) or (y == 2 and x > 3)):
            return "t"
        if style in ("great", "winged"):
            if style == "winged" and face == "front" and y == 1 and mid:
                return "g"
            if face == "front":
                if y == 3 and x not in (0, 7):
                    return "x"
                if mid:
                    return "t"
                if y in (5, 6) and x in (1, 2, 5, 6):
                    return "x" if (x + y) % 2 else "b"
            return "t" if y == 7 else "h" if y == 0 else "b"
        if style == "crown" and y == 0:
            return "t"
        if style in ("helm", "horned", "crown"):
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
                return "g" if mid and style == "circlet" else "t"
            if x in (0, 7):
                return "t"
            return None
        if style == "circlet" and y == 1:
            return "t"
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
    if pattern == "tabard":
        return ("t" if x in (2, 5) else "h" if x in (3, 4) else "d" if y % 3 == 2 else "b") if face == "front" else None
    if pattern == "weave":
        return "t" if x % 4 == y % 4 == 1 else "h" if (x + y) % 4 == 0 or (x - y) % 4 == 0 else "b"
    if pattern == "stars":
        return "t" if (x * 3 + y * 5) % 13 == 0 else "h" if (x * 3 + y * 5) % 13 in (3, 10) else "b"
    if pattern == "sun":
        if face != "front":
            return None
        r = abs(x - 3.5) + abs(y - 4)
        return "t" if r < 2 or (r > 2.5 and (x in (3, 4) or y == 4)) else "b"
    if pattern == "embers":
        return "t" if y > 3 and (x * 5 + y * 3) % 11 < (y - 2) // 2 else "d" if (x + y) % 5 == 0 else "b"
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
            return "d" if style in ("hood", "circlet") or face in ("front", "back") else None
        if face == "front":
            if style in ("hood", "circlet"):
                return "t" if x == y // 2 + 1 else "d" if x in (3, 4) else "b"
            if x in (3, 4):
                return "t" if y > 1 else "h"
            return "h" if y in (1, 2) else "d" if y in (5, 8) else "b"
        return "d" if (x + y) % 5 == 0 else "b"
    return fn


def arm(style, grand=False):
    def fn(face, x, y, w):
        if face == "bottom":
            return None
        if grand:  # layered shoulder guard, then a sleeve with a cuff
            if face == "top":
                return "t" if x in (0, 3) else "h"
            return {0: "h", 1: "g" if face in ("right", "left") and x in (1, 2) else "b", 2: "t", 3: "b", 4: "t", 8: "t", 9: "b"}.get(
                y, "d" if y < 8 else None)
        if face == "top":
            return "h"
        if style in ("hood", "circlet"):
            return "t" if y == 5 else "b" if y < 5 else None
        return "t" if y == 3 else "h" if y == 0 else "b" if y < 3 else ("d" if 4 <= y < 6 else None)
    return fn


def grand_boot(face, x, y, w):
    if face in ("top", "bottom"):
        return "d" if face == "bottom" else None
    if y < 6:
        return None
    return "g" if y == 8 and face == "front" and x in (1, 2) else "t" if y in (6, 10) else "d" if y == 11 else "b"


def grand_leg(face, x, y, w):
    if face in ("top", "bottom") or y > 9:
        return None
    if face == "front" and x in (1, 2) and 3 <= y <= 5:
        return "g" if y == 4 else "t"
    return "t" if x == 0 and face != "front" else "d" if y in (3, 6, 9) else "b"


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
    grand = look.get("grand")
    one.box(40, 16, 4, 12, 4, arm(style, grand))
    one.box(0, 16, 4, 12, 4, grand_boot if grand else boot)
    two = Layer(look, set_id + "2")
    two.box(16, 16, 8, 12, 4, waist)
    two.box(0, 16, 4, 12, 4, grand_leg if grand else leg)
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
            frames = [weapons.paint_bow(set_id, look, p) for p in range(4)]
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
            img = weapons.paint(set_id, kind, look) if set_id in weapons.NEW_ART or "_" in set_id else weapon_icon(look, kind, random.Random(item))
            save(img, "item", item + ".png")
            held3d.write(ASSETS, item, set_id, kind, look)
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
