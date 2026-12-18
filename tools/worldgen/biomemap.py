#!/usr/bin/env python3
"""Draws the biome maps written by /kingdom admin biomemap (or the CI biome map job) and measures them.

    python3 tools/worldgen/biomemap.py render <dir> [<dir> ...] --out <outdir>

Each <dir> holds <name>.bin + <name>.json from BiomeMap.java (one world-gen setting). The folder name is the
setting's label. For each map it writes <label>-<name>-biomes.png (every biome its own shade of its family colour)
and <label>-<name>-families.png (kinds of land only), a side-by-side compare sheet per map name, and
stats.json + stats.md with:

  patch_blocks     typical width of one biome patch in blocks (area-weighted, land only). Bigger = less scattered.
  family_patch     the same for kinds of land (forest, desert, snowy...).
  families_2500    how many kinds of land make up the area within 2,500 blocks of town (effective number,
                   so a kind covering 1% barely counts). Bigger = more varied around town.
  biomes_2500      land biomes covering at least 0.5% of that area.
  gates_ok         boss gates whose wanted biome is within 300 blocks of their aimed-for point.

Needs numpy, pillow and scipy.
"""
import argparse
import colorsys
import hashlib
import json
import math
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFont
from scipy import ndimage

FAMILY_COLORS = {
    "ocean": (40, 70, 150), "river": (70, 130, 220), "beach": (225, 210, 150), "mushroom": (170, 90, 170),
    "badlands": (200, 100, 40), "desert": (235, 200, 110), "savanna": (180, 170, 70), "jungle": (30, 150, 40),
    "swamp": (80, 100, 60), "snowy": (235, 245, 250), "mountain": (140, 140, 140), "taiga": (50, 100, 80),
    "forest": (40, 120, 50), "plains": (130, 190, 80), "dry": (190, 160, 110), "wet": (90, 140, 120),
    "other": (200, 90, 140), "none": (0, 0, 0),
}
WATER = {"ocean", "river", "beach"}


def load(d, name):
    meta = json.load(open(os.path.join(d, name + ".json")))
    n = meta["size"]
    grid = np.fromfile(os.path.join(d, name + ".bin"), dtype="<i2").reshape(n, n)
    return meta, grid


def biome_color(b):
    base = FAMILY_COLORS.get(b["family"], (255, 0, 255))
    h, l, s = colorsys.rgb_to_hls(*[c / 255 for c in base])
    j = int(hashlib.md5(b["id"].encode()).hexdigest()[:4], 16) / 65535  # stable per biome
    l = min(0.92, max(0.12, l + (j - 0.5) * 0.35))
    h = (h + (j - 0.5) * 0.06) % 1
    return tuple(int(c * 255) for c in colorsys.hls_to_rgb(h, l, s))


def weighted_patch(labels_grid, ids, step):
    """Area-weighted mean patch area for the given ids, as a width in blocks."""
    total, weighted = 0, 0.0
    for i in ids:
        lab, n = ndimage.label(labels_grid == i)
        if n == 0:
            continue
        sizes = np.bincount(lab.ravel())[1:].astype(np.float64)
        total += sizes.sum()
        weighted += (sizes * sizes).sum()
    if total == 0:
        return 0
    return round(math.sqrt(weighted / total) * step)


def gate_point(meta, g):
    r = math.radians(g["bearing"])
    return meta["center_x"] + math.sin(r) * g["distance"], meta["center_z"] - math.cos(r) * g["distance"]


def to_px(meta, x, z):
    return (x - (meta["center_x"] - meta["radius"])) / meta["step"], (z - (meta["center_z"] - meta["radius"])) / meta["step"]


def measure(meta, grid):
    biomes = meta["biomes"]
    fam_names = sorted({b["family"] for b in biomes})
    fam_index = np.array([fam_names.index(b["family"]) for b in biomes])
    fam_grid = fam_index[grid]
    land_ids = [i for i, b in enumerate(biomes) if b["family"] not in WATER]
    land_fams = [i for i, f in enumerate(fam_names) if f not in WATER]
    step = meta["step"]
    n = meta["size"]
    ys, xs = np.mgrid[0:n, 0:n]
    dist = np.hypot((xs + 0.5) * step - meta["radius"], (ys + 0.5) * step - meta["radius"])
    inside = dist <= 2500
    counts = np.bincount(grid[inside].ravel(), minlength=len(biomes))
    land_total = sum(counts[i] for i in land_ids) or 1
    shares = {biomes[i]["id"]: counts[i] / land_total for i in land_ids if counts[i]}
    fcounts = np.bincount(fam_grid[inside].ravel(), minlength=len(fam_names))
    ftotal = sum(fcounts[i] for i in land_fams) or 1
    fshares = {fam_names[i]: fcounts[i] / ftotal for i in land_fams if fcounts[i]}
    entropy = -sum(p * math.log(p) for p in fshares.values() if p > 0)
    water_share = 1 - land_total / max(1, inside.sum())
    gates = []
    for g in meta.get("gates", []):
        if not g["biome"]:
            continue
        gx, gz = gate_point(meta, g)
        px, pz = to_px(meta, gx, gz)
        rad = 300 / step
        if not (0 <= px < n and 0 <= pz < n):
            continue
        near = (np.hypot(xs - px, ys - pz) <= rad)
        found = {biomes[i]["id"] for i in np.unique(grid[near]) if g["biome"] in biomes[i]["tags"]}
        gates.append({"id": g["id"], "wants": g["biome"], "ok": bool(found)})
    return {
        "patch_blocks": weighted_patch(grid, land_ids, step),
        "family_patch": weighted_patch(fam_grid, land_fams, step),
        "families_2500": round(math.exp(entropy), 2),
        "biomes_2500": sum(1 for v in shares.values() if v >= 0.005),
        "water_2500": round(water_share, 3),
        "family_shares_2500": {k: round(v, 3) for k, v in sorted(fshares.items(), key=lambda kv: -kv[1])},
        "top_biomes_2500": {k: round(v, 3) for k, v in sorted(shares.items(), key=lambda kv: -kv[1])[:15]},
        "gates_ok": sum(g["ok"] for g in gates), "gates": gates,
    }, fam_grid, fam_names


def font(size):
    for p in ("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", "/usr/share/fonts/dejavu/DejaVuSans.ttf"):
        if os.path.exists(p):
            return ImageFont.truetype(p, size)
    return ImageFont.load_default()


def overlay(img, meta, title, lines):
    """Town marker, distance rings, gate targets and a title strip."""
    d = ImageDraw.Draw(img)
    s = img.width / meta["size"]
    cx, cz = [v * s for v in to_px(meta, meta["center_x"], meta["center_z"])]
    for r in (1000, 2000, 3000):
        rr = r / meta["step"] * s
        if rr < img.width:
            d.ellipse([cx - rr, cz - rr, cx + rr, cz + rr], outline=(255, 255, 255), width=1)
    d.rectangle([cx - 5, cz - 5, cx + 5, cz + 5], fill=(255, 0, 0), outline=(0, 0, 0))
    f = font(13)
    for g in meta.get("gates", []):
        x, z = [v * s for v in to_px(meta, *gate_point(meta, g))]
        if 0 <= x < img.width and 0 <= z < img.height:
            d.ellipse([x - 4, z - 4, x + 4, z + 4], fill=(255, 220, 0), outline=(0, 0, 0))
            d.text((x + 6, z - 7), g["id"], fill=(255, 255, 255), font=f, stroke_width=2, stroke_fill=(0, 0, 0))
    out = Image.new("RGB", (img.width, img.height + 22 + 18 * len(lines)), (20, 20, 24))
    out.paste(img, (0, 22 + 18 * len(lines)))
    d = ImageDraw.Draw(out)
    d.text((6, 3), title, fill=(255, 255, 255), font=font(16))
    for i, line in enumerate(lines):
        d.text((6, 24 + 18 * i), line, fill=(210, 210, 210), font=f)
    return out


def legend(entries, width):
    f = font(13)
    rows = math.ceil(len(entries) / 3)
    img = Image.new("RGB", (width, 8 + rows * 18), (20, 20, 24))
    d = ImageDraw.Draw(img)
    colw = width // 3
    for k, (color, text) in enumerate(entries):
        x, y = (k // rows) * colw + 6, 4 + (k % rows) * 18
        d.rectangle([x, y + 2, x + 12, y + 14], fill=color, outline=(0, 0, 0))
        d.text((x + 18, y), text, fill=(230, 230, 230), font=f)
    return img


def stack(images):
    w = max(i.width for i in images)
    out = Image.new("RGB", (w, sum(i.height for i in images)), (20, 20, 24))
    y = 0
    for i in images:
        out.paste(i, (0, y))
        y += i.height
    return out


def render(dirs, out, size=900):
    os.makedirs(out, exist_ok=True)
    stats = {}
    sheets = {}
    dirs = [d for d in dirs if os.path.isdir(d)]  # settings left out of variants.json 'run' have no maps
    for d in dirs:
        label = os.path.basename(os.path.normpath(d))
        names = sorted(f[:-5] for f in os.listdir(d) if f.endswith(".json") and os.path.exists(os.path.join(d, f[:-5] + ".bin")))
        for name in names:
            meta, grid = load(d, name)
            st, fam_grid, fam_names = measure(meta, grid)
            stats.setdefault(label, {})[name] = st
            info = [f"biome patch ~{st['patch_blocks']} blocks wide, land-type patch ~{st['family_patch']}",
                    f"within 2,500 of town: {st['families_2500']} kinds of land, {st['biomes_2500']} biomes, gates in their biome {st['gates_ok']}/{len(st['gates'])}"]
            span = meta["radius"] * 2
            pal = np.array([biome_color(b) for b in meta["biomes"]], dtype=np.uint8)
            img = Image.fromarray(pal[grid]).resize((size, size), Image.NEAREST)
            a = overlay(img, meta, f"{label} - {name} ({span:,} x {span:,} blocks) - biomes", info)
            shares = st["top_biomes_2500"]
            ents = [(biome_color(b), f"{b['id'].split(':')[-1]} {shares.get(b['id'], 0) * 100:.0f}%")
                    for b in sorted(meta["biomes"], key=lambda b: -shares.get(b["id"], 0)) if b["id"] in shares][:15]
            a = stack([a, legend(ents, size)])
            a.save(os.path.join(out, f"{label}-{name}-biomes.png"))
            fpal = np.array([FAMILY_COLORS.get(f, (255, 0, 255)) for f in fam_names], dtype=np.uint8)
            img = Image.fromarray(fpal[fam_grid]).resize((size, size), Image.NEAREST)
            b = overlay(img, meta, f"{label} - {name} - kinds of land", info)
            fs = st["family_shares_2500"]
            b = stack([b, legend([(FAMILY_COLORS[f], f"{f} {fs[f] * 100:.0f}%") for f in fs], size)])
            b.save(os.path.join(out, f"{label}-{name}-families.png"))
            sheets.setdefault(name, []).append((a, b))
    for name, pairs in sheets.items():
        cols = [stack([a, b]) for a, b in pairs]
        sheet = Image.new("RGB", (sum(c.width for c in cols) + 10 * (len(cols) - 1), max(c.height for c in cols)), (0, 0, 0))
        x = 0
        for c in cols:
            sheet.paste(c, (x, 0))
            x += c.width + 10
        sheet.save(os.path.join(out, f"compare-{name}.png"))
    json.dump(stats, open(os.path.join(out, "stats.json"), "w"), indent=2)
    with open(os.path.join(out, "stats.md"), "w") as f:
        f.write("| setting | map | biome patch (blocks) | land-type patch | kinds of land near town | biomes near town | water near town | gates in biome |\n")
        f.write("|---|---|---|---|---|---|---|---|\n")
        for label, maps in stats.items():
            for name, st in maps.items():
                f.write(f"| {label} | {name} | {st['patch_blocks']} | {st['family_patch']} | {st['families_2500']} | "
                        f"{st['biomes_2500']} | {st['water_2500'] * 100:.0f}% | {st['gates_ok']}/{len(st['gates'])} |\n")
        holes = [(os.path.basename(os.path.normpath(d)), json.load(open(os.path.join(d, "holes.json"))))
                 for d in dirs if os.path.exists(os.path.join(d, "holes.json"))]
        if holes:
            f.write("\n| setting | holes 4+ deep per 1,000 land columns | holes 10+ deep per 1,000 | cave air deep down |\n|---|---|---|---|\n")
            for label, h in holes:
                f.write(f"| {label} | {h['holes_per_1000']} | {h['deep_holes_per_1000']} | {h['cave_air_percent']}% |\n")
                stats.setdefault(label, {})["holes"] = h
            json.dump(stats, open(os.path.join(out, "stats.json"), "w"), indent=2)
    # Terrain pictures and numbers (relief.py) when the near maps have ground heights.
    import relief
    if relief.render(dirs, out) is not None:
        with open(os.path.join(out, "stats.md"), "a") as f:
            f.write("\n### Terrain (near map)\n\n" + open(os.path.join(out, "terrain.md")).read())
    print(open(os.path.join(out, "stats.md")).read())


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    r = sub.add_parser("render")
    r.add_argument("dirs", nargs="+")
    r.add_argument("--out", required=True)
    r.add_argument("--size", type=int, default=900)
    a = ap.parse_args()
    render(a.dirs, a.out, a.size)


if __name__ == "__main__":
    main()
