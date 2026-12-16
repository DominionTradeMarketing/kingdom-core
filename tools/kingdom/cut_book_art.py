"""Kingdom Book tab icons, cut from the person's Gemini book page (project file kingdoms/concept/41-kingdom-book-page.png).

  python3 tools/kingdom/cut_book_art.py ART.png

Writes textures/gui/kingdom/tab/<tab>.png (16x16, parchment made see-through) for the book's tabs:
build (hammer), buildings (house), treasury (coin), kingdom (crown), chronicle (scroll).
"""
import os
import sys

import numpy as np
from PIL import Image

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "src", "main", "resources", "assets", "kingdom_core",
                   "textures", "gui", "kingdom", "tab")
# centre of each tab icon in the art, as a share of the picture's width and height
TABS = {"build": (0.2275, 0.126), "buildings": (0.281, 0.122), "treasury": (0.334, 0.129),
        "kingdom": (0.3875, 0.129), "chronicle": (0.44, 0.129)}


def main():
    im = Image.open(sys.argv[1]).convert("RGB")
    w, h = im.size
    half = int(w * 0.0145)
    os.makedirs(OUT, exist_ok=True)
    for name, (fx, fy) in TABS.items():
        cx, cy = int(fx * w), int(fy * h)
        a = np.array(im.crop((cx - half, cy - half, cx + half, cy + half))).astype(int)
        edge = np.concatenate([a[0], a[-1], a[:, 0], a[:, -1]])
        bg = np.median(edge, axis=0)
        keep = np.abs(a - bg).sum(2) > 70
        rgba = np.dstack([a, np.where(keep, 255, 0)]).astype("uint8")
        icon = Image.fromarray(rgba, "RGBA")
        small = icon.resize((16, 16), Image.BOX)
        px = small.load()
        for y in range(16):
            for x in range(16):
                r, g, b, al = px[x, y]
                if al > 100:
                    k = 255 / al
                    px[x, y] = (min(255, int(r * k)), min(255, int(g * k)), min(255, int(b * k)), 255)
                else:
                    px[x, y] = (0, 0, 0, 0)
        small.save(os.path.join(OUT, name + ".png"))
    print("wrote", len(TABS), "tab icons")


if __name__ == "__main__":
    main()
