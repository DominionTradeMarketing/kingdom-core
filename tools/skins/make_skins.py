"""Paints the town NPC skins (64x64, classic wide arms) from the Gemini character sheet.
The specs live here; the painting is done by tools/kingdom/people.py (the crest-style painter).

Run: python3 tools/skins/make_skins.py   (needs Pillow)
Writes src/main/resources/assets/kingdom_core/textures/entity/npc/<role>.png and a preview sheet.
Each NPC is a small spec below: colours plus a few style switches. Tweak and re-run.
"""
import os
import random
import sys

from PIL import Image

OUT = os.path.join(os.path.dirname(__file__), "..", "..", "src", "main", "resources", "assets",
                   "kingdom_core", "textures", "entity", "npc")


def hexc(h, a=255):
    h = h.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a)


def shade(c, f):
    return tuple(max(0, min(255, int(v * f))) for v in c[:3]) + (c[3],)


class Skin:
    def __init__(self, seed):
        self.img = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
        self.rnd = random.Random(seed)

    def px(self, x, y, c, jitter=0.06):
        if c is None:
            return
        f = 1 + self.rnd.uniform(-jitter, jitter) if jitter else 1
        self.img.putpixel((x, y), shade(c, f))

    def rect(self, x, y, w, h, c, jitter=0.06):
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                self.px(xx, yy, c, jitter)

    # cube UV helpers: (u, v) of the box, size w (x), h (y), d (z)
    @staticmethod
    def faces(u, v, w, h, d):
        return {
            "top": (u + d, v, w, d), "bottom": (u + d + w, v, w, d),
            "right": (u, v + d, d, h), "front": (u + d, v + d, w, h),
            "left": (u + d + w, v + d, d, h), "back": (u + 2 * d + w, v + d, w, h),
        }

    def box(self, u, v, w, h, d, c):
        for f in self.faces(u, v, w, h, d).values():
            self.rect(*f, c)

    def band(self, u, v, w, h, d, y0, y1, c, faces=("right", "front", "left", "back")):
        """Colours rows y0..y1-1 (from the top of the side faces) all round a box."""
        fs = self.faces(u, v, w, h, d)
        for name in faces:
            x, y, fw, fh = fs[name]
            self.rect(x, y + y0, fw, min(y1, fh) - y0, c)


HEAD = (0, 0, 8, 8, 8)
HAT = (32, 0, 8, 8, 8)
BODY = (16, 16, 8, 12, 4)
JACKET = (16, 32, 8, 12, 4)
RARM = (40, 16, 4, 12, 4)
LARM = (32, 48, 4, 12, 4)
RLEG = (0, 16, 4, 12, 4)
LLEG = (16, 48, 4, 12, 4)


def paint(spec):
    s = Skin(spec["name"])
    skin = hexc(spec["skin"])
    hair = hexc(spec["hair"])
    eyes = hexc(spec.get("eyes", "3a2a1a"))
    top = hexc(spec["top"])
    trim = hexc(spec["trim"]) if spec.get("trim") else None
    legs = hexc(spec["legs"])
    boots = hexc(spec["boots"])
    sleeve = hexc(spec.get("sleeve", spec["top"]))
    belt = hexc(spec.get("belt", "4a3020"))

    # ---- head
    s.box(*HEAD, skin)
    u, v, w, h, d = HEAD
    f = s.faces(*HEAD)
    s.rect(*f["top"], hair)
    s.rect(*f["back"], hair)
    # hair down the sides and the fringe
    fringe = spec.get("fringe", 2)
    for name in ("right", "left", "front"):
        x, y, fw, fh = f[name]
        s.rect(x, y, fw, fringe, hair)
    for name in ("right", "left"):
        x, y, fw, fh = f[name]
        s.rect(x, y, fw if spec.get("long_hair") else 3, fh if spec.get("long_hair") else 5, hair)
        s.rect(x + (0 if name == "left" else fw - 3), y, 3, 6, hair) if spec.get("long_hair") else None
    fx, fy = f["front"][0], f["front"][1]
    if spec.get("bald_top"):
        s.rect(fx + 2, fy, 4, 1, skin)
    # eyes, brows, nose, mouth
    s.rect(fx + 1, fy + 3, 2, 1, hexc("f4f4f4"), 0)
    s.rect(fx + 5, fy + 3, 2, 1, hexc("f4f4f4"), 0)
    s.px(fx + 2, fy + 3, eyes, 0)
    s.px(fx + 5, fy + 3, eyes, 0)
    brow = shade(hair, 0.8)
    s.rect(fx + 1, fy + 2, 2, 1, brow, 0)
    s.rect(fx + 5, fy + 2, 2, 1, brow, 0)
    s.rect(fx + 3, fy + 4, 2, 1, shade(skin, 0.85), 0)
    s.rect(fx + 3, fy + 6, 2, 1, hexc("7a3a30"), 0)
    beard = spec.get("beard")
    if beard:
        bc = hexc(beard)
        rows = spec.get("beard_rows", 3)
        s.rect(fx, fy + 8 - rows, 8, rows, bc)
        s.rect(fx + 2, fy + 5, 4, 1, bc)  # moustache
        s.rect(fx + 3, fy + 6, 2, 1, hexc("5a2a22"), 0)
        for name in ("right", "left"):
            x, y, fw, fh = f[name]
            s.rect(x + (fw - 3 if name == "right" else 0), y + 8 - rows, 3, rows, bc)
    if spec.get("stubble"):
        s.rect(fx + 1, fy + 6, 6, 2, shade(skin, 0.75))
        s.rect(fx + 3, fy + 6, 2, 1, hexc("7a3a30"), 0)
    if spec.get("scar"):
        s.px(fx + 6, fy + 2, hexc("b06050"), 0)
        s.px(fx + 6, fy + 4, hexc("b06050"), 0)
    if spec.get("glasses"):
        g = hexc(spec["glasses"])
        lens = hexc(spec.get("lens", "c8d8e0"))
        # thin round frames around the eyes, with a bridge over the nose
        for x in (0, 3, 4, 7):
            s.px(fx + x, fy + 3, g, 0)
    # ---- hat layer: hood or goggles
    if spec.get("hood"):
        hc = hexc(spec["hood"])
        hf = s.faces(*HAT)
        for name in ("top", "back", "right", "left"):
            s.rect(*hf[name], hc)
        x, y, fw, fh = hf["front"]
        s.rect(x, y, fw, 2, hc)
        s.rect(x, y, 1, fh, hc)
        s.rect(x + fw - 1, y, 1, fh, hc)
        s.rect(*hf["bottom"], (0, 0, 0, 0), 0)
    if spec.get("goggles"):
        gc = hexc("6a4a2a")
        lens = hexc(spec["goggles"])
        hf = s.faces(*HAT)
        x, y, fw, fh = hf["front"]
        s.rect(x, y + 1, fw, 1, gc, 0)
        s.rect(x + 1, y, 2, 2, lens, 0)
        s.rect(x + 5, y, 2, 2, lens, 0)
        for name in ("right", "left", "back"):
            bx, by, bw, bh = hf[name]
            s.rect(bx, by + 1, bw, 1, gc, 0)

    # ---- body
    s.box(*BODY, top)
    bf = s.faces(*BODY)
    bx, by, bw, bh = bf["front"]
    if trim:
        s.rect(bx + 3, by, 2, bh, trim)            # front opening / trim
        s.rect(bx, by, bw, 1, trim)                # collar
    if spec.get("collar_skin"):
        s.rect(bx + 2, by, 4, 2, skin)
    if spec.get("bare_arms_chest"):
        s.rect(bx + 1, by, 6, 3, skin)
    s.band(*BODY, 7, 8, belt)
    s.px(bx + 3, by + 7, hexc("c8a040"), 0)
    s.px(bx + 4, by + 7, hexc("c8a040"), 0)
    if spec.get("apron"):
        ac = hexc(spec["apron"])
        s.rect(bx + 1, by + 1, 6, 11, ac)
        s.rect(bx + 1, by, 1, 1, ac)
        s.rect(bx + 6, by, 1, 1, ac)
        s.px(bx + 2, by + 9, shade(ac, 0.7))
        s.px(bx + 5, by + 4, shade(ac, 0.7))
    if spec.get("strap"):
        sc = hexc(spec["strap"])
        for i in range(8):
            s.px(bx + i, by + i, sc)
            s.px(bx + i, by + min(11, i + 1), sc)
    if spec.get("chain"):
        cc = hexc(spec["chain"])
        for name in ("front", "back", "right", "left"):
            x, y, fw, fh = bf[name]
            for yy in range(y, y + 7):
                for xx in range(x, x + fw):
                    if (xx + yy) % 2 == 0 and not (name == "front" and spec.get("strap") and xx - x in (yy - y, yy - y - 1)):
                        s.px(xx, yy, shade(cc, 0.8))
    # ---- arms
    for arm in (RARM, LARM):
        s.box(*arm, sleeve)
        af = s.faces(*arm)
        s.rect(*af["bottom"], skin)
        s.band(*arm, 10, 12, skin)          # hands
        if spec.get("bare_arms"):
            s.band(*arm, 3, 10, skin)
        if spec.get("gloves"):
            s.band(*arm, 8, 12, hexc(spec["gloves"]))
        if spec.get("pauldrons"):
            s.band(*arm, 0, 3, hexc(spec["pauldrons"]))
            s.rect(*af["top"], hexc(spec["pauldrons"]))
        if trim and spec.get("cuffs", True) and not spec.get("bare_arms"):
            s.band(*arm, 9, 10, trim)
    # ---- legs (robes cover them)
    for leg in (RLEG, LLEG):
        s.box(*leg, legs)
        s.band(*leg, 9, 12, boots)
        lf = s.faces(*leg)
        s.rect(*lf["bottom"], shade(boots, 0.7))
        if spec.get("robe"):
            s.band(*leg, 0, 9, top)
            if trim:
                s.band(*leg, 8, 9, trim)
    if spec.get("robe") and trim:
        # trim down the front of both legs where the robe opens
        x, y, fw, fh = Skin.faces(*RLEG)["front"]
        s.rect(x + fw - 1, y, 1, 9, trim)
        x, y, fw, fh = Skin.faces(*LLEG)["front"]
        s.rect(x, y, 1, 9, trim)
    if spec.get("cape"):
        cc = hexc(spec["cape"])
        jf = s.faces(*JACKET)
        s.rect(*jf["back"], cc)
        x, y, fw, fh = jf["right"]
        s.rect(x, y, fw, fh, cc)
        x, y, fw, fh = jf["left"]
        s.rect(x, y, fw, fh, cc)
    return s.img


NPCS = {
    # The King: the sheet's grey-bearded elder in a green robe with gold trim (wears a gold crown in game).
    "king": dict(name="king", skin="e8b890", hair="d8d8d8", beard="e0e0e0", beard_rows=3, long_hair=True, glasses="3a3020", fringe=1,
                 top="2e6b3a", trim="c8a040", legs="2e6b3a", boots="4a3020", robe=True, eyes="4a6a8a"),
    # Clan Registrar: dark hair, blue robe with gold trim.
    "clan_registrar": dict(name="registrar", skin="e8b890", hair="2a1e16", top="2a4a8a", trim="c8a040",
                           legs="2a4a8a", boots="2a1e16", robe=True, eyes="3a2a1a"),
    # Class Master: scarred fighter in chainmail and leather with a green sash.
    "class_master": dict(name="master", skin="d8a07a", hair="5a3a22", stubble=True, scar=True, top="6a4528", chain="9a9a9a",
                         strap="3a7a3a", sleeve="8a8a8a", pauldrons="9a9a9a", legs="4a3a2a", boots="5a3a22",
                         gloves="5a3a22", cuffs=False),
    # Tavern Keeper: big brown beard, cream shirt, leather apron.
    "tavern": dict(name="tavern", skin="e8a888", hair="6a4024", beard="6a4024", beard_rows=3, top="d8c8a0", apron="7a5030",
                   legs="4a5a3a", boots="4a3020", collar_skin=True),
    # Blacksmith: dark beard, bare sooty arms, leather apron, gloves.
    "blacksmith": dict(name="smith", skin="c89070", hair="2a1e16", beard="2a1e16", beard_rows=2, top="5a4030", apron="6a4528",
                       bare_arms=True, gloves="3a2a1e", legs="2a2a30", boots="2a1e16", bare_arms_chest=True),
    # Alchemist: wild lavender hair, goggles, purple robe.
    "alchemist": dict(name="alchemist", skin="e8b890", hair="b8a8d8", beard="b8b0d0", beard_rows=2, goggles="7ac83a",
                      top="5a3a8a", trim="c8a040", legs="5a3a8a", boots="5a3a22", robe=True),
    # Dungeon Scout: green hood and cloak over brown leather.
    "dungeon_scout": dict(name="scout", skin="d8a07a", hair="4a3020", stubble=True, hood="3a5a2a", cape="3a5a2a",
                          top="5a4530", strap="3a2a1e", sleeve="5a4530", legs="4a3a2a", boots="4a3020", gloves="4a3020",
                          cuffs=False),
    # Jeweler: neat grey beard, ruby-lens goggles, wine-red velvet robe with gold trim.
    "jeweler": dict(name="jeweler", skin="e8b890", hair="9a9aa0", beard="b0b0b8", beard_rows=2, goggles="40c8e0",
                    top="6a1a30", trim="d8b040", legs="3a2a2a", boots="3a2a1e", robe=True, eyes="3a2a1a"),
    # Banker: neat dark hair and moustache, bottle-green coat with gold buttons and trim, gold-rimmed eyes.
    "banker": dict(name="banker", skin="e0b090", hair="2a1e16", beard="2a1e16", beard_rows=1, goggles="d8b040",
                   top="1e3a2a", trim="d8b040", legs="2a2a30", boots="1e1612", robe=True, eyes="2a3a5a"),
    # Stablemaster: straw-coloured beard, green shirt with rolled sleeves, leather apron, riding boots.
    "stablemaster": dict(name="stable", skin="e0a880", hair="c8a050", beard="c8a050", beard_rows=2, top="4a6a32", apron="7a5030",
                         bare_arms=True, gloves="5a3a22", legs="5a4a32", boots="3a2a1e", eyes="3a5a2a"),
}


def preview(skins, path):
    """Front views side by side, 8x scale, for checking by eye."""
    scale = 8
    sheet = Image.new("RGBA", (len(skins) * 20 * scale, 34 * scale), (40, 40, 48, 255))
    for i, (name, img) in enumerate(skins.items()):
        fig = Image.new("RGBA", (16, 32), (0, 0, 0, 0))
        crop = lambda box: img.crop(box)
        fig.alpha_composite(crop((8, 8, 16, 16)), (4, 0))
        fig.alpha_composite(crop((40, 8, 48, 16)), (4, 0))      # hat layer
        fig.alpha_composite(crop((20, 20, 28, 32)), (4, 8))
        fig.alpha_composite(crop((44, 20, 48, 32)), (0, 8))     # right arm
        fig.alpha_composite(crop((36, 52, 40, 64)), (12, 8))    # left arm
        fig.alpha_composite(crop((4, 20, 8, 32)), (4, 20))
        fig.alpha_composite(crop((20, 52, 24, 64)), (8, 20))
        sheet.alpha_composite(fig.resize((16 * scale, 32 * scale), Image.NEAREST), ((i * 20 + 2) * scale, scale))
    sheet.save(path)


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    done = {}
    # the town NPCs are painted by the shared people painter (clean shading, readable faces, no noise);
    # paint() above stays for the enemy skins that still build on it
    sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "kingdom"))
    import people
    for role, spec in NPCS.items():
        img = people.paint(spec)
        img.save(os.path.join(OUT, role + ".png"))
        done[role] = img
    preview(done, sys.argv[1] if len(sys.argv) > 1 else "/tmp/npc-preview.png")
    print("wrote", ", ".join(done))
