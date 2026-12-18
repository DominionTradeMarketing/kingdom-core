# Twilight Forest: bosses only

We use Twilight Forest for its 8 bosses, fought in our own dungeon raids. Its dimension, portal, structures and gear
are not part of the game (decision 2026-12-18: "trim it down into just the bosses"; boss weapons cut by card).

## What the bosses drop (per player, rolled by `dungeon/BossLoot`)

Overrides live in `src/main/resources/data/twilightforest/loot_table/entities/`. Draft numbers.

| Boss | Drops | Used for |
|---|---|---|
| Naga | 3-5 naga scale | Naga Steel alloy (tier 3), cleric quest |
| Lich | 1-2 exanimate essence, 1-2 ender pearl | Lichbound Silver alloy (tier 4) |
| Minoshroom | 2-3 silver ingot, 1-2 meef stroganoff | Silverthorn gear (tier 5), healing food |
| Hydra | 2-3 fiery blood, 2-3 hydra chop | Hydrafire Bronze alloy + Fiery Ingot (tier 6), food |
| Knight Phantoms | 2-3 deepsteel ingot (from `knight_phantom_defeated`; the per-knight table is empty) | Deepsteel gear (tier 7) |
| Ur-Ghast | 2-3 carminite, 1-2 fiery tears | Ghastglass Steel alloy (tier 8) |
| Alpha Yeti | 2-3 alpha yeti fur | Frostforged Steel alloy (tier 9) |
| Snow Queen | 8 packed ice, 3-5 gold ingot | Crownmetal (tier 10) |

Every boss also drops its **trophy on a player's first clear only** (`dungeon/TwilightTrim.forClear`). Trophy +
paper = banner pattern (Twilight Forest recipe, kept).

Cut: Lich scepters and enchanted gold armor, bones, Minotaur axe, Knight Phantom knightmetal tools and phantom armor,
ice bombs, Snow Queen bows, snowballs, excess food and materials.

## Recipes

All 62 Twilight Forest equipment recipes (and the Mystic Crown) are switched off with a `neoforge:false` condition in
`data/twilightforest/recipe/`, so no Twilight gear can beat the gear ladder. `fiery_ingot_crafting` stays (alloy part).
Decoration, wood and food recipes stay.

## Tooltips

`client/TwilightTooltips` adds a gold line to each kept item saying what it is for. Update it if an alloy recipe in
`kingdom_recipes/forge.json` changes its inputs.

## Boot check

`TwilightTrim.selfTest` (in the CI boot check): every gate boss drops something and a trophy, repeat clears drop no
trophy, no boss drops damageable Twilight items, at most 24 items per roll, no recipe makes Twilight gear, and the
Fiery Ingot recipe still exists.
