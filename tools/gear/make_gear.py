"""Paints class gear: item icons, worn armor layers, and the item model files.

Run: python3 tools/gear/make_gear.py [preview.png]   (needs Pillow)
Reads data/kingdom_core/kingdom_gear/*.json and writes
  textures/item/<item>.png                      icons (16x16; bows also get _pulling_0..2)
  textures/models/armor/<set>_layer_1.png, _2   worn armor (64x32)
  models/item/<item>.json                       (melee weapons also get a 3D held model, see held3d.py)
The look follows the owner's concept sheets in art/concept/gear/:
  concept.py        weapons: tier 1 iron and wood, tier 2 green Naga serpent, tier 3 Hydra fire
  concept_armor.py  armor: one look per class, tier accents (Naga green, Hydra fire gold)
To add a set: add its data file, then its class and tier in concept_armor.CLASS_OF / TIER_OF.
"""
import json
import os
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import concept  # noqa: E402  (weapon icons)
import concept_armor  # noqa: E402  (armor icons and worn layers)
import held3d  # noqa: E402  (3D held models for melee weapons)

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "src", "main", "resources"))
if os.name == "nt":
    ROOT = "\\\\?\\" + ROOT  # allow long paths on Windows
ASSETS = os.path.join(ROOT, "assets", "kingdom_core")
GEAR = os.path.join(ROOT, "data", "kingdom_core", "kingdom_gear")
SLOTS = ("helmet", "chestplate", "leggings", "boots")


def look(set_id):
    """Weapon colours of the set's tier, in the form held3d.py reads (pattern marks tier 2+, grand tier 3)."""
    tier = concept_armor.TIER_OF[set_id]
    return dict(concept.look_colours(tier), pattern="scales" if tier >= 2 else None, grand=tier == 3)


def save(img, *parts):
    path = os.path.join(ASSETS, "textures", *parts)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path)


def model(item, parent, layer, overrides=None):
    data = {"parent": parent, "textures": {"layer0": "kingdom_core:item/" + layer}}
    if overrides:
        data["overrides"] = overrides
    with open(os.path.join(ASSETS, "models", "item", item + ".json"), "w", newline="\n") as f:
        json.dump(data, f, indent=2)
        f.write("\n")


def main():
    sheet = []
    for name in sorted(os.listdir(GEAR)):
        set_id = os.path.splitext(name)[0]
        with open(os.path.join(GEAR, name), encoding="utf-8") as f:
            weapon = json.load(f)["weapon"]
        tier, icons = concept_armor.TIER_OF[set_id], []
        for slot in SLOTS:
            item = set_id + "_" + slot
            img = concept_armor.icon(set_id, slot)
            save(img, "item", item + ".png")
            model(item, "minecraft:item/generated", item)
            icons.append(img)
        item, kind = weapon["id"], weapon["type"]
        if kind == "bow":
            frames = [concept.paint_bow(tier, p) for p in range(4)]
            save(frames[0], "item", item + ".png")
            overrides = []
            for i in range(3):
                name = "%s_pulling_%d" % (item, i)
                save(frames[i + 1], "item", name + ".png")
                model(name, "minecraft:item/bow", name)
                when = {"pulling": 1}
                if i:
                    when["pull"] = (0.65, 0.9)[i - 1]
                overrides.append({"predicate": when, "model": "kingdom_core:item/" + name})
            model(item, "minecraft:item/bow", item, overrides)
            icons += frames
        else:
            img = concept.paint(tier, kind)
            save(img, "item", item + ".png")
            held3d.write(ASSETS, item, set_id, kind, look(set_id))
            icons.append(img)
        layers = concept_armor.worn(set_id)
        for i, img in enumerate(layers):
            save(img, "models", "armor", "%s_layer_%d.png" % (set_id, i + 1))
        sheet.append((icons, layers))
    if len(sys.argv) > 1:
        out = Image.new("RGBA", (18 * 8 + 132, 36 * len(sheet)), (139, 139, 139, 255))
        for r, (icons, layers) in enumerate(sheet):
            for c, img in enumerate(icons):
                out.paste(img, (1 + c * 18, r * 36 + 9), img)
            for c, img in enumerate(layers):
                out.paste(img, (18 * 8 + c * 66, r * 36 + 2), img)
        out.resize((out.width * 5, out.height * 5), Image.NEAREST).save(sys.argv[1])
    print("wrote", len(sheet), "sets")


if __name__ == "__main__":
    main()
