#!/usr/bin/env python3
"""Terrain pictures and numbers for each world-gen setting, from the biome map job's 'near' map
(biomes every 4 blocks, generator ground heights every 12 blocks, 2,048 blocks around town).

    python3 tools/worldgen/relief.py <dir> [<dir> ...] --out <outdir>

For each setting it writes:
  <label>-relief.png   top-down shaded relief, coloured by kind of land, water in blue, rings every 500 blocks
  <label>-view.png     a low 3D view of the 1,600 x 1,600 blocks north of town, looking north (what a player
                       walking out of town would see)
and relief-compare.png / view-compare.png side by side, plus terrain.json + terrain.md with:
  land_above_sea     median height of dry land above sea level
  hills_40           share of dry land 40+ blocks above sea level
  relief_256         median height difference inside a 256 x 256 window (how bumpy a short walk is)
  peaks_2000         hilltops within 2,000 blocks that stand 40+ blocks above everything within 192 blocks
                     (natural landmarks you can see and walk to)
  sightline          share of points 300 blocks out from town that are hidden from a player standing in town
                     by land in between (BotW's "triangle rule": land that hides what's next)

Called by biomemap.py render when the near maps have heights. Needs numpy, pillow and scipy.
"""
import argparse
import json
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw
from scipy import ndimage

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import biomemap  # noqa: E402

WATER_FAMS = {"ocean", "river"}


def load(d):
    meta, grid = biomemap.load(d, "near")
    if "height_size" not in meta or not os.path.exists(os.path.join(d, "near.height.bin")):
        return None
    hs, he = meta["height_size"], meta["height_every"]
    coarse = np.fromfile(os.path.join(d, "near.height.bin"), dtype="<i2").reshape(hs, hs).astype(np.float32)
    n = meta["size"]
    # Smooth upsample of the 12-block height grid to the 4-block biome grid.
    zoom = n / hs
    height = ndimage.zoom(coarse, zoom, order=1)[:n, :n]
    if height.shape != (n, n):
        height = np.pad(height, ((0, n - height.shape[0]), (0, n - height.shape[1])), mode="edge")
    fam = np.array([b["family"] for b in meta["biomes"]])[grid]
    sea = meta.get("sea_level", 63)
    water = (height <= sea) | np.isin(fam, list(WATER_FAMS)) & (height <= sea + 2)
    return meta, grid, fam, height, water, sea


def colors(fam, height, water, sea):
    rgb = np.zeros(fam.shape + (3,), dtype=np.float32)
    for f, c in biomemap.FAMILY_COLORS.items():
        rgb[fam == f] = c
    # Higher land is lighter and greyer; peaks well above the tree line go to rock and snow.
    up = np.clip((height - sea) / 180.0, 0, 1)[..., None]
    rgb = rgb * (1 - 0.45 * up) + np.array([150, 145, 140]) * 0.45 * up
    snow = np.clip((height - sea - 140) / 40.0, 0, 1)[..., None]
    rgb = rgb * (1 - snow) + np.array([240, 244, 248]) * snow
    depth = np.clip((sea - height) / 40.0, 0, 1)[..., None]
    wcol = np.array([70, 120, 200]) * (1 - depth) + np.array([25, 45, 110]) * depth
    rgb = np.where(water[..., None], wcol, rgb)
    return rgb


def hillshade(height, step, az=315, alt=40):
    gy, gx = np.gradient(height, step)
    slope = np.arctan(np.hypot(gx, gy) * 3.0)
    aspect = np.arctan2(-gx, gy)
    a, z = math.radians(az), math.radians(90 - alt)
    shade = np.cos(z) * np.cos(slope) + np.sin(z) * np.sin(slope) * np.cos(a - aspect)
    return np.clip(shade, 0, 1)


def relief_image(meta, fam, height, water, sea):
    rgb = colors(fam, height, water, sea)
    sh = hillshade(height, meta["step"])[..., None]
    rgb = rgb * (0.35 + 0.85 * sh)
    img = Image.fromarray(np.clip(rgb, 0, 255).astype(np.uint8))
    d = ImageDraw.Draw(img)
    c = meta["size"] / 2
    for r in (500, 1000, 1500, 2000):
        rr = r / meta["step"]
        d.ellipse([c - rr, c - rr, c + rr, c + rr], outline=(255, 255, 255), width=1)
    d.rectangle([c - 40, c - 40, c + 40, c + 40], outline=(255, 60, 60), width=2)  # the town square (320 blocks)
    return img


def view_image(meta, fam, height, water, sea, w=960, h=420):
    """Low perspective view looking north from just south of town, painter's algorithm on columns."""
    step = meta["step"]
    n = meta["size"]
    c = n // 2
    rgb = colors(fam, height, water, sea) * (0.45 + 0.75 * hillshade(height, step, az=200, alt=35)[..., None])
    hw = np.where(water, sea, height)
    eye_row = c + int(60 / step)          # 60 blocks south of the town center
    eye_h = float(hw[c, c]) + 30          # a little above the castle hill
    fov = math.radians(70)
    img = np.zeros((h, w, 3), dtype=np.float32)
    sky_top, sky_bot = np.array([70, 110, 170]), np.array([190, 210, 230])
    for y in range(h):
        t = y / h
        img[y] = sky_top * (1 - t) + sky_bot * t
    ybuf = np.full(w, h, dtype=np.int32)
    horizon = h * 0.42
    scale = (w / 2) / math.tan(fov / 2)
    cols = np.arange(w)
    dirs = (cols - w / 2) / scale  # x offset per unit of forward distance
    max_rows = min(eye_row, int(1600 / step))
    for k in range(1, max_rows):
        dist = k * step
        row = eye_row - k
        if row < 0:
            break
        xs = c + dirs * k
        xi = np.clip(xs.astype(np.int32), 0, n - 1)
        hh = hw[row, xi]
        sy = (horizon - (hh - eye_h) / dist * scale).astype(np.int32)
        fade = min(1.0, dist / 1700.0)
        col = rgb[row, xi] * (1 - fade * 0.55) + sky_bot * fade * 0.55
        draw = sy < ybuf
        for x in np.nonzero(draw)[0]:
            top = max(0, sy[x])
            img[top:ybuf[x], x] = col[x]
            ybuf[x] = top
    return Image.fromarray(np.clip(img, 0, 255).astype(np.uint8))


def measure(meta, fam, height, water, sea):
    step = meta["step"]
    n = meta["size"]
    land = ~water
    above = height[land] - sea
    win = max(1, 256 // step)
    hmax = ndimage.maximum_filter(height, size=win)
    hmin = ndimage.minimum_filter(height, size=win)
    ys, xs = np.mgrid[0:n, 0:n]
    dist = np.hypot(xs - n / 2, ys - n / 2) * step
    rel = (hmax - hmin)[land & (dist <= 2000)]
    # Landmark hilltops: highest point within 192 blocks and 40+ above the lowest land within that window.
    pw = max(1, 384 // step)
    is_top = (height == ndimage.maximum_filter(height, size=pw)) & land & (dist <= 2000)
    prom = height - ndimage.minimum_filter(height, size=pw)
    tops = np.argwhere(is_top & (prom >= 40))
    # Thin out flat-topped duplicates (plateaus give many equal maxima).
    kept = []
    for t in tops:
        if all(abs(t[0] - k[0]) + abs(t[1] - k[1]) > pw // 2 for k in kept):
            kept.append(t)
    # Sightline: from eye height in town, how many points 300 blocks out are hidden by land in between.
    c = n / 2
    eye = float(np.where(water, sea, height)[int(c), int(c)]) + 2
    hidden, total = 0, 0
    for deg in range(0, 360, 3):
        a = math.radians(deg)
        r_end = 300 / step
        tx, tz = c + math.sin(a) * r_end, c - math.cos(a) * r_end
        th = float(height[int(tz), int(tx)]) + 2
        blocked = False
        for i in range(1, int(r_end)):
            f = i / r_end
            px, pz = c + math.sin(a) * i, c - math.cos(a) * i
            line = eye + (th - eye) * f
            if height[int(pz), int(px)] > line + 1:
                blocked = True
                break
        hidden += blocked
        total += 1
    return {
        "land_above_sea": round(float(np.median(above)), 1) if above.size else 0,
        "hills_40": round(float((above >= 40).mean()), 3) if above.size else 0,
        "relief_256": round(float(np.median(rel)), 1) if rel.size else 0,
        "peaks_2000": len(kept),
        "sightline_hidden_300": round(hidden / max(1, total), 2),
        "highest": int(height.max()),
        "water_share": round(float(water[dist <= 2000].mean()), 3),
    }


def strip(images, labels):
    pad, title = 10, 24
    w = sum(i.width for i in images) + pad * (len(images) - 1)
    hgt = max(i.height for i in images) + title
    out = Image.new("RGB", (w, hgt), (20, 20, 24))
    d = ImageDraw.Draw(out)
    x = 0
    for img, lab in zip(images, labels):
        out.paste(img, (x, title))
        d.text((x + 6, 4), lab, fill=(240, 240, 240), font=biomemap.font(16))
        x += img.width + pad
    return out


def render(dirs, out):
    os.makedirs(out, exist_ok=True)
    stats, reliefs, views, labels = {}, [], [], []
    for d in dirs:
        loaded = load(d)
        if loaded is None:
            continue
        label = os.path.basename(os.path.normpath(d))
        meta, grid, fam, height, water, sea = loaded
        r = relief_image(meta, fam, height, water, sea)
        r.save(os.path.join(out, f"{label}-relief.png"))
        v = view_image(meta, fam, height, water, sea)
        v.save(os.path.join(out, f"{label}-view.png"))
        stats[label] = measure(meta, fam, height, water, sea)
        reliefs.append(r.resize((512, 512), Image.LANCZOS))
        views.append(v)
        labels.append(label)
    if not stats:
        return None
    strip(reliefs, labels).save(os.path.join(out, "relief-compare.png"))
    rows = [views[i:i + 2] for i in range(0, len(views), 2)]
    sheets = [strip(r, labels[i * 2:i * 2 + 2]) for i, r in enumerate(rows)]
    sheet = Image.new("RGB", (max(s.width for s in sheets), sum(s.height for s in sheets)), (20, 20, 24))
    y = 0
    for s in sheets:
        sheet.paste(s, (0, y))
        y += s.height
    sheet.save(os.path.join(out, "view-compare.png"))
    json.dump(stats, open(os.path.join(out, "terrain.json"), "w"), indent=2)
    with open(os.path.join(out, "terrain.md"), "w") as f:
        f.write("| setting | land above sea (median) | land 40+ up | bumps in 256 blocks | hilltops within 2 km | hidden at 300 blocks | highest | water within 2 km |\n")
        f.write("|---|---|---|---|---|---|---|---|\n")
        for k, s in stats.items():
            f.write(f"| {k} | {s['land_above_sea']} | {s['hills_40']:.0%} | {s['relief_256']} | {s['peaks_2000']} | "
                    f"{s['sightline_hidden_300']:.0%} | {s['highest']} | {s['water_share']:.0%} |\n")
    return stats


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("dirs", nargs="+")
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    if render(a.dirs, a.out) is None:
        sys.exit("no near maps with heights")


if __name__ == "__main__":
    main()
