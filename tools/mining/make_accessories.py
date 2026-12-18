"""Makes the accessories: item textures, item models, English names, the Curios tags (ring, necklace, charm),
the Curios entity file that gives every player 2 ring slots, 1 necklace slot and 1 charm slot.

Usage: python3 tools/mining/make_accessories.py [preview.png]   (needs Pillow)
Ids must match accessory/AccessoryItems.java and kingdom_settings/accessories.json. Gem colours come from make_mining.py.
"""
import json
import os
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from make_mining import GEMS, METALS, rgb, mix, write_json, ASSETS, RES, MOD  # noqa: E402

# class rings, id: (name, gem) -- same as accessories.json
RINGS = {
    "warlords_band": ("Warlord's Band", "ruby"),
    "nightglass_loop": ("Nightglass Loop", "onyx"),
    "galeseeker_ring": ("Galeseeker Ring", "jade"),
    "stormcore_ring": ("Stormcore Ring", "sapphire"),
    "wardens_seal": ("Warden's Seal", "topaz"),
}

# charms, id: (name, main colour, accent colour, shape)
CHARMS = {
    "misers_charm": ("Miser's Charm", 0xE8C040, 0x8A6A10, "coin"),
    "prospectors_charm": ("Prospector's Charm", 0x9AA4B0, 0x4ADCFF, "pick"),
    "herbalists_charm": ("Herbalist's Charm", 0x4AB060, 0xE84A6A, "leaf"),
    "riders_charm": ("Rider's Charm", 0xB0B8C4, 0x6A4A2A, "shoe"),
    "hunters_charm": ("Hunter's Charm", 0xF0E8D0, 0x8A2A2A, "fang"),
}


def amulet_image():
    """Valor Amulet: a gold chain with a red-gold shield medallion."""
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    chain, chain_d = (230, 190, 80, 255), (140, 100, 30, 255)
    for t in range(0, 7):
        px[3 + t // 2, 1 + t] = chain if t % 2 == 0 else chain_d
        px[12 - t // 2, 1 + t] = chain if t % 2 == 0 else chain_d
    outline = (40, 26, 10, 255)
    gold, gold_l, red, red_l = (220, 170, 50, 255), (255, 230, 120, 255), (170, 30, 40, 255), (230, 80, 80, 255)
    for y in range(7, 15):
        half = 4 if y < 12 else 4 - (y - 11)
        for x in range(8 - half, 8 + half):
            edge = x in (8 - half, 8 + half - 1) or y in (7, 14)
            px[x, y] = outline if edge else (red if 6 <= x <= 9 and 8 <= y <= 12 else gold)
    px[7, 9] = red_l
    px[6, 8] = gold_l
    px[5, 8] = gold_l
    return im


def charm_image(colour, accent, shape):
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    c, a = rgb(colour), rgb(accent)
    light = mix(c, (255, 255, 255, 255), 0.45)
    dark = mix(c, (0, 0, 0, 255), 0.45)
    outline = mix(c, (10, 10, 14, 255), 0.75)
    cord = (110, 80, 50, 255)
    for y in range(0, 4):
        px[7 + (y % 2), y] = cord
    if shape == "coin":
        for y in range(4, 15):
            for x in range(2, 14):
                d = ((x - 7.5) / 5.5) ** 2 + ((y - 9.5) / 5.5) ** 2
                if d <= 1:
                    px[x, y] = outline if d > 0.72 else (light if x + y < 15 else c)
        for y in range(7, 13):
            px[7, y] = dark
            px[8, y] = dark
    elif shape == "pick":
        for i in range(9):
            px[3 + i, 13 - i] = (120, 80, 40, 255)
        for x, y in ((6, 4), (7, 4), (8, 5), (9, 5), (10, 6), (11, 7), (12, 8), (5, 5), (4, 6)):
            px[x, y] = c
        px[9, 9] = a
        px[10, 9] = a
        px[9, 10] = a
    elif shape == "leaf":
        for y in range(4, 15):
            w = int(4 * (1 - abs(y - 9) / 6))
            for x in range(8 - w, 9 + w):
                px[x, y] = outline if x in (8 - w, 8 + w) else (light if x < 8 else c)
        for y in range(5, 14):
            px[8, y] = dark
        px[11, 5] = a
        px[12, 5] = a
        px[11, 4] = a
    elif shape == "shoe":
        for y in range(4, 15):
            for x in range(3, 13):
                d = ((x - 7.5) / 5) ** 2 + ((y - 9) / 5.5) ** 2
                if 0.45 <= d <= 1:
                    px[x, y] = outline if d > 0.85 else (light if y < 9 else c)
        for y in range(12, 15):
            for x in range(6, 10):
                px[x, y] = (0, 0, 0, 0)
        px[4, 9] = a
        px[11, 9] = a
    elif shape == "fang":
        for y in range(4, 15):
            w = max(0, int(4 - (y - 4) / 2.6))
            for x in range(8 - w, 9 + w):
                px[x, y] = outline if x in (8 - w, 8 + w) and w > 0 else (light if x <= 8 else c)
        px[8, 4] = a
        px[7, 4] = a
        px[9, 4] = a
    return im


def ring_image(gem, gold=False):
    _, colour, light, dark = GEMS[gem][:4]
    _, s_col, s_light, s_dark = METALS["silver"][:4]
    if gold:  # class rings: a gold band, so they stand out from plain gem rings
        s_col, s_light, s_dark = 0xD8A838, 0xFFE68A, 0x7A5410
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = im.load()
    band, band_l, band_d = rgb(s_col), rgb(s_light), rgb(s_dark)
    outline = mix(rgb(s_dark), (20, 20, 26, 255), 0.5)
    # band: an ellipse ring seen slightly from above, centre (7.5, 10)
    cx, cy, rx, ry = 7.5, 10.0, 5.6, 4.2
    for y in range(16):
        for x in range(16):
            d = ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2
            if 0.45 <= d <= 1.0:
                shade = band_l if (x < cx and y < cy) else (band_d if y > cy + 1 else band)
                px[x, y] = shade
            elif 1.0 < d <= 1.35 or 0.3 <= d < 0.45:
                px[x, y] = outline
    # gem setting on top: 4x4 stone with a claw on each side
    g, gl, gd = rgb(colour), rgb(light), rgb(dark)
    for y in range(2, 8):
        for x in range(5, 11):
            edge = y in (2, 7) or x in (5, 10)
            px[x, y] = outline if edge else g
    px[6, 3] = gl
    px[7, 3] = gl
    px[6, 4] = gl
    px[9, 6] = gd
    px[8, 6] = gd
    # claws: silver prongs gripping the stone where it sits on the band
    for x, y in ((5, 3), (10, 3), (5, 6), (10, 6), (6, 7), (9, 7)):
        px[x, y] = band_l
    return im


def merge_tag(path, values):
    have = {"replace": False, "values": []}
    if os.path.exists(path):
        with open(path) as f:
            have = json.load(f)
    for v in values:
        if v not in have["values"]:
            have["values"].append(v)
    write_json(path, have)


def save_item(item_id, im, name, lang, images):
    images.append(im)
    tex = os.path.join(ASSETS, "textures", "item", item_id + ".png")
    os.makedirs(os.path.dirname(tex), exist_ok=True)
    im.save(tex)
    write_json(os.path.join(ASSETS, "models", "item", item_id + ".json"),
               {"parent": "minecraft:item/generated", "textures": {"layer0": f"{MOD}:item/{item_id}"}})
    lang[f"item.{MOD}.{item_id}"] = name


def main():
    lang = {}
    images = []
    for rid, (name, gem) in RINGS.items():
        save_item(rid, ring_image(gem, gold=True), name, lang, images)
    gem_rings = []
    for gem, spec in GEMS.items():
        save_item(gem + "_ring", ring_image(gem), spec[0] + " Ring", lang, images)
        gem_rings.append(f"{MOD}:{gem}_ring")
    save_item("valor_amulet", amulet_image(), "Valor Amulet", lang, images)
    for cid, (name, colour, accent, shape) in CHARMS.items():
        save_item(cid, charm_image(colour, accent, shape), name, lang, images)
    # Curios: which items go in which slot, and every player gets 2 rings, 1 necklace (amulet) and 1 charm.
    merge_tag(os.path.join(RES, "data", "curios", "tags", "item", "ring.json"), [f"{MOD}:{r}" for r in RINGS] + gem_rings)
    merge_tag(os.path.join(RES, "data", "curios", "tags", "item", "necklace.json"), [f"{MOD}:valor_amulet"])
    merge_tag(os.path.join(RES, "data", "curios", "tags", "item", "charm.json"), [f"{MOD}:{c}" for c in CHARMS])
    write_json(os.path.join(RES, "data", MOD, "curios", "entities", "players.json"),
               {"entities": ["minecraft:player"], "slots": ["ring", "necklace", "charm"]})
    write_json(os.path.join(RES, "data", MOD, "curios", "slots", "ring.json"), {"size": 2})
    lang_path = os.path.join(ASSETS, "lang", "en_us.json")
    with open(lang_path) as f:
        have = json.load(f)
    have.update(lang)
    with open(lang_path, "w") as f:
        json.dump(have, f, indent=2, ensure_ascii=False)
        f.write("\n")
    if len(sys.argv) > 1:
        scale = 10
        sheet = Image.new("RGBA", (len(images) * 18 * scale, 18 * scale), (52, 52, 60, 255))
        for i, im in enumerate(images):
            sheet.alpha_composite(im.resize((16 * scale, 16 * scale), Image.NEAREST), ((i * 18 + 1) * scale, scale))
        sheet.save(sys.argv[1])
    print("accessories: %d" % len(images))


if __name__ == "__main__":
    main()
