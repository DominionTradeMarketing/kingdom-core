"""Skins for the 11 hired clan workers, after the person's Gemini line-up (project file kingdoms/concept/38-clan-workers).

  python3 tools/kingdom/make_workers.py [preview.png]

Writes src/main/resources/assets/kingdom_core/textures/entity/npc/worker_<role>.png (player-model skins).
clan_npcs.json points each role at its skin; NPCs already hired are re-dressed when they load.
"""
import os
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "skins"))
import make_skins  # noqa: E402
from make_skins import hexc, shade  # noqa: E402

OUT = os.path.join(HERE, "..", "..", "src", "main", "resources", "assets", "kingdom_core", "textures", "entity", "npc")

# the hat layer of a player skin: a box at (32, 0), 8 x 8 x 8, drawn a little bigger than the head
HU, HV = 32, 0


def hat_faces():
    d = 8
    return {"top": (HU + d, HV, 8, 8), "right": (HU, HV + d, 8, 8), "front": (HU + d, HV + d, 8, 8),
            "left": (HU + 2 * d, HV + d, 8, 8), "back": (HU + 3 * d, HV + d, 8, 8)}


def fill(img, rect, c, jitter=0.07, seed=[0]):
    x, y, w, h = rect
    for i in range(x, x + w):
        for j in range(y, y + h):
            seed[0] = (seed[0] * 1103515245 + 12345) & 0x7fffffff
            f = 1 + ((seed[0] % 1000) / 1000 - 0.5) * 2 * jitter
            img.putpixel((i, j), shade(c, f))


def hat(img, kind, color, extra=None):
    """Paints a hat on the overlay layer: helmet, straw, miner, cap (feathered) or aviator (with goggles)."""
    f = hat_faces()
    c = hexc(color)
    fill(img, f["top"], c)
    if kind == "straw":
        # a brim: the top rows of every side, crown on top
        for side in ("right", "front", "left", "back"):
            x, y, w, h = f[side]
            fill(img, (x, y, w, 2), c)
            fill(img, (x, y + 2, w, 1), shade(c, 0.7))      # hat band
        return
    for side in ("right", "front", "left", "back"):
        x, y, w, h = f[side]
        rows = 3 if kind in ("cap", "aviator") else (8 if kind == "helmet" else 3)
        fill(img, (x, y, w, rows), c)
        if kind == "helmet":
            if side == "front":
                # open face with a nose guard, cheek plates
                for i in range(1, 7):
                    for j in range(3, 7):
                        img.putpixel((x + i, y + j), (0, 0, 0, 0))
                fill(img, (x + 3, y + 3, 2, 2), shade(c, 0.85))
                fill(img, (x, y + 3, 1, 5), shade(c, 0.8))
                fill(img, (x + 7, y + 3, 1, 5), shade(c, 0.8))
            elif side in ("right", "left"):
                for j in range(4, 8):
                    for i in range(0, 4) if side == "right" else range(4, 8):
                        img.putpixel((x + i, y + j), (0, 0, 0, 0))
            fill(img, (x, y + 2, w, 1), shade(c, 1.15))  # rim
        if kind == "miner":
            fill(img, (x, y + 2, w, 1), shade(c, 0.7))
            if side == "front":
                fill(img, (x + 3, y + 1, 2, 2), hexc("f0e060"), 0)
        if kind == "aviator" and side == "front":
            fill(img, (x + 1, y + 1, 2, 2), hexc(extra or "8ab0c0"), 0.02)
            fill(img, (x + 5, y + 1, 2, 2), hexc(extra or "8ab0c0"), 0.02)
            fill(img, (x + 3, y + 1, 2, 1), hexc("6a4a2a"), 0)
    if kind == "cap" and extra:
        x, y, w, h = f["right"]
        for j in range(0, 4):
            img.putpixel((x + 5, y + j), hexc(extra))
            img.putpixel((x + 6, y + j + 1), shade(hexc(extra), 0.85))


WORKERS = {
    # steel helmet, chainmail, blue tabard with a gold star
    "guard": dict(spec=dict(name="worker_guard", skin="d8a07a", hair="5a3a22", eyes="3a5a8a", fringe=1, top="2a4a9a", trim="d8b050",
                            chain="9a9a9e", sleeve="9a9a9e", pauldrons="b0b0b4", legs="8a8a8e", boots="7a7a7e", gloves="8a8a8e",
                            cuffs=False), hat=("helmet", "b0b0b4")),
    # straw hat, patched linen tunic
    "farmer": dict(spec=dict(name="worker_farmer", skin="d8a07a", hair="6a4024", stubble=True, fringe=1, top="b89a6a",
                             strap="6a4a2a", sleeve="b89a6a", legs="6a5a40", boots="5a3a22", cuffs=False, collar_skin=True),
                   hat=("straw", "d8b850")),
    # green hood and cloak, red-brown beard
    "forester": dict(spec=dict(name="worker_forester", skin="d8a07a", hair="6a4024", beard="6a4024", beard_rows=2, hood="3a6a2a",
                               cape="3a6a2a", top="3a6a2a", strap="5a3a22", sleeve="3a6a2a", legs="4a3a2a", boots="5a3a22",
                               gloves="5a3a22", cuffs=False)),
    # feathered leather cap, leather jerkin and gloves
    "beastkeeper": dict(spec=dict(name="worker_beastkeeper", skin="e0b090", hair="a06a34", eyes="3a6a3a", fringe=1, top="7a5030",
                                  strap="4a3020", sleeve="8a6a4a", legs="5a4030", boots="6a4024", gloves="5a3a22", cuffs=False),
                        hat=("cap", "8a5a30", "f0f0f0")),
    # helmet lamp, grey shirt with braces
    "miner": dict(spec=dict(name="worker_miner", skin="d8a07a", hair="3a2a1e", stubble=True, fringe=1, top="7a7a72",
                            strap="4a3020", sleeve="7a7a72", legs="3a3a40", boots="5a3a22", gloves="4a3020", cuffs=False),
                  hat=("miner", "8a8a8a")),
    # grey shirt, leather apron, dark beard
    "blacksmith": dict(spec=dict(name="worker_blacksmith", skin="d8a07a", hair="3a2a1e", beard="3a2a1e", beard_rows=2,
                                 top="8a8a8a", apron="6a4528", sleeve="8a8a8a", legs="3a3a40", boots="3a2a1e", gloves="2a2a2a",
                                 cuffs=False)),
    # leather aviator cap with goggles, green coat, potion belt
    "alchemist": dict(spec=dict(name="worker_alchemist", skin="e8b890", hair="8a5a30", eyes="3a7a3a", fringe=1, top="4a6a3a",
                                trim="c8a040", strap="6a4a2a", sleeve="4a6a3a", legs="6a4a3a", boots="5a3a22", cuffs=True),
                      hat=("aviator", "6a4024", "8ab0c0")),
    # fur-trimmed coat, dark beard
    "merchant": dict(spec=dict(name="worker_merchant", skin="d8a07a", hair="3a2a1e", beard="3a2a1e", beard_rows=2, top="4a3020",
                               trim="d8c8a0", sleeve="4a3020", legs="3a2a1e", boots="5a3a22", pauldrons="d8c8a0", robe="4a3020",
                               cuffs=True)),
    # white and gold robe and hood
    "priest": dict(spec=dict(name="worker_priest", skin="e8b890", hair="d8c090", eyes="3a5a8a", hood="f0ece0", robe="f0ece0",
                             top="f0ece0", trim="d8b050", sleeve="f0ece0", legs="f0ece0", boots="8a7a5a", cuffs=True)),
    # blue travelling hood and cloak, grey beard
    "waykeeper": dict(spec=dict(name="worker_waykeeper", skin="d8a07a", hair="8a8a8a", beard="a0a0a0", beard_rows=2,
                                hood="3a4a6a", cape="3a4a6a", top="4a4a50", strap="4a3020", sleeve="4a4a50", legs="4a3a2a",
                                boots="4a3020", cuffs=False)),
    # studded leather armour
    "trainer": dict(spec=dict(name="worker_trainer", skin="d8a07a", hair="6a4024", eyes="3a5a8a", fringe=1, top="7a4a2a",
                              strap="4a3020", pauldrons="6a3a1e", sleeve="6a4a3a", legs="5a3a22", boots="6a4024", gloves="5a3a22",
                              cuffs=False)),
}


def build():
    done = {}
    for role, w in WORKERS.items():
        img = make_skins.paint(w["spec"])
        if w.get("hat"):
            hat(img, *w["hat"])
        img.save(os.path.join(OUT, "worker_" + role + ".png"))
        done[role] = img
    return done


if __name__ == "__main__":
    skins = build()
    if len(sys.argv) > 1:
        make_skins.preview(skins, sys.argv[1])
    print("wrote", len(skins), "worker skins")
