"""Rideable mount models (GeckoLib), painted in code after the Draft mount list (project file mounts/gemini-prompts.md).

  python3 tools/mounts/make_mounts.py

Writes geo/entity/mount_<name>.geo.json, animations/entity/mount_<name>.animation.json and
textures/entity/mount_<name>.png into src/main/resources/assets/kingdom_core/.

Every mount has the bones root, body, head, the four legs (front_right, front_left, back_right, back_left) and a
tail, a saddle on top of the body, and three animations: idle, walk (legs swing) and run (a faster, bigger gallop).
The saddle's top is at SEAT_Y pixels (the rider sits there; MountEntity's passenger height must match).
"""
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "enemies"))
sys.path.insert(0, os.path.join(HERE, "..", "skins"))
import make_enemies as me  # noqa: E402
from make_skins import hexc, shade  # noqa: E402

# Seat height in pixels for each mount (top of the saddle). Mounts.java uses these / 16 as the passenger height.
SEATS = {}


def solid(*cols, jitter=0.12, speck=None, n=6):
    top = hexc(cols[0])
    side = hexc(cols[1] if len(cols) > 1 else cols[0])

    def fn(geo, f):
        for name, r in f.items():
            c = top if name == "top" else shade(side, 0.72) if name == "bottom" else side
            geo.fill(r, c, jitter)
            if speck:
                geo.speckle(r, hexc(speck), max(1, r[2] * r[3] // n))
    return fn


def striped(base, stripe, every=3, jitter=0.08):
    """Side faces get vertical stripes (desert cloth, ram's bell strap)."""
    def fn(geo, f):
        for name, (x, y, w, h) in f.items():
            geo.fill((x, y, w, h), hexc(base), jitter)
            if name != "bottom":
                for i in range(x, x + w, every):
                    geo.fill((i, y, 1, h), hexc(stripe), 0.04)
    return fn


def with_eyes(paint, eye, y=2, gap=1, size=1):
    def fn(geo, f):
        paint(geo, f)
        x, yy, w, h = f["north"]
        for ex in (x + gap, x + w - gap - size):
            geo.fill((ex, yy + y, size, size), hexc(eye), 0)
            if size > 1:
                geo.fill((ex + (size - 1 if ex < x + w // 2 else 0), yy + y + size - 1, 1, 1), hexc("101010"), 0)
    return fn


def saddle(g, body, top_y, z0, length, width, leather="6a4024", dark="4a2a16", trim="c8a040", blanket=None):
    """A leather saddle on the body's back: blanket, seat, raised front and back, stirrup straps down both sides."""
    half = width / 2
    if blanket:
        g.cube(body, (-half - 0.5, top_y, z0 - 1), (width + 1, 1, length + 2), blanket)
    seat_y = top_y + (1 if blanket else 0)
    g.cube(body, (-half + 0.5, seat_y, z0), (width - 1, 1, length), solid(leather, leather, speck=dark, n=10))
    g.cube(body, (-half + 1, seat_y + 1, z0), (width - 2, 2, 2), solid(dark, leather))            # pommel (front)
    g.cube(body, (-half + 1, seat_y + 1, z0 + length - 2), (width - 2, 2, 2), solid(dark, leather))  # cantle (back)
    for side in (-1, 1):
        x = half if side > 0 else -half - 1
        g.cube(body, (x, seat_y - 6, z0 + length / 2 - 1), (1, 7, 1), solid(dark))               # strap
        g.cube(body, (x - (0 if side > 0 else 0), seat_y - 7, z0 + length / 2 - 1.5), (1, 1, 2), solid(trim))  # stirrup
    return seat_y + 1


def quad_anims(walk=0.9, run=0.5, leg=30, run_leg=48, tail=True, extra_idle=None, neck=None):
    legs = {"front_right": 0, "back_left": 0, "front_left": 3.14159, "back_right": 3.14159}
    wb = {b: {"rotation": me.swing(walk, leg, p)} for b, p in legs.items()}
    rb = {b: {"rotation": me.swing(run, run_leg, p + (0.6 if b.startswith("back") else 0))} for b, p in legs.items()}
    rb["body"] = {"rotation": me.swing(run, 4, 0, 0)}
    head = neck or "head"
    wb[head] = {"rotation": me.swing(walk, 4, 0.5)}
    rb[head] = {"rotation": me.swing(run, 7, 0.5)}
    if tail:
        wb["tail"] = {"rotation": me.swing(walk, 10, 0, 1)}
        rb["tail"] = {"rotation": me.swing(run, 6, 0, 0, (15, 0, 0))}
    idle = {head: {"rotation": me.swing(3.0, 3)}, "body": {"position": me.swing(3.0, 0.3, 0, 1)}}
    if tail:
        idle["tail"] = {"rotation": me.swing(3.0, 8, 0, 1)}
    if extra_idle:
        idle.update(extra_idle)
    return {
        "idle": {"loop": True, "animation_length": 3.0, "bones": idle},
        "walk": {"loop": True, "animation_length": walk, "bones": wb},
        "run": {"loop": True, "animation_length": run, "bones": rb},
    }


def legs(g, root, top, w, d, positions, paint, hoof=None):
    for name, x, z in positions:
        b = g.bone(name, (x + w / 2, top, z + d / 2), root)
        g.cube(b, (x, 0, z), (w, top, d), paint)
        if hoof:
            g.cube(b, (x, 0, z), (w, 2, d), hoof, 0.25)


# --------------------------------------------------------------------------- Moss Wolf

def make_moss_wolf():
    g = me.Geo("mount_moss_wolf", 128, 128, 301)
    fur = solid("6a7662", "5e6a58", speck="3e463c")
    belly = solid("8a9480", "7a846e")
    moss = solid("5a8a2e", "4a7a2a", speck="7aaa3a")
    flower = solid("f0e8e0")
    mush = solid("c83a2a", "b02a20", speck="f0e8e0", n=3)
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 16, 0), root)
    g.cube(body, (-5, 12, -12), (10, 9, 24), fur)
    g.cube(body, (-4, 11, -10), (8, 1, 20), belly)
    g.cube(body, (-5.5, 17, -14), (11, 6, 8), moss, 0.2)            # mossy mane over the shoulders
    g.cube(body, (-3, 23, -12), (2, 1, 2), flower)
    g.cube(body, (3, 21, -10), (2, 2, 2), mush)
    g.cube(body, (-5.5, 18, 6), (11, 3, 6), moss)                      # moss on the haunches
    seat = saddle(g, body, 21, -5, 10, 10, leather="5a3a1e", dark="3a2614", trim="7aaa3a",
                  blanket=solid("4a7a2a", "3a6a22", speck="8ab84a"))
    head = g.bone("head", (0, 19, -13), body)
    g.cube(head, (-4.5, 15, -21), (9, 8, 8), with_eyes(fur, "f0c020", 2, 1, 2))
    g.cube(head, (-2.5, 15, -26), (5, 4, 5), solid("4a5246", speck="2a2e28"))
    g.cube(head, (-1, 18, -27), (2, 1, 1), solid("1a1a1a"))           # nose
    g.cube(head, (-4, 23, -16), (3, 3, 2), fur)                         # ears
    g.cube(head, (1, 23, -16), (3, 3, 2), fur)
    legs(g, root, 12, 4, 4, (("front_right", -5, -10), ("front_left", 1, -10), ("back_right", -5, 6), ("back_left", 1, 6)), fur)
    tail = g.bone("tail", (0, 19, 12), body, rotation=(-35, 0, 0))
    g.cube(tail, (-2, 17, 12), (4, 4, 11), moss)
    g.write(quad_anims(0.8, 0.45, 32, 50))
    SEATS["moss_wolf"] = seat
    return g.img


# --------------------------------------------------------------------------- Thorn Boar

def make_thorn_boar():
    g = me.Geo("mount_thorn_boar", 128, 128, 302)
    hide = solid("5a3a26", "4e3220", speck="3a2418")
    bristle = solid("3a2418", "2e1c12")
    thorn = solid("7a5a3a", "5a4a2a")
    tusk = solid("f0e8d0", "e0d8c0")
    iron = solid("8a8a90", "6a6a70", speck="4a4a50")
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 14, 0), root)
    g.cube(body, (-7, 10, -12), (14, 12, 24), hide)
    g.cube(body, (-1.5, 22, -12), (3, 2, 6), bristle)                   # bristle ridge in front of the saddle
    g.cube(body, (-1.5, 22, 7), (3, 2, 5), bristle)
    for tx, tz, th in ((-1, -11, 6), (1, -8, 5), (-2, 8, 5), (1, 10, 6), (0, 4, 3)):  # brambles, front and back only
        g.cube(body, (tx, 22, tz), (1, th, 1), thorn)
    seat = saddle(g, body, 22, -5, 11, 12, leather="4a3022", dark="2a1a10", trim="a8a8b0",
                  blanket=solid("8a2a22", "7a2018", speck="c8a040", n=8))
    for z in (-4, 0, 4):                                                 # iron studs
        g.cube(body, (-6.5 if z else -6.5, 20, z), (1, 1, 1), iron)
        g.cube(body, (5.5, 20, z), (1, 1, 1), iron)
    head = g.bone("head", (0, 17, -12), body)
    g.cube(head, (-5.5, 11, -20), (11, 10, 8), with_eyes(hide, "f0d020", 3, 2, 1))
    g.cube(head, (-3.5, 11, -24), (7, 5, 4), solid("7a4e3a", "6a4232"))
    g.cube(head, (-2, 13, -24.5), (1, 1, 1), solid("1a1010"))
    g.cube(head, (1, 13, -24.5), (1, 1, 1), solid("1a1010"))
    g.cube(head, (-5.5, 21, -20), (11, 2, 6), iron)                      # spiked brow plate
    for x in (-4, -1, 2):
        g.cube(head, (x + 0.5, 23, -18), (1, 2, 1), iron)
    for side in (-1, 1):                                                  # curved tusks
        x = 3.5 if side > 0 else -4.5
        g.cube(head, (x, 12, -24), (1, 5, 1), tusk)
        g.cube(head, (x, 16, -25), (1, 1, 2), tusk)
    g.cube(head, (-6, 18, -15), (2, 3, 1), hide)                         # ears
    g.cube(head, (4, 18, -15), (2, 3, 1), hide)
    legs(g, root, 10, 5, 5, (("front_right", -7, -10), ("front_left", 2, -10), ("back_right", -7, 5), ("back_left", 2, 5)),
         hide, hoof=solid("2a1a10"))
    tail = g.bone("tail", (0, 20, 12), body, rotation=(30, 0, 0))
    g.cube(tail, (-0.5, 13, 12), (1, 7, 1), bristle)
    g.write(quad_anims(0.7, 0.4, 28, 45))
    SEATS["thorn_boar"] = seat
    return g.img


# --------------------------------------------------------------------------- Ridge Ram

def make_ridge_ram():
    g = me.Geo("mount_ridge_ram", 128, 128, 303)
    wool = solid("ece4d4", "e0d8c6", speck="c8bea8", n=4)
    face = solid("8a7a6a", "7a6a5a", speck="5a4a3a")
    horn = solid("8a8680", "6e6a64", speck="4a4844", n=4)
    hoof = solid("2a2622")
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 18, 0), root)
    g.cube(body, (-6, 13, -11), (12, 11, 22), wool, 0.3)
    seat = saddle(g, body, 24, -5, 10, 11, leather="6a4024", dark="4a2a16", trim="d8b040",
                  blanket=solid("8a2a2a", "7a2222", speck="d8c8a0", n=8))
    g.cube(body, (-1, 14, -12), (2, 2, 1), solid("d8b040"))              # brass bell
    g.cube(body, (-0.5, 13, -12.5), (1, 1, 1), solid("a88020"))
    head = g.bone("head", (0, 22, -11), body)
    g.cube(head, (-3.5, 17, -19), (7, 8, 8), with_eyes(face, "e0c040", 3, 1, 1))
    g.cube(head, (-2.5, 17, -21), (5, 4, 2), face)
    g.cube(head, (-4, 23, -16), (8, 3, 5), wool)                         # wool cap
    for side in (-1, 1):                                                  # big curled horns
        b = g.bone("horn_l" if side > 0 else "horn_r", (side * 4, 24, -14), head)
        x = 3.5 if side > 0 else -6.5
        g.cube(b, (x, 22, -15), (3, 3, 5), horn)
        g.cube(b, (x + side * 1.5, 18, -11), (3, 5, 3), horn)
        g.cube(b, (x + side * 1.5, 15, -15), (3, 3, 4), horn)
        g.cube(b, (x + side * 1, 16, -17), (2, 2, 2), horn)
    legs(g, root, 13, 3, 3, (("front_right", -5, -9), ("front_left", 2, -9), ("back_right", -5, 6), ("back_left", 2, 6)),
         face, hoof=hoof)
    tail = g.bone("tail", (0, 22, 11), body, rotation=(20, 0, 0))
    g.cube(tail, (-1.5, 18, 11), (3, 4, 2), wool)
    g.write(quad_anims(0.85, 0.45, 26, 44))
    SEATS["ridge_ram"] = seat
    return g.img


# --------------------------------------------------------------------------- Dune Strider

def make_dune_strider():
    g = me.Geo("mount_dune_strider", 128, 128, 304)
    scale = solid("d88a3a", "c87a30", speck="7a4a1a", n=5)
    band = solid("6a3a1a", "5a3014")
    belly = solid("f0d8a0", "e0c890")
    frill = solid("e0a040", "c86a2a", speck="8a2a1a", n=4)
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 20, 0), root)
    g.cube(body, (-4.5, 16, -11), (9, 7, 22), scale)
    g.cube(body, (-4, 15, -10), (8, 1, 20), belly)
    for z in (-9, 5, 9):
        g.cube(body, (-4.5, 17, z), (9, 6, 1), band, 0.25)
    seat = saddle(g, body, 23, -4, 9, 9, leather="7a4a22", dark="4a2a12", trim="e0d0a0",
                  blanket=striped("e8d8b0", "a83a2a", 2))
    g.cube(body, (5, 18, -2), (2, 4, 3), solid("8a6a3a", "6a4a2a"))        # water skins
    g.cube(body, (-7, 18, -2), (2, 4, 3), solid("8a6a3a", "6a4a2a"))
    neck = g.bone("neck", (0, 21, -11), body, rotation=(-18, 0, 0))
    g.cube(neck, (-2, 19, -17), (4, 5, 7), scale)
    head = g.bone("head", (0, 24, -18), neck)
    g.cube(head, (-3, 21, -26), (6, 5, 8), with_eyes(scale, "40d0f0", 1, 0, 1))
    g.cube(head, (-2, 21, -29), (4, 3, 3), scale)
    g.cube(head, (-5, 22, -19), (10, 6, 1), frill)                        # neck frill
    legs(g, root, 16, 3, 3, (("front_right", -5, -9), ("front_left", 2, -9), ("back_right", -5, 6), ("back_left", 2, 6)),
         scale, hoof=solid("3a2414"))
    t1 = g.bone("tail", (0, 20, 11), body, rotation=(15, 0, 0))
    g.cube(t1, (-2, 18, 11), (4, 4, 10), scale)
    t2 = g.bone("tail2", (0, 19, 21), t1)
    g.cube(t2, (-1, 18.5, 21), (2, 2, 12), band)
    anims = quad_anims(0.7, 0.36, 34, 55, neck="neck")
    for a in ("idle", "walk", "run"):
        anims[a]["bones"]["tail2"] = {"rotation": me.swing(anims[a]["animation_length"], 14, 0.9, 1)}
    g.write(anims)
    SEATS["dune_strider"] = seat
    return g.img


MAKERS = {"moss_wolf": make_moss_wolf, "thorn_boar": make_thorn_boar, "ridge_ram": make_ridge_ram, "dune_strider": make_dune_strider}

if __name__ == "__main__":
    for name, fn in MAKERS.items():
        fn()
    for name, seat in SEATS.items():
        print(f"mount_{name}: seat at {seat} px = {seat / 16:.3f} blocks")
