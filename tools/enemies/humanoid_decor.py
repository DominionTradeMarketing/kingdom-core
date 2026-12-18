"""3D decor for the player-model enemies (round 3 of enemy art): hoods, capes, robes, pauldrons, hair, ears, helmets.

The enemies keep the vanilla player model (walk/attack poses, held weapons, armor) and their painted skin; these
parts ride its bones (client/HumanoidDecor.java). Writes, per enemy id:
  assets/kingdom_core/decor/<id>.json              Bedrock geo, box UV, top bones = player-model part names
  assets/kingdom_core/textures/entity/decor/<id>.png

Coordinates are the Bedrock player model's: y up, feet at 0, front = north (-z). Head cube -4..4 / 24..32 / -4..4,
body -4..4 / 12..24 / -2..2, right arm x -8..-4, left arm 4..8 (y 12..24), legs x -4..0 and 0..4 (y 0..12).
The skin's outer layer sits 0.5 (head) / 0.25 (body, limbs) outside those, so parts start beyond it.
Run: python3 humanoid_decor.py [ids...]   (make_enemies.py runs all of them)
Preview: python3 humanoid_decor.py --preview <id> <out.png> builds a mannequin + decor model for viewer/.
"""
import json
import math
import os
import sys

import make_enemies as me
import sculpt as S
from sculpt import Mat, Ramp, put, rect

PIVOTS = {"head": (0, 24, 0), "body": (0, 24, 0), "right_arm": (-5, 22, 0), "left_arm": (5, 22, 0),
          "right_leg": (-1.9, 12, 0), "left_leg": (1.9, 12, 0)}
ARM_X = {"right_arm": (-8, -4), "left_arm": (4, 8)}


class Decor(S.Model):
    def __init__(self, name, tw=128, th=64, seed=1):
        super().__init__(name, tw, th, seed)
        for b, p in PIVOTS.items():
            self.bone(b, p)

    def cube(self, bone, origin, size, paint, inflate=0, rot=None, pivot=None, mirror=False):
        if any(abs(v - round(v)) > 1e-6 for v in size):
            raise SystemExit(f"{self.name}: decor cube sizes must be whole pixels ({size})")
        super().cube(bone, origin, size, paint, inflate, rot, pivot, mirror)

    def save(self):
        bones = [b for b in self.bones if b["cubes"] or b.get("parent")]
        geo = {"format_version": "1.12.0", "minecraft:geometry": [{
            "description": {"identifier": "geometry.decor." + self.name, "texture_width": self.tw, "texture_height": self.th},
            "bones": bones}]}
        p = me.out("decor", self.name + ".json")
        with open(p, "w") as f:
            json.dump(geo, f, indent=1)
        self.img.save(me.out("textures", "entity", "decor", self.name + ".png"))
        if getattr(self, "glow_img", None) is not None:
            self.glow_img.save(me.out("textures", "entity", "decor", self.name + "_glow.png"))


# ---- part helpers ----------------------------------------------------------------------------------------------

def hood(g, mat, lining, point=0, droop=0):
    """Open-fronted hood around the head (top, sides, back) with a darker lining showing at the rim and an
    optional pointed tip falling back (point = tip length)."""
    def shell(geo, f):
        mat(geo, f)
        fx, fy, w, h = f["north"]
        rect(geo, f, "north", 0, 0, w, h, lining[1])                  # inside of the rim seen from the front
    g.cube("head", (-5, 32.5, -5), (10, 1, 10), mat)                    # crown
    g.cube("head", (-5, 23 - droop, -5), (1, 10 + droop, 10), shell)    # sides fall to the shoulders
    g.cube("head", (4, 23 - droop, -5), (1, 10 + droop, 10), shell)
    g.cube("head", (-4, 23 - droop, 4), (8, 10 + droop, 1), mat)        # back
    g.cube("head", (-4, 32, -5.5), (8, 1, 1), shell)                    # brim over the brow
    if point:
        g.cube("head", (-2, 30, 4.5), (4, 3, point), mat, rot=(-35, 0, 0), pivot=(0, 33, 4.5))


def face_shadow(g, col, eyes=None, eye_y=3):
    """Dark plane over the face (hooded wraiths): only the eyes show."""
    def fn(geo, f):
        for face in ("north", "south"):
            fx, fy, w, h = f[face]
            for y in range(h):
                for x in range(w):
                    geo.img.putpixel((fx + x, fy + y), S.rgba(col) if y < h - 1 or x % 3 else (0, 0, 0, 0))
            if eyes:
                for ex in (1, w - 3):
                    rect(geo, f, face, ex, eye_y, 2, 1, eyes[0])
                    put(geo, f, face, ex + (1 if ex == 1 else 0), eye_y, eyes[1])
    g.cube("head", (-4, 24, -4.7), (8, 8, 0), fn)


def mantle(g, mat, drop=3):
    """Cloth or fur bunched over the shoulders and upper chest/back."""
    g.cube("body", (-4, 24 - drop, -2.5), (8, drop, 5), mat, inflate=0.3)


def cape(g, mat, length=18, width=8, flare=6):
    """Cloak hanging from the shoulders down the back, ragged at the hem, tilted out a little."""
    g.cube("body", (-width / 2, 24 - length, 2.7), (width, length, 0), mat, rot=(flare, 0, 0), pivot=(0, 24, 2.7))


def skirt(g, mat, length=10, top=13):
    """Robe skirt: ragged planes round the legs (front, back, sides), hanging from the waist on the body bone."""
    g.cube("body", (-4.5, top - length, -2.8), (9, length, 0), mat, rot=(-6, 0, 0), pivot=(0, top, -2.8))
    g.cube("body", (-4.5, top - length, 2.8), (9, length, 0), mat, rot=(8, 0, 0), pivot=(0, top, 2.8))
    for sx in (-1, 1):
        g.cube("body", (4.6 * sx, top - length, -2.5), (0, length, 5), mat, rot=(0, 0, -6 * sx), pivot=(4.6 * sx, top, 0))


def pauldrons(g, mat, rim=None, h=3, extra=0):
    """Shoulder guards over both arms (a raised plate plus a rim)."""
    for arm, (x0, x1) in ARM_X.items():
        g.cube(arm, (x0 - 0.75, 24 - h + 0.5, -2.75), (5 + extra, h, 5 + extra), mat, inflate=0.1)
        if rim:
            g.cube(arm, (x0 - 1, 24 - h, -3), (6, 1, 6), rim)


def ears(g, mat, length=3, lift=20):
    """Pointed elf/goblin ears sticking out and up from the sides of the head."""
    for sx in (-1, 1):
        g.cube("head", (4.5 * sx - (0 if sx > 0 else length), 27, -1), (length, 2, 1), mat,
               rot=(0, 15 * sx, lift * sx), pivot=(4.5 * sx, 27.5, -0.5))


def hair_back(g, mat, length=10, cap=True, locks=0):
    """Hair: a cap over the crown, a ragged curtain down the back and optional side locks."""
    if cap:
        g.cube("head", (-4.5, 31.5, -4.5), (9, 1, 9), mat, inflate=0.1)
    g.cube("head", (-4.5, 32 - length, 4.7), (9, length, 0), mat)
    for sx in (-1, 1) if locks else ():
        g.cube("head", (4.7 * sx, 32 - locks, -3), (0, locks, 7), mat)


def strips(g, bone, mat, xs, y, length, z=-2.4, w=1):
    """Hanging strips (bandages, rags, moss) on a bone at the given x positions."""
    for i, x in enumerate(xs):
        g.cube(bone, (x, y - length - (i % 2), z), (w, length + (i % 2), 0), mat)


# ---- palettes ----------------------------------------------------------------------------------------------------

LEAF_CLOTH = Ramp("1c2e16", "2a4220", "3c5a2c", "52763a", "6c924a", "8aac5e")
BARK = Ramp("2a1a10", "3e2a1a", "5a3e26", "765636", "94704a", "b48e64")
GOLD = Ramp("5a4012", "7c5a1a", "a07a26", "c49c38", "e0c050")
VIOLET = Ramp("1a1024", "281836", "3a224c", "4e3064", "68427e")
WHITE_HAIR = Ramp("8a8a96", "a8a8b4", "c4c4ce", "dcdce4", "f0f0f4")
BLACK_HAIR = Ramp("0a0a0e", "141418", "1e1e24", "2a2a32", "383842")
CRIMSON = Ramp("2a0608", "44090e", "640e16", "86182a", "a82838", "c44050")
RAG = Ramp("1e1a16", "2e2822", "403830", "544a40", "6a5e50")
LEATHER = Ramp("2a1a10", "3e2818", "563822", "6e4a2e", "8a5e3a", "a8764a")
GOBLIN = Ramp("24361a", "345026", "466a32", "5c8640", "76a050")
IRON = Ramp("1c1c20", "2e2e34", "44444c", "5c5c66", "787882", "9a9aa4")
RUST = Ramp("3a1a0e", "5a2a14", "7a3c1c", "9a5428", "b46e38")
BONE = Ramp("6a6458", "8a8270", "aaa08a", "c8bea4", "e2d8c0")
SHADOW = Ramp("08080a", "101014", "18181e", "222228", "2e2e36")
BANDAGE = Ramp("7a6a4c", "9a8862", "b8a67c", "d2c296", "e6d8b0")
GHOST_W = Ramp("7a90a8", "98aec4", "b8cce0", "d4e4f2", "ecf6ff")
ICE = Ramp("4a7aa8", "6a9cc8", "8ec0e4", "b4dcf4", "d8f0ff")
MOSS = Ramp("1e2a12", "2c3c1a", "3e5224", "546c30", "6c8840")


def M(ramp, mid=2, seed=1, **kw):
    return Mat(ramp, mid=mid, seed=seed, scale=1.3, **kw)


def rag(ramp, mid=2, seed=1, var=3, holes=0.0):
    return S.ragged_plane(M(ramp, mid, seed, ao=False), var=var, holes=holes, seed=seed)


# ---- the enemies -------------------------------------------------------------------------------------------------

def greenwood_archer():
    """Leaf-green hood with a pointed tip, cowl on the shoulders, quiver of arrows on the back."""
    g = Decor("greenwood_archer", seed=11)
    hood(g, M(LEAF_CLOTH, 3, 11), LEAF_CLOTH, point=4)
    mantle(g, M(LEAF_CLOTH, 2, 12))
    g.cube("body", (-3.5, 12, 2.6), (3, 10, 3), M(LEATHER, 2, 13), rot=(0, 0, -22), pivot=(-2, 17, 4))   # quiver
    for i, x in enumerate((-3.5, -2.5, -1.5)):
        g.cube("body", (x, 22 + i % 2, 4), (1, 3, 0), M(Ramp("c8c0b0", "e0d8c8", "f4ecdc"), 1, 14), rot=(0, 0, -22), pivot=(-2, 17, 4))
    g.save()


def greenwood_warden():
    """Bark armour (pauldrons with gold rims, chest plate), leafy tufts on the shoulders, elf ears, golden hair."""
    g = Decor("greenwood_warden", seed=21)
    pauldrons(g, M(BARK, 3, 21), rim=M(GOLD, 3, 22))
    g.cube("body", (-4, 15, -3), (8, 8, 1), M(BARK, 3, 23))                                   # chest plate
    g.cube("body", (-1, 17, -3.5), (2, 2, 1), M(GOLD, 4, 24))                                 # leaf brooch
    for arm, (x0, x1) in ARM_X.items():
        g.tuft(arm, ((x0 + x1) / 2, 24, 0), 5, 3, S.blades(LEAF_CLOTH, seed=5, density=0.8))
    ears(g, M(Ramp("c89a78", "dcb08c", "ecc6a2", "f6dcbc"), 2, 25), length=3)
    hair_back(g, M(Ramp("8a6a1a", "b08a28", "d0aa40", "e8c860", "f6e090"), 3, 26), length=7)
    strips(g, "body", rag(LEAF_CLOTH, 3, 27, var=2), [-3, -1, 1, 3], 13, 5)                  # leafy tassets
    g.save()


def duskblade():
    """Long white hair falling over the shoulders, a violet scarf/cowl and ragged sash ends."""
    g = Decor("duskblade", seed=31)
    hair_back(g, M(WHITE_HAIR, 3, 31), length=14, locks=8)
    g.cube("head", (-4.5, 29, -4.6), (9, 3, 0), rag(WHITE_HAIR, 3, 32, var=2))               # fringe
    mantle(g, M(VIOLET, 3, 33), drop=4)
    strips(g, "body", rag(VIOLET, 2, 34, var=2), [2, 3], 12, 7, z=-2.5)
    g.save()


def vampire_noble():
    """Crimson cape with a black outside and a tall stiff collar, slicked black hair with a widow's peak."""
    g = Decor("vampire_noble", seed=41)
    cape(g, rag(CRIMSON, 2, 41, var=4), length=21, width=10, flare=8)
    g.cube("body", (-5, 23, 2.3), (10, 7, 0), M(CRIMSON, 1, 42), rot=(-18, 0, 0), pivot=(0, 23, 2.3))     # collar back
    for sx in (-1, 1):
        g.cube("body", (5 * sx, 23, -1.5), (0, 6, 4), M(CRIMSON, 1, 43), rot=(0, 0, 12 * sx), pivot=(5 * sx, 23, 0))
    g.cube("head", (-4.5, 31.5, -4.5), (9, 1, 9), M(BLACK_HAIR, 3, 44), inflate=0.1)
    g.cube("head", (-1, 30.5, -4.7), (2, 1, 0), M(BLACK_HAIR, 3, 45))                        # widow's peak
    g.save()


def bloodthrall():
    """Torn rags hanging off the body and arms, matted hair and a ring of keys at the belt."""
    g = Decor("bloodthrall", seed=51)
    hair_back(g, M(BLACK_HAIR, 2, 51), length=6, locks=4)
    strips(g, "body", rag(RAG, 2, 52, var=3), [-4, -2, 1, 3], 13, 6)
    strips(g, "body", rag(RAG, 1, 53, var=3), [-4, -1, 2], 13, 6, z=2.4)
    for arm, (x0, x1) in ARM_X.items():
        strips(g, arm, rag(RAG, 2, 54, var=2), [x0, x0 + 2], 16, 4, z=-2.4)
    g.cube("body", (2.5, 9, -2.8), (2, 3, 0), M(IRON, 4, 55))                                # keys
    g.save()


def road_bandit():
    """Brown hood, red scarf over the mouth, short shoulder cloak and a coin pouch."""
    g = Decor("road_bandit", seed=61)
    hood(g, M(LEATHER, 3, 61), LEATHER, point=3)
    g.cube("head", (-4.5, 24, -4.8), (9, 4, 1), M(CRIMSON, 3, 62))                           # scarf mask
    cape(g, rag(LEATHER, 2, 63, var=3), length=10, width=9, flare=10)
    mantle(g, M(LEATHER, 2, 64), drop=2)
    g.cube("body", (1, 10, -3), (3, 3, 2), M(Ramp("4a3418", "6a4c24", "8a6830", "a88440"), 2, 65))   # coin pouch
    g.save()


def tunnel_goblin():
    """Big pointy ears, a dented miner's helmet with a glowing lamp, and a loot sack on the back."""
    g = Decor("tunnel_goblin", seed=71)
    ears(g, M(GOBLIN, 3, 71), length=5, lift=25)
    g.cube("head", (-4.5, 30, -4.5), (9, 3, 9), M(IRON, 3, 72), inflate=0.2)                 # helmet dome
    g.cube("head", (-5.5, 30, -5.5), (11, 1, 11), M(IRON, 2, 73))                            # brim
    g.cube("head", (-1, 31, -5.2), (2, 2, 1), lambda geo, f: (M(Ramp("e8b030", "ffd860", "fff4b0", "ffffff"), 2, 74)(geo, f)))   # lamp
    g.cube("body", (-3, 13, 2.3), (6, 8, 4), M(Ramp("4a3418", "6a4c24", "8a6830", "a88440", "c0a058"), 2, 75), rot=(-8, 0, 6), pivot=(0, 21, 3))
    g.save()


def carrion_ghoul():
    """Long hooked bone claws past the hands, a ridge of spine knobs and lank grey hair."""
    g = Decor("carrion_ghoul", seed=81)
    claw = M(BONE, 3, 81)
    for arm, (x0, x1) in ARM_X.items():
        for i, dx in enumerate((0.5, 1.5, 2.5)):
            g.cube(arm, (x0 + dx, 8, -1.5 + i), (1, 4, 1), claw, rot=(-25, 0, 0), pivot=(x0 + dx + 0.5, 12, -1 + i))
    for y in (14, 17, 20, 23):
        g.cube("body", (-1, y, 2.2), (2, 2, 1), M(BONE, 2, 82))
    hair_back(g, rag(Ramp("4a4a44", "62625a", "7a7a70", "929286"), 2, 83, var=3), length=7, cap=False, locks=5)
    g.save()


def bog_crone():
    """Big mossy hood with a drooping tip, hooked nose, wild white hair, shawl and a ragged robe skirt."""
    g = Decor("bog_crone", seed=91)
    hood(g, M(MOSS, 2, 91), MOSS, point=6, droop=2)
    g.cube("head", (-0.5, 26, -6), (1, 3, 2), M(Ramp("6a7a52", "84946a", "a0ae84", "b8c49c"), 2, 92), rot=(-20, 0, 0), pivot=(0, 28, -4.5))
    for sx in (-1, 1):
        g.cube("head", (3.6 * sx, 22, -4.4), (0, 7, 3), rag(WHITE_HAIR, 2, 93, var=3))      # hair spilling out
    g.cube("body", (-5, 17, -3), (10, 7, 0), rag(MOSS, 3, 94, var=3))                        # shawl front
    g.cube("body", (-5, 15, 3), (10, 9, 0), rag(MOSS, 2, 95, var=3))                         # shawl back
    skirt(g, rag(Ramp("14140e", "202018", "2e2e24", "3e3e30", "505040"), 2, 96, var=3), length=12)
    g.save()


def grave_knight():
    """Rusted great helm with a visor slit and red eyes, rusted pauldrons and a torn tabard front and back."""
    g = Decor("grave_knight", seed=101)

    def helm(geo, f):
        M(IRON, 3, 101)(geo, f)
        fx, fy, w, h = f["north"]
        rect(geo, f, "north", 1, 3, w - 2, 1, "0a0606")                                     # visor slit
        put(geo, f, "north", 2, 3, "ff2a1a"); put(geo, f, "north", w - 3, 3, "ff2a1a")
        rect(geo, f, "north", w // 2, 4, 1, h - 5, IRON[1])                                  # nose guard
        for face in ("north", "east", "west", "south"):
            fx, fy, w, h = f[face]
            for x in range(w):
                if (x * 7 + face.__len__()) % 5 == 0:
                    put(geo, f, face, x, h - 1, RUST[2])
    g.cube("head", (-4.5, 23.5, -4.5), (9, 9, 9), helm, inflate=0.2)
    g.cube("head", (-0.5, 32.5, -3), (1, 2, 6), M(RUST, 3, 102))                            # crest ridge
    pauldrons(g, M(IRON, 3, 103), rim=M(RUST, 2, 104), h=4)
    g.cube("body", (-3, 2, -2.7), (6, 13, 0), rag(Ramp("1a1418", "2a2028", "3a2c38", "4a3a48"), 2, 105, var=3))
    g.cube("body", (-3, 4, 2.7), (6, 11, 0), rag(Ramp("1a1418", "2a2028", "3a2c38", "4a3a48"), 1, 106, var=3))
    g.save()


def bone_caller():
    """Deep black hood with only green eyes glowing inside, robe skirt, and a little skull on the shoulder."""
    g = Decor("bone_caller", seed=111)
    hood(g, M(SHADOW, 3, 111), SHADOW, point=5, droop=1)
    face_shadow(g, "08080a", eyes=("3aff4a", "d0ffd0"))
    mantle(g, M(SHADOW, 2, 112), drop=3)
    skirt(g, rag(SHADOW, 2, 113, var=3), length=12)
    g.cube("left_arm", (4.5, 24, -1.5), (3, 3, 3), M(BONE, 3, 114))                         # shoulder skull
    g.save()


def sun_cursed():
    """Loose bandage strips trailing off the arms, body and head, with embers smouldering in the wraps."""
    g = Decor("sun_cursed", seed=121)
    band = rag(BANDAGE, 3, 121, var=2)
    for arm, (x0, x1) in ARM_X.items():
        strips(g, arm, band, [x0 + 0.5, x0 + 2.5], 14, 5)
    strips(g, "body", band, [-3.5, 0.5, 2.5], 13, 6)
    g.cube("head", (-4.5, 26, 4.6), (2, 6, 0), band)                                       # trailing head wrap
    ember = M(Ramp("a02a08", "e05a10", "ff9a30", "ffd470"), 2, 122)
    for bone, pos in (("body", (-3, 19, -2.6)), ("body", (2, 15, -2.6)), ("right_arm", (-7.5, 18, -2.4)), ("left_arm", (5.5, 15, -2.4))):
        g.cube(bone, pos, (1, 1, 1), ember)
    g.save()


def wailing_banshee():
    """Long pale hair streaming down the back and around the face, and a flowing ragged gown below the waist."""
    g = Decor("wailing_banshee", seed=131)
    hair_back(g, rag(GHOST_W, 3, 131, var=4), length=16, locks=10)
    skirt(g, rag(GHOST_W, 3, 132, var=4, holes=0.06), length=13)
    for arm, (x0, x1) in ARM_X.items():
        strips(g, arm, rag(GHOST_W, 2, 133, var=3), [x0, x0 + 2], 14, 6)                 # trailing sleeves
    g.save()


def blizzard_wraith():
    """Pointed snow-white hood with a dark face and icy blue eyes, tattered robe and ice shards on the shoulders."""
    g = Decor("blizzard_wraith", seed=141)
    hood(g, M(GHOST_W, 3, 141), GHOST_W, point=6, droop=1)
    face_shadow(g, "141c28", eyes=("6ac8ff", "e8f8ff"))
    skirt(g, rag(GHOST_W, 3, 142, var=4, holes=0.05), length=12)
    shard = M(ICE, 3, 143)
    for arm, (x0, x1) in ARM_X.items():
        sx = 1 if x0 > 0 else -1
        g.cube(arm, ((x0 + x1) / 2 - 0.5, 24, -0.5), (1, 4, 1), shard, rot=(0, 0, -20 * sx), pivot=((x0 + x1) / 2, 24, 0))
        g.cube(arm, ((x0 + x1) / 2 + 0.5 * sx - 0.5, 24, 1), (1, 3, 1), shard, rot=(15, 0, -35 * sx), pivot=((x0 + x1) / 2, 24, 1.5))
    g.save()


# ---- rare bosses (player-model ones): bigger, darker silhouettes and glowing eyes ------------------------------

OBSIDIAN = Ramp("08060c", "120e1a", "1e1828", "2c2438", "3e3450", "5a4c70")
SILVER = Ramp("4a4a56", "6e6e7c", "9696a4", "bcbcc8", "e0e0ea")
BLOOD = Ramp("3a0004", "6a0008", "a00c14", "e02030", "ff6070")
DUSK = Ramp("120a1c", "1e122e", "2c1a44", "3e265c", "543478", "6e4896")
DUSK_GLOW = Ramp("5a2a9a", "8a50d8", "b080f0", "d8b8ff", "f4ecff")


def glow_eyes(g, skin_id, test):
    """Glowing planes over the eye pixels painted on the skin's face (found by colour), just in front of the hat layer."""
    from PIL import Image
    skin = Image.open(me.out("textures", "entity", "enemy", skin_id + ".png")).convert("RGBA")
    for j in range(8):
        for i in range(8):
            c = skin.getpixel((8 + i, 8 + j))
            if c[3] and test(c):
                col = "%02x%02x%02x" % c[:3]
                g.cube("head", (-4 + i, 31 - j, -4.6), (1, 1, 0), g.glowing(lambda geo, f, col=col: [rect(geo, f, k, 0, 0, 1, 1, col) for k in f]))


def bat_wing(g, ramp, rib, sx, seed, span=9, drop=20):
    """One bat-wing half of a cape: a membrane plane fanned out from the shoulder blade with dark finger ribs and a
    scalloped hem."""
    def fn(geo, f):
        M(ramp, 2, seed, ao=False)(geo, f)
        for face in ("north", "south"):
            fx, fy, w, h = f[face]
            for y in range(h):
                for x in range(w):
                    # scallops: three bites out of the hem, deeper between the ribs
                    bite = round(1.5 - 1.5 * math.cos(2 * math.pi * x / (w / 3)))
                    if y >= h - max(0, bite):
                        geo.img.putpixel((fx + x, fy + y), (0, 0, 0, 0))
            for k in range(3):                                   # finger ribs from the top inner corner
                for y in range(h - 2):
                    x = (k * w // 3 + w // 3) * y // max(1, h) if face == "north" else w - 1 - (k * w // 3 + w // 3) * y // max(1, h)
                    if 0 <= x < w:
                        geo.img.putpixel((fx + x, fy + y), S.rgba(rib))
    g.cube("body", (0 if sx > 0 else -span, 29 - drop, 2.8), (span, drop, 0), fn,
           rot=(8, -38 * sx, -8 * sx), pivot=(0, 24, 2.8))


def crimson_countess(name="crimson_countess"):
    """Vampire queen: a fan collar rising behind the head, spiked silver crown with a blood gem, a great bat-wing cape
    and a wide ball-gown skirt. Eyes and gem glow red in the dark."""
    g = Decor(name, seed=151)
    for i, (a, h) in enumerate(((-34, 11), (-14, 13), (0, 14), (14, 13), (34, 11))):        # fan collar, 5 blades
        g.cube("body", (-1.5, 23, 2.4), (3, h, 0), rag(CRIMSON, 2 + (i % 2), 151 + i, var=2),
               rot=(-14, 0, a), pivot=(0, 23, 2.4))
    for sx in (-1, 1):
        g.cube("body", (4.8 * sx, 22, -2), (0, 7, 4), M(BLACK_HAIR, 3, 157), rot=(0, 0, 16 * sx), pivot=(4.8 * sx, 22, 0))
    crown = M(SILVER, 3, 158)
    g.cube("head", (-4.5, 32, -4.5), (9, 1, 9), crown)
    for x, h in ((-4, 2), (-2, 3), (0, 4), (2, 3), (4, 2)):                                 # spikes on the front
        g.cube("head", (x - 0.5, 33, -4.5), (1, h, 1), crown)
    g.cube("head", (-0.5, 33, -4.8), (1, 1, 1), g.glowing(M(BLOOD, 3, 159)))                 # blood gem
    hair_back(g, M(BLACK_HAIR, 2, 160), length=14, cap=False, locks=6)
    for sx in (-1, 1):
        bat_wing(g, CRIMSON, "120206", sx, 161 + sx, span=13, drop=27)
    gown = rag(Ramp("0a0a0e", "141418", "2a0608", "44090e", "640e16"), 3, 163, var=2)
    for sx, z, rx in ((0, -3.2, -12), (0, 3.2, 14)):
        g.cube("body", (-6, 0, z), (12, 13, 0), gown, rot=(rx, 0, 0), pivot=(0, 13, z))
    for sx in (-1, 1):
        g.cube("body", (5.2 * sx, 0, -3), (0, 13, 6), gown, rot=(0, 0, -14 * sx), pivot=(5.2 * sx, 13, 0))
    glow_eyes(g, "crimson_countess", lambda c: c[0] > 140 and c[1] < 80 and c[2] < 90)
    g.save()


def ilvrae(name="ilvrae"):
    """The Dusk Matriarch: a tall jagged obsidian crown with a violet heart-gem, long white hair, spiked obsidian
    shoulders, a dusk-violet shroud and a long trailing robe. Gem, trim runes and eyes glow."""
    g = Decor(name, seed=171)
    crown = M(OBSIDIAN, 3, 171)
    g.cube("head", (-4.5, 32, -4.5), (9, 1, 9), crown, inflate=0.15)
    for i, (x, z, h, rz) in enumerate(((-4, -4, 5, 12), (-1, -4.5, 7, 0), (3, -4, 5, -12), (-4.2, 0, 4, 20),
                                       (3.2, 0, 4, -20), (-1, 3.5, 5, 0))):
        g.cube("head", (x, 32.5, z), (1 if i % 3 else 2, h, 1), crown, rot=(0, 0, rz), pivot=(x + 0.5, 33, z + 0.5))
    g.cube("head", (-0.5, 32.5, -5.2), (1, 2, 1), g.glowing(M(DUSK_GLOW, 3, 172)))         # heart-gem
    hair_back(g, rag(WHITE_HAIR, 3, 173, var=3), length=18, cap=False, locks=9)
    spike = M(OBSIDIAN, 3, 174)
    for arm, (x0, x1) in ARM_X.items():
        sx = 1 if x0 > 0 else -1
        g.cube(arm, (x0 - 0.75, 21.5, -2.75), (5, 3, 5), M(DUSK, 2, 175), inflate=0.1)
        for k, (dz, h, a) in enumerate(((-1.5, 5, 25), (0, 7, 35), (1.5, 5, 45))):
            g.cube(arm, ((x0 + x1) / 2 - 0.5, 24, dz - 0.5), (1, h, 1), spike, rot=(dz * 8, 0, -a * sx),
                   pivot=((x0 + x1) / 2, 24, dz))
    def shroud(geo, f):
        rag(DUSK, 2, 176, var=4)(geo, f)
        for face in ("north", "south"):
            fx, fy, w, h = f[face]
            for x in range(1, w - 1, 3):                                                       # trim runes
                if geo.img.getpixel((fx + x, fy + 1))[3]:
                    put(geo, f, face, x, 1, DUSK_GLOW[2])
    g.cube("body", (-5, 0, 3), (10, 24, 0), shroud, rot=(9, 0, 0), pivot=(0, 24, 3))        # shroud down the back
    trim = M(DUSK_GLOW, 2, 177)
    for sx in (-1, 1):
        g.cube("body", (1.2 * sx - 0.5, 12, -2.7), (1, 11, 0), g.glowing(trim))              # glowing robe seams
    skirt(g, rag(DUSK, 2, 178, var=3), length=13)
    glow_eyes(g, "ilvrae", lambda c: c[0] > 150 and c[1] < 90 and c[2] < 120)
    g.save()


def countess_mirror():
    crimson_countess("countess_mirror")


def ilvrae_shade():
    ilvrae("ilvrae_shade")


ALL = ["greenwood_archer", "greenwood_warden", "duskblade", "vampire_noble", "bloodthrall", "road_bandit",
       "tunnel_goblin", "carrion_ghoul", "bog_crone", "grave_knight", "bone_caller", "sun_cursed",
       "wailing_banshee", "blizzard_wraith", "crimson_countess", "countess_mirror", "ilvrae", "ilvrae_shade"]


def make_all():
    for n in ALL:
        globals()[n]()


def preview(name, assets_out):
    """A mannequin (player-model cubes with the enemy's skin) plus the decor in one GeckoLib-style model, for the
    viewer: assets_out/geo/entity/<name>.geo.json + textures/entity/<name>.png."""
    from PIL import Image
    globals()[name]()
    geo = json.load(open(me.out("decor", name + ".json")))
    dimg = Image.open(me.out("textures", "entity", "decor", name + ".png"))
    skin = Image.open(me.out("textures", "entity", "enemy", name + ".png")).convert("RGBA")
    tw, th = dimg.size
    tex = Image.new("RGBA", (tw, th + 64))
    tex.paste(dimg, (0, 0)); tex.paste(skin, (0, th))
    g = geo["minecraft:geometry"][0]
    g["description"]["texture_height"] = th + 64
    body = {"head": [((-4, 24, -4), (8, 8, 8), (0, 0), 0), ((-4, 24, -4), (8, 8, 8), (32, 0), 0.5)],
            "body": [((-4, 12, -2), (8, 12, 4), (16, 16), 0), ((-4, 12, -2), (8, 12, 4), (16, 32), 0.25)],
            "right_arm": [((-8, 12, -2), (4, 12, 4), (40, 16), 0), ((-8, 12, -2), (4, 12, 4), (40, 32), 0.25)],
            "left_arm": [((4, 12, -2), (4, 12, 4), (32, 48), 0), ((4, 12, -2), (4, 12, 4), (48, 48), 0.25)],
            "right_leg": [((-4, 0, -2), (4, 12, 4), (0, 16), 0), ((-4, 0, -2), (4, 12, 4), (0, 32), 0.25)],
            "left_leg": [((0, 0, -2), (4, 12, 4), (16, 48), 0), ((0, 0, -2), (4, 12, 4), (0, 48), 0.25)]}
    have = {b["name"] for b in g["bones"]}
    for b, p in PIVOTS.items():
        if b not in have:
            g["bones"].append({"name": b, "pivot": list(p), "cubes": []})
    for b in g["bones"]:
        for o, s, uv, inf in body.get(b["name"], []):
            c = {"origin": list(o), "size": list(s), "uv": [uv[0], uv[1] + th]}
            if inf:
                c["inflate"] = inf
            b["cubes"].insert(0, c)
    os.makedirs(os.path.join(assets_out, "geo", "entity"), exist_ok=True)
    os.makedirs(os.path.join(assets_out, "textures", "entity"), exist_ok=True)
    json.dump(geo, open(os.path.join(assets_out, "geo", "entity", name + ".geo.json"), "w"))
    tex.save(os.path.join(assets_out, "textures", "entity", name + ".png"))


if __name__ == "__main__":
    if sys.argv[1:2] == ["--preview"]:
        for n in sys.argv[3:]:
            preview(n, sys.argv[2])
    else:
        for n in sys.argv[1:] or ALL:
            globals()[n]()
            print("wrote decor", n)
