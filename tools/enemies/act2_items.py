"""16x16 item icons for the Act 2 gate boss drops (alloy parts and first-clear trophies).

Run: python3 tools/enemies/act2_items.py   (writes textures/item/<id>.png)
Pixel art on hue-shifted ramps with a dark outline, light from the top left, like the other drop icons.
"""
import os

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ITEM = os.path.join(HERE, "..", "..", "src", "main", "resources", "assets", "kingdom_core", "textures", "item")


def hexc(h):
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) + (255,)


def draw(rows, pal, name):
    """rows: 16 strings of 16 chars; each char is a palette key ('.' = clear)."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".":
                img.putpixel((x, y), hexc(pal[ch]))
    os.makedirs(ITEM, exist_ok=True)
    img.save(os.path.join(ITEM, name + ".png"))


# Tideglass: a sea-green glass shard with a bright core and foam-white edge (Drowned Bishop, gear tier 11 part).
TIDEGLASS = [
    "................",
    "..........o.....",
    ".........oLo....",
    "........oLWHo...",
    ".......oLHHMo...",
    "......oLHMMDo...",
    ".....oLHMMDo....",
    "....oLHMMDDo....",
    "...oLHMMDDo.....",
    "...oHMMDDDo.....",
    "..oHMMDDDo......",
    "..oMMDDDo.......",
    "..oDDDDo........",
    "...ooDo.........",
    ".....o..........",
    "................",
]
draw(TIDEGLASS, {"o": "0c2a2c", "W": "f2fffa", "L": "a8ffe6", "H": "5ee8c4", "M": "2eb09a", "D": "1a6e66"}, "tideglass")

# Drowned Bishop trophy: his barnacled mitre with the gold cross over the cracked bronze bell.
BISHOP_TROPHY = [
    "......oo........",
    ".....oRRo.......",
    "....oRGRRo......",
    "....oGGGRo......",
    "....oRGRDo......",
    "...oRRGRDDo.....",
    "...oYYYYYYo.....",
    "....oooooo......",
    "....obbbbo......",
    "...obBBbbbo.....",
    "...oBBbbbdo.....",
    "..obBbbkbddo....",
    "..obbbbkdddo....",
    ".oyyyyyyyyyyo...",
    "..oooo..oooo....",
    "................",
]
draw(BISHOP_TROPHY, {"o": "101418", "R": "3a5e62", "D": "1a2e36", "G": "d0aa48", "Y": "a07c28",
                     "b": "8a5e2a", "B": "b88a44", "d": "5a3a1a", "k": "1e1208", "y": "6aae8c"}, "drowned_bishop_trophy")
# Emberiron: a dark iron ingot with glowing orange seams (Kharzul the Forge Titan, gear tier 12 part).
EMBERIRON = [
    "................",
    "................",
    "................",
    "................",
    "......oooooooo..",
    ".....oLLHHHHMo..",
    "....oLHHEHHMDo..",
    "...oLHHEYEMMDo..",
    "..oLHHHHEMMDDo..",
    "..oHMMEMMMDDo...",
    "..oMMEYEMDDo....",
    "..oDDDEDDDo.....",
    "..ooooooooo.....",
    "................",
    "................",
    "................",
]
draw(EMBERIRON, {"o": "121214", "L": "8a8e96", "H": "5c6068", "M": "3e4148", "D": "24262b", "E": "ff7a1e", "Y": "ffd25a"}, "emberiron")

# Forge Titan trophy: his iron visor with the glowing eye slit and a brass crest.
TITAN_TROPHY = [
    "................",
    "......oooo......",
    ".....oGGGGo.....",
    "....oYGGGGYo....",
    "...oooooooooo...",
    "..oLHHHHHHHHMo..",
    "..oHHMMMMMMHDo..",
    "..oHoEEYYEEoDo..",
    "..oHMMMMMMMMDo..",
    "..oHMbMMMMbMDo..",
    "..oMMMMMMMMDDo..",
    "..oMbMoooMbDDo..",
    "...oMMoEEoDDo...",
    "....ooooooooo...",
    "................",
    "................",
]
draw(TITAN_TROPHY, {"o": "101012", "L": "8a8e96", "H": "5c6068", "M": "3e4148", "D": "24262b", "E": "ff7a1e", "Y": "ffd25a",
                    "G": "c8962e", "b": "d0aa48"}, "forge_titan_trophy")
# Heartwood: a chunk of dark blighted wood with a glowing amber heart (Vorath the Rootmother, gear tier 13 part).
HEARTWOOD = [
    "................",
    "................",
    ".....oooooo.....",
    "....oLLHHHMo....",
    "...oLHHMMMMDo...",
    "..oLHMAAAMMDo...",
    "..oHMAAYYAMDDo..",
    "..oHMAYWYAMPDo..",
    "..oHMAAYYAMDDo..",
    "..oMPMAAAMDDo...",
    "...oMMMMMDDDo...",
    "....oDDPDDDo....",
    ".....oooooo.....",
    "................",
    "................",
    "................",
]
draw(HEARTWOOD, {"o": "140c08", "L": "7a5236", "H": "5e3e28", "M": "44291a", "D": "2c1a10", "P": "6a3a8e",
                 "A": "c8781a", "Y": "ffc23a", "W": "fff0b0"}, "heartwood")

# Rootmother trophy: her bark face with amber eyes under a crown of thorn branches.
ROOT_TROPHY = [
    "..p....p....p...",
    "..oP..oPo..Po...",
    "...oB.oBo.Bo....",
    "...oBBoBoBBo....",
    "....oBBBBBo.....",
    "...oLHHHHHMo....",
    "..oLHHMMMMMDo...",
    "..oHoYYMMYYoDo..",
    "..oHMooMMooMDo..",
    "..oHMMMDDMMMDo..",
    "..oMMPMMMMPDDo..",
    "...oMMoAAoMDo...",
    "...oDMMooMDDo...",
    "....oDDDDDDo....",
    ".....oooooo.....",
    "................",
]
draw(ROOT_TROPHY, {"o": "140c08", "L": "7a5236", "H": "5e3e28", "M": "44291a", "D": "2c1a10", "P": "6a3a8e", "p": "9a62c0",
                   "B": "3a2416", "A": "c8781a", "Y": "ffc23a"}, "rootmother_trophy")
# Stormscale: a dark slate scale with a bright lightning crack across it (Sereth the Storm Wyrm, gear tier 14 part).
STORMSCALE = [
    "................",
    "................",
    "......oooo......",
    ".....oLLHHo.....",
    "....oLHHHMMo....",
    "...oLHHHWMMDo...",
    "...oHHHWBMMDo...",
    "..oHHMWBMMMDDo..",
    "..oHMMBWWMMDDo..",
    "..oMMMMMBWMDDo..",
    "...oMMMMWBDDo...",
    "...oDMMMMBDDo...",
    "....oDDMDDDo....",
    ".....oDDDDo.....",
    "......oooo......",
    "................",
]
draw(STORMSCALE, {"o": "0c101a", "L": "5a7090", "H": "40546e", "M": "2c3a50", "D": "1e2838", "B": "3aa6e0", "W": "e6f8ff"}, "stormscale")

# Storm Wyrm trophy: its horned wedge head in profile with a glowing eye and a crackling mouth.
WYRM_TROPHY = [
    "................",
    ".hh.............",
    "..hh............",
    "...hhoooo.......",
    "....oLHHHoo.....",
    "...oLHWHHHHoo...",
    "...oHHHHHHHHHo..",
    "..oHHMMMHHHHHHo.",
    "..oHMMMMBBBBBBo.",
    "..oMMMMMbbbbbo..",
    "..oMMMMMMMMMo...",
    "...oDDMMDDDo....",
    "....oDDDDDo.....",
    ".....ooooo......",
    "................",
    "................",
]
draw(WYRM_TROPHY, {"o": "0c101a", "L": "5a7090", "H": "40546e", "M": "2c3a50", "D": "1e2838", "B": "8ad8ff", "b": "3aa6e0",
                   "W": "e6f8ff", "h": "807a68"}, "storm_wyrm_trophy")
# Echo Silver: a pale silver tuning fork glowing faintly blue (The Pale Choir, gear tier 15 part).
ECHO_SILVER = [
    "................",
    "....oo....oo....",
    "....oLo..oLo....",
    "....oHo..oHo....",
    "....oHo..oMo....",
    "....oHo..oMo....",
    "....oHoooHMo....",
    ".....oHHHMMo....",
    "......oHMDo.....",
    ".......oHo......",
    ".......oMo......",
    "......gogog.....",
    ".......oDo......",
    "......gogog.....",
    ".......ooo......",
    "................",
]
draw(ECHO_SILVER, {"o": "16181e", "L": "e6ecf2", "H": "bcc2ca", "M": "8e939c", "D": "62666e", "g": "8ad0e0"}, "echo_silver")

# Pale Choir trophy: the choirmaster's porcelain mask with hollow eyes and a singing mouth.
CHOIR_TROPHY = [
    "................",
    ".....oooooo.....",
    "....oPPPPPPo....",
    "...oPPPPPPPPo...",
    "...oPkkPPkkPo...",
    "...oPkgPPgkPo...",
    "...oPPPPPPPPo...",
    "...oPPPddPPPo...",
    "...oPPPkkPPPo...",
    "...oPPPkgPPPo...",
    "....oPPkkPPo....",
    "....oPPPPPPo....",
    ".....oPPPPo.....",
    "......oooo......",
    "................",
    "................",
]
draw(CHOIR_TROPHY, {"o": "2e2c3e", "P": "e8eaf2", "d": "c8cad6", "k": "1c1a26", "g": "8ad0e0"}, "pale_choir_trophy")
# Oathsteel: a dark steel ingot with a red-gold oath rune (Sir Aldric the Oathbreaker, gear tier 16 part).
OATHSTEEL = [
    "................",
    "................",
    "................",
    "................",
    ".....oooooooo...",
    "....oLHHHHHHMo..",
    "...oLHHHrHHHMo..",
    "..oLHHHrgrHHMDo.",
    "..oHHHHHrHHHMDo.",
    "..oMMMMMMMMMMDo.",
    "..oDDDDDDDDDDDo.",
    "...ooooooooooo..",
    "................",
    "................",
    "................",
    "................",
]
draw(OATHSTEEL, {"o": "0c0c10", "L": "6a6a78", "H": "42424e", "M": "2c2c36", "D": "1c1c24", "r": "b03634", "g": "d0aa48"}, "oathsteel")

# Oathbreaker trophy: Sir Aldric's great helm with the burning visor slit and the snapped gold circlet.
OATH_TROPHY = [
    "................",
    "...g..g...g.....",
    "...ggggggggg....",
    "...oHHHHHHHo....",
    "...oHHHHHHHo....",
    "...oHHHHHHHo....",
    "...orrRrRrro....",
    "...okkkkkkko....",
    "...oHHHLHHHo....",
    "...oHkHLHkHo....",
    "...oHHHLHHHo....",
    "...oHkHLHkHo....",
    "...oMMMMMMMo....",
    "....ooooooo.....",
    "................",
    "................",
]
draw(OATH_TROPHY, {"o": "0c0c10", "H": "383842", "L": "50505c", "M": "26262e", "k": "0c0c10", "r": "ff4a1e", "R": "ffa070",
                   "g": "d0aa48"}, "oathbreaker_trophy")
print("wrote item icons")
