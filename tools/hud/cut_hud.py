"""Cut the Gemini HUD art into GUI textures.

Sources (art/concept/hud/):
  01-bars.png          health / food / XP bars, empty and full
  02-icons.png         12 status icons in a 4x3 grid
  03-bounty-board.png  wooden board + 3 parchment cards (plain, green ribbon, gold ribbon)
  04-skill-slots.png   skill slot: normal, glowing (ready), cooldown
Output: src/main/resources/assets/kingdom_core/textures/gui/hud/*.png
Prints the fill area of each bar (as fractions of the texture) for VitalsHud.

Run from the repo root: python3 tools/hud/cut_hud.py
"""
from collections import deque
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
ART = ROOT / "art/concept/hud"
OUT = ROOT / "src/main/resources/assets/kingdom_core/textures/gui/hud"


def flood_alpha(rgb, tol):
    """Alpha 0 for pixels connected to the crop border whose colour is close to the border colour."""
    h, w, _ = rgb.shape
    border = np.concatenate([rgb[0], rgb[-1], rgb[:, 0], rgb[:, -1]])
    bg = np.median(border, axis=0)
    close = np.abs(rgb.astype(int) - bg).sum(2) <= tol
    seen = np.zeros((h, w), bool)
    q = deque()
    for x in range(w):
        for y in (0, h - 1):
            if close[y, x] and not seen[y, x]:
                seen[y, x] = True
                q.append((y, x))
    for y in range(h):
        for x in (0, w - 1):
            if close[y, x] and not seen[y, x]:
                seen[y, x] = True
                q.append((y, x))
    while q:
        y, x = q.popleft()
        for ny, nx in ((y + 1, x), (y - 1, x), (y, x + 1), (y, x - 1)):
            if 0 <= ny < h and 0 <= nx < w and close[ny, nx] and not seen[ny, nx]:
                seen[ny, nx] = True
                q.append((ny, nx))
    return np.where(seen, 0, 255).astype(np.uint8)


def cut(src, box, tol=36):
    im = np.asarray(Image.open(ART / src).convert("RGB"))
    x0, y0, x1, y1 = box
    rgb = im[y0:y1, x0:x1]
    a = flood_alpha(rgb, tol)
    ys, xs = np.nonzero(a)
    rgb, a = rgb[ys.min():ys.max() + 1, xs.min():xs.max() + 1], a[ys.min():ys.max() + 1, xs.min():xs.max() + 1]
    return Image.fromarray(np.dstack([rgb, a]), "RGBA")


def shrink(img, size):
    """Downscale with soft filtering, then make alpha crisp (no dark halos)."""
    out = img.resize(size, Image.LANCZOS)
    arr = np.asarray(out).copy()
    arr[..., 3] = np.where(arr[..., 3] >= 128, 255, 0)
    return Image.fromarray(arr, "RGBA")


def save(img, name):
    OUT.mkdir(parents=True, exist_ok=True)
    img.save(OUT / f"{name}.png")
    print(f"{name}.png {img.size[0]}x{img.size[1]}")


def fill_span(img, channel_test):
    """Columns and rows where the bar's fill colour is, as fractions of the image."""
    arr = np.asarray(img).astype(int)
    m = channel_test(arr[..., 0], arr[..., 1], arr[..., 2]) & (arr[..., 3] > 0)
    cols = np.nonzero(m.sum(0) > m.shape[0] * 0.15)[0]
    cols = cols[cols > img.size[0] * 0.14]  # right of the heart / drumstick
    rows = np.nonzero(m.sum(1) > m.shape[1] * 0.25)[0]
    w, h = img.size
    return cols.min() / w, (cols.max() + 1) / w, rows.min() / h, (rows.max() + 1) / h


def main():
    # Bars: empty and full at the same size so the full one can be cropped over the empty one.
    bars = {
        "health": ((160, 347, 1285, 551), (1425, 347, 2554, 551), lambda r, g, b: (r > 150) & (g < 90)),
        "food": ((156, 662, 1285, 870), (1425, 662, 2554, 870), lambda r, g, b: (r > 170) & (g > 70) & (g < 170) & (b < 90)),
        "xp": ((160, 1020, 1289, 1163), (1428, 1020, 2560, 1163), lambda r, g, b: (g > 110) & (r < 150) & (b < 150)),
    }
    for name, (empty_box, full_box, test) in bars.items():
        size = (256, 32) if name == "xp" else (192, 36)
        empty = shrink(cut("01-bars.png", empty_box), size)
        full = shrink(cut("01-bars.png", full_box), size)
        save(empty, f"{name}_empty")
        save(full, f"{name}_full")
        print(f"  {name} fill x {fill_span(full, test)[0]:.3f}-{fill_span(full, test)[1]:.3f} "
              f"y {fill_span(full, test)[2]:.3f}-{fill_span(full, test)[3]:.3f}")

    # Icons: 4 columns x 3 rows of tiles. Cut inside each tile, drop the tile colour, fit in 32x32.
    names = [["heart", "heart_absorb", "food", "armor"],
             ["air", "coin", "crown", "banner"],
             ["party", "skull", "poison", "wither"]]
    cx = [345, 895, 1445, 1995]
    cy = [322, 872, 1422]
    for r, row in enumerate(names):
        for c, name in enumerate(row):
            icon = cut("02-icons.png", (cx[c] - 190, cy[r] - 190, cx[c] + 190, cy[r] + 190), tol=30)
            scale = 30 / max(icon.size)
            small = shrink(icon, (max(1, round(icon.size[0] * scale)), max(1, round(icon.size[1] * scale))))
            canvas = Image.new("RGBA", (32, 32))
            canvas.paste(small, ((32 - small.size[0]) // 2, (32 - small.size[1]) // 2))
            save(canvas, f"icon_{name}")

    # Bounty Board.
    board = cut("03-bounty-board.png", (150, 95, 1792, 1414), tol=10)
    save(shrink(board, (320, 256)), "board")
    for name, box in (("card", (1904, 92, 2600, 506)), ("card_active", (1880, 558, 2610, 972)),
                      ("card_ready", (1880, 1023, 2610, 1440))):
        save(shrink(cut("03-bounty-board.png", box), (128, 80)), name)

    # Skill slots.
    save(shrink(cut("04-skill-slots.png", (231, 442, 864, 1088)), (32, 32)), "slot")
    save(shrink(cut("04-skill-slots.png", (1030, 430, 1700, 1100), tol=60), (32, 32)), "slot_ready")


if __name__ == "__main__":
    main()
