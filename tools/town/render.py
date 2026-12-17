"""Preview renders of the generated town (no Minecraft needed).

  python3 tools/town/render.py OUT_DIR

Reads /tmp/town_blocks.npy and /tmp/town_palette.json written by town.py.
Makes a labeled top-down map, a full view from the south, and close-ups.
"""

import json
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFont

COLORS = [
    ("copper", (95, 150, 120)), ("target", (220, 200, 180)), ("moss_block", (90, 120, 50)),
    ("blackstone", (42, 36, 44)), ("tuff", (108, 108, 98)), ("packed_mud", (142, 106, 80)),
    ("light_gray_terracotta", (135, 107, 98)), ("gray_terracotta", (57, 42, 36)), ("podzol", (92, 64, 30)),
    ("gray_stained_glass", (80, 80, 85)), ("black_", (25, 25, 30)), ("gray_wool", (62, 68, 71)),
    ("brown_wool", (114, 72, 40)), ("wither_rose", (30, 30, 20)), ("red_tulip", (190, 40, 40)),
    ("soul", (90, 210, 220)), ("brown_mushroom", (150, 110, 80)),
    # (substring, rgb) - first match wins
    ("water", (52, 98, 196)), ("lava", (230, 110, 20)),
    ("grass_block", (98, 150, 62)), ("short_grass", (90, 145, 55)), ("fern", (80, 130, 50)),
    ("leaves", (60, 112, 44)), ("azalea", (90, 130, 60)),
    ("dirt_path", (150, 122, 70)), ("coarse_dirt", (120, 86, 60)), ("farmland", (95, 65, 40)),
    ("dirt", (120, 86, 60)), ("gravel", (130, 125, 122)), ("sand", (215, 200, 150)), ("clay", (160, 165, 180)),
    ("wheat", (210, 180, 80)), ("potatoes", (110, 160, 60)), ("carrots", (110, 160, 60)), ("beetroots", (120, 150, 60)),
    ("sweet_berry", (70, 110, 50)), ("hay", (200, 170, 50)),
    ("deepslate_tile", (58, 58, 64)), ("deepslate", (70, 70, 76)),
    ("mossy", (105, 118, 95)), ("cracked_stone", (118, 118, 118)), ("chiseled_stone", (125, 125, 125)),
    ("stone_brick", (128, 128, 128)), ("cobblestone", (112, 112, 112)), ("polished_andesite", (140, 142, 142)),
    ("andesite", (136, 136, 136)), ("stone", (125, 125, 125)), ("bricks", (150, 80, 65)),
    ("calcite", (225, 225, 220)), ("white_terracotta", (210, 180, 165)), ("mushroom_stem", (205, 200, 190)),
    ("quartz", (235, 230, 225)),
    ("dark_oak", (68, 44, 22)), ("spruce", (112, 82, 50)), ("oak", (160, 130, 80)), ("birch", (200, 190, 140)),
    ("glass", (170, 200, 215)), ("iron_bars", (95, 95, 95)), ("ladder", (140, 110, 60)),
    ("lantern", (240, 190, 90)), ("torch", (240, 190, 90)), ("campfire", (230, 140, 50)),
    ("gold", (240, 200, 60)), ("lightning_rod", (200, 120, 80)),
    ("blue_", (45, 60, 160)), ("light_blue", (90, 160, 210)), ("yellow_", (230, 190, 40)), ("red_", (170, 40, 40)),
    ("white_", (235, 235, 235)), ("lime_", (120, 190, 40)), ("green_", (80, 110, 30)), ("orange_", (230, 120, 30)),
    ("purple_", (120, 50, 160)),
    ("barrel", (120, 90, 55)), ("chest", (150, 110, 50)), ("composter", (120, 90, 55)), ("bookshelf", (120, 90, 55)),
    ("melon", (110, 150, 40)), ("pumpkin", (200, 120, 30)), ("cake", (240, 230, 230)),
    ("lily", (60, 120, 40)), ("poppy", (190, 40, 40)), ("dandelion", (230, 210, 50)), ("cornflower", (80, 110, 210)),
    ("daisy", (230, 230, 210)), ("allium", (180, 120, 210)), ("orchid", (60, 160, 210)),
]
LABELS = {
    "king": "Castle (King)", "gate_guard": "Main Gate", "market_trader": "Market Square",
    "tavern_keeper": "Tavern", "blacksmith": "Blacksmith", "alchemist": "Alchemist",
    "dungeon_scout": "Dungeon Scout", "class_master": "Class Master's Hall", "clan_registrar": "Clan Registrar",
}


def load():
    W = np.load("/tmp/town_blocks.npy")
    pal = json.load(open("/tmp/town_palette.json"))
    cols = np.zeros((len(pal), 3), dtype=np.float32)
    for i, s in enumerate(pal):
        name = s.split("[")[0].replace("minecraft:", "")
        for sub, c in COLORS:
            if sub in name:
                cols[i] = c
                break
        else:
            cols[i] = (150, 150, 150)
    # invisible light blocks render as air
    for i, s in enumerate(pal):
        if s.split("[")[0] == "minecraft:light":
            W = np.where(W == i, 0, W)
    return W, pal, cols


def font(size):
    for p in ("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
              "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf"):
        try:
            return ImageFont.truetype(p, size)
        except OSError:
            pass
    return ImageFont.load_default()


def topdown(W, cols, t=4):
    X, H, Z = W.shape
    solid = W != 0
    top = H - 1 - np.argmax(solid[:, ::-1, :], axis=1)          # (X, Z)
    ids = np.take_along_axis(W, top[:, None, :], axis=1)[:, 0, :]
    rgb = cols[ids]
    # hillshade from the north-west + height tint
    gz, gx = np.gradient(top.astype(np.float32), axis=(1, 0)), None
    dzh = np.gradient(top.astype(np.float32), axis=1)
    dxh = np.gradient(top.astype(np.float32), axis=0)
    shade = 1 + np.clip(-(dxh + dzh) * 0.08, -0.35, 0.35)
    shade *= 0.85 + 0.15 * (top - top.min()) / max(1, top.max() - top.min())
    rgb = np.clip(rgb * shade[..., None], 0, 255).astype(np.uint8)
    img = Image.fromarray(np.transpose(rgb, (1, 0, 2))).resize((X * t, Z * t), Image.NEAREST)
    return img


def front_view(W, cols, x0=0, z0=0, x1=None, z1=None, t=6, ky=0.85, kz=0.55, bg=(120, 130, 150)):
    """Oblique view from the south: tops and south faces, back to front."""
    X, H, Z = W.shape
    x1 = X if x1 is None else x1
    z1 = Z if z1 is None else z1
    sub = W[x0:x1, :, z0:z1]
    sx, sh, sz = sub.shape
    th, fh = max(1, int(round(t * kz))), max(1, int(round(t * ky)))
    w_px = sx * t
    h_px = sz * th + sh * fh + 4 * t
    img = np.empty((h_px, w_px, 3), dtype=np.uint8)
    img[:] = bg
    solid = sub != 0
    above = np.zeros_like(solid); above[:, :-1, :] = solid[:, 1:, :]
    front = np.zeros_like(solid); front[:, :, :-1] = solid[:, :, 1:]
    vis = solid & (~above | ~front)
    xs, ys, zs = np.nonzero(vis)
    order = np.lexsort((ys, zs))       # back (small z) to front, bottom to top
    xs, ys, zs = xs[order], ys[order], zs[order]
    ids = sub[xs, ys, zs]
    base = cols[ids]
    # small per-block noise so big surfaces don't look flat
    noise = (np.sin(xs * 12.9898 + zs * 78.233 + ys * 37.719) * 43758.5453) % 1
    base = base * (0.93 + 0.1 * noise[:, None])
    topc = np.clip(base * 1.05, 0, 255).astype(np.uint8)
    frontc = np.clip(base * 0.72, 0, 255).astype(np.uint8)
    oy = sh * fh + 2 * t
    for i in range(len(xs)):
        x, y, z = xs[i], ys[i], zs[i]
        px = x * t
        py = oy + z * th - y * fh
        if not above[x, y, z]:
            img[py - th:py, px:px + t] = topc[i]
        if not front[x, y, z]:
            img[py:py + fh, px:px + t] = frontc[i]
    # crop empty sky at the top
    rows = np.nonzero((img != np.array(bg, dtype=np.uint8)).any(axis=(1, 2)))[0]
    if len(rows):
        img = img[max(rows[0] - 2 * t, 0):rows[-1] + 1]
    return Image.fromarray(img)


def main(out):
    import os
    os.makedirs(out, exist_ok=True)
    W, pal, cols = load()
    meta = json.load(open(sys.argv[2])) if len(sys.argv) > 2 else None

    # the in-game town map (P) shows this picture; keep it in step with the town
    here = os.path.dirname(os.path.abspath(__file__))
    tex = os.path.join(here, "..", "..", "src/main/resources/assets/kingdom_core/textures/gui/town_map.png")
    topdown(W, cols, 2).convert("RGB").save(tex)

    td = topdown(W, cols, 4)
    if meta:
        d = ImageDraw.Draw(td)
        f = font(26)
        for k, (x, y, z) in meta["npcs"].items():
            if k not in LABELS:
                continue
            label = LABELS[k]
            px, pz = x * 4, z * 4
            bb = d.textbbox((0, 0), label, font=f)
            w, h = bb[2] - bb[0], bb[3] - bb[1]
            bx, by = px - w // 2, pz - 60
            d.rounded_rectangle((bx - 10, by - 8, bx + w + 10, by + h + 12), 8, fill=(244, 232, 200), outline=(90, 60, 30), width=3)
            d.text((bx, by), label, font=f, fill=(60, 40, 20))
            d.ellipse((px - 7, pz - 7, px + 7, pz + 7), fill=(220, 40, 40), outline=(255, 255, 255), width=2)
    td.save(os.path.join(out, "1-map-top-down.png"))
    front_view(W, cols, t=6).save(os.path.join(out, "2-whole-town-from-south.png"))
    front_view(W, cols, 100, 0, 200, 110, t=14).save(os.path.join(out, "3-castle.png"))
    front_view(W, cols, 110, 125, 190, 215, t=14).save(os.path.join(out, "4-market-square.png"))
    front_view(W, cols, 115, 255, 185, 300, t=16).save(os.path.join(out, "5-main-gate.png"))
    front_view(W, cols, 20, 150, 120, 260, t=12).save(os.path.join(out, "6-west-alchemist-tavern.png"))
    front_view(W, cols, 170, 30, 300, 160, t=10).save(os.path.join(out, "7-east-halls.png"))
    front_view(W, cols, 170, 175, 295, 290, t=10).save(os.path.join(out, "8-south-east-houses.png"))


if __name__ == "__main__":
    main(sys.argv[1])
