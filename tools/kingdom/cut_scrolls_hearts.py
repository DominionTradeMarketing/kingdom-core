"""Blueprint scrolls and Kingdom Heart crystals per theme, cut from the person's Gemini art
(project file kingdoms/concept/42-blueprints-hearts.png: top row scrolls, bottom row hearts, in theme order).

  python3 tools/kingdom/cut_scrolls_hearts.py ART.png

Writes textures/item/blueprint_<theme>.png and kingdom_heart_<theme>.png (32x32) and the item models
blueprint.json / kingdom_heart.json with one custom_model_data override per theme (1 = stone ... 5 = arcane).
"""
import json
import os
import sys

import numpy as np
from PIL import Image

THEMES = ["stone", "dread", "sylvan", "dwarven", "arcane"]
ASSETS = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "src", "main", "resources", "assets", "kingdom_core")
N = 32


def cut(a, x0, y0, x1, y1):
    sub = a[y0:y1, x0:x1]
    mask = np.abs(sub - 255).sum(2) > 60
    ys, xs = np.nonzero(mask)
    bx0, bx1, by0, by1 = xs.min(), xs.max(), ys.min(), ys.max()
    side = max(bx1 - bx0, by1 - by0) + 1
    cx, cy = (bx0 + bx1) // 2, (by0 + by1) // 2
    box = (cx - side // 2, cy - side // 2, cx - side // 2 + side, cy - side // 2 + side)
    rgb = Image.fromarray(sub.astype("uint8")).crop(box).resize((N, N), Image.BOX)
    alpha = Image.fromarray((mask * 255).astype("uint8")).crop(box).resize((N, N), Image.BOX)
    out = rgb.convert("RGBA")
    px, mp = out.load(), alpha.load()
    for y in range(N):
        for x in range(N):
            r, g, b, _ = px[x, y]
            px[x, y] = (r, g, b, 255 if mp[x, y] > 110 else 0)
    return out


def model(item):
    return {
        "parent": "minecraft:item/generated",
        "textures": {"layer0": f"kingdom_core:item/{item}_stone"},
        "overrides": [{"predicate": {"custom_model_data": i + 1}, "model": f"kingdom_core:item/{item}_{t}"}
                      for i, t in enumerate(THEMES)],
    }


def main():
    im = Image.open(sys.argv[1]).convert("RGB")
    a = np.array(im).astype(int)
    w, h = im.size
    for r, item in enumerate(["blueprint", "kingdom_heart"]):
        for c, t in enumerate(THEMES):
            icon = cut(a, c * w // 5, r * h // 2, (c + 1) * w // 5, (r + 1) * h // 2)
            icon.save(os.path.join(ASSETS, "textures", "item", f"{item}_{t}.png"))
            with open(os.path.join(ASSETS, "models", "item", f"{item}_{t}.json"), "w") as f:
                json.dump({"parent": "minecraft:item/generated", "textures": {"layer0": f"kingdom_core:item/{item}_{t}"}}, f, indent=2)
        with open(os.path.join(ASSETS, "models", "item", f"{item}.json"), "w") as f:
            json.dump(model(item), f, indent=2)
    print("wrote 10 icons and models")


if __name__ == "__main__":
    main()
