"""Round 8 kingdom art, cut from the person's Gemini sheets (project files kingdoms/concept/49-52).

  python3 tools/kingdom/cut_round8.py CONCEPT_DIR

- 49 raid banners -> textures/gui/kingdom/raid/victory.png and defeat.png (640 wide, shown across the top of the screen when a raid ends)
- 50 theme cards -> textures/gui/kingdom/card/<theme>.png (80x138, the Themes row in the Kingdom tab)
- 51 expedition map -> textures/gui/kingdom/expedition_map.png (512x288, the Guard's expedition dialog)
- 52 chronicle scenes -> textures/gui/kingdom/scene/<theme>.png (128x132, the chronicle dialogs)

GUI textures are drawn with nearest filtering, so the art is shrunk with a box filter (an average of each block of pixels)
to keep the pixel-art edges clean.
"""
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

GUI = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "src", "main", "resources", "assets", "kingdom_core",
                   "textures", "gui", "kingdom")
THEMES = ["stone", "dread", "sylvan", "dwarven", "arcane"]


def runs(values, threshold, min_len=20):
    out, start = [], None
    for i, v in enumerate(values):
        if v > threshold and start is None:
            start = i
        if v <= threshold and start is not None:
            out.append((start, i))
            start = None
    if start is not None:
        out.append((start, len(values)))
    return [r for r in out if r[1] - r[0] > min_len]


def panels(path, row_threshold, col_threshold):
    """Each picture on a white sheet, cropped tight to its own ink (row by row, then each column's own rows)."""
    im = Image.open(path).convert("RGB")
    a = np.asarray(im).astype(int)
    ink = np.abs(a - 255).sum(2) > 40
    out = []
    for r0, r1 in runs(ink.mean(1), row_threshold):
        for c0, c1 in runs(ink[r0:r1].mean(0), col_threshold):
            rows = runs(ink[r0:r1, c0:c1].mean(1), 0.2, 5)
            top, bottom = (r0 + rows[0][0], r0 + rows[-1][1]) if rows else (r0, r1)
            out.append(im.crop((c0, top, c1, bottom)))
    return out


def clear_background(img):
    """The white sheet around a picture (and in its notches, like the Dread card's spikes) becomes see-through:
    near-white pixels joined to the picture's edge are flood-filled from the four corners."""
    a = np.asarray(img.convert("RGB")).astype(int)
    white = Image.fromarray(((np.abs(a - 255).sum(2) < 60) * 255).astype(np.uint8), "L")
    w, h = white.size
    for corner in [(0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)]:
        if white.getpixel(corner) == 255:
            ImageDraw.floodfill(white, corner, 128)
    alpha = np.where(np.asarray(white) == 128, 0, 255).astype(np.uint8)
    out = img.convert("RGBA")
    out.putalpha(Image.fromarray(alpha, "L"))
    return out


def save(img, size, *parts, see_through=False):
    path = os.path.join(GUI, *parts)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    if see_through:
        # trim the soft drop shadow: keep only the box of clearly drawn (darker) pixels
        a = np.abs(np.asarray(img.convert("RGB")).astype(int) - 255).sum(2) > 150
        rows, cols = np.where(a.mean(1) > 0.05)[0], np.where(a.mean(0) > 0.05)[0]
        img = img.crop((cols[0], rows[0], cols[-1] + 1, rows[-1] + 1))
        small = clear_background(img).resize(size, Image.BOX)
        a = np.asarray(small).copy()
        a[..., 3] = np.where(a[..., 3] < 128, 0, 255)  # crisp edges, no grey fringe
        Image.fromarray(a, "RGBA").save(path)
    else:
        img.convert("RGB").resize(size, Image.BOX).save(path)
    print("wrote", os.path.relpath(path, GUI), size)


def main(concept):
    banners = panels(os.path.join(concept, "49-raid-banners.png"), 0.2, 0.1)
    assert len(banners) == 2, len(banners)
    for name, img in zip(["victory", "defeat"], banners):
        save(img, (640, round(640 * img.height / img.width)), "raid", name + ".png")

    cards = panels(os.path.join(concept, "50-theme-cards.png"), 0.2, 0.1)
    assert len(cards) == 5, len(cards)
    for theme, img in zip(THEMES, cards):
        save(img, (80, 138), "card", theme + ".png", see_through=True)

    save(Image.open(os.path.join(concept, "51-expedition-map.png")), (512, 288), "expedition_map.png")

    scenes = panels(os.path.join(concept, "52-chronicle-scenes.png"), 0.2, 0.1)
    assert len(scenes) == 5, len(scenes)
    for theme, img in zip(THEMES, scenes):
        save(img, (128, 132), "scene", theme + ".png")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "/mnt/project-files/kingdoms/concept")
