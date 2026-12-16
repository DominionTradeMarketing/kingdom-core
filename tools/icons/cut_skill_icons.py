"""Cut the Gemini class skill icon sheet into one 32x32 texture per skill.

Source: art/concept/skills/class-skill-icons.png (5 rows x 11 icons).
Rows: Warrior, Archer (Ranger on the sheet), Mage, Assassin, Bastion.
Output: src/main/resources/assets/kingdom_core/textures/gui/skill/<skill_id>.png

The client draws these in the HUD skill bar and the skill screen; a skill
without a texture falls back to the item named in its class JSON "icon".

Run from the repo root: python3 tools/icons/cut_skill_icons.py
"""
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
SHEET = ROOT / "art/concept/skills/class-skill-icons.png"
OUT = ROOT / "src/main/resources/assets/kingdom_core/textures/gui/skill"
SIZE = 32
INSET = 4  # trims the soft edge of each tile

# Sheet column for each skill, matched by theme. Row order as above.
ROWS = [
    {  # Warrior
        "toughness": 0, "last_stand": 1, "cleave": 2, "bloodlust": 3, "weapon_master": 4,
        "rage": 5, "earthshatter": 6, "whirlwind": 7, "charge": 8, "ground_slam": 9, "war_cry": 10,
    },
    {  # Archer
        "full_quiver": 0, "explosive_arrow": 1, "triple_shot": 2, "piercing_shot": 3, "hunters_instinct": 4,
        "arrow_rain": 5, "wind_step": 6, "eagle_eye": 7, "snare_arrow": 8, "roll": 9, "barrage": 10,
    },
    {  # Mage
        "fireball": 0, "meteor": 1, "ignite": 2, "frostbite": 3, "blizzard": 4, "frost_nova": 5,
        "mana_flow": 6, "blink": 7, "arcane_barrier": 8, "chain_lightning": 9, "arcane_mastery": 10,
    },
    {  # Assassin
        "light_feet": 0, "backstab": 1, "poison_blade": 2, "smoke_bomb": 3, "shadow_step": 4,
        "fan_of_knives": 5, "execute": 6, "evasion": 7, "assassins_focus": 8, "vanish": 9, "death_mark": 10,
    },
    {  # Bastion
        "fortitude": 0, "guardian_link": 1, "shield_wall": 2, "divine_shield": 3, "rallying_banner": 4,
        "taunt": 5, "thorns": 6, "second_wind": 7, "holy_ground": 8, "shield_bash": 9, "bulwark": 10,
    },
]


def runs(mask, min_len=40):
    out, start = [], None
    for i, on in enumerate(mask):
        if on and start is None:
            start = i
        if not on and start is not None:
            out.append((start, i))
            start = None
    if start is not None:
        out.append((start, len(mask)))
    return [r for r in out if r[1] - r[0] >= min_len]


def main():
    im = Image.open(SHEET).convert("RGBA")
    a = np.asarray(im.convert("RGB")).astype(int)
    content = np.abs(a - a[5, 5]).sum(2) > 60
    cols = runs(content.mean(0) > 0.2)
    rows = runs(content.mean(1) > 0.2)
    assert len(cols) == 11, cols
    assert len(rows) == 5, rows
    side = min(b - s for s, b in cols)
    OUT.mkdir(parents=True, exist_ok=True)
    for r, mapping in enumerate(ROWS):
        assert sorted(mapping.values()) == list(range(11)), r
        y = rows[r][1] - side  # bottom-aligned: some rows detect a few px short at the top
        for skill, c in mapping.items():
            x = cols[c][0]
            tile = im.crop((x + INSET, y + INSET, x + side - INSET, y + side - INSET))
            tile.resize((SIZE, SIZE), Image.LANCZOS).save(OUT / f"{skill}.png")
    print(f"wrote {sum(len(m) for m in ROWS)} icons to {OUT}")


if __name__ == "__main__":
    main()
