"""Draws a GeckoLib model at rest (or in one pose of an animation) from the front-left, for checking by eye.

Run: python3 tools/enemies/preview_geo.py <name> [animation] [out.png]
Approximate: bone rotations follow the Bedrock convention (+x tips the top of a bone forward, toward -z).
"""
import json
import math
import os
import sys

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "..", "src", "main", "resources", "assets", "kingdom_core")


def rot(p, pivot, r):
    x, y, z = (p[0] - pivot[0], p[1] - pivot[1], p[2] - pivot[2])
    rx, ry, rz = (math.radians(a) for a in r)
    # z, then y, then x (Bedrock order); +x rotates the top toward -z
    x, y = x * math.cos(rz) - y * math.sin(rz), x * math.sin(rz) + y * math.cos(rz)
    x, z = x * math.cos(ry) + z * math.sin(ry), -x * math.sin(ry) + z * math.cos(ry)
    y, z = y * math.cos(rx) + z * math.sin(rx), -y * math.sin(rx) + z * math.cos(rx)
    return (x + pivot[0], y + pivot[1], z + pivot[2])


def main(name, anim=None, path=None):
    geo = json.load(open(os.path.join(ASSETS, "geo", "entity", name + ".geo.json")))["minecraft:geometry"][0]
    tex = Image.open(os.path.join(ASSETS, "textures", "entity", name + ".png")).convert("RGBA")
    pose = {}
    if anim:
        a = json.load(open(os.path.join(ASSETS, "animations", "entity", name + ".animation.json")))["animations"][anim]
        for bn, ch in a["bones"].items():
            pose[bn] = {k: list(v.values())[len(v) // 3] for k, v in ch.items()}
    bones = {b["name"]: b for b in geo["bones"]}

    def chain(bname):
        out = []
        while bname:
            out.append(bones[bname])
            bname = bones[bname].get("parent")
        return out  # innermost first

    def transform(p, bname):
        for b in chain(bname):
            r = list(b.get("rotation", [0, 0, 0]))
            pr = pose.get(b["name"], {})
            if "rotation" in pr:
                r = [r[i] + pr["rotation"][i] for i in range(3)]
            p = rot(p, b["pivot"], r)
            if "position" in pr:
                p = (p[0] + pr["position"][0], p[1] + pr["position"][1], p[2] + pr["position"][2])
        return p

    yaw = math.radians(35)
    pitch = math.radians(15)

    def view(p):
        x, y, z = p
        x, z = x * math.cos(yaw) - z * math.sin(yaw), x * math.sin(yaw) + z * math.cos(yaw)
        y, z = y * math.cos(pitch) - z * math.sin(pitch), y * math.sin(pitch) + z * math.cos(pitch)
        return x, y, z

    quads = []
    for b in geo["bones"]:
        for c in b["cubes"]:
            (ox, oy, oz), (w, h, d) = c["origin"], c["size"]
            u, v = c["uv"]
            inf = c.get("inflate", 0)
            x0, y0, z0, x1, y1, z1 = ox - inf, oy - inf, oz - inf, ox + w + inf, oy + h + inf, oz + d + inf
            # face: (uv rect, corner fn(s, t) with s,t in 0..1 from the texture's top-left)
            fs = {
                "north": ((u + d, v + d, w, h), lambda s, t: (x1 - s * (x1 - x0), y1 - t * (y1 - y0), z0)),
                "south": ((u + 2 * d + w, v + d, w, h), lambda s, t: (x0 + s * (x1 - x0), y1 - t * (y1 - y0), z1)),
                "east": ((u, v + d, d, h), lambda s, t: (x1, y1 - t * (y1 - y0), z1 - s * (z1 - z0))),
                "west": ((u + d + w, v + d, d, h), lambda s, t: (x0, y1 - t * (y1 - y0), z0 + s * (z1 - z0))),
                "up": ((u + d, v, w, d), lambda s, t: (x1 - s * (x1 - x0), y1, z0 + t * (z1 - z0))),
            }
            for fname, ((fu, fv, fw, fh), fn) in fs.items():
                for ty in range(int(fh)):
                    for tx in range(int(fw)):
                        col = tex.getpixel((int(fu + tx), int(fv + ty)))
                        if col[3] == 0:
                            continue
                        corners = [fn(tx / fw, ty / fh), fn((tx + 1) / fw, ty / fh),
                                   fn((tx + 1) / fw, (ty + 1) / fh), fn(tx / fw, (ty + 1) / fh)]
                        pts = [view(transform(p, b["name"])) for p in corners]
                        depth = sum(p[2] for p in pts) / 4
                        shadef = {"north": 1.0, "west": 0.8, "east": 0.8, "up": 1.1, "south": 0.7}[fname]
                        col = tuple(min(255, int(ch * shadef)) for ch in col[:3]) + (255,)
                        quads.append((depth, pts, col))
    scale = 8
    img = Image.new("RGBA", (80 * scale, 70 * scale), (60, 64, 72, 255))
    d = ImageDraw.Draw(img)
    for depth, pts, col in sorted(quads, key=lambda q: -q[0]):
        d.polygon([(img.width / 2 + p[0] * scale, img.height - 8 * scale - p[1] * scale) for p in pts], fill=col)
    img.save(path or f"/tmp/{name}-{anim or 'rest'}.png")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else None, sys.argv[3] if len(sys.argv) > 3 else None)
