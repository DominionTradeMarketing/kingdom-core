"""Painter for the kingdom's people: theme Stewards, hired clan workers and raid troops (player-model skins).

Replaces the flat colour + per-pixel noise look of tools/skins/make_skins.paint for these skins. The style follows
the clan crests the person likes (textures/gui/kingdom/crest): saturated colours, a small hue-shifted ramp per
material (tools/enemies/paint.ramp), light from above, a dark edge under anything raised (belt, trim, hair, hood)
and a bright glint on metal. No noise fills.

Every face is a readable face: skin with a lit forehead and shaded jaw, white eyes with a coloured iris, a brow,
a nose shadow and a mouth that is a darker tone of the SAME skin (never a contrasting colour). A hood only shades the
forehead; it never blacks the face out.

paint(spec) takes the same spec dicts make_skins.paint takes, plus:
  hat=(kind, colour[, extra])   helmet | straw | miner | cap | aviator, on the hat layer
  skull=True                    bone face: dark sockets with a glowing pupil, nose hole, teeth
  bark=True                     wooden face: grain, glowing eyes, a crack for a mouth
  amulet=colour, buttons=colour, sash=colour, stripes=colour, hem=colour
Only the base layer and the hat layer are painted: the NPC renderer (HumanoidModel) draws no jacket or sleeve layers.
"""
import os
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "skins"))
sys.path.insert(0, os.path.join(HERE, "..", "enemies"))
from make_skins import hexc, HEAD, HAT, BODY, RARM, LARM, RLEG, LLEG, Skin  # noqa: E402
import paint as P  # noqa: E402

SIDES = ("right", "front", "left", "back")
METAL = {"gold", "steel"}


class Mat:
    """One material: a ramp, how far it stands out from the body (for edge shadows) and whether it glints."""

    def __init__(self, colour, lift=1, metal=False, grain=None):
        self.ramp = P.ramp(colour)
        self.lift = lift
        self.metal = metal
        self.grain = grain          # None | cloth | hair | chain | bark | leather


class Canvas:
    def __init__(self):
        self.cells = {}             # (x, y) -> [mat, k, face rect] or a fixed RGBA
        self.rects = {}             # (x, y) -> the face rect the pixel belongs to

    def put(self, x, y, mat, k=0):
        self.cells[(x, y)] = [mat, k]

    def fixed(self, x, y, colour):
        self.cells[(x, y)] = hexc(colour) if isinstance(colour, str) else colour

    def clear(self, x, y):
        self.cells.pop((x, y), None)

    def face(self, part, name):
        return Skin.faces(*part)[name]

    def fill(self, part, mat, faces=SIDES + ("top", "bottom"), rows=None, cols=None):
        """Fills faces of a box with a material, lit from above. rows/cols limit side faces (from the top/left)."""
        fs = Skin.faces(*part)
        for name in faces:
            x, y, w, h = fs[name]
            for j in range(h):
                for i in range(w):
                    if name in SIDES:
                        if rows and not rows[0] <= j < rows[1]:
                            continue
                        if cols and name == "front" and not cols[0] <= i < cols[1]:
                            continue
                    self.rects[(x + i, y + j)] = (x, y, w, h, name)
                    self.put(x + i, y + j, mat, self.light(name, i, j, w, h, mat))

    @staticmethod
    def light(name, i, j, w, h, mat):
        if name == "top":
            return 1
        if name == "bottom":
            return -2
        k = 0
        t = j / max(1, h - 1)
        if h >= 8 and j == 0:
            k += 1
        if t > 0.78:
            k -= 1
        g = mat.grain
        if g == "cloth" and h >= 8:
            # two creases on a wide face (chest, back), off-centre, in the lower half
            if w >= 8 and h // 2 <= j < h - 1 and i in (1, w - 2):
                k -= 1
        elif g == "hair":
            if (i + int(P._h(i, 3) * 2)) % 3 == 0 and j > 0:
                k -= 1
            elif P._h(i, j, 5) > 0.8:
                k += 1
        elif g == "chain":
            k += 1 if (i + j) % 2 == 0 else -1
        elif g == "bark":
            if (i + int(P._h(i, 9) * 3)) % 3 == 0 and P._h(i, j // 3, 2) > 0.25:
                k -= 1
        elif g == "leather":
            if j % 4 == 3 and i % 3 == 1:
                k -= 1
        elif g == "bone":
            if P._h(i // 2, j // 3, 4) > 0.82:
                k -= 1
        return k

    def band(self, part, mat, y0, y1, faces=SIDES):
        self.fill(part, mat, faces=faces, rows=(y0, y1))

    def dot(self, part, name, i, j, mat, k=0):
        x, y, w, h = self.face(part, name)
        if 0 <= i < w and 0 <= j < h:
            self.rects[(x + i, y + j)] = (x, y, w, h, name)
            self.put(x + i, y + j, mat, k)

    def render(self):
        img = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
        for (x, y), cell in self.cells.items():
            if not isinstance(cell, list):
                img.putpixel((x, y), cell)
                continue
            mat, k = cell
            rect = self.rects.get((x, y))
            if rect and rect[4] in SIDES:
                rx, ry, rw, rh, _ = rect
                up = self.cells.get((x, y - 1)) if y - 1 >= ry else None
                # a dark edge under anything that stands further out than this pixel
                if isinstance(up, list) and up[0] is not mat and up[0].lift > mat.lift:
                    k -= 1
                if mat.metal:
                    # a glint: every third pixel along a metal band is a step brighter, its neighbour a step darker
                    s = (x - rx) + 2 * (y - ry)
                    k += 1 if s % 3 == 0 else (-1 if s % 3 == 2 else 0)
            img.putpixel((x, y), mat.ramp[P._clamp(k)])
        return img


def _mouth(skin):
    """The mouth: the same skin, two steps down and a little warmer. Low contrast on every skin tone."""
    r, g, b, _ = P.ramp(skin)[-2]
    return (min(255, r + 14), max(0, g - 4), max(0, b - 4), 255)


def _face(c, spec, skin, hair):
    fx, fy = c.face(HEAD, "front")[:2]
    fringe = spec.get("fringe", 2)
    hooded = bool(spec.get("hood"))
    # skin shading: lit forehead, darker cheeks at the edge and under the jaw
    for j in range(8):
        for i in range(8):
            k = 1 if j <= 2 else 0
            if i in (0, 7) and j >= 3:
                k -= 1
            if j == 7:
                k -= 1
            if hooded and j <= 2:
                k = 0           # the hood shades the forehead by one step only; the face stays readable
            c.dot(HEAD, "front", i, j, skin, k)
    if spec.get("skull"):
        dark = (38, 34, 40, 255)
        for i in (1, 2, 5, 6):
            for j in (3, 4):
                c.fixed(fx + i, fy + j, dark)
        c.fixed(fx + 2, fy + 4, hexc(spec.get("eyes", "40e0d8")))
        c.fixed(fx + 5, fy + 4, hexc(spec.get("eyes", "40e0d8")))
        c.fixed(fx + 3, fy + 5, dark)
        c.fixed(fx + 4, fy + 5, dark)
        for i in range(1, 7):                       # teeth: light with dark gaps
            c.dot(HEAD, "front", i, 6, skin, 2 if i % 2 else -2)
            c.dot(HEAD, "front", i, 7, skin, -1 if i % 2 else -2)
        return
    if spec.get("bark"):
        glow = hexc(spec.get("eyes", "9af060"))
        for i in (1, 2, 5, 6):
            c.dot(HEAD, "front", i, 3, skin, -2)    # heavy wooden brow
            c.dot(HEAD, "front", i, 4, skin, -3)
        c.fixed(fx + 2, fy + 4, glow)
        c.fixed(fx + 5, fy + 4, glow)
        c.dot(HEAD, "front", 3, 5, skin, -1)
        c.dot(HEAD, "front", 4, 5, skin, 1)
        for i in (2, 3, 4, 5):                      # a crack in the wood for a mouth
            c.dot(HEAD, "front", i, 6, skin, -2)
        if spec.get("leaf_hair"):
            for i in range(8):                      # a crown of leaves, ragged along the brow
                c.dot(HEAD, "front", i, 0, hair, 1)
                if i % 3 != 1:
                    c.dot(HEAD, "front", i, 1, hair, 0 if i % 2 else -1)
        return
    # hair line over the forehead
    for j in range(fringe):
        for i in range(8):
            c.dot(HEAD, "front", i, j, hair, 0 if j else 1)
    if spec.get("bald_top"):
        for i in range(2, 6):
            c.dot(HEAD, "front", i, 0, skin, 1)
    # brows, eyes, nose, mouth
    brow = hexc(spec.get("brow", spec["hair"]))
    browc = P.ramp(brow)[-2 if sum(brow[:3]) > 300 else -1]
    for i in (1, 2, 5, 6):
        c.fixed(fx + i, fy + 3, browc)
    white = (236, 236, 232, 255)
    iris = hexc(spec.get("eyes", "3a2a1a"))
    c.fixed(fx + 1, fy + 4, white)
    c.fixed(fx + 2, fy + 4, iris)
    c.fixed(fx + 5, fy + 4, iris)
    c.fixed(fx + 6, fy + 4, white)
    c.dot(HEAD, "front", 3, 5, skin, -1)
    c.dot(HEAD, "front", 4, 5, skin, -1)
    c.fixed(fx + 3, fy + 6, _mouth(spec["skin"]))
    c.fixed(fx + 4, fy + 6, _mouth(spec["skin"]))
    if spec.get("stubble"):
        for i in range(1, 7):
            for j in (6, 7):
                if (i, j) not in ((3, 6), (4, 6)):
                    c.dot(HEAD, "front", i, j, skin, -2 if (i + j) % 2 else -1)
    if spec.get("scar"):
        for j in (2, 3, 5):
            c.fixed(fx + 6, fy + j, (176, 96, 84, 255))
    if spec.get("beard"):
        b = Mat(spec["beard"], lift=2, grain="hair")
        rows = spec.get("beard_rows", 3)
        for j in range(8 - rows, 8):
            for i in range(8):
                c.dot(HEAD, "front", i, j, b, -1 if j == 7 else 0)
        for i in range(2, 6):
            c.dot(HEAD, "front", i, 5, b, 1)        # moustache
        if rows >= 2:
            c.fixed(fx + 3, fy + 6, _mouth(spec["skin"]))
            c.fixed(fx + 4, fy + 6, _mouth(spec["skin"]))
        for name, cols in (("right", range(5, 8)), ("left", range(0, 3))):
            for j in range(8 - rows, 8):
                for i in cols:
                    c.dot(HEAD, name, i, j, b, 0)
    if spec.get("glasses"):
        g = Mat(spec["glasses"], lift=2, metal=True)
        for i in (0, 3, 4, 7):
            c.dot(HEAD, "front", i, 4, g, 0)
    if spec.get("ears"):                            # pointed ears: a lighter tip on each side of the head
        c.dot(HEAD, "right", 3, 3, skin, 1)
        c.dot(HEAD, "right", 3, 4, skin, 0)
        c.dot(HEAD, "left", 4, 3, skin, 1)
        c.dot(HEAD, "left", 4, 4, skin, 0)


def _hat(c, kind, colour, extra=None):
    """A hat on the hat layer: helmet, straw, miner, cap (feathered) or aviator (goggles)."""
    metal = kind in ("helmet", "miner")
    m = Mat(colour, lift=3, grain=None if metal else "leather")
    dark = Mat(P.ramp(colour)[-2], lift=3)
    c.fill(HAT, m, faces=("top",))
    if kind == "straw":
        straw = Mat(colour, lift=3, grain="hair")
        c.fill(HAT, straw, faces=("top",))
        c.band(HAT, straw, 0, 2)
        c.band(HAT, dark, 2, 3)                     # hat band
        return
    rows = 8 if kind == "helmet" else 3
    c.band(HAT, m, 0, rows)
    fx, fy = c.face(HAT, "front")[:2]
    if kind == "helmet":
        for i in range(1, 7):                       # open face
            for j in range(3, 8):
                c.clear(fx + i, fy + j)
        for i in (3, 4):                            # nose guard
            c.dot(HAT, "front", i, 3, m, -1)
            c.dot(HAT, "front", i, 4, m, -1)
        for name, cols in (("right", range(0, 5)), ("left", range(3, 8))):
            x, y = c.face(HAT, name)[:2]
            for j in range(5, 8):
                for i in cols:
                    c.clear(x + i, y + j)
        rim = Mat(colour, lift=3, metal=True)
        c.band(HAT, rim, 2, 3)
        for i in range(1, 7):
            c.dot(HAT, "front", i, 2, rim, 1)
    if kind == "miner":
        c.band(HAT, dark, 2, 3)
        for i in (3, 4):
            for j in (0, 1):
                c.fixed(fx + i, fy + j, hexc("ffe870" if j == 0 else "f0c040"))
    if kind == "cap":
        c.band(HAT, dark, 2, 3)
        if extra:
            f = Mat(extra, lift=4)
            for j in range(0, 4):
                c.dot(HAT, "right", 5, j, f, 1 if j < 2 else 0)
                c.dot(HAT, "right", 6, j + 1, f, -1)
    if kind == "aviator":
        lens = hexc(extra or "8ab0c0")
        strap = Mat("5a3a22", lift=4)
        c.band(HAT, strap, 1, 2)
        for i0 in (1, 5):
            for i in (i0, i0 + 1):
                c.fixed(fx + i, fy + 1, lens)
                c.fixed(fx + i, fy, tuple(min(255, v + 40) for v in lens[:3]) + (255,))
        c.fixed(fx + 1, fy, (255, 255, 255, 255))
        c.fixed(fx + 5, fy, (255, 255, 255, 255))


def paint(spec):
    c = Canvas()
    skin = Mat(spec["skin"], lift=0, grain="bark" if spec.get("bark") else ("bone" if spec.get("skull") else None))
    hair = Mat(spec["hair"], lift=2, grain="hair")
    cloth = "chain" if spec.get("chain_all") else "cloth"
    top = Mat(spec["top"], lift=1, grain=cloth)
    sleeve = Mat(spec.get("sleeve", spec["top"]), lift=1, grain="cloth")
    legs = Mat(spec["legs"], lift=1, grain="cloth")
    boots = Mat(spec["boots"], lift=2, grain="leather")
    belt = Mat(spec.get("belt", "4a3020"), lift=3, grain="leather")
    trim = Mat(spec["trim"], lift=3, metal=spec.get("trim_metal", True)) if spec.get("trim") else None
    gold = Mat("d8b040", lift=4, metal=True)

    # ---- head
    c.fill(HEAD, skin)
    if not (spec.get("skull") or spec.get("bark") and not spec.get("leaf_hair")):
        c.fill(HEAD, hair, faces=("top", "back"))
        long_hair = spec.get("long_hair")
        for name in ("right", "left"):
            c.fill(HEAD, hair, faces=(name,), rows=(0, 8 if long_hair else 5))
            x, y = c.face(HEAD, name)[:2]
            if not long_hair:
                # leave the cheek bare in front of the ear
                for j in range(2, 5):
                    for i in (range(5, 8) if name == "right" else range(0, 3)):
                        c.dot(HEAD, name, i, j, skin, 0)
            else:
                for j in range(3, 8):
                    for i in (range(6, 8) if name == "right" else range(0, 2)):
                        c.dot(HEAD, name, i, j, skin, 0 if j < 7 else -1)
        if spec.get("bald_top"):
            c.fill(HEAD, skin, faces=("top",))
    _face(c, spec, skin, hair)
    if spec.get("long_hair") and not spec.get("skull"):
        for j in range(2, 8):                       # hair falls past the cheeks
            c.dot(HEAD, "front", 0, j, hair, 0)
            c.dot(HEAD, "front", 7, j, hair, -1)

    # ---- hat layer: hood, goggles or a hat
    if spec.get("hood"):
        hood = Mat(spec["hood"], lift=4, grain="cloth")
        c.fill(HAT, hood, faces=("top", "back", "right", "left"))
        fx, fy = c.face(HAT, "front")[:2]
        for i in range(8):
            c.dot(HAT, "front", i, 0, hood, 1)
            c.dot(HAT, "front", i, 1, hood, -1 if 0 < i < 7 else 0)
        for j in range(2, 8):
            c.dot(HAT, "front", 0, j, hood, 0)
            c.dot(HAT, "front", 7, j, hood, -1)
        if spec.get("hood_trim") and trim:
            for i in range(1, 7):
                c.dot(HAT, "front", i, 1, trim, 0)
    if spec.get("goggles"):
        strap = Mat("6a4a2a", lift=4, grain="leather")
        c.band(HAT, strap, 1, 2)
        fx, fy = c.face(HAT, "front")[:2]
        lens = hexc(spec.get("lens", spec["goggles"]))
        rim = Mat(spec["goggles"], lift=4, metal=True)
        for i0 in (1, 5):
            for i in (i0, i0 + 1):
                c.dot(HAT, "front", i, 0, rim, 1)
                c.fixed(fx + i, fy + 1, lens)
            c.fixed(fx + i0, fy + 1, tuple(min(255, v + 60) for v in lens[:3]) + (255,))
    if spec.get("hat"):
        _hat(c, *spec["hat"])
    if spec.get("circlet"):
        m = Mat(spec["circlet"], lift=4, metal=True)
        c.band(HAT, m, 1, 2)
        fx, fy = c.face(HAT, "front")[:2]
        c.fixed(fx + 3, fy + 1, hexc(spec.get("gem", "60d080")))
        c.fixed(fx + 4, fy + 1, hexc(spec.get("gem", "60d080")))

    # ---- body
    c.fill(BODY, top)
    if spec.get("chain"):
        mail = Mat(spec["chain"], lift=1, grain="chain")
        c.band(BODY, mail, 0, 7)
    if spec.get("stripes"):
        st = Mat(spec["stripes"], lift=1, grain="cloth")
        for j in range(1, 11):
            for i in (1, 2, 5, 6):
                if (i // 2 + j // 2) % 2 == 0:
                    c.dot(BODY, "front", i, j, st, 0)
    if spec.get("tabard"):
        tb = Mat(spec["tabard"], lift=2, grain="cloth")
        c.fill(BODY, tb, faces=("front", "back"), cols=(1, 7))
    if spec.get("collar_skin"):
        for i in range(2, 6):
            c.dot(BODY, "front", i, 0, skin, -1)
        c.dot(BODY, "front", 3, 1, skin, -1)
        c.dot(BODY, "front", 4, 1, skin, -1)
    if spec.get("bare_arms_chest"):
        for i in range(1, 7):
            for j in range(0, 3):
                c.dot(BODY, "front", i, j, skin, -1 if j == 0 else 0)
    if trim:
        for i in range(8):
            c.dot(BODY, "front", i, 0, trim, 0)     # collar
        for j in range(1, 12):
            c.dot(BODY, "front", 3, j, trim, 0)     # front opening
            c.dot(BODY, "front", 4, j, trim, 0)
        for i in range(8):
            c.dot(BODY, "back", i, 0, trim, 0)
    if spec.get("apron"):
        ap = Mat(spec["apron"], lift=2, grain="leather")
        for j in range(1, 12):
            for i in range(1, 7):
                c.dot(BODY, "front", i, j, ap, 1 if j == 1 else (-1 if j == 11 else 0))
        c.dot(BODY, "front", 1, 0, ap, 0)
        c.dot(BODY, "front", 6, 0, ap, 0)
        c.dot(BODY, "front", 5, 4, ap, -2)          # pocket
        c.dot(BODY, "front", 4, 4, ap, -2)
        c.dot(BODY, "front", 2, 9, gold, 0)         # rivet
    if spec.get("strap"):
        sc = Mat(spec["strap"], lift=3, grain="leather")
        for i in range(8):
            c.dot(BODY, "front", i, i, sc, 0)
            c.dot(BODY, "front", i, min(11, i + 1), sc, -1)
            c.dot(BODY, "back", 7 - i, i, sc, 0)
            c.dot(BODY, "back", 7 - i, min(11, i + 1), sc, -1)
    if spec.get("buttons"):
        bt = Mat(spec["buttons"], lift=4, metal=True)
        for j in (2, 4, 6):
            c.dot(BODY, "front", 2, j, bt, 1)
            c.dot(BODY, "front", 5, j, bt, 1)
    if spec.get("sash"):
        sa = Mat(spec["sash"], lift=3, grain="cloth")
        c.band(BODY, sa, 7, 9)
    else:
        c.band(BODY, belt, 7, 8)
        c.dot(BODY, "front", 3, 7, gold, 1)         # buckle
        c.dot(BODY, "front", 4, 7, gold, -1)
    if spec.get("amulet"):
        ch = Mat("b8b8c0", lift=4, metal=True)
        for i, j in ((2, 1), (5, 1), (3, 2), (4, 2)):
            c.dot(BODY, "front", i, j, ch, 0)
        fx, fy = c.face(BODY, "front")[:2]
        gem = hexc(spec["amulet"])
        c.fixed(fx + 3, fy + 3, gem)
        c.fixed(fx + 4, fy + 3, tuple(min(255, v + 50) for v in gem[:3]) + (255,))
    if spec.get("cape"):
        cp = Mat(spec["cape"], lift=2, grain="cloth")
        c.fill(BODY, cp, faces=("back",))
        if trim:
            for i in range(8):
                c.dot(BODY, "back", i, 0, trim, 0)

    # ---- arms
    for arm, outer in ((RARM, "right"), (LARM, "left")):
        c.fill(arm, sleeve)
        c.fill(arm, skin, faces=("bottom",))
        c.band(arm, skin, 10, 12)                   # hands
        if spec.get("bare_arms"):
            c.band(arm, skin, 3, 12)
        if spec.get("gloves"):
            gl = Mat(spec["gloves"], lift=2, grain="leather")
            c.band(arm, gl, 9, 12)
            c.fill(arm, gl, faces=("bottom",))
        if spec.get("pauldrons"):
            pa = Mat(spec["pauldrons"], lift=3, metal=spec.get("pauldron_metal", True))
            c.band(arm, pa, 0, 3)
            c.fill(arm, pa, faces=("top",))
        if trim and spec.get("cuffs", True) and not spec.get("bare_arms"):
            c.band(arm, trim, 9, 10)
        # the outer edge of the arm is a step darker: rounds the arm off
        x, y, w, h = c.face(arm, outer)
        for j in range(h):
            cell = c.cells.get((x + (0 if outer == "right" else w - 1), y + j))
            if isinstance(cell, list):
                cell[1] -= 1

    # ---- legs (robes cover them)
    hem = Mat(spec["hem"], lift=3, metal=False) if spec.get("hem") else trim
    for leg, inner in ((RLEG, 3), (LLEG, 0)):
        c.fill(leg, legs)
        if spec.get("robe"):
            c.band(leg, top, 0, 9)
            if hem:
                c.band(leg, hem, 8, 9)
            if trim:
                for j in range(0, 8):
                    c.dot(leg, "front", inner, j, trim, 0)
        c.band(leg, boots, 9, 12)
        c.fill(leg, boots, faces=("bottom",))
        for i in range(4):                          # boot cuff and sole
            c.dot(leg, "front", i, 9, boots, 1)
            c.dot(leg, "front", i, 11, boots, -2)
        if not spec.get("robe"):
            # the inside of each leg is darker so the two legs read apart
            x, y, w, h = c.face(leg, "front")
            for j in range(9):
                cell = c.cells.get((x + inner, y + j))
                if isinstance(cell, list):
                    cell[1] -= 1
    return c.render()


def figure(img, back=False):
    """Flat front (or back) view of a skin, 16 x 32, hat layer on."""
    fig = Image.new("RGBA", (16, 32), (0, 0, 0, 0))
    if not back:
        parts = (((8, 8, 16, 16), (4, 0)), ((40, 8, 48, 16), (4, 0)), ((20, 20, 28, 32), (4, 8)),
                 ((44, 20, 48, 32), (0, 8)), ((36, 52, 40, 64), (12, 8)), ((4, 20, 8, 32), (4, 20)),
                 ((20, 52, 24, 64), (8, 20)))
    else:
        parts = (((24, 8, 32, 16), (4, 0)), ((56, 8, 64, 16), (4, 0)), ((32, 20, 40, 32), (4, 8)),
                 ((52, 20, 56, 32), (12, 8)), ((44, 52, 48, 64), (0, 8)), ((12, 20, 16, 32), (8, 20)),
                 ((28, 52, 32, 64), (4, 20)))
    for box, at in parts:
        fig.alpha_composite(img.crop(box), at)
    return fig


def sheet(skins, path, scale=8, dim=None, bg=(40, 40, 48, 255)):
    """Front views side by side. dim (0..1) multiplies the brightness, to check a skin in a dark room."""
    out = Image.new("RGBA", (len(skins) * 20 * scale, 34 * scale), bg)
    for i, img in enumerate(skins.values()):
        fig = figure(img)
        if dim:
            r, g, b, a = fig.split()
            fig = Image.merge("RGBA", tuple(ch.point(lambda v: int(v * dim)) for ch in (r, g, b)) + (a,))
        out.alpha_composite(fig.resize((16 * scale, 32 * scale), Image.NEAREST), ((i * 20 + 2) * scale, scale))
    out.save(path)
    return out
