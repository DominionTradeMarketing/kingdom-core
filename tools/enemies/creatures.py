"""Batch 2b creature models (GeckoLib), painted from the round 2 concept art and the kingdoms moss wolf / thorn boar sheet.

Called by make_enemies.py. Every model has idle, walk and attack animations; a few have an extra one
(dune_burrower: hidden, night_bat / marsh_wisp: their idle is a hover).
"""
from make_skins import hexc, shade  # noqa: F401
import make_enemies as me


def solid(*cols, jitter=0.12, speck=None):
    """Paint fn: top face cols[0], sides cols[1] (or cols[0]), bottom darker. Optional speckle colour."""
    top = hexc(cols[0])
    side = hexc(cols[1] if len(cols) > 1 else cols[0])

    def fn(geo, f):
        for name, r in f.items():
            c = top if name == "top" else shade(side, 0.75) if name == "bottom" else side
            geo.fill(r, c, jitter)
            if speck:
                geo.speckle(r, hexc(speck), max(1, r[2] * r[3] // 6))
    return fn


def eyes_on(paint, eye, y=2, gap=None, size=1):
    """Wraps a paint fn: two glowing eyes on the north (front) face."""
    def fn(geo, f):
        paint(geo, f)
        x, yy, w, h = f["north"]
        g = gap if gap is not None else max(1, w // 4)
        for ex in (x + g, x + w - g - size):
            geo.fill((ex, yy + y, size, size), hexc(eye), 0)
    return fn


def quad_anims(walk_len=0.8, leg=32, tail=True, extra_attack=None):
    legs = {"front_right": 0, "back_left": 0, "front_left": 3.14159, "back_right": 3.14159}
    walk = {b: {"rotation": me.swing(walk_len, leg, p)} for b, p in legs.items()}
    if tail:
        walk["tail"] = {"rotation": me.swing(walk_len, 12, 0, 1)}
    anims = {
        "idle": {"loop": True, "animation_length": 2.5, "bones": {
            "head": {"rotation": me.swing(2.5, 3)},
            **({"tail": {"rotation": me.swing(2.5, 8, 0, 1)}} if tail else {}),
        }},
        "walk": {"loop": True, "animation_length": walk_len, "bones": walk},
        "attack": {"loop": False, "animation_length": 0.5, "bones": extra_attack or {
            "head": {"rotation": {"0.0": [0, 0, 0], "0.15": [-25, 0, 0], "0.3": [20, 0, 0], "0.5": [0, 0, 0]}},
        }},
    }
    return anims


def make_moss_wolf():
    g = me.Geo("moss_wolf", 128, 64, 71)
    fur = solid("5e6a58", "586254", speck="3e463c")
    moss = solid("5a8a2e", "4a7a2a", speck="7aaa3a")
    flower = solid("f0e8e0")
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 12, 0), root)
    g.cube(body, (-4, 9, -8), (8, 8, 16), fur)
    g.cube(body, (-5, 15, -9), (10, 3, 10), moss, 0.1)              # mossy mane and back
    g.cube(body, (-4, 17, -6), (2, 1, 2), flower)
    g.cube(body, (1, 17, -2), (2, 1, 2), flower)
    head = g.bone("head", (0, 15, -8), body)
    g.cube(head, (-3.5, 12, -14), (7, 7, 6), eyes_on(fur, "50f050", 2, 1, 2))
    g.cube(head, (-2, 12, -18), (4, 3, 4), solid("4a5246", speck="2a2e28"))
    g.cube(head, (-3, 19, -11), (2, 2, 1), fur)
    g.cube(head, (1, 19, -11), (2, 2, 1), fur)
    for name, x, z in (("front_right", -4, -6), ("front_left", 1, -6), ("back_right", -4, 5), ("back_left", 1, 5)):
        b = g.bone(name, (x + 1.5, 10, z + 1.5), root)
        g.cube(b, (x, 0, z), (3, 10, 3), fur)
    tail = g.bone("tail", (0, 15, 8), body, rotation=(-40, 0, 0))
    g.cube(tail, (-1.5, 14, 8), (3, 3, 9), moss)
    g.write(quad_anims(0.7, 35))
    return g.img


def make_thorn_boar():
    g = me.Geo("thorn_boar", 128, 64, 72)
    hide = solid("5a3a26", "4e3220", speck="3a2418")
    thorn = solid("7a5a3a", "6a4a2a")
    tusk = solid("e8e0c8")
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 10, 0), root)
    g.cube(body, (-6, 7, -9), (12, 10, 18), hide)
    for tx, tz, th in ((-3, -6, 5), (1, -3, 6), (-2, 1, 4), (3, 4, 5), (-4, 5, 3), (0, -8, 4)):
        g.cube(body, (tx, 17, tz), (1, th, 1), thorn)                # thorny sticks on the back
    head = g.bone("head", (0, 13, -9), body)
    g.cube(head, (-4.5, 8, -16), (9, 8, 7), eyes_on(hide, "e0d020", 2, 1))
    g.cube(head, (-2.5, 8, -19), (5, 4, 3), solid("7a4e3a", "6a4232"))
    g.cube(head, (-5, 9, -18), (1, 4, 1), tusk)
    g.cube(head, (4, 9, -18), (1, 4, 1), tusk)
    for name, x, z in (("front_right", -6, -8), ("front_left", 2, -8), ("back_right", -6, 4), ("back_left", 2, 4)):
        b = g.bone(name, (x + 2, 7, z + 2), root)
        g.cube(b, (x, 0, z), (4, 7, 4), hide)
    tail = g.bone("tail", (0, 15, 9), body, rotation=(30, 0, 0))
    g.cube(tail, (-0.5, 9, 9), (1, 6, 1), hide)
    g.write(quad_anims(0.6, 30, extra_attack={
        "head": {"rotation": {"0.0": [0, 0, 0], "0.15": [25, 0, 0], "0.3": [-30, 0, 0], "0.5": [0, 0, 0]}},
    }))
    return g.img


def make_dune_scorpion():
    g = me.Geo("dune_scorpion", 128, 64, 73)
    shell = solid("d8b878", "c0a060", speck="a08448")
    sting = solid("5a2a6a", "4a2058")
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 6, 0), root)
    g.cube(body, (-6, 4, -8), (12, 5, 16), eyes_on(shell, "202020", 1, 3))
    legs = []
    for i, z in enumerate((-5, 0, 5)):
        for side, x in (("r", -6), ("l", 6)):
            name = f"leg_{side}{i}"
            b = g.bone(name, (x, 6, z), root, rotation=(0, 0, 30 if side == "r" else -30))
            g.cube(b, (x - 6 if side == "r" else x, 5, z - 1), (6, 1, 2), shell)
            legs.append((name, i))
    for side, x in (("pincer_r", -7), ("pincer_l", 3)):
        b = g.bone(side, (x + 2, 6, -8), body)
        g.cube(b, (x, 5, -14), (4, 3, 6), shell)
        g.cube(b, (x, 5, -17), (4, 2, 3), solid("b89858"))
    t1 = g.bone("tail", (0, 8, 8), body, rotation=(50, 0, 0))
    g.cube(t1, (-1.5, 7, 8), (3, 3, 7), shell)
    t2 = g.bone("tail2", (0, 8, 15), t1, rotation=(50, 0, 0))
    g.cube(t2, (-1.5, 7, 15), (3, 3, 6), shell)
    t3 = g.bone("stinger", (0, 8, 21), t2, rotation=(60, 0, 0))
    g.cube(t3, (-1, 7, 21), (2, 2, 4), sting)
    walk = {n: {"rotation": me.swing(0.5, 18, i * 2.1 + (0 if n[4] == "r" else 3.14), 1)} for n, i in legs}
    anims = {
        "idle": {"loop": True, "animation_length": 2.0, "bones": {"tail": {"rotation": me.swing(2.0, 6, 0, 0, (50, 0, 0))}}},
        "walk": {"loop": True, "animation_length": 0.5, "bones": walk},
        "attack": {"loop": False, "animation_length": 0.6, "bones": {
            "tail": {"rotation": {"0.0": [50, 0, 0], "0.2": [20, 0, 0], "0.35": [95, 0, 0], "0.6": [50, 0, 0]}},
            "pincer_r": {"rotation": {"0.0": [0, 0, 0], "0.2": [0, -25, 0], "0.6": [0, 0, 0]}},
            "pincer_l": {"rotation": {"0.0": [0, 0, 0], "0.2": [0, 25, 0], "0.6": [0, 0, 0]}},
        }},
    }
    g.write(anims)
    return g.img


def make_thornling():
    g = me.Geo("thornling", 64, 64, 74)
    bush = solid("4a8a2e", "3e7a26", speck="2a5a1a")
    twig = solid("6a4a2a")
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 4, 0), root)
    g.cube(body, (-5, 4, -5), (10, 9, 10), eyes_on(bush, "e02020", 3, 2))
    for tx, ty, tz in ((-6, 8, 0), (5, 9, -2), (-2, 13, -1), (1, 12, 3), (0, 7, -6)):
        g.cube(body, (tx, ty, tz), (1, 1, 1), solid("a8c070"))     # thorns poking out
    for name, x in (("front_right", -3), ("front_left", 1)):
        b = g.bone(name, (x + 1, 4, 0), root)
        g.cube(b, (x, 0, -1), (2, 4, 2), twig)
    anims = {
        "idle": {"loop": True, "animation_length": 1.5, "bones": {"body": {"position": me.swing(1.5, 0.5, 0, 1)}}},
        "walk": {"loop": True, "animation_length": 0.4, "bones": {
            "front_right": {"rotation": me.swing(0.4, 40)}, "front_left": {"rotation": me.swing(0.4, -40)},
            "body": {"rotation": me.swing(0.4, 6, 0, 2)}}},
        "attack": {"loop": False, "animation_length": 0.4, "bones": {
            "body": {"rotation": {"0.0": [0, 0, 0], "0.2": [-25, 0, 0], "0.4": [0, 0, 0]}}}},
    }
    g.write(anims)
    return g.img


def make_marsh_wisp():
    g = me.Geo("marsh_wisp", 64, 32, 75)
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 8, 0), root)
    g.cube(body, (-3, 5, -3), (6, 6, 6), eyes_on(solid("d0fff0", "b0f0e0", jitter=0.05), "40806a", 2, 1))
    g.cube(body, (-4, 4, -4), (8, 8, 8), solid("80e0c0", jitter=0.05), 0.2)
    for i, (x, z) in enumerate(((-1, -1), (0, 1))):
        g.cube(body, (x, 2, z), (1, 2, 1), solid("a0f0d8"))         # trailing wisps
    hover = {"body": {"position": me.swing(2.0, 1.5, 0, 1), "rotation": me.swing(2.0, 10, 0, 1)}}
    anims = {
        "idle": {"loop": True, "animation_length": 2.0, "bones": hover},
        "walk": {"loop": True, "animation_length": 2.0, "bones": hover},
        "attack": {"loop": False, "animation_length": 0.4, "bones": {
            "body": {"scale": {"0.0": [1, 1, 1], "0.2": [1.4, 1.4, 1.4], "0.4": [1, 1, 1]}}}},
    }
    g.write(anims)
    return g.img


def make_mire_grabber():
    g = me.Geo("mire_grabber", 128, 64, 76)
    mud = solid("6a5236", "5a4430", speck="3a2c1e")
    claw = solid("2a2018")
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 0, 0), root)
    g.cube(body, (-7, 0, -6), (14, 7, 12), mud)
    g.cube(body, (-5, 7, -4), (10, 5, 8), eyes_on(mud, "f0e040", 1, 2))
    for name, x in (("right_arm", -7), ("left_arm", 4)):
        b = g.bone(name, (x + 1.5, 9, -3), body, rotation=(-70, 0, 0))
        g.cube(b, (x, 9, -4), (3, 16, 3), mud)
        g.cube(b, (x - 0.5, 25, -4.5), (4, 3, 4), claw)
    anims = {
        "idle": {"loop": True, "animation_length": 3.0, "bones": {
            "right_arm": {"rotation": me.swing(3.0, 8, 0, 0, (-70, 0, 0))},
            "left_arm": {"rotation": me.swing(3.0, 8, 1.5, 0, (-70, 0, 0))}}},
        "walk": {"loop": True, "animation_length": 1.2, "bones": {
            "body": {"rotation": me.swing(1.2, 5, 0, 2)},
            "right_arm": {"rotation": me.swing(1.2, 25, 0, 0, (-70, 0, 0))},
            "left_arm": {"rotation": me.swing(1.2, -25, 0, 0, (-70, 0, 0))}}},
        "attack": {"loop": False, "animation_length": 0.6, "bones": {
            "right_arm": {"rotation": {"0.0": [-70, 0, 0], "0.2": [-130, 0, 15], "0.45": [-40, 0, -10], "0.6": [-70, 0, 0]}},
            "left_arm": {"rotation": {"0.0": [-70, 0, 0], "0.2": [-130, 0, -15], "0.45": [-40, 0, 10], "0.6": [-70, 0, 0]}}}},
    }
    g.write(anims)
    return g.img


def make_cliff_harpy():
    g = me.Geo("cliff_harpy", 128, 64, 77)
    skin = solid("d8b090", "c8a080")
    feather = solid("7a6a58", "6a5a48", speck="4a3e30")
    hair = solid("2a2018", "1a1410")
    talon = solid("c8a040")
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 12, 0), root)
    g.cube(body, (-4, 12, -2), (8, 10, 4), feather)
    head = g.bone("head", (0, 22, 0), body)
    g.cube(head, (-3.5, 22, -3.5), (7, 7, 7), eyes_on(skin, "e0a020", 3, 1))
    g.cube(head, (-4, 25, -1), (8, 5, 6), hair, 0.2)
    for name, x, sign in (("right_wing", -4, -1), ("left_wing", 4, 1)):
        b = g.bone(name, (x, 21, 0), body)
        g.cube(b, (x - 14 if sign < 0 else x, 11, -1), (14, 10, 1), feather)
    for name, x in (("right_leg", -3), ("left_leg", 1)):
        b = g.bone(name, (x + 1, 12, 0), root)
        g.cube(b, (x, 3, -1), (2, 9, 2), feather)
        g.cube(b, (x - 0.5, 0, -2), (3, 3, 3), talon)
    flap = {"right_wing": {"rotation": me.swing(0.6, 30, 0, 2)}, "left_wing": {"rotation": me.swing(0.6, -30, 0, 2)}}
    anims = {
        "idle": {"loop": True, "animation_length": 0.6, "bones": flap},
        "walk": {"loop": True, "animation_length": 0.6, "bones": {**flap,
                 "right_leg": {"rotation": me.swing(0.6, 20)}, "left_leg": {"rotation": me.swing(0.6, -20)}}},
        "attack": {"loop": False, "animation_length": 0.5, "bones": {
            "right_leg": {"rotation": {"0.0": [0, 0, 0], "0.2": [-70, 0, 0], "0.5": [0, 0, 0]}},
            "left_leg": {"rotation": {"0.0": [0, 0, 0], "0.2": [-70, 0, 0], "0.5": [0, 0, 0]}}}},
    }
    g.write(anims)
    return g.img


def make_night_bat():
    g = me.Geo("night_bat", 64, 32, 78)
    fur = solid("1e1a1e", "161216")
    wing = solid("2a2228", "221a20")
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 6, 0), root)
    g.cube(body, (-2, 4, -2), (4, 4, 4), eyes_on(fur, "e02020", 1, 0))
    g.cube(body, (-2, 8, -1), (1, 1, 1), fur)
    g.cube(body, (1, 8, -1), (1, 1, 1), fur)
    for name, x, sign in (("right_wing", -2, -1), ("left_wing", 2, 1)):
        b = g.bone(name, (x, 7, 0), body)
        g.cube(b, (x - 7 if sign < 0 else x, 6, -2), (7, 1, 5), wing)
    flap = {"right_wing": {"rotation": me.swing(0.25, 45, 0, 2)}, "left_wing": {"rotation": me.swing(0.25, -45, 0, 2)}}
    anims = {
        "idle": {"loop": True, "animation_length": 0.25, "bones": flap},
        "walk": {"loop": True, "animation_length": 0.25, "bones": flap},
        "attack": {"loop": False, "animation_length": 0.3, "bones": {
            "body": {"rotation": {"0.0": [0, 0, 0], "0.15": [30, 0, 0], "0.3": [0, 0, 0]}}}},
    }
    g.write(anims)
    return g.img


def make_dune_burrower():
    g = me.Geo("dune_burrower", 128, 128, 79)
    seg = solid("c8a868", "b89858", speck="907440")
    root = g.bone("root", (0, 0, 0))
    prev = root
    for i in range(4):
        b = g.bone(f"seg{i}", (0, i * 8, 0), prev)
        w = 12 - i
        g.cube(b, (-w / 2, i * 8, -w / 2), (w, 8, w), seg)
        prev = b
    head = g.bone("head", (0, 32, 0), prev)
    g.cube(head, (-5, 32, -5), (10, 6, 10), solid("5a2a2a", "c8a868", speck="907440"))
    for tx, tz in ((-4, -4), (3, -4), (-4, 3), (3, 3), (0, -4), (-4, 0), (3, 0), (0, 3)):
        g.cube(head, (tx, 38, tz), (1, 2, 1), solid("f0e8d0"))     # ring of teeth
    sway = {f"seg{i}": {"rotation": me.swing(2.0, 4 + i, i * 0.6, 2)} for i in range(4)}
    anims = {
        "idle": {"loop": True, "animation_length": 2.0, "bones": sway},
        "walk": {"loop": True, "animation_length": 2.0, "bones": sway},
        "attack": {"loop": False, "animation_length": 0.6, "bones": {
            "seg3": {"rotation": {"0.0": [0, 0, 0], "0.2": [-25, 0, 0], "0.4": [35, 0, 0], "0.6": [0, 0, 0]}},
            "head": {"rotation": {"0.0": [0, 0, 0], "0.2": [-20, 0, 0], "0.4": [25, 0, 0], "0.6": [0, 0, 0]}}}},
        # buried: only the mouth shows above the sand
        "hidden": {"loop": True, "animation_length": 1.0, "bones": {"root": {"position": {"0.0": [0, -34, 0]}}}},
    }
    g.write(anims)
    return g.img


def make_all():
    return {
        "moss_wolf": make_moss_wolf(), "thorn_boar": make_thorn_boar(), "dune_scorpion": make_dune_scorpion(),
        "thornling": make_thornling(), "marsh_wisp": make_marsh_wisp(), "mire_grabber": make_mire_grabber(),
        "cliff_harpy": make_cliff_harpy(), "night_bat": make_night_bat(), "dune_burrower": make_dune_burrower(),
        "crystal_golem": me.make_troll("crystal_golem", "3a3a44", "2a2a32", "5a5a68", "7a7a88", seed=81, decor="crystals",
                                       belly="4a4a56", eye="a0d8ff"),
    }
