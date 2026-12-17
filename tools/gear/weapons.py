"""Paints class weapon icons (16x16), drawn to sit like vanilla items: handle bottom left, business end top
right, light from the top left, a soft dark outline (never pure black) and hue-shifted shading. Bows match
vanilla's layout (limbs along the top and left, string top right to bottom left) so they sit right in the hand.
Used by make_gear.py.

Coordinates: a = x - y runs along the weapon toward the tip, b = x + y runs across it (smaller b = upper-left side)."""
import math
from PIL import Image

# Sets whose melee weapon uses this painter; the rest keep make_gear's original icons, which read better.
NEW_ART = {"gatekeeper", "hedge", "trollhewn", "shaleguard"}


def mix(c1, c2, t):
    return tuple(int(round(c1[i] * (1 - t) + c2[i] * t)) for i in range(3)) + (255,)

def hexc(h):
    h = h.lstrip("#"); return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), 255)

WARM, COOL = (255, 246, 214), (44, 30, 78)

def ramp(c):
    """Hue-shifted ramp: 0 shine, 1 light, 2 base, 3 shade, 4 deep."""
    return [mix(c, WARM, 0.62), mix(c, WARM, 0.3), c, mix(mix(c, (0, 0, 0), 0.3), COOL, 0.2), mix(mix(c, (0, 0, 0), 0.55), COOL, 0.25)]

def outline_of(c):
    return mix(mix(c, (0, 0, 0), 0.72), COOL, 0.25)

class Canvas:
    def __init__(self):
        self.px = {}
    def put(self, x, y, c):
        if 0 <= x < 16 and 0 <= y < 16: self.px[(x, y)] = c
    def at(self, a, b, c):
        """put by (a, b) if it lands on a pixel"""
        if (a + b) % 2: return
        self.put((a + b) // 2, (b - a) // 2, c)
    def image(self, outline=True):
        img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
        for (x, y), c in self.px.items(): img.putpixel((x, y), c)
        if outline:
            src = dict(self.px)
            for y in range(16):
                for x in range(16):
                    if (x, y) in src: continue
                    nb = [src.get((x + dx, y + dy)) for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))]
                    nb = [n for n in nb if n]
                    if nb:
                        # darkest outline on the lower right, a touch lighter on the upper left (light from top left)
                        base = min(nb, key=lambda c: sum(c[:3]))
                        o = outline_of(base)
                        if (x - 1, y) in src or (x, y - 1) in src: o = mix(o, (0, 0, 0), 0.25)
                        img.putpixel((x, y), o)
        return img

def line_pixels(p0, p1):
    x0, y0 = p0; x1, y1 = p1
    n = max(abs(x1 - x0), abs(y1 - y0), 1)
    out = []
    for i in range(n + 1):
        p = (round(x0 + (x1 - x0) * i / n), round(y0 + (y1 - y0) * i / n))
        if not out or out[-1] != p: out.append(p)
    return out

# ------------------------------------------------------------------ blades
def blade(cv, steel, a0, a1, B, half, taper=3, fuller=None, teeth=False, curve=0.0, edge_glow=None):
    """Steel from a0 (guard) to a1 (point). half = half-width across. curve bends it toward lower right."""
    r = ramp(steel)
    for a in range(a0, a1 + 1):
        left = a1 - a
        w = min(half, left // taper + (1 if left > 0 else 0)) if taper else half
        c = B + round(curve * ((a - a0) / max(1, a1 - a0)) ** 2 * 3)
        for b in range(c - w, c + w + 1):
            if (a + b) % 2: continue
            if b == c - w: col = r[0] if w > 0 else r[1]
            elif b == c + w: col = r[3]
            elif fuller and fuller[0] <= a <= fuller[1] and b == c: col = r[3]
            else: col = r[1] if b < c else r[2]
            cv.at(a, b, col)
        if teeth and w >= 1 and (a - a0) % 4 == 1 and left > 2:
            cv.at(a + 1, c + w + 1, r[3])
        if edge_glow and w >= 1:
            cv.at(a, c - w, edge_glow)

def guard(cv, metal, a, B, half, wings=False, gem=None):
    r = ramp(metal)
    for b in range(B - half, B + half + 1):
        for da in (0, 1):
            if (a + da + b) % 2: continue
            cv.at(a + da, b, r[1] if da == 1 else r[2] if b < B + half - 1 else r[3])
    if wings:  # tips sweep up toward the blade
        for s in (-1, 1):
            cv.at(a + 2, B + s * (half + 1), r[1]); cv.at(a + 3, B + s * (half + 2), r[0])
    if gem:
        g = ramp(gem); cv.at(a, B, g[2]); cv.at(a + 1, B - 1 if (a + 1 + B - 1) % 2 == 0 else B + 1, g[0])

def grip(cv, wrap, a0, a1, B, wide=True):
    r = ramp(wrap)
    for a in range(a0, a1 + 1):
        for b in ((B, B + 1) if wide else (B,)):
            if (a + b) % 2: continue
            band = (a // 2) % 2
            cv.at(a, b, (r[1] if b == B else r[2]) if band else r[3])

def pommel(cv, metal, gem, a, B):
    r, g = ramp(metal), ramp(gem)
    for da, db, c in ((0, 0, g[2]), (-1, -1, g[1]), (-1, 1, r[3]), (-2, 0, r[2]), (1, -1, r[2]), (1, 1, r[3])):
        cv.at(a + da, B + db, c)
    cv.at(a, B - 2 if (a + B) % 2 == 0 else B, g[0])

# ------------------------------------------------------------------ hafted
def haft(cv, wood, a0, a1, B, banded=None):
    r = ramp(wood)
    for a in range(a0, a1 + 1):
        for b in (B, B + 1):
            if (a + b) % 2: continue
            col = r[1] if b == B else r[3]
            if (a * 7) % 5 == 0 and b == B: col = r[2]   # grain
            cv.at(a, b, col)
    if banded:
        t = ramp(banded)
        for a in (a0, a0 + 1):
            for b in (B, B + 1):
                if (a + b) % 2 == 0: cv.at(a, b, t[1] if b == B else t[3])

def hammer_head(cv, metal, trim, a0, a1, B, half, spike=False):
    r, t = ramp(metal), ramp(trim)
    for a in range(a0, a1 + 1):
        for b in range(B - half, B + half + 1):
            if (a + b) % 2: continue
            band = b in (B - 1, B, B + 1) and a in (a0 + 1, a0 + 2)
            if band: col = t[1] if b < B else t[2]
            elif a == a1: col = r[0] if b < B + half else r[1]
            elif b == B - half: col = r[1]
            elif b >= B + half - 1: col = r[3]
            elif a == a0: col = r[3]
            else: col = r[2]
            cv.at(a, b, col)
    if spike:
        cv.at(a1 + 1, B - 1, r[1]); cv.at(a1 + 2, B, r[0]); cv.at(a1 + 1, B + 1, r[2])

# ------------------------------------------------------------------ bows
def bow(look, pull, wood, grip_c, trim, string, bulge=3.6, recurve=False, fletch=(230, 226, 214, 255)):
    cv = Canvas()
    w, t, g = ramp(wood), ramp(trim), ramp(grip_c)
    k = 0.35 * pull
    tip1, tip2 = (2.0 + k, 1.0 + k), (14.0 - k, 13.0 - k)
    bulge += 0.25 * pull
    nx, ny = 1 / math.sqrt(2), -1 / math.sqrt(2)
    pts = []
    for i in range(121):
        s = i / 120
        bend = bulge * math.sin(math.pi * s)
        if recurve: bend -= 1.2 * (max(0, 0.12 - s) + max(0, s - 0.88)) / 0.12
        x = tip1[0] + (tip2[0] - tip1[0]) * s + nx * bend
        y = tip1[1] + (tip2[1] - tip1[1]) * s + ny * bend
        p = (round(x), round(y))
        if not pts or pts[-1][0] != p: pts.append((p, s))
    # pixel-perfect: drop L corners
    clean = []
    for i, (p, s) in enumerate(pts):
        if 0 < i < len(pts) - 1:
            a, c = pts[i - 1][0], pts[i + 1][0]
            if abs(a[0] - c[0]) == 1 and abs(a[1] - c[1]) == 1: continue
        clean.append((p, s))
    for (x, y), s in clean:
        mid = abs(s - 0.5)
        if mid < 0.08: col = g[1]
        elif mid < 0.12: col = t[1]
        elif mid > 0.44: col = t[1]
        else: col = w[1]
        cv.put(x, y, col)
    for (x, y), s in clean:
        mid = abs(s - 0.5)
        if 0.08 < s < 0.92:   # limb thickness on the inside (toward the string), thinning toward the tips
            for q in ((x - 1, y), (x, y + 1)):
                if q not in cv.px: cv.put(q[0], q[1], g[2] if mid < 0.08 else w[2])
        if 0.25 < s < 0.75 and mid >= 0.08:
            q = (x - 1, y + 1)
            if q not in cv.px: cv.put(q[0], q[1], w[3])
    img = cv.image()
    def free(p): return 0 <= p[0] < 16 and 0 <= p[1] < 16 and img.getpixel(p)[3] == 0
    s_col = mix((86, 84, 82, 255), string, 0.15)
    nock = (round(8 - 0.9 * pull), round(7 + 0.9 * pull))
    for e in (clean[0][0], clean[-1][0]):
        for p in line_pixels(e, nock):
            if free(p) or p == nock: img.putpixel(p, s_col)
    if pull:   # an arrow on the string, pointing out past the grip
        shaft, head = (150, 108, 66, 255), ramp((196, 202, 212, 255))
        length = 8 + pull
        for i in range(length):
            x, y = nock[0] + i, nock[1] - i
            if not (0 <= x < 16 and 0 <= y < 16): continue
            if i < 2: c = fletch if i == 0 else mix(fletch, (0, 0, 0), 0.2)
            elif i >= length - 1: c = head[0]
            elif i == length - 2: c = head[2]
            else: c = shaft
            img.putpixel((x, y), c)
        x, y = nock[0] + length - 2, nock[1] - (length - 2)
        for p in ((x - 1, y), (x, y + 1)):
            if 0 <= p[0] < 16 and 0 <= p[1] < 16: img.putpixel(p, head[3])
        if nock[0] - 1 >= 0: img.putpixel((nock[0] - 1, nock[1]), mix(fletch, (0, 0, 0), 0.35))
    # vanilla bows face the other way: limbs along the top and left, string from top right to bottom left,
    # arrow pointing top left. The held-item transforms expect that, so mirror.
    return img.transpose(Image.FLIP_LEFT_RIGHT)

# ------------------------------------------------------------------ the 15 weapons
def paint(set_id, kind, look):
    blade_c, grip_c, trim_c, gem_c = (hexc(look[k]) for k in ("blade", "grip", "trim", "gem"))
    tier = 3 if look.get("grand") else 2 if look.get("pattern") else 1
    cv = Canvas()
    B = 15  # the weapon's centre line: pixels with x + y == 15 lie on the main diagonal
    if kind == "longsword":
        if set_id == "trollhewn":       # tier 2: a bone cleaver that widens to a square, notched end
            r = ramp(blade_c)
            for a in range(-4, 12):
                w = 1 if a < 1 else 2
                lo = B - w - (1 if a >= 5 else 0)
                for b in range(lo, B + w + 1):
                    if (a + b) % 2: continue
                    notch = b == lo and a in (6, 10)
                    if notch: continue
                    col = r[0] if b == lo else r[3] if b == B + w else r[1] if b < B else r[2]
                    if a >= 10 and b > B: col = r[3]
                    cv.at(a, b, col)
            for a in (0, 4, 8):
                cv.at(a, B + 1 if (a + B + 1) % 2 == 0 else B, ramp(gem_c)[2])  # lashings
            guard(cv, trim_c, -6, B, 3)
            grip(cv, grip_c, -12, -7, B)
            pommel(cv, trim_c, gem_c, -13, B)
        elif tier == 3:
            blade(cv, blade_c, -3, 13, B, 1, taper=4, fuller=(-1, 7), edge_glow=None)
            guard(cv, trim_c, -5, B, 4, wings=True, gem=gem_c)
            grip(cv, grip_c, -11, -6, B)
            pommel(cv, trim_c, gem_c, -12, B)
        else:
            blade(cv, blade_c, -3, 12, B, 1, taper=4, fuller=(-1, 6))
            guard(cv, trim_c, -5, B, 3)
            grip(cv, grip_c, -11, -6, B)
            pommel(cv, trim_c, gem_c, -12, B)
    elif kind == "dagger":
        if set_id == "mirefang":
            blade(cv, blade_c, -1, 9, B, 1, taper=2, teeth=True, curve=0.8)
            guard(cv, trim_c, -3, B, 2)
        elif tier == 3:
            blade(cv, blade_c, -1, 10, B, 1, taper=3, curve=-0.9, edge_glow=mix(hexc(look["gem"]), WARM, 0.3))
            guard(cv, trim_c, -3, B, 3, wings=True, gem=gem_c)
        else:
            blade(cv, blade_c, -1, 9, B, 1, taper=3, fuller=(1, 5))
            guard(cv, trim_c, -3, B, 2)
        grip(cv, grip_c, -9, -4, B)
        pommel(cv, trim_c, gem_c, -10, B)
    elif kind == "hammer":
        haft(cv, grip_c, -14, 6, B, banded=trim_c)
        if tier == 2:   # shaleguard maul: a big slab
            hammer_head(cv, blade_c, trim_c, 3, 9, B, 4)
        elif tier == 3:
            hammer_head(cv, blade_c, trim_c, 3, 8, B, 4, spike=True)
            g = ramp(gem_c); cv.at(6, B - 1, g[1]); cv.at(6, B + 1, g[2]); cv.at(7, B, g[0])
            r = ramp(trim_c)
            for s in (-1, 1):  # wings off the head
                cv.at(4, B + s * 6, r[1]); cv.at(5, B + s * 7, r[0]); cv.at(3, B + s * 6, r[2])
        else:
            hammer_head(cv, blade_c, trim_c, 2, 8, B, 4)
    elif kind == "staff":
        haft(cv, grip_c, -14, 6, B, banded=trim_c)
        g, t = ramp(gem_c), ramp(trim_c)
        if tier == 1:   # hedge wand: a forked branch cradling a gem
            for a, b in ((7, B - 2), (8, B - 3), (9, B - 4), (7, B + 2), (8, B + 3), (9, B + 4)):
                cv.at(a, b, t[2] if b > B else t[1])
            for a, b, c in ((9, B, g[2]), (10, B - 1, g[1]), (10, B + 1, g[3]), (11, B, g[2]), (12, B - 1, g[0]), (8, B + 1, g[3])):
                cv.at(a, b, c)
        elif tier == 2:  # gloomspun: a tall crystal in claws
            for a, b in ((7, B - 3), (8, B - 4), (7, B + 3), (8, B + 4), (7, B - 1), (7, B + 1)):
                cv.at(a, b, t[3] if b > B else t[2])
            for a in range(8, 15):
                w = 2 if a < 12 else 1 if a < 14 else 0
                for b in range(B - w, B + w + 1):
                    if (a + b) % 2 == 0:
                        cv.at(a, b, g[0] if b == B - w else g[3] if b == B + w else g[1] if b < B else g[2])
        else:            # emberveil: a ring holding a burning gem
            ring = [(7, B - 2), (8, B - 3), (10, B - 3), (11, B - 2), (12, B - 1), (12, B + 1), (11, B + 2), (10, B + 3), (8, B + 3), (7, B + 2), (9, B - 4), (9, B + 4)]
            for a, b in ring:
                cv.at(a, b, t[1] if b < B else t[3])
            for a, b, c in ((9, B, g[1]), (8, B - 1, g[2]), (10, B - 1, g[0]), (10, B + 1, g[2]), (8, B + 1, g[3]), (11, B, g[1])):
                cv.at(a, b, c)
            f = ramp((255, 210, 90, 255))
            for a, b, c in ((13, B - 1, f[1]), (14, B, f[0]), (13, B + 1, g[2])):
                cv.at(a, b, c)
    return cv.image()

def paint_bow(set_id, look, pull):
    wood, grip_c, trim, string = (hexc(look[k]) for k in ("blade", "grip", "trim", "gem"))
    if set_id == "starfall":
        return bow(look, pull, mix(wood, hexc(look["base"]), 0.35), grip_c, trim, string, bulge=3.8)
    if set_id == "greenwood":
        return bow(look, pull, wood, grip_c, trim, string, bulge=3.9)
    return bow(look, pull, wood, grip_c, trim, string, bulge=3.6)
