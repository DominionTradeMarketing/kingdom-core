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
    if style == "hip":
        return roof_hip(g, x0, z0, x1, z1, y)
    return roof_flat(g, x0, z0, x1, z1, y)


def roof_hip(g, x0, z0, x1, z1, y):
    """Four-sided pointed roof for a square tower: it reads as a roof from every side. (A gable on the wall ring's
    corner towers looked like a flat black slab from two sides, play test 2026-12-18.)"""
    xa, za, xb, zb = x0, z0, x1, z1
    yy = y
    while xb - xa >= 2 and zb - za >= 2:
        for x in range(xa, xb + 1):
            for z in range(za, zb + 1):
                edge_x = x in (xa, xb)
                edge_z = z in (za, zb)
                if edge_x and edge_z:
                    g.put(x, yy, z, slab("ROOF_SLAB"))
                elif z == za:
                    g.put(x, yy, z, stairs("ROOF_STAIRS", "south"))
                elif z == zb:
                    g.put(x, yy, z, stairs("ROOF_STAIRS", "north"))
                elif x == xa:
                    g.put(x, yy, z, stairs("ROOF_STAIRS", "east"))
                elif x == xb:
                    g.put(x, yy, z, stairs("ROOF_STAIRS", "west"))
        xa, za, xb, zb = xa + 1, za + 1, xb - 1, zb - 1
        yy += 1
    cx, cz = (x0 + x1) // 2, (z0 + z1) // 2
    g.put(cx, yy, cz, "ROOF")
    g.put(cx, yy + 1, cz, "ROOF")
    g.put(cx, yy + 2, cz, slab("ROOF_SLAB"))
    return yy + 3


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

def tower(g, cx, cz, r, y0, h, style, door_side=None, beam="BEAM", roof_style=None):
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
    return roof(g, roof_style or style, x0, z0, x1, z1, y0 + h + 1)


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


def fur(g, x, y, z, token, keep=()):
    """Furniture: only goes into empty room (AIR), never over walls, doors, ladders or kept spots."""
    if (x, z) in keep or (x, y, z) in keep:
        return
    if g.get(x, y, z) == "AIR":
        g.put(x, y, z, token)


def int_forge(g, x0, z0, x1, z1, lvl, keep=()):
    """Smithy after kingdoms/concept/43 (top left): anvils on stumps, ingot piles, a quench trough, coal and ore
    barrels, a fenced magma pit (level II+), hanging lanterns and a storeroom upstairs."""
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
    # ingot piles and a quench trough along the west wall
    fur(g, x0 + 1, 1, z0 + 3, "minecraft:iron_block", keep)
    fur(g, x0 + 1, 1, z0 + 4, "minecraft:raw_copper_block" if lvl == 1 else "minecraft:copper_block", keep)
    fur(g, x0 + 1, 1, z0 + 5, "minecraft:water_cauldron[level=3]", keep)
    fur(g, x0 + 1, 1, z0 + 6, "minecraft:barrel[facing=up]", keep)
    fur(g, x0 + 1, 2, z0 + 3, "minecraft:heavy_weighted_pressure_plate", keep)
    # a work anvil on a stump in the middle
    fur(g, x0 + 3, 1, z0 + 4, "minecraft:stripped_spruce_log", keep)
    fur(g, x0 + 4, 1, z0 + 4, "minecraft:chipped_anvil[facing=north]", keep)
    if lvl >= 2:
        # magma pit behind iron bars (magma doesn't spread fire like lava)
        px0, pz0 = x1 - 4, z0 + 3
        for x in range(px0, px0 + 4):
            for z in range(pz0, pz0 + 4):
                inner = px0 < x < px0 + 3 and pz0 < z < pz0 + 3
                if inner:
                    g.put(x, 0, z, "minecraft:magma_block")
                    if g.get(x, 1, z) == "AIR":
                        g.put(x, 1, z, "AIR")
                else:
                    fur(g, x, 1, z, "minecraft:iron_bars", keep)
        fur(g, x0 + 2, 1, z0 + 6, "minecraft:coal_block", keep)
        fur(g, x0 + 2, 1, z0 + 5, "minecraft:barrel[facing=up]", keep)
        for (x, z) in ((x0 + 4, z0 + 3), ((x0 + x1) // 2 + 1, z0 + 6)):
            fur(g, x, 4, z, "minecraft:lantern[hanging=true]", keep)
        # storeroom upstairs
        for z in range(z0 + 1, z0 + 4):
            fur(g, x0 + 1, 6, z, "minecraft:barrel[facing=east]", keep)
        fur(g, x0 + 2, 6, z0 + 1, "minecraft:crafting_table", keep)
        fur(g, x0 + 3, 6, z0 + 1, "minecraft:chest[facing=south]", keep)
        fur(g, x0 + 1, 6, z0 + 5, "minecraft:iron_block", keep)
        fur(g, x0 + 1, 7, z0 + 5, "minecraft:chain", keep)
    g.marks["station"] = [x0 + 1, 1, z0 + 1]


def int_apothecary(g, x0, z0, x1, z1, lvl, keep=()):
    """Herb shop after kingdoms/concept/43 (top right): brewing stands, brew pots bubbling over fires, potted herbs on
    barrels, a counter with candles, herbs hanging from the beams and a greenhouse shelf upstairs."""
    for i in range(lvl):
        g.put(x0 + 1 + i * 2, 1, z0 + 1, "minecraft:brewing_stand")
    g.put(x1 - 1, 1, z0 + 1, "minecraft:water_cauldron[level=3]")
    fur(g, x1 - 1, 1, z1 - 1, "minecraft:flower_pot", keep)
    # brew pots over little fires against both side walls
    fur(g, x0 + 1, 1, z0 + 3, "minecraft:campfire[lit=true,signal_fire=false]", keep)
    fur(g, x0 + 1, 2, z0 + 3, "minecraft:water_cauldron[level=2]", keep)
    if lvl >= 2:
        fur(g, x1 - 1, 1, z0 + 3, "minecraft:campfire[lit=true,signal_fire=false]", keep)
        fur(g, x1 - 1, 2, z0 + 3, "minecraft:water_cauldron[level=3]", keep)
    # potted herbs on barrels
    for (x, z, pot) in ((x0 + 1, z1 - 2, "minecraft:potted_red_tulip"), (x0 + 1, z1 - 1, "minecraft:potted_fern"),
                        (x1 - 1, z0 + 5, "minecraft:potted_allium")):
        if g.get(x, 1, z) == "AIR" and (x, z) not in keep:
            g.put(x, 1, z, "minecraft:barrel[facing=up]")
            fur(g, x, 2, z, pot, keep)
    # counter with candles
    for x in (x0 + 2, x0 + 3):
        fur(g, x, 1, z0 + 4, "minecraft:spruce_slab[type=top]", keep)
    fur(g, x0 + 2, 2, z0 + 4, "minecraft:candle[candles=3,lit=true]", keep)
    fur(g, x0 + 3, 2, z0 + 4, "minecraft:decorated_pot", keep)
    fur(g, x1 - 2, 1, z1 - 1, "minecraft:composter", keep)
    # herbs drying from the beams
    for (x, z) in ((x0 + 1, z0 + 1), (x0 + 3, z0 + 3), (x1 - 2, z0 + 2), (x1 - 1, z1 - 2)):
        fur(g, x, 4, z, "minecraft:flowering_azalea_leaves[persistent=true]", keep)
    if lvl >= 2:
        for x in range(x0 + 1, x0 + 4):
            fur(g, x, 6, z0 + 1, "minecraft:barrel[facing=south]", keep)
            fur(g, x, 7, z0 + 1, "minecraft:potted_azure_bluet" if x % 2 else "minecraft:potted_oxeye_daisy", keep)
        fur(g, x0 + 1, 6, z0 + 3, "minecraft:brewing_stand", keep)
        fur(g, x0 + 2, 6, z0 + 3, "minecraft:spruce_slab[type=top]", keep)
        fur(g, x0 + 2, 7, z0 + 3, "minecraft:candle[candles=2,lit=true]", keep)
    g.marks["station"] = [x0 + 1, 1, z0 + 1]


def int_library(g, x0, z0, x1, z1, lvl, keep=()):
    """Library after kingdoms/concept/43 (bottom left): shelves floor to ceiling on every storey, a reading table on a
    red rug with candles and chairs, a lectern, and hanging lanterns under each upper floor."""
    cx, cz = (x0 + x1) // 2, (z0 + z1) // 2
    bases = [1] if lvl == 1 else ([1, 6] if lvl == 2 else [1, 6, 11])
    for i, yb in enumerate(bases):
        for x in range(x0 + 1, x1):
            for y in range(yb, yb + 3):
                fur(g, x, y, z0 + 1, "minecraft:bookshelf", keep)
        for z in range(z0 + 2, z1 - 1):
            for xw, xi in ((x0, x0 + 1), (x1, x1 - 1)):
                if g.get(xw, yb + 1, z) == "WINDOW" or (xi, z1 - 1) == (xi, z):
                    continue
                for y in range(yb, yb + 3):
                    fur(g, xi, y, z, "minecraft:bookshelf", keep)
        # reading table on a rug, chairs on both long sides
        tz = cz + 1
        for x in range(cx - 3, cx + 3):
            for z in range(tz - 2, tz + 3):
                fur(g, x, yb, z, "minecraft:red_carpet", keep)
        for x in range(cx - 2, cx + 2):
            g.put(x, yb, tz, "minecraft:spruce_slab[type=top]") if (x, tz) not in keep else None
            g.put(x, yb, tz - 1, "minecraft:spruce_stairs[facing=north]") if (x, tz - 1) not in keep and x % 2 else None
            g.put(x, yb, tz + 1, "minecraft:spruce_stairs[facing=south]") if (x, tz + 1) not in keep and not x % 2 else None
        fur(g, cx - 2, yb + 1, tz, "minecraft:candle[candles=3,lit=true]", keep)
        fur(g, cx + 1, yb + 1, tz, "minecraft:candle[candles=2,lit=true]", keep)
        if i < len(bases) - 1:
            for x in (cx - 4, cx + 3):
                fur(g, x, yb + 3, cz, "minecraft:lantern[hanging=true]", keep)
    g.put(cx, 1, cz - 1, "minecraft:lectern[facing=south]")
    g.marks["station"] = [cx, 1, cz - 1]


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


def int_hall(g, x0, z0, x1, z1, lvl, keep=()):
    """Feast hall after kingdoms/concept/43 (bottom right): a raised throne under banners on a red runner, feast
    tables with benches, candles and lanterns, barrels and chests along the walls, hides by the hearth."""
    cx = (x0 + x1) // 2
    for z in range(z0 + 3, z1 - 2):
        g.put(cx, 1, z, "CARPET")
        g.put(cx - 2, 1, z, slab("TRIM_SLAB", "top"))
        g.put(cx + 2, 1, z, slab("TRIM_SLAB", "top"))
    # dais and throne
    for x in range(cx - 2, cx + 3):
        for z in (z0 + 1, z0 + 2):
            fur(g, x, 1, z, slab("TRIM_SLAB"), keep)
    g.put(cx, 1, z0 + 1, "ACCENT")
    g.put(cx, 2, z0 + 1, stairs("TRIM_STAIRS", "south"))
    for x in (cx - 2, cx + 2):
        if g.get(x, 3, z0) not in ("WINDOW", "AIR", None):
            fur(g, x, 3, z0 + 1, "BANNER_WALL[facing=south]", keep)
    # barrels, chests and hides along the walls
    for z in range(z0 + 4, z1 - 3, 4):
        fur(g, x0 + 1, 1, z, "minecraft:barrel[facing=up]", keep)
        fur(g, x1 - 1, 1, z, "minecraft:chest[facing=west]" if lvl >= 2 else "minecraft:barrel[facing=up]", keep)
    for (x, z) in ((x1 - 4, z0 + 2), (x1 - 2, z0 + 2), (x1 - 3, z0 + 3)):
        fur(g, x, 1, z, "minecraft:brown_carpet", keep)
    g.marks["station"] = [cx, 1, z0 + 2]


def hall_tables(g, x0, z0, x1, z1, lvl, keep=()):
    """Long feast tables either side of the runner, with benches, candles and lanterns."""
    cx = (x0 + x1) // 2
    for z in range(z0 + 5, z1 - 3):
        for x, bench, face in ((cx - 4, cx - 5, "west"), (cx + 5, cx + 6, "east")):
            g.put(x, 1, z, "minecraft:spruce_slab[type=top]" if lvl == 1 else slab("TRIM_SLAB", "top"))
            if (z - z0) % 4 == 1:
                fur(g, x, 2, z, "minecraft:lantern" if (z - z0) % 8 == 1 else "minecraft:candle[candles=3,lit=true]", keep)
            fur(g, bench, 1, z, stairs("TRIM_STAIRS", face), keep)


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


KEEP_LEVELS = 6  # one Keep level per kingdom tier: Camp, Outpost, Keep, Castle, Citadel, Crown


def keep_shape():
    """The Keep, after the person's Gemini concept (kingdoms/concept/06-keep-levels.png). One level per kingdom tier,
    so every tier-up visibly grows it (play test 2026-12-18: Outpost changed nothing):
    1 Camp (palisade, timber hall, wooden watchtower), 2 Outpost (second watchtower, timber gate with banners, lamps),
    3 Keep (stone curtain wall, crenellated corner towers, square keep), 4 Castle (higher walls, gate towers,
    three-storey keep), 5 Citadel (tall walls, roofed corner towers, tall roofed keep), 6 Crown (crystal pylons at
    the corners, a royal band on the keep, a carpet from the gate to the door)."""
    def make(style, lvl):
        stage = {1: 1, 2: 1, 3: 2, 4: 2, 5: 3, 6: 3}[lvl]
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
        if stage == 1:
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
            # timber hall: 7 x 7 inside, so there's room to walk round the Heart (play test 2026-12-18: the old
            # 5 x 4 hall was all Heart plinth and felt like a shaft)
            x0, z0, x1, z1 = 3, 2, 11, 10
            floor(g, x0, z0, x1, z1, 0, "FOUNDATION")
            floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
            walls(g, x0, z0, x1, z1, 1, 5, wall="WALL2", beam="BEAM", door_at=7)
            band(g, x0, z0, x1, z1, 6, "BEAM")
            roof(g, style, x0, z0, x1, z1, 7)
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
            g.put(10, 1, 11, "minecraft:barrel[facing=up]")
            g.put(9, 1, 11, "minecraft:barrel[facing=up]")
            if lvl == 1:
                g.put(4, 1, 11, "minecraft:campfire[lit=true,signal_fire=false]")
            else:
                # Outpost: a second watchtower to the south-west
                for (x, z) in ((2, 11), (4, 11), (2, 13), (4, 13)):
                    for y in range(1, 7):
                        g.put(x, y, z, "PALISADE")
                for y in range(1, 7):
                    g.put(3, y, 11, "PALISADE")
                    g.put(3, y, 12, "LADDER[facing=south]")
                floor(g, 2, 11, 4, 13, 7, "FLOOR")
                g.put(3, 7, 12, "LADDER[facing=south]")
                for x in range(2, 5):
                    for z in range(11, 14):
                        if (x in (2, 4) or z in (11, 13)) and not (x == 3 and z == 11):
                            g.put(x, 8, z, "FENCE")
                g.put(2, 9, 13, "FENCE")
                g.put(2, 10, 13, "ACCENT")
                g.put(3, 8, 11, "LIGHT")
                # a timber gate: tall posts, a lintel and the clan's banners
                for x in (5, 9):
                    for y in range(1, 6):
                        g.put(x, y, 14, "PALISADE")
                    g.put(x, 6, 14, "SPIKE")
                    g.put(x, 4, 15, "BANNER_WALL[facing=south]")
                    g.put(x, 1, 15, "LIGHT")
                for x in range(6, 9):
                    g.put(x, 5, 14, "BEAM")
                # lamp posts by the hall door
                for x in (5, 9):
                    g.put(x, 1, 12, "FENCE")
                    g.put(x, 2, 12, "LIGHT")
        else:
            wall_h = {3: 4, 4: 5, 5: 6, 6: 6}[lvl]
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
            tower_h = wall_h + 3 if stage == 2 else wall_h + 5
            for (cx, cz) in ((2, 2), (13, 2), (2, 13), (13, 13)):
                if stage == 2:
                    walls(g, cx - 1, cz - 1, cx + 1, cz + 1, 1, tower_h, beam="TRIM", windows=False)
                    battlement(g, cx - 1, cz - 1, cx + 1, cz + 1, tower_h + 1, "WALL")
                    g.put(cx, tower_h + 1, cz, "FLOOR")
                else:
                    tower(g, cx, cz, 1, 1, tower_h, style, beam="TRIM")
                    g.put(cx, tower_h - 1, cz + 2 if cz < 8 else cz - 2, "BANNER_WALL[facing=south]" if cz < 8 else "BANNER_WALL[facing=north]")
            # the keep itself: 5 x 5 inside (the old 3 x 3 was filled by the Heart's plinth)
            x0, z0, x1, z1 = 4, 3, 10, 9
            floor(g, x0 - 1, z0 - 1, x1 + 1, z1 + 1, 0, "FOUNDATION")
            floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
            storeys = {3: 2, 4: 3, 5: 4, 6: 4}[lvl]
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
            if stage == 2:
                floor(g, x0, z0, x1, z1, y, "TRIM")
                battlement(g, x0, z0, x1, z1, y, "WALL")
                g.put(7, y + 1, 6, "FENCE")
                g.put(7, y + 2, 6, "ACCENT")
            else:
                # the Crown's keep wears a royal band under its roof
                band(g, x0, z0, x1, z1, y, "ACCENT" if lvl == 6 else "TRIM")
                roof(g, style, x0, z0, x1, z1, y + 1)
                g.put(x0 + 1, y - 2, z1 + 1, "BANNER_WALL[facing=south]")
                g.put(x1 - 1, y - 2, z1 + 1, "BANNER_WALL[facing=south]")
                for (mx, mz) in ((0, 0), (15, 0), (0, 15), (15, 15)):
                    if lvl == 6:
                        # Crown: crystal pylons at the four corners
                        for yy in range(1, 5):
                            g.put(mx, yy, mz, "TRIM")
                        g.put(mx, 5, mz, "CRYSTAL_BLOCK")
                        g.put(mx, 6, mz, "CRYSTAL_BLOCK")
                        g.put(mx, 7, mz, "MAGIC")
                    else:
                        g.put(mx, 1, mz, "FENCE")
                        g.put(mx, 2, mz, "MAGIC")
            if lvl >= 4:
                # gate towers either side of the portcullis
                gh = wall_h + 2
                for gx in (5, 9):
                    for gz in (13, 14):
                        for yy in range(1, gh + 1):
                            g.put(gx, yy, gz, "WALL" if yy < gh else "TRIM")
                    g.put(gx, gh + 1, 14, "WALL")
                    g.put(gx, gh - 1, 15, "BANNER_WALL[facing=south]")
            if lvl == 6:
                # a royal carpet from the gate to the keep door
                for z in range(10, 14):
                    g.put(7, 1, z, "CARPET")
                # glowing crystal spires on the keep and every corner tower roof
                for (cx, cz) in ((7, 6), (2, 2), (13, 2), (2, 13), (13, 13)):
                    top = max([yy for yy in range(g.h) if g.get(cx, yy, cz) not in (None, "AIR")], default=0)
                    g.put(cx, top + 1, cz, "TRIM")
                    g.put(cx, top + 2, cz, "CRYSTAL_BLOCK")
                    g.put(cx, top + 3, cz, "MAGIC")
            # courtyard: a well and lanterns
            g.put(11, 1, 6, "FENCE")
            g.put(11, 2, 6, "LIGHT")
            g.put(3, 1, 6, "FENCE")
            g.put(3, 2, 6, "LIGHT")
            g.put(11, 1, 10, "minecraft:barrel[facing=up]")
            g.put(3, 1, 10, "minecraft:smithing_table" if stage >= 3 else "minecraft:crafting_table")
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
        g.npcs["steward"] = [8, 1, 7] if stage > 1 else [9, 1, 7]
        g.npcs["worker"] = [6, 1, 7]
        return g
    return {s: [make(s, lvl) for lvl in range(1, KEEP_LEVELS + 1)] for s in ROOF_STYLES}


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
        g.npcs["worker"] = [dx, 1, z0 + 3]
        int_forge(g, x0, z0, x1, z1, lvl, {(dx, z0 + 3), (dx, z1 - 1), (dx, z1 - 2), (x1 - 1, z1 - 1)})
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
        g.npcs["worker"] = [7, 1, 5]
        int_apothecary(g, x0, z0, x1, z1, lvl, {(7, 5), (7, 8), (7, 7), (6, 8), (8, 8), (x1 - 1, z1 - 1)})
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
            g.npcs["worker"] = [14, 1, 6]
            int_library(g, x0, z0, x1, z1, lvl, {(14, 6), (15, 8), (15, 7)})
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
        g.npcs["worker"] = [13, 1, 6]
        int_library(g, x0, z0, x1, z1, lvl, {(13, 6), (15, 10), (15, 9), (14, 10), (16, 10), (x1 - 1, z1 - 1)})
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


# ---- round 4 art (project files kingdoms/concept/32-34): theme workshops, everyday buildings, walls

def striped_tent(g, x0, z0, x1, z1, a="minecraft:blue_wool", b="minecraft:yellow_wool"):
    """A round-ish pavilion: striped cloth walls, a stepped cone top and a flag pole."""
    cx, cz = (x0 + x1) / 2, (z0 + z1) / 2
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            for y in range(1, 4):
                g.put(x, y, z, (a if (x + z) % 2 else b) if edge else "AIR")
    g.put(int(cx), 1, z1, "AIR")
    g.put(int(cx), 2, z1, "AIR")
    for k, y in enumerate(range(4, 7)):
        for x in range(x0 + k, x1 - k + 1):
            for z in range(z0 + k, z1 - k + 1):
                g.put(x, y, z, a if (x + z + y) % 2 else b)
    g.put(int(cx), 7, int(cz), "minecraft:oak_fence")
    g.put(int(cx), 8, int(cz), "minecraft:red_wool")


def bunting(g, x0, x1, y, z, colors=("minecraft:red_wool", "minecraft:yellow_wool", "minecraft:blue_wool")):
    for i, x in enumerate(range(x0, x1 + 1)):
        g.put(x, y, z, colors[i % len(colors)] if i % 2 == 0 else "minecraft:oak_fence")


def stand(g, x0, x1, z_front, facing, base=None, roof_y=6):
    """Spectator stand: three rising rows of seats along x, facing the lane, with a slab roof on posts."""
    step = 1 if facing == "north" else -1
    for i in range(3):
        z = z_front + step * i
        for x in range(x0, x1 + 1):
            for y in range(1, i + 1):
                g.put(x, y, z, base or "minecraft:spruce_planks")
            g.put(x, i + 1, z, f"minecraft:spruce_stairs[facing={'south' if facing == 'north' else 'north'},half=bottom]")
    zb = z_front + step * 3
    for x in (x0, x1):
        for y in range(1, roof_y):
            g.put(x, y, zb, "minecraft:spruce_log")
            g.put(x, y, z_front - step, "minecraft:spruce_fence")
    for x in range(x0 - 1, x1 + 2):
        for z in range(min(z_front - step, zb), max(z_front - step, zb) + 1):
            g.put(x, roof_y, z, "minecraft:spruce_slab[type=bottom]")


def jousting_shape():
    """Stone signature workshop (art 32 row 1): I lane with a striped tent and racks, II wooden stands with bunting,
    III stone stands, a royal box with flags and a stone arch over the lane."""
    def make(style, lvl):
        g = Grid(16, 32, 16)
        plot(g, clear=10)
        for x in range(0, 16):
            for z in range(6, 10):
                g.put(x, 0, z, "minecraft:coarse_dirt" if (x + z) % 3 else "minecraft:dirt_path")
        for x in range(2, 14):
            g.put(x, 1, 7, "minecraft:oak_fence")       # the tilt barrier between riders
            g.put(x, 2, 7, "minecraft:red_wool" if x % 2 else "minecraft:white_wool") if lvl >= 2 else None
        for x in range(0, 16):
            for z in (5, 10):
                g.put(x, 1, z, "minecraft:oak_fence")
        for z in (5, 10):
            g.put(0, 1, z, "AIR")
            g.put(15, 1, z, "AIR")
        g.put(7, 1, 10, "AIR")
        g.put(8, 1, 10, "AIR")
        if lvl == 1:
            striped_tent(g, 1, 0, 5, 4)
            for x in (9, 10, 11):
                g.put(x, 1, 2, "minecraft:oak_fence")
                g.put(x, 2, 2, "minecraft:iron_bars")
            g.put(12, 1, 2, "minecraft:grindstone[face=floor,facing=north]")
            g.put(13, 1, 2, "minecraft:hay_block")
            g.put(13, 1, 3, "minecraft:barrel[facing=up]")
            for (x, z) in ((2, 12), (6, 13), (11, 13)):
                g.put(x, 1, z, "minecraft:spruce_slab[type=bottom]")
            g.put(14, 1, 13, "minecraft:target")
        else:
            base = "minecraft:stone_bricks" if lvl == 3 else None
            stand(g, 1, 6, 11, "north", base)
            stand(g, 9, 14, 11, "north", base)
            stand(g, 1, 5, 4, "south", base)
            bunting(g, 0, 15, 6 if lvl == 2 else 7, 5)
            g.put(12, 1, 2, "minecraft:grindstone[face=floor,facing=north]")
            g.put(12, 1, 1, "minecraft:smithing_table")
            g.put(14, 1, 1, "minecraft:hay_block")
            if lvl == 2:
                for x in range(9, 15):
                    g.put(x, 1, 3, "minecraft:oak_fence")
                g.put(10, 1, 2, "minecraft:barrel[facing=up]")
        if lvl == 3:
            # royal box: raised dark oak loge with a red carpet, a roof and flags
            for x in range(8, 15):
                for z in range(0, 5):
                    edge = x in (8, 14) or z in (0, 4)
                    g.put(x, 1, z, "minecraft:stone_bricks")
                    g.put(x, 2, z, "minecraft:dark_oak_planks")
                    g.put(x, 3, z, "minecraft:dark_oak_fence" if edge and z == 4 else ("minecraft:dark_oak_planks" if edge else "minecraft:red_carpet"))
            for (x, z) in ((8, 0), (14, 0), (8, 4), (14, 4)):
                for y in range(3, 7):
                    g.put(x, y, z, "minecraft:dark_oak_log")
            for x in range(7, 16):
                for z in range(0, 6):
                    g.put(x, 7, z, "minecraft:dark_oak_slab[type=bottom]")
            g.put(11, 4, 1, "minecraft:dark_oak_stairs[facing=south,half=bottom]")
            for (x, c) in ((8, "minecraft:blue_wool"), (11, "minecraft:yellow_wool"), (14, "minecraft:red_wool")):
                g.put(x, 8, 0, "minecraft:oak_fence")
                g.put(x, 9, 0, "minecraft:oak_fence")
                g.put(x, 9, 1, c)
            g.put(12, 1, 2, "AIR")
            g.put(12, 1, 1, "AIR")
            g.put(14, 1, 1, "AIR")
            g.put(7, 1, 2, "minecraft:smithing_table")
            g.put(7, 1, 3, "minecraft:grindstone[face=floor,facing=north]")
            # stone arch over the lane end
            for z in (5, 10):
                for y in range(1, 6):
                    g.put(15, y, z, "minecraft:stone_bricks")
            for z in range(5, 11):
                g.put(15, 6, z, "minecraft:stone_bricks")
                g.put(15, 7, z, "minecraft:stone_brick_wall" if z % 2 else "AIR")
            g.put(15, 5, 6, "minecraft:stone_brick_stairs[facing=south,half=top]")
            g.put(15, 5, 9, "minecraft:stone_brick_stairs[facing=north,half=top]")
            g.put(15, 4, 5, "minecraft:lantern")
        g.npcs["worker"] = [8, 1, 8]
        g.marks["station"] = [12, 1, 2] if lvl < 3 else [7, 1, 2]
        return g
    return same_for_styles(make)


def bone_rib(g, x, z0, z1, y0, h, role="minecraft:bone_block"):
    """A bone arch across z0..z1 at x: two legs and a pointed top."""
    for y in range(y0, y0 + h):
        g.put(x, y, z0, role)
        g.put(x, y, z1, role)
    mid = (z0 + z1) / 2
    for z in range(z0, z1 + 1):
        d = abs(z - mid)
        top = y0 + h + int((mid - z0 - d) * 0.8)
        g.put(x, top, z, role)
        if d < 1:
            g.put(x, top + 1, z, role)


def bone_crypt_shape():
    """Dread signature workshop (art 32 row 2): I fenced pit with soul-fire pillars, II bone-ribbed mausoleum with a
    skull front, III bigger ribs, a blackstone spire with soul fire on top and gargoyles."""
    def make(style, lvl):
        g = Grid(16, 40, 16)
        plot(g, clear=12)
        for x in range(1, 15):
            for z in range(1, 15):
                g.put(x, 0, z, "minecraft:polished_blackstone" if (x + z) % 2 else "minecraft:blackstone")
        if lvl == 1:
            for x in range(3, 13):
                for z in range(3, 13):
                    edge = x in (3, 12) or z in (3, 12)
                    g.put(x, 0, z, "minecraft:polished_blackstone_bricks" if edge else "minecraft:soul_soil")
                    if edge:
                        g.put(x, 1, z, "minecraft:polished_blackstone_brick_wall" if (x + z) % 3 == 0 else "minecraft:iron_bars")
            g.put(7, 1, 12, "AIR")
            g.put(8, 1, 12, "AIR")
            for (x, z) in ((2, 2), (13, 2), (2, 13), (13, 13)):
                g.put(x, 1, z, "minecraft:bone_block")
                g.put(x, 2, z, "minecraft:bone_block")
                g.put(x, 3, z, "minecraft:soul_lantern")
            for (x, z) in ((5, 5), (10, 9)):
                g.put(x, 1, z, "minecraft:polished_blackstone_slab[type=bottom]")
            g.put(7, 1, 7, "minecraft:cauldron")
            g.put(8, 1, 8, "minecraft:soul_campfire[lit=true]")
            g.put(10, 1, 5, "minecraft:skeleton_skull[rotation=8]")
            g.marks["station"] = [7, 1, 7]
        else:
            h = 3 if lvl == 2 else 5
            z0, z1 = 3, 12
            xs = range(3, 13, 2) if lvl == 2 else range(2, 14, 2)
            for x in xs:
                bone_rib(g, x, z0, z1, 1, h)
            # crimson panels between the ribs make the roof
            for x in range(min(xs), max(xs) + 1):
                if x in xs:
                    continue
                for z in range(z0, z1 + 1):
                    d = abs(z - (z0 + z1) / 2)
                    top = 1 + h + int(((z1 - z0) / 2 - d) * 0.8)
                    g.put(x, top, z, "minecraft:nether_wart_block" if lvl == 2 else "minecraft:crimson_planks")
                for y in range(1, h):
                    g.put(x, y, z0, "minecraft:polished_blackstone_bricks")
                    g.put(x, y, z1, "minecraft:polished_blackstone_bricks")
            # skull front on the -x end, doorway on the +z side
            fx = min(xs)
            for z in range(z0, z1 + 1):
                for y in range(1, h + 3):
                    if g.get(fx, y, z) is None:
                        g.put(fx, y, z, "minecraft:bone_block")
            g.put(fx, h, 6, "minecraft:coal_block")
            g.put(fx, h, 9, "minecraft:coal_block")
            g.put(fx, h - 1, 7, "minecraft:coal_block")
            g.put(fx, h - 1, 8, "minecraft:coal_block")
            mid = (min(xs) + max(xs)) // 2
            g.put(mid + 1, 1, z1, "AIR")
            g.put(mid + 1, 2, z1, "AIR")
            g.put(mid + 1, 1, z1 + 1, "minecraft:soul_campfire[lit=true]")
            g.put(mid - 1, 1, z1 + 1, "minecraft:cauldron")
            g.put(mid, 1, 7, "minecraft:lectern[facing=south]")
            g.put(mid + 2, 1, 6, "minecraft:soul_lantern")
            g.marks["station"] = [mid, 1, 7]
            if lvl == 3:
                # blackstone spire at the back end with soul fire on top
                sx = max(xs) + 1
                for y in range(1, 15):
                    w = 2 if y < 9 else 1
                    for z in range(7 - w, 9 + w):
                        g.put(sx, y, z, "minecraft:polished_blackstone_bricks")
                        if sx + 1 < 16:
                            g.put(sx + 1, y, z, "minecraft:polished_blackstone_bricks" if y < 12 else "AIR")
                g.put(sx, 15, 7, "minecraft:obsidian")
                g.put(sx, 15, 8, "minecraft:obsidian")
                g.put(sx, 16, 7, "minecraft:soul_campfire[lit=true]")
                g.put(sx, 16, 8, "minecraft:soul_campfire[lit=true]")
                for z in (5, 10):
                    g.put(sx, 12, z, "minecraft:chain")
                    g.put(sx, 11, z, "minecraft:soul_lantern[hanging=true]")
                # gargoyles at the corners
                for (x, z) in ((1, 1), (1, 14), (14, 1), (14, 14)):
                    g.put(x, 1, z, "minecraft:polished_blackstone")
                    g.put(x, 2, z, "minecraft:polished_blackstone_wall")
                    g.put(x, 3, z, "minecraft:wither_skeleton_skull[rotation=8]")
        g.npcs["worker"] = [6, 1, 14]
        return g
    return same_for_styles(make)


def moonwell_shape():
    """Sylvan signature workshop (art 32 row 3): I mossy rock spring with a little waterfall, II white arches with
    hanging lanterns round a pool, III a glowing pool under white-leaved trees."""
    def make(style, lvl):
        g = Grid(16, 40, 16)
        plot(g, clear=12)
        rnd = random.Random(77 + lvl)
        for x in range(16):
            for z in range(16):
                if rnd.random() < 0.18:
                    g.put(x, 1, z, rnd.choice(["minecraft:dandelion", "minecraft:poppy", "minecraft:azure_bluet",
                                               "minecraft:cornflower", "minecraft:short_grass", "minecraft:oxeye_daisy"]))
        cx, cz = 7.5, 7.5
        pool_r = 3.2 if lvl == 1 else 3.6
        for x in range(16):
            for z in range(16):
                d = math.hypot(x - cx, z - cz)
                if d <= pool_r:
                    if lvl == 3:
                        # glowing pool: lantern floor with water over it, a raised rim
                        g.put(x, 0, z, "minecraft:sea_lantern")
                        g.put(x, 1, z, "minecraft:water")
                    else:
                        g.put(x, 0, z, "minecraft:water")
                        g.put(x, 1, z, "AIR")
                elif d <= pool_r + 1.2:
                    g.put(x, 0, z, "minecraft:mossy_stone_bricks" if lvl > 1 else "minecraft:mossy_cobblestone")
                    if lvl == 3:
                        g.put(x, 1, z, "minecraft:quartz_slab[type=bottom]")
                    elif lvl == 2:
                        g.put(x, 1, z, "AIR")
        if lvl == 1:
            # rock pile at the back with a small waterfall into the pool
            for (x, z, h) in ((6, 2, 4), (7, 2, 5), (8, 2, 5), (9, 2, 4), (5, 3, 2), (10, 3, 3), (6, 3, 3), (9, 3, 3), (4, 2, 2), (11, 2, 2)):
                for y in range(1, h + 1):
                    g.put(x, y, z, "minecraft:mossy_cobblestone" if (x + y) % 2 else "minecraft:stone")
                g.put(x, h + 1, z, "minecraft:moss_carpet")
            g.put(7, 5, 3, "minecraft:water")
            g.put(8, 5, 3, "minecraft:water")
            for x in range(0, 16):
                for z in (0, 15):
                    if x % 5 != 2:
                        g.put(x, 1, z, "minecraft:oak_fence")
            g.put(12, 1, 12, "minecraft:water_cauldron[level=3]")
            g.marks["station"] = [12, 1, 12]
        else:
            # white arches around the pool
            ring = [(7, 2), (12, 7), (7, 13), (2, 7)] if lvl == 2 else [(5, 2), (10, 2), (13, 5), (13, 10), (10, 13), (5, 13), (2, 10), (2, 5)]
            for (x, z) in ring:
                along_x = z in (2, 13)
                for k in (-1, 1):
                    px_, pz = (x + k * 1, z) if along_x else (x, z + k * 1)
                    for y in range(1, 5):
                        g.put(px_, y, pz, "minecraft:calcite" if y < 4 else "minecraft:quartz_block")
                g.put(x, 5, z, "minecraft:quartz_block")
                g.put(x, 4, z, "minecraft:lantern[hanging=true]")
                if lvl == 2:
                    g.put(x, 6, z, "minecraft:azalea_leaves[persistent=true]")
                for k in (-1, 1):
                    px_, pz = (x + k, z) if along_x else (x, z + k)
                    g.put(px_, 5, pz, "minecraft:quartz_stairs[facing=%s,half=bottom]" % (("east" if k < 0 else "west") if along_x else ("south" if k < 0 else "north")))

            g.put(7, 1, 14, "minecraft:water_cauldron[level=3]")
            g.put(8, 1, 14, "minecraft:brewing_stand")
            g.marks["station"] = [7, 1, 14]
            if lvl == 3:
                # white trees at the corners, light shaft in the middle
                for (tx, tz) in ((1, 1), (14, 1), (1, 14), (14, 14)):
                    for y in range(1, 7):
                        g.put(tx, y, tz, "minecraft:birch_log")
                    for dx in range(-2, 3):
                        for dz in range(-2, 3):
                            for y in (6, 7, 8):
                                reach = 3 if y < 8 else 1
                                trunk = (dx, dz) == (0, 0) and y == 6
                                if abs(dx) + abs(dz) <= reach and not trunk:
                                    g.put(tx + dx, y, tz + dz, "minecraft:white_wool" if (dx + dz + y) % 3 == 0 else "minecraft:birch_leaves[persistent=true]")
                    g.put(tx, 5, tz + (1 if tz < 8 else -1), "minecraft:lantern[hanging=true]")
                g.put(7, 1, 7, "minecraft:end_rod[facing=up]")
                g.put(8, 1, 8, "minecraft:end_rod[facing=up]")
        g.npcs["worker"] = [10, 1, 14]
        return g
    return same_for_styles(make)


def mine_shaft_shape():
    """Dwarven signature workshop (art 32 row 4): I mine mouth in a rock hill with a timber headframe and a cart
    track, II a copper-and-brick lift tower with carts, III a brick foundry with smokestacks and a water wheel."""
    def make(style, lvl):
        g = Grid(16, 40, 16)
        plot(g, clear=14)
        for x in range(16):
            for z in range(16):
                g.put(x, 0, z, "minecraft:coarse_dirt" if (x * 7 + z) % 4 else "minecraft:gravel")
        # cart track from the mine to the front
        for z in range(6, 16):
            g.put(4, 1, z, "minecraft:rail[shape=north_south]")
        if lvl == 1:
            # rock hill with a timber-framed mouth
            for x in range(0, 9):
                for z in range(0, 6):
                    h = 6 - abs(x - 4) // 2 - (5 - z) // 3
                    for y in range(1, max(2, h)):
                        g.put(x, y, z, "minecraft:cobblestone" if (x + y + z) % 3 else "minecraft:andesite")
            for y in range(1, 4):
                for z in range(2, 6):
                    g.put(3, y, z, "AIR")
                    g.put(4, y, z, "AIR")
                    g.put(5, y, z, "AIR")
            for y in range(1, 4):
                g.put(2, y, 5, "minecraft:spruce_log")
                g.put(6, y, 5, "minecraft:spruce_log")
            for x in range(2, 7):
                g.put(x, 4, 5, "minecraft:spruce_log[axis=x]")
            for z in range(2, 6):
                g.put(4, 1, z, "minecraft:rail[shape=north_south]")
            # timber headframe tower
            for (x, z) in ((10, 3), (13, 3), (10, 6), (13, 6)):
                for y in range(1, 9):
                    g.put(x, y, z, "minecraft:spruce_log")
            for x in range(10, 14):
                for z in range(3, 7):
                    g.put(x, 9, z, "minecraft:spruce_planks" if x in (10, 13) or z in (3, 6) else "minecraft:spruce_slab[type=bottom]")
            for x in range(9, 15):
                for z in range(2, 8):
                    if x in (9, 14) or z in (2, 7):
                        g.put(x, 10, z, "minecraft:spruce_slab[type=bottom]")
            g.put(11, 8, 4, "minecraft:chain")
            g.put(11, 7, 4, "minecraft:chain")
            g.put(11, 6, 4, "minecraft:barrel[facing=up]")
            for y in range(1, 9):
                g.put(13, y, 7, "minecraft:ladder[facing=south]")
            g.put(12, 1, 10, "minecraft:anvil[facing=east]")
            g.put(13, 1, 10, "minecraft:lantern")
            g.put(6, 1, 9, "minecraft:barrel[facing=up]")
            g.marks["station"] = [12, 1, 10]
        else:
            brick = "minecraft:bricks"
            # lift tower over the shaft: copper corners, brick walls, a wheel at the top
            h = 10 if lvl == 2 else 12
            tx0, tz0, tx1, tz1 = (2, 1, 7, 6)
            for y in range(1, h + 1):
                for x in range(tx0, tx1 + 1):
                    for z in range(tz0, tz1 + 1):
                        corner = x in (tx0, tx1) and z in (tz0, tz1)
                        edge = x in (tx0, tx1) or z in (tz0, tz1)
                        if corner:
                            g.put(x, y, z, "minecraft:waxed_cut_copper" if lvl == 2 else "minecraft:polished_deepslate")
                        elif edge:
                            g.put(x, y, z, brick if y % 4 else "minecraft:waxed_cut_copper")
                        else:
                            g.put(x, y, z, "AIR")
            for y in range(1, 4):
                g.put(4, y, tz1, "AIR")
                g.put(5, y, tz1, "AIR")
            for z in range(tz0 + 1, tz1 + 1):
                g.put(4, 1, z, "minecraft:rail[shape=north_south]")
            for x in range(tx0, tx1 + 1):
                for z in range(tz0, tz1 + 1):
                    g.put(x, h + 1, z, "minecraft:waxed_cut_copper_slab[type=bottom]")
            g.put(tx1 + 1, h + 1, 3, "minecraft:spruce_log[axis=x]")      # wheel axle
            for (dy, dz) in ((-1, 0), (1, 0), (0, -1), (0, 1), (-1, -1), (1, 1), (1, -1), (-1, 1)):
                g.put(tx1 + 1, h + 1 + dy * 2, 3 + dz * 2, "minecraft:spruce_planks")
            for y in range(1, h):
                g.put(tx0 + 1, y, tz0 + 1, "minecraft:ladder[facing=south]")
            # timber gantry and stairs to the side
            for x in range(9, 15):
                g.put(x, 4, 4, "minecraft:spruce_planks")
                g.put(x, 5, 3, "minecraft:spruce_fence")
            for (x, y) in ((14, 1), (13, 2), (12, 3)):
                g.put(x, y, 5, "minecraft:spruce_stairs[facing=west,half=bottom]")
            for (x, z) in ((9, 4), (14, 4)):
                for y in range(1, 4):
                    g.put(x, y, z, "minecraft:spruce_log")
            g.put(10, 1, 9, "minecraft:blast_furnace[facing=south,lit=true]")
            g.put(11, 1, 9, "minecraft:anvil[facing=east]")
            g.put(12, 1, 9, "minecraft:barrel[facing=up]")
            g.marks["station"] = [11, 1, 9]
            if lvl == 3:
                # foundry: brick hall with two smokestacks and a water wheel on the side
                fx0, fz0, fx1, fz1 = 9, 7, 15, 13
                for y in range(1, 6):
                    for x in range(fx0, fx1 + 1):
                        for z in range(fz0, fz1 + 1):
                            edge = x in (fx0, fx1) or z in (fz0, fz1)
                            g.put(x, y, z, (brick if y < 5 else "minecraft:polished_deepslate") if edge else "AIR")
                for x in range(fx0, fx1 + 1):
                    for z in range(fz0, fz1 + 1):
                        g.put(x, 6, z, "minecraft:deepslate_tile_slab[type=bottom]")
                g.put(11, 1, fz1, "AIR")
                g.put(11, 2, fz1, "AIR")
                g.put(12, 2, 14, "minecraft:lantern")
                for sx in (10, 14):
                    for y in range(6, 13):
                        g.put(sx, y, 8, brick if y % 3 else "minecraft:waxed_cut_copper")
                    g.put(sx, 13, 8, "minecraft:campfire[lit=true,signal_fire=true]")
                g.put(10, 1, 9, "AIR")
                g.put(11, 1, 9, "AIR")
                g.put(12, 1, 9, "AIR")
                g.put(10, 1, 10, "minecraft:blast_furnace[facing=east,lit=true]")
                g.put(10, 1, 11, "minecraft:blast_furnace[facing=east,lit=true]")
                g.put(13, 1, 10, "minecraft:anvil[facing=east]")
                g.put(13, 1, 11, "minecraft:lava_cauldron")
                g.marks["station"] = [13, 1, 10]
                # water wheel on the front-left with a sluice
                for y in range(1, 8):
                    for z in range(9, 16):
                        d = math.hypot(y - 4, z - 12)
                        if 2.4 <= d <= 3.4:
                            g.put(7, y, z, "minecraft:spruce_planks")
                        elif d < 1:
                            g.put(7, y, z, "minecraft:spruce_log[axis=x]")
                for z in range(9, 16):
                    g.put(6, 0, z, "minecraft:water")
                    g.put(6, 1, z, "AIR")
        g.npcs["worker"] = [6, 1, 10]
        return g
    return same_for_styles(make)


def rune_circle_shape():
    """Arcane signature workshop (art 32 row 5): I a ring of standing stones, II a stepped dais with candles and
    floating rune blocks, III a glowing purpur floor with a hovering ring of runes and crystal lanterns."""
    def make(style, lvl):
        g = Grid(16, 40, 16)
        plot(g, clear=14)
        cx, cz = 7.5, 7.5
        if lvl == 1:
            for x in range(16):
                for z in range(16):
                    if math.hypot(x - cx, z - cz) < 7:
                        g.put(x, 0, z, "minecraft:podzol" if (x + z) % 3 else "minecraft:coarse_dirt")
            stones = [(3, 3, 3), (7, 1, 2), (12, 3, 4), (14, 7, 2), (12, 12, 3), (7, 14, 2), (3, 12, 4), (1, 7, 3), (10, 5, 2), (5, 10, 2)]
            for i, (x, z, h) in enumerate(stones):
                for y in range(1, h + 1):
                    g.put(x, y, z, "minecraft:purpur_pillar" if i % 2 else "minecraft:end_stone_bricks")
                if i % 3 == 0:
                    g.put(x, h + 1, z, "minecraft:amethyst_cluster[facing=up]")
            g.put(8, 1, 8, "minecraft:enchanting_table")
            g.marks["station"] = [8, 1, 8]
        else:
            # dais: two steps of polished deepslate, a ring of candle pillars, floating rune blocks
            for x in range(16):
                for z in range(16):
                    d = max(abs(x - cx), abs(z - cz))
                    if d <= 6.5:
                        g.put(x, 0, z, "minecraft:polished_deepslate" if lvl == 2 else "minecraft:purpur_block")
                    if d <= 4.5:
                        g.put(x, 1, z, "minecraft:deepslate_tiles" if lvl == 2 else "minecraft:purpur_block")
                    if lvl == 3 and d <= 4.5 and 2.5 <= math.hypot(x - cx, z - cz) <= 3.5:
                        g.put(x, 1, z, "minecraft:purple_stained_glass")
                        g.put(x, 0, z, "minecraft:sea_lantern")
                    if lvl == 3 and d > 6.5:
                        g.put(x, 0, z, "minecraft:amethyst_block" if (x + z) % 4 == 0 else "minecraft:purpur_block")
            for (x, z) in ((2, 2), (13, 2), (2, 13), (13, 13)):
                h = 2 if lvl == 2 else 4
                for y in range(1, h + 1):
                    g.put(x, y, z, "minecraft:end_stone_bricks" if lvl == 2 else "minecraft:purpur_pillar")
                if lvl == 2:
                    g.put(x, h + 1, z, "minecraft:purple_candle[candles=3,lit=true]")
                else:
                    g.put(x, h + 1, z, "minecraft:end_rod[facing=up]")
                    g.put(x, h + 2, z, "minecraft:amethyst_block")
                    g.put(x, h + 3, z, "minecraft:amethyst_cluster[facing=up]")
            g.put(8, 2, 8, "minecraft:enchanting_table")
            g.put(7, 2, 8, "minecraft:lectern[facing=east]")
            g.marks["station"] = [8, 2, 8]
            if lvl == 2:
                for (x, y, z) in ((5, 5, 5), (10, 6, 5), (8, 7, 10), (4, 6, 10), (11, 5, 11)):
                    g.put(x, y, z, "minecraft:chiseled_deepslate")
                g.put(8, 5, 8, "minecraft:amethyst_block")
            else:
                # hovering rune ring and an inner ring above it
                for a in range(0, 360, 15):
                    x = round(cx + 6 * math.cos(math.radians(a)))
                    z = round(cz + 6 * math.sin(math.radians(a)))
                    g.put(x, 9, z, "minecraft:purpur_block" if (a // 15) % 3 else "minecraft:amethyst_block")
                for a in range(0, 360, 30):
                    x = round(cx + 3 * math.cos(math.radians(a)))
                    z = round(cz + 3 * math.sin(math.radians(a)))
                    g.put(x, 11, z, "minecraft:chiseled_deepslate" if (a // 30) % 2 else "minecraft:purpur_pillar")
                g.put(8, 7, 8, "minecraft:amethyst_block")
                g.put(8, 8, 8, "minecraft:end_rod[facing=up]")
        g.npcs["worker"] = [8, 1 if lvl == 1 else 2, 11]
        return g
    return same_for_styles(make)


# -- everyday buildings (themed by palette)

def windmill(g, x0, z0, h, style):
    """A 3x3 mill tower with a cap and four sails on the front (+z) face."""
    for y in range(1, h + 1):
        for x in range(x0, x0 + 3):
            for z in range(z0, z0 + 3):
                edge = x in (x0, x0 + 2) or z in (z0, z0 + 2)
                g.put(x, y, z, ("BEAM" if (x in (x0, x0 + 2) and z in (z0, z0 + 2)) else "WALL2") if edge else "AIR")
    door(g, x0 + 1, 1, z0 + 2)
    roof(g, style, x0, z0, x0 + 2, z0 + 2, h + 1)
    hx, hy, hz = x0 + 1, h - 1, z0 + 3
    g.put(hx, hy, hz, "BEAM")
    for k in range(1, 5):
        for (dx, dy) in ((k, k), (-k, -k), (k, -k), (-k, k)):
            tok = "minecraft:white_wool" if k > 1 else "FENCE"
            g.put(hx + dx, hy + dy, hz, tok)


def farm_shape():
    """Farm (art 33 row 1): I fields and a small shed with a trough, II barn, windmill and fenced fields with hay,
    III a walled farmstead with barn, windmill and fields inside."""
    def make(style, lvl):
        g = Grid(16, 40, 16)
        plot(g, clear=10)
        crops = ["minecraft:wheat[age=7]", "minecraft:carrots[age=7]", "minecraft:potatoes[age=7]", "minecraft:beetroots[age=3]"]

        def field(px, pz, w, d, i):
            for x in range(px, px + w):
                for z in range(pz, pz + d):
                    g.put(x, 0, z, "minecraft:farmland[moisture=7]")
                    g.put(x, 1, z, crops[i % len(crops)])
            mx, mz = px + w // 2, pz + d // 2
            g.put(mx, 0, mz, "minecraft:water")
            g.put(mx, 1, mz, "AIR")

        if lvl == 1:
            field(1, 8, 6, 6, 0)
            field(8, 10, 5, 5, 1)
            # shed: posts, two walls, a lean-to roof, a trough
            x0, z0, x1, z1 = 8, 1, 13, 6
            floor(g, x0, z0, x1, z1, 0, "FLOOR")
            for x in range(x0, x1 + 1):
                for y in range(1, 4):
                    g.put(x, y, z0, "WALL2")
            for z in range(z0, z1 + 1):
                for y in range(1, 4):
                    g.put(x1, y, z, "WALL2")
            for (x, z) in ((x0, z1), (x1, z1), (x0, z0), (x1, z0)):
                for y in range(1, 4):
                    g.put(x, y, z, "BEAM")
            for x in range(x0 - 1, x1 + 2):
                for i, z in enumerate(range(z0 - 1, z1 + 2)):
                    g.put(x, 4 if i < 4 else 3, z, slab("ROOF_SLAB", "bottom" if i < 4 else "top"))
            g.put(9, 1, 2, "minecraft:hay_block")
            g.put(10, 1, 2, "minecraft:barrel[facing=up]")
            g.put(12, 1, 3, "minecraft:composter")
            g.put(14, 1, 8, "minecraft:water_cauldron[level=3]")
            g.put(3, 1, 3, "minecraft:hay_block")
            g.put(3, 2, 3, "minecraft:hay_block")
            g.put(4, 1, 4, "minecraft:barrel[facing=up]")
            g.npcs["worker"] = [10, 1, 5]
            g.marks["station"] = [12, 1, 3]
            return g
        if lvl == 2:
            field(1, 9, 6, 5, 0)
            field(8, 9, 6, 5, 1)
            for x in range(0, 16):
                for z in (8, 15):
                    g.put(x, 1, z, "FENCE")
            for z in range(8, 16):
                g.put(0, 1, z, "FENCE")
                g.put(15, 1, z, "FENCE")
            g.put(7, 1, 15, "minecraft:oak_fence_gate[facing=south]")
            # barn
            x0, z0, x1, z1 = 1, 1, 8, 6
            floor(g, x0, z0, x1, z1, 0, "FLOOR")
            walls(g, x0, z0, x1, z1, 1, 4, wall="WALL2", windows=False, door_at=4)
            band(g, x0, z0, x1, z1, 5, "BEAM")
            roof(g, style, x0, z0, x1, z1, 6)
            g.put(3, 1, 2, "minecraft:hay_block")
            g.put(6, 1, 2, "minecraft:composter")
            windmill(g, 11, 1, 8, style)
            for (x, z) in ((9, 6), (10, 6), (9, 5)):
                g.put(x, 1, z, "minecraft:hay_block")
            g.npcs["worker"] = [5, 1, 4]
            g.marks["station"] = [6, 1, 2]
            return g
        # III walled farmstead
        for x in range(16):
            for z in range(16):
                if x in (0, 15) or z in (0, 15):
                    g.put(x, 0, z, "FOUNDATION")
                    for y in (1, 2):
                        g.put(x, y, z, "WALL")
                    if (x + z) % 2 == 0:
                        g.put(x, 3, z, "WALL")
        for x in (7, 8):
            for y in (1, 2, 3):
                g.put(x, y, 15, "AIR")
        for (x, z) in ((0, 0), (15, 0), (0, 15), (15, 15)):
            g.put(x, 3, z, "WALL")
            g.put(x, 4, z, "LIGHT")
        field(2, 9, 4, 5, 0)
        field(10, 9, 4, 5, 2)
        x0, z0, x1, z1 = 5, 1, 11, 6
        floor(g, x0, z0, x1, z1, 0, "FLOOR")
        walls(g, x0, z0, x1, z1, 1, 4, wall="WALL", door_at=8)
        walls(g, x0, z0, x1, z1, 5, 3, wall="WALL2", windows=False)
        floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 5, "FLOOR")
        band(g, x0, z0, x1, z1, 5, "BEAM")
        roof(g, style, x0, z0, x1, z1, 8)
        g.put(x1 - 1, 5, z0 + 1, "AIR")
        for y in range(1, 6):
            g.put(x1 - 1, y, z0 + 1, "LADDER[facing=south]")
        g.put(6, 1, 2, "minecraft:composter")
        g.put(7, 1, 2, "minecraft:hay_block")
        windmill(g, 1, 1, 9, style)
        for (x, z) in ((13, 2), (13, 3), (12, 2)):
            g.put(x, 1, z, "minecraft:hay_block")
        g.put(13, 1, 5, "minecraft:water_cauldron[level=3]")
        g.npcs["worker"] = [8, 1, 8]
        g.marks["station"] = [6, 1, 2]
        return g
    return same_for_styles(make)


def lumber_shape():
    """Lumber Yard (art 33 row 2): I log pile, saw horse and an open shed, II an open sawmill with a crane and a
    water channel, III a big two-storey mill with a water wheel, a crane and plank stacks."""
    def make(style, lvl):
        g = Grid(16, 40, 16)
        plot(g, clear=12)
        for x in range(16):
            for z in range(16):
                g.put(x, 0, z, "PATH" if (x * 3 + z) % 5 else "minecraft:coarse_dirt")

        def logs(x0, z0, n, h):
            for x in range(x0, x0 + n):
                for y in range(1, h + 1):
                    for z in (z0, z0 + 1):
                        g.put(x, y, z, "minecraft:spruce_log[axis=x]" if y < h or x % 2 else "minecraft:oak_log[axis=x]")

        def planks(x0, z0):
            for x in range(x0, x0 + 3):
                for z in range(z0, z0 + 2):
                    g.put(x, 1, z, "minecraft:spruce_slab[type=top]" if (x + z) % 2 else "minecraft:oak_planks")
                    g.put(x, 2, z, "minecraft:oak_slab[type=bottom]")

        if lvl == 1:
            logs(1, 3, 5, 2)
            g.put(5, 1, 7, "minecraft:oak_fence")
            g.put(6, 1, 7, "minecraft:oak_slab[type=top]")
            g.put(7, 1, 7, "minecraft:oak_fence")
            g.put(6, 1, 8, "minecraft:grindstone[face=floor,facing=north]")
            # open shed on posts
            for (x, z) in ((9, 1), (14, 1), (9, 6), (14, 6)):
                for y in range(1, 4):
                    g.put(x, y, z, "BEAM")
            for x in range(8, 16):
                for z in range(0, 8):
                    g.put(x, 4, z, slab("ROOF_SLAB"))
            planks(10, 2)
            g.put(13, 1, 4, "minecraft:barrel[facing=up]")
            for x in range(0, 16):
                if x % 4 != 1:
                    g.put(x, 1, 15, "FENCE")
            for z in range(10, 16):
                g.put(0, 1, z, "FENCE")
                g.put(15, 1, z, "FENCE")
            g.put(4, 1, 12, "minecraft:lantern")
            g.npcs["worker"] = [7, 1, 9]
            g.marks["station"] = [6, 1, 8]
            return g
        x0, z0, x1, z1 = (1, 1, 10, 7) if lvl == 2 else (1, 1, 11, 8)
        floor(g, x0, z0, x1, z1, 0, "FLOOR")
        if lvl == 2:
            for x in range(x0, x1 + 1, 3):
                for z in (z0, z1):
                    for y in range(1, 5):
                        g.put(x, y, z, "BEAM")
            for x in range(x0, x1 + 1):
                for y in range(1, 5):
                    g.put(x, y, z0, "WALL2") if x % 3 != 1 else None
            band(g, x0, z0, x1, z1, 5, "BEAM")
            roof(g, style, x0, z0, x1, z1, 6)
        else:
            walls(g, x0, z0, x1, z1, 1, 5, wall="WALL", door_at=6)
            for x in range(x0 + 2, x1, 3):
                for y in range(2, 5):
                    g.put(x, y, z1, "AIR")
            walls(g, x0, z0, x1, z1, 6, 4, wall="WALL2")
            floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 6, "FLOOR")
            band(g, x0, z0, x1, z1, 6, "BEAM")
            g.put(x1 - 1, 6, z0 + 1, "AIR")
            for y in range(1, 7):
                g.put(x1 - 1, y, z0 + 1, "LADDER[facing=south]")
            roof(g, style, x0, z0, x1, z1, 10)
            # water wheel on the left side
            for y in range(0, 8):
                for z in range(1, 9):
                    d = math.hypot(y - 3.5, z - 4.5)
                    if 2.6 <= d <= 3.6:
                        g.put(0, y, z, "minecraft:spruce_planks")
                    elif d < 1:
                        g.put(0, y, z, "minecraft:spruce_log[axis=x]")
        # saw bench inside, water channel along the front
        g.put(4, 1, 4, "minecraft:stonecutter[facing=south]")
        g.put(5, 1, 4, "minecraft:spruce_log[axis=x]")
        g.put(6, 1, 4, "minecraft:spruce_log[axis=x]")
        g.put(7, 1, 4, "minecraft:grindstone[face=floor,facing=north]")
        for x in range(0, x1 + 1):
            g.put(x, 0, z1 + 1, "minecraft:water")
            g.put(x, 1, z1 + 1, "AIR")
        # crane: a post with an arm and a hanging log bundle
        cx = 13
        for y in range(1, 9):
            g.put(cx, y, 3, "BEAM")
        for x in range(cx - 3, cx + 2):
            g.put(x, 9, 3, "BEAM")
        g.put(cx - 3, 8, 3, "minecraft:chain")
        g.put(cx - 3, 7, 3, "minecraft:chain")
        g.put(cx - 3, 6, 3, "minecraft:spruce_log[axis=x]") if lvl == 2 else g.put(cx - 3, 6, 3, "minecraft:chain")
        logs(11, 11, 4, 2)
        planks(2, 12)
        planks(6, 12)
        g.put(14, 1, 7, "minecraft:barrel[facing=up]")
        g.put(cx, 3, 4, "LIGHT_WALL")
        g.npcs["worker"] = [5, 1, 5]
        g.marks["station"] = [7, 1, 4]
        return g
    return same_for_styles(make)


def chapel_shape():
    """Chapel (art 33 row 3): I roadside shrine under a timber roof with benches, II small stone chapel with a bell
    gable and a fenced yard, III a spired chapel with a tall front tower, buttresses and coloured windows."""
    def make(style, lvl):
        g = Grid(16, 48, 16)
        plot(g, clear=12)
        for z in range(10, 16):
            g.put(7, 0, z, "PATH")
            g.put(8, 0, z, "PATH")
        if lvl == 1:
            x0, z0, x1, z1 = 4, 3, 11, 9
            floor(g, x0, z0, x1, z1, 0, "FOUNDATION")
            for x in range(x0 + 1, x1):
                for z in range(z0 + 1, z1):
                    g.put(x, 1, z, slab("TRIM_SLAB"))
            for (x, z) in ((x0, z0), (x1, z0), (x0, z1), (x1, z1)):
                for y in range(1, 5):
                    g.put(x, y, z, "BEAM")
            for x in range(x0 - 1, x1 + 2):
                for z in range(z0 - 1, z1 + 2):
                    g.put(x, 5, z, slab("ROOF_SLAB"))
            for x in range(x0, x1 + 1):
                g.put(x, 5, (z0 + z1) // 2, "ROOF")
            g.put(7, 2, 4, "minecraft:chiseled_stone_bricks")
            g.put(8, 2, 4, "minecraft:chiseled_stone_bricks")
            g.put(7, 3, 4, "minecraft:candle[candles=3,lit=true]")
            g.put(8, 3, 4, "minecraft:candle[candles=2,lit=true]")
            g.put(7, 4, 6, "minecraft:lantern[hanging=true]")
            for (x, z) in ((5, 11), (6, 11), (10, 11), (11, 11), (5, 13), (6, 13)):
                g.put(x, 1, z, stairs("TRIM_STAIRS", "south"))
            g.put(9, 2, 5, "minecraft:lectern[facing=south]")
            g.npcs["worker"] = [6, 2, 6]
            g.marks["station"] = [9, 2, 5]
            return g
        if lvl == 2:
            x0, z0, x1, z1 = 4, 1, 11, 11
            floor(g, x0, z0, x1, z1, 0, "FOUNDATION")
            floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
            walls(g, x0, z0, x1, z1, 1, 5, wall="WALL", door_at=7)
            band(g, x0, z0, x1, z1, 6, "TRIM")
            roof(g, style, x0, z0, x1, z1, 7)
            # bell gable over the door
            for y in range(7, 12):
                for x in (6, 9):
                    g.put(x, y, z1, "WALL")
            for x in range(6, 10):
                g.put(x, 12, z1, "WALL")
            g.put(7, 11, z1, "minecraft:bell[attachment=ceiling,facing=south]")
            g.put(8, 13, z1, "TRIM")
            # porch roof
            for x in range(6, 10):
                g.put(x, 4, z1 + 1, stairs("ROOF_STAIRS", "north"))
            for z in range(12, 16):
                for x in (2, 13):
                    g.put(x, 1, z, "BARS")
            for x in range(2, 14):
                if x not in (7, 8):
                    g.put(x, 1, 15, "BARS")
        else:
            x0, z0, x1, z1 = 3, 1, 12, 10
            floor(g, x0, z0, x1, z1, 0, "FOUNDATION")
            floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
            walls(g, x0, z0, x1, z1, 1, 7, wall="WALL", windows=False)
            for z in range(z0 + 2, z1 - 1, 2):
                for y in (2, 3, 4, 5):
                    g.put(x0, y, z, "minecraft:purple_stained_glass" if y < 5 else "minecraft:yellow_stained_glass")
                    g.put(x1, y, z, "minecraft:purple_stained_glass" if y < 5 else "minecraft:yellow_stained_glass")
                # buttresses
                g.put(x0 - 1, 1, z - 1, "WALL")
                g.put(x0 - 1, 2, z - 1, "WALL")
                g.put(x0 - 1, 3, z - 1, stairs("TRIM_STAIRS", "east"))
                g.put(x1 + 1, 1, z - 1, "WALL")
                g.put(x1 + 1, 2, z - 1, "WALL")
                g.put(x1 + 1, 3, z - 1, stairs("TRIM_STAIRS", "west"))
            band(g, x0, z0, x1, z1, 8, "TRIM")
            roof(g, style, x0, z0, x1, z1, 9)
            # front tower with a spire roof whatever the theme (the art's tall steeple)
            tx0, tz0, tx1, tz1 = 6, z1 + 1, 9, 14
            walls(g, tx0, tz0, tx1, tz1, 1, 13, wall="WALL", windows=False)
            floor(g, tx0, tz0, tx1, tz1, 0, "FOUNDATION")
            door(g, 7, 1, tz1)
            g.put(8, 1, tz1, "DOOR[facing=south,half=lower,hinge=right]")
            g.put(8, 2, tz1, "DOOR[facing=south,half=upper,hinge=right]")
            for x in (7, 8):
                g.put(x, 1, z1, "AIR")
                g.put(x, 2, z1, "AIR")
            for x in (7, 8):
                g.put(x, 6, tz1, "minecraft:purple_stained_glass")
                g.put(x, 11, tz1, "AIR")
                g.put(x, 11, tz0, "AIR")
            g.put(7, 12, 12, "minecraft:bell[attachment=ceiling,facing=south]")
            band(g, tx0, tz0, tx1, tz1, 14, "TRIM")
            roof_spire(g, tx0, tz0, tx1, tz1, 15)
        int_chapel(g, x0, z0, x1, z1, lvl)
        g.put(7, 1, z0 + 2, "minecraft:lectern[facing=south]")
        g.npcs["worker"] = [8, 1, z0 + 3]
        g.marks["station"] = [7, 1, z0 + 2]
        return g
    return same_for_styles(make)


def treasury_shape():
    """Treasury (art 33 row 4): I a squat strongbox house with barred windows and a chest out front, II a vault
    house with small roofed corner turrets and a barred gate, III a fortified treasury with gold trim and towers."""
    def make(style, lvl):
        g = Grid(16, 40, 16)
        plot(g, clear=12)
        for z in range(11, 16):
            g.put(7, 0, z, "PATH")
            g.put(8, 0, z, "PATH")
        if lvl == 1:
            x0, z0, x1, z1 = 4, 3, 11, 10
        elif lvl == 2:
            x0, z0, x1, z1 = 3, 2, 12, 11
        else:
            x0, z0, x1, z1 = 2, 1, 13, 12
        h = 5 if lvl == 1 else 6
        floor(g, x0, z0, x1, z1, 0, "FOUNDATION")
        floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
        walls(g, x0, z0, x1, z1, 1, h, wall="WALL", beam="WALL", windows=False, door_at=7)
        for x in range(x0 + 2, x1 - 1, 3):
            g.put(x, 3, z1, "BARS")
            g.put(x, 3, z0, "BARS")
        for z in range(z0 + 2, z1 - 1, 3):
            g.put(x0, 3, z, "BARS")
            g.put(x1, 3, z, "BARS")
        floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, h + 1, "WALL2")
        battlement(g, x0, z0, x1, z1, h + 1, "WALL")
        if lvl == 1:
            g.put(9, 1, z1 + 1, "minecraft:chest[facing=south]")
            g.put(5, 1, z1 + 1, "minecraft:barrel[facing=up]")
        if lvl >= 2:
            # iron gate in front of the door
            for x in (6, 7, 8):
                g.put(x, 1, z1 + 2, "BARS") if x != 7 else None
            g.put(7, 3, z1, "BARS")
            corners = ((x0, z0), (x1, z0), (x0, z1), (x1, z1))
            for (cx, cz) in corners:
                th = h + (3 if lvl == 2 else 5)
                for y in range(1, th + 1):
                    for dx in (-1, 0, 1):
                        for dz in (-1, 0, 1):
                            if g.inb(cx + dx, y, cz + dz):
                                g.put(cx + dx, y, cz + dz, "WALL" if (dx, dz) != (0, 0) or y < th else "FLOOR")
                if lvl == 2:
                    # little timber roofs on the turrets
                    for dx in (-1, 0, 1):
                        for dz in (-1, 0, 1):
                            g.put(cx + dx, th + 1, cz + dz, "ROOF" if (dx, dz) == (0, 0) else slab("ROOF_SLAB"))
                else:
                    battlement(g, cx - 1, cz - 1, cx + 1, cz + 1, th, "WALL")
                    g.put(cx, th + 1, cz, "LIGHT")
        if lvl == 3:
            # gold trim band and a portcullis door
            band(g, x0, z0, x1, z1, h - 1, "minecraft:gold_block")
            for x in range(x0 + 2, x1, 4):
                g.put(x, h + 1, z1, "minecraft:gold_block")
            for x in (6, 8):
                g.put(x, 1, z1, "AIR")
                g.put(x, 2, z1, "AIR")
                g.put(x, 3, z1, "BARS")
            g.put(6, 1, z1, "BARS")
            g.put(8, 1, z1, "BARS")
            g.put(6, 2, z1, "BARS")
            g.put(8, 2, z1, "BARS")
            for x in (x0 + 2, x1 - 2):
                g.put(x, 4, z1 + 1, "BANNER_WALL[facing=south]")
        int_treasury(g, x0, z0, x1, z1, lvl)
        g.npcs["worker"] = [7, 1, z0 + 2]
        return g
    return same_for_styles(make)


# -- walls, gates and towers per theme (art 34): same footprints, theme-specific tops and details

def wall_top(g, x0, x1, z0, z1, h, style, lvl):
    """The parapet over a wall top (y = h + 1) in the theme's look."""
    for x in range(x0, x1 + 1):
        if style == "gable":       # stone: crenels, timber hoarding brackets under them at III
            for z in (z0, z1):
                if x % 2 == 0:
                    g.put(x, h + 1, z, "WALL")
        elif style == "spire":     # dread: spikes and pointed merlons
            for z in (z0, z1):
                g.put(x, h + 1, z, "WALL" if x % 3 == 0 else "BARS")
                if x % 3 == 0:
                    g.put(x, h + 2, z, "SPIKE")
                    if lvl == 3:
                        g.put(x, h + 3, z, "BARS")
        elif style == "curve":     # sylvan: a pale balustrade
            for z in (z0, z1):
                g.put(x, h + 1, z, "TRIM" if x % 4 == 0 else "FENCE")
        elif style == "flat":      # dwarven: chunky copper crenels
            for z in (z0, z1):
                g.put(x, h + 1, z, "TRIM" if x % 3 != 2 else "AIR")
        else:                      # arcane: purpur merlons crowned with crystals
            for z in (z0, z1):
                g.put(x, h + 1, z, "TRIM" if x % 2 == 0 else "AIR")
                if x % 2 == 0 and x % 4 == 0:
                    g.put(x, h + 2, z, "minecraft:amethyst_cluster[facing=up]")


def wall_face(g, x, h, z, style, lvl, out_dir):
    """Details on one face block column of a wall (z is the face row)."""
    if style == "gable":
        if lvl == 3 and x % 5 == 2:
            g.put(x, h - 1, z, "WINDOW")       # arrow slits
    elif style == "spire":
        if x % 5 == 2:
            g.put(x, 3, z, "MAGIC")
    elif style == "curve":
        if (x * 7 + z) % 5 in (0, 1):
            g.put(x, 2 + (x % 3), z, "HEDGE")
        if x % 5 == 2:
            g.put(x, h - 1, z, "TRIM")
    elif style == "flat":
        if x % 5 == 2:
            for y in range(2, h - 1):
                g.put(x, y, z, "TRIM")
    else:
        if x % 5 == 2:
            g.put(x, 3, z, "WINDOW")
            g.put(x, 4, z, "WINDOW")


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
            g.put(x, h + 1, 1, "AIR")
            g.put(x, h, 1, "FLOOR")
            for z in (0, 2):
                wall_face(g, x, h, z, style, lvl, z)
        wall_top(g, 0, 15, 0, 2, h, style, lvl)
        for x in (0, 15):
            for z in range(3):
                g.put(x, h + 1, z, "WALL")
            g.put(x, h + 2, 1, "LIGHT")
        if style == "flat" and lvl == 3:
            for x in (5, 10):
                for y in range(h + 1, h + 4):
                    g.put(x, y, 1, "CHIMNEY")
                g.put(x, h + 4, 1, "SMOKE")
        if lvl == 3:
            for x in (4, 11):
                g.put(x, h - 3, 0, "BANNER_WALL[facing=north]")
                g.put(x, h - 3, 2, "BANNER_WALL[facing=south]")
            g.put(8, h + 1, 1, "MAGIC")
        return g
    return same_for_styles(make)


def gate_tower_top(g, x0, x1, z0, z1, h, style):
    """The top of a gatehouse tower per theme."""
    if style == "spire":
        battlement(g, x0, z0, x1, z1, h + 1, "WALL")
        for (x, z) in ((x0, z0), (x1, z0), (x0, z1), (x1, z1)):
            for y in range(h + 2, h + 5):
                g.put(x, y, z, "WALL")
            g.put(x, h + 5, z, "SPIKE")
        g.put((x0 + x1) // 2, h + 2, (z0 + z1) // 2, "SPIKE")
        g.put((x0 + x1) // 2, h + 3, (z0 + z1) // 2, "SPIKE")
    elif style == "dome":
        battlement(g, x0, z0, x1, z1, h + 1, "TRIM")
        cx, cz = (x0 + x1) // 2, (z0 + z1) // 2
        g.put(cx, h + 2, cz, "CRYSTAL_BLOCK")
        g.put(cx, h + 3, cz, "minecraft:amethyst_cluster[facing=up]")
    elif style == "curve":
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if x in (x0, x1) or z in (z0, z1):
                    g.put(x, h + 1, z, "TRIM" if (x + z) % 2 == 0 else "FENCE")
    elif style == "flat":
        battlement(g, x0, z0, x1, z1, h + 1, "TRIM")
        for y in range(h + 2, h + 6):
            g.put(x0 + 1, y, z0 + 1, "CHIMNEY")
        g.put(x0 + 1, h + 6, z0 + 1, "SMOKE")
    else:
        battlement(g, x0, z0, x1, z1, h + 1, "WALL")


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
            floor(g, side[0] + 1, 1, side[1] - 1, 5, h, "FLOOR")
            for y in range(1, h):
                g.put(side[0] + 1, y, 1, "LADDER[facing=south]")
            g.put(side[0] + 1, h, 1, "LADDER[facing=south]")
            for z in (0, 6):
                g.put((side[0] + side[1]) // 2, h - 3, z, "WINDOW")
                g.put((side[0] + side[1]) // 2, h - 4, z, "WINDOW")
            if lvl >= 2:
                gate_tower_top(g, side[0], side[1], 0, 6, h, style)
            else:
                roof(g, style, side[0], 0, side[1], 6, h + 1)
        # arch over the gate: pointed for dread and arcane, round elsewhere
        for x in range(6, 10):
            for z in range(7):
                g.put(x, 0, z, "PATH")
                for y in range(1, 6):
                    g.put(x, y, z, "AIR")
                for y in range(6, h + 1):
                    g.put(x, y, z, "WALL")
            g.put(x, 5, 0, "BARS")
            g.put(x, 5, 6, "BARS")
            if lvl >= 2:
                g.put(x, 4, 6, "BARS")
        for z in range(7):
            g.put(6, 5, z, "TRIM")
            g.put(9, 5, z, "TRIM")
        # walkway across the top
        for x in range(6, 10):
            for z in range(1, 6):
                g.put(x, h + 1, z, "AIR")
        for x in range(6, 10):
            for z in (0, 6):
                if x % 2 == 0:
                    g.put(x, h + 1, z, "TRIM" if style in ("curve", "flat", "dome") else "WALL")
        g.put(5, 3, 6, "LIGHT_WALL")
        g.put(10, 3, 6, "LIGHT_WALL")
        # theme touches on the front face
        if style == "spire":
            g.put(4, 2, 6, "MAGIC")
            g.put(11, 2, 6, "MAGIC")
        elif style == "curve":
            for (x, y) in ((1, 3), (2, 5), (4, 7), (11, 4), (13, 6), (14, 2)):
                g.put(x, y, 6, "HEDGE")
        elif style == "flat":
            for x in (2, 13):
                for y in range(2, h - 1):
                    g.put(x, y, 6, "TRIM")
        elif style == "dome":
            for x in (2, 13):
                g.put(x, 4, 6, "WINDOW")
                g.put(x, 5, 6, "WINDOW")
        if lvl == 3:
            g.put(7, 8, 6, "BANNER_WALL[facing=south]")
            g.put(8, 8, 6, "BANNER_WALL[facing=south]")
        g.marks["gate"] = [7, 1, 3]
        return g
    return same_for_styles(make)


def corner_tower_shape():
    def make(style, lvl):
        g = Grid(7, 48, 7)
        for x in range(7):
            for z in range(7):
                g.put(x, 0, z, "FOUNDATION")
        # about twice the wall beside it (walls are 4, 7, 10 high), not three times
        h = 4 + lvl * 3
        top = tower(g, 3, 3, 3, 1, h, style, roof_style="hip" if style == "gable" else None)
        door(g, 3, 1, 6)
        if style == "spire":
            # spiky crown and a hanging chain with a soul lantern
            for (x, z) in ((0, 0), (6, 0), (0, 6), (6, 6)):
                g.put(x, h + 2, z, "SPIKE")
            g.put(6, h - 1, 3, "BARS")
            g.put(6, h - 2, 3, "LIGHT")
        elif style == "curve":
            for (x, y, z) in ((0, 3, 2), (6, 5, 4), (2, 7, 6), (4, 2, 0)):
                g.put(x, y, z, "HEDGE")
        elif style == "flat":
            for y in range(h + 1, h + 4):
                g.put(5, y, 1, "CHIMNEY")
            g.put(5, h + 4, 1, "SMOKE")
            for z in range(7):
                g.put(0, h - 2, z, "TRIM")
                g.put(6, h - 2, z, "TRIM")
        elif style == "dome":
            g.put(3, top + 1, 3, "CRYSTAL_BLOCK")
            g.put(3, top + 2, 3, "minecraft:amethyst_cluster[facing=up]")
        if lvl >= 3:
            g.put(3, h + 1, 3, "MAGIC")
        g.marks["station"] = [3, 1, 3]
        return g
    return same_for_styles(make)


SIGNATURE_SHAPES = {"jousting_lists": jousting_shape, "bone_crypt": bone_crypt_shape, "moonwell": moonwell_shape,
                    "mine_shaft": mine_shaft_shape, "rune_circle": rune_circle_shape}


# ---- round 5 art (project files kingdoms/concept/37 and 39): waystone, training grounds, trading post, great hall

def waystone_shape():
    """Waystone (art 37 row 1): I a carved standing stone with a glowing rune on a plinth, II a stone plaza ringed by
    pillars with a light beam up the middle, III a stepped portal plaza under arches with floating rune stones."""
    def make(style, lvl):
        g = Grid(16, 48, 16)
        plot(g, clear=16)
        cx, cz = 7.5, 7.5
        if lvl == 1:
            for x in range(5, 11):
                for z in range(5, 11):
                    g.put(x, 0, z, "FOUNDATION")
            for x in range(6, 10):
                for z in range(6, 10):
                    g.put(x, 1, z, slab("TRIM_SLAB"))
            for y in range(1, 6):
                for (x, z) in ((7, 7), (8, 7), (7, 8), (8, 8)):
                    g.put(x, y, z, "WALL" if y < 5 else "TRIM")
            g.put(7, 3, 9, "MAGIC")          # the rune glows on the front
            g.put(8, 2, 9, "MAGIC")
            for (x, z) in ((5, 5), (10, 10), (10, 5), (5, 10)):
                g.put(x, 1, z, "LIGHT")
            g.marks["station"] = [7, 1, 10]
            g.npcs["worker"] = [10, 1, 11]
            return g
        # a stone plaza with steps on the front and round paving rings
        r_out = 6.5 if lvl == 2 else 7.5
        for x in range(16):
            for z in range(16):
                d = math.hypot(x - cx, z - cz)
                if max(abs(x - cx), abs(z - cz)) <= r_out:
                    g.put(x, 0, z, "FOUNDATION" if int(d) % 3 else "FLOOR")
                    if lvl == 3 and d <= 4.6:
                        g.put(x, 1, z, slab("TRIM_SLAB"))
                    if lvl == 3 and 2.5 <= d <= 3.3:
                        g.put(x, 0, z, "MAGIC")
        for x in range(6, 10):
            g.put(x, 0, 15, stairs("TRIM_STAIRS", "north"))
        # the beam: a light column in the middle
        g.put(7, 1 if lvl == 2 else 2, 7, "MAGIC")
        g.put(8, 1 if lvl == 2 else 2, 8, "MAGIC")
        for y in range(2 if lvl == 2 else 3, 14 + lvl * 4):
            g.put(7, y, 7, "BEAM_LIFT")
        if lvl == 2:
            # pillars: four tall in the middle ring, four short at the corners
            for (x, z, h) in ((5, 5, 5), (10, 5, 5), (5, 10, 5), (10, 10, 5), (2, 2, 4), (13, 2, 4), (2, 13, 4), (13, 13, 4)):
                for y in range(1, h + 1):
                    g.put(x, y, z, "WALL")
                g.put(x, h + 1, z, "TRIM")
                g.put(x, 2, z + (1 if z < 8 else -1), "MAGIC")
        else:
            # four arches over the plaza and floating rune stones round the beam
            for (ax, az, along_x) in ((7, 1, True), (7, 14, True), (1, 7, False), (14, 7, False)):
                for k in (-3, 3):
                    px_, pz = (ax + k, az) if along_x else (ax, az + k)
                    for y in range(1, 7):
                        g.put(px_, y, pz, "WALL")
                for k in range(-3, 4):
                    px_, pz = (ax + k, az) if along_x else (ax, az + k)
                    top = 7 + (1 if abs(k) <= 1 else 0)
                    g.put(px_, top, pz, "WALL")
                    if abs(k) == 2:
                        g.put(px_, 6, pz, "WALL")
            for a in range(0, 360, 45):
                x = round(cx + 3.6 * math.cos(math.radians(a)))
                z = round(cz + 3.6 * math.sin(math.radians(a)))
                g.put(x, 9 + (a // 45) % 2, z, "minecraft:chiseled_stone_bricks")
                g.put(x, 8 + (a // 45) % 2, z, "MAGIC")
        g.marks["station"] = [7, 1, 12]
        g.npcs["worker"] = [10, 1, 12]
        return g
    return same_for_styles(make)


def dummy(g, x, z, facing="south"):
    g.put(x, 1, z, "FENCE")
    g.put(x, 2, z, "minecraft:hay_block")
    g.put(x, 3, z, f"minecraft:carved_pumpkin[facing={facing}]")


def training_shape():
    """Training Grounds (art 37 row 2): I a fenced yard with straw dummies and a weapon rack, II a palisade yard with
    archery targets, a sparring ring and a shelter, III a walled arena with towers, stands, flags and a gate."""
    def make(style, lvl):
        g = Grid(32, 40, 16)
        ground(g, 0, 0, 31, 15, "GRASS")
        clear_above(g, 0, 0, 31, 15, 1, 10)
        for x in range(2, 30):
            for z in range(2, 14):
                g.put(x, 0, z, "PATH" if (x * 5 + z * 3) % 7 else "minecraft:coarse_dirt")
        if lvl == 1:
            for x in range(1, 31):
                for z in (1, 14):
                    if x % 6 not in (0, 1):
                        g.put(x, 1, z, "FENCE")
            for z in range(1, 15):
                for x in (1, 30):
                    if z % 5 != 0:
                        g.put(x, 1, z, "FENCE")
            for i in range(3):
                dummy(g, 5 + i * 4, 4)
            for x in (20, 21, 22):
                g.put(x, 1, 3, "FENCE")
                g.put(x, 2, 3, "BARS")
            g.put(25, 1, 4, "minecraft:target")
            g.put(14, 1, 10, "FENCE")
            g.marks["dummy"] = [5, 1, 4]
            g.marks["station"] = [16, 1, 8]
            g.npcs["worker"] = [15, 1, 7]
            return g
        if lvl == 2:
            # palisade on the back and left, low stone wall in front
            for x in range(1, 31):
                for y in range(1, 4):
                    g.put(x, y, 1, "PALISADE" if x % 5 else "BEAM")
                g.put(x, 1, 14, "WALL2")
            for z in range(1, 15):
                for y in range(1, 4):
                    g.put(1, y, z, "PALISADE" if z % 5 else "BEAM")
                g.put(30, 1, z, "WALL2")
            for x in (15, 16):
                g.put(x, 1, 14, "AIR")
            for i in range(4):
                g.put(4 + i * 2, 1, 3, "minecraft:hay_block")
                g.put(4 + i * 2, 2, 3, "minecraft:target")
            # sparring ring
            for x in range(13, 21):
                for z in range(7, 13):
                    if x in (13, 20) or z in (7, 12):
                        g.put(x, 1, z, "FENCE")
                    else:
                        g.put(x, 0, z, "minecraft:sand")
            g.put(16, 1, 12, "AIR")
            dummy(g, 16, 9)
            # open shelter with benches on the right
            for (x, z) in ((22, 2), (28, 2), (22, 6), (28, 6)):
                for y in range(1, 5):
                    g.put(x, y, z, "BEAM")
            for x in range(21, 30):
                for z in range(1, 8):
                    g.put(x, 5, z, slab("ROOF_SLAB"))
            for x in range(23, 28):
                g.put(x, 1, 3, stairs("TRIM_STAIRS", "south"))
            g.put(24, 1, 5, "minecraft:grindstone[face=floor,facing=north]")
            for (x, z) in ((3, 13), (28, 13)):
                g.put(x, 1, z, "FENCE")
                g.put(x, 2, z, "LIGHT")
            g.marks["dummy"] = [16, 1, 9]
            g.marks["station"] = [24, 1, 5]
            g.npcs["worker"] = [16, 1, 10]
            return g
        # III walled arena
        for x in range(32):
            for z in range(16):
                if x in (0, 31) or z in (0, 15):
                    g.put(x, 0, z, "FOUNDATION")
                    for y in range(1, 5):
                        g.put(x, y, z, "WALL")
                    if (x + z) % 2 == 0:
                        g.put(x, 5, z, "WALL")
        for x in (15, 16):
            for y in range(1, 4):
                g.put(x, y, 15, "AIR" if y < 3 else "BARS")
        for x in (13, 18):
            g.put(x, 3, 15, "BANNER_WALL[facing=south]")
        for (tx, tz) in ((1, 1), (30, 1), (1, 14), (30, 14)):
            for y in range(1, 8):
                for dx in (-1, 0, 1):
                    for dz in (-1, 0, 1):
                        if g.inb(tx + dx, y, tz + dz):
                            g.put(tx + dx, y, tz + dz, "WALL")
            battlement(g, max(0, tx - 1), max(0, tz - 1), min(31, tx + 1), min(15, tz + 1), 7, "WALL")
            g.put(tx, 9, tz, "FENCE")
            g.put(tx, 10, tz, "FENCE")
            g.put(tx, 10, tz + (1 if tz < 8 else -1), "ACCENT")
        # stands along the back wall with a covered royal box
        for x in range(3, 29):
            for i, z in enumerate((1, 2, 3)):
                for y in range(1, 4 - i):
                    g.put(x, y, z, "FLOOR")
                g.put(x, 4 - i, z, stairs("TRIM_STAIRS", "south"))
        for (x, z) in ((12, 4), (19, 4)):
            for y in range(1, 7):
                g.put(x, y, z, "BEAM")
        for x in range(11, 21):
            for z in range(1, 6):
                g.put(x, 7, z, slab("ROOF_SLAB"))
        for x in range(3, 29, 4):
            g.put(x, 4, 14, "BANNER_WALL[facing=north]")
        for i in range(3):
            dummy(g, 6 + i * 3, 8)
            g.put(24 + i * 2, 1, 6, "minecraft:target")
        g.put(16, 1, 10, "minecraft:grindstone[face=floor,facing=north]")
        g.put(15, 1, 10, "minecraft:smithing_table")
        g.marks["dummy"] = [6, 1, 8]
        g.marks["station"] = [16, 1, 10]
        g.npcs["worker"] = [16, 1, 8]
        return g
    return same_for_styles(make)


def awning(g, x0, x1, z0, z1, y, a="ACCENT", b="ACCENT2"):
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            g.put(x, y, z, a if x % 2 else b)


def stall(g, x, z, a="ACCENT", b="ACCENT2"):
    """A 3 x 2 market stall with posts, a counter and a striped awning."""
    for (px_, pz) in ((x, z), (x + 2, z), (x, z + 1), (x + 2, z + 1)):
        for y in (1, 2):
            g.put(px_, y, pz, "FENCE")
    g.put(x + 1, 1, z + 1, slab("TRIM_SLAB", "top"))
    g.put(x + 1, 1, z, "minecraft:barrel[facing=up]")
    awning(g, x, x + 2, z, z + 1, 3, a, b)


def trading_shape():
    """Trading Post (art 37 row 3): I a merchant's cart and crates, II a timber market hall with striped awnings,
    III a walled bazaar with towers, a gallery all round and colourful stalls in the yard."""
    def make(style, lvl):
        g = Grid(32, 48, 16)
        ground(g, 0, 0, 31, 15, "GRASS")
        clear_above(g, 0, 0, 31, 15, 1, 10)
        if lvl == 1:
            for x in range(8, 24):
                for z in range(4, 13):
                    g.put(x, 0, z, "PATH")
            # cart: a box on wheels with a striped canopy
            for x in range(12, 17):
                for z in (7, 8):
                    g.put(x, 1, z, "minecraft:spruce_planks")
            for x in (12, 16):
                g.put(x, 1, 6, "minecraft:dark_oak_trapdoor[facing=north,half=bottom,open=true]")
                g.put(x, 1, 9, "minecraft:dark_oak_trapdoor[facing=south,half=bottom,open=true]")
            for (x, z) in ((12, 7), (16, 7), (12, 8), (16, 8)):
                g.put(x, 2, z, "FENCE")
            awning(g, 12, 16, 7, 8, 3, "minecraft:blue_wool", "minecraft:white_wool")
            g.put(11, 1, 7, "FENCE")       # the shafts
            g.put(10, 1, 7, "FENCE")
            for (x, z, b) in ((18, 6, "minecraft:barrel[facing=up]"), (19, 6, "minecraft:barrel[facing=up]"),
                              (18, 9, "minecraft:hay_block"), (20, 8, "minecraft:chest[facing=south]"),
                              (19, 10, "minecraft:spruce_planks"), (19, 9, "minecraft:spruce_slab[type=bottom]")):
                g.put(x, 1, z, b)
            g.marks["station"] = [14, 1, 10]
            g.npcs["worker"] = [15, 1, 10]
            return g
        if lvl == 2:
            x0, z0, x1, z1 = 6, 2, 25, 10
            floor(g, x0, z0, x1, z1, 0, "FOUNDATION")
            floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
            walls(g, x0, z0, x1, z1, 1, 4, wall="WALL", door_at=15)
            walls(g, x0, z0, x1, z1, 5, 4, wall="WALL2")
            floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 5, "FLOOR")
            for x in range(x0 + 3, x1, 3):
                for y in range(5, 9):
                    g.put(x, y, z1, "BEAM")
            band(g, x0, z0, x1, z1, 5, "BEAM")
            g.put(x1 - 1, 5, z0 + 1, "AIR")
            for y in range(1, 6):
                g.put(x1 - 1, y, z0 + 1, "LADDER[facing=south]")
            roof(g, style, x0, z0, x1, z1, 9)
            # open shop fronts with striped awnings
            for (sx, a, b) in ((8, "minecraft:blue_wool", "minecraft:white_wool"), (19, "minecraft:yellow_wool", "minecraft:white_wool")):
                for x in range(sx, sx + 4):
                    for y in (2, 3):
                        g.put(x, y, z1, "AIR")
                    g.put(x, 1, z1, slab("TRIM_SLAB", "top"))
                    g.put(x, 4, z1 + 1, a if x % 2 else b)
                    g.put(x, 4, z1 + 2, a if x % 2 else b)
            for (x, z, b) in ((7, 13, "minecraft:barrel[facing=up]"), (8, 13, "minecraft:spruce_planks"), (23, 13, "minecraft:barrel[facing=up]"),
                              (24, 12, "minecraft:chest[facing=south]"), (27, 11, "minecraft:hay_block")):
                g.put(x, 1, z, b)
            g.put(28, 1, 12, "FENCE")
            g.put(28, 2, 12, "FENCE")
            g.put(28, 3, 12, "LIGHT")
            int_trading(g, x0, z0, x1, z1, lvl)
            g.npcs["worker"] = [15, 1, 6]
            return g
        # III walled bazaar
        for x in range(32):
            for z in range(16):
                g.put(x, 0, z, "PATH" if 0 < x < 31 and 0 < z < 15 else "FOUNDATION")
        # gallery on the back: a covered walkway on posts
        for x in range(1, 31):
            for z in (1, 4):
                g.put(x, 5, z, "BEAM")
            for z in range(1, 5):
                g.put(x, 5, z, "FLOOR")
                g.put(x, 9, z, slab("ROOF_SLAB"))
            for y in range(1, 5):
                g.put(x, y, 1, "WALL")
            if x % 4 == 1:
                for y in range(1, 9):
                    g.put(x, y, 4, "BEAM")
            g.put(x, 6, 4, "FENCE")
        for z in range(1, 15):
            for x in (0, 31):
                for y in range(1, 6):
                    g.put(x, y, z, "WALL")
                if z % 2 == 0:
                    g.put(x, 6, z, "WALL")
        for x in range(0, 32):
            if x in (15, 16):
                continue
            for y in (1, 2):
                g.put(x, y, 15, "WALL")
            if x % 2 == 0:
                g.put(x, 3, 15, "WALL")
        for (tx, tz) in ((1, 1), (30, 1), (1, 14), (30, 14)):
            for y in range(1, 11):
                for dx in (-1, 0, 1):
                    for dz in (-1, 0, 1):
                        if g.inb(tx + dx, y, tz + dz):
                            g.put(tx + dx, y, tz + dz, "WALL")
            battlement(g, max(0, tx - 1), max(0, tz - 1), min(31, tx + 1), min(15, tz + 1), 10, "WALL")
            g.put(tx, 12, tz, "FENCE")
            g.put(tx, 13, tz, "FENCE")
            g.put(tx, 13, tz + (1 if tz < 8 else -1), "ACCENT")
        g.put(2, 1, 2, "AIR")
        for y in range(1, 6):
            g.put(3, y, 2, "LADDER[facing=south]")
        colors = (("minecraft:blue_wool", "minecraft:white_wool"), ("minecraft:red_wool", "minecraft:white_wool"),
                  ("minecraft:yellow_wool", "minecraft:blue_wool"), ("minecraft:red_wool", "minecraft:yellow_wool"),
                  ("minecraft:lime_wool", "minecraft:white_wool"), ("minecraft:purple_wool", "minecraft:yellow_wool"))
        for i, (sx, sz) in enumerate(((5, 6), (11, 6), (19, 6), (25, 6), (7, 10), (22, 10))):
            stall(g, sx, sz, *colors[i])
        g.put(15, 1, 9, "minecraft:water_cauldron[level=3]")
        g.put(16, 1, 9, "FENCE")
        g.put(16, 2, 9, "LIGHT")
        g.marks["station"] = [6, 1, 7]
        g.npcs["worker"] = [15, 1, 11]
        return g
    return same_for_styles(make)


def great_hall_shape():
    """Great Hall (art 37 row 4): I a long timber feast hall with a chimney, II a stone-footed timber-framed hall with
    banners and a throne, III a vaulted stone hall with buttresses, a bell tower, stained glass and flags."""
    def make(style, lvl):
        W, D = 32, 32
        g = Grid(W, 64, D)
        ground(g, 0, 0, W - 1, D - 1, "GRASS")
        clear_above(g, 0, 0, W - 1, D - 1, 1, 12)
        x0, z0, x1, z1 = (8, 6, 23, 23) if lvl == 1 else ((6, 4, 25, 25) if lvl == 2 else (5, 3, 26, 26))
        cx = (x0 + x1) // 2
        for z in range(z1 + 1, D):
            g.put(cx, 0, z, "PATH")
            g.put(cx + 1, 0, z, "PATH")
        floor(g, x0, z0, x1, z1, 0, "FOUNDATION")
        floor(g, x0 + 1, z0 + 1, x1 - 1, z1 - 1, 0, "FLOOR")
        if lvl == 1:
            walls(g, x0, z0, x1, z1, 1, 5, wall="WALL2", door_at=cx)
            band(g, x0, z0, x1, z1, 6, "BEAM")
            top = roof(g, style, x0, z0, x1, z1, 7)
        elif lvl == 2:
            walls(g, x0, z0, x1, z1, 1, 4, wall="WALL", door_at=cx)
            walls(g, x0, z0, x1, z1, 5, 4, wall="WALL2")
            for z in range(z0 + 3, z1, 3):
                for y in range(5, 9):
                    g.put(x0, y, z, "BEAM")
                    g.put(x1, y, z, "BEAM")
            for x in range(x0 + 3, x1, 3):
                for y in range(5, 9):
                    g.put(x, y, z1, "BEAM")
            band(g, x0, z0, x1, z1, 5, "BEAM")
            band(g, x0, z0, x1, z1, 9, "BEAM")
            top = roof(g, style, x0, z0, x1, z1, 10)
            for x in (x0 + 2, x1 - 2):
                g.put(x, 4, z1 + 1, "BANNER_WALL[facing=south]")
        else:
            walls(g, x0, z0, x1, z1, 1, 10, wall="WALL", windows=False, door_at=cx)
            for z in range(z0 + 3, z1 - 1, 3):
                for y in range(3, 8):
                    for x in (x0, x1):
                        g.put(x, y, z, "minecraft:blue_stained_glass" if y < 6 else "minecraft:yellow_stained_glass")
                # buttresses
                for y in range(1, 7):
                    g.put(x0 - 1, y, z - 1, "WALL")
                    g.put(x1 + 1, y, z - 1, "WALL")
                g.put(x0 - 1, 7, z - 1, stairs("TRIM_STAIRS", "east"))
                g.put(x1 + 1, 7, z - 1, stairs("TRIM_STAIRS", "west"))
            band(g, x0, z0, x1, z1, 11, "TRIM")
            top = roof(g, style, x0, z0, x1, z1, 12)
            # front steps and a rose window
            for x in range(cx - 2, cx + 4):
                g.put(x, 0, z1 + 1, stairs("TRIM_STAIRS", "north"))
            for (dx, dy) in ((0, 6), (1, 6), (0, 7), (1, 7), (-1, 7), (2, 7), (0, 8), (1, 8)):
                g.put(cx + dx, dy, z1, "minecraft:red_stained_glass" if (dx + dy) % 2 else "minecraft:yellow_stained_glass")
            # bell tower on the front-left corner
            tx0, tz0, tx1, tz1 = 1, z1 - 4, 5, z1
            walls(g, tx0, tz0, tx1, tz1, 1, 18, wall="WALL", windows=False)
            floor(g, tx0, tz0, tx1, tz1, 0, "FOUNDATION")
            for x in range(tx0 + 1, tx1):
                for y in (14, 15):
                    g.put(x, y, tz1, "AIR")
                    g.put(x, y, tz0, "AIR")
            g.put(3, 16, tz0 + 2, "minecraft:bell[attachment=ceiling,facing=south]")
            band(g, tx0, tz0, tx1, tz1, 19, "TRIM")
            roof_spire(g, tx0, tz0, tx1, tz1, 20)
            for (fx, fz) in ((x0, z1), (x1, z1)):
                for y in range(11, 15):
                    g.put(fx, y, fz, "FENCE")
                g.put(fx, 14, fz + 1, "ACCENT")
        # chimney on the side
        chx = x1 - 3
        for y in range(1, (top or 12) + 3):
            g.put(chx, y, z0, "CHIMNEY")
        g.put(chx, (top or 12) + 3, z0, "SMOKE")
        g.put(chx, 1, z0 + 1, "minecraft:campfire[lit=true,signal_fire=false]")
        g.npcs.setdefault("worker", [cx, 1, z0 + 3])
        keep = {(cx, z0 + 3), (cx, z1 - 1), (cx + 1, z1 - 1), (chx, z0 + 1)}
        int_hall(g, x0, z0, x1, z1, lvl, keep)
        hall_tables(g, x0, z0, x1, z1, lvl, keep)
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
        about="Holds the clan stock that stations craft with. More stock room each level.")
    add("farm", name="Farm", snap="cell", cells=(1, 1), tier=0, shape=farm_shape(),
        names=["Farmstead", "Blight Fields", "Grove Garden", "Mushroom Cellar", "Herb Terraces"],
        about="Fields worked by a Farmer. Produces food and crops into the Storehouse.")
    add("watchtower", name="Watchtower", snap="cell", cells=(1, 1), tier=0, shape=watchtower_shape(),
        names=["Watchtower", "Bone Tower", "Lookout Tree", "Smokestack Tower", "Scrying Tower"],
        about="Keeps monsters back far beyond the kingdom's land. Warns of raids.")
    add("lumber_yard", name="Lumber Yard", snap="cell", cells=(1, 1), tier=0,
        shape=lumber_shape(),
        names=["Lumber Yard", "Gallows Mill", "Treewright", "Sawworks", "Wandwood Mill"],
        about="Produces logs and planks into the Storehouse.")
    add("forge", name="Forge", snap="cell", cells=(1, 1), tier=0,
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
        shape=trading_shape(),
        names=["Market", "Black Market", "Elven Bazaar", "Exchange", "Curio Shop"],
        about="The Merchant buys loot for clan coins.")
    add("chapel", name="Chapel", snap="cell", cells=(1, 1), tier=2,
        shape=chapel_shape(),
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
        shape=treasury_shape(),
        names=["Treasury", "Blood Vault", "Golden Bough", "Strongroom", "Gold Sanctum"],
        about="A small weekly coin income for the clan.")
    add("great_hall", name="Great Hall", snap="cell", cells=(2, 2), tier=4,
        shape=great_hall_shape(),
        names=["Great Hall", "Throne of Night", "Hall of Light", "Feasting Hall", "Council Chamber"],
        about="Feast hall and throne. Raid defense rallies here.")
    add("wonder", name="Wonder", snap="cell", cells=(3, 3), tier=5, shape=wonder_shape(),
        names=["Sky Keep", "Obsidian Citadel", "World Tree", "Great Engine", "Astral Observatory"],
        about="One per clan, the crown of the kingdom. Unlocks the theme's best recipe.")
    # fantastical
    add("crystal_pylon", name="Crystal Pylon", snap="free", tier=0, shape=pylon_shape(),
        names=["Crystal Pylon"] * 5,
        about="Glowing crystal. Production buildings within 24 blocks of a pylon work faster.")
    add("beast_roost", name="Beast Roost", snap="cell", cells=(1, 1), tier=2, shape=roost_shape(),
        names=["Griffin Roost", "Drake Roost", "Owl Roost", "Clockwork Hawk Roost", "Crystal Dragon Roost"],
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
            shape=SIGNATURE_SHAPES[mid](),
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
        if lvl == 1:
            g.put(0, 3, 0, "FENCE")
            g.put(0, 4, 0, "LIGHT")
        else:
            # a cap with the lantern hanging under it
            g.put(0, 3, 0, "LIGHT" if lvl == 2 else "MAGIC")
            g.put(0, 4, 0, "TRIM")
            g.put(0, 5, 0, slab("TRIM_SLAB"))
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
        g.put(2, 3, 2, "minecraft:chain")
        g.put(2, 2, 2, "minecraft:cauldron")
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


# ------------------------------------------------------------------ window tidy-up

# roles that make a full, solid wall block (anything else next to a window doesn't hold it in a wall)
SOLID_ROLES = {"WALL", "WALL2", "BEAM", "TRIM", "FOUNDATION", "PALISADE", "ACCENT", "ACCENT2", "ROOF", "ROOF2", "CHIMNEY",
               "CRYSTAL_BLOCK", "STATUE", "TREE_LOG", "FLOOR", "PATH", "GRASS", "HEDGE", "TREE_LEAVES", "MAGIC"}
NOT_SOLID = ("pane", "bars", "fence", "door", "stairs", "slab", "trapdoor", "carpet", "lantern", "torch", "candle", "chain",
             "button", "sign", "banner", "_wall", "ladder", "rail", "flower", "sapling", "campfire", "bed", "rod", "head",
             "skull", "pot", "air", "glass")


def is_solid(t):
    if t is None or t == "AIR":
        return False
    r = t.split("[")[0]
    if r.startswith("minecraft:"):
        return not any(k in r for k in NOT_SOLID)
    return r in SOLID_ROLES


def is_window(t):
    return t is not None and t.split("[")[0] == "WINDOW"


def window_problems(g):
    """Windows that look wrong in game (play test 2026-12-18): right beside a door, at a corner or the end of a wall,
    sticking out of the wall, or with a wall, chest or shelf straight behind them. Returns [((x, y, z), why)]."""
    doors = {p for p, t in g.cells.items() if t is not None and t.split("[")[0] == "DOOR"}
    out = []
    for (x, y, z), t in g.cells.items():
        if not is_window(t):
            continue
        if any((x + dx, y + dy, z + dz) in doors for dx in (-1, 0, 1) for dy in (-1, 0, 1) for dz in (-1, 0, 1)):
            out.append(((x, y, z), "beside a door"))
            continue
        held = lambda p: is_solid(g.get(*p)) or is_window(g.get(*p))
        along_x = held((x - 1, y, z)) and held((x + 1, y, z))
        along_z = held((x, y, z - 1)) and held((x, y, z + 1))
        open_z = not is_solid(g.get(x, y, z - 1)) and not is_solid(g.get(x, y, z + 1))
        open_x = not is_solid(g.get(x - 1, y, z)) and not is_solid(g.get(x + 1, y, z))
        if not ((along_x and open_z) or (along_z and open_x)):
            out.append(((x, y, z), "not set in a straight wall with open air both sides"))
    return out


def tidy_windows(g):
    """Turns every badly placed window into the wall around it (or air if nothing holds it), until none are left."""
    for _ in range(8):
        bad = window_problems(g)
        if not bad:
            return
        for (x, y, z), _why in bad:
            near = [g.get(x - 1, y, z), g.get(x + 1, y, z), g.get(x, y, z - 1), g.get(x, y, z + 1), g.get(x, y - 1, z), g.get(x, y + 1, z)]
            walls_near = [n.split("[")[0] for n in near if is_solid(n) and not n.startswith("minecraft:")]
            if walls_near:
                g.put(x, y, z, max(set(walls_near), key=walls_near.count))
            else:
                g.put(x, y, z, "WALL" if any(is_solid(n) for n in near) else "AIR")
    raise ValueError("windows still misplaced: " + str(window_problems(g)[:5]))


# ------------------------------------------------------------------ costs (Draft, all tunable in the JSON files)

def costs(mid, m):
    """Clan coins per level. Kingdom building is coins only: no blocks or boss materials.
    A level's "materials" map still takes item ids (gems later, Draft), but every level ships empty."""
    tier = m["tier"]
    cells = m.get("cells", (0, 0))
    big = cells[0] * cells[1] >= 2
    if m.get("decor"):
        base = 5 + tier * 5
    elif m["snap"] in ("edge", "corner"):
        base = 10 if mid in ("wall", "road") else 30 + tier * 10
    elif mid == "keep":
        return [{"coins": 0, "materials": {}} for _ in range(KEEP_LEVELS)]
    elif mid == "wonder":
        base = 2500
    elif mid in ("crystal_pylon",):
        base = 40
    else:
        base = (300 + tier * 75) if big else (100 + tier * 25)
    # levels II and III cost 1.5x and 2x level I (decision 2026-12-18: was 2x and 3x, too grindy for a small clan)
    return [{"coins": int(round(base * mult)), "materials": {}} for mult in (1, 1.5, 2)]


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
        for lvl in range(len(first_levels := shape["gable"])):
            level = {}
            for st in ROOF_STYLES:
                tidy_windows(shape[st][lvl])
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
