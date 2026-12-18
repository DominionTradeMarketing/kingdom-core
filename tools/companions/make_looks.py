"""Extra looks for companions (the Companions tab: "change their looks").

Run: python3 tools/companions/make_looks.py [preview.png]      (needs Pillow)

Writes textures only; models and animations stay the companion's own:
  people   textures/entity/companion/<id>_<look>.png   64x64 player skins, painted by tools/kingdom/people.py (the crest
           style). Each look is a new outfit on the SAME person (skin, hair and eyes stay), so a renamed, re-dressed
           companion is still recognisably yours.
  animals  textures/entity/companion_<id>_<look>.png   the companion's own model painted with other palettes
           (Wolfhound, Moonwolf, War Boar, Fairy), or its texture recoloured (Ember Whelp, Moss Owl: their models are
           copies of the Cinder Drake and the sylvan owl).

The look ids and names here must match the "looks" block of data/kingdom_core/kingdom_companions/<id>.json; the boot
check fails when a look's texture is missing.
"""
import colorsys
import os
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "..", "kingdom"))
sys.path.insert(0, os.path.join(HERE, "..", "enemies"))

import make_companions as mc  # noqa: E402
import make_enemies as me  # noqa: E402
import people  # noqa: E402
import remodel as R  # noqa: E402
import sculpt as S  # noqa: E402
from sculpt import Ramp  # noqa: E402

# --------------------------------------------------------------------------- people

# The person under every outfit (close to the default skins they wear as "Traveler").
WHO = {
    "cleric": dict(skin="c98a62", hair="3a2418", eyes="4a3220", fringe=1),
    "vanguard": dict(skin="b98460", hair="1e1a1c", eyes="3a2a1a", fringe=1, stubble=True),
    "alchemist": dict(skin="a8704c", hair="2a1c16", eyes="3a2a1a", fringe=2),
    "berserker": dict(skin="6e4630", hair="1a1414", eyes="2a1c14", fringe=1, scar=True),
    "stormcaller": dict(skin="5e3c2a", hair="7a3420", eyes="3a5a8a", fringe=2, long_hair=True),
}

PEOPLE = {
    "cleric": {
        # white and gold robe with a hood
        "white_robes": dict(hood="f0ece0", hood_trim=True, robe=True, top="f0ece0", trim="e0b848", sleeve="f0ece0",
                            legs="f0ece0", boots="8a7a5a", amulet="60c8f0"),
        # sun priest: gold and crimson, bare head with a circlet
        "sun_priest": dict(robe=True, top="b8301e", trim="f0c040", sleeve="d8a030", legs="b8301e", boots="5a3018",
                           sash="f0c040", circlet="f0c040", gem="ffe890", hem="f0c040"),
        # night vigil: midnight blue and silver, hooded
        "night_vigil": dict(hood="1e2c5a", hood_trim=True, robe=True, top="1e2c5a", trim="c0c8d8", sleeve="2a3c74",
                            legs="1e2c5a", boots="1a1a24", amulet="b0e0ff", cape="16204a"),
    },
    "vanguard": {
        # town guard steel: helmet, mail, blue tabard
        "steel_guard": dict(top="2c4ea8", tabard="2c4ea8", trim="e0b848", chain="a0a0a8", sleeve="9a9aa2",
                            pauldrons="b8b8c0", legs="6a6a74", boots="4a4a52", gloves="8a8a92", cuffs=False,
                            hat=("helmet", "b8b8c0")),
        # crimson knight: red tabard over mail, gold shoulders, no helmet
        "crimson_knight": dict(top="a02020", tabard="a02020", trim="f0c040", chain="8c8c96", sleeve="8c8c96",
                               pauldrons="e0b040", legs="5a5a64", boots="3a2a24", gloves="6a2018", cuffs=False,
                               cape="7a1818"),
        # black bulwark: blackened plate with gold edges
        "black_bulwark": dict(top="2a2a32", chain_all=True, trim="d8a838", sleeve="34343e", pauldrons="44444e",
                              legs="24242c", boots="1a1a20", gloves="2a2a32", cuffs=False, hat=("helmet", "3c3c46")),
    },
    "alchemist": {
        # field brewer: goggles, green coat, leather apron
        "field_brewer": dict(top="4a7a3a", apron="6e4828", sleeve="4a7a3a", legs="5a4a3a", boots="4a3020",
                             gloves="3a2a1e", cuffs=False, goggles="c8a040", lens="8ad0e0"),
        # royal brewer: purple robe with gold trim and brass buttons
        "royal_brewer": dict(robe=True, top="5a3a8a", trim="d8b040", sleeve="5a3a8a", legs="5a3a8a", boots="3a2a3a",
                             buttons="d8b040", goggles="d8b040", lens="7ac83a"),
        # bog witch: moss hood and cloak, bone charm
        "bog_witch": dict(hood="35502a", cape="35502a", robe=True, top="46402c", sleeve="35502a", legs="46402c",
                          boots="2a2418", sash="7a5a2a", amulet="d8e0b0", hem="7a5a2a"),
    },
    "berserker": {
        # bear hide: bare arms, fur shoulders, a strap across the chest
        "bear_hide": dict(top="6a4528", strap="2e2018", bare_arms=True, pauldrons="8a6a44", pauldron_metal=False,
                          legs="4a3a2a", boots="5a3a22", gloves="3a2a1e", cuffs=False),
        # blood oath: bare chest, red sash and wraps
        "blood_oath": dict(top="7a1c18", bare_arms=True, bare_arms_chest=True, sash="c02a20", legs="2e2628",
                           boots="2a1c18", gloves="7a1c18", cuffs=False, amulet="f0e0c0"),
        # frost raider: grey wolf fur and blue wool, iron cap
        "frost_raider": dict(top="4a6a8a", strap="3a3a44", sleeve="9aa0a8", pauldrons="c8ccd0", pauldron_metal=False,
                             legs="3a4658", boots="6e6e76", gloves="4a4a54", cuffs=False, hat=("helmet", "8a8e98")),
    },
    "stormcaller": {
        # storm robes: sky blue and silver with a circlet
        "storm_robes": dict(robe=True, top="2a5ab0", trim="d0d8e8", sleeve="2a5ab0", legs="2a5ab0", boots="26304a",
                            circlet="d0d8e8", gem="80e0ff", amulet="80e0ff"),
        # thunder sage: violet hood and gold lightning trim
        "thunder_sage": dict(hood="4a2a7a", hood_trim=True, robe=True, top="4a2a7a", trim="f0d040", sleeve="5c3a92",
                             legs="4a2a7a", boots="2a1c3a", sash="f0d040", hem="f0d040"),
        # tempest: dark teal travelling coat and cloak
        "tempest": dict(top="1e4a4a", trim="60d0c0", trim_metal=False, sleeve="1e4a4a", legs="2a2e3a", boots="1c2226",
                        cape="163838", gloves="22323a", buttons="c0c8d0", amulet="60f0d0"),
    },
}


def paint_people():
    out = {}
    for who, looks in PEOPLE.items():
        for look, outfit in looks.items():
            spec = dict(name=who + "_" + look, **WHO[who])
            spec.update(outfit)
            img = people.paint(spec)
            img.save(me.out("textures", "entity", "companion", who + "_" + look + ".png"))
            out[who + "_" + look] = img
    return out


# --------------------------------------------------------------------------- animals

def _texture_only(name):
    """A generator wrote geo, animation and texture for `name`; a look is only the texture."""
    for parts in (("geo", "entity", name + ".geo.json"), ("animations", "entity", name + ".animation.json")):
        p = os.path.join(mc.ASSETS, *parts)
        if os.path.exists(p):
            os.remove(p)


def wolf(name, fur, mane, eye, eye_core, seed, alpha=255):
    R.make_moss_wolf(name, fur=Ramp(*fur), moss=Ramp(*mane), eye=eye, eye_core=eye_core, seed=seed, flowers=False, alpha=alpha)
    _texture_only(name)


def boar(name, hide, plates):
    mc.renamed(name, R.make_thorn_boar, BOAR_HIDE=Ramp(*hide), BARK=Ramp(*plates))
    _texture_only(name)


def fairy(name, dress, hair, wing):
    saved = (mc.FAIRY_DRESS, mc.FAIRY_HAIR, mc.WING)
    orig = S.Model

    class Named(orig):
        def __init__(self, _name, *a, **k):
            super().__init__(name, *a, **k)

    mc.FAIRY_DRESS, mc.FAIRY_HAIR, mc.WING = Ramp(*dress), Ramp(*hair), Ramp(*wing)
    S.Model = Named
    try:
        mc.fairy()
    finally:
        S.Model = orig
        mc.FAIRY_DRESS, mc.FAIRY_HAIR, mc.WING = saved
    _texture_only(name)


def recolour(src, name, hue=0.0, sat=1.0, val=1.0, only=None, tint=None, keep=None):
    """A copy of a texture with every coloured pixel's hue turned (0..1), saturation and brightness scaled. `only`
    (lo, hi) limits it to pixels whose hue is in that range, so eyes or claws keep their colour. `tint` (r, g, b
    factors) colours a pale texture that has little hue to turn, like the owl's feathers. `keep` (lo, hi, min
    saturation) leaves strongly coloured pixels in that hue range alone (the owl's orange eyes)."""
    img = Image.open(os.path.join(mc.ASSETS, "textures", "entity", src + ".png")).convert("RGBA")
    px = img.load()
    for y in range(img.height):
        for x in range(img.width):
            r, g, b, a = px[x, y]
            if a == 0:
                continue
            h, s, v = colorsys.rgb_to_hsv(r / 255, g / 255, b / 255)
            if keep and keep[0] <= h <= keep[1] and s >= keep[2]:
                continue
            if only and s > 0.12 and not (only[0] <= h <= only[1]):
                continue
            h = (h + hue) % 1.0
            r2, g2, b2 = colorsys.hsv_to_rgb(h, min(1.0, s * sat), min(1.0, v * val))
            if tint:
                r2, g2, b2 = min(1.0, r2 * tint[0]), min(1.0, g2 * tint[1]), min(1.0, b2 * tint[2])
            px[x, y] = (round(r2 * 255), round(g2 * 255), round(b2 * 255), a)
    img.save(me.out("textures", "entity", name + ".png"))


OWL_EYES = (0.03, 0.15, 0.6)


def paint_animals():
    # Wolfhound: black, snow white, red setter
    wolf("companion_wolfhound_black", ("0e0e12", "1a1a20", "26262e", "34343e", "464652", "5c5c6a"),
         ("2a2a32", "3c3c46", "50505c", "666674", "80808e", "9c9caa"), "ffb02a", "fff0b0", 172)
    wolf("companion_wolfhound_snow", ("7c8490", "9aa2ac", "b8bec6", "d2d6dc", "e8eaee", "ffffff"),
         ("a8b0ba", "c0c6ce", "d6dae0", "e8eaee", "f6f7f9", "ffffff"), "58b8ff", "d8f0ff", 173)
    wolf("companion_wolfhound_russet", ("3a1608", "5a2410", "7e3618", "a04c22", "c06a30", "dc8c48"),
         ("8a5a30", "aa7a48", "c89a64", "e0b888", "f0d4ac", "fbecd0"), "ffd040", "fff4c0", 174)
    # Moonwolf: dawn gold, frost blue, shadow
    wolf("companion_moonwolf_dawn", ("8a4a3a", "b06a4a", "d09060", "ecb880", "ffdcaa", "ffffff"),
         ("e8a070", "f4bc8c", "ffd8aa", "ffe8c8", "fff6e6", "ffffff"), "fff0c0", "ffffff", 185, alpha=215)
    wolf("companion_moonwolf_frost", ("2a5a8a", "4a80b0", "70a8d4", "a0cdec", "d0eaff", "ffffff"),
         ("90c8f0", "b0dcf8", "d0ecff", "e6f6ff", "ffffff", "ffffff"), "e0ffff", "ffffff", 186, alpha=215)
    wolf("companion_moonwolf_shadow", ("0c0a1e", "181432", "26204c", "38306a", "50468c", "7060b0"),
         ("3a2e7a", "5446a0", "7464c4", "9a8ce0", "c4bcf4", "ffffff"), "ff4a7a", "ffd0e0", 187, alpha=225)
    # War Boar: ironback (grey hide, brass plates), snowtusk (pale hide, steel), ember (red hide, black iron)
    boar("companion_war_boar_ironback", ("1a1a1e", "2a2a30", "3c3c44", "52525c", "6a6a76", "868692"),
         ("4a3410", "74541c", "a07a2c", "c8a040", "e8c860"))
    boar("companion_war_boar_snowtusk", ("6a6258", "8a8276", "aaa296", "c6c0b4", "dedad0", "f2f0ea"),
         ("3a4450", "56626e", "74828e", "98a6b0", "c0ccd4"))
    boar("companion_war_boar_ember", ("3a0c08", "5e160e", "842416", "a83820", "c8542c", "e07a40"),
         ("0e0e10", "1c1c20", "2e2e34", "44444c", "5e5e68"))
    # Fairy: rose, leaf, frost
    fairy("companion_fairy_rose", ("8a1a4a", "b83068", "dc5088", "f080a8", "ffb8d0", "ffffff"),
          ("5a2a10", "8a4a1c", "b06a2c", "d08c44", "ecb470"), ("e86aa0", "f08ab8", "fab4d0", "ffdcea", "ffffff"))
    fairy("companion_fairy_leaf", ("1e5a1e", "2e7e2a", "48a23a", "70c454", "a4e480", "eaffd8"),
          ("7a2a10", "a8401a", "d05c26", "ec8440", "ffb878"), ("8ae06a", "a8ec8a", "c8f6b4", "e6ffdc", "ffffff"))
    fairy("companion_fairy_frost", ("1e4a8a", "2e6ab4", "4a90d8", "7ab8f0", "b4dcff", "ffffff"),
          ("9aa4b4", "b8c2d0", "d2dae4", "e8eef4", "ffffff"), ("a0c8ff", "b8d8ff", "d4e8ff", "ecf6ff", "ffffff"))
    # Ember Whelp (the Cinder Drake's texture): frost, venom, void
    recolour("companion_whelp", "companion_whelp_frost", hue=0.55, sat=0.85, val=1.05)
    recolour("companion_whelp", "companion_whelp_venom", hue=0.28, sat=0.95)
    recolour("companion_whelp", "companion_whelp_void", hue=0.74, sat=0.9, val=0.95)
    # Moss Owl (the sylvan owl's texture): snowy, tawny, night
    recolour("companion_owl", "companion_owl_snowy", sat=0.1, val=1.12, keep=OWL_EYES)
    recolour("companion_owl", "companion_owl_tawny", sat=0.5, tint=(1.0, 0.76, 0.5), keep=OWL_EYES)
    recolour("companion_owl", "companion_owl_night", sat=0.5, tint=(0.3, 0.36, 0.62), keep=OWL_EYES)


if __name__ == "__main__":
    skins = paint_people()
    paint_animals()
    if len(sys.argv) > 1:
        people.sheet(skins, sys.argv[1])
    print("wrote", len(skins), "people looks and 18 animal looks")
