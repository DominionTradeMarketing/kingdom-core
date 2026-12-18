"""Writes the 10-tier class gear ladder: stats, upgrade recipes, names and the tier table.

Run: python3 tools/gear/make_tiers.py    (then tools/gear/make_gear.py for the art)

One place for the whole ladder, so every class follows the same curve (all numbers Draft):
  - weapons hit about 10% harder each tier (tier 10 is about 2.4x tier 1)
  - armor points climb to the class's tier 6 total, then stay (Minecraft's armor stops helping past 20);
    toughness keeps climbing and tiers 7 to 10 add hearts
  - the set bonus grows a little every tier
Writes
  data/kingdom_core/kingdom_gear/<set>.json           stats (existing sets keep their names and ids)
  data/kingdom_core/recipe/<item>.json                tier 2+ = kingdom_core:gear_upgrade from the tier below
  data/kingdom_core/weapon_attributes/<weapon>.json   Better Combat swing for new weapons
  data/kingdom_core/kingdom_settings/gear_tiers.json  level, boss and parts per tier (read by GearTiers.java)
  assets/kingdom_core/lang/en_us.json                 names of new items (existing names are kept)
and prints the set id list for Gear.SETS.
"""
import json
import os
from collections import OrderedDict

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "src", "main", "resources"))
DATA = os.path.join(ROOT, "data", "kingdom_core")
LANG = os.path.join(ROOT, "assets", "kingdom_core", "lang", "en_us.json")
SLOTS = ("helmet", "chestplate", "leggings", "boots")

# tier: (word for new sets, display name, level, boss dungeon id, boss name, template part, addition part)
# The template part of tiers 3, 6 and 10 depends on the class (see CLASSES). Parts come from the enemy ring that
# matches the tier, so gear always points the player at where they should be fighting.
TIERS = {
    1: ("", "Recruit", 1, "", "", None, None),
    2: ("steel", "Steel", 5, "", "", "minecraft:leather", "minecraft:iron_ingot"),
    3: ("", "Naga Steel", 10, "naga", "the Naga", "class", "kingdom_core:naga_steel"),
    4: ("lichbound", "Lichbound", 15, "lich", "the Twilight Lich", "kingdom_core:wolf_pelt", "kingdom_core:lichbound_silver"),
    5: ("silverthorn", "Silverthorn", 20, "minoshroom", "the Minoshroom", "kingdom_core:grave_iron", "kingdom_core:silver_ingot"),
    6: ("", "Hydrafire", 25, "hydra", "the Hydra", "class", "kingdom_core:hydrafire_bronze"),
    7: ("deepsteel", "Deepsteel", 30, "knight_phantom", "the Knight Phantoms", "kingdom_core:necrotic_bone", "kingdom_core:deepsteel_ingot"),
    8: ("ghastglass", "Ghastglass", 35, "ur_ghast", "the Ur-Ghast", "kingdom_core:golem_crystal", "kingdom_core:ghastglass_steel"),
    9: ("frostforged", "Frostforged", 40, "alpha_yeti", "the Alpha Yeti", "kingdom_core:frost_shard", "kingdom_core:frostforged_steel"),
    10: ("crown", "Crown", 45, "snow_queen", "the Snow Queen", "class", "kingdom_core:crownmetal"),
}
RING = {1: 1, 2: 1, 3: 2, 4: 2, 5: 3, 6: 3, 7: 4, 8: 4, 9: 5, 10: 5}

# class: existing sets at tiers 1, 3 and 6; weapon noun; armor nouns; Better Combat swing; tier 3 / 6 / 10 template part
CLASSES = OrderedDict([
    ("warrior", dict(sets={1: "levy", 3: "trollhewn", 6: "kingsward"}, weapon="longsword", noun="Longsword",
                     slots=("Helm", "Cuirass", "Greaves", "Boots"), swing="bettercombat:sword",
                     part={3: "kingdom_core:troll_hide", 6: "kingdom_core:moonfang", 10: "kingdom_core:royal_ruby"})),
    ("assassin", dict(sets={1: "alley", 3: "mirefang", 6: "duskwoven"}, weapon="dagger", noun="Dagger",
                      slots=("Hood", "Jerkin", "Leggings", "Softboots"), swing="bettercombat:dagger",
                      part={3: "kingdom_core:bog_jelly", 6: "kingdom_core:dusk_silk", 10: "kingdom_core:royal_onyx"})),
    ("archer", dict(sets={1: "fletcher", 3: "greenwood", 6: "starfall"}, weapon="bow", noun="Bow",
                    slots=("Hood", "Jerkin", "Leggings", "Boots"), swing="bettercombat:bow_two_handed_heavy",
                    part={3: "kingdom_core:elven_fletching", 6: "kingdom_core:warden_bark", 10: "kingdom_core:royal_jade"})),
    ("mage", dict(sets={1: "hedge", 3: "gloomspun", 6: "emberveil"}, weapon="staff", noun="Staff",
                  slots=("Hood", "Robe", "Leggings", "Slippers"), swing="bettercombat:staff",
                  part={3: "kingdom_core:gloom_gel", 6: "kingdom_core:blood_vial", 10: "kingdom_core:royal_sapphire"})),
    ("bastion", dict(sets={1: "gatekeeper", 3: "shaleguard", 6: "dawnwall"}, weapon="hammer", noun="Warhammer",
                     slots=("Greathelm", "Breastplate", "Greaves", "Sabatons"), swing="bettercombat:mace",
                     part={3: "kingdom_core:shale_gel", 6: "kingdom_core:nobles_signet", 10: "kingdom_core:royal_topaz"})),
])

# Class targets at tier 6 (armor points per piece, toughness) and tier 10 toughness.
ARMOR6 = {"warrior": (3, 8, 6, 3), "assassin": (3, 6, 5, 2), "archer": (3, 6, 5, 2), "mage": (3, 5, 4, 2), "bastion": (3, 8, 6, 3)}
TOUGH6 = {"warrior": 2, "assassin": 1, "archer": 1, "mage": 0.5, "bastion": 3}
TOUGH10 = {"warrior": 5, "assassin": 3, "archer": 3, "mage": 2.5, "bastion": 7}
# Extra hearts (health points) from a full set at tiers 7 to 10, split over the four pieces.
HEALTH = {7: 2, 8: 4, 9: 6, 10: 8}
# Set bonus at tiers 1 and 6; it keeps the same step per tier up to 10 (speed is capped so it never feels slippery).
BONUS = {"kill_heal": (2, 4.5, None), "speed": (0.05, 0.12, 0.18), "arrow_slow": (0.10, 0.20, None),
         "magic_resist": (0.10, 0.20, None), "health": (2, 6, None)}
WEAPON_STEP = 1.10
DURABILITY = {t: d for t, d in zip(range(1, 11), (400, 600, 900, 1200, 1400, 1600, 1900, 2200, 2600, 3000))}


def half(x):
    return round(x * 2) / 2


def num(x):
    return int(x) if float(x).is_integer() else x


def read(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f, object_pairs_hook=OrderedDict)


def write(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(data, f, indent=2, ensure_ascii=False)
        f.write("\n")


def set_id(cls, tier):
    c = CLASSES[cls]
    return c["sets"].get(tier) or TIERS[tier][0] + "_" + cls


def piece_split(total, shape):
    """Splits an armor total over 4 pieces in the proportions of {@code shape}, whole points, chest first."""
    s = sum(shape)
    raw = [total * p / s for p in shape]
    out = [int(r) for r in raw]
    order = sorted(range(4), key=lambda i: -(raw[i] - out[i]))
    for i in order[:total - sum(out)]:
        out[i] += 1
    return out


def stats(cls, tier, t1):
    """The set file for {@code cls} at {@code tier}, from its tier 1 file."""
    a1, w1, b1 = t1["armor"], t1["weapon"], t1["set_bonus"]
    total1 = sum(a1[s] for s in SLOTS)
    total6 = sum(ARMOR6[cls])
    total = round(total1 + (total6 - total1) * min(tier - 1, 5) / 5)
    pieces = [a1[s] for s in SLOTS] if tier == 1 else ARMOR6[cls] if tier >= 6 else piece_split(total, ARMOR6[cls])
    if tier <= 6:
        tough = TOUGH6[cls] * (tier - 1) / 5
    else:
        tough = TOUGH6[cls] + (TOUGH10[cls] - TOUGH6[cls]) * (tier - 6) / 4
    armor = OrderedDict(zip(SLOTS, pieces))
    armor["toughness"] = num(half(tough))
    hp = HEALTH.get(tier, 0)
    if hp:
        armor["health"] = hp
    armor["durability"] = a1["durability"] if tier == 1 else 12 + tier * 4
    armor["enchantability"] = a1["enchantability"] + tier - 1
    armor["sound"] = a1["sound"]
    template, addition = parts(cls, tier)
    armor["repair"] = addition or a1["repair"]

    weapon = OrderedDict([("id", None), ("type", w1["type"])])
    f = WEAPON_STEP ** (tier - 1)
    if "damage" in w1:
        weapon["damage"] = num(half(w1["damage"] * f))
    if "speed" in w1:
        weapon["speed"] = w1["speed"]
    weapon["durability"] = DURABILITY[tier]
    if w1["type"] == "bow":
        weapon["arrow_bonus"] = num(round(round((f - 1) * 20) / 20, 2))
    if w1["type"] == "staff":
        weapon["bolt_damage"] = num(half(w1["bolt_damage"] * f))
        weapon["skill_bonus"] = round(0.05 * tier, 2)

    btype = b1["type"]
    lo, hi, cap = BONUS[btype]
    amount = lo + (hi - lo) * (tier - 1) / 5
    if cap is not None:
        amount = min(cap, amount)
    amount = num(half(amount)) if btype in ("kill_heal", "health") else round(amount, 2)
    return armor, weapon, OrderedDict([("type", btype), ("amount", amount), ("text", bonus_text(btype, amount))])


def bonus_text(btype, amount):
    hearts = lambda hp: ("%g heart" % (hp / 2)) + ("" if hp == 2 else "s")
    pct = lambda s: "%d%%" % round(s * 100)
    return {
        "kill_heal": lambda: "Kills heal " + hearts(amount),
        "speed": lambda: pct(amount) + " faster movement",
        "arrow_slow": lambda: pct(amount) + " chance for arrows to slow the target for 2s",
        "magic_resist": lambda: pct(amount) + " less damage from fire and magic",
        "health": lambda: ("%g extra heart" % (amount / 2)) + ("" if amount == 2 else "s"),
    }[btype]()


def parts(cls, tier):
    _, _, _, _, _, template, addition = TIERS[tier]
    if template == "class":
        template = CLASSES[cls]["part"][tier]
    return template, addition


def main():
    gear_dir = os.path.join(DATA, "kingdom_gear")
    lang = read(LANG)
    new_lang = OrderedDict()
    order = []
    for tier in range(1, 11):
        for cls, c in CLASSES.items():
            sid = set_id(cls, tier)
            order.append(sid)
            t1 = read(os.path.join(gear_dir, c["sets"][1] + ".json"))
            path = os.path.join(gear_dir, sid + ".json")
            old = read(path) if os.path.exists(path) else None
            armor, weapon, bonus = stats(cls, tier, t1)
            if old:
                weapon["id"] = old["weapon"]["id"]
                name = old["name"]
            else:
                weapon["id"] = TIERS[tier][0] + "_" + c["weapon"]
                name = TIERS[tier][1]
            data = OrderedDict([
                ("_comment", "Draft numbers, written by tools/gear/make_tiers.py (edit the curve there). Item stats are read "
                             "when the game starts; set_bonus.amount also reloads with /reload. damage and speed are what "
                             "the tooltip shows."),
                ("name", name), ("class", cls), ("tier", tier), ("armor", armor), ("weapon", weapon), ("set_bonus", bonus)])
            write(path, data)

            if not old:
                for slot, noun in zip(SLOTS, c["slots"]):
                    new_lang["item.kingdom_core.%s_%s" % (sid, slot)] = "%s %s" % (name, noun)
                new_lang["item.kingdom_core." + weapon["id"]] = "%s %s" % (name, c["noun"])
                write(os.path.join(DATA, "weapon_attributes", weapon["id"] + ".json"), OrderedDict([("parent", c["swing"])]))

            if tier >= 2:
                below = set_id(cls, tier - 1)
                below_weapon = read(os.path.join(gear_dir, below + ".json"))["weapon"]["id"]
                template, addition = parts(cls, tier)
                for item, base in [(sid + "_" + s, below + "_" + s) for s in SLOTS] + [(weapon["id"], below_weapon)]:
                    write(os.path.join(DATA, "recipe", item + ".json"), OrderedDict([
                        ("type", "kingdom_core:gear_upgrade"),
                        ("template", OrderedDict([("item", template)])),
                        ("base", OrderedDict([("item", "kingdom_core:" + base)])),
                        ("addition", OrderedDict([("item", addition)])),
                        ("result", OrderedDict([("id", "kingdom_core:" + item), ("count", 1)]))]))

    if new_lang:
        merged = OrderedDict()
        anchor = "item.kingdom_core.emberveil_staff"
        for k, v in lang.items():
            if k in new_lang:
                continue
            merged[k] = v
            if k == anchor:
                merged.update(new_lang)
        if anchor not in lang:
            merged.update(new_lang)
        write(LANG, merged)

    tiers = []
    for tier, (word, name, level, boss, boss_name, template, addition) in TIERS.items():
        row = OrderedDict([("tier", tier), ("name", name), ("level", level), ("ring", RING[tier])])
        if boss:
            row["boss"] = boss
            row["boss_name"] = boss_name
        if addition:
            row["part"] = addition
        tiers.append(row)
    write(os.path.join(DATA, "kingdom_settings", "gear_tiers.json"), OrderedDict([
        ("_comment", "Gear ladder (Draft, written by tools/gear/make_tiers.py). To USE a tier's gear a player needs its level "
                     "and its boss beaten (party credit counts). Armor above that goes back to the bag; a weapon above it hits "
                     "like the player's own top tier. The Blacksmith forges the next tier from the piece below plus the parts "
                     "in its recipe. 'items' gives other gear a tier too (item id -> tier); 'item_ranks' lets a mining rank open such gear "
                     "instead of its tier's level and boss."),
        ("tiers", tiers),
        ("items", OrderedDict([("kingdom_core:gemforged_helmet", 5), ("kingdom_core:gemforged_chestplate", 5),
                               ("kingdom_core:gemforged_leggings", 5), ("kingdom_core:gemforged_boots", 5)])),
        # The mining set is opened by mining progress (rank id from mining.json), not by tier 5's level and boss.
        ("item_ranks", OrderedDict([("kingdom_core:gemforged_helmet", "delver"), ("kingdom_core:gemforged_chestplate", "delver"),
                                    ("kingdom_core:gemforged_leggings", "delver"), ("kingdom_core:gemforged_boots", "delver")])),
    ]))
    print("SETS (%d):" % len(order))
    for i in range(0, len(order), 5):
        print('            "' + '", "'.join(order[i:i + 5]) + '",')


if __name__ == "__main__":
    main()
