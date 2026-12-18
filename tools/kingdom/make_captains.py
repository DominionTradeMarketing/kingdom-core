"""Raid captains, raid troops and theme Stewards, after the person's Gemini art
(project files kingdoms/concept/21-25 captain turnarounds, 29-raid-troops, 30-hearts-stewards).

  python3 tools/kingdom/make_captains.py [preview.png]

Writes into src/main/resources/assets/kingdom_core/:
  geo/entity/captain_<theme>.geo.json, animations/entity/captain_<theme>.animation.json,
  textures/entity/captain_<theme>.png      GeckoLib raid captains (one per theme)
  textures/entity/enemy/raid_<theme>.png   player-model skins for the raid troops
  textures/entity/npc/steward_<theme>.png  player-model skins for the Steward in each theme's Keep

The troop and Steward skins are painted by tools/kingdom/people.py. To repaint only those (and leave the captain
models alone): python3 -c "import make_captains; make_captains.paint_people()" from tools/kingdom.
"""
import math
import os
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "enemies"))
sys.path.insert(0, os.path.join(HERE, "..", "skins"))
sys.path.insert(0, HERE)
import make_enemies  # noqa: E402  (GeckoLib model builder shared with the world enemies)
import make_skins  # noqa: E402
import people  # noqa: E402  (tools/kingdom/people.py: the painter for Stewards, workers and raid troops)
from make_enemies import Geo, swing, keyframes, out  # noqa: E402
from make_skins import hexc, shade  # noqa: E402


# --------------------------------------------------------------------------- painting helpers
def solid(base, dark=None, specks=None, n=6, bottom=None):
    """Paint every face in a base colour with darker grain and a few specks."""
    B = hexc(base)
    D = hexc(dark) if dark else shade(B, 0.75)

    def fn(geo, f):
        for name, r in f.items():
            geo.fill(r, D if name == "bottom" and bottom is None else (hexc(bottom) if name == "bottom" else B), 0.1)
            geo.speckle(r, D, max(1, r[2] * r[3] // n))
            if specks:
                geo.speckle(r, hexc(specks), max(1, r[2] * r[3] // (n * 3)))
    return fn


def detail(base_fn, front=None, back=None, top=None):
    """Run a base painter, then draw extra details on the front (north), back (south) or top faces."""
    def fn(geo, f):
        base_fn(geo, f)
        if front:
            front(geo, f["north"])
        if back:
            back(geo, f["south"])
        if top:
            top(geo, f["top"])
    return fn


def px(geo, x, y, c):
    if 0 <= x < geo.tw and 0 <= y < geo.th:
        geo.img.putpixel((x, y), hexc(c))


def cracks(color, n):
    """Glowing cracks: short random zig-zags."""
    def fn(geo, r):
        x0, y0, w, h = r
        for _ in range(n):
            x, y = geo.rnd.randrange(x0, x0 + w), geo.rnd.randrange(y0, y0 + h)
            for _ in range(geo.rnd.randint(2, 5)):
                px(geo, x, y, color)
                x = min(x0 + w - 1, max(x0, x + geo.rnd.choice((-1, 0, 1))))
                y = min(y0 + h - 1, y + 1)
    return fn


def all_faces_cracks(base_fn, color, n):
    def fn(geo, f):
        base_fn(geo, f)
        for name in ("north", "south", "east", "west"):
            cracks(color, max(1, n * f[name][2] * f[name][3] // 120))(geo, f[name])
    return fn


def spin(length, axis=1, turns=1):
    def fn(t):
        r = [0, 0, 0]
        r[axis] = 360 * turns * t / length
        return r
    return keyframes(length, 8, fn)


def humanoid_anims(extra_idle=None, extra_walk=None, extra_attack=None, float_bob=False, attack_both=False):
    idle = {"body": {"rotation": swing(3.0, 1.5)},
            "right_arm": {"rotation": swing(3.0, 3, 0.5, 2, (0, 0, 4))},
            "left_arm": {"rotation": swing(3.0, -3, 0.5, 2, (0, 0, -4))}}
    walk = {"right_leg": {"rotation": swing(1.2, 30)}, "left_leg": {"rotation": swing(1.2, -30)},
            "right_arm": {"rotation": swing(1.2, -25)}, "left_arm": {"rotation": swing(1.2, 25)},
            "body": {"rotation": swing(1.2, 3, 0, 2)}}
    attack = {"right_arm": {"rotation": {"0.0": [0, 0, 0], "0.2": [-160, 10, 0], "0.4": [-30, 0, 0], "0.6": [0, 0, 0]}},
              "body": {"rotation": {"0.0": [0, 0, 0], "0.2": [-8, 0, 0], "0.4": [14, 0, 0], "0.6": [0, 0, 0]}}}
    if attack_both:
        attack["left_arm"] = {"rotation": {"0.0": [0, 0, 0], "0.2": [-160, -10, 0], "0.4": [-30, 0, 0], "0.6": [0, 0, 0]}}
    if float_bob:
        bob = keyframes(3.0, 8, lambda t: [0, 3 + 1.5 * math.sin(2 * math.pi * t / 3.0), 0])
        for a in (idle, walk, attack):
            a["root"] = {"position": bob}
        walk.pop("right_leg")
        walk.pop("left_leg")
    for a, extra in ((idle, extra_idle), (walk, extra_walk), (attack, extra_attack)):
        if extra:
            a.update(extra)
    return {
        "idle": {"loop": True, "animation_length": 3.0, "bones": idle},
        "walk": {"loop": True, "animation_length": 1.2, "bones": walk},
        "attack": {"loop": False, "animation_length": 0.6, "bones": attack},
    }


# --------------------------------------------------------------------------- the five captains
def dread_reaver():
    """Winged demon: obsidian body with teal soul-fire cracks, horned skull, bat wings, chains, bone scythe."""
    g = Geo("captain_dread", 256, 128, 101)
    body_c = all_faces_cracks(solid("1c1a22", "121016", "2a2632"), "40e0d8", 3)

    def skull_front(geo, r):
        x, y, w, h = r
        geo.fill((x + 1, y + 3, 3, 2), hexc("101014"), 0)
        geo.fill((x + w - 4, y + 3, 3, 2), hexc("101014"), 0)
        px(geo, x + 2, y + 3, "50fff0")
        px(geo, x + w - 3, y + 3, "50fff0")
        geo.fill((x + 2, y + h - 3, w - 4, 1), hexc("101014"), 0)
        for i in range(x + 2, x + w - 2, 2):
            px(geo, i, y + h - 2, "e8e0c8")

    def ribs(geo, r):
        x, y, w, h = r
        for k in range(4):
            geo.fill((x + 2, y + 2 + k * 3, w - 4, 1), hexc("40e0d8"), 0.05)
        geo.fill((x + w // 2, y + 1, 1, h - 4), hexc("40e0d8"), 0.05)

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 18, 0), root)
    g.cube(body, (-6, 18, -3), (12, 16, 6), detail(body_c, front=ribs))
    g.cube(body, (-7, 18, -3.5), (14, 2, 7), solid("3a3a42", "2a2a30", "5a5a60"), 0.2)      # chain belt
    head = g.bone("head", (0, 34, 0), body)
    g.cube(head, (-4.5, 34, -4.5), (9, 9, 9), detail(solid("d8d0b0", "b8b090"), front=skull_front))
    for s in (-1, 1):
        g.cube(head, (s * 4.5 - (2 if s < 0 else 0), 40, -1), (2, 3, 2), solid("3a3040", "241e2a"))
        g.cube(head, (s * 6.5 - (2 if s < 0 else 0), 43, -1), (2, 3, 2), solid("3a3040", "241e2a"))
    rarm = g.bone("right_arm", (-8, 32, 0), body)
    g.cube(rarm, (-10, 16, -2), (4, 18, 4), body_c)
    g.cube(rarm, (-11, 30, -3), (6, 5, 6), solid("2a2632", "1a1820", "40e0d8"), 0.2)       # spiked pauldron
    g.cube(rarm, (-10, 35, -1), (1, 3, 1), solid("2a2632"))
    g.cube(rarm, (-8, 35, 1), (1, 3, 1), solid("2a2632"))
    # bone scythe: shaft through the fist, teal blade at the top
    g.cube(rarm, (-8.5, 2, -6), (1, 44, 1), solid("d8d0b0", "a8a080"))
    g.cube(rarm, (-8.5, 42, -6), (1, 3, 12), detail(solid("2a4a50", "1a3034"), front=None), 0)
    g.cube(rarm, (-8.5, 38, 4), (1, 4, 3), solid("40c8c8", "208888"))
    larm = g.bone("left_arm", (8, 32, 0), body)
    g.cube(larm, (6, 16, -2), (4, 18, 4), body_c)
    g.cube(larm, (5, 30, -3), (6, 5, 6), solid("2a2632", "1a1820", "40e0d8"), 0.2)
    g.cube(larm, (9, 35, -1), (1, 3, 1), solid("2a2632"))
    g.cube(larm, (7, 35, 1), (1, 3, 1), solid("2a2632"))
    for side, name in ((-1, "right_wing"), (1, "left_wing")):
        w = g.bone(name, (side * 2, 30, 3), body, rotation=(0, side * -25, 0))
        x0 = -20 if side < 0 else 2
        g.cube(w, (x0, 16, 3), (18, 18, 1), detail(solid("2a2430", "1a1620", "3a3044", n=4)))
        g.cube(w, (x0 + (0 if side < 0 else 17), 30, 2.5), (1, 6, 2), solid("3a3040"))
    for s, name in ((-1, "right_leg"), (1, "left_leg")):
        leg = g.bone(name, (s * 3, 18, 0), root)
        g.cube(leg, (s * 3 - 2.5, 0, -2.5), (5, 18, 5), body_c)
    g.cube("right_leg", (-1, 6, -3.5), (1, 8, 1), solid("4a4a50"))  # hanging chain

    flap = {"right_wing": {"rotation": swing(1.0, 25, 0, 1, (0, 25, 0))},
            "left_wing": {"rotation": swing(1.0, -25, 0, 1, (0, -25, 0))}}
    slow = {"right_wing": {"rotation": swing(3.0, 8, 0, 1, (0, 25, 0))},
            "left_wing": {"rotation": swing(3.0, -8, 0, 1, (0, -25, 0))}}
    g.write(humanoid_anims(extra_idle=slow, extra_walk=flap, extra_attack=flap))
    return g.img


def bandit_warlord():
    """Horned iron helmet, scarred bearded face, leather and chainmail, fur collar, torn red cape, battle axe."""
    g = Geo("captain_stone", 128, 128, 102)
    leather = solid("6a4428", "4a2e1a", "8a5a34")
    chain = solid("6e6e72", "4a4a4e", "9a9a9e", n=2)

    def face(geo, r):
        x, y, w, h = r
        geo.fill(r, hexc("c08a64"), 0.05)
        geo.fill((x, y, w, 2), hexc("7a7a7e"), 0.05)
        geo.fill((x + 1, y + 3, 2, 1), hexc("ffffff"), 0)
        geo.fill((x + w - 3, y + 3, 2, 1), hexc("ffffff"), 0)
        px(geo, x + 2, y + 3, "3a2a1a")
        px(geo, x + w - 3, y + 3, "3a2a1a")
        geo.fill((x + 1, y + 5, w - 2, 3), hexc("3a2616"), 0.08)          # beard
        px(geo, x + 1, y + 2, "a02020")                                   # scar
        px(geo, x + 2, y + 3, "a02020")

    def belt(geo, r):
        x, y, w, h = r
        geo.fill((x, y + h - 4, w, 1), hexc("3a2616"), 0)
        geo.fill((x + w // 2 - 1, y + h - 5, 2, 2), hexc("9a9a9e"), 0)

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 12, 0), root)
    g.cube(body, (-4, 12, -2), (8, 12, 4), detail(chain, front=belt))
    g.cube(body, (-4.5, 18, -2.5), (9, 6, 5), leather, 0.1)                # leather jerkin
    g.cube(body, (-5, 22, -3), (10, 2, 6), solid("d8c8a0", "b0a078"), 0.2)  # fur collar
    cape = g.bone("cape", (0, 23, 2.5), body, rotation=(8, 0, 0))
    g.cube(cape, (-5, 6, 2.5), (10, 17, 1), solid("a02424", "701818", "c03030"))
    head = g.bone("head", (0, 24, 0), body)
    g.cube(head, (-4, 24, -4), (8, 8, 8), detail(solid("c08a64", "a07050"), front=face))
    g.cube(head, (-4, 28, -4), (8, 4, 8), solid("8a8a8e", "5a5a5e", "aaaaae"), 0.5)   # helmet
    g.cube(head, (-1, 24, -4.6), (2, 5, 1), solid("8a8a8e", "5a5a5e"))               # nose guard
    for s in (-1, 1):
        g.cube(head, (s * 4.5 - (1 if s < 0 else 0), 30, -0.5), (2, 2, 2), solid("b0a890", "8a8070"))
        g.cube(head, (s * 6 - (1 if s < 0 else 0), 32, -0.5), (1, 4, 1), solid("b0a890", "8a8070"))
    rarm = g.bone("right_arm", (-5, 22, 0), body)
    g.cube(rarm, (-8, 12, -2), (4, 12, 4), detail(chain, top=None))
    g.cube(rarm, (-8, 12, -2), (4, 4, 4), solid("c08a64"), 0.1)                       # bare fist
    g.cube(rarm, (-8.5, 20, -2.5), (5, 4, 5), leather, 0.1)                           # bracer
    g.cube(rarm, (-6.5, 4, -6), (1, 22, 1), solid("5a3a20", "3a2412"))                # axe haft
    g.cube(rarm, (-7, 20, -9), (2, 7, 3), solid("9a9a9e", "6a6a6e", "c0c0c4"))        # axe head
    g.cube(rarm, (-7, 21, -3), (2, 5, 2), solid("9a9a9e", "6a6a6e"))
    larm = g.bone("left_arm", (5, 22, 0), body)
    g.cube(larm, (4, 12, -2), (4, 12, 4), chain)
    g.cube(larm, (4, 12, -2), (4, 4, 4), solid("c08a64"), 0.1)
    g.cube(larm, (3.5, 20, -2.5), (5, 4, 5), leather, 0.1)
    for s, name in ((-1, "right_leg"), (1, "left_leg")):
        leg = g.bone(name, (s * 2, 12, 0), root)
        g.cube(leg, (s * 2 - 2, 0, -2), (4, 12, 4), solid("5a3a22", "3a2414", "7a7a7e"))
        g.cube(leg, (s * 2 - 2, 4, -2), (4, 3, 4), solid("7a7a7e", "5a5a5e"), 0.2)    # greaves
    sway = {"cape": {"rotation": swing(1.2, 10, 0, 0, (14, 0, 0))}}
    g.write(humanoid_anims(extra_idle={"cape": {"rotation": swing(3.0, 3, 0, 0, (8, 0, 0))}}, extra_walk=sway))
    return g.img


def mossback_elder():
    """Ancient hunched forest troll: grey stone skin, a mossy flowered boulder shell, yellow eyes, tree-trunk club."""
    g = Geo("captain_sylvan", 256, 128, 103)
    STONE, MOSS = "8a8e86", "4e7a2e"
    stone = solid(STONE, "6a6e66", MOSS, n=5)

    def shell(geo, f):
        for name, r in f.items():
            geo.fill(r, hexc(MOSS), 0.15)
            geo.speckle(r, hexc("8a8e86"), r[2] * r[3] // 3)
            geo.speckle(r, hexc("6a9a3a"), r[2] * r[3] // 4)
            geo.speckle(r, hexc("f0e060"), max(1, r[2] * r[3] // 40))
            geo.speckle(r, hexc("f4f4f4"), max(1, r[2] * r[3] // 40))

    def face(geo, r):
        x, y, w, h = r
        geo.fill((x, y, w, 2), hexc("6a6e66"), 0.05)
        geo.fill((x + 2, y + 3, 2, 1), hexc("f0d020"), 0)
        geo.fill((x + w - 4, y + 3, 2, 1), hexc("f0d020"), 0)
        geo.fill((x + 2, y + h - 3, w - 4, 2), hexc("2a2a26"), 0)
        px(geo, x + 2, y + h - 3, "e8e0c8")
        px(geo, x + w - 3, y + h - 3, "e8e0c8")

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 14, 0), root, rotation=(18, 0, 0))
    g.cube(body, (-9, 14, -5), (18, 16, 10), stone)
    shellb = g.bone("shell", (0, 24, 5), body)
    g.cube(shellb, (-11, 14, 3), (22, 22, 10), shell)
    g.cube(shellb, (-8, 34, 4), (16, 4, 8), shell)
    g.cube(shellb, (-4, 38, 6), (2, 2, 1), solid("6a9a3a"))
    g.cube(shellb, (3, 38, 7), (2, 3, 1), solid("6a9a3a"))
    head = g.bone("head", (0, 28, -5), body)
    g.cube(head, (-5, 24, -13), (10, 9, 9), detail(stone, front=face))
    g.cube(head, (-3, 33, -10), (6, 1, 5), solid(MOSS, "3a5a1e"))
    rarm = g.bone("right_arm", (-10, 28, 0), body)
    g.cube(rarm, (-16, 4, -3), (6, 26, 6), stone)
    g.cube(rarm, (-14, 2, -9), (3, 20, 3), detail(solid("6a4a2a", "4a3018", "4e7a2e")))   # tree-trunk club
    g.cube(rarm, (-15, -2, -10), (5, 5, 5), solid("6a4a2a", "4a3018", "4e7a2e"))
    larm = g.bone("left_arm", (10, 28, 0), body)
    g.cube(larm, (10, 4, -3), (6, 26, 6), stone)
    for s, name in ((-1, "right_leg"), (1, "left_leg")):
        leg = g.bone(name, (s * 5, 14, 0), root)
        g.cube(leg, (s * 5 - 3.5, 0, -3.5), (7, 14, 7), stone)
    g.write(humanoid_anims(attack_both=True))
    return g.img


def deep_troll():
    """Slate-blue cave troll: broken copper miner's helmet with a lamp, orange crystals on the shoulders,
    shackles with broken chains, a huge stone pickaxe."""
    g = Geo("captain_dwarven", 256, 128, 104)
    skin = solid("4a5a72", "34405a", "5a6a84", n=4)

    def face(geo, r):
        x, y, w, h = r
        geo.fill((x + 2, y + 4, 2, 1), hexc("f0c040"), 0)
        geo.fill((x + w - 4, y + 4, 2, 1), hexc("f0c040"), 0)
        geo.fill((x + 3, y + h - 3, w - 6, 1), hexc("1a2030"), 0)
        px(geo, x + 3, y + h - 4, "e8e0c8")
        px(geo, x + w - 4, y + h - 4, "e8e0c8")

    copper = solid("c06a44", "8a4a2e", "5aa088", n=3)
    crystal = solid("f0a030", "c06a10", "ffe080", n=3)
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 20, 0), root)
    g.cube(body, (-8, 20, -4), (16, 18, 8), skin)
    head = g.bone("head", (0, 38, 0), body)
    g.cube(head, (-5, 38, -5), (10, 10, 10), detail(skin, front=face))
    g.cube(head, (-6, 44, -6), (12, 5, 12), copper)                                   # miner's helmet
    g.cube(head, (-1.5, 44, -7), (3, 3, 1), solid("fff0b0", "f0d070"))                # lamp
    for s in (-1, 1):
        crys = g.bone(("right" if s < 0 else "left") + "_crystals", (s * 9, 38, 0), body)
        for dx, dz, hgt in ((0, 0, 7), (2, -2, 5), (-2, 2, 4)):
            g.cube(crys, (s * 9 + dx * s - 1, 38, dz - 1), (2, hgt, 2), crystal)
    for s, name in ((-1, "right_arm"), (1, "left_arm")):
        arm = g.bone(name, (s * 10, 36, 0), body)
        x0 = -14 if s < 0 else 8
        g.cube(arm, (x0, 14, -3), (6, 24, 6), skin)
        g.cube(arm, (x0 - 0.5, 18, -3.5), (7, 3, 7), solid("3a3a3e", "2a2a2e"), 0.1)   # shackle
        g.cube(arm, (x0 + 2.5, 11, -1), (1, 7, 1), solid("5a5a5e"))                      # broken chain
    g.cube("right_arm", (-11.5, 2, -7), (1, 36, 1), solid("5a3a20", "3a2412"))           # pickaxe haft
    g.cube("right_arm", (-12, 0, -13), (2, 3, 13), solid("8a8a8a", "5e5e5e", "a8a8a8"))  # pick head
    for s, name in ((-1, "right_leg"), (1, "left_leg")):
        leg = g.bone(name, (s * 4, 20, 0), root)
        g.cube(leg, (s * 4 - 3.5, 0, -3.5), (7, 20, 7), skin)
    g.write(humanoid_anims())
    return g.img


def archconjurer():
    """Floating rogue mage: tall pointed purple hood over a dark face with violet eyes, gold-trimmed robes,
    a crooked staff with a purple orb, three amethyst crystals circling the head."""
    g = Geo("captain_arcane", 256, 128, 105)
    robe = solid("4e2a70", "3a1e54", "5e3684", n=5)
    GOLD = "d8b050"

    def robe_front(geo, r):
        x, y, w, h = r
        geo.fill((x + w // 2 - 1, y, 2, h), hexc(GOLD), 0.05)
        geo.fill((x, y + h - 2, w, 1), hexc(GOLD), 0.05)

    def robe_back(geo, r):
        x, y, w, h = r
        geo.fill((x, y + h - 3, w, 1), hexc(GOLD), 0.05)

    def hood_face(geo, r):
        x, y, w, h = r
        geo.fill((x + 1, y + 1, w - 2, h - 2), hexc("0e0814"), 0)
        geo.fill((x + 1, y, w - 2, 1), hexc(GOLD), 0)
        geo.fill((x + 2, y + 3, 2, 1), hexc("c050ff"), 0)
        geo.fill((x + w - 4, y + 3, 2, 1), hexc("c050ff"), 0)

    amethyst = solid("a070e0", "7040b0", "e0c8ff", n=3)
    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 14, 0), root)
    g.cube(body, (-4, 14, -2), (8, 12, 4), detail(robe, front=robe_front))
    g.cube(body, (-5, 0, -3), (10, 15, 6), detail(robe, front=robe_front, back=robe_back))   # robe skirt
    head = g.bone("head", (0, 26, 0), body)
    g.cube(head, (-4, 26, -4), (8, 8, 8), detail(robe, front=hood_face), 0.3)
    g.cube(head, (-3, 34, -2), (6, 3, 6), robe)
    g.cube(head, (-2, 37, -1), (4, 3, 4), robe)
    g.cube(head, (-1, 40, 0), (2, 3, 2), robe)
    for s, name in ((-1, "right_arm"), (1, "left_arm")):
        arm = g.bone(name, (s * 6, 24, 0), body)
        x0 = -8 if s < 0 else 4
        g.cube(arm, (x0, 12, -2), (4, 12, 4), detail(robe))
        g.cube(arm, (x0, 12, -2), (4, 2, 4), solid(GOLD, "a88030"), 0.15)
        g.cube(arm, (x0 + 0.5, 10, -1.5), (3, 2, 3), solid("b07858"))                       # hand
    g.cube("right_arm", (-6.5, -2, -6), (1, 30, 1), solid("5a3a20", "3a2412"))               # crooked staff
    g.cube("right_arm", (-7.5, 26, -7), (3, 3, 3), solid("b040f0", "8020c0", "ffffff"))     # orb
    orbit = g.bone("orbit", (0, 34, 0), head)
    for i in range(3):
        a = i * 2 * math.pi / 3
        cx, cz = 9 * math.cos(a), 9 * math.sin(a)
        g.cube(orbit, (round(cx) - 1, 33 + i, round(cz) - 1), (2, 4, 2), amethyst)
    orb = {"orbit": {"rotation": spin(4.0)}}
    g.write(humanoid_anims(extra_idle=orb, extra_walk=orb, extra_attack={
        "orbit": {"rotation": spin(0.6)},
        "right_arm": {"rotation": {"0.0": [0, 0, 0], "0.25": [-120, 0, 10], "0.45": [-90, 0, 0], "0.6": [0, 0, 0]}},
    }, float_bob=True))
    return g.img


# --------------------------------------------------------------------------- raid troops and Stewards (player skins)
TROOPS = {
    # Bandits: dark hood, leather and brown straps.
    "stone": dict(name="bandit", skin="c89468", hair="2a1e14", eyes="3a2a1a", hood="3a3430", stubble=True, fringe=1,
                  top="7a4e2c", strap="3a2616", sleeve="5e3e24", legs="4e3824", boots="2e2016", gloves="3a2616", cuffs=False),
    # Skeletal dread soldiers: bone with rusted plates and teal eyes.
    "dread": dict(name="dread_soldier", skin="d8d0b0", hair="d8d0b0", eyes="40e0d8", skull=True, fringe=0,
                  top="7a6a5a", chain="6a5e52", strap="5a4030", sleeve="d8d0b0", legs="c8c0a0", boots="6a5a4a",
                  pauldrons="8a5a40", cuffs=False),
    # Vine archers: living wood with a leaf crown and glowing green eyes.
    "sylvan": dict(name="vine_archer", skin="8a8458", hair="4e8a2e", eyes="b4ff60", bark=True, leaf_hair=True, fringe=1,
                   top="6e6a40", strap="4e8a2e", sleeve="6e6a40", legs="5e5a36", boots="4a4424", gloves="4e8a2e", cuffs=False),
    # Mine goblins: green skin, goggles and a leather apron.
    "dwarven": dict(name="goblin", skin="6a9a3a", hair="3a2a1a", eyes="f0c040", fringe=1, goggles="8a6a3a", lens="f0b040",
                    ears=True, top="7a5a3a", apron="5a3e22", sleeve="6a4a30", legs="4a3a2a", boots="3a2a1e", gloves="5a3e22",
                    cuffs=False),
    # Rogue apprentices: pale faces lit by violet eyes under a purple hood, robes with gold trim.
    "arcane": dict(name="apprentice", skin="d4b8a8", hair="3a2450", eyes="c050ff", hood="5a2e84", fringe=1, robe="5a2e84",
                   top="5a2e84", trim="d8b050", sleeve="4a2470", legs="4a2470", boots="2a1a3a", amulet="c050ff", cuffs=True),
}

# After kingdoms/concept/30-hearts-stewards.png. Every Steward has a clear, lit face (the dread one too: an ashen
# face under the hood, not a black void).
STEWARDS = {
    # blue coat with gold trim, buttons and epaulettes, white gloves
    "stone": dict(name="steward_stone", skin="dca47c", hair="5a3a22", eyes="3a5a8a", fringe=1, top="2848a0", trim="e0b848",
                  buttons="e0b848", sleeve="2848a0", legs="202438", boots="3a2a1e", gloves="f0f0f0", pauldrons="e0b848",
                  cuffs=True),
    # charcoal hooded robe, crimson front and cape, silver chain with a teal stone, ashen face
    "dread": dict(name="steward_dread", skin="cdb9ac", hair="c8c8d0", brow="5a5560", eyes="2aa8a0", hood="453c50", fringe=1,
                  robe=True, top="453c50", trim="b02434", trim_metal=False, cape="8a1c2a", sleeve="453c50", legs="2e2838",
                  boots="2a2430", gloves="5a5562", amulet="40e0d8", belt="6a6470", cuffs=True),
    # blond elf in a white robe with green trim and a gold circlet
    "sylvan": dict(name="steward_sylvan", skin="f0c8a0", hair="f0dc90", eyes="3a8a3a", long_hair=True, fringe=1, ears=True,
                   top="f0ecd8", trim="4e9a34", trim_metal=False, sleeve="f0ecd8", legs="4e9a34", boots="6a4a2a", robe=True,
                   circlet="e0b848", gem="60d080", sash="4e9a34", cuffs=True),
    # ginger beard, brass goggles, leather apron over a work shirt, steel shoulder plates
    "dwarven": dict(name="steward_dwarven", skin="dca47c", hair="a8521c", eyes="3a2a1a", beard="a8521c", beard_rows=4,
                    goggles="b08a3a", lens="8ad0e0", fringe=1, top="7a5236", apron="4e3422", sleeve="b8a078",
                    pauldrons="8a8a90", legs="4a3a2a", boots="3a2a1e", gloves="4a3020", cuffs=False),
    # purple hooded robe with gold trim and an amethyst pendant
    "arcane": dict(name="steward_arcane", skin="dca47c", hair="3a2a1e", eyes="8a4ac8", hood="6a36a0", hood_trim=True, fringe=1,
                   robe=True, top="6a36a0", trim="e0b848", sleeve="6a36a0", legs="3a1e54", boots="2a1a3a", amulet="c070ff",
                   cuffs=True),
}


def paint_people():
    done = {}
    for theme, spec in TROOPS.items():
        img = people.paint(spec)
        img.save(out("textures", "entity", "enemy", "raid_" + theme + ".png"))
        done["raid_" + theme] = img
    for theme, spec in STEWARDS.items():
        img = people.paint(spec)
        img.save(out("textures", "entity", "npc", "steward_" + theme + ".png"))
        done["steward_" + theme] = img
    return done


if __name__ == "__main__":
    models = {"dread": dread_reaver(), "stone": bandit_warlord(), "sylvan": mossback_elder(),
              "dwarven": deep_troll(), "arcane": archconjurer()}
    people = paint_people()
    if len(sys.argv) > 1:
        sheet = Image.new("RGBA", (256 * 5, 128 + 128), (40, 40, 48, 255))
        for i, im in enumerate(models.values()):
            sheet.paste(im, (i * 256, 0), im)
        for i, im in enumerate(people.values()):
            sheet.paste(im.resize((128, 128), Image.NEAREST), (i * 128, 128), im.resize((128, 128), Image.NEAREST))
        sheet.save(sys.argv[1])
    print("wrote", len(models), "captains and", len(people), "skins")
