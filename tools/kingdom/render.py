"""Preview pictures of kingdom modules in every theme (no Minecraft needed).

  python3 tools/kingdom/render.py OUT_DIR [module ...]

Draws each module at levels I, II and III in all five themes as small isometric pictures,
one sheet per module, plus an overview sheet.
"""

import json
import os
import sys

from PIL import Image, ImageDraw, ImageFont

import importlib.util  # noqa: E402

_spec = importlib.util.spec_from_file_location("town_render", os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "town", "render.py"))
_town = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(_town)
COLORS = _town.COLORS  # town colors

ROOT = os.path.join(os.path.dirname(__file__), "..", "..", "src", "main", "resources", "data", "kingdom_core")
EXTRA = [
    ("purpur", (170, 120, 170)), ("end_stone", (220, 220, 160)), ("prismarine", (50, 90, 85)),
    ("amethyst", (140, 90, 200)), ("froglight", (240, 220, 230)), ("blackstone", (42, 36, 44)),
    ("crimson", (120, 40, 50)), ("crying_obsidian", (60, 20, 90)), ("obsidian", (20, 15, 30)),
    ("soul_soil", (80, 60, 50)), ("soul", (90, 210, 220)), ("nether_wart", (130, 20, 20)), ("basalt", (80, 80, 85)),
    ("copper_bulb", (240, 170, 90)), ("copper_grate", (190, 110, 80)), ("exposed_cut_copper", (160, 130, 100)),
    ("oxidized", (80, 160, 130)), ("copper", (200, 110, 75)), ("granite", (150, 100, 80)), ("iron_block", (220, 220, 220)),
    ("iron_door", (200, 200, 200)), ("moss", (90, 120, 45)), ("shroomlight", (240, 160, 80)),
    ("flowering_azalea", (120, 150, 80)), ("sea_lantern", (200, 230, 230)), ("end_rod", (240, 240, 230)),
    ("lodestone", (150, 150, 160)), ("brewing", (110, 100, 90)), ("enchanting", (140, 30, 40)), ("anvil", (70, 70, 70)),
    ("blast_furnace", (90, 90, 95)), ("smithing", (60, 50, 50)), ("grindstone", (120, 120, 120)), ("lectern", (150, 110, 60)),
    ("red_bed", (170, 40, 40)), ("target", (230, 200, 190)), ("carved_pumpkin", (200, 120, 30)), ("smoker", (90, 80, 70)),
    ("cauldron", (60, 60, 60)), ("polished_deepslate", (70, 70, 76)),
    ("bone_block", (225, 220, 200)), ("quartz", (236, 232, 226)), ("calcite", (225, 225, 220)), ("diorite", (200, 200, 200)),
    ("mossy_stone", (110, 125, 95)), ("mossy_cobble", (100, 115, 85)), ("chiseled_deepslate", (60, 60, 64)),
    ("nether_bricks", (60, 30, 35)), ("white_terracotta", (215, 200, 185)), ("smooth_sandstone", (215, 195, 130)),
    ("birch", (215, 205, 160)), ("coal_block", (25, 25, 25)),
    ("hay", (200, 170, 50)), ("turtle_egg", (230, 230, 200)), ("water", (60, 100, 220)), ("lava", (240, 110, 20)),
    ("hanging_roots", (140, 100, 70)), ("rooted_dirt", (130, 95, 65)), ("dirt", (130, 95, 65)), ("chain", (60, 60, 70)),
    ("bell", (230, 190, 60)), ("potted", (150, 90, 60)), ("glass", (200, 230, 240)), ("hay_block", (200, 170, 50)), ("dirt_path", (150, 120, 70)), ("barrel", (120, 85, 45)),
]
COLS = EXTRA + COLORS
THEMES = ["stone", "dread", "sylvan", "dwarven", "arcane"]


def color(block):
    name = block.split("[")[0].replace("minecraft:", "")
    for sub, c in COLS:
        if sub in name:
            return c
    return (200, 0, 200)


def resolve(theme, token):
    if token == "AIR":
        return None
    role = token.split("[")[0]
    if role.startswith("minecraft:"):
        return role
    return theme["roles"].get(role, "minecraft:magenta_wool")


def blocks(module, theme, level):
    lv = module["levels"][level]
    shapes = lv["shapes"]
    shape = shapes.get("any") or shapes.get(theme["roof"]) or shapes["gable"]
    pal = shape["palette"]
    out = {}
    for y, layer in enumerate(shape["layers"]):
        for z, row in enumerate(layer.split("|")):
            for x, ch in enumerate(row):
                if ch == ".":
                    continue
                b = resolve(theme, pal[ALPHA.index(ch)])
                if b and b != "minecraft:air":
                    out[(x, y, z)] = b
    return out


import string  # noqa: E402
ALPHA = [c for c in string.ascii_letters + string.digits + "!#$%&()*+,-/:;<=>?@[]^_`{}~" if c not in ".|"]


def draw(blocks_, size, scale=4):
    """Isometric view from the south-east."""
    if not blocks_:
        return Image.new("RGB", (40, 40), (150, 185, 215))
    xs = [p[0] for p in blocks_]
    ys = [p[1] for p in blocks_]
    zs = [p[2] for p in blocks_]
    w = (max(xs) + max(zs) + 2) * scale * 2
    h = (max(xs) + max(zs) + 2) * scale + (max(ys) + 2) * scale * 2
    img = Image.new("RGB", (w + 8, h + 8), (150, 185, 215))
    d = ImageDraw.Draw(img)
    oy = (max(ys) + 1) * scale * 2 + 4
    order = sorted(blocks_.items(), key=lambda kv: (kv[0][0] + kv[0][2], kv[0][1]))
    for (x, y, z), b in order:
        c = color(b)
        px = (x - z + max(zs) + 1) * scale * 2 + 4
        py = (x + z) * scale - y * scale * 2 + oy
        top = [(px, py), (px + 2 * scale, py + scale), (px, py + 2 * scale), (px - 2 * scale, py + scale)]
        left = [(px - 2 * scale, py + scale), (px, py + 2 * scale), (px, py + 4 * scale), (px - 2 * scale, py + 3 * scale)]
        right = [(px, py + 2 * scale), (px + 2 * scale, py + scale), (px + 2 * scale, py + 3 * scale), (px, py + 4 * scale)]
        d.polygon(top, fill=c)
        d.polygon(left, fill=tuple(int(v * 0.72) for v in c))
        d.polygon(right, fill=tuple(int(v * 0.55) for v in c))
    return img


def sheet(mid, module, themes, scale):
    tiles = []
    for t in THEMES:
        row = []
        for lvl in range(3):
            row.append(draw(blocks(module, themes[t], lvl), module["size"], scale))
        tiles.append(row)
    cw = max(im.width for r in tiles for im in r)
    ch = max(im.height for r in tiles for im in r)
    out = Image.new("RGB", (cw * 3 + 140, ch * 5 + 40), (40, 40, 48))
    d = ImageDraw.Draw(out)
    d.text((10, 10), module["name"] + "  (levels I, II, III)", fill=(255, 216, 74))
    for i, t in enumerate(THEMES):
        d.text((10, 40 + i * ch + ch // 2), themes[t]["name"] + "\n" + module["theme_names"].get(t, ""), fill=(220, 220, 220))
        for j in range(3):
            im = tiles[i][j]
            out.paste(im, (140 + j * cw + (cw - im.width) // 2, 40 + i * ch + (ch - im.height)))
    return out


def main():
    out_dir = sys.argv[1]
    os.makedirs(out_dir, exist_ok=True)
    themes = {t: json.load(open(os.path.join(ROOT, "kingdom_themes", t + ".json"))) for t in THEMES}
    wanted = sys.argv[2:]
    files = sorted(os.listdir(os.path.join(ROOT, "kingdom_modules")))
    for f in files:
        mid = f[:-5]
        if wanted and mid not in wanted:
            continue
        module = json.load(open(os.path.join(ROOT, "kingdom_modules", f)))
        scale = 2 if module["size"][0] > 20 else 3
        if module["size"][0] < 8:
            scale = 6
        sheet(mid, module, themes, scale).save(os.path.join(out_dir, mid + ".png"))
        print("rendered", mid)


if __name__ == "__main__":
    main()
