"""Paints the kingdom guardian textures (iron golem layout, 128x128), one per theme, after the Gemini guardian
concept art (project files kingdoms/concept/07 and 08): moss-flecked castle stone with blue eyes, rusted forge
iron with glowing orange seams and brass, bark with leaf tufts and green eyes, white marble with amethyst, and
blackstone with bone ribs and soul-fire eyes.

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
    "stone": Theme((128, 128, 124), (88, 88, 86), (86, 122, 52), (90, 200, 255)),
    "dwarven": Theme((92, 72, 62), (52, 40, 36), (190, 140, 60), (255, 170, 40), glow=(255, 120, 30), pattern="plates"),
    "sylvan": Theme((118, 82, 46), (78, 52, 28), (70, 140, 50), (110, 255, 90), pattern="bark"),
    "arcane": Theme((226, 224, 232), (180, 170, 200), (160, 100, 230), (200, 150, 255), glow=(190, 120, 255), pattern="marble"),
    "dread": Theme((44, 40, 48), (24, 22, 28), (220, 214, 196), (60, 230, 220), glow=(60, 220, 210), pattern="dark"),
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
    if name == "stone":
        # crenellations on the shoulders: lighter top edge, moss on the head top
        for x in range(18):
            px[11 + x, 51] = (150, 150, 146, 255)
        for x in range(8, 16):
            if rnd.random() < 0.5:
                px[x, rnd.randint(0, 7)] = (86, 122, 52, 255)
    if name == "sylvan":
        # leaf tufts on head top and shoulders
        for _ in range(40):
            px[rnd.randint(8, 15), rnd.randint(0, 7)] = jitter((70, 140, 50), rnd, 25)
        for _ in range(60):
            px[rnd.randint(11, 28), rnd.randint(40, 50)] = jitter((70, 140, 50), rnd, 25)
    if name == "arcane":
        # crystal on the head top and chest gem
        for x in range(10, 14):
            for y in range(2, 6):
                px[x, y] = (170, 110, 240, 255) if (x + y) % 2 else (215, 180, 255, 255)
    if name == "dread":
        # bone ribs across the chest front (body front at (11, 51), 18 wide, 12 tall)
        for r in range(4):
            y = 51 + 2 + r * 2
            for x in range(13, 27):
                if x not in (19, 20):
                    px[x, y] = (220, 214, 196, 255)
        # horns on the head top corners
        for p in ((8, 0), (9, 1), (15, 0), (14, 1)):
            px[p] = (220, 214, 196, 255)
    if name == "dwarven":
        # brass shoulder plates on the arm tops
        for box in ("right_arm", "left_arm"):
            u, v, w, h, d = BOXES[box]
            for x in range(u + d, u + d + w):
                for y in range(v, v + d):
                    px[x, y] = jitter((190, 140, 60), rnd, 12)
    im.save(os.path.join(OUT, name + ".png"))


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    for n, t in THEMES.items():
        paint(n, t)
    print("wrote", len(THEMES), "guardian textures to", OUT)
