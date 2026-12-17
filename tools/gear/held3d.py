"""3D held models for the class melee weapons.

A flat 16x16 sprite held in first person is a big extruded plank. Weapon mods (and the "3D swords" resource packs)
build the held weapon out of small cuboids instead: a real blade, crossguard, grip and pommel. This writes, per
melee weapon:
  textures/item/<id>_held.png        16x16 swatch sheet the cuboids are painted from
  models/item/<id>_held.json         the cuboid model, laid along the item's diagonal like the sprite
  models/item/<id>.json              neoforge:separate_transforms: the 3D model in the hands, on the ground and on
                                     heads; the 2D sprite in the inventory and item frames
The weapon is built upright (handle at the bottom) and every cuboid is turned -45 degrees about Z round the centre,
so it lies along the same diagonal as the sprite and vanilla's handheld transforms hold it the same way.
Run by make_gear.py.
"""
import json
import os

from PIL import Image

import weapons as W

HANDHELD = {
    "thirdperson_righthand": {"rotation": [0, -90, 55], "translation": [0, 4.0, 0.5], "scale": [0.85, 0.85, 0.85]},
    "thirdperson_lefthand": {"rotation": [0, 90, -55], "translation": [0, 4.0, 0.5], "scale": [0.85, 0.85, 0.85]},
    "firstperson_righthand": {"rotation": [0, -90, 25], "translation": [1.13, 3.2, 1.13], "scale": [0.68, 0.68, 0.68]},
    "firstperson_lefthand": {"rotation": [0, 90, -25], "translation": [1.13, 3.2, 1.13], "scale": [0.68, 0.68, 0.68]},
    "ground": {"rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.5, 0.5, 0.5]},
    "head": {"rotation": [0, 180, 0], "translation": [0, 13, 7], "scale": [1, 1, 1]},
}

# swatch regions on the 16x16 sheet: name -> (u0, v0) of a 4x4 patch
SWATCH = {"blade": (0, 0), "trim": (4, 0), "grip": (8, 0), "gem": (12, 0),
          "edge": (0, 4), "wood": (4, 4), "head": (8, 4), "pommel": (12, 4),
          "glow": (0, 8), "bone": (4, 8)}


def sheet(look):
    blade, grip, trim, gem = (W.hexc(look[k]) for k in ("blade", "grip", "trim", "gem"))
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))

    def patch(name, base, mode):
        u0, v0 = SWATCH[name]
        r = W.ramp(base)
        for y in range(4):
            for x in range(4):
                if mode == "across":      # light edge on the left, dark on the right: blades and heads
                    c = (r[0], r[1], r[2], r[3])[x]
                elif mode == "wrap":      # leather wrap bands
                    c = r[1] if y % 2 == 0 else r[3]
                elif mode == "grain":
                    c = r[2] if (x + 2 * y) % 5 else r[3]
                elif mode == "gem":
                    c = r[0] if (x, y) in ((1, 1), (2, 1), (1, 2)) else r[1] if x + y < 4 else r[2]
                else:
                    c = r[1] if y == 0 else r[2] if y < 3 else r[3]
                img.putpixel((u0 + x, v0 + y), c)

    patch("blade", blade, "across")
    patch("edge", W.mix(blade, W.WARM, 0.45), "flat")
    patch("trim", trim, "flat")
    patch("grip", grip, "wrap")
    patch("gem", gem, "gem")
    patch("wood", grip, "grain")
    patch("head", blade, "across")
    patch("pommel", W.mix(trim, (0, 0, 0), 0.15), "flat")
    patch("glow", W.mix(gem, W.WARM, 0.35), "gem")
    patch("bone", blade, "grain")
    return img


def box(x0, y0, z0, x1, y1, z1, swatch, shade=True):
    u, v = SWATCH[swatch]
    uv = [u, v, u + 4, v + 4]
    faces = {f: {"uv": uv, "texture": "#s"} for f in ("north", "south", "east", "west", "up", "down")}
    return {"from": [x0, y0, z0], "to": [x1, y1, z1], "shade": shade,
            "rotation": {"angle": -45, "axis": "z", "origin": [8, 8, 8]}, "faces": faces}


def centred(w, y0, y1, d, swatch, cx=8.0):
    return box(cx - w / 2, y0, 8 - d / 2, cx + w / 2, y1, 8 + d / 2, swatch)


def parts(set_id, kind, look):
    tier = 3 if look.get("grand") else 2 if look.get("pattern") else 1
    p = []
    if kind == "longsword":
        p.append(centred(2.2, -3.2, -1.2, 2.2, "pommel"))
        p.append(centred(1.4, -1.2, 3.6, 1.4, "grip"))
        if set_id == "trollhewn":  # bone cleaver lashed with cord, widening to a square end
            p.append(centred(6.0, 3.6, 5.0, 2.2, "trim"))
            p.append(box(6.4, 5.0, 7.5, 9.8, 11.0, 8.5, "bone"))
            p.append(box(6.4, 11.0, 7.5, 10.8, 17.2, 8.5, "bone"))
            p.append(box(6.2, 7.0, 7.4, 10.0, 7.8, 8.6, "gem"))
            p.append(box(6.2, 12.0, 7.4, 11.0, 12.8, 8.6, "gem"))
        else:
            wide = 8.0 if tier == 3 else 6.4
            p.append(centred(wide, 3.6, 5.0, 2.0, "trim"))
            if tier == 3:  # swept wings on the guard and a gem in it
                p.append(box(8 - wide / 2, 5.0, 7.2, 8 - wide / 2 + 1.2, 6.4, 8.8, "trim"))
                p.append(box(8 + wide / 2 - 1.2, 5.0, 7.2, 8 + wide / 2, 6.4, 8.8, "trim"))
                p.append(centred(1.4, 3.8, 5.2, 2.4, "gem"))
            p.append(centred(2.8, 5.0, 15.6, 0.9, "blade"))
            p.append(centred(0.8, 5.6, 13.6, 1.1, "edge"))     # fuller catching the light
            p.append(centred(1.8, 15.6, 17.0, 0.8, "blade"))
            p.append(centred(0.8, 17.0, 18.0, 0.7, "blade"))
    elif kind == "dagger":
        p.append(centred(1.8, -0.6, 1.0, 1.8, "pommel"))
        p.append(centred(1.3, 1.0, 5.0, 1.3, "grip"))
        p.append(centred(5.0 if tier < 3 else 6.4, 5.0, 6.2, 1.8, "trim"))
        if tier == 3:
            p.append(centred(1.2, 4.8, 6.4, 2.2, "gem"))
        p.append(centred(2.4, 6.2, 12.4, 0.8, "blade"))
        if set_id == "mirefang" or tier == 3:
            p.append(centred(0.6, 6.4, 12.0, 0.9, "glow" if tier == 3 else "gem"))
        p.append(centred(1.4, 12.4, 13.8, 0.7, "blade"))
        p.append(centred(0.6, 13.8, 14.6, 0.6, "blade"))
    elif kind == "hammer":
        p.append(centred(1.3, -4.0, 12.0, 1.3, "wood"))
        p.append(centred(1.7, -4.6, -3.0, 1.7, "trim"))
        p.append(centred(1.6, 4.0, 5.0, 1.6, "grip"))
        p.append(centred(1.6, 6.0, 7.0, 1.6, "grip"))
        if tier == 2:      # shaleguard: a big slab maul
            p.append(centred(9.0, 11.0, 17.5, 5.0, "head"))
            p.append(centred(9.4, 13.4, 14.4, 5.4, "trim"))
        else:
            p.append(centred(7.6, 11.6, 16.4, 4.2, "head"))
            p.append(centred(8.0, 13.4, 14.2, 4.6, "trim"))
            if tier == 3:  # dawnwall: a spike and a sun gem
                p.append(centred(1.6, 16.4, 18.2, 1.6, "edge"))
                p.append(box(7.2, 13.2, 5.6, 8.8, 14.8, 10.4, "gem"))
    elif kind == "staff":
        p.append(centred(1.2, -5.0, 13.0, 1.2, "wood"))
        p.append(centred(1.6, -5.4, -4.4, 1.6, "trim"))
        p.append(centred(1.6, 3.0, 4.4, 1.6, "grip"))
        if tier == 1:      # hedge wand: forked tip cradling a gem
            p.append(centred(4.0, 12.6, 13.6, 1.4, "trim"))
            p.append(box(5.8, 13.6, 7.4, 6.8, 16.0, 8.6, "trim"))
            p.append(box(9.2, 13.6, 7.4, 10.2, 16.0, 8.6, "trim"))
            p.append(centred(2.0, 13.8, 15.8, 2.0, "gem"))
        elif tier == 2:    # gloomspun: a tall crystal in claws
            p.append(centred(4.4, 12.4, 13.4, 3.0, "trim"))
            p.append(centred(2.6, 13.4, 17.4, 2.6, "gem"))
            p.append(centred(1.4, 17.4, 19.0, 1.4, "glow"))
        else:              # emberveil: a ring holding a burning gem
            p.append(centred(5.2, 12.6, 13.6, 1.6, "trim"))
            p.append(box(5.4, 13.6, 7.2, 6.4, 18.0, 8.8, "trim"))
            p.append(box(9.6, 13.6, 7.2, 10.6, 18.0, 8.8, "trim"))
            p.append(centred(5.2, 18.0, 19.0, 1.6, "trim"))
            p.append(centred(2.4, 14.6, 17.0, 2.4, "gem"))
            p.append(centred(1.2, 15.2, 16.4, 2.8, "glow"))
    return p


def write(assets, item, set_id, kind, look):
    sheet(look).save(os.path.join(assets, "textures", "item", item + "_held.png"))
    held = {"textures": {"particle": "kingdom_core:item/" + item, "s": "kingdom_core:item/" + item + "_held"},
            "elements": parts(set_id, kind, look), "display": HANDHELD}
    flat = {"parent": "minecraft:item/handheld", "textures": {"layer0": "kingdom_core:item/" + item}}
    top = {"loader": "neoforge:separate_transforms",
           "base": {"parent": "kingdom_core:item/" + item + "_held"},
           "perspectives": {"gui": flat, "fixed": flat}}
    for name, data in ((item + "_held", held), (item, top)):
        with open(os.path.join(assets, "models", "item", name + ".json"), "w", newline="\n") as f:
            json.dump(data, f, indent=2)
            f.write("\n")
