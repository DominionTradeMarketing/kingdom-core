"""Class armor (worn layers and 16x16 icons) drawn from the owner's concept sheet, art/concept/gear/class-gear-sets.png:

  Warrior   steel plate with blue trim and a blue crest
  Archer    brown leather hood and capelet over a green tunic, leather bracers and boots
  Mage      purple hooded robe with gold trim
  Assassin  black hood and mask, red straps and sash
  Bastion   white plate, a full helm with a T visor

The sheet shows one set per class; the tier shows in the accents: tier 2 adds Naga green gems and edging,
tier 3 Hydra fire gems and gold edging. Used by make_gear.py.
"""
import random

from PIL import Image

CLASS_OF = {
    "levy": "warrior", "trollhewn": "warrior", "kingsward": "warrior",
    "alley": "assassin", "mirefang": "assassin", "duskwoven": "assassin",
    "fletcher": "archer", "greenwood": "archer", "starfall": "archer",
    "gatekeeper": "bastion", "shaleguard": "bastion", "dawnwall": "bastion",
    "hedge": "mage", "gloomspun": "mage", "emberveil": "mage",
}
TIER_OF = {s: t for t, sets in {1: "levy alley fletcher gatekeeper hedge", 2: "trollhewn mirefang greenwood shaleguard gloomspun",
                                3: "kingsward duskwoven starfall dawnwall emberveil"}.items() for s in sets.split()}

# b base, h light, d dark, t trim, u trim dark, c second colour, e second dark, k extra, s skin (icons only)
CLASS_COLOURS = {
    "warrior": dict(b="#a8b0b8", h="#d4dae0", d="#737b84", t="#2f5fae", u="#1f3f7a", c="#5a3e2a", e="#3c2818", k="#4a86e0"),
    "archer": dict(b="#4f7a32", h="#6f9a48", d="#34521f", t="#6b4423", u="#4a2e18", c="#8a5a32", e="#5a3a20", k="#a8acb0"),
    "mage": dict(b="#6a3a9a", h="#8a58c0", d="#4a2470", t="#e0b040", u="#a87a20", c="#5a3a22", e="#3c2616", k="#241c2c"),
    "assassin": dict(b="#2a282e", h="#46434c", d="#18161a", t="#a0222c", u="#64121a", c="#4a4850", e="#34323a", k="#c83a3a"),
    "bastion": dict(b="#d6dade", h="#f2f4f6", d="#9aa2aa", t="#8a9098", u="#5c636b", c="#5a4030", e="#3c2a1e", k="#202024"),
}
# g gem, f edging; tier 1 uses the class trim for both
TIER_ACCENTS = {2: dict(g="#3fd060", f="#2f8a4e"), 3: dict(g="#ff8a2a", f="#f2c04a")}


def hexc(h):
    h = h.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), 255)


def shade(c, f):
    return tuple(max(0, min(255, int(v * f))) for v in c[:3]) + (c[3],)


def palette(cls, tier):
    p = {k: hexc(v) for k, v in CLASS_COLOURS[cls].items()}
    acc = TIER_ACCENTS.get(tier, dict(g=CLASS_COLOURS[cls]["k" if cls in ("warrior", "assassin") else "t"], f=CLASS_COLOURS[cls]["t"]))
    p.update({k: hexc(v) for k, v in acc.items()})
    p["x"] = (18, 16, 22, 255)
    p["s"] = (200, 150, 110, 255)
    p["o"] = shade(p["d"] if cls != "bastion" else p["u"], 0.42)
    return p


# ------------------------------------------------------------------ worn armor
class Layer:
    def __init__(self, pal, seed):
        self.img, self.pal, self.rnd = Image.new("RGBA", (64, 32), (0, 0, 0, 0)), pal, random.Random(seed)

    def box(self, u, v, w, h, d, fn):
        """fn(face, x, y) gives a palette letter, or None to leave a hole. y counts down the side."""
        faces = {"right": (u, v + d, d, h), "front": (u + d, v + d, w, h), "left": (u + d + w, v + d, d, h),
                 "back": (u + 2 * d + w, v + d, w, h), "top": (u + d, v, w, d), "bottom": (u + d + w, v, w, d)}
        light = {"front": 1.0, "right": 0.9, "left": 0.9, "back": 0.85, "top": 1.1, "bottom": 0.7}
        for face, (x0, y0, fw, fh) in faces.items():
            for y in range(fh):
                for x in range(fw):
                    ch = fn(face, x, y)
                    if ch:
                        c = self.pal[ch]
                        self.img.putpixel((x0 + x, y0 + y), shade(c, light[face] * (1 + self.rnd.uniform(-0.05, 0.05))))


def camo(x, y):
    n = (x * 3 + y * 5) % 7
    return "d" if n in (0, 1) else "h" if n == 4 else "b"


# Each part: fn(cls, tier, face, x, y). Faces are 8 wide on the head and body, 4 on arms and legs.
def head(cls, tier, face, x, y):
    mid = x in (3, 4)
    if face == "bottom":
        return None
    if tier >= 2 and face == "front" and mid and y == 1 and cls in ("warrior", "bastion", "mage"):
        return "g"
    if tier == 3 and face in ("right", "left", "back") and y == 7:
        return "f"
    if cls == "warrior":
        if face == "top":
            return ("k" if x == 3 else "t") if mid else "h"
        if face == "back":
            return "t" if mid and y <= 3 else "d" if y == 7 else "h" if y == 0 else "b"
        if face == "front":
            if y == 0:
                return "t" if mid else "h"
            if y <= 2:
                return "d" if y == 2 else "b"
            return ("d" if y == 6 else "b") if x in (0, 7) and y <= 6 else None
        return "h" if y == 0 else "d" if y == 7 else "b"
    if cls == "bastion":
        if face == "top":
            return "t" if mid else "h"
        if face == "front":
            if y == 3 and 0 < x < 7:
                return "k"
            if mid and 4 <= y <= 6:
                return "k"
            if tier >= 2 and y == 5 and x in (1, 6):
                return "g"
            return "h" if y == 0 else "d" if y == 7 else "b"
        if face in ("right", "left") and x in (5, 6) and y in (5, 6):
            return "u"
        return "h" if y == 0 else "d" if y == 7 else "b"
    # hoods: archer brown leather, mage purple with gold edging, assassin black with a mask
    hood, rim = {"archer": ("c", "u"), "mage": ("b", "t"), "assassin": ("b", "d")}[cls]
    if face == "top":
        return hood
    if face == "front":
        if y == 0:
            return hood
        if cls == "mage":
            if x in (0, 7):
                return hood
            if x in (1, 6) or y == 1:
                return rim
            return None
        if cls == "assassin":
            if y <= 3:
                return "d" if y == 3 else hood
            if y == 4:
                return hood if x in (0, 7) else None          # eye slit
            if tier >= 2 and y == 5 and mid:
                return "g"
            return "c" if y == 5 else "e"                       # mask
        if y == 1 or x in (0, 7):                               # archer
            return rim if y == 1 and 0 < x < 7 else hood
        return None
    if face == "back" and mid and y >= 4:
        return rim if cls != "mage" else "d"
    return "u" if cls == "archer" and y == 7 else "d" if y == 7 else hood


def body(cls, tier, face, x, y):
    mid = x in (3, 4)
    if face in ("top", "bottom"):
        return "b" if cls not in ("archer",) else "c"
    if tier == 3 and y == 0:
        return "f"
    if tier >= 2 and face == "front" and mid and y == 3:
        return "g"
    if cls == "warrior":
        if y == 8:
            return "g" if face == "front" and mid else "c"
        if y >= 9:
            return "u" if face == "front" and x % 3 == 0 else "t"
        if face == "front":
            return "t" if y == 0 else "h" if y in (1, 2) and not mid else "d" if y == 6 else "h" if mid else "b"
        return "t" if y == 0 else "d" if (x + y) % 5 == 0 else "b"
    if cls == "archer":
        if y <= 2:
            return "u" if y == 2 and x % 2 else "c"           # leather capelet, ragged edge
        if y == 8:
            return "k" if face == "front" and mid else "t"
        if face == "front" and x == y - 2 and y <= 9:
            return "t"                                          # strap across the chest
        if face == "back" and x == 9 - y and y <= 9:
            return "t"                                          # quiver strap
        return camo(x, y)
    if cls == "mage":
        if face == "front":
            if mid:
                return "t"
            if y <= 1 and x in (2, 5):
                return "t"
            if y == 8:
                return "c"
            return "d" if x in (0, 7) else "h" if x in (1, 2) and 2 <= y <= 6 else "b"
        return "c" if y == 8 else "d" if x in (0, 7) else "b"
    if cls == "assassin":
        if y in (8, 9):
            return "t" if y == 8 else "u"
        if face == "front":
            if y >= 10:
                return "t" if x == 5 else "b"                   # sash tail
            if 1 <= y <= 7 and (x == y - 1 or x == 8 - y):
                return "t"                                      # crossed straps
            return "h" if y == 0 else "b"
        if face == "back" and 1 <= y <= 7 and (x == y - 1 or x == 8 - y):
            return "u"
        return "b"
    # bastion
    if y == 8:
        return "g" if face == "front" and mid else "c"
    if face == "front":
        if y == 0 or (1 <= y <= 3 and 1 < x < 6):
            return "h"
        if y == 4 or (y >= 9 and x in (0, 3, 7)):
            return "d"
        return "b"
    return "d" if y == 4 else "b"


def arm(cls, tier, face, x, y):
    if face == "bottom":
        return None
    side = face in ("right", "left")
    if tier >= 2 and side and y == 1 and x in (1, 2):
        return "g"
    if tier == 3 and y == 0 and face != "top":
        return "f"
    if cls == "warrior":
        if face == "top":
            return "h"
        return {0: "h", 1: "t", 2: "b", 3: "t", 8: "t", 11: "d"}.get(y, "e" if 4 <= y <= 7 and (x + y) % 3 == 0 else "c" if y <= 7 else "b")
    if cls == "archer":
        if face == "top":
            return "c"
        if y <= 3:
            return "u" if y == 3 else "c"
        if y <= 6:
            return camo(x, y)
        return {7: "u", 10: "u", 11: None}.get(y, "t")
    if cls == "mage":
        if face == "top":
            return "b"
        return {0: "h", 2: "t", 9: "t", 10: "u", 11: None}.get(y, "d" if x == 3 else "b")
    if cls == "assassin":
        if face == "top":
            return "b"
        return {0: "h", 4: "t", 8: "c", 9: "t", 10: "c", 11: None}.get(y, "b")
    if face == "top":
        return "h"
    return {0: "h", 1: "h", 2: "b", 3: "d", 7: "t", 11: "d"}.get(y, "c" if 4 <= y <= 6 else "b")


def boot(cls, tier, face, x, y):
    if face == "top":
        return None
    if face == "bottom":
        return "x" if cls == "mage" else "d"
    if y < 6:
        return None
    if tier == 3 and y == 6:
        return "f"
    if tier >= 2 and face == "front" and y == 8 and x in (1, 2):
        return "g"
    if cls == "warrior":
        return {6: "t", 9: "t", 11: "d"}.get(y, "h" if face == "front" and x in (1, 2) and y == 7 else "b")
    if cls == "archer":
        return {6: "c", 7: "u", 11: "u"}.get(y, "t")
    if cls == "mage":
        return {9: "t", 10: "k", 11: "k"}.get(y, "b")
    if cls == "assassin":
        return {7: "t", 8: "c", 10: "c", 11: "d"}.get(y, "b")
    return {6: "h", 8: "d", 11: "d"}.get(y, "b")


def leg(cls, tier, face, x, y):
    if face in ("top", "bottom") or y > 9:
        return None
    if tier >= 2 and face == "front" and y == 1 and x in (1, 2):
        return "g"
    if cls == "warrior":
        return "d" if y == 3 else "c" if y in (4, 5) else "h" if y == 6 and face == "front" else "b"
    if cls == "archer":
        return camo(x, y)
    if cls == "mage":
        return "t" if (face == "front" and x == 3) or y == 9 else "d" if face == "back" and x in (0, 3) else "b"
    if cls == "assassin":
        return "b" if y in (5, 7) else "e" if (x + y) % 4 == 0 else "c"
    return "d" if y == 3 else "c" if y in (4, 5) else "h" if y in (6, 7) else "b"


def waist(cls, tier, face, x, y):
    if face in ("top", "bottom") or y < 7:
        return None
    mid = face == "front" and x in (3, 4)
    belt = {"warrior": "c", "archer": "t", "mage": "c", "assassin": "t", "bastion": "c"}[cls]
    if y == 8:
        return ("g" if tier >= 2 else "k" if cls == "archer" else "t" if cls == "mage" else belt) if mid else belt
    if cls == "warrior":
        return "t"
    if cls == "archer":
        return camo(x, y)
    if cls == "mage":
        return "t" if mid else "b"
    if cls == "assassin":
        return "u" if y == 9 else "b"
    return "b"


def worn(set_id):
    cls, tier = CLASS_OF[set_id], TIER_OF[set_id]
    pal = palette(cls, tier)

    def part(fn):
        return lambda face, x, y: fn(cls, tier, face, x, y)

    one = Layer(pal, set_id + "1")
    one.box(0, 0, 8, 8, 8, part(head))
    one.box(16, 16, 8, 12, 4, part(body))
    one.box(40, 16, 4, 12, 4, part(arm))
    one.box(0, 16, 4, 12, 4, part(boot))
    two = Layer(pal, set_id + "2")
    two.box(16, 16, 8, 12, 4, part(waist))
    two.box(0, 16, 4, 12, 4, part(leg))
    return one.img, two.img


# ------------------------------------------------------------------ icons
# Left half of each 16x16 icon (top row, rows); the right half is its mirror. Letters as in the palette;
# o outline. Legs and boots use L/M/N (light, mid, dark), T (band) and K (accent), filled in per class.
HELMETS = {
    "warrior": (1, ["......ok", "....oohk", "...ohhbt", "..ohhbbb", "..ohbbbb", "..obbbbb", "..oddddd", "..obdooo",
                    "..obdo..", "..obdo..", "..oddo..", "...oo..."]),
    "bastion": (2, ["...ooooo", "..ohhhhh", "..ohbbbt", "..ohbbbb", "..okkkkk", "..obbbbk", "..obbbbk", "..obubbk",
                    "..obbbbb", "..oddddd", "...ooooo"]),
    "archer": (2, ["......oo", "....oocc", "...occcc", "..occccc", "..occcuu", "..occuxx", "..occuxx", "..occuxx",
                   "..occcux", "..occccu", "..oecccc", "..oooecc", ".....ooo"]),
    "mage": (2, ["......oo", "....oohh", "...ohhbb", "..ohbbbb", "..ohbbtt", "..obbtxx", "..obbtxx", "..obbtxx",
                 "..obbbtx", "..obbbbt", "..otbbbb", "..ooottt", ".....ooo"]),
    "assassin": (2, ["......oo", "....oohh", "...ohhbb", "..ohbbbb", "..ohbbdd", "..obbdxx", "..obbdxs", "..obbccc",
                     "..obbcce", "..obbbce", "..obbbbe", "..ooobbb", ".....ooo"]),
}
CHESTS = {
    "warrior": [".oooo...", "ohhho...", "otttbooo", "obbbbttt", "obdbbhhh", "oooobhbb", "...obbbb", "...obbdd",
                "...occcg", "...otttt", "...otuut", "....oooo"],
    "archer": [".oooo...", "occco...", "occccooo", "oucccccc", "obuuuucu", "oooobbtb", "...obtbb", "...otbdb",
               "...otttk", "...obdbb", "...obbdh", "....oooo"],
    "mage": [".oooo...", "ohhbo...", "ohbbbooo", "obbbbbtt", "obdbbbbt", "otttbbbt", "oooobbbt", "...obbbt",
             "...occct", "...obbbt", "...obdbt", "...ooooo"],
    "assassin": [".oooo...", "ohhbo...", "ohbbbooo", "obbtbbbb", "obbbtbbb", "occcbtbb", "oooobbtb", "...obbbt",
                 "...otttt", "...ouuuu", "...obbtb", "....oooo"],
    "bastion": [".oooo...", "ohhho...", "ohbbdooo", "obbdbhhh", "odddobhh", "oooobbbh", "...obbbb", "...odddd",
                "...occcg", "...obbdb", "...obbdb", "....oooo"],
}
LEGS = (2, ["...ooooo", "..oTTTTK", "..oLMMMM", "..oLMMMN", "..oMMMNo", "..oMMNo.", "..oMMNo.", "..oLMNo.",
            "..oMMNo.", "..oMMNo.", "..oNNNo.", "...ooo.."])
BOOTS = (5, ["..oooo..", "..oTTKo.", "..oLMNo.", "..oLMNo.", "..oMMNo.", ".oLMMNo.", "oLMMMNo.", "oNNNNNo.", "ooooooo."])
FILL = {  # L, M, N, T per class for legs and boots
    "warrior": dict(legs="hbdc", boots="hbdt"), "archer": dict(legs="hbdt", boots="ctuc"), "mage": dict(legs="hbdc", boots="hbdt"),
    "assassin": dict(legs="ceet", boots="hbdt"), "bastion": dict(legs="hbdc", boots="hbdh"),
}


def icon(set_id, slot):
    cls, tier = CLASS_OF[set_id], TIER_OF[set_id]
    pal = palette(cls, tier)
    if slot == "helmet":
        top, rows = HELMETS[cls]
    elif slot == "chestplate":
        top, rows = 2, CHESTS[cls]
    else:
        top, rows = LEGS if slot == "leggings" else BOOTS
        L, M, N, T = FILL[cls][slot if slot == "boots" else "legs"]
        K = "g" if tier >= 2 else T
        rows = [r.replace("L", L).replace("M", M).replace("N", N).replace("T", T).replace("K", K) for r in rows]
    rows = list(rows)
    if tier >= 2:   # a gem on the brow, the chest or the band
        r, x = {"helmet": {"warrior": (5, 7), "bastion": (2, 7), "archer": (4, 6), "mage": (4, 7), "assassin": (7, 7)}[cls],
                "chestplate": (4, 7), "leggings": (1, 6), "boots": (1, 4)}[slot] if slot == "helmet" else \
            {"chestplate": (4, 7), "leggings": (1, 6), "boots": (1, 4)}[slot]
        rows[r] = rows[r][:x] + "g" + rows[r][x + 1:]
    if tier == 3:   # gold edging just inside the outline at the top
        r = 1 if slot != "helmet" else (2 if cls != "warrior" else 2)
        rows[r] = "".join("f" if ch in "bhcdtu" and i > 0 and rows[r][i - 1] == "o" else ch for i, ch in enumerate(rows[r]))
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    rnd = random.Random(set_id + slot)
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".":
                c = shade(pal[ch], 1 + rnd.uniform(-0.04, 0.04))
                img.putpixel((x, top + y), c)
                img.putpixel((15 - x, top + y), shade(c, 0.92))
    return img
