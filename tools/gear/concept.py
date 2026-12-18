"""Class weapon icons (16x16) drawn from the owner's concept sheet, art/concept/gear/weapon-icons-tiers-1-3.png.

Columns of the sheet: sword (Warrior), bow (Archer), staff (Mage), crossed daggers (Assassin), hammer (Bastion).
Rows: tier 1 plain iron and wood, tier 2 green Naga serpent, tier 3 Hydra fire.
Every class weapon of a tier shares that row's colours (TIERS), so the held 3D models (held3d.py) match too.

Same layout as vanilla: handle bottom left, business end top right; bows have their limbs along the top and left.
Coordinates as in weapons.py: a = x - y runs along the weapon, b = x + y across it; B = 15 is the main diagonal.
Used by make_gear.py.
"""
import math

import weapons as W
from weapons import Canvas, blade, guard, grip, pommel, haft, hammer_head, mix, ramp

B = 15

# Colours picked from the concept sheet, one row per tier.
TIERS = {
    1: dict(steel=(198, 203, 210, 255), wood=(118, 80, 50, 255), leather=(96, 64, 40, 255), iron=(150, 155, 162, 255),
            gem=(170, 175, 182, 255), string=(204, 204, 196, 255), scale=None, flame=None),
    2: dict(steel=(132, 200, 156, 255), wood=(84, 66, 42, 255), leather=(44, 104, 62, 255), iron=(60, 136, 86, 255),
            gem=(60, 228, 96, 255), string=(96, 228, 112, 255), scale=(34, 92, 56, 255), flame=None),
    3: dict(steel=(244, 158, 62, 255), wood=(96, 50, 30, 255), leather=(84, 42, 26, 255), iron=(206, 110, 50, 255),
            gem=(255, 206, 70, 255), string=(255, 150, 60, 255), scale=None, flame=(255, 214, 96, 255)),
}


def look_colours(tier):
    """blade, grip, trim and gem for make_gear's LOOKS (and so for the held 3D models)."""
    t = TIERS[tier]
    hexs = lambda c: "#%02x%02x%02x" % c[:3]
    return dict(blade=hexs(t["steel"]), grip=hexs(t["leather"] if tier < 3 else t["wood"]), trim=hexs(t["iron"]), gem=hexs(t["gem"]))


def flames(cv, t, points):
    """Little licks of fire for tier 3: (x, y, 0 bright / 1 orange / 2 red)."""
    f = [mix(t["flame"], (255, 255, 230, 255), 0.3), t["flame"], (232, 92, 34, 255)]
    for x, y, k in points:
        cv.put(x, y, f[k])


def circle(cv, cx, cy, r0, r1, colour_at):
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - cx, y - cy)
            if r0 <= d <= r1:
                cv.put(x, y, colour_at(x, y, d))


# ------------------------------------------------------------------ sword (Warrior)
def sword(tier):
    t, cv = TIERS[tier], Canvas()
    if tier == 1:
        blade(cv, t["steel"], -3, 12, B, 1, taper=4, fuller=(-1, 6))
        guard(cv, t["iron"], -5, B, 3)
        grip(cv, t["leather"], -11, -6, B)
        pommel(cv, t["iron"], t["gem"], -12, B)
    elif tier == 2:
        blade(cv, t["steel"], -3, 12, B, 1, taper=4)
        s = ramp(t["scale"])
        for a in range(-2, 9):  # a serpent winding up the blade
            b = B - 1 if (a // 2) % 2 == 0 else B + 1
            if (a + b) % 2:
                b = B
            cv.at(a, b, s[2] if b != B else s[1])
        guard(cv, t["iron"], -5, B, 3, wings=True, gem=t["gem"])
        i = ramp(t["iron"])
        for sgn in (-1, 1):   # serpent heads curling back from the guard ends
            cv.at(-7, B + sgn * 5, i[2]); cv.at(-8, B + sgn * 4, i[3])
        grip(cv, t["leather"], -11, -6, B)
        pommel(cv, t["iron"], t["gem"], -12, B)
    else:
        blade(cv, t["steel"], -3, 13, B, 1, taper=4, fuller=(-1, 9), edge_glow=mix(t["flame"], (255, 255, 230, 255), 0.4))
        r = ramp(t["steel"])
        for a in (0, 3, 6):    # runes glowing in the fuller
            cv.at(a, B, t["flame"])
        guard(cv, t["iron"], -5, B, 3, wings=True, gem=t["gem"])
        grip(cv, t["leather"], -11, -6, B)
        pommel(cv, t["iron"], t["gem"], -12, B)
        flames(cv, t, [(2, 8, 1), (1, 7, 0), (8, 12, 1), (9, 13, 2)])   # fire licking off the guard ends
        _ = r
    return cv.image()


# ------------------------------------------------------------------ shared pixel helpers
def tones(tier):
    """Letters used by the hand-placed parts below."""
    t = TIERS[tier]
    s, i, w, g = ramp(t["steel"]), ramp(t["iron"]), ramp(t["wood"] if tier != 2 else t["leather"]), ramp(t["gem"])
    out = {"W": s[0], "w": s[1], "m": s[2], "n": s[3], "I": i[0], "i": i[1], "j": i[3], "H": w[1], "h": w[2], "k": w[3],
           "G": g[0], "g": g[1], "e": g[3], "O": ramp(t["wood"])[1], "Q": ramp(t["wood"])[3]}
    if t["scale"]:
        sc = ramp(t["scale"]); out.update({"s": mix(t["scale"], (150, 230, 150, 255), 0.45), "S": sc[2], "z": sc[3]})
    if t["flame"]:
        out.update({"F": mix(t["flame"], (255, 255, 230, 255), 0.35), "f": (255, 150, 48, 255), "r": (214, 76, 30, 255)})
    return out


def stamp(cv, tier, rows, dx=0, dy=0):
    c = tones(tier)
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".":
                cv.put(x + dx, y + dy, c[ch])


def shaft(cv, tier, x0, x1, bands=(), L=15, wood="H", dark="k"):
    """A 2-pixel shaft on the line x + y = L from x0 up to x1, with iron bands at the given x."""
    c = tones(tier)
    for x in range(x0, x1 + 1):
        lit, low = (c["I"], c["j"]) if x in bands else (c[wood], c[dark])
        cv.put(x, L - x, lit)
        cv.put(x + 1, L - x, low)


# ------------------------------------------------------------------ crossed daggers (Assassin)
def one_dagger(cv, tier):
    """One dagger on the line x + y = 13: pommel bottom left, point top right."""
    c = tones(tier)
    L = 13
    cv.put(0, 13, c["I"]); cv.put(1, 13, c["j"]); cv.put(0, 12, c["i"])          # pommel
    if tier == 2:
        cv.put(0, 13, c["G"])
    for x in (1, 2, 3):                                                        # wrapped grip
        cv.put(x, L - x, c["H"] if x % 2 else c["k"])
    guard = [(3, 8), (4, 9), (5, 10)]                                          # short guard across the line
    for k, (x, y) in enumerate(guard):
        cv.put(x, y, (c["I"], c["i"], c["j"])[k])
    if tier >= 2:                                                              # a claw curling up, a gem in the guard
        cv.put(3, 7, c["i"])
        cv.put(4, 9, c["g"])
    hook = tier >= 2                                                           # tiers 2-3: the point hooks over
    for x in range(5, 12):                                                     # blade
        y = L - x + (1 if hook and x == 11 else 0)
        cv.put(x, y, c["W"])
        cv.put(x + 1, y, c["n"] if x < 10 else c["m"])
    if tier == 3:
        for x in (6, 8):
            cv.put(x + 1, L - x, c["f"])                                       # glowing runes
    cv.put(12, L - 12 + (2 if hook else 0), c["w"])


def daggers(tier):
    front, back = Canvas(), Canvas()
    one_dagger(front, tier)
    one_dagger(back, tier)
    cv = Canvas()
    for (x, y), col in back.px.items():   # the second dagger, mirrored: handle bottom right, point top left
        cv.put(15 - x, y + 2, W.mix(col, (0, 0, 0), 0.12))
    for (x, y), col in front.px.items():
        cv.put(x, y + 2, col)
    return cv.image()


# ------------------------------------------------------------------ staff (Mage)
RING = ["..XXXX..",
        ".X....X.",
        "X..BB..X",
        "X..BB..X",
        ".X....X.",
        "..XXXX.."]


def staff(tier):
    c, cv = tones(tier), Canvas()
    if tier == 1:      # wood with iron bands; an iron ring with studs round a ball
        shaft(cv, tier, 1, 8, bands=(1, 5))
        head = {"X": None, "B": None}
        for y, row in enumerate(RING):
            for x, ch in enumerate(row):
                if ch == "X":
                    cv.put(8 + x, y, c["I"] if x + y < 6 else c["i"] if x + y < 9 else c["j"])
                elif ch == "B":
                    cv.put(8 + x, y, c["W"] if (x, y) == (3, 2) else c["w"] if x + y < 6 else c["m"])
        for x, y in ((11, 0), (12, 0), (15, 2), (15, 3), (8, 2), (8, 3)):  # studs
            cv.put(x, y, c["i"])
        _ = head
    elif tier == 2:    # a serpent coiled up the shaft, its coil round a green orb, head over the top
        shaft(cv, tier, 1, 8, wood="O", dark="Q")
        for x in (2, 6):               # the serpent's body crossing the shaft
            cv.put(x, 14 - x, c["s"]); cv.put(x + 2, 16 - x, c["S"])
        for y, row in enumerate(RING):
            for x, ch in enumerate(row):
                if ch == "X":
                    cv.put(8 + x, y + 1, c["s"] if x + y < 8 else c["S"])
                elif ch == "B":
                    cv.put(8 + x, y + 1, c["G"] if (x, y) == (3, 2) else c["g"] if x + y < 7 else c["e"])
        for x, y, ch in ((9, 0, "s"), (10, 0, "S"), (8, 1, "s"), (9, 1, "G")):   # serpent head with a bright eye
            cv.put(x, y, c[ch])
        cv.put(8, 0, (220, 60, 52, 255))                                            # tongue
    else:              # bronze prongs caging a fire orb, flames over the top
        shaft(cv, tier, 1, 8, bands=(1, 4, 7))
        for y, row in enumerate(RING):
            for x, ch in enumerate(row):
                if ch == "X" and y >= 1:
                    cv.put(8 + x, y + 1, c["I"] if x + y < 6 else c["i"] if x + y < 9 else c["j"])
                elif ch == "B":
                    cv.put(8 + x, y + 1, c["F"] if (x, y) == (3, 2) else c["G"] if x + y < 7 else c["g"])
        for x, y in ((9, 2), (12, 2)):
            cv.put(x, y, c["f"])
        for x, y, ch in ((10, 1, "f"), (11, 1, "F"), (12, 1, "F"), (13, 1, "f"), (11, 0, "f"), (12, 0, "r"), (14, 1, "r"), (9, 1, "r")):
            cv.put(x, y, c[ch])
    return cv.image()


# ------------------------------------------------------------------ hammer (Bastion)
def hammer(tier):
    """Haft on x + y = 15; the head is a block across it: 5 <= x - y <= 9 thick, 9 <= x + y <= 21 long."""
    c, cv = tones(tier), Canvas()
    shaft(cv, tier, 1, 9, bands=(1, 5) if tier != 2 else (1, 4, 7), wood="H" if tier != 2 else "h")
    for y in range(16):
        for x in range(16):
            a, b = x - y, x + y
            if not (5 <= a <= 9 and 9 <= b <= 21):
                continue
            cap = b <= 11 or b >= 19                        # iron caps on both striking faces
            if cap:
                col = c["I"] if a == 9 or b == 9 else c["j"] if a == 5 or b == 21 else c["i"]
            else:
                col = c["W"] if a == 9 else c["n"] if a == 5 else c["w"] if b < 15 else c["m"]
            cv.put(x, y, col)
    if tier == 1:
        for x, y in ((9, 2), (13, 6)):        # rivets on the caps
            cv.put(x, y, c["j"])
    elif tier == 2:                           # spikes off both faces, a serpent eye in the middle
        for x, y, ch in ((6, 1, "s"), (7, 0, "s"), (14, 8, "S"), (15, 9, "z"), (11, 1, "s"), (15, 4, "S")):
            cv.put(x, y, c[ch])
        cv.put(11, 4, c["G"]); cv.put(12, 4, c["g"])
    else:                                     # a fire core and flames off the top
        cv.put(11, 4, c["F"]); cv.put(12, 4, c["G"]); cv.put(11, 5, c["g"]); cv.put(12, 3, c["f"])
        for x, y, ch in ((9, 0, "f"), (10, 0, "F"), (15, 5, "f"), (15, 4, "r"), (8, 1, "r")):
            cv.put(x, y, c[ch])
    return cv.image()


# ------------------------------------------------------------------ bow (Archer)
def bow(tier, pull):
    """Vanilla layout: tips top right and bottom left, limbs bowing out to the top left, string between the tips."""
    c, t = tones(tier), TIERS[tier]
    wood = {1: ramp((168, 112, 64, 255)), 2: ramp((84, 170, 106, 255)), 3: ramp((246, 132, 50, 255))}[tier]
    cv = Canvas()
    k = 0.45 * pull
    tip1, tip2 = (13.0 - k, 1.0 + k), (1.0 + k, 13.0 - k)
    bulge = 3.7 + 0.3 * pull
    nx, ny = -1 / math.sqrt(2), -1 / math.sqrt(2)          # out toward the top left
    pts = []
    for i in range(161):
        s = i / 160
        bend = bulge * math.sin(math.pi * s)
        p = (round(tip1[0] + (tip2[0] - tip1[0]) * s + nx * bend), round(tip1[1] + (tip2[1] - tip1[1]) * s + ny * bend))
        if not pts or pts[-1][0] != p:
            pts.append((p, s))
    clean = [pts[0]] + [q for j, q in enumerate(pts[1:-1], 1)
                        if not (abs(pts[j - 1][0][0] - pts[j + 1][0][0]) == 1 and abs(pts[j - 1][0][1] - pts[j + 1][0][1]) == 1)] + [pts[-1]]
    for (x, y), s in clean:
        mid = abs(s - 0.5)
        col = c["H"] if mid < 0.07 else c["I"] if mid < 0.1 or mid > 0.45 else wood[1]
        cv.put(x, y, col)
    for (x, y), s in clean:            # thickness on the string side, thinning toward the tips
        if 0.1 < s < 0.9:
            for q in ((x + 1, y), (x, y + 1)):
                if q not in cv.px:
                    cv.put(q[0], q[1], c["k"] if abs(s - 0.5) < 0.07 else wood[2])
    if tier == 2:                      # serpent head on the top tip
        for x, y, ch in ((14, 0, "s"), (13, 0, "S"), (15, 0, "S"), (14, 1, "G")):
            cv.put(x, y, c[ch])
    if tier == 3:                      # the limbs burn at the tips
        for x, y, ch in ((14, 0, "F"), (12, 0, "f"), (0, 14, "f"), (2, 15, "r"), (1, 15, "F")):
            cv.put(x, y, c[ch])
    img = cv.image()
    string = t["string"]
    nock = (7 + pull, 7 + pull)
    for end in (clean[0][0], clean[-1][0]):
        for p in W.line_pixels(end, nock):
            if p in (clean[0][0], clean[-1][0]):
                continue
            img.putpixel(p, string)
    if pull:                           # an arrow on the string, pointing out past the grip
        shaft_c, head = (160, 116, 70, 255), ramp((200, 206, 214, 255))
        length = 8 + pull
        for i in range(length):
            x, y = nock[0] - i, nock[1] - i
            if 0 <= x < 16 and 0 <= y < 16:
                img.putpixel((x, y), (236, 232, 220, 255) if i < 2 else head[0] if i == length - 1 else head[2] if i == length - 2 else shaft_c)
    return img


def paint(tier, kind):
    return {"longsword": sword, "dagger": daggers, "staff": staff, "hammer": hammer}[kind](tier)


def paint_bow(tier, pull):
    return bow(tier, pull)
