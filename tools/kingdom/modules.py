"""Clan kingdom module generator.

  python3 tools/kingdom/modules.py

Writes one file per module to src/main/resources/data/kingdom_core/kingdom_modules/<id>.json.

Shape once, theme by palette: every module is written with block ROLES (WALL, BEAM, ROOF, ...).
Each theme (data/kingdom_core/kingdom_themes/*.json) maps roles to real blocks, so one shape
serves all five themes. Roofs are written once per roof style (gable, spire, curve, flat, dome)
and each theme picks its style, so Dread gets spires and Arcane gets domes on the same building.

Levels I to III are layers: each level is the full building at that level, built on the same
footprint, so an upgrade only rewrites blocks the template placed (player blocks are kept).

Local coordinates: x along the width, z along the depth, y up. y = 0 is the ground layer.
The front (door) side is the +z (south) edge. The mod rotates modules when they are placed.
"""

import json
import math
import os
import random
import string

OUT = os.path.join(os.path.dirname(__file__), "..", "..", "src", "main", "resources", "data", "kingdom_core", "kingdom_modules")
ROOF_STYLES = ["gable", "spire", "curve", "flat", "dome"]
CELL = 16

# Characters used for palette entries in the layer strings. "." = leave the world block alone.
ALPHABET = [c for c in string.ascii_letters + string.digits + "!#$%&()*+,-/:;<=>?@[]^_`{}~" if c not in ".|"]


class Grid:
    """A 3D grid of role tokens. None = leave alone, "AIR" = clear to air."""

    def __init__(self, w, h, d):
        self.w, self.h, self.d = w, h, d
        self.cells = {}
        self.npcs = {}
        self.marks = {}

    def inb(self, x, y, z):
        return 0 <= x < self.w and 0 <= y < self.h and 0 <= z < self.d

    def put(self, x, y, z, token):
        if self.inb(x, y, z):
            self.cells[(x, y, z)] = token

    def get(self, x, y, z):
        return self.cells.get((x, y, z))

    def fill(self, x0, y0, z0, x1, y1, z1, token):
        for x in range(min(x0, x1), max(x0, x1) + 1):
            for y in range(min(y0, y1), max(y0, y1) + 1):
                for z in range(min(z0, z1), max(z0, z1) + 1):
                    self.put(x, y, z, token)

    def box(self, x0, y0, z0, x1, y1, z1, wall, floor=None, air=True):
        """Hollow box: walls on the sides, optional floor, air inside."""
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                for y in range(y0, y1 + 1):
                    edge = x in (x0, x1) or z in (z0, z1)
                    if edge:
                        self.put(x, y, z, wall)
                    elif y == y0 and floor:
                        self.put(x, y, z, floor)
                    elif air:
                        self.put(x, y, z, "AIR")

    def copy(self):
        g = Grid(self.w, self.h, self.d)
        g.cells = dict(self.cells)
        g.npcs = dict(self.npcs)
        g.marks = dict(self.marks)
        return g

    def top(self):
        ys = [y for (x, y, z), t in self.cells.items() if t not in (None, "AIR")]
        return max(ys) if ys else 0

    def encode(self):
        """Palette plus one string per y layer, z rows of x chars."""
        palette = []
        index = {}
        layers = []
        height = self.top() + 1
        for y in range(height):
            rows = []
            for z in range(self.d):
                row = []
                for x in range(self.w):
                    t = self.cells.get((x, y, z))
                    if t is None:
                        row.append(".")
                        continue
                    if t not in index:
                        if len(palette) >= len(ALPHABET):
                            raise ValueError("palette too big")
                        index[t] = ALPHABET[len(palette)]
                        palette.append(t)
                    row.append(index[t])
                rows.append("".join(row))
            layers.append("|".join(rows))
        return {"height": height, "palette": palette, "layers": layers}


# ------------------------------------------------------------------ building blocks

def stairs(role, facing, half="bottom"):
    return f"{role}[facing={facing},half={half}]"


def slab(role, kind="bottom"):
    return f"{role}[type={kind}]"


def door(g, x, y, z, facing="south"):
    g.put(x, y, z, f"DOOR[facing={facing},half=lower,hinge=left]")
    g.put(x, y + 1, z, f"DOOR[facing={facing},half=upper,hinge=left]")
    g.marks.setdefault("door", [x, y, z])


def ground(g, x0, z0, x1, z1, role="PATH"):
    """Ground layer (y = 0) under a footprint."""
    g.fill(x0, 0, z0, x1, 0, z1, role)


def clear_above(g, x0, z0, x1, z1, y0, y1):
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            for y in range(y0, y1 + 1):
                if g.get(x, y, z) is None:
                    g.put(x, y, z, "AIR")


def walls(g, x0, z0, x1, z1, y0, h, wall="WALL", beam="BEAM", windows=True, door_at=None):
    """A storey: beams on corners, walls, windows every 3 blocks at y0 + 1."""
    for y in range(y0, y0 + h):
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                edge_x = x in (x0, x1)
                edge_z = z in (z0, z1)
                if edge_x and edge_z:
                    g.put(x, y, z, beam)
                elif edge_x or edge_z:
                    g.put(x, y, z, wall)
                else:
                    g.put(x, y, z, "AIR")
    if windows and h >= 3:
        wy = y0 + 1
        for x in range(x0 + 2, x1 - 1, 3):
            g.put(x, wy, z0, "WINDOW")
            g.put(x, wy, z1, "WINDOW")
            if h >= 4:
                g.put(x, wy + 1, z0, "WINDOW")
                g.put(x, wy + 1, z1, "WINDOW")
        for z in range(z0 + 2, z1 - 1, 3):
            g.put(x0, wy, z, "WINDOW")
            g.put(x1, wy, z, "WINDOW")
            if h >= 4:
                g.put(x0, wy + 1, z, "WINDOW")
                g.put(x1, wy + 1, z, "WINDOW")
    if door_at is not None:
        dx = door_at
        door(g, dx, y0, z1)
        if h >= 4:
            g.put(dx, y0 + 2, z1, "WALL2")


def floor(g, x0, z0, x1, z1, y, role="FLOOR"):
    g.fill(x0, y, z0, x1, y, z1, role)


def band(g, x0, z0, x1, z1, y, role="TRIM"):
    for x in range(x0, x1 + 1):
        for z in (z0, z1):
            g.put(x, y, z, role)
    for z in range(z0, z1 + 1):
        for x in (x0, x1):
            g.put(x, y, z, role)


def lights_inside(g, x0, z0, x1, z1, y):
    for (x, z) in ((x0 + 1, z0 + 1), (x1 - 1, z0 + 1), (x0 + 1, z1 - 1), (x1 - 1, z1 - 1)):
        g.put(x, y, z, "LIGHT_WALL")


# ------------------------------------------------------------------ roofs

def roof(g, style, x0, z0, x1, z1, y):
    """Roof over walls x0..x1, z0..z1 with the eaves at y. Returns the top y."""
    if style == "gable":
        return roof_gable(g, x0, z0, x1, z1, y)
    if style == "curve":
        return roof_gable(g, x0, z0, x1, z1, y, curve=True)
    if style == "spire":
        return roof_spire(g, x0, z0, x1, z1, y)
    if style == "dome":
        return roof_dome(g, x0, z0, x1, z1, y)
    return roof_flat(g, x0, z0, x1, z1, y)


def roof_gable(g, x0, z0, x1, z1, y, curve=False):
    """Ridge along the longer side. Curve: steep at the eaves, flatter at the top (elven bell roof)."""
    along_x = (x1 - x0) >= (z1 - z0)
    a0, a1 = (z0 - 1, z1 + 1) if along_x else (x0 - 1, x1 + 1)
    b0, b1 = (x0 - 1, x1 + 1) if along_x else (z0 - 1, z1 + 1)
    k = 0
    yy = y
    while a0 + k <= a1 - k:
        lo, hi = a0 + k, a1 - k
        for b in range(b0, b1 + 1):
            if lo == hi:
                pos = (b, yy, lo) if along_x else (lo, yy, b)
                g.put(*pos, "ROOF")
                top = (b, yy + 1, lo) if along_x else (lo, yy + 1, b)
                g.put(*top, slab("ROOF_SLAB"))
                continue
            if along_x:
                g.put(b, yy, lo, stairs("ROOF_STAIRS", "south"))
                g.put(b, yy, hi, stairs("ROOF_STAIRS", "north"))
            else:
                g.put(lo, yy, b, stairs("ROOF_STAIRS", "east"))
                g.put(hi, yy, b, stairs("ROOF_STAIRS", "west"))
            if curve and k < 2:
                # steep bottom: a second stair step on the same column
                if along_x:
                    g.put(b, yy + 1, lo, stairs("ROOF_STAIRS", "south"))
                    g.put(b, yy + 1, hi, stairs("ROOF_STAIRS", "north"))
                    g.put(b, yy, lo, "ROOF")
                    g.put(b, yy, hi, "ROOF")
                else:
                    g.put(lo, yy + 1, b, stairs("ROOF_STAIRS", "east"))
                    g.put(hi, yy + 1, b, stairs("ROOF_STAIRS", "west"))
                    g.put(lo, yy, b, "ROOF")
                    g.put(hi, yy, b, "ROOF")
        # gable ends filled with the second wall material
        for a in range(max(lo + 1, a0 + 1), min(hi - 1, a1 - 1) + 1):
            for b in (b0 + 1, b1 - 1):
                pos = (b, yy, a) if along_x else (a, yy, b)
                if g.get(*pos) in (None, "AIR"):
                    g.put(*pos, "WALL2")
            if curve and k < 2:
                for b in (b0 + 1, b1 - 1):
                    pos = (b, yy + 1, a) if along_x else (a, yy + 1, b)
                    if g.get(*pos) in (None, "AIR"):
                        g.put(*pos, "WALL2")
        if lo == hi:
            yy += 2
            break
        yy += 2 if (curve and k < 2) else 1
        k += 1
    return yy


def roof_spire(g, x0, z0, x1, z1, y):
    """Steep pyramid: two layers per step, with a tall tip (Dread)."""
    xa, za, xb, zb = x0 - 1, z0 - 1, x1 + 1, z1 + 1
    yy = y
    while xa <= xb and za <= zb:
        for rep in range(2):
            for x in range(xa, xb + 1):
                for z in range(za, zb + 1):
                    if x in (xa, xb) or z in (za, zb):
                        if rep == 0:
                            g.put(x, yy, z, "ROOF")
                        else:
                            g.put(x, yy, z, "ROOF")
            yy += 1
        xa, za, xb, zb = xa + 1, za + 1, xb - 1, zb - 1
    cx, cz = (x0 + x1) // 2, (z0 + z1) // 2
    for i in range(3):
        g.put(cx, yy + i, cz, "SPIKE")
    g.put(cx, yy + 3, cz, "MAGIC")
    # corner spikes
    for (x, z) in ((x0 - 1, z0 - 1), (x1 + 1, z0 - 1), (x0 - 1, z1 + 1), (x1 + 1, z1 + 1)):
        g.put(x, y, z, "ROOF")
        g.put(x, y + 1, z, "SPIKE")
        g.put(x, y + 2, z, "SPIKE")
    return yy + 4


def roof_dome(g, x0, z0, x1, z1, y):
    """Round dome with a floating crystal tip (Arcane)."""
    cx, cz = (x0 + x1) / 2.0, (z0 + z1) / 2.0
    r = max(x1 - x0, z1 - z0) / 2.0 + 0.6
    top = y
    for dy in range(int(r) + 2):
        rr = math.sqrt(max(0.0, r * r - (dy * 1.15) ** 2))
        if rr < 0.5:
            break
        for x in range(int(cx - r) - 1, int(cx + r) + 2):
            for z in range(int(cz - r) - 1, int(cz + r) + 2):
                dist = math.hypot(x - cx, z - cz)
                if dist <= rr:
                    inner = dist <= rr - 1.2
                    g.put(x, y + dy, z, "AIR" if inner and dy > 0 else ("ROOF" if dy % 3 else "ROOF2"))
        top = y + dy
    ix, iz = int(round(cx)), int(round(cz))
    g.put(ix, top + 1, iz, "ROOF")
    g.put(ix, top + 3, iz, "MAGIC")
    g.put(ix, top + 4, iz, "CRYSTAL")
    return top + 5


def roof_flat(g, x0, z0, x1, z1, y):
    """Flat roof with a rim and chimneys (Dwarven)."""
    g.fill(x0, y, z0, x1, y, z1, "ROOF")
    for x in range(x0 - 1, x1 + 2):
        for z in (z0 - 1, z1 + 1):
            g.put(x, y, z, "TRIM")
            if (x - x0) % 2 == 0:
                g.put(x, y + 1, z, slab("TRIM_SLAB"))
    for z in range(z0 - 1, z1 + 2):
        for x in (x0 - 1, x1 + 1):
            g.put(x, y, z, "TRIM")
            if (z - z0) % 2 == 0:
                g.put(x, y + 1, z, slab("TRIM_SLAB"))
    # chimneys with smoke
    for (x, z) in ((x0 + 1, z0 + 1), (x1 - 1, z1 - 1)):
        for i in range(1, 4):
            g.put(x, y + i, z, "CHIMNEY")
        g.put(x, y + 4, z, "SMOKE")
    g.put((x0 + x1) // 2, y + 1, (z0 + z1) // 2, "MAGIC")
    return y + 5


# ------------------------------------------------------------------ module templates

def tower(g, cx, cz, r, y0, h, style, door_side=None, beam="BEAM"):
    """Square tower centered on cx cz, half-width r."""
    x0, z0, x1, z1 = cx - r, cz - r, cx + r, cz + r
    walls(g, x0, z0, x1, z1, y0, h, beam=beam, windows=True)
    floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, y0, "FLOOR")
    for y in range(y0 + 1, y0 + h):
        g.put(x0 + 1, y, z0 + 1, "LADDER[facing=south]")
    for yy in range(y0 + 4, y0 + h, 4):
        floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, yy, "FLOOR")
        g.put(x0 + 1, yy, z0 + 1, "LADDER[facing=south]")
    if door_side == "south":
        door(g, cx, y0 + 1, z1)
    band(g, x0, z0, x1, z1, y0 + h, "TRIM")
    return roof(g, style, x0, z0, x1, z1, y0 + h + 1)


def building(name, size_cells=(1, 1), interior=None, storeys=(1, 2, 3), body=(12, 10), tower_at_level=2,
             base_h=5, extra=None):
    """A generic themed building in a cell footprint. Returns {style: [grid L1, L2, L3]}."""
    W, D = size_cells[0] * CELL, size_cells[1] * CELL
    bw, bd = body
    x0 = (W - bw) // 2
    z0 = (D - bd) // 2 - 1
    x1, z1 = x0 + bw - 1, z0 + bd - 1
    out = {}
    for style in ROOF_STYLES:
        levels = []
        for lvl in (1, 2, 3):
            g = Grid(W, 64, D)
            ground(g, 0, 0, W - 1, D - 1, "GRASS")
            # path ring and a walk to the front edge
            for x in range(x0 - 1, x1 + 2):
                for z in range(z0 - 1, z1 + 2):
                    g.put(x, 0, z, "PATH")
            dx = (x0 + x1) // 2
            for z in range(z1 + 1, D):
                g.put(dx, 0, z, "PATH")
                g.put(dx + 1, 0, z, "PATH")
            clear_above(g, 0, 0, W - 1, D - 1, 1, 6)
            floor(g, x0, z0, x1, z1, 0, "FOUNDATION")
            floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
            n = storeys[lvl - 1]
            y = 1
            for s in range(n):
                h = base_h if s == 0 else 4
                walls(g, x0, z0, x1, z1, y, h, wall="WALL" if s == 0 else "WALL2",
                      door_at=dx if s == 0 else None)
                if s > 0:
                    floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, y - 1, "FLOOR")
                    g.put(x1 - 1, y - 1, z0 + 1, "AIR")
                    for yy in range(y - 4, y):
                        g.put(x1 - 1, yy, z0 + 1, "LADDER[facing=south]")
                lights_inside(g, x0, z0, x1, z1, y + h - 2)
                y += h
                band(g, x0, z0, x1, z1, y - 1 if s < n - 1 else y - 1, "TRIM" if s < n - 1 else "BEAM")
            # door lantern
            g.put(dx - 1, 3, z1 + 1, "LIGHT_WALL")
            top = roof(g, style, x0, z0, x1, z1, y)
            if lvl >= tower_at_level:
                tower(g, max(2, x0 - 1), max(2, z0 - 1), 2, 1, y + 3, style)
            if lvl >= 3:
                tower(g, min(W - 3, x1 + 1), max(2, z0 - 1), 2, 1, y + 5, style)
                # banners on the front
                g.put(x0 + 1, y - 2, z1 + 1, "BANNER_WALL[facing=south]")
                g.put(x1 - 1, y - 2, z1 + 1, "BANNER_WALL[facing=south]")
                # magic touch: floating lights over the corners
                for (mx, mz) in ((0, 0), (W - 1, 0), (0, D - 1), (W - 1, D - 1)):
                    g.put(mx, 1, mz, "FENCE")
                    g.put(mx, 2, mz, "MAGIC")
            if lvl >= 2:
                for (lx, lz) in ((x0 - 1, z1 + 2), (x1 + 1, z1 + 2)):
                    if g.inb(lx, 1, lz):
                        g.put(lx, 1, lz, "FENCE")
                        g.put(lx, 2, lz, "LIGHT")
            if interior:
                interior(g, x0, z0, x1, z1, lvl)
            if extra:
                extra(g, x0, z0, x1, z1, lvl, W, D)
            g.npcs.setdefault("worker", [dx, 1, z0 + 2])
            levels.append(g)
        out[style] = levels
    return out


# ---- interiors (literal minecraft blocks: they are the same in every theme)

def int_barracks(g, x0, z0, x1, z1, lvl):
    beds = 2 + lvl * 2
    for i in range(beds):
        x = x0 + 1 + (i % 5) * 2
        if x >= x1:
            continue
        zz = z0 + 1 if i < 5 else z1 - 2
        g.put(x, 1, zz, "minecraft:red_bed[facing=north,part=head]")
        g.put(x, 1, zz + 1, "minecraft:red_bed[facing=north,part=foot]")
    g.put(x1 - 1, 1, z1 - 1, "minecraft:barrel[facing=up]")
    g.marks["respawn"] = [(x0 + x1) // 2, 1, (z0 + z1) // 2]


def int_storehouse(g, x0, z0, x1, z1, lvl):
    rows = 1 + lvl
    for r in range(rows):
        for x in range(x0 + 1, x1):
            g.put(x, 1 + r, z0 + 1, "minecraft:barrel[facing=south]")
        for z in range(z0 + 2, z1 - 1):
            g.put(x0 + 1, 1 + (r % 2), z, "minecraft:chest[facing=east]")
    g.marks["storage"] = [x0 + 2, 1, z0 + 2]


def int_forge(g, x0, z0, x1, z1, lvl):
    g.put(x0 + 1, 1, z0 + 1, "minecraft:anvil[facing=east]")
    g.put(x0 + 2, 1, z0 + 1, "minecraft:smithing_table")
    g.put(x0 + 3, 1, z0 + 1, "minecraft:blast_furnace[facing=south]")
    g.put(x0 + 4, 1, z0 + 1, "minecraft:grindstone[face=floor,facing=north]")
    g.put(x1 - 1, 1, z0 + 1, "minecraft:lava_cauldron")
    if lvl >= 2:
        g.put(x1 - 2, 1, z0 + 1, "minecraft:blast_furnace[facing=south]")
        g.put(x0 + 1, 1, z1 - 1, "minecraft:smoker[facing=north]")
    if lvl >= 3:
        g.put(x1 - 3, 1, z0 + 1, "minecraft:anvil[facing=east]")
    g.marks["station"] = [x0 + 1, 1, z0 + 1]


def int_apothecary(g, x0, z0, x1, z1, lvl):
    for i in range(lvl):
        g.put(x0 + 1 + i * 2, 1, z0 + 1, "minecraft:brewing_stand")
    g.put(x1 - 1, 1, z0 + 1, "minecraft:water_cauldron[level=3]")
    g.put(x1 - 1, 1, z1 - 1, "minecraft:flower_pot")
    g.marks["station"] = [x0 + 1, 1, z0 + 1]


def int_library(g, x0, z0, x1, z1, lvl):
    for x in range(x0 + 1, x1):
        for y in range(1, 4):
            g.put(x, y, z0 + 1, "minecraft:bookshelf")
    g.put((x0 + x1) // 2, 1, (z0 + z1) // 2, "minecraft:lectern[facing=south]")
    g.marks["station"] = [(x0 + x1) // 2, 1, (z0 + z1) // 2]


def int_chapel(g, x0, z0, x1, z1, lvl):
    cx = (x0 + x1) // 2
    g.put(cx, 1, z0 + 1, "MAGIC")
    g.put(cx, 2, z0 + 1, "CRYSTAL")
    for z in range(z0 + 3, z1 - 1, 2):
        g.put(x0 + 2, 1, z, stairs("TRIM_STAIRS", "north"))
        g.put(x1 - 2, 1, z, stairs("TRIM_STAIRS", "north"))
    g.marks["station"] = [cx, 1, z0 + 2]


def int_enchanter(g, x0, z0, x1, z1, lvl):
    cx, cz = (x0 + x1) // 2, (z0 + z1) // 2
    g.put(cx, 1, cz, "minecraft:enchanting_table")
    for dx in range(-2, 3):
        for dz in range(-2, 3):
            if max(abs(dx), abs(dz)) == 2 and not (dz == 2 and dx == 0):
                g.put(cx + dx, 1, cz + dz, "minecraft:bookshelf")
                if lvl >= 2:
                    g.put(cx + dx, 2, cz + dz, "minecraft:bookshelf")
    g.put(cx, 4, cz, "MAGIC")
    g.marks["station"] = [cx, 1, cz]


def int_treasury(g, x0, z0, x1, z1, lvl):
    for x in range(x0 + 1, x1):
        g.put(x, 1, z0 + 1, "ACCENT2" if x % 3 == 0 else "minecraft:barrel[facing=up]")
    g.put((x0 + x1) // 2, 1, (z0 + z1) // 2, "minecraft:chest[facing=south]")
    g.marks["station"] = [(x0 + x1) // 2, 1, (z0 + z1) // 2]


def int_trading(g, x0, z0, x1, z1, lvl):
    for x in range(x0 + 2, x1 - 1, 3):
        g.put(x, 1, z0 + 3, "minecraft:barrel[facing=up]")
        g.put(x + 1, 1, z0 + 3, slab("TRIM_SLAB", "top"))
    g.put(x0 + 1, 1, z0 + 1, "minecraft:chest[facing=south]")
    g.marks["station"] = [x0 + 2, 1, z0 + 2]


def int_hall(g, x0, z0, x1, z1, lvl):
    cx = (x0 + x1) // 2
    for z in range(z0 + 3, z1 - 2):
        g.put(cx, 1, z, "CARPET")
        g.put(cx - 2, 1, z, slab("TRIM_SLAB", "top"))
        g.put(cx + 2, 1, z, slab("TRIM_SLAB", "top"))
    g.put(cx, 1, z0 + 1, "ACCENT")
    g.put(cx, 2, z0 + 1, stairs("TRIM_STAIRS", "south"))
    g.marks["station"] = [cx, 1, z0 + 2]


def int_keep(g, x0, z0, x1, z1, lvl):
    cx, cz = (x0 + x1) // 2, (z0 + z1) // 2
    g.put(cx, 1, cz, "HEART")
    for (dx, dz) in ((-1, 0), (1, 0), (0, -1), (0, 1)):
        g.put(cx + dx, 1, cz + dz, "CARPET")
    g.put(cx, 4, cz, "MAGIC")
    g.marks["heart"] = [cx, 1, cz]
    g.npcs["steward"] = [cx + 2, 1, cz + 2]


def battlement(g, x0, z0, x1, z1, y, role="WALL"):
    """A walk on top of walls x0..x1, z0..z1 at y, with crenels one up on every other block."""
    band(g, x0, z0, x1, z1, y, "TRIM")
    for x in range(x0, x1 + 1):
        for z in (z0, z1):
            if (x - x0) % 2 == 0:
                g.put(x, y + 1, z, role)
    for z in range(z0, z1 + 1):
        for x in (x0, x1):
            if (z - z0) % 2 == 0:
                g.put(x, y + 1, z, role)


def keep_shape():
    """The Keep, after the person's Gemini concept (kingdoms/concept/06-keep-levels.png):
    I Frontier Outpost (palisade, timber hall, wooden watchtower), II Fortified Keep (stone curtain wall,
    four corner towers, square keep), III Grand Citadel (taller walls, roofed corner towers, tall keep)."""
    def make(style, lvl):
        g = Grid(16, 64, 16)
        ground(g, 0, 0, 15, 15, "GRASS")
        for x in range(2, 14):
            for z in range(2, 14):
                g.put(x, 0, z, "PATH")
        for z in range(9, 16):
            g.put(7, 0, z, "PATH")
            g.put(6, 0, z, "PATH")
            g.put(8, 0, z, "PATH")
        clear_above(g, 0, 0, 15, 15, 1, 8)
        hx, hz = 7, 6
        if lvl == 1:
            # palisade ring with a gate to the south
            for x in range(1, 15):
                for z in range(1, 15):
                    if x in (1, 14) or z in (1, 14):
                        if z == 14 and 6 <= x <= 8:
                            continue
                        for y in range(1, 4):
                            g.put(x, y, z, "PALISADE")
                        if (x + z) % 2 == 0:
                            g.put(x, 4, z, "SPIKE")
            # timber hall
            x0, z0, x1, z1 = 4, 3, 10, 8
            floor(g, x0, z0, x1, z1, 0, "FOUNDATION")
            floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
            walls(g, x0, z0, x1, z1, 1, 4, wall="WALL2", beam="BEAM", door_at=7)
            band(g, x0, z0, x1, z1, 5, "BEAM")
            roof(g, style, x0, z0, x1, z1, 6)
            lights_inside(g, x0, z0, x1, z1, 3)
            # wooden watchtower in the south-east corner
            for (x, z) in ((11, 11), (13, 11), (11, 13), (13, 13)):
                for y in range(1, 7):
                    g.put(x, y, z, "PALISADE")
            for y in range(1, 7):
                g.put(12, y, 11, "PALISADE")
                g.put(12, y, 10, "LADDER[facing=north]")
            floor(g, 11, 11, 13, 13, 7, "FLOOR")
            for x in range(11, 14):
                for z in range(11, 14):
                    if (x in (11, 13) or z in (11, 13)) and not (x == 12 and z == 11):
                        g.put(x, 8, z, "FENCE")
            g.put(13, 9, 13, "FENCE")
            g.put(13, 10, 13, "ACCENT")
            g.put(12, 8, 12, "LIGHT")
            g.put(4, 1, 11, "minecraft:campfire[lit=true,signal_fire=false]")
            g.put(10, 1, 11, "minecraft:barrel[facing=up]")
            g.put(9, 1, 11, "minecraft:barrel[facing=up]")
        else:
            wall_h = 4 if lvl == 2 else 6
            # stone curtain wall with crenels and a portcullis gate
            for x in range(1, 15):
                for z in range(1, 15):
                    if x in (1, 14) or z in (1, 14):
                        for y in range(1, wall_h + 1):
                            g.put(x, y, z, "WALL" if y < wall_h else "TRIM")
            battlement(g, 1, 1, 14, 14, wall_h, "WALL")
            for x in range(6, 9):
                for y in range(1, 4):
                    g.put(x, y, 14, "AIR")
                g.put(x, 3, 14, "BARS")
            g.put(5, 3, 15, "LIGHT_WALL")
            g.put(9, 3, 15, "LIGHT_WALL")
            # corner towers: crenellated at II, roofed at III
            tower_h = wall_h + 3 if lvl == 2 else wall_h + 5
            for (cx, cz) in ((2, 2), (13, 2), (2, 13), (13, 13)):
                if lvl == 2:
                    walls(g, cx - 1, cz - 1, cx + 1, cz + 1, 1, tower_h, beam="TRIM", windows=False)
                    battlement(g, cx - 1, cz - 1, cx + 1, cz + 1, tower_h + 1, "WALL")
                    g.put(cx, tower_h + 1, cz, "FLOOR")
                else:
                    tower(g, cx, cz, 1, 1, tower_h, style, beam="TRIM")
                    g.put(cx, tower_h - 1, cz + 2 if cz < 8 else cz - 2, "BANNER_WALL[facing=south]" if cz < 8 else "BANNER_WALL[facing=north]")
            # the keep itself
            x0, z0, x1, z1 = 5, 4, 9, 8
            floor(g, x0 - 1, z0 - 1, x1 + 1, z1 + 1, 0, "FOUNDATION")
            floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
            storeys = 2 if lvl == 2 else 4
            y = 1
            for st in range(storeys):
                h = 5 if st == 0 else 4
                walls(g, x0, z0, x1, z1, y, h, wall="WALL" if st % 2 == 0 else "WALL2", door_at=7 if st == 0 else None)
                if st > 0:
                    floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, y - 1, "FLOOR")
                    g.put(x1 - 1, y - 1, z0 + 1, "AIR")
                    for yy in range(y - 4, y):
                        g.put(x1 - 1, yy, z0 + 1, "LADDER[facing=south]")
                lights_inside(g, x0, z0, x1, z1, y + h - 2)
                y += h
            if lvl == 2:
                floor(g, x0, z0, x1, z1, y, "TRIM")
                battlement(g, x0, z0, x1, z1, y, "WALL")
                g.put(7, y + 1, 6, "FENCE")
                g.put(7, y + 2, 6, "ACCENT")
            else:
                band(g, x0, z0, x1, z1, y, "TRIM")
                roof(g, style, x0, z0, x1, z1, y + 1)
                g.put(x0 + 1, y - 2, z1 + 1, "BANNER_WALL[facing=south]")
                g.put(x1 - 1, y - 2, z1 + 1, "BANNER_WALL[facing=south]")
                for (mx, mz) in ((0, 0), (15, 0), (0, 15), (15, 15)):
                    g.put(mx, 1, mz, "FENCE")
                    g.put(mx, 2, mz, "MAGIC")
            # courtyard: a well and lanterns
            g.put(11, 1, 6, "FENCE")
            g.put(11, 2, 6, "LIGHT")
            g.put(3, 1, 6, "FENCE")
            g.put(3, 2, 6, "LIGHT")
            g.put(11, 1, 10, "minecraft:barrel[facing=up]")
            g.put(3, 1, 10, "minecraft:smithing_table" if lvl >= 3 else "minecraft:crafting_table")
        # the Heart and the Steward
        g.put(hx, 1, hz, "HEART")
        # the Heart on a themed plinth (kingdoms/concept/30-hearts-stewards.png): trim steps on each side,
        # the theme's glow floating above with a crystal tip
        for (dx, dz, f) in ((-1, 0, "west"), (1, 0, "east"), (0, -1, "north"), (0, 1, "south")):
            g.put(hx + dx, 1, hz + dz, stairs("TRIM_STAIRS", {"west": "east", "east": "west", "north": "south", "south": "north"}[f]))
        g.put(hx, 0, hz, "TRIM")
        g.put(hx, 4, hz, "MAGIC")
        g.put(hx, 5, hz, "CRYSTAL")
        g.marks["heart"] = [hx, 1, hz]
        g.npcs["steward"] = [8, 1, 7] if lvl > 1 else [9, 1, 7]
        g.npcs["worker"] = [6, 1, 7]
        return g
    return same_for_styles(make)


def forge_shape():
    """The Forge, after the person's Gemini concept (kingdoms/concept/17-forge-levels.png):
    I open timber smithy shed with a stone hearth, II stone ground floor with a timber upper storey,
    balcony and side chimney, III forge hall with a crenellated stone tower, belfry and two chimneys."""
    x0, z0, x1, z1 = 2, 2, 12, 10
    dx = 7

    def chimney(g, x, z, top):
        for y in range(1, top + 1):
            g.put(x, y, z, "CHIMNEY")
        g.put(x, top + 1, z, "SMOKE")

    def make(style, lvl):
        g = Grid(16, 64, 16)
        ground(g, 0, 0, 15, 15, "GRASS")
        for x in range(x0 - 1, x1 + 2):
            for z in range(z0 - 1, z1 + 2):
                g.put(x, 0, z, "PATH")
        for z in range(z1 + 1, 16):
            g.put(dx, 0, z, "PATH")
            g.put(dx + 1, 0, z, "PATH")
        clear_above(g, 0, 0, 15, 15, 1, 8)
        floor(g, x0, z0, x1, z1, 0, "FOUNDATION")
        floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
        if lvl == 1:
            # open shed: posts, low rails at the back, a stone hearth
            for x in (x0, dx, x1):
                for z in (z0, z1):
                    for y in range(1, 5):
                        g.put(x, y, z, "BEAM")
            band(g, x0, z0, x1, z1, 5, "BEAM")
            for x in range(x0 + 1, x1):
                if x != dx:
                    g.put(x, 1, z0, "FENCE")
            for z in range(z0 + 1, z1):
                g.put(x0, 1, z, "FENCE")
            for x in range(x1 - 3, x1):
                for y in (1, 2):
                    g.put(x, y, z0 + 1, "WALL")
            g.put(x1 - 2, 1, z0 + 2, "minecraft:campfire[lit=true,signal_fire=false]")
            top = roof(g, style, x0, z0, x1, z1, 6)
            chimney(g, x1 - 2, z0 + 1, max(top, 9))
            g.put(x0 + 1, 1, z1 - 1, "minecraft:coal_block")
            g.put(x0 + 2, 1, z1 - 1, "minecraft:water_cauldron[level=3]")
        else:
            # stone ground floor, timber upper storey
            walls(g, x0, z0, x1, z1, 1, 5, wall="WALL", door_at=dx)
            lights_inside(g, x0, z0, x1, z1, 4)
            floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 5, "FLOOR")
            band(g, x0, z0, x1, z1, 5, "TRIM")
            g.put(x1 - 1, 5, z1 - 1, "AIR")
            for yy in range(1, 6):
                g.put(x1 - 1, yy, z1 - 1, "LADDER[facing=north]")
            walls(g, x0, z0, x1, z1, 6, 4, wall="WALL2", beam="BEAM")
            for x in range(x0 + 2, x1 - 1, 4):
                for y in range(6, 10):
                    g.put(x, y, z1, "BEAM")
                    g.put(x, y, z0, "BEAM")
            lights_inside(g, x0, z0, x1, z1, 8)
            band(g, x0, z0, x1, z1, 10, "BEAM")
            # front balcony over the door
            for x in range(x0 + 1, x1):
                g.put(x, 5, z1 + 1, slab("TRIM_SLAB", "top"))
                g.put(x, 6, z1 + 1, "FENCE")
            g.put(dx, 6, z1, "DOOR[facing=south,half=lower,hinge=left]")
            g.put(dx, 7, z1, "DOOR[facing=south,half=upper,hinge=left]")
            g.put(x0, 5, z1 + 1, "BEAM")
            g.put(x1, 5, z1 + 1, "BEAM")
            for y in range(1, 5):
                g.put(x0, y, z1 + 1, "BEAM")
                g.put(x1, y, z1 + 1, "BEAM")
            top = roof(g, style, x0, z0, x1, z1, 11)
            chimney(g, x1 + 1, z0 + 3, top + 1)
            if lvl == 3:
                chimney(g, x0 - 1, z0 + 3, top + 1)
                # crenellated stone tower rising from the middle, with a timber belfry
                tx0, tz0, tx1, tz1 = dx - 2, z0 + 2, dx + 2, z0 + 6
                walls(g, tx0, tz0, tx1, tz1, 11, top - 11 + 4, wall="WALL", beam="WALL", windows=False)
                ty = top + 4
                battlement(g, tx0, tz0, tx1, tz1, ty, "WALL")
                for (px, pz) in ((tx0 + 1, tz0 + 1), (tx1 - 1, tz0 + 1), (tx0 + 1, tz1 - 1), (tx1 - 1, tz1 - 1)):
                    for y in range(ty + 1, ty + 4):
                        g.put(px, y, pz, "BEAM")
                roof(g, style, tx0 + 1, tz0 + 1, tx1 - 1, tz1 - 1, ty + 4)
                g.put(dx, ty + 2, tz0 + 2, "LIGHT")
                g.put(x0 + 1, 4, z1 + 1, "BANNER_WALL[facing=south]")
                g.put(x1 - 1, 4, z1 + 1, "BANNER_WALL[facing=south]")
                for (mx, mz) in ((0, 0), (15, 0), (0, 15), (15, 15)):
                    g.put(mx, 1, mz, "FENCE")
                    g.put(mx, 2, mz, "MAGIC")
            g.put(dx - 1, 3, z1 + 1, "LIGHT_WALL")
        int_forge(g, x0, z0, x1, z1, lvl)
        g.npcs["worker"] = [dx, 1, z0 + 3]
        return g
    return same_for_styles(make)


# ------------------------------------------------------------------ round-3 shapes, after kingdoms/concept/26 and 27
def tent(g, x0, z0, x1, z1):
    """A-frame tent along x, cloth in the theme's colour, open at the south end."""
    w = z1 - z0
    for x in range(x0, x1 + 1):
        for k in range(w // 2 + 1):
            for z in (z0 + k, z1 - k):
                g.put(x, 1 + k, z, "ACCENT")
    for k in range(w // 2 + 1):
        for z in range(z0 + k, z1 - k + 1):
            g.put(x0, 1 + k, z, "ACCENT")


def plot(g, W=16, D=16, clear=8):
    g.fill(0, 0, 0, W - 1, 0, D - 1, "GRASS")
    clear_above(g, 0, 0, W - 1, D - 1, 1, clear)


def barracks_shape():
    """I camp of tents round a fire pit, II timber longhouse, III stone barracks with a walled training yard."""
    def make(style, lvl):
        g = Grid(16, 64, 16)
        plot(g)
        for z in range(10, 16):
            g.put(7, 0, z, "PATH")
            g.put(8, 0, z, "PATH")
        if lvl == 1:
            tent(g, 1, 2, 6, 6)
            tent(g, 1, 9, 6, 13)
            for (x, z) in ((7, 4), (7, 11)):
                g.put(x, 1, z, "minecraft:red_bed[facing=east,part=foot]")
                g.put(x + 1, 1, z, "minecraft:red_bed[facing=east,part=head]")
            for x in range(9, 14):
                for z in range(5, 11):
                    g.put(x, 0, z, "PATH")
            g.put(11, 1, 8, "minecraft:campfire[lit=true,signal_fire=false]")
            for (x, z) in ((10, 6), (12, 6), (10, 10), (12, 10)):
                g.put(x, 1, z, slab("TRIM_SLAB"))
            for (x, z) in ((14, 3), (14, 13), (9, 14)):
                g.put(x, 1, z, "FENCE")
                g.put(x, 2, z, "LIGHT")
            g.put(13, 1, 3, "minecraft:barrel[facing=up]")
            g.marks["respawn"] = [11, 1, 7]
            g.npcs["worker"] = [10, 1, 8]
            return g
        if lvl == 2:
            x0, z0, x1, z1 = 2, 2, 13, 10
            floor(g, x0, z0, x1, z1, 0, "FOUNDATION")
            floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
            walls(g, x0, z0, x1, z1, 1, 5, wall="WALL2", door_at=7)
            for x in range(x0 + 3, x1, 3):
                for y in range(1, 6):
                    g.put(x, y, z1, "BEAM")
                    g.put(x, y, z0, "BEAM")
            band(g, x0, z0, x1, z1, 1, "FOUNDATION")
            band(g, x0, z0, x1, z1, 6, "BEAM")
            roof(g, style, x0, z0, x1, z1, 7)
            g.put(6, 3, z1 + 1, "LIGHT_WALL")
            g.put(9, 1, 12, "minecraft:grindstone[face=floor,facing=north]")
            g.put(10, 1, 12, "FENCE")
            int_barracks(g, x0, z0, x1, z1, lvl)
            door(g, 7, 2, z1)
            g.npcs["worker"] = [7, 1, 7]
            return g
        # III: stone barracks at the back, walled training yard in front
        x0, z0, x1, z1 = 3, 1, 12, 7
        floor(g, x0, z0, x1, z1, 0, "FOUNDATION")
        floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
        walls(g, x0, z0, x1, z1, 1, 5, wall="WALL", door_at=7)
        walls(g, x0, z0, x1, z1, 6, 4, wall="WALL2")
        floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 5, "FLOOR")
        g.put(x1 - 1, 5, z0 + 1, "AIR")
        for y in range(1, 6):
            g.put(x1 - 1, y, z0 + 1, "LADDER[facing=south]")
        band(g, x0, z0, x1, z1, 5, "TRIM")
        roof(g, style, x0, z0, x1, z1, 10)
        int_barracks(g, x0, z0, x1, z1, lvl)
        for x in range(1, 15):
            for z in range(8, 15):
                g.put(x, 0, z, "PATH")
                if x in (1, 14) or z == 14:
                    if z == 14 and 6 <= x <= 9:
                        continue
                    for y in (1, 2):
                        g.put(x, y, z, "WALL")
                    if (x + z) % 2 == 0:
                        g.put(x, 3, z, "WALL")
        for (x, z) in ((1, 14), (14, 14), (1, 8), (14, 8)):
            g.put(x, 3, z, "FENCE")
            g.put(x, 4, z, "ACCENT")
        for x in (4, 8, 11):
            g.put(x, 1, 10, "minecraft:hay_block")
            g.put(x, 2, 10, "minecraft:carved_pumpkin[facing=south]")
        g.put(12, 1, 12, "minecraft:target")
        g.put(3, 1, 12, "minecraft:target")
        g.put(x0 + 1, 4, z1 + 1, "BANNER_WALL[facing=south]")
        g.put(x1 - 1, 4, z1 + 1, "BANNER_WALL[facing=south]")
        for (mx, mz) in ((0, 0), (15, 0)):
            g.put(mx, 1, mz, "FENCE")
            g.put(mx, 2, mz, "MAGIC")
        g.npcs["worker"] = [7, 1, 11]
        return g
    return same_for_styles(make)


def storehouse_shape():
    """I open lean-to over crates, II timber barn, III stone granary with a hoist and a loft balcony."""
    def make(style, lvl):
        g = Grid(16, 64, 16)
        plot(g)
        for z in range(11, 16):
            g.put(7, 0, z, "PATH")
            g.put(8, 0, z, "PATH")
        x0, z0, x1, z1 = 3, 2, 12, 10
        if lvl == 1:
            floor(g, x0, z0, x1, z1, 0, "PATH")
            for x in (x0, 7, x1):
                for (z, h) in ((z0, 5), (z1, 4)):
                    for y in range(1, h + 1):
                        g.put(x, y, z, "BEAM")
            for x in range(x0 - 1, x1 + 2):
                for i, z in enumerate(range(z0 - 1, z1 + 2)):
                    y = 6 - (i * 2) // (z1 - z0 + 3) - (1 if i > (z1 - z0) // 2 else 0)
                    g.put(x, y, z, slab("ROOF_SLAB", "top" if i % 2 else "bottom"))
            for (x, z) in ((4, 3), (5, 3), (4, 4), (10, 3), (11, 3), (11, 4), (5, 8), (9, 9)):
                g.put(x, 1, z, "minecraft:barrel[facing=up]")
            g.put(4, 2, 3, "minecraft:barrel[facing=up]")
            g.put(11, 2, 3, "minecraft:chest[facing=south]")
            g.put(x1 + 1, 4, z1, "LIGHT_WALL")
            g.marks["storage"] = [6, 1, 5]
            g.npcs["worker"] = [7, 1, 6]
            return g
        floor(g, x0, z0, x1, z1, 0, "FOUNDATION")
        floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
        if lvl == 2:
            walls(g, x0, z0, x1, z1, 1, 5, wall="WALL2", door_at=7)
            g.put(8, 1, z1, "DOOR[facing=south,half=lower,hinge=right]")
            g.put(8, 2, z1, "DOOR[facing=south,half=upper,hinge=right]")
            for x in range(x0 + 3, x1, 3):
                for y in range(1, 6):
                    g.put(x, y, z1, "BEAM")
            g.put(7, 1, z1, "DOOR[facing=south,half=lower,hinge=left]")
            g.put(8, 1, z1, "DOOR[facing=south,half=lower,hinge=right]")
            band(g, x0, z0, x1, z1, 6, "BEAM")
            roof_gable(g, x0, z0, x1, z1, 7, curve=True) if style != "flat" else roof(g, style, x0, z0, x1, z1, 7)
            for (x, z) in ((x0 - 1, z1 + 1), (x1 + 1, z1 + 1)):
                g.put(x, 1, z, "minecraft:hay_block")
            int_storehouse(g, x0, z0, x1, z1, lvl)
            g.npcs["worker"] = [7, 1, 7]
            return g
        walls(g, x0, z0, x1, z1, 1, 5, wall="WALL", door_at=7)
        floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 5, "FLOOR")
        g.put(x1 - 1, 5, z1 - 1, "AIR")
        for y in range(1, 6):
            g.put(x1 - 1, y, z1 - 1, "LADDER[facing=north]")
        walls(g, x0, z0, x1, z1, 6, 4, wall="WALL")
        band(g, x0, z0, x1, z1, 5, "TRIM")
        roof(g, style, x0, z0, x1, z1, 10)
        # loft door and balcony on the front, hoist arm on the side
        g.put(7, 6, z1, "DOOR[facing=south,half=lower,hinge=left]")
        g.put(7, 7, z1, "DOOR[facing=south,half=upper,hinge=left]")
        for x in range(5, 11):
            g.put(x, 5, z1 + 1, slab("TRIM_SLAB", "top"))
            g.put(x, 6, z1 + 1, "FENCE")
        g.put(7, 6, z1 + 1, "AIR")
        for y in range(1, 10):
            g.put(x0 - 2, y, 6, "BEAM")
        g.put(x0 - 1, 9, 6, "BEAM")
        g.put(x0 - 2, 8, 6, "BEAM")
        g.put(x0 - 1, 8, 6, "minecraft:chain")
        g.put(x0 - 1, 7, 6, "minecraft:chain")
        g.put(x0 - 1, 6, 6, "minecraft:barrel[facing=up]")
        g.put(x0 + 1, 4, z1 + 1, "BANNER_WALL[facing=south]")
        g.put(x1 - 1, 4, z1 + 1, "BANNER_WALL[facing=south]")
        for (x, z) in ((13, 12), (14, 12), (13, 13), (2, 12)):
            g.put(x, 1, z, "minecraft:barrel[facing=up]")
        int_storehouse(g, x0, z0, x1, z1, lvl)
        g.npcs["worker"] = [7, 1, 7]
        return g
    return same_for_styles(make)


def watchtower_shape():
    """I wooden lookout on stilts, II stone tower with a timber top, III tall tower with a beacon fire and bell."""
    def make(style, lvl):
        g = Grid(16, 64, 16)
        plot(g)
        for x in range(4, 12):
            for z in range(4, 12):
                g.put(x, 0, z, "PATH")
        if lvl == 1:
            for (x, z) in ((5, 5), (10, 5), (5, 10), (10, 10)):
                for y in range(1, 11):
                    g.put(x, y, z, "BEAM")
            floor(g, 5, 5, 10, 10, 5, "FLOOR")
            floor(g, 5, 5, 10, 10, 10, "FLOOR")
            for y in range(1, 11):
                g.put(7, y, 4, "LADDER[facing=north]")
            g.put(7, 5, 5, "AIR")
            g.put(7, 10, 5, "AIR")
            for y in (6, 11):
                for x in range(5, 11):
                    for z in range(5, 11):
                        if (x in (5, 10) or z in (5, 10)) and not (x == 7 and z == 5):
                            g.put(x, y, z, "FENCE")
            for (x, z) in ((5, 5), (10, 5), (5, 10), (10, 10)):
                for y in range(11, 14):
                    g.put(x, y, z, "FENCE")
            for x in range(4, 12):
                for z in range(4, 12):
                    g.put(x, 14, z, slab("ROOF_SLAB"))
            g.put(8, 13, 8, "LIGHT")
            h = 10
        else:
            h = 12 if lvl == 2 else 16
            walls(g, 5, 5, 10, 10, 1, h, beam="WALL", windows=True)
            floor(g, 6, 6, 9, 9, 0, "FLOOR")
            for y in range(1, h):
                g.put(6, y, 6, "LADDER[facing=south]")
            for yy in range(5, h, 4):
                floor(g, 6, 6, 9, 9, yy, "FLOOR")
                g.put(6, yy, 6, "LADDER[facing=south]")
            door(g, 7, 1, 10)
            floor(g, 4, 4, 11, 11, h, "TRIM")
            for (x, z) in ((4, 4), (11, 4), (4, 11), (11, 11)):
                for y in range(h + 1, h + 4):
                    g.put(x, y, z, "BEAM")
            for x in range(4, 12):
                for z in range(4, 12):
                    if (x in (4, 11) or z in (4, 11)) and g.get(x, h + 1, z) is None:
                        g.put(x, h + 1, z, "FENCE")
            g.put(6, h, 6, "LADDER[facing=south]")
            roof(g, style, 4, 4, 11, 11, h + 4)
            g.put(4, h - 1, 7, "BANNER_WALL[facing=west]")
            g.put(11, h - 1, 8, "BANNER_WALL[facing=east]")
            if lvl == 3:
                battlement(g, 5, 5, 10, 10, h - 4, "WALL")
                g.put(8, h + 1, 8, "minecraft:campfire[lit=true,signal_fire=true]")
                g.put(8, h + 3, 9, "minecraft:bell[attachment=ceiling,facing=north]")
                for (x, z) in ((3, 3), (12, 3), (3, 12), (12, 12)):
                    g.put(x, 1, z, "FENCE")
                    g.put(x, 2, z, "MAGIC")
            else:
                g.put(8, h + 1, 8, "LIGHT")
        g.npcs["worker"] = [8, h + 1, 8]
        g.marks["station"] = [7, 1, 7]
        return g
    return same_for_styles(make)


def apothecary_shape():
    """I small stone herb cottage with a drying porch, II timber-framed two-storey shop, III with a rooftop greenhouse."""
    def make(style, lvl):
        g = Grid(16, 64, 16)
        plot(g)
        for z in range(11, 16):
            g.put(7, 0, z, "PATH")
        x0, z0, x1, z1 = 3, 2, 11, 9
        floor(g, x0, z0, x1, z1, 0, "FOUNDATION")
        floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
        walls(g, x0, z0, x1, z1, 1, 4, wall="WALL", door_at=7)
        y = 5
        if lvl >= 2:
            band(g, x0, z0, x1, z1, 5, "TRIM")
            floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 5, "FLOOR")
            g.put(x1 - 1, 5, z1 - 1, "AIR")
            for yy in range(1, 6):
                g.put(x1 - 1, yy, z1 - 1, "LADDER[facing=north]")
            walls(g, x0, z0, x1, z1, 6, 4, wall="WALL2")
            for x in range(x0 + 2, x1 - 1, 3):
                for yy in range(6, 10):
                    g.put(x, yy, z1, "BEAM")
            y = 10
        if lvl == 3:
            # greenhouse: glass box with herbs on the roof
            band(g, x0, z0, x1, z1, y, "TRIM")
            floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, y, "FLOOR")
            for yy in range(y + 1, y + 4):
                for x in range(x0, x1 + 1):
                    for z in range(z0, z1 + 1):
                        edge = x in (x0, x1) or z in (z0, z1)
                        corner = x in (x0, x1) and z in (z0, z1)
                        if corner:
                            g.put(x, yy, z, "BEAM")
                        elif edge:
                            g.put(x, yy, z, "minecraft:glass")
                        else:
                            g.put(x, yy, z, "AIR")
            for x in range(x0 + 1, x1):
                for z in (z0 + 1, z1 - 1):
                    g.put(x, y + 1, z, "minecraft:potted_fern" if x % 2 else "minecraft:potted_azure_bluet")
            floor(g, x0, z0, x1, z1, y + 4, "minecraft:glass")
            g.put(x0 + 1, 9, z1 + 1, "BANNER_WALL[facing=south]")
            g.put(x1 - 1, 9, z1 + 1, "BANNER_WALL[facing=south]")
            top = y + 5
        else:
            top = roof(g, style, x0, z0, x1, z1, y)
        # side chimney
        for yy in range(1, max(top, 9)):
            g.put(x1 + 1, yy, 4, "CHIMNEY")
        g.put(x1 + 1, max(top, 9), 4, "SMOKE")
        # porch with herbs drying under it
        for x in range(x0, x1 + 1):
            g.put(x, 4, z1 + 2, slab("ROOF_SLAB"))
            g.put(x, 3, z1 + 2, "minecraft:oak_leaves[persistent=true]" if x % 2 else "AIR")
        for x in (x0, x1):
            for yy in range(1, 4):
                g.put(x, yy, z1 + 2, "BEAM")
        g.put(x0 + 1, 1, z1 + 1, "minecraft:water_cauldron[level=3]")
        g.put(x1 - 1, 1, z1 + 1, "minecraft:flower_pot")
        g.put(6, 3, z1 + 1, "LIGHT_WALL")
        int_apothecary(g, x0, z0, x1, z1, lvl)
        g.npcs["worker"] = [7, 1, 5]
        return g
    return same_for_styles(make)


def altar_shape():
    """I open stone circle, II roofed shrine on pillars, III a tall rune tower with floating glyph stones."""
    def make(style, lvl):
        g = Grid(16, 64, 16)
        plot(g)
        cx, cz = 7, 7
        for x in range(1, 15):
            for z in range(1, 15):
                d = (x - 7.5) ** 2 + (z - 7.5) ** 2
                if d <= 42:
                    g.put(x, 0, z, "FOUNDATION" if d > 30 else "FLOOR")
                if 30 < d <= 42:
                    g.put(x, 1, z, slab("TRIM_SLAB"))
        for z in range(13, 16):
            g.put(7, 0, z, "PATH")
            g.put(7, 1, z, "AIR")
            g.put(8, 1, z, "AIR")
        pillars = ((3, 3), (12, 3), (3, 12), (12, 12))
        if lvl >= 2:
            for (x, z) in pillars:
                for y in range(1, 7):
                    g.put(x, y, z, "WALL")
                g.put(x, 4, z + (1 if z < 8 else -1), "LIGHT_WALL")
                g.put(x, 7, z, "CRYSTAL_BLOCK")
            roof(g, style, 3, 3, 12, 12, 7)
            for x in range(3, 13):
                for z in range(3, 13):
                    if not (x in (3, 12) or z in (3, 12)):
                        g.put(x, 7, z, "AIR")
        if lvl == 3:
            walls(g, 5, 5, 10, 10, 8, 10, wall="WALL", windows=True)
            roof(g, style, 5, 5, 10, 10, 18)
            for i, (x, y, z) in enumerate(((2, 12, 7), (13, 13, 8), (7, 14, 2), (8, 12, 13), (3, 16, 3), (12, 15, 12))):
                g.put(x, y, z, "CRYSTAL_BLOCK" if i % 2 else "MAGIC")
        int_enchanter(g, 2, 2, 12, 12, lvl)
        if lvl == 1:
            for (x, z) in ((5, 5), (9, 5), (5, 9), (9, 9)):
                g.put(x, 1, z, "minecraft:bookshelf")
                g.put(x, 2, z, "AIR")
        g.npcs["worker"] = [7, 1, 10]
        return g
    return same_for_styles(make)


def library_shape():
    """I a reading hut, II a two-storey timber-and-stone hall, III a grand stone hall with tall windows and an observatory dome."""
    def make(style, lvl):
        g = Grid(32, 64, 16)
        plot(g, 32, 16)
        for z in range(11, 16):
            g.put(15, 0, z, "PATH")
            g.put(16, 0, z, "PATH")
        if lvl == 1:
            x0, z0, x1, z1 = 11, 3, 20, 9
            floor(g, x0, z0, x1, z1, 0, "FOUNDATION")
            floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
            walls(g, x0, z0, x1, z1, 1, 4, wall="WALL", door_at=15)
            roof(g, style, x0, z0, x1, z1, 5)
            for yy in range(1, 9):
                g.put(x1 - 2, yy, z0 - 1, "CHIMNEY")
            g.put(x1 - 2, 9, z0 - 1, "SMOKE")
            g.put(x0 + 2, 1, z1 + 1, slab("TRIM_SLAB"))
            int_library(g, x0, z0, x1, z1, lvl)
            g.npcs["worker"] = [14, 1, 6]
            return g
        x0, z0, x1, z1 = 5, 2, 26, 11
        floor(g, x0, z0, x1, z1, 0, "FOUNDATION")
        floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
        storeys = 2 if lvl == 2 else 3
        y = 1
        for s in range(storeys):
            h = 5
            wall = "WALL" if (s == 0 or lvl == 3) else "WALL2"
            walls(g, x0, z0, x1, z1, y, h, wall=wall, door_at=15 if s == 0 else None)
            if lvl == 3:
                for x in range(x0 + 2, x1 - 1, 3):
                    for z in (z0, z1):
                        for yy in range(y + 1, y + 4):
                            g.put(x, yy, z, "WINDOW")
                for x in range(x0 + 1, x1, 3):
                    for z in (z0, z1):
                        for yy in range(y, y + h):
                            g.put(x, yy, z, "TRIM")
            elif s > 0:
                for x in range(x0 + 3, x1, 4):
                    for yy in range(y, y + h):
                        g.put(x, yy, z1, "BEAM")
            if s > 0:
                floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, y - 1, "FLOOR")
                g.put(x1 - 1, y - 1, z1 - 1, "AIR")
                for yy in range(y - 5, y):
                    g.put(x1 - 1, yy, z1 - 1, "LADDER[facing=north]")
            lights_inside(g, x0, z0, x1, z1, y + 3)
            y += h
            band(g, x0, z0, x1, z1, y - 1, "TRIM")
        if lvl == 2:
            for x in range(x0 + 1, x1):
                g.put(x, 5, z1 + 1, slab("TRIM_SLAB", "top"))
                g.put(x, 6, z1 + 1, "FENCE")
            roof(g, style, x0, z0, x1, z1, y)
        else:
            battlement(g, x0, z0, x1, z1, y, "WALL")
            floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, y, "FLOOR")
            # observatory: a glass dome on a ring, with a telescope
            for x in range(12, 20):
                for z in range(3, 11):
                    d = math.hypot(x - 15.5, z - 6.5)
                    if 2.8 < d <= 4.0:
                        g.put(x, y + 1, z, "WALL")
            roof_dome(g, 12, 3, 19, 10, y + 2)
            for x in range(12, 20):
                for z in range(3, 11):
                    for yy in range(y + 2, y + 8):
                        if g.get(x, yy, z) == "ROOF" and (x + z + yy) % 2:
                            g.put(x, yy, z, "minecraft:glass")
            g.put(15, y + 1, 6, "minecraft:spyglass" if False else "ACCENT2")
            g.put(x0 + 2, 4, z1 + 1, "BANNER_WALL[facing=south]")
            g.put(x1 - 2, 4, z1 + 1, "BANNER_WALL[facing=south]")
            for (mx, mz) in ((0, 0), (31, 0), (0, 15), (31, 15)):
                g.put(mx, 1, mz, "FENCE")
                g.put(mx, 2, mz, "MAGIC")
        int_library(g, x0, z0, x1, z1, lvl)
        g.npcs["worker"] = [15, 1, 6]
        return g
    return same_for_styles(make)


def wonder_shape():
    """One monument per theme (kingdoms/concept/28-wonders.png), keyed by the theme's roof style:
    gable = Stone knight colossus on a castle base, spire = Dread chained obsidian spire with soul fire,
    curve = Sylvan white world tree with a spiral stair, flat = Dwarven clockwork mountain gate with lava,
    dome = Arcane floating observatory over a ring of portal arches. Each level grows it."""
    def base(g, lvl):
        plot(g, 48, 48, 10)
        for x in range(4, 44):
            for z in range(4, 44):
                g.put(x, 0, z, "PATH")
        for z in range(40, 48):
            for x in range(22, 26):
                g.put(x, 0, z, "PATH")

    def knight(g, lvl):
        # castle plinth with corner turrets
        walls(g, 12, 12, 35, 35, 1, 8, wall="WALL", windows=False, door_at=24)
        floor(g, 12, 12, 35, 35, 8, "TRIM")
        battlement(g, 12, 12, 35, 35, 8, "WALL")
        for (cx, cz) in ((12, 12), (35, 12), (12, 35), (35, 35)):
            tower(g, cx, cz, 2, 1, 12, "gable")
        h = 8 + lvl * 8  # the statue grows each level
        s = h / 24.0
        def box(x0, y0, z0, x1, y1, z1, role):
            g.fill(int(24 + x0 * s), int(9 + y0 * s), int(24 + z0 * s), int(24 + x1 * s), int(9 + y1 * s), int(24 + z1 * s), role)
        box(-4, 0, -2, -1, 9, 2, "WALL")        # legs
        box(1, 0, -2, 4, 9, 2, "WALL")
        box(-5, 9, -3, 5, 18, 3, "WALL")        # body
        box(-5, 13, -4, 5, 14, -3, "ACCENT")     # tabard
        box(-2, 18, -2, 2, 23, 2, "TRIM")        # helm
        box(-8, 10, -2, -6, 18, 2, "WALL")       # arms
        box(6, 10, -2, 8, 18, 2, "WALL")
        box(-5, 9, 3, 5, 17, 4, "ACCENT")        # cape
        box(-1, -1, -5, 0, 20, -4, "minecraft:iron_block")  # sword, point down
        box(-3, 12, -5, 2, 13, -4, "ACCENT2")
        return int(9 + 23 * s)

    def dread(g, lvl):
        walls(g, 14, 14, 33, 33, 1, 6, wall="WALL", windows=False, door_at=24)
        battlement(g, 14, 14, 33, 33, 6, "SPIKE")
        h = 20 + lvl * 10
        for y in range(1, h):
            r = max(1.5, 7.0 - y * 6.0 / h)
            for x in range(16, 32):
                for z in range(16, 32):
                    d = math.hypot(x - 23.5, z - 23.5)
                    if d <= r:
                        g.put(x, y, z, "WALL2" if (y // 4) % 3 == 0 else "WALL")
                        if d <= r - 1.2 and y < h - 4:
                            g.put(x, y, z, "AIR")
            # chains spiral round it
            a = y * 0.35
            g.put(int(23.5 + (r + 1) * math.cos(a)), y, int(23.5 + (r + 1) * math.sin(a)), "minecraft:chain")
        for k in range(4):
            a = k * math.pi / 2
            x, z = int(23.5 + 6 * math.cos(a)), int(23.5 + 6 * math.sin(a))
            for y in range(1, 10 + lvl * 3):
                g.put(x, y, z, "BEAM")
        g.put(24, h, 24, "SMOKE")
        for (x, z) in ((14, 14), (33, 14), (14, 33), (33, 33)):
            g.put(x, 7, z, "minecraft:soul_campfire[lit=true]")
        return h + 1

    def tree(g, lvl):
        # rocky island with pools, a pale trunk with a spiral stair, a wide white crown with lanterns
        for x in range(10, 38):
            for z in range(10, 38):
                d = math.hypot(x - 23.5, z - 23.5)
                if d <= 13:
                    for y in range(1, 1 + max(1, int(4 - d / 4))):
                        g.put(x, y, z, "FOUNDATION")
                if 8 < d <= 10 and (x + z) % 5 == 0:
                    g.put(x, 1, z, "minecraft:water")
        h = 18 + lvl * 8
        for y in range(3, h):
            r = 3.2 if y < h - 6 else 2.2
            for x in range(18, 30):
                for z in range(18, 30):
                    if math.hypot(x - 23.5, z - 23.5) <= r:
                        g.put(x, y, z, "WALL")
            a = y * 0.5
            sx, sz = int(23.5 + 4.6 * math.cos(a)), int(23.5 + 4.6 * math.sin(a))
            g.put(sx, y, sz, slab("TRIM_SLAB", "top"))
        crown = 8 + lvl * 3
        for x in range(23 - crown, 25 + crown):
            for z in range(23 - crown, 25 + crown):
                for y in range(h - 4, h + 5):
                    d = math.hypot(x - 23.5, (y - h) * 1.8, z - 23.5)
                    if d <= crown and (x * 7 + z * 3 + y) % 6:
                        g.put(x, y, z, "ROOF2")
                if (x + z) % 7 == 0 and math.hypot(x - 23.5, z - 23.5) <= crown - 1:
                    g.put(x, h - 5, z, "LIGHT")
        return h + 5

    def gate(g, lvl):
        # a mountain face with a great door, gears and lava channels
        h = 16 + lvl * 6
        for x in range(8, 40):
            for z in range(14, 30):
                top = h - abs(x - 24) * h // 22 - max(0, z - 22)
                for y in range(1, max(2, top)):
                    g.put(x, y, z, "WALL" if (x + y) % 5 else "WALL2")
        for x in range(20, 29):
            for y in range(1, 11):
                g.put(x, y, 14, "AIR" if 21 <= x <= 27 and y <= 9 else "TRIM")
        for x in range(21, 28):
            for y in range(1, 10):
                g.put(x, y, 15, "minecraft:iron_bars" if (x + y) % 2 else "TRIM")
        for (gx, gy, r) in ((16, 10, 3), (32, 12, 4), (24, 15, 2)):
            for x in range(gx - r, gx + r + 1):
                for y in range(gy - r, gy + r + 1):
                    if abs(math.hypot(x - gx, y - gy) - r) < 0.7 or (x - gx) * (y - gy) == 0 and abs(x - gx) + abs(y - gy) == r + 1:
                        g.put(x, y, 13, "ACCENT2")
        for x in (18, 30):
            for z in range(4, 14):
                g.put(x, 0, z, "minecraft:lava")
                g.put(x, 1, z, "AIR")
            for y in range(1, 8):
                g.put(x, y, 13, "minecraft:lava")
        for (x, z) in ((12, 20), (36, 20)):
            for y in range(1, h + 4):
                g.put(x, y, z, "CHIMNEY")
            g.put(x, h + 4, z, "SMOKE")
        return h + 5

    def observatory(g, lvl):
        # ring of portal arches round a stepped base, and a domed observatory floating above
        for x in range(8, 40):
            for z in range(8, 40):
                d = math.hypot(x - 23.5, z - 23.5)
                if d <= 15:
                    g.put(x, 1, z, "FOUNDATION" if d > 13 else "FLOOR")
                if d <= 11:
                    g.put(x, 2, z, "TRIM" if d > 10 else "FLOOR")
        for k in range(6 + lvl * 2):
            a = k * 2 * math.pi / (6 + lvl * 2)
            x, z = int(23.5 + 13 * math.cos(a)), int(23.5 + 13 * math.sin(a))
            for y in range(2, 8):
                g.put(x, y, z, "BEAM")
            g.put(x, 8, z, "CRYSTAL_BLOCK")
        hover = 14 + lvl * 4
        for x in range(15, 33):
            for z in range(15, 33):
                d = math.hypot(x - 23.5, z - 23.5)
                if d <= 8:
                    g.put(x, hover, z, "ROOF2" if d > 7 else "FLOOR")
                    if d > 6.5:
                        g.put(x, hover - 1, z, "TRIM")
                    if d <= 4:
                        g.put(x, hover - 2 - int(4 - d), z, "CRYSTAL_BLOCK")
        for (x, z) in ((18, 18), (29, 18), (18, 29), (29, 29)):
            for y in range(hover + 1, hover + 7):
                g.put(x, y, z, "BEAM")
        roof_dome(g, 18, 18, 29, 29, hover + 7)
        for y in range(3, hover - 4, 2):
            g.put(24, y, 24, "BEAM_LIFT")
        return hover + 14

    builders = {"gable": knight, "spire": dread, "curve": tree, "flat": gate, "dome": observatory}

    def make(style, lvl):
        g = Grid(48, 90, 48)
        base(g, lvl)
        builders[style](g, lvl)
        g.marks["station"] = [24, 1, 42]
        g.npcs["worker"] = [22, 1, 42]
        return g
    return same_for_styles(make)

def pylon_shape():
    """After kingdoms/concept/31-magic-extras.png: a stepped rune-lit base, four stone pillars banded in gold
    and a big crystal held at the top, with braziers on the corners. Grows taller each level."""
    def make(style, lvl):
        g = Grid(7, 32, 7)
        for x in range(7):
            for z in range(7):
                g.put(x, 0, z, "FOUNDATION")
                if 1 <= x <= 5 and 1 <= z <= 5:
                    g.put(x, 1, z, "MAGIC" if (x + z) % 4 == 0 and (x, z) != (3, 3) else slab("TRIM_SLAB"))
        for (x, z) in ((0, 0), (6, 0), (0, 6), (6, 6)):
            g.put(x, 1, z, "WALL")
            g.put(x, 2, z, "minecraft:campfire[lit=true,signal_fire=false]")
        h = 4 + lvl * 2
        for (x, z) in ((2, 2), (4, 2), (2, 4), (4, 4)):
            for y in range(2, h + 1):
                g.put(x, y, z, "ACCENT2" if y == h - 1 else "WALL")
            g.put(x, h + 1, z, "SPIKE")
        g.put(3, 2, 3, "FOUNDATION")
        for y in range(3, h + 4):
            g.put(3, y, 3, "CRYSTAL_BLOCK")
        for (x, z) in ((3, 2), (2, 3), (4, 3), (3, 4)):
            g.put(x, h + 1, z, "CRYSTAL_BLOCK")
        g.put(3, h + 4, 3, "MAGIC")
        g.put(3, h + 5, 3, "CRYSTAL")
        if lvl >= 2:
            for (x, y, z) in ((1, h + 3, 3), (5, h + 2, 3), (3, h + 4, 1), (3, h + 3, 5)):
                g.put(x, y, z, "CRYSTAL_BLOCK")
        g.marks["station"] = [3, 1, 3]
        return g
    return same_for_styles(make)


def roost_shape():
    """A square stone-and-timber tower with a crenellated top and a big nest of eggs and feathers.
    I a short tower, II taller with ladders and lanterns, III tallest with banners."""
    def make(style, lvl):
        g = Grid(16, 40, 16)
        plot(g)
        for z in range(12, 16):
            g.put(7, 0, z, "PATH")
        h = 8 + lvl * 3
        x0, z0, x1, z1 = 4, 4, 11, 11
        walls(g, x0, z0, x1, z1, 1, h, beam="BEAM", windows=True)
        floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
        for yy in range(1, 4):
            for (x, z) in ((x0, z0), (x1, z0), (x0, z1), (x1, z1)):
                g.put(x, yy, z, "WALL")
        band(g, x0, z0, x1, z1, 3, "WALL")
        for x in range(x0 + 2, x1 - 1, 3):
            for yy in range(4, h):
                g.put(x, yy, z1, "BEAM")
                g.put(x, yy, z0, "BEAM")
        door(g, 7, 1, z1)
        for y in range(1, h + 1):
            g.put(x0 + 1, y, z0 + 1, "LADDER[facing=south]")
        floor(g, x0, z0, x1, z1, h, "WALL")
        g.put(x0 + 1, h, z0 + 1, "LADDER[facing=south]")
        battlement(g, x0, z0, x1, z1, h, "WALL")
        # the nest: a ring of hay and fence twigs with eggs
        for x in range(x0 + 1, x1):
            for z in range(z0 + 1, z1):
                d = math.hypot(x - 7.5, z - 7.5)
                if d > 2.0:
                    g.put(x, h + 1, z, "minecraft:hay_block" if (x + z) % 3 else "minecraft:oak_fence")
        for (x, z) in ((7, 7), (8, 8)):
            g.put(x, h + 1, z, "minecraft:turtle_egg[eggs=3]")
        g.put(8, h + 1, 7, "MAGIC")
        if lvl >= 2:
            for (x, z, f) in ((x0 - 1, 7, "west"), (x1 + 1, 8, "east")):
                for yy in range(1, h - 1):
                    g.put(x, yy, z, f"LADDER[facing={f}]")
            g.put(x0 - 1, h - 2, 5, "LIGHT_WALL")
            g.put(x1 + 1, h - 2, 10, "LIGHT_WALL")
        if lvl == 3:
            for (x, z) in ((x0, z0), (x1, z1)):
                g.put(x, h + 2, z, "FENCE")
                g.put(x, h + 3, z, "ACCENT")
        g.marks["station"] = [8, h + 1, 8]
        g.npcs["worker"] = [7, 1, 7]
        return g
    return same_for_styles(make)


def sky_isle_shape():
    """A floating island: a grassy top with a pond spilling into a waterfall, a tree, a fence and, from II, a cottage.
    Dirt and stone underneath with hanging roots, and a light-beam lift from the ground."""
    def make(style, lvl):
        g = Grid(16, 64, 16)
        base = 30
        for x in range(16):
            for z in range(16):
                d = math.hypot(x - 7.5, z - 7.5)
                if d < 7.5:
                    depth = int((7.5 - d) * 1.1) + 1
                    for y in range(base - depth, base):
                        g.put(x, y, z, "minecraft:dirt" if y >= base - 2 else "FOUNDATION")
                    g.put(x, base, z, "GRASS")
                    if 6.4 < d and (x * 3 + z) % 4 == 0:
                        for y in range(base - depth - 2, base - depth):
                            g.put(x, y, z, "minecraft:hanging_roots" if y == base - depth - 2 else "minecraft:rooted_dirt")
        # pond spilling over the edge
        for (x, z) in ((3, 10), (4, 10), (4, 11), (5, 11), (5, 12)):
            g.put(x, base, z, "minecraft:water")
        for y in range(base - 6, base):
            g.put(5, y, 14, "minecraft:water")
        g.put(5, base, 13, "minecraft:water")
        g.put(5, base, 14, "minecraft:water")
        # tree
        for y in range(base + 1, base + 5):
            g.put(3, y, 4, "TREE_LOG")
        for x in range(1, 6):
            for z in range(2, 7):
                for y in range(base + 4, base + 7):
                    if math.hypot(x - 3, z - 4, (y - base - 5) * 1.3) < 2.6 and g.get(x, y, z) is None:
                        g.put(x, y, z, "TREE_LEAVES")
        for x in range(9, 15):
            if math.hypot(x - 7.5, 12 - 7.5) < 7:
                g.put(x, base + 1, 12, "FENCE")
        for y in range(1, base):
            g.put(7, y, 7, "BEAM_LIFT")
        g.put(7, 0, 7, "MAGIC")
        g.put(7, base, 7, "MAGIC")
        if lvl >= 2:
            walls(g, 8, 3, 13, 8, base + 1, 4, wall="WALL2" if lvl == 2 else "WALL", door_at=10)
            roof(g, style, 8, 3, 13, 8, base + 5)
            for y in range(base + 1, base + 10):
                g.put(12, y, 2, "CHIMNEY")
            g.put(12, base + 10, 2, "SMOKE")
        if lvl == 3:
            for (x, z) in ((1, 8), (14, 6)):
                g.put(x, base + 1, z, "FENCE")
                g.put(x, base + 2, z, "LIGHT")
            g.put(10, base + 1, 10, "minecraft:barrel[facing=up]")
        g.marks["station"] = [7, 1, 7]
        g.marks["lift_top"] = [7, base + 1, 8]
        return g
    return same_for_styles(make)


def portal_shape():
    """A tall stone arch with rune stones round a swirling portal, stepped base and torches.
    I bare arch, II runes and torches, III a taller arch with crystal tips."""
    def make(style, lvl):
        g = Grid(16, 32, 16)
        plot(g, 16, 16, 12)
        for x in range(2, 14):
            for z in range(5, 12):
                g.put(x, 0, z, "FOUNDATION")
        for x in range(3, 13):
            g.put(x, 1, 10, slab("TRIM_SLAB"))
            g.put(x, 1, 11, slab("TRIM_SLAB"))
        cx, cy = 7.5, 6.0 + (1 if lvl == 3 else 0)
        r_in, r_out = 4.4, 6.2
        for x in range(1, 15):
            for y in range(1, 15):
                d = math.hypot(x - cx, max(0.0, y - cy))
                if r_in <= d < r_out:
                    for z in (7, 8):
                        g.put(x, y, z, "WALL")
                    if lvl >= 2 and r_in <= d < r_in + 0.9:
                        g.put(x, y, 9, "MAGIC" if (x + y) % 2 else "WALL")
                elif d < r_in:
                    g.put(x, y, 8, "minecraft:purple_stained_glass" if lvl >= 2 else "AIR")
                    g.put(x, y, 7, "AIR")
        for (x, z) in ((1, 9), (14, 9)):
            for y in range(1, 4):
                g.put(x, y, z, "WALL")
            g.put(x, 4, z, "LIGHT" if lvl >= 2 else "FENCE")
        if lvl == 3:
            for x in (2, 13):
                g.put(x, 13, 8, "CRYSTAL_BLOCK")
                g.put(x, 14, 8, "CRYSTAL")
            g.put(7, 14, 8, "MAGIC")
        g.marks["station"] = [7, 1, 10]
        return g
    return same_for_styles(make)


def building_set():
    mods = {}

    def add(mid, **kw):
        mods[mid] = kw

    add("keep", name="Keep", snap="cell", cells=(1, 1), tier=0, kind="core",
        shape=keep_shape(),
        names=["Keep", "Dread Spire", "Heartwood Hall", "Mountain Hold", "Spire of Stars"],
        about="Holds the Kingdom Heart. Grows by itself as the kingdom's tier rises.")
    add("barracks", name="Barracks", snap="cell", cells=(1, 1), tier=0,
        shape=barracks_shape(),
        names=["Barracks", "Warband Pit", "Ranger Lodge", "Bunkhall", "Adept Quarters"],
        about="Clan respawn point. Trains companions. Home of hired Guards.")
    add("storehouse", name="Storehouse", snap="cell", cells=(1, 1), tier=0,
        shape=storehouse_shape(),
        names=["Storehouse", "Hoard", "Granary", "Vaultworks", "Reliquary"],
        about="Clan materials. Building costs pull from it. More stock room each level.")
    add("farm", name="Farm", snap="cell", cells=(1, 1), tier=0, shape=farm_shape(),
        names=["Farmstead", "Blight Fields", "Grove Garden", "Mushroom Cellar", "Herb Terraces"],
        about="Fields worked by a Farmer. Produces food and crops into the Storehouse.")
    add("watchtower", name="Watchtower", snap="cell", cells=(1, 1), tier=0, shape=watchtower_shape(),
        names=["Watchtower", "Bone Tower", "Lookout Tree", "Smokestack Tower", "Scrying Tower"],
        about="Stops monsters spawning in the kingdom. Warns of raids.")
    add("lumber_yard", name="Lumber Yard", snap="cell", cells=(1, 1), tier=0,
        shape=building("lumber_yard", interior=int_trading, storeys=(1, 1, 2), body=(10, 8)),
        names=["Lumber Yard", "Gallows Mill", "Treewright", "Sawworks", "Wandwood Mill"],
        about="Produces logs and planks into the Storehouse.")
    add("forge", name="Forge", snap="cell", cells=(1, 1), tier=1,
        shape=forge_shape(),
        names=["Forge", "Hellforge", "Moon Anvil", "Great Foundry", "Runesmithy"],
        about="Kingdom Forge: refines boss materials into kingdom alloys and upgrades gear.")
    add("apothecary", name="Apothecary", snap="cell", cells=(1, 1), tier=1,
        shape=apothecary_shape(),
        names=["Apothecary", "Poison Den", "Dewdrop House", "Brew Works", "Alchemy Lab"],
        about="Brews boss counter-potions (fire, frost and poison wards) and strong brews.")
    add("waystone", name="Waystone", snap="cell", cells=(1, 1), tier=1, shape=waystone_shape(),
        names=["Waystone", "Soul Gate", "Moonstone", "Rail Station", "Portal Circle"],
        about="Teleport to town. II: to beaten boss gates. III: to other kingdoms.")
    add("training_grounds", name="Training Grounds", snap="cell", cells=(2, 1), tier=2, shape=training_shape(),
        names=["Training Yard", "Blood Arena", "Archery Glade", "Proving Hall", "Duel Circle"],
        about="Companions level up here. Dummies show damage.")
    add("trading_post", name="Trading Post", snap="cell", cells=(2, 1), tier=2,
        shape=building("trading_post", size_cells=(2, 1), interior=int_trading, storeys=(1, 2, 2), body=(22, 10)),
        names=["Market", "Black Market", "Elven Bazaar", "Exchange", "Curio Shop"],
        about="The Merchant buys loot for clan coins.")
    add("chapel", name="Chapel", snap="cell", cells=(1, 1), tier=2,
        shape=building("chapel", interior=int_chapel, storeys=(1, 1, 2), body=(9, 12), base_h=7),
        names=["Chapel", "Dark Altar", "Sunlit Shrine", "Ancestor Hall", "Mana Font"],
        about="The Priest gives short buffs before boss runs. Theme story quests start here.")
    add("enchanters_altar", name="Enchanter's Altar", snap="cell", cells=(1, 1), tier=2,
        shape=altar_shape(),
        names=["Enchanter's Altar", "Hex Altar", "Starbloom Altar", "Rune Anvil", "Arcanum"],
        about="Cuts runes from crystals and sockets them into gear.")
    add("library", name="Library", snap="cell", cells=(2, 1), tier=3,
        shape=library_shape(),
        names=["Library", "Forbidden Archive", "Lore Hall", "Records Vault", "Grand Library"],
        about="The Scholar posts weekly clan contracts that pay coins.")
    add("treasury", name="Treasury", snap="cell", cells=(1, 1), tier=3,
        shape=building("treasury", interior=int_treasury, storeys=(1, 1, 2), body=(9, 9)),
        names=["Treasury", "Blood Vault", "Golden Bough", "Strongroom", "Gold Sanctum"],
        about="A small weekly coin income for the clan.")
    add("great_hall", name="Great Hall", snap="cell", cells=(2, 2), tier=4,
        shape=building("great_hall", size_cells=(2, 2), interior=int_hall, storeys=(1, 2, 2), body=(22, 20), base_h=8),
        names=["Great Hall", "Throne of Night", "Hall of Light", "Feasting Hall", "Council Chamber"],
        about="Feast hall and throne. Raid defense rallies here.")
    add("wonder", name="Wonder", snap="cell", cells=(3, 3), tier=5, shape=wonder_shape(),
        names=["Sky Keep", "Obsidian Citadel", "World Tree", "Great Engine", "Astral Observatory"],
        about="One per clan. Needs materials from every boss. Unlocks the theme's best recipe.")
    # fantastical
    add("crystal_pylon", name="Crystal Pylon", snap="free", tier=0, shape=pylon_shape(),
        names=["Crystal Pylon"] * 5,
        about="Glowing crystal. Production buildings within 24 blocks of a pylon work faster.")
    add("beast_roost", name="Beast Roost", snap="cell", cells=(1, 1), tier=2, shape=roost_shape(),
        names=["Griffin Roost", "Wyvern Roost", "Owl Roost", "Brass Hawk Roost", "Crystal Drake Roost"],
        about="Its beast swoops on raiders during raids.")
    add("sky_isle", name="Sky Isle", snap="cell", cells=(1, 1), tier=3, shape=sky_isle_shape(),
        names=["Sky Isle"] * 5, about="A floating island with a light-beam lift. Build on it.")
    add("portal_gate", name="Portal Gate", snap="cell", cells=(1, 1), tier=4, shape=portal_shape(),
        names=["Portal Gate"] * 5, about="Links your kingdom to the town and your beaten boss gates.")
    # signature buildings (theme-locked)
    sig = [("jousting_lists", "stone", "Jousting Lists"), ("bone_crypt", "dread", "Bone Crypt"),
           ("moonwell", "sylvan", "Moonwell"), ("mine_shaft", "dwarven", "Deep Mine Shaft"),
           ("rune_circle", "arcane", "Rune Circle")]
    for mid, theme, nm in sig:
        add(mid, name=nm, snap="cell", cells=(1, 1), tier=2, theme_only=theme,
            shape=building(mid, interior=int_enchanter if mid == "rune_circle" else int_trading, storeys=(1, 1, 2), body=(9, 9)),
            names=[nm] * 5, about="Theme workshop: makes this theme's components for top gear and the Wonder.")
    # edges, corners, paths
    add("wall", name="Wall", snap="edge", size=(16, 3), tier=0, shape=wall_shape(),
        names=["Wall", "Spiked Wall", "Living Hedge Wall", "Ironbound Wall", "Warded Wall"],
        about="Sits on a cell border. I: palisade, II: stone wall, III: tall wall with a walkway.")
    add("gatehouse", name="Gatehouse", snap="edge", size=(16, 7), tier=1, shape=gatehouse_shape(),
        names=["Gatehouse", "Maw Gate", "Moon Arch", "Iron Gate", "Arcane Gate"],
        about="Main gate on a cell border. Raiders come at the gates first.")
    add("tower", name="Tower", snap="corner", size=(7, 7), tier=1, shape=corner_tower_shape(),
        names=["Tower", "Bone Spire", "Treetop Tower", "Steam Tower", "Mage Tower"],
        about="Sits on a cell corner. Defends the walls in raids.")
    add("road", name="Road", snap="edge", size=(16, 3), tier=0, shape=road_shape(),
        names=["Road"] * 5, about="A road along a cell border.")
    add("plaza", name="Plaza", snap="cell", cells=(1, 1), tier=0, shape=plaza_shape(),
        names=["Plaza", "Gloom Square", "Grove Circle", "Forge Square", "Star Plaza"], about="An open square with a fountain.")
    # decor (free placement)
    for mid, nm, fn, tier in DECOR:
        add(mid, name=nm, snap="free", tier=tier, shape=fn(), names=[nm] * 5, about="Decor.", decor=True)
    return mods


# ---- special shapes

def same_for_styles(fn):
    """A shape that doesn't depend on roof style (or builds its own roof per style)."""
    return {s: [fn(s, lvl) for lvl in (1, 2, 3)] for s in ROOF_STYLES}


def farm_shape():
    def make(style, lvl):
        g = Grid(16, 32, 16)
        ground(g, 0, 0, 15, 15, "GRASS")
        clear_above(g, 0, 0, 15, 15, 1, 5)
        plots = [(1, 1), (9, 1)] + ([(1, 9)] if lvl >= 2 else []) + ([(9, 9)] if lvl >= 3 else [])
        crops = ["minecraft:wheat[age=7]", "minecraft:carrots[age=7]", "minecraft:potatoes[age=7]", "minecraft:beetroots[age=3]"]
        for i, (px, pz) in enumerate(plots):
            for x in range(px, px + 6):
                for z in range(pz, pz + 6):
                    edge = x in (px, px + 5) or z in (pz, pz + 5)
                    g.put(x, 0, z, "FOUNDATION" if edge else "minecraft:farmland[moisture=7]")
                    if not edge:
                        g.put(x, 1, z, crops[i % len(crops)])
                    elif (x + z) % 4 == 0:
                        g.put(x, 1, z, "FENCE")
            g.put(px + 2, 0, pz + 2, "minecraft:water")
            g.put(px + 2, 1, pz + 2, "AIR")
        # barn
        bx0, bz0 = 1, 9
        if lvl < 2:
            walls(g, bx0, bz0, bx0 + 5, bz0 + 5, 1, 4, windows=False, door_at=bx0 + 2)
            roof(g, style, bx0, bz0, bx0 + 5, bz0 + 5, 5)
        g.put(8, 1, 15, "minecraft:composter")
        g.put(7, 1, 15, "minecraft:hay_block")
        g.npcs["worker"] = [8, 1, 8]
        g.marks["station"] = [8, 1, 15]
        return g
    return same_for_styles(make)


def waystone_shape():
    def make(style, lvl):
        g = Grid(16, 40, 16)
        ground(g, 0, 0, 15, 15, "GRASS")
        clear_above(g, 0, 0, 15, 15, 1, 8)
        for x in range(2, 14):
            for z in range(2, 14):
                if (x - 7.5) ** 2 + (z - 7.5) ** 2 <= 30:
                    g.put(x, 0, z, "PATH")
                    g.put(x, 1, z, "AIR")
        for (x, z) in ((3, 7), (12, 8), (7, 3), (8, 12)):
            for y in range(1, 3 + lvl):
                g.put(x, y, z, "WALL")
            g.put(x, 3 + lvl, z, "MAGIC")
        g.put(7, 1, 7, "FOUNDATION")
        g.put(7, 2, 7, "FOUNDATION")
        g.put(7, 3, 7, "MAGIC")
        g.put(7, 4, 7, "CRYSTAL")
        if lvl >= 3:
            g.put(7, 7, 7, "MAGIC")
        g.marks["station"] = [7, 1, 8]
        g.npcs["worker"] = [9, 1, 9]
        return g
    return same_for_styles(make)


def training_shape():
    def make(style, lvl):
        g = Grid(32, 40, 16)
        ground(g, 0, 0, 31, 15, "GRASS")
        clear_above(g, 0, 0, 31, 15, 1, 6)
        for x in range(2, 30):
            for z in range(2, 14):
                g.put(x, 0, z, "PATH")
        for x in range(2, 30):
            for z in (2, 13):
                g.put(x, 1, z, "FENCE")
        for z in range(2, 14):
            for x in (2, 29):
                g.put(x, 1, z, "FENCE")
        g.put(15, 1, 13, "AIR")
        g.put(16, 1, 13, "AIR")
        for i in range(2 + lvl):
            x = 5 + i * 4
            g.put(x, 1, 5, "minecraft:hay_block")
            g.put(x, 2, 5, "minecraft:carved_pumpkin[facing=south]")
            g.put(x, 1, 10, "minecraft:target")
        # small hall at the back
        walls(g, 20, 4, 27, 10, 1, 4, door_at=23)
        roof(g, style, 20, 4, 27, 10, 5)
        g.marks["station"] = [16, 1, 8]
        g.npcs["worker"] = [15, 1, 7]
        g.marks["dummy"] = [5, 1, 5]
        return g
    return same_for_styles(make)


def wall_shape():
    def make(style, lvl):
        g = Grid(16, 24, 3)
        for x in range(16):
            for z in range(3):
                g.put(x, 0, z, "FOUNDATION")
        if lvl == 1:
            for x in range(16):
                for y in range(1, 4):
                    g.put(x, y, 1, "PALISADE")
                g.put(x, 4, 1, "FENCE" if x % 2 else "PALISADE")
            return g
        h = 5 if lvl == 2 else 8
        for x in range(16):
            for z in range(3):
                for y in range(1, h + 1):
                    g.put(x, y, z, "WALL")
            for z in (0, 2):
                if x % 2 == 0:
                    g.put(x, h + 1, z, "WALL")
            g.put(x, h + 1, 1, "AIR")
            g.put(x, h, 1, "FLOOR")
        for x in (0, 15):
            for z in range(3):
                g.put(x, h + 1, z, "WALL")
            g.put(x, h + 2, 1, "LIGHT")
        if lvl == 3:
            for x in (4, 11):
                g.put(x, h - 3, 0, "BANNER_WALL[facing=north]")
                g.put(x, h - 3, 2, "BANNER_WALL[facing=south]")
            g.put(8, h + 1, 1, "MAGIC")
        return g
    return same_for_styles(make)


def gatehouse_shape():
    def make(style, lvl):
        g = Grid(16, 40, 7)
        for x in range(16):
            for z in range(7):
                g.put(x, 0, z, "FOUNDATION")
        h = 8 + lvl * 2
        for side in ((0, 5), (10, 15)):
            for x in range(side[0], side[1] + 1):
                for z in range(7):
                    for y in range(1, h + 1):
                        edge = x in side or z in (0, 6)
                        g.put(x, y, z, "WALL" if edge else "AIR")
            floor(g, side[0] + 1, 1, side[1] - 1, 5, 0, "FLOOR")
            roof(g, style, side[0], 0, side[1], 6, h + 1)
        for x in range(6, 10):
            for z in range(7):
                g.put(x, 0, z, "PATH")
                for y in range(1, 6):
                    g.put(x, y, z, "AIR")
                for y in range(6, h + 1):
                    g.put(x, y, z, "WALL")
            g.put(x, 5, 0, "BARS")
            g.put(x, 5, 6, "BARS")
        g.put(5, 3, 7 - 1, "LIGHT_WALL")
        g.put(10, 3, 7 - 1, "LIGHT_WALL")
        g.marks["gate"] = [7, 1, 3]
        return g
    return same_for_styles(make)


def corner_tower_shape():
    def make(style, lvl):
        g = Grid(7, 48, 7)
        for x in range(7):
            for z in range(7):
                g.put(x, 0, z, "FOUNDATION")
        h = 9 + lvl * 3
        tower(g, 3, 3, 3, 1, h, style)
        door(g, 3, 1, 6)
        if lvl >= 3:
            g.put(3, h + 1, 3, "MAGIC")
        g.marks["station"] = [3, 1, 3]
        return g
    return same_for_styles(make)


def road_shape():
    def make(style, lvl):
        g = Grid(16, 6, 3)
        for x in range(16):
            for z in range(3):
                g.put(x, 0, z, "PATH" if z == 1 or lvl == 1 else "ROAD_EDGE")
                for y in range(1, 4):
                    g.put(x, y, z, "AIR")
        if lvl >= 2:
            g.put(0, 1, 0, "FENCE")
            g.put(0, 2, 0, "LIGHT")
        return g
    return same_for_styles(make)


def plaza_shape():
    def make(style, lvl):
        g = Grid(16, 16, 16)
        clear_above(g, 0, 0, 15, 15, 1, 6)
        for x in range(16):
            for z in range(16):
                g.put(x, 0, z, "PATH" if (x + z) % 3 else "ROAD_EDGE")
        for x in range(5, 11):
            for z in range(5, 11):
                edge = x in (5, 10) or z in (5, 10)
                g.put(x, 1, z, "TRIM" if edge else "minecraft:water")
        g.put(7, 1, 7, "WALL")
        g.put(7, 2, 7, "WALL")
        g.put(7, 3, 7, "MAGIC" if lvl >= 2 else "WALL")
        for (x, z) in ((1, 1), (14, 1), (1, 14), (14, 14)):
            g.put(x, 1, z, "FENCE")
            g.put(x, 2, z, "FENCE")
            g.put(x, 3, z, "LIGHT")
        return g
    return same_for_styles(make)


def decor_lamp():
    def make(style, lvl):
        g = Grid(1, 6, 1)
        g.put(0, 0, 0, "FOUNDATION")
        g.put(0, 1, 0, "WALL")
        g.put(0, 2, 0, "FENCE")
        g.put(0, 3, 0, "FENCE")
        g.put(0, 4, 0, "LIGHT" if lvl < 3 else "MAGIC")
        return g
    return same_for_styles(make)


def decor_banner():
    def make(style, lvl):
        g = Grid(1, 6, 2)
        for y in range(1, 5):
            g.put(0, y, 0, "BEAM")
        g.put(0, 3, 1, "BANNER_WALL[facing=south]")
        g.put(0, 5, 0, "LIGHT")
        return g
    return same_for_styles(make)


def decor_bench():
    def make(style, lvl):
        g = Grid(3, 3, 2)
        for x in range(3):
            g.put(x, 1, 0, stairs("TRIM_STAIRS", "south"))
        g.put(0, 1, 1, "AIR")
        return g
    return same_for_styles(make)


def decor_well():
    def make(style, lvl):
        g = Grid(5, 6, 5)
        for x in range(5):
            for z in range(5):
                edge = x in (0, 4) or z in (0, 4)
                g.put(x, 0, z, "FOUNDATION")
                g.put(x, 1, z, "WALL" if edge else "minecraft:water")
        for (x, z) in ((0, 0), (4, 0), (0, 4), (4, 4)):
            g.put(x, 2, z, "FENCE")
            g.put(x, 3, z, "FENCE")
        for x in range(5):
            for z in range(5):
                g.put(x, 4, z, slab("ROOF_SLAB"))
        return g
    return same_for_styles(make)


def decor_stall():
    def make(style, lvl):
        g = Grid(4, 5, 3)
        for (x, z) in ((0, 0), (3, 0), (0, 2), (3, 2)):
            for y in range(1, 4):
                g.put(x, y, z, "FENCE")
        for x in range(4):
            for z in range(3):
                g.put(x, 4, z, "ACCENT" if (x + z) % 2 else "ACCENT2")
        g.put(1, 1, 2, "minecraft:barrel[facing=up]")
        g.put(2, 1, 2, slab("TRIM_SLAB", "top"))
        return g
    return same_for_styles(make)


def decor_statue():
    def make(style, lvl):
        g = Grid(3, 8, 3)
        for x in range(3):
            for z in range(3):
                g.put(x, 0, z, "TRIM")
        g.put(1, 1, 1, "TRIM")
        for y in range(2, 6):
            g.put(1, y, 1, "STATUE")
        g.put(0, 4, 1, "STATUE")
        g.put(2, 4, 1, "STATUE")
        g.put(1, 6, 1, "MAGIC")
        return g
    return same_for_styles(make)


def decor_hedge():
    def make(style, lvl):
        g = Grid(5, 3, 1)
        for x in range(5):
            g.put(x, 1, 0, "HEDGE")
        return g
    return same_for_styles(make)


def decor_tree():
    def make(style, lvl):
        g = Grid(7, 12, 7)
        h = 6 + lvl
        for y in range(1, h):
            g.put(3, y, 3, "TREE_LOG")
        for x in range(7):
            for z in range(7):
                for y in range(h - 2, h + 2):
                    if (x - 3) ** 2 + (z - 3) ** 2 + (y - h) ** 2 * 1.5 < 10 and g.get(x, y, z) is None:
                        g.put(x, y, z, "TREE_LEAVES")
        return g
    return same_for_styles(make)


def decor_crystals():
    def make(style, lvl):
        g = Grid(3, 4, 3)
        g.put(1, 0, 1, "CRYSTAL_BLOCK")
        g.put(1, 1, 1, "CRYSTAL_BLOCK")
        g.put(1, 2, 1, "CRYSTAL")
        g.put(0, 1, 1, "CRYSTAL")
        g.put(2, 1, 0, "CRYSTAL")
        return g
    return same_for_styles(make)


def decor_garden():
    def make(style, lvl):
        g = Grid(5, 3, 5)
        flowers = ["minecraft:poppy", "minecraft:cornflower", "minecraft:oxeye_daisy", "minecraft:allium", "minecraft:dandelion"]
        for x in range(5):
            for z in range(5):
                edge = x in (0, 4) or z in (0, 4)
                g.put(x, 0, z, "TRIM" if edge else "minecraft:grass_block")
                if not edge:
                    g.put(x, 1, z, flowers[(x * 3 + z) % len(flowers)])
        return g
    return same_for_styles(make)


DECOR = [
    ("lamp_post", "Lamp Post", decor_lamp, 0),
    ("banner_pole", "Banner Pole", decor_banner, 0),
    ("bench", "Bench", decor_bench, 0),
    ("well", "Well", decor_well, 0),
    ("market_stall", "Market Stall", decor_stall, 1),
    ("hedge", "Hedge", decor_hedge, 1),
    ("statue", "Statue", decor_statue, 2),
    ("themed_tree", "Themed Tree", decor_tree, 2),
    ("crystal_cluster", "Crystal Cluster", decor_crystals, 3),
    ("garden", "Garden", decor_garden, 3),
]


# ------------------------------------------------------------------ costs (Draft, all tunable in the JSON files)

def costs(mid, m):
    """Coins and token materials per level. Higher tiers add one Twilight Forest material."""
    tier = m["tier"]
    cells = m.get("cells", (0, 0))
    big = cells[0] * cells[1] >= 2
    if m.get("decor"):
        base = 5 + tier * 5
    elif m["snap"] in ("edge", "corner"):
        base = 10 if mid in ("wall", "road") else 30 + tier * 10
    elif mid == "keep":
        return [{"coins": 0, "materials": {}} for _ in range(3)]
    elif mid == "wonder":
        base = 2500
    elif mid in ("crystal_pylon",):
        base = 40
    else:
        base = (300 + tier * 75) if big else (100 + tier * 25)
    boss_mat = {0: None, 1: "twilightforest:naga_scale", 2: "twilightforest:fiery_ingot",
                3: "twilightforest:carminite", 4: "twilightforest:arctic_fur", 5: "twilightforest:fiery_ingot"}
    out = []
    for lvl in (1, 2, 3):
        mult = lvl
        coins = base * mult
        mats = {}
        if m.get("decor"):
            mats = {"WALL": 4 * lvl}
        elif m["snap"] in ("edge", "corner"):
            mats = {"WALL": 8 * lvl, "BEAM": 2 * lvl}
        else:
            mats = {"WALL": (32 if not big else 64) * lvl, "BEAM": (16 if not big else 32) * lvl, "WINDOW": 8 * lvl}
            t = tier + (1 if lvl >= 2 else 0) + (1 if lvl >= 3 else 0)
            mat = boss_mat.get(min(5, t))
            if mat and t > 0 and m["snap"] == "cell":
                mats[mat] = (2 if not big else 4) * lvl
        if m.get("theme_only") and lvl == 3:
            mats["COMPONENT"] = 4  # the theme workshop's component (kingdom_recipes/workshops.json)
        if mid == "wonder":
            mats.update({"twilightforest:naga_scale": 8, "twilightforest:fiery_ingot": 8, "twilightforest:carminite": 8,
                         "twilightforest:arctic_fur": 8, "COMPONENT": 16})
        out.append({"coins": coins, "materials": mats})
    return out


def main():
    os.makedirs(OUT, exist_ok=True)
    mods = building_set()
    for f in os.listdir(OUT):
        if f.endswith(".json"):
            os.remove(os.path.join(OUT, f))
    order = 0
    for mid, m in mods.items():
        shape = m["shape"]
        first = shape["gable"][0]
        data = {
            "name": m["name"],
            "about": m["about"],
            "snap": m["snap"],
            "order": order,
            "tier": m["tier"],
            "kind": m.get("kind", "decor" if m.get("decor") else ("edge" if m["snap"] in ("edge", "corner") else "building")),
            "size": [first.w, first.d],
            "theme_names": dict(zip(["stone", "dread", "sylvan", "dwarven", "arcane"], m["names"])),
            "costs": costs(mid, m),
            "levels": [],
        }
        if "theme_only" in m:
            data["theme_only"] = m["theme_only"]
        for lvl in range(3):
            level = {}
            g0 = shape["gable"][lvl]
            level["marks"] = g0.marks
            level["npcs"] = g0.npcs
            # identical shapes for every style are stored once as "any"
            encoded = {s: shape[s][lvl].encode() for s in ROOF_STYLES}
            if all(encoded[s] == encoded["gable"] for s in ROOF_STYLES):
                level["shapes"] = {"any": encoded["gable"]}
            else:
                level["shapes"] = encoded
            data["levels"].append(level)
        with open(os.path.join(OUT, mid + ".json"), "w") as fh:
            json.dump(data, fh, separators=(",", ":"))
        order += 1
    print(f"wrote {len(mods)} modules to {os.path.normpath(OUT)}")


if __name__ == "__main__":
    main()
