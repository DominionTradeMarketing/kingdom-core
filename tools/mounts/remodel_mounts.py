"""Mount remodels in the round-3 enemy style (tools/enemies/sculpt.py: hue-shifted ramps, clustered shading, jointed
limbs, rotated cubes, cutout planes). make_mounts.py runs these after its older generators; same file names
(mount_<name>), same bones the Java side needs (none by name) and the animations idle, walk, run (+ fly).

Seat heights must stay what Mounts.java registers (passengerAttachments): the saddle's top is at SEAT[name] px.
  python3 tools/mounts/remodel_mounts.py [names...]
"""
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "enemies"))
import sculpt as S  # noqa: E402
from sculpt import Mat, Ramp, keys, osc, put, rect  # noqa: E402

SEAT = {"dune_strider": 25, "cinder_drake": 27}
# mounts drawn bigger than modelled (GeoMountRenderer withScale); seat px in Mounts.java = saddle top * scale
SCALE = {"cinder_drake": 1.35}

LEATHER = Ramp("2a160a", "422412", "5e361a", "7a4a26", "966236", "b07c48")
BRASS = Ramp("5a4012", "7c5a1a", "a07a26", "c49c38", "e0c050")


def saddle(g, bone, top, z0, length, width, blanket=None, leather=LEATHER, trim=BRASS, seed=5):
    """Blanket, seat, raised pommel and cantle, girth strap and stirrups. Returns the seat top (= top + 2)."""
    seat = Mat(leather, mid=3, seed=seed, scale=1.2)
    dark = Mat(leather, mid=1, seed=seed + 1, scale=1.2)
    if blanket:
        g.cube(bone, (-width / 2 - 1, top, z0 - 1), (width + 2, 1, length + 2), blanket)
        g.cube(bone, (-width / 2 - 1, top - 4, z0), (0, 4, length), blanket)                 # blanket hanging down
        g.cube(bone, (width / 2 + 1, top - 4, z0), (0, 4, length), blanket)
    g.cube(bone, (-width / 2, top + 1, z0), (width, 1, length), seat)
    g.cube(bone, (-width / 2 + 1, top + 2, z0), (width - 2, 2, 2), dark)                     # pommel
    g.cube(bone, (-width / 2 + 1, top + 2, z0 + length - 2), (width - 2, 2, 2), dark)        # cantle
    for sx in (-1, 1):
        x = width / 2 + 0.5 if sx > 0 else -width / 2 - 1.5
        g.cube(bone, (x, top - 7, z0 + length / 2 - 0.5), (1, 8, 1), dark)                   # stirrup leather
        g.cube(bone, (x - 0.5 * sx, top - 8, z0 + length / 2 - 1), (2, 1, 2), Mat(trim, mid=3, seed=seed))   # stirrup
    return top + 2


# ---- Dune Strider ---------------------------------------------------------------------------------------------

SAND_SCALE = Ramp("5a3014", "7e461c", "a46026", "c47e34", "dc9c48", "ecbc66")
SAND_BELLY = Ramp("9a7a4a", "b8965e", "d2b07a", "e6c896", "f4dcb0")
FRILL = Ramp("4a0e0a", "7a1a10", "a83018", "d0502a", "ec7a3a", "f8a858")
DESERT_CLOTH = Ramp("5a1a14", "7e2a1e", "a83c28", "c85a34", "e0d0a8")


def make_dune_strider():
    """Dune Strider: a tall desert runner lizard. Long legs with real knees and clawed feet (back legs bent like a
    bird's), a long scaled body with darker bands and a cream belly, an S-neck, a head with a fanned red-orange frill
    and spines, a crest of spikes down the back and a long whip tail. Striped desert blanket, water skins and a
    bedroll on the saddle. Refs: Alex's Mobs komodo/caiman scales, ARK/Horizon raptor-runner proportions."""
    g = S.Model("mount_dune_strider", 128, 128, 304)
    scale = Mat(SAND_SCALE, mid=3, seed=304, scale=1.1, lo=0.38, hi=0.64)
    scale_d = Mat(SAND_SCALE, mid=2, seed=305, scale=1.1)
    belly = Mat(SAND_BELLY, mid=3, seed=306)
    claw = Mat(Ramp("1a120c", "2a1e16", "3c2e22", "524236"), seed=307)
    spike = Mat(Ramp("3a1a0c", "5a2a14", "7e4020", "a05a30"), mid=2, seed=308)
    frill = S.ragged_plane(Mat(FRILL, mid=3, seed=309, scale=1.4, ao=False), edge="top", var=3, seed=4)

    def banded(mat):
        def fn(geo, f):
            mat(geo, f)
            for face in ("top", "east", "west"):
                fx, fy, w, h = f[face]
                if face == "top":
                    for y in range(1, h, 4):
                        rect(geo, f, face, 0, y, w, 1, SAND_SCALE[1])
                else:
                    for x in range(1, w, 4):
                        rect(geo, f, face, x, 0, 1, max(1, h - 2), SAND_SCALE[1])
            fx, fy, w, h = f["bottom"]
            rect(geo, f, "bottom", 0, 0, w, h, SAND_BELLY[2])
        return fn

    def head_paint(geo, f):
        scale(geo, f)
        for side in ("east", "west"):
            fx, fy, w, h = f[side]
            ex = 1 if side == "east" else w - 3
            rect(geo, f, side, ex, 1, 2, 1, "1a0e06"); put(geo, f, side, ex + (1 if side == "east" else 0), 1, "40d0f0")
        fx, fy, w, h = f["north"]
        rect(geo, f, "north", 0, 0, w, 1, SAND_SCALE[1])

    def snout_paint(geo, f):
        scale(geo, f)
        fx, fy, w, h = f["north"]
        put(geo, f, "north", 1, 0, "1a0e06"); put(geo, f, "north", w - 2, 0, "1a0e06")
        for side in ("east", "west", "north"):
            fx, fy, w, h = f[side]
            rect(geo, f, side, 0, h - 1, w, 1, SAND_SCALE[0])          # mouth line

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 19, 0), root)
    g.cube(body, (-4.5, 15, -10), (9, 8, 19), banded(scale))
    g.cube(body, (-5, 16, -12), (10, 7, 4), banded(scale_d))                                 # shoulders
    g.cube(body, (-3.5, 14, -9), (7, 1, 16), belly)
    for i, z in enumerate(range(-11, 9, 3)):
        if -6 <= z <= 3:
            continue                                                                         # saddle sits here
        g.cube(body, (-0.5, 23, z), (1, 2 + i % 2, 2), spike, rot=(-25, 0, 0), pivot=(0, 23, z + 1))
    top = saddle(g, body, 23, -7, 10, 9, blanket=S.ragged_plane(Mat(DESERT_CLOTH, mid=3, seed=310, ao=False), var=1, seed=2))
    assert top == SEAT["dune_strider"], top
    for sx in (-1, 1):
        g.cube(body, (5 * sx - (0 if sx > 0 else 3), 16, 4), (3, 5, 3), Mat(Ramp("4a3418", "6a4c24", "8a6830", "a88440"), mid=2, seed=311))  # water skin
    g.cube(body, (-4, 24, 3), (8, 3, 3), Mat(Ramp("3a2a1a", "5a4028", "7a5836", "9a7448"), mid=2, seed=312))   # bedroll

    neck = g.bone("neck", (0, 20, -11), body, rotation=(38, 0, 0))
    g.cube(neck, (-2.5, 18, -14), (5, 11, 5), banded(scale))
    for y in (22, 25, 28):
        g.cube(neck, (-0.5, y, -9.5), (1, 2, 2), spike, rot=(30, 0, 0), pivot=(0, y, -9))
    head = g.bone("head", (0, 29, -12), neck, rotation=(-46, 0, 0))
    g.cube(head, (-3, 27, -18), (6, 5, 7), head_paint)
    g.cube(head, (-2, 27, -23), (4, 3, 5), snout_paint)
    jaw = g.bone("jaw", (0, 27, -17), head, rotation=(4, 0, 0))
    g.cube(jaw, (-2, 25.5, -22.5), (4, 2, 6), Mat(SAND_SCALE, mid=2, seed=313))
    for sx in (-1, 1):
        g.cube(head, (3 * sx, 25, -15), (0, 7, 6), frill, rot=(15, -35 * sx, 0), pivot=(3 * sx, 28, -12))   # frill fan
    g.cube(head, (-0.5, 32, -14), (1, 3, 4), spike, rot=(25, 0, 0), pivot=(0, 32, -12))                  # head crest

    for name, sx, z, back in (("front_right", -1, -9, False), ("front_left", 1, -9, False),
                              ("back_right", -1, 6, True), ("back_left", 1, 6, True)):
        x = 3.5 * sx
        leg = g.bone(name, (x, 17, z), root, rotation=(-20 if back else 8, 0, 0))
        if back:
            g.cube(leg, (x - 2, 9, z - 3), (4, 9, 6), banded(scale))                             # big thigh
        else:
            g.cube(leg, (x - 1.5, 10, z - 1.5), (3, 8, 3), scale)
        low = g.bone(name + "_low", (x, 10, z), leg, rotation=(42 if back else -14, 0, 0))
        g.cube(low, (x - 1, 2, z - 1), (2, 9, 2), scale_d)
        foot = g.bone(name + "_foot", (x, 2.5, z), low, rotation=(-22 if back else 6, 0, 0))
        g.cube(foot, (x - 1.5, 0, z - 3), (3, 2, 4), scale_d)
        for dx in (-1.5, 0, 1.5):
            g.cube(foot, (x + dx - 0.5, 0, z - 4.5), (1, 1, 2), claw)

    prev, z, w = body, 9, 6
    for i in range(3):
        t = g.bone("tail" if i == 0 else f"tail{i + 1}", (0, 20, z), prev, rotation=(-12 if i == 0 else 6, 0, 0))
        g.cube(t, (-w / 2, 20 - w / 2 + 0.5 - 1, z), (w, w - 1, 9), banded(scale if i % 2 == 0 else scale_d))
        g.cube(t, (-0.5, 20 + w / 2 - 1.5, z + 3), (1, 2, 2), spike, rot=(-30, 0, 0), pivot=(0, 20 + w / 2 - 1.5, z + 4))
        prev, z, w = t, z + 9, max(2, w - 2)

    def gait(length, amp, knee):
        out = {}
        for name, ph in (("front_right", 0.0), ("back_left", 0.3), ("front_left", math.pi), ("back_right", math.pi + 0.3)):
            back = name.startswith("back")
            out[name] = {"rotation": osc(length, (amp, 0, 0), phase=ph)}
            out[name + "_low"] = {"rotation": osc(length, (knee * (-1 if back else 1), 0, 0), (knee * 0.4, 0, 0), ph - 1.3)}
            out[name + "_foot"] = {"rotation": osc(length, (amp * 0.5, 0, 0), phase=ph - 2.2)}
        return out

    W, R, I = 0.8, 0.45, 3.0
    walk = gait(W, 26, 22)
    walk.update({"body": {"position": osc(W, (0, 0.6, 0), freq=2)}, "neck": {"rotation": osc(W, (4, 0, 0), freq=2)},
                 "tail": {"rotation": osc(W, (0, 10, 0))}, "tail2": {"rotation": osc(W, (0, 12, 0), phase=0.8)},
                 "tail3": {"rotation": osc(W, (0, 14, 0), phase=1.6)}})
    run = gait(R, 44, 34)
    run.update({"body": {"position": osc(R, (0, 1.2, 0), freq=2), "rotation": osc(R, (3, 0, 0), freq=2)},
                "neck": {"rotation": osc(R, (6, 0, 0), (-12, 0, 0), freq=2)},
                "tail": {"rotation": osc(R, (4, 6, 0), (8, 0, 0))}, "tail2": {"rotation": osc(R, (0, 8, 0), phase=0.8)},
                "tail3": {"rotation": osc(R, (0, 10, 0), phase=1.6)}})
    idle = {"body": {"position": osc(I, (0, 0.3, 0))}, "neck": {"rotation": osc(I, (3, 6, 0))},
            "head": {"rotation": osc(I, (4, 10, 0), phase=1.0)}, "jaw": {"rotation": osc(I / 2, (3, 0, 0), (2, 0, 0))},
            "tail": {"rotation": osc(I, (2, 8, 0))}, "tail2": {"rotation": osc(I, (0, 10, 0), phase=0.8)},
            "tail3": {"rotation": osc(I, (0, 12, 0), phase=1.6)}}
    g.write({"idle": {"loop": True, "animation_length": I, "bones": idle},
             "walk": {"loop": True, "animation_length": W, "bones": walk},
             "run": {"loop": True, "animation_length": R, "bones": run}}, bounds=(4, 4))
    return g.img


# ---- Cinder Drake (Cinderwing's reward) ----------------------------------------------------------------------

def make_cinder_drake():
    """Cinder Drake: Cinderwing's own model (red dragon, membrane wings, horned head) standing on its legs, with a
    saddle on the back. Wings fold back along the body on the ground and flap when it flies."""
    import remodel

    def mount(g, body, flap):
        top = saddle(g, body, 18, -8, 10, 9, blanket=S.ragged_plane(Mat(Ramp("1a0a06", "2a120a", "3e1c10", "5a2a18", "c49c38"), mid=2, seed=21, ao=False), var=1, seed=3))
        assert abs(top * SCALE["cinder_drake"] - SEAT["cinder_drake"]) < 0.01, top
        fold = {"right_wing": {"rotation": {"0.0": [0, 70, 25]}}, "left_wing": {"rotation": {"0.0": [0, -70, -25]}},
                "right_wingtip": {"rotation": {"0.0": [0, 0, -150]}}, "left_wingtip": {"rotation": {"0.0": [0, 0, 150]}}}

        def ground(length, amp, bob):
            b = dict(fold)
            for name, ph in (("right_arm", 0.0), ("left_leg", 0.3), ("left_arm", math.pi), ("right_leg", math.pi + 0.3)):
                b[name] = {"rotation": osc(length, (amp, 0, 0), phase=ph)}
            b["body"] = {"position": osc(length, (0, bob, 0), freq=2)}
            b["neck"] = {"rotation": osc(length, (4, 4, 0), freq=2)}
            for i in range(5):
                b[f"tail{i}"] = {"rotation": osc(length, (2, 6 + i, 0), phase=i * 0.5)}
            return b
        idle = dict(fold)
        idle.update({"neck": {"rotation": osc(3.0, (3, 6, 0))}, "head": {"rotation": osc(3.0, (3, 8, 0), phase=1)},
                     "jaw": {"rotation": osc(1.5, (3, 0, 0), (2, 0, 0))}, "body": {"position": osc(3.0, (0, 0.3, 0))}})
        for i in range(5):
            idle[f"tail{i}"] = {"rotation": osc(3.0, (1, 5, 0), phase=i * 0.5)}
        fly = dict(flap)
        fly.update({"right_arm": {"rotation": {"0.0": [40, 0, 0]}}, "left_arm": {"rotation": {"0.0": [40, 0, 0]}},
                    "right_leg": {"rotation": {"0.0": [50, 0, 0]}}, "left_leg": {"rotation": {"0.0": [50, 0, 0]}}})
        return {"idle": {"loop": True, "animation_length": 3.0, "bones": idle},
                "walk": {"loop": True, "animation_length": 0.9, "bones": ground(0.9, 28, 0.5)},
                "run": {"loop": True, "animation_length": 0.5, "bones": ground(0.5, 42, 1.0)},
                "fly": {"loop": True, "animation_length": 1.2, "bones": fly}}
    return remodel.make_cinderwing("mount_cinder_drake", mount=mount)


MAKERS = {"dune_strider": make_dune_strider, "cinder_drake": make_cinder_drake}

if __name__ == "__main__":
    for n in sys.argv[1:] or MAKERS:
        MAKERS[n]()
        print("wrote mount", n)
