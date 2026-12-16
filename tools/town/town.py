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
HILL_R = (64, 40)
HILL_H = 14
PLATEAU = 0.66


def hill_height(x, z):
    d = math.hypot((x - HILL_C[0]) / HILL_R[0], (z - HILL_C[1]) / HILL_R[1])
    if d <= PLATEAU:
        return HILL_H
    if d >= 1:
        return 0
    # rocky ledges like the concept map: uneven edge, terraces with cliff faces between them
    wobble = 0.05 * math.sin(x * 0.21) + 0.04 * math.cos(z * 0.27) + 0.03 * math.sin((x + z) * 0.13)
    t = (1 - d) / (1 - PLATEAU) + wobble
    t = max(0.0, min(1.0, t))
    t = t * t * (3 - 2 * t)
    h = HILL_H * t
    step = 4
    return int(min(HILL_H, round(h / step) * step + (1 if h % step > 2.5 else 0)))


def build_terrain():
    for x in range(SIZE):
        for z in range(SIZE):
            HMAP[x, z] = GROUND + hill_height(x, z)
    fill(0, 0, 0, SIZE - 1, GROUND - 3, SIZE - 1, "stone")
    for x in range(SIZE):
        for z in range(SIZE):
            h = HMAP[x, z]
            W[x, GROUND - 2:h, z] = bid("dirt")
            # steep hill faces show stone, like the concept art
            steep = h > GROUND and max(abs(h - HMAP[max(x - 1, 0), z]), abs(h - HMAP[min(x + 1, SIZE - 1), z]),
                                       abs(h - HMAP[x, max(z - 1, 0)]), abs(h - HMAP[x, min(z + 1, SIZE - 1)])) >= 2
            if steep:
                for y in range(max(GROUND, h - 3), h + 1):
                    W[x, y, z] = bid(mix(("stone", 3), ("andesite", 2), ("cobblestone", 1), ("mossy_cobblestone", 1)))
            else:
                W[x, h, z] = bid("grass_block")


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


def road_line(points, width):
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
    road_line([(150, SQUARE_C[1]), (150, 124), (158, 110), (174, 100), (188, 92), (192, 86)], 7)
    # east-west street
    road_line([(18, 172), (60, 170), (SQUARE_C[0], SQUARE_C[1])], 6)
    road_line([(SQUARE_C[0], SQUARE_C[1]), (230, 160), (282, 158)], 6)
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


def round_tower(cx, cz, r, y0, h, roof=True):
    for dx in range(-r, r + 1):
        for dz in range(-r, r + 1):
            d = dx * dx + dz * dz
            if d <= r * r + r:
                edge = d > (r - 1) * (r - 1) + (r - 1)
                for y in range(y0, y0 + h):
                    put(cx + dx, y, cz + dz, stone_wall_block() if edge else "air")
                put(cx + dx, y0 - 1, cz + dz, "stone_bricks")
                if not edge:
                    put(cx + dx, y0 + h - 1, cz + dz, "spruce_planks")
                USED[min(max(cx + dx, 0), SIZE - 1), min(max(cz + dz, 0), SIZE - 1)] = True
    # arrow slits
    for y in range(y0 + 3, y0 + h - 2, 5):
        for dx, dz in ((r, 0), (-r, 0), (0, r), (0, -r)):
            put(cx + dx, y, cz + dz, "air")
            put(cx + dx, y + 1, cz + dz, "air")
    if roof:
        steep_spire(cx, cz, r, y0 + h)
    else:
        for dx in range(-r, r + 1):
            for dz in range(-r, r + 1):
                d = dx * dx + dz * dz
                if (r - 1) * (r - 1) + (r - 1) < d <= r * r + r and (dx + dz) % 2 == 0:
                    put(cx + dx, y0 + h, cz + dz, stone_wall_block())


def banner(x, y, z, facing, color="blue"):
    put(x, y, z, f"{color}_wall_banner[facing={facing}]")


def lantern_post(x, z):
    y = surface(x, z) + 1
    for i in range(3):
        put(x, y + i, z, "dark_oak_fence")
    put(x, y + 3, z, "dark_oak_fence")
    put(x + 1, y + 3, z, "dark_oak_fence")
    put(x + 1, y + 2, z, "lantern[hanging=true]")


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
        put(x, y + h + 3, z, leaves)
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


def windows(x0, z0, x1, z1, y, step=4):
    for x in range(x0 + 2, x1 - 1, step):
        for z in (z0, z1):
            if "door" not in get(x, y, z):
                put(x, y, z, "glass_pane")
    for z in range(z0 + 2, z1 - 1, step):
        for x in (x0, x1):
            if "door" not in get(x, y, z):
                put(x, y, z, "glass_pane")


def interior(x0, z0, x1, z1, y, kind="house"):
    """A few furnishing blocks so a peek inside isn't empty."""
    cand = [(x0 + 1, z0 + 1), (x1 - 1, z0 + 1), (x0 + 1, z1 - 1), (x1 - 1, z1 - 1)]
    items = {"house": ["crafting_table", "barrel", "furnace[facing=south]", "bookshelf"],
             "tavern": ["barrel", "barrel", "barrel", "smoker[facing=south]"],
             "shop": ["barrel", "chest[facing=south]", "lectern[facing=south]", "barrel"]}[kind]
    for (x, z), it in zip(cand, items):
        if get(x, y, z) == "minecraft:air":
            put(x, y, z, it)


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
    interior(x0, z0, x1, z1, y0, "house")
    beds(x0, z0, x1, z1, y0, front, 2 if (w >= 9 or storeys > 1) else 1)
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
    put(x0 + 10, y0, z0 + 9, "grindstone[face=floor,facing=east]")
    put(x0 + 12, y0, z0 + 7, "smithing_table")
    put(x0 + 13, y0, z0 + 7, "water_cauldron[level=3]")
    put(x0 + 14, y0, z0 + 10, "barrel[facing=up]")
    put(x1 - 1, y0, z0 + 1, "chest[facing=south]")
    for x in (x0 + 1, x1 - 1):
        put(x, y0 + 3, z1 + 1, "blue_wall_banner[facing=south]")
    door(x0 + 8, y0, z0 + 5, "south")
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
    # greenhouse north of the house
    gx0, gz0, gx1, gz1 = x0, z0 - 11, x0 + 10, z0 - 3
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
                for yy in range(gy + 1, gy + 5):
                    corner = x in (gx0, gx1) and z in (gz0, gz1)
                    put(x, yy, z, "dark_oak_log[axis=y]" if corner else "glass")
            else:
                put(x, gy + 1, z, mix(("fern", 2), ("allium", 1), ("azure_bluet", 1), ("short_grass", 2), ("air", 3)))
    # stepped glass roof
    for k in range(0, 4):
        for x in range(gx0 + k, gx1 - k + 1):
            for z in range(gz0 + k, gz1 - k + 1):
                if x in (gx0 + k, gx1 - k) or z in (gz0 + k, gz1 - k):
                    put(x, gy + 5 + k, z, "glass")
    for yy in (gy + 1, gy + 2):
        put((gx0 + gx1) // 2, yy, gz1, "air")
    put((gx0 + gx1) // 2, gy + 3, (gz0 + gz1) // 2 - 1, "lantern[hanging=false]") if False else None
    put((gx0 + gx1) // 2, gy + 8, (gz0 + gz1) // 2, "glass")
    put((gx0 + gx1) // 2, gy + 7, (gz0 + gz1) // 2, "lantern[hanging=true]")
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
    mark(gx0 - 2, gz0 - 2, hx0 + 12, cz + 9, 1)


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
        fill(x0 + 1, y, z0 + 1, x1 - 1, y, z1 - 1, "spruce_planks")
        put(cx, y, cz, "air")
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
    for x in range(x0 + 3, x1 - 1, 4):
        for z in (z0, z1):
            for y in range(y0 + 2, y0 + 7):
                put(x, y, z, "glass_pane" if y < y0 + 6 else "stone_bricks")
    for z in range(z0 + 3, z1 - 1, 4):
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
    for x in range(x0 + 3, x1 - 1, 5):
        for z in range(z0 + 3, z1 - 1, 5):
            put(x, y0 + h - 1, z, "lantern[hanging=true]")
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
    y = GROUND
    for dx in range(-6, 7):
        for dz in range(-6, 7):
            d = dx * dx + dz * dz
            if d <= 40:
                put(cx + dx, y, cz + dz, "stone_bricks" if d > 26 else "water")
                if d > 26:
                    put(cx + dx, y + 1, cz + dz, "stone_brick_wall" if d > 33 else "air")
                    if d > 33:
                        put(cx + dx, y + 1, cz + dz, "stone_brick_slab[type=bottom]")
                if d <= 26:
                    put(cx + dx, y - 1, cz + dz, "stone_bricks")
                    put(cx + dx, y + 1, cz + dz, "water") if False else None
    for dx in range(-1, 2):
        for dz in range(-1, 2):
            for yy in range(y, y + 3):
                put(cx + dx, yy, cz + dz, "chiseled_stone_bricks" if (dx, dz) == (0, 0) else "stone_bricks")
    for yy in range(y + 3, y + 6):
        put(cx, yy, cz, "chiseled_stone_bricks" if yy % 2 else "stone_brick_wall")
    put(cx, y + 6, cz, "water")
    for dx, dz in ((2, 0), (-2, 0), (0, 2), (0, -2)):
        put(cx + dx, y + 1, cz + dz, "lily_pad") if False else None
    for dx, dz, f in ((0, -1, "north"), (0, 1, "south"), (1, 0, "east"), (-1, 0, "west")):
        put(cx + dx * 2, y + 3, cz + dz * 2, "air")


def market():
    cx, cz = SQUARE_C
    fountain(cx, cz)
    colors = [("red", "white"), ("blue", "yellow"), ("lime", "green"), ("orange", "yellow"),
              ("purple", "white"), ("red", "white"), ("light_blue", "white"), ("yellow", "blue")]
    for i, (c1, c2) in enumerate(colors):
        a = (i + 0.5) / len(colors) * 2 * math.pi
        x = int(round(cx + math.cos(a) * 17)) - 2
        z = int(round(cz + math.sin(a) * 17)) - 2
        stall(x, z, c1, c2)
    # banner poles around the square (blue and gold, like the concept art)
    for i in range(12):
        a = i / 12 * 2 * math.pi
        x = int(round(cx + math.cos(a) * 27))
        z = int(round(cz + math.sin(a) * 27))
        if ROAD_MASK[x, z] and (abs(x - cx) < 6 or abs(z - cz) < 6):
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
    NPCS["market_trader"] = [cx + 8, GROUND + 1, cz]
    # village bell: the townsfolk gather here during the day
    put(cx, GROUND + 1, cz + 9, "polished_andesite")
    put(cx, GROUND + 2, cz + 9, "bell[attachment=floor,facing=north]")
    mob("iron_golem", cx - 9, GROUND + 1, cz + 9, name="Town Guard")
    for i in range(3):
        mob("cat", cx + rng.randint(-12, 12), GROUND + 1, cz + rng.randint(-12, 12))


# ---------------------------------------------------------------- town wall

WALL_IN = 4          # wall from x/z = 2..4 (3 thick)
WALL_H = 10
GATE_X = 150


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
    # stairs up to the wall walk next to the gate (inside)
    for i in range(WALL_H):
        put(GATE_X - 14 - i, y0 + i, hi - 3, "stone_brick_stairs[facing=west]")
        put(GATE_X + 14 + i, y0 + i, hi - 3, "stone_brick_stairs[facing=east]")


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
    # door onto the wall walk on each side
    for (dx, dz) in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        x, z = cx + dx * s, cz + dz * s
        for y in (y0 + WALL_H + 1, y0 + WALL_H + 2):
            put(x, y, z, "air")
    # arrow slits
    for y in (y0 + 3, y0 + 8, y0 + 13):
        for (dx, dz) in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            put(cx + dx * s, y, cz + dz * s, "air")
    crenels(x0, z0, x1, z1, y0 + h)
    fill(x0 + 1, y0 + h - 1, z0 + 1, x1 - 1, y0 + h - 1, z1 - 1, "spruce_planks")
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

def castle():
    top = GROUND + HILL_H
    y0 = top + 1
    x0, z0, x1, z1 = 112, 20, 188, 70
    # curtain wall
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if x in (x0, x0 + 1) or x in (x1, x1 - 1) or z in (z0, z0 + 1) or z in (z1, z1 - 1):
                for y in range(min(surface(x, z), top) - 2, y0 + 9):
                    put(x, y, z, stone_wall_block())
                if (x + z) % 2 == 0 and (x in (x0, x1) or z in (z0, z1)):
                    put(x, y0 + 9, z, stone_wall_block())
                USED[x, z] = True
    mark(x0, z0, x1, z1)
    # courtyard floor
    for x in range(x0 + 2, x1 - 1):
        for z in range(z0 + 2, z1 - 1):
            put(x, top, z, mix(("cobblestone", 3), ("gravel", 1), ("coarse_dirt", 1), ("grass_block", 2), ("stone_bricks", 1)))
    # corner towers with steep dark spires
    for cx, cz in ((x0 + 2, z0 + 2), (x1 - 2, z0 + 2), (x0 + 2, z1 - 2), (x1 - 2, z1 - 2)):
        round_tower(cx, cz, 5, y0, 18, roof=False)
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
                put(x, y, z, stone_wall_block() if edge else ("air" if y > top else "stone_bricks"))
    for x in range(gx - 2, gx + 3):
        for z in range(z1 - 4, z1 + 3):
            for y in range(y0, y0 + 6):
                put(x, y, z, "air")
            put(x, top, z, "stone_bricks")
    fill(gx - 5, y0 + 7, z1 - 3, gx + 5, y0 + 7, z1 + 1, "spruce_planks")
    crenels(gx - 6, z1 - 4, gx + 6, z1 + 2, y0 + 14)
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
        fill(kx0 + 10, y, kz0 + 2, kx0 + 12, y, kz0 + 4, "air")
    # ladder up through both upper floors
    for y in range(y0, y0 + 17):
        put(kx0 + 1, y, kz0 + 10, "ladder[facing=east]")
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
    # keep door + throne room
    door(150, y0, kz1, "north")
    for x in range(148, 153):
        for y in range(y0, y0 + 4):
            put(x, y, kz1, "air") if abs(x - 150) == 1 and y < y0 + 3 else None
    for z in range(kz0 + 2, kz1):
        put(150, y0, z, "red_carpet")
        put(149, y0, z, "red_carpet") if False else None
    put(150, y0, kz0 + 3, "quartz_stairs[facing=south]")
    put(150, y0 - 1, kz0 + 3, "gold_block")
    put(149, y0, kz0 + 3, "gold_block")
    put(151, y0, kz0 + 3, "gold_block")
    for x in (146, 154):
        put(x, y0 + 4, kz0 + 1, "blue_wall_banner[facing=south]")
    for x in range(kx0 + 3, kx1 - 2, 6):
        for z in range(kz0 + 3, kz1 - 2, 6):
            put(x, y0 + 7, z, "lantern[hanging=true]")
    NPCS["king"] = [150, y0, kz0 + 5]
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


CASTLE_ROAD = [(192, 86), (188, 81), (176, 79), (164, 78), (155, 76), (150, 73)]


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
    """Fenced grass pen with a trough and some animals."""
    if not free(x0, z0, x0 + w - 1, z0 + d - 1, 1):
        return False
    for x in range(x0, x0 + w):
        for z in range(z0, z0 + d):
            y = surface(x, z)
            if x in (x0, x0 + w - 1) or z in (z0, z0 + d - 1):
                put(x, y + 1, z, "oak_fence")
    y = surface(x0, z0)
    put(x0 + w // 2, y + 1, z0 + d - 1, "oak_fence_gate[facing=south]")
    put(x0 + 1, y + 1, z0 + 1, "hay_block")
    put(x0 + 2, y + 1, z0 + 1, "water_cauldron[level=3]")
    put(x0 + w - 2, y + 1, z0 + 1, "oak_fence")
    put(x0 + w - 2, y + 2, z0 + 1, "lantern")
    for i in range(n):
        mob(animal, x0 + 2 + (i * 2) % (w - 4), y + 1, z0 + 3 + (i // max(1, (w - 4) // 2)) % (d - 4))
    mark(x0, z0, x0 + w - 1, z0 + d - 1, 1)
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
    """Invisible light blocks (level 6) on every walkable surface so monsters can't spawn in town.

    Spaced 5 apart, so every spot gets at least a little light but nights stay dark.
    """
    light = bid("minecraft:light[level=6,waterlogged=false]")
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


def place_houses():
    zones = [
        # (x0, z0, x1, z1, count)
        (120, 196, 146, 276, 8),     # main street, west side
        (155, 196, 182, 276, 8),     # main street, east side
        (96, 120, 144, 158, 8),      # north-west of the square
        (156, 118, 214, 158, 8),     # north-east of the square
        (16, 196, 120, 276, 14),     # south-west
        (176, 196, 288, 276, 16),    # south-east
        (176, 96, 232, 150, 5),      # east, near the hall
        (98, 88, 144, 125, 5),       # around the castle road (west)
        (156, 88, 210, 125, 5),      # around the castle road (east)
        (12, 150, 70, 210, 5),       # west
        (190, 150, 236, 200, 5),     # east of the square
    ]
    placed = 0
    for x0, z0, x1, z1, n in zones:
        tries = 0
        k = 0
        while k < n and tries < 400:
            tries += 1
            w = rng.choice([7, 9, 9, 11])
            d = rng.choice([7, 7, 9])
            two = rng.random() < 0.45 and w >= 9
            x = rng.randint(x0, max(x0, x1 - w))
            z = rng.randint(z0, max(z0, z1 - d))
            margin = 3 if two else 2
            if not free(x - 1, z - 1, x + w, z + d, margin):
                continue
            # front faces the nearest road
            best, front = 99, "south"
            for f, (dx, dz) in DXZ.items():
                fx, fz = front_door_pos(x, z, x + w - 1, z + d - 1, f)
                for dist in range(2, 12):
                    tx, tz = fx + dx * dist, fz + dz * dist
                    if 0 <= tx < SIZE and 0 <= tz < SIZE and ROAD_MASK[tx, tz]:
                        if dist < best:
                            best, front = dist, f
                        break
            if best == 99:
                continue
            cottage(x, z, w, d, front, 2 if two else 1)
            # path from door to road
            fx, fz = front_door_pos(x, z, x + w - 1, z + d - 1, front)
            dx, dz = DXZ[front]
            for dist in range(1, best + 1):
                tx, tz = fx + dx * dist, fz + dz * dist
                if ROAD_MASK[tx, tz]:
                    break
                if HMAP[tx, tz] == GROUND and not RIVER_MASK[tx, tz]:
                    put(tx, GROUND, tz, mix(*PATH))
                    put(tx, GROUND + 1, tz, "air")
            k += 1
            placed += 1
    return placed


def decorate():
    # lantern posts along roads
    for x in range(8, SIZE - 8, 3):
        for z in range(8, SIZE - 8, 3):
            if ROAD_MASK[x, z] or USED[x, z] or HMAP[x, z] != GROUND:
                continue
            near = ROAD_MASK[x - 1, z] or ROAD_MASK[x + 1, z] or ROAD_MASK[x, z - 1] or ROAD_MASK[x, z + 1]
            if near and (x * 7 + z * 13) % 11 == 0 and get(x, GROUND + 1, z) == "minecraft:air":
                lantern_post(x, z)
                mark(x, z, x + 1, z)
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
    n = place_houses()
    pens()
    decorate()
    storybook_theme()
    fix_support()
    connect_shapes()
    light_grid()
    fix_mobs()
    return n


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
        for r in range(1, 7):
            for dx in range(-r, r + 1):
                for dz in range(-r, r + 1):
                    for dy in (0, 1, -1, 2, -2):
                        if spot is None and max(abs(dx), abs(dz)) == r and room(kind, x + dx, y + dy, z + dz):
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
    return out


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
        "spawn": [GATE_X, GROUND + 1, SIZE - 20],
    }
    with open(os.path.join(out_dir, "town.json"), "w") as f:
        json.dump(meta, f, indent=1)
    return meta


if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else "src/main/resources/data/kingdom_core/structure/town"
    houses = build()
    meta = export(out)
    np.save("/tmp/town_blocks.npy", W)
    with open("/tmp/town_palette.json", "w") as f:
        json.dump(PALETTE, f)
    total = sum(t["blocks"] for t in meta["tiles"])
    print(f"houses={houses} blocks={total} palette={len(PALETTE)} npcs={list(NPCS)}")
