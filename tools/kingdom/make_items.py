"""Draws the 16x16 item textures and 18x18 effect icons for kingdom station items, plus item models and lang lines.

Usage: python3 tools/kingdom/make_items.py
Placeholder pixel art: swap in nicer art (Gemini prompts in project file kingdoms/gemini-prompts.md) any time,
same file names.
"""
import json
import os
from PIL import Image

ROOT = os.path.join(os.path.dirname(__file__), "..", "..", "src", "main", "resources", "assets", "kingdom_core")
ITEM = os.path.join(ROOT, "textures", "item")
EFFECT = os.path.join(ROOT, "textures", "mob_effect")
MODEL = os.path.join(ROOT, "models", "item")


# Icons cut from the person's Gemini theme materials sheet (project file kingdoms/concept/10-theme-materials.png),
# scaled to 16x16. This script leaves them alone.
# Cut from the Gemini item sheet by tools/kingdom/cut_items.py; only the effect icons are still painted here.
FROM_ART = {
    "naga_steel", "lichbound_silver", "hydrafire_bronze", "ghastglass_steel", "frostforged_steel", "crownmetal",
    "ley_crystal", "royal_seal", "soul_ash", "moonpetal", "brass_gear", "mana_crystal",
    "poison_ward", "blight_ward", "shadow_ward", "blood_ward", "fire_ward", "frost_ward",
    "rune_of_vigor", "rune_of_warding", "rune_of_swiftness", "rune_of_might", "rune_of_reach", "rune_of_fortune",
}


def rgb(h):
    return ((h >> 16) & 255, (h >> 8) & 255, h & 255, 255)


def shade(c, f):
    return tuple(max(0, min(255, int(v * f))) for v in c[:3]) + (255,)


def ingot(base, accent=None):
    """A classic ingot seen from the front: lit top edge, body, dark base."""
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    c = rgb(base)
    for y in range(4, 12):
        inset = max(0, 7 - y)
        for x in range(1 + inset, 15 - inset):
            if y <= 6:
                px[x, y] = shade(c, 1.35)
            elif y == 11:
                px[x, y] = shade(c, 0.6)
            else:
                px[x, y] = shade(c, 0.85) if x >= 12 else c
    for x in range(4, 12):
        px[x, 4] = shade(c, 1.6)
    if accent is not None:
        a = rgb(accent)
        for x, y in ((4, 8), (7, 9), (10, 8), (6, 5), (9, 6)):
            px[x, y] = a
    return im


def bottle(liquid):
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    glass = (200, 220, 235, 255)
    cork = (130, 90, 50, 255)
    for x in (7, 8):
        px[x, 2] = cork
        px[x, 3] = cork
    for y in (4, 5):
        px[6, y] = glass
        px[9, y] = glass
    c = rgb(liquid)
    for y in range(6, 15):
        half = 4 if 7 <= y <= 13 else 3
        for x in range(8 - half, 8 + half):
            edge = x in (8 - half, 8 + half - 1) or y in (6, 14)
            px[x, y] = glass if edge else (shade(c, 1.3) if (x == 6 and y < 10) else c)
    return im


def rune(glyph):
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    stone = (90, 88, 100, 255)
    for y in range(2, 14):
        for x in range(3, 13):
            if (x in (3, 12) and y in (2, 13)):
                continue
            px[x, y] = shade(stone, 1.2) if (x == 3 or y == 2) else (shade(stone, 0.7) if (x == 12 or y == 13) else stone)
    g = rgb(glyph)
    pattern = ["..#..", ".###.", "#.#.#", "..#..", ".#.#.", "#...#"]
    for dy, row in enumerate(pattern):
        for dx, ch in enumerate(row):
            if ch == "#":
                px[5 + dx, 4 + dy + 1] = g
    return im


def crystal(base):
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    c = rgb(base)
    for y in range(1, 15):
        w = min(y, 15 - y) // 2 + 1
        for x in range(8 - w, 8 + w):
            px[x, y] = shade(c, 1.4) if x < 8 else c
    for y in range(6, 14):
        w = min(y - 5, 14 - y) // 2
        for x in range(3 - w + 1, 4 + w):
            if 0 <= x < 16:
                px[x, y] = shade(c, 0.8)
    return im


def gear(base):
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    c = rgb(base)
    for y in range(16):
        for x in range(16):
            dx, dy = x - 7.5, y - 7.5
            r = (dx * dx + dy * dy) ** 0.5
            tooth = (abs(dx) < 1.5 or abs(dy) < 1.5 or abs(abs(dx) - abs(dy)) < 1.2)
            if r < 5 or (r < 7.5 and tooth):
                if r > 2:
                    px[x, y] = shade(c, 1.2) if dx + dy < 0 else c
    return im


def blob(base, accent):
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    c, a = rgb(base), rgb(accent)
    for y in range(16):
        for x in range(16):
            dx, dy = x - 7.5, (y - 8.5) * 1.2
            if dx * dx + dy * dy < 30:
                px[x, y] = a if (x + y) % 5 == 0 else (shade(c, 1.25) if dx + dy < -2 else c)
    return im


def seal():
    im = blob(0xb02828, 0xe0c040)
    px = im.load()
    for x in range(5, 11):
        px[x, 8] = rgb(0xe0c040)
    for y in range(5, 12):
        px[8, y] = rgb(0xe0c040)
    return im


def petal():
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    c = rgb(0xd8e4ff)
    for y in range(16):
        for x in range(16):
            for cx, cy in ((8, 4), (4, 8), (12, 8), (8, 12)):
                if (x - cx) ** 2 + (y - cy) ** 2 < 8:
                    px[x, y] = shade(c, 1.1) if x < 8 else c
    for x in range(7, 10):
        for y in range(7, 10):
            px[x, y] = rgb(0xf0e070)
    return im


ITEMS = {
    "naga_steel": ingot(0x4f8a5a, 0x9ad07a),
    "lichbound_silver": ingot(0xc8ccd8, 0x8a6ad0),
    "hydrafire_bronze": ingot(0xc07a38, 0xff5a20),
    "ghastglass_steel": ingot(0x8a8a90, 0xe03030),
    "frostforged_steel": ingot(0x9ad8ee, 0xffffff),
    "crownmetal": ingot(0xe8c040, 0xa040e0),
    "ley_crystal": crystal(0x40c8e8),
    "royal_seal": seal(),
    "soul_ash": blob(0x4a4a58, 0x40e0e0),
    "moonpetal": petal(),
    "brass_gear": gear(0xc8a040),
    "mana_crystal": crystal(0xb060f0),
    "poison_ward": bottle(0x6abf3a),
    "blight_ward": bottle(0x3a3a3a),
    "shadow_ward": bottle(0x5a3a8a),
    "blood_ward": bottle(0xb02030),
    "fire_ward": bottle(0xe07a20),
    "frost_ward": bottle(0x8ad0f0),
    "rune_of_vigor": rune(0xff4060),
    "rune_of_warding": rune(0x60a0ff),
    "rune_of_swiftness": rune(0x60ffb0),
    "rune_of_might": rune(0xff8020),
    "rune_of_reach": rune(0xc080ff),
    "rune_of_fortune": rune(0x40ff40),
}

NAMES = {
    "naga_steel": "Naga Steel", "lichbound_silver": "Lichbound Silver", "hydrafire_bronze": "Hydrafire Bronze",
    "ghastglass_steel": "Ghastglass Steel", "frostforged_steel": "Frostforged Steel", "crownmetal": "Crownmetal",
    "ley_crystal": "Ley Crystal", "royal_seal": "Royal Seal", "soul_ash": "Soul Ash", "moonpetal": "Moonpetal",
    "brass_gear": "Brass Gear", "mana_crystal": "Mana Crystal",
    "poison_ward": "Poison Ward", "blight_ward": "Blight Ward", "shadow_ward": "Shadow Ward",
    "blood_ward": "Blood Ward", "fire_ward": "Fire Ward", "frost_ward": "Frost Ward",
    "rune_of_vigor": "Rune of Vigor", "rune_of_warding": "Rune of Warding", "rune_of_swiftness": "Rune of Swiftness",
    "rune_of_might": "Rune of Might", "rune_of_reach": "Rune of Reach", "rune_of_fortune": "Rune of Fortune",
}

WARDS = ["poison_ward", "blight_ward", "shadow_ward", "blood_ward", "fire_ward", "frost_ward"]


def main():
    os.makedirs(ITEM, exist_ok=True)
    os.makedirs(EFFECT, exist_ok=True)
    os.makedirs(MODEL, exist_ok=True)
    for name, im in ITEMS.items():
        if name not in FROM_ART:
            im.save(os.path.join(ITEM, name + ".png"))
        with open(os.path.join(MODEL, name + ".json"), "w") as f:
            json.dump({"parent": "minecraft:item/generated", "textures": {"layer0": "kingdom_core:item/" + name}}, f, indent=2)
    for w in WARDS:
        icon = Image.new("RGBA", (18, 18), (0, 0, 0, 0))
        art = Image.open(os.path.join(ITEM, w + ".png")).convert("RGBA")
        icon.paste(art, (1, 1), art)
        icon.save(os.path.join(EFFECT, w + ".png"))
    lang_path = os.path.join(ROOT, "lang", "en_us.json")
    with open(lang_path) as f:
        lang = json.load(f)
    for name, title in NAMES.items():
        lang["item.kingdom_core." + name] = title
    for w in WARDS:
        lang["effect.kingdom_core." + w] = NAMES[w]
    with open(lang_path, "w") as f:
        json.dump(lang, f, indent=2, ensure_ascii=False)
        f.write("\n")
    print("wrote", len(ITEMS), "items and", len(WARDS), "effect icons")


if __name__ == "__main__":
    main()
