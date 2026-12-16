"""Round 7 kingdom art, cut from the person's Gemini sheets (project files kingdoms/concept/45-48).

  python3 tools/kingdom/cut_round7.py CONCEPT_DIR

- 45 tier badges -> textures/gui/kingdom/tier/<0-5>.png (32x32, Camp .. Crown)
- 46 worker portraits -> textures/gui/kingdom/portrait/<role>.png (48x48, Steward + the 11 hired roles)
- 47 clan crests -> textures/gui/kingdom/crest/<crest>.png (32x32)
- 48 Heart pedestal -> textures/block/heart_pedestal_<theme>_top.png and _side.png (16x16)
"""
import os
import sys

import numpy as np
from PIL import Image

ASSETS = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "src", "main", "resources", "assets", "kingdom_core", "textures")
THEMES = ["stone", "dread", "sylvan", "dwarven", "arcane"]
ROLES = ["steward", "guard", "farmer", "forester", "beastkeeper", "miner", "blacksmith", "alchemist", "merchant", "priest",
         "waykeeper", "trainer"]
CRESTS = ["lion", "wolf", "dragon", "griffin", "eagle", "stag", "bear", "serpent", "raven", "tower", "swords", "anvil",
          "tree", "sun", "moon", "skull"]


def cells(path, cols, rows, edge=45):
    """Each grid cell's picture, cropped to what isn't white, with a soft alpha from how far it is from white."""
    im = Image.open(path).convert("RGB")
    a = np.array(im).astype(int)
    h, w = a.shape[:2]
    diff = np.abs(a - 255).sum(2)
    out = []
    for r in range(rows):
        for c in range(cols):
            y0, y1, x0, x1 = r * h // rows, (r + 1) * h // rows, c * w // cols, (c + 1) * w // cols
            m = diff[y0:y1, x0:x1] > edge
            # ignore stray specks: keep rows and columns with a real run of picture
            rows_ok = np.nonzero(m.sum(1) > m.shape[1] * 0.04)[0]
            cols_ok = np.nonzero(m.sum(0) > m.shape[0] * 0.04)[0]
            ys, xs = rows_ok, cols_ok
            by0, by1, bx0, bx1 = ys.min() + y0, ys.max() + y0 + 1, xs.min() + x0, xs.max() + x0 + 1
            rgb = a[by0:by1, bx0:bx1]
            alpha = np.clip((diff[by0:by1, bx0:bx1] - 25) * 6, 0, 255)
            out.append(Image.fromarray(np.dstack([rgb, alpha]).astype("uint8"), "RGBA"))
    return out


def square(img, n, fit=True):
    w, h = img.size
    side = max(w, h)
    canvas = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    canvas.paste(img, ((side - w) // 2, (side - h) // 2))
    return canvas.resize((n, n), Image.LANCZOS)


def save(img, *parts):
    path = os.path.join(ASSETS, *parts)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path)


def main():
    d = sys.argv[1]
    for i, im in enumerate(cells(os.path.join(d, "45-tier-badges.png"), 6, 1)):
        save(square(im, 32), "gui", "kingdom", "tier", f"{i}.png")
    for role, im in zip(ROLES, cells(os.path.join(d, "46-worker-portraits.png"), 4, 3)):
        # inside the wooden frame only, fully opaque
        w, h = im.size
        inner = im.crop((int(w * 0.04), int(h * 0.04), int(w * 0.96), int(h * 0.96))).convert("RGB").convert("RGBA")
        save(square(inner, 48), "gui", "kingdom", "portrait", f"{role}.png")
    for crest, im in zip(CRESTS, cells(os.path.join(d, "47-clan-crests.png"), 4, 4, 90)):
        save(square(im, 32), "gui", "kingdom", "crest", f"{crest}.png")
    # the pedestal tiles sit on a known grid (share of the picture): 5 across, tops above sides
    ped = Image.open(os.path.join(d, "48-heart-pedestal.png")).convert("RGB")
    pw, ph = ped.size
    for row, face in ((0.205, "top"), (0.540, "side")):
        for i, fx in enumerate((0.058, 0.243, 0.430, 0.615, 0.802)):
            x0, y0 = int(fx * pw), int(row * ph)
            side = int(0.140 * pw)
            tex = ped.crop((x0, y0, x0 + side, y0 + side)).resize((16, 16), Image.BOX)
            save(tex, "block", f"heart_pedestal_{THEMES[i]}_{face}.png")
    print("wrote 6 badges, 12 portraits, 16 crests, 10 pedestal faces")


if __name__ == "__main__":
    main()
