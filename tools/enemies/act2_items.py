"""16x16 item icons for the Act 2 gate boss drops (alloy parts and first-clear trophies).

Run: python3 tools/enemies/act2_items.py   (writes textures/item/<id>.png)
Pixel art on hue-shifted ramps with a dark outline, light from the top left, like the other drop icons.
"""
import os

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ITEM = os.path.join(HERE, "..", "..", "src", "main", "resources", "assets", "kingdom_core", "textures", "item")


def hexc(h):
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) + (255,)


def draw(rows, pal, name):
    """rows: 16 strings of 16 chars; each char is a palette key ('.' = clear)."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".":
                img.putpixel((x, y), hexc(pal[ch]))
    os.makedirs(ITEM, exist_ok=True)
    img.save(os.path.join(ITEM, name + ".png"))


# Tideglass: a sea-green glass shard with a bright core and foam-white edge (Drowned Bishop, gear tier 11 part).
TIDEGLASS = [
    "................",
    "..........o.....",
    ".........oLo....",
    "........oLWHo...",
    ".......oLHHMo...",
    "......oLHMMDo...",
    ".....oLHMMDo....",
    "....oLHMMDDo....",
    "...oLHMMDDo.....",
    "...oHMMDDDo.....",
    "..oHMMDDDo......",
    "..oMMDDDo.......",
    "..oDDDDo........",
    "...ooDo.........",
    ".....o..........",
    "................",
]
draw(TIDEGLASS, {"o": "0c2a2c", "W": "f2fffa", "L": "a8ffe6", "H": "5ee8c4", "M": "2eb09a", "D": "1a6e66"}, "tideglass")


# the Drowned Bishop trophy is a block made from his model: tools/enemies/boss_trophy.py
print("wrote item icons")
