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
    "thirdperson_righthand": {"rotation": [0, -90, 55], "translation": [0, 4.0, 0.5], "scale": [0.75, 0.75, 0.75]},
    "thirdperson_lefthand": {"rotation": [0, 90, -55], "translation": [0, 4.0, 0.5], "scale": [0.75, 0.75, 0.75]},
    "firstperson_righthand": {"rotation": [0, -90, 25], "translation": [1.13, 3.2, 1.13], "scale": [0.52, 0.52, 0.52]},
    "firstperson_lefthand": {"rotation": [0, 90, -25], "translation": [1.13, 3.2, 1.13], "scale": [0.52, 0.52, 0.52]},
    "ground": {"rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.5, 0.5, 0.5]},
    "head": {"rotation": [0, 180, 0], "translation": [0, 13, 7], "scale": [1, 1, 1]},
}

SHEET = 64          # texels per side of each weapon's face sheet; one texel per model unit, like vanilla
UV = 16 / SHEET


def colours(look):
    blade, grip, trim, gem = (W.hexc(look[k]) for k in ("blade", "grip", "trim", "gem"))
    return {"blade": blade, "edge": W.mix(blade, (255, 255, 255, 255), 0.35), "trim": trim, "grip": grip, "gem": gem,
            "wood": grip, "head": blade, "pommel": W.mix(trim, (0, 0, 0), 0.15), "glow": W.mix(gem, W.WARM, 0.35),
            "bone": blade}


def paint_face(img, x0, y0, w, h, part, face, base, seed):
    """Paint one face of a part, texel by texel. face: front (the wide side), side (thickness) or end."""
    r = W.ramp(base)
    for y in range(h):
        for x in range(w):
            n = ((x * 73 + y * 151 + seed * 17) % 11) / 10.0   # fixed per-texel noise
            if part == "edge" and face == "front":   # honed edge: bright, with a few glints
                c = W.mix(r[0], (255, 255, 255, 255), 0.4) if (y * 5 + seed) % 7 == 0 else r[0] if x == 0 else r[1]
            elif part in ("blade", "head", "bone"):
                if face == "front":
                    c = r[0] if x == 0 else r[4] if x == w - 1 and w > 2 else r[1] if x < w / 2 else r[3]
                    if part == "blade" and w >= 3 and x == w // 2 and 1 < y < h - 2:
                        c = W.mix(c, r[3], 0.35)                      # fuller
                    if part == "head" and (y == 0 or y == h - 1 or x == w - 1):
                        c = r[3]
                    if part == "bone" and (x + 2 * y) % 7 == 0:
                        c = r[3]                                       # cracks and scratches
                else:
                    c = r[0] if face == "side" else r[1]                # the honed edge catches the light
                c = W.mix(c, r[3], 0.12 * n)
            elif part == "grip":
                c = r[3] if (x + y) % 3 == 0 else r[1] if (x + y) % 3 == 1 else r[2]
            elif part == "wood":
                c = r[3] if (x * 3 + y // 3) % 4 == 0 else r[2] if n > 0.5 else r[1]
            elif part in ("trim", "pommel"):
                c = r[1] if y == 0 else r[3] if y == h - 1 else r[2]
                if face == "front" and w >= 5 and h >= 2 and x == w // 2 and y == h // 2:
                    c = r[0]                                           # a rivet
            else:  # gem, glow, edge
                c = r[0] if (x, y) == (min(1, w - 1), min(1, h - 1)) else r[1] if x + y < (w + h) / 2 else r[2]
            img.putpixel((x0 + x, y0 + y), c)


class Builder:
    def __init__(self, look):
        self.col = colours(look)
        self.img = Image.new("RGBA", (SHEET, SHEET), (0, 0, 0, 0))
        self.cx = self.cy = self.row = 0
        self.elements = []

    def alloc(self, w, h):
        w, h = max(1, round(w)), max(1, round(h))
        if self.cx + w > SHEET:
            self.cx, self.cy, self.row = 0, self.cy + self.row, 0
        if self.cy + h > SHEET:
            raise ValueError("face sheet full")
        x, y = self.cx, self.cy
        self.cx += w
        self.row = max(self.row, h)
        return x, y, w, h

    def box(self, x0, y0, z0, x1, y1, z1, part):
        w, h, d = x1 - x0, y1 - y0, z1 - z0
        faces = {}
        seed = len(self.elements)
        for name, fw, fh, kind in (("front", w, h, "front"), ("side", d, h, "side"), ("end", w, d, "end")):
            x, y, tw, th = self.alloc(fw, fh)
            paint_face(self.img, x, y, tw, th, part, kind, self.col[part], seed)
            faces[name] = [x * UV, y * UV, (x + tw) * UV, (y + th) * UV]
        dirs = {"north": "front", "south": "front", "east": "side", "west": "side", "up": "end", "down": "end"}
        self.elements.append({"from": [x0, y0, z0], "to": [x1, y1, z1],
                              "rotation": {"angle": -45, "axis": "z", "origin": [8, 8, 8]},
                              "faces": {f: {"uv": faces[k], "texture": "#s"} for f, k in dirs.items()}})

    def centred(self, w, y0, y1, d, part):
        self.box(8 - w / 2, y0, 8 - d / 2, 8 + w / 2, y1, 8 + d / 2, part)


def build(set_id, kind, look):
    """The weapon upright, handle at the bottom; sizes in whole units where it matters for crisp texels."""
    tier = 3 if look.get("grand") else 2 if look.get("pattern") else 1
    b = Builder(look)
    c = b.centred
    if kind == "longsword":
        c(2, -3, -1, 2, "pommel")
        c(1, -1, 4, 1, "grip")
        if set_id == "trollhewn":  # bone cleaver lashed with cord, widening to a square end
            c(5, 4, 5, 2, "trim")
            b.box(6.5, 5, 7.5, 9.5, 11, 8.5, "bone")
            b.box(6.5, 11, 7.5, 10.5, 17, 8.5, "bone")
            b.box(6.3, 7, 7.3, 9.7, 8, 8.7, "gem")
            b.box(6.3, 13, 7.3, 10.7, 14, 8.7, "gem")
        else:
            wide = 7 if tier == 3 else 5
            c(wide, 4, 5, 2, "trim")
            if tier == 3:  # swept wings and a gem in the guard
                b.box(8 - wide / 2, 5, 7.5, 8 - wide / 2 + 1, 6, 8.5, "trim")
                b.box(8 + wide / 2 - 1, 5, 7.5, 8 + wide / 2, 6, 8.5, "trim")
                c(1, 4, 5, 2.4, "gem")
            # bevelled blade: a thicker core with thin bright edges either side, narrowing to the point
            c(2, 5, 15, 1.2, "blade")
            b.box(6.5, 5, 7.75, 7, 15, 8.25, "edge")
            b.box(9, 5, 7.75, 9.5, 15, 8.25, "edge")
            c(1.4, 15, 17, 1.0, "blade")
            b.box(6.8, 15, 7.8, 7.3, 16.4, 8.2, "edge")
            b.box(8.7, 15, 7.8, 9.2, 16.4, 8.2, "edge")
            c(0.8, 17, 18.2, 0.8, "edge")
    elif kind == "dagger":
        c(2, -1, 1, 2, "pommel")
        c(1, 1, 5, 1, "grip")
        c(4 if tier < 3 else 5, 5, 6, 2, "trim")
        if tier == 3:
            c(1, 5, 6, 2.4, "gem")
        c(2, 6, 11, 1.1, "blade")
        b.box(6.5, 6, 7.8, 7, 11, 8.2, "glow" if tier == 3 else "gem" if set_id == "mirefang" else "edge")
        b.box(9, 6, 7.8, 9.5, 11, 8.2, "edge")
        c(1.2, 11, 13, 0.9, "blade")
        c(0.6, 13, 14.2, 0.7, "edge")
    elif kind == "hammer":
        c(1, -4, 12, 1, "wood")
        c(2, -5, -4, 2, "trim")
        c(1.4, 3, 5, 1.4, "grip")
        if tier == 2:      # shaleguard: a big slab maul
            c(7, 11, 16, 4, "head")
            c(7.4, 13, 14, 4.4, "trim")
        else:
            c(6, 12, 16, 3, "head")
            c(6.4, 13, 14, 3.4, "trim")
            if tier == 3:  # dawnwall: a spike and a sun gem
                c(1, 16, 18, 1, "edge")
                b.box(7.5, 13, 6.2, 8.5, 14, 9.8, "gem")
    elif kind == "staff":
        c(1, -5, 13, 1, "wood")
        c(2, -6, -5, 2, "trim")
        c(1.4, 2, 4, 1.4, "grip")
        if tier == 1:      # hedge wand: forked tip cradling a gem
            c(4, 12, 13, 1, "trim")
            b.box(6, 13, 7.5, 7, 15, 8.5, "trim")
            b.box(9, 13, 7.5, 10, 15, 8.5, "trim")
            c(2, 13, 15, 2, "gem")
        elif tier == 2:    # gloomspun: a tall crystal in claws
            c(3, 12, 13, 2, "trim")
            c(2, 13, 16, 2, "gem")
            c(1, 16, 17, 1, "glow")
        else:              # emberveil: a ring holding a burning gem
            c(5, 12, 13, 1, "trim")
            b.box(5.5, 13, 7.5, 6.5, 17, 8.5, "trim")
            b.box(9.5, 13, 7.5, 10.5, 17, 8.5, "trim")
            c(5, 17, 18, 1, "trim")
            c(2, 14, 16, 2, "gem")
            c(1, 14.5, 15.5, 2.4, "glow")
    return b


def write(assets, item, set_id, kind, look):
    b = build(set_id, kind, look)
    b.img.save(os.path.join(assets, "textures", "item", item + "_held.png"))
    held = {"textures": {"particle": "kingdom_core:item/" + item, "s": "kingdom_core:item/" + item + "_held"},
            "elements": b.elements, "display": HANDHELD}
    flat = {"parent": "minecraft:item/handheld", "textures": {"layer0": "kingdom_core:item/" + item}}
    top = {"loader": "neoforge:separate_transforms",
           "base": {"parent": "kingdom_core:item/" + item + "_held"},
           "perspectives": {"gui": flat, "fixed": flat}}
    for name, data in ((item + "_held", held), (item, top)):
        with open(os.path.join(assets, "models", "item", name + ".json"), "w", newline="\n") as f:
            json.dump(data, f, indent=2)
            f.write("\n")
