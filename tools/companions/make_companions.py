"""Animal companion models (GeckoLib): writes geo/entity/companion_<id>.geo.json, animations/entity/companion_<id>
.animation.json and textures/entity/companion_<id>.png for every animal companion.

Run: python3 tools/companions/make_companions.py            (needs Pillow; reuses tools/enemies/remodel.py + sculpt.py)

Every companion model has "idle", "walk" and "attack" (fliers' idle and walk are their hover with wings beating),
which is what AnimalCompanionEntity plays.
  Wolfhound  - the moss wolf's body, tame: warm grey-brown coat, cream mane, amber eyes, no moss or flowers
  Moonwolf   - the moss wolf's body as a silver-violet ghost (drawn see-through and glowing)
  War Boar   - the thorn boar's body in chestnut hide with iron plates in place of thorn branches
  Fairy      - a new tiny winged sprite: glowing dress, four dragonfly wings, a little light in her hands
  Ember Whelp- the Cinder Drake mount's model (drawn half size), hovering, with a bite
  Moss Owl   - the sylvan Beast Roost's owl (drawn small), hovering
"""
import json
import os
import shutil
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "enemies"))

import make_enemies as me  # noqa: E402
import remodel as R  # noqa: E402
import sculpt as S  # noqa: E402
from sculpt import Mat, Ramp, keys, osc, put, rect  # noqa: E402


def renamed(name, fn, **patch):
    """Runs an enemy generator that hard-codes its model name, writing companion files instead (and with patched
    palettes), without touching the enemy's own files."""
    orig_model = S.Model
    saved = {k: getattr(R, k) for k in patch}

    class Named(orig_model):
        def __init__(self, _name, *a, **k):
            super().__init__(name, *a, **k)

    S.Model = Named
    for k, v in patch.items():
        setattr(R, k, v)
    try:
        return fn()
    finally:
        S.Model = orig_model
        for k, v in saved.items():
            setattr(R, k, v)


def wolfhound():
    R.make_moss_wolf("companion_wolfhound",
                     fur=Ramp("2a221c", "3e3228", "564636", "6e5c46", "8a7658", "a8946e"),
                     moss=Ramp("6e5a40", "8e7858", "b09a74", "cab690", "e0d0aa", "f0e4c4"),
                     eye="ffb02a", eye_core="fff0b0", seed=171, flowers=False)


def moonwolf():
    R.make_moss_wolf("companion_moonwolf",
                     fur=Ramp("5a4a8a", "7a68b0", "9c8cd0", "c0b4ec", "e0d8ff", "ffffff"),
                     moss=Ramp("b0a0e8", "c8bcf4", "e0d8ff", "f0ecff", "ffffff", "ffffff"),
                     eye="ffe8ff", eye_core="ffffff", seed=184, flowers=False, alpha=215)


def war_boar():
    renamed("companion_war_boar", R.make_thorn_boar,
            BOAR_HIDE=Ramp("2e180c", "4a2814", "683a1e", "86522c", "a46a3a", "c0864c"),
            BARK=Ramp("2c2e34", "464a52", "666b74", "8a9099", "b0b6be"))


FAIRY_SKIN = Ramp("c88a78", "e0a690", "f2c4ae", "ffdcc8", "fff0e4")
FAIRY_DRESS = Ramp("6a2a8a", "8e44b0", "b46ad4", "d494ee", "f0c4ff", "ffffff")
FAIRY_HAIR = Ramp("8a5a10", "c08a1c", "e8b83a", "ffd86a", "fff0b0")
WING = Ramp("6ad0e8", "8ae0f0", "b4f0fa", "dcfaff", "ffffff")


def wing_plane(alpha_in=150, alpha_edge=230):
    """See-through dragonfly wing: pale glassy fill, brighter veins and rim, rounded tip."""
    def fn(geo, f):
        for face, (fx, fy, w, h) in f.items():
            if w == 0 or h == 0:
                continue
            for x in range(w):
                for y in range(h):
                    # round off the far corners so it reads as a wing, not a card
                    u, v = x / max(1, w - 1), y / max(1, h - 1)
                    if (u - 0.5) ** 2 / 0.25 + (v - 0.45) ** 2 / 0.3 > 1.0:
                        geo.img.putpixel((fx + x, fy + y), (0, 0, 0, 0))
                        continue
                    rim = (u - 0.5) ** 2 / 0.25 + (v - 0.45) ** 2 / 0.3 > 0.62
                    vein = x == w // 2 or (y + x) % 4 == 0 and 0.2 < u < 0.8
                    c = WING[4] if rim else (WING[3] if vein else WING[1 + (y % 2)])
                    geo.img.putpixel((fx + x, fy + y), c[:3] + ((alpha_edge if rim or vein else alpha_in),))
    return fn


def fairy():
    """The Fairy: a palm-sized sprite (about half a block tall) with a big head, golden hair in a bun, a glowing
    violet petal dress, bare little arms holding a mote of light, and four dragonfly wings that beat fast. Drawn
    full-bright and see-through where the texture is (AnimalCompanionRenderer). Refs: Zelda's fairies, Terraria's
    fairy pets, vanilla allay proportions."""
    g = S.Model("companion_fairy", 64, 64, 301)
    skin = Mat(FAIRY_SKIN, seed=301, scale=1.0, ao=False)
    dress = Mat(FAIRY_DRESS, seed=302, scale=1.2, ao=False)
    dress_l = Mat(FAIRY_DRESS, mid=3, seed=303, scale=1.2, ao=False, alpha=220)
    hair = Mat(FAIRY_HAIR, seed=304, scale=1.0, streak=True, ao=False)
    light = Mat(Ramp("fff8c0", "ffffff", "ffffff"), mid=1, seed=305, ao=False)

    def face(geo, f):
        skin(geo, f)
        fx, fy, w, h = f["north"]                      # 4 x 4: big dark eyes with a sparkle, rosy cheeks, smile
        rect(geo, f, "north", 0, 0, w, 1, FAIRY_HAIR[3])                # fringe
        for ex in (0, w - 1):
            put(geo, f, "north", ex, 1, "2a1a4a")
            put(geo, f, "north", ex, 2, "4a2a7a")
        put(geo, f, "north", 0, 1, "ffffff")
        put(geo, f, "north", w - 1, 1, "ffffff")
        put(geo, f, "north", 1, 3, "e07a8a"); put(geo, f, "north", 2, 3, "e07a8a")

    def skirt(geo, f):
        dress(geo, f)
        fx, fy, w, h = f["north"]
        for x in range(0, w, 2):                       # petal hem
            put(geo, f, "north", x, h - 1, FAIRY_DRESS[4])

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 5, 0), root)
    g.cube(body, (-1.5, 4, -1), (3, 3, 2), dress)                                       # bodice
    g.cube(body, (-2, 1, -1.5), (4, 3, 3), skirt)                                       # petal skirt
    g.cube(body, (-2.5, 0, -2), (5, 1, 4), dress_l)                                     # flared hem
    g.cube(body, (-1, -2, -0.5), (1, 2, 1), skin); g.cube(body, (0, -2, -0.5), (1, 2, 1), skin)   # little legs
    head = g.bone("head", (0, 7, 0), body)
    g.cube(head, (-2, 7, -2), (4, 4, 4), face)
    g.cube(head, (-2, 10, -2), (4, 1, 4), hair, inflate=0.25)                           # hair cap
    g.cube(head, (-1, 11, 0), (2, 2, 2), hair)                                          # bun
    g.cube(head, (-2.5, 7.5, 0), (1, 3, 2), hair); g.cube(head, (1.5, 7.5, 0), (1, 3, 2), hair)   # side locks
    for side, sx in (("right", -1), ("left", 1)):
        arm = g.bone(f"{side}_arm", (2 * sx, 6.5, 0), body)
        g.cube(arm, (2 if sx > 0 else -3, 4, -0.5), (1, 3, 1), skin)
    mote = g.bone("mote", (0, 5, -3), body)
    g.cube(mote, (-1, 4, -4), (2, 2, 2), light)                                         # the light in her hands
    for side, sx in (("right", -1), ("left", 1)):
        up = g.bone(f"{side}_wing", (0.5 * sx, 6, 1), body)
        g.cube(up, (0 if sx > 0 else -9, 6, 1), (9, 7, 0), wing_plane(), rot=(0, -20 * sx, 15 * sx), pivot=(0.5 * sx, 6, 1))
        low = g.bone(f"{side}_wing_low", (0.5 * sx, 5, 1), body)
        g.cube(low, (0 if sx > 0 else -6, 1, 1), (6, 5, 0), wing_plane(), rot=(0, -20 * sx, -20 * sx), pivot=(0.5 * sx, 5, 1))

    F = 0.2
    hover = {"right_wing": {"rotation": osc(F, (0, -35, 0))}, "left_wing": {"rotation": osc(F, (0, 35, 0))},
             "right_wing_low": {"rotation": osc(F, (0, -30, 0), (0, 0, 0), 0.6)},
             "left_wing_low": {"rotation": osc(F, (0, 30, 0), (0, 0, 0), 0.6)},
             "mote": {"position": osc(1.0, (0, 0.5, 0)), "rotation": osc(1.0, (0, 180, 0))}}
    idle = dict(hover)
    idle["body"] = {"position": osc(1.0, (0, 0.8, 0)), "rotation": osc(2.0, (3, 0, 4))}
    idle["right_arm"] = {"rotation": osc(1.0, (-30, 0, -5), (-35, 0, 0))}
    idle["left_arm"] = {"rotation": osc(1.0, (-30, 0, 5), (-35, 0, 0))}
    walk = dict(hover)
    walk["body"] = {"rotation": keys((0, [18, 0, 0]), (1.0, [18, 0, 0])), "position": osc(1.0, (0, 0.5, 0))}
    walk["right_arm"] = {"rotation": keys((0, [40, 0, -20]), (1.0, [40, 0, -20]))}
    walk["left_arm"] = {"rotation": keys((0, [40, 0, 20]), (1.0, [40, 0, 20]))}
    attack = dict(hover)
    attack["right_arm"] = {"rotation": keys((0, [-35, 0, 0]), (0.15, [-150, 0, -15]), (0.35, [-80, 0, 0]), (0.6, [-35, 0, 0]))}
    attack["left_arm"] = {"rotation": keys((0, [-35, 0, 0]), (0.15, [-150, 0, 15]), (0.35, [-80, 0, 0]), (0.6, [-35, 0, 0]))}
    attack["mote"] = {"scale": keys((0, [1, 1, 1]), (0.15, [2.2, 2.2, 2.2]), (0.35, [0.6, 0.6, 0.6]), (0.6, [1, 1, 1])),
                      "position": keys((0, [0, 0, 0]), (0.2, [0, 2, -2]), (0.6, [0, 0, 0]))}
    g.write({"idle": {"loop": True, "animation_length": 2.0, "bones": idle},
             "walk": {"loop": True, "animation_length": 1.0, "bones": walk},
             "attack": {"loop": False, "animation_length": 0.6, "bones": attack}}, bounds=(2, 2))


ASSETS = os.path.join(HERE, "..", "..", "src", "main", "resources", "assets", "kingdom_core")


def copy_model(src, dst, anims):
    """Copies a model and texture under a companion name and builds its idle/walk/attack from src's animations:
    anims maps our name to (source animation name) or to a ready animation dict."""
    geo = json.load(open(os.path.join(ASSETS, "geo", "entity", src + ".geo.json")))
    geo["minecraft:geometry"][0]["description"]["identifier"] = "geometry." + dst
    json.dump(geo, open(me.out("geo", "entity", dst + ".geo.json"), "w"), indent=1)
    shutil.copyfile(os.path.join(ASSETS, "textures", "entity", src + ".png"), me.out("textures", "entity", dst + ".png"))
    have = json.load(open(os.path.join(ASSETS, "animations", "entity", src + ".animation.json")))["animations"]
    out = {}
    for name, a in anims.items():
        out[name] = json.loads(json.dumps(have[a])) if isinstance(a, str) else a
    out["idle"]["loop"] = out["walk"]["loop"] = True
    out["attack"]["loop"] = False
    json.dump({"format_version": "1.8.0", "animations": out}, open(me.out("animations", "entity", dst + ".animation.json"), "w"), indent=1)


def whelp():
    bite = {"loop": False, "animation_length": 0.6, "bones": {
        "neck": {"rotation": keys((0, [0, 0, 0]), (0.15, [-30, 0, 0]), (0.3, [25, 0, 0]), (0.6, [0, 0, 0]))},
        "head": {"rotation": keys((0, [0, 0, 0]), (0.15, [-25, 0, 0]), (0.3, [15, 0, 0]), (0.6, [0, 0, 0]))},
        "right_wing": {"rotation": keys((0, [0, 0, 20]), (0.2, [0, 0, 60]), (0.6, [0, 0, 20]))},
        "left_wing": {"rotation": keys((0, [0, 0, -20]), (0.2, [0, 0, -60]), (0.6, [0, 0, -20]))}}}
    copy_model("mount_cinder_drake", "companion_whelp", {"idle": "fly", "walk": "fly", "attack": bite})


def owl():
    copy_model("beast_sylvan", "companion_owl", {"idle": "fly", "walk": "fly", "attack": "attack"})


ALL = {"wolfhound": wolfhound, "moonwolf": moonwolf, "war_boar": war_boar, "fairy": fairy, "whelp": whelp, "owl": owl}

if __name__ == "__main__":
    for n in sys.argv[1:] or list(ALL):
        ALL[n]()
        print("wrote companion_" + n)
