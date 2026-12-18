"""Batch 2b creature models (GeckoLib), painted from the round 2 concept art and the kingdoms moss wolf / thorn boar sheet.

Called by make_enemies.py. Every model has idle, walk and attack animations; a few have an extra one
(dune_burrower: hidden, night_bat / marsh_wisp: their idle is a hover).
"""
from make_skins import hexc, shade  # noqa: F401
import make_enemies as me
import paint as P


def solid(*cols, jitter=0.12, speck=None):
    """Paint fn: top face cols[0], sides cols[1] (or cols[0]), shaded on a hue-shifted ramp with light from above.
    speck (the old noise colour) now means "furry/rough": calm fur strands instead of random dots."""
    top = P.mat(cols[0], "fur" if speck else "flat")
    side = P.mat(cols[1] if len(cols) > 1 else cols[0], "fur" if speck else "flat")

    def fn(geo, f):
        top(geo, {k: v for k, v in f.items() if k == "top"})
        side(geo, {k: v for k, v in f.items() if k != "top"})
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


def make_moss_wolf(name="moss_wolf", fur_c=("5e6a58", "586254", "3e463c"), moss_c=("5a8a2e", "4a7a2a", "7aaa3a"),
                   eye="50f050", snout_c=("4a5246", "2a2e28"), seed=71):
    """Moss Wolf; the Hollow Stag's spirit wolves reuse it in pale blue light."""
    g = me.Geo(name, 128, 64, seed)
    fur = solid(fur_c[0], fur_c[1], speck=fur_c[2])
    moss = solid(moss_c[0], moss_c[1], speck=moss_c[2])
    flower = solid("f0e8e0")
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 12, 0), root)
    g.cube(body, (-4, 9, -8), (8, 8, 16), fur)
    g.cube(body, (-5, 15, -9), (10, 3, 10), moss, 0.1)              # mossy mane and back
    g.cube(body, (-4, 17, -6), (2, 1, 2), flower)
    g.cube(body, (1, 17, -2), (2, 1, 2), flower)
    head = g.bone("head", (0, 15, -8), body)
    g.cube(head, (-3.5, 12, -14), (7, 7, 6), eyes_on(fur, eye, 2, 1, 2))
    g.cube(head, (-2, 12, -18), (4, 3, 4), solid(snout_c[0], speck=snout_c[1]))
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
    """Thornling: a lumpy walking bramble bush, thorn spikes, glaring red eyes, root-twig legs and claws."""
    g = me.Geo("thornling", 64, 64, 74)
    bush = P.mat("3e7a26", "fur", seed=74)
    leafy = P.mat("4e9230", "fur", seed=75)
    twig = P.mat("6a4a2a", "strands")
    thorn = P.mat("c8b878")
    face = P.detail(bush, ("north", 2, 3, "1a2a10"), ("north", 3, 3, "1a2a10"), ("north", -3, 3, "1a2a10"), ("north", -4, 3, "1a2a10"),
                    ("north", 2, 4, "ff3020"), ("north", 3, 4, "c01810"), ("north", -3, 4, "ff3020"), ("north", -4, 4, "c01810"),
                    ("north", 4, 6, "1a2a10"), ("north", 5, 6, "1a2a10"))
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 4, 0), root)
    g.cube(body, (-4.5, 4, -4.5), (9, 8, 9), face)
    g.cube(body, (-3.5, 11, -3), (6, 3, 6), leafy, 0.3)          # lumpy crown
    g.cube(body, (-5, 6, -2), (2, 4, 5), leafy, 0.2)              # side lumps
    g.cube(body, (3, 7, -3), (2, 4, 5), leafy, 0.2)
    for tx, ty, tz, sx, sy, sz in ((-6.5, 9, 0, 2, 1, 1), (4.5, 9, -1, 2, 1, 1), (-1, 14, 0, 1, 2, 1), (1, 13, 2, 1, 2, 1),
                                   (0, 8, -5.5, 1, 1, 2), (-3, 10, -5, 1, 1, 2), (2, 6, 4.5, 1, 1, 2), (-2, 12, 3, 1, 2, 1)):
        g.cube(body, (tx, ty, tz), (sx, sy, sz), thorn)          # thorns poking out
    for name, x in (("right_arm", -6), ("left_arm", 5)):
        b = g.bone(name, (x + 0.5, 9, 0), body)
        g.cube(b, (x, 4, -1), (1, 5, 1), twig)
        g.cube(b, (x, 3, -2), (1, 1, 2), twig)
    for name, x in (("front_right", -3), ("front_left", 1)):
        b = g.bone(name, (x + 1, 4, 0), root)
        g.cube(b, (x, 0, -1), (2, 4, 2), twig)
        g.cube(b, (x - 1, 0, -2), (1, 1, 2), twig)                # root toes
        g.cube(b, (x + 2, 0, -2), (1, 1, 2), twig)
    anims = {
        "idle": {"loop": True, "animation_length": 1.5, "bones": {"body": {"position": me.swing(1.5, 0.5, 0, 1)},
                 "right_arm": {"rotation": me.swing(1.5, 8)}, "left_arm": {"rotation": me.swing(1.5, -8)}}},
        "walk": {"loop": True, "animation_length": 0.4, "bones": {
            "front_right": {"rotation": me.swing(0.4, 40)}, "front_left": {"rotation": me.swing(0.4, -40)},
            "right_arm": {"rotation": me.swing(0.4, -30)}, "left_arm": {"rotation": me.swing(0.4, 30)},
            "body": {"rotation": me.swing(0.4, 6, 0, 2)}}},
        "attack": {"loop": False, "animation_length": 0.4, "bones": {
            "body": {"rotation": {"0.0": [0, 0, 0], "0.2": [-25, 0, 0], "0.4": [0, 0, 0]}},
            "right_arm": {"rotation": {"0.0": [0, 0, 0], "0.15": [-120, 0, 0], "0.4": [0, 0, 0]}},
            "left_arm": {"rotation": {"0.0": [0, 0, 0], "0.15": [-120, 0, 0], "0.4": [0, 0, 0]}}}},
    }
    g.write(anims)
    return g.img


def make_marsh_wisp():
    """Marsh Wisp: a bright core inside a softer glowing shell, three motes circling it and a fading tail."""
    g = me.Geo("marsh_wisp", 64, 32, 75)
    core = P.detail(P.mat("f0fff8"), ("north", 1, 1, "2a6a58"), ("north", 2, 1, "2a6a58"))
    shell = P.mat("80e8c8", alpha=150)
    mote = P.mat("c8fff0")
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 8, 0), root)
    g.cube(body, (-2, 6, -2), (4, 4, 4), core)
    g.cube(body, (-3, 5, -3), (6, 6, 6), shell, 0.25)
    motes = g.bone("motes", (0, 8, 0), body)
    for x, y, z in ((5, 9, 0), (-3, 7, 4), (-2, 10, -5)):
        g.cube(motes, (x, y, z), (1, 1, 1), mote)
    tail = g.bone("tail", (0, 5, 2), body, rotation=(-35, 0, 0))
    g.cube(tail, (-1.5, 2, 1), (3, 3, 3), P.mat("90f0d0", alpha=170))
    g.cube(tail, (-1, 0, 1.5), (2, 2, 2), P.mat("70d8b8", alpha=130))
    g.cube(tail, (-0.5, -1.5, 2), (1, 1, 1), P.mat("60c8a8", alpha=110))
    spin = {"motes": {"rotation": me.keyframes(2.0, 8, lambda t: [0, 360 * t / 2.0, 0])}}
    hover = {"body": {"position": me.swing(2.0, 1.5, 0, 1), "rotation": me.swing(2.0, 10, 0, 1)},
             "tail": {"rotation": me.swing(1.0, 12, 0, 2, (-35, 0, 0))}, **spin}
    anims = {
        "idle": {"loop": True, "animation_length": 2.0, "bones": hover},
        "walk": {"loop": True, "animation_length": 2.0, "bones": hover},
        "attack": {"loop": False, "animation_length": 0.4, "bones": {
            "body": {"scale": {"0.0": [1, 1, 1], "0.2": [1.4, 1.4, 1.4], "0.4": [1, 1, 1]}}}},
    }
    g.write(anims)
    return g.img


def make_mire_grabber():
    """Mire Grabber: a hunched mud man rising out of a wet puddle, dripping brow over yellow eyes,
    long arms reaching forward with black claws."""
    g = me.Geo("mire_grabber", 128, 64, 76)
    mud = P.mat("6a5236", "fur", seed=76)
    wet = P.mat("4a3a28", "flat")
    puddle = P.detail(P.mat("3a3020", "flat"), ("top", 3, 3, "6a8a9a"), ("top", 4, 3, "8aa8b8"), ("top", 12, 9, "6a8a9a"),
                      ("top", 6, 11, "5a7a2a"), ("top", 13, 2, "5a7a2a"))
    claw = P.mat("2a2018")
    head_p = P.detail(mud, ("north", 1, 2, "3a2a1a"), ("north", 2, 2, "3a2a1a"), ("north", 5, 2, "3a2a1a"), ("north", 6, 2, "3a2a1a"),
                      ("north", 1, 3, "f0e040"), ("north", 2, 3, "c0a020"), ("north", 5, 3, "c0a020"), ("north", 6, 3, "f0e040"),
                      ("north", 2, 5, "1e1410"), ("north", 3, 5, "1e1410"), ("north", 4, 5, "1e1410"), ("north", 5, 5, "1e1410"),
                      ("north", 3, 6, "1e1410"), ("north", 4, 6, "1e1410"))
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 0, 0), root)
    g.cube(body, (-9, 0, -8), (18, 1, 16), puddle)                     # wet puddle it rises from
    g.cube(body, (-6, 1, -4), (12, 4, 9), wet)                          # mud mound
    g.cube(body, (-5, 5, -3), (10, 8, 7), mud)                          # hunched torso
    head = g.bone("head", (0, 12, -2), body, rotation=(15, 0, 0))
    g.cube(head, (-4, 11, -6), (8, 7, 6), head_p)
    g.cube(head, (-4.5, 16, -6.5), (9, 2, 3), wet)                      # heavy dripping brow
    for name, sign in (("right_arm", -1), ("left_arm", 1)):
        x = 5 if sign > 0 else -8
        b = g.bone(name, (x + 1.5, 12, -1), body, rotation=(-60, 0, 0))
        g.cube(b, (x, -2, -2.5), (3, 14, 3), mud)
        g.cube(b, (x - 0.5, -4, -3), (4, 2, 4), claw)
        g.cube(b, (x - 0.5, -6, -3), (1, 2, 1), claw)                  # claw fingers
        g.cube(b, (x + 1, -6, -3), (1, 2, 1), claw)
        g.cube(b, (x + 2.5, -6, -3), (1, 2, 1), claw)
    anims = {
        "idle": {"loop": True, "animation_length": 3.0, "bones": {
            "body": {"position": me.swing(3.0, 0.5, 0, 1)},
            "right_arm": {"rotation": me.swing(3.0, 8, 0, 0, (-60, 0, 0))},
            "left_arm": {"rotation": me.swing(3.0, 8, 1.5, 0, (-60, 0, 0))}}},
        "walk": {"loop": True, "animation_length": 1.2, "bones": {
            "body": {"rotation": me.swing(1.2, 5, 0, 2)},
            "right_arm": {"rotation": me.swing(1.2, 25, 0, 0, (-60, 0, 0))},
            "left_arm": {"rotation": me.swing(1.2, -25, 0, 0, (-60, 0, 0))}}},
        "attack": {"loop": False, "animation_length": 0.6, "bones": {
            "right_arm": {"rotation": {"0.0": [-60, 0, 0], "0.2": [-150, 0, 15], "0.45": [-30, 0, -10], "0.6": [-60, 0, 0]}},
            "left_arm": {"rotation": {"0.0": [-60, 0, 0], "0.2": [-150, 0, -15], "0.45": [-30, 0, 10], "0.6": [-60, 0, 0]}}}},
    }
    g.write(anims)
    return g.img


def make_cliff_harpy():
    """Cliff Harpy: woman's face and feathered body, big eagle wings with hanging flight feathers,
    scaly bird legs with black talons, a raised feather crest and a fanned tail."""
    g = me.Geo("cliff_harpy", 128, 128, 77)
    brown = P.mat("7b5a3c", "feathers")
    dark = P.mat("5a4030", "feathers")
    cream = P.mat("d8c39a", "feathers", row=2)
    hair = P.mat("2e2420", "strands")
    scaly = P.mat("a8853a", "scales", accent="c8a450", width=2)
    face = P.detail(P.mat("c99c78"),
                    # hair fringe, brows, glowing amber eyes, red war paint, nose shadow, mouth
                    *[("north", x, 0, "2e2420") for x in range(6)],
                    ("north", 0, 1, "2e2420"), ("north", 5, 1, "2e2420"), ("north", 1, 1, "3e2a22"), ("north", 4, 1, "3e2a22"),
                    ("north", 1, 2, "ffc040"), ("north", 4, 2, "ffc040"), ("north", 0, 2, "8a6450"), ("north", 5, 2, "8a6450"),
                    ("north", 1, 3, "a83a2a"), ("north", 4, 3, "a83a2a"), ("north", 2, 3, "a8805e"), ("north", 3, 3, "a8805e"),
                    ("north", 2, 4, "5a2e26"), ("north", 3, 4, "5a2e26"))
    claws = P.detail(scaly, ("north", 0, 1, "1e1a1c"), ("north", 1, 1, "1e1a1c"), ("north", 2, 1, "1e1a1c"),
                     ("top", 0, 0, "2a2420"), ("top", 2, 0, "2a2420"))
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 12, 0), root)
    g.cube(body, (-4, 11, -2.5), (8, 3, 5), dark, 0.2)            # feather skirt over the hips
    g.cube(body, (-3.5, 14, -2), (7, 8, 4), brown)                 # torso
    g.cube(body, (-3, 15, -2.5), (6, 6, 1), cream)                 # pale chest plumage
    g.cube(body, (-4.5, 20, -2.5), (9, 3, 5), dark, 0.25)          # feathered mantle over the shoulders
    tail = g.bone("tail", (0, 13, 2), body, rotation=(35, 0, 0))
    g.cube(tail, (-3, 3, 2), (6, 10, 0), P.feather_plane("6a4a32", tip="2e2018", bar="4a3424", tip_x=-1))

    head = g.bone("head", (0, 22, 0), body)
    g.cube(head, (-3, 22.5, -3), (6, 6, 6), face)
    g.cube(head, (-3.5, 27.5, -3.5), (7, 2, 7), hair)               # hair cap
    g.cube(head, (-3.5, 20, 0.5), (7, 8, 3), hair)                  # hair down the back
    g.cube(head, (-3.5, 22, -3.5), (1, 5, 3), hair)                 # side locks framing the face
    g.cube(head, (2.5, 22, -3.5), (1, 5, 3), hair)
    crest = g.bone("crest", (0, 29, 2), head, rotation=(135, 0, 0))
    g.cube(crest, (-4, 20, 2), (8, 9, 0), P.feather_plane("8a6a48", tip="e3d2ac", tip_x=-1))

    for side, sx in (("right", -1), ("left", 1)):
        wing = g.bone(side + "_wing", (3.5 * sx, 21, 0), body, rotation=(0, -20 * sx, 25 * sx))
        x0 = 3.5 * sx if sx > 0 else -11.5
        g.cube(wing, (x0, 19, -1), (8, 3, 2), dark)                               # arm coverts
        g.cube(wing, (x0, 8, 0), (8, 11, 0), P.feather_plane("7b5a3c", tip="3a2a20", bar="5a4030", tip_x=sx))
        tip = g.bone(side + "_wingtip", (11.5 * sx, 20, 0), wing)
        x1 = 11.5 if sx > 0 else -19.5
        g.cube(tip, (x1, 19.5, -0.5), (8, 2, 1), dark)
        g.cube(tip, (x1 - 0.5 if sx < 0 else x1 + 0.5, 6, 0), (8, 14, 0),
               P.feather_plane("6a4a32", tip="2a1e18", bar="4a3424", tip_x=sx))

        leg = g.bone(side + "_leg", (2 * sx, 12, 0), root)
        lx = 0.5 if sx > 0 else -3.5
        g.cube(leg, (lx, 8, -2), (3, 5, 4), brown, 0.25)                         # feathered thigh
        g.cube(leg, (lx + 0.5, 2, -1), (2, 6, 2), scaly)                         # scaly shin
        g.cube(leg, (lx, 0, -4), (3, 2, 4), claws)                               # three forward talons
        g.cube(leg, (lx + 1, 0, 0.5), (1, 1, 2), scaly)                          # back talon

    flap = lambda L, a, ph=0: me.swing(L, a, ph, 2)  # noqa: E731
    hover = {
        "right_wing": {"rotation": flap(0.7, 32)}, "left_wing": {"rotation": flap(0.7, -32)},
        "right_wingtip": {"rotation": flap(0.7, 20, -0.9)}, "left_wingtip": {"rotation": flap(0.7, -20, -0.9)},
        "body": {"position": me.keyframes(0.7, 8, lambda t: [0, 0.8 * __import__("math").sin(2 * 3.14159 * t / 0.7 + 1.6), 0])},
        "right_leg": {"rotation": me.swing(1.4, 6, 0, 0, (10, 0, 0))}, "left_leg": {"rotation": me.swing(1.4, -6, 0, 0, (10, 0, 0))},
        "tail": {"rotation": me.swing(1.4, 5)},
        "crest": {"rotation": me.swing(1.4, 4)},
    }
    anims = {
        "idle": {"loop": True, "animation_length": 0.7, "bones": hover},
        "walk": {"loop": True, "animation_length": 0.7, "bones": {**hover,
                 "body": {"rotation": [15, 0, 0]}}},
        "attack": {"loop": False, "animation_length": 0.5, "bones": {
            "right_wing": {"rotation": {"0.0": [0, 0, 0], "0.15": [0, 0, -45], "0.5": [0, 0, 0]}},
            "left_wing": {"rotation": {"0.0": [0, 0, 0], "0.15": [0, 0, 45], "0.5": [0, 0, 0]}},
            "body": {"rotation": {"0.0": [0, 0, 0], "0.15": [-20, 0, 0], "0.3": [25, 0, 0], "0.5": [0, 0, 0]}},
            "right_leg": {"rotation": {"0.0": [0, 0, 0], "0.2": [-80, 0, 0], "0.5": [0, 0, 0]}},
            "left_leg": {"rotation": {"0.0": [0, 0, 0], "0.25": [-80, 0, 0], "0.5": [0, 0, 0]}}}},
    }
    g.write(anims)
    return g.img


def make_night_bat():
    """Night Bat: furry body, tall ears, red eyes and fangs, membrane wings with finger bones and scalloped edges."""
    g = me.Geo("night_bat", 64, 32, 78)
    fur = P.mat("2a2228", "fur", seed=78)
    head_p = P.detail(fur, ("north", 0, 1, "ff3020"), ("north", 3, 1, "ff3020"), ("north", 1, 2, "f0e8e0"), ("north", 2, 2, "f0e8e0"),
                      ("north", 1, 1, "3a2028"), ("north", 2, 1, "3a2028"))
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 6, 0), root)
    g.cube(body, (-1.5, 3, -1.5), (3, 4, 3), fur)
    head = g.bone("head", (0, 7, 0), body)
    g.cube(head, (-2, 7, -2), (4, 3, 3), head_p)
    g.cube(head, (-2, 10, -1), (1, 2, 1), fur)
    g.cube(head, (1, 10, -1), (1, 2, 1), fur)
    for name, sign in (("right_wing", -1), ("left_wing", 1)):
        b = g.bone(name, (1.5 * sign, 6.5, 0), body)
        g.cube(b, ((1.5 if sign > 0 else -6.5), 3, 0), (5, 4, 0), P.membrane("4a3040", "1a1418", 2, sign))
        t = g.bone(name + "tip", (6.5 * sign, 6.5, 0), b)
        g.cube(t, ((6.5 if sign > 0 else -12.5), 2, 0), (6, 5, 0), P.membrane("4a3040", "1a1418", 3, sign))
    flap = {"right_wing": {"rotation": me.swing(0.25, 45, 0, 2)}, "left_wing": {"rotation": me.swing(0.25, -45, 0, 2)},
            "right_wingtip": {"rotation": me.swing(0.25, 25, -0.8, 2)}, "left_wingtip": {"rotation": me.swing(0.25, -25, -0.8, 2)}}
    anims = {
        "idle": {"loop": True, "animation_length": 0.25, "bones": flap},
        "walk": {"loop": True, "animation_length": 0.25, "bones": flap},
        "attack": {"loop": False, "animation_length": 0.3, "bones": {
            "body": {"rotation": {"0.0": [0, 0, 0], "0.15": [30, 0, 0], "0.3": [0, 0, 0]}}}},
    }
    g.write(anims)
    return g.img


def make_dune_burrower():
    """Dune Burrower: a giant ringed sand worm whose head bends forward into a round maw with rings of teeth."""
    g = me.Geo("dune_burrower", 128, 128, 79)
    hide = P.mat("d8bc80", "scales", accent="e8d4a0", width=4)
    rib = P.mat("a88a58", "flat")

    def maw(geo, f):
        hide(geo, f)
        x, y, w, h = f["top"]          # concentric: hide rim, teeth, pink gums, dark throat
        for yy in range(h):
            for xx in range(w):
                r = max(abs(xx - (w - 1) / 2), abs(yy - (h - 1) / 2))
                if r <= 1.5:
                    c = "1a0a0a"
                elif r <= 2.5:
                    c = "5a1a1a" if (xx + yy) % 2 else "7a2a2a"
                elif r <= 3.5:
                    c = "f4ecd8" if (xx + yy) % 2 == 0 else "b0484a"
                else:
                    continue
                geo.img.putpixel((x + xx, y + yy), P.hexc(c))
    root = g.bone("root", (0, 0, 0))
    prev = root
    for i in range(4):
        b = g.bone(f"seg{i}", (0, i * 8, 0), prev)
        w = 12 - i
        g.cube(b, (-w / 2, i * 8, -w / 2), (w, 8, w), hide)
        g.cube(b, (-w / 2, i * 8, -w / 2), (w, 2, w), rib, 0.4)       # raised ring between segments
        prev = b
    head = g.bone("head", (0, 32, 0), prev, rotation=(25, 0, 0))
    g.cube(head, (-5, 32, -5), (10, 6, 10), maw)
    for tx, tz in ((-4, -5), (3, -5), (-5, -1), (4, -1), (-5, 3), (4, 3), (-1, -5), (0, 4)):
        g.cube(head, (tx, 38, tz), (1, 2, 1), P.mat("f4ecd8"))       # outer fangs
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


def make_hollow_stag():
    g = me.Geo("hollow_stag", 256, 128, 82)
    bone = solid("e8f0f4", "d0dce4", speck="a8c8e0")
    mist = solid("a8d8f0", "90c8e8", speck="d8f0ff", jitter=0.06)
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 26, 0), root)
    g.cube(body, (-5, 24, -12), (10, 10, 24), mist)
    for i in range(5):                                                   # ribs
        g.cube(body, (-5.5, 25, -9 + i * 4), (11, 9, 1), bone)
    neck = g.bone("neck", (0, 32, -11), body, rotation=(-35, 0, 0))
    g.cube(neck, (-3, 31, -15), (6, 12, 6), bone)
    head = g.bone("head", (0, 44, -13), neck)
    g.cube(head, (-3.5, 42, -20), (7, 6, 8), eyes_on(bone, "60e0ff", 1, 1, 2))
    g.cube(head, (-2, 42, -24), (4, 4, 4), bone)
    for side in (-1, 1):                                                 # great glowing antlers
        base = g.bone("antler_l" if side > 0 else "antler_r", (side * 2, 48, -14), head)
        g.cube(base, (side * 2 - 1 if side > 0 else side * 2, 48, -15), (1, 10, 1), bone)
        for k, (dx, dy, l) in enumerate(((2, 3, 6), (3, 6, 5), (2, 9, 4), (1, 4, 3))):
            x0 = side * 2 if side > 0 else side * 2 - l
            g.cube(base, (x0 + side * dx * (1 if side > 0 else 0), 48 + dy, -15 + (k % 2)), (l, 1, 1), bone)
            g.cube(base, ((side * (2 + dx + l)) if side > 0 else side * (2 + dx + l), 48 + dy, -15 + (k % 2)), (1, 3, 1), bone)
    for name, x, z in (("front_right", -5, -10), ("front_left", 2, -10), ("back_right", -5, 8), ("back_left", 2, 8)):
        b = g.bone(name, (x + 1.5, 24, z + 1.5), root)
        g.cube(b, (x, 0, z), (3, 24, 3), bone)
    tail = g.bone("tail", (0, 32, 12), body, rotation=(-20, 0, 0))
    g.cube(tail, (-1.5, 30, 12), (3, 3, 4), mist)
    g.write(quad_anims(1.2, 26))
    return g.img


def make_cinderwing():
    g = me.Geo("cinderwing", 256, 128, 83)
    scale = P.mat("a82a20", "scales", accent="c84a30", width=6)
    belly = P.mat("e8a040", "scales", accent="f8c060", width=3)
    horn = solid("3a2a22")
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 14, 0), root)
    g.cube(body, (-7, 10, -12), (14, 11, 26), scale)
    g.cube(body, (-5, 9, -10), (10, 2, 22), belly)
    for i in range(6):                                                   # back spines
        g.cube(body, (-0.5, 21, -10 + i * 4), (1, 3, 2), horn)
    neck = g.bone("neck", (0, 17, -12), body, rotation=(-25, 0, 0))
    g.cube(neck, (-3, 14, -22), (6, 6, 10), scale)
    head = g.bone("head", (0, 18, -22), neck)
    g.cube(head, (-4.5, 13, -31), (9, 7, 9), eyes_on(scale, "ffd040", 2, 1))
    g.cube(head, (-3, 13, -36), (6, 4, 5), scale)
    g.cube(head, (-4, 20, -26), (1, 4, 1), horn)
    g.cube(head, (3, 20, -26), (1, 4, 1), horn)
    for name, sign in (("right_wing", -1), ("left_wing", 1)):
        b = g.bone(name, (sign * 7, 20, -6), body)
        x0 = 7 if sign > 0 else -35
        g.cube(b, (x0, 19, -8), (28, 1, 3), horn)                         # wing bone
        g.cube(b, (x0, 19.5, -5), (28, 0, 16), P.membrane("e8742c", "5a1a10", 4, sign, horizontal=True))
    for name, x, z in (("front_right", -7, -9), ("front_left", 4, -9), ("back_right", -7, 7), ("back_left", 4, 7)):
        b = g.bone(name, (x + 1.5, 10, z + 1.5), root)
        g.cube(b, (x, 0, z), (3, 10, 3), scale)
    t1 = g.bone("tail", (0, 16, 14), body, rotation=(10, 0, 0))
    g.cube(t1, (-2.5, 13, 14), (5, 5, 12), scale)
    t2 = g.bone("tail2", (0, 15, 26), t1)
    g.cube(t2, (-1.5, 14, 26), (3, 3, 12), scale)
    flap = {"right_wing": {"rotation": me.swing(1.0, 35, 0, 2)}, "left_wing": {"rotation": me.swing(1.0, -35, 0, 2)},
            "tail": {"rotation": me.swing(1.0, 10, 0, 1, (10, 0, 0))}, "tail2": {"rotation": me.swing(1.0, 14, 0.8, 1)}}
    tuck = {"front_right": {"rotation": {"0.0": [60, 0, 0]}}, "front_left": {"rotation": {"0.0": [60, 0, 0]}},
            "back_right": {"rotation": {"0.0": [60, 0, 0]}}, "back_left": {"rotation": {"0.0": [60, 0, 0]}}}
    anims = {
        "idle": {"loop": True, "animation_length": 1.0, "bones": {**flap, **tuck}},
        "walk": {"loop": True, "animation_length": 1.0, "bones": {**flap, **tuck}},
        "attack": {"loop": False, "animation_length": 0.8, "bones": {
            "neck": {"rotation": {"0.0": [-25, 0, 0], "0.3": [-45, 0, 0], "0.6": [5, 0, 0], "0.8": [-25, 0, 0]}},
            "head": {"rotation": {"0.0": [0, 0, 0], "0.3": [-20, 0, 0], "0.6": [15, 0, 0], "0.8": [0, 0, 0]}}}},
    }
    g.write(anims)
    return g.img


def make_all():
    return {
        "moss_wolf": make_moss_wolf(), "thorn_boar": make_thorn_boar(), "dune_scorpion": make_dune_scorpion(),
        "thornling": make_thornling(), "marsh_wisp": make_marsh_wisp(), "mire_grabber": make_mire_grabber(),
        "cliff_harpy": make_cliff_harpy(), "night_bat": make_night_bat(), "dune_burrower": make_dune_burrower(),
        "hollow_stag": make_hollow_stag(), "cinderwing": make_cinderwing(),
        "spirit_wolf": make_moss_wolf("spirit_wolf", ("a8d8f0", "90c8e8", "d8f0ff"), ("d8f0ff", "c0e4f8", "ffffff"), "60e0ff",
                                      ("80b8e0", "d8f0ff"), seed=84),
        "crystal_golem": me.make_troll("crystal_golem", "3a3a44", "2a2a32", "5a5a68", "7a7a88", seed=81, decor="crystals",
                                       belly="4a4a56", eye="a0d8ff"),
    }
