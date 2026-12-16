"""Paints the kingdom guardian textures (iron golem layout, 128x128), one per theme, after the Gemini guardian
concept art (project files kingdoms/concept/19-guardians-all.png): a mossy stone gargoyle with blue runes, a bone
knight in rusted armor with red fire, a birch and moss treant with green eyes, a copper clockwork golem with green
patina and brass gears, and a suit of enchanted purple armor.

Usage: python3 tools/kingdom/make_guardians.py
"""
import os
import random
from PIL import Image

OUT = os.path.join(os.path.dirname(__file__), "..", "..", "src", "main", "resources", "assets", "kingdom_core",
                   "textures", "entity", "guardian")

# (u, v, w, h, d) for each box of the vanilla iron golem model
BOXES = {
    "head": (0, 0, 8, 10, 8), "nose": (24, 0, 2, 4, 2),
    "body": (0, 40, 18, 12, 11), "waist": (0, 70, 9, 5, 6),
    "right_arm": (60, 21, 4, 30, 6), "left_arm": (60, 58, 4, 30, 6),
    "right_leg": (37, 0, 6, 16, 5), "left_leg": (60, 0, 6, 16, 5),
}


def faces(u, v, w, h, d):
    """Yields (face, x0, y0, fw, fh) for a box's UV layout."""
    yield "top", u + d, v, w, d
    yield "bottom", u + d + w, v, w, d
    yield "right", u, v + d, d, h
    yield "front", u + d, v + d, w, h
    yield "left", u + d + w, v + d, d, h
    yield "back", u + 2 * d + w, v + d, w, h


def jitter(c, rnd, amt=14):
    return tuple(max(0, min(255, x + rnd.randint(-amt, amt))) for x in c) + (255,)


def mix(a, b, f):
    return tuple(int(a[i] + (b[i] - a[i]) * f) for i in range(3))


class Theme:
    def __init__(self, base, dark, accent, eyes, glow=None, pattern="bricks"):
        self.base, self.dark, self.accent, self.eyes, self.glow, self.pattern = base, dark, accent, eyes, glow, pattern

    def px(self, part, face, x, y, fw, fh, rnd):
        c = self.base
        if self.pattern == "bricks":
            if y % 4 == 3 or (x + (4 if (y // 4) % 2 else 0)) % 8 == 7:
                c = self.dark
        elif self.pattern == "bark":
            c = self.dark if (x * 7 + y // 3) % 5 == 0 else self.base
        elif self.pattern == "plates":
            if x % 6 == 0 or y % 6 == 0:
                c = self.dark
            if x % 6 == 1 and y % 6 == 1:
                c = self.accent
        elif self.pattern == "marble":
            if (x + y * 2) % 9 == 0:
                c = mix(self.base, self.dark, 0.6)
        elif self.pattern == "dark":
            c = self.dark if (x + y) % 7 == 0 else self.base
        out = jitter(c, rnd)
        # accents scattered over the body
        if rnd.random() < (0.012 if self.pattern == "dark" else 0.05):
            out = jitter(self.accent, rnd, 10)
        # glowing seams on chest and arms
        if self.glow and part in ("body", "right_arm", "left_arm") and face == "front":
            if part == "body" and fh // 2 - 2 <= y <= fh // 2 + 1 and fw // 2 - 3 <= x <= fw // 2 + 2:
                out = self.glow + (255,)
            elif part != "body" and y % 7 == 3:
                out = self.glow + (255,)
        return out


THEMES = {
    "stone": Theme((122, 124, 120), (84, 86, 84), (86, 122, 52), (90, 200, 255), pattern="bricks"),
    "dwarven": Theme((188, 104, 70), (130, 66, 44), (88, 160, 130), (255, 170, 40), glow=(255, 140, 30), pattern="plates"),
    "sylvan": Theme((212, 196, 150), (168, 148, 100), (84, 140, 48), (110, 255, 90), pattern="bark"),
    "arcane": Theme((150, 92, 208), (98, 58, 150), (205, 165, 250), (230, 200, 255), glow=(210, 150, 255), pattern="plates"),
    "dread": Theme((222, 214, 190), (150, 140, 120), (118, 96, 84), (255, 50, 30), glow=(255, 110, 30), pattern="dark"),
}


def paint(name, t):
    rnd = random.Random(name)
    im = Image.new("RGBA", (128, 128), (0, 0, 0, 0))
    px = im.load()
    for part, box in BOXES.items():
        for face, x0, y0, fw, fh in faces(*box):
            for y in range(fh):
                for x in range(fw):
                    px[x0 + x, y0 + y] = t.px(part, face, x, y, fw, fh, rnd)
    # head front: brow, eyes and mouth (head front is 8 wide, 10 tall at (8, 8))
    hx, hy = 8, 8
    for x in range(8):
        px[hx + x, hy + 3] = t.dark + (255,)
    for ex in (1, 2, 5, 6):
        px[hx + ex, hy + 4] = t.eyes + (255,)
    for x in range(2, 6):
        px[hx + x, hy + 7] = t.dark + (255,)
    # theme touches
    body_front = (11, 51)  # body front: 18 wide, 12 tall
    if name == "stone":
        # blue swirl runes on the chest and shoulders, moss on the head
        for (cx, cy) in ((15, 54), (24, 54)):
            for (dx, dy) in ((0, 0), (1, 0), (2, 0), (2, 1), (2, 2), (1, 2), (0, 2), (0, 1)):
                if (dx, dy) != (0, 1):
                    px[cx + dx, cy + dy] = (70, 190, 255, 255)
        for box in ("right_arm", "left_arm"):
            u, v, w, h, d = BOXES[box]
            for y in range(v + d + 2, v + d + 6):
                px[u + d + 1, y] = (70, 190, 255, 255)
                px[u + d + 2, y] = (70, 190, 255, 255)
        for x in range(8, 16):
            if rnd.random() < 0.5:
                px[x, rnd.randint(0, 7)] = (86, 122, 52, 255)
        for p in ((8, 0), (15, 0)):
            px[p] = (100, 100, 96, 255)
    if name == "sylvan":
        # birch bark patches, moss vines and leaf tufts
        for _ in range(140):
            x, y = rnd.randint(0, 127), rnd.randint(0, 127)
            if px[x, y][3]:
                px[x, y] = jitter((236, 234, 226), rnd, 8) if rnd.random() < 0.6 else (40, 40, 36, 255)
        for _ in range(120):
            x, y = rnd.randint(0, 127), rnd.randint(0, 127)
            if px[x, y][3]:
                px[x, y] = jitter((84, 140, 48), rnd, 20)
        for _ in range(50):
            px[rnd.randint(8, 15), rnd.randint(0, 7)] = jitter((80, 150, 50), rnd, 25)
    if name == "arcane":
        # dark visor slit and violet sparkles
        for x in range(8):
            px[8 + x, 8 + 4] = (40, 20, 70, 255)
        for _ in range(40):
            x, y = rnd.randint(0, 127), rnd.randint(0, 127)
            if px[x, y][3]:
                px[x, y] = (235, 210, 255, 255)
    if name == "dread":
        # dark gaps between the ribs with fire behind them, rusted shoulder plates, horns
        for r in range(4):
            y = body_front[1] + 2 + r * 2 + 1
            for x in range(13, 27):
                if x not in (19, 20):
                    px[x, y] = (255, 90, 30, 255) if rnd.random() < 0.4 else (40, 30, 28, 255)
        for box in ("right_arm", "left_arm"):
            u, v, w, h, d = BOXES[box]
            for x in range(u, u + 2 * d + 2 * w):
                for y in range(v + d, v + d + 6):
                    px[x, y] = jitter((118, 96, 84), rnd, 14)
                    if rnd.random() < 0.08:
                        px[x, y] = (255, 120, 30, 255)
        for p in ((8, 0), (9, 1), (15, 0), (14, 1)):
            px[p] = (235, 228, 210, 255)
    if name == "dwarven":
        # brass gears on the chest and shoulders
        for (cx, cy) in ((20, 57), (64, 24), (64, 61)):
            for dx in range(-2, 3):
                for dy in range(-2, 3):
                    if abs(dx) + abs(dy) <= 3 and (dx, dy) != (0, 0):
                        px[cx + dx, cy + dy] = (220, 170, 60, 255)
            px[cx, cy] = (90, 60, 30, 255)
    im.save(os.path.join(OUT, name + ".png"))


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    for n, t in THEMES.items():
        paint(n, t)
    print("wrote", len(THEMES), "guardian textures to", OUT)
