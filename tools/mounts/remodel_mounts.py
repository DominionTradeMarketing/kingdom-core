"""Mount remodels in the round-3 enemy style (tools/enemies/sculpt.py: hue-shifted ramps, clustered shading, jointed
limbs, rotated cubes, cutout planes). make_mounts.py runs these after its older generators; same file names
(mount_<name>), same bones the Java side needs (none by name) and the animations idle, walk, run (+ fly).

Seat heights must match Mounts.java's geo(model, w, h, seatPixels, scale): the saddle's top is at SEAT[name] px in
the model, and the game draws the model SCALE[name] times bigger (seat = SEAT x SCALE).
  python3 tools/mounts/remodel_mounts.py [names...]
"""
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "enemies"))
import sculpt as S  # noqa: E402
from sculpt import Mat, Ramp, keys, osc, overlay, put, rect  # noqa: E402

SEAT = {"moss_wolf": 23, "pale_dire_wolf": 23, "thorn_boar": 23, "ridge_ram": 25, "dune_strider": 25, "ghost_stag": 32,
        "cinder_drake": 20, "roost_stone": 24, "roost_sylvan": 24, "roost_dwarven": 24, "roost_dread": 20, "roost_arcane": 20,
        "trail_horse": 25, "swift_courser": 25, "war_charger": 25}
# drawn this much bigger in game (Mounts.renderScale); keep in step with Mounts.java
SCALE = {"moss_wolf": 1.2, "pale_dire_wolf": 1.45, "thorn_boar": 1.2, "ridge_ram": 1.15, "dune_strider": 1.15, "ghost_stag": 1.15,
         "cinder_drake": 1.6, "roost_stone": 1.35, "roost_sylvan": 1.35, "roost_dwarven": 1.35, "roost_dread": 1.6, "roost_arcane": 1.6,
         "trail_horse": 1.0, "swift_courser": 1.0, "war_charger": 1.1}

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
    g = S.Model("mount_dune_strider", 256, 128, 304)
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
    assert top == SEAT_BASE["dune_strider"], top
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

DRAGONS = {
    # Cinder Drake (Cinderwing's reward): Cinderwing's own red scales and orange wings
    "cinder_drake": dict(blanket=Ramp("1a0a06", "2a120a", "3e1c10", "5a2a18", "c49c38")),
    # Crimson Drake (dread Roost): black scales, blood-red wings, bone horns and spikes
    "roost_dread": dict(
        scale=Ramp("0a0808", "141012", "201a1e", "2e262c", "40343c", "54464e"),
        belly=Ramp("3a0a0a", "5a1010", "7e1a16", "a0281e", "c03c2a"),
        wing=Ramp("2a0404", "4a0808", "70100c", "981e14", "c03a22"),
        horn=Ramp("6e6250", "9a8c70", "c8bb98", "e8dfc4", "fbf6e6"),
        blanket=Ramp("0a0a0c", "16161a", "26262c", "3a3a42", "8e2020")),
    # Crystal Dragon (arcane Roost): violet scales, glowing blue-violet wings, crystal spikes
    "roost_arcane": dict(
        scale=Ramp("1e1036", "2e1a52", "442a74", "5e3e96", "7c58b6", "9c78d0"),
        belly=Ramp("3a2a6a", "50408c", "6a5aae", "8a7cd0", "b0a4ec"),
        wing=Ramp("2a3a8a", "3a5ab0", "5a86d8", "86b4f2", "c0e0ff"),
        horn=Ramp("3a2068", "6440a8", "9470d8", "bca0f4", "e0d0ff", "ffffff"),
        blanket=Ramp("10102a", "1a1a44", "28286a", "3a3a8e", "c4a04a"), crystals=True),
}


def make_cinder_drake():
    return make_dragon("cinder_drake")


def make_dragon(key):
    """A riding dragon on Cinderwing's model (remodel.make_cinderwing: membrane wings on arm and finger bones, horned
    head, long neck and spiked tail) standing on its legs with a saddle on the back. Wings fold along the body on
    the ground and flap when it flies. Other palettes swap Cinderwing's ramps for the Roost dragons; the Crystal
    Dragon also grows crystal clusters along its back. Refs: Ice and Fire dragons, Dragon Mounts: Legacy."""
    import remodel
    d = DRAGONS[key]
    saved = (remodel.DRAKE, remodel.DRAKE_BELLY, remodel.DRAKE_WING, remodel.HORN)
    remodel.DRAKE = d.get("scale", remodel.DRAKE)
    remodel.DRAKE_BELLY = d.get("belly", remodel.DRAKE_BELLY)
    remodel.DRAKE_WING = d.get("wing", remodel.DRAKE_WING)
    remodel.HORN = d.get("horn", remodel.HORN)

    def mount(g, body, flap):
        top = saddle(g, body, 18, -8, 10, 9, blanket=S.ragged_plane(Mat(d["blanket"], mid=2, seed=21, ao=False), var=1, seed=3))
        assert top == SEAT_BASE[key], top
        if d.get("crystals"):
            cr = Ramp("3a2068", "6440a8", "9470d8", "bca0f4", "e0d0ff", "ffffff")
            for i, (x, z, h, rx, rz) in enumerate(((-2, -11, 5, -20, 15), (1.5, -11.5, 4, -25, -20), (0, 6, 6, 25, 0),
                                                   (-2.5, 7, 4, 30, 25), (2.5, 7.5, 4, 30, -25))):
                g.cube(body, (x - 1, 17, z - 1), (2, h, 2), Mat(cr, mid=3, seed=30 + i, scale=1.0), rot=(rx, 0, rz), pivot=(x, 17, z))
        fold = {"right_wing": {"rotation": {"0.0": [0, 90, 70]}, "scale": {"0.0": [0.9, 1, 0.5]}},
                "left_wing": {"rotation": {"0.0": [0, -90, -70]}, "scale": {"0.0": [0.9, 1, 0.5]}},
                # (the folded hand is lifted 1 px off the arm: folded flat, the two membranes lay in the very same plane
                # and flickered through each other)
                "right_wingtip": {"rotation": {"0.0": [0, -165, 0]}, "position": {"0.0": [0, 1, 0]}},
                "left_wingtip": {"rotation": {"0.0": [0, 165, 0]}, "position": {"0.0": [0, 1, 0]}}}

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
    try:
        return remodel.make_cinderwing("mount_" + key, mount=mount)
    finally:
        remodel.DRAKE, remodel.DRAKE_BELLY, remodel.DRAKE_WING, remodel.HORN = saved



# ---- shared quadruped animation --------------------------------------------------------------------------------

LEGS = ("front_right", "front_left", "back_right", "back_left")


def quad_anims(W=0.8, R=0.45, I=3.0, walk_amp=28, run_amp=46, knee=24, lows=True, extra=None):
    """idle / walk / run for a four-legged mount with bones body, head (neck optional), tail(+tail2), the four legs
    and <leg>_low. Walk is a 4-beat walk; run is a gallop (fronts together, backs together, body rocking)."""
    def legs(length, amp, kn, phases):
        out = {}
        for name, ph in phases.items():
            back = name.startswith("back")
            out[name] = {"rotation": osc(length, (amp * (0.8 if back else 1), 0, 0), phase=ph)}
            if lows:
                out[name + "_low"] = {"rotation": osc(length, (kn * (-1 if back else 1), 0, 0), (kn * 0.45 * (-1 if back else 1), 0, 0), ph - 1.4)}
        return out
    walk = legs(W, walk_amp, knee, {"front_right": 0.0, "back_left": 0.35, "front_left": math.pi, "back_right": math.pi + 0.35})
    walk.update({"body": {"position": osc(W, (0, 0.5, 0), freq=2), "rotation": osc(W, (0, 0, 1.5))},
                 "head": {"rotation": osc(W, (3, 0, 0), freq=2, phase=0.6)},
                 "tail": {"rotation": osc(W, (3, 10, 0))}, "tail2": {"rotation": osc(W, (0, 12, 0), phase=0.8)}})
    run = legs(R, run_amp, knee * 1.4, {"front_right": 0.0, "front_left": 0.45, "back_right": math.pi, "back_left": math.pi + 0.45})
    run.update({"body": {"position": osc(R, (0, 1.3, 0), phase=0.4), "rotation": osc(R, (5, 0, 0), phase=-0.6)},
                "head": {"rotation": osc(R, (-6, 0, 0), (6, 0, 0), phase=-0.2)},
                "tail": {"rotation": osc(R, (8, 4, 0), (-12, 0, 0))}, "tail2": {"rotation": osc(R, (6, 0, 0), phase=0.8)}})
    idle = {"body": {"position": osc(I, (0, 0.35, 0))}, "head": {"rotation": osc(I, (3, 12, 0), phase=1.0)},
            "tail": {"rotation": osc(I, (2, 9, 0))}, "tail2": {"rotation": osc(I, (0, 10, 0), phase=0.8)},
            "jaw": {"rotation": osc(I / 2, (3, 0, 0), (3, 0, 0))}}
    anims = {"idle": idle, "walk": walk, "run": run}
    for k, v in (extra or {}).items():
        anims[k].update(v)
    lengths = {"idle": I, "walk": W, "run": R}
    return {k: {"loop": True, "animation_length": lengths[k], "bones": b} for k, b in anims.items()}


def xo(sx, a, w):
    """x origin of a w-wide cube whose inner edge is a px from the centre line on side sx (+1 left, -1 right)."""
    return a if sx > 0 else -a - w


IVORY = Ramp("6e6250", "9a8c70", "c8bb98", "e8dfc4", "fbf6e6")
IRON = Ramp("16161a", "26262c", "3a3a42", "54545e", "767682", "9a9aa8")
MOSS = Ramp("1f3a1c", "2f5424", "45742c", "5f9433", "82b240", "a6cc5c")


def eyes(geo, f, side_faces, col, core, y=2, w2=2):
    for side in side_faces:
        fx, fy, w, h = f[side]
        if side == "north":
            rect(geo, f, side, 0, y, w2, 1, col); rect(geo, f, side, w - w2, y, w2, 1, col)
            put(geo, f, side, w2 - 1, y, core); put(geo, f, side, w - w2, y, core)
        else:
            ex = 0 if side == "east" else w - w2
            rect(geo, f, side, ex, y, w2, 1, col); put(geo, f, side, ex + (0 if side == "east" else w2 - 1), y, core)


# ---- Dire wolves: Moss Wolf (Stable) and Pale Dire Wolf (Pale Alpha's reward) ----------------------------------

WOLF_FUR = Ramp("1e2420", "2e3630", "46504a", "606c62", "7c887c", "9aa496")
PALE_FUR = Ramp("5a6270", "7e8694", "a4aab4", "c6cad2", "e2e4e8", "f8f9fa")
MOSS_BLANKET = Ramp("1c2a14", "2c4020", "3e582c", "56743a", "c4a04a")
BLOOD_CLOTH = Ramp("2a0606", "480c0c", "6a1414", "8e2020", "d4c8b0")


def make_dire_wolf(name, fur, eye, eye_core, seed, pale=False):
    """A dire wolf big enough to ride: huge shaggy shoulders and ruff, the back sloping to lean hips, a long
    snarling muzzle, legs with elbows and hocks, a bushy tail. Moss Wolf: moss and white flowers on the
    shoulders and rump, a green blanket. Pale Dire Wolf: snow-white with dark scars and stripes, red eyes, bone
    pauldrons with spikes, a spiked iron collar and a blood-red war blanket with a skull. Refs: Mythic Mounts
    wolves, Alex's Mobs froststalker, Born in Chaos dire hounds."""
    g = S.Model(name, 256, 128, seed)
    pelt = Mat(fur, seed=seed, scale=1.3, streak=True, lo=0.3, hi=0.72)
    pelt_d = Mat(fur, mid=1, seed=seed + 1, scale=1.3, streak=True)
    shag = S.ragged_plane(Mat(fur, mid=2, seed=seed + 3, scale=1.2, streak=True, ao=False), var=3, seed=seed)
    shag_top = S.ragged_plane(Mat(fur, mid=3, seed=seed + 4, scale=1.2, streak=True, ao=False), edge="top", var=3, seed=seed + 2)
    mossm = Mat(MOSS, seed=seed + 2, scale=1.8)
    bone = Mat(IVORY, mid=3, seed=seed, scale=1.0)
    iron = Mat(IRON, mid=3, seed=seed + 5, scale=1.2)

    def striped(mat):
        def fn(geo, f):
            mat(geo, f)
            if not pale:
                return
            for face in ("east", "west", "top"):
                fx, fy, w, h = f[face]
                for x in range(1, w, 5):
                    for y in range(0, max(1, h - 2)):
                        if (x + y) % 5 < 2:
                            put(geo, f, face, x + (y // 3), y, fur[1])
        return fn

    body_paint = overlay(striped(pelt), S.drip(mossm, band=2, var=3, shadow=fur[1], seed=seed)) if not pale else striped(pelt)

    def head_paint(geo, f):
        striped(pelt)(geo, f)
        fx, fy, w, h = f["north"]
        rect(geo, f, "north", 0, 0, w, 2, fur[1])                                  # heavy brow
        eyes(geo, f, ("north", "east", "west"), eye, eye_core, y=2)
        rect(geo, f, "north", 0, 3, w, 1, fur[2])
        if pale:
            for y in range(0, h):                                                  # scar across the left eye
                put(geo, f, "north", w - 2 + (y % 2) - 1, y, "5a1a1a")

    def snout_paint(geo, f):
        pelt(geo, f)
        rect(geo, f, "top", 1, 0, f["top"][2] - 2, 2, "101010")                     # nose
        for side in ("north", "east", "west"):
            sx_, sy_, sw, sh = f[side]
            for x in range(sw):
                put(geo, f, side, x, sh - 1, IVORY[3] if x % 2 == 0 else "3a1414")    # upper fangs
            rect(geo, f, side, 0, 0, sw, 1, fur[1])                                 # snarl wrinkles

    def jaw_paint(geo, f):
        pelt_d(geo, f)
        for side in ("north", "east", "west"):
            sx_, sy_, sw, sh = f[side]
            for x in range(sw):
                put(geo, f, side, x, 0, IVORY[4] if x % 2 == 1 else "3a1414")
        rect(geo, f, "top", 0, 0, f["top"][2], f["top"][3], "5a1c1e")

    def paw_paint(geo, f):
        pelt_d(geo, f)
        fx, fy, w, h = f["north"]
        for x in range(0, w, 2):
            put(geo, f, "north", x, h - 1, "e8e0d0" if pale else "141414")         # claws

    def flower(geo, f):
        for face, (fx, fy, w, h) in f.items():
            for y in range(h):
                for x in range(w):
                    geo.img.putpixel((fx + x, fy + y), S.rgba("f4f0e6"))
        if f["top"][2] >= 2:
            put(geo, f, "top", f["top"][2] // 2, f["top"][3] // 2, "f0c830")

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 15, 0), root)
    g.cube(body, (-6.5, 10, -13), (13, 12, 12), body_paint)                               # massive shoulders
    g.cube(body, (-5, 11, -2), (10, 9, 13), body_paint, rot=(-4, 0, 0), pivot=(0, 20, -2))  # lean hips
    g.cube(body, (-4, 9, -10), (8, 2, 14), pelt_d)                                         # belly
    g.plane(body, (-6, 4, -13.2), 12, 8, shag)                                             # throat ruff
    for sx in (-1, 1):
        g.cube(body, (6.4 * sx, 8, -12.5), (0, 12, 10), shag, rot=(0, 0, 8 * sx), pivot=(6.4 * sx, 20, -8))  # side ruff
    g.plane(body, (-6.8, 17, -13.4), 13.6, 7, shag_top, rot=(-30, 0, 0), pivot=(0, 22, -13.4))           # mane over neck
    top = saddle(g, body, 21, -8, 11, 11,
                 blanket=S.ragged_plane(Mat(BLOOD_CLOTH if pale else MOSS_BLANKET, mid=2, seed=seed + 6, ao=False), var=1, seed=4))
    assert top == SEAT_BASE[name.replace("mount_", "")], (name, top)
    if pale:
        for sx in (-1, 1):                                                                 # bone pauldrons + spikes
            pb = g.bone(f"pauldron_{'l' if sx > 0 else 'r'}", (6 * sx, 20, -9), body, rotation=(0, 0, -18 * sx))
            g.cube(pb, (xo(sx, 4.5, 4), 17, -12), (4, 4, 7), bone)
            for k, z in enumerate((-11, -8.5)):
                g.cube(pb, (xo(sx, 6, 1), 21, z), (1, 4 + k, 1), bone, rot=(-15, 0, -25 * sx), pivot=(7 * sx, 21, z))
        g.cube(body, (-5.5, 12, -14), (11, 2, 1), iron, inflate=0.3)                        # collar
        for x in (-4, -1, 2):
            g.cube(body, (x, 12.5, -15.5), (1, 1, 2), Mat(IRON, mid=4, seed=3))             # collar spikes
        g.cube(body, (-1.5, 6.5, -14.2), (3, 3, 1), bone)                                   # skull badge on the chest
    else:
        for (x, y, z, t) in ((-3.5, 22, -11, 0), (3.5, 22, -12, 30), (-3, 20, 5, 15), (2.5, 19.8, 8, 40), (0, 19.5, 9.5, 60)):
            g.tuft(body, (x, y, z), 4, 4, S.blades(MOSS, seed=seed, density=0.4), turn=t)
        for (x, y, z) in ((-5, 22, -5), (4.5, 22, -10), (-2, 19.8, 7), (3, 19.6, 5)):
            g.cube(body, (x - 1, y - 0.4, z - 1), (2, 1, 2), flower)

    head = g.bone("head", (0, 19, -12), body)
    g.cube(head, (-4, 15, -20), (8, 7, 8), head_paint)
    g.cube(head, (-2.5, 15.5, -26.5), (5, 4, 7), snout_paint)
    for sx in (-1, 1):
        g.cube(head, (xo(sx, 1.5, 2), 21.5, -16), (2, 5, 2), pelt_d, rot=(-12, 0, -16 * sx), pivot=(2.5 * sx, 21.5, -15))   # ears
        g.cube(head, (xo(sx, 3.5, 1), 14, -18), (1, 6, 5), shag, rot=(0, -12 * sx, -14 * sx), pivot=(4 * sx, 20, -16))   # cheek fur
        if pale:
            g.cube(head, (xo(sx, 2, 1), 21, -19), (1, 1, 6), bone, rot=(30, 0, 8 * sx), pivot=(2.5 * sx, 21.5, -19))      # bone brow horns
    jaw = g.bone("jaw", (0, 15.5, -19), head, rotation=(6, 0, 0))
    g.cube(jaw, (-2.2, 13.5, -26), (4.4, 2, 7), jaw_paint)
    for sx in (-1, 1):
        g.cube(head, (sx * 1.6 - 0.5, 13.5, -26), (1, 2, 1), Mat(IVORY, mid=4, seed=1))     # lower fangs poke up

    for name_, sx, front in (("front_right", -1, True), ("front_left", 1, True), ("back_right", -1, False), ("back_left", 1, False)):
        if front:
            leg = g.bone(name_, (4 * sx, 15, -8), root)
            g.cube(leg, (xo(sx, 2, 4.5), 7, -10.5), (4.5, 9, 5), pelt)                       # thick upper foreleg
            low = g.bone(name_ + "_low", (4.2 * sx, 7.5, -8), leg)
            g.cube(low, (xo(sx, 2.4, 3.5), 1.5, -9.8), (3.5, 6.5, 3.5), pelt_d)
            g.cube(low, (xo(sx, 2.2, 4), 0, -11), (4, 2, 4.5), paw_paint)
        else:
            leg = g.bone(name_, (3.6 * sx, 17, 6), root)
            g.cube(leg, (xo(sx, 1.4, 4.5), 9, 3), (4.5, 9, 7), pelt, rot=(16, 0, 0), pivot=(3.6 * sx, 17, 6))   # haunch
            low = g.bone(name_ + "_low", (3.6 * sx, 9.5, 9), leg)
            g.cube(low, (xo(sx, 2, 3), 1.5, 8), (3, 8, 3), pelt_d, rot=(-24, 0, 0), pivot=(3.6 * sx, 9.5, 9))   # hock
            g.cube(low, (xo(sx, 1.9, 3.5), 0, 4.5), (3.5, 2, 4), paw_paint)
    tail = g.bone("tail", (0, 19, 11), body, rotation=(40, 0, 0))
    g.cube(tail, (-2, 9.5, 10), (4, 10, 4), overlay(pelt, S.drip(mossm, band=1, var=2, seed=seed + 5)) if not pale else pelt)
    tail2 = g.bone("tail2", (0, 9.5, 12), tail)
    g.plane(tail2, (-3, 2.5, 12), 6, 8, shag)
    g.plane(tail2, (-3, 2.5, 12), 6, 8, shag, rot=(0, 90, 0), pivot=(0, 2.5, 12))

    anims = quad_anims(W=0.8, R=0.42, I=2.8, walk_amp=30, run_amp=48, knee=22,
                       extra={"idle": {"head": {"rotation": osc(2.8, (4, 12, 0), (2, 0, 0), 1.0)}}})
    g.write(anims, bounds=(4, 4))
    return g.img


def make_moss_wolf():
    return make_dire_wolf("mount_moss_wolf", WOLF_FUR, "5cff5c", "d8ffd0", 401)


def make_pale_dire_wolf():
    return make_dire_wolf("mount_pale_dire_wolf", PALE_FUR, "ff3a2a", "ffd0c0", 402, pale=True)



# ---- Thorn Boar: armoured war boar ----------------------------------------------------------------------------

BOAR_HIDE = Ramp("1e120a", "331f12", "4e321c", "6a4626", "885c32", "a47442")
BARK = Ramp("2a1a10", "44301c", "604428", "7e5c36", "9c7646")
THORN_LEAF = Ramp("1a2a10", "2a4018", "3e5a22", "567a2e", "74983c")


def make_thorn_boar():
    """Thorn Boar: a huge humped war boar. Head held low under an iron face plate, four tusks curling up past the
    snout, a bristle crest from the brow over the hump, thorny branches with leaves growing out of its rump behind
    the saddle, thick short legs and cloven hooves. Refs: Mythic Mounts' war boar, Alex's Mobs bison hump,
    Warcraft orc war boars."""
    g = S.Model("mount_thorn_boar", 256, 128, 410)
    hide = Mat(BOAR_HIDE, seed=410, scale=1.3, streak=True, lo=0.3, hi=0.72)
    hide_d = Mat(BOAR_HIDE, mid=1, seed=411, scale=1.3, streak=True)
    bristle = S.ragged_plane(Mat(BOAR_HIDE, mid=1, seed=412, scale=1.1, streak=True, ao=False), edge="top", var=4, seed=3)
    bark = Mat(BARK, seed=413, scale=1.2, streak=True)
    tusk = Mat(IVORY, mid=3, seed=414, scale=1.0)
    iron = Mat(IRON, mid=3, seed=415, scale=1.4)
    hoof = Mat(Ramp("100a08", "1e1612", "2e241e", "423630"), mid=2, seed=416, scale=1.0)
    leaf = S.ragged_plane(Mat(THORN_LEAF, mid=3, seed=417, scale=1.2, ao=False), edge="top", var=2, holes=0.15, seed=7)

    def head_paint(geo, f):
        hide(geo, f)
        eyes(geo, f, ("east", "west"), "ffb020", "fff0a0", y=3)

    def snout_paint(geo, f):
        Mat(Ramp("2a1a16", "3e2822", "543830", "6c4a40"), mid=2, seed=72, scale=1.5)(geo, f)
        fx, fy, w, h = f["north"]
        rect(geo, f, "north", 1, 1, 1, 2, "120806"); rect(geo, f, "north", w - 2, 1, 1, 2, "120806")   # nostrils

    def plate_paint(geo, f):
        iron(geo, f)
        for face in ("north", "top"):
            fx, fy, w, h = f[face]
            rect(geo, f, face, 0, 0, w, 1, IRON[5])
            for x in (0, w - 1):
                put(geo, f, face, x, h // 2, "c49c38")                               # rivets

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 14, 0), root)
    g.cube(body, (-7, 9, -11), (14, 12, 21), hide)                                         # barrel
    g.cube(body, (-6, 20, -13), (12, 3, 8), hide)                                          # shoulder hump
    g.cube(body, (-5.5, 8, -9), (11, 2, 16), hide_d)                                        # belly
    g.cube(body, (0, 22, -15), (0, 6, 10), bristle, rot=(10, 0, 0), pivot=(0, 22, -10))     # bristle crest on the hump
    top = saddle(g, body, 21, -5, 10, 12, blanket=S.ragged_plane(Mat(Ramp("2a1a0a", "4a2e12", "6a4418", "8a5c22", "c49c38"), mid=2, seed=418, ao=False), var=1, seed=5))
    assert top == SEAT_BASE["thorn_boar"], top
    for i, (x, z, h, rx, rz) in enumerate(((-4, 6, 10, 20, 25), (3.5, 6.5, 11, 18, -28), (0, 8.5, 9, 35, 5),
                                           (-5, 2, 7, 5, 40), (5, 2.5, 7, 8, -40))):
        tb = g.bone(f"thorn{i}", (x, 20, z), body, rotation=(rx, 0, rz))
        g.cube(tb, (x - 1, 19, z - 1), (2, 3, 2), bark)
        g.cube(tb, (x - 0.5, 22, z - 0.5), (1, h - 2, 1), bark)
        g.cube(tb, (x, 20 + h * 0.5, z - 0.5), (3, 1, 1), bark, rot=(0, 0, 40), pivot=(x, 20 + h * 0.5, z))
        g.cube(tb, (x - 3, 20 + h * 0.75, z - 0.5), (3, 1, 1), bark, rot=(0, 0, -40), pivot=(x, 20 + h * 0.75, z))
        g.plane(tb, (x - 2, 20 + h - 3, z), 4, 4, leaf, rot=(0, 45 * (i % 2 * 2 - 1), 0), pivot=(x, 20 + h - 3, z))

    head = g.bone("head", (0, 16, -13), body, rotation=(14, 0, 0))
    g.cube(head, (-5, 9, -21), (10, 9, 9), head_paint)
    g.cube(head, (-3.5, 9, -27), (7, 5, 6), snout_paint)
    g.cube(head, (-5.5, 13, -22), (11, 6, 6), plate_paint, inflate=0.2)                     # iron face plate
    g.cube(head, (-0.5, 18.5, -22), (1, 3, 5), Mat(IRON, mid=4, seed=2), rot=(-25, 0, 0), pivot=(0, 18.5, -20))  # plate crest
    g.cube(head, (0, 17, -14), (0, 5, 6), bristle)                                          # bristles behind the ears
    jaw = g.bone("jaw", (0, 10, -19), head, rotation=(4, 0, 0))
    g.cube(jaw, (-3, 7.5, -24), (6, 2, 6), hide_d)
    for sx in (-1, 1):
        g.cube(head, (xo(sx, 4.5, 2), 16, -16), (2, 4, 1), hide_d, rot=(-15, 0, -40 * sx), pivot=(5 * sx, 16, -15.5))   # ears
        # big tusk: three ivory pieces arcing out of the jaw corner, up past the snout and back towards the eye
        x = 4.2 * sx
        for (y0, z0, sz, h, rx) in ((8, -26, 2.5, 4, 25), (11.2, -27.6, 2, 4, 0), (14.6, -27.4, 1.5, 3, -35), (16.8, -25.6, 1, 2, -70)):
            g.cube(head, (x - sz / 2, y0, z0 - sz / 2), (sz, h, sz), tusk, rot=(rx, 0, -18 * sx), pivot=(x, y0, z0))
        g.cube(jaw, (3 * sx - 0.5, 9, -23.5), (1, 3, 1), tusk, rot=(10, 0, -10 * sx), pivot=(3 * sx, 9, -23))   # small lower tusk

    for name_, sx, z in (("front_right", -1, -7), ("front_left", 1, -7), ("back_right", -1, 6), ("back_left", 1, 6)):
        leg = g.bone(name_, (4.5 * sx, 11, z), root)
        g.cube(leg, (xo(sx, 2.5, 4), 5, z - 2), (4, 7, 4.5), hide)
        low = g.bone(name_ + "_low", (4.5 * sx, 5.5, z), leg)
        g.cube(low, (xo(sx, 2.8, 3.4), 1.5, z - 1.7), (3.4, 4.5, 3.4), hide_d)
        g.cube(low, (xo(sx, 2.6, 3.8), 0, z - 2.2), (3.8, 1.5, 4), hoof)
    tail = g.bone("tail", (0, 20, 10), body, rotation=(25, 0, 0))
    g.cube(tail, (-0.5, 13, 9.5), (1, 7, 1), hide_d)
    tail2 = g.bone("tail2", (0, 13, 10), tail)
    g.plane(tail2, (-1.5, 9, 10), 3, 4, bristle)

    anims = quad_anims(W=0.7, R=0.4, I=2.4, walk_amp=26, run_amp=40, knee=18,
                       extra={"idle": {"head": {"rotation": osc(2.4, (5, 8, 0), (3, 0, 0))}},
                              "run": {"head": {"rotation": osc(0.4, (5, 0, 0), (8, 0, 0))}}})
    g.write(anims, bounds=(4, 4))
    return g.img


# ---- Ridge Ram: shaggy mountain ram -----------------------------------------------------------------------------

WOOL = Ramp("5e5446", "7e735e", "a09478", "beb294", "d8ceb2", "ece4cc")
RAM_FACE = Ramp("1e1814", "2e2620", "42382e", "584c40", "706252")
RAM_HORN = Ramp("3a2e22", "584634", "7a644a", "9c8462", "bca47e", "d8c49c")
CLOTH_BLUE = Ramp("101a2e", "1a2a48", "28406a", "3a5a8e", "c4a04a")


def make_ridge_ram():
    """Ridge Ram: a big mountain ram. Shaggy cream wool hanging in tiers off the flanks and chest, a dark face with
    gold eyes and a beard, two massive ridged horns spiralling back, down and forward around the ears, long legs
    with dark socks and hooves, a blue mountain blanket with a bell. Refs: Mythic Mounts rams, Alex's Mobs bison
    wool fringes, Skyrim/WoW mountain rams."""
    g = S.Model("mount_ridge_ram", 256, 128, 420)
    wool = Mat(WOOL, mid=3, seed=420, scale=1.6, lo=0.35, hi=0.68)
    wool_d = Mat(WOOL, mid=2, seed=421, scale=1.6)
    fringe = S.ragged_plane(Mat(WOOL, mid=2, seed=422, scale=1.3, streak=True, ao=False), var=3, seed=5)
    face = Mat(RAM_FACE, mid=2, seed=423, scale=1.2)
    hoof = Mat(Ramp("100c08", "1c1610", "2c241c", "3e342a"), mid=2, seed=424)

    def horn_paint(geo, f):
        Mat(RAM_HORN, mid=3, seed=425, scale=1.0)(geo, f)
        for face_ in ("north", "south", "east", "west", "top"):
            fx, fy, w, h = f[face_]
            for y in range(0, h, 2):
                rect(geo, f, face_, 0, y, w, 1, RAM_HORN[1])                          # ridges

    def head_paint(geo, f):
        face(geo, f)
        eyes(geo, f, ("east", "west"), "e8b020", "1a1008", y=1, w2=2)

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 18, 0), root)
    g.cube(body, (-6, 13, -11), (12, 10, 21), wool)
    g.cube(body, (-6.5, 14, -12.5), (13, 9, 5), wool_d)                                    # deep chest
    for sx in (-1, 1):
        g.cube(body, (6.1 * sx, 9, -11), (0, 6, 20), fringe, rot=(0, 0, 8 * sx), pivot=(6 * sx, 15, 0))   # wool fringe
    g.plane(body, (-6, 7, -12.6), 12, 7, fringe)                                            # chest fringe
    top = saddle(g, body, 23, -6, 11, 12, blanket=S.ragged_plane(Mat(CLOTH_BLUE, mid=2, seed=426, ao=False), var=1, seed=6))
    assert top == SEAT_BASE["ridge_ram"], top
    g.cube(body, (-1, 10, -14), (2, 3, 2), Mat(Ramp("5a4012", "7c5a1a", "a07a26", "c49c38", "e0c050"), mid=3, seed=1))   # bell

    neck = g.bone("neck", (0, 21, -12), body, rotation=(-20, 0, 0))
    g.cube(neck, (-3.5, 17, -17), (7, 8, 7), wool)
    head = g.bone("head", (0, 25, -16), neck, rotation=(35, 0, 0))
    g.cube(head, (-3, 20, -21), (6, 7, 6), head_paint)
    g.cube(head, (-2.5, 18.5, -24), (5, 5, 4), face)                                       # muzzle
    g.cube(head, (-1.5, 14.5, -23), (3, 4, 0), fringe)                                     # beard
    for sx in (-1, 1):
        g.cube(head, (xo(sx, 3, 3), 23, -18), (3, 1, 2), face, rot=(0, 0, 25 * sx), pivot=(3 * sx, 23.5, -17))   # ears
        # spiral horn: 6 segments, each turning back, down and out
        prev, y, z = head, 26.5, -19
        hb = g.bone(f"horn_{'l' if sx > 0 else 'r'}", (3 * sx, y, z), head, rotation=(-10, 35 * sx, -20 * sx))
        prev = hb
        for j, (sz, ln) in enumerate(((3, 3), (3, 3), (2.5, 3), (2.5, 3), (2, 3), (1.5, 2.5), (1, 2))):
            seg = g.bone(f"horn{j}_{'l' if sx > 0 else 'r'}", (3 * sx, y, z), prev, rotation=(0 if j == 0 else 52, 0, 0))
            g.cube(seg, (3 * sx - sz / 2, y - sz / 2, z), (sz, sz, ln), horn_paint)
            prev, z = seg, z + ln - 0.4

    for name_, sx, z in (("front_right", -1, -8), ("front_left", 1, -8), ("back_right", -1, 7), ("back_left", 1, 7)):
        leg = g.bone(name_, (3.8 * sx, 15, z), root)
        g.cube(leg, (xo(sx, 1.8, 4), 8, z - 2), (4, 8, 4), wool_d)
        low = g.bone(name_ + "_low", (3.8 * sx, 8.5, z), leg)
        g.cube(low, (xo(sx, 2.3, 3), 1.5, z - 1.5), (3, 7.5, 3), face)
        g.cube(low, (xo(sx, 2.1, 3.4), 0, z - 1.9), (3.4, 1.5, 3.8), hoof)
    tail = g.bone("tail", (0, 21, 10), body, rotation=(30, 0, 0))
    g.cube(tail, (-1.5, 17, 9.5), (3, 4, 2), wool)
    tail2 = g.bone("tail2", (0, 17, 10.5), tail)

    anims = quad_anims(W=0.75, R=0.42, I=3.0, walk_amp=26, run_amp=44, knee=22,
                       extra={"idle": {"neck": {"rotation": osc(3.0, (3, 6, 0))}}})
    g.write(anims, bounds=(4, 4))
    return g.img



# ---- Ghost Stag: Hollow Stag's reward ---------------------------------------------------------------------------

STAG_BONE = Ramp("7a8894", "9caab4", "bcc8d0", "d8e0e6", "eef2f6", "ffffff")
GHOST = Ramp("2a5a8a", "4a80b4", "6eaadc", "9cccf2", "cceaff")
SPIRIT_CLOTH = Ramp("0e1a2a", "182a44", "243e62", "345684", "9cd8ff")


def make_ghost_stag():
    """Ghost Stag: a huge spectral elk. Ivory skeleton (spine, ribs, pelvis, skull with glowing sockets, long jointed
    legs) inside a see-through glowing blue body, a mane of ghost wisps streaming back off the neck, giant branching
    antlers with glowing tips, and a dark spirit-cloth saddle with silver trim. Drawn see-through and full-bright
    in game (translucent mount renderer). Refs: the Hollow Stag boss, Ice and Fire ghosts, Mythic Mounts' spectral
    stag, WoW spectral elk."""
    g = S.Model("mount_ghost_stag", 256, 128, 430)
    bone = Mat(STAG_BONE, mid=3, seed=430, scale=1.2, lo=0.4, hi=0.62)
    bone_d = Mat(STAG_BONE, mid=2, seed=431, scale=1.2)
    ghost = Mat(GHOST, mid=2, seed=432, scale=2.0, ao=False, alpha=95)
    ghost_l = Mat(GHOST, mid=3, seed=433, scale=2.0, ao=False, alpha=120)
    wisp = S.ragged_plane(Mat(GHOST, mid=3, seed=434, scale=1.5, ao=False, alpha=140), var=4, holes=0.1, seed=6)
    antler = Mat(STAG_BONE, mid=4, seed=435, scale=1.0)
    glow_tip = Mat(Ramp("7ae8ff", "a8f4ff", "d0faff", "f0ffff", "ffffff"), mid=2, seed=436)
    silver = Ramp("3a4450", "5a6674", "8a96a4", "bcc6d0", "e8eef4")

    def skull_paint(geo, f):
        bone(geo, f)
        eyes(geo, f, ("north", "east", "west"), "2a6a9a", "c8ffff", y=1)

    def snout_paint(geo, f):
        bone(geo, f)
        fx, fy, w, h = f["north"]
        put(geo, f, "north", 1, 0, STAG_BONE[0]); put(geo, f, "north", w - 2, 0, STAG_BONE[0])
        for side in ("east", "west"):
            fx, fy, w, h = f[side]
            for x in range(0, w, 2):
                put(geo, f, side, x, h - 1, STAG_BONE[1])

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 24, 0), root)
    for z in range(-10, 11, 3):
        g.cube(body, (-1, 28, z), (2, 2, 2), bone)                                         # spine
    for i, z in enumerate((-8, -5, -2, 1)):
        for sx in (-1, 1):
            g.cube(body, (3.5 * sx - 0.5, 20, z), (1, 9, 1), bone_d if i % 2 else bone, rot=(0, 0, 14 * sx), pivot=(1.5 * sx, 29, z + 0.5))
    g.cube(body, (-3, 25, 6), (6, 3, 4), bone)                                             # pelvis
    g.cube(body, (-6, 19, -11), (12, 11, 22), ghost, inflate=0.5)                          # ghost flesh
    top = saddle(g, body, 30, -6, 10, 12, leather=SPIRIT_CLOTH, trim=silver,
                 blanket=S.ragged_plane(Mat(SPIRIT_CLOTH, mid=2, seed=437, ao=False), var=2, seed=8))
    assert top == SEAT_BASE["ghost_stag"], top
    for i, (x, z, rz) in enumerate(((-2.5, 6, 20), (2.5, 8, -25), (0, 10, 10))):
        g.plane(body, (x - 3, 29, z), 6, 9, wisp, rot=(-75, 0, rz), pivot=(x, 29, z))        # wisps streaming back
    tail = g.bone("tail", (0, 28, 11), body, rotation=(30, 0, 0))
    g.cube(tail, (-1, 24, 10.5), (2, 4, 1), bone_d)
    tail2 = g.bone("tail2", (0, 24, 11), tail)
    g.plane(tail2, (-2, 19, 11), 4, 6, wisp)

    neck = g.bone("neck", (0, 28, -9), body, rotation=(30, 0, 0))
    for y in (29, 32, 35):
        g.cube(neck, (-1, y, -10), (2, 3, 2), bone)
    g.cube(neck, (-3, 28, -12), (6, 12, 6), ghost_l)
    for k, y in enumerate((31, 35, 38)):
        g.plane(neck, (-3, y - 7, -9), 6, 8, wisp, rot=(-55, 0, (k - 1) * 15), pivot=(0, y, -9))   # ghost mane
    head = g.bone("head", (0, 39, -9), neck, rotation=(-42, 0, 0))
    g.cube(head, (-3, 38, -12), (6, 5, 6), skull_paint)
    g.cube(head, (-2, 37.5, -18), (4, 4, 6), snout_paint)
    jaw = g.bone("jaw", (0, 37.5, -13), head)
    g.cube(jaw, (-1.5, 36.5, -17), (3, 1, 5), bone_d)
    g.cube(head, (-3.5, 37, -13), (7, 7, 8), ghost, inflate=0.3)
    for side, sx in (("right", -1), ("left", 1)):
        ab = g.bone(f"{side}_antler", (2 * sx, 43, -9), head, rotation=(-15, 0, -32 * sx))
        g.cube(ab, (2 * sx - 0.5, 43, -9.5), (1, 18, 1), antler)                           # main beam
        for k, (h, n, rx, rz) in enumerate(((3, 6, 60, 0), (6, 7, 45, 12), (10, 6, -35, -25), (13, 5, 40, 30), (16, 5, -20, 35), (18, 4, 10, -10))):
            g.cube(ab, (2 * sx - 0.5, 43 + h, -9.5), (1, n, 1), antler, rot=(rx, 0, rz * sx), pivot=(2 * sx, 43 + h, -9))
            g.cube(ab, (2 * sx - 0.5, 43 + h + n - 1, -9.5), (1, 1, 1), glow_tip, rot=(rx, 0, rz * sx), pivot=(2 * sx, 43 + h, -9))
        g.cube(ab, (2 * sx - 0.5, 43, -9.5), (1, 2, 1), bone_d, inflate=0.4)

    for name_, x, z, back in (("front_right", -3.5, -7, False), ("front_left", 3.5, -7, False),
                              ("back_right", -3.5, 7, True), ("back_left", 3.5, 7, True)):
        leg = g.bone(name_, (x, 23, z), root, rotation=(-14 if back else 0, 0, 0))
        g.cube(leg, (x - 1, 13, z - 1), (2, 10, 2), bone)
        g.cube(leg, (x - 2, 14, z - 2), (4, 9, 4), ghost)
        low = g.bone(name_ + "_low", (x, 13, z), leg, rotation=(22 if back else 0, 0, 0))
        g.cube(low, (x - 0.5, 2, z - 0.5), (1, 11, 1), bone_d)
        g.cube(low, (x - 1.5, 2, z - 1.5), (3, 11, 3), ghost)
        g.cube(low, (x - 1, 13, z - 1), (2, 1, 2), bone, inflate=0.3)
        g.cube(low, (x - 1, 0, z - 1.5), (2, 2, 3), Mat(Ramp("2a323a", "3a444e", "4e5a66", "64707c")))

    anims = quad_anims(W=1.0, R=0.5, I=3.0, walk_amp=24, run_amp=32, knee=20,
                       extra={"idle": {"neck": {"rotation": osc(3.0, (4, 6, 0))}, "head": {"rotation": osc(3.0, (4, 8, 0), phase=1)}},
                              "run": {"neck": {"rotation": osc(0.5, (5, 0, 0), (-10, 0, 0))}}})
    g.write(anims, bounds=(4, 6))
    return g.img



# ---- Clan Beast Roost flyers: Griffin, Moss Owl, Clockwork Hawk (feathered) ------------------------------------

ROOST_KINDS = {
    "stone": dict(  # Griffin: eagle front, lion back
        title="Griffin", seed=440,
        head=Ramp("6a645a", "8e887c", "b4ae9e", "d6d0c0", "eeeadc", "fcfaf2"),
        feather=Ramp("2e1c10", "4a2e1a", "6a4426", "8c5e34", "ae7c46", "d0a066"),
        body=Ramp("4a3016", "6a4620", "8e622e", "b08040", "cca058", "e2bc78"),
        beak=Ramp("6a4a0a", "9a7012", "c89a20", "e8c040", "f8e080"), eye=("ffb020", "1a0a00"),
        cloth=Ramp("1a2030", "2a3448", "404e66", "5a6a84", "c4a04a"), lion=True),
    "sylvan": dict(  # Moss Owl: owl head with a face disc and leaf ear tufts, mossy feathers
        title="Moss Owl", seed=450,
        head=Ramp("3a3020", "5a4a30", "7c6a46", "a08c62", "c4b088", "e2d4b0"),
        feather=Ramp("1c2a14", "2c401c", "3e5a26", "567632", "74943e", "98b45a"),
        body=Ramp("3a2c1a", "54402a", "6e573a", "8c704a", "aa8c60", "c8aa80"),
        beak=Ramp("2a2018", "3e3226", "564636", "6e5c48", "8a7660"), eye=("ffc020", "100800"),
        cloth=Ramp("142010", "22341a", "325026", "466c34", "d8c070"), owl=True),
    "dwarven": dict(  # Clockwork Hawk: brass plates, iron frame, glowing blue eyes, gears
        title="Clockwork Hawk", seed=460,
        head=Ramp("4a3010", "6e4a18", "9a6e24", "c49836", "e0bc52", "f4dc84"),
        feather=Ramp("2a1808", "4a2a10", "6e4018", "9a5a22", "c27a30", "e09a48"),
        body=Ramp("16161a", "26262c", "3a3a42", "54545e", "767682", "9a9aa8"),
        beak=Ramp("16161a", "26262c", "3a3a42", "54545e", "767682"), eye=("40c8ff", "e0f8ff"),
        cloth=Ramp("2a0e08", "461a0e", "6a2a16", "8e3e20", "c49c38"), clock=True),
}


def make_roost_flyer(theme):
    k = ROOST_KINDS[theme]
    seed = k["seed"]
    name = f"mount_roost_{theme}"
    g = S.Model(name, 256, 128, seed)
    headm = Mat(k["head"], mid=3, seed=seed, scale=1.3, streak=True)
    feat = Mat(k["feather"], mid=3, seed=seed + 1, scale=1.4, streak=True)
    feat_d = Mat(k["feather"], mid=2, seed=seed + 2, scale=1.4, streak=True)
    bodym = Mat(k["body"], mid=3, seed=seed + 3, scale=1.4, streak=not k.get("clock"))
    body_d = Mat(k["body"], mid=2, seed=seed + 4, scale=1.4)
    beak = Mat(k["beak"], mid=3, seed=seed + 5, scale=1.0)
    talon = Mat(Ramp("120e0a", "1e1812", "2e261e", "40362c"), mid=2, seed=seed + 6)
    wingf = S.feathers_plane(k["feather"], tip_ramp=Ramp(*(["1a1410"] * 2 + ["2a2018", "3a2e22", "4a3c2e"])) if theme != "stone" else
                             Ramp("e6e0d0", "f0ece0", "f8f6ee", "fcfbf6", "ffffff"), length_var=3, seed=seed, slope=0.35, bar_every=3)
    covert = S.feathers_plane(k["feather"], length_var=2, seed=seed + 1, bar_every=0)
    ruff = S.ragged_plane(Mat(k["head"], mid=2, seed=seed + 7, scale=1.2, streak=True, ao=False), var=3, seed=seed)
    brass = Mat(ROOST_KINDS["dwarven"]["head"], mid=3, seed=3)

    def plated(base):
        def fn(geo, f):
            base(geo, f)
            if k.get("clock"):
                for face in ("east", "west", "top", "north"):
                    fx, fy, w, h = f[face]
                    for y in range(0, h, 3):
                        rect(geo, f, face, 0, y, w, 1, k["body"][1])
                    for x in range(1, w, 4):
                        put(geo, f, face, x, 1, "c49c38")                             # rivets
        return fn

    def head_paint(geo, f):
        headm(geo, f)
        ec, core = k["eye"]
        if k.get("owl"):                                                           # owl face disc, huge eyes forward
            fx, fy, w, h = f["north"]
            rect(geo, f, "north", 0, 0, w, h, k["head"][4])
            for ex in (1, w - 4):
                rect(geo, f, "north", ex, 2, 3, 3, ec); put(geo, f, "north", ex + 1, 3, core)
            rect(geo, f, "north", w // 2 - 1, 0, 2, h, k["head"][2])
        else:
            eyes(geo, f, ("east", "west"), ec, core, y=2)
            fx, fy, w, h = f["north"]
            rect(geo, f, "north", 0, 1, w, 1, k["head"][1])                          # fierce brow

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 16, 0), root)
    g.cube(body, (-6, 12, -12), (12, 10, 11), plated(feat if not k.get("clock") else headm))   # feathered chest
    g.cube(body, (-5.5, 11, -1), (11, 10, 12), plated(bodym))                                 # back half (lion / owl / iron)
    g.plane(body, (-6, 7, -12.2), 12, 7, ruff)                                                  # chest ruff
    top = saddle(g, body, 22, -8, 11, 12, blanket=S.ragged_plane(Mat(k["cloth"], mid=2, seed=seed + 8, ao=False), var=1, seed=4))
    assert top == SEAT_BASE[f"roost_{theme}"], top
    if k.get("clock"):
        for sx in (-1, 1):                                                                       # gears on the flanks
            gb = g.bone(f"gear_{'l' if sx > 0 else 'r'}", (6 * sx, 16, 5), body)
            g.cube(gb, (xo(sx, 5.5, 1), 13, 2), (1, 6, 6), brass)
            g.cube(gb, (xo(sx, 5.5, 1), 15, 1), (1, 2, 8), brass)
            g.cube(gb, (xo(sx, 5.5, 1), 12, 4), (1, 8, 2), brass)
            g.cube(gb, (xo(sx, 6.5, 1), 15, 4), (1, 2, 2), Mat(Ramp("1a4a6a", "2a7aa8", "40c8ff", "a0e8ff", "e0f8ff"), mid=2, seed=4))
        g.cube(body, (-1, 21, 8), (2, 5, 2), body_d)                                             # exhaust pipe
        g.cube(body, (-1.5, 25, 7.5), (3, 1, 3), brass)

    neck = g.bone("neck", (0, 20, -12), body, rotation=(-18, 0, 0))
    g.cube(neck, (-4, 16, -17), (8, 9, 7), headm)
    g.plane(neck, (-4.2, 13, -17.2), 8.4, 6, ruff)
    head = g.bone("head", (0, 24, -16), neck, rotation=(18, 0, 0))
    if k.get("owl"):
        g.cube(head, (-5, 20, -22), (10, 9, 8), head_paint)                                       # big round owl head
        g.cube(head, (-1, 21, -23.5), (2, 3, 2), beak, rot=(-15, 0, 0), pivot=(0, 24, -22))
        leaf = S.ragged_plane(Mat(k["feather"], mid=3, seed=seed + 9, ao=False), edge="top", var=2, seed=2)
        for sx in (-1, 1):
            g.cube(head, (xo(sx, 2.5, 3), 29, -19), (3, 5, 0), leaf, rot=(-10, 0, -20 * sx), pivot=(4 * sx, 29, -19))   # leaf ear tufts
    else:
        g.cube(head, (-3.5, 20, -22), (7, 7, 8), head_paint)
        g.cube(head, (-2, 21.5, -26), (4, 4, 4), beak)                                            # beak
        g.cube(head, (-1.5, 19.5, -27), (3, 3, 2), beak, rot=(25, 0, 0), pivot=(0, 22, -26))      # hooked tip
        g.cube(head, (-3.6, 26.5, -20), (7.2, 0, 8), S.ragged_plane(Mat(k["head"], mid=3, seed=seed + 9, ao=False), edge="top", var=2, seed=3),
               rot=(-25, 0, 0), pivot=(0, 26.5, -14))                                             # crest feathers
        if k.get("clock"):
            g.cube(head, (-0.5, 27, -22), (1, 3, 7), brass)                                       # brass crest fin
    jaw = g.bone("jaw", (0, 21, -22), head)

    # wings: arm + coverts + long flight feathers on the arm and the hand; folded along the back on the ground
    for side, sx in (("right", -1), ("left", 1)):
        wing = g.bone(f"{side}_wing", (6 * sx, 21, -9), body)
        g.cube(wing, (xo(sx, 6, 12), 20, -10), (12, 2, 3), feat_d if not k.get("clock") else body_d)
        g.cube(wing, (xo(sx, 6, 12), 21, -7), (12, 0, 6), covert)
        g.cube(wing, (xo(sx, 6, 12), 20.5, -6), (12, 0, 14), wingf)
        tip = g.bone(f"{side}_wingtip", (18 * sx, 21, -9), wing)
        g.cube(tip, (xo(sx, 18, 12), 20.2, -9.5), (12, 1.5, 2), feat_d if not k.get("clock") else body_d)
        g.cube(tip, (xo(sx, 18, 13), 20.6, -8), (13, 0, 16), wingf)

    for name_, sx, front in (("front_right", -1, True), ("front_left", 1, True), ("back_right", -1, False), ("back_left", 1, False)):
        if front:                                                                                 # bird legs + talons
            leg = g.bone(name_, (3.8 * sx, 13, -8), root)
            g.cube(leg, (xo(sx, 2, 4), 7, -10), (4, 7, 4), feat)
            low = g.bone(name_ + "_low", (3.8 * sx, 7.5, -8), leg)
            g.cube(low, (xo(sx, 2.8, 2), 1, -9), (2, 7, 2), beak if not k.get("owl") else feat_d)
            for dx in (-1, 0.5, 2):
                g.cube(low, (3.8 * sx + dx - 1, 0, -11.5), (1, 1.5, 3), talon)
        else:                                                                                     # lion / owl / iron haunches
            leg = g.bone(name_, (3.6 * sx, 15, 6), root)
            g.cube(leg, (xo(sx, 1.4, 4.5), 7, 3), (4.5, 9, 7), bodym, rot=(14, 0, 0), pivot=(3.6 * sx, 15, 6))
            low = g.bone(name_ + "_low", (3.6 * sx, 8, 8), leg)
            g.cube(low, (xo(sx, 2, 3), 1.5, 7), (3, 7, 3), body_d, rot=(-20, 0, 0), pivot=(3.6 * sx, 8, 8))
            g.cube(low, (xo(sx, 1.9, 3.5), 0, 4), (3.5, 2, 4), body_d if k.get("lion") else talon)
    tail = g.bone("tail", (0, 19, 11), body, rotation=(30 if k.get("lion") else 75, 0, 0))
    if k.get("lion"):
        g.cube(tail, (-1, 7, 10), (2, 12, 2), bodym)
        tail2 = g.bone("tail2", (0, 7, 11), tail)
        g.cube(tail2, (-1.5, 3, 9.5), (3, 4, 3), Mat(k["feather"], mid=1, seed=seed + 10))       # tuft
    else:
        g.cube(tail, (-4, 18.5, 10), (8, 0, 11), S.feathers_plane(k["feather"], length_var=2, seed=seed + 3, slope=0.0, bar_every=3))
        tail2 = g.bone("tail2", (0, 18.5, 20), tail)

    fold = {"right_wing": {"rotation": {"0.0": [0, 90, 80]}}, "left_wing": {"rotation": {"0.0": [0, -90, -80]}},
            "right_wingtip": {"rotation": {"0.0": [0, 0, 0]}}, "left_wingtip": {"rotation": {"0.0": [0, 0, 0]}}}
    anims = quad_anims(W=0.8, R=0.45, I=3.0, walk_amp=26, run_amp=40, knee=20)
    for a in ("idle", "walk", "run"):
        anims[a]["bones"].update(fold)
    anims["idle"]["bones"]["head"] = {"rotation": osc(3.0, (5, 16, 0), phase=1.0)}            # bird-like look around
    F = 1.0
    fly = {"right_wing": {"rotation": osc(F, (0, 0, 38), (0, 0, 4))}, "left_wing": {"rotation": osc(F, (0, 0, -38), (0, 0, -4))},
           "right_wingtip": {"rotation": osc(F, (0, 0, 26), phase=-0.9)}, "left_wingtip": {"rotation": osc(F, (0, 0, -26), phase=-0.9)},
           "body": {"position": osc(F, (0, -1.0, 0), phase=0.6)}, "neck": {"rotation": osc(F, (3, 0, 0), (12, 0, 0), phase=1.0)},
           "head": {"rotation": {"0.0": [-12, 0, 0]}}, "tail": {"rotation": osc(F, (4, 0, 0), (-50 if not k.get("lion") else 40, 0, 0))}}
    for leg in LEGS:
        fly[leg] = {"rotation": {"0.0": [55 if leg.startswith("back") else -50, 0, 0]}}
        fly[leg + "_low"] = {"rotation": {"0.0": [-40 if leg.startswith("back") else 60, 0, 0]}}
    anims["fly"] = {"loop": True, "animation_length": F, "bones": fly}
    g.write(anims, bounds=(6, 4))
    return g.img



# ---- Horses: Trail Horse, Swift Courser, War Charger (one model each, a texture per coat) -----------------------

COATS = {  # coat id -> (hide ramp, mane/tail ramp, dapple)
    "chestnut": (Ramp("3a1608", "5a240e", "7a3414", "9a461c", "b45a26", "cc7034"), Ramp("2a1006", "42190a", "5e2410", "7a3218", "944222"), False),
    "grey": (Ramp("4a4c50", "6a6c70", "8a8c90", "a8aaae", "c6c8ca", "e2e2e4"), Ramp("2a2a2e", "3e3e44", "56565c", "707078", "8c8c94"), True),
    "black": (Ramp("0c0c10", "16161c", "222228", "303038", "42424c", "565664"), Ramp("08080a", "101014", "1a1a20", "26262e", "34343e"), False),
    "palomino": (Ramp("6a4a1a", "8e6624", "b28636", "cca44a", "e0bc66", "f0d48a"), Ramp("b0a080", "c8b896", "dccfae", "ece2c6", "f8f2e0"), False),
    "white": (Ramp("8a8e96", "a8acb4", "c4c8ce", "dcdee2", "eeeff2", "fcfcfd"), Ramp("9ea2aa", "b8bcc4", "d0d4da", "e4e6ea", "f6f6f8"), False),
    "bay": (Ramp("1e0e08", "30180c", "462412", "5c3018", "743e20", "8c4e2a"), Ramp("08080a", "121214", "1c1c20", "28282c", "34343a"), False),
    "brown": (Ramp("2a1a10", "3e2818", "543822", "6c4a2e", "865e3c", "a0744c"), Ramp("140c08", "22160e", "322216", "44301e", "583e28"), False),
}

HORSES = {
    "trail_horse": dict(seed=470, coats=["chestnut", "grey", "black", "palomino"], tack="trail", feather=False, size=1.0),
    "swift_courser": dict(seed=480, coats=["white", "bay", "chestnut"], tack="elven", feather=False, size=0.95),
    "war_charger": dict(seed=490, coats=["black", "brown", "grey"], tack="plate", feather=True, size=1.0),
}
SILVER = Ramp("3a4450", "5a6674", "8a96a4", "bcc6d0", "e8eef4")
ELVEN_CLOTH = Ramp("0e2030", "16344a", "22506a", "347090", "d8e8f0")
STEEL = Ramp("1a1c22", "2c3038", "464c56", "666e7a", "8c96a2", "b8c0ca")
CRIMSON = Ramp("2a0606", "4a0c0c", "6e1414", "922020", "d4a838")
GOLD = Ramp("5a4012", "7c5a1a", "a07a26", "c49c38", "e8c860")


def make_horse(kind, coat, name):
    """A riding horse built like the Fresh Animations / Mythic Mounts horses: deep chest, long arched neck with a
    flowing mane, a long head with ears and a bridle, slim legs with knees, hocks and hooves, a flowing tail.
    Trail Horse: plain leather tack, saddlebags and a bedroll. Swift Courser: lighter build, silver-and-blue elven
    tack with a leaf-trimmed cloth and a silver chanfron. War Charger: feathered hooves, full steel barding
    (spiked chanfron, crinet, peytral) and a long crimson caparison with gold trim."""
    h = HORSES[kind]
    seed = h["seed"]
    hide_r, mane_r, dapple = COATS[coat]
    g = S.Model(name, 256, 128, seed)
    hide = Mat(hide_r, mid=3, seed=seed, scale=1.6, lo=0.34, hi=0.68)
    hide_d = Mat(hide_r, mid=2, seed=seed + 1, scale=1.6)
    if dapple:
        base = hide

        def hide(geo, f):                                                           # noqa: F811 - dapple grey spots
            base(geo, f)
            for face, (fx, fy, w, hh) in f.items():
                for y in range(hh):
                    for x in range(w):
                        if S.vnoise(fx + x, fy + y, 1.6, seed + 9) > 0.72:
                            geo.img.putpixel((fx + x, fy + y), hide_r[4])
    mane = S.ragged_plane(Mat(mane_r, mid=2, seed=seed + 2, scale=1.1, streak=True, ao=False), var=3, seed=seed)
    hoof = Mat(Ramp("141010", "221c18", "322a24", "463a32"), mid=2, seed=seed + 3)
    strap = Mat(LEATHER, mid=1, seed=seed + 4, scale=1.2)
    fringe = S.ragged_plane(Mat(mane_r, mid=3, seed=seed + 5, scale=1.1, streak=True, ao=False), var=2, seed=seed + 1)
    tack = h["tack"]
    metal = {"trail": LEATHER, "elven": SILVER, "plate": STEEL}[tack]
    plate = Mat(metal, mid=3, seed=seed + 6, scale=1.4)
    trim = GOLD if tack == "plate" else (SILVER if tack == "elven" else BRASS)

    def head_paint(geo, f):
        hide(geo, f)
        eyes(geo, f, ("east", "west"), "1a120c", "3a2a20", y=1, w2=1)
        if coat in ("chestnut", "bay", "brown", "black"):
            fx, fy, w, hh = f["north"]
            rect(geo, f, "north", w // 2 - 1, 0, 2, hh, "f0ece4")                     # white blaze
            rect(geo, f, "top", f["top"][2] // 2 - 1, 0, 2, f["top"][3], "f0ece4")

    def muzzle_paint(geo, f):
        Mat(Ramp("1a1412", "2a2220", "3c3230", "504440"), mid=2, seed=seed + 7, scale=1.3)(geo, f)
        fx, fy, w, hh = f["north"]
        put(geo, f, "north", 0, 1, "0a0808"); put(geo, f, "north", w - 1, 1, "0a0808")   # nostrils

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 17, 0), root)
    g.cube(body, (-5, 13, -11), (10, 10, 22), hide)
    g.cube(body, (-5.5, 12, -12), (11, 10, 6), hide)                                      # deep chest
    g.cube(body, (-4.5, 14, 7), (9, 8, 5), hide, rot=(-10, 0, 0), pivot=(0, 22, 7))        # rump
    top = saddle(g, body, 23, -6, 10, 10, trim=trim,
                 leather=LEATHER if tack != "elven" else Ramp("1a1410", "2a2018", "3e3024", "524232", "6a5642", "84705a"),
                 blanket={"trail": S.ragged_plane(Mat(Ramp("3a2a14", "5a4020", "7a5a2e", "9a7640", "c4a04a"), mid=2, seed=seed, ao=False), var=1, seed=2),
                          "elven": S.ragged_plane(Mat(ELVEN_CLOTH, mid=2, seed=seed, ao=False), var=2, seed=3),
                          "plate": None}[tack])
    assert top == SEAT_BASE[kind], top
    if tack == "trail":
        for sx in (-1, 1):
            g.cube(body, (xo(sx, 5, 2), 15, 3), (2, 5, 5), Mat(LEATHER, mid=2, seed=seed + 8))     # saddlebags
            g.cube(body, (xo(sx, 6.5, 1), 17, 5), (1, 1, 1), Mat(BRASS, mid=3, seed=1))
        g.cube(body, (-4.5, 24, 4.5), (9, 3, 3), Mat(Ramp("2e3a22", "40502e", "56683c", "6e8250", "8a9c66"), mid=2, seed=seed + 9))  # bedroll
    elif tack == "elven":
        for sx in (-1, 1):
            g.cube(body, (5.1 * sx, 11, -8), (0, 9, 14), S.ragged_plane(Mat(ELVEN_CLOTH, mid=2, seed=seed + 10, ao=False), var=3, seed=5))
        g.cube(body, (-5.6, 14, -12.6), (11.2, 6, 1), Mat(SILVER, mid=3, seed=seed + 11))          # silver breastplate
    else:  # full barding: peytral, crupper, flank plates, crimson caparison
        g.cube(body, (-6, 12, -12.8), (12, 9, 2), plate)                                         # peytral
        g.cube(body, (-5.5, 18.5, 4), (11, 5, 8), plate, rot=(-8, 0, 0), pivot=(0, 23, 4))       # crupper
        for sx in (-1, 1):
            g.cube(body, (xo(sx, 5, 1), 14, -11), (1, 8, 9), plate)                              # flank plate
            g.cube(body, (5.6 * sx, 7, -11), (0, 16, 23), S.ragged_plane(Mat(CRIMSON, mid=2, seed=seed + 12, ao=False), var=1, seed=6))   # caparison
        g.cube(body, (-6, 23.1, -1), (12, 0, 7), Mat(CRIMSON, mid=2, seed=seed + 13))
        for x in (-4, 0, 4):
            g.cube(body, (x - 0.5, 21, -13.5), (1, 1, 2), Mat(STEEL, mid=4, seed=2))           # peytral spikes

    neck = g.bone("neck", (0, 22, -10), body, rotation=(-28, 0, 0))
    g.cube(neck, (-2.5, 19, -15), (5, 13, 7), hide)
    g.cube(neck, (-0.1, 24, -9.5), (0, 9, 4), mane, rot=(0, 0, 0))                                # mane crest
    for sx in (-1, 1):
        g.cube(neck, (0.6 * sx, 21, -9.2), (0, 11, 4), mane, rot=(0, 0, 14 * sx), pivot=(0, 32, -9))   # mane falling to the side
    if tack == "plate":
        g.cube(neck, (-3, 22, -10.5), (6, 10, 3), plate)                                          # crinet
    head = g.bone("head", (0, 31, -12), neck, rotation=(58, 0, 0))
    g.cube(head, (-3, 28, -19), (6, 5, 7), head_paint)
    g.cube(head, (-2.5, 28, -26), (5, 4, 7), hide_d)                                              # long face
    g.cube(head, (-2.5, 27.5, -28), (5, 4, 2.5), muzzle_paint)
    g.cube(head, (-0.1, 31, -14.5), (0, 4, 5), mane)                                              # forelock
    for sx in (-1, 1):
        g.cube(head, (xo(sx, 1, 1.5), 33, -15), (1.5, 3, 1.5), hide_d, rot=(-10, 0, -12 * sx), pivot=(1.5 * sx, 33, -14))   # ears
        g.cube(head, (xo(sx, 2.6, 0), 27.5, -24), (0, 3, 1), strap)                               # bridle cheek strap
        g.cube(head, (xo(sx, 2.6, 1), 28.5, -26.5), (1, 1, 1), Mat(trim, mid=3, seed=4))          # bit ring
    g.cube(head, (-2.6, 30.5, -24), (5.2, 1, 1), strap)                                           # noseband
    if tack != "trail":
        g.cube(head, (-2.7, 30.5, -26.5), (5.4, 1.5, 10), plate)                                  # chanfron
        if tack == "plate":
            g.cube(head, (-0.5, 32, -25), (1, 5, 1), Mat(STEEL, mid=4, seed=3), rot=(-30, 0, 0), pivot=(0, 32, -24.5))   # spike
            for sx in (-1, 1):
                g.cube(head, (xo(sx, 1, 1), 33, -17), (1, 1, 3), plate, rot=(0, 0, -20 * sx), pivot=(1.5 * sx, 33, -17))
        else:
            g.cube(head, (-0.5, 32, -21), (1, 3, 1), Mat(SILVER, mid=4, seed=3), rot=(-40, 0, 0), pivot=(0, 32, -20.5))   # elven crest
    jaw = g.bone("jaw", (0, 28, -22), head)

    for name_, sx, z, back in (("front_right", -1, -8, False), ("front_left", 1, -8, False),
                               ("back_right", -1, 8, True), ("back_left", 1, 8, True)):
        leg = g.bone(name_, (3.2 * sx, 15, z), root)
        if back:
            g.cube(leg, (xo(sx, 1.2, 3.8), 8, z - 3), (3.8, 8, 6), hide, rot=(10, 0, 0), pivot=(3.2 * sx, 15, z))   # gaskin
        else:
            g.cube(leg, (xo(sx, 1.5, 3.4), 8, z - 2), (3.4, 8, 4), hide)
        low = g.bone(name_ + "_low", (3.2 * sx, 8.5, z), leg)
        g.cube(low, (xo(sx, 2, 2.4), 2, z - 1.2), (2.4, 7, 2.4), hide_d)
        g.cube(low, (xo(sx, 1.8, 2.8), 0, z - 1.6), (2.8, 2, 3), hoof)
        if h["feather"]:
            for face_x in (-1, 1):
                g.cube(low, (3.2 * sx + face_x * 1.4, 0.5, z - 1.8), (0, 4, 3.4), fringe)           # feathered fetlocks
    tail = g.bone("tail", (0, 21, 12), body, rotation=(30, 0, 0))
    g.cube(tail, (-1.5, 18, 11), (3, 4, 3), hide_d)
    tail2 = g.bone("tail2", (0, 18, 12.5), tail, rotation=(-10, 0, 0))
    g.cube(tail2, (-2, 6, 12.5), (4, 13, 0), mane)
    g.cube(tail2, (0, 6, 10.5), (0, 13, 4), mane)

    anims = quad_anims(W=0.9, R=0.48, I=3.2, walk_amp=24, run_amp=44, knee=34,
                       extra={"idle": {"neck": {"rotation": osc(3.2, (3, 5, 0))}, "head": {"rotation": osc(3.2, (4, 6, 0), phase=1.0)}},
                              "run": {"neck": {"rotation": osc(0.48, (6, 0, 0), (8, 0, 0), phase=-0.3)}}})
    g.write(anims, bounds=(4, 4))
    return g.img


def make_horses(kind):
    """One model per horse; its first coat is the default texture mount_<kind>.png, every coat mount_<kind>_<coat>.png."""
    import shutil
    coats = HORSES[kind]["coats"]
    for i, coat in enumerate(coats):
        name = f"mount_{kind}" if i == 0 else f"mount_{kind}_{coat}"
        make_horse(kind, coat, name)
        if i:
            for sub, ext in (("geo", ".geo.json"), ("animations", ".animation.json")):
                os.remove(S.me.out(sub, "entity", name + ext))                     # same model as the default
    shutil.copy(S.me.out("textures", "entity", f"mount_{kind}.png"), S.me.out("textures", "entity", f"mount_{kind}_{coats[0]}.png"))


MAKERS = {"dune_strider": make_dune_strider, "cinder_drake": make_cinder_drake,
          "moss_wolf": make_moss_wolf, "pale_dire_wolf": make_pale_dire_wolf,
          "thorn_boar": make_thorn_boar, "ridge_ram": make_ridge_ram,
          "ghost_stag": make_ghost_stag,
          "roost_stone": lambda: make_roost_flyer("stone"), "roost_sylvan": lambda: make_roost_flyer("sylvan"),
          "roost_dwarven": lambda: make_roost_flyer("dwarven"),
          "roost_dread": lambda: make_dragon("roost_dread"), "roost_arcane": lambda: make_dragon("roost_arcane"),
          "trail_horse": lambda: make_horses("trail_horse"), "swift_courser": lambda: make_horses("swift_courser"),
          "war_charger": lambda: make_horses("war_charger")}


# ---- leg proportions ------------------------------------------------------------------------------------------
# Played in game, the legs read too short and spindly under the big bodies (2026-12-19). Refs: real horses stand
# about as tall at the withers as they are long, with the leg (elbow to ground) about as long as the chest is deep;
# wolves, rams and griffins likewise stand on legs at least as long as the body is deep, and Minecraft-style mods
# (Mo' Creatures, Alex's Mobs, Ice and Fire) keep legs chunky (4+ px) so they read at a distance.
# LEGS[mount] = (lift px, thickness): every leg is stretched from the ground up so its hip rises by `lift`, the rest
# of the model rises with it (legs stay attached), and leg cubes get `thickness` times wider and deeper.
LEGS = {"trail_horse": (2, 1.15), "swift_courser": (2, 1.1), "war_charger": (2, 1.2),
        "moss_wolf": (3, 1.25), "pale_dire_wolf": (3, 1.25), "thorn_boar": (2, 1.15), "ridge_ram": (3, 1.2),
        "dune_strider": (1, 1.15), "ghost_stag": (0, 1.2),
        "roost_stone": (5, 1.3), "roost_sylvan": (5, 1.3), "roost_dwarven": (5, 1.3),
        "cinder_drake": (4, 1.4), "roost_dread": (4, 1.4), "roost_arcane": (4, 1.4)}
LEG_TOPS = ("front_right", "front_left", "back_right", "back_left", "right_arm", "left_arm", "right_leg", "left_leg")
SEAT_BASE = dict(SEAT)   # saddle tops as each maker builds them, before LegRig lifts them
for _k, (_lift, _) in LEGS.items():
    SEAT[_k] = SEAT[_k] + _lift


class LegRig:
    """While a maker runs, stretches the legs and lifts everything else, before textures are laid out (so the box UV
    of each stretched cube gets its own correctly sized space)."""

    def __init__(self, lift, thick, key=None):
        self.lift, self.thick, self.key = lift, thick, key
        self.lower = key in LOWER
        self.k = {}          # leg bone -> stretch factor (shared down the leg)
        self.legs, self.body, self.planes = {}, {}, {}   # per model: leg cubes to rebuild, torso cubes (for the belly)

    def __enter__(self):
        rig = self
        self.bone0, self.cube0 = S.Model.bone, S.Model.cube

        def bone(geo, name, pivot, parent=None, rotation=None):
            x, y, z = pivot
            if name in LEG_TOPS and parent in ("root", "body", None) and y > 0:
                rig.k[name] = (y + rig.lift) / y
            elif parent in rig.k:
                rig.k[name] = rig.k[parent]
            k = rig.k.get(name)
            y = y * k if k else y + rig.lift
            return rig.bone0(geo, name, (x, y, z), parent, rotation)

        def cube(geo, bone_, origin, size, paint, inflate=0, rot=None, pivot=None, mirror=False):
            ox, oy, oz = origin
            w, h, d = size
            k = rig.k.get(bone_)
            if k:
                t = rig.thick
                if w > 0:
                    ox, w = ox - w * (t - 1) / 2, round(w * t * 2) / 2
                if d > 0:
                    oz, d = oz - d * (t - 1) / 2, round(d * t * 2) / 2
                oy, h = oy * k, (round(h * k * 2) / 2 if h > 0 else 0)
                if pivot:
                    pivot = (pivot[0], pivot[1] * k, pivot[2])
                elif rot:
                    pivot = (origin[0] + size[0] / 2, origin[1] * k, origin[2] + size[2] / 2)
            else:
                oy += rig.lift
                if pivot:
                    pivot = (pivot[0], pivot[1] + rig.lift, pivot[2])
                elif rot:
                    pivot = (origin[0] + size[0] / 2, origin[1] + rig.lift, origin[2] + size[2] / 2)
            rec = dict(bone=bone_, o=(ox, oy, oz), s=(w, h, d), paint=paint, inflate=inflate, rot=rot, pivot=pivot,
                       mirror=mirror)
            if k and rig.lower:
                (rig.legs if w > 0 and h > 0 and d > 0 else rig.planes).setdefault(id(geo), []).append(rec)
                return None                                           # rebuilt in build_lower()
            if bone_ == "body" and w > 0 and h > 0 and d > 0:
                rig.body.setdefault(id(geo), []).append(rec)
            return rig.cube0(geo, bone_, (ox, oy, oz), (w, h, d), paint, inflate=inflate, rot=rot, pivot=pivot, mirror=mirror)

        def write(geo, anims, bounds=(4, 4)):
            if rig.lower:                       # the new legs carry their own bend: drop the old built-in knee bend
                for anim in anims.values():
                    for bname, chans in anim.get("bones", {}).items():
                        rk = chans.get("rotation")
                        if bname.endswith("_low") and isinstance(rk, dict) and len(rk) > 1:
                            vals = list(rk.values())[:-1]
                            m = [sum(v[i] for v in vals) / len(vals) for i in range(3)]
                            chans["rotation"] = {t: [round(v[i] - m[i], 2) for i in range(3)] for t, v in rk.items()}
                build_lower(geo, rig, rig.legs.pop(id(geo), []), rig.body.pop(id(geo), []), rig.planes.pop(id(geo), []))
            return rig.write0(geo, anims, bounds)

        def alloc(geo, w, h, d):                    # the cleaner legs use more cubes: grow the sheet instead of failing
            while (geo.cur_x + 2 * (w + d) > geo.tw and geo.cur_y + geo.row_h + h + d > geo.th) or \
                    (geo.cur_x + 2 * (w + d) <= geo.tw and geo.cur_y + h + d > geo.th):
                from PIL import Image
                big = Image.new("RGBA", (geo.tw, geo.th * 2), (0, 0, 0, 0))
                big.paste(geo.img, (0, 0))
                geo.img, geo.th = big, geo.th * 2
            return rig.alloc0(geo, w, h, d)

        self.write0, self.alloc0 = S.Model.write, S.Model._alloc
        S.Model.bone, S.Model.cube, S.Model.write, S.Model._alloc = bone, cube, write, alloc
        return self

    def __exit__(self, *exc):
        S.Model.bone, S.Model.cube, S.Model.write, S.Model._alloc = self.bone0, self.cube0, self.write0, self.alloc0


# ---- lower body ---------------------------------------------------------------------------------------------------
# Played in game (2026-12-19): "the mounts look so ugly on the bottom half". The legs were straight noisy blocks with
# slab feet and a flat box belly. References (Mo' Creatures / Fresh Animations horses, Alex's Mobs, Mowzie's, Ice and
# Fire; gallery sheet in the PR) all do the same few things: a muscled upper leg that grows out of the body and tapers
# to the knee, a slimmer lower leg with a small joint, a proper foot (hoof with a hair band above it, a paw with toes
# and claws, scaled toes with claws), calm shading that is lighter at the top and darker toward the ground, and a
# rounded, darker belly. Each leg cube a maker draws is taken over here and rebuilt that way, at the same place, in
# the same bone and with the same tilt, so the animations and the saddle height don't change.
# Leg profiles, after the Dragon Mounts Remastered dragons, Mythic Mounts / Fresh Animations horses and Alex's Mobs /
# Naturalist animals: a leg is a zig-zag of angled segments, never a straight pillar. (angle, share of the height) per
# segment from the hip down; angle in degrees from straight down, + = the lower end swings forward. Then the foot.
PROFILES = {
    "hoof_front": ([(0, .50), (-2, .38), (22, .12)], "hoof"),                  # forearm, cannon, pastern
    "hoof_back": ([(-16, .46), (4, .44), (22, .10)], "hoof"),                  # gaskin (hock juts back), cannon, pastern
    "paw_front": ([(-6, .52), (6, .38), (28, .10)], "paw"),
    "paw_back": ([(-26, .50), (12, .50)], "paw"),                              # dog leg: long hock angled back
    "bird_front": ([(16, .45), (-12, .55)], "toes"),                          # feathered thigh, scaled tarsus, toes
    "raptor": ([(24, .38), (-30, .36), (16, .26)], "toes"),
    "dragon_front": ([(-20, .52), (16, .48)], "claw"),                        # elbow back, forearm forward, long clawed foot
    "dragon_back": ([(26, .40), (-34, .36), (20, .24)], "claw"),
}
# LOWER[mount] = (front legs, back legs, rounded belly)
LOWER = {"trail_horse": ("hoof_front", "hoof_back", True), "swift_courser": ("hoof_front", "hoof_back", True),
         "war_charger": ("hoof_front", "hoof_back", True),
         "moss_wolf": ("paw_front", "paw_back", True), "pale_dire_wolf": ("paw_front", "paw_back", True),
         "thorn_boar": ("hoof_front", "hoof_back", True), "ridge_ram": ("hoof_front", "hoof_back", True),
         "ghost_stag": ("hoof_front", "hoof_back", False),
         "dune_strider": ("raptor", "raptor", False),
         "roost_stone": ("bird_front", "paw_back", True), "roost_sylvan": ("bird_front", "paw_back", True),
         "roost_dwarven": ("bird_front", "paw_back", True),
         "cinder_drake": ("dragon_front", "dragon_back", False), "roost_dread": ("dragon_front", "dragon_back", False),
         "roost_arcane": ("dragon_front", "dragon_back", False)}
CLAW = "d6ccb2"


def _ramp_of(paint):
    """(ramp, mid, alpha) of a maker's paint: a Mat directly, anything else sampled on a scratch face."""
    if isinstance(paint, Mat):
        return paint.r, paint.mid, paint.alpha
    from PIL import Image

    class Scratch:
        img = Image.new("RGBA", (24, 24), (0, 0, 0, 0))
    try:
        paint(Scratch, {"north": (0, 0, 24, 24)})
    except Exception:
        return Ramp("2a2420", "3e3630", "58504a", "746a62", "908680"), 2, 255
    px = [p for p in getattr(Scratch.img, "get_flattened_data", Scratch.img.getdata)() if p[3] > 0]
    if not px:
        return Ramp("2a2420", "3e3630", "58504a", "746a62", "908680"), 2, 255
    px.sort(key=lambda p: 0.3 * p[0] + 0.59 * p[1] + 0.11 * p[2])
    cols = ["%02x%02x%02x" % px[min(len(px) - 1, int(len(px) * q))][:3] for q in (0.06, 0.25, 0.5, 0.75, 0.94)]
    return Ramp(*cols), 2, px[len(px) // 2][3]


def _limb_paint(ramp, mid, alpha, seed, bands=False, shade_top=True, fur=False):
    """Calm limb shading: light from above, lighter top rows, darker toward the ground, a few soft patches, optional
    scale rings (birds, dragons, strider)."""
    def fn(geo, faces):
        for face, (fx, fy, w, h) in faces.items():
            side = face in ("north", "south", "east", "west")
            for y in range(h):
                t = y / max(1, h - 1)
                for x in range(w):
                    k = mid + S.LIGHT[face]
                    if side and h >= 4:
                        if shade_top and t < 0.2:
                            k += 1
                        elif t > 0.78:
                            k -= 1
                    if bands and side and y % 3 == 2 and (x + y // 3) % 2 == 0:
                        k -= 1                                            # staggered scale edges
                    n = S.vnoise(fx + x, (fy + y) * (0.3 if fur else 1), 2.0 if fur else 4.5, seed)   # fur: long strands
                    if n > (0.8 if fur else 0.87):
                        k += 1
                    elif n < (0.18 if fur else 0.1):
                        k -= 1
                    geo.img.putpixel((fx + x, fy + y), ramp[k][:3] + (alpha,))
    return fn


def _hoof_paint(hoof, hair, alpha):
    """Hoof: a hair line at the top (coronet), a lighter front wall, darker toward the ground, dark sole."""
    def fn(geo, faces):
        for face, (fx, fy, w, h) in faces.items():
            for y in range(h):
                for x in range(w):
                    if face == "top":
                        c = hair[2]
                    elif face == "bottom":
                        c = hoof[0]
                    elif y == 0:
                        c = hair[1]
                    else:
                        k = 1 + (1 if face == "north" else 0) + (-1 if face == "south" else 0) - (1 if y == h - 1 else 0)
                        if face == "north" and x == w // 2 and y < h - 1:
                            k += 1
                        c = hoof[k]
                    geo.img.putpixel((fx + x, fy + y), c[:3] + (alpha,))
    return fn


def _paw_paint(fur, alpha, toes=4):
    """Paw: fur on top, toes split by dark lines on the front and top, pale claws along the front, dark pads below."""
    def fn(geo, faces):
        for face, (fx, fy, w, h) in faces.items():
            splits = {round(w * i / toes) for i in range(1, toes)}
            for y in range(h):
                for x in range(w):
                    k = 2 + S.LIGHT[face]
                    c = None
                    if face in ("north", "top") and x in splits and (face == "north" or y >= h - 2):
                        k -= 2
                    if face == "north" and y == h - 1 and x not in splits:
                        c = S.rgba(CLAW)
                    if face == "bottom":
                        k = 0
                    if c is None:
                        c = fur[k]
                    geo.img.putpixel((fx + x, fy + y), c[:3] + (alpha,))
    return fn


def _toe_paint(ramp, alpha):
    """A maker's toe cube (talons, dragon claws): scaled toe with a pale claw on its front face."""
    def fn(geo, faces):
        for face, (fx, fy, w, h) in faces.items():
            for y in range(h):
                for x in range(w):
                    if face == "north":
                        c = S.rgba(CLAW)
                    else:
                        c = ramp[2 + S.LIGHT[face] - (1 if y == h - 1 and face != "top" else 0)]
                    geo.img.putpixel((fx + x, fy + y), c[:3] + (alpha,))
    return fn


def _contains(a, b, tol=0.01):
    (ax, ay, az), (aw, ah, ad) = a["o"], a["s"]
    (bx, by, bz), (bw, bh, bd) = b["o"], b["s"]
    return a is not b and ax - tol <= bx and bx + bw <= ax + aw + tol and az - tol <= bz and bz + bd <= az + ad + tol \
        and ay - tol <= by and by + bh <= ay + ah + tol


ROT_SIGN = -1    # cube x rotation that swings a hanging cube's lower end forward (-z)


def build_lower(geo, rig, recs, body, planes=()):
    """Rebuilds every leg chain of geo as angled segments (PROFILES) from the hip pivot the maker gave, in the maker's
    colours, with a proper foot, and rounds the belly. Bones keep their names, so the animations still drive them:
    the top bone swings at the hip, its first child bends at the first joint."""
    front, back, belly = LOWER[rig.key]
    seed = sum(map(ord, geo.name))
    bones = {b["name"]: b for b in geo.bones}

    def top_of(name):
        while bones[name].get("parent") in rig.k:
            name = bones[name]["parent"]
        return name

    def seg(bone_, cx, jy, jz, w, length, d, ang, paint, ov=0.5):
        """A box hanging from joint (jy, jz), turned by ang about that joint."""
        rig.cube0(geo, bone_, (cx - w / 2, jy - length - ov, jz - d / 2), (w, length + ov + 0.5, d), paint,
                  rot=(ROT_SIGN * ang, 0, 0) if ang else None, pivot=(cx, jy, jz))

    chains = {}
    for r in recs:
        chains.setdefault(top_of(r["bone"]), []).append(r)
    fringe = [p for p in planes if p["s"][1] >= 2]
    for top in [b["name"] for b in geo.bones if b["name"] in chains]:
        rs = chains[top]
        is_front = top.startswith(("front", "right_arm", "left_arm"))
        segs, foot = PROFILES[front if is_front else back]
        kids = [b["name"] for b in geo.bones if b.get("parent") == top]
        low = kids[0] if kids else top
        hx, hy, hz = bones[top]["pivot"]
        cx = hx
        ground = min(r["o"][1] for r in rs)
        feet = [r for r in rs if r["o"][1] <= ground + 0.6 and r["s"][1] <= 2.6]
        legs = [r for r in rs if r not in feet]
        main = max(legs or rs, key=lambda r: r["s"][0] * r["s"][1] * r["s"][2])
        upper = max((r for r in legs if r["bone"] == top), key=lambda r: r["s"][0] * r["s"][2], default=main)
        lower = min(legs or rs, key=lambda r: r["o"][1])
        ramp, mid, alpha = _ramp_of(upper["paint"])
        lr, lm, la = _ramp_of(lower["paint"])
        fr, fm, fa = _ramp_of(feet[0]["paint"]) if feet else (lr, lm, la)
        fur = foot == "paw"
        scaly = foot in ("toes", "claw")
        own = None if isinstance(upper["paint"], Mat) or rig.key not in HORSES else upper["paint"]   # dapple coats
        wl, dl = max(1.5, lower["s"][0]), max(1.5, lower["s"][2])
        wt = min(upper["s"][0], wl + 1.5)                     # upper legs a little thicker than the lower, never a slab
        dt = min(upper["s"][2], wt + 0.5)
        dl = min(dl, wl + 0.5)
        hw0, hd0 = upper["s"][0], upper["s"][2]
        if foot == "hoof" and len(segs) > 2:
            wl, dl = max(2, wl - 0.5), max(2, dl - 0.5)
        foot_h = {"hoof": 2.0, "paw": 1.0, "toes": 0.5, "claw": 1.0}[foot]
        drop = hy - ground - foot_h
        unit = drop / sum(f * math.cos(math.radians(a)) for a, f in segs)
        jy, jz = hy, hz
        n = len(segs)
        for i, (a, f) in enumerate(segs):
            length = unit * f
            t = i / max(1, n - 1)
            w = round((wt + (wl - wt) * t) * 2) / 2
            d = round((dt + (dl - dt) * t) * 2) / 2
            if foot == "hoof" and i == n - 1:
                w, d = max(1.5, wl - 0.5), max(1.5, dl - 0.5)
            bone_ = top if i == 0 else low
            if i == 1 and low != top:
                bones[low]["pivot"] = [cx, round(jy, 3), round(jz, 3)]
            if i == 0:
                paint = own or _limb_paint(ramp, mid, alpha, seed + i, fur=fur)
            else:
                k = mid - (1 if foot == "hoof" and i >= n - 2 and mid >= 2 else 0)
                paint = _limb_paint(lr if i == n - 1 else ramp, lm if i == n - 1 else k, alpha, seed + i,
                                    bands=scaly and i > 0, shade_top=False, fur=fur)
            seg(bone_, cx, jy, jz, w, length, d, a, paint)
            if i > 0:                                                         # joint: a slightly wider knuckle
                jw, jd = w + 0.5, d + 0.5
                rig.cube0(geo, bone_, (cx - jw / 2, jy - 1, jz - jd / 2), (jw, 2, jd),
                          _limb_paint(ramp, mid - 1 if i >= 2 else mid, alpha, seed + 30 + i, shade_top=False, fur=fur))
            jy -= length * math.cos(math.radians(a))
            jz -= length * math.sin(math.radians(a))
        endb = low
        # haunch / shoulder: the upper leg's muscle grows out of the body
        hw, hd = max(wt, hw0) + (0.5 if not is_front else 0), min(hd0, dt + 3) + (0.5 if not is_front else 0)
        rig.cube0(geo, top, (cx - hw / 2, hy - 2.5, hz - hd / 2), (hw, 6, hd),
                  own or _limb_paint(ramp, mid, alpha, seed + 50, fur=fur))
        if foot == "hoof":
            fw, fd = wl + 1, dl + 1.5
            rig.cube0(geo, endb, (cx - fw / 2, ground, jz - fd / 2 - 0.5), (fw, foot_h + 0.5, fd), _hoof_paint(fr, ramp, alpha))
            for p in fringe:                                                   # feathered fetlocks (War Charger)
                for sx in (-1, 1):
                    rig.cube0(geo, endb, (cx + sx * (fw / 2 + 0.1), ground + 0.5, jz - fd / 2 - 0.5), (0, 4, fd + 0.5), p["paint"])
                break
        elif foot == "paw":
            pr = ramp if mid >= 2 else fr
            pw, pd = wl + 1, dl + 3
            rig.cube0(geo, endb, (cx - pw / 2, ground, jz - pd + 1.5), (pw, 1.5, pd), _paw_paint(pr, alpha))
        elif foot == "claw":
            pw, pd = wl + 1, dl + 3.5
            rig.cube0(geo, endb, (cx - pw / 2, ground, jz - pd + 1.5), (pw, 1.5, pd),
                      _limb_paint(lr, lm, alpha, seed + 60, shade_top=False))
            toes = 3 if pw >= 4 else 2
            for t in range(toes):
                tx = cx - pw / 2 + (t + 0.5) * pw / toes - 0.5
                rig.cube0(geo, endb, (tx, ground, jz - pd + 0.5 - 1.5), (1, 1, 2), _toe_paint(fr, fa))
        else:                                                                   # bird / raptor toes
            for ang, ln in ((-22, 3.5), (0, 4), (22, 3.5)):
                rig.cube0(geo, endb, (cx - 0.5, ground, jz - ln), (1, 1, ln), _toe_paint(fr, fa),
                          rot=(0, ang, 0) if ang else None, pivot=(cx, ground, jz))
            rig.cube0(geo, endb, (cx - 0.5, ground, jz), (1, 1, 2), _toe_paint(fr, fa))      # hind toe
            rig.cube0(geo, endb, (cx - 1, ground, jz - 1), (2, 1.5, 2), _limb_paint(fr, fm, fa, seed + 70, shade_top=False))
        for kid in kids[1:] + [b["name"] for b in geo.bones if b.get("parent") == low]:   # extra joints (strider feet)
            bones[kid]["pivot"] = [cx, round(jy, 3), round(jz, 3)]
            bones[kid].pop("rotation", None)

    if belly and body:                                                # rounded, darker belly under the torso
        t = max((r for r in body if not r["rot"]), key=lambda r: r["s"][0] * r["s"][1] * r["s"][2], default=None)
        if t:
            (ox, oy, oz), (w, h, d) = t["o"], t["s"]
            br, bm, ba = _ramp_of(t["paint"])
            bw, bd = max(2, w - 2), max(2, round(d * 0.7))
            rig.cube0(geo, "body", (ox + (w - bw) / 2, oy - 1, oz + (d - bd) / 2), (bw, 1.5, bd),
                      _limb_paint(br, bm - 1, ba, seed + 40, shade_top=False))


def fit_loops(name):
    """Every looping channel must end where it starts, at the animation's own length. A channel sampled over a longer
    period (Cinderwing's tail sways over two wing beats) snapped back each time the loop restarted, so it is squeezed
    into one loop here (it just sways a little faster)."""
    import json, os
    p = os.path.join(os.path.dirname(__file__), "..", "..", "src", "main", "resources", "assets", "kingdom_core",
                     "animations", "entity", name + ".animation.json")
    d = json.load(open(p))
    changed = 0
    for anim in d["animations"].values():
        if not anim.get("loop"):
            continue
        length = anim["animation_length"]
        for chans in anim.get("bones", {}).values():
            for c, k in list(chans.items()):
                if not isinstance(k, dict) or len(k) < 2:
                    continue
                last = max(float(t) for t in k)
                if last > length + 0.02:
                    chans[c] = {f"{float(t) * length / last:.4f}": v for t, v in sorted(k.items(), key=lambda e: float(e[0]))}
                    changed += 1
    if changed:
        json.dump(d, open(p, "w"), indent=1)
    return changed


def _fitted(key, make):
    def run():
        lift, thick = LEGS.get(key, (0, 1.0))
        with LegRig(lift, thick, key):
            out = make()
        fit_loops("mount_" + key)
        return out
    return run


MAKERS = {k: _fitted(k, m) for k, m in MAKERS.items()}

if __name__ == "__main__":
    for n in sys.argv[1:] or MAKERS:
        MAKERS[n]()
        print("wrote mount", n)
