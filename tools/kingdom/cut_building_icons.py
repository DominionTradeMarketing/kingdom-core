"""Cuts the 42 kingdom building icons from the Gemini icon sheet (project file kingdoms/concept/40-building-icons.png,
6 columns x 7 rows in the order of NAMES) into 32x32 GUI textures for the Kingdom Book.

Usage: python3 tools/kingdom/cut_building_icons.py SHEET.png
Writes src/main/resources/assets/kingdom_core/textures/gui/kingdom/module/<module id>.png
"""
import os
import sys

from PIL import Image

NAMES = ["keep", "barracks", "storehouse", "farm", "watchtower", "lumber_yard",
         "forge", "apothecary", "waystone", "training_grounds", "trading_post", "chapel",
         "enchanters_altar", "library", "treasury", "great_hall", "wonder", "crystal_pylon",
         "beast_roost", "sky_isle", "portal_gate", "jousting_lists", "bone_crypt", "moonwell",
         "mine_shaft", "rune_circle", "wall", "gatehouse", "tower", "road",
         "plaza", "lamp_post", "banner_pole", "bench", "well", "market_stall",
         "statue", "hedge", "themed_tree", "crystal_cluster", "garden", "unknown"]
OUT = os.path.join(os.path.dirname(__file__), "..", "..", "src", "main", "resources", "assets", "kingdom_core",
                   "textures", "gui", "kingdom", "module")


def frame(im, x0, y0, x1, y1):
    """Bounding box of the non-white frame inside a rough cell."""
    cell = im.crop((x0, y0, x1, y1)).convert("L").point(lambda v: 255 if v < 225 else 0)
    bb = cell.getbbox()
    return (x0 + bb[0], y0 + bb[1], x0 + bb[2], y0 + bb[3])


def main(sheet):
    im = Image.open(sheet).convert("RGB")
    W, H = im.size
    os.makedirs(OUT, exist_ok=True)
    # the frames sit on a grid with wide white gutters: search a little around each one
    sx, sy = W / 2336, H / 1752
    for i, name in enumerate(NAMES):
        r, c = divmod(i, 6)
        gx, gy = (163 + 356.5 * c) * sx, (55 + 239.5 * r) * sy
        fx0, fy0, fx1, fy1 = frame(im, int(gx - 30 * sx), int(gy - 15 * sy), int(gx + 257 * sx), int(gy + 222 * sy))
        # inside the stone frame, then the middle square
        ix, iy = (fx1 - fx0) * 0.08, (fy1 - fy0) * 0.1
        x0, y0, x1, y1 = fx0 + ix, fy0 + iy, fx1 - ix, fy1 - iy
        s = min(x1 - x0, y1 - y0)
        cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
        icon = im.crop((int(cx - s / 2), int(cy - s / 2), int(cx + s / 2), int(cy + s / 2))).resize((32, 32), Image.LANCZOS)
        icon.save(os.path.join(OUT, name + ".png"))
    print("cut", len(NAMES), "building icons")


if __name__ == "__main__":
    main(sys.argv[1])
