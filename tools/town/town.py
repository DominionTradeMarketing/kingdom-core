"""Kingdom Core town generator.

Builds the ~300x300 town as a 3D block grid in code, then writes it as
Minecraft structure templates (.nbt tiles) that the mod places in game, plus a
town.json with tile offsets and NPC spots.

Layout follows the concept art in the project files (town/concept/):
gate in the south, market square with fountain in the middle, castle on a hill
in the north, alchemist and scout tower in the west, class hall and clan
registrar in the east, tavern south-west, blacksmith and houses south-east.

Axes: x = east, y = up, z = south. Ground surface is at y = GROUND.

Usage:  python3 tools/town/town.py [out_dir]
"""

import json
import math
import random
import sys

import numpy as np

SIZE = 300
HEIGHT = 72
GROUND = 3          # y of the grass surface; buildings start at GROUND + 1
SEED = 1216

rng = random.Random(SEED)

# ---------------------------------------------------------------- block grid

PALETTE = ["minecraft:air"]
_IDS = {"minecraft:air": 0}
W = np.zeros((SIZE, HEIGHT, SIZE), dtype=np.uint16)
# what each column is used for, so buildings don't land on roads etc.
USED = np.zeros((SIZE, SIZE), dtype=bool)
PLACES = {}  # spots a player must be able to walk to (CI checks it)
NPCS = {}
# mobs the mod spawns after placing the town: villagers, golems, cats, animals
MOBS = []


def mob(kind, x, y, z, **extra):
    if kind == "villager" and "home" not in extra:
        extra["home"] = TOWN_HOME
    MOBS.append(dict({"type": "minecraft:" + kind, "pos": [int(x), int(y), int(z)]}, **extra))


def bid(state):
    if ":" not in state.split("[")[0]:
        state = "minecraft:" + state
    i = _IDS.get(state)
    if i is None:
        i = len(PALETTE)
        PALETTE.append(state)
        _IDS[state] = i
    return i


def inb(x, y, z):
    return 0 <= x < SIZE and 0 <= y < HEIGHT and 0 <= z < SIZE


def put(x, y, z, state):
    if inb(x, y, z):
        W[x, y, z] = bid(state)


def get(x, y, z):
    if not inb(x, y, z):
        return "minecraft:air"
    return PALETTE[W[x, y, z]]


def fill(x0, y0, z0, x1, y1, z1, state):
    xa, xb = sorted((x0, x1)); ya, yb = sorted((y0, y1)); za, zb = sorted((z0, z1))
    xa, ya, za = max(xa, 0), max(ya, 0), max(za, 0)
    xb, yb, zb = min(xb, SIZE - 1), min(yb, HEIGHT - 1), min(zb, SIZE - 1)
    if xa > xb or ya > yb or za > zb:
        return
    W[xa:xb + 1, ya:yb + 1, za:zb + 1] = bid(state)


def mix(*pairs):
    """Random pick from (state, weight) pairs."""
    r = rng.random() * sum(w for _, w in pairs)
    for s, w in pairs:
        r -= w
        if r <= 0:
            return s
    return pairs[-1][0]


STONE_WALL = (("stone_bricks", 6), ("cobblestone", 2), ("mossy_stone_bricks", 1.5),
              ("cracked_stone_bricks", 1), ("andesite", 0.5))
PATH = (("cobblestone", 4), ("gravel", 1.5), ("andesite", 1.5), ("coarse_dirt", 1.5),
        ("mossy_cobblestone", 1), ("dirt_path", 1), ("stone", 0.8))
SQUARE = (("stone_bricks", 3), ("polished_andesite", 2), ("cobblestone", 2),
          ("andesite", 1), ("mossy_stone_bricks", 1), ("coarse_dirt", 0.7), ("gravel", 0.5))


def stone_wall_block():
    return mix(*STONE_WALL)


def surface(x, z):
    """Top solid y of the ground at a column."""
    return int(HMAP[x, z])


OPP = {"north": "south", "south": "north", "east": "west", "west": "east"}
DXZ = {"north": (0, -1), "south": (0, 1), "east": (1, 0), "west": (-1, 0)}

# ---------------------------------------------------------------- terrain

HMAP = np.full((SIZE, SIZE), GROUND, dtype=np.int32)
HILL_C = (150, 46)
HILL_H = 14
# Flat top under the whole castle (curtain wall, corner towers, gate tower) plus a margin, so nothing
# overhangs the hill. Play test 2026-12-16: the castle base hung over a terraced cliff.
PLATEAU = (102, 10, 198, 80)
PLATEAU_ROUND = 12
# How far the slope runs out on each side (blocks): long and gentle to the west, shorter where the
# town is close (east hall, the town wall to the north).
SLOPE_W, SLOPE_E, SLOPE_N, SLOPE_S = 30, 15, 8, 18


def _vnoise(x, z, scale, seed=0):
    """Smooth value noise in [-1, 1] (bilinear between hashed lattice points)."""
    fx, fz = x / scale, z / scale
    ix, iz = math.floor(fx), math.floor(fz)
    tx, tz = fx - ix, fz - iz
    tx, tz = tx * tx * (3 - 2 * tx), tz * tz * (3 - 2 * tz)

    def h(i, j):
        n = (i * 374761393 + j * 668265263 + seed * 1442695041) & 0xFFFFFFFF
        n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
        return ((n ^ (n >> 16)) & 0xFFFF) / 32767.5 - 1

    a = h(ix, iz) + (h(ix + 1, iz) - h(ix, iz)) * tx
    b = h(ix, iz + 1) + (h(ix + 1, iz + 1) - h(ix, iz + 1)) * tx
    return a + (b - a) * tz


def noise2(x, z, seed=0):
    return 0.6 * _vnoise(x, z, 17, seed) + 0.3 * _vnoise(x, z, 7, seed + 1) + 0.1 * _vnoise(x, z, 3, seed + 2)


def hill_height(x, z):
    """Castle hill: flat top under the castle, then an uneven natural slope that rounds off into the
    plain (no terraces, no cliffs of stacked pillars). Steps between neighbours are mostly one block."""
    px0, pz0, px1, pz1 = PLATEAU
    r = PLATEAU_ROUND
    # distance outside a rounded rectangle
    qx = max(px0 + r - x, 0, x - (px1 - r))
    qz = max(pz0 + r - z, 0, z - (pz1 - r))
    e = math.hypot(qx, qz) - r
    if e <= 0:
        return HILL_H
    # slope width depends on the side we're on, blended around the corners
    wx = SLOPE_W if x < (px0 + px1) / 2 else SLOPE_E
    wz = SLOPE_N if z < (pz0 + pz1) / 2 else SLOPE_S
    width = (qx * wx + qz * wz) / max(qx + qz, 1e-6)
    e += 3.0 * noise2(x, z, 11)  # irregular outline, never a straight edge
    t = max(0.0, min(1.0, e / width))
    t = t * t * t * (t * (t * 6 - 15) + 10)  # smootherstep: rounded shoulder and toe
    return int(round(HILL_H * (1 - t)))


ROCK = ("stone", "andesite", "stone", "tuff", "andesite", "stone")


def rock_at(x, y, z):
    """Rock in patches (coherent noise), not a random block per spot: random mixes read as stripes."""
    n = _vnoise(x + y * 0.7, z - y * 0.5, 5, 21) + 0.5 * _vnoise(x, z + y, 2.5, 22)
    i = int((n + 1.5) / 3.0 * len(ROCK))
    return ROCK[max(0, min(len(ROCK) - 1, i))]


def build_terrain():
    for x in range(SIZE):
        for z in range(SIZE):
            HMAP[x, z] = GROUND + hill_height(x, z)
    fill(0, 0, 0, SIZE - 1, GROUND - 3, SIZE - 1, "stone")
    for x in range(SIZE):
        for z in range(SIZE):
            h = HMAP[x, z]
            W[x, GROUND - 2:h, z] = bid("dirt")
            drop = h - min(HMAP[max(x - 1, 0), z], HMAP[min(x + 1, SIZE - 1), z],
                           HMAP[x, max(z - 1, 0)], HMAP[x, min(z + 1, SIZE - 1)])
            if drop >= 3:
                # a real rock face: stone in patches, a grass lip on top where there's soil
                for y in range(max(GROUND, h - drop), h + 1):
                    W[x, y, z] = bid(rock_at(x, y, z))
                if drop <= 4 and _vnoise(x, z, 4, 23) > -0.2:
                    W[x, h, z] = bid("grass_block")
            elif drop == 2 and _vnoise(x, z, 6, 24) > 0.35:
                W[x, h, z] = bid(rock_at(x, h, z))
                W[x, h - 1, z] = bid(rock_at(x, h - 1, z))
            else:
                W[x, h, z] = bid("grass_block")
                # worn soil on the slope here and there
                if h > GROUND and drop >= 1 and _vnoise(x, z, 5, 25) > 0.55:
                    W[x, h, z] = bid("coarse_dirt")


def paint_ground(x, z, state):
    put(x, surface(x, z), z, state)


# ---------------------------------------------------------------- river

RIVER = [(72, 0), (74, 20), (66, 50), (56, 80), (46, 104), (30, 124), (12, 140), (0, 146)]
RIVER_MASK = np.zeros((SIZE, SIZE), dtype=bool)


def build_river():
    for (ax, az), (bx, bz) in zip(RIVER, RIVER[1:]):
        n = int(max(abs(bx - ax), abs(bz - az)) * 2) + 1
        for i in range(n + 1):
            t = i / n
            cx, cz = ax + (bx - ax) * t, az + (bz - az) * t
            for dx in range(-4, 5):
                for dz in range(-4, 5):
                    x, z = int(round(cx + dx)), int(round(cz + dz))
                    if 0 <= x < SIZE and 0 <= z < SIZE and dx * dx + dz * dz <= 7:
                        RIVER_MASK[x, z] = True
    for x in range(SIZE):
        for z in range(SIZE):
            if RIVER_MASK[x, z] and HMAP[x, z] == GROUND:
                put(x, GROUND - 2, z, mix(("gravel", 2), ("sand", 1), ("clay", 0.5)))
                put(x, GROUND - 1, z, "water")
                put(x, GROUND, z, "water")
                HMAP[x, z] = GROUND - 1
                USED[x, z] = True
    # banks: a little sand and stone at the edges
    for x in range(1, SIZE - 1):
        for z in range(1, SIZE - 1):
            if not RIVER_MASK[x, z] and HMAP[x, z] == GROUND and (
                    RIVER_MASK[x - 1, z] or RIVER_MASK[x + 1, z] or RIVER_MASK[x, z - 1] or RIVER_MASK[x, z + 1]):
                if rng.random() < 0.35:
                    put(x, GROUND, z, mix(("sand", 1), ("mossy_cobblestone", 1), ("coarse_dirt", 1)))
                if rng.random() < 0.2:
                    put(x, GROUND + 1, z, mix(("short_grass", 2), ("fern", 1), ("blue_orchid", 0.3)))


# ---------------------------------------------------------------- roads

ROAD_MASK = np.zeros((SIZE, SIZE), dtype=bool)


ROAD_LINES = []     # (points, width) of every street, in the order they were laid (main streets first)


def road_line(points, width):
    ROAD_LINES.append((list(points), width))
    r = width / 2
    for (ax, az), (bx, bz) in zip(points, points[1:]):
        n = int(max(abs(bx - ax), abs(bz - az))) + 1
        for i in range(n + 1):
            t = i / n
            cx, cz = ax + (bx - ax) * t, az + (bz - az) * t
            for dx in range(-int(r) - 1, int(r) + 2):
                for dz in range(-int(r) - 1, int(r) + 2):
                    if dx * dx + dz * dz <= r * r:
                        x, z = int(round(cx + dx)), int(round(cz + dz))
                        if 0 <= x < SIZE and 0 <= z < SIZE:
                            ROAD_MASK[x, z] = True


SQUARE_C = (150, 168)
SQUARE_R = 30


def build_roads():
    # main street: gate to square to the foot of the castle stairs
    road_line([(150, 292), (150, SQUARE_C[1])], 9)
    road_line([(150, SQUARE_C[1]), (150, 124), (158, 110), (170, 102)], 7)
    # east-west street
    # ... out through the west and east gates (town life plan item 5: roads leave town on three sides)
    road_line([(0, WEST_GATE_Z), (18, 172), (60, 170), (SQUARE_C[0], SQUARE_C[1])], 6)
    road_line([(SQUARE_C[0], SQUARE_C[1]), (230, 160), (276, 166), (SIZE - 1, EAST_GATE_Z)], 6)
    # to the scout tower (crosses the river on a bridge)
    road_line([(126, 150), (90, 110), (60, 80), (44, 58)], 5)
    # to the tavern and the west houses
    road_line([(128, 186), (100, 222), (76, 246)], 5)
    # to the houses south-east, past the blacksmith
    road_line([(172, 186), (206, 214), (240, 250)], 5)
    # to the class master's hall
    road_line([(174, 150), (212, 112), (236, 92)], 5)
    # lane along the inside of the south wall
    road_line([(30, 278), (270, 278)], 4)
    # into the Class Master's grounds and to the Clan Registrar's gate
    road_line([(236, 92), (232, 66)], 3)
    road_line([(222, 159), (222, 135), (240, 135)], 3)
    for x in range(SIZE):
        for z in range(SIZE):
            if ROAD_MASK[x, z]:
                USED[x, z] = True
                if RIVER_MASK[x, z]:
                    continue
                if HMAP[x, z] == GROUND:
                    put(x, GROUND, z, mix(*PATH))
    # market square
    cx, cz = SQUARE_C
    for x in range(cx - SQUARE_R, cx + SQUARE_R + 1):
        for z in range(cz - SQUARE_R, cz + SQUARE_R + 1):
            if (x - cx) ** 2 + (z - cz) ** 2 <= SQUARE_R ** 2:
                put(x, GROUND, z, mix(*SQUARE))
                USED[x, z] = True


def bridges():
    """Plank bridges where roads cross the river."""
    for x in range(SIZE):
        for z in range(SIZE):
            if ROAD_MASK[x, z] and RIVER_MASK[x, z]:
                put(x, GROUND, z, "spruce_planks")
                put(x, GROUND - 1, z, "water")
    for x in range(1, SIZE - 1):
        for z in range(1, SIZE - 1):
            if RIVER_MASK[x, z] and not ROAD_MASK[x, z] and get(x, GROUND, z) == "minecraft:water":
                for dx, dz in DXZ.values():
                    if ROAD_MASK[x + dx, z + dz] and RIVER_MASK[x + dx, z + dz]:
                        put(x, GROUND + 1, z, "minecraft:air")
                        put(x, GROUND, z, "spruce_planks")
                        put(x, GROUND + 1, z, "spruce_fence")
                        break


# ---------------------------------------------------------------- shapes

def gable_roof(x0, z0, x1, z1, y, mat, along="x", end_fill="calcite", frame="dark_oak_log", over=1):
    """Gable roof over the walls x0..x1, z0..z1 (inclusive), eaves at height y."""
    stairs = mat + "_stairs"
    full = {"deepslate_tile": "deepslate_tiles", "spruce": "spruce_planks", "dark_oak": "dark_oak_planks",
            "stone_brick": "stone_bricks", "cobbled_deepslate": "cobbled_deepslate"}.get(mat, mat)
    slab = mat + "_slab"
    if along == "x":
        a0, a1 = z0 - over, z1 + over
        k = 0
        while a0 + k <= a1 - k:
            yy = y + k
            if a0 + k == a1 - k:
                for x in range(x0 - over, x1 + over + 1):
                    put(x, yy, a0 + k, full)
                    put(x, yy + 1, a0 + k, slab + "[type=bottom]")
                break
            for x in range(x0 - over, x1 + over + 1):
                put(x, yy, a0 + k, f"{stairs}[facing=south,half=bottom]")
                put(x, yy, a1 - k, f"{stairs}[facing=north,half=bottom]")
                if k > 0:
                    if x in (x0 - over, x1 + over):
                        continue
            # gable ends
            for z in range(max(a0 + k + 1, z0), min(a1 - k - 1, z1) + 1):
                for xe in (x0, x1):
                    put(xe, yy, z, end_fill)
            k += 1
        # ridge cap under the top + fill inside so the roof isn't hollow-looking from below
        return y + k
    else:
        a0, a1 = x0 - over, x1 + over
        k = 0
        while a0 + k <= a1 - k:
            yy = y + k
            if a0 + k == a1 - k:
                for z in range(z0 - over, z1 + over + 1):
                    put(a0 + k, yy, z, full)
                    put(a0 + k, yy + 1, z, slab + "[type=bottom]")
                break
            for z in range(z0 - over, z1 + over + 1):
                put(a0 + k, yy, z, f"{stairs}[facing=east,half=bottom]")
                put(a1 - k, yy, z, f"{stairs}[facing=west,half=bottom]")
            for x in range(max(a0 + k + 1, x0), min(a1 - k - 1, x1) + 1):
                for ze in (z0, z1):
                    put(x, yy, ze, end_fill)
            k += 1
        return y + k


def gable_frame(x0, z0, x1, z1, y, along, frame="dark_oak_log"):
    """Dark oak trim along the gable end edges (runs after the roof)."""
    pass


def pyramid_roof(x0, z0, x1, z1, y, mat="deepslate_tile", over=1, spire="lightning_rod"):
    stairs = mat + "_stairs"
    full = {"deepslate_tile": "deepslate_tiles", "spruce": "spruce_planks", "dark_oak": "dark_oak_planks"}.get(mat, mat)
    xa, za, xb, zb = x0 - over, z0 - over, x1 + over, z1 + over
    yy = y
    while xa <= xb and za <= zb:
        if xa == xb or za == zb:
            fill(xa, yy, za, xb, yy, zb, full)
            yy += 1
            break
        for x in range(xa + 1, xb):
            put(x, yy, za, f"{stairs}[facing=south,half=bottom]")
            put(x, yy, zb, f"{stairs}[facing=north,half=bottom]")
        for z in range(za + 1, zb):
            put(xa, yy, z, f"{stairs}[facing=east,half=bottom]")
            put(xb, yy, z, f"{stairs}[facing=west,half=bottom]")
        for x, z in ((xa, za), (xb, za), (xa, zb), (xb, zb)):
            put(x, yy, z, full)
        # steeper: two layers per step for small towers
        xa += 1; za += 1; xb -= 1; zb -= 1
        yy += 1
    if spire:
        put((x0 + x1) // 2, yy, (z0 + z1) // 2, spire)
    return yy


def steep_spire(cx, cz, r, y, mat="deepslate_tiles", tip="gold_block"):
    """Tall pointy cone, 2 layers per ring, for round towers."""
    yy = y
    rr = r + 1
    while rr >= 0:
        for _ in range(2):
            for dx in range(-rr, rr + 1):
                for dz in range(-rr, rr + 1):
                    d = dx * dx + dz * dz
                    if d <= rr * rr + rr and d > (rr - 1) * (rr - 1) + (rr - 1) - 1 or rr == 0 and d == 0:
                        put(cx + dx, yy, cz + dz, mat)
            yy += 1
        rr -= 1
    put(cx, yy, cz, "dark_oak_fence")
    put(cx, yy + 1, cz, tip)
    return yy + 1


def crenels(x0, z0, x1, z1, y, state=None):
    """Battlements on the outer ring of a rectangle."""
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if x in (x0, x1) or z in (z0, z1):
                if (x + z) % 2 == 0:
                    put(x, y, z, state or stone_wall_block())


def stone_box(x0, y0, z0, x1, y1, z1, hollow=True, floor="spruce_planks"):
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            for y in range(y0, y1 + 1):
                if edge:
                    put(x, y, z, stone_wall_block())
                elif not hollow:
                    put(x, y, z, stone_wall_block())
                else:
                    put(x, y, z, "air")
            if hollow and not edge:
                put(x, y0 - 1, z, floor)


def round_tower(cx, cz, r, y0, h, roof=True, wall=None, spire="deepslate_tiles"):
    wall = wall or stone_wall_block
    for dx in range(-r, r + 1):
        for dz in range(-r, r + 1):
            d = dx * dx + dz * dz
            if d <= r * r + r:
                edge = d > (r - 1) * (r - 1) + (r - 1)
                for y in range(y0, y0 + h):
                    put(cx + dx, y, cz + dz, wall() if edge else "air")
                put(cx + dx, y0 - 1, cz + dz, "stone_bricks")
                if not edge:
                    put(cx + dx, y0 + h - 1, cz + dz, "stone_bricks")
                USED[min(max(cx + dx, 0), SIZE - 1), min(max(cz + dz, 0), SIZE - 1)] = True
    # arrow slits
    for y in range(y0 + 3, y0 + h - 2, 5):
        for dx, dz in ((r, 0), (-r, 0), (0, r), (0, -r)):
            put(cx + dx, y, cz + dz, "air")
            put(cx + dx, y + 1, cz + dz, "air")
    if roof:
        # stone band under the eaves, then the spire
        for dx in range(-r - 1, r + 2):
            for dz in range(-r - 1, r + 2):
                d = dx * dx + dz * dz
                if r * r + r < d <= (r + 1) * (r + 1) + r + 1:
                    put(cx + dx, y0 + h - 1, cz + dz, "stone_brick_slab[type=top]")
        steep_spire(cx, cz, r, y0 + h, spire)
    else:
        for dx in range(-r, r + 1):
            for dz in range(-r, r + 1):
                d = dx * dx + dz * dz
                if (r - 1) * (r - 1) + (r - 1) < d <= r * r + r and (dx + dz) % 2 == 0:
                    put(cx + dx, y0 + h, cz + dz, stone_wall_block())


def banner(x, y, z, facing, color="blue"):
    put(x, y, z, f"{color}_wall_banner[facing={facing}]")


def lantern_post(x, z, dx=1, dz=0):
    """Fence post with an arm reaching (dx, dz) and a lantern hanging from it (over the street, never the house)."""
    y = surface(x, z) + 1
    for i in range(3):
        put(x, y + i, z, "dark_oak_fence")
    put(x, y + 3, z, "dark_oak_fence")
    put(x + dx, y + 3, z + dz, "dark_oak_fence")
    put(x + dx, y + 2, z + dz, "lantern[hanging=true]")


def tree(x, z, kind=None):
    kind = kind or mix(("oak", 4), ("dark_oak", 2), ("birch", 1), ("spruce", 1))
    y = surface(x, z) + 1
    if get(x, y - 1, z) != "minecraft:grass_block":
        return
    h = rng.randint(4, 7)
    leaves = f"{kind}_leaves[persistent=true]"
    if kind == "spruce":
        for i in range(h + 2):
            put(x, y + i, z, "spruce_log")
        for i, r in enumerate([3, 2, 2, 1, 1, 0]):
            yy = y + 2 + i
            for dx in range(-r, r + 1):
                for dz in range(-r, r + 1):
                    if abs(dx) + abs(dz) <= r + 1 and get(x + dx, yy, z + dz) == "minecraft:air":
                        put(x + dx, yy, z + dz, leaves)
        put(x, y + h + 2, z, leaves)   # caps the trunk (logs end at y+h+1)
        return
    for i in range(h):
        put(x, y + i, z, f"{kind}_log")
    r = 3 if kind == "dark_oak" else 2
    for yy in range(y + h - 3, y + h + 2):
        rr = r if yy < y + h else r - 1
        for dx in range(-rr, rr + 1):
            for dz in range(-rr, rr + 1):
                if dx * dx + dz * dz <= rr * rr + 1 and rng.random() > 0.08:
                    if get(x + dx, yy, z + dz) == "minecraft:air":
                        put(x + dx, yy, z + dz, leaves)


def flowers(x, z):
    y = surface(x, z) + 1
    if get(x, y - 1, z) == "minecraft:grass_block" and get(x, y, z) == "minecraft:air":
        put(x, y, z, mix(("short_grass", 16), ("fern", 4), ("poppy", 0.5), ("dandelion", 0.5),
                         ("cornflower", 0.5), ("oxeye_daisy", 0.5), ("allium", 0.3)))


def free(x0, z0, x1, z1, margin=1):
    xa, za = max(x0 - margin, 0), max(z0 - margin, 0)
    xb, zb = min(x1 + margin, SIZE - 1), min(z1 + margin, SIZE - 1)
    if x0 < 8 or z0 < 8 or x1 > SIZE - 9 or z1 > SIZE - 9:
        return False
    if USED[xa:xb + 1, za:zb + 1].any():
        return False
    h = HMAP[x0:x1 + 1, z0:z1 + 1]
    return h.min() == h.max()


def mark(x0, z0, x1, z1, margin=0):
    USED[max(x0 - margin, 0):min(x1 + margin, SIZE - 1) + 1, max(z0 - margin, 0):min(z1 + margin, SIZE - 1) + 1] = True


# ---------------------------------------------------------------- buildings

def door(x, y, z, facing, wood="dark_oak"):
    put(x, y, z, f"{wood}_door[facing={facing},half=lower,hinge=left,open=false]")
    put(x, y + 1, z, f"{wood}_door[facing={facing},half=upper,hinge=left,open=false]")


def timber_walls(x0, z0, x1, z1, y0, h, plaster="calcite", frame="dark_oak_log", base_stone=False):
    """Half-timbered walls: log corners and posts, beams, plaster infill."""
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if not (x in (x0, x1) or z in (z0, z1)):
                continue
            corner = x in (x0, x1) and z in (z0, z1)
            post = (x - x0) % 4 == 0 if z in (z0, z1) else (z - z0) % 4 == 0
            for y in range(y0, y0 + h):
                if base_stone and y == y0:
                    s = stone_wall_block()
                elif corner:
                    s = f"{frame}[axis=y]"
                elif y == y0 + h - 1:
                    s = f"{frame}[axis={'x' if z in (z0, z1) else 'z'}]"
                elif post:
                    s = f"{frame}[axis=y]"
                else:
                    s = plaster
                put(x, y, z, s)


def _door_near(x, y, z):
    return any("_door" in get(x + dx, y + dy, z + dz)
               for dx in (-1, 0, 1) for dz in (-1, 0, 1) for dy in (-2, -1, 0, 1))


def windows(x0, z0, x1, z1, y, step=4):
    # windows sit flush in the wall, two blocks clear of corners and never beside a door (check_windows)
    for x in range(x0 + 2, x1 - 1, step):
        for z in (z0, z1):
            if not _door_near(x, y, z):
                put(x, y, z, "glass_pane")
    for z in range(z0 + 2, z1 - 1, step):
        for x in (x0, x1):
            if not _door_near(x, y, z):
                put(x, y, z, "glass_pane")


RUGS = ("red", "brown", "green", "blue", "cyan", "orange")


NO_TOP_CENTER = ("chest", "trapped_chest", "composter", "lectern", "cauldron", "water_cauldron", "hopper",
                 "brewing_stand", "anvil", "grindstone", "bell", "enchanting_table", "stonecutter")


def interior(x0, z0, x1, z1, y, kind="house"):
    """Furnish a room (inside of the walls x0..x1, z0..z1, floor at y): furniture in the corners with a
    lantern on each, a rug, a table with chairs, a shelf wall. Only fills empty air, so doors, beds and
    stairs already there stay as they are. The play test found the houses dark and empty."""
    def free(x, z, h=2):
        # never right inside a door (the play-test check found shelves blocking doorways)
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1), (0, 0)):
            for dd in (1, 2):
                if "_door" in get(x + dx * dd, y, z + dz * dd) and (dd == 1 or (dx, dz) != (0, 0)):
                    return False
        return all(get(x, yy, z) == "minecraft:air" for yy in range(y, y + h))
    cand = [(x0 + 1, z0 + 1), (x1 - 1, z0 + 1), (x0 + 1, z1 - 1), (x1 - 1, z1 - 1)]
    items = {"house": ["crafting_table", "barrel[facing=up]", "furnace[facing=south]", "bookshelf"],
             "tavern": ["barrel[facing=up]", "barrel[facing=up]", "barrel[facing=up]", "smoker[facing=south]"],
             "shop": ["barrel[facing=up]", "chest[facing=south]", "lectern[facing=south]", "barrel[facing=up]"],
             "hall": ["bookshelf", "bookshelf", "lectern[facing=south]", "chest[facing=south]"],
             "upstairs": ["bookshelf", "chest[facing=south]", "barrel[facing=up]", "composter"]}[kind]
    for (x, z), it in zip(cand, items):
        if free(x, z, 3):
            put(x, y, z, it)
            # a lantern needs a full top under it (not a chest, composter or lectern)
            if it.split("[")[0] not in NO_TOP_CENTER:
                put(x, y + 1, z, "lantern[hanging=false]")
    w, d = x1 - x0 - 1, z1 - z0 - 1
    if w < 3 or d < 3:
        return
    cx, cz = (x0 + x1) // 2, (z0 + z1) // 2
    rug = RUGS[(x0 * 7 + z0 * 3 + y) % len(RUGS)]
    for x in range(cx - min(2, w // 2 - 1), cx + min(2, w // 2 - 1) + 1):
        for z in range(cz - min(1, d // 2 - 1), cz + min(1, d // 2 - 1) + 1):
            if free(x, z, 1) and get(x, y - 1, z) != "minecraft:air":
                put(x, y, z, f"{rug}_carpet")
    # table with a candle and two chairs, if there's room to walk around it
    tx, tz = cx + (1 if w >= 6 else 0), cz
    if w >= 5 and d >= 4 and free(tx, tz, 3) and free(tx - 1, tz) and free(tx + 1, tz):
        put(tx, y, tz, "spruce_fence")
        put(tx, y + 1, tz, "spruce_pressure_plate")
        put(tx - 1, y, tz, "spruce_stairs[facing=east,half=bottom,shape=straight]")
        put(tx + 1, y, tz, "spruce_stairs[facing=west,half=bottom,shape=straight]")
    # shelves along the middle of the longest wall
    if w >= d and w >= 7:
        for x in range(cx - 1, cx + 2):
            if free(x, z0 + 1, 2) and get(x, y, z0) != "minecraft:air":
                put(x, y, z0 + 1, "bookshelf" if kind != "tavern" else "barrel[facing=up]")
                put(x, y + 1, z0 + 1, "flower_pot" if x != cx else "lantern[hanging=false]")


def front_door_pos(x0, z0, x1, z1, front):
    if front in ("north", "south"):
        return (x0 + x1) // 2, (z0 if front == "north" else z1)
    return (x0 if front == "west" else x1), (z0 + z1) // 2


def cottage(x0, z0, w, d, front, storeys=1, roof=None, plaster=None):
    x1, z1 = x0 + w - 1, z0 + d - 1
    y0 = surface(x0, z0) + 1
    roof = roof or mix(("spruce", 4), ("dark_oak", 2), ("deepslate_tile", 1))
    plaster = plaster or mix(("calcite", 3), ("white_terracotta", 1), ("mushroom_stem", 1))
    # foundation and floor
    fill(x0, y0 - 1, z0, x1, y0 - 1, z1, "spruce_planks")
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if x in (x0, x1) or z in (z0, z1):
                put(x, y0 - 1, z, stone_wall_block())
    fill(x0 + 1, y0, z0 + 1, x1 - 1, y0 + 4 * storeys, z1 - 1, "air")
    # ground floor stone, upper floors timber
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if x in (x0, x1) or z in (z0, z1):
                for y in range(y0, y0 + 3):
                    put(x, y, z, stone_wall_block() if (storeys > 1 or rng.random() < 0.15) else plaster)
    if storeys == 1:
        timber_walls(x0, z0, x1, z1, y0, 4, plaster)
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if x in (x0, x1) or z in (z0, z1):
                    put(x, y0, z, stone_wall_block())
        top = y0 + 4
    else:
        fill(x0, y0 + 3, z0, x1, y0 + 3, z1, "dark_oak_planks")
        # jettied upper floor overhangs by 1
        ux0, uz0, ux1, uz1 = x0 - 1, z0 - 1, x1 + 1, z1 + 1
        if front in ("north", "south"):
            ux0, ux1 = x0, x1
        else:
            uz0, uz1 = z0, z1
        fill(ux0, y0 + 3, uz0, ux1, y0 + 3, uz1, "dark_oak_planks")
        timber_walls(ux0, uz0, ux1, uz1, y0 + 4, 4, plaster)
        fill(ux0 + 1, y0 + 4, uz0 + 1, ux1 - 1, y0 + 7, uz1 - 1, "air")
        windows(ux0, uz0, ux1, uz1, y0 + 5, 3)
        x0r, z0r, x1r, z1r = ux0, uz0, ux1, uz1
        top = y0 + 8
    windows(x0, z0, x1, z1, y0 + 1, 3)
    if storeys == 1:
        x0r, z0r, x1r, z1r = x0, z0, x1, z1
    along = "x" if (front in ("north", "south")) == (w < d) else "z"
    # ridge runs along the longer side
    along = "x" if (x1r - x0r) >= (z1r - z0r) else "z"
    gable_roof(x0r, z0r, x1r, z1r, top, roof, along, plaster)
    # door, step, lantern, flower box
    dx, dz = front_door_pos(x0, z0, x1, z1, front)
    door(dx, y0, dz, front)
    ox, oz = DXZ[front]
    put(dx + ox, y0 - 1, dz + oz, "cobblestone")
    side = (1, 0) if front in ("north", "south") else (0, 1)
    put(dx + ox + side[0], y0 + 2, dz + oz + side[1], "lantern[hanging=false]") if False else None
    put(dx + side[0] + ox, y0 + 2, dz + side[1] + oz, f"{'blue' if rng.random() < .6 else 'yellow'}_wall_banner[facing={front}]")
    # chimney
    cx, cz = (x1 - 1, z0 + 1) if rng.random() < .5 else (x0 + 1, z1 - 1)
    for y in range(y0, top + max(w, d) // 2 + 2):
        put(cx, y, cz, "cobblestone" if rng.random() < .7 else "stone_bricks")
    put(cx, top + max(w, d) // 2 + 2, cz, "campfire[lit=true,signal_fire=false]")
    beds(x0, z0, x1, z1, y0, front, 2 if (w >= 9 or storeys > 1) else 1)
    interior(x0, z0, x1, z1, y0, "house")
    if storeys > 1:
        interior(x0r, z0r, x1r, z1r, y0 + 4, "upstairs")
    mark(x0, z0, x1, z1, 2)


BED_COLORS = ("red", "brown", "gray", "black", "white", "light_gray")


def beds(x0, z0, x1, z1, y, front, n):
    """Beds against the back wall, so villagers can settle here."""
    back = OPP[front]
    bx, bz = DXZ[back]
    cx, cz = (x0 + x1) // 2, (z0 + z1) // 2
    offs = (-2, 2) if n == 2 else (-2,)
    placed = 0
    for o in offs:
        if back in ("north", "south"):
            hx = cx + o
            hz = z0 + 1 if back == "north" else z1 - 1
        else:
            hz = cz + o
            hx = x0 + 1 if back == "west" else x1 - 1
        fx, fz = hx - bx, hz - bz
        if get(hx, y, hz) != "minecraft:air" or get(fx, y, fz) != "minecraft:air":
            continue
        color = rng.choice(BED_COLORS)
        put(hx, y, hz, f"{color}_bed[part=head,facing={back},occupied=false]")
        put(fx, y, fz, f"{color}_bed[part=foot,facing={back},occupied=false]")
        placed += 1
        mob("villager", fx - bx * 1, y, fz - bz * 1)
    # a light under the ceiling so nothing spawns inside
    put(cx, y + 2, cz, "lantern[hanging=true]") if get(cx, y + 3, cz) != "minecraft:air" else None
    return placed


def tavern(x0, z0):
    w, d = 21, 15
    x1, z1 = x0 + w - 1, z0 + d - 1
    y0 = surface(x0, z0) + 1
    fill(x0, y0 - 1, z0, x1, y0 - 1, z1, "spruce_planks")
    stone_box(x0, y0, z0, x1, y0 + 3, z1)
    fill(x0, y0 + 4, z0, x1, y0 + 4, z1, "dark_oak_planks")
    timber_walls(x0, z0, x1, z1, y0 + 5, 5, "calcite")
    fill(x0 + 1, y0 + 5, z0 + 1, x1 - 1, y0 + 8, z1 - 1, "air")
    windows(x0, z0, x1, z1, y0 + 1, 3)
    windows(x0, z0, x1, z1, y0 + 6, 3)
    gable_roof(x0, z0, x1, z1, y0 + 10, "spruce", "x", "calcite")
    # cross gable over the entrance
    gable_roof(x0 + 7, z1 - 4, x0 + 13, z1 + 2, y0 + 10, "spruce", "z", "calcite")
    door(x0 + 10, y0, z1, "north")
    put(x0 + 10, y0 + 2, z1 + 1, "yellow_wall_banner[facing=north]")
    # bar, tables, barrels
    fill(x0 + 2, y0, z0 + 3, x0 + 10, y0, z0 + 3, "spruce_slab[type=top]")
    for x in range(x0 + 2, x1 - 1, 2):
        put(x, y0, z0 + 1, "barrel[facing=up]")
    for x, z in ((x0 + 5, z0 + 8), (x0 + 12, z0 + 8), (x0 + 16, z0 + 5)):
        put(x, y0, z, "spruce_fence")
        put(x, y0 + 1, z, "spruce_pressure_plate")
        put(x - 1, y0, z, "spruce_stairs[facing=east]")
        put(x + 1, y0, z, "spruce_stairs[facing=west]")
    for y in range(y0 + 1, y0 + 4):
        put(x0 + 10, y, z0 + 8, "air")
    for x in range(x0 + 2, x1 - 1, 4):
        put(x, y0 + 3, z0 + 7, "lantern[hanging=true]")
    for x in range(x0 + 3, x1 - 1, 5):
        for z in (z0 + 4, z1 - 3):
            if get(x, y0 + 8, z) == "minecraft:air":
                put(x, y0 + 8, z, "lantern[hanging=true]")
    interior(x0, z0, x1, z1, y0, "tavern")
    interior(x0, z0, x1, z1, y0 + 5, "upstairs")
    # outdoor seating
    for x in range(x0 + 1, x1, 5):
        put(x, y0 - 1, z1 + 3, "spruce_planks")
        put(x, y0, z1 + 3, "spruce_fence")
        put(x, y0 + 1, z1 + 3, "spruce_pressure_plate")
        put(x - 1, y0, z1 + 3, "spruce_stairs[facing=east]")
        put(x + 1, y0, z1 + 3, "spruce_stairs[facing=west]")
    # chimney
    for y in range(y0, y0 + 18):
        put(x0 + 2, y, z0 + 2, "stone_bricks")
    NPCS["tavern_keeper"] = [x0 + 6, y0, z0 + 4]
    mark(x0, z0, x1, z1 + 4, 2)


def blacksmith(x0, z0):
    w, d = 17, 13
    x1, z1 = x0 + w - 1, z0 + d - 1
    y0 = surface(x0, z0) + 1
    fill(x0, y0 - 1, z0, x1, y0 - 1, z1, "stone_bricks")
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            put(x, y0 - 1, z, mix(("stone_bricks", 2), ("cobblestone", 1), ("polished_andesite", 1)))
    # closed back half (workshop), open front with posts
    stone_box(x0, y0, z0, x1, y0 + 4, z0 + 5, floor="stone_bricks")
    for x in range(x0, x1 + 1, 4):
        for y in range(y0, y0 + 5):
            put(x, y, z1, "dark_oak_log[axis=y]")
    for x in range(x0, x1 + 1):
        put(x, y0 + 5, z1, "dark_oak_log[axis=x]")
    for z in range(z0 + 6, z1 + 1):
        put(x0, y0 + 5, z, "dark_oak_log[axis=z]")
        put(x1, y0 + 5, z, "dark_oak_log[axis=z]")
    gable_roof(x0, z0, x1, z1, y0 + 5, "deepslate_tile", "x", "stone_bricks")
    # forge: hearth with lava, chimney
    fill(x0 + 2, y0, z0 + 6, x0 + 6, y0 + 2, z0 + 8, "bricks")
    put(x0 + 4, y0 + 1, z0 + 8, "lava_cauldron")
    put(x0 + 3, y0 + 1, z0 + 8, "blast_furnace[facing=south,lit=true]")
    put(x0 + 5, y0 + 1, z0 + 8, "campfire[lit=true]")
    for y in range(y0 + 3, y0 + 16):
        put(x0 + 4, y, z0 + 7, "stone_bricks" if y % 3 else "cobblestone")
    put(x0 + 8, y0, z0 + 9, "anvil[facing=east]")
    NPC_SPOTS_LIFE["forge"] = [x0 + 8, y0, z0 + 9]     # the smith's hammer rings here by day (TownAmbience)
    put(x0 + 10, y0, z0 + 9, "grindstone[face=floor,facing=east]")
    put(x0 + 12, y0, z0 + 7, "smithing_table")
    put(x0 + 13, y0, z0 + 7, "water_cauldron[level=3]")
    put(x0 + 14, y0, z0 + 10, "barrel[facing=up]")
    put(x1 - 1, y0, z0 + 1, "chest[facing=south]")
    for x in (x0, x1):
        put(x, y0 + 3, z1 + 1, "blue_wall_banner[facing=south]")
    door(x0 + 8, y0, z0 + 5, "south")
    interior(x0, z0, x1, z0 + 5, y0, "shop")
    for x in (x0 + 4, x0 + 12):
        put(x, y0 + 4, z0 + 9, "lantern[hanging=true]") if get(x, y0 + 5, z0 + 9) != "minecraft:air" else None
    NPCS["blacksmith"] = [x0 + 9, y0, z0 + 10]
    mark(x0, z0, x1, z1, 2)


def alchemist_tower(cx, cz):
    y0 = surface(cx, cz) + 1
    r = 5
    round_tower(cx, cz, r, y0, 14, roof=False)
    # white plaster upper levels with timber, balcony
    for dx in range(-r - 1, r + 2):
        for dz in range(-r - 1, r + 2):
            d = dx * dx + dz * dz
            if d <= (r + 1) ** 2 + r + 1:
                put(cx + dx, y0 + 14, cz + dz, "dark_oak_planks")
                if d > r * r + r:
                    put(cx + dx, y0 + 15, cz + dz, "dark_oak_fence")
    for dx in range(-r + 1, r):
        for dz in range(-r + 1, r):
            d = dx * dx + dz * dz
            if d <= (r - 1) ** 2 + r - 1:
                edge = d > (r - 2) ** 2 + r - 2
                for y in range(y0 + 15, y0 + 21):
                    if edge:
                        post = dx == 0 or dz == 0 or abs(dx) == abs(dz)
                        put(cx + dx, y, cz + dz, "dark_oak_log[axis=y]" if post else "calcite")
                    else:
                        put(cx + dx, y, cz + dz, "air")
    for dx, dz in ((r - 1, 0), (-r + 1, 0), (0, r - 1), (0, -r + 1)):
        put(cx + dx, y0 + 17, cz + dz, "light_blue_stained_glass")
        put(cx + dx, y0 + 18, cz + dz, "light_blue_stained_glass")
    steep_spire(cx, cz, r - 1, y0 + 21, "waxed_weathered_cut_copper", "gold_block")
    # door + purple accents
    door(cx + r, y0, cz, "east")
    for dz in (-2, 2):
        put(cx + r + 1, y0 + 8, cz + dz, "purple_wall_banner[facing=east]")
        put(cx + r + 1, y0 + 2, cz + dz, "lantern[hanging=false]") if False else None
    put(cx + 2, y0, cz - 2, "brewing_stand")
    put(cx + 2, y0, cz + 2, "cauldron")
    put(cx - 2, y0, cz, "bookshelf")
    put(cx - 2, y0 + 1, cz, "bookshelf")
    NPCS["alchemist"] = [cx + 1, y0, cz]
    # herb garden with greenhouse
    gx0, gz0 = cx + 8, cz - 9
    gy = surface(gx0 + 7, gz0 + 9)
    for x in range(gx0, gx0 + 14):
        for z in range(gz0, gz0 + 18):
            for yy in range(gy + 1, gy + 4):
                put(x, yy, z, "air")
            for yy in range(GROUND - 2, gy):
                put(x, yy, z, "dirt")
            put(x, gy, z, "grass_block")
            HMAP[x, z] = gy
            if x in (gx0, gx0 + 13) or z in (gz0, gz0 + 17):
                if not (x == gx0 and abs(z - cz) <= 1):
                    put(x, surface(x, z) + 1, z, "spruce_fence")
            elif (z - gz0) % 3 == 0:
                put(x, surface(x, z), z, "water") if x == gx0 + 7 else put(x, surface(x, z), z, "dirt_path")
            else:
                put(x, surface(x, z), z, "farmland[moisture=7]")
                put(x, surface(x, z) + 1, z, mix(("potatoes[age=7]", 1), ("carrots[age=7]", 1),
                                                   ("beetroots[age=3]", 1), ("sweet_berry_bush[age=3]", 0.5)))
    mark(cx - r - 2, cz - 10, gx0 + 14, cz + 10, 1)



def alchemist_house(cx, cz):
    """Timber house with a green copper roof, glass greenhouse and herb garden (concept map)."""
    x0, z0 = cx - 6, cz - 5
    cottage(x0, z0, 13, 11, "east", 2, roof="waxed_weathered_cut_copper", plaster="calcite")
    y0 = surface(x0, z0) + 1
    x1 = x0 + 12
    put(x1 - 2, y0, cz - 2, "brewing_stand")
    put(x1 - 2, y0, cz + 3, "cauldron")
    put(x1 - 1, y0, cz - 3, "bookshelf")
    put(x1 - 1, y0 + 1, cz - 3, "bookshelf")
    for dz in (-2, 2):
        put(x1 + 1, y0 + 2, cz + dz, "purple_wall_banner[facing=east]")
    NPCS["alchemist"] = [x1 - 2, y0, cz]
    # herb pergola behind the house, away from the west road (it used to sit north of the house, out on the
    # street: play test 2026-12-18 "the garden next to the tavern blocks the road")
    gx0, gz0, gx1, gz1 = x0, z0 + 13, x0 + 10, z0 + 21
    gy = y0 - 1
    for x in range(gx0, gx1 + 1):
        for z in range(gz0, gz1 + 1):
            for yy in range(GROUND - 2, gy):
                put(x, yy, z, "dirt")
            for yy in range(gy + 1, gy + 9):
                put(x, yy, z, "air")
            HMAP[x, z] = gy
            edge = x in (gx0, gx1) or z in (gz0, gz1)
            put(x, gy, z, "stone_bricks" if edge else ("moss_block" if (x + z) % 3 else "podzol"))
            if edge:
                corner = x in (gx0, gx1) and z in (gz0, gz1)
                post = corner or (x - gx0) % 3 == 0 and z in (gz0, gz1) or (z - gz0) % 3 == 0 and x in (gx0, gx1)
                for yy in range(gy + 1, gy + 4):
                    put(x, yy, z, "dark_oak_log[axis=y]" if post else ("spruce_fence" if yy == gy + 1 else "air"))
                put(x, gy + 4, z, "dark_oak_log[axis=y]" if post else "spruce_planks")
            else:
                put(x, gy + 1, z, mix(("fern", 2), ("allium", 1), ("azure_bluet", 1), ("short_grass", 2), ("air", 3)))
    # herb pergola roof: open timber slats with leaves growing over them (the glass greenhouse read as a cage)
    for x in range(gx0, gx1 + 1):
        for z in range(gz0, gz1 + 1):
            if x in (gx0, gx1) or z in (gz0, gz1):
                put(x, gy + 5, z, "spruce_slab[type=bottom]")
            elif (x - gx0) % 2 == 0:
                put(x, gy + 4, z, "spruce_slab[type=top]")
                if (x * 7 + z * 3) % 5 < 3:
                    put(x, gy + 5, z, "flowering_azalea_leaves[persistent=true]" if (x + z) % 4 == 0 else "azalea_leaves[persistent=true]")
    for yy in (gy + 1, gy + 2):
        put((gx0 + gx1) // 2, yy, gz0, "air")
    for lx in (gx0 + 3, gx1 - 3):
        put(lx, gy + 3, (gz0 + gz1) // 2, "lantern[hanging=true]")
        put(lx, gy + 4, (gz0 + gz1) // 2, "spruce_planks")
    # herb garden east of the house
    hx0, hz0 = x1 + 3, cz - 8
    hy = surface(hx0 + 5, hz0 + 8)
    for x in range(hx0, hx0 + 11):
        for z in range(hz0, hz0 + 17):
            for yy in range(hy + 1, hy + 4):
                put(x, yy, z, "air")
            for yy in range(GROUND - 2, hy):
                put(x, yy, z, "dirt")
            put(x, hy, z, "grass_block")
            HMAP[x, z] = hy
            if x in (hx0, hx0 + 10) or z in (hz0, hz0 + 16):
                if not (x == hx0 and abs(z - cz) <= 1) and not (x == hx0 + 10 and abs(z - cz) <= 1):
                    put(x, hy + 1, z, "spruce_fence")
            elif (z - hz0) % 3 == 0:
                put(x, hy, z, "water" if x == hx0 + 5 else "dirt_path")
            else:
                put(x, hy, z, "farmland[moisture=7]")
                put(x, hy + 1, z, mix(("potatoes[age=7]", 1), ("carrots[age=7]", 1), ("beetroots[age=3]", 1)))
    # path through the garden to the door
    for x in range(x1 + 1, hx0 + 11):
        put(x, hy, cz, "dirt_path")
        put(x, hy + 1, cz, "air")
    mark(x0 - 2, z0 - 2, hx0 + 12, gz1 + 2, 1)


def compound(x0, z0, x1, z1, gates, yard=False):
    """Low stone wall with pillars around a hall's grounds, iron-bar gates (concept map)."""
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if not (x in (x0, x1) or z in (z0, z1)):
                continue
            if any(abs(x - gx) <= 1 and abs(z - gz) <= 1 for gx, gz in gates):
                continue
            y = surface(x, z)
            if get(x, y + 1, z) != "minecraft:air" and "grass" not in get(x, y + 1, z) and "fern" not in get(x, y + 1, z):
                continue
            pillar = (x - x0) % 8 == 0 and (z - z0) % 8 == 0 or (x in (x0, x1) and z in (z0, z1))
            put(x, y + 1, z, "stone_bricks")
            put(x, y + 2, z, "stone_bricks" if pillar else "stone_brick_wall")
            if pillar:
                put(x, y + 3, z, "stone_brick_slab[type=bottom]")
    for gx, gz in gates:
        for d in (-2, 2):
            px, pz = (gx + d, gz) if gz in (z0, z1) else (gx, gz + d)
            y = surface(px, pz)
            for yy in range(y + 1, y + 4):
                put(px, yy, pz, "stone_bricks")
            put(px, y + 4, pz, "lantern[hanging=false]")
        # paved way in
        for d in range(-1, 2):
            px, pz = (gx + d, gz) if gz in (z0, z1) else (gx, gz + d)
            put(px, surface(px, pz), pz, "stone_bricks")
    if yard:
        # training yard: practice posts and targets
        tx, tz = yard
        for i in range(3):
            y = surface(tx + i * 4, tz)
            put(tx + i * 4, y + 1, tz, "spruce_fence")
            put(tx + i * 4, y + 2, tz, "hay_block")
            put(tx + i * 4, y + 3, tz, "carved_pumpkin[facing=south]")
        y = surface(tx + 4, tz + 6)
        put(tx + 4, y + 1, tz + 6, "target")
        for x in range(tx - 2, tx + 12):
            for z in range(tz - 2, tz + 9):
                if get(x, surface(x, z), z) == "minecraft:grass_block":
                    put(x, surface(x, z), z, mix(("coarse_dirt", 2), ("gravel", 1), ("grass_block", 1)))

def guard_tower(cx, cz, name=None, h=18, s=4):
    """Square stone tower with an open wooden lookout and a dark roof (style sheet)."""
    y0 = surface(cx, cz) + 1
    x0, z0, x1, z1 = cx - s, cz - s, cx + s, cz + s
    fill(x0, y0 - 1, z0, x1, y0 - 1, z1, "spruce_planks")
    stone_box(x0, y0, z0, x1, y0 + h - 1, z1)
    for y in range(y0 + 5, y0 + h, 5):
        fill(x0 + 1, y, z0 + 1, x1 - 1, y, z1 - 1, "spruce_planks")   # the ladder by the wall goes through
        for i in range(4):
            put(cx, y - 1 - i, cz, "ladder[facing=north]") if False else None
    for y in range(y0, y0 + h):
        put(cx, y, z0 + 1, "ladder[facing=south]")
        put(cx, y, cz, "air") if False else None
    for y in range(y0 + 5, y0 + h, 5):
        put(cx, y, z0 + 1, "ladder[facing=south]")
    # lookout
    ly = y0 + h
    fill(x0 - 1, ly, z0 - 1, x1 + 1, ly, z1 + 1, "spruce_planks")
    put(cx, ly, z0 + 1, "ladder[facing=south]")
    for x in range(x0 - 1, x1 + 2):
        for z in range(z0 - 1, z1 + 2):
            if x in (x0 - 1, x1 + 1) or z in (z0 - 1, z1 + 1):
                corner = x in (x0 - 1, x1 + 1) and z in (z0 - 1, z1 + 1)
                put(x, ly + 1, z, "dark_oak_log[axis=y]" if corner else "spruce_fence")
                for y in range(ly + 2, ly + 4):
                    if corner:
                        put(x, y, z, "dark_oak_log[axis=y]")
    pyramid_roof(x0 - 1, z0 - 1, x1 + 1, z1 + 1, ly + 4, "spruce", 1, None)
    top = ly + 4 + s + 3
    for y in range(ly + 4, top + 3):
        if get(cx, y, cz) == "minecraft:air" or y >= top:
            put(cx, y, cz, "dark_oak_fence")
    put(cx + 1, top + 1, cz, "blue_wool")
    put(cx + 2, top + 1, cz, "yellow_wool")
    put(cx + 1, top + 2, cz, "yellow_wool")
    put(cx + 2, top + 2, cz, "blue_wool")
    put(cx, ly + 3, cz, "bell[attachment=ceiling,facing=south]") if False else None
    door(cx, y0, z1, "north")
    banner(cx - 2, y0 + 6, z1 + 1, "south")
    banner(cx + 2, y0 + 6, z1 + 1, "south", "yellow")
    if name:
        NPCS[name] = [cx + 1, y0, cz + 1]
    mark(x0 - 1, z0 - 1, x1 + 1, z1 + 1, 2)
    return ly


def stone_hall(x0, z0, w, d, front, npc=None, courtyard=True, colors=("blue", "yellow")):
    """Big stone hall with dark roof and tall windows (class hall, clan registrar)."""
    x1, z1 = x0 + w - 1, z0 + d - 1
    y0 = surface(x0, z0) + 1
    h = 9
    fill(x0, y0 - 1, z0, x1, y0 - 1, z1, "polished_andesite")
    stone_box(x0, y0, z0, x1, y0 + h - 1, z1, floor="polished_andesite")
    # buttresses + tall windows
    # tall windows halfway between the buttresses (every 4 from the corner), never against one
    for x in range(x0 + 2, x1 - 1, 4):
        for z in (z0, z1):
            for y in range(y0 + 2, y0 + 7):
                put(x, y, z, "glass_pane" if y < y0 + 6 else "stone_bricks")
    for z in range(z0 + 2, z1 - 1, 4):
        for x in (x0, x1):
            for y in range(y0 + 2, y0 + 6):
                put(x, y, z, "glass_pane")
    fdx, fdz = front_door_pos(x0, z0, x1, z1, front)
    for x in range(x0, x1 + 1, 4):
        for z, oz in ((z0 - 1, z0), (z1 + 1, z1)):
            if oz == fdz and abs(x - fdx) <= 1:
                continue  # never block the front door
            for y in range(y0, y0 + 6):
                put(x, y, z, "stone_bricks" if y < y0 + 5 else "stone_brick_stairs[facing=" + ("south" if z < z0 else "north") + "]")
    fill(x0, y0 + h, z0, x1, y0 + h, z1, "stone_bricks")
    along = "x" if w >= d else "z"
    gable_roof(x0, z0, x1, z1, y0 + h, "deepslate_tile", along, "stone_bricks")
    # front entrance with porch roof and banners
    dx, dz = front_door_pos(x0, z0, x1, z1, front)
    ox, oz = DXZ[front]
    for i in (-1, 0, 1):
        sx, sz = (dx + i, dz) if front in ("north", "south") else (dx, dz + i)
        for y in range(y0, y0 + 4):
            # only the door itself is open: the wall stays whole around it
            put(sx, y, sz, "air" if i == 0 and y < y0 + 2 else "stone_bricks")
    door(dx, y0, dz, OPP[front])
    for i in (-3, 3):
        bx, bz = (dx + i, dz + oz) if front in ("north", "south") else (dx + ox, dz + i)
        for y in range(y0 + 4, y0 + 8):
            pass
        banner(bx, y0 + 6, bz, front, colors[0])
        banner(bx, y0 + 5, bz, front, colors[0]) if False else None
    for i in (-5, 5):
        bx, bz = (dx + i, dz + oz) if front in ("north", "south") else (dx + ox, dz + i)
        banner(bx, y0 + 6, bz, front, colors[1])
    # steps
    for i in range(-2, 3):
        sx, sz = (dx + i, dz + oz) if front in ("north", "south") else (dx + ox, dz + i)
        put(sx, y0 - 1, sz, "stone_bricks")
    # inside: carpet aisle, lectern, lanterns
    if front in ("north", "south"):
        for z in range(z0 + 1, z1):
            put(dx, y0, z, "blue_carpet")
    else:
        for x in range(x0 + 1, x1):
            put(x, y0, dz, "blue_carpet")
    # chandeliers: chains down from the ceiling so the light reaches the floor
    for x in range(x0 + 3, x1 - 1, 5):
        for z in range(z0 + 3, z1 - 1, 5):
            for y in range(y0 + 5, y0 + h):
                put(x, y, z, "chain[axis=y]")
            put(x, y0 + 4, z, "lantern[hanging=true]")
    interior(x0, z0, x1, z1, y0, "hall")
    ix, iz = x0 + w // 2, z0 + d // 2
    put(ix - ox * (w // 2 - 3 if front in ("east", "west") else 0), y0, iz - oz * (d // 2 - 3 if front in ("north", "south") else 0), "lectern[facing=" + front + "]")
    if npc:
        NPCS[npc] = [ix - ox * (w // 2 - 4 if front in ("east", "west") else 0), y0,
                     iz - oz * (d // 2 - 4 if front in ("north", "south") else 0)]
    mark(x0, z0, x1, z1, 2)
    if courtyard:
        # low wall courtyard in front with a gate
        if front in ("north", "south"):
            cz0, cz1 = (z0 - 12, z0 - 1) if front == "north" else (z1 + 1, z1 + 12)
            cx0, cx1 = x0, x1
        else:
            cx0, cx1 = (x0 - 12, x0 - 1) if front == "west" else (x1 + 1, x1 + 12)
            cz0, cz1 = z0, z1
        for x in range(cx0, cx1 + 1):
            for z in range(cz0, cz1 + 1):
                if ROAD_MASK[x, z]:
                    continue
                edge = x in (cx0, cx1) or z in (cz0, cz1)
                far = (front == "north" and z == cz0) or (front == "south" and z == cz1) or \
                      (front == "west" and x == cx0) or (front == "east" and x == cx1)
                y = surface(x, z)
                if edge and (x in (cx0, cx1) and front in ("north", "south") or z in (cz0, cz1) and front in ("east", "west") or far):
                    gate = far and (abs(x - dx) <= 1 if front in ("north", "south") else abs(z - dz) <= 1)
                    if not gate:
                        put(x, y + 1, z, "stone_bricks")
                        put(x, y + 2, z, "stone_brick_wall" if (x + z) % 6 else "lantern")
                    else:
                        put(x, y, z, mix(*SQUARE))
                elif (abs(x - dx) <= 1 if front in ("north", "south") else abs(z - dz) <= 1):
                    put(x, y, z, mix(*SQUARE))
        mark(cx0, cz0, cx1, cz1, 1)


def stall(x, z, c1, c2):
    y = surface(x, z) + 1
    for dx, dz in ((0, 0), (3, 0), (0, 3), (3, 3)):
        put(x + dx, y, z + dz, "spruce_fence")
        put(x + dx, y + 1, z + dz, "spruce_fence")
    for dx in range(-1, 5):
        for dz in range(-1, 5):
            put(x + dx, y + 2, z + dz, f"{c1 if (dx + 1) % 2 == 0 else c2}_wool")
    put(x + 1, y, z, rng.choice(["barrel[facing=up]", "composter", "cartography_table", "loom[facing=south]",
                                  "stonecutter[facing=south]", "fletching_table", "smoker[facing=south]", "cauldron"]))
    put(x + 2, y, z, "spruce_slab[type=top]")
    mob("villager", x + 1, y, z + 1)
    put(x + 1, y, z + 3, mix(("composter", 1), ("hay_block", 1), ("melon", 1), ("pumpkin", 1)))
    put(x + 2, y, z + 3, "spruce_slab[type=top]")
    put(x + 2, y + 1, z + 3, mix(("cake", 1), ("flower_pot", 1), ("candle[lit=true]", 1), ("air", 1)))


def fountain(cx, cz):
    """Raised octagonal basin, after the market fountains of old European squares (and the medieval stone
    fountain builds on Grabcraft / Planet Minecraft): water held a block above the paving inside a stone
    parapet, lanterns on the parapet corners, and a slender carved column with an upper bowl.

    Play test 2026-12-17: villagers and cats kept walking into the old flush pool (its rim was a half slab).
    The parapet is a stone brick wall, which counts as 1.5 blocks tall, so no mob can step or path over it,
    and there are no steps or stairs outside it to climb on. All water is held in on every side."""
    y = GROUND
    R, CUT = 6, 9                       # octagon: max(|dx|,|dz|) <= R and |dx| + |dz| <= CUT

    def inside(dx, dz):
        return max(abs(dx), abs(dz)) <= R and abs(dx) + abs(dz) <= CUT

    cells = [(dx, dz) for dx in range(-R, R + 1) for dz in range(-R, R + 1) if inside(dx, dz)]
    def edge(c, ring):
        return any((c[0] + a, c[1] + b) not in ring for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1)))
    full = set(cells)
    rim = {c for c in cells if edge(c, full)}
    # A wall touching the water would be waterlogged when the structure is placed (the game keeps liquids next
    # to waterloggable blocks) and spill out over the square: play test 2026-12-18 flooded the market. So a
    # ring of full stone caps sits between the water and the wall parapet.
    cap = {c for c in cells if c not in rim and edge(c, full - rim)}
    for dx, dz in cells:
        x, z = cx + dx, cz + dz
        put(x, y - 2, z, "stone_bricks")
        if (dx, dz) in rim:
            put(x, y - 1, z, "stone_bricks")
            put(x, y, z, "polished_andesite")
            put(x, y + 1, z, "stone_brick_wall")
            put(x, y + 2, z, "air")
        elif (dx, dz) in cap:
            put(x, y - 1, z, "stone_bricks")
            put(x, y, z, "stone_bricks")
            put(x, y + 1, z, "polished_andesite")
            put(x, y + 2, z, "air")
        else:
            put(x, y - 1, z, "mossy_stone_bricks" if (dx * 7 + dz * 3) % 4 == 0 else "stone_bricks")
            put(x, y, z, "water")
            put(x, y + 1, z, "water")
            put(x, y + 2, z, "air")
    # lanterns on the eight corners of the parapet
    for dx, dz in ((R, CUT - R), (R, R - CUT), (-R, CUT - R), (-R, R - CUT),
                   (CUT - R, R), (R - CUT, R), (CUT - R, -R), (R - CUT, -R)):
        put(cx + dx, y + 2, cz + dz, "lantern[hanging=false]")
    # centre: a plinth just above the water, a flared base, a slim shaft and an upper bowl brimming with water
    fill(cx - 1, y, cz - 1, cx + 1, y + 1, cz + 1, "stone_bricks")
    put(cx, y + 2, cz, "chiseled_stone_bricks")
    for f, (dx, dz) in DXZ.items():
        put(cx + dx, y + 2, cz + dz, f"stone_brick_stairs[facing={OPP[f]},half=bottom]")
    put(cx, y + 3, cz, "stone_brick_wall")
    put(cx, y + 4, cz, "chiseled_stone_bricks")
    for dx in range(-1, 2):
        for dz in range(-1, 2):
            if (dx, dz) == (0, 0):
                put(cx, y + 5, cz, "water")
            elif dx == 0 or dz == 0:
                f = {(1, 0): "east", (-1, 0): "west", (0, 1): "south", (0, -1): "north"}[(dx, dz)]
                put(cx + dx, y + 5, cz + dz, f"stone_brick_stairs[facing={OPP[f]},half=top]")
            else:
                put(cx + dx, y + 5, cz + dz, "stone_brick_slab[type=top]")
    # sea pickles glow softly on the pool floor at night; lily pads on the surface
    for dx, dz in ((3, 0), (-3, 0), (0, 3), (0, -3)):
        put(cx + dx, y, cz + dz, "sea_pickle[pickles=3,waterlogged=true]")
    for dx, dz in ((3, 2), (-2, 3), (-3, -2), (2, -3)):
        put(cx + dx, y + 2, cz + dz, "lily_pad")
    mark(cx - 7, cz - 7, cx + 7, cz + 7)
    REGIONS["fountain"] = [cx - 7, cz - 7, cx + 7, cz + 7]
    VIEWS["fountain"] = [cx + 9, GROUND + 1, cz + 9, cx, GROUND + 2, cz]


POSTERS = []  # parchment notices the mod puts up as text displays: pos (exact), facing, scale, background, lines
REGIONS = {}  # parts of the town that /kingdom admin town redo <name> can re-place on its own: [x0, z0, x1, z1]
SIGNS = []   # signs the mod places after the tiles (it sets their text): pos, block, facing, lines


YAW = {"south": 0, "west": 90, "north": 180, "east": -90}
# Every town villager stays inside the walls (the mod puts strays back); market merchants stay at their counter.
TOWN_HOME = [5, 5, SIZE - 6, SIZE - 6]


def market_stall(cx, cz, facing, c1, c2, goods, profession="farmer"):
    """Timber market stall: posts, a counter at the front, a back shelf with goods and a striped awning
    that slopes down over the counter. Opens toward `facing`."""
    fx, fz = DXZ[facing]          # toward the customers
    ax, az = fz, fx               # along the counter
    y = GROUND + 1
    def at(a, d):                 # a: -2..2 along, d: 0 front .. 2 back
        return cx + ax * a - fx * d, cz + az * a - fz * d
    for a in range(-2, 3):
        for d in range(0, 3):
            x, z = at(a, d)
            put(x, GROUND, z, "spruce_planks")
            for yy in range(y, y + 4):
                put(x, yy, z, "air")
    for a in (-2, 2):
        for d in (0, 2):
            x, z = at(a, d)
            for yy in range(y, y + 3):
                put(x, yy, z, "stripped_spruce_log[axis=y]")
    for a in range(-1, 2):
        x, z = at(a, 0)
        put(x, y, z, "spruce_slab[type=top]" if a else "barrel[facing=up]")
        x, z = at(a, 2)
        put(x, y, z, goods[(a + 1) % len(goods)])
        put(x, y + 1, z, "spruce_trapdoor[facing=%s,half=bottom,open=true]" % facing)
    for a in range(-2, 3):
        col = f"{c1 if a % 2 == 0 else c2}_wool"
        for d in (0, 1, 2):
            x, z = at(a, d)
            put(x, y + 3, z, col)
        x, z = at(a, -1)
        put(x, y + 2, z, col)
    x, z = at(0, 1)
    # play test 2026-12-17: stall villagers wandered off and left town. The merchant stands still behind the
    # counter, faces the customers and trades (the mod gives it the profession and keeps its stock up)
    hx0, hz0 = at(-2, 2)
    hx1, hz1 = at(2, 0)
    mob("villager", x, y, z, merchant=profession, yaw=YAW[facing],
        home=[min(hx0, hx1) - 1, min(hz0, hz1) - 1, max(hx0, hx1) + 1, max(hz0, hz1) + 1])
    x, z = at(-2, -1)
    put(x, y, z, mix(("pumpkin", 1), ("melon", 1), ("hay_block", 1), ("barrel[facing=up]", 1)))
    x, z = at(2, -1)
    put(x, y, z, "flower_pot")
    mark(min(at(-2, -1)[0], at(2, 2)[0]), min(at(-2, -1)[1], at(2, 2)[1]),
         max(at(-2, -1)[0], at(2, 2)[0]), max(at(-2, -1)[1], at(2, 2)[1]))


def quest_board(cx, z, y):
    """Bounty board (play test 2026-12-17: the small sign notices couldn't be read and the board looked plain).
    After the notice boards of RPG towns and medieval Minecraft builds: a wide timber frame on a stone step
    under its own shingled roof, a dark board with three big parchment posters and a gold title. The posters
    are text displays the mod puts up (about twice the size of sign text, always lit, short lines), not signs.
    The Bounty Master stands beside it, never in front. Faces north."""
    for x in range(cx - 5, cx + 6):
        put(x, GROUND, z, "stone_bricks")
        put(x, GROUND, z - 1, "polished_andesite")
    # posts and a 7x4 board of dark planks, a carved beam over it
    for x in (cx - 4, cx + 4):
        for yy in range(y, y + 5):
            put(x, yy, z, "dark_oak_log[axis=y]")
    for x in range(cx - 3, cx + 4):
        put(x, y, z, "stone_brick_slab[type=top]" if x not in (cx - 3, cx + 3) else "stone_bricks")
        for yy in range(y + 1, y + 4):
            put(x, yy, z, "dark_oak_planks")
        put(x, y + 4, z, "stripped_dark_oak_log[axis=x]")
    # shingled roof over the board, eaves on both sides
    for x in range(cx - 5, cx + 6):
        put(x, y + 5, z - 1, "spruce_stairs[facing=south,half=bottom,shape=straight]")
        put(x, y + 5, z, "spruce_planks")
        put(x, y + 5, z + 1, "spruce_stairs[facing=north,half=bottom,shape=straight]")
        put(x, y + 6, z, "spruce_slab[type=bottom]")
    for x in (cx - 5, cx + 5):
        put(x, y + 4, z - 1, "lantern[hanging=true]")
    # crates on one side, hay on the other
    put(cx - 6, y, z, "barrel[facing=up]")
    put(cx - 6, y + 1, z, "barrel[facing=up]")
    put(cx - 7, y, z, "barrel[facing=north]")
    put(cx + 6, y, z + 1, "hay_block")
    # the posters: 0.03 in front of the board face, bottom edge at the given height
    fz = z - 0.03
    POSTERS.append({"pos": [cx + 0.5, y + 4.15, fz], "facing": "north", "scale": 1.5, "background": "#00000000",
                    "lines": [{"text": "BOUNTY BOARD", "color": "#FFD24A", "bold": True}]})
    paper = "#FFEBDDB8"
    ink = "#3A2614"
    POSTERS.append({"pos": [cx - 2 + 0.5, y + 1.35, fz], "facing": "north", "scale": 0.75, "background": paper,
                    "lines": [{"text": "WANTED", "color": "#8E1B12", "bold": True},
                              {"text": "Duskblades", "color": ink}, {"text": "Mossback Trolls", "color": ink},
                              {"text": "Carrion Ghouls", "color": ink}, {"text": "Bloodthralls", "color": ink}]})
    POSTERS.append({"pos": [cx + 0.5, y + 1.35, fz], "facing": "north", "scale": 0.75, "background": paper,
                    "lines": [{"text": "BOUNTIES", "color": "#1F4F8E", "bold": True},
                              {"text": "Ask the", "color": ink}, {"text": "Bounty Master", "color": ink},
                              {"text": "Coins for each", "color": ink}, {"text": "3 at a time", "color": ink}]})
    POSTERS.append({"pos": [cx + 2 + 0.5, y + 1.35, fz], "facing": "north", "scale": 0.75, "background": paper,
                    "lines": [{"text": "BEWARE", "color": "#8E1B12", "bold": True},
                              {"text": "The Naga", "color": ink}, {"text": "stirs in the", "color": ink},
                              {"text": "swamps", "color": ink}]})
    mark(cx - 6, z - 1, cx + 5, z + 1)


def market_hall(x0, z0, x1, z1):
    """Market house on oak pillars, after the timber market halls of English market towns (Ledbury, Ross,
    Pembridge): an open ground floor where traders sell in the shade, a half-timbered upper room, a steep
    gable roof. The Market Trader works under it."""
    y = GROUND + 1
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            put(x, GROUND, z, "polished_andesite" if (x + z) % 2 else "stone_bricks")
            for yy in range(y, y + 3):
                put(x, yy, z, "air")
    for x in range(x0, x1 + 1, 3):
        for z in (z0, z1):
            put(x, GROUND, z, "stone_bricks")
            for yy in range(y, y + 3):
                put(x, yy, z, "dark_oak_log[axis=y]")
    # upper floor sticks out a block over the street on the long sides (jettied), on beams
    fill(x0, y + 3, z0 - 1, x1, y + 3, z1 + 1, "spruce_planks")
    for x in range(x0, x1 + 1, 3):
        put(x, y + 3, z0 - 1, "dark_oak_log[axis=z]")
        put(x, y + 3, z1 + 1, "dark_oak_log[axis=z]")
    timber_walls(x0, z0 - 1, x1, z1 + 1, y + 4, 4, plaster="calcite")
    for x in range(x0 + 2, x1 - 1, 3):
        for zz in (z0 - 1, z1 + 1):
            put(x, y + 5, zz, "glass_pane")
            put(x + 1, y + 5, zz, "glass_pane")
    gable_roof(x0, z0 - 1, x1, z1 + 1, y + 8, "spruce", "x")
    # lamps under the upper floor, between the pillars
    for x in range(x0 + 1, x1, 3):
        for z in (z0 + 1, z1 - 1):
            put(x, y + 2, z, "lantern[hanging=true]")
    # the traders' counters and goods along the back
    for x in range(x0 + 1, x1):
        if (x - x0) % 3 == 0:
            continue
        put(x, y, z0 + 1, mix(("barrel[facing=up]", 2), ("hay_block", 1), ("pumpkin", 1), ("melon", 1)))
    for x in (x0 + 4, x0 + 5, x1 - 5, x1 - 4):
        put(x, y, z0 + 2, "spruce_slab[type=top]")
    mark(x0 - 1, z0 - 2, x1 + 1, z1 + 2)


def plaza_tree(x, z):
    """A shade tree in a small grass planter with flowers (oak, persistent leaves)."""
    for dx in range(-1, 2):
        for dz in range(-1, 2):
            put(x + dx, GROUND, z + dz, "grass_block")
            if (dx, dz) != (0, 0):
                put(x + dx, GROUND + 1, z + dz, mix(("poppy", 1), ("cornflower", 1), ("oxeye_daisy", 1), ("short_grass", 2)))
    for dx in range(-2, 3):
        for dz in range(-2, 3):
            if max(abs(dx), abs(dz)) == 2:
                put(x + dx, GROUND, z + dz, "stone_bricks")
    for yy in range(GROUND + 1, GROUND + 6):
        put(x, yy, z, "oak_log[axis=y]")
    for dx in range(-2, 3):
        for dz in range(-2, 3):
            for yy, r in ((GROUND + 4, 2), (GROUND + 5, 2), (GROUND + 6, 1), (GROUND + 7, 0)):
                if abs(dx) <= r and abs(dz) <= r and not (abs(dx) == 2 and abs(dz) == 2) and get(x + dx, yy, z + dz) == "minecraft:air":
                    put(x + dx, yy, z + dz, "oak_leaves[persistent=true]")
    mark(x - 2, z - 2, x + 2, z + 2)


def market():
    cx, cz = SQUARE_C
    fountain(cx, cz)
    # ring of light paving around the fountain, a darker band at the edge of the square
    for x in range(cx - SQUARE_R, cx + SQUARE_R + 1):
        for z in range(cz - SQUARE_R, cz + SQUARE_R + 1):
            d = math.hypot(x - cx, z - cz)
            if d <= SQUARE_R and d > 6.5:
                # clean paving: stone bricks with a ring of polished andesite every 6 blocks, a little moss
                band = int(d) % 6 == 0
                put(x, GROUND, z, "polished_andesite" if band else mix(("stone_bricks", 14), ("mossy_stone_bricks", 1),
                                                                         ("cracked_stone_bricks", 1)))
            if 7 <= d <= 9.5:
                put(x, GROUND, z, "polished_andesite")
            elif 9.5 < d <= 10.5:
                put(x, GROUND, z, "stone_bricks")
            elif SQUARE_R - 1.5 <= d <= SQUARE_R:
                put(x, GROUND, z, "stone_bricks")
    # market house in the north-west corner, the bounty board in the south-east, shade trees, and stalls
    # lining each quarter of the square facing the fountain and the streets (real market squares are full)
    market_hall(cx - 22, cz - 19, cx - 10, cz - 13)
    quest_board(cx + 14, cz + 20, GROUND + 1)
    NPCS["quest_board"] = [cx + 19, GROUND + 1, cz + 19]
    for dx, dz in ((17, -23), (24, 17), (-17, 23), (-7, -23)):
        plaza_tree(cx + dx, cz + dz)
    goods = [("barrel[facing=up]", "composter", "hay_block"), ("melon", "pumpkin", "barrel[facing=up]"),
             ("cauldron", "brewing_stand", "barrel[facing=up]"), ("loom[facing=north]", "barrel[facing=up]", "hay_block"),
             ("decorated_pot", "flower_pot", "barrel[facing=up]"), ("smoker[facing=north]", "barrel[facing=up]", "hay_block")]
    spots = [(13, -16, "south", "red", "white"), (22, -9, "west", "orange", "white"), (22, 9, "west", "red", "white"),
             (-13, 16, "north", "orange", "white"), (-22, 9, "east", "red", "white"), (-22, -9, "east", "orange", "white"),
             (7, -24, "west", "brown", "white"), (-7, 24, "east", "brown", "white")]
    STALL_TRADES = ["farmer", "farmer", "cleric", "shepherd", "mason", "butcher", "fisherman", "fletcher"]
    for i, (dx, dz, f, c1, c2) in enumerate(spots):
        market_stall(cx + dx, cz + dz, f, c1, c2, goods[i % len(goods)], STALL_TRADES[i])
    # lamp posts with banners around the square
    for i in range(12):
        a = i / 12 * 2 * math.pi
        x = int(round(cx + math.cos(a) * 27))
        z = int(round(cz + math.sin(a) * 27))
        if ROAD_MASK[x, z] and (abs(x - cx) < 6 or abs(z - cz) < 6) or USED[x - 1:x + 2, z - 1:z + 2].any():
            continue
        y = GROUND + 1
        for k in range(5):
            put(x, y + k, z, "dark_oak_fence")
        put(x, y + 5, z, "dark_oak_planks")
        put(x + 1, y + 5, z, "dark_oak_fence")
        put(x - 1, y + 5, z, "dark_oak_fence")
        put(x + 1, y + 4, z, "lantern[hanging=true]")
        put(x - 1, y + 4, z, "lantern[hanging=true]")
        put(x, y + 4, z + 1, "blue_wall_banner[facing=south]")
        put(x, y + 4, z - 1, "yellow_wall_banner[facing=north]")
    # lanterns on low posts around the fountain
    for i in range(8):
        a = (i + 0.5) / 8 * 2 * math.pi
        x = int(round(cx + math.cos(a) * 8.5))
        z = int(round(cz + math.sin(a) * 8.5))
        put(x, GROUND + 1, z, "stone_brick_wall")
        put(x, GROUND + 2, z, "lantern[hanging=false]")
    NPCS["market_trader"] = [cx - 16, GROUND + 1, cz - 15]   # under the market house
    NPCS["jeweler"] = [cx - 12, GROUND + 1, cz - 15]   # the other end of the market house (mining thread)
    NPCS["banker"] = [cx - 20, GROUND + 1, cz - 15]   # the west end of the market house (bank thread)
    VIEWS["market-square"] = [cx + 12, GROUND + 1, cz + 12, cx - 12, GROUND + 4, cz - 12]
    VIEWS["market-hall"] = [cx - 16, GROUND + 1, cz - 5, cx - 16, GROUND + 4, cz - 16]
    VIEWS["bounty-board"] = [cx + 15, GROUND + 1, cz + 13, cx + 14, GROUND + 3, cz + 20]
    LABEL_AT["market_trader"] = {"pos": [cx - 16, GROUND + 5, cz - 10], "ground": [cx - 16, GROUND + 1, cz - 11]}
    # village bell: the townsfolk gather here during the day
    put(cx, GROUND + 1, cz + 9, "polished_andesite")
    put(cx, GROUND + 2, cz + 9, "bell[attachment=floor,facing=north]")
    NPC_SPOTS_LIFE["bell"] = [cx, GROUND + 2, cz + 9]   # tolls at dawn, dusk and midnight (TownAmbience)
    mob("iron_golem", cx - 9, GROUND + 1, cz + 12, name="Town Guard")
    for i in range(3):
        dx, dz = rng.randint(-12, 12), rng.randint(-12, 12)
        if math.hypot(dx, dz) < 9:      # never in (or on) the fountain
            dz = 10 if dz >= 0 else -10
        mob("cat", cx + dx, GROUND + 1, cz + dz)
    REGIONS["market"] = [cx - SQUARE_R - 1, cz - SQUARE_R - 1, cx + SQUARE_R + 1, cz + SQUARE_R + 1]


# ---------------------------------------------------------------- town wall

WALL_IN = 4          # wall from x/z = 2..4 (3 thick)
WALL_H = 10
WALL_DOORS = []  # (x, y, z, dx, dz) of each tower door onto the wall walk
GATE_X = 150
# side gates (town life plan item 5): where the east-west street meets the west and east walls
WEST_GATE_Z = 172
EAST_GATE_Z = 168


def town_wall():
    lo, hi = 2, SIZE - 3
    y0 = GROUND + 1
    top = y0 + WALL_H
    for x in range(lo, hi + 1):
        for z in range(lo, hi + 1):
            if not (x <= lo + 2 or x >= hi - 2 or z <= lo + 2 or z >= hi - 2):
                continue
            outer = x == lo or x == hi or z == lo or z == hi
            inner = x == lo + 2 or x == hi - 2 or z == lo + 2 or z == hi - 2
            base = surface(x, z)
            for y in range(min(base, GROUND) + 1 - (1 if RIVER_MASK[x, z] else 0), top):
                if RIVER_MASK[x, z] and y <= GROUND + 2:
                    # water gate arch with bars
                    put(x, y, z, "iron_bars" if outer and y > GROUND - 1 else "water" if y <= GROUND else "air")
                    continue
                put(x, y, z, stone_wall_block())
            put(x, top, z, "stone_bricks" if not outer else stone_wall_block())
            if outer and (x + z) % 2 == 0:
                put(x, top + 1, z, stone_wall_block())
            # dark oak beam ledge on the outside like the gate concept
            if outer and (x + z) % 6 == 0:
                put(x, y0 + 3, z, "dark_oak_log[axis=y]") if False else None
            USED[x, z] = True
    # walkway lanterns on the inner edge
    for x in range(lo, hi + 1, 12):
        for z in (lo + 2, hi - 2):
            put(x, top + 1, z, "lantern")
    for z in range(lo, hi + 1, 12):
        for x in (lo + 2, hi - 2):
            put(x, top + 1, z, "lantern")
    # towers: corners and every ~73 blocks, skipping the gate spot
    spots = [lo + 4, 77, 150, 223, hi - 4]
    for a in spots:
        for b in (lo + 3, hi - 3):
            for (x, z) in ((a, b), (b, a)):
                if z == hi - 3 and abs(x - GATE_X) < 20:
                    continue
                wall_tower(x, z)
    gatehouse()
    side_gate("west", WEST_GATE_Z)
    side_gate("east", EAST_GATE_Z)
    # play test camera spots: the slope outside the north wall and a tower door from the wall walk
    walk = y0 + WALL_H + 1
    VIEWS["north-wall-outside"] = [60, walk, lo + 1, 92, GROUND - 2, lo - 14]
    VIEWS["wall-tower"] = [96, walk, lo + 1, 77, walk + 2, lo + 1]
    # stairs up to the wall walk next to the gate (inside)
    # a solid flight, two wide, built against the wall with stone under every step, a rail on the open side
    for i in range(WALL_H):
        for sx, f in ((-1, "west"), (1, "east")):
            x = GATE_X + sx * (14 + i)
            for z in (hi - 3, hi - 4):
                for y in range(GROUND, y0 + i):
                    put(x, y, z, "stone_bricks")
                put(x, y0 + i, z, f"stone_brick_stairs[facing={f},half=bottom,shape=straight]")
                for y in range(y0 + i + 1, y0 + i + 3):
                    put(x, y, z, "air")
            put(x, y0 + i, hi - 5, "stone_bricks" if i else "air")
            put(x, y0 + i + 1, hi - 5, "stone_brick_wall" if i else "air")
            if i % 3 == 1:
                put(x, y0 + i + 2, hi - 5, "lantern[hanging=false]")
            mark(min(x, x), hi - 5, x, hi - 3)



def side_gate(side, zc):
    """An arched gateway through the west or east wall where the east-west street leaves town. The wall walk
    carries on over the arch; lanterns outside, banners inside. Person 2026-12-18: roads leave town on three
    sides now, so players heading west or east don't have to go round by the main gate."""
    lo, hi = 2, SIZE - 3
    xs = range(lo, lo + 3) if side == "west" else range(hi - 2, hi + 1)
    y0 = GROUND + 1
    out_x = lo - 1 if side == "west" else hi + 1
    in_x = lo + 3 if side == "west" else hi - 3
    out_face = "west" if side == "west" else "east"
    in_face = OPP[out_face]
    for x in xs:
        for z in range(zc - 2, zc + 3):
            put(x, GROUND, z, mix(*PATH))
            for y in range(y0, y0 + 5):
                put(x, y, z, "air")
        # rounded top: upside-down stairs in the corners
        put(x, y0 + 4, zc - 2, "stone_brick_stairs[facing=south,half=top]")
        put(x, y0 + 4, zc + 2, "stone_brick_stairs[facing=north,half=top]")
        put(x, y0 + 5, zc, "chiseled_stone_bricks")
    for z in (zc - 3, zc + 3):
        put(in_x, y0 + 4, z, f"red_wall_banner[facing={in_face}]")
    # lantern posts either side of the arch, outside and in
    for x in (out_x, in_x):
        for z in (zc - 4, zc + 4):
            if 0 <= x < SIZE:
                for y in range(y0, y0 + 2):
                    put(x, y, z, "dark_oak_fence")
                put(x, y0 + 2, z, "lantern")
    PLACES[f"{side} gate"] = [in_x, y0, zc]
    GATES_OUT[side] = [out_x, zc]
    VIEWS[f"{side}-gate"] = [in_x + (8 if side == "west" else -8), y0 + 3, zc + 3, xs[0], y0 + 2, zc]


GATES_OUT = {"south": [GATE_X, SIZE - 1]}   # where each road leaves the town, just outside the wall


def wall_tower(cx, cz):
    s = 5
    y0 = GROUND + 1
    h = WALL_H + 6
    x0, z0, x1, z1 = cx - s, cz - s, cx + s, cz + s
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            for y in range(GROUND - 1, y0 + h):
                if 0 <= x < SIZE and 0 <= z < SIZE:
                    put(x, y, z, stone_wall_block() if edge else ("air" if y >= y0 else "stone_bricks"))
            if 0 <= x < SIZE and 0 <= z < SIZE:
                USED[x, z] = True
    for y in (y0 + 5, y0 + WALL_H):
        fill(x0 + 1, y, z0 + 1, x1 - 1, y, z1 - 1, "spruce_planks")
    # a door onto the wall walk only where the walk meets the tower, in line with it. Play test 2026-12-17:
    # doors in the middle of every face opened onto thin air (outside the town, over the streets) and
    # missed the walk, which reads as a hole in the tower.
    walk = y0 + WALL_H + 1
    for (dx, dz) in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        hits = []
        for k in range(-s + 1, s):
            fx, fz = (cx + dx * s, cz + k) if dx else (cx + k, cz + dz * s)
            ox, oz = fx + dx, fz + dz
            if 0 <= ox < SIZE and 0 <= oz < SIZE and get(ox, walk - 1, oz) != "minecraft:air" \
                    and get(ox, walk, oz) == "minecraft:air" and get(ox, walk + 1, oz) == "minecraft:air":
                hits.append((fx, fz))
        if hits:
            fx, fz = hits[len(hits) // 2]
            for y in (walk, walk + 1):
                put(fx, y, fz, "air")
            WALL_DOORS.append((fx, walk, fz, dx, dz))
    # arrow slits
    for y in (y0 + 3, y0 + 8, y0 + 13):
        for (dx, dz) in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            put(cx + dx * s, y, cz + dz * s, "air")
    crenels(x0, z0, x1, z1, y0 + h)
    fill(x0 + 1, y0 + h - 1, z0 + 1, x1 - 1, y0 + h - 1, z1 - 1, "stone_bricks")
    # a lantern hanging under each floor and under the roof deck, so the tower isn't a dark shaft
    for y in (y0 + 5, y0 + WALL_H, y0 + h - 1):
        put(cx, y - 1, cz, "lantern[hanging=true]")
    put(x1 - 1, y0 + h, z1 - 1, "lantern[hanging=false]")
    put(x0 + 1, y0 + h, z0 + 1, "lantern[hanging=false]")
    # flat crenellated top with a flag (concept art)
    put(cx, y0 + h, cz, "spruce_fence")
    put(cx, y0 + h + 1, cz, "spruce_fence")
    put(cx, y0 + h + 2, cz, "spruce_fence")
    put(cx + 1, y0 + h + 2, cz, "red_wool")
    put(cx + 2, y0 + h + 2, cz, "orange_wool")
    # ladder up
    for y in range(y0, y0 + h):
        put(x0 + 1, y, cz + 1, "ladder[facing=east]")
        if y in (y0 + 5, y0 + WALL_H):
            put(x0 + 1, y, cz + 1, "ladder[facing=east]")


def gatehouse():
    """Twin towers with wooden spire roofs, arch with a raised portcullis (gate concept)."""
    hi = SIZE - 3
    y0 = GROUND + 1
    zc = hi - 1
    h = WALL_H + 8
    for side in (-1, 1):
        cx = GATE_X + side * 10
        x0, x1 = cx - 5, cx + 5
        z0, z1 = zc - 6, zc + 2
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                edge = x in (x0, x1) or z in (z0, z1)
                for y in range(GROUND - 1, y0 + h):
                    put(x, y, z, stone_wall_block() if edge else ("air" if y >= y0 else "stone_bricks"))
                USED[x, z] = True
        for y in (y0 + 6, y0 + 12):
            fill(x0 + 1, y, z0 + 1, x1 - 1, y, z1 - 1, "spruce_planks")
        crenels(x0, z0, x1, z1, y0 + h)
        # flat crenellated top with a flag (concept art)
        fill(x0 + 1, y0 + h - 1, z0 + 1, x1 - 1, y0 + h - 1, z1 - 1, "spruce_planks")
        mx, mz = (x0 + x1) // 2, (z0 + z1) // 2
        for y in range(y0 + h, y0 + h + 4):
            put(mx, y, mz, "spruce_fence")
        put(mx + 1, y0 + h + 3, mz, "red_wool")
        put(mx + 2, y0 + h + 3, mz, "orange_wool")
        put(mx + 1, y0 + h + 2, mz, "red_wool")
        # windows, banners, torches
        for y in (y0 + 3, y0 + 9, y0 + 14):
            put(cx, y, z1, "air")
            put(cx, y + 1, z1, "air")
        banner(cx - 2, y0 + 9, z0 - 1, "north")
        banner(cx + 2, y0 + 9, z0 - 1, "north", "yellow")
        put(cx - side * 4, y0 + 3, z1 + 1, "wall_torch[facing=south]")
    # arch between the towers
    for x in range(GATE_X - 4, GATE_X + 5):
        for z in range(zc - 6, zc + 3):
            for y in range(GROUND - 1, y0 + WALL_H + 2):
                opening = abs(x - GATE_X) <= 3 and (y < y0 + 7 or (y == y0 + 7 and abs(x - GATE_X) <= 2))
                if opening:
                    put(x, y, z, mix(*PATH) if y == GROUND else "air")
                else:
                    put(x, y, z, stone_wall_block())
            USED[x, z] = True
        crenels(GATE_X - 4, zc - 6, GATE_X + 4, zc + 2, y0 + WALL_H + 2)
    # raised portcullis showing at the top of the arch
    for x in range(GATE_X - 3, GATE_X + 4):
        put(x, y0 + 6, zc, "dark_oak_fence")
        put(x, y0 + 5, zc, "dark_oak_fence" if x % 2 else "air")
    # bridge-free stone arch: torches + lanterns at the opening
    for x in (GATE_X - 5, GATE_X + 5):
        put(x, y0 + 4, zc + 3, "lantern") if False else None
    # road outside the gate
    for x in range(GATE_X - 4, GATE_X + 5):
        for z in range(zc + 3, SIZE):
            put(x, GROUND, z, mix(*PATH))
    for x in (GATE_X - 6, GATE_X + 6):
        put(x, GROUND + 1, SIZE - 1, "dark_oak_fence")
        put(x, GROUND + 2, SIZE - 1, "torch")
    NPCS["gate_guard"] = [GATE_X + 5, GROUND + 1, zc - 9]
    mob("iron_golem", GATE_X - 6, GROUND + 1, zc - 9, name="Gate Guard")
    mob("iron_golem", GATE_X + 7, GROUND + 1, zc - 9, name="Gate Guard")


# ---------------------------------------------------------------- castle

CASTLE_STONE = (("stone_bricks", 12), ("mossy_stone_bricks", 1), ("cracked_stone_bricks", 1))


def castle_stone():
    return mix(*CASTLE_STONE)


def keep_portal(kx0, kz0, kx1, kz1, y0):
    """Grand entrance on the keep's south face (play test 2026-12-17: a lantern hung in the middle of a small
    boxed-in double door and the name sign stuck out sideways). After castle gatehouses and great-hall
    porches: a 3-wide, 4-tall arched opening, a stone porch with pillars and a lintel, the name on a hanging
    sign under the lintel facing the courtyard, lamp posts and banners beside it, nothing in the way."""
    cx, z = (kx0 + kx1) // 2, kz1
    # the opening through the wall, arched at the top corners
    for x in range(cx - 1, cx + 2):
        for y in range(y0, y0 + 4):
            put(x, y, z, "air")
        put(x, y0 - 1, z, "polished_andesite")
    put(cx - 1, y0 + 3, z, "stone_brick_stairs[facing=west,half=top,shape=straight]")
    put(cx + 1, y0 + 3, z, "stone_brick_stairs[facing=east,half=top,shape=straight]")
    for x in (cx - 2, cx + 2):
        for y in range(y0, y0 + 4):
            put(x, y, z, "chiseled_stone_bricks" if y in (y0, y0 + 3) else "stone_bricks")
    # porch: pillars, a lintel with the arch under it, battlements on top
    for zz in (z + 1, z + 2):
        for x in range(cx - 2, cx + 3):
            put(x, y0 - 1, zz, "polished_andesite")
            for y in range(y0, y0 + 5):
                put(x, y, zz, "air")
        for x in (cx - 3, cx + 3):
            for y in range(y0, y0 + 5):
                put(x, y, zz, "chiseled_stone_bricks" if y == y0 else "stone_bricks")
        for x in range(cx - 3, cx + 4):
            put(x, y0 + 5, zz, "stone_bricks")
        put(cx - 2, y0 + 4, zz, "stone_brick_stairs[facing=west,half=top,shape=straight]")
        put(cx + 2, y0 + 4, zz, "stone_brick_stairs[facing=east,half=top,shape=straight]")
    for x in range(cx - 3, cx + 4):
        put(x, y0 + 6, z + 2, "stone_brick_wall" if (x - cx) % 2 else "air")
        put(x, y0 + 5, z + 3, "stone_brick_stairs[facing=north,half=top,shape=straight]")
    # lamp posts on either side of the steps, banners on the keep wall beside the porch
    for x in (cx - 5, cx + 5):
        put(x, y0, z + 3, "stone_brick_wall")
        put(x, y0 + 1, z + 3, "stone_brick_wall")
        put(x, y0 + 2, z + 3, "lantern[hanging=false]")
        banner(x, y0 + 5, z + 1, "south", "blue")
    for x in range(cx - 1, cx + 2):
        put(x, y0, z + 1, "red_carpet")
        put(x, y0, z + 2, "red_carpet")
    # the castle's name hangs under the lintel, facing the courtyard
    VIEWS["castle-entrance"] = [cx, y0, z + 10, cx, y0 + 3, z]
    VIEWS["throne-room"] = [cx, y0, kz1 - 2, cx, y0 + 3, kz0 + 2]
    VIEWS["keep-stairs"] = [kx0 + 6, y0, kz0 + 17, kx0 + 1, y0 + 4, kz0 + 9]
    LABEL_AT["king"] = {"pos": [cx, y0 + 8, z + 5], "ground": [cx, y0, z + 4],
                        "sign": {"pos": [cx, y0 + 4, z + 2], "facing": "south", "kind": "ceiling"}}


def keep_stairs(kx0, kz0, kx1, kz1, y0):
    """Real staircases between the keep's floors (play test: an open hole in the ceiling with no way up). One
    flight along the west wall from the throne room to the council hall, one along the east wall up to the
    royal chambers; each with a railing round its opening."""
    for (xa, xb), base, upper in (((kx0 + 1, kx0 + 2), y0 - 1, y0 + 8), ((kx1 - 2, kx1 - 1), y0 + 8, y0 + 16)):
        n = upper - base                       # one stair per block of rise; the last sits in the upper floor
        z_last = kz0 + 14 - (n - 1)
        for k in range(n):
            z = kz0 + 14 - k
            for x in range(xa, xb + 1):
                for yy in range(base + 1, base + 1 + k):
                    put(x, yy, z, "stone_bricks")
                put(x, base + 1 + k, z, "spruce_stairs[facing=north,half=bottom,shape=straight]")
                for yy in range(base + 2 + k, base + 4 + k):
                    put(x, yy, z, "air")
        # the opening in the floor above the flight, and a railing round it up there
        for z in range(z_last + 1, kz0 + 15):
            for x in range(xa, xb + 1):
                put(x, upper, z, "air")
        inner = xb + 1 if xa == kx0 + 1 else xa - 1
        for z in range(z_last + 1, kz0 + 16):
            put(inner, upper + 1, z, "spruce_fence")
        for x in range(xa, xb + 1):
            put(x, upper + 1, kz0 + 15, "spruce_fence")
        put(inner, upper + 2, kz0 + 15, "lantern[hanging=false]")


def chandelier(x, z, y_ceiling):
    """Iron chain from the ceiling, a cross of dark oak, four lanterns hanging from its arms."""
    put(x, y_ceiling - 1, z, "chain[axis=y]")
    put(x, y_ceiling - 2, z, "dark_oak_fence")
    for dx, dz in DXZ.values():
        put(x + dx, y_ceiling - 2, z + dz, "dark_oak_fence")
        put(x + dx, y_ceiling - 3, z + dz, "lantern[hanging=true]")


def throne_room(kx0, kz0, kx1, kz1, y0):
    """The keep's ground floor as a throne hall (play test 2026-12-17: an empty box with a carpet and the King
    standing at the wall). From Minecraft and medieval references: a long red runner between two rows of
    banner-hung columns, tall windows, chandeliers, and a two-step dais with a high-backed throne under the
    royal banners. The King stands on the dais in front of his throne."""
    cx = (kx0 + kx1) // 2
    # floor: polished andesite with a stone brick border, red runner with a gold edge
    for x in range(kx0 + 1, kx1):
        for z in range(kz0 + 1, kz1):
            border = x in (kx0 + 1, kx1 - 1) or z in (kz0 + 1, kz1 - 1)
            put(x, y0 - 1, z, "stone_bricks" if border else ("polished_andesite" if (x + z) % 2 else "andesite"))
    for z in range(kz0 + 8, kz1):
        for x in range(cx - 1, cx + 2):
            put(x, y0, z, "red_carpet")
        for x in (cx - 2, cx + 2):
            put(x, y0, z, "yellow_carpet")
    # dais: a broad first step, a narrower second one, the throne on top
    for x in range(cx - 7, cx + 8):
        for z in range(kz0 + 1, kz0 + 8):
            put(x, y0, z, "stone_brick_stairs[facing=north,half=bottom,shape=straight]" if z == kz0 + 7 else "polished_andesite")
    for x in range(cx - 4, cx + 5):
        for z in range(kz0 + 1, kz0 + 5):
            put(x, y0 + 1, z, "stone_brick_stairs[facing=north,half=bottom,shape=straight]" if z == kz0 + 4 else "polished_andesite")
    for x in range(cx - 1, cx + 2):
        for z in (kz0 + 5, kz0 + 6):
            put(x, y0 + 1, z, "red_carpet")
    put(cx, y0 + 2, kz0 + 2, "dark_oak_stairs[facing=north,half=bottom,shape=straight]")
    put(cx - 1, y0 + 2, kz0 + 2, "dark_oak_trapdoor[facing=west,half=bottom,open=true]")
    put(cx + 1, y0 + 2, kz0 + 2, "dark_oak_trapdoor[facing=east,half=bottom,open=true]")
    for yy in range(y0 + 2, y0 + 5):
        put(cx, yy, kz0 + 1, "dark_oak_planks")
    put(cx - 1, y0 + 4, kz0 + 1, "dark_oak_stairs[facing=east,half=bottom,shape=straight]")
    put(cx + 1, y0 + 4, kz0 + 1, "dark_oak_stairs[facing=west,half=bottom,shape=straight]")
    put(cx, y0 + 5, kz0 + 1, "gold_block")
    banner(cx, y0 + 4, kz0 + 2, "south", "red") if False else None
    # royal banners behind the throne
    for x in (cx - 3, cx - 2, cx + 2, cx + 3):
        banner(x, y0 + 6, kz0 + 1, "south", "blue" if abs(x - cx) == 3 else "yellow")
    # two rows of columns along the hall, banners on the aisle side
    for z in range(kz0 + 10, kz1 - 1, 4):
        for x, f in ((cx - 6, "east"), (cx + 6, "west")):
            for yy in range(y0, y0 + 8):
                put(x, yy, z, "chiseled_stone_bricks" if yy in (y0, y0 + 7) else "stone_bricks")
            put(x + (1 if f == "east" else -1), y0 + 5, z, f"red_wall_banner[facing={f}]")
    # tall windows down both long walls, between the columns
    for z in range(kz0 + 12, kz1 - 1, 4):
        for x in (kx0, kx1):
            for yy in range(y0 + 2, y0 + 6):
                put(x, yy, z, "glass_pane")
    # chandeliers down the middle and over the dais
    for z in (kz0 + 6, kz0 + 13, kz0 + 19):
        chandelier(cx, z, y0 + 8)
    # benches for the court along the walls
    for z in range(kz0 + 11, kz1 - 2, 4):
        for x, f in ((kx0 + 4, "west"), (kx1 - 4, "east")):
            if get(x, y0, z) == "minecraft:air" and get(x, y0, z + 1) == "minecraft:air":
                put(x, y0, z, f"spruce_stairs[facing={f},half=bottom,shape=straight]")
                put(x, y0, z + 1, f"spruce_stairs[facing={f},half=bottom,shape=straight]")


def castle():
    top = GROUND + HILL_H
    y0 = top + 1
    x0, z0, x1, z1 = 112, 20, 188, 70
    # curtain wall
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if x in (x0, x0 + 1) or x in (x1, x1 - 1) or z in (z0, z0 + 1) or z in (z1, z1 - 1):
                for y in range(min(surface(x, z), top) - 2, y0 + 9):
                    put(x, y, z, castle_stone())
                if (x + z) % 2 == 0 and (x in (x0, x1) or z in (z0, z1)):
                    put(x, y0 + 9, z, castle_stone())
                USED[x, z] = True
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if x in (x0, x1) or z in (z0, z1):
                f = "south" if z == z0 else "north" if z == z1 else "east" if x == x0 else "west"
                ox, oz = DXZ[OPP[f]]
                if get(x + ox, y0 + 7, z + oz) == "minecraft:air":
                    put(x + ox, y0 + 7, z + oz, f"stone_brick_stairs[facing={f},half=top,shape=straight]")
    # battered plinth along the outside foot of the curtain wall: a clean foundation line on the hilltop
    for x in range(x0 - 1, x1 + 2):
        for z in range(z0 - 1, z1 + 2):
            if not (x in (x0 - 1, x1 + 1) or z in (z0 - 1, z1 + 1)):
                continue
            if x in (x0 - 1, x1 + 1) and z in (z0 - 1, z1 + 1):
                continue
            f = "south" if z == z0 - 1 else "north" if z == z1 + 1 else "east" if x == x0 - 1 else "west"
            if z == z1 + 1 and abs(x - (x0 + x1) // 2) <= 5:
                continue  # the gate
            if surface(x, z) == top and get(x, top + 1, z) == "minecraft:air" and not ROAD_MASK[x, z]:
                put(x, top, z, "stone_bricks")
                put(x, top + 1, z, f"stone_brick_stairs[facing={f},half=bottom,shape=straight]")
    # lanterns on top of every fourth merlon, out of the way of the wall walk
    for x in range(x0 + 8, x1 - 6, 8):
        for z in (z0, z1):
            xx = x if (x + z) % 2 == 0 else x + 1
            put(xx, y0 + 10, z, "lantern[hanging=false]")
    for z in range(z0 + 8, z1 - 6, 8):
        for x in (x0, x1):
            zz = z if (x + z) % 2 == 0 else z + 1
            put(x, y0 + 10, zz, "lantern[hanging=false]")
    mark(x0, z0, x1, z1)
    # courtyard floor
    for x in range(x0 + 2, x1 - 1):
        for z in range(z0 + 2, z1 - 1):
            put(x, top, z, mix(("cobblestone", 3), ("gravel", 1), ("coarse_dirt", 1), ("grass_block", 2), ("stone_bricks", 1)))
    # corner towers with steep dark spires
    for cx, cz in ((x0 + 2, z0 + 2), (x1 - 2, z0 + 2), (x0 + 2, z1 - 2), (x1 - 2, z1 - 2)):
        round_tower(cx, cz, 5, y0, 18, roof=True, wall=castle_stone)
        for dx, dz, f in ((6, 0, "east"), (-6, 0, "west"), (0, 6, "south"), (0, -6, "north")):
            banner(cx + dx, y0 + 12, cz + dz, f)
        # way in: a door from the courtyard, a ladder up to a floor at wall-walk height,
        # and doorways out onto both wall walks
        sx = 1 if cx < 150 else -1
        sz = 1 if cz < 45 else -1
        for y in (y0, y0 + 1):
            put(cx + 5 * sx, y, cz, "air")
        for dx in range(-4, 5):
            for dz in range(-4, 5):
                if dx * dx + dz * dz <= 20:
                    put(cx + dx, y0 + 8, cz + dz, "spruce_planks")
        for y in range(y0, y0 + 9):
            put(cx - 4 * sx, y, cz, f"ladder[facing={'east' if sx == 1 else 'west'}]")
        put(cx, y0 + 7, cz, "lantern[hanging=true]")
        put(cx, y0 + 16, cz, "lantern[hanging=true]")
        PLACES[f"wall walk by tower {cx},{cz}"] = [cx + sx * 7, y0 + 9, cz - sz]
        for k in (4, 5):
            for y in (y0 + 9, y0 + 10):
                put(cx + sx * k, y, cz - sz, "air")
                put(cx - sx, y, cz + sz * k, "air")
    # gate tower on the south side with the hill stairs
    gx = 150
    for x in range(gx - 6, gx + 7):
        for z in range(z1 - 4, z1 + 3):
            edge = x in (gx - 6, gx + 6) or z in (z1 - 4, z1 + 2)
            for y in range(top - 2, y0 + 14):
                put(x, y, z, castle_stone() if edge else ("air" if y > top else "stone_bricks"))
    for x in range(gx - 2, gx + 3):
        for z in range(z1 - 4, z1 + 3):
            for y in range(y0, y0 + 6):
                put(x, y, z, "air")
            put(x, top, z, "stone_bricks")
    fill(gx - 5, y0 + 7, z1 - 3, gx + 5, y0 + 7, z1 + 1, "spruce_planks")
    # gate tower: a stone roof deck under the battlements, a stone band, lanterns at the gate
    fill(gx - 5, y0 + 13, z1 - 3, gx + 5, y0 + 13, z1 + 1, "stone_bricks")
    crenels(gx - 6, z1 - 4, gx + 6, z1 + 2, y0 + 14)
    for x in range(gx - 7, gx + 8):
        put(x, y0 + 12, z1 + 3, "stone_brick_stairs[facing=north,half=top,shape=straight]")
    for dx in (-3, 3):
        put(gx + dx, y0 + 4, z1 + 3, "lantern[hanging=false]") if False else None
        put(gx + dx, y0 + 5, z1 + 2, "lantern[hanging=true]")
    for x in range(gx - 2, gx + 3):
        put(x, y0 + 5, z1 + 2, "dark_oak_fence")
    for dx in (-4, 4):
        banner(gx + dx, y0 + 10, z1 + 3, "south")
        banner(gx + dx, y0 + 8, z1 + 3, "south", "yellow")
    # keep: tall square tower with steep dark roof (castle concept)
    kx0, kz0, kx1, kz1 = 138, 26, 162, 46
    stone_box(kx0, y0, kz0, kx1, y0 + 24, kz1, floor="polished_andesite")
    for y in (y0 + 8, y0 + 16):
        fill(kx0 + 1, y, kz0 + 1, kx1 - 1, y, kz1 - 1, "spruce_planks")
    for x in range(kx0 + 2, kx1 - 1, 3):
        for z in (kz0, kz1):
            for y in (y0 + 3, y0 + 11, y0 + 19):
                put(x, y, z, "iron_bars")
                put(x, y + 1, z, "iron_bars")
    for z in range(kz0 + 2, kz1 - 1, 3):
        for x in (kx0, kx1):
            for y in (y0 + 11, y0 + 19):
                put(x, y, z, "iron_bars")
                put(x, y + 1, z, "iron_bars")
    # blue band with gold banners under the roof
    for x in range(kx0, kx1 + 1):
        put(x, y0 + 23, kz0 - 1, "stone_brick_stairs[facing=south,half=top]")
        put(x, y0 + 23, kz1 + 1, "stone_brick_stairs[facing=north,half=top]")
    for z in range(kz0, kz1 + 1):
        put(kx0 - 1, y0 + 23, z, "stone_brick_stairs[facing=east,half=top]")
        put(kx1 + 1, y0 + 23, z, "stone_brick_stairs[facing=west,half=top]")
    for x in range(kx0 + 2, kx1 - 1, 4):
        banner(x, y0 + 22, kz1 + 1, "south")
        banner(x, y0 + 22, kz0 - 1, "north")
    for z in range(kz0 + 2, kz1 - 1, 4):
        banner(kx0 - 1, y0 + 22, z, "west")
        banner(kx1 + 1, y0 + 22, z, "east")
    # steep hipped roof: 2 layers per step
    yy = y0 + 25
    xa, za, xb, zb = kx0 - 1, kz0 - 1, kx1 + 1, kz1 + 1
    while xa < xb and za < zb:
        for _ in range(2):
            for x in range(xa, xb + 1):
                put(x, yy, za, "spruce_stairs[facing=south]")
                put(x, yy, zb, "spruce_stairs[facing=north]")
            for z in range(za + 1, zb):
                put(xa, yy, z, "spruce_stairs[facing=east]")
                put(xb, yy, z, "spruce_stairs[facing=west]")
            for x, z in ((xa, za), (xb, za), (xa, zb), (xb, zb)):
                put(x, yy, z, "spruce_planks")
            yy += 1
        xa += 1; za += 1; xb -= 1; zb -= 1
    # dormers on the keep roof
    for x in (kx0 + 6, kx0 + 12, kx0 + 18):
        for zz, f in ((kz1 - 1, "south"), (kz0 + 1, "north")):
            pass
    put(150, yy, 36, "dark_oak_fence")
    put(150, yy + 1, 36, "dark_oak_fence")
    put(150, yy + 2, 36, "gold_block")
    keep_portal(kx0, kz0, kx1, kz1, y0)
    # closed ceiling under the roof, so the roof isn't a dark shaft; lanterns under every floor
    fill(kx0 + 1, y0 + 24, kz0 + 1, kx1 - 1, y0 + 24, kz1 - 1, "spruce_planks")
    for yc in (y0 + 16, y0 + 24):
        for x in range(kx0 + 3, kx1 - 2, 6):
            for z in range(kz0 + 3, kz1 - 2, 6):
                if not (kz0 + 5 <= z <= kz0 + 15 and (x <= kx0 + 4 or x >= kx1 - 4)):   # not over the stairs
                    put(x, yc - 1, z, "lantern[hanging=true]")
    # furnish the upper floors: a council hall and the royal chambers
    for fy in (y0 + 9, y0 + 17):
        for x in range(kx0 + 1, kx1):
            put(x, fy, kz0 + 1, "bookshelf") if (x - kx0) % 5 else None
            put(x, fy + 1, kz0 + 1, "bookshelf") if (x - kx0) % 5 else None
        for x in range(kx0 + 5, kx1 - 4):
            for z in range(kz0 + 7, kz1 - 4):
                put(x, fy, z, "red_carpet" if fy == y0 + 17 else "brown_carpet")
        for x in range(kx0 + 8, kx1 - 7):
            put(x, fy, kz0 + 14, "spruce_fence")
            put(x, fy + 1, kz0 + 14, "spruce_pressure_plate")
            for dz, f in ((-1, "south"), (1, "north")):
                put(x, fy, kz0 + 14 + dz, f"spruce_stairs[facing={f},half=bottom,shape=straight]")
    keep_stairs(kx0, kz0, kx1, kz1, y0)
    throne_room(kx0, kz0, kx1, kz1, y0)
    NPCS["king"] = [150, y0 + 2, kz0 + 3]          # on the dais, in front of the throne
    PLACES["keep second floor"] = [kx0 + 4, y0 + 9, kz0 + 9]
    PLACES["keep top floor"] = [kx0 + 4, y0 + 17, kz0 + 9]
    PLACES["castle gate"] = [150, y0, z1]
    mob("iron_golem", 140, y0, z1 - 8, name="Castle Guard")
    mob("iron_golem", 160, y0, z1 - 8, name="Castle Guard")
    for i in range(3):
        mob("horse", x1 - 10, y0, z0 + 18 + i * 5)
    # great hall along the west curtain wall
    hx0, hz0, hx1, hz1 = x0 + 7, z0 + 14, x0 + 20, z1 - 9
    stone_box(hx0, y0, hz0, hx1, y0 + 7, hz1)
    gable_roof(hx0, hz0, hx1, hz1, y0 + 8, "spruce", "z", "stone_bricks")
    door(hx1, y0, (hz0 + hz1) // 2, "west")
    for z in range(hz0 + 2, hz1 - 1, 4):
        put(hx1, y0 + 3, z, "glass_pane")
        put(hx1, y0 + 4, z, "glass_pane")
    # stables / barracks along the east curtain wall (timber lean-to like the concept)
    sx0, sz0, sx1, sz1 = x1 - 18, z0 + 14, x1 - 3, z1 - 10
    for x in range(sx0, sx1 + 1):
        for z in range(sz0, sz1 + 1):
            if x == sx0 and (z - sz0) % 4 == 0:
                for y in range(y0, y0 + 5):
                    put(x, y, z, "dark_oak_log[axis=y]")
    for x in range(sx0, sx1 + 1):
        for z in (sz0, sz1):
            for y in range(y0, y0 + 5):
                put(x, y, z, "dark_oak_log[axis=y]" if (x - sx0) % 4 == 0 else ("spruce_planks" if y < y0 + 3 else "air"))
    for z in range(sz0, sz1 + 1):
        for y in range(y0, y0 + 5):
            put(sx1, y, z, "spruce_planks")
    gable_roof(sx0, sz0, sx1, sz1, y0 + 5, "spruce", "z", "spruce_planks")
    for z in range(sz0 + 1, sz1, 4):
        put(sx0 + 4, y0, z, "hay_block")
        put(sx0 + 5, y0, z, "hay_block")
        put(sx0 + 4, y0 + 1, z, "hay_block")
    put(sx0 + 8, y0, sz0 + 2, "smithing_table") if False else None
    # the Stablemaster works in the castle stable (person 2026-12-18), just inside its open side by the hay
    NPCS["stablemaster"] = [sx0 + 2, y0, sz0 + 3]
    # well in the courtyard
    for dx in range(-1, 2):
        for dz in range(-1, 2):
            put(172 + dx, top, 58 + dz, "water" if (dx, dz) == (0, 0) else "stone_bricks")
            if (dx, dz) != (0, 0):
                put(172 + dx, y0, 58 + dz, "stone_brick_wall")
    for dx, dz in ((-1, -1), (1, -1), (-1, 1), (1, 1)):
        put(172 + dx, y0 + 1, 58 + dz, "dark_oak_fence")
        put(172 + dx, y0 + 2, 58 + dz, "dark_oak_slab[type=bottom]")
    put(172, y0 + 2, 58, "dark_oak_slab[type=bottom]")
    # flag poles on the keep corners
    return


CASTLE_ROAD = [(170, 102), (180, 97), (188, 92), (192, 86), (188, 81), (176, 79), (164, 78), (155, 76), (150, 73)]


def castle_stairs():
    """Road winding up the south face of the castle hill (concept map): it leaves the main street, climbs
    east to west along the hill face and ends level with the castle gate. Steps are stairs, never a jump."""
    top = GROUND + HILL_H
    # sample the centerline
    pts = []
    for (ax, az), (bx, bz) in zip(CASTLE_ROAD, CASTLE_ROAD[1:]):
        n = int(math.hypot(bx - ax, bz - az) * 3) + 1
        for i in range(n):
            t = i / n
            pts.append((ax + (bx - ax) * t, az + (bz - az) * t))
    pts.append(CASTLE_ROAD[-1])
    length = [0.0]
    for (ax, az), (bx, bz) in zip(pts, pts[1:]):
        length.append(length[-1] + math.hypot(bx - ax, bz - az))
    total = length[-1]
    start = surface(*CASTLE_ROAD[0])
    flat = 4  # level landing in front of the gate
    cells = {}
    for (px, pz), s_ in zip(pts, length):
        k = min(1.0, s_ / (total - flat))
        h = int(math.floor(start + (top - start) * k + 0.5))
        for dx in range(-3, 4):
            for dz in range(-3, 4):
                if dx * dx + dz * dz > 6.5:
                    continue
                c = (int(round(px + dx)), int(round(pz + dz)))
                if c[1] > 72 and (c not in cells or cells[c][1] > s_):
                    cells[c] = (h, s_)
    height = {c: h for c, (h, _) in cells.items()}
    # no step of more than one block between neighbouring road cells
    for _ in range(4):
        for (x, z), h in list(height.items()):
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                o = height.get((x + dx, z + dz))
                if o is not None and h - o > 1:
                    height[(x, z)] = o + 1
    for (x, z), h in height.items():
        old = surface(x, z)
        for y in range(h + 1, max(old, h) + 6):
            put(x, y, z, "air")
        for y in range(GROUND - 1, h):
            put(x, y, z, "stone_bricks" if y >= old else get(x, y, z).replace("minecraft:", "") if get(x, y, z) != "minecraft:air" else "dirt")
        lower = [(dx, dz) for dx, dz in DXZ.values() if height.get((x - dx, z - dz)) == h - 1]
        if lower:
            # walking up from the lower neighbour: a stair whose high side faces uphill
            dx, dz = lower[0]
            facing = [f for f, v in DXZ.items() if v == (dx, dz)][0]
            put(x, h, z, f"stone_brick_stairs[facing={facing}]")
        else:
            put(x, h, z, mix(("cobblestone", 3), ("stone_bricks", 2), ("andesite", 1), ("gravel", 1)))
        HMAP[x, z] = h
        USED[x, z] = True
        ROAD_MASK[x, z] = True
    # rock faces where the road is cut into the hill, low walls where it drops away
    for (x, z), h in height.items():
        for dx, dz in DXZ.values():
            n = (x + dx, z + dz)
            if n in height or not (0 <= n[0] < SIZE and 0 <= n[1] < SIZE):
                continue
            ns = surface(*n)
            if ns > h + 1:
                for y in range(h + 1, ns + 1):
                    put(n[0], y, n[1], mix(("stone", 3), ("andesite", 2), ("cobblestone", 1), ("mossy_cobblestone", 1)))
            elif ns < h - 1 and n[1] > 72:
                put(n[0], h + 1, n[1], "stone_brick_wall") if get(n[0], h + 1, n[1]) == "minecraft:air" else None
                for y in range(ns + 1, h + 1):
                    put(n[0], y, n[1], "stone_bricks")
                HMAP[n] = h
    # lanterns along the climb
    for i in range(6, len(pts) - 6, 30):
        px, pz = pts[i]
        for side in (-4, 4):
            x, z = int(round(px)), int(round(pz)) + side
            if (x, z) in height or not (0 <= x < SIZE and 0 <= z < SIZE):
                continue
            y = surface(x, z)
            if get(x, y + 1, z) == "minecraft:air":
                put(x, y + 1, z, "spruce_fence")
                put(x, y + 2, z, "spruce_fence")
                put(x, y + 3, z, "lantern[hanging=false]")

# ---------------------------------------------------------------- the rest

def farm(x0, z0, w, d):
    if not free(x0, z0, x0 + w - 1, z0 + d - 1, 1):
        return False
    y = surface(x0, z0)   # flat, so the water channel can't spill over the crops
    for x in range(x0, x0 + w):
        for z in range(z0, z0 + d):
            for yy in range(surface(x, z) + 1, y + 4):
                put(x, yy, z, "air")
            for yy in range(GROUND - 2, y):
                put(x, yy, z, "dirt")
            HMAP[x, z] = y
            edge = x in (x0, x0 + w - 1) or z in (z0, z0 + d - 1)
            if edge:
                put(x, y, z, "grass_block")
                put(x, y + 1, z, "oak_fence")
            elif (x - x0) == w // 2:
                put(x, y, z, "water")
            else:
                put(x, y, z, "farmland[moisture=7]")
                put(x, y + 1, z, "wheat[age=7]")
    put(x0 + w // 2, surface(x0, z0) + 1, z0 + d - 1, "oak_fence_gate[facing=south]")
    mark(x0, z0, x0 + w - 1, z0 + d - 1, 1)
    return True


def pen(x0, z0, w, d, animal, n):
    """Fenced grass pen with a trough and some animals. Play test 2026-12-17: animals stood outside their pens.
    The hay bale and cauldron used to sit against the fence, so an animal could hop onto them and over it, and
    fix_mobs could move a cramped animal out past the fence. Now the trough is sunk into the ground (nothing to
    climb), each animal carries its pen box ("pen" in town.json: the game keeps it inside), and check_pens()
    fails the build if any animal can walk or jump out."""
    if not free(x0, z0, x0 + w - 1, z0 + d - 1, 1):
        return False
    y = surface(x0, z0)
    for x in range(x0, x0 + w):
        for z in range(z0, z0 + d):
            put(x, y, z, "grass_block")
            for yy in range(y + 1, y + 5):
                put(x, yy, z, "air")
            if x in (x0, x0 + w - 1) or z in (z0, z0 + d - 1):
                put(x, y + 1, z, "oak_fence")
    put(x0 + w // 2, y + 1, z0 + d - 1, "oak_fence_gate[facing=south,open=false]")
    # trough flush with the grass: hay to eat, a water hole to drink from (both walk-over, nothing to climb)
    put(x0 + 2, y, z0 + 1, "hay_block")
    put(x0 + 3, y, z0 + 1, "hay_block")
    put(x0 + 4, y, z0 + 2, "water")      # one in from the fence: no swimming up and over it
    put(x0 + 4, y - 1, z0 + 2, "dirt")
    # lamp on a fence post in the corner (a post is as tall as the fence: no step up)
    put(x0 + w - 2, y + 1, z0 + 1, "oak_fence")
    put(x0 + w - 2, y + 2, z0 + 1, "lantern")
    box = [x0, z0, x0 + w - 1, z0 + d - 1]
    inner = [(x, z) for z in range(z0 + 3, z0 + d - 2, 2) for x in range(x0 + 2, x0 + w - 2, 2)]
    for i in range(n):
        x, z = inner[i % len(inner)]
        mob(animal, x, y + 1, z, pen=box)
    mark(x0, z0, x0 + w - 1, z0 + d - 1, 1)
    VIEWS.setdefault("pen", [x0 + w // 2, y + 1, z0 + d + 5, x0 + w // 2, y + 1, z0 + d // 2])
    return True


def pens():
    spots = [(250, 236, "sheep"), (30, 254, "cow"), (240, 270, "pig"), (110, 236, "chicken"),
             (270, 120, "sheep"), (30, 160, "chicken"), (200, 240, "cow")]
    for x, z, animal in spots:
        for _ in range(40):
            tx, tz = x + rng.randint(-14, 14), z + rng.randint(-14, 14)
            if pen(tx, tz, 11, 9, animal, 4 if animal != "chicken" else 6):
                break


def light_grid():
    """Invisible light blocks (level 13) on every walkable surface: no monsters in town, and the town
    reads as lit at night (the person found level 6 too dark). Spaced 5 apart."""
    light = bid("minecraft:light[level=13,waterlogged=false]")
    soft = ("air", "water", "leaves", "short_grass", "fern", "poppy", "dandelion", "cornflower", "daisy", "allium",
            "orchid", "torch", "lantern", "carpet", "wheat", "potatoes", "carrots", "beetroots", "berry", "banner",
            "bed", "door", "plate", "pane", "fence", "rail", "wart", "tulip", "rose", "mushroom", "snow")
    solid = {}
    for x in range(2, SIZE - 2, 5):
        for z in range(2, SIZE - 2, 5):
            for y in range(1, HEIGHT - 1):
                below, here = int(W[x, y - 1, z]), int(W[x, y, z])
                if here != 0 or below == 0:
                    continue
                if below not in solid:
                    name = PALETTE[below]
                    solid[below] = not any(k in name for k in soft)
                if solid[below]:
                    W[x, y, z] = light


def windmill(cx, cz):
    y0 = surface(cx, cz) + 1
    round_tower(cx, cz, 3, y0, 10, roof=False)
    for dx in range(-3, 4):
        for dz in range(-3, 4):
            if dx * dx + dz * dz <= 12 and (dx * dx + dz * dz) > 4:
                for y in range(y0 + 3, y0 + 10):
                    put(cx + dx, y, cz + dz, "calcite" if (y - y0) % 4 else "dark_oak_planks")
    steep_spire(cx, cz, 2, y0 + 10, "spruce_planks", "dark_oak_fence")
    door(cx, y0, cz + 3, "north")
    # sails on the south face
    hy = y0 + 8
    put(cx, hy, cz + 4, "dark_oak_log[axis=z]")
    for i in range(1, 8):
        for (dx, dy) in ((i, i), (-i, i), (i, -i), (-i, -i)):
            if hy + dy > GROUND + 1:
                put(cx + dx, hy + dy, cz + 5, "dark_oak_fence" if i < 3 else "white_wool")
    mark(cx - 8, cz - 4, cx + 8, cz + 6)


HOUSE_SETBACK = 2      # blocks of front path between a house's door and the street edge
HOUSE_CAP = 52


def _street_side_spots(points, width):
    """Spots along both sides of a street, in order, each with the way a house there would face (toward the street)."""
    out = []
    reach = width / 2 + 0.5
    for (ax, az), (bx, bz) in zip(points, points[1:]):
        length = max(abs(bx - ax), abs(bz - az), 1)
        ux, uz = (bx - ax) / length, (bz - az) / length
        for side in (-1, 1):
            nx, nz = -uz * side, ux * side          # out from the street
            # the house faces back toward the street along the nearest axis
            if abs(nx) >= abs(nz):
                front = "west" if nx > 0 else "east"
            else:
                front = "north" if nz > 0 else "south"
            for i in range(0, int(length) + 1):
                cx, cz = ax + ux * i, az + uz * i
                out.append((cx + nx * reach, cz + nz * reach, front, side, (ax, az, bx, bz)))
    return out


def _lot(fx, fz, w, d, front):
    """House rectangle (x0, z0) whose front wall's middle is at (fx, fz)."""
    if front == "south":
        return fx - w // 2, fz - d + 1
    if front == "north":
        return fx - w // 2, fz
    if front == "east":
        return fx - w + 1, fz - d // 2
    return fx, fz - d // 2


def place_houses():
    """Houses line the streets like a real village: front doors face the road a couple of steps back, side by
    side with small gaps, their yards behind them (person 2026-12-18: "the placement of everything is kinda
    weird"; reference: villager towns and hand-built medieval streets, where every house fronts a street)."""
    placed = 0
    for points, width in ROAD_LINES:
        if width < 4:
            continue            # private lanes into the halls' grounds
        last = {}               # side -> where the previous house on that side ended (spot index)
        spots = _street_side_spots(points, width)
        for k, (sx, sz, front, side, seg) in enumerate(spots):
            if placed >= HOUSE_CAP:
                return placed
            key = (seg, side)
            if k < last.get(key, -1):
                continue
            w = rng.choice([7, 9, 9, 11])
            d = rng.choice([7, 7, 9])
            two = rng.random() < 0.45 and w >= 9
            dx, dz = DXZ[front]
            # the door sits HOUSE_SETBACK + 1 blocks out from the street edge
            fx, fz = int(round(sx - dx * (HOUSE_SETBACK + 1))), int(round(sz - dz * (HOUSE_SETBACK + 1)))
            x, z = _lot(fx, fz, w, d, front)
            if not free(x, z, x + w - 1, z + d - 1, 1):
                continue
            fp = HMAP[max(x - 2, 0):x + w + 2, max(z - 2, 0):z + d + 2]
            if fp.min() != GROUND or fp.max() != GROUND:
                continue
            # the street must be right in front of the door (not just near a corner)
            dfx, dfz = front_door_pos(x, z, x + w - 1, z + d - 1, front)
            best = None
            for dist in range(1, HOUSE_SETBACK + 4):
                tx, tz = dfx + dx * dist, dfz + dz * dist
                if 0 <= tx < SIZE and 0 <= tz < SIZE and ROAD_MASK[tx, tz]:
                    best = dist
                    break
                if 0 <= tx < SIZE and 0 <= tz < SIZE and USED[tx, tz]:
                    break
            if best is None:
                continue
            yard_rect = yard_spot(x, z, w, d, front)
            cottage(x, z, w, d, front, 2 if two else 1)
            HOUSES.append((x, z, w, d, front))
            if yard_rect:
                house_yard(yard_rect, front)
            for dist in range(1, best):
                tx, tz = dfx + dx * dist, dfz + dz * dist
                if HMAP[tx, tz] == GROUND and not RIVER_MASK[tx, tz]:
                    put(tx, GROUND, tz, mix(*PATH))
                    put(tx, GROUND + 1, tz, "air")
            # next house on this side: past this one plus a small gap (1 to 3 blocks of garden between)
            along = w if front in ("north", "south") else d
            last[key] = k + along + rng.choice([2, 3, 3, 4, 6])
            placed += 1
    return placed


def decorate():
    # lantern posts along every road, about 8 blocks apart, so the streets are lit at night
    posts = []
    for x in range(6, SIZE - 6):
        for z in range(6, SIZE - 6):
            if ROAD_MASK[x, z] or USED[x, z] or HMAP[x, z] != GROUND or RIVER_MASK[x, z]:
                continue
            # the arm reaches toward the street (play test 2026-12-18: "lights are facing the wrong way")
            toward = [(dx, dz) for dx, dz in DXZ.values() if ROAD_MASK[x + dx, z + dz]]
            if not toward or any((x - px) ** 2 + (z - pz) ** 2 < 64 for px, pz in posts):
                continue
            dx, dz = toward[0]
            if all(get(x + k * dx, yy, z + k * dz) == "minecraft:air" for k in (0, 1) for yy in range(GROUND + 1, GROUND + 5)):
                lantern_post(x, z, dx, dz)
                mark(x, z, x, z)
                posts.append((x, z))
    print("street lamps:", len(posts))
    # trees, bushes and flowers on free grass
    for _ in range(2600):
        x, z = rng.randint(8, SIZE - 9), rng.randint(8, SIZE - 9)
        if USED[x, z] or get(x, surface(x, z), z) != "minecraft:grass_block":
            continue
        r = rng.random()
        if r > 0.55:
            continue
        if r < 0.12 and not USED[max(x - 3, 0):x + 4, max(z - 3, 0):z + 4].any():
            tree(x, z)
            mark(x - 1, z - 1, x + 1, z + 1)
        elif r < 0.2:
            put(x, surface(x, z) + 1, z, mix(("oak_leaves[persistent=true]", 2), ("azalea_leaves[persistent=true]", 1),
                                              ("flowering_azalea_leaves[persistent=true]", 1)))
        else:
            flowers(x, z)


SOFT_DECOR = ("short_grass", "tall_grass", "fern", "poppy", "dandelion", "cornflower", "oxeye_daisy", "allium",
              "tulip", "azure_bluet", "blue_orchid", "lily_of_the_valley", "flower_pot", "sweet_berry_bush", "dead_bush")


def _soft(st):
    return st == "minecraft:air" or any(k in st for k in SOFT_DECOR)


def entrances():
    """Every outside door gets a clear doorstep and a path to the nearest road (the play test found doors you
    couldn't tell how to reach)."""
    from collections import deque
    doors = [(int(x), int(y), int(z)) for x, y, z in np.argwhere(np.isin(W, [i for i, st in enumerate(PALETTE)
                                                                              if "_door[" in st and "half=lower" in st]))]
    paths = 0
    lamps = 0

    def route(ox, oz, y):
        """Shortest walk over level ground from a doorstep to a road, or None."""
        prev = {(ox, oz): None}
        q = deque([(ox, oz)])
        while q:
            cx, cz = q.popleft()
            if ROAD_MASK[cx, cz]:
                return prev, (cx, cz)
            if abs(cx - ox) + abs(cz - oz) > 45:
                continue
            for dx, dz in DXZ.values():
                nx, nz = cx + dx, cz + dz
                if (nx, nz) in prev or not (1 <= nx < SIZE - 1 and 1 <= nz < SIZE - 1) or RIVER_MASK[nx, nz]:
                    continue
                if surface(nx, nz) != y - 1 or not _soft(get(nx, y, nz)) or not _soft(get(nx, y + 1, nz)):
                    continue
                prev[(nx, nz)] = (cx, cz)
                q.append((nx, nz))
        return None

    for x, y, z in doors:
        facing = PALETTE[W[x, y, z]].split("facing=")[1].split(",")[0]
        fx, fz = DXZ[facing]
        found = []
        for ox, oz in ((x + fx, z + fz), (x - fx, z - fz)):
            if not (0 < ox < SIZE - 1 and 0 < oz < SIZE - 1) or surface(ox, oz) != y - 1:
                continue
            r = route(ox, oz, y) if _soft(get(ox, y, oz)) and _soft(get(ox, y + 1, oz)) else None
            if r:
                found.append((ox, oz, r))
        if len(found) != 1:
            continue  # inside door (neither side reaches a road) or a gate (both do)
        ox, oz, (prev, end) = found[0]
        c = end
        while c:
            px, pz = c
            if get(px, y - 1, pz) in ("minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:podzol"):
                put(px, y - 1, pz, mix(("dirt_path", 5), ("coarse_dirt", 1), ("gravel", 1)))
                put(px, y, pz, "air")
            c = prev[c]
        paths += 1
        # a lantern on a wooden bracket beside the door, so every entrance is lit and easy to spot at night
        ddx, ddz = ox - x, oz - z
        for s_ in (1, -1):
            # beside the whole doorway: step past the other leaf of a double door (the play test found a
            # lantern hanging in front of a castle door leaf)
            k = 1
            while "_door[" in get(x + abs(ddz) * s_ * k, y, z + abs(ddx) * s_ * k):
                k += 1
            wx, wz = x + abs(ddz) * s_ * k, z + abs(ddx) * s_ * k
            ax, az = wx + ddx, wz + ddz
            if not (inb(wx, y + 2, wz) and inb(ax, y + 1, az)):
                continue
            if _is_full(_base(get(wx, y + 2, wz))) and get(ax, y + 2, az) == "minecraft:air" \
                    and get(ax, y + 1, az) == "minecraft:air" and get(ax, y, az) == "minecraft:air":
                put(ax, y + 2, az, "spruce_fence")
                put(ax, y + 1, az, "lantern[hanging=true]")
                lamps += 1
                break
    print("entrances: doors", len(doors), "paths laid", paths, "door lamps", lamps)


SIGNPOST_NEAR = [(150, 262), (150, 205), (128, 186), (172, 186), (126, 150), (174, 150), (150, 126),
                 (176, 99), (100, 222), (60, 170), (230, 160), (222, 150), (206, 214)]
ARROW = {0: "\u2191", 1: "\u2192", 2: "\u2193", 3: "\u2190"}   # ahead, right, behind, left
FACES = ["north", "east", "south", "west"]


def signposts():
    """Wooden signposts at the crossroads: a post with a sign on each side. Each sign lists the nearest
    buildings with an arrow as seen by the person reading it (the mod writes the text)."""
    names = {k: v for k, v in LABEL_NAMES.items() if k in NPCS}
    names["quest_board"] = "Quest Board"
    placed = 0
    for nx, nz in SIGNPOST_NEAR:
        spot = None
        for r in range(0, 8):
            for dx in range(-r, r + 1):
                for dz in range(-r, r + 1):
                    x, z = nx + dx, nz + dz
                    if spot or max(abs(dx), abs(dz)) != r or not (1 <= x < SIZE - 1 and 1 <= z < SIZE - 1):
                        continue
                    if ROAD_MASK[x, z] or HMAP[x, z] != GROUND or RIVER_MASK[x, z]:
                        continue
                    if not any(ROAD_MASK[x + a, z + b] for a, b in DXZ.values()):
                        continue
                    if all(get(x + a, y, z + b) == "minecraft:air" or _soft(get(x + a, y, z + b))
                           for a in (-1, 0, 1) for b in (-1, 0, 1) for y in range(GROUND + 1, GROUND + 4)):
                        spot = (x, z)
        if not spot:
            continue
        x, z = spot
        for y in range(GROUND + 1, GROUND + 4):
            put(x, y, z, "dark_oak_log[axis=y]")
        put(x, GROUND + 4, z, "dark_oak_fence")
        put(x, GROUND + 5, z, "lantern[hanging=false]")
        for a, b in [(-1, 0), (1, 0), (0, -1), (0, 1)]:
            for y in range(GROUND + 1, GROUND + 4):
                if _soft(get(x + a, y, z + b)):
                    put(x + a, y, z + b, "air")
        # the nearest buildings, closest first
        dests = []
        for k, label in names.items():
            tx, _, tz = NPCS[k]
            d = math.hypot(tx - x, tz - z)
            if d > 12:
                dests.append((d, label, tx, tz))
        for label, (tx, tz) in SIGN_PLACES.items():
            d = math.hypot(tx - x, tz - z)
            if d > 12:
                dests.append((d, label, tx, tz))
        dests.sort()
        for fi, face in enumerate(FACES):
            fx, fz = DXZ[face]
            lines = []
            for d, label, tx, tz in dests[:4]:
                # reader stands on the `face` side looking back at the post, i.e. toward -face
                ang = math.degrees(math.atan2(tx - x, -(tz - z)))          # 0 = north, 90 = east
                look = (fi * 90 + 180) % 360                                 # reader's view direction
                rel = int(((ang - look) % 360 + 45) // 90) % 4
                lines.append(f"{ARROW[rel]} {label}")
            SIGNS.append({"pos": [x + fx, GROUND + 2, z + fz], "block": "minecraft:dark_oak_wall_sign",
                          "facing": face, "lines": lines})
        mark(x - 1, z - 1, x + 1, z + 1)
        placed += 1
    print("signposts:", placed)


# ---------------------------------------------------------------- town life: yards, gardens, orchard, wells

# Person 2026-12-18: "add more life to the town ... more stylism and functionality". The play-test town had
# houses standing alone on wide empty lawns. Reference towns (Skyrim's Whiterun, WoW's Goldshire, Minecraft
# medieval build guides) read as lived-in because every plot shows what its people do: kitchen gardens, wood
# piles, wells to gather at, an orchard and herb beds near the alchemist, a tavern garden. Each piece is small
# and walk-around (fences only, nothing to get stuck in), sits on level ground and is marked used so the tree
# and flower pass leaves it alone.

HOUSES = []     # (x0, z0, w, d, front) of every cottage

CROPS = ("carrots[age=7]", "potatoes[age=7]", "beetroots[age=3]", "wheat[age=7]")
YARD_DEPTH = 5


def _plot_ok(x0, z0, x1, z1):
    """Level, unused grass with no road or river in it."""
    if x0 < 8 or z0 < 8 or x1 > SIZE - 9 or z1 > SIZE - 9:
        return False
    sl = (slice(x0, x1 + 1), slice(z0, z1 + 1))
    return not USED[sl].any() and not ROAD_MASK[sl].any() and not RIVER_MASK[sl].any() \
        and (HMAP[sl] == GROUND).all()


def yard_spot(x, z, w, d, front):
    """The strip behind a house (the side away from its door), one block clear of the back wall."""
    back = OPP[front]
    gap = 3     # cottage() marks 2 around the house; one more so the yard fence doesn't touch the eaves
    if back == "north":
        r = (x, z - gap - YARD_DEPTH + 1, x + w - 1, z - gap)
    elif back == "south":
        r = (x, z + d - 1 + gap, x + w - 1, z + d - 1 + gap + YARD_DEPTH - 1)
    elif back == "west":
        r = (x - gap - YARD_DEPTH + 1, z, x - gap, z + d - 1)
    else:
        r = (x + w - 1 + gap, z, x + w - 1 + gap + YARD_DEPTH - 1, z + d - 1)
    return r if _plot_ok(r[0] - 1, r[1] - 1, r[2] + 1, r[3] + 1) else None


def _fence_ring(x0, z0, x1, z1, gate_side, wood="oak"):
    y = GROUND + 1
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if x in (x0, x1) or z in (z0, z1):
                put(x, y, z, f"{wood}_fence")
    gx, gz = front_door_pos(x0, z0, x1, z1, gate_side)
    put(gx, y, gz, f"{wood}_fence_gate[facing={gate_side},open=false]")
    return gx, gz


def kitchen_garden(x0, z0, x1, z1, gate_side):
    """Fenced vegetable rows with a water channel (so the farmland stays wet) and a composter."""
    _fence_ring(x0, z0, x1, z1, gate_side)
    along_x = (x1 - x0) >= (z1 - z0)
    crop = rng.choice(CROPS)
    for x in range(x0 + 1, x1):
        for z in range(z0 + 1, z1):
            mid = (z == (z0 + z1) // 2) if along_x else (x == (x0 + x1) // 2)
            if mid:
                put(x, GROUND, z, "water")
                put(x, GROUND - 1, z, "dirt")
            else:
                put(x, GROUND, z, "farmland[moisture=7]")
                put(x, GROUND + 1, z, crop if rng.random() < 0.9 else rng.choice(CROPS))
    # a composter in a corner, inside the fence (stands on the corner farmland's neighbour: swap to grass)
    cx, cz = x0 + 1, z0 + 1
    put(cx, GROUND, cz, "coarse_dirt")
    put(cx, GROUND + 1, cz, "composter")


def wood_pile(x0, z0, x1, z1):
    """Split logs stacked under a little slab roof, a chopping stump and a barrel."""
    along_x = (x1 - x0) >= (z1 - z0)
    n = min(5, (x1 - x0 + 1) if along_x else (z1 - z0 + 1))
    for i in range(n):
        x, z = (x0 + i, z0 + 1) if along_x else (x0 + 1, z0 + i)
        log = rng.choice(("oak_log", "spruce_log", "birch_log"))
        axis = "z" if along_x else "x"
        for y in (GROUND + 1, GROUND + 2):
            put(x, y, z, f"{log}[axis={axis}]")
        put(x, GROUND + 3, z, "spruce_slab[type=bottom]")
    sx, sz = (x0 + n, z0 + 3) if along_x else (x0 + 3, z0 + n)
    sx, sz = min(sx, x1), min(sz, z1)
    put(sx, GROUND + 1, sz, "stripped_oak_log[axis=y]")
    bx, bz = (x0, z0 + 3) if along_x else (x0 + 3, z0)
    put(bx, GROUND + 1, bz, "barrel[facing=up]")
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if rng.random() < 0.35 and get(x, GROUND + 1, z) == "minecraft:air":
                put(x, GROUND, z, "coarse_dirt")


def flower_bed(x0, z0, x1, z1):
    """Rows of flowers between strips of bare soil, a bench and a bee hive."""
    kinds = rng.sample(["poppy", "dandelion", "cornflower", "oxeye_daisy", "allium", "azure_bluet",
                        "red_tulip", "orange_tulip", "white_tulip", "pink_tulip", "lily_of_the_valley"], 3)
    along_x = (x1 - x0) >= (z1 - z0)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            row = (z - z0) if along_x else (x - x0)
            if row % 2 == 0:
                put(x, GROUND + 1, z, kinds[(row // 2) % 3])
            else:
                put(x, GROUND, z, "coarse_dirt" if rng.random() < 0.5 else "grass_block")
    # bench facing the flowers, and a bee hive at the far end
    if along_x:
        put(x0, GROUND + 1, z0 + 1, "spruce_stairs[facing=west]")
        put(x0, GROUND + 1, z0 + 2, "spruce_stairs[facing=west]") if z1 - z0 >= 2 else None
        put(x1, GROUND + 1, z1 - 1, "beehive[facing=west]")
    else:
        put(x0 + 1, GROUND + 1, z0, "spruce_stairs[facing=north]")
        put(x1 - 1, GROUND + 1, z1, "beehive[facing=north]")


def house_yard(r, front):
    x0, z0, x1, z1 = r
    kind = mix(("garden", 5), ("wood", 3), ("flowers", 3))
    if kind == "garden":
        kitchen_garden(x0, z0, x1, z1, front)       # gate faces the house
    elif kind == "wood":
        wood_pile(x0, z0, x1, z1)
    else:
        flower_bed(x0, z0, x1, z1)
    YARDS[kind] = YARDS.get(kind, 0) + 1
    if kind == "garden" and "house-yard" not in VIEWS:
        cx, cz = (x0 + x1) // 2, (z0 + z1) // 2
        dx, dz = DXZ[front]
        VIEWS["house-yard"] = [cx - dx * 7 + 3, GROUND + 5, cz - dz * 7 + 3, cx, GROUND + 1, cz]
    mark(x0, z0, x1, z1, 1)


YARDS = {}


def fruit_tree(x, z):
    """A short round orchard tree: oak with blossom (flowering azalea) in the crown."""
    y = GROUND + 1
    for i in range(3):
        put(x, y + i, z, "oak_log")
    for yy in range(y + 2, y + 5):
        r = 2 if yy < y + 4 else 1
        for dx in range(-r, r + 1):
            for dz in range(-r, r + 1):
                if dx * dx + dz * dz <= r * r + 1 and get(x + dx, yy, z + dz) == "minecraft:air":
                    put(x + dx, yy, z + dz, mix(("oak_leaves[persistent=true]", 3),
                                                ("flowering_azalea_leaves[persistent=true]", 1)))


def orchard(x0, z0, x1, z1):
    """Fenced orchard: rows of fruit trees, a mown path down the middle, bee hives, a cart of crates."""
    if not _plot_ok(x0, z0, x1, z1):
        return False
    _fence_ring(x0, z0, x1, z1, "east")
    gx, gz = front_door_pos(x0, z0, x1, z1, "west")
    put(gx, GROUND + 1, gz, "oak_fence_gate[facing=west,open=false]")
    mz = (z0 + z1) // 2
    for x in range(x0 + 1, x1):
        put(x, GROUND, mz, "dirt_path")
    trees = 0
    for x in range(x0 + 3, x1 - 2, 6):
        for z in range(z0 + 3, z1 - 2, 6):
            if abs(z - mz) < 3:
                continue
            fruit_tree(x + rng.randint(-1, 1), z)
            trees += 1
    for x in range(x0 + 6, x1 - 3, 12):
        put(x, GROUND + 1, mz - 2, "beehive[facing=south]")
        put(x + 3, GROUND + 1, mz + 2, "beehive[facing=north]")
    # picking corner: crates (barrels) and baskets of fruit near the east gate
    cx = x1 - 3
    for dz, b in ((-2, "barrel[facing=up]"), (2, "barrel[facing=up]"), (3, "hay_block")):
        put(cx, GROUND + 1, mz + dz, b)
    put(cx - 1, GROUND + 1, mz + 3, "composter")
    for x in range(x0 + 1, x1):
        for z in range(z0 + 1, z1):
            if get(x, GROUND + 1, z) == "minecraft:air" and z != mz and rng.random() < 0.18:
                put(x, GROUND + 1, z, mix(("short_grass", 6), ("dandelion", 1), ("oxeye_daisy", 1), ("poppy", 0.5)))
    mark(x0, z0, x1, z1, 1)
    VIEWS["orchard"] = [x1 + 6, GROUND + 6, mz + 6, (x0 + x1) // 2, GROUND + 2, mz]
    print("orchard trees:", trees)
    return True


def herb_garden(x0, z0, x1, z1):
    """The Alchemist's herb garden: raised beds of herbs, berries and mushrooms on podzol, a pumpkin and
    melon patch, a cauldron and brewing table."""
    if not _plot_ok(x0, z0, x1, z1):
        return False
    _fence_ring(x0, z0, x1, z1, "north", wood="spruce")
    gx, gz = front_door_pos(x0, z0, x1, z1, "west")
    put(gx, GROUND + 1, gz, "spruce_fence_gate[facing=west,open=false]")
    herbs = (("fern", 3), ("sweet_berry_bush[age=3]", 2), ("azure_bluet", 1), ("allium", 1),
             ("lily_of_the_valley", 1), ("blue_orchid", 1), ("brown_mushroom", 1), ("red_mushroom", 1))
    beds = 0
    for bx in range(x0 + 2, x1 - 4, 6):
        for bz in range(z0 + 2, z1 - 6, 5):
            # 4x3 bed: stripped-log border at ground level, podzol in the middle
            for x in range(bx, bx + 4):
                for z in range(bz, bz + 3):
                    edge = x in (bx, bx + 3) or z in (bz, bz + 2)
                    if edge:
                        put(x, GROUND, z, "stripped_spruce_log[axis=x]" if z in (bz, bz + 2) else "stripped_spruce_log[axis=z]")
                    else:
                        put(x, GROUND, z, "podzol")
                        put(x, GROUND + 1, z, mix(*herbs))
            beds += 1
    # brewing corner by the gate
    put(x0 + 2, GROUND + 1, z1 - 2, "water_cauldron[level=3]")
    put(x0 + 3, GROUND + 1, z1 - 2, "spruce_planks")
    put(x0 + 3, GROUND + 2, z1 - 2, "brewing_stand")
    put(x0 + 4, GROUND + 1, z1 - 2, "barrel[facing=up]")
    # pumpkins and melons along the east fence
    for z in range(z0 + 2, z1 - 1, 2):
        put(x1 - 2, GROUND + 1, z, mix(("pumpkin", 1), ("melon", 1), ("carved_pumpkin[facing=west]", 0.2)))
    mark(x0, z0, x1, z1, 1)
    VIEWS["herb-garden"] = [x0 - 5, GROUND + 6, z1 + 5, (x0 + x1) // 2, GROUND + 1, (z0 + z1) // 2]
    print("herb beds:", beds)
    return True


def tavern_garden(x0, z0, x1, z1):
    """Outdoor tables by the Tavern under strings of lanterns, a little stage for a bard, ale barrels."""
    if not _plot_ok(x0, z0, x1, z1):
        return False
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            put(x, GROUND, z, "dirt_path" if (x - x0) % 7 == 0 or (z - z0) % 6 == 1 else "grass_block")
    # lantern poles at the corners and middle of each long side, joined by a beam of fences
    poles = [(x0, z0), (x1, z0), (x0, z1), (x1, z1), ((x0 + x1) // 2, z0), ((x0 + x1) // 2, z1)]
    for px, pz in poles:
        for y in range(GROUND + 1, GROUND + 5):
            put(px, y, pz, "spruce_fence")
    for x in range(x0, x1 + 1):
        for z in (z0, z1):
            put(x, GROUND + 4, z, "spruce_fence")
            if (x - x0) % 3 == 1:
                put(x, GROUND + 3, z, "lantern[hanging=true]")
    # tables: fence leg + pressure plate top, stair seats either side
    tables = 0
    for tx in range(x0 + 4, x1 - 3, 7):
        for tz in range(z0 + 4, z1 - 7, 6):
            put(tx, GROUND + 1, tz, "spruce_fence")
            put(tx, GROUND + 2, tz, "spruce_pressure_plate")
            put(tx - 1, GROUND + 1, tz, "spruce_stairs[facing=east]")
            put(tx + 1, GROUND + 1, tz, "spruce_stairs[facing=west]")
            tables += 1
    # stage along the south side: a raised platform, a jukebox and a note block (the bard plays here at night)
    sx0, sx1, sz = (x0 + x1) // 2 - 3, (x0 + x1) // 2 + 3, z1 - 3
    for x in range(sx0, sx1 + 1):
        for z in range(sz, sz + 2):
            put(x, GROUND + 1, z, "spruce_slab[type=bottom]")
    put(sx0, GROUND + 1, sz + 1, "jukebox")
    put(sx1, GROUND + 1, sz + 1, "note_block")
    # ale barrels stacked by the tavern side
    for z in range(z0 + 2, z0 + 5):
        put(x1 - 1, GROUND + 1, z, "barrel[facing=east]")
    put(x1 - 1, GROUND + 2, z0 + 3, "barrel[facing=east]")
    mark(x0, z0, x1, z1, 1)
    NPC_SPOTS_LIFE["bard"] = [(x0 + x1) // 2, GROUND + 2, sz + 1]
    # the bard: a townsperson who keeps to the garden; the tunes play from the stage in the evening
    mob("villager", (x0 + x1) // 2, GROUND + 1, sz - 2, name="Bard", home=[x0 + 1, z0 + 1, x1 - 1, z1 - 1])
    VIEWS["tavern-garden"] = [x0 + 2, GROUND + 4, z0 - 4, (x0 + x1) // 2, GROUND + 1, (z0 + z1) // 2]
    print("tavern garden tables:", tables)
    return True


NPC_SPOTS_LIFE = {}   # spots for townsfolk routines (bard stage etc.), written to town.json "life"


def well(x, z):
    """A covered well: water in a full-block rim (no walls touching the water: they'd waterlog and spill),
    stone wall on top of the rim so nobody walks or wanders in, fence posts and a slab roof with a lantern."""
    for dx in range(-1, 2):
        for dz in range(-1, 2):
            put(x + dx, GROUND - 1, z + dz, "cobblestone")
            if dx == 0 and dz == 0:
                put(x, GROUND, z, "water")
                continue
            put(x + dx, GROUND, z + dz, "cobblestone")
            put(x + dx, GROUND + 1, z + dz, mix(("cobblestone", 3), ("mossy_cobblestone", 1)))
            corner = dx != 0 and dz != 0
            for y in range(GROUND + 2, GROUND + 5):
                if corner:
                    put(x + dx, y, z + dz, "spruce_fence")
            if not corner:
                put(x + dx, GROUND + 2, z + dz, "cobblestone_wall")
    for dx in range(-2, 3):
        for dz in range(-2, 3):
            put(x + dx, GROUND + 5, z + dz, "spruce_slab[type=bottom]")
            if abs(dx) == 2 or abs(dz) == 2:
                if get(x + dx, GROUND + 1, z + dz) == "minecraft:air":
                    put(x + dx, GROUND, z + dz, mix(*PATH))
    put(x, GROUND + 4, z, "lantern[hanging=true]")
    mark(x - 2, z - 2, x + 2, z + 2, 1)
    VIEWS.setdefault("well", [x + 6, GROUND + 3, z + 6, x, GROUND + 2, z])


def wells(near):
    placed = 0
    for nx, nz in near:
        done = False
        for r in range(0, 20):
            for dx in range(-r, r + 1):
                for dz in range(-r, r + 1):
                    if done or max(abs(dx), abs(dz)) != r:
                        continue
                    x, z = nx + dx, nz + dz
                    if not _plot_ok(x - 3, z - 3, x + 3, z + 3):
                        continue
                    # beside a road so people pass by it
                    if not ROAD_MASK[x - 5:x + 6, z - 5:z + 6].any():
                        continue
                    well(x, z)
                    placed += 1
                    done = True
    print("wells:", placed)


def meadow(x0, z0, x1, z1):
    """Riverside meadow in the north-west: wildflowers, bee hives on posts, two benches facing the river."""
    if not _plot_ok(x0, z0, x1, z1):
        return False
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if rng.random() < 0.3:
                put(x, GROUND + 1, z, mix(("short_grass", 10), ("fern", 2), ("cornflower", 1), ("oxeye_daisy", 1), ("allium", 0.6),
                                          ("azure_bluet", 1), ("poppy", 0.6), ("dandelion", 1)))
    for i, (x, z) in enumerate(((x0 + 4, z0 + 4), (x1 - 4, z0 + 6), (x0 + 7, z1 - 5), (x1 - 5, z1 - 4))):
        put(x, GROUND + 1, z, "oak_fence")
        put(x, GROUND + 2, z, f"beehive[facing={('south', 'east', 'north', 'west')[i]}]")
        put(x + 1, GROUND + 1, z, "air")
    bz = (z0 + z1) // 2
    for dz in (-1, 0, 1):
        put(x1 - 1, GROUND + 1, bz + dz, "spruce_stairs[facing=west]")
        put(x1 - 1, GROUND + 1, bz + dz + 5, "spruce_stairs[facing=west]") if bz + dz + 5 < z1 else None
    mark(x0, z0, x1, z1, 1)
    return True



EXTRA_LABELS = []   # names over places with no NPC (Training Yard)
SIGN_PLACES = {}    # extra signpost destinations: name -> (x, z)


def training_yard(x0, z0, x1, z1):
    """Training Yard (person 2026-12-18, town life plan item 3): a fenced, packed-earth yard with a row of straw
    training dummies (kingdom_core:training_dummy: take any hit, show your DPS, never die), an archery lane with
    target blocks, weapon barrels and benches for onlookers. Like the striking dummies in WoW's capitals and FFXIV."""
    if not _plot_ok(x0, z0, x1, z1):
        return False
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            put(x, GROUND, z, mix(("coarse_dirt", 4), ("dirt_path", 3), ("gravel", 1), ("packed_mud", 1)))
    _fence_ring(x0, z0, x1, z1, "north", wood="spruce")
    gx, gz = front_door_pos(x0, z0, x1, z1, "west")
    put(gx, GROUND + 1, gz, "spruce_fence_gate[facing=west,open=false]")
    # lantern posts on the corners
    for cx, cz in ((x0, z0), (x1, z0), (x0, z1), (x1, z1)):
        put(cx, GROUND + 2, cz, "spruce_fence")
        put(cx, GROUND + 3, cz, "lantern")
    # dummies in a row across the west half, each on a hay-bale footing with a red banner behind it
    dz = (z0 + z1) // 2
    dummies = 0
    for x in range(x0 + 4, x0 + (x1 - x0) // 2 + 1, 4):
        MOBS.append({"type": "kingdom_core:training_dummy", "pos": [x, GROUND + 1, dz]})
        put(x, GROUND, dz, "hay_block")
        put(x, GROUND + 1, dz + 2, "red_banner[rotation=8]")
        dummies += 1
    # archery lane in the east half: targets on hay against the east fence, a stone shooting line 14 back
    tz0 = dz - 4
    for i, tz in enumerate(range(tz0, tz0 + 9, 4)):
        put(x1 - 2, GROUND + 1, tz, "hay_block")
        put(x1 - 2, GROUND + 2, tz, "target")
    for z in range(tz0 - 1, tz0 + 10):
        put(x1 - 16, GROUND, z, "polished_andesite")
    # weapon barrels and a grindstone by the gate, benches along the south fence
    for i, b in enumerate(("barrel[facing=up]", "barrel[facing=up]", "grindstone[face=floor,facing=north]")):
        put(x0 + 2 + i, GROUND + 1, z0 + 2, b)
    for x in range(x0 + 3, x1 - 2, 4):
        put(x, GROUND + 1, z1 - 1, "spruce_stairs[facing=north]")
        put(x + 1, GROUND + 1, z1 - 1, "spruce_stairs[facing=north]")
    mark(x0, z0, x1, z1, 1)
    cx = (x0 + x1) // 2
    path_to_road(cx, z0, ("north",))
    path_to_road(x0, (z0 + z1) // 2, ("west",))
    EXTRA_LABELS.append({"name": "Training Yard", "ground": [cx, GROUND + 1, z0 - 1], "pos": [cx, GROUND + 5, z0 - 1]})
    SIGN_PLACES["Training Yard"] = (cx, (z0 + z1) // 2)
    VIEWS["training-yard"] = [x0 - 4, GROUND + 6, z0 - 4, x0 + (x1 - x0) // 3, GROUND + 1, dz]
    print("training yard: dummies", dummies, "at", x0, z0, x1, z1)
    return True



def workshop(x0, z0, x1, z1):
    """Public Workshop by the Blacksmith (town life plan item 4): an open-sided timber hall where anyone can use
    the work stations without storage (the town is protected land: these are the blocks anyone may use there).
    Crafting tables, a smithing table, stonecutter, loom, grindstone, fletching and cartography tables. No anvil
    (it wears out and would vanish) and no enchanting table (enchanting is the kingdoms' Enchanter's Altar)."""
    if not _plot_ok(x0 - 1, z0 - 1, x1 + 1, z1 + 1):
        return False
    y = GROUND + 1
    # stone plinth with a plank floor
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            put(x, GROUND, z, stone_wall_block() if edge else "spruce_planks")
            for yy in range(y, y + 6):
                put(x, yy, z, "air")
    # timber posts every 4 blocks around the edge, a beam on top
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if not (x in (x0, x1) or z in (z0, z1)):
                continue
            post = (x - x0) % 4 == 0 or x == x1
            post = post if z in (z0, z1) else ((z - z0) % 4 == 0 or z == z1)
            if post:
                for yy in range(y, y + 4):
                    put(x, yy, z, "dark_oak_log[axis=y]")
            put(x, y + 4, z, "dark_oak_log[axis=x]" if z in (z0, z1) else "dark_oak_log[axis=z]")
    # back wall (north): plaster between the posts, with windows
    for x in range(x0 + 1, x1):
        if (x - x0) % 4 == 0:
            continue
        for yy in range(y, y + 4):
            put(x, yy, z0, "glass_pane" if yy == y + 2 and (x - x0) % 4 == 2 else "calcite")
    gable_roof(x0, z0, x1, z1, y + 5, "spruce", "x", "calcite")
    # work benches along the back wall and the two short sides
    stations = ["crafting_table", "smithing_table", "stonecutter[facing=south]", "crafting_table", "loom[facing=south]",
                "fletching_table", "cartography_table", "crafting_table", "grindstone[face=floor,facing=south]"]
    i = 0
    for x in range(x0 + 1, x1):
        if (x - x0) % 4 == 0 or i >= len(stations):
            continue
        put(x, y, z0 + 1, stations[i])
        i += 1
    # a long table in the middle with lanterns and some tools lying about (barrels are decor only: protected)
    mz = (z0 + z1) // 2 + 1
    for x in range(x0 + 3, x1 - 2):
        put(x, y, mz, "spruce_fence")
        put(x, y + 1, mz, "spruce_pressure_plate" if (x - x0) % 3 else "lantern")
    for x in range(x0 + 2, x1 - 1, 4):
        put(x, y + 4 - 1, mz - 2, "lantern[hanging=true]")
    cx = (x0 + x1) // 2
    path_to_road(cx, z1, ("south", "east"))
    path_to_road(x1, (z0 + z1) // 2, ("east", "south"))
    mark(x0, z0, x1, z1, 2)
    EXTRA_LABELS.append({"name": "Workshop", "ground": [cx, GROUND + 1, z1 + 1], "pos": [cx, y + 9, z1 + 1]})
    SIGN_PLACES["Workshop"] = (cx, (z0 + z1) // 2)
    VIEWS["workshop"] = [cx + 3, y + 3, z1 + 7, cx, y + 1, z0 + 1]
    print("workshop at", x0, z0, x1, z1, "stations", i)
    return True



def path_to_road(x, z, dirs=("north", "south", "east", "west"), reach=30):
    """Lays a footpath from (x, z) to the nearest road in one of the given directions, over level grass only."""
    best = None
    for f in dirs:
        dx, dz = DXZ[f]
        for d in range(1, reach):
            tx, tz = x + dx * d, z + dz * d
            if not (0 <= tx < SIZE and 0 <= tz < SIZE) or RIVER_MASK[tx, tz] or HMAP[tx, tz] != GROUND:
                break
            if ROAD_MASK[tx, tz]:
                if best is None or d < best[0]:
                    best = (d, dx, dz)
                break
            if USED[tx, tz] and d > 2:
                break
    if not best:
        return False
    d, dx, dz = best
    for k in range(1, d):
        tx, tz = x + dx * k, z + dz * k
        put(tx, GROUND, tz, mix(*PATH))
        if _soft(get(tx, GROUND + 1, tz)):
            put(tx, GROUND + 1, tz, "air")
    return True


def place_near(fn, x0, z0, w, d, reach=16):
    """Runs fn(x0, z0, x1, z1) at the first spot near (x0, z0) where the plot is free (closest first)."""
    for r in range(0, reach + 1, 2):
        for dx in range(-r, r + 1, 2):
            for dz in range(-r, r + 1, 2):
                if max(abs(dx), abs(dz)) == r and fn(x0 + dx, z0 + dz, x0 + dx + w - 1, z0 + dz + d - 1):
                    return True
    print("town life: no room for", fn.__name__)
    return False


def town_districts():
    """The bigger town-life places, laid out before the houses so they get the room they need."""
    place_near(orchard, 46, 112, 33, 31)
    place_near(herb_garden, 72, 176, 29, 27)
    place_near(tavern_garden, 20, 204, 23, 21)
    place_near(meadow, 12, 66, 31, 31)
    place_near(training_yard, 236, 170, 38, 28, reach=24)
    place_near(workshop, 196, 200, 17, 11, reach=24)


def town_life():
    wells([(200, 236), (96, 236), (220, 170), (104, 136), (60, 150), (250, 232), (186, 120)])
    print("house yards:", YARDS)


def build():
    build_terrain()
    build_river()
    build_roads()
    castle_stairs()
    bridges()
    town_wall()
    castle()
    market()
    tavern(56, 222)
    blacksmith(184, 186)
    alchemist_house(48, 186)
    guard_tower(40, 44, "dungeon_scout")
    stone_hall(216, 46, 33, 19, "south", "class_master")
    stone_hall(240, 122, 21, 27, "west", "clan_registrar", colors=("red", "yellow"))
    compound(206, 36, 264, 96, [(231, 96)], yard=(242, 76))
    compound(228, 112, 268, 152, [(228, 135)])
    mark(206, 36, 264, 96, 1)
    mark(228, 112, 268, 152, 1)
    for (x, z, w, d) in ((22, 236, 13, 11),):
        farm(x, z, w, d)
    town_districts()
    n = place_houses()
    pens()
    town_life()
    signposts()
    decorate()
    entrances()
    storybook_theme()
    fix_windows()
    fix_paths()
    fix_support()
    fix_floating()
    connect_shapes()
    light_grid()
    fill_dark()
    fix_mobs()
    return n



# ---------------------------------------------------------------- outskirts (town life plan item 5)

# Roads leave town through the three gates and run out ~150 blocks past the walls (to ~300 from the middle),
# through the monster-free margin, with a farmstead, a lumber camp and a quarry yard along them. The game lays the
# roads over the real land and sets each place down on a levelled pad (town/OutskirtsBuilder.java); the thread
# "Make the world feel alive" carries the roads on from "road_ends" into the wilds. Positions are relative to the
# town's north-west corner like everything else in town.json (so they can be negative or past 300).
ROAD_REACH = 150


def _wiggle(points, amp, seed):
    """Gentle bends: every inner point nudged sideways a little (same every run)."""
    r = random.Random(seed)
    out = [points[0]]
    for (x, z) in points[1:-1]:
        out.append([x + r.randint(-amp, amp), z + r.randint(-amp, amp)])
    out.append(points[-1])
    return out


def outskirts_plan():
    gx, gz = GATES_OUT["south"]
    wx, wz = GATES_OUT.get("west", [1, WEST_GATE_Z])
    ex, ez = GATES_OUT.get("east", [SIZE - 2, EAST_GATE_Z])
    south = _wiggle([[gx, gz + 1]] + [[gx, gz + 1 + k] for k in range(30, ROAD_REACH, 30)] + [[gx, SIZE + ROAD_REACH]], 4, 1)
    west = _wiggle([[wx - 1, wz]] + [[wx - 1 - k, wz] for k in range(30, ROAD_REACH, 30)] + [[-ROAD_REACH, wz]], 4, 2)
    east = _wiggle([[ex + 1, ez]] + [[ex + 1 + k, ez] for k in range(30, ROAD_REACH, 30)] + [[SIZE + ROAD_REACH, ez]], 4, 3)
    roads = [{"gate": "south", "points": south}, {"gate": "west", "points": west}, {"gate": "east", "points": east}]
    road_ends = [{"gate": "south", "x": south[-1][0], "z": south[-1][1], "dir": "S", "width": 3},
                 {"gate": "west", "x": west[-1][0], "z": west[-1][1], "dir": "W", "width": 3},
                 {"gate": "east", "x": east[-1][0], "z": east[-1][1], "dir": "E", "width": 3}]
    signposts = [{"x": gx + 4, "z": gz + 4}, {"x": wx - 4, "z": wz + 4}, {"x": ex + 4, "z": ez + 4},
                 {"x": south[-1][0] + 3, "z": south[-1][1] - 2}, {"x": west[-1][0] + 2, "z": west[-1][1] + 3},
                 {"x": east[-1][0] - 2, "z": east[-1][1] + 3}]
    return {"road_width": 3, "lamp_every": 24, "roads": roads, "road_ends": road_ends, "signposts": signposts,
            "places": [dict(p) for p in OUTSKIRTS]}


# name, template min corner (x, z) relative to the town, size; the label floats over "label_at" (template-relative)
OUTSKIRTS = []


def _outskirts_reset():
    W[:] = 0
    HMAP[:] = GROUND
    USED[:] = False
    ROAD_MASK[:] = False
    RIVER_MASK[:] = False
    fill(0, 0, 0, SIZE - 1, GROUND - 1, SIZE - 1, "dirt")
    fill(0, GROUND, 0, SIZE - 1, GROUND, SIZE - 1, "grass_block")


def farmstead(x0, z0):
    """Two wheat fields, a windmill, a farmhouse facing the road (east), hay and a cart."""
    farm(x0 + 2, z0 + 2, 15, 11)
    farm(x0 + 2, z0 + 15, 15, 11)
    windmill(x0 + 26, z0 + 7)
    cottage(x0 + 21, z0 + 17, 9, 7, "east")
    for (dx, dz) in ((19, 3), (19, 4), (20, 3)):
        put(x0 + dx, GROUND + 1, z0 + dz, "hay_block[axis=y]")
    put(x0 + 19, GROUND + 2, z0 + 3, "hay_block[axis=x]")
    # cart: two wheels (dark oak trapdoors would float), a plank bed with barrels
    for dz in (13, 14):
        put(x0 + 32, GROUND + 1, z0 + dz, "spruce_slab[type=top]")
    put(x0 + 31, GROUND + 1, z0 + 13, "barrel[facing=up]")
    put(x0 + 33, GROUND + 1, z0 + 14, "composter")
    lantern_post(x0 + 34, z0 + 25)
    return [x0 + 26, GROUND + 14, z0 + 7]


def lumber_camp(x0, z0):
    """Log piles, stumps, a sawhorse, a cabin facing the road (south), a cold fire ring with log benches."""
    cottage(x0 + 2, z0 + 2, 7, 7, "south")
    # two log piles under slab roofs
    for (px, pz) in ((x0 + 12, z0 + 2), (x0 + 12, z0 + 7)):
        for i in range(5):
            for dy in (1, 2):
                put(px + i, GROUND + dy, pz, "spruce_log[axis=z]" if i % 2 else "oak_log[axis=z]")
                put(px + i, GROUND + dy, pz + 1, "spruce_log[axis=z]" if i % 2 == 0 else "oak_log[axis=z]")
            put(px + i, GROUND + 3, pz, "spruce_slab[type=bottom]")
            put(px + i, GROUND + 3, pz + 1, "spruce_slab[type=bottom]")
    # sawhorse with a log across it
    put(x0 + 19, GROUND + 1, z0 + 12, "spruce_fence")
    put(x0 + 21, GROUND + 1, z0 + 12, "spruce_fence")
    for x in range(x0 + 18, x0 + 23):
        put(x, GROUND + 2, z0 + 12, "stripped_spruce_log[axis=x]")
    # stumps and chips
    for (dx, dz) in ((4, 13), (9, 15), (16, 16), (22, 5), (23, 15)):
        put(x0 + dx, GROUND + 1, z0 + dz, "stripped_oak_log[axis=y]")
    for x in range(x0, x0 + 26):
        for z in range(z0, z0 + 20):
            if get(x, GROUND + 1, z) == "minecraft:air" and rng.random() < 0.12:
                put(x, GROUND, z, "coarse_dirt")
    # fire ring (unlit: a lit campfire burns players who step on it) with log benches
    cx, cz = x0 + 11, z0 + 14
    put(cx, GROUND + 1, cz, "campfire[lit=false]")
    put(cx - 2, GROUND + 1, cz, "spruce_log[axis=z]")
    put(cx + 2, GROUND + 1, cz, "spruce_log[axis=z]")
    put(cx, GROUND + 1, cz + 2, "spruce_log[axis=x]")
    lantern_post(x0 + 24, z0 + 18)
    for (dx, dz) in ((0, 18), (25, 0), (24, 9)):
        tree(x0 + dx, z0 + dz, "spruce")
    return [x0 + 13, GROUND + 6, z0 + 10]


def quarry_yard(x0, z0):
    """Cut stone stacked in blocks, a timber crane, a mason's shed facing the road (north), gravel underfoot."""
    for x in range(x0, x0 + 26):
        for z in range(z0, z0 + 20):
            put(x, GROUND, z, mix(("gravel", 3), ("andesite", 2), ("coarse_dirt", 2), ("stone", 1), ("grass_block", 2)))
    cottage(x0 + 17, z0 + 2, 7, 7, "north")
    # stacks of cut stone
    for (px, pz, h) in ((x0 + 2, z0 + 2, 2), (x0 + 6, z0 + 2, 3), (x0 + 2, z0 + 7, 1), (x0 + 10, z0 + 6, 2)):
        for dx in range(3):
            for dz in range(3):
                for dy in range(1, h + 1):
                    put(px + dx, GROUND + dy, pz + dz, mix(("stone_bricks", 3), ("smooth_stone", 2), ("cobblestone", 1)))
    # crane: a post, an arm, a chain with a block hanging off it
    cx, cz = x0 + 8, z0 + 14
    for y in range(GROUND + 1, GROUND + 9):
        put(cx, y, cz, "dark_oak_log[axis=y]")
    for x in range(cx + 1, cx + 6):
        put(x, GROUND + 8, cz, "dark_oak_log[axis=x]")
    for y in range(GROUND + 4, GROUND + 8):
        put(cx + 5, y, cz, "chain[axis=y]")
    put(cx + 5, GROUND + 3, cz, "stone_bricks")
    put(cx + 5, GROUND + 2, cz, "stone_bricks")
    put(cx + 5, GROUND + 1, cz, "stone_bricks")
    # mason's tools: stonecutter, barrels
    put(x0 + 15, GROUND + 1, z0 + 12, "stonecutter[facing=north]")
    put(x0 + 16, GROUND + 1, z0 + 12, "barrel[facing=up]")
    lantern_post(x0 + 24, z0 + 18)
    return [x0 + 12, GROUND + 6, z0 + 10]


def build_outskirts(out_dir):
    """Writes the outskirts places as their own structure templates (town/outskirts_<name>.nbt)."""
    import os
    _outskirts_reset()
    kinds = [("farmstead", farmstead, 36, 28, "Farmstead"), ("lumber_camp", lumber_camp, 26, 20, "Lumber Camp"),
             ("quarry_yard", quarry_yard, 26, 20, "Quarry Yard")]
    x, spots = 12, []
    for name, fn, w, d, label in kinds:
        fn(x, 12)
        spots.append((name, x, w, d))
        x += w + 12
    storybook_theme()   # same colours as the town (cottage banners and wool)
    fix_windows()
    for name, x, w, d in spots:
        h, n = write_nbt(os.path.join(out_dir, f"outskirts_{name}.nbt"), x, 12, w, d)
        print(f"outskirts {name}: {w}x{h}x{d} blocks={n}")
    ok = check_floating()
    ok = check_outskirts() and ok
    return check_windows() and ok


def check_outskirts():
    """Fail if an outskirts place sits on a road or inside the town's land blend ring, or a road end is past
    ROAD_REACH (the world thread carries the roads on from there)."""
    plan = outskirts_plan()
    bad = []
    road = set()
    for r in plan["roads"]:
        pts = r["points"]
        for (ax, az), (bx, bz) in zip(pts, pts[1:]):
            n = max(abs(bx - ax), abs(bz - az))
            for t in range(n + 1):
                x, z = round(ax + (bx - ax) * t / n), round(az + (bz - az) * t / n)
                for dx in range(-3, 4):
                    for dz in range(-3, 4):
                        road.add((x + dx, z + dz))
    for p in plan["places"]:
        x0, z0, (w, d) = p["x"], p["z"], p["size"]
        if any((x, z) in road for x in range(x0, x0 + w) for z in range(z0, z0 + d)):
            bad.append(p["name"] + " is on a road")
        if x0 + w > -20 and x0 < SIZE + 20 and z0 + d > -20 and z0 < SIZE + 20:
            bad.append(p["name"] + " is inside the town's edge ring")
    for e in plan["road_ends"]:
        if max(-e["x"], e["x"] - SIZE, -e["z"], e["z"] - SIZE) > ROAD_REACH:
            bad.append(e["gate"] + " road runs past ROAD_REACH")
    for b in bad:
        print("check_outskirts:", b)
    print(f"check_outskirts: places={len(plan['places'])} roads={len(plan['roads'])} problems={len(bad)}")
    return not bad


OUTSKIRT_SPOTS = {
    # template min corner relative to the town (Draft): beside each road, a little way out from the gate
    "farmstead": {"x": 108, "z": 330, "label": "Farmstead", "label_at": [26, 16, 7], "size": [36, 28]},
    "lumber_camp": {"x": -104, "z": 142, "label": "Lumber Camp", "label_at": [6, 10, 6], "size": [26, 20]},
    "quarry_yard": {"x": 372, "z": 176, "label": "Quarry Yard", "label_at": [20, 10, 6], "size": [26, 20]},
}
for _n, _p in OUTSKIRT_SPOTS.items():
    OUTSKIRTS.append(dict(_p, name=_n, template="town/outskirts_" + _n, ground_y=GROUND))


# ---------------------------------------------------------------- dark theme

# Swaps the bright stone/plaster/blue-and-gold look for a darker one without
# touching the layout: deepslate and blackstone, dark oak, muted plaster,
# crimson and black banners, some cold soul-fire light.
DARK = {
    "stone_bricks": "deepslate_bricks", "mossy_stone_bricks": "cracked_deepslate_bricks",
    "cracked_stone_bricks": "cracked_deepslate_bricks", "chiseled_stone_bricks": "chiseled_deepslate",
    "stone_brick_stairs": "deepslate_brick_stairs", "stone_brick_slab": "deepslate_brick_slab",
    "stone_brick_wall": "deepslate_brick_wall",
    "cobblestone": "cobbled_deepslate", "mossy_cobblestone": "cobbled_deepslate",
    "andesite": "tuff", "polished_andesite": "polished_deepslate", "stone": "deepslate",
    "calcite": "light_gray_terracotta", "white_terracotta": "gray_terracotta", "mushroom_stem": "packed_mud",
    "spruce_planks": "dark_oak_planks", "spruce_stairs": "dark_oak_stairs", "spruce_slab": "dark_oak_slab",
    "spruce_fence": "dark_oak_fence", "spruce_pressure_plate": "dark_oak_pressure_plate",
    "oak_fence": "dark_oak_fence", "oak_fence_gate": "dark_oak_fence_gate",
    "glass_pane": "gray_stained_glass_pane",
    "blue_wall_banner": "red_wall_banner", "yellow_wall_banner": "black_wall_banner",
    "blue_carpet": "red_carpet", "blue_wool": "red_wool", "yellow_wool": "black_wool",
    "white_wool": "gray_wool", "lime_wool": "brown_wool", "green_wool": "black_wool", "orange_wool": "brown_wool",
    "light_blue_wool": "gray_wool", "purple_wool": "black_wool",
    "gold_block": "blackstone", "quartz_stairs": "polished_blackstone_stairs",
    "birch_log": "dark_oak_log", "birch_leaves": "dark_oak_leaves", "oak_log": "dark_oak_log",
    "oak_leaves": "dark_oak_leaves", "cornflower": "wither_rose", "poppy": "red_tulip",
    "dandelion": "fern", "oxeye_daisy": "short_grass", "allium": "short_grass",
}
# Storybook look from the 2026-12-16 concept map: light stone, timber framing, brown and slate roofs,
# red and orange banners and awnings.
STORY = {
    "blue_wall_banner": "red_wall_banner", "yellow_wall_banner": "orange_wall_banner",
    "blue_carpet": "red_carpet", "blue_wool": "red_wool", "yellow_wool": "orange_wool",
    "light_blue_wool": "white_wool", "purple_wool": "brown_wool",
    "lime_wool": "white_wool", "green_wool": "brown_wool",
    # mushroom stem faces change when neighbours update; terracotta stays as placed
    "mushroom_stem": "white_terracotta",
}


def storybook_theme():
    for i, st in enumerate(PALETTE):
        name, br, props = st.partition("[")
        base = name.replace("minecraft:", "")
        PALETTE[i] = "minecraft:" + STORY.get(base, base) + br + props
    _IDS.clear()
    for i, st in enumerate(PALETTE):
        _IDS.setdefault(st, i)


SOUL = {"lantern": "soul_lantern", "torch": "soul_torch", "wall_torch": "soul_wall_torch", "campfire": "soul_campfire"}


def dark_theme():
    for i, st in enumerate(PALETTE):
        name, br, props = st.partition("[")
        base = name.replace("minecraft:", "")
        new = DARK.get(base, base)
        PALETTE[i] = "minecraft:" + new + br + props
    _IDS.clear()
    for i, st in enumerate(PALETTE):
        _IDS.setdefault(st, i)
    # about a third of the lights burn with cold soul fire
    soul_ids = {}
    for i, st in enumerate(list(PALETTE)):
        name, br, props = st.partition("[")
        base = name.replace("minecraft:", "")
        if base in SOUL:
            soul_ids[i] = bid("minecraft:" + SOUL[base] + br + props)
    for i, j in soul_ids.items():
        pos = np.argwhere(W == i)
        for x, y, z in pos:
            if (x * 31 + z * 17 + y) % 3 == 0:
                W[x, y, z] = j
    # darker ground: patches of podzol and coarse dirt on the grass
    grass = bid("minecraft:grass_block")
    for x, y, z in np.argwhere(W == grass):
        n = math.sin(x * 0.11) + math.cos(z * 0.13) + math.sin((x + z) * 0.05)
        if n > 1.2 and rng.random() < 0.7:
            W[x, y, z] = bid("minecraft:podzol")
        elif rng.random() < 0.06:
            W[x, y, z] = bid("minecraft:coarse_dirt")



# ---------------------------------------------------------------- mob spots

PASS = ("air", "light", "short_grass", "tall_grass", "fern", "poppy", "dandelion", "cornflower", "oxeye_daisy",
        "allium", "azure_bluet", "blue_orchid", "tulip", "torch", "wall_banner", "wheat", "carrots", "potatoes",
        "beetroots", "pressure_plate", "rail", "button", "lily_of_the_valley")
WIDE = ("iron_golem", "horse", "cow", "sheep", "pig")


def _passable(n):
    return n in ("air", "light") or any(k in n for k in PASS[2:])


def fix_mobs():
    """Every mob gets a spot with room for its body (golems are 3x3 and 3 tall), or is moved/dropped."""
    def room(kind, x, y, z):
        r = 1 if kind in WIDE else 0
        h = 3 if kind == "iron_golem" else 2
        for dx in range(-r, r + 1):
            for dz in range(-r, r + 1):
                if not inb(x + dx, y - 1, z + dz):
                    return False
                for yy in range(y, y + h):
                    if not _passable(_base(get(x + dx, yy, z + dz))):
                        return False
        below = _base(get(x, y - 1, z))
        return not _passable(below) and "fence" not in below and "_wall" not in below and below != "water"
    keep, moved, dropped = [], 0, 0
    for m in MOBS:
        kind = m["type"].split(":")[1]
        x, y, z = m["pos"]
        if room(kind, x, y, z):
            keep.append(m)
            continue
        spot = None
        box = m.get("pen") or m.get("home")
        def inside(px, pz):
            return box is None or (box[0] < px < box[2] and box[1] < pz < box[3])
        for r in range(1, 7):
            for dx in range(-r, r + 1):
                for dz in range(-r, r + 1):
                    for dy in (0, 1, -1, 2, -2):
                        if spot is None and max(abs(dx), abs(dz)) == r and inside(x + dx, z + dz) \
                                and room(kind, x + dx, y + dy, z + dz):
                            spot = [x + dx, y + dy, z + dz]
        if spot:
            m["pos"] = spot
            keep.append(m)
            moved += 1
        else:
            dropped += 1
    MOBS[:] = keep
    print(f"fix_mobs: moved={moved} dropped={dropped} kept={len(keep)}")

# ---------------------------------------------------------------- support check

SOIL = ("grass_block", "dirt", "podzol", "coarse_dirt", "rooted_dirt", "moss_block", "mycelium", "farmland", "mud")
PLANTS = ("short_grass", "tall_grass", "fern", "poppy", "dandelion", "cornflower", "oxeye_daisy", "allium",
          "blue_orchid", "azure_bluet", "lily_of_the_valley", "red_tulip", "white_tulip", "orange_tulip",
          "pink_tulip", "sweet_berry_bush", "brown_mushroom", "red_mushroom", "dead_bush", "_sapling", "wither_rose")
CROPS = ("wheat", "carrots", "potatoes", "beetroots")
# blocks that don't count as "solid" on top of farmland and dirt paths
LIGHT_ON_TOP = ("air", "light", "torch", "lantern", "carpet", "banner", "pressure_plate", "rail", "button",
                "snow", "sign") + PLANTS + CROPS


def _props(state):
    if "[" not in state:
        return {}
    return dict(kv.split("=") for kv in state.split("[", 1)[1].rstrip("]").split(","))


def _sturdy(name):
    return name != "air" and _is_full(name)


def fix_support():
    """Remove or repair blocks the game would pop off (plants on stone, banners on air, crops off farmland...)."""
    names = [_base(s) for s in PALETTE]
    counts = {}

    def note(k):
        counts[k] = counts.get(k, 0) + 1

    def nm(x, y, z):
        return _base(get(x, y, z)) if inb(x, y, z) else "air"

    def is_plant(n):
        return any(n == k or (k.startswith("_") and n.endswith(k)) for k in PLANTS)

    kinds = {}
    for i, n in enumerate(names):
        if n in CROPS:
            kinds[i] = "crop"
        elif is_plant(n):
            kinds[i] = "plant"
        elif n in ("dirt_path", "farmland"):
            kinds[i] = "path"
        elif n.endswith("wall_banner") or n == "ladder" or n.endswith("wall_torch"):
            kinds[i] = "wall"
        elif n in ("lantern", "soul_lantern"):
            kinds[i] = "lantern"
    for x, y, z in np.argwhere(np.isin(W, list(kinds))):
        state = PALETTE[W[x, y, z]]
        n = _base(state)
        k = kinds[int(W[x, y, z])]
        if k == "crop":
            if nm(x, y - 1, z) != "farmland":
                put(x, y, z, "air"); note("crop off farmland")
        elif k == "plant":
            if nm(x, y - 1, z) not in SOIL or nm(x, y - 1, z) == "farmland" and n != "sweet_berry_bush":
                put(x, y, z, "air"); note("plant off soil")
        elif k == "path":
            above = nm(x, y + 1, z)
            if not any(above == a or a in above for a in LIGHT_ON_TOP):
                put(x, y, z, "coarse_dirt" if n == "dirt_path" else "dirt"); note(n + " covered")
        elif k == "wall":
            dx, dz = DXZ[_props(state)["facing"]]
            sx, sz = x - dx, z - dz
            sup = nm(sx, y, sz)
            if n != "ladder":
                # banners and torches only need a "solid" block: anything with a real collision box
                ok = sup not in ("air", "water", "light") and not is_plant(sup) and sup not in CROPS and not any(
                    k in sup for k in ("carpet", "torch", "lantern", "banner", "ladder", "button", "plate"))
                if sup.endswith("_slab"):
                    ok = False
                if not ok:
                    print("  unsupported", n, "on", sup, "at", x, y, z)
            else:
                ok = _sturdy(sup)
            if not ok:
                if n == "ladder" and inb(sx, y, sz) and nm(sx, y, sz) == "air":
                    put(sx, y, sz, "deepslate_bricks"); note("ladder support added")
                else:
                    put(x, y, z, "air"); note(n + " unsupported")
        elif k == "lantern":
            hanging = _props(state).get("hanging") == "true"
            other = nm(x, y + 1, z) if hanging else nm(x, y - 1, z)
            if other == "air" or other in PLANTS or other in CROPS:
                put(x, y, z, "air"); note("lantern unsupported")
    # water must not run: every side and below needs water or something solid
    # sand and gravel fall when the block under them is gone
    for x, y, z in np.argwhere(np.isin(W, [i for i, n in enumerate(names) if n in ("sand", "gravel", "red_sand")])):
        if y > 0 and not _sturdy(nm(x, y - 1, z)) and nm(x, y - 1, z) != "water":
            put(x, y, z, "sandstone" if "sand" in names[int(W[x, y, z])] else "andesite"); note("falling block")
    # water at the very edge of the town would run out into the world around it
    for x, y, z in np.argwhere(W == bid("minecraft:water")):
        if x in (0, SIZE - 1) or z in (0, SIZE - 1):
            put(x, y, z, "stone_bricks"); note("edge water sealed")
    leaks = 0
    for x, y, z in np.argwhere(W == bid("minecraft:water")):
        for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 0, 1), (0, 0, -1), (0, -1, 0)):
            if not inb(x + dx, y + dy, z + dz):
                continue
            o = nm(x + dx, y + dy, z + dz)
            if o == "air" or is_plant(o) or o in CROPS:
                leaks += 1
                put(x + dx, y + dy, z + dz, "water" if dy == 0 and o != "air" and False else
                    ("mud" if dy < 0 else "mossy_cobblestone"))
    if leaks:
        counts["water leak plugged"] = leaks
    print("fix_support:", counts)


# ---------------------------------------------------------------- connections

NOT_FULL = ("air", "water", "lava", "stairs", "slab", "fence", "pane", "bars", "_wall", "door", "banner", "torch",
            "lantern", "ladder", "carpet", "short_grass", "tall_grass", "fern", "poppy", "dandelion", "cornflower", "daisy", "allium",
            "orchid", "leaves", "campfire", "chest", "cauldron", "anvil", "grindstone", "lectern", "brewing",
            "wheat", "potatoes", "carrots", "beetroots", "berry", "farmland", "dirt_path", "plate", "rod",
            "cake", "candle", "pot", "lily", "composter", "bell")


def _base(state):
    return state.split("[")[0].replace("minecraft:", "")


def _is_full(name):
    return not any(k in name for k in NOT_FULL)


def _family(name):
    if name.endswith("fence_gate"):
        return "gate"
    if name.endswith("_fence"):
        return "fence"
    if name.endswith("glass_pane") or name == "iron_bars":
        return "pane"
    if name.endswith("_wall") and "banner" not in name and "torch" not in name:
        return "wall"
    return None


class _Lookup:
    """Per-palette-id cache that keeps up as the palette grows."""

    def __init__(self, fn):
        self.fn, self.cache = fn, {}

    def __getitem__(self, i):
        if i not in self.cache:
            self.cache[i] = self.fn(PALETTE[i])
        return self.cache[i]


def connect_shapes():
    """Fill in the side connections of fences, panes, bars and walls.

    Structure templates keep block states as saved, so without this they'd
    show as lonely posts in game.
    """
    fam0 = [_family(_base(s)) or "" for s in PALETTE]
    cand = np.argwhere(np.isin(W, [i for i, f in enumerate(fam0) if f]))
    fam = _Lookup(lambda st: _family(_base(st)) or "")
    full = _Lookup(lambda st: _is_full(_base(st)))
    dirs = (("north", 0, -1), ("east", 1, 0), ("south", 0, 1), ("west", -1, 0))
    for x, y, z in cand:
        state = PALETTE[W[x, y, z]]
        name = _base(state)
        f = _family(name)
        if f == "gate":
            continue
        props = {}
        for d, dx, dz in dirs:
            nx, nz = x + dx, z + dz
            if not (0 <= nx < SIZE and 0 <= nz < SIZE):
                ok = False
            else:
                n = int(W[nx, y, nz])
                nf = fam[n]
                if f == "fence":
                    ok = nf in ("fence", "gate") or full[n]
                elif f == "pane":
                    ok = nf in ("pane", "wall") or full[n]
                else:
                    ok = nf in ("wall", "pane", "gate") or full[n]
            props[d] = ok
        if f == "wall":
            straight = (props["north"] and props["south"] and not props["east"] and not props["west"]) or \
                       (props["east"] and props["west"] and not props["north"] and not props["south"])
            above = y + 1 < HEIGHT and W[x, y + 1, z] != 0
            parts = [f"{d}={'low' if props[d] else 'none'}" for d, _, _ in dirs]
            parts.append(f"up={'false' if straight and not above else 'true'}")
        else:
            parts = [f"{d}={'true' if props[d] else 'false'}" for d, _, _ in dirs]
        W[x, y, z] = bid(f"minecraft:{name}[{','.join(parts)}]")


# ---------------------------------------------------------------- output

def write_nbt(path, x0, z0, w, d):
    """Write a gzipped structure template (no air, the mod clears the area first)."""
    import gzip
    import struct

    sub = W[x0:x0 + w, :, z0:z0 + d]
    ys = np.nonzero(sub.any(axis=(0, 2)))[0]
    h = int(ys.max()) + 1 if len(ys) else 1
    pos = np.argwhere(sub[:, :h, :] != 0)
    states = sub[pos[:, 0], pos[:, 1], pos[:, 2]]
    used = sorted(set(int(s) for s in states))
    local = {g: i for i, g in enumerate(used)}

    out = bytearray()

    def tag_head(t, name):
        out.append(t)
        nb = name.encode()
        out.extend(struct.pack(">H", len(nb)))
        out.extend(nb)

    def s_str(v):
        b = v.encode()
        out.extend(struct.pack(">H", len(b)))
        out.extend(b)

    tag_head(10, "")
    tag_head(3, "DataVersion"); out.extend(struct.pack(">i", 3955))
    tag_head(9, "size"); out.append(3); out.extend(struct.pack(">i", 3))
    out.extend(struct.pack(">iii", w, h, d))
    tag_head(9, "entities"); out.append(10); out.extend(struct.pack(">i", 0))
    tag_head(9, "palette"); out.append(10); out.extend(struct.pack(">i", len(used)))
    for g in used:
        st = PALETTE[g]
        name, _, props = st.partition("[")
        tag_head(8, "Name"); s_str(name)
        if props:
            tag_head(10, "Properties")
            for kv in props.rstrip("]").split(","):
                k, v = kv.split("=")
                tag_head(8, k); s_str(v)
            out.append(0)
        out.append(0)
    tag_head(9, "blocks"); out.append(10); out.extend(struct.pack(">i", len(pos)))
    for (x, y, z), s in zip(pos, states):
        tag_head(9, "pos"); out.append(3); out.extend(struct.pack(">i", 3))
        out.extend(struct.pack(">iii", int(x), int(y), int(z)))
        tag_head(3, "state"); out.extend(struct.pack(">i", local[int(s)]))
        out.append(0)
    out.append(0)
    with gzip.open(path, "wb") as f:
        f.write(bytes(out))
    return h, len(pos)


TILE = 50


VIEWS = {}      # name -> [x, y, z, look x, look y, look z]: camera spots the agent play test screenshots
LABEL_AT = {}   # spot -> {"pos", "ground", optional "sign"}: buildings whose name doesn't go over a door

LABEL_NAMES = {
    "king": "Castle", "gate_guard": "Main Gate", "market_trader": "Market",
    "tavern_keeper": "Tavern", "blacksmith": "Blacksmith", "alchemist": "Alchemist",
    "dungeon_scout": "Scout Lodge", "class_master": "Class Hall", "clan_registrar": "Clan Hall",
}


def _sky(x, y, z):
    return all(get(x, yy, z) == "minecraft:air" or "light" in get(x, yy, z) for yy in range(y, HEIGHT))


def _door_near(x, y, z, r=24):
    """Nearest door (lower half) to an NPC spot, as (x, y, z, facing)."""
    best = None
    for xx in range(max(0, x - r), min(SIZE, x + r + 1)):
        for zz in range(max(0, z - r), min(SIZE, z + r + 1)):
            for yy in range(max(0, y - 2), min(HEIGHT, y + 3)):
                b = get(xx, yy, zz)
                if b.endswith("_door") or ("_door[" in b and "half=lower" in b):
                    d = (xx - x) ** 2 + (zz - z) ** 2 + 4 * (yy - y) ** 2
                    if best is None or d < best[0]:
                        best = (d, xx, yy, zz, b.split("facing=")[1].split(",")[0])
    return best[1:] if best else None


def labels():
    """Building names: a floating name just above each building's front door, on the street side, and a
    hanging sign beside the door. Buildings without a door (market, main gate) get the name over the NPC."""
    out = []
    for spot, label in LABEL_NAMES.items():
        if spot not in NPCS:
            continue
        x, y, z = NPCS[spot]
        entry = {"name": label, "ground": [x, y, z]}
        if spot in LABEL_AT:
            entry.update(LABEL_AT[spot])
            out.append(entry)
            continue
        door = None if spot in ("market_trader", "gate_guard") else _door_near(x, y, z)
        if door:
            dx_, dy_, dz_, facing = door
            ax, az = DXZ[facing]
            # the NPC is inside, so the street is the side of the door away from it
            sides = [(dx_ + ax * sgn, dz_ + az * sgn) for sgn in (1, -1)]
            ox, oz = max(sides, key=lambda p: (p[0] - x) ** 2 + (p[1] - z) ** 2)
            ux, uz = ox - dx_, oz - dz_
            free = lambda px, py, pz: get(px, py, pz) == "minecraft:air" and get(px, py + 1, pz) == "minecraft:air"
            lx, ly, lz = ox, dy_ + 4, oz
            # an upper storey or porch sticking out over the door: float a little further out, else higher
            for k in range(0, 3):
                if free(ox + ux * k, dy_ + 4, oz + uz * k):
                    lx, lz = ox + ux * k, oz + uz * k
                    break
            else:
                while ly < dy_ + 12 and not free(lx, ly, lz):
                    ly += 1
            entry["pos"] = [lx, ly, lz]
            entry["ground"] = [ox, dy_, oz]
            # hanging sign beside the door: on the street side, hung from the wall next to the doorway
            sx, sz = az, ax  # along the wall
            for side in (1, -1):
                px, pz = ox + sx * side, oz + sz * side
                wall = get(dx_ + sx * side, dy_ + 2, dz_ + sz * side)
                if get(px, dy_ + 2, pz) == "minecraft:air" and wall != "minecraft:air" and "pane" not in wall:
                    away = {(1, 0): "east", (-1, 0): "west", (0, 1): "south", (0, -1): "north"}[(sx * side, sz * side)]
                    entry["sign"] = {"pos": [px, dy_ + 2, pz], "facing": away}
                    break
        else:
            entry["pos"] = [x, y + 4, z]
        out.append(entry)
    return out + EXTRA_LABELS


def export(out_dir):
    import os
    os.makedirs(out_dir, exist_ok=True)
    tiles = []
    for tx in range(0, SIZE, TILE):
        for tz in range(0, SIZE, TILE):
            name = f"tile_{tx // TILE}_{tz // TILE}"
            h, n = write_nbt(os.path.join(out_dir, name + ".nbt"), tx, tz, TILE, TILE)
            tiles.append({"name": name, "x": tx, "z": tz, "height": h, "blocks": n})
    meta = {
        "size": [SIZE, HEIGHT, SIZE],
        "ground_y": GROUND,
        "tiles": tiles,
        "npcs": NPCS,
        "mobs": MOBS,
        "places": PLACES,
        "labels": labels(),
        "signs": SIGNS,
        "posters": POSTERS,
        "regions": REGIONS,
        "views": VIEWS,
        "life": NPC_SPOTS_LIFE,
        "outskirts": outskirts_plan(),
        "spawn": [GATE_X, GROUND + 1, SIZE - 20],
    }
    with open(os.path.join(out_dir, "town.json"), "w") as f:
        json.dump(meta, f, indent=1)
    return meta


# ---------------------------------------------------------------- floating check

# Blocks that must stand on something directly below them (a post standing on air looks like it floats).
_STAND = ("lantern", "soul_lantern", "torch", "soul_torch", "flower_pot", "candle", "campfire", "bell",
          "lectern", "anvil", "brewing_stand", "cauldron", "composter", "grindstone")


def _stand_kind(n, state):
    if n.endswith("_wall_sign") or n.endswith("_hanging_sign") or n.endswith("wall_banner") or n.endswith("wall_torch"):
        return None
    if n in ("lantern", "soul_lantern"):
        return "stand" if _props(state).get("hanging") != "true" else "hang"
    if n == "chain":
        return "chain"
    if n.endswith("_fence") or (n.endswith("_wall") and "wall_" not in n):
        return "post"
    if n.endswith("_carpet") or n.endswith("_pressure_plate") or n.endswith("_sign") or n.endswith("_banner"):
        return "stand"
    if n in _STAND or n.startswith("potted_") or n.endswith("_candle"):
        return "stand"
    return None


def fix_floating():
    """Play test 2026-12-16: decor hovering over the ground. Lamps, posts, carpets and signs that stand on
    air are fixed: posts and fence lamps grow down to the ground, small things are removed."""
    names = [_base(s) for s in PALETTE]
    kinds = {i: _stand_kind(n, PALETTE[i]) for i, n in enumerate(names)}
    kinds = {i: k for i, k in kinds.items() if k}
    counts = {}
    air = bid("minecraft:air")

    def empty(x, y, z):
        if not inb(x, y, z):
            return False
        n = names[W[x, y, z]] if W[x, y, z] < len(names) else _base(get(x, y, z))
        return n in ("air", "light", "water") or any(n == p or (p.startswith("_") and n.endswith(p)) for p in PLANTS)

    def solid_side(x, y, z):
        for dx, dz in DXZ.values():
            if inb(x + dx, y, z + dz):
                n = _base(get(x + dx, y, z + dz))
                if _is_full(n) or n.endswith("_fence") or n.endswith("_wall") or n.endswith("_stairs") or n.endswith("_slab"):
                    return True
        return False

    for x, y, z in np.argwhere(np.isin(W, list(kinds))):
        if not inb(x, y - 1, z):
            continue
        i = int(W[x, y, z])
        k = kinds[i]
        n = names[i]
        if k == "hang":
            if _base(get(x, y + 1, z)) in ("air", "light"):
                put(x, y, z, "lantern[hanging=false]" if not empty(x, y - 1, z) else "air")
                counts["hanging lantern with nothing above"] = counts.get("hanging lantern with nothing above", 0) + 1
            continue
        if k == "chain":
            continue
        if not empty(x, y - 1, z):
            continue
        if k == "post" and solid_side(x, y, z):
            continue  # railing on a bridge or wall
        if k == "post" or (k == "stand" and n in ("lantern", "soul_lantern") and _base(get(x, y - 1, z)) == "air"
                                and y - 1 > GROUND and _base(get(x, y - 2, z)).endswith("_fence")):
            # grow the post down to the ground
            post = PALETTE[i] if k == "post" else "minecraft:spruce_fence"
            yy = y - 1
            while yy > 0 and empty(x, yy, z):
                W[x, yy, z] = bid(post)
                yy -= 1
            counts["post grown to ground"] = counts.get("post grown to ground", 0) + 1
        else:
            W[x, y, z] = air
            counts[n + " on air removed"] = counts.get(n + " on air removed", 0) + 1
    # stray leaf tips left hanging when trees overlap other things
    for x, y, z in np.argwhere(_floating_mask()):
        if names[W[x, y, z]].endswith("_leaves") or names[W[x, y, z]] == "vine":
            W[x, y, z] = air
            counts["loose leaves removed"] = counts.get("loose leaves removed", 0) + 1
    print("fix_floating:", counts)


def _floating_mask():
    """Blocks not connected to the bottom of the town through other blocks. Edge and corner contact
    counts (steep stair roofs step in diagonally and look solid in game)."""
    names = [_base(s) for s in PALETTE]
    open_ids = [i for i, n in enumerate(names) if n in ("air", "light", "cave_air")]
    solid = ~np.isin(W, open_ids)
    X, H, Z = W.shape
    seen = np.zeros_like(solid)
    seen[:, :GROUND - 1, :] = solid[:, :GROUND - 1, :]
    stack = [tuple(p) for p in np.argwhere(seen)]
    nb = [(a, b, c) for a in (-1, 0, 1) for b in (-1, 0, 1) for c in (-1, 0, 1) if (a, b, c) != (0, 0, 0)]
    while stack:
        x, y, z = stack.pop()
        for dx, dy, dz in nb:
            a, b, c = x + dx, y + dy, z + dz
            if 0 <= a < X and 0 <= b < H and 0 <= c < Z and solid[a, b, c] and not seen[a, b, c]:
                seen[a, b, c] = True
                stack.append((a, b, c))
    return solid & ~seen


def check_floating():
    """Fails the generator if any block is not connected to the ground (a floating island) or any standing
    decor has nothing under it. The same rule runs in game on the placed town (TownCheck)."""
    names = [_base(s) for s in PALETTE]
    loose = np.argwhere(_floating_mask())
    problems = [f"floating {names[W[x, y, z]]} at {x} {y} {z}" for x, y, z in loose[:20]]
    kinds = {i: _stand_kind(n, PALETTE[i]) for i, n in enumerate(names)}
    for x, y, z in np.argwhere(np.isin(W, [i for i, k in kinds.items() if k in ("stand",)])):
        below = names[W[x, y - 1, z]]
        if below in ("air", "light", "water") or (names[W[x, y, z]] in ("lantern", "soul_lantern", "torch", "soul_torch")
                                                   and below in NO_TOP_CENTER):
            problems.append(f"{names[W[x, y, z]]} standing on {below} at {x} {y} {z}")
    print(f"check_floating: {len(loose)} floating blocks, {len(problems) - min(len(loose), 20)} unsupported decor")
    for p in problems[:40]:
        print("  ", p)
    return len(loose) == 0 and len(problems) == 0


def light_levels():
    """Block light (0..15) in every cell, spread the way the game does it: one less per step, stopped by
    full blocks."""
    names = [_base(st) for st in PALETTE]
    emit = np.zeros(len(PALETTE), dtype=np.int16)
    for i, st in enumerate(PALETTE):
        n = names[i]
        if n in ("lantern", "campfire", "glowstone", "sea_lantern", "jack_o_lantern", "lava", "lava_cauldron",
                 "shroomlight", "beacon", "end_rod"):
            emit[i] = 15 if n != "end_rod" else 14
        elif n in ("torch", "wall_torch"):
            emit[i] = 14
        elif n in ("soul_lantern", "soul_torch", "soul_wall_torch", "soul_campfire"):
            emit[i] = 10
        elif n == "light":
            emit[i] = int(_props(st).get("level", "15"))
        elif n in ("blast_furnace", "furnace", "smoker") and _props(st).get("lit") == "true":
            emit[i] = 13
    opaque = np.array([_is_full(n) and n not in ("glass", "light") and "leaves" not in n
                       and not any(n == k or (k.startswith("_") and n.endswith(k)) for k in PLANTS + CROPS) for n in names])
    src = emit[W]
    clear = ~opaque[W]
    L = src.copy()
    for _ in range(15):
        n = L.copy()
        n[1:] = np.maximum(n[1:], L[:-1] - 1)
        n[:-1] = np.maximum(n[:-1], L[1:] - 1)
        n[:, 1:] = np.maximum(n[:, 1:], L[:, :-1] - 1)
        n[:, :-1] = np.maximum(n[:, :-1], L[:, 1:] - 1)
        n[:, :, 1:] = np.maximum(n[:, :, 1:], L[:, :, :-1] - 1)
        n[:, :, :-1] = np.maximum(n[:, :, :-1], L[:, :, 1:] - 1)
        L = np.where(clear, np.maximum(n, 0), src)
    return L


def _ground_light():
    L = light_levels()
    xs, zs = np.meshgrid(np.arange(SIZE), np.arange(SIZE), indexing="ij")
    y = np.clip(HMAP + 1, 0, HEIGHT - 1)
    names = [_base(st) for st in PALETTE]
    airish = np.array([n in ("air", "light") or "grass" in n and n != "grass_block" or n in PLANTS for n in names])
    inside = np.zeros((SIZE, SIZE), dtype=bool)
    inside[6:SIZE - 6, 6:SIZE - 6] = True
    ground = inside & airish[W[xs, y, zs]] & ~RIVER_MASK
    return L[xs, y, zs], ground


def fill_dark():
    """Invisible light where the grid left a dark patch (under a roof, a pergola, beside a wall)."""
    light = bid("minecraft:light[level=13,waterlogged=false]")
    added = 0
    for _ in range(4):
        lvl, ground = _ground_light()
        dark = np.argwhere(ground & (lvl == 0))
        if len(dark) == 0:
            break
        for x, z in dark:
            if lvl[x, z] != 0:
                continue
            y = int(HMAP[x, z]) + 1
            while y < int(HMAP[x, z]) + 4 and W[x, y, z] != 0:
                y += 1
            if W[x, y, z] == 0:
                W[x, y, z] = light
                added += 1
                lvl[max(0, x - 6):x + 7, max(0, z - 6):z + 7] = 1  # lit by this one now
    print("fill_dark: added", added)


def check_light():
    """Night check (play test 2026-12-16: "pitch black, no street lights"). On the ground inside the town
    walls no spot may be fully dark (monsters spawn at block light 0), and the streets must be well lit."""
    lvl, ground = _ground_light()
    dark = ground & (lvl == 0)
    roads = ROAD_MASK & ground
    lit = (lvl[roads] >= 8).mean() if roads.any() else 1.0
    print(f"check_light: ground cells={int(ground.sum())} dark={int(dark.sum())} streets lit 8+={lit:.0%} "
          f"street median={int(np.median(lvl[roads])) if roads.any() else 0}")
    for x, z in np.argwhere(dark)[:10]:
        print("   dark ground at", x, int(HMAP[x, z]) + 1, z)
    return int(dark.sum()) == 0 and lit >= 0.85


def _top(name):
    """Height of a block's collision top above its base, for the pen escape check (0 = walk through)."""
    if _passable(name) or name in ("water", "carpet") or name.endswith("_carpet") or name == "snow":
        return 0.0
    if name.endswith("_fence") or name.endswith("fence_gate") or name.endswith("_wall"):
        return 1.5
    if name.endswith("_slab") or name in ("lantern", "soul_lantern"):
        return 0.5
    return 1.0


def check_pens():
    """Fail if any pen animal can walk, step or jump (1.25 blocks, as vanilla mobs do) out of its pen, or doesn't
    stand inside it. Walks the finished block grid from each animal's spot."""
    bad = 0
    pens = {}
    for m in MOBS:
        if "pen" in m:
            pens.setdefault(tuple(m["pen"]), []).append(m)
    for box, mobs in pens.items():
        x0, z0, x1, z1 = box
        for m in mobs:
            x, y, z = m["pos"]
            if not (x0 < x < x1 and z0 < z < z1):
                print("check_pens: animal spot outside its pen", m["type"], m["pos"], box)
                bad += 1
        x, y, z = mobs[0]["pos"]
        # simple 3D search over (x, z, feet height)
        seen, todo, out = set(), [(x, z, float(y))], None
        while todo and out is None:
            cx, cz, h = todo.pop()
            if (cx, cz, h) in seen:
                continue
            seen.add((cx, cz, h))
            if not (x0 <= cx <= x1 and z0 <= cz <= z1):
                out = (cx, cz, h)
                break
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, nz = cx + dx, cz + dz
                if not (0 <= nx < SIZE and 0 <= nz < SIZE):
                    continue
                # standing height in the next column: the top of the highest block below head height, if a
                # jump reaches it; anything taller (fence, wall) blocks the way
                reach = h + 1.25
                land = None
                for yb in range(int(reach), int(h) - 6, -1):
                    t = _top(_base(get(nx, yb, nz)))
                    if t == 0.0:
                        continue
                    if yb + t <= reach:
                        land = yb + t
                    break
                if land is None:
                    continue
                head = int(-(-land // 1))
                if _top(_base(get(nx, head, nz))) == 0.0:
                    todo.append((nx, nz, land))
        if out is not None:
            print("check_pens: animals can get out of the pen", box, "at", out)
            bad += 1
    print(f"check_pens: pens={len(pens)} animals={sum(len(v) for v in pens.values())} problems={bad}")
    return bad == 0 and len(pens) > 0


DOORWAY_OK = ("air", "light", "carpet", "pressure_plate", "short_grass", "rail", "snow", "_door")


def check_doorways():
    """Fail if anything stands in a doorway or right in front of / behind a door at body height (play test
    2026-12-17: a lantern hung in front of a castle door leaf)."""
    bad = []
    ids = [i for i, st in enumerate(PALETTE) if "_door[" in st and "half=lower" in st]
    for x, y, z in np.argwhere(np.isin(W, ids)):
        x, y, z = int(x), int(y), int(z)
        fx, fz = DXZ[PALETTE[W[x, y, z]].split("facing=")[1].split(",")[0]]
        for sgn in (1, -1):
            for yy in (y, y + 1):
                n = _base(get(x + fx * sgn, yy, z + fz * sgn))
                if not any(k in n for k in DOORWAY_OK):
                    bad.append((x + fx * sgn, yy, z + fz * sgn, n))
    for b in bad[:10]:
        print("check_doorways: in the way of a door:", b)
    print(f"check_doorways: doors={len(np.argwhere(np.isin(W, ids)))} blocked={len(bad)}")
    return not bad


def _window_problems():
    """Every glass pane that breaks the window rule (person, 2026-12-18: "Stop doing this with windows"):
    a window sits flush in a straight wall (wall or window on both sides along the wall, open on at least one
    face), never beside a door (within 1 block, door height), never at a corner or where another wall meets it
    (the wall block next to it doesn't turn), and never juts out of the wall line. Returns (x, y, z, why)."""
    panes = [i for i, st in enumerate(PALETTE) if _base(st).endswith("glass_pane")]
    doors = [i for i, st in enumerate(PALETTE) if "_door" in _base(st)]
    solid = np.zeros(len(PALETTE) + 1, bool)
    for i, st in enumerate(PALETTE):
        n = _base(st)
        solid[i] = n not in ("air", "light") and _is_full(n) and "leaves" not in n
    is_pane = np.isin(W, panes)
    is_door = np.isin(W, doors)

    def wallish(x, y, z):
        if not (0 <= x < W.shape[0] and 0 <= z < W.shape[2]):
            return False
        return bool(solid[W[x, y, z]] or is_pane[x, y, z])

    def full(x, y, z):
        return 0 <= x < W.shape[0] and 0 <= z < W.shape[2] and bool(solid[W[x, y, z]])

    out = []
    for x, y, z in np.argwhere(is_pane):
        x, y, z = int(x), int(y), int(z)
        axis = None
        for (ax, az, px, pz) in ((1, 0, 0, 1), (0, 1, 1, 0)):
            if wallish(x + ax, y, z + az) and wallish(x - ax, y, z - az) and not (
                    full(x + px, y, z + pz) and full(x - px, y, z - pz)):
                axis = (ax, az, px, pz)
                break
        if axis is None:
            out.append((x, y, z, "not flush in a straight wall"))
            continue
        ax, az, px, pz = axis
        near_door = False
        for dx in (-1, 0, 1):
            for dz in (-1, 0, 1):
                for dy in (-2, -1, 0, 1):
                    xx, yy, zz = x + dx, y + dy, z + dz
                    if 0 <= xx < W.shape[0] and 0 <= zz < W.shape[2] and 0 <= yy < W.shape[1] and is_door[xx, yy, zz]:
                        near_door = True
        if near_door:
            out.append((x, y, z, "beside a door"))
            continue
        for sgn in (1, -1):
            nx, nz = x + ax * sgn, z + az * sgn
            if is_pane[nx, y, nz] if (0 <= nx < W.shape[0] and 0 <= nz < W.shape[2]) else False:
                continue
            # the wall block beside the window turns or meets another wall: a corner
            if full(nx + px, y, nz + pz) or full(nx - px, y, nz - pz):
                out.append((x, y, z, "at a corner"))
                break
    return out


def fix_windows():
    """Fills any window that still breaks the rule (see _window_problems) with the wall around it, so a stray
    pane never ends up beside a door, in a corner or sticking out. Builders should place them right to begin
    with; this is the safety net, and it reports how many it had to fill."""
    fixed = 0
    for x, y, z, why in _window_problems():
        wall = None
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            n = get(x + dx, y, z + dz)
            b = _base(n)
            if b not in ("air", "light") and _is_full(b) and "door" not in b and "leaves" not in b \
                    and not b.endswith("glass_pane"):
                wall = n
                break
        put(x, y, z, wall or "air")
        fixed += 1
    print(f"fix_windows: filled {fixed}")


def check_windows():
    bad = _window_problems()
    kinds = {}
    for b in bad:
        kinds[b[3]] = kinds.get(b[3], 0) + 1
    for b in bad[:12]:
        print("check_windows:", b)
    n = int(np.isin(W, [i for i, st in enumerate(PALETTE) if _base(st).endswith("glass_pane")]).sum())
    print(f"check_windows: panes={n} bad={len(bad)} {kinds}")
    return not bad
# blocks the game counts as solid on top of a dirt path, which turns the path to dirt (boot check: "dirt_path
# can't survive" under the Training Yard banners)
# (also stairs, fences, slabs and most other blocks); only these keep the path
PATH_KEEPERS = ("fence_gate", "carpet", "short_grass", "tall_grass", "fern", "flower", "tulip", "poppy", "dandelion",
                "daisy", "allium", "orchid", "cornflower", "bluet", "lily_of_the_valley", "rail", "button", "tripwire")


def fix_paths():
    """A dirt path with a banner, sign or the like standing on it is laid as coarse dirt instead."""
    paths = [i for i, st in enumerate(PALETTE) if _base(st) == "dirt_path"]
    n = 0
    for x, y, z in np.argwhere(np.isin(W, paths)):
        above = _base(get(int(x), int(y) + 1, int(z)))
        if above not in ("air", "light") and not any(k in above for k in PATH_KEEPERS):
            put(int(x), int(y), int(z), "coarse_dirt")
            n += 1
    print(f"fix_paths: {n} paths under something solid laid as coarse dirt")


CLIMB = ("ladder", "stairs", "scaffolding", "vine")


def check_holes():
    """Fail on holes in an indoor floor/ceiling that nothing climbs through (play test 2026-12-17: an open
    hole in the castle hall ceiling with no stairs). A hole: air in a floor layer of planks/stone, with room
    below it and a roof above it, and no ladder or stairs in or next to it."""
    solid = np.zeros(W.shape, bool)
    climb = np.zeros(W.shape, bool)
    for i, st in enumerate(PALETTE):
        n = _base(st)
        if any(k in n for k in CLIMB):
            climb |= W == i
        elif n not in ("air", "light") and _is_full(n):
            solid |= W == i
    air = ~solid & ~climb
    roofed = np.zeros(W.shape, bool)
    for y in range(HEIGHT - 2, -1, -1):
        roofed[:, y, :] = roofed[:, y + 1, :] | solid[:, y + 1, :]
    holes = 0
    for y in range(GROUND + 2, HEIGHT - 2):
        cells = set()
        for x, z in np.argwhere(air[2:-2, y, 2:-2] & air[2:-2, y - 1, 2:-2] & roofed[2:-2, y, 2:-2]):
            x, z = int(x) + 2, int(z) + 2
            # a floor: mostly solid around it at this layer, an open room below it and above it
            if solid[x - 2:x + 3, y, z - 2:z + 3].sum() < 14:
                continue
            if not air[x - 1:x + 2, y - 1, z - 1:z + 2].all() or air[x - 1:x + 2, y + 1, z - 1:z + 2].sum() < 7:
                continue
            cells.add((x, z))
        # each opening (connected cells) must have a staircase or ladder reaching it: something climbable in
        # the floor layer or the few blocks under it, in or right beside the opening
        while cells:
            todo, comp = [cells.pop()], []
            while todo:
                c = todo.pop()
                comp.append(c)
                for dx in (-1, 0, 1):
                    for dz in (-1, 0, 1):
                        n = (c[0] + dx, c[1] + dz)
                        if n in cells:
                            cells.remove(n)
                            todo.append(n)
            if any(climb[x - 2:x + 3, y - 3:y + 1, z - 2:z + 3].any() for x, z in comp):
                continue
            holes += 1
            if holes <= 10:
                print("check_holes: opening in a floor with no way up at", comp[0][0], y, comp[0][1], f"({len(comp)} cells)")
    print(f"check_holes: holes={holes}")
    return holes == 0


if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else "src/main/resources/data/kingdom_core/structure/town"
    houses = build()
    ok = check_floating()
    ok = check_light() and ok
    ok = check_pens() and ok
    ok = check_doorways() and ok
    ok = check_holes() and ok
    ok = check_windows() and ok
    meta = export(out)
    np.save("/tmp/town_blocks.npy", W)
    with open("/tmp/town_palette.json", "w") as f:
        json.dump(PALETTE, f)
    ok = build_outskirts(out) and ok
    total = sum(t["blocks"] for t in meta["tiles"])
    print(f"houses={houses} blocks={total} palette={len(PALETTE)} npcs={list(NPCS)}")
    if not ok:
        sys.exit("town check failed: floating or unsupported blocks, or dark ground, or pens animals can leave (see above)")
