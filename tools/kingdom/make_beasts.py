"""Roost beasts, one per theme, after the person's Gemini art (project file kingdoms/concept/35-roost-beasts):
stone Griffin, dread Crimson Drake, sylvan Moss Owl, dwarven Clockwork Hawk, arcane Crystal Dragon.

  python3 tools/kingdom/make_beasts.py

Writes GeckoLib files into src/main/resources/assets/kingdom_core/:
  geo/entity/beast_<theme>.geo.json, animations/entity/beast_<theme>.animation.json, textures/entity/beast_<theme>.png

Every beast has the same bones (root, body, neck, head, right_wing, left_wing, tail, legs) and the same three
animations: idle (perched, wings folded, breathing), fly (wing beats, legs tucked) and attack (a diving claw strike).
"""
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "enemies"))
sys.path.insert(0, os.path.join(HERE, "..", "skins"))
from make_enemies import Geo, swing, keyframes  # noqa: E402
from make_skins import hexc  # noqa: E402
from make_captains import solid, detail, px  # noqa: E402


def eyes(color, pupil="101010", gap=2, y=2, size=2):
    """Two eyes on a front face."""
    def fn(geo, r):
        x, y0, w, h = r
        left = x + max(0, w // 2 - gap // 2 - size)
        right = x + min(w - size, w // 2 + gap // 2 + (gap % 2))
        for ex in (left, right):
            geo.fill((ex, y0 + y, size, size), hexc(color), 0)
            px(geo, ex + size // 2, y0 + y + size // 2, pupil)
    return fn


def stripes(color, every=3, vertical=False):
    def fn(geo, r):
        x, y, w, h = r
        if vertical:
            for i in range(x, x + w, every):
                geo.fill((i, y, 1, h), hexc(color), 0.05)
        else:
            for j in range(y, y + h, every):
                geo.fill((x, j, w, 1), hexc(color), 0.05)
    return fn


def tips(color, n=4):
    """Pale feather tips along the bottom edge of a face."""
    def fn(geo, r):
        x, y, w, h = r
        for i in range(x, x + w, 2):
            geo.fill((i, y + h - n, 1, n), hexc(color), 0.05)
    return fn


def wing_faces(base, dark, tip, membrane=False, glow=None):
    """A thin wing slab: feathers (pale tips) or a bat membrane with bony fingers."""
    def fn(geo, f):
        solid(base, dark, n=4)(geo, f)
        for name in ("top", "bottom"):
            x, y, w, h = f[name]
            if membrane:
                for i in range(x, x + w, 5):
                    geo.fill((i, y, 1, h), hexc(tip), 0.05)
            else:
                geo.fill((x, y + h - max(2, h // 3), w, max(2, h // 3)), hexc(tip), 0.1)
                for i in range(x, x + w, 2):
                    geo.fill((i, y, 1, h), hexc(dark), 0.15)
            if glow:
                geo.speckle((x, y, w, h), hexc(glow), max(1, w * h // 18))
    return fn


def build(name, seed, *, body, belly, dark, head_c, beak=None, eye="ffd020", wing=None, wing_dark=None,
          wing_tip=None, membrane=False, legs4=True, leg_c=None, claw="d8b040", tail="long", horns=None,
          spines=None, glow=None, gears=None, tuft=None, leafy=None, chest_glow=None, size=1.0):
    g = Geo(name, 256, 256, seed)
    S = size
    wing = wing or body
    wing_dark = wing_dark or dark
    wing_tip = wing_tip or belly
    leg_c = leg_c or body
    skin = solid(body, dark, glow or None, n=5)
    if leafy:
        base_skin = skin

        def skin(geo, f):
            base_skin(geo, f)
            for nm in ("north", "south", "east", "west", "top"):
                geo.speckle(f[nm], hexc(leafy), max(2, f[nm][2] * f[nm][3] // 10))
    if gears:
        base_skin2 = skin

        def skin(geo, f):
            base_skin2(geo, f)
            for nm in ("east", "west"):
                x, y, w, h = f[nm]
                cx, cy = x + w // 2, y + h // 2
                for a in range(0, 360, 30):
                    px(geo, cx + round(2 * math.cos(math.radians(a))), cy + round(2 * math.sin(math.radians(a))), gears)
                px(geo, cx, cy, "3a2a1a")
    root = g.bone("root", (0, 0, 0))
    leg_h = round(7 * S) if legs4 else round(5 * S)
    bw, bh, bl = round(10 * S), round(9 * S), round(18 * S) if legs4 else round(10 * S)
    by = leg_h
    body_b = g.bone("body", (0, by + bh / 2, 0), root)
    z0 = -bl / 2
    chest = None
    if chest_glow:
        def chest(geo, r):
            x, y, w, h = r
            geo.fill((x + w // 2 - 2, y + h // 2 - 1, 4, 3), hexc(chest_glow), 0.05)
    g.cube(body_b, (-bw / 2, by, z0), (bw, bh, bl), detail(skin, front=chest, top=stripes(dark, 4) if not leafy else None))
    g.cube(body_b, (-bw / 2 + 1, by - 0.5, z0 + 1), (bw - 2, 1, bl - 2), solid(belly, belly), 0)      # belly
    # neck and head at the front (-z)
    if legs4:
        neck = g.bone("neck", (0, by + bh - 2, z0 + 2), body_b, rotation=(-25, 0, 0))
        g.cube(neck, (-2.5 * S, by + bh - 3, z0 - 5 * S), (round(5 * S), round(9 * S), round(5 * S)), solid(head_c if beak else body, dark), 0)
        hy = by + bh + 4 * S
        hz = z0 - 6 * S
    else:
        neck = g.bone("neck", (0, by + bh, 0), body_b)
        hy = by + bh
        hz = -bl / 2 + 1
    head = g.bone("head", (0, hy, hz), neck)
    hw = round((8 if beak and not legs4 else 6) * S)
    hh = round((8 if beak and not legs4 else 6) * S)
    hd = round(7 * S)
    g.cube(head, (-hw / 2, hy, hz - hd / 2), (hw, hh, hd), detail(solid(head_c, dark if not beak else belly), front=eyes(eye, y=max(1, hh // 3))))
    if beak:
        g.cube(head, (-1, hy + hh / 3 - 1, hz - hd / 2 - 3), (2, 3, 3), solid(beak, beak), 0)
        g.cube(head, (-1, hy + hh / 3 - 2, hz - hd / 2 - 3), (2, 1, 1), solid(beak, beak), 0)
    else:
        # snout with teeth
        g.cube(head, (-2.5 * S, hy, hz - hd / 2 - 5 * S), (round(5 * S), round(3 * S), round(5 * S)),
               detail(solid(head_c, dark), front=stripes("f0e8d0", 2, vertical=True)), 0)
    if horns:
        for s in (-1, 1):
            hb = g.bone(("right" if s < 0 else "left") + "_horn", (s * hw / 2, hy + hh, hz), head, rotation=(35, 0, s * -15))
            g.cube(hb, (s * hw / 2 - 1, hy + hh, hz), (2, round(5 * S), 2), solid(horns, horns), 0)
    if tuft:
        for s in (-1, 1):
            g.cube(head, (s * (hw / 2 - 1) - 1, hy + hh, hz), (2, 2, 1), solid(tuft, tuft), 0)
    # wings from the shoulders
    span = round(22 * S)
    wd = round(12 * S) if legs4 else round(10 * S)
    for side, nm in ((-1, "right_wing"), (1, "left_wing")):
        wb = g.bone(nm, (side * bw / 2, by + bh - 1, z0 + (5 * S if legs4 else 2)), body_b)
        x0 = side * bw / 2 - (span if side < 0 else 0)
        g.cube(wb, (x0, by + bh - 1.5, z0 + (5 * S if legs4 else 2) - 1), (span, 1, wd), wing_faces(wing, wing_dark, wing_tip, membrane, glow))
        g.cube(wb, (x0 + (span - 4 if side > 0 else 0), by + bh - 2, z0 + (5 * S if legs4 else 2) - 1), (4, 2, 2), solid(wing_dark, wing_dark), 0)
    # tail at the back (+z)
    tb = g.bone("tail", (0, by + bh - 3, -z0), body_b, rotation=(-15, 0, 0))
    if tail == "long":
        g.cube(tb, (-2 * S, by + bh - 5, -z0), (round(4 * S), round(4 * S), round(16 * S)), detail(skin, top=stripes(spines or dark, 2, True)))
        g.cube(tb, (-1.5, by + bh - 4.5, -z0 + 16 * S), (3, 3, round(8 * S)), solid(body, dark), 0)
        if tuft and legs4:
            g.cube(tb, (-2, by + bh - 6, -z0 + 23 * S), (4, 4, 4), solid(tuft, tuft), 0)
    else:
        g.cube(tb, (-bw / 2 + 1, by + bh - 3, -z0), (bw - 2, 1, round(9 * S)), wing_faces(wing, wing_dark, wing_tip, False, glow))
    if spines:
        for i in range(4):
            g.cube(body_b, (-0.5, by + bh, z0 + 2 + i * (bl - 4) / 4), (1, 2, 2), solid(spines, spines), 0)
    # legs
    leg_pos = [("right_front_leg", -1, z0 + 3), ("left_front_leg", 1, z0 + 3)]
    if legs4:
        leg_pos += [("right_hind_leg", -1, -z0 - 4), ("left_hind_leg", 1, -z0 - 4)]
    else:
        leg_pos = [("right_front_leg", -1, -1), ("left_front_leg", 1, -1)]
    for nm, s, lz in leg_pos:
        lb = g.bone(nm, (s * (bw / 2 - 2), leg_h, lz), body_b)
        g.cube(lb, (s * (bw / 2 - 2) - 1.5, 1, lz - 1.5), (3, leg_h, 3), solid(leg_c if (legs4 and "hind" in nm) or not beak else claw, dark), 0)
        g.cube(lb, (s * (bw / 2 - 2) - 2, 0, lz - 2.5), (4, 1, 4), solid(claw, claw), 0)

    # folded: each wing swings back along the flank and droops a little
    perched = {"right_wing": {"rotation": swing(3.0, 2, 0, 2, (0, FOLD, -12))},
               "left_wing": {"rotation": swing(3.0, -2, 0, 2, (0, -FOLD, 12))},
               "body": {"rotation": swing(3.0, 1.5)},
               "head": {"rotation": swing(4.0, 12, 0, 1)}}
    flap = {"right_wing": {"rotation": swing(0.7, 45, 0, 2, (0, 0, -15))},
            "left_wing": {"rotation": swing(0.7, -45, 0, 2, (0, 0, 15))},
            "tail": {"rotation": swing(0.7, 6, 1.0, 0, (-15, 0, 0))},
            "root": {"position": keyframes(0.7, 8, lambda t: [0, 2 * math.sin(2 * math.pi * t / 0.7 + math.pi), 0])}}
    for nm, _, _ in leg_pos:
        flap[nm] = {"rotation": {"0.0": [40, 0, 0]}}
    attack = {"right_wing": {"rotation": {"0.0": [0, 0, -15], "0.25": [0, 0, 30], "0.5": [0, 0, -40], "0.8": [0, 0, -15]}},
              "left_wing": {"rotation": {"0.0": [0, 0, 15], "0.25": [0, 0, -30], "0.5": [0, 0, 40], "0.8": [0, 0, 15]}},
              "body": {"rotation": {"0.0": [0, 0, 0], "0.25": [-20, 0, 0], "0.5": [25, 0, 0], "0.8": [0, 0, 0]}},
              "head": {"rotation": {"0.0": [0, 0, 0], "0.3": [-25, 0, 0], "0.5": [30, 0, 0], "0.8": [0, 0, 0]}}}
    for nm, _, _ in leg_pos[:2]:
        attack[nm] = {"rotation": {"0.0": [0, 0, 0], "0.3": [60, 0, 0], "0.5": [-50, 0, 0], "0.8": [0, 0, 0]}}
    g.write({
        "idle": {"loop": True, "animation_length": 4.0, "bones": perched},
        "fly": {"loop": True, "animation_length": 0.7, "bones": flap},
        "attack": {"loop": False, "animation_length": 0.8, "bones": attack},
    })
    return g


FOLD = 80

BEASTS = {
    # brown lion body, white eagle head with a yellow beak, brown wings with pale tips, tufted tail
    "stone": dict(seed=301, body="a87a44", belly="d8b880", dark="7a5228", head_c="f0ece4", beak="e0b020", eye="f0c020",
                  wing="7a5228", wing_dark="5a3a1a", wing_tip="e8e0d0", leg_c="c8a060", claw="e0b020", tuft="5a3a1a"),
    # crimson wyvern-drake: bat wings, bone horns and spines, red eyes
    "dread": dict(seed=302, body="7a1c1c", belly="a83a2a", dark="4a0e10", head_c="7a1c1c", eye="ff3020",
                  wing="8a2424", wing_dark="4a0e10", wing_tip="e0d4b8", membrane=True, horns="e8dcc0", spines="e8dcc0",
                  claw="e8dcc0", size=1.05),
    # white owl with moss and leaf specks, amber eyes, leafy ear tufts
    "sylvan": dict(seed=303, body="e8ece6", belly="f6f8f4", dark="b8c0b4", head_c="eef2ec", beak="3a3a34", eye="f0a020",
                   wing="e0e6de", wing_dark="a8b4a4", wing_tip="f8faf6", legs4=False, claw="3a3a34", tail="fan",
                   tuft="5a9a3a", leafy="5a9a3a", size=1.1),
    # brass clockwork hawk: copper plates, gold gears, glowing orange eye and chest
    "dwarven": dict(seed=304, body="b8733a", belly="d89a50", dark="7a4a22", head_c="b8733a", beak="8a8a8a", eye="ff8a20",
                    wing="a86a34", wing_dark="6a4020", wing_tip="d8a060", legs4=False, claw="6a6a6a", tail="fan",
                    gears="f0c040", chest_glow="ff9a30", size=1.05),
    # purple crystal dragon with pale crystal spines and glints
    "arcane": dict(seed=305, body="6a3aa0", belly="9a6ad0", dark="40206a", head_c="6a3aa0", eye="f0d0ff",
                   wing="7a4ab8", wing_dark="40206a", wing_tip="c8a8f0", membrane=True, horns="d8c0ff", spines="d8c0ff",
                   claw="d8c0ff", glow="e8d8ff", size=1.05),
}


def main():
    for theme, kw in BEASTS.items():
        build("beast_" + theme, **kw)
    print("wrote", len(BEASTS), "roost beasts")


if __name__ == "__main__":
    main()
