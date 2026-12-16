"""Paints the 16x16 held-item textures for the enemies' own weapons (mob-only items, never dropped).

    python3 tools/enemies/make_mob_weapons.py

Writes src/main/resources/assets/kingdom_core/textures/item/<id>.png and the matching item models.
Drawn diagonally like vanilla swords: handle bottom-left, tip top-right.
"""
import json
import os

from PIL import Image

ROOT = os.path.join(os.path.dirname(__file__), "..", "..", "src", "main", "resources", "assets", "kingdom_core")


def paint(rows, palette):
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".":
                img.putpixel((x, y), palette[ch])
    return img


# Duskblade's poison dagger: short dark-steel blade with a green poison edge, purple-wrapped grip.
DAGGER = [
    "................",
    "................",
    "................",
    "................",
    "...........gG...",
    "..........gSG...",
    ".........gSs....",
    "........gSs.....",
    ".......gSs......",
    "....P.gSs.......",
    "....PXSs........",
    ".....XX.........",
    "....wWP.........",
    "...wWw..........",
    "..pw............",
    "..p.............",
]
DAGGER_PAL = {
    "S": (88, 82, 104, 255), "s": (52, 46, 64, 255), "g": (122, 240, 122, 255), "G": (60, 170, 70, 255),
    "X": (40, 30, 50, 255), "P": (120, 70, 150, 255), "w": (74, 42, 94, 255), "W": (104, 60, 130, 255),
    "p": (150, 230, 150, 255),
}

# Greenwood Warden's glaive: long wooden haft wrapped in vines, curved gold blade with a leaf at the base.
GLAIVE = [
    "..........YYY...",
    ".........YyyYY..",
    "..........YyyY..",
    "...........YyY..",
    "..........LYY...",
    ".........LlB....",
    "........vBb.....",
    ".......BbV......",
    "......vBb.......",
    ".....BbV........",
    "....vBb.........",
    "...BbV..........",
    "..vBb...........",
    ".Bb.............",
    "Bb..............",
    "b...............",
]
GLAIVE_PAL = {
    "Y": (240, 200, 80, 255), "y": (200, 150, 40, 255), "L": (90, 170, 60, 255), "l": (60, 120, 40, 255),
    "B": (130, 92, 52, 255), "b": (92, 62, 34, 255), "v": (80, 150, 50, 255), "V": (50, 110, 40, 255),
}


def main():
    tex = os.path.join(ROOT, "textures", "item")
    models = os.path.join(ROOT, "models", "item")
    os.makedirs(tex, exist_ok=True)
    os.makedirs(models, exist_ok=True)
    for name, rows, pal in (("duskblade_dagger", DAGGER, DAGGER_PAL), ("warden_glaive", GLAIVE, GLAIVE_PAL)):
        paint(rows, pal).save(os.path.join(tex, name + ".png"))
        with open(os.path.join(models, name + ".json"), "w") as f:
            json.dump({"parent": "minecraft:item/handheld", "textures": {"layer0": "kingdom_core:item/" + name}}, f, indent=2)
            f.write("\n")
        print("wrote", name)


if __name__ == "__main__":
    main()
