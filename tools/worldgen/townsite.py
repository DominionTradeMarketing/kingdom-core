#!/usr/bin/env python3
"""Picks town sites for a fresh world from the biome map job's live 'wide' map (biomes + ground heights).

    python3 tools/worldgen/townsite.py <live map dir> --out <dir>

A site is the center of a 320 x 320 town square. It must be:
  - all dry land, in temperate forest or plains (no jungle, taiga, snow, desert, badlands),
  - fairly flat (the town builder raises its own castle hill),
  - at least 400 blocks from ocean and jungle,
and is scored on the land 400 to 2,500 blocks out (where the boss gates and enemy tiers are):
how much of it is land, how many kinds of land it has, and how many boss gates find their wanted biome.
Writes townsites.json, townsites.md and townsite-best.png (map around the best site with gate rings).
"""
import argparse
import json
import math
import os
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import biomemap  # noqa: E402

TOWN_OK = {"forest", "plains"}
HALF = 160          # half the town square
CLEAR = 400         # no ocean or jungle this close
RING = (400, 2500)  # boss gates and enemy tiers


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("dir")
    ap.add_argument("--out", required=True)
    ap.add_argument("--search", type=int, default=3000, help="search this far from the map center")
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)

    meta, grid = biomemap.load(a.dir, "wide")
    n, step = meta["size"], meta["step"]
    hs, he = meta["height_size"], meta["height_every"]
    coarse = np.fromfile(os.path.join(a.dir, "wide.height.bin"), dtype="<i2").reshape(hs, hs)
    height = np.zeros((n, n), dtype=np.int16)
    fine = np.repeat(np.repeat(coarse, he, axis=0), he, axis=1)
    height[:fine.shape[0], :fine.shape[1]] = fine
    height[fine.shape[0]:, :] = height[fine.shape[0] - 1:fine.shape[0], :]
    height[:, fine.shape[1]:] = height[:, fine.shape[1] - 1:fine.shape[1]]
    sea = meta.get("sea_level", 63)
    biomes = meta["biomes"]
    fam = np.array([b["family"] for b in biomes])[grid]
    land = (height > sea + 1) & ~np.isin(fam, ["ocean", "river"])
    town_ok = land & np.isin(fam, list(TOWN_OK))
    bad_near = np.isin(fam, ["ocean", "jungle"])
    fam_names = sorted(set(fam.ravel()))
    fam_idx = np.searchsorted(fam_names, fam)

    ys, xs = np.mgrid[0:n, 0:n]
    half = HALF // step
    clear = CLEAR // step
    r0, r1 = RING[0] / step, RING[1] / step
    lim = min(a.search // step, n // 2 - int(r1) - 1)
    c0 = n // 2
    results = []
    stride = max(1, 64 // step)
    for pz in range(c0 - lim, c0 + lim + 1, stride):
        for px in range(c0 - lim, c0 + lim + 1, stride):
            box = (slice(pz - half, pz + half + 1), slice(px - half, px + half + 1))
            if not town_ok[box].all():
                continue
            h = height[box]
            flat = float(np.percentile(h, 90) - np.percentile(h, 10))
            if flat > 16:
                continue
            win = (slice(pz - clear, pz + clear + 1), slice(px - clear, px + clear + 1))
            d = np.hypot(xs[win] - px, ys[win] - pz)
            if bad_near[win][d <= clear].any():
                continue
            # ring stats (on a coarser grid for speed)
            rw = (slice(pz - int(r1), pz + int(r1) + 1, 2), slice(px - int(r1), px + int(r1) + 1, 2))
            dd = np.hypot(xs[rw] - px, ys[rw] - pz)
            ring = (dd >= r0) & (dd <= r1)
            land_share = float(land[rw][ring].mean())
            counts = np.bincount(fam_idx[rw][ring & land[rw]].ravel(), minlength=len(fam_names)).astype(float)
            p = counts / max(1, counts.sum())
            kinds = float(math.exp(-sum(q * math.log(q) for q in p if q > 0)))
            x = meta["center_x"] - meta["radius"] + px * step + step // 2
            z = meta["center_z"] - meta["radius"] + pz * step + step // 2
            gates_ok = 0
            for g in meta.get("gates", []):
                if not g["biome"]:
                    continue
                r = math.radians(g["bearing"])
                gx = (x + math.sin(r) * g["distance"] - (meta["center_x"] - meta["radius"])) / step
                gz = (z - math.cos(r) * g["distance"] - (meta["center_z"] - meta["radius"])) / step
                gw = (slice(int(gz) - 19, int(gz) + 20), slice(int(gx) - 19, int(gx) + 20))
                ids = np.unique(grid[gw])
                if any(g["biome"] in biomes[i]["tags"] for i in ids):
                    gates_ok += 1
            town_biome = biomes[np.bincount(grid[box].ravel()).argmax()]["id"]
            score = 3 * land_share + kinds + 1.5 * gates_ok - flat / 8
            results.append({"x": x, "z": z, "score": round(score, 2), "flat": round(flat, 1),
                            "ground_y": int(np.median(h)), "town_biome": town_biome,
                            "land_400_2500": round(land_share, 2), "kinds_of_land": round(kinds, 2),
                            "gates_in_biome": gates_ok, "px": px, "pz": pz})
    if not results:
        sys.exit("No site passed the rules.")
    results.sort(key=lambda r: -r["score"])
    # keep sites at least 800 blocks apart, best first
    picked = []
    for r in results:
        if all(math.hypot(r["x"] - q["x"], r["z"] - q["z"]) >= 800 for q in picked):
            picked.append(r)
        if len(picked) == 5:
            break
    total_gates = sum(1 for g in meta.get("gates", []) if g["biome"])
    json.dump(picked, open(os.path.join(a.out, "townsites.json"), "w"), indent=2)
    with open(os.path.join(a.out, "townsites.md"), "w") as f:
        f.write(f"{len(results)} sites passed the rules. Best 5 (at least 800 blocks apart):\n\n")
        f.write("| # | x z | town biome | ground y | flatness | land 400-2500 | kinds of land | gates in biome |\n|---|---|---|---|---|---|---|---|\n")
        for i, r in enumerate(picked, 1):
            f.write(f"| {i} | {r['x']} {r['z']} | {r['town_biome'].split(':')[-1]} | {r['ground_y']} | {r['flat']} | "
                    f"{r['land_400_2500'] * 100:.0f}% | {r['kinds_of_land']} | {r['gates_in_biome']}/{total_gates} |\n")
    print(open(os.path.join(a.out, "townsites.md")).read())

    # Picture: the wide map recentered on the best site, 6,000 x 6,000 blocks.
    best = picked[0]
    span = 3000 // step
    sub = grid[best["pz"] - span:best["pz"] + span, best["px"] - span:best["px"] + span]
    m2 = dict(meta, center_x=best["x"], center_z=best["z"], radius=span * step, size=sub.shape[0])
    pal = np.array([biomemap.biome_color(b) for b in biomes], dtype=np.uint8)
    img = Image.fromarray(pal[sub]).resize((900, 900), Image.NEAREST)
    title = f"Town site {best['x']} {best['z']} ({best['town_biome'].split(':')[-1]}, ground y {best['ground_y']})"
    info = [f"land 400-2,500 blocks out: {best['land_400_2500'] * 100:.0f}%, kinds of land {best['kinds_of_land']}, "
            f"gates in their biome {best['gates_in_biome']}/{total_gates}", "rings: 1,000 / 2,000 / 3,000 blocks; yellow = boss gate aim points"]
    biomemap.overlay(img, m2, title, info).save(os.path.join(a.out, "townsite-best.png"))


if __name__ == "__main__":
    main()
