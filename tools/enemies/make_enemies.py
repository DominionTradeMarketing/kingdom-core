"""Paints the world enemy assets from the concept art (project files enemies/concept/).

Run: python3 tools/enemies/make_enemies.py [preview.png]   (needs Pillow)

Writes into src/main/resources/assets/kingdom_core/:
  textures/entity/enemy/<id>.png        player-model skins (elves, Duskblade, vampires, werewolf by day)
                                        and 64x32 slime skins (bog, gloom, shale)
  geo/entity/<id>.geo.json              GeckoLib models (Mossback Troll, werewolf beast)
  animations/entity/<id>.animation.json their animations (idle, walk, attack, sleep)
  textures/entity/<id>.png              their textures
  textures/item/<id>.png                drop icons
  textures/mob_effect/bleeding.png      the Bleeding effect icon
Everything is a small spec below: tweak colours and re-run.
"""
import json
import math
import os
import random
import sys

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "skins"))
import make_skins  # noqa: E402  (player skin painter shared with the town NPCs)
from make_skins import hexc, shade  # noqa: E402

ASSETS = os.path.join(HERE, "..", "..", "src", "main", "resources", "assets", "kingdom_core")


def out(*parts):
    p = os.path.join(ASSETS, *parts)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    return p


# --------------------------------------------------------------------------- humanoid skins
SKINS = {
    # Blond elf in a green hood and leather with a wooden longbow.
    "greenwood_archer": dict(name="elf_archer", skin="f0c8a0", hair="e8d070", eyes="3a7a3a", hood="3f6a2a", cape="3f6a2a",
                             top="4a7a34", strap="6a4528", sleeve="4a7a34", legs="6a4a2a", boots="5a3a22",
                             gloves="6a4528", cuffs=False, long_hair=True, fringe=1),
    # Elf in bark-and-gold armour with a vine-wrapped glaive.
    "greenwood_warden": dict(name="elf_warden", skin="f0c8a0", hair="e8d070", eyes="3a7a3a", long_hair=True, fringe=1,
                             top="6a4a2a", trim="c8a040", chain="3f7a2a", sleeve="6a4a2a", pauldrons="c8a040",
                             legs="5a3a22", boots="4a3020", gloves="4a3020", cuffs=True),
    # Grey-skinned, white-haired dark elf in violet wraps.
    "duskblade": dict(name="duskblade", skin="9a9aa4", hair="ececf0", eyes="7af07a", long_hair=True, fringe=2,
                      top="4a2a5e", strap="2a1a36", sleeve="5a3470", legs="3a2248", boots="24162e", gloves="24162e",
                      cape="2a1a36", cuffs=False),
    # Pale, black-haired noble in a crimson high-collar coat.
    "vampire_noble": dict(name="vampire", skin="ece4e0", hair="141418", eyes="c01818", fringe=2,
                          top="8a1a22", trim="1a1a1a", sleeve="8a1a22", legs="1a1a1e", boots="101014", cape="5a0e14",
                          collar_skin=False, cuffs=True),
    # Grey, hunched servant with red eyes and a ring of keys.
    "bloodthrall": dict(name="thrall", skin="7a7a72", hair="3a3a36", eyes="d02020", bald_top=True, fringe=1,
                        top="5a4a3a", strap="8a7a50", sleeve="4a3e30", legs="4a3e30", boots="2e261e", cuffs=False,
                        stubble=True),
    # By day: a scruffy traveller in a patched brown cloak.
    "werewolf": dict(name="traveler", skin="d8a07a", hair="6a4024", eyes="7a5a20", stubble=True, hood="6a4a2a", cape="6a4a2a",
                     top="5a6a3a", strap="3a2a1e", sleeve="5a6a3a", legs="5a4a30", boots="3a2a1e", gloves="4a3020",
                     cuffs=False),
    # --- batch 2 (round 2 art) ---
    # Patched brown hood, red face scarf, short sword and a coin pouch.
    "road_bandit": dict(name="bandit", skin="d8a07a", hair="4a3020", eyes="3a2a1a", stubble=True, hood="6a4a2a", cape="6a4a2a",
                        top="7a5a3a", strap="3a2a1e", sleeve="6a4a2a", legs="4a3a2a", boots="2e2218", gloves="3a2a1e",
                        cuffs=False),
    # Small green goblin with big ears and a miner's lamp helmet (drawn at child size).
    "tunnel_goblin": dict(name="goblin", skin="6a9a3a", hair="3a3a3a", eyes="f0d020", bald_top=True, fringe=0,
                          top="7a6a4a", strap="5a4a30", sleeve="6a5a3a", legs="5a4a30", boots="3a2a1e", cuffs=False),
    # Thin grey ghoul in rags with white eyes.
    "carrion_ghoul": dict(name="ghoul", skin="8a8a86", hair="4a4a48", eyes="f8f8f8", bald_top=True, fringe=0,
                          top="5a5a50", sleeve="8a8a86", bare_arms=True, legs="4a4a44", boots="7a7a76", cuffs=False),
    # Hunched swamp witch in a mossy shawl.
    "bog_crone": dict(name="crone", skin="9aa07a", hair="b8b8a8", eyes="c0f040", long_hair=True, fringe=1,
                      hood="4a6a3a", cape="4a6a3a", top="3a4a2a", sleeve="4a6a3a", legs="3a4a2a", boots="2a2a1e",
                      robe=True, cuffs=False),
    # Skeleton in rusty plate with a cracked shield.
    "grave_knight": dict(name="grave_knight", skin="d8d4c4", hair="d8d4c4", eyes="1a1a1a", bald_top=True, fringe=0,
                         top="8a6a4a", trim="5a4030", pauldrons="9a6a44", sleeve="7a5a3a", legs="6a4a30", boots="4a3020",
                         gloves="5a4030", cuffs=True),
    # Necromancer in a black hooded robe, green trim and eyes.
    "bone_caller": dict(name="bone_caller", skin="c8c4b8", hair="1a1a1e", eyes="60f060", hood="1a1a1e", cape="1a1a1e",
                        top="22222a", trim="3a8a3a", sleeve="1a1a1e", legs="1a1a1e", boots="101014", robe=True, cuffs=True),
    # Mummy in old cream bandages with glowing orange eyes.
    "sun_cursed": dict(name="sun_cursed", skin="d8ccaa", hair="d8ccaa", eyes="f08020", bald_top=True, fringe=0,
                       top="d8ccaa", sleeve="c8bc98", legs="c8bc98", boots="b8ac88", gloves="c8bc98", cuffs=False),
    # Pale woman in tattered white robes with long floating hair.
    "wailing_banshee": dict(name="banshee", skin="e8eef0", hair="f0f4f8", eyes="202830", long_hair=True, fringe=2,
                            top="e0e4e8", sleeve="e0e4e8", legs="d8dce0", boots="d8dce0", robe=True, cuffs=False),
    # Hooded spirit of swirling snow with icy blue eyes.
    "blizzard_wraith": dict(name="wraith", skin="c8d8e8", hair="f0f4f8", eyes="60c0f8", hood="f0f4f8", cape="e8eef4",
                            top="e8eef4", sleeve="e8eef4", legs="d8e4f0", boots="d0dce8", robe=True, cuffs=False),
}


def extra_skin_details(role, img):
    s = make_skins.Skin(role + "x")
    s.img = img
    f = s.faces(*make_skins.HEAD)
    fx, fy = f["front"][0], f["front"][1]
    if role == "vampire_noble":
        # widow's peak, fangs and a white cravat over a black vest
        s.px(fx + 3, fy + 2, hexc("141418"), 0)
        s.px(fx + 4, fy + 2, hexc("141418"), 0)
        s.px(fx + 3, fy + 7, hexc("f8f8f8"), 0)
        s.px(fx + 4, fy + 7, hexc("f8f8f8"), 0)
        bx, by, bw, bh = s.faces(*make_skins.BODY)["front"]
        s.rect(bx + 2, by, 4, 6, hexc("1a1a1e"))
        s.rect(bx + 3, by, 2, 3, hexc("f0f0f0"), 0)
        # high collar in the hat layer
        hf = s.faces(*make_skins.HAT)
        for name in ("right", "left", "back"):
            x, y, w, h = hf[name]
            s.rect(x, y + 6, w, 2, hexc("6a0e14"))
    if role == "bloodthrall":
        # ring of keys on the belt
        bx, by, bw, bh = s.faces(*make_skins.BODY)["front"]
        s.px(bx + 6, by + 8, hexc("c8a040"), 0)
        s.px(bx + 6, by + 9, hexc("a08030"), 0)
        s.px(bx + 7, by + 9, hexc("c8a040"), 0)
        # ragged hem
        for i in range(0, 8, 2):
            s.px(bx + i, by + 11, (0, 0, 0, 0), 0)
    if role == "duskblade":
        # glowing green eyes and a violet face wrap
        s.rect(fx, fy + 5, 8, 3, hexc("3a2050"))
    if role in ("greenwood_archer", "greenwood_warden"):
        # pointed ears poke out of the hair at the sides of the head
        for name in ("right", "left"):
            x, y, w, h = f[name]
            s.px(x + 3, y + 3, hexc("f0c8a0"), 0)
            s.px(x + 3, y + 2, hexc("e8b890"), 0)
        if role == "greenwood_warden":
            bx, by, bw, bh = s.faces(*make_skins.BODY)["front"]
            for i in range(8):  # vine across the chest
                s.px(bx + i, by + 4 + (i % 3), hexc("3f8a2a"), 0)
    if role == "werewolf":
        # patches on the cloak
        jf = s.faces(*make_skins.JACKET)
        x, y, w, h = jf["back"]
        s.rect(x + 1, y + 3, 3, 3, hexc("8a6a3a"))
        s.rect(x + 5, y + 8, 2, 2, hexc("4a5a30"))
    if role == "road_bandit":
        s.rect(fx, fy + 5, 8, 3, hexc("a02020"))                       # red face scarf
        bx, by, bw, bh = s.faces(*make_skins.BODY)["front"]
        s.rect(bx + 5, by + 8, 2, 2, hexc("c8a040"), 0)                # coin pouch
    if role == "tunnel_goblin":
        for name in ("right", "left"):                                 # big ears
            x, y, w, h = f[name]
            s.rect(x + 2, y + 2, 3, 3, hexc("6a9a3a"), 0)
            s.px(x + 3, y + 3, hexc("4a7a2a"), 0)
        hf = s.faces(*make_skins.HAT)                                  # miner's helmet with a lamp
        for name, (x, y, w, h) in hf.items():
            if name in ("front", "right", "left", "back"):
                s.rect(x, y, w, 2, hexc("8a6a2a"))
        x, y, w, h = hf["front"]
        s.rect(x + 3, y, 2, 2, hexc("fff080"))
    if role == "carrion_ghoul":
        bx, by, bw, bh = s.faces(*make_skins.BODY)["front"]
        for i in range(3):                                             # ribs through the rags
            s.rect(bx + 1, by + 3 + i * 2, 6, 1, hexc("a8a8a2"), 0)
    if role == "grave_knight":
        s.rect(fx + 1, fy + 3, 2, 2, hexc("101010"), 0)                # eye sockets
        s.rect(fx + 5, fy + 3, 2, 2, hexc("101010"), 0)
        s.rect(fx + 2, fy + 6, 4, 1, hexc("6a665a"), 0)                # teeth
        bx, by, bw, bh = s.faces(*make_skins.BODY)["front"]
        for (dx, dy) in ((1, 2), (5, 4), (2, 7), (6, 9)):              # rust
            s.px(bx + dx, by + dy, hexc("a0582a"), 0)
    if role == "bone_caller":
        # a gaunt, bone-pale face under the hood (never a black void): sunken sockets with green pupils,
        # hollow cheeks and a thin mouth in a darker tone of the same skin
        s.rect(fx, fy + 2, 8, 6, hexc("c8c4b8"), 0)
        s.rect(fx + 1, fy + 3, 2, 2, hexc("6a6a70"), 0)
        s.rect(fx + 5, fy + 3, 2, 2, hexc("6a6a70"), 0)
        s.px(fx + 2, fy + 4, hexc("60f060"), 0)
        s.px(fx + 5, fy + 4, hexc("60f060"), 0)
        s.rect(fx + 3, fy + 5, 2, 1, hexc("a8a49a"), 0)                # nose shadow
        s.px(fx + 1, fy + 6, hexc("a8a49a"), 0)                        # hollow cheeks
        s.px(fx + 6, fy + 6, hexc("a8a49a"), 0)
        s.rect(fx + 3, fy + 6, 2, 1, hexc("8a857c"), 0)                # mouth
    if role == "sun_cursed":
        for part in (make_skins.HEAD, make_skins.BODY):                # bandage stripes
            for name, (x, y, w, h) in s.faces(*part).items():
                for yy in range(y + 1, y + h, 3):
                    s.rect(x, yy, w, 1, hexc("b0a480"), 0)
        s.rect(fx + 1, fy + 3, 2, 1, hexc("f08020"), 0)
        s.rect(fx + 5, fy + 3, 2, 1, hexc("f08020"), 0)
    if role == "wailing_banshee":
        s.rect(fx + 3, fy + 5, 2, 3, hexc("202830"), 0)                # mouth open in a scream
    if role == "blizzard_wraith":
        s.rect(fx + 1, fy + 2, 6, 6, hexc("4a5a70"), 0)                # dark face under the snow hood
        s.px(fx + 2, fy + 4, hexc("60c0f8"), 0)
        s.px(fx + 5, fy + 4, hexc("60c0f8"), 0)
    return img


SKIN_PARTS = {  # (u, v, w, h, d) of every box on a 64x64 player skin, base and outer layers
    "head": (0, 0, 8, 8, 8), "hat": (32, 0, 8, 8, 8), "body": (16, 16, 8, 12, 4), "jacket": (16, 32, 8, 12, 4),
    "rarm": (40, 16, 4, 12, 4), "rsleeve": (40, 32, 4, 12, 4), "larm": (32, 48, 4, 12, 4), "lsleeve": (48, 48, 4, 12, 4),
    "rleg": (0, 16, 4, 12, 4), "rpant": (0, 32, 4, 12, 4), "lleg": (16, 48, 4, 12, 4), "lpant": (0, 48, 4, 12, 4),
}


def restyle_skin(img):
    """Takes the per-pixel noise out of a painted skin and shades it like the style guide asks:
    each face's colours are snapped to a few clean tones, then side faces get light at the top and shadow
    at the bottom (legs and arms darker toward the feet and hands), tops lighter, bottoms darker.
    Small deliberate details (eyes, belts, trims) are far from the main tones and survive untouched."""
    import paint as P
    out_img = img.copy()
    for part, (u, v, w, h, d) in SKIN_PARTS.items():
        for fname, (x, y, fw, fh) in faces(u, v, w, h, d).items():
            px = [(xx, yy, img.getpixel((xx, yy))) for yy in range(y, y + fh) for xx in range(x, x + fw)]
            px = [p for p in px if p[2][3] > 0]
            if not px:
                continue
            # greedy clusters: a colour joins the first cluster within 34 (sum of channel differences)
            clusters = []
            for _, _, c in sorted(px, key=lambda p: -sum(p[2][:3])):
                for cl in clusters:
                    if sum(abs(a - b) for a, b in zip(cl[0], c[:3])) < 34:
                        cl[1].append(c)
                        break
                else:
                    clusters.append([c[:3], [c]])
            reps = []
            for cl in clusters:
                n = len(cl[1])
                reps.append((tuple(sum(c[i] for c in cl[1]) // n for i in range(3)), cl[0]))
            for xx, yy, c in px:
                rep = c[:3]
                for avg, seed in reps:
                    if sum(abs(a - b) for a, b in zip(seed, c[:3])) < 34:
                        rep = avg
                        break
                if fname == "top":
                    k = 1
                elif fname == "bottom":
                    k = -2
                else:
                    t = (yy - y) / max(1, fh - 1)
                    k = 1 if (fh >= 8 and t < 0.1 and part in ("head", "hat")) else (-1 if t > 0.8 else 0)
                    if part in ("rleg", "lleg", "rpant", "lpant") and t > 0.6:
                        k = -1
                rr = P.ramp(rep)
                out_img.putpixel((xx, yy), rr[P._clamp(k)][:3] + (c[3],))
    return out_img


def paint_skins():
    done = {}
    for role, spec in SKINS.items():
        img = make_skins.paint(spec)
        img = extra_skin_details(role, img)
        img = restyle_skin(img)
        img.save(out("textures", "entity", "enemy", role + ".png"))
        done[role] = img
    return done


# --------------------------------------------------------------------------- slime skins (vanilla slime model, 64x32)
def faces(u, v, w, h, d):
    return {
        "top": (u + d, v, w, d), "bottom": (u + d + w, v, w, d),
        "east": (u, v + d, d, h), "north": (u + d, v + d, w, h),
        "west": (u + d + w, v + d, d, h), "south": (u + 2 * d + w, v + d, w, h),
    }


def noise_rect(img, rnd, x, y, w, h, c, jitter=0.1, alpha=None):
    for yy in range(y, y + h):
        for xx in range(x, x + w):
            f = 1 + rnd.uniform(-jitter, jitter)
            col = shade(c, f)
            if alpha is not None:
                col = col[:3] + (alpha,)
            img.putpixel((xx, yy), col)


def paint_slime(name, outer, inner, eye, mouth, outer_alpha, seed, cracks=None, bubbles=None, style="jelly",
                specks=None, core_pattern="flat", save=True):
    """Vanilla slime layout (64x32): see-through jelly shell with a lighter glassy rim and a shine,
    a shaded core inside, glowing eyes. style "shale" puts an opaque slate-plate shell over the jelly."""
    import paint as P
    img = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    jr = P.ramp(outer)
    for fname, (x, y, w, h) in faces(0, 0, 8, 8, 8).items():  # outer body
        for yy in range(h):
            for xx in range(w):
                edge = xx in (0, w - 1) or yy in (0, h - 1)
                k = {"top": 1, "bottom": -2}.get(fname, 1 if yy < 2 else 0 if yy < 6 else -1)
                a = outer_alpha
                if edge:
                    k, a = k + 1, min(255, outer_alpha + 60)
                if style == "shale":
                    cell = (xx + (yy // 3) * 2) % 4
                    plate = not (fname == "north" and 2 <= yy <= 5) and P._h(xx // 2, yy // 3, len(fname)) > 0.35
                    if plate:
                        k2 = k + (1 if yy % 3 == 0 else -1 if (yy % 3 == 2 or cell == 3) else 0)
                        img.putpixel((x + xx, y + yy), P.ramp(cracks or (90, 92, 100))[P._clamp(k2)])
                        continue
                img.putpixel((x + xx, y + yy), jr[P._clamp(k)][:3] + (a,))
        if specks:
            for i, (sx, sy) in enumerate(((2, 3), (5, 1), (6, 5), (1, 6), (4, 4))):
                if P._h(sx, sy, len(fname), seed) > 0.4:
                    img.putpixel((x + sx, y + sy), hexc(specks[i % len(specks)])[:3] + (255,))
        if bubbles:
            for bx, by in ((5, 5), (2, 6), (6, 2)):
                if P._h(bx, by, len(fname), seed) > 0.45:
                    img.putpixel((x + bx, y + by), bubbles)
        if fname in ("north", "west", "east", "south", "top") and style != "shale":
            for sx, sy in ((1, 1), (2, 1), (1, 2)):  # glassy shine, top-left
                img.putpixel((x + sx, y + sy), (255, 255, 255, 170))
    cr = P.ramp(inner)
    for fname, (x, y, w, h) in faces(0, 16, 6, 6, 6).items():  # inner core
        for yy in range(h):
            for xx in range(w):
                k = {"top": 1, "bottom": -2}.get(fname, 1 if yy < 2 else 0 if yy < 4 else -1)
                if core_pattern == "glow":
                    k += 1 if 1 <= xx <= 4 and 1 <= yy <= 4 else -1
                elif core_pattern == "pebbles":
                    k += -2 if P._h(xx, yy, seed) > 0.75 else 0
                img.putpixel((x + xx, y + yy), cr[P._clamp(k)])
    er = P.ramp(eye)
    for ox, oy in ((32, 0), (32, 4)):
        for fname, (x, y, w, h) in faces(ox, oy, 2, 2, 2).items():
            for yy in range(h):
                for xx in range(w):
                    img.putpixel((x + xx, y + yy), er[1 if (xx, yy) == (0, 0) else 0])
    for fname, (x, y, w, h) in faces(32, 8, 1, 1, 1).items():  # mouth
        img.putpixel((x, y), tuple(mouth)[:3] + (255,))
    if save:
        img.save(out("textures", "entity", "enemy", name + ".png"))
    return img


def paint_slimes():
    return {
        # Murky swamp jelly with bubbles; dark peat core.
        "bog_slime": paint_slime("bog_slime", hexc("5a8a34"), hexc("3a4a1c"), hexc("e8f070"), hexc("1a2a0a"), 150, 1,
                                 bubbles=(190, 230, 120, 220), specks=("2a3a12", "8a6a3a"), core_pattern="pebbles"),
        # Near-black violet jelly full of star specks, glowing violet core and eyes.
        "gloom_slime": paint_slime("gloom_slime", hexc("2a1838"), hexc("9040d8"), hexc("e090ff"), hexc("12081a"), 215, 2,
                                   specks=("c080ff", "ffffff", "8040c0"), core_pattern="glow"),
        # Slate plates over dark jelly, with an ember-amber core glowing through the gaps.
        "shale_slime": paint_slime("shale_slime", hexc("3a3c46"), hexc("f09a30"), hexc("ffc850"), hexc("1a1a20"), 190, 3,
                                   style="shale", cracks=(104, 106, 116), core_pattern="glow"),
        # Honey-gold desert jelly with pebbles inside.
        "sand_slime": paint_slime("sand_slime", hexc("e0b860"), hexc("a8865a"), hexc("5a3a1a"), hexc("5a3a1a"), 170, 4,
                                  specks=("f8e8b0", "8a6a42"), core_pattern="pebbles"),
    }


class Geo:
    """Builds a Bedrock/GeckoLib model with box UV and paints its texture.
    Model units are pixels (16 = one block). The front of the model faces north (-z)."""

    def __init__(self, name, tw, th, seed):
        self.name = name
        self.tw, self.th = tw, th
        self.bones = []
        self.by_name = {}
        self.img = Image.new("RGBA", (tw, th), (0, 0, 0, 0))
        self.rnd = random.Random(seed)
        self.cur_x, self.cur_y, self.row_h = 0, 0, 0

    def bone(self, name, pivot, parent=None, rotation=None):
        b = {"name": name, "pivot": list(pivot), "cubes": []}
        if parent:
            b["parent"] = parent
        if rotation:
            b["rotation"] = list(rotation)
        self.bones.append(b)
        self.by_name[name] = b
        return name

    def _alloc(self, w, h, d):
        bw, bh = 2 * (w + d), h + d
        if self.cur_x + bw > self.tw:
            self.cur_x, self.cur_y, self.row_h = 0, self.cur_y + self.row_h, 0
        if self.cur_y + bh > self.th:
            raise SystemExit(f"{self.name}: texture too small")
        u, v = self.cur_x, self.cur_y
        self.cur_x += bw
        self.row_h = max(self.row_h, bh)
        return u, v

    def cube(self, bone, origin, size, paint, inflate=0):
        w, h, d = size
        u, v = self._alloc(w, h, d)
        c = {"origin": list(origin), "size": list(size), "uv": [u, v]}
        if inflate:
            c["inflate"] = inflate
        self.by_name[bone]["cubes"].append(c)
        paint(self, faces(u, v, w, h, d))

    def fill(self, rect, c, jitter=0.1):
        """Smooth fill shaded from light (top rows) to dark (bottom rows) on a hue-shifted ramp.
        jitter > 0 adds a calm, structured strand texture instead of per-pixel noise."""
        import paint as P
        x, y, w, h = rect
        rp = P.ramp(c)
        for yy in range(h):
            t = yy / max(1, h - 1)
            base = 1 if (h >= 6 and t < 0.15) else (-1 if (h >= 3 and t > 0.75) else 0)
            for xx in range(w):
                k = base
                if jitter >= 0.08:
                    seg = int(P._h(x + xx, 7) * 5)
                    if (yy + seg) % 5 == 0:
                        k -= 1
                col = rp[P._clamp(k)]
                self.img.putpixel((x + xx, y + yy), col[:3] + ((c[3] if len(c) > 3 else 255),))

    def speckle(self, rect, c, n):
        """Deterministic short strokes (two pixels, vertical) instead of random single-pixel noise."""
        import paint as P
        x, y, w, h = rect
        for i in range(max(1, n // 2)):
            px = x + int(P._h(i, x, y, 1) * w)
            py = y + int(P._h(i, x, y, 2) * max(1, h - 1))
            for dy in (0, 1):
                if py + dy < y + h:
                    self.img.putpixel((px, py + dy), tuple(c[:3]) + (255,))

    def write(self, anims):
        geo = {
            "format_version": "1.12.0",
            "minecraft:geometry": [{
                "description": {
                    "identifier": "geometry." + self.name,
                    "texture_width": self.tw, "texture_height": self.th,
                    "visible_bounds_width": 4, "visible_bounds_height": 4, "visible_bounds_offset": [0, 1.5, 0],
                },
                "bones": self.bones,
            }],
        }
        with open(out("geo", "entity", self.name + ".geo.json"), "w") as f:
            json.dump(geo, f, indent=1)
        with open(out("animations", "entity", self.name + ".animation.json"), "w") as f:
            json.dump({"format_version": "1.8.0", "animations": anims}, f, indent=1)
        self.img.save(out("textures", "entity", self.name + ".png"))


def keyframes(length, steps, fn):
    """Samples fn(t) -> [x, y, z] into keyframes over one loop."""
    return {f"{length * i / steps:.4f}": [round(v, 2) for v in fn(length * i / steps)] for i in range(steps + 1)}


def swing(length, amp, phase=0.0, axis=0, base=(0, 0, 0)):
    def fn(t):
        a = amp * math.sin(2 * math.pi * t / length + phase)
        r = list(base)
        r[axis] += a
        return r
    return keyframes(length, 8, fn)


def make_troll(name="mossback_troll", stone_c="7a8070", stone_d="5a6052", moss_c="4a7a2a", moss_l="6a9a3a", grimtooth=False, seed=11,
               decor="mushrooms", belly="8a8e7a", eye="f0a020"):
    """Mossback Troll: grey stone-skinned troll, tusks, amber eyes, moss and red mushrooms on its back.
    Grimtooth (rare boss) reuses it: river-weed green, barnacles, a broken tusk and a rusty toll chest."""
    g = Geo(name, 256 if grimtooth or decor == "crystals" else 128, 128, seed)
    STONE = hexc(stone_c)
    STONE_D = hexc(stone_d)
    MOSS = hexc(moss_c)
    MOSS_L = hexc(moss_l)

    import paint as P
    stone_skin = P.mat(stone_c, "plates", cell=9, cell_h=7, seed=seed, soft=True)
    moss_fur = P.mat(moss_c, "fur", seed=seed)

    def stone(geo, f):
        stone_skin(geo, f)

    def mossy(geo, f):
        moss_fur(geo, f)

    def torso(geo, f):
        stone(geo, f)
        x, y, w, h = f["top"]
        geo.fill(f["top"], MOSS, 0.15)
        geo.speckle(f["top"], MOSS_L, w * h // 3)
        for name in ("south", "east", "west"):  # moss creeping down the back and sides
            x, y, w, h = f[name]
            geo.fill((x, y, w, max(2, h // 3)), MOSS, 0.15)
            geo.speckle((x, y, w, max(2, h // 2)), MOSS_L, w * h // 8)
        x, y, w, h = f["north"]  # lighter belly
        geo.fill((x + 3, y + 3, w - 6, h - 5), hexc(belly), 0.1)

    def head_p(geo, f):
        stone(geo, f)
        x, y, w, h = f["north"]
        geo.fill((x, y, w, 2), STONE_D, 0.05)                 # heavy brow
        for ex in (x + 2, x + w - 4):                          # amber eyes
            geo.fill((ex, y + 3, 2, 1), hexc(eye), 0)
            geo.img.putpixel((ex + 1, y + 3), hexc("4a2a08"))
        geo.fill((x + w // 2 - 1, y + 4, 2, 2), hexc("6a705e"), 0.05)  # nose
        geo.fill(f["top"], MOSS, 0.15)

    def jaw(geo, f):
        stone(geo, f)
        x, y, w, h = f["north"]
        geo.fill((x + 1, y, w - 2, 1), hexc("3a2a22"), 0)

    def tusk(geo, f):
        for r in f.values():
            geo.fill(r, hexc("e8e0c8"), 0.05)

    def cap(geo, f):
        for r in f.values():
            geo.fill(r, hexc("c02020"), 0.08)
        geo.speckle(f["top"], hexc("f4f4f4"), 2)
        for name in ("north", "south", "east", "west"):
            geo.speckle(f[name], hexc("f4f4f4"), 1)

    def stem(geo, f):
        for r in f.values():
            geo.fill(r, hexc("e8dcc0"), 0.05)

    def grass(geo, f):
        for name, r in f.items():
            geo.fill(r, MOSS_L if name == "top" else MOSS, 0.2)

    def chest_box(geo, f):  # rusty iron toll chest
        for name, r in f.items():
            geo.fill(r, hexc("7a4a2a"), 0.12)
            geo.speckle(r, hexc("a0582a"), r[2] * r[3] // 3)
        x, y, w, h = f["north"]
        geo.fill((x, y + h // 2, w, 1), hexc("5a5a5a"), 0.05)
        geo.fill((x + w // 2 - 1, y + h // 2 - 1, 2, 2), hexc("c8a040"), 0)

    def chain(geo, f):
        for r in f.values():
            geo.fill(r, hexc("6a6a6a"), 0.2)

    def barnacle(geo, f):
        for r in f.values():
            geo.fill(r, hexc("d8d0c0"), 0.1)
            geo.speckle(r, hexc("8a8070"), 2)

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 14, 0), root)
    g.cube(body, (-10, 13, -6), (20, 19, 13), torso)
    g.cube(body, (-9, 31, -3), (18, 4, 11), mossy)                    # mossy hump
    g.cube(body, (-6, 35, -1), (5, 2, 6), grass)                       # grass tufts / river weed
    g.cube(body, (2, 35, 1), (4, 1, 5), grass)
    def ice(geo, f):
        for name, r in f.items():
            geo.fill(r, hexc("e8f4ff") if name == "top" else hexc("b8d8f0"), 0.1)

    if decor == "icicles":                                             # frost troll: ice spikes on the back
        for ix, iz, ih in ((-6, 2, 5), (-1, 4, 7), (4, 2, 5), (-4, 6, 4), (2, 7, 4)):
            g.cube(body, (ix, 35, iz), (2, ih, 2), ice)
    def crystal(geo, f):
        for name, r in f.items():
            geo.fill(r, hexc("c8e8ff") if name == "top" else hexc("8ab8f0"), 0.1)
            geo.speckle(r, hexc("b080f0"), max(1, r[2] * r[3] // 3))

    if decor == "crystals":                                            # crystal golem: crystals out of shoulders and back
        shard = P.detail(P.mat("9ac8f0", "flat"), ("north", 1, 0, "f0faff"), ("north", 1, 1, "d0ecff"), ("top", 1, 1, "ffffff"))
        shard2 = P.detail(P.mat("b890f0", "flat"), ("north", 1, 0, "f4ecff"), ("north", 1, 1, "dcc8ff"), ("top", 1, 1, "ffffff"))
        for i, (cx, cz, ch, rx, rz) in enumerate(((-8, -2, 7, -10, 25), (5, -1, 8, 5, -20), (-3, 3, 10, 15, 5), (2, 6, 6, 25, -10),
                                                  (-7, 6, 5, 20, 30), (7, 4, 4, 10, -35), (-1, -3, 5, -20, 0))):
            cb = g.bone(f"crystal{i}", (cx + 1.5, 34, cz + 1.5), body, rotation=(rx, 0, rz))
            g.cube(cb, (cx, 33, cz), (3, ch, 3), shard if i % 2 == 0 else shard2)
    if decor == "mushrooms" and not grimtooth:
        g.cube(body, (-4, 35, 3), (1, 2, 1), stem)                     # mushrooms
        g.cube(body, (-5, 37, 2), (3, 1, 3), cap)
        g.cube(body, (4, 36, -1), (1, 2, 1), stem)
        g.cube(body, (3, 38, -2), (3, 1, 3), cap)
        g.cube(body, (-8, 32, 6), (1, 2, 1), stem)
        g.cube(body, (-9, 34, 5), (3, 1, 3), cap)
    head = g.bone("head", (0, 28, -6), body)
    g.cube(head, (-5, 24, -15), (10, 9, 9), head_p)
    g.cube(head, (-5, 21, -15), (10, 3, 8), jaw)
    g.cube(head, (-4, 23, -16), (1, 4, 1), tusk)
    if grimtooth:
        g.cube(head, (3, 25, -16), (1, 2, 1), tusk)                    # broken tusk
        g.cube(body, (-5, 20, -9), (10, 7, 3), chest_box)              # toll chest on the chest
        g.cube(body, (-8, 27, -7), (16, 1, 1), chain)
        for bx, by, bz in ((-9, 30, 2), (6, 31, -2), (-3, 32, 5), (8, 28, 4)):
            g.cube(body, (bx, by, bz), (2, 1, 2), barnacle)
    else:
        g.cube(head, (3, 23, -16), (1, 4, 1), tusk)
    rarm = g.bone("right_arm", (-10, 30, -1), body)
    g.cube(rarm, (-16, 7, -4), (6, 24, 7), stone)
    g.cube(rarm, (-16, 26, -4), (6, 5, 7), mossy, 0.3)
    larm = g.bone("left_arm", (10, 30, -1), body)
    g.cube(larm, (10, 7, -4), (6, 24, 7), stone)
    g.cube(larm, (10, 26, -4), (6, 5, 7), mossy, 0.3)
    rleg = g.bone("right_leg", (-5, 14, 0), root)
    g.cube(rleg, (-9, 0, -4), (7, 14, 8), stone)
    lleg = g.bone("left_leg", (5, 14, 0), root)
    g.cube(lleg, (2, 0, -4), (7, 14, 8), stone)

    anims = {
        "idle": {"loop": True, "animation_length": 3.0, "bones": {
            "body": {"rotation": swing(3.0, 2, 0, 0, (6, 0, 0))},
            "right_arm": {"rotation": swing(3.0, 3, 0.5, 2, (0, 0, 4))},
            "left_arm": {"rotation": swing(3.0, -3, 0.5, 2, (0, 0, -4))},
        }},
        "walk": {"loop": True, "animation_length": 1.6, "bones": {
            "body": {"rotation": swing(1.6, 4, 0, 2, (10, 0, 0))},
            "right_leg": {"rotation": swing(1.6, 28)},
            "left_leg": {"rotation": swing(1.6, -28)},
            "right_arm": {"rotation": swing(1.6, -24)},
            "left_arm": {"rotation": swing(1.6, 24)},
        }},
        "attack": {"loop": False, "animation_length": 0.7, "bones": {
            "right_arm": {"rotation": {"0.0": [0, 0, 0], "0.25": [-150, 10, 0], "0.45": [-20, 0, 0], "0.7": [0, 0, 0]}},
            "left_arm": {"rotation": {"0.0": [0, 0, 0], "0.25": [-150, -10, 0], "0.45": [-20, 0, 0], "0.7": [0, 0, 0]}},
            "body": {"rotation": {"0.0": [6, 0, 0], "0.25": [-10, 0, 0], "0.45": [25, 0, 0], "0.7": [6, 0, 0]}},
        }},
        # curled up into a mossy mound
        "sleep": {"loop": True, "animation_length": 4.0, "bones": {
            "root": {"position": {"0.0": [0, -12, 0]}},
            "body": {"rotation": swing(4.0, 2, 0, 0, (62, 0, 0))},
            "head": {"rotation": {"0.0": [-30, 0, 0]}},
            "right_arm": {"rotation": {"0.0": [-20, 0, 25]}},
            "left_arm": {"rotation": {"0.0": [-20, 0, -25]}},
            "right_leg": {"rotation": {"0.0": [-85, 15, 0]}},
            "left_leg": {"rotation": {"0.0": [-85, -15, 0]}},
        }},
    }
    g.write(anims)
    return g.img


def make_werewolf(name="werewolf_beast", fur="7a7a7a", fur_d="4e4e50", fur_l="a8a8a4", cloak="6a4a2a", eyes="f0d020", seed=21):
    """Werewolf at night: grey, yellow-eyed wolf-beast in cloak scraps. The Pale Alpha reuses it in silver-white."""
    g = Geo(name, 128, 64, seed)
    FUR = hexc(fur)
    FUR_D = hexc(fur_d)
    FUR_L = hexc(fur_l)
    CLOAK = hexc(cloak) if cloak else None

    import paint as P
    fur_paint = P.mat(fur, "fur", seed=seed)

    def fur(geo, f):  # noqa: F811  (the colour string above is only needed for the ramp)
        fur_paint(geo, f)

    def chest(geo, f):
        fur(geo, f)
        x, y, w, h = f["north"]
        geo.fill((x + 2, y + 1, w - 4, h - 4), FUR_L, 0.12)
        if CLOAK:
            x, y, w, h = f["south"]  # cloak scraps on the back
            geo.fill((x, y, w, h - 3), CLOAK, 0.12)
            for i in range(0, w, 3):
                geo.fill((x + i, y + h - 3, 2, 2), CLOAK, 0.1)
            x, y, w, h = f["north"]  # strap across the chest
            for i in range(min(w, h)):
                geo.img.putpixel((x + i, y + i), hexc("3a2a1e"))
        else:
            x, y, w, h = f["north"]  # old scars across the chest
            for i in range(2, min(w, h) - 2):
                geo.img.putpixel((x + i, y + i), hexc("b07a7a"))

    def head_p(geo, f):
        fur(geo, f)
        x, y, w, h = f["north"]
        for ex in (x + 1, x + w - 3):
            geo.fill((ex, y + 2, 2, 1), hexc(eyes), 0)
            geo.img.putpixel((ex + (1 if ex == x + 1 else 0), y + 2), hexc("3a2a08"))
        geo.fill((x, y + 1, w, 1), FUR_D, 0.05)

    def snout(geo, f):
        fur(geo, f)
        x, y, w, h = f["north"]
        geo.fill((x + 1, y, w - 2, 1), hexc("1a1a1a"), 0)          # nose
        geo.fill((x, y + h - 1, w, 1), hexc("f0f0e0"), 0)          # teeth
        geo.fill(f["bottom"], hexc("8a2a2a"), 0.1)

    def ear(geo, f):
        fur(geo, f)
        geo.fill(f["north"], hexc("a06a6a"), 0.1)

    def claw(geo, f):
        for r in f.values():
            geo.fill(r, hexc("2a2a2a"), 0.05)

    root = g.bone("root", (0, 0, 0))
    body = g.bone("body", (0, 17, 0), root, rotation=(18, 0, 0))
    g.cube(body, (-5, 17, -3), (10, 13, 6), chest)
    g.cube(body, (-6, 25, -4), (12, 6, 8), fur, 0.1)                # shaggy shoulders
    head = g.bone("head", (0, 30, -2), body)
    g.cube(head, (-4, 29, -8), (8, 7, 7), head_p)
    g.cube(head, (-2, 29, -12), (4, 4, 4), snout)
    g.cube(head, (-4, 35, -4), (2, 3, 1), ear)
    g.cube(head, (2, 35, -4), (2, 3, 1), ear)
    rarm = g.bone("right_arm", (-5, 28, 0), body)
    g.cube(rarm, (-9, 13, -2), (4, 15, 4), fur)
    g.cube(rarm, (-9, 11, -3), (4, 2, 1), claw)
    larm = g.bone("left_arm", (5, 28, 0), body)
    g.cube(larm, (5, 13, -2), (4, 15, 4), fur)
    g.cube(larm, (5, 11, -3), (4, 2, 1), claw)
    rleg = g.bone("right_leg", (-2.5, 17, 0), root)
    g.cube(rleg, (-5, 0, -2), (4, 17, 4), fur)
    g.cube(rleg, (-5, 0, -4), (4, 2, 2), claw)
    lleg = g.bone("left_leg", (2.5, 17, 0), root)
    g.cube(lleg, (1, 0, -2), (4, 17, 4), fur)
    g.cube(lleg, (1, 0, -4), (4, 2, 2), claw)
    tail = g.bone("tail", (0, 17, 3), root, rotation=(-35, 0, 0))
    g.cube(tail, (-1, 16, 3), (3, 3, 10), fur)

    anims = {
        "idle": {"loop": True, "animation_length": 2.0, "bones": {
            "body": {"rotation": swing(2.0, 2)},
            "tail": {"rotation": swing(2.0, 12, 0, 1)},
            "right_arm": {"rotation": swing(2.0, 4, 0.7)},
            "left_arm": {"rotation": swing(2.0, -4, 0.7)},
        }},
        "walk": {"loop": True, "animation_length": 0.8, "bones": {
            "right_leg": {"rotation": swing(0.8, 35)},
            "left_leg": {"rotation": swing(0.8, -35)},
            "right_arm": {"rotation": swing(0.8, -30)},
            "left_arm": {"rotation": swing(0.8, 30)},
            "tail": {"rotation": swing(0.8, 15, 0, 1)},
            "body": {"rotation": swing(0.8, 3, 0, 2)},
        }},
        "attack": {"loop": False, "animation_length": 0.5, "bones": {
            "right_arm": {"rotation": {"0.0": [0, 0, 0], "0.15": [-120, 0, 20], "0.3": [-30, 0, -10], "0.5": [0, 0, 0]}},
            "left_arm": {"rotation": {"0.0": [0, 0, 0], "0.2": [-120, 0, -20], "0.35": [-30, 0, 10], "0.5": [0, 0, 0]}},
            "head": {"rotation": {"0.0": [0, 0, 0], "0.2": [-20, 0, 0], "0.5": [0, 0, 0]}},
        }},
    }
    g.write(anims)
    return g.img


# --------------------------------------------------------------------------- item icons (16x16)
def icon(name, draw_fn, seed):
    rnd = random.Random(seed)
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    draw_fn(img, d, rnd)
    img.save(out("textures", "item", name + ".png"))
    return img


def outline(img, c=(30, 24, 20, 255)):
    """Adds a dark 1px outline around the shape, like vanilla items."""
    src = img.copy()
    w, h = src.size
    for y in range(h):
        for x in range(w):
            if src.getpixel((x, y))[3] == 0:
                for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    nx, ny = x + dx, y + dy
                    if 0 <= nx < w and 0 <= ny < h and src.getpixel((nx, ny))[3] > 0:
                        img.putpixel((x, y), c)
                        break


def speck(img, rnd, c, n, box=(2, 2, 14, 14)):
    for _ in range(n):
        x, y = rnd.randrange(box[0], box[2]), rnd.randrange(box[1], box[3])
        if img.getpixel((x, y))[3] > 0:
            img.putpixel((x, y), c)


def blob(color, hi, lo, n=10):
    def fn(img, d, rnd):
        d.ellipse((3, 5, 12, 13), fill=color)
        d.ellipse((5, 3, 10, 8), fill=color)
        speck(img, rnd, lo, n)
        d.point([(5, 5), (6, 5), (5, 6)], fill=hi)
        outline(img)
    return fn


def vial(liquid, glass=(200, 220, 230, 255)):
    def fn(img, d, rnd):
        d.rectangle((6, 2, 9, 3), fill=(120, 80, 50, 255))           # cork
        d.rectangle((6, 4, 9, 6), fill=glass)                        # neck
        d.ellipse((3, 6, 12, 14), fill=glass)
        d.ellipse((4, 8, 11, 13), fill=liquid)
        d.point([(5, 8), (5, 9)], fill=(255, 255, 255, 255))
        outline(img)
    return fn


def hide(color, spots):
    def fn(img, d, rnd):
        d.polygon([(2, 4), (6, 2), (10, 3), (14, 2), (13, 8), (14, 13), (9, 12), (5, 14), (2, 12), (3, 8)], fill=color)
        speck(img, rnd, spots, 14)
        outline(img)
    return fn


def fang(color, tip):
    def fn(img, d, rnd):
        d.polygon([(5, 2), (11, 2), (10, 7), (8, 14), (6, 8)], fill=color)
        d.line([(8, 11), (8, 14)], fill=tip)
        d.line([(6, 3), (6, 6)], fill=(255, 255, 255, 255))
        outline(img)
    return fn


def key(img, d, rnd):
    gold, dark = (220, 180, 60, 255), (150, 110, 30, 255)
    d.ellipse((2, 2, 7, 7), outline=gold, width=2)
    d.line([(6, 6), (13, 13)], fill=gold, width=2)
    d.line([(11, 13), (11, 10)], fill=dark)
    d.line([(13, 11), (10, 11)], fill=dark)
    outline(img)


def signet(img, d, rnd):
    d.ellipse((3, 5, 12, 14), outline=(200, 200, 210, 255), width=2)
    d.rectangle((6, 2, 9, 6), fill=(200, 200, 210, 255))
    d.rectangle((7, 3, 8, 5), fill=(190, 20, 30, 255))
    outline(img)


def feather(img, d, rnd):
    d.line([(3, 13), (12, 3)], fill=(220, 210, 180, 255))
    d.polygon([(5, 9), (11, 2), (13, 4), (7, 11)], fill=(70, 130, 50, 255))
    d.line([(4, 12), (12, 3)], fill=(230, 220, 190, 255))
    speck(img, rnd, (110, 170, 70, 255), 6)
    outline(img)


def bark(img, d, rnd):
    d.rectangle((3, 2, 12, 13), fill=(110, 75, 40, 255))
    for x in (5, 8, 11):
        d.line([(x, 2), (x - 1, 13)], fill=(80, 52, 28, 255))
    d.line([(3, 7), (12, 6)], fill=(210, 170, 60, 255))
    speck(img, rnd, (80, 140, 50, 255), 5)
    outline(img)


def silk(img, d, rnd):
    d.polygon([(2, 4), (13, 2), (14, 10), (4, 14)], fill=(90, 50, 120, 255))
    for i in range(3):
        d.line([(3 + i * 3, 5), (6 + i * 3, 13)], fill=(120, 80, 160, 255))
    outline(img)


def make_icons():
    return {
        "elven_fletching": icon("elven_fletching", feather, 1),
        "warden_bark": icon("warden_bark", bark, 2),
        "troll_hide": icon("troll_hide", hide((110, 120, 100, 255), (70, 110, 40, 255)), 3),
        "troll_tooth": icon("troll_tooth", fang((232, 224, 200, 255), (180, 170, 140, 255)), 4),
        "bog_jelly": icon("bog_jelly", blob((90, 130, 40, 220), (170, 210, 110, 255), (60, 90, 25, 230)), 5),
        "shale_gel": icon("shale_gel", blob((130, 130, 130, 255), (200, 200, 200, 255), (80, 80, 80, 255)), 6),
        "gloom_gel": icon("gloom_gel", blob((26, 20, 32, 255), (176, 64, 240, 255), (60, 30, 80, 255), 4), 7),
        "tainted_blood": icon("tainted_blood", vial((90, 20, 30, 255)), 8),
        "manor_key": icon("manor_key", key, 9),
        "blood_vial": icon("blood_vial", vial((200, 20, 30, 255)), 10),
        "nobles_signet": icon("nobles_signet", signet, 11),
        "wolf_pelt": icon("wolf_pelt", hide((122, 122, 122, 255), (80, 80, 82, 255)), 12),
        "moonfang": icon("moonfang", fang((220, 230, 245, 255), (120, 160, 230, 255)), 13),
        "dusk_silk": icon("dusk_silk", silk, 14),
        # batch 2
        "crone_brew": icon("crone_brew", vial((140, 60, 190, 255)), 15),
        "grave_iron": icon("grave_iron", blob((120, 90, 70, 255), (170, 140, 110, 255), (80, 60, 45, 255)), 16),
        "necrotic_bone": icon("necrotic_bone", fang((220, 230, 200, 255), (90, 200, 90, 255)), 17),
        "cursed_wrap": icon("cursed_wrap", hide((216, 204, 170, 255), (176, 164, 128, 255)), 18),
        "banshee_veil": icon("banshee_veil", silk, 19),
        "frost_shard": icon("frost_shard", fang((200, 230, 250, 255), (120, 190, 240, 255)), 20),
        "sand_gel": icon("sand_gel", blob((216, 192, 120, 255), (240, 224, 170, 255), (160, 130, 70, 255)), 21),
        "goblin_trinket": icon("goblin_trinket", signet, 22),
        "thorn_hide": icon("thorn_hide", hide((90, 58, 38, 255), (120, 90, 58, 255)), 23),
        "scorpion_stinger": icon("scorpion_stinger", fang((90, 42, 106, 255), (200, 170, 110, 255)), 24),
        "golem_crystal": icon("golem_crystal", blob((138, 184, 240, 255), (200, 232, 255, 255), (176, 128, 240, 255)), 25),
        "wisp_essence": icon("wisp_essence", vial((128, 224, 192, 255)), 26),
        "harpy_feather": icon("harpy_feather", fang((122, 106, 88, 255), (74, 62, 48, 255)), 27),
        "burrower_fang": icon("burrower_fang", fang((240, 232, 208, 255), (200, 168, 104, 255)), 28),
    }


def make_bleeding_icon():
    img = Image.new("RGBA", (18, 18), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.polygon([(9, 2), (14, 10), (12, 15), (6, 15), (4, 10)], fill=(170, 10, 20, 255))
    d.point([(7, 10), (7, 11), (8, 9)], fill=(255, 120, 120, 255))
    outline(img)
    img.save(out("textures", "mob_effect", "bleeding.png"))
    return img


# --------------------------------------------------------------------------- rare bosses and secret items
CONCEPT = os.environ.get("KINGDOM_CONCEPT_DIR", "/mnt/project-files/enemies/concept")


def paint_boss_skins():
    done = {}
    # Ilvrae, the Dusk Matriarch: ash-grey skin, long white hair, obsidian crown, violet and black robes.
    ispec = dict(name="ilvrae", skin="9a9aa4", hair="ececf0", eyes="e02040", long_hair=True, fringe=2,
                 top="3a2450", trim="b080f0", sleeve="1a1420", legs="3a2450", boots="141018", robe=True, cuffs=True)
    img = make_skins.paint(ispec)
    s2 = make_skins.Skin("ilvrae-x")
    s2.img = img
    hf = s2.faces(*make_skins.HAT)
    for name in ("front", "right", "left", "back"):                    # spiked obsidian crown
        x, y, w, h = hf[name]
        for i in range(0, w, 2):
            s2.rect(x + i, y, 1, 2, hexc("1a1420"), 0)
        s2.rect(x, y + 2, w, 1, hexc("2a1a3a"), 0)
    x, y, w, h = hf["front"]
    s2.px(x + 3, y + 2, hexc("b080f0"), 0)
    s2.px(x + 4, y + 2, hexc("b080f0"), 0)
    img = restyle_skin(img)
    img.save(out("textures", "entity", "enemy", "ilvrae.png"))
    done["ilvrae"] = img
    # The Crimson Countess: black hair, tiara, red and black ballgown (her mirror copies use the same skin).
    spec = dict(name="countess", skin="ece4e0", hair="141418", eyes="c01818", long_hair=True, fringe=2,
                top="8a1a22", trim="1a1a1a", sleeve="1a1a1a", legs="8a1a22", boots="101014", robe=True,
                cuffs=True, cape=None)
    img = make_skins.paint(spec)
    s = make_skins.Skin("countess-x")
    s.img = img
    hf = s.faces(*make_skins.HAT)
    x, y, w, h = hf["front"]
    for i in range(0, 8, 2):  # silver tiara
        s.px(x + i, y + 1, hexc("d8d8e0"), 0)
    s.px(x + 3, y, hexc("c01818"), 0)
    s.px(x + 4, y, hexc("d8d8e0"), 0)
    bx, by, bw, bh = s.faces(*make_skins.BODY)["front"]
    for i in range(0, 8, 2):  # black lace bodice
        s.rect(bx + i, by + 2, 1, 5, hexc("1a1a1a"))
    s.rect(bx + 2, by, 4, 2, hexc("ece4e0"))
    for leg in (make_skins.RLEG, make_skins.LLEG):  # gown layers
        s.band(*leg, 4, 5, hexc("1a1a1a"))
        s.band(*leg, 9, 10, hexc("1a1a1a"))
    img = restyle_skin(img)
    img.save(out("textures", "entity", "enemy", "crimson_countess.png"))
    done["crimson_countess"] = img
    # Mother Gloam: towering see-through green slime with bones and little slimes floating inside.
    gloam = paint_slime("mother_gloam", hexc("3e8a2a"), hexc("2a5a1a"), hexc("d8f0a0"), hexc("10200a"), 150, 51,
                        bubbles=(140, 200, 90, 180))
    rnd = random.Random(52)
    for fc in faces(0, 16, 6, 6, 6).values():  # bones and small slimes inside
        x, y, w, h = fc
        for _ in range(2):
            px_, py_ = rnd.randrange(x, x + w), rnd.randrange(y, y + h)
            gloam.putpixel((px_, py_), (230, 225, 210, 255))
        gloam.putpixel((rnd.randrange(x, x + w), rnd.randrange(y, y + h)), (120, 200, 80, 255))
    for fc in (faces(0, 0, 8, 8, 8)["top"],):  # rotten wood and lily crown on top
        x, y, w, h = fc
        for i in range(w):
            gloam.putpixel((x + i, y), (90, 60, 30, 255))
            gloam.putpixel((x + i, y + h - 1), (90, 60, 30, 255))
        gloam.putpixel((x + 2, y + 3), (240, 240, 240, 255))
        gloam.putpixel((x + 5, y + 4), (240, 180, 200, 255))
    gloam.save(out("textures", "entity", "enemy", "mother_gloam.png"))
    return done


SECRET_ITEMS = ["tollbreaker_maul", "gelheart_chestplate", "crimson_kiss", "moonhide_hood", "hollowhorn",
                "veilstep_boots", "wyrmscale_shield"]
SECRET_CENTERS = [133, 316, 497, 678, 860, 1041, 1223]  # x of each frame on the half-size sheet


def _key_icon(crop, rule):
    px = crop.load()
    w, h = crop.size
    for yy in range(h):
        for xx in range(w):
            r, g, b, a = px[xx, yy]
            if rule(r, g, b, xx, yy):
                px[xx, yy] = (0, 0, 0, 0)
    small = crop.resize((32, 32), Image.LANCZOS)
    sp = small.load()
    for yy in range(32):
        for xx in range(32):
            r, g, b, a = sp[xx, yy]
            sp[xx, yy] = (r, g, b, 255 if a > 120 else 0)
    return small


def _radial_key(crop):
    """Removes a radial glow background: per ring, the darker-quartile colour is the background."""
    import collections
    rgb = crop.convert("RGB")
    px = rgb.load()
    w, h = rgb.size
    rings = collections.defaultdict(list)
    for yy in range(0, h, 2):
        for xx in range(0, w, 2):
            rings[int(math.hypot(xx - w / 2, yy - h / 2) / 8)].append(px[xx, yy])
    med = {d: sorted(v, key=sum)[len(v) // 4] for d, v in rings.items()}
    outi = Image.new("RGBA", (w, h))
    op = outi.load()
    for yy in range(h):
        for xx in range(w):
            p = px[xx, yy]
            bg = med[int(math.hypot(xx - w / 2, yy - h / 2) / 8)]
            op[xx, yy] = p + ((255,) if math.dist(p, bg) > 60 else (0,))
    from PIL import ImageFilter
    return _key_icon(outi.filter(ImageFilter.ModeFilter(5)), lambda r, g, b, x, y: False)


def make_secret_items():
    """32x32 icons cut from the Gemini item sheet, plus armour layers. Skips icons if the sheet isn't here."""
    done = {}
    sheet_path = os.path.join(CONCEPT, "secret-items.png")
    if os.path.exists(sheet_path):
        sheet = Image.open(sheet_path).convert("RGBA")
        for name, cx in zip(SECRET_ITEMS, SECRET_CENTERS):
            if name in ("veilstep_boots", "wyrmscale_shield"):
                continue  # hand-painted below (the sheet's versions don't key out cleanly)
            x, y, h = cx * 2, 760, 118
            crop = sheet.crop((x - h, y - h, x + h, y + h))
            if name == "tollbreaker_maul":
                img = _key_icon(crop, lambda r, g, b, xx, yy: max(r, g, b) < 75 or (b > r + 25 and max(r, g, b) < 120)
                                or (b > r + 30 and g > r + 15 and max(r, g, b) - min(r, g, b) > 40 and not (90 <= xx < 200 and 40 <= yy < 140)))
            elif name in ("crimson_kiss", "moonhide_hood", "hollowhorn"):
                img = _radial_key(crop)
            else:
                img = _key_icon(crop, lambda r, g, b, xx, yy: max(r, g, b) < 70 or (max(r, g, b) - min(r, g, b) < 28 and max(r, g, b) < 110))
            img.save(out("textures", "item", name + ".png"))
            done[name] = img
    # Armour worn on the player: Gelheart (chest + arms, layer 1) and Moonhide (head, layer 1).
    rnd = random.Random(61)
    gel = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    for box in ((16, 16, 8, 12, 4), (40, 16, 4, 12, 4)):
        for name, fc in faces(*box).items():
            noise_rect(gel, rnd, *fc, hexc("4ab83a"), 0.15, 235)
            x, y, w, h = fc
            for _ in range(w * h // 6):
                gel.putpixel((rnd.randrange(x, x + w), rnd.randrange(y, y + h)), (150, 230, 110, 235))
    gel.save(out("textures", "models", "armor", "gelheart_layer_1.png"))
    hood = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    for name, fc in faces(0, 0, 8, 8, 8).items():
        noise_rect(hood, rnd, *fc, hexc("c8ccd0"), 0.15)
    x, y, w, h = faces(0, 0, 8, 8, 8)["north"]
    noise_rect(hood, rnd, x + 1, y + 2, 6, 6, hexc("c8ccd0"), 0.1)
    for xx in range(x + 1, x + 7):  # open face under the wolf's jaw
        for yy in range(y + 3, y + 8):
            hood.putpixel((xx, yy), (0, 0, 0, 0))
    for xx in (x + 1, x + 2, x + 5, x + 6):  # fangs over the brow
        hood.putpixel((xx, y + 3), (245, 245, 240, 255))
    hood.putpixel((x + 1, y + 1), (90, 200, 240, 255))
    hood.putpixel((x + 6, y + 1), (90, 200, 240, 255))
    hood.save(out("textures", "models", "armor", "moonhide_layer_1.png"))
    # Veilstep boots (Ilvrae): violet-black boots with silver toes, on the legs' lower rows of layer 1.
    veil = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    for box in ((0, 16, 4, 12, 4),):
        for name, (x, y, w, h) in faces(*box).items():
            if name in ("top",):
                continue
            yy0 = y if name == "bottom" else y + h - 5
            noise_rect(veil, rnd, x, yy0, w, (h - (yy0 - y)) if name != "bottom" else h, hexc("3a2450"), 0.15)
            if name not in ("bottom",):
                for xx in range(x, x + w):
                    veil.putpixel((xx, yy0), (176, 128, 240, 255))
    veil.save(out("textures", "models", "armor", "veilstep_layer_1.png"))
    done["veilstep_boots"] = paint_veilstep_icon()
    done["wyrmscale_shield"] = paint_wyrmscale_icon()
    return done


def paint_veilstep_icon():
    img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for ox in (3, 16):
        d.rectangle([ox + 2, 6, ox + 9, 22], fill=(58, 36, 80, 255))           # shaft
        d.rectangle([ox + 2, 20, ox + 13, 26], fill=(58, 36, 80, 255))         # foot
        d.rectangle([ox + 2, 6, ox + 9, 8], fill=(120, 80, 170, 255))          # cuff
        d.rectangle([ox + 10, 22, ox + 13, 26], fill=(200, 200, 215, 255))     # silver toe
        d.point([(ox + 5, 13), (ox + 6, 16), (ox + 4, 18)], fill=(176, 128, 240, 255))
    outline(img)
    img.save(out("textures", "item", "veilstep_boots.png"))
    return img


def paint_wyrmscale_icon():
    img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.polygon([(5, 4), (27, 4), (27, 16), (16, 29), (5, 16)], fill=(150, 30, 24, 255))
    rnd = random.Random(7)
    for yy in range(6, 24, 3):                                                  # scales
        for xx in range(7 + (yy % 2) * 2, 26, 4):
            if img.getpixel((xx, yy))[3]:
                d.arc([xx - 2, yy - 2, xx + 2, yy + 2], 0, 180, fill=(200, 70, 40, 255))
    d.line([(16, 5), (16, 27)], fill=(240, 140, 40, 255), width=2)              # ember spine
    d.rectangle([5, 4, 27, 5], fill=(90, 70, 60, 255))
    outline(img)
    img.save(out("textures", "item", "wyrmscale_shield.png"))
    return img


def preview(skins, slimes, models, icons, path):
    scale = 6
    sheet = Image.new("RGBA", (1100, 560), (40, 40, 48, 255))
    x = 10
    for name, img in skins.items():
        fig = Image.new("RGBA", (16, 32), (0, 0, 0, 0))
        crop = img.crop
        fig.alpha_composite(crop((8, 8, 16, 16)), (4, 0))
        fig.alpha_composite(crop((40, 8, 48, 16)), (4, 0))
        fig.alpha_composite(crop((20, 20, 28, 32)), (4, 8))
        fig.alpha_composite(crop((44, 20, 48, 32)), (0, 8))
        fig.alpha_composite(crop((36, 52, 40, 64)), (12, 8))
        fig.alpha_composite(crop((4, 20, 8, 32)), (4, 20))
        fig.alpha_composite(crop((20, 52, 24, 64)), (8, 20))
        sheet.alpha_composite(fig.resize((16 * scale, 32 * scale), Image.NEAREST), (x, 10))
        x += 17 * scale
    x = 10
    for img in list(slimes.values()) + list(models.values()):
        big = img.resize((img.width * 2, img.height * 2), Image.NEAREST)
        sheet.alpha_composite(big, (x, 220))
        x += big.width + 10
    x = 10
    for img in icons.values():
        sheet.alpha_composite(img.resize((48, 48), Image.NEAREST), (x, 500))
        x += 54
    sheet.save(path)


if __name__ == "__main__":
    skins = paint_skins()
    slimes = paint_slimes()
    models = {"mossback_troll": make_troll(), "werewolf_beast": make_werewolf(),
              "grimtooth": make_troll("grimtooth", "5e6e5a", "44523e", "3a6a3a", "5a8a4a", grimtooth=True, seed=31),
              "pale_alpha": make_werewolf("pale_alpha", "d8dce0", "a8b0b8", "f4f6f8", None, "60d0f8", seed=41),
              "hill_troll": make_troll("hill_troll", "c8a070", "9a7a50", "6a4a2a", "8a6a3a", seed=51, decor="none",
                                       belly="d8b890", eye="3a2a1a"),
              "frost_troll": make_troll("frost_troll", "a8c8e0", "7898b8", "d8ecfa", "f4faff", seed=61, decor="icicles",
                                        belly="c8e0f0", eye="60c0f8")}
    import creatures  # noqa: E402  (batch 2b creature models)
    import slime_decor  # noqa: E402  (shards, lily pad, cactus, horns on the slimes)
    slime_decor.make_all()
    models.update(creatures.make_all())
    import remodel  # noqa: E402  (round 3: reference-based remodels replace the older models of the same name)
    models.update({n: getattr(remodel, "make_" + n)() for n in remodel.REMODELED})
    import humanoid_decor  # noqa: E402  (3D hoods, capes, robes... on the player-model enemies)
    humanoid_decor.make_all()
    boss_skins = paint_boss_skins()
    secret = make_secret_items()
    icons = make_icons()
    icons["bleeding"] = make_bleeding_icon()
    skins.update(boss_skins)
    icons.update(secret)
    preview(skins, slimes, models, icons, sys.argv[1] if len(sys.argv) > 1 else "/tmp/enemy-preview.png")
    print("wrote", len(skins), "skins,", len(slimes), "slimes,", len(models), "models,", len(icons), "icons")
