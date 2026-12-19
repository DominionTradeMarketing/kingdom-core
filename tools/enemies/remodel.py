"""Reference-based remodels of the world enemies (round 3 of enemy art). See sculpt.py for the rules.

Each make_* writes geo/entity/<name>.geo.json, animations/entity/<name>.animation.json and textures/entity/<name>.png
with the same bone names and animation names the Java side already uses.
"""
import math

import sculpt as S
from sculpt import Mat, Ramp, keys, osc, overlay, put, rect

# ---- shared palettes (darkest -> lightest, hue-shifted: cool shadows, warm lights) -------------------------------
STONE = Ramp("2f3631", "454e46", "5f6a5e", "7b8677", "9aa391", "b7bda9")
MOSS = Ramp("1f3a1c", "2f5424", "45742c", "5f9433", "82b240", "a6cc5c")
IVORY = Ramp("6e6250", "9a8c70", "c8bb98", "e8dfc4", "fbf6e6")
AMBER = Ramp("5a2a06", "a85a0c", "e89a1c", "ffd04a", "fff0a0")
MUSH_RED = Ramp("4e0c10", "8a161a", "c02a24", "e2503a")
MUSH_BROWN = Ramp("3e2618", "5e3c24", "7e5634", "a07650")
STEM = Ramp("8a7e66", "b8ab8c", "ddd2b4", "f2ead2")


def make_mossback_troll(name="mossback_troll", stone=STONE, moss=MOSS, eye=AMBER, seed=11, loin=None, decor="garden",
                        tusks="both", nose=(2.4, 3, 1.5), smooth=False):
    """Mossback Troll, matched to the Gemini concept (enemies/concept/mossback-troll.png) with brute proportions from
    Mowzie's Frostmaw and Alex's gorilla: hunched, head low and forward, huge mossy shoulders, long arms with heavy
    forearms and big hands that almost drag, short bowed legs, a garden growing on its back."""
    g = S.Model(name, 256, 256, seed)
    skin = Mat(stone, seed=seed, scale=3.2, lo=0.12, hi=0.86) if smooth else Mat(stone, seed=seed, scale=2.2, lo=0.2, hi=0.74)
    skin_dark = Mat(stone, mid=2, seed=seed + 1, scale=2.0, lo=0.3, hi=0.85)
    # moss: the cover material lapping over the top of the body (moss, snow, river weed). None = bare skin.
    mossm = Mat(moss, seed=seed + 2, scale=2.0, lo=0.3, hi=0.66) if moss else None
    moss_shadow = stone[1]
    mossy = overlay(skin, S.drip(mossm, band=1, var=3, shadow=moss_shadow, seed=seed)) if moss else skin
    mossy_deep = overlay(skin, S.drip(mossm, band=3, var=3, shadow=moss_shadow, seed=seed + 7)) if moss else skin
    loin = loin or moss
    drape = S.ragged_plane(Mat(loin, mid=2, seed=seed + 3, scale=1.6, ao=False), var=4, holes=0.05, seed=seed)
    cap_mat = overlay(mossm, S.drip(mossm, band=1, var=1)) if moss else skin
    grass = S.blades(moss, seed=seed)
    fern = S.blades(Ramp("1a3418", "2a5a22", "3f7a2a", "6aa03a"), seed=seed + 1, density=0.7)

    def mushroom_cap(ramp):
        def fn(geo, f):
            Mat(ramp, mid=2, seed=seed, scale=1.5)(geo, f)
            for face in ("top", "north", "south", "east", "west"):
                fx, fy, w, h = f[face]
                for (x, y) in ((1, 0), (w - 2, h - 1), (w // 2, h // 2)):
                    if ramp is MUSH_RED and 0 <= x < w and 0 <= y < h and (x + y + fx) % 2 == 0:
                        put(geo, f, face, x, y, "f2ece0")
        return fn

    def face_paint(geo, f):
        skin(geo, f)
        fx, fy, w, h = f["north"]
        rect(geo, f, "north", 0, 0, w, 3, stone[1])              # shade under the brow ridge (rows 0-2 sit behind it)
        rect(geo, f, "north", 1, 3, w - 2, 1, stone[1])
        for ex in (1, w - 4):                                    # small, deep-set amber eyes with a dark pupil
            rect(geo, f, "north", ex, 3, 3, 1, eye[3])
            put(geo, f, "north", ex + (2 if ex == 1 else 0), 3, eye[0])
            put(geo, f, "north", ex + 1, 3, eye[4])
        rect(geo, f, "north", 2, 4, 1, 1, stone[2])              # cheek creases
        rect(geo, f, "north", w - 3, 4, 1, 1, stone[2])
        rect(geo, f, "north", 4, 5, 2, 1, stone[1])              # nostril shadow under the nose

    def brow_paint(geo, f):
        skin(geo, f)
        fx, fy, w, h = f["north"]
        rect(geo, f, "north", 0, h - 1, w, 1, stone[1])
        rect(geo, f, "north", w // 2 - 1, h - 1, 2, 1, stone[2])
        rect(geo, f, "bottom", 0, 0, f["bottom"][2], f["bottom"][3], stone[0])
        if mossm:
            S.drip(mossm, band=1, var=1, sides=("south", "east", "west"), seed=seed + 4)(geo, f)

    def jaw_paint(geo, f):
        skin(geo, f)
        fx, fy, w, h = f["north"]
        rect(geo, f, "north", 1, 0, w - 2, 1, "2a1c1a")         # dark mouth gap along the top edge
        for x in range(2, w - 2, 2):
            put(geo, f, "north", x, 0, IVORY[1])                 # little lower teeth
        rect(geo, f, "top", 1, 0, f["top"][2] - 2, f["top"][3] - 2, "3a2224")

    def tusk_paint(geo, f):
        Mat(IVORY, mid=2, seed=seed, scale=1.2)(geo, f)
        fx, fy, w, h = f["north"]
        rect(geo, f, "north", 0, h - 1, w, 1, IVORY[1])
        rect(geo, f, "top", 0, 0, f["top"][2], f["top"][3], IVORY[4])

    def nail_paint(geo, f):
        Mat(IVORY, mid=1, seed=seed, scale=1.2)(geo, f)

    def hand_paint(geo, f):
        skin(geo, f)
        fx, fy, w, h = f["north"]
        for x in range(1, w - 1, 3):                               # knuckle creases
            put(geo, f, "north", x + 2, 1, stone[1])

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 15, 2), root)
    g.cube(body, (-7.5, 12, -3.5), (15, 10, 10), skin)                                   # gut and hips
    g.plane(body, (-6.5, 4, -3.7), 13, 10, drape)                                       # loincloth front (moss/hide)
    g.plane(body, (-6.5, 5, 6.7), 13, 9, drape)                                         # and back
    belt = Mat(loin, mid=1, seed=seed + 5, scale=1.5)
    g.cube(body, (-7.8, 11.5, -3.8), (15.6, 3, 10.6), overlay(belt, S.drip(belt, band=2, var=1)))  # belt

    chest = g.bone("chest", (0, 21, 2), body, rotation=(22, 0, 0))
    g.cube(chest, (-11, 21, -5.5), (22, 12, 13), mossy)                                  # barrel chest
    g.cube(chest, (-10.5, 32, -4.5), (21, 5, 12), mossy_deep)                            # mossy hump
    if moss:
        g.cube(chest, (-7, 36.5, -2.5), (14, 2.5, 8), cap_mat)                              # top of the hump
        g.plane(chest, (-8, 26, 7.6), 16, 7, drape)                                     # moss hanging down the back
    for i, (x, z, w, h, t) in ([] if decor != "garden" else enumerate(((-6, -1, 5, 6, 10), (3, 2, 6, 7, 30), (-1, 4, 4, 5, 0), (7, -2, 4, 4, 15),
                                         (-8, 5, 4, 5, 20), (1, -3, 5, 4, 40)))):
        g.tuft(chest, (x, 37 if abs(x) < 7 else 36, z), w, h, grass if i % 2 == 0 else fern, turn=t)
    # mushrooms: two red, two brown
    for (x, z, hgt, cap, ramp) in ([] if decor != "garden" else ((-4, 1, 3, 4, MUSH_RED), (5, 4, 2, 3, MUSH_RED),
                                                                (-9, 3, 2, 3, MUSH_BROWN), (8, 0, 2, 3, MUSH_BROWN))):
        base = 39 if abs(x) < 7 else 37
        g.cube(chest, (x - 0.5, base, z - 0.5), (1, hgt, 1), Mat(STEM, seed=seed))
        g.cube(chest, (x - cap / 2, base + hgt, z - cap / 2), (cap, 1.5, cap), mushroom_cap(ramp))

    head = g.bone("head", (0, 29, -5), chest, rotation=(-30, 0, 0))
    g.cube(head, (-5, 24, -15), (10, 9, 10), face_paint)                                   # skull
    g.cube(head, (-5.5, 31, -15.8), (11, 2.5, 4), brow_paint)                            # heavy brow ridge
    g.cube(head, (-nose[0] / 2, 27.5, -15 - nose[2] + 0.3), nose, skin)                 # nose
    if moss:
        g.cube(head, (-4, 33, -12), (8, 1.5, 6), cap_mat)                                  # moss cap
    if decor == "garden":
        g.tuft(head, (1, 34.5, -9), 4, 4, grass)
    for sx in (-1, 1):
        g.cube(head, (5 if sx > 0 else -7, 28, -11), (2, 3, 1.5), skin, rot=(0, 20 * sx, -25 * sx),
               pivot=(5 * sx, 29, -10.5))                                                  # ears
    jaw = g.bone("jaw", (0, 26, -6), head)
    g.cube(jaw, (-5.5, 22, -16.5), (11, 4, 10), jaw_paint)                              # underbite jaw
    for sx in (-1, 1):
        x = 3 if sx > 0 else -5
        th = 2 if (tusks == "broken" and sx > 0) else 4                                    # Grimtooth's broken tusk
        if tusks:
            g.cube(jaw, (x, 25, -16.6), (2, th, 2), tusk_paint, rot=(0, 0, -12 * sx), pivot=(x + 1, 25, -15.6))
    troll_decor(g, decor, chest, head, jaw, seed)

    for side, sx in (("right", -1), ("left", 1)):
        arm = g.bone(f"{side}_arm", (11 * sx, 30, 1), chest, rotation=(-14, 0, -6 * sx))
        xo = lambda a, w: (a if sx > 0 else -a - w)  # noqa: E731  mirror an x origin for the right side
        g.cube(arm, (xo(9.5, 10), 26, -4.5), (10, 8, 10), mossy_deep)                   # boulder shoulder
        g.cube(arm, (xo(10.5, 7), 14, -3), (7, 13, 8), skin)                              # upper arm
        if moss:
            g.plane(arm, (xo(9.5, 10), 23, -4.7), 10, 4, drape)                          # moss over the shoulder front
        if decor == "garden":
            g.tuft(arm, (14 * sx, 35, 0), 4, 4, grass, turn=20 * sx)
        troll_shoulder_decor(g, decor, arm, sx, seed)
        fore = g.bone(f"{side}_forearm", (14 * sx, 15, 1), arm, rotation=(-10, 0, 0))
        fore_mat = overlay(skin, S.drip(mossm, band=2, var=2, sides=("south", "east", "west"), top=False,
                                        seed=seed + 9 * sx)) if moss else skin
        g.cube(fore, (xo(9.5, 10), 3, -4), (10, 13, 10), fore_mat)
        hand = g.bone(f"{side}_hand", (14 * sx, 4, 1), fore)
        g.cube(hand, (xo(10, 9), -2, -4.5), (9, 6, 10), hand_paint)
        if decor == "grimtooth" and sx < 0:
            grimtooth_maul(g, hand, seed)
        for i, fxo in enumerate((0.3, 3.3, 6.3)):
            g.cube(hand, (xo(10 + fxo, 2.4), -3, -6.5), (2.4, 3, 3), skin)               # thick fingers
            g.cube(hand, (xo(10.2 + fxo, 2), -3, -7.3), (2, 1.5, 1), nail_paint)
        g.cube(hand, (xo(7.6, 2.5), -1, -3), (2.5, 3, 3), skin)         # thumb (inside)

        leg = g.bone(f"{side}_leg", (5 * sx, 14, 1.5), root)
        g.cube(leg, (xo(1.5, 8), 6, -2.5), (8, 9, 8.5), skin)                             # thick thigh
        shin = g.bone(f"{side}_shin", (5.5 * sx, 6.5, 1.5), leg)
        g.cube(shin, (xo(2, 7), 1.5, -2), (7, 6, 7), skin_dark)
        g.cube(shin, (xo(1.5, 8), 0, -5.5), (8, 2.5, 10), skin)                           # broad foot
        for fxo in (0.2, 2.9, 5.6):
            g.cube(shin, (xo(1.5 + fxo, 2.2), 0, -7), (2.2, 2, 1.6), skin)                # toes
            g.cube(shin, (xo(1.6 + fxo, 2), 0, -8), (2, 1, 1), nail_paint)

    # ---- animations (bone names match MossbackTroll.java: idle, walk, attack, sleep) ----
    def arm_pair(L, amp, base=(0, 0, 0), phase=0.0):
        return {"right_arm": {"rotation": osc(L, (amp, 0, 0), base, phase)},
                "left_arm": {"rotation": osc(L, (-amp, 0, 0), base, phase)}}

    W = 1.5
    walk = {
        "root": {"position": osc(W, (0, 0.9, 0), (0, -0.4, 0), 0, 2)},
        "body": {"rotation": osc(W, (0, 4, 4), (4, 0, 0))},
        "chest": {"rotation": osc(W, (1.5, -5, 0), (0, 0, 0), 0.4, 1)},
        "head": {"rotation": osc(W, (2, 4, -4), (0, 0, 0), 0.6)},
        "jaw": {"rotation": osc(W, (3, 0, 0), (4, 0, 0), 0, 2)},
        "right_leg": {"rotation": osc(W, (26, 0, 0), (0, 0, 0))},
        "left_leg": {"rotation": osc(W, (-26, 0, 0), (0, 0, 0))},
        "right_shin": {"rotation": osc(W, (14, 0, 0), (12, 0, 0), -1.4)},
        "left_shin": {"rotation": osc(W, (-14, 0, 0), (12, 0, 0), -1.4)},
        "right_arm": {"rotation": osc(W, (-22, 0, 0), (0, 0, 0))},
        "left_arm": {"rotation": osc(W, (22, 0, 0), (0, 0, 0))},
        "right_forearm": {"rotation": osc(W, (-14, 0, 0), (-10, 0, 0), -0.9)},
        "left_forearm": {"rotation": osc(W, (14, 0, 0), (-10, 0, 0), -0.9)},
        "right_hand": {"rotation": osc(W, (-10, 0, 0), (0, 0, 0), -1.6)},
        "left_hand": {"rotation": osc(W, (10, 0, 0), (0, 0, 0), -1.6)},
    }
    I = 3.2
    idle = {
        "root": {"position": osc(I, (0, 0.35, 0))},
        "chest": {"rotation": osc(I, (2, 0, 0), (0, 0, 0))},
        "head": {"rotation": osc(I, (2, 6, 2), (0, 0, 0), 0.5)},
        "jaw": {"rotation": osc(I, (4, 0, 0), (5, 0, 0), 1.0)},
        "right_arm": {"rotation": osc(I, (2, 0, 2), (0, 0, 0), 0.7)},
        "left_arm": {"rotation": osc(I, (2, 0, -2), (0, 0, 0), 0.7)},
        "right_forearm": {"rotation": osc(I, (-3, 0, 0), (-6, 0, 0), 1.2)},
        "left_forearm": {"rotation": osc(I, (-3, 0, 0), (-6, 0, 0), 1.2)},
        "right_hand": {"rotation": osc(I, (-4, 0, 0), (0, 0, 0), 1.6)},
        "left_hand": {"rotation": osc(I, (-4, 0, 0), (0, 0, 0), 1.6)},
    }
    attack = {  # two-fisted overhead smash with anticipation and follow-through
        "root": {"position": keys((0, [0, 0, 0]), (0.3, [0, 1.2, 1]), (0.45, [0, -2.5, -2]), (0.9, [0, 0, 0]))},
        "chest": {"rotation": keys((0, [0, 0, 0]), (0.3, [-22, 0, 0]), (0.45, [24, 0, 0]), (0.6, [20, 0, 0]), (0.9, [0, 0, 0]))},
        "head": {"rotation": keys((0, [0, 0, 0]), (0.3, [12, 0, 0]), (0.45, [-16, 0, 0]), (0.9, [0, 0, 0]))},
        "jaw": {"rotation": keys((0, [0, 0, 0]), (0.3, [28, 0, 0]), (0.5, [8, 0, 0]), (0.9, [0, 0, 0]))},
        "right_arm": {"rotation": keys((0, [0, 0, 0]), (0.3, [-165, 0, -10]), (0.45, [-30, 0, 0]), (0.65, [-24, 0, 0]), (0.9, [0, 0, 0]))},
        "left_arm": {"rotation": keys((0, [0, 0, 0]), (0.3, [-165, 0, 10]), (0.45, [-30, 0, 0]), (0.65, [-24, 0, 0]), (0.9, [0, 0, 0]))},
        "right_forearm": {"rotation": keys((0, [0, 0, 0]), (0.3, [-40, 0, 0]), (0.45, [0, 0, 0]), (0.9, [0, 0, 0]))},
        "left_forearm": {"rotation": keys((0, [0, 0, 0]), (0.3, [-40, 0, 0]), (0.45, [0, 0, 0]), (0.9, [0, 0, 0]))},
        "right_leg": {"rotation": keys((0, [0, 0, 0]), (0.45, [-14, 0, 0]), (0.9, [0, 0, 0]))},
        "left_leg": {"rotation": keys((0, [0, 0, 0]), (0.45, [-14, 0, 0]), (0.9, [0, 0, 0]))},
        "right_shin": {"rotation": keys((0, [0, 0, 0]), (0.45, [24, 0, 0]), (0.9, [0, 0, 0]))},
        "left_shin": {"rotation": keys((0, [0, 0, 0]), (0.45, [24, 0, 0]), (0.9, [0, 0, 0]))},
    }
    sleep = {  # curled into a mossy mound, back to the sky (concept art, right)
        "root": {"position": {"0.0": [0, -9, 0]}},
        "body": {"rotation": osc(4.0, (1.5, 0, 0), (55, 0, 0))},
        "chest": {"rotation": {"0.0": [18, 0, 0]}},
        "head": {"rotation": {"0.0": [-10, 0, 0]}},
        "jaw": {"rotation": {"0.0": [2, 0, 0]}},
        "right_arm": {"rotation": {"0.0": [-58, 0, -18]}},
        "left_arm": {"rotation": {"0.0": [-58, 0, 18]}},
        "right_forearm": {"rotation": {"0.0": [-60, 25, 0]}},
        "left_forearm": {"rotation": {"0.0": [-60, -25, 0]}},
        "right_leg": {"rotation": {"0.0": [-80, 12, 0]}},
        "left_leg": {"rotation": {"0.0": [-80, -12, 0]}},
        "right_shin": {"rotation": {"0.0": [90, 0, 0]}},
        "left_shin": {"rotation": {"0.0": [90, 0, 0]}},
    }
    g.write({
        "idle": {"loop": True, "animation_length": I, "bones": idle},
        "walk": {"loop": True, "animation_length": W, "bones": walk},
        "attack": {"loop": False, "animation_length": 0.9, "bones": attack},
        "sleep": {"loop": True, "animation_length": 4.0, "bones": sleep},
    }, bounds=(5, 5))
    return g.img


FEATHER = Ramp("2a1e18", "43302a", "5e4434", "7b5a40", "9c7a56", "c0a07a")
FEATHER_TIP = Ramp("1a1210", "2a1e18", "43302a", "5e4434")
CREAM = Ramp("7a6450", "a88e6c", "ccb48c", "e6d6b0", "f6ecd2")
SKIN_TAN = Ramp("5e3a2c", "8e5e48", "b8846a", "d6a488", "eec4a4")
HAIR = Ramp("0e0b0c", "1a1416", "2a2124", "3e3234", "54443f")
SCALE_Y = Ramp("4a3c14", "7a6624", "a89038", "ccb450", "e8d878")
TALON = Ramp("0e0c0e", "1c181a", "2e2a2c", "46403e")


def make_cliff_harpy(name="cliff_harpy", seed=77):
    """Cliff Harpy, matched to enemies/concept/13-mountains-snow.png (left): a wild-haired woman whose arms are
    eagle wings (flight feathers hang from the arm like a cloak), feathered body, and raptor legs bent like a bird's
    with yellow scaly shins and black talons. Silhouette refs: Alex's Mobs birds, Mowzie's Umvuthana feather planes."""
    g = S.Model(name, 256, 128, seed)
    plume = Mat(FEATHER, seed=seed, scale=1.6, streak=True)
    plume_dark = Mat(FEATHER, mid=1, seed=seed + 1, scale=1.6, streak=True)
    cream = Mat(CREAM, seed=seed + 2, scale=1.4)
    skin = Mat(SKIN_TAN, seed=seed, scale=3.0, lo=0.15, hi=0.9)
    hair = Mat(HAIR, seed=seed + 3, scale=1.2, streak=True)
    scaly = Mat(SCALE_Y, seed=seed + 4, scale=1.0, lo=0.35, hi=0.65)
    talon = Mat(TALON, seed=seed, scale=1.0)
    flight = S.feathers_plane(FEATHER, FEATHER_TIP, length_var=2, seed=seed, bar_every=3, slope=1.2)
    flight2 = S.feathers_plane(FEATHER, FEATHER_TIP, length_var=2, seed=seed + 5, bar_every=3, slope=1.6)
    skirt = S.feathers_plane(Ramp("2a1e18", "3a2a22", "4e3a2e", "6a4e3a", "866448"), FEATHER_TIP, length_var=3, seed=seed + 6)
    strands = S.ragged_plane(hair, edge="bottom", var=5, seed=seed + 7)
    spikes = S.ragged_plane(hair, edge="top", var=4, seed=seed + 8)

    def face(geo, f):
        skin(geo, f)
        fx, fy, w, h = f["north"]                          # 6 x 6
        rect(geo, f, "north", 0, 0, w, 1, HAIR[2])          # fringe
        put(geo, f, "north", 2, 1, HAIR[2])
        rect(geo, f, "north", 0, 1, 2, 1, HAIR[1]); rect(geo, f, "north", 4, 1, 2, 1, HAIR[1])   # angry slanted brows
        put(geo, f, "north", 0, 2, HAIR[2]); put(geo, f, "north", 5, 2, HAIR[2])
        put(geo, f, "north", 1, 2, "ffcc3a"); put(geo, f, "north", 4, 2, "ffcc3a")                # fierce amber eyes
        put(geo, f, "north", 2, 2, SKIN_TAN[2]); put(geo, f, "north", 3, 2, SKIN_TAN[2])
        put(geo, f, "north", 1, 3, SKIN_TAN[1]); put(geo, f, "north", 4, 3, SKIN_TAN[1])          # sharp cheekbones
        put(geo, f, "north", 2, 3, SKIN_TAN[4]); put(geo, f, "north", 3, 3, SKIN_TAN[2])          # nose light/shade
        put(geo, f, "north", 2, 4, "7a3a32"); put(geo, f, "north", 3, 4, SKIN_TAN[1])             # thin mouth
        rect(geo, f, "north", 1, 5, 4, 1, SKIN_TAN[1])                                            # jaw shade

    def chest(geo, f):
        plume(geo, f)
        fx, fy, w, h = f["north"]
        for y in range(h):                                   # pale breast plumage in a V
            inset = max(0, 2 - y // 2)
            for x in range(inset, w - inset):
                put(geo, f, "north", x, y, cream.px("north", x, y, w, h, fx, fy))

    def thigh(geo, f):
        plume(geo, f)

    def foot(geo, f):
        scaly(geo, f)
        fx, fy, w, h = f["north"]
        rect(geo, f, "north", 0, h - 1, w, 1, TALON[1])

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 15, 0), root, rotation=(8, 0, 0))
    g.cube(body, (-3, 13, -1.8), (6, 4, 3.6), plume_dark)                                     # hips
    for z, rotx in ((-2.2, -12), (2.2, 12)):                                                 # feather skirt front/back
        g.plane(body, (-4, 7, z), 8, 7, skirt, rot=(rotx, 0, 0), pivot=(0, 14, z))
    for sx in (-1, 1):
        g.plane(body, (-2.5, 8, 4 * sx if False else 0), 5, 6, skirt, rot=(0, 90, 12 * sx), pivot=(4 * sx, 14, 0))
    torso = g.bone("torso", (0, 17, 0), body)
    g.cube(torso, (-2.5, 17, -1.5), (5, 4, 3), plume)                                       # narrow waist
    g.cube(torso, (-3.5, 20.5, -2), (7, 5, 4), chest)                                       # chest
    g.cube(torso, (-4.5, 24, -2.6), (9, 2.5, 5.2), plume_dark)                              # feather ruff collar
    g.cube(torso, (-1, 25.5, -1), (2, 2, 2), skin)                                          # neck
    tail = g.bone("tail", (0, 14, 2), body, rotation=(40, 0, 0))
    for a in (-22, 0, 22):
        g.plane(tail, (-2.5, 3, 2), 5, 11, flight2, rot=(0, 0, a), pivot=(0, 14, 2))

    head = g.bone("head", (0, 27, 0), torso, rotation=(-8, 0, 0))
    g.cube(head, (-3, 27, -3.2), (6, 6, 6), face)
    g.cube(head, (-3.5, 31.5, -3.7), (7, 2.5, 7.2), hair)                                   # hair mass
    g.cube(head, (-3.6, 26, -0.6), (7.2, 6, 3.6), hair)                                     # back of the head
    g.plane(head, (-4.5, 18, 3.1), 9, 13, strands)                                         # long wild hair down the back
    for sx in (-1, 1):
        g.cube(head, (2.8 if sx > 0 else -3.8, 25.5, -3.4), (1, 7, 2.6), hair)           # side locks framing the face
        g.cube(head, (3 if sx > 0 else -4, 30, -1), (1, 2, 1), skin, rot=(0, 0, -30 * sx),
               pivot=(3 * sx, 30, -0.5))                                                    # pointed ears
    crest = g.bone("crest", (0, 33, 0), head)                                                # windswept spikes of hair
    for i, (x, rz, rx, hh) in enumerate(((-3, 50, -25, 4), (-1, 20, -50, 4), (1, -20, -50, 4), (3, -50, -25, 4),
                                         (0, 0, -75, 5), (-3, 75, 10, 4), (3, -75, 10, 4))):
        g.plane(crest, (x - 1.5, 32.5, -1 + i * 0.6), 3, hh, spikes, rot=(rx, 0, rz), pivot=(x, 32.5, -1 + i * 0.6))

    for side, sx in (("right", -1), ("left", 1)):
        xo = lambda a, w: (a if sx > 0 else -a - w)  # noqa: E731
        wing = g.bone(f"{side}_wing", (4 * sx, 25, 0), torso, rotation=(0, 0, 8 * sx))
        g.cube(wing, (xo(3.6, 3), 23, -1.5), (3, 3, 3), plume_dark)                         # feathered shoulder
        g.cube(wing, (xo(4, 2), 18, -1), (2, 6, 2), skin)                                   # upper arm
        g.plane(wing, (xo(4.5, 7), 8, 1.2), 7, 17, flight, rot=(0, -12 * sx, 0), pivot=(5 * sx, 24, 1.2))  # secondaries: a curtain facing forward
        tip = g.bone(f"{side}_wingtip", (5 * sx, 18.5, 0), wing)
        g.cube(tip, (xo(4, 2), 12, -1), (2, 7, 2), skin)                                    # forearm
        g.cube(tip, (xo(3.8, 2.4), 10, -1.8), (2.4, 2.5, 2.6), plume_dark)                   # feathered hand
        for tz in (-2.4, -0.9):
            g.cube(tip, (xo(4.2, 1), 8.5, tz), (1, 2, 1), talon)
        g.plane(tip, (xo(4.2, 10), 0, 1.4), 10, 19, flight2, rot=(0, -18 * sx, 0), pivot=(5 * sx, 18, 1.4))  # long primaries

        leg = g.bone(f"{side}_leg", (2 * sx, 14, 0), root)
        g.cube(leg, (xo(0.5, 3.4), 9, -2.2), (3.4, 6, 4.2), thigh, rot=(-18, 0, 0), pivot=(2 * sx, 14, 0))
        shin = g.bone(f"{side}_shin", (2.2 * sx, 9.5, -1.5), leg)
        g.cube(shin, (xo(1.4, 1.6), 2.5, -2), (1.6, 7.5, 1.6), scaly, rot=(28, 0, 0), pivot=(2.2 * sx, 9.5, -1.2))
        foot_b = g.bone(f"{side}_foot", (2.2 * sx, 3, 1.6), shin)
        g.cube(foot_b, (xo(1.4, 1.6), 0.5, 0.8), (1.6, 3, 1.6), scaly, rot=(-25, 0, 0), pivot=(2.2 * sx, 3, 1.6))
        for i, (dx, rot) in enumerate(((-0.9, 18), (0.3, 0), (1.5, -18))):                 # three forward talons
            px = 2.2 * sx + dx * sx
            g.cube(foot_b, (px - 0.5, 0, -3.2), (1, 1, 4), foot, rot=(0, rot * sx, 0), pivot=(px, 0, 0.8))
            g.cube(foot_b, (px - 0.5, -0.2, -4.2), (1, 1.2, 1), talon, rot=(0, rot * sx, 0), pivot=(px, 0, 0.8))
        g.cube(foot_b, (2.2 * sx - 0.5, 0, 1.8), (1, 1, 2.5), foot)                      # back talon

    # ---- animations: idle/walk are a hover (the harpy flies), attack is a talon dive ----
    F = 0.8
    beat = lambda amp, base, ph=0.0: osc(F, (0, 0, amp), (0, 0, base), ph)  # noqa: E731
    hover = {
        "root": {"position": osc(F, (0, 1.2, 0), (0, 2, 0), 1.6)},
        "right_wing": {"rotation": beat(-32, -100)}, "left_wing": {"rotation": beat(32, 100)},
        "right_wingtip": {"rotation": beat(-26, -14, -0.9)}, "left_wingtip": {"rotation": beat(26, 14, -0.9)},
        "torso": {"rotation": osc(F, (3, 0, 0), (0, 0, 0), 0.4)},
        "head": {"rotation": osc(F * 3, (4, 10, 0), (0, 0, 0))},
        "crest": {"rotation": osc(F, (6, 0, 0), (0, 0, 0), -0.6)},
        "right_leg": {"rotation": osc(F * 2, (6, 0, 0), (22, 0, 4))},
        "left_leg": {"rotation": osc(F * 2, (-6, 0, 0), (22, 0, -4))},
        "right_shin": {"rotation": {"0.0": [10, 0, 0]}}, "left_shin": {"rotation": {"0.0": [10, 0, 0]}},
        "right_foot": {"rotation": {"0.0": [30, 0, 0]}}, "left_foot": {"rotation": {"0.0": [30, 0, 0]}},
        "tail": {"rotation": osc(F, (5, 0, 0), (0, 0, 0), -1.2)},
    }
    walk = dict(hover)
    walk["body"] = {"rotation": {"0.0": [26, 0, 0]}}
    walk["head"] = {"rotation": {"0.0": [-18, 0, 0]}}
    walk["right_leg"] = {"rotation": {"0.0": [50, 0, 4]}}
    walk["left_leg"] = {"rotation": {"0.0": [50, 0, -4]}}
    attack = {
        "body": {"rotation": keys((0, [8, 0, 0]), (0.2, [-22, 0, 0]), (0.35, [30, 0, 0]), (0.6, [8, 0, 0]))},
        "right_wing": {"rotation": keys((0, [0, 0, -100]), (0.2, [0, 0, -135]), (0.35, [0, 0, -40]), (0.6, [0, 0, -100]))},
        "left_wing": {"rotation": keys((0, [0, 0, 100]), (0.2, [0, 0, 135]), (0.35, [0, 0, 40]), (0.6, [0, 0, 100]))},
        "right_leg": {"rotation": keys((0, [20, 0, 0]), (0.2, [40, 0, 0]), (0.35, [-75, 0, 0]), (0.6, [20, 0, 0]))},
        "left_leg": {"rotation": keys((0, [20, 0, 0]), (0.25, [40, 0, 0]), (0.4, [-75, 0, 0]), (0.6, [20, 0, 0]))},
        "right_foot": {"rotation": keys((0, [30, 0, 0]), (0.35, [-30, 0, 0]), (0.6, [30, 0, 0]))},
        "left_foot": {"rotation": keys((0, [30, 0, 0]), (0.4, [-30, 0, 0]), (0.6, [30, 0, 0]))},
        "head": {"rotation": keys((0, [0, 0, 0]), (0.2, [20, 0, 0]), (0.35, [-25, 0, 0]), (0.6, [0, 0, 0]))},
    }
    g.write({
        "idle": {"loop": True, "animation_length": F, "bones": hover},
        "walk": {"loop": True, "animation_length": F, "bones": walk},
        "attack": {"loop": False, "animation_length": 0.6, "bones": attack},
    }, bounds=(4, 4))
    return g.img


WOLF_FUR = Ramp("262c28", "3a423b", "525c52", "6c776a", "889284", "a6ae9e")


def make_moss_wolf(name="moss_wolf", fur=WOLF_FUR, moss=MOSS, eye="5cff5c", eye_core="d8ffd0", seed=71, flowers=True,
                   alpha=255):
    """Moss Wolf, matched to kingdoms/concept/36-moss-wolf-thorn-boar.png: a dire wolf (big shaggy shoulders and
    ruff, back sloping down to lean hips, long snarling muzzle, legs with real elbows and hocks, low bushy tail)
    with moss and little white flowers growing along its back. Pose/gait refs: Born in Chaos dire hounds,
    Fresh Animations wolf, Alex's Mobs froststalker."""
    g = S.Model(name, 128, 128, seed)
    pelt = Mat(fur, seed=seed, scale=1.3, streak=True, lo=0.3, hi=0.72)
    pelt_d = Mat(fur, mid=1, seed=seed + 1, scale=1.3, streak=True)
    mossm = Mat(moss, seed=seed + 2, scale=1.8)
    mossy = overlay(pelt, S.drip(mossm, band=2, var=3, shadow=fur[1], seed=seed))
    shag = S.ragged_plane(Mat(fur, mid=2, seed=seed + 3, scale=1.2, streak=True, ao=False), var=3, seed=seed)
    moss_shag = S.ragged_plane(Mat(moss, mid=2, seed=seed + 4, scale=1.4, ao=False), var=3, seed=seed + 1)
    grass = S.blades(moss, seed=seed, density=0.4)
    ivory = Mat(IVORY, seed=seed, scale=1.0)

    def head_paint(geo, f):
        pelt(geo, f)
        fx, fy, w, h = f["north"]                              # 7 x 6: heavy brow, glowing slit eyes
        rect(geo, f, "north", 0, 0, w, 2, fur[1])
        rect(geo, f, "north", 1, 2, 2, 1, eye); rect(geo, f, "north", w - 3, 2, 2, 1, eye)
        put(geo, f, "north", 2, 2, eye_core); put(geo, f, "north", w - 3, 2, eye_core)
        rect(geo, f, "north", 0, 3, w, 1, fur[2])

    def snout_paint(geo, f):
        pelt(geo, f)
        fx, fy, w, h = f["north"]
        rect(geo, f, "north", 0, h - 1, w, 1, "4a1c1c")         # snarl: gums
        for x in range(w):
            put(geo, f, "north", x, h - 1, IVORY[3] if x % 2 == 0 else "4a1c1c")
        rect(geo, f, "top", 1, 0, f["top"][2] - 2, 1, "121212")   # black nose at the tip
        for side in ("east", "west"):
            sx, sy, sw, sh = f[side]
            for x in range(sw):
                put(geo, f, side, x, sh - 1, IVORY[3] if x % 2 == 0 else "4a1c1c")
            rect(geo, f, side, 0, 0, sw, 1, fur[1])          # wrinkled snarl

    def jaw_paint(geo, f):
        pelt_d(geo, f)
        for side in ("north", "east", "west"):
            sx, sy, sw, sh = f[side]
            for x in range(sw):
                put(geo, f, side, x, 0, IVORY[3] if x % 2 == 1 else "4a1c1c")
        rect(geo, f, "top", 0, 0, f["top"][2], f["top"][3], "5a2224")

    def paw_paint(geo, f):
        pelt_d(geo, f)
        fx, fy, w, h = f["north"]
        for x in range(0, w, 2):
            put(geo, f, "north", x, h - 1, "141414")            # claws

    def flower(geo, f):
        for face, (fx, fy, w, h) in f.items():
            for y in range(h):
                for x in range(w):
                    geo.img.putpixel((fx + x, fy + y), S.rgba("f4f0e6"))
        if f["top"][2] >= 2:
            put(geo, f, "top", f["top"][2] // 2, f["top"][3] // 2, "f0c830")

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 13, 0), root)
    chest = g.bone("chest", (0, 13, -2), body)
    g.cube(chest, (-5, 7.5, -9), (10, 10.5, 9), mossy)                                     # shaggy shoulders
    g.plane(chest, (-4.5, 3.5, -9.2), 9, 6, shag)                                          # throat ruff
    g.plane(chest, (-5.2, 12, -9.3), 10.4, 6, moss_shag, rot=(-20, 0, 0), pivot=(0, 18, -9.3))  # moss mane over the neck
    hips = g.bone("hips", (0, 14, 0), body, rotation=(-7, 0, 0))
    g.cube(hips, (-4, 8.5, -0.5), (8, 7, 10.5), mossy)
    for (x, z, t) in ((-2, -6, 0), (2, -3, 30), (-1, 1, 15), (1.5, 5, 40), (-2.5, 3, 60)):
        bone = chest if z < 0 else hips
        g.tuft(bone, (x, 18 if z < 0 else 15.5, z), 4, 4, grass, turn=t)
    if flowers:
        for (x, z, bone) in ((-2.5, -4, chest), (2, 2, hips), (-1, 6, hips)):
            g.cube(bone, (x - 1, 17.6 if bone == chest else 15.1, z - 1), (2, 1, 2), flower)

    head = g.bone("head", (0, 15, -8), chest)
    g.cube(head, (-3.5, 11.5, -14), (7, 6, 6.5), head_paint)
    g.cube(head, (-2, 12, -19.5), (4, 3, 5.6), snout_paint)
    for sx in (-1, 1):
        g.cube(head, (1.2 if sx > 0 else -3.4, 17, -11.5), (2.2, 3.5, 1.4), pelt_d, rot=(-10, 0, -14 * sx),
               pivot=(2.3 * sx, 17, -11))                                                   # tall pointed ears
        g.cube(head, (2.8 if sx > 0 else -3.8, 11, -12), (1, 4, 4), pelt, rot=(0, 0, -10 * sx),
               pivot=(3.3 * sx, 15, -10))                                                   # cheek fur
    jaw = g.bone("jaw", (0, 12, -13.5), head, rotation=(4, 0, 0))
    g.cube(jaw, (-1.8, 10.5, -19), (3.6, 1.6, 5.4), jaw_paint)

    legs = {}
    for name, sx, front in (("front_right", -1, True), ("front_left", 1, True), ("back_right", -1, False), ("back_left", 1, False)):
        xo = lambda a, w: (a if sx > 0 else -a - w)  # noqa: E731
        if front:
            leg = g.bone(name, (3 * sx, 11, -5), root)
            g.cube(leg, (xo(1.6, 3), 5, -6.5), (3, 7, 3.2), pelt)                          # upper foreleg
            low = g.bone(name + "_low", (3.1 * sx, 5.5, -5), leg)
            g.cube(low, (xo(1.8, 2.6), 1, -6.3), (2.6, 5, 2.6), pelt_d)
            g.cube(low, (xo(1.6, 3), 0, -7.3), (3, 1.5, 3.4), paw_paint)
        else:
            leg = g.bone(name, (2.8 * sx, 13, 5), root)
            g.cube(leg, (xo(1, 3.6), 6.5, 2.5), (3.6, 7, 5), pelt, rot=(14, 0, 0), pivot=(2.8 * sx, 13, 5))  # haunch
            low = g.bone(name + "_low", (2.8 * sx, 7, 7.5), leg)
            g.cube(low, (xo(1.5, 2.6), 1, 6.5), (2.6, 6.5, 2.6), pelt_d, rot=(-22, 0, 0), pivot=(2.8 * sx, 7, 7.5))  # hock
            g.cube(low, (xo(1.4, 2.8), 0, 3.2), (2.8, 1.5, 3.4), paw_paint)
        legs[name] = leg
    tail = g.bone("tail", (0, 14.5, 9.5), hips, rotation=(35, 0, 0))
    g.cube(tail, (-2, 6, 8), (4, 9, 4), overlay(pelt, S.drip(mossm, band=1, var=2, seed=seed + 5)))
    g.plane(tail, (-2.5, 3, 10), 5, 7, shag)                                               # bushy tip
    g.plane(tail, (-2.5, 3, 10), 5, 7, shag, rot=(0, 90, 0), pivot=(0, 3, 10))

    # ---- animations (Creatures.java: idle, walk, attack) ----
    W = 0.75
    gait = {"front_right": 0.0, "back_left": 0.2, "front_left": 3.14159, "back_right": 3.34159}
    walk = {
        "root": {"position": osc(W, (0, 0.5, 0), (0, 0, 0), 0, 2)},
        "body": {"rotation": osc(W, (1.5, 0, 2), (0, 0, 0), 0.5)},
        "head": {"rotation": osc(W, (-3, 3, 0), (6, 0, 0), 0.8, 1)},
        "tail": {"rotation": osc(W, (6, 10, 0), (0, 0, 0), 1.2)},
        "jaw": {"rotation": {"0.0": [8, 0, 0]}},
    }
    for leg, ph in gait.items():
        sgn = 1 if "front" in leg else 1
        walk[leg] = {"rotation": osc(W, (34 * sgn, 0, 0), (0, 0, 0), ph)}
        walk[leg + "_low"] = {"rotation": osc(W, (18 if "front" in leg else -18, 0, 0),
                                               (-12 if "front" in leg else 10, 0, 0), ph - 1.3)}
    I = 2.6
    idle = {
        "chest": {"rotation": osc(I, (1.2, 0, 0))},
        "head": {"rotation": osc(I, (3, 8, 0), (2, 0, 0), 0.6)},
        "jaw": {"rotation": osc(I, (3, 0, 0), (3, 0, 0), 1.4)},        # low growl
        "tail": {"rotation": osc(I, (3, 6, 0), (0, 0, 0), 0.3)},
    }
    attack = {  # crouch, lunge, snap
        "body": {"rotation": keys((0, [0, 0, 0]), (0.15, [8, 0, 0]), (0.3, [-14, 0, 0]), (0.55, [0, 0, 0]))},
        "root": {"position": keys((0, [0, 0, 0]), (0.15, [0, -1.5, 1]), (0.3, [0, 1, -3]), (0.55, [0, 0, 0]))},
        "head": {"rotation": keys((0, [0, 0, 0]), (0.15, [12, 0, 0]), (0.3, [-18, 0, 0]), (0.55, [0, 0, 0]))},
        "jaw": {"rotation": keys((0, [10, 0, 0]), (0.2, [40, 0, 0]), (0.32, [0, 0, 0]), (0.55, [10, 0, 0]))},
        "front_right": {"rotation": keys((0, [0, 0, 0]), (0.3, [-40, 0, 0]), (0.55, [0, 0, 0]))},
        "front_left": {"rotation": keys((0, [0, 0, 0]), (0.3, [-35, 0, 0]), (0.55, [0, 0, 0]))},
        "back_right": {"rotation": keys((0, [0, 0, 0]), (0.15, [-12, 0, 0]), (0.3, [25, 0, 0]), (0.55, [0, 0, 0]))},
        "back_left": {"rotation": keys((0, [0, 0, 0]), (0.15, [-12, 0, 0]), (0.3, [25, 0, 0]), (0.55, [0, 0, 0]))},
    }
    g.write({
        "idle": {"loop": True, "animation_length": I, "bones": idle},
        "walk": {"loop": True, "animation_length": W, "bones": walk},
        "attack": {"loop": False, "animation_length": 0.55, "bones": attack},
    }, bounds=(3, 3))
    if alpha < 255:  # ghostly variant: every painted pixel gets the same see-through alpha
        px = g.img.load()
        for yy in range(g.img.height):
            for xx in range(g.img.width):
                r, gg, b, a = px[xx, yy]
                if a:
                    lum = (r * 3 + gg * 6 + b) / 2550                    # 0..1 -> spirit ramp (mouth, claws too)
                    c = fur[min(len(fur.c) - 1, int(lum * len(fur.c) * 0.85))]
                    px[xx, yy] = c[:3] + (min(a, alpha),)
        g.img.save(S.me.out("textures", "entity", g.name + ".png"))
    return g.img


ICE = Ramp("3a5a7a", "5a86b0", "86b4dc", "b4d8f2", "e2f2fc", "ffffff")
CRYSTAL_BLUE = Ramp("2a4a8a", "4a7ac8", "7ab0f0", "a8d4ff", "d8eeff", "ffffff")
CRYSTAL_VIOLET = Ramp("3a2068", "6440a8", "9470d8", "bca0f4", "e0d0ff", "ffffff")
RUST = Ramp("3a1c10", "5e2e18", "8a4a26", "b06a36", "d0904a")
IRON = Ramp("1e1e22", "34343a", "4e4e56", "6e6e78", "9090a0")


def _shard(ramp, seed):
    """Paint fn for a crystal/ice shard: bright facet edge on the front, glinting tip, darker back."""
    def fn(geo, f):
        Mat(ramp, mid=3, seed=seed, scale=1.0, lo=0.2, hi=0.85)(geo, f)
        for face in ("north", "east"):
            fx, fy, w, h = f[face]
            for y in range(h):
                put(geo, f, face, 0, y, ramp[4])
            put(geo, f, face, 0, 0, ramp[5])
        for face in ("south", "west"):
            fx, fy, w, h = f[face]
            for y in range(h):
                put(geo, f, face, w - 1, y, ramp[1])
    return fn


def _shards(g, bone, spots, ramps, seed):
    for i, (x, y, z, w, h, rx, rz) in enumerate(spots):
        g.cube(bone, (x - w / 2, y, z - w / 2), (w, h, w), _shard(ramps[i % len(ramps)], seed + i), rot=(rx, 0, rz),
               pivot=(x, y, z))



# ---- boss menace (2026-12-18 person: "the rare bosses have to look intimidating and cool") -------------------------
# Refs: L_Ender's Cataclysm (Ignis, Netherite Monstrosity: emissive eyes and cores, armour and horns breaking the
# silhouette) and Mowzie's Mobs (Frostmaw, Ferrous Wroughtnaut: huge weapon/limbs, glowing eyes in a dark face).
# Glowing parts go through Model.glowing() into <name>_glowmask.png (GeckoLib AutoGlowingGeoLayer).

def glow_solid(*cols):
    """Paint fn for small glowing bits: a horizontal gradient through the given colours on every face."""
    def fn(geo, f):
        for face, (fx, fy, w, h) in f.items():
            for x in range(w):
                c = cols[min(len(cols) - 1, (x * len(cols)) // max(1, w)) if w > 1 else len(cols) // 2]
                for y in range(h):
                    geo.img.putpixel((fx + x, fy + y), S.rgba(c))
    return fn


def glow_eye_pair(g, bone, xs, y, z, w=2, h=1, cols=("ffb020", "fff0a0")):
    """Glowing eye planes just in front of a face (z = the face's north edge)."""
    for x in xs:
        g.plane(bone, (x, y, z - 0.08), w, h, g.glowing(glow_solid(*cols)))


def cracks_plane(base_cols, seed, every=3):
    """Cutout plane of jagged molten cracks (transparent elsewhere)."""
    def fn(geo, f):
        for face in ("north", "south", "top", "bottom"):
            if face not in f:
                continue
            fx, fy, w, h = f[face]
            if w == 0 or h == 0:
                continue
            for y in range(h):
                for x in range(w):
                    geo.img.putpixel((fx + x, fy + y), (0, 0, 0, 0))
            for k in range(max(1, w // every)):
                x = (k * every + int(S._h(k, seed, 1) * every)) % w
                for y in range(h):
                    x = max(0, min(w - 1, x + (1 if S._h(k, y, seed) > 0.66 else -1 if S._h(k, y, seed) < 0.33 else 0)))
                    geo.img.putpixel((fx + x, fy + y), S.rgba(base_cols[(y + k) % len(base_cols)]))
    return fn


def skull_paint(ramp, seed):
    def fn(geo, f):
        Mat(ramp, mid=3, seed=seed, scale=1.0)(geo, f)
        fx, fy, w, h = f["north"]
        if w >= 3 and h >= 3:
            put(geo, f, "north", 0, 1, "140e0a"); put(geo, f, "north", w - 1, 1, "140e0a")
            put(geo, f, "north", w // 2, h - 1, "3a3020")
    return fn

def troll_decor(g, decor, chest, head, jaw, seed):
    """Variant extras on the back/head of the troll body."""
    if decor in ("ice", "crystals"):
        ramps = [ICE] if decor == "ice" else [CRYSTAL_BLUE, CRYSTAL_VIOLET]
        _shards(g, chest, ((-5, 35, 0, 3, 9, -10, 12), (1, 36, 2, 4, 11, 5, -6), (6, 35, -1, 3, 8, -14, -20),
                           (-1, 35, 5, 3, 7, 20, 8), (-8, 33, 4, 2, 6, 15, 35), (8, 33, 4, 2, 5, 18, -32),
                           (3, 34, -3, 2, 5, -25, -10)), ramps, seed)
        _shards(g, head, ((-2, 32.5, -11, 2, 3, -10, 20), (2.5, 32.5, -10, 2, 4, -5, -15)), ramps, seed + 20)
    if decor == "grimtooth":
        weed = Ramp("1a2a16", "2a4024", "3e5a30", "56763e", "729450")
        g.plane(jaw, (-5, 14, -16.8), 10, 9, S.ragged_plane(Mat(weed, seed=seed, scale=1.3, streak=True, ao=False),
                                                             var=5, seed=seed + 3))              # dripping weed beard
        box = Mat(RUST, mid=2, seed=seed, scale=1.4)

        def chest_box(geo, f):
            box(geo, f)
            fx, fy, w, h = f["north"]
            rect(geo, f, "north", 0, 2, w, 1, IRON[2])                                    # iron band
            rect(geo, f, "north", w // 2 - 1, 2, 2, 2, "d8b040")                          # padlock
            put(geo, f, "north", w // 2 - 1, 3, "6a5010")
        g.cube(chest, (-4, 22, -7.5), (8, 6, 3), chest_box)                                 # the toll chest
        chain = Mat(IRON, mid=2, seed=seed, scale=1.0, lo=0.45, hi=0.55)
        for sx in (-1, 1):
            g.cube(chest, (-0.5, 27, -6.6), (1, 9, 1), chain, rot=(0, 0, 38 * sx), pivot=(0, 27.5, -6.1))
        glow_eye_pair(g, head, (-4, 1), 29, -15, w=3, cols=("ff9a10", "ffe070", "ff9a10"))     # burning amber eyes
        rock = Mat(Ramp("1c2420", "2c3a30", "425244", "5a6c58", "748870"), mid=2, seed=seed + 30, scale=1.2)
        for i, (x, y, z, h, rx, rz) in enumerate(((0, 37.5, -1, 7, -20, 0), (-4, 37, 1.5, 5, -25, 18),
                                                   (4, 37, 1.5, 5, -25, -18), (0, 37, 4.5, 6, -35, 0),
                                                   (-7, 35, 0, 4, -10, 35), (7, 35, 0, 4, -10, -35))):
            g.cube(chest, (x - 1, y, z - 1), (2, h, 2), rock, rot=(rx, 0, rz), pivot=(x, y, z))   # river-rock spines
            g.cube(chest, (x - 0.5, y + h - 0.5, z - 0.5), (1, 2, 1), rock, rot=(rx, 0, rz), pivot=(x, y, z))


def grimtooth_maul(g, hand, seed):
    """The Tollbreaker: a log-handled maul with a river-boulder head bound in rusty iron and studded with spikes,
    held in the right fist with the head forward and down."""
    wood = Mat(Ramp("2a1a0e", "3e2814", "56391c", "6e4a26", "8a5e32"), mid=2, seed=seed + 40, scale=1.2, streak=True)
    stone = Mat(Ramp("2a2e30", "3c4244", "52585a", "6a7072", "868c8e"), mid=2, seed=seed + 41, scale=1.6)
    iron = Mat(IRON, mid=2, seed=seed + 42, scale=1.0)

    def head_paint(geo, f):
        stone(geo, f)
        for face in ("north", "south", "east", "west", "top", "bottom"):
            fx, fy, w, h = f[face]
            if face in ("east", "west", "north", "south"):
                rect(geo, f, face, 0, 1, w, 1, IRON[2]); rect(geo, f, face, 0, h - 2, w, 1, IRON[2])   # iron bands
    x, z, r = -14.5, 0.5, (-10, 0, 0)
    g.cube(hand, (x - 1.5, -1, z - 18), (3, 3, 27), wood, rot=r, pivot=(x, 0.5, z))                    # haft
    g.cube(hand, (x - 5, -4.5, z - 29), (10, 10, 12), head_paint, rot=r, pivot=(x, 0.5, z))            # head
    for dx, dy, dz, sz in ((-6, -1, -25, (1, 2, 3)), (5, -1, -25, (1, 2, 3)), (-1, 5.5, -25, (2, 1, 3)),
                           (-1, -5.5, -25, (2, 1, 3)), (-1, -1, -30, (2, 2, 1)), (-4, 3, -24, (1, 1, 2)),
                           (3, 3, -24, (1, 1, 2))):
        g.cube(hand, (x + dx, 0.5 + dy - 0.5, z + dz), sz, iron, rot=r, pivot=(x, 0.5, z), inflate=0.2)   # spikes
    g.cube(hand, (x - 2, -1.5, z + 8), (4, 4, 2), iron, rot=r, pivot=(x, 0.5, z))                      # pommel


def troll_shoulder_decor(g, decor, arm, sx, seed):
    x = 14 * sx
    if decor == "ice":
        _shards(g, arm, ((x, 33.5, -1, 3, 7, -8, -25 * sx), (x + 3 * sx, 32, 2, 2, 5, 10, -45 * sx)), [ICE], seed + 40)
    if decor == "crystals":
        _shards(g, arm, ((x, 33.5, -1, 3, 8, -8, -25 * sx), (x + 3 * sx, 32, 2, 2, 5, 10, -45 * sx),
                         (x + 5 * sx, 14, 0, 2, 4, 0, -70 * sx)), [CRYSTAL_BLUE, CRYSTAL_VIOLET], seed + 40)
    if decor == "grimtooth":
        bone = Ramp("5a5446", "847c68", "aca48c", "cec6ae", "ece6d2")
        for i, (dz, h, a) in enumerate(((-2.5, 5, 20), (0, 7, 32), (2.5, 5, 44))):
            g.cube(arm, (x - 1 + 2 * sx, 33.5, dz - 1), (2, h, 2), Mat(bone, seed=seed + 50 + i, scale=1.0),
                   rot=(dz * 6, 0, -a * sx), pivot=(x + 2 * sx, 33.5, dz))                                # bone spurs
        g.cube(arm, (x - 1.5 + 2 * sx, 26, -5.2), (3, 3, 3), skull_paint(bone, seed + 55))          # trophy skull
        shell = Ramp("6a6458", "9a9484", "c8c2b0", "e6e0d0", "f8f4ea")
        for i, (dx, y, z) in enumerate(((1, 33.5, -2), (-1, 33.5, 2), (3, 31, 0), (4, 28, -3), (2, 20, -3.5))):
            g.cube(arm, (x + dx * sx - 1, y, z - 1), (2, 2, 2), Mat(shell, seed=seed + i, scale=1.0))  # barnacles


# Troll family palettes
HILL_SKIN = Ramp("4e3220", "76502e", "9e7444", "c09460", "dab47e", "eccc9c")
HIDE = Ramp("2a1c12", "44301e", "5e4428", "7a5a36", "967246")
FROST_SKIN = Ramp("2e4660", "48688a", "6a8eb2", "92b4d4", "bcd6ec", "e2eef8")
SNOW = Ramp("8aa4bc", "b0c6d8", "d4e2ee", "eaf2f8", "ffffff")
GRIM_SKIN = Ramp("26302a", "3a463c", "52604e", "6c7a64", "8a967e", "a6b098")
RIVER_WEED = Ramp("16261a", "24402a", "365a36", "4e7a44", "6c9a52", "8cb466")
GOLEM_STONE = Ramp("1a1a20", "2a2a32", "3c3c46", "52525e", "6c6c7a", "8a8a98")
GLOW_BLUE = Ramp("103060", "2060b0", "50a0f0", "a0e0ff", "e8f8ff")


def make_hill_troll():
    """Hill Troll (enemies/concept/12-plains-hills.png, right): tan, bald, big nose and pointed ears, hide loincloth;
    hurls boulders. Same brute body as the Mossback Troll, no moss."""
    return make_mossback_troll("hill_troll", stone=HILL_SKIN, moss=None, loin=HIDE, eye=Ramp("1a0e08", "2a1a10", "3a2a1a", "f0e0c0", "ffffff"),
                               seed=51, decor="none", nose=(4, 3.5, 2), smooth=True)


def make_frost_troll():
    """Frost Troll (13-mountains-snow.png, middle): pale blue skin, snow lying on its back and shoulders, ice shards
    growing out of the hump and shoulders, icy blue eyes."""
    return make_mossback_troll("frost_troll", stone=FROST_SKIN, moss=SNOW, eye=GLOW_BLUE, seed=61, decor="ice", smooth=True)


def make_grimtooth():
    """Grimtooth, the river toll troll (boss-grimtooth.png): river-weed green, dripping weed beard, barnacles on the
    shoulders, chains holding a rusty padlocked toll chest on his chest, one broken tusk."""
    return make_mossback_troll("grimtooth", stone=GRIM_SKIN, moss=RIVER_WEED, eye=AMBER, seed=31, decor="grimtooth",
                               tusks="broken")


def make_crystal_golem():
    """Crystal Golem (15-caves.png, right): dark stone body with blue and violet crystals growing out of the back,
    head and shoulders, glowing blue eyes, no tusks."""
    return make_mossback_troll("crystal_golem", stone=GOLEM_STONE, moss=None, loin=GOLEM_STONE, eye=GLOW_BLUE, seed=81,
                               decor="crystals", tusks=None, nose=(2, 2, 1))


WERE_FUR = Ramp("26262a", "3a3a40", "55565c", "727378", "909296", "b0b2b4")
PALE_FUR = Ramp("6a7280", "8e96a2", "b2b8c2", "d0d4da", "e8eaee", "fafbfc")
CLOAK = Ramp("24160e", "3a2616", "543a22", "6e4e30", "8a663e")
WOLF_EYE_GOLD = "ffd23a"


def make_werewolf_beast(name="werewolf_beast", fur=WERE_FUR, eye=WOLF_EYE_GOLD, cloak=CLOAK, seed=21, scars=False,
                        extras=None):
    """Werewolf at night (enemies/concept/werewolf-day-night.png): a hunched wolf-man with a shaggy mane, snarling
    muzzle, long arms ending in hooked claws, digitigrade wolf legs, a bushy tail and the torn cloak of the man it
    was. The Pale Alpha (17-boss-pale-alpha.png) is the same body in white with ice-blue eyes and scars, no cloak.
    Refs: Mowzie's / Alex's Mobs hunched bipeds, Born in Chaos dire hounds for the head."""
    g = S.Model(name, 128, 128, seed)
    pelt = Mat(fur, seed=seed, scale=1.3, streak=True, lo=0.36, hi=0.68)
    pelt_l = Mat(fur, mid=3, seed=seed + 1, scale=1.3, streak=True, lo=0.36, hi=0.68)
    pelt_d = Mat(fur, mid=1, seed=seed + 2, scale=1.3, streak=True, lo=0.36, hi=0.68)
    shag = S.ragged_plane(Mat(fur, mid=3, seed=seed + 3, scale=1.2, streak=True, ao=False), var=4, seed=seed)
    shag_d = S.ragged_plane(Mat(fur, mid=2, seed=seed + 4, scale=1.2, streak=True, ao=False), var=3, seed=seed + 1)
    rag = S.ragged_plane(Mat(cloak, seed=seed, scale=1.6, ao=False), var=5, holes=0.08, seed=seed + 2) if cloak else None
    claw = Mat(Ramp("0e0c0c", "1c1818", "2e2826", "443c38"), seed=seed, scale=1.0)

    def head_paint(geo, f):
        pelt(geo, f)
        fx, fy, w, h = f["north"]                              # 7 x 6
        rect(geo, f, "north", 0, 0, w, 2, fur[1])               # heavy brow
        rect(geo, f, "north", 1, 2, 2, 1, eye); rect(geo, f, "north", w - 3, 2, 2, 1, eye)
        put(geo, f, "north", 2, 2, "1a1208"); put(geo, f, "north", w - 3, 2, "1a1208")
        if scars:
            for y in range(0, 5):
                put(geo, f, "north", 1 + y // 2, y, "8a2424")   # claw scar over the left eye

    def snout_paint(geo, f):
        pelt_l(geo, f)
        rect(geo, f, "top", 0, 0, f["top"][2], 1, "121212")      # nose
        for side in ("north", "east", "west"):
            sx, sy, sw, sh = f[side]
            rect(geo, f, side, 0, sh - 1, sw, 1, "4a1c1c")
            for x in range(0, sw, 2):
                put(geo, f, side, x, sh - 1, IVORY[3])           # upper fangs
        rect(geo, f, "north", 0, 0, f["north"][2], 1, "121212")

    def jaw_paint(geo, f):
        pelt_d(geo, f)
        for side in ("north", "east", "west"):
            sx, sy, sw, sh = f[side]
            for x in range(1, sw, 2):
                put(geo, f, side, x, 0, IVORY[3])
        rect(geo, f, "top", 0, 0, f["top"][2], f["top"][3], "5a2224")

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 15, 0), root)
    g.cube(body, (-4, 13, -2.5), (8, 5, 6), pelt_d)                                         # hips
    chest = g.bone("chest", (0, 18, 0), body, rotation=(26, 0, 0))
    g.cube(chest, (-4, 18, -3), (8, 5, 6), pelt)                                             # lean waist
    g.cube(chest, (-6, 22, -4), (12, 8, 8), pelt)                                            # deep chest
    g.cube(chest, (-5, 29, -2), (10, 3, 7), pelt_l)                                          # mane hump
    g.plane(chest, (-5.5, 18, -4.3), 11, 9, shag)                                            # chest mane
    for sx in (-1, 1):
        g.plane(chest, (-4, 21, 0), 8, 10, shag_d, rot=(0, 90, 0), pivot=(6.2 * sx, 21, 0))  # side shag
    g.plane(chest, (-5, 22, 4.2), 10, 10, shag_d)                                            # back shag
    if rag:
        g.plane(chest, (-6.5, 14, 4.5), 9, 17, rag, rot=(8, 0, 6), pivot=(-2, 31, 4.5))      # torn cloak over the back
        g.plane(chest, (-6.5, 22, -4.6), 4, 9, rag, rot=(0, 0, -15), pivot=(-4.5, 31, -4.6))  # cloak strap in front

    head = g.bone("head", (0, 29, -3), chest, rotation=(-28, 0, 0))
    g.cube(head, (-4, 26.5, -9), (8, 7, 7), head_paint)
    g.cube(head, (-2.5, 26.5, -14.5), (5, 3, 6), snout_paint)
    g.plane(head, (-4, 33, -5), 8, 5, shag, rot=(-55, 0, 0), pivot=(0, 33, -5))               # mane over the skull
    g.plane(head, (-4.5, 22, -6.5), 9, 6, shag)                                              # cheek ruff
    for sx in (-1, 1):
        g.cube(head, (1.8 if sx > 0 else -3.8, 33, -7), (2, 4, 1), pelt_d, rot=(-12, 0, -16 * sx),
               pivot=(2.8 * sx, 33, -6.5))                                                   # ears
    jaw = g.bone("jaw", (0, 27.5, -8), head, rotation=(14, 0, 0))
    g.cube(jaw, (-2, 25, -14), (4, 2, 6), jaw_paint)

    for side, sx in (("right", -1), ("left", 1)):
        xo = lambda a, w: (a if sx > 0 else -a - w)  # noqa: E731
        arm = g.bone(f"{side}_arm", (6.5 * sx, 28, 0), chest, rotation=(-22, 0, -10 * sx))
        g.cube(arm, (xo(5.5, 5), 25, -2.5), (5, 5, 5), pelt_l)                               # shaggy shoulder
        g.cube(arm, (xo(6, 4), 17, -2), (4, 9, 4), pelt)
        fore = g.bone(f"{side}_forearm", (8 * sx, 17.5, 0), arm, rotation=(-14, 0, 0))
        g.cube(fore, (xo(5.5, 5), 8, -2.5), (5, 10, 5), pelt_d)
        g.plane(fore, (xo(5.5, 5), 9, 2.7), 5, 8, shag_d)                                     # forearm fur
        g.cube(fore, (xo(5.5, 5), 5, -2.5), (5, 3, 5), pelt_d)                               # hand
        for dz in (-2.5, -0.5, 1.5):
            g.cube(fore, (xo(6 + (dz + 2.5) * 0.6, 1), 2, dz - 0.5), (1, 3, 1), claw, rot=(-20, 0, 0),
                   pivot=(8 * sx, 5, dz))                                                    # hooked claws

        leg = g.bone(f"{side}_leg", (2.5 * sx, 15, 0), root)
        g.cube(leg, (xo(0.5, 5), 8, -3), (5, 8, 6), pelt, rot=(-28, 0, 0), pivot=(2.5 * sx, 15, 0))  # thigh
        shin = g.bone(f"{side}_shin", (3 * sx, 9.5, -4), leg)
        g.cube(shin, (xo(1, 4), 3.5, -3.5), (4, 7, 4), pelt_d, rot=(34, 0, 0), pivot=(3 * sx, 9.5, -4))
        foot = g.bone(f"{side}_foot", (3 * sx, 3.5, 0), shin)
        g.cube(foot, (xo(1.5, 3), 0.5, -1), (3, 4, 3), pelt_d, rot=(-22, 0, 0), pivot=(3 * sx, 3.5, 0))
        g.cube(foot, (xo(1, 4), 0, -4.5), (4, 2, 5), pelt_d)                                 # paw
        for dx in (0, 1.5, 3):
            g.cube(foot, (xo(1 + dx, 1), 0, -5.5), (1, 1, 1), claw)

    tail = g.bone("tail", (0, 15, 3), body, rotation=(38, 0, 0))
    g.cube(tail, (-2, 5, 2), (4, 10, 4), pelt)
    g.plane(tail, (-2.5, 2, 4.2), 5, 9, shag)
    if extras:
        extras(g, {"chest": chest, "head": head, "jaw": jaw, "tail": tail})

    # ---- animations (Werewolf.java / PaleAlpha.java: idle, walk, attack) ----
    W = 0.9
    walk = {
        "root": {"position": osc(W, (0, 0.7, 0), (0, 0, 0), 0, 2)},
        "chest": {"rotation": osc(W, (2, 6, 0), (6, 0, 0), 0.3)},
        "head": {"rotation": osc(W, (-3, -5, 0), (-4, 0, 0), 0.6)},
        "tail": {"rotation": osc(W, (6, 14, 0), (0, 0, 0), 1.2)},
        "right_leg": {"rotation": osc(W, (30, 0, 0))}, "left_leg": {"rotation": osc(W, (-30, 0, 0))},
        "right_shin": {"rotation": osc(W, (-16, 0, 0), (0, 0, 0), -1.2)},
        "left_shin": {"rotation": osc(W, (16, 0, 0), (0, 0, 0), -1.2)},
        "right_arm": {"rotation": osc(W, (-26, 0, 0))}, "left_arm": {"rotation": osc(W, (26, 0, 0))},
        "right_forearm": {"rotation": osc(W, (-14, 0, 0), (-14, 0, 0), -0.8)},
        "left_forearm": {"rotation": osc(W, (14, 0, 0), (-14, 0, 0), -0.8)},
        "jaw": {"rotation": {"0.0": [10, 0, 0]}},
    }
    I = 2.4
    idle = {
        "root": {"position": osc(I, (0, 0.3, 0))},
        "chest": {"rotation": osc(I, (2.5, 0, 0))},                                    # heavy breathing
        "head": {"rotation": osc(I, (3, 10, 0), (0, 0, 0), 0.7)},
        "jaw": {"rotation": osc(I, (5, 0, 0), (6, 0, 0), 1.2)},
        "right_arm": {"rotation": osc(I, (3, 0, 3), (0, 0, 0), 0.4)},
        "left_arm": {"rotation": osc(I, (3, 0, -3), (0, 0, 0), 0.4)},
        "right_forearm": {"rotation": osc(I, (-4, 0, 0), (-8, 0, 0), 1.0)},
        "left_forearm": {"rotation": osc(I, (-4, 0, 0), (-8, 0, 0), 1.0)},
        "tail": {"rotation": osc(I, (3, 8, 0), (0, 0, 0), 0.2)},
    }
    attack = {  # rear back, then a raking double swipe
        "chest": {"rotation": keys((0, [0, 0, 0]), (0.15, [-14, 0, 0]), (0.3, [18, -12, 0]), (0.45, [18, 12, 0]), (0.65, [0, 0, 0]))},
        "head": {"rotation": keys((0, [0, 0, 0]), (0.15, [-12, 0, 0]), (0.3, [10, 0, 0]), (0.65, [0, 0, 0]))},
        "jaw": {"rotation": keys((0, [8, 0, 0]), (0.15, [38, 0, 0]), (0.35, [6, 0, 0]), (0.65, [8, 0, 0]))},
        "right_arm": {"rotation": keys((0, [0, 0, 0]), (0.15, [-150, 0, -20]), (0.3, [-20, 0, 10]), (0.65, [0, 0, 0]))},
        "left_arm": {"rotation": keys((0, [0, 0, 0]), (0.25, [-150, 0, 20]), (0.45, [-20, 0, -10]), (0.65, [0, 0, 0]))},
        "right_forearm": {"rotation": keys((0, [0, 0, 0]), (0.15, [-30, 0, 0]), (0.3, [0, 0, 0]), (0.65, [0, 0, 0]))},
        "left_forearm": {"rotation": keys((0, [0, 0, 0]), (0.25, [-30, 0, 0]), (0.45, [0, 0, 0]), (0.65, [0, 0, 0]))},
    }
    g.write({
        "idle": {"loop": True, "animation_length": I, "bones": idle},
        "walk": {"loop": True, "animation_length": W, "bones": walk},
        "attack": {"loop": False, "animation_length": 0.65, "bones": attack},
    }, bounds=(4, 4))
    return g.img


def make_pale_alpha():
    """The Pale Alpha: the werewolf body in white, made a pack king: ice-blue eyes that glow in the dark, a ridge of
    bone spikes down the spine, bone spurs on the shoulders and a necklace of wolf skulls (refs: Mowzie's Frostmaw, Cataclysm emissive eyes)."""
    bone = Ramp("4e4a42", "746e60", "9c9482", "c2baa4", "e2dcc8")

    def extras(g, b):
        chest, head = b["chest"], b["head"]
        glow_eye_pair(g, head, (-3, 1), 30.5, -9, w=2, cols=("5ac8ff", "e8faff"))
        spur = Mat(bone, mid=3, seed=401, scale=1.0)
        for i, (y, z, h) in enumerate(((31, 1, 6), (29, 3.5, 5), (26, 4.2, 5), (23, 4.2, 4), (20, 3.6, 3))):
            g.cube(chest, (-0.5, y, z - 0.5), (1, h, 1), spur, rot=(-40 - i * 6, 0, 0), pivot=(0, y, z), inflate=0.15)
            if i < 3:
                for sx in (-1, 1):
                    g.cube(chest, (2.2 * sx - 0.5, y - 1, z - 1), (1, h - 2, 1), spur, rot=(-45, 0, -20 * sx),
                           pivot=(2.2 * sx, y - 1, z - 0.5))
        for sx in (-1, 1):
            g.cube(chest, (8.5 * sx - 0.5, 30, -0.5), (1, 5, 1), spur, rot=(-15, 0, -40 * sx), pivot=(8.5 * sx, 30, 0))
            g.cube(chest, (8.5 * sx - 0.5, 29, 1.5), (1, 4, 1), spur, rot=(10, 0, -55 * sx), pivot=(8.5 * sx, 29, 2))
        for i, x in enumerate((-4.5, -1.5, 1.5)):
            g.cube(chest, (x, 23.5 - abs(i - 1), -6.4), (3, 3, 2), skull_paint(bone, 410 + i), rot=(0, 0, (i - 1) * 8),
                   pivot=(x + 1.5, 26, -5.4))                                                    # wolf-skull necklace

    return make_werewolf_beast("pale_alpha", fur=PALE_FUR, eye="7ae0ff", cloak=None, seed=41, scars=True, extras=extras)


SPIRIT = Ramp("4a7aa8", "6a9cc8", "8ec0e4", "b4dcf4", "d8f0ff", "ffffff")


def make_spirit_wolf():
    """The Hollow Stag's spirit wolves: the moss wolf's body as a pale blue ghost (drawn see-through and glowing)."""
    return make_moss_wolf("spirit_wolf", fur=SPIRIT, moss=Ramp("8ec0e4", "b4dcf4", "d8f0ff", "eef8ff", "ffffff", "ffffff"),
                          eye="e8ffff", eye_core="ffffff", seed=84, flowers=False, alpha=200)


BOAR_HIDE = Ramp("24140c", "3a2416", "54361e", "6e4a2a", "8a6038", "a8784a")
BARK = Ramp("2a1a10", "44301c", "604428", "7e5c36", "9c7646")


def make_thorn_boar():
    """Thorn Boar (kingdoms/concept/36-moss-wolf-thorn-boar.png, bottom): a humped, bristly boar with huge curling
    tusks, a heavy head held low, thorny branches growing out of its back and a tufted tail. Refs: Alex's Mobs
    bison/boar proportions (front-heavy hump, thin legs)."""
    g = S.Model("thorn_boar", 128, 128, 72)
    hide = Mat(BOAR_HIDE, seed=72, scale=1.3, streak=True, lo=0.3, hi=0.72)
    hide_d = Mat(BOAR_HIDE, mid=1, seed=73, scale=1.3, streak=True)
    bristle = S.ragged_plane(Mat(BOAR_HIDE, mid=1, seed=74, scale=1.1, streak=True, ao=False), edge="top", var=4, seed=3)
    bark = Mat(BARK, seed=75, scale=1.2, streak=True)
    tusk = Mat(IVORY, seed=72, scale=1.0)
    hoof = Mat(Ramp("120c0a", "201814", "302620", "443830"), seed=72, scale=1.0)

    def head_paint(geo, f):
        hide(geo, f)
        fx, fy, w, h = f["north"]
        rect(geo, f, "north", 0, 0, w, 2, BOAR_HIDE[1])
        rect(geo, f, "north", 1, 2, 2, 1, "e8d040"); rect(geo, f, "north", w - 3, 2, 2, 1, "e8d040")
        put(geo, f, "north", 2, 2, "2a1a06"); put(geo, f, "north", w - 3, 2, "2a1a06")

    def snout_paint(geo, f):
        Mat(Ramp("2a1c18", "3e2a24", "523a32", "684a40"), seed=72, scale=1.5)(geo, f)
        fx, fy, w, h = f["north"]
        put(geo, f, "north", 1, h // 2, "1a0e0a"); put(geo, f, "north", w - 2, h // 2, "1a0e0a")   # nostrils

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 12, 0), root)
    g.cube(body, (-6, 7, -9), (12, 12, 10), hide)                                            # big front hump
    g.cube(body, (-5, 7, 1), (10, 9, 9), hide)                                               # smaller rear
    g.plane(body, (-6, 16, -2), 12, 6, bristle, rot=(0, 90, 0), pivot=(0, 16, -2))            # bristle crest
    g.plane(body, (-5.5, 18, -6), 11, 5, bristle)
    for i, (x, z, h, rx, rz) in enumerate(((-3, -6, 10, -15, 22), (2.5, -4, 11, -8, -25), (0, -1, 8, 8, 8),
                                           (-3, 3, 7, 22, 30), (3, 4.5, 7, 25, -22), (-0.5, 7, 6, 32, 5))):
        y0 = 18 if z < 1 else 15.5
        tb = g.bone(f"thorn{i}", (x, y0 - 1, z), body, rotation=(rx, 0, rz))
        g.cube(tb, (x - 1, y0 - 1, z - 1), (2, 3, 2), bark)                                  # thick base
        g.cube(tb, (x - 0.5, y0 + 2, z - 0.5), (1, h - 2, 1), bark)                          # thorny branch
        g.cube(tb, (x, y0 + h * 0.5, z - 0.5), (3, 1, 1), bark, rot=(0, 0, 40), pivot=(x, y0 + h * 0.5, z))   # twig
        g.cube(tb, (x - 3, y0 + h * 0.75, z - 0.5), (3, 1, 1), bark, rot=(0, 0, -40), pivot=(x, y0 + h * 0.75, z))
    head = g.bone("head", (0, 13, -9), body)
    g.cube(head, (-4.5, 7, -16), (9, 8, 7), head_paint)
    g.cube(head, (-3, 7, -19), (6, 4, 3), snout_paint)
    for sx in (-1, 1):
        g.cube(head, (2.5 if sx > 0 else -4.5, 14, -12), (2, 3, 1), hide_d, rot=(-20, 0, -30 * sx), pivot=(3.5 * sx, 14, -11.5))
        # tusk: one bone at the jaw corner, three ivory segments each curving further up and out
        tk = g.bone(f"tusk_{'l' if sx > 0 else 'r'}", (3.5 * sx, 8.5, -18), head, rotation=(-10, 0, -15 * sx))
        g.cube(tk, (3.5 * sx - 1, 8, -19), (2, 3, 2), tusk)
        t2 = g.bone(f"tusk2_{'l' if sx > 0 else 'r'}", (3.5 * sx, 11, -18.5), tk, rotation=(-30, 0, -20 * sx))
        g.cube(t2, (3.5 * sx - 1, 10.5, -19.5), (2, 3, 2), tusk)
        t3 = g.bone(f"tusk3_{'l' if sx > 0 else 'r'}", (3.5 * sx, 13.5, -19), t2, rotation=(-35, 0, -10 * sx))
        g.cube(t3, (3.5 * sx - 0.5, 13, -19.5), (1, 3, 1), tusk)
    for name, sx, z in (("front_right", -1, -6), ("front_left", 1, -6), ("back_right", -1, 5), ("back_left", 1, 5)):
        xo = lambda a, w: (a if sx > 0 else -a - w)  # noqa: E731
        leg = g.bone(name, (3.5 * sx, 8, z), root)
        g.cube(leg, (xo(2, 3), 2, z - 1.5), (3, 7, 3), hide_d)
        g.cube(leg, (xo(1.8, 3), 0, z - 1.8), (3, 2, 3), hoof)
    tail = g.bone("tail", (0, 15, 10), body, rotation=(25, 0, 0))
    g.cube(tail, (-0.5, 9, 9.5), (1, 6, 1), hide_d)
    g.plane(tail, (-1.5, 6, 10), 3, 4, bristle)

    W = 0.6
    gait = {"front_right": 0.0, "back_left": 0.3, "front_left": 3.14159, "back_right": 3.44159}
    walk = {"body": {"rotation": osc(W, (1.5, 0, 2), (0, 0, 0), 0.4)}, "head": {"rotation": osc(W, (4, 0, 0), (4, 0, 0), 0.8)},
            "tail": {"rotation": osc(W, (0, 18, 0), (0, 0, 0))}}
    for leg, ph in gait.items():
        walk[leg] = {"rotation": osc(W, (30, 0, 0), (0, 0, 0), ph)}
    idle = {"head": {"rotation": osc(2.4, (5, 6, 0), (6, 0, 0))}, "tail": {"rotation": osc(1.2, (0, 12, 0))},
            "body": {"rotation": osc(2.4, (1, 0, 0))}}
    attack = {  # head down, gore upward
        "head": {"rotation": keys((0, [0, 0, 0]), (0.15, [28, 0, 0]), (0.3, [-35, 0, 0]), (0.5, [0, 0, 0]))},
        "body": {"rotation": keys((0, [0, 0, 0]), (0.15, [6, 0, 0]), (0.3, [-8, 0, 0]), (0.5, [0, 0, 0]))},
        "root": {"position": keys((0, [0, 0, 0]), (0.15, [0, 0, 1]), (0.3, [0, 0.5, -3]), (0.5, [0, 0, 0]))},
    }
    g.write({"idle": {"loop": True, "animation_length": 2.4, "bones": idle},
             "walk": {"loop": True, "animation_length": W, "bones": walk},
             "attack": {"loop": False, "animation_length": 0.5, "bones": attack}}, bounds=(3, 3))
    return g.img


# ---- batch 4: small wild creatures (enemies/concept/11-forest-swamp-extras.png, 14-deserts.png) ---------------------

BRAMBLE = Ramp("14240e", "22381a", "34522a", "4c6e34", "6a8c44", "8aa858")
TWIG = Ramp("2a1a10", "3e2a1a", "5a3e26", "765636", "94704a", "b48e64")
THORN_TIP = Ramp("6e5a3a", "8e7650", "b09670", "cfb894", "e4d4b4")


def make_thornling():
    """Thornling (11-forest-swamp-extras.png, left): a lumpy walking bramble ball bristling with long thorns, deep-set
    glaring red eyes, twiggy root legs and thin clawed twig arms. Refs: Alex's Mobs/Mowzie's small critters (big
    head-body, tiny limbs), Blockbench guide: break the cube with offset lumps, cutout leaf tufts."""
    g = S.Model("thornling", 64, 64, 33)
    leaf = Mat(BRAMBLE, mid=3, seed=33, scale=1.1, lo=0.36, hi=0.64)
    leaf_d = Mat(BRAMBLE, mid=2, seed=34, scale=1.1)
    twig = Mat(TWIG, seed=35, scale=1.4, streak=True)
    thorn = Mat(THORN_TIP, seed=36, scale=1.0)
    tufts = S.blades(BRAMBLE, seed=7, density=0.7)

    def face_paint(geo, f):
        leaf(geo, f)
        fx, fy, w, h = f["north"]                                     # 9 x 8
        rect(geo, f, "north", 1, 2, 3, 3, BRAMBLE[0]); rect(geo, f, "north", w - 4, 2, 3, 3, BRAMBLE[0])   # sockets
        rect(geo, f, "north", 2, 3, 2, 1, "ff2a14"); rect(geo, f, "north", w - 4, 3, 2, 1, "ff2a14")      # eyes
        put(geo, f, "north", 2, 3, "ffb040"); put(geo, f, "north", w - 3, 3, "ffb040")
        rect(geo, f, "north", 3, 6, w - 6, 1, BRAMBLE[0])                                                  # mouth slit

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 6, 0), root)
    g.cube(body, (-4.5, 5, -4.5), (9, 8, 9), face_paint)
    for (x, y, z, w, h, d, rx, rz) in ((-5.5, 7, -3, 3, 5, 6, 0, 12), (2.5, 6.5, -2, 3, 5, 6, 0, -10),
                                       (-3, 12, -3.5, 6, 2, 6, 8, 0), (-3.5, 6, 2.5, 7, 6, 3, -10, 0)):
        g.cube(body, (x, y, z), (w, h, d), leaf_d, rot=(rx, 0, rz), pivot=(x + w / 2, y, z + d / 2))   # lumps
    for i, (bx, by, bz) in enumerate(((-2, 13.5, -1), (2, 13, 1.5), (0, 13.5, 3))):
        g.tuft(body, (bx, by, bz), 4, 3, tufts, turn=i * 30)
    # thorns: (base x, y, z, length, rot x, rot z) fanning out all round
    for i, (x, y, z, n, rx, rz) in enumerate((
            (-4.5, 11, -4.5, 4, -40, 40), (4.5, 11, -4.5, 4, -40, -40), (0, 13, -3, 4, -35, 0), (-4.5, 8, -3, 3, -20, 70),
            (4.5, 8, -3, 3, -20, -70), (-3, 13, 2, 5, 30, 30), (3, 13, 2, 4, 30, -30), (0, 9, 4.5, 4, 70, 0),
            (-4.5, 6, 3, 3, 40, 80), (4.5, 6, 3, 3, 40, -80), (-2, 13.5, -1, 3, 0, 15), (2.5, 12, -4.5, 3, -60, -10))):
        g.cube(body, (x - 0.5, y, z - 0.5), (1, n + 2, 1), thorn, rot=(rx, 0, rz), pivot=(x, y, z))
    for side, sx in (("right", -1), ("left", 1)):
        xo = lambda a, w: (a if sx > 0 else -a - w)  # noqa: E731
        arm = g.bone(f"{side}_arm", (4.5 * sx, 9, -1), body, rotation=(-20, 0, -25 * sx))
        g.cube(arm, (xo(4.5, 1), 4, -1.5), (1, 5, 1), twig)
        hand = g.bone(f"{side}_hand", (5 * sx, 4, -1), arm, rotation=(-30, 0, 0))
        for dz in (-1.5, 0):
            g.cube(hand, (xo(4.5, 1), 1, dz - 0.5), (1, 3, 1), twig, rot=(-15, 0, 10 * sx), pivot=(5 * sx, 4, dz))  # twig claws
        leg = g.bone(f"{side}_leg", (2 * sx, 6, 0), root)
        g.cube(leg, (xo(1.5, 1), 1, -0.5), (1, 5, 1), twig)
        g.cube(leg, (xo(0.5, 3), 0, -2), (3, 1, 3), twig)                                   # root foot
        g.cube(leg, (xo(1.5, 1), 0, -3.5), (1, 1, 2), twig)                                 # root toe

    W = 0.5
    walk = {"body": {"rotation": osc(W, (0, 0, 7), (6, 0, 0))}, "root": {"position": osc(W, (0, 0.6, 0), freq=2)},
            "right_leg": {"rotation": osc(W, (35, 0, 0))}, "left_leg": {"rotation": osc(W, (-35, 0, 0))},
            "right_arm": {"rotation": osc(W, (-25, 0, 0))}, "left_arm": {"rotation": osc(W, (25, 0, 0))}}
    idle = {"body": {"rotation": osc(1.6, (2, 0, 3))}, "root": {"position": osc(1.6, (0, 0.3, 0), freq=2)},
            "right_arm": {"rotation": osc(1.6, (6, 0, 4))}, "left_arm": {"rotation": osc(1.6, (6, 0, -4), phase=1)}}
    attack = {  # hop forward and rake with both twig arms
        "root": {"position": keys((0, [0, 0, 0]), (0.15, [0, 2, -1]), (0.3, [0, 0, -2]), (0.45, [0, 0, 0]))},
        "body": {"rotation": keys((0, [0, 0, 0]), (0.15, [-12, 0, 0]), (0.3, [18, 0, 0]), (0.45, [0, 0, 0]))},
        "right_arm": {"rotation": keys((0, [0, 0, 0]), (0.15, [-100, 0, 5]), (0.3, [40, 0, -15]), (0.45, [0, 0, 0]))},
        "left_arm": {"rotation": keys((0, [0, 0, 0]), (0.15, [-100, 0, -5]), (0.3, [40, 0, 15]), (0.45, [0, 0, 0]))},
    }
    g.write({"idle": {"loop": True, "animation_length": 1.6, "bones": idle},
             "walk": {"loop": True, "animation_length": W, "bones": walk},
             "attack": {"loop": False, "animation_length": 0.45, "bones": attack}}, bounds=(2, 2))
    return g.img


WISP = Ramp("3a9a8a", "5cc0ac", "86dcc8", "b4f0e0", "dcfff6", "ffffff")


def make_marsh_wisp():
    """Marsh Wisp (11-forest-swamp-extras.png): a soft glowing orb, bright core inside layered see-through shells,
    a faint sleepy face, sparkle motes orbiting and a fading wisp tail. Drawn see-through and full-bright
    (GlowGeoRenderer). Refs: Minecraft allay/vex glow, Alex's Mobs soul vulture flames for the layered glow."""
    g = S.Model("marsh_wisp", 64, 64, 36)
    core = Mat(Ramp("dcfff6", "ffffff", "ffffff", "ffffff"), mid=1, seed=36, scale=1.0, ao=False)
    inner = Mat(WISP, mid=3, seed=37, scale=1.2, ao=False, alpha=190)
    outer = Mat(WISP, mid=2, seed=38, scale=1.6, ao=False, alpha=110)
    mote = Mat(Ramp("dcfff6", "ffffff", "ffffff"), mid=1, seed=39, ao=False)
    tail1 = Mat(WISP, mid=2, seed=40, ao=False, alpha=150)
    tail2 = Mat(WISP, mid=1, seed=41, ao=False, alpha=90)

    def shell_face(geo, f):
        outer(geo, f)
        fx, fy, w, h = f["north"]                                       # 10 x 10: closed sleepy eyes + small mouth
        for x in (2, 3, w - 4, w - 3):
            put(geo, f, "north", x, 4, (40, 110, 100, 200))
        rect(geo, f, "north", w // 2 - 1, 6, 2, 1, (40, 110, 100, 200))

    root = g.bone("root", (0, 0, 0))
    orb = g.bone("orb", (0, 9, 0), root)
    g.cube(orb, (-2, 7, -2), (4, 4, 4), core)
    g.cube(orb, (-3.5, 5.5, -3.5), (7, 7, 7), inner, rot=(45, 45, 0), pivot=(0, 9, 0))
    g.cube(orb, (-5, 4, -5), (10, 10, 10), shell_face)
    g.cube(orb, (-4, 4.5, -4), (8, 9, 8), outer, inflate=0.6, rot=(0, 45, 0), pivot=(0, 9, 0))   # rounds the silhouette
    tail = g.bone("tail", (0, 4, 1), orb)
    g.cube(tail, (-2, 1, -1), (4, 3, 4), tail1)
    tail2b = g.bone("tail2", (0, 1, 1.5), tail)
    g.cube(tail2b, (-1, -2, 0), (2, 3, 2), tail2)
    for i in range(3):
        ring = g.bone(f"motes{i}", (0, 9, 0), orb, rotation=(20 * (i - 1), 120 * i, 0))
        g.cube(ring, (7, 9 + i - 1, -0.5), (1, 1, 1), mote)

    I = 2.0
    idle = {"orb": {"position": osc(I, (0, 1.2, 0))},
            "tail": {"rotation": osc(I, (12, 0, 8), (0, 0, 0), 0.8)}, "tail2": {"rotation": osc(I, (16, 0, 10), (0, 0, 0), 1.4)}}
    for i in range(3):
        idle[f"motes{i}"] = {"rotation": {"0.0": [20 * (i - 1), 120 * i, 0], f"{I / 2:.4f}": [20 * (i - 1), 120 * i + 180, 0],
                                          f"{I:.4f}": [20 * (i - 1), 120 * i + 360, 0]}}
    walk = dict(idle)
    walk["tail"] = {"rotation": osc(1.0, (10, 0, 6), (25, 0, 0))}
    attack = {  # flare: the shell swells, the orb darts forward
        "orb": {"scale": keys((0, [1, 1, 1]), (0.15, [1.35, 1.35, 1.35]), (0.35, [0.9, 0.9, 0.9]), (0.5, [1, 1, 1])),
                "position": keys((0, [0, 0, 0]), (0.15, [0, 1, 1]), (0.3, [0, 0, -3]), (0.5, [0, 0, 0]))},
    }
    g.write({"idle": {"loop": True, "animation_length": I, "bones": idle},
             "walk": {"loop": True, "animation_length": I, "bones": walk},
             "attack": {"loop": False, "animation_length": 0.5, "bones": attack}}, bounds=(2, 2))
    return g.img


MUD = Ramp("1e140c", "2e2014", "44301c", "5c4228", "765836", "927048")
MUD_WET = Ramp("26261a", "34362a", "4a4c3a", "60644c", "7a805e")


def make_mire_grabber():
    """Mire Grabber (11-forest-swamp-extras.png, middle): a hunched mud man risen to the waist out of a scummy puddle,
    lumpy head with a heavy drooping brow over small yellow eyes, sagging mouth, long arms reaching forward with
    big muddy hands and black claws. Refs: Mowzie's foliaath/grottol for 'rising out of the ground' staging."""
    g = S.Model("mire_grabber", 128, 128, 37)
    mud = Mat(MUD, seed=37, scale=1.4, lo=0.36, hi=0.66)
    mud_d = Mat(MUD, mid=1, seed=38, scale=1.4)
    slick = Mat(MUD_WET, mid=2, seed=39, scale=1.3)
    claw = Mat(Ramp("0c0a08", "1a1612", "2a241e", "3a322a"), seed=40)
    body_paint = overlay(mud, S.drip(slick, band=2, var=2, top=False, seed=3))
    puddle = S.ragged_plane(Mat(Ramp("1a2014", "26301c", "34402a", "445236", "56664a"), seed=41, scale=2.0, ao=False), var=5, seed=4)

    def head_paint(geo, f):
        mud(geo, f)
        fx, fy, w, h = f["north"]                                       # 8 x 7
        rect(geo, f, "north", 0, 0, w, 2, MUD[1])                       # brow shadow
        rect(geo, f, "north", 1, 2, 2, 1, MUD[0]); rect(geo, f, "north", w - 3, 2, 2, 1, MUD[0])
        put(geo, f, "north", 2, 2, "e8c830"); put(geo, f, "north", w - 3, 2, "e8c830")   # small yellow eyes
        rect(geo, f, "north", 2, 5, w - 4, 1, MUD[0]); put(geo, f, "north", 3, 6, MUD[0]); put(geo, f, "north", w - 4, 6, MUD[0])

    root = g.bone("root", (0, 0, 0))
    pool = g.bone("pool", (0, 0, 0), root)
    g.cube(pool, (-11, 0.05, -11), (22, 0, 22), puddle)
    g.cube(pool, (-6, 0, -6), (12, 1, 12), slick)                                           # mud mound at the waist
    body = g.bone("body", (0, 1, 0), root, rotation=(18, 0, 0))
    g.cube(body, (-5, 1, -3.5), (10, 9, 7), body_paint)
    g.cube(body, (-6, 8, -4), (12, 5, 8), body_paint)                                       # hunched shoulders
    g.cube(body, (-3, 12, 1), (6, 3, 4), mud_d)                                             # back lump
    head = g.bone("head", (0, 13, -2), body, rotation=(-14, 0, 0))
    g.cube(head, (-4, 12, -7), (8, 7, 7), head_paint)
    g.cube(head, (-4.5, 17, -7.5), (9, 2, 3), mud_d)                                         # drooping brow
    g.cube(head, (-1, 14, -8), (2, 2, 1), mud_d)                                            # lump nose
    for side, sx in (("right", -1), ("left", 1)):
        xo = lambda a, w: (a if sx > 0 else -a - w)  # noqa: E731
        arm = g.bone(f"{side}_arm", (6 * sx, 11, -1), body, rotation=(-60, 0, -8 * sx))
        g.cube(arm, (xo(5.5, 4), 2, -3), (4, 10, 4), body_paint)
        fore = g.bone(f"{side}_forearm", (7.5 * sx, 2.5, -1), arm, rotation=(-25, 0, 0))
        g.cube(fore, (xo(5.5, 4), -7, -3), (4, 10, 4), mud)
        hand = g.bone(f"{side}_hand", (7.5 * sx, -7, -1), fore, rotation=(-10, 0, 0))
        g.cube(hand, (xo(5, 5), -9, -3.5), (5, 2, 5), mud_d)                                  # big flat hand
        for i, dx in enumerate((0, 1.5, 3, 4.5)):
            g.cube(hand, (xo(5 + dx, 1), -13, -3 + (i % 2) * 0.5), (1, 4, 1), claw, rot=(25, 0, 0),
                   pivot=(xo(5 + dx, 1) + 0.5, -9, -2.5))                               # hooked fingers

    I = 3.0
    idle = {"body": {"rotation": osc(I, (3, 3, 0))}, "head": {"rotation": osc(I, (3, 6, 0), phase=0.8)},
            "right_arm": {"rotation": osc(I, (6, 0, 3))}, "left_arm": {"rotation": osc(I, (6, 0, -3), phase=1.4)},
            "right_hand": {"rotation": osc(I / 2, (10, 0, 0))}, "left_hand": {"rotation": osc(I / 2, (10, 0, 0), phase=1)}}
    walk = dict(idle)
    walk["body"] = {"rotation": osc(1.4, (4, 0, 6), (4, 0, 0))}
    attack = {  # both arms swing wide then slam together to grab
        "right_arm": {"rotation": keys((0, [0, 0, 0]), (0.25, [-20, 50, 22]), (0.45, [-10, -25, -13]), (0.8, [0, 0, 0]))},
        "left_arm": {"rotation": keys((0, [0, 0, 0]), (0.25, [-20, -50, -22]), (0.45, [-10, 25, 13]), (0.8, [0, 0, 0]))},
        "right_hand": {"rotation": keys((0, [0, 0, 0]), (0.45, [50, 0, 0]), (0.8, [0, 0, 0]))},
        "left_hand": {"rotation": keys((0, [0, 0, 0]), (0.45, [50, 0, 0]), (0.8, [0, 0, 0]))},
        "body": {"rotation": keys((0, [0, 0, 0]), (0.25, [-12, 0, 0]), (0.45, [12, 0, 0]), (0.8, [0, 0, 0]))},
    }
    g.write({"idle": {"loop": True, "animation_length": I, "bones": idle},
             "walk": {"loop": True, "animation_length": 1.4, "bones": walk},
             "attack": {"loop": False, "animation_length": 0.8, "bones": attack}}, bounds=(3, 3))
    return g.img


CHITIN = Ramp("6a5030", "8e7044", "b0905c", "ccac74", "e2c890", "f2e0b0")
VENOM = Ramp("1a0a20", "2e1238", "4a1e58", "6a2e7c", "9050a8")


def make_dune_scorpion():
    """Dune Scorpion (14-deserts.png): sandy chitin plates with dark seams, a flat head with small eyes, two big
    pincers on jointed arms, eight jointed legs, and a five-segment tail arched over the back ending in a purple
    venom bulb. Refs: Alex's Mobs emu/crab legs (each leg two angled parts), Mowzie's for the tail arch."""
    g = S.Model("dune_scorpion", 128, 64, 40)
    plate = Mat(CHITIN, seed=40, scale=1.2, lo=0.36, hi=0.66)
    plate_d = Mat(CHITIN, mid=1, seed=41, scale=1.2)
    venom = Mat(VENOM, mid=3, seed=42, scale=1.0)

    def seams(mat, every=3):
        def fn(geo, f):
            mat(geo, f)
            for side in ("top", "east", "west"):
                fx, fy, w, h = f[side]
                for y in range(every - 1, h, every):
                    rect(geo, f, side, 0, y, w, 1, CHITIN[0])
        return fn

    def head_paint(geo, f):
        plate(geo, f)
        fx, fy, w, h = f["north"]
        put(geo, f, "north", 2, 0, "120a06"); put(geo, f, "north", w - 3, 0, "120a06")
        fx, fy, w, h = f["top"]
        put(geo, f, "top", w // 2 - 1, 1, "120a06"); put(geo, f, "top", w // 2, 1, "120a06")       # eye cluster

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 4, 0), root)
    g.cube(body, (-5, 3.5, -5.5), (10, 4, 11), seams(plate))
    g.cube(body, (-3.5, 3.5, -9), (7, 3, 4), head_paint)
    prev, y, z = body, 5, 5
    for i, (h, d, w, rx) in enumerate(((3, 4, 7, 15), (3, 4, 6, 25), (3, 4, 5, 40), (3, 4, 4, 45), (3, 4, 4, 45))):
        seg = g.bone(f"tail{i}", (0, y, z), prev, rotation=(rx, 0, 0))
        g.cube(seg, (-w / 2, y - 1.5, z), (w, h, d), seams(plate if i % 2 else plate_d, 4))
        prev, z = seg, z + d - 0.5
    sting = g.bone("stinger", (0, y, z), prev, rotation=(50, 0, 0))
    g.cube(sting, (-2, y - 2, z), (4, 4, 4), venom)
    g.cube(sting, (-0.5, y - 1, z + 4), (1, 1, 3), Mat(Ramp("08040a", "140a18", "241430")), rot=(40, 0, 0), pivot=(0, y, z + 4))
    for side, sx in (("right", -1), ("left", 1)):
        xo = lambda a, w: (a if sx > 0 else -a - w)  # noqa: E731
        arm = g.bone(f"{side}_arm", (3 * sx, 5, -8), body, rotation=(0, 35 * sx, 0))
        g.cube(arm, (xo(2.5, 2), 4, -14), (2, 2, 6), plate_d)
        claw = g.bone(f"{side}_claw", (3.5 * sx, 5, -14), arm, rotation=(0, -40 * sx, 0))
        g.cube(claw, (xo(1.5, 4), 3.5, -19), (4, 3, 5), seams(plate, 4))
        g.cube(claw, (xo(2.5, 2), 3.5, -22), (2, 2, 3), plate)                             # fixed finger
        pin = g.bone(f"{side}_pincer", (3.5 * sx, 4, -19), claw, rotation=(0, 20 * sx, 0))
        g.cube(pin, (xo(1.5, 1), 3.5, -22), (1, 2, 3), plate_d)                             # moving finger
        for j, z0 in enumerate((-3.5, -1, 1.5, 4)):
            leg = g.bone(f"{side}_leg{j}", (4.5 * sx, 5, z0), body, rotation=(0, (20 - j * 14) * sx, 0))
            g.cube(leg, (xo(4.5, 5), 5, z0 - 0.5), (5, 1, 1), plate_d, rot=(0, 0, -30 * sx), pivot=(4.5 * sx, 5, z0))
            g.cube(leg, (xo(7.8, 1), 0, z0 - 0.5), (1, 8, 1), plate, rot=(0, 0, 15 * sx), pivot=(8.3 * sx, 8, z0))

    W = 0.6
    walk = {"tail0": {"rotation": osc(W, (0, 6, 0))}, "stinger": {"rotation": osc(W, (6, 0, 0))}}
    for side, sx in (("right", -1), ("left", 1)):
        for j in range(4):
            ph = (j % 2) * math.pi + (0 if sx > 0 else math.pi)
            walk[f"{side}_leg{j}"] = {"rotation": osc(W, (0, 14, 10 * sx), phase=ph)}
    idle = {"tail4": {"rotation": osc(2.0, (6, 4, 0))}, "stinger": {"rotation": osc(2.0, (8, 0, 0), phase=0.6)},
            "right_pincer": {"rotation": osc(1.0, (0, 12, 0))}, "left_pincer": {"rotation": osc(1.0, (0, -12, 0), phase=1)}}
    attack = {  # pincers snap, then the tail stabs down over the head
        "tail2": {"rotation": keys((0, [0, 0, 0]), (0.2, [15, 0, 0]), (0.4, [-30, 0, 0]), (0.7, [0, 0, 0]))},
        "tail3": {"rotation": keys((0, [0, 0, 0]), (0.2, [15, 0, 0]), (0.4, [-35, 0, 0]), (0.7, [0, 0, 0]))},
        "stinger": {"rotation": keys((0, [0, 0, 0]), (0.2, [20, 0, 0]), (0.4, [-40, 0, 0]), (0.7, [0, 0, 0]))},
        "right_pincer": {"rotation": keys((0, [0, 0, 0]), (0.1, [0, -25, 0]), (0.2, [0, 20, 0]), (0.7, [0, 0, 0]))},
        "left_pincer": {"rotation": keys((0, [0, 0, 0]), (0.1, [0, 25, 0]), (0.2, [0, -20, 0]), (0.7, [0, 0, 0]))},
        "body": {"rotation": keys((0, [0, 0, 0]), (0.2, [-5, 0, 0]), (0.4, [6, 0, 0]), (0.7, [0, 0, 0]))},
    }
    g.write({"idle": {"loop": True, "animation_length": 2.0, "bones": idle},
             "walk": {"loop": True, "animation_length": W, "bones": walk},
             "attack": {"loop": False, "animation_length": 0.7, "bones": attack}}, bounds=(3, 2))
    return g.img


WORM = Ramp("7a5c34", "9c7a48", "bc9a60", "d4b67c", "e8d09c", "f6e6bc")
SAND = Ramp("b89c64", "ccb27a", "dcc690", "e8d6a6", "f2e4bc")


def make_dune_burrower():
    """Dune Burrower (14-deserts.png, right): a giant sand worm rising from a sand mound, thick ringed segments with
    darker plates, bending forward into a round maw ringed with inward fangs, pink gums and a dark throat.
    'hidden' sinks it so only the mound and the tip of the head show."""
    g = S.Model("dune_burrower", 256, 128, 41)
    hide = Mat(WORM, seed=41, scale=1.3, lo=0.36, hi=0.66)
    ring = Mat(WORM, mid=1, seed=42, scale=1.3)
    sand = Mat(SAND, seed=43, scale=1.6, ao=False)
    fang = Mat(IVORY, mid=3, seed=44)

    mound = g.bone("mound", (0, 0, 0))                     # not under root: stays put while 'hidden' sinks the worm
    g.cube(mound, (-10, 0, -10), (20, 1, 20), sand)
    g.cube(mound, (-7.5, 1, -7.5), (15, 1, 15), sand)
    g.cube(mound, (-12, 0.02, -12), (24, 0, 24), S.ragged_plane(sand, var=4, seed=8))
    root = g.bone("root", (0, 0, 0))
    prev = root
    widths = (12, 11, 10, 10)
    y = 0
    for i, w in enumerate(widths):
        seg = g.bone(f"seg{i}", (0, y, 0), prev, rotation=(6 * i, 0, 0))
        g.cube(seg, (-w / 2, y, -w / 2), (w, 8, w), hide)
        g.cube(seg, (-w / 2, y + 6, -w / 2), (w, 2, w), ring, inflate=0.5)                       # raised ring plate
        prev, y = seg, y + 8
    head = g.bone("head", (0, y, 0), prev, rotation=(55, 0, 0))
    g.cube(head, (-6, y, -6), (12, 7, 12), hide)
    g.cube(head, (-6, y + 7, -6), (12, 2, 12), ring, inflate=0.6)
    # the maw: a flat disc facing up the worm's axis, painted as rings, with fangs bent inward
    g.cube(head, (-5, y + 9, -5), (10, 1, 10), lambda geo, f: (hide(geo, f), _maw_top(geo, f)))
    for k in range(10):
        a = 2 * math.pi * k / 10
        fx, fz = 4 * math.sin(a), 4 * math.cos(a)
        g.cube(head, (fx - 0.5, y + 9.5, fz - 0.5), (1, 3, 1), fang,
               rot=(-35 * math.cos(a), 0, 35 * math.sin(a)), pivot=(fx, y + 9.5, fz))
    I = 2.4
    sway = {f"seg{i}": {"rotation": osc(I, (3 + i, 4 + i, 0), phase=i * 0.6)} for i in range(4)}
    sway["head"] = {"rotation": osc(I, (5, 6, 0), phase=2.4)}
    attack = {
        "seg3": {"rotation": keys((0, [0, 0, 0]), (0.2, [-20, 0, 0]), (0.4, [30, 0, 0]), (0.7, [0, 0, 0]))},
        "seg2": {"rotation": keys((0, [0, 0, 0]), (0.2, [-8, 0, 0]), (0.4, [20, 0, 0]), (0.7, [0, 0, 0]))},
        "head": {"rotation": keys((0, [0, 0, 0]), (0.2, [-25, 0, 0]), (0.4, [25, 0, 0]), (0.7, [0, 0, 0]))},
    }
    g.write({"idle": {"loop": True, "animation_length": I, "bones": sway},
             "walk": {"loop": True, "animation_length": I, "bones": sway},
             "attack": {"loop": False, "animation_length": 0.7, "bones": attack},
             # buried: the worm straightens and sinks so only the maw shows, facing up, at the sand
             "hidden": {"loop": True, "animation_length": 1.0, "bones": {
                 "root": {"position": {"0.0": [0, -34, 0]}}, "head": {"rotation": {"0.0": [-55, 0, 0]}},
                 **{f"seg{i}": {"rotation": {"0.0": [-6 * i, 0, 0]}} for i in range(1, 4)}}}},
           bounds=(3, 5))
    return g.img


def _maw_top(geo, f):
    x0, y0, w, h = f["top"]
    for yy in range(h):
        for xx in range(w):
            r = math.hypot(xx - (w - 1) / 2, yy - (h - 1) / 2)
            c = "0e0404" if r < 1.8 else ("3a0e10" if r < 2.8 else ("7a2028" if r < 3.6 else ("b04a54" if r < 4.4 else None)))
            if c:
                put(geo, f, "top", xx, yy, c)


def wing_membrane(skin, fingers, scallop=3):
    """Paint fn for a flat (zero-height) wing membrane: the leading edge (north) is the arm, finger bones run
    back to scallop points on the trailing edge, membrane darker towards the back. skin: 5-step ramp."""
    def fn(geo, f):
        for face, (fx, fy, w, h) in f.items():
            if w == 0 or h == 0:
                continue
            for x in range(w):
                u = x / max(1, w - 1)
                uu = u if face in ("north", "east") else 1 - u
                ph = (uu * fingers) % 1
                cut = int((1 - abs(ph - 0.5) * 2) * scallop)
                for y in range(h):
                    if y >= h - cut:
                        geo.img.putpixel((fx + x, fy + y), (0, 0, 0, 0))
                        continue
                    k = 3 if y < h * 0.2 else (2 if y < h * 0.6 else 1)      # light near the arm, dark trailing edge
                    c = skin[k]
                    for fi in range(1, fingers + 1):                       # finger bones fan out from the joint
                        if abs(uu - fi / fingers * (y + 1) / h) < 0.6 / max(1, w - 1):
                            c = skin[0]
                    if y == 0:
                        c = skin[4]
                    geo.img.putpixel((fx + x, fy + y), c)
    return fn


BAT_FUR = Ramp("140e12", "221820", "34262e", "4a3640", "604852")
BAT_SKIN = Ramp("1a1016", "2c1a24", "42283a", "5a3a50", "6e4a62")


def make_night_bat():
    """Night Bat (16-night-undead.png set): a big furry bat with a fluffy chest ruff, tall pointed ears with pink
    insides, red eyes and fangs, and leathery wings with real arm and finger bones and a scalloped trailing edge.
    Refs: Alex's Mobs fruit bat, vanilla phantom wing staging."""
    g = S.Model("night_bat", 64, 64, 42)
    fur = Mat(BAT_FUR, seed=42, scale=1.1, streak=True)
    fur_l = Mat(BAT_FUR, mid=3, seed=43, scale=1.1, streak=True)
    bonec = Mat(BAT_SKIN, mid=3, seed=44)

    def head_paint(geo, f):
        fur(geo, f)
        fx, fy, w, h = f["north"]                                       # 5 x 4
        put(geo, f, "north", 1, 1, "ff2a1a"); put(geo, f, "north", w - 2, 1, "ff2a1a")
        put(geo, f, "north", 1, 3, "f0e8e0"); put(geo, f, "north", w - 2, 3, "f0e8e0")   # fangs

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 8, 0), root)
    g.cube(body, (-2, 4, -1.5), (4, 6, 3), fur)
    g.cube(body, (-2.5, 7, -2), (5, 3, 2), fur_l)                                            # chest ruff
    head = g.bone("head", (0, 10, 0), body)
    g.cube(head, (-2.5, 10, -2.5), (5, 4, 4), head_paint)
    g.cube(head, (-1, 10.5, -3.5), (2, 2, 1), fur_l)                                        # snout
    for sx in (-1, 1):
        g.cube(head, (1 if sx > 0 else -3, 13, -1), (2, 4, 1), lambda geo, f: (fur(geo, f), rect(geo, f, "north", 0, 1, f["north"][2], 2, "b0707a")),
               rot=(0, 0, -12 * sx), pivot=(2 * sx, 13, -0.5))                              # tall ears
        g.cube(body, (0.5 if sx > 0 else -1.5, 2, -0.5), (1, 2, 1), bonec)                  # little clawed feet
    for side, sx in (("right", -1), ("left", 1)):
        xo = lambda a, w: (a if sx > 0 else -a - w)  # noqa: E731
        w1 = g.bone(f"{side}_wing", (2 * sx, 9.5, 0), body)
        g.cube(w1, (xo(2, 6), 9, -0.5), (6, 1, 1), bonec)                                    # arm bone
        g.cube(w1, (xo(2, 6), 9.5, -0.5), (6, 0, 7), wing_membrane(BAT_SKIN, 2))                                # membrane, spread flat
        w2 = g.bone(f"{side}_wingtip", (8 * sx, 9.5, 0), w1)
        g.cube(w2, (xo(8, 7), 9, -0.5), (7, 1, 1), bonec, rot=(0, 0, 10 * sx), pivot=(8 * sx, 9.5, 0))
        g.cube(w2, (xo(8, 8), 9.5, -0.5), (8, 0, 8), wing_membrane(BAT_SKIN, 3), rot=(0, 0, 10 * sx), pivot=(8 * sx, 9.5, 0))

    F = 0.32
    flap = {"right_wing": {"rotation": osc(F, (0, 0, 50), (0, 0, 10))}, "left_wing": {"rotation": osc(F, (0, 0, -50), (0, 0, -10))},
            "right_wingtip": {"rotation": osc(F, (0, 0, 30), (0, 0, 0), -0.8)}, "left_wingtip": {"rotation": osc(F, (0, 0, -30), (0, 0, 0), -0.8)},
            "body": {"position": osc(F, (0, -0.8, 0))}}
    attack = dict(flap)
    attack = {**flap, "body": {"rotation": keys((0, [0, 0, 0]), (0.15, [-25, 0, 0]), (0.3, [35, 0, 0]), (0.45, [0, 0, 0]))},
              "head": {"rotation": keys((0, [0, 0, 0]), (0.15, [-15, 0, 0]), (0.3, [20, 0, 0]), (0.45, [0, 0, 0]))}}
    g.write({"idle": {"loop": True, "animation_length": F, "bones": flap},
             "walk": {"loop": True, "animation_length": F, "bones": flap},
             "attack": {"loop": False, "animation_length": 0.45, "bones": attack}}, bounds=(2, 2))
    return g.img


# ---- batch 5: rare bosses Hollow Stag + Cinderwing -----------------------------------------------------------------

STAG_BONE = Ramp("7a8894", "9caab4", "bcc8d0", "d8e0e6", "eef2f6", "ffffff")
GHOST = Ramp("3a6a9a", "5a8cc0", "7eb0e0", "a6d0f4", "d0ecff")
STAG_SHADE = Ramp("060c16", "0c1828", "14263c", "1e3854", "2c4e70")


def make_hollow_stag():
    """Hollow Stag (18-boss-hollow-stag.png): a skeletal stag inside a faint glowing ghost body. Opaque ivory bones
    (spine, ribcage, pelvis, long jointed legs, skull with glowing eye sockets) wrapped in see-through blue flesh,
    huge branching antlers, wisps trailing off the back. Drawn see-through and full-bright (GlowGeoRenderer).
    Refs: concept art; Mowzie's/Alex's Mobs deer leg proportions (thin shins, hocks)."""
    g = S.Model("hollow_stag", 128, 128, 18)
    bone = Mat(STAG_BONE, mid=3, seed=18, scale=1.2, lo=0.4, hi=0.62)
    bone_d = Mat(STAG_BONE, mid=2, seed=19, scale=1.2)
    # a dark, smoky shade of a body (2026-12-18 boss pass: the light-blue one read as gentle, not frightening)
    ghost = Mat(STAG_SHADE, mid=2, seed=20, scale=2.0, ao=False, alpha=120)
    ghost_l = Mat(STAG_SHADE, mid=3, seed=21, scale=2.0, ao=False, alpha=140)
    wisp = S.ragged_plane(Mat(GHOST, mid=3, seed=22, scale=1.5, ao=False, alpha=110), var=4, holes=0.1, seed=6)
    antler = Mat(STAG_BONE, mid=4, seed=23, scale=1.0)

    def skull_paint(geo, f):
        bone(geo, f)
        fx, fy, w, h = f["north"]                                       # 6 x 5: two glowing sockets
        for x in (0, w - 2):
            rect(geo, f, "north", x, 1, 2, 2, "2a4a6a"); put(geo, f, "north", x + (1 if x == 0 else 0), 2, "c8f8ff")
        for side in ("east", "west"):
            fx, fy, w, h = f[side]
            ex = 0 if side == "east" else w - 2
            rect(geo, f, side, ex, 1, 2, 2, "2a4a6a"); put(geo, f, side, ex + (0 if side == "east" else 1), 2, "e8ffff")

    def snout_paint(geo, f):
        bone(geo, f)
        fx, fy, w, h = f["north"]
        put(geo, f, "north", 1, 0, STAG_BONE[0]); put(geo, f, "north", w - 2, 0, STAG_BONE[0])   # nasal holes
        for side in ("east", "west"):
            fx, fy, w, h = f[side]
            for x in range(0, w, 2):
                put(geo, f, side, x, h - 1, STAG_BONE[1])               # tooth line

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 26, 0), root)
    for z in range(-9, 10, 3):
        g.cube(body, (-1, 29, z), (2, 2, 2), bone)                                         # spine
    for i, z in enumerate((-7, -4, -1, 2)):
        for sx in (-1, 1):
            g.cube(body, (3.5 * sx - 0.5, 21, z), (1, 9, 1), bone_d if i % 2 else bone,
                   rot=(0, 0, 14 * sx), pivot=(1.5 * sx, 30, z + 0.5))                     # ribs
    g.cube(body, (-1, 20.5, -8), (2, 1, 11), bone_d)                                       # sternum
    g.cube(body, (-3, 26, 6), (6, 3, 4), bone)                                             # pelvis
    g.cube(body, (-5.5, 20, -10), (11, 11, 20), ghost, inflate=0.5)                        # ghost flesh
    for i, (x, z, rz) in enumerate(((-2, -4, 20), (2, 2, -25), (0, 7, 10))):
        g.plane(body, (x - 3, 31, z), 6, 9, wisp, rot=(-70, 0, rz), pivot=(x, 31, z))       # wisps streaming back
    tail = g.bone("tail", (0, 29, 10), body, rotation=(30, 0, 0))
    g.cube(tail, (-1, 25, 9.5), (2, 4, 1), bone_d)

    neck = g.bone("neck", (0, 29, -8), body, rotation=(28, 0, 0))
    for y in (30, 33, 36):
        g.cube(neck, (-1, y, -9), (2, 3, 2), bone)
    g.cube(neck, (-2.5, 29, -10.5), (5, 11, 5), ghost_l)
    head = g.bone("head", (0, 39, -8), neck, rotation=(-40, 0, 0))
    g.cube(head, (-3, 38, -11), (6, 5, 6), skull_paint)
    g.cube(head, (-2, 37.5, -17), (4, 4, 6), snout_paint)
    g.cube(head, (-1.5, 36.5, -16), (3, 1, 5), bone_d)                                     # jaw
    for sx in (-1, 1):
        g.cube(head, (1.2 * sx - 0.5, 34.5, -16.5), (1, 3, 1), Mat(STAG_BONE, mid=5, seed=30, scale=1.0),
               rot=(-12, 0, 6 * sx), pivot=(1.2 * sx, 37.5, -16))                              # long fangs
    for side, sx in (("right", -1), ("left", 1)):
        ab = g.bone(f"{side}_antler", (2 * sx, 43, -8), head, rotation=(-10, 0, -28 * sx))
        g.cube(ab, (2 * sx - 0.5, 43, -8.5), (1, 15, 1), antler)                           # main beam
        for k, (h, n, rx, rz) in enumerate(((3, 5, 55, 0), (7, 6, 40, 10), (10, 5, -30, -25), (13, 4, 35, 30), (15, 4, -15, 35))):
            g.cube(ab, (2 * sx - 0.5, 43 + h, -8.5), (1, n, 1), antler, rot=(rx, 0, rz * sx), pivot=(2 * sx, 43 + h, -8))
        g.cube(ab, (2 * sx - 0.5, 43, -8.5), (1, 2, 1), bone_d, inflate=0.4)              # burr
        for k, (h, n, rx, rz) in enumerate(((5, 4, -50, -15), (9, 5, 60, 20), (12, 4, -45, 10))):
            g.cube(ab, (2 * sx - 0.5, 43 + h, -8.5), (1, n, 1), antler, rot=(rx, 0, rz * sx), pivot=(2 * sx, 43 + h, -8))
        for k, h in enumerate((6, 11)):
            g.plane(ab, (2 * sx - 1.5, 43 + h - 7, -8.5), 3, 7, wisp, rot=(0, 30 * sx, 0), pivot=(2 * sx, 43 + h, -8))  # spectral moss

    for name, x, z, back in (("front_right", -3, -6, False), ("front_left", 3, -6, False),
                             ("back_right", -3, 7, True), ("back_left", 3, 7, True)):
        # on the body (2026-12-19 play test: "animations were glitchy af"): with the legs on the root, every rear and
        # lunge lifted the body off its legs. Back legs counter-rotate in those animations to stay planted.
        leg = g.bone(name, (x, 24, z), body, rotation=(-14 if back else 0, 0, 0))
        g.cube(leg, (x - 1, 14, z - 1), (2, 10, 2), bone)
        g.cube(leg, (x - 2, 15, z - 2), (4, 9, 4), ghost)
        low = g.bone(name + "_low", (x, 14, z), leg, rotation=(22 if back else 0, 0, 0))
        g.cube(low, (x - 0.5, 2, z - 0.5), (1, 12, 1), bone_d)
        g.cube(low, (x - 1, 14, z - 1), (2, 1, 2), bone, inflate=0.3)                     # knee knob
        g.cube(low, (x - 1, 0, z - 1.5), (2, 2, 3), Mat(Ramp("2a323a", "3a444e", "4e5a66", "64707c")))   # hoof

    W = 1.2
    gait = {"front_right": 0.0, "back_left": 0.4, "front_left": math.pi, "back_right": math.pi + 0.4}
    walk = {"body": {"position": osc(W, (0, 0.3, 0), freq=2)}, "neck": {"rotation": osc(W, (4, 0, 0), freq=2)},
            "tail": {"rotation": osc(W, (0, 10, 0))}}
    for leg, ph in gait.items():
        walk[leg] = {"rotation": osc(W, (24, 0, 0), phase=ph)}
        walk[leg + "_low"] = {"rotation": osc(W, (18, 0, 0), (10, 0, 0), ph - 1.2)}
    I = 3.0
    idle = {"neck": {"rotation": osc(I, (4, 6, 0))}, "head": {"rotation": osc(I, (4, 8, 0), phase=1)},
            "body": {"position": osc(I, (0, 0.4, 0))}, "tail": {"rotation": osc(I / 2, (0, 12, 0))}}

    def planted(*pairs):
        """Back legs turned against the body's pitch so the hooves stay on the ground."""
        return {leg: {"rotation": keys(*[(t, [-p, 0, 0]) for t, p in pairs])} for leg in ("back_right", "back_left")}

    attack = {  # rear up a little, then drive the antlers down and forward
        "body": {"rotation": keys((0, [0, 0, 0]), (0.3, [-18, 0, 0]), (0.55, [8, 0, 0]), (0.9, [0, 0, 0])),
                 "position": keys((0, [0, 0, 0]), (0.3, [0, 1, 1]), (0.55, [0, 0, -1]), (0.9, [0, 0, 0]))},
        "neck": {"rotation": keys((0, [0, 0, 0]), (0.3, [-15, 0, 0]), (0.55, [35, 0, 0]), (0.9, [0, 0, 0]))},
        "head": {"rotation": keys((0, [0, 0, 0]), (0.3, [-10, 0, 0]), (0.55, [30, 0, 0]), (0.9, [0, 0, 0]))},
        "front_right": {"rotation": keys((0, [0, 0, 0]), (0.3, [-40, 0, 0]), (0.55, [10, 0, 0]), (0.9, [0, 0, 0]))},
        "front_left": {"rotation": keys((0, [0, 0, 0]), (0.3, [-30, 0, 0]), (0.55, [10, 0, 0]), (0.9, [0, 0, 0]))},
        **planted((0, 0), (0.3, -18), (0.55, 8), (0.9, 0)),
    }
    # Charge wind-up (held until the charge starts): rears, paws the air, antlers high. The red lane shows meanwhile.
    rear = {
        "body": {"rotation": keys((0, [0, 0, 0]), (0.5, [-26, 0, 0]), (1.2, [-26, 0, 0])),
                 "position": keys((0, [0, 0, 0]), (0.5, [0, 1, 1]), (1.2, [0, 1, 1]))},
        "neck": {"rotation": keys((0, [0, 0, 0]), (0.5, [-22, 0, 0]), (1.2, [-22, 0, 0]))},
        "head": {"rotation": keys((0, [0, 0, 0]), (0.5, [-12, 0, 0]), (1.2, [-12, 0, 0]))},
        "front_right": {"rotation": keys((0, [0, 0, 0]), (0.5, [-60, 0, 0]), (0.75, [-35, 0, 0]), (1.0, [-60, 0, 0]), (1.2, [-45, 0, 0]))},
        "front_right_low": {"rotation": keys((0, [0, 0, 0]), (0.5, [55, 0, 0]), (1.2, [55, 0, 0]))},
        "front_left": {"rotation": keys((0, [0, 0, 0]), (0.5, [-40, 0, 0]), (0.75, [-62, 0, 0]), (1.0, [-38, 0, 0]), (1.2, [-55, 0, 0]))},
        "front_left_low": {"rotation": keys((0, [0, 0, 0]), (0.5, [55, 0, 0]), (1.2, [55, 0, 0]))},
        "tail": {"rotation": keys((0, [0, 0, 0]), (0.5, [-30, 0, 0]), (1.2, [-30, 0, 0]))},
        **planted((0, 0), (0.5, -26), (1.2, -26)),
    }
    # The charge: head down, antlers level, a fast gallop.
    C = 0.5
    charge = {"body": {"rotation": keys((0, [6, 0, 0]), (C, [6, 0, 0])), "position": osc(C, (0, 0.8, 0), freq=2)},
              "neck": {"rotation": keys((0, [38, 0, 0]), (C, [38, 0, 0]))},
              "head": {"rotation": keys((0, [22, 0, 0]), (C, [22, 0, 0]))},
              "tail": {"rotation": keys((0, [-35, 0, 0]), (C, [-35, 0, 0]))}}
    gallop = {"front_right": 0.0, "front_left": 0.5, "back_right": math.pi, "back_left": math.pi + 0.5}
    for leg, ph in gallop.items():
        back = leg.startswith("back")
        charge[leg] = {"rotation": osc(C, (38, 0, 0), (-6 if back else 0, 0, 0), ph)}
        charge[leg + "_low"] = {"rotation": osc(C, (24, 0, 0), (16, 0, 0), ph - 1.2)}
    # Hoof stomp: rears, then slams both front hooves down (the ring on the ground shows the reach).
    stomp = {
        "body": {"rotation": keys((0, [0, 0, 0]), (0.45, [-28, 0, 0]), (0.6, [8, 0, 0]), (1.0, [0, 0, 0])),
                 "position": keys((0, [0, 0, 0]), (0.45, [0, 1, 1]), (0.6, [0, -0.5, -1]), (1.0, [0, 0, 0]))},
        "neck": {"rotation": keys((0, [0, 0, 0]), (0.45, [-20, 0, 0]), (0.6, [25, 0, 0]), (1.0, [0, 0, 0]))},
        "front_right": {"rotation": keys((0, [0, 0, 0]), (0.45, [-65, 0, 0]), (0.6, [12, 0, 0]), (1.0, [0, 0, 0]))},
        "front_left": {"rotation": keys((0, [0, 0, 0]), (0.45, [-65, 0, 0]), (0.6, [12, 0, 0]), (1.0, [0, 0, 0]))},
        "front_right_low": {"rotation": keys((0, [0, 0, 0]), (0.45, [50, 0, 0]), (0.6, [0, 0, 0]))},
        "front_left_low": {"rotation": keys((0, [0, 0, 0]), (0.45, [50, 0, 0]), (0.6, [0, 0, 0]))},
        **planted((0, 0), (0.45, -28), (0.6, 8), (1.0, 0)),
    }
    # Antlers caught after a missed charge: head low, wrenching side to side. The punish window.
    S_ = 1.0
    stuck = {"body": {"rotation": keys((0, [10, 0, 0]), (S_, [10, 0, 0]))},
             "neck": {"rotation": keys((0, [42, 0, 0]), (S_, [42, 0, 0]))},
             "head": {"rotation": osc(S_, (0, 14, 6), (12, 0, 0), freq=2)},
             "front_right": {"rotation": keys((0, [14, 0, 0]), (S_, [14, 0, 0]))},
             "front_left": {"rotation": keys((0, [18, 0, 0]), (S_, [18, 0, 0]))},
             "front_right_low": {"rotation": keys((0, [-20, 0, 0]), (S_, [-20, 0, 0]))},
             "front_left_low": {"rotation": keys((0, [-24, 0, 0]), (S_, [-24, 0, 0]))},
             "tail": {"rotation": osc(S_, (0, 20, 0), freq=2)},
             **planted((0, 10), (S_, 10))}
    g.write({"idle": {"loop": True, "animation_length": I, "bones": idle},
             "walk": {"loop": True, "animation_length": W, "bones": walk},
             "attack": {"loop": False, "animation_length": 0.9, "bones": attack},
             "rear": {"loop": "hold_on_last_frame", "animation_length": 1.2, "bones": rear},
             "charge": {"loop": True, "animation_length": C, "bones": charge},
             "stomp": {"loop": False, "animation_length": 1.0, "bones": stomp},
             "stuck": {"loop": True, "animation_length": S_, "bones": stuck}}, bounds=(4, 5))
    return g.img


DRAKE = Ramp("2e0a08", "4e120e", "781c16", "a02a1e", "c2422a", "dc6036")
DRAKE_BELLY = Ramp("5e3a18", "84582a", "aa7c3a", "cc9e50", "e4bc6a")
DRAKE_WING = Ramp("6a1a0a", "9a3410", "c85a18", "e88a2a", "f6b450")
HORN = Ramp("1e1612", "342a24", "524438", "746250", "9a8670")


def make_cinderwing(name="cinderwing", mount=None):
    """Cinderwing (20-boss-cinderwing.png): a red badlands dragon. Scaled body with a cream-gold belly, row of dark
    back spikes, long neck, horned head with glowing eyes and an opening jaw, a long spiked tail, clawed legs
    tucked in flight, and huge orange membrane wings on real arm and finger bones. Refs: Ice and Fire / Alex's
    Mobs dragon proportions (wing span ~3x body length, neck and tail as bone chains)."""
    g = S.Model(name, 256, 128, 20)
    scale = Mat(DRAKE, mid=3, seed=20, scale=1.2, lo=0.38, hi=0.64)
    scale_d = Mat(DRAKE, mid=2, seed=21, scale=1.2)
    belly = Mat(DRAKE_BELLY, mid=3, seed=22, scale=1.0)
    horn = Mat(HORN, mid=2, seed=23, scale=1.0)

    def plated(mat):
        def fn(geo, f):
            mat(geo, f)
            fx, fy, w, h = f["bottom"]
            for y in range(h):
                for x in range(w):
                    geo.img.putpixel((fx + x, fy + y), DRAKE_BELLY[2 if y % 2 else 3])
        return fn

    def head_paint(geo, f):
        scale(geo, f)
        for side in ("east", "west"):
            fx, fy, w, h = f[side]
            ex = 0 if side == "east" else w - 2
            rect(geo, f, side, ex, 2, 2, 1, "ffd23a"); put(geo, f, side, ex + (0 if side == "east" else 1), 2, "fff6b0")
        fx, fy, w, h = f["north"]
        rect(geo, f, "north", 0, 1, 1, 1, "ffd23a"); rect(geo, f, "north", w - 1, 1, 1, 1, "ffd23a")
        rect(geo, f, "north", 0, 0, w, 1, DRAKE[1])                      # brow ridge

    def snout_paint(geo, f):
        scale(geo, f)
        fx, fy, w, h = f["north"]
        put(geo, f, "north", 1, 0, "1a0604"); put(geo, f, "north", w - 2, 0, "1a0604")
        for side in ("north", "east", "west"):
            fx, fy, w, h = f[side]
            for x in range(0, w, 2):
                put(geo, f, side, x, h - 1, IVORY[4])                   # upper teeth
        fx, fy, w, h = f["bottom"]
        rect(geo, f, "bottom", 0, 0, w, h, "5a1410")

    def jaw_paint(geo, f):
        plated(scale_d)(geo, f)
        for side in ("north", "east", "west"):
            fx, fy, w, h = f[side]
            for x in range(1, w, 2):
                put(geo, f, side, x, 0, IVORY[4])
        fx, fy, w, h = f["top"]
        rect(geo, f, "top", 0, 0, w, h, "6a1a14"); rect(geo, f, "top", 1, 1, max(1, w - 2), max(1, h - 2), "ff8a2a")   # fire glow

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 14, 0), root)
    g.cube(body, (-5, 9, -8), (10, 9, 16), plated(scale))
    g.cube(body, (-5.5, 9.5, -12), (11, 8, 5), plated(scale))                                # chest
    lava = ("ff5a10", "ff9a20", "ffd040")
    g.cube(body, (-4.5, 8.92, -11.5), (9, 0, 18), g.glowing(cracks_plane(lava, 7, every=3)))       # molten belly seams
    g.plane(body, (-4.5, 10.5, -12.08), 9, 6, g.glowing(cracks_plane(lava, 8, every=3)))          # ember heart showing
    for i, z in enumerate(range(-11, 8, 3)):
        if mount and -8 <= z <= 4:
            continue                                                                               # saddle sits here
        g.cube(body, (-0.5, 17.5, z), (1, 3 + (i % 2), 2), horn, rot=(-30, 0, 0), pivot=(0, 17.5, z + 1))   # back spikes
    neck = g.bone("neck", (0, 15, -12), body, rotation=(-22, 0, 0))
    g.cube(neck, (-3, 12, -19), (6, 6, 8), plated(scale))
    for z in (-14, -17):
        g.cube(neck, (-0.5, 18, z), (1, 2, 2), horn, rot=(-30, 0, 0), pivot=(0, 18, z + 1))
    neck2 = g.bone("neck2", (0, 15, -19), neck, rotation=(-14, 0, 0))
    g.cube(neck2, (-2.5, 12.5, -25), (5, 5, 7), plated(scale_d))
    head = g.bone("head", (0, 15, -25), neck2, rotation=(36, 0, 0))
    g.cube(head, (-3.5, 12, -31), (7, 6, 7), head_paint)
    g.cube(head, (-2.5, 13, -37), (5, 4, 6), snout_paint)
    for sx in (-1, 1):
        # great swept-back horns in two segments, curling up at the tips
        g.cube(head, (2.2 * sx - 1, 16.5, -27), (2, 2, 9), horn, rot=(24, 0, 14 * sx), pivot=(2.2 * sx, 17.5, -27))
        g.cube(head, (2.2 * sx - 0.5, 16.8, -19.5), (1, 1, 6), horn, rot=(-10, 0, 20 * sx), pivot=(2.2 * sx, 17.5, -27))
        g.cube(head, (3.5 * sx - 0.5, 14, -28), (1, 1, 5), horn, rot=(10, 0, 0), pivot=(3.5 * sx, 14, -28))     # cheek spike
        g.cube(head, (3.6 * sx - 0.5, 12.5, -29), (1, 1, 4), horn, rot=(-5, 0, 0), pivot=(3.6 * sx, 12.5, -29))  # jaw frill
        g.cube(head, (3.55 * sx, 15, -30.5), (0, 1, 2), g.glowing(glow_solid("ff9a10", "fff0a0")))    # burning eyes
    g.plane(head, (-2.5, 16, -31.08), 1, 1, g.glowing(glow_solid("ffb020")))
    g.plane(head, (1.5, 16, -31.08), 1, 1, g.glowing(glow_solid("ffb020")))
    jaw = g.bone("jaw", (0, 13, -30), head, rotation=(8, 0, 0))
    g.cube(jaw, (-2.5, 11, -37), (5, 2, 7), jaw_paint)
    g.cube(jaw, (-1.5, 13.02, -36), (3, 0, 5), g.glowing(glow_solid("ff6a10", "ffd040", "ff6a10")))  # fire in the throat
    g.cube(head, (-1.5, 12.98, -36), (3, 0, 5), g.glowing(glow_solid("ff6a10", "ffd040", "ff6a10")))

    prev, z, w = body, 8, 7
    for i in range(5):
        tb = g.bone(f"tail{i}", (0, 14, z), prev, rotation=(4, 0, 0))
        g.cube(tb, (-w / 2, 14 - w / 2 + 0.5, z), (w, w - 1, 7), plated(scale if i % 2 == 0 else scale_d))
        g.cube(tb, (-0.5, 14 + w / 2 - 0.5, z + 2), (1, 2, 2), horn, rot=(-30, 0, 0), pivot=(0, 14 + w / 2 - 0.5, z + 3))
        prev, z, w = tb, z + 7, max(2, w - 1)
    for side, sx in (("right", -1), ("left", 1)):
        xo = lambda a, wd: (a if sx > 0 else -a - wd)  # noqa: E731
        stand = mount is not None                                                            # mounts stand on their legs
        fl = g.bone(f"{side}_arm", (4.5 * sx, 11, -9), body, rotation=(0 if stand else 40, 0, 0))
        g.cube(fl, (xo(3, 3), 5, -10.5), (3, 6, 3), scale_d)
        g.cube(fl, (xo(3.5, 2), 1, -10), (2, 4, 2), scale, rot=(-10 if stand else -50, 0, 0), pivot=(4.5 * sx, 5, -9))
        if stand:
            for dx in (0, 1):
                g.cube(fl, (xo(3.5 + dx, 1), 0, -11.5), (1, 1, 2), horn)                       # front claws
        rl = g.bone(f"{side}_leg", (4.5 * sx, 11, 5), body, rotation=(0 if stand else 50, 0, 0))
        g.cube(rl, (xo(2.5, 4), 4, 3), (4, 7, 5), scale)
        g.cube(rl, (xo(3, 3), 0, 4), (3, 4, 3), scale_d, rot=(0 if stand else -40, 0, 0), pivot=(4.5 * sx, 4, 5))
        for dx in (0, 1, 2):
            g.cube(rl, (xo(3 + dx, 1), 0 if stand else -1, 2), (1, 1, 2), horn)                 # talons

        wing = g.bone(f"{side}_wing", (5 * sx, 17, -6), body)
        g.cube(wing, (xo(5, 14), 16, -7), (14, 2, 2), scale_d)                                   # arm
        g.cube(wing, (xo(5, 14), 17, -6), (14, 0, 15), wing_membrane(DRAKE_WING, 2, 4))
        tip = g.bone(f"{side}_wingtip", (19 * sx, 17, -6), wing)
        g.cube(tip, (xo(19, 1), 16, -8), (1, 3, 2), horn, rot=(-30, 0, 0), pivot=(19 * sx, 17, -6))   # thumb claw
        g.cube(tip, (xo(19, 17), 16.5, -6.5), (17, 1, 1), scale_d)
        g.cube(tip, (xo(19, 17), 17, -6), (17, 0, 18), wing_membrane(DRAKE_WING, 3, 4))

    F = 1.2
    flap = {"right_wing": {"rotation": osc(F, (0, 0, 40), (0, 0, 5))}, "left_wing": {"rotation": osc(F, (0, 0, -40), (0, 0, -5))},
            "right_wingtip": {"rotation": osc(F, (0, 0, 30), phase=-0.9)}, "left_wingtip": {"rotation": osc(F, (0, 0, -30), phase=-0.9)},
            "body": {"position": osc(F, (0, -1.2, 0), phase=0.6)}, "neck": {"rotation": osc(F, (3, 0, 0), phase=1.0)},
            "jaw": {"rotation": osc(F * 2, (4, 0, 0))}}
    for i in range(5):
        flap[f"tail{i}"] = {"rotation": osc(F * 2, (3, 6, 0), phase=i * 0.5)}
    G = 1.8
    glide = {"right_wing": {"rotation": osc(G, (0, 0, 18), (0, 0, -6))}, "left_wing": {"rotation": osc(G, (0, 0, -18), (0, 0, 6))},
             "right_wingtip": {"rotation": osc(G, (0, 0, 12), phase=-0.9)}, "left_wingtip": {"rotation": osc(G, (0, 0, -12), phase=-0.9)},
             "body": {"rotation": osc(G, (0, 0, 4))}}
    for i in range(5):
        glide[f"tail{i}"] = {"rotation": osc(G, (2, 8, 0), phase=i * 0.5)}
    attack = {  # rear the head back, then lunge the neck forward with the jaw open (fire breath / bite)
        "neck": {"rotation": keys((0, [0, 0, 0]), (0.25, [-25, 0, 0]), (0.5, [20, 0, 0]), (0.9, [0, 0, 0]))},
        "neck2": {"rotation": keys((0, [0, 0, 0]), (0.25, [-15, 0, 0]), (0.5, [15, 0, 0]), (0.9, [0, 0, 0]))},
        "head": {"rotation": keys((0, [0, 0, 0]), (0.25, [-10, 0, 0]), (0.5, [-20, 0, 0]), (0.9, [0, 0, 0]))},
        "jaw": {"rotation": keys((0, [0, 0, 0]), (0.25, [10, 0, 0]), (0.45, [38, 0, 0]), (0.75, [38, 0, 0]), (0.9, [0, 0, 0]))},
        "right_wing": {"rotation": keys((0, [0, 0, 0]), (0.25, [0, 0, -30]), (0.5, [0, 0, 35]), (0.9, [0, 0, 0]))},
        "left_wing": {"rotation": keys((0, [0, 0, 0]), (0.25, [0, 0, 30]), (0.5, [0, 0, -35]), (0.9, [0, 0, 0]))},
    }
    anims = {"idle": {"loop": True, "animation_length": F, "bones": flap},
             "walk": {"loop": True, "animation_length": G, "bones": glide},
             "attack": {"loop": False, "animation_length": 0.9, "bones": attack}}
    if mount:
        anims = mount(g, body, flap)          # the mount adds its saddle and its own idle/walk/run/fly
    g.write(anims, bounds=(6, 4))
    return g.img


# enemies already redone in the reference style; make_enemies.py runs these after the older generators
REMODELED = ["mossback_troll", "cliff_harpy", "moss_wolf", "hill_troll", "frost_troll", "grimtooth", "crystal_golem",
              "werewolf_beast", "pale_alpha", "spirit_wolf", "thorn_boar",
              "thornling", "marsh_wisp", "mire_grabber", "dune_scorpion", "dune_burrower", "night_bat",
              "hollow_stag", "cinderwing"]


if __name__ == "__main__":
    import sys
    for n in sys.argv[1:] or ["mossback_troll"]:
        globals()["make_" + n]()
        print("wrote", n)
