#!/usr/bin/env python3
"""Boss trophy blocks for our own gate bosses (Act 2), to match the Twilight Forest boss trophies: the boss's head as
a block you can place, and as the 3D icon on the Bosses path screen.

Takes the head cubes straight from the boss's GeckoLib model and its entity texture, so the trophy always looks like
the boss: packs the head's faces into textures/block/<boss>_trophy.png and writes models/block/<boss>_trophy.json.
Run from the repo root: python3 tools/enemies/boss_trophy.py
"""
import json
from pathlib import Path
from PIL import Image

ASSETS = Path("src/main/resources/assets/kingdom_core")
SIZE = 64  # trophy texture, square

# boss id -> (bone with the head, y of the neck in the model, z of the head's middle)
BOSSES = {"drowned_bishop": ("head", 30.0, -3.0)}


def faces(cube):
    """Bedrock box UV: name -> (x, y, w, h) in the entity texture."""
    (w, h, d), (u, v) = cube["size"], cube["uv"]
    if d == 0:  # a flat sheet (hair, cloth): front then back
        return {"north": (u, v, w, h), "south": (u + w, v, w, h)}
    return {"up": (u + d, v, w, d), "down": (u + d + w, v, w, d),
            "east": (u, v + d, d, h), "north": (u + d, v + d, w, h),
            "west": (u + d + w, v + d, d, h), "south": (u + 2 * d + w, v + d, w, h)}


def build(boss, bone, neck, mid):
    geo = json.loads((ASSETS / f"geo/entity/{boss}.geo.json").read_text())["minecraft:geometry"][0]
    cubes = next(b for b in geo["bones"] if b["name"] == bone)["cubes"]
    src = Image.open(ASSETS / f"textures/entity/{boss}.png").convert("RGBA")
    out = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    x = y = shelf = 0
    lift = max(c.get("inflate", 0) for c in cubes)
    elements = []
    for c in cubes:
        inf = c.get("inflate", 0)
        ox, oy, oz = c["origin"]
        w, h, d = c["size"]
        thin = 0.02 if d == 0 else 0
        el = {"from": [round(8 + ox - inf, 3), round(oy - neck + lift - inf, 3), round(8 + oz - mid - inf, 3)],
              "to": [round(8 + ox + w + inf, 3), round(oy - neck + lift + h + inf, 3), round(8 + oz - mid + d + inf + thin, 3)],
              "faces": {}}
        for name, (fx, fy, fw, fh) in faces(c).items():
            if x + fw > SIZE:
                x, y, shelf = 0, y + shelf, 0
            if y + fh > SIZE:
                raise SystemExit(f"{boss}: head faces don't fit a {SIZE}px texture")
            out.paste(src.crop((fx, fy, fx + fw, fy + fh)), (x, y))
            k = 16 / SIZE
            el["faces"][name] = {"uv": [x * k, y * k, (x + fw) * k, (y + fh) * k], "texture": "#all"}
            x, shelf = x + fw, max(shelf, fh)
        elements.append(el)
    out.save(ASSETS / f"textures/block/{boss}_trophy.png")
    top = max(e["to"][1] for e in elements)
    # the icon: turned like a block in a slot, sized so the whole head (hat and all) fits
    # (a full block is about 25 px tall on screen at this tilt; a head is narrower, so its height counts for most)
    s = round(min(0.625, 0.625 * 25 / (top * 0.866 + 6)), 3)
    down = round(-(top / 2 - 8) * s, 2)
    model = {
        "_comment": "Made by tools/enemies/boss_trophy.py from the boss's own model and texture.",
        "parent": "minecraft:block/block", "render_type": "minecraft:cutout",
        "textures": {"all": f"kingdom_core:block/{boss}_trophy", "particle": f"kingdom_core:block/{boss}_trophy"},
        "elements": elements,
        "display": {
            "gui": {"rotation": [30, 225, 0], "translation": [0, down, 0], "scale": [s, s, s]},
            "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.3, 0.3, 0.3]},
            "fixed": {"rotation": [0, 180, 0], "translation": [0, down, 0], "scale": [s, s, s]},
            "head": {"rotation": [0, 180, 0], "translation": [0, 8, 0], "scale": [1, 1, 1]},
            "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.375, 0.375, 0.375]},
            "firstperson_righthand": {"rotation": [0, 225, 0], "translation": [0, 0, 0], "scale": [0.4, 0.4, 0.4]},
            "firstperson_lefthand": {"rotation": [0, 225, 0], "translation": [0, 0, 0], "scale": [0.4, 0.4, 0.4]}}}
    (ASSETS / f"models/block/{boss}_trophy.json").write_text(json.dumps(model, indent=1) + "\n")
    (ASSETS / f"models/item/{boss}_trophy.json").write_text(json.dumps({"parent": f"kingdom_core:block/{boss}_trophy"}, indent=2) + "\n")
    turns = {"north": 0, "east": 90, "south": 180, "west": 270}
    state = {"variants": {f"facing={f}": ({"model": f"kingdom_core:block/{boss}_trophy", "y": t} if t else {"model": f"kingdom_core:block/{boss}_trophy"})
                          for f, t in turns.items()}}
    (ASSETS / f"blockstates/{boss}_trophy.json").write_text(json.dumps(state, indent=2) + "\n")
    print(f"{boss}: {len(elements)} cubes, {top} px tall, icon scale {s}")


for boss, (bone, neck, mid) in BOSSES.items():
    build(boss, bone, neck, mid)
