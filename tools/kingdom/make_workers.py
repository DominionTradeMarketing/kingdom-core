"""Skins for the 11 hired clan workers, after the person's Gemini line-up (project file kingdoms/concept/38-clan-workers).

  python3 tools/kingdom/make_workers.py [preview.png]

Writes src/main/resources/assets/kingdom_core/textures/entity/npc/worker_<role>.png (player-model skins).
clan_npcs.json points each role at its skin; NPCs already hired are re-dressed when they load.
"""
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import people  # noqa: E402  (the shared painter: clean shading, readable faces, no noise)

OUT = os.path.join(HERE, "..", "..", "src", "main", "resources", "assets", "kingdom_core", "textures", "entity", "npc")

WORKERS = {
    # steel helmet, chainmail, blue tabard with a gold stripe
    "guard": dict(name="worker_guard", skin="dca47c", hair="5a3a22", eyes="3a5a8a", fringe=1, top="2c4ea8", tabard="2c4ea8",
                  trim="e0b848", chain="a0a0a8", sleeve="9a9aa2", pauldrons="b8b8c0", legs="6a6a74", boots="4a4a52", gloves="8a8a92",
                  cuffs=False, hat=("helmet", "b8b8c0")),
    # straw hat, linen tunic open at the neck
    "farmer": dict(name="worker_farmer", skin="dca47c", hair="6a4024", stubble=True, fringe=1, top="c0a070", strap="6a4a2a",
                   sleeve="c0a070", legs="6e6040", boots="5a3a22", cuffs=False, collar_skin=True, hat=("straw", "e0bc50")),
    # green hood and cloak, red-brown beard
    "forester": dict(name="worker_forester", skin="dca47c", hair="7a4424", beard="7a4424", beard_rows=2, hood="3a7a2e",
                     cape="3a7a2e", top="3a7a2e", strap="5a3a22", sleeve="3a7a2e", legs="4e3c2a", boots="5a3a22",
                     gloves="5a3a22", cuffs=False),
    # feathered leather cap, leather jerkin and gloves
    "beastkeeper": dict(name="worker_beastkeeper", skin="e0b090", hair="a06a34", eyes="3a6a3a", fringe=1, top="8a5a32",
                        strap="4a3020", sleeve="b09068", legs="5a4030", boots="6a4024", gloves="5a3a22", cuffs=False,
                        hat=("cap", "8a5a30", "f0f0f0")),
    # helmet lamp, grey shirt with braces
    "miner": dict(name="worker_miner", skin="dca47c", hair="3a2a1e", stubble=True, fringe=1, top="80807a", strap="4a3020",
                  sleeve="80807a", legs="3c3c48", boots="5a3a22", gloves="4a3020", cuffs=False, hat=("miner", "9a9aa0")),
    # grey shirt, leather apron, dark beard
    "blacksmith": dict(name="worker_blacksmith", skin="dca47c", hair="4e3622", beard="4e3622", beard_rows=2, top="909090",
                       apron="6e4828", sleeve="909090", legs="3c3c48", boots="3a2a1e", gloves="2e2a2a", cuffs=False),
    # leather aviator cap with goggles, green coat with brass buttons
    "alchemist": dict(name="worker_alchemist", skin="e8b890", hair="8a5a30", eyes="3a7a3a", fringe=1, top="4a7a3a",
                      trim="d0a840", sleeve="4a7a3a", legs="6a4a3a", boots="5a3a22", cuffs=True,
                      hat=("aviator", "6a4024", "8ad0e0")),
    # brown coat with a cream fur collar and trim, dark beard
    "merchant": dict(name="worker_merchant", skin="dca47c", hair="4e3622", beard="4e3622", beard_rows=2, top="6a3c20",
                     trim="e0d0a8", trim_metal=False, sleeve="6a3c20", legs="3a2a1e", boots="5a3a22", pauldrons="e0d0a8",
                     pauldron_metal=False, robe=True, cuffs=True),
    # white and gold robe and hood
    "priest": dict(name="worker_priest", skin="e8b890", hair="d8c090", eyes="3a5a8a", hood="f0ece0", hood_trim=True, robe=True,
                   top="f0ece0", trim="e0b848", sleeve="f0ece0", legs="f0ece0", boots="8a7a5a", fringe=1, cuffs=True),
    # blue travelling hood and cloak, grey beard
    "waykeeper": dict(name="worker_waykeeper", skin="dca47c", hair="9a9aa0", beard="b0b0b8", beard_rows=2, hood="3a5288",
                      cape="3a5288", top="5a5a66", strap="4a3020", sleeve="3a5288", legs="4e3c2a", boots="4a3020",
                      cuffs=False),
    # studded leather armour
    "trainer": dict(name="worker_trainer", skin="dca47c", hair="6a4024", eyes="3a5a8a", fringe=1, scar=True, top="8a4e2a",
                    strap="4a3020", pauldrons="6a3a1e", pauldron_metal=False, sleeve="6e4e3a",
                    legs="5a3a22", boots="6a4024", gloves="5a3a22", cuffs=False),
}


def build():
    done = {}
    for role, spec in WORKERS.items():
        img = people.paint(spec)
        img.save(os.path.join(OUT, "worker_" + role + ".png"))
        done[role] = img
    return done


if __name__ == "__main__":
    skins = build()
    if len(sys.argv) > 1:
        people.sheet(skins, sys.argv[1])
    print("wrote", len(skins), "worker skins")
