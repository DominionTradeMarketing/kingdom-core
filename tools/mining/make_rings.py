"""Makes the Jeweler's class rings: item textures, item models, English names, the Curios ring tag and the Curios
entity file that gives every player one ring slot.

Usage: python3 tools/mining/make_rings.py [preview.png]   (needs Pillow)
Ring ids, names and gems must match mining/Rings.java. Gem colours come from make_mining.py.
"""
import json
import os
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from make_mining import GEMS, METALS, rgb, mix, write_json, ASSETS, RES, MOD  # noqa: E402

# id: (name, gem) -- same as Rings.java
RINGS = {
    "warlords_band": ("Warlord's Band", "ruby"),
    "nightglass_loop": ("Nightglass Loop", "onyx"),
    "galeseeker_ring": ("Galeseeker Ring", "jade"),
    "stormcore_ring": ("Stormcore Ring", "sapphire"),
    "wardens_seal": ("Warden's Seal", "topaz"),
}


def ring_image(gem):
    _, colour, light, dark = GEMS[gem][:4]
    _, s_col, s_light, s_dark = METALS["silver"][:4]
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


def main():
    lang = {}
    images = []
    for rid, (name, gem) in RINGS.items():
        im = ring_image(gem)
        images.append(im)
        tex = os.path.join(ASSETS, "textures", "item", rid + ".png")
        os.makedirs(os.path.dirname(tex), exist_ok=True)
        im.save(tex)
        write_json(os.path.join(ASSETS, "models", "item", rid + ".json"),
                   {"parent": "minecraft:item/generated", "textures": {"layer0": f"{MOD}:item/{rid}"}})
        lang[f"item.{MOD}.{rid}"] = name
    # Curios: our rings go in the ring slot, and every player gets one ring slot.
    merge_tag(os.path.join(RES, "data", "curios", "tags", "item", "ring.json"), [f"{MOD}:{r}" for r in RINGS])
    write_json(os.path.join(RES, "data", MOD, "curios", "entities", "players.json"),
               {"entities": ["minecraft:player"], "slots": ["ring"]})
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
    print("rings: %d" % len(RINGS))


if __name__ == "__main__":
    main()
