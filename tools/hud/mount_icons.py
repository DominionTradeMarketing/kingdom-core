"""Draws the riding HUD icons (icon_mount, icon_wings, icon_jump) in the style of the other 32x32 HUD icons:
dark outline, shaded body, a light highlight. Run: python3 tools/hud/mount_icons.py"""
import math
import os

from PIL import Image, ImageChops, ImageDraw, ImageFilter

OUT = os.path.join(os.path.dirname(__file__), "../../src/main/resources/assets/kingdom_core/textures/gui/hud")
S = 8  # supersampling
N = 32


def mask(draw_fn):
    m = Image.new("L", (N * S, N * S), 0)
    draw_fn(ImageDraw.Draw(m))
    return m.resize((N, N), Image.LANCZOS).point(lambda v: 255 if v > 110 else 0)


def shade(m, dark, mid, light, light_dir=(-1, -1)):
    """Fills mask m with mid, darker towards the bottom right, light rim on the top left, black outline."""
    img = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    px, mp = img.load(), m.load()
    for y in range(N):
        for x in range(N):
            if not mp[x, y]:
                continue
            t = (x + y) / (2 * N)
            c = tuple(int(mid[i] + (dark[i] - mid[i]) * max(0, t - 0.35) * 1.6) for i in range(3))
            lx, ly = x + light_dir[0], y + light_dir[1]
            if not (0 <= lx < N and 0 <= ly < N and mp[lx, ly]):
                c = light
            px[x, y] = c + (255,)
    outline = ImageChops.subtract(m.filter(ImageFilter.MaxFilter(3)), m)
    op = outline.load()
    for y in range(N):
        for x in range(N):
            if op[x, y]:
                px[x, y] = (14, 12, 18, 255)
    return img


def horseshoe(d):
    # a horseshoe: a thick ring whose open end narrows at the heels, like the real thing
    d.ellipse([3 * S, 2 * S, 29 * S, 30 * S], fill=255)
    d.ellipse([10 * S, 9 * S, 22 * S, 27 * S], fill=0)
    d.polygon([(12 * S, 22 * S), (20 * S, 22 * S), (23 * S, 32 * S), (9 * S, 32 * S)], fill=0)
    d.rectangle([0, 29 * S, 32 * S, 32 * S], fill=0)


def nails(img):
    p = img.load()
    for a in (165, 200, 235, 305, 340, 15):
        x = round(16 + 9.7 * math.cos(math.radians(a)))
        y = round(16 + 11.3 * math.sin(math.radians(a)))
        for dx, dy in ((0, 0), (1, 0)):
            p[x + dx, y + dy] = (36, 30, 28, 255)


def wing(d):
    # a wing spread up and to the right: three rows of feathers off a curved arm
    d.polygon([(3 * S, 26 * S), (8 * S, 12 * S), (17 * S, 5 * S), (29 * S, 3 * S), (26 * S, 9 * S), (29 * S, 10 * S),
               (24 * S, 15 * S), (27 * S, 17 * S), (20 * S, 21 * S), (22 * S, 24 * S), (13 * S, 26 * S)], fill=255)


def feathers(img):
    p = img.load()
    line = (120, 150, 190, 255)
    for (x0, y0, x1, y1) in ((9, 22, 24, 10), (8, 24, 20, 18), (11, 17, 26, 6)):
        for i in range(30):
            t = i / 29
            x, y = round(x0 + (x1 - x0) * t), round(y0 + (y1 - y0) * t)
            if p[x, y][3] and p[x, y][:3] != (14, 12, 18):
                p[x, y] = line


def chevrons(d):
    for top in (3, 14):
        d.polygon([(16 * S, top * S), (29 * S, (top + 11) * S), (23 * S, (top + 11) * S), (16 * S, (top + 5) * S),
                   (9 * S, (top + 11) * S), (3 * S, (top + 11) * S)], fill=255)


def main():
    shoe = shade(mask(horseshoe), (110, 110, 122), (196, 198, 208), (246, 246, 250))
    nails(shoe)
    shoe.save(os.path.join(OUT, "icon_mount.png"))
    w = shade(mask(wing), (150, 176, 214), (226, 236, 250), (255, 255, 255))
    feathers(w)
    w.save(os.path.join(OUT, "icon_wings.png"))
    shade(mask(chevrons), (40, 120, 190), (110, 196, 255), (214, 240, 255)).save(os.path.join(OUT, "icon_jump.png"))


if __name__ == "__main__":
    main()
