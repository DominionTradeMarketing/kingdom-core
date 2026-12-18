# Vanilla cuts

Person 2026-12-18: "cut anything vanilla that could disturb things". Cards: close the Nether and the End; remove enchanting.
Code: `qol/VanillaCuts`. Boot check: `VanillaCuts.selfTest`.

| Cut | How |
|---|---|
| Diamond sword, axe, helmet, chestplate, leggings, boots | recipes off (`data/minecraft/recipe`, `neoforge:false`) |
| All netherite upgrades, netherite template copy, mace | recipes off |
| Diamond/netherite weapons + armor, netherite template, mace, heavy core, trident, totem of undying, enchanted golden apple | tag `#kingdom_core:cut_vanilla`: stripped from every loot roll (global loot modifier `kingdom_core:strip_cut_vanilla`) and from villager / wandering trader offers |
| Vanilla enchanting (card: remove) | enchanting table screen never opens (the kingdom Enchanter's Altar still opens its rune screen), anvil won't apply books or enchanted gear, enchanted books are in the cut tag, every loot roll and villager offer comes out unenchanted, and gear players already hold loses its enchantments (checked every 5 s) |
| Nether, End, Twilight Forest dimension | portals don't light, travel there is cancelled, anyone inside is sent to world spawn (creative/spectator exempt) |

Kept on purpose: diamond pickaxe, shovel and hoe (mining tools, no combat role), diamonds and netherite ingots as
materials, golden apples, potions (the Apothecary brews them).

Daily chest: the enchanted book became 1-2 geodes (Jeweler cracks them) and the diamond sword became 2 diamonds.
