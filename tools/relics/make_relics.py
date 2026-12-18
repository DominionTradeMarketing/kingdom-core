"""Makes the legendary relics' art and resource files: 32x32 item icons in the kingdom crests style (bold shapes,
dark outline, two or three flat shades and a highlight), item models, the pedestal's block state and model, English
names, and the tags the powers use.

Usage: python3 tools/relics/make_relics.py [preview.png]   (needs Pillow)
Ids must match relic/RelicItems.java and kingdom_settings/relics.json.
"""
import json
import os
import sys

from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
RES = os.path.join(ROOT, "src", "main", "resources")
ASSETS = os.path.join(RES, "assets", "kingdom_core")
DATA = os.path.join(RES, "data", "kingdom_core")
S = 32
OUTLINE = (34, 22, 28, 255)

NAMES = {
    "golden_fleece": "Golden Fleece",
    "excalibur": "Excalibur",
    "holy_grail": "Holy Grail",
    "mjolnir": "Mjölnir",
    "pandoras_box": "Pandora's Box",
    "philosophers_stone": "Philosopher's Stone",
    "gjallarhorn": "Gjallarhorn",
}
HANDHELD = {"excalibur", "mjolnir"}


def c(hexrgb):
    return ((hexrgb >> 16) & 255, (hexrgb >> 8) & 255, hexrgb & 255, 255)


def new():
    im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    return im, ImageDraw.Draw(im)


def outline(im):
    """A dark line around everything painted, like the crests."""
    src = im.copy().load()
    px = im.load()
    for y in range(S):
        for x in range(S):
            if src[x, y][3] != 0:
                continue
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, ny = x + dx, y + dy
                if 0 <= nx < S and 0 <= ny < S and src[nx, ny][3] != 0 and src[nx, ny] != OUTLINE:
                    px[x, y] = OUTLINE
                    break
    return im


def thick(d, a, b, w, col):
    d.line([a, b], fill=col, width=w)


def excalibur():
    im, d = new()
    steel, steel_l, steel_d = c(0xC8D4E0), c(0xF4FAFF), c(0x8C9AAC)
    gold, gold_l, gold_d = c(0xE8B830), c(0xFFE680), c(0xA87818)
    blue, blue_d = c(0x2E5FB8), c(0x1C3C78)
    # blade, tip at the top right
    thick(d, (11, 20), (26, 5), 5, steel_d)
    thick(d, (11, 20), (26, 5), 3, steel)
    thick(d, (11, 19), (26, 4), 1, steel_l)
    d.polygon([(25, 3), (29, 2), (28, 6)], fill=steel)
    d.point((28, 3), fill=steel_l)
    # crossguard
    thick(d, (6, 15), (16, 25), 3, gold_d)
    thick(d, (6, 15), (16, 25), 2, gold)
    d.point([(6, 14), (7, 15), (8, 16)], fill=gold_l)
    d.rectangle([5, 13, 7, 15], fill=gold)
    d.rectangle([15, 24, 17, 26], fill=gold)
    # grip and pommel
    thick(d, (9, 22), (5, 26), 3, blue_d)
    thick(d, (9, 22), (5, 26), 2, blue)
    d.ellipse([2, 26, 6, 30], fill=gold)
    d.point((3, 27), fill=gold_l)
    d.point((4, 28), fill=c(0xD03040))
    return outline(im)


def mjolnir():
    im, d = new()
    steel, steel_l, steel_d = c(0x9AA6B4), c(0xD8E2EC), c(0x5E6A7A)
    wood, wood_d = c(0x8A5A2E), c(0x5A3818)
    gold, gold_l = c(0xE8B830), c(0xFFE680)
    # short haft from the bottom left
    thick(d, (4, 28), (15, 17), 4, wood_d)
    thick(d, (4, 28), (15, 17), 2, wood)
    d.rectangle([2, 27, 5, 30], fill=gold)
    d.point((3, 28), fill=gold_l)
    # the head: a heavy block, turned like the haft
    d.polygon([(11, 12), (20, 3), (29, 12), (20, 21)], fill=steel)
    d.polygon([(11, 12), (20, 3), (22, 5), (13, 14)], fill=steel_l)
    d.polygon([(27, 10), (29, 12), (20, 21), (18, 19)], fill=steel_d)
    # gold bands and a storm rune
    thick(d, (14, 9), (23, 18), 1, gold)
    thick(d, (17, 6), (26, 15), 1, gold)
    d.line([(21, 9), (19, 12), (22, 12), (20, 15)], fill=c(0x7FE0FF), width=1)
    return outline(im)


def holy_grail():
    im, d = new()
    wood, wood_l, wood_d = c(0xA8763C), c(0xD8A868), c(0x6E4820)
    gold, gold_l = c(0xF0C040), c(0xFFF0A0)
    # a plain wooden cup: bowl, stem, foot
    d.polygon([(8, 8), (23, 8), (21, 17), (18, 20), (13, 20), (10, 17)], fill=wood)
    d.polygon([(8, 8), (12, 8), (13, 17), (13, 20), (10, 17)], fill=wood_l)
    d.polygon([(20, 8), (23, 8), (21, 17), (18, 20), (19, 16)], fill=wood_d)
    d.ellipse([8, 6, 23, 10], fill=wood_d)
    d.ellipse([10, 7, 21, 9], fill=c(0x8A1C2C))
    d.rectangle([14, 20, 17, 25], fill=wood)
    d.rectangle([14, 20, 14, 25], fill=wood_l)
    d.polygon([(10, 28), (12, 25), (19, 25), (21, 28)], fill=wood)
    d.line([(10, 28), (21, 28)], fill=wood_d)
    # the light that gives it away
    for x, y in ((5, 4), (26, 5), (4, 15), (27, 16), (15, 2)):
        d.point((x, y), fill=gold_l)
        d.point([(x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)], fill=gold)
    return outline_keep_sparks(im)


def outline_keep_sparks(im):
    """Outline the cup but leave the small sparks free of a dark ring."""
    cup = im.copy()
    px = cup.load()
    sparks = []
    for (x, y) in ((5, 4), (26, 5), (4, 15), (27, 16), (15, 2)):
        for dx, dy in ((0, 0), (1, 0), (-1, 0), (0, 1), (0, -1)):
            sparks.append((x + dx, y + dy, px[x + dx, y + dy]))
            px[x + dx, y + dy] = (0, 0, 0, 0)
    outline(cup)
    px = cup.load()
    for x, y, col in sparks:
        px[x, y] = col
    return cup


def golden_fleece():
    im, d = new()
    gold, gold_l, gold_d = c(0xE8B830), c(0xFFE680), c(0xA87818)
    horn, horn_d = c(0xE8DCC0), c(0xA89870)
    # the hanging fleece: curls of wool
    for cx, cy, r in ((11, 12, 5), (20, 12, 5), (15, 9, 5), (9, 18, 5), (22, 18, 5), (15, 17, 6), (12, 23, 4), (19, 23, 4), (15, 26, 3)):
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=gold)
    for cx, cy, r in ((10, 11, 2), (19, 10, 2), (14, 16, 2), (8, 18, 2), (21, 17, 2), (12, 23, 1), (19, 22, 1)):
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=gold_l)
    for cx, cy in ((14, 12), (23, 14), (11, 20), (18, 20), (16, 25), (22, 21), (13, 15)):
        d.arc([cx - 2, cy - 2, cx + 2, cy + 2], 20, 200, fill=gold_d)
    # the ram's horns at the top
    d.arc([4, 2, 13, 11], 150, 20, fill=horn, width=2)
    d.arc([18, 2, 27, 11], 160, 30, fill=horn, width=2)
    d.point([(6, 9), (25, 9)], fill=horn_d)
    return outline(im)


def pandoras_box():
    im, d = new()
    body, body_l, body_d = c(0x4A2A6A), c(0x6E44A0), c(0x2C1640)
    gold, gold_l, gold_d = c(0xE8B830), c(0xFFE680), c(0xA87818)
    glow, glow_l = c(0xC060FF), c(0xF0C8FF)
    # the lid, a little open
    d.polygon([(5, 12), (8, 6), (23, 6), (26, 12)], fill=body_l)
    d.polygon([(5, 12), (8, 6), (11, 6), (9, 12)], fill=c(0x8A5CC0))
    d.line([(8, 6), (23, 6)], fill=gold)
    # light leaking out of the seam
    d.rectangle([5, 12, 26, 14], fill=glow)
    d.rectangle([9, 13, 22, 13], fill=glow_l)
    # the box
    d.rectangle([5, 15, 26, 26], fill=body)
    d.rectangle([5, 15, 8, 26], fill=body_l)
    d.rectangle([23, 15, 26, 26], fill=body_d)
    d.rectangle([5, 15, 26, 16], fill=gold)
    d.rectangle([5, 25, 26, 26], fill=gold_d)
    d.rectangle([5, 15, 6, 26], fill=gold)
    d.rectangle([25, 15, 26, 26], fill=gold_d)
    # the lock
    d.rectangle([14, 17, 17, 22], fill=gold)
    d.point((14, 17), fill=gold_l)
    d.rectangle([15, 19, 16, 21], fill=body_d)
    for x, y in ((11, 9), (20, 10), (15, 3), (7, 3), (24, 2)):
        d.point((x, y), fill=glow_l)
    return outline(im)


def philosophers_stone():
    im, d = new()
    red, red_l, red_d, red_dd = c(0xD02838), c(0xFF7080), c(0x901828), c(0x5C0C18)
    gold, gold_l = c(0xF0C040), c(0xFFF0A0)
    # a rough-cut red stone
    d.polygon([(15, 4), (24, 8), (27, 17), (21, 26), (11, 27), (5, 18), (7, 9)], fill=red)
    d.polygon([(15, 4), (7, 9), (12, 13), (17, 11)], fill=red_l)
    d.polygon([(7, 9), (5, 18), (11, 19), (12, 13)], fill=c(0xE84858))
    d.polygon([(24, 8), (27, 17), (20, 18), (17, 11)], fill=red_d)
    d.polygon([(27, 17), (21, 26), (17, 21), (20, 18)], fill=red_dd)
    d.polygon([(5, 18), (11, 27), (21, 26), (17, 21), (11, 19)], fill=red_d)
    d.line([(15, 4), (17, 11), (12, 13), (11, 19), (17, 21), (20, 18), (17, 11)], fill=red_dd)
    d.point([(10, 9), (11, 8), (12, 8)], fill=c(0xFFD0D8))
    # the alchemist's sign in gold: a circle with a dot
    d.ellipse([13, 13, 18, 18], outline=gold)
    d.point((15, 15), fill=gold_l)
    d.point((16, 16), fill=gold_l)
    return outline(im)


def gjallarhorn():
    im, d = new()
    horn, horn_l, horn_d = c(0xE8DCC0), c(0xFFFBEA), c(0xA89870)
    gold, gold_l, gold_d = c(0xE8B830), c(0xFFE680), c(0xA87818)
    # a long curved horn: wide mouth at the top right, mouthpiece at the bottom left
    d.pieslice([-6, -14, 30, 26], 20, 110, fill=horn)
    d.pieslice([-2, -18, 22, 14], 0, 140, fill=(0, 0, 0, 0))
    d.arc([-6, -14, 30, 26], 22, 108, fill=horn_d, width=2)
    d.arc([-3, -16, 24, 17], 30, 105, fill=horn_l, width=1)
    # gold bands
    d.line([(24, 13), (28, 18)], fill=gold, width=2)
    d.line([(16, 19), (18, 25)], fill=gold, width=2)
    d.line([(9, 21), (9, 26)], fill=gold_d, width=2)
    d.point([(24, 13), (16, 19)], fill=gold_l)
    # the mouth
    d.ellipse([25, 8, 30, 16], fill=horn_d)
    d.ellipse([26, 10, 29, 14], fill=c(0x3A2A20))
    return outline(im)


PAINTERS = {
    "golden_fleece": golden_fleece,
    "excalibur": excalibur,
    "holy_grail": holy_grail,
    "mjolnir": mjolnir,
    "pandoras_box": pandoras_box,
    "philosophers_stone": philosophers_stone,
    "gjallarhorn": gjallarhorn,
}


def write_json(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(obj, f, indent=2, ensure_ascii=False)
        f.write("\n")


def pedestal_model():
    def box(a, b, tex):
        (x0, y0, z0), (x1, y1, z1) = a, b
        side = {"uv": [x0, 16 - y1, x1, 16 - y0], "texture": tex}
        return {"from": list(a), "to": list(b), "faces": {
            "north": side, "south": side, "east": side, "west": side,
            "up": {"uv": [x0, z0, x1, z1], "texture": tex}, "down": {"uv": [x0, z0, x1, z1], "texture": tex}}}
    return {
        "parent": "minecraft:block/block",
        "textures": {"particle": "minecraft:block/chiseled_stone_bricks", "stone": "minecraft:block/smooth_stone",
                     "column": "minecraft:block/chiseled_stone_bricks", "gold": "minecraft:block/gold_block"},
        "elements": [
            box((2, 0, 2), (14, 3, 14), "#stone"),
            box((4, 3, 4), (12, 10, 12), "#column"),
            box((3, 10, 3), (13, 11, 13), "#gold"),
            box((2, 11, 2), (14, 14, 14), "#stone"),
        ],
    }


def main():
    images = {}
    for rid, paint in PAINTERS.items():
        im = paint()
        images[rid] = im
        out = os.path.join(ASSETS, "textures", "item", rid + ".png")
        os.makedirs(os.path.dirname(out), exist_ok=True)
        im.save(out)
        write_json(os.path.join(ASSETS, "models", "item", rid + ".json"), {
            "parent": "minecraft:item/handheld" if rid in HANDHELD else "minecraft:item/generated",
            "textures": {"layer0": "kingdom_core:item/" + rid}})
    write_json(os.path.join(ASSETS, "blockstates", "relic_pedestal.json"), {"variants": {"": {"model": "kingdom_core:block/relic_pedestal"}}})
    write_json(os.path.join(ASSETS, "models", "block", "relic_pedestal.json"), pedestal_model())

    lang_path = os.path.join(ASSETS, "lang", "en_us.json")
    with open(lang_path, encoding="utf-8") as f:
        lang = json.load(f)
    for rid, name in NAMES.items():
        lang["item.kingdom_core." + rid] = name
    lang["block.kingdom_core.relic_pedestal"] = "Relic Pedestal"
    with open(lang_path, "w", encoding="utf-8") as f:
        json.dump(lang, f, indent=2, ensure_ascii=False)
        f.write("\n")

    undead = ["#minecraft:undead"] + ["kingdom_core:" + e for e in (
        "grave_knight", "bone_caller", "carrion_ghoul", "wailing_banshee", "blizzard_wraith", "sun_cursed", "vampire_noble", "bloodthrall")]
    undead += [{"id": "twilightforest:" + e, "required": False} for e in ("lich", "lich_minion", "wraith", "skeleton_druid", "knight_phantom")]
    write_json(os.path.join(DATA, "tags", "entity_type", "relic_undead.json"), {"values": undead})
    write_json(os.path.join(DATA, "tags", "item", "philosophers_stone_ore.json"), {"values": [
        "minecraft:coal", "minecraft:raw_copper", "minecraft:raw_iron", "minecraft:raw_gold", "minecraft:copper_ingot",
        "minecraft:iron_ingot", "minecraft:gold_ingot", "minecraft:redstone", "minecraft:lapis_lazuli", "minecraft:quartz"]})
    # mobs' pathfinding and pistons leave the pedestal alone; nothing mines it

    if len(sys.argv) > 1:
        k = 8
        sheet = Image.new("RGBA", (len(images) * (S * k + 16) + 16, S * k + 32), (58, 50, 62, 255))
        for i, (rid, im) in enumerate(images.items()):
            sheet.paste(im.resize((S * k, S * k), Image.NEAREST), (16 + i * (S * k + 16), 16), im.resize((S * k, S * k), Image.NEAREST))
        sheet.save(sys.argv[1])
        print("preview:", sys.argv[1])
    print("relics:", ", ".join(images))


if __name__ == "__main__":
    main()
