"""Raid war camps, one per theme, after the person's Gemini art (project file kingdoms/concept/44-raid-war-camps.png).

  python3 tools/kingdom/make_camps.py

A raid puts its camp up outside the kingdom when the war horn sounds and packs it away when the raid ends
(kingdom/WarCamps.java). Writes data/kingdom_core/kingdom_camps/<theme>.json: a block grid like a module's,
21 wide (x) and 13 deep (z), with literal minecraft blocks. Layer y = 0 is ground cover: it only replaces natural
ground (grass, dirt, sand...). Higher layers only go into open air. The camp's front (+z) faces the kingdom.
Nothing that spreads (grass, mycelium) or falls (sand, gravel) is used, so the land is exactly as before afterwards.
"""
import importlib.util
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))
_spec = importlib.util.spec_from_file_location("kmodules", os.path.join(HERE, "modules.py"))
M = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(M)

OUT = os.path.join(HERE, "..", "..", "src", "main", "resources", "data", "kingdom_core", "kingdom_camps")
W, D = 21, 13


def noise(x, z, salt=0):
    return ((x * 73856093) ^ (z * 19349663) ^ (salt * 83492791)) % 100


def ground(g, cover):
    """Ground cover in a rough oval, mixing the theme's blocks."""
    for x in range(W):
        for z in range(D):
            dx, dz = (x - 10) / 10.5, (z - 6) / 6.5
            r = dx * dx + dz * dz
            if r > 1.0 or (r > 0.8 and noise(x, z) < 50):
                continue
            g.put(x, 0, z, cover[noise(x, z, 1) % len(cover)])


def tent(g, x0, z0, length, a, b, ridge="minecraft:spruce_fence", frame=None):
    """An A-frame tent along z: 5 wide, open at the front (+z), striped a/b along its length."""
    for i in range(length):
        z = z0 + i
        cloth = a if i % 2 == 0 else b
        g.put(x0, 1, z, cloth)
        g.put(x0 + 4, 1, z, cloth)
        g.put(x0 + 1, 2, z, cloth)
        g.put(x0 + 3, 2, z, cloth)
        g.put(x0 + 2, 3, z, frame or cloth)
    # closed back
    for x in range(x0 + 1, x0 + 4):
        g.put(x, 1, z0, a)
    g.put(x0 + 2, 2, z0, a)
    # crossed poles over the ridge at both ends
    for z in (z0, z0 + length - 1):
        g.put(x0 + 2, 4, z, ridge)


def post(g, x, z, h, block="minecraft:spruce_fence", top=None):
    for y in range(1, h + 1):
        g.put(x, y, z, block)
    if top:
        g.put(x, h + 1, z, top)


def stone():
    g = M.Grid(W, 16, D)
    ground(g, ["minecraft:coarse_dirt", "minecraft:dirt_path", "minecraft:coarse_dirt", "minecraft:rooted_dirt"])
    tent(g, 1, 2, 7, "minecraft:white_wool", "minecraft:brown_wool")
    tent(g, 15, 2, 7, "minecraft:white_wool", "minecraft:brown_wool")
    # fire with a pot, bedrolls round it
    g.put(10, 1, 7, "minecraft:campfire[lit=true,signal_fire=false]")
    g.put(11, 1, 7, "minecraft:cauldron")
    for (x, z) in ((8, 6), (12, 9), (8, 9)):
        g.put(x, 1, z, "minecraft:white_carpet")
        g.put(x + 1, 1, z, "minecraft:brown_carpet")
    # crates and barrels
    for (x, z, y) in ((7, 2, 1), (8, 2, 1), (7, 2, 2), (13, 3, 1)):
        g.put(x, y, z, "minecraft:barrel[facing=up]")
    # a lookout on stilts at the back
    for (x, z) in ((10, 1), (12, 1), (10, 3), (12, 3)):
        post(g, x, z, 4)
    for x in range(10, 13):
        for z in range(1, 4):
            g.put(x, 5, z, "minecraft:spruce_slab[type=bottom]")
    for (x, z) in ((10, 1), (12, 1), (10, 3), (12, 3)):
        g.put(x, 6, z, "minecraft:spruce_fence")
    # palisade stakes and barricades on the flanks
    for z in range(1, 11, 2):
        post(g, 0, z, 2)
        post(g, 20, z, 2)
    for (x, z) in ((6, 11), (14, 11)):
        g.put(x, 1, z, "minecraft:spruce_fence")
        g.put(x, 2, z, "minecraft:spruce_trapdoor[half=bottom,facing=north,open=true]")
    # weapon rack
    post(g, 13, 9, 1, top="minecraft:lightning_rod[facing=up]")
    return g


def dread():
    g = M.Grid(W, 16, D)
    ground(g, ["minecraft:soul_soil", "minecraft:coarse_dirt", "minecraft:blackstone", "minecraft:soul_soil"])
    tent(g, 1, 2, 7, "minecraft:black_wool", "minecraft:red_wool", ridge="minecraft:bone_block")
    tent(g, 15, 2, 7, "minecraft:black_wool", "minecraft:red_wool", ridge="minecraft:bone_block")
    # bone spikes along the tents and the low walls
    for (x, z) in ((1, 3), (5, 5), (1, 7), (15, 4), (19, 6), (15, 8)):
        g.put(x, 2, z, "minecraft:end_rod[facing=up]")
    for x in list(range(0, 4)) + list(range(17, 21)):
        g.put(x, 1, 11, "minecraft:blackstone_wall")
        if x % 2 == 0:
            g.put(x, 2, 11, "minecraft:end_rod[facing=up]")
    # soul fire braziers and an altar table
    for (x, z) in ((7, 8), (13, 8)):
        g.put(x, 1, z, "minecraft:soul_campfire[lit=true,signal_fire=false]")
    g.put(10, 1, 6, "minecraft:polished_blackstone_bricks")
    g.put(10, 2, 6, "minecraft:red_carpet")
    g.put(9, 1, 6, "minecraft:polished_blackstone_stairs[facing=east]")
    g.put(11, 1, 6, "minecraft:polished_blackstone_stairs[facing=west]")
    # a cage at the back and banner poles hung with chains
    for x in range(9, 12):
        for y in (1, 2):
            g.put(x, y, 1, "minecraft:iron_bars")
    for (x, z) in ((7, 3), (13, 3)):
        post(g, x, z, 4, block="minecraft:polished_blackstone_wall", top="minecraft:bone_block")
        g.put(x, 3, z + 1, "minecraft:red_wall_banner[facing=south]")
    for x in range(8, 13):
        g.put(x, 4, 3, "minecraft:chain[axis=x]")
    return g


def sylvan():
    g = M.Grid(W, 16, D)
    ground(g, ["minecraft:moss_block", "minecraft:coarse_dirt", "minecraft:podzol", "minecraft:rooted_dirt", "minecraft:moss_block"])
    tent(g, 1, 2, 7, "minecraft:oak_log[axis=z]", "minecraft:moss_block", ridge="minecraft:oak_fence", frame="minecraft:stripped_oak_log[axis=z]")
    tent(g, 15, 2, 7, "minecraft:moss_block", "minecraft:oak_log[axis=z]", ridge="minecraft:oak_fence", frame="minecraft:stripped_oak_log[axis=z]")
    # vines of leaves over the lean-tos
    for (x, z) in ((2, 4), (3, 7), (16, 3), (18, 6)):
        g.put(x, 3, z, "minecraft:azalea_leaves[persistent=true]")
    # fire with a pot on stones
    g.put(10, 1, 7, "minecraft:campfire[lit=true,signal_fire=false]")
    g.put(9, 1, 7, "minecraft:cobblestone_slab[type=bottom]")
    g.put(11, 1, 7, "minecraft:cobblestone_slab[type=bottom]")
    # a hollow log and mossy boulders
    for x in range(8, 13):
        if x in (8, 12):
            g.put(x, 1, 2, "minecraft:oak_log[axis=x]")
        g.put(x, 2, 2, "minecraft:oak_log[axis=x]")
        g.put(x, 3, 2, "minecraft:moss_carpet")
    for (x, z) in ((7, 10), (13, 10), (14, 1)):
        g.put(x, 1, z, "minecraft:mossy_cobblestone")
        g.put(x + 1, 1, z, "minecraft:mossy_cobblestone_slab[type=bottom]")
    for (x, z) in ((6, 8), (12, 10), (13, 2)):
        g.put(x, 1, z, "minecraft:poppy")
    # a drying rack with a hide
    post(g, 8, 10, 2, block="minecraft:oak_fence")
    post(g, 10, 10, 2, block="minecraft:oak_fence")
    g.put(9, 2, 10, "minecraft:oak_fence")
    g.put(9, 3, 10, "minecraft:brown_carpet")
    # wooden barricades
    for (x, z) in ((0, 10), (20, 10)):
        g.put(x, 1, z, "minecraft:oak_fence")
        g.put(x, 2, z, "minecraft:oak_trapdoor[half=bottom,facing=north,open=true]")
    return g


def dwarven():
    g = M.Grid(W, 16, D)
    ground(g, ["minecraft:coarse_dirt", "minecraft:cobblestone", "minecraft:andesite", "minecraft:coarse_dirt"])
    tent(g, 1, 2, 7, "minecraft:orange_wool", "minecraft:light_gray_wool")
    tent(g, 15, 2, 7, "minecraft:orange_wool", "minecraft:light_gray_wool")
    # a mine-cart track across the front
    for x in range(2, 19):
        g.put(x, 1, 11, "minecraft:rail[shape=east_west]")
    # lamp posts
    for (x, z) in ((7, 3), (13, 10)):
        post(g, x, z, 3, top="minecraft:lantern")
    # the drill engine: an iron and copper block body with a drill bit and gears
    for (x, y) in ((11, 1), (12, 1), (11, 2), (12, 2)):
        g.put(x, y, 3, "minecraft:iron_block" if (x + y) % 2 else "minecraft:copper_block")
    g.put(13, 1, 3, "minecraft:waxed_cut_copper")
    g.put(11, 1, 4, "minecraft:lightning_rod[facing=south]")
    g.put(12, 1, 4, "minecraft:lightning_rod[facing=south]")
    g.put(10, 1, 3, "minecraft:grindstone[face=wall,facing=west]")
    g.put(12, 3, 3, "minecraft:copper_bulb[lit=true]")
    # fire, coal and barrels
    g.put(9, 1, 7, "minecraft:campfire[lit=true,signal_fire=false]")
    for (x, z) in ((7, 8), (12, 7), (8, 2)):
        g.put(x, 1, z, "minecraft:coal_block")
    for (x, z, y) in ((13, 7, 1), (13, 8, 1), (13, 7, 2)):
        g.put(x, y, z, "minecraft:barrel[facing=up]")
    g.put(7, 1, 9, "minecraft:chain[axis=y]")
    return g


def arcane():
    g = M.Grid(W, 16, D)
    ground(g, ["minecraft:tuff", "minecraft:polished_tuff", "minecraft:moss_block", "minecraft:cobblestone", "minecraft:tuff"])
    tent(g, 1, 2, 7, "minecraft:purple_wool", "minecraft:blue_wool", ridge="minecraft:end_rod[facing=up]")
    tent(g, 15, 2, 7, "minecraft:blue_wool", "minecraft:purple_wool", ridge="minecraft:end_rod[facing=up]")
    # the rune circle in the ground
    for x in range(7, 14):
        for z in range(4, 11):
            r = ((x - 10) ** 2 + (z - 7) ** 2) ** 0.5
            if 2.5 <= r < 3.5:
                g.put(x, 0, z, "minecraft:purple_terracotta")
            elif r < 1:
                g.put(x, 0, z, "minecraft:amethyst_block")
    # crystals on white posts
    for (x, z) in ((7, 1), (13, 1), (6, 11), (14, 11)):
        post(g, x, z, 2, block="minecraft:birch_fence", top="minecraft:amethyst_cluster[facing=up]")
    # rune pedestals and a brazier
    for (x, z) in ((9, 2), (11, 2)):
        g.put(x, 1, z, "minecraft:chiseled_stone_bricks")
        g.put(x, 2, z, "minecraft:purple_carpet")
    g.put(10, 1, 2, "minecraft:soul_lantern")
    g.put(4, 1, 10, "minecraft:soul_campfire[lit=true,signal_fire=false]")
    g.put(16, 1, 10, "minecraft:end_rod[facing=up]")
    return g


CAMPS = {"stone": stone, "dread": dread, "sylvan": sylvan, "dwarven": dwarven, "arcane": arcane}


def main():
    os.makedirs(OUT, exist_ok=True)
    for theme, fn in CAMPS.items():
        g = fn()
        shape = g.encode()
        data = {"_comment": "War camp for " + theme + " raids. Made by tools/kingdom/make_camps.py; y 0 = ground cover.",
                "theme": theme, "size": [W, D], "palette": shape["palette"], "layers": shape["layers"]}
        with open(os.path.join(OUT, theme + ".json"), "w") as f:
            json.dump(data, f, indent=1)
            f.write("\n")
    print("wrote", len(CAMPS), "camps to", os.path.normpath(OUT))


if __name__ == "__main__":
    main()
