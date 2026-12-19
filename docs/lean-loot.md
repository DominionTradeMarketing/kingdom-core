# Lean loot

Person, 2026-12-18: "I only want stuff that's relevant to player experience. There's a lot of stuff I pick up that
literally has no use." Cut list approved on the thread card (all 5 groups).

**Rule:** every pickup crafts gear, feeds a quest or the kingdom, heals, or is coins. Anything else stops dropping and
its worth is paid as coins (same idea as Diablo 4 "Loot Reborn": fewer drops, each one matters).

## What was cut

| Group | Items | Instead |
|---|---|---|
| Trophies with no use | Banshee Veil, Burrower Fang, Crone Brew, Cursed Wrap, Goblin Trinket, Harpy Feather, Sand Gel, Scorpion Stinger, Thorn Hide, Wisp Essence, Troll Tooth, Manor Key | +1 kill coin for the 12 enemies in `economy.json` `kill_coin_bonus` |
| Vanilla XP | XP orbs (kills, ores, furnaces, breeding, fishing, bottles), XP bottles in loot, green XP number on the HUD | Nothing: the player Level has its own XP |
| Enemy filler | snowballs, sand, cobblestone, mud, clay, moss, sticks, sweet berries, red mushrooms, packed ice, rotten flesh, torches, glass bottles | kill coins |
| Chest junk (Wild Caches, Daily Chest, world events) | torches, maps, compasses, spyglasses, cobwebs, candles, leads, name tags, leather boots, bows, iron/diamond swords, horse armor, saddles, books, honey, XP bottles, rabbit hide, emeralds | emeralds became rough gems (Jeweler, sockets, Gemforged); Wild Cache coins 25 -> 35 (quiet sites 10 -> 15) |
| World | chickens laying eggs | kingdom farms still make eggs for the clan stores |
| Decorative plants and crystals | flowers (vanilla + Regions Unexplored), RU shrubs, branches, vines, grasses, leaf litter, bioshrooms, prismarite (incl. Hanging Prismarite), dead bush, glow lichen, petals, seagrass: drop nothing unless broken with **shears** (card 09:10 UTC). Vanilla short/tall grass + ferns keep dropping seeds | block tag `#kingdom_core:shears_only_decor`, `LeanLoot.onBlockDrops` |
| Twilight Forest critters | fireflies (dungeon arena wall lights), cicadas, moonworms drop nothing when broken | - |

Kept: drops used in gear recipes, ores and gems, food (it heals), bones, string, spider eyes, arrows, slimeballs,
leather, feathers, things a player mines or chops. Twilight Forest drops: see the Twilight Forest thread (PR 155).

The cut items are still registered: stacks already in bags keep working, sell to the Market Trader and count for
collections they still belong to.

## Where it lives

- Loot tables: `data/kingdom_core/loot_table/{entities,wild,gameplay}` (hand edited). The Daily Chest table is left alone (the vanilla-cuts PR 163 rewrites it); `LeanLoot.swap` turns any cut item it rolls into rough gems when the chest is opened.
- `qol/LeanLoot.java`: no XP orbs (EntityJoinLevelEvent), no chicken eggs (eggTime held), `CUT` list, boot check that
  rolls every kingdom_core enemy/cache/chest table 40 times and fails on any cut item.
- `economy.json` `kill_coin_bonus`, read by `LeanLoot.killBonus` (own reload listener), used by `Coins.killReward` (party share too).
- Party kills no longer hand out vanilla XP (`PartyManager.shareKill`); Level XP sharing is in `level/Levels`.
- Bestiary pages list "N coins a kill" (`tools/bestiary/make_bestiary.py`, re-run after changing loot or bonuses).
- Titles: the Monster Trophies collection only lists trophies that still drop.

When adding a new drop: give it a use (recipe, quest, kingdom, food) or don't add it.

## Loot notes in chat

Person, 2026-12-18 09:20 UTC: "It should tell you what important loot you get in chat." `qol/LootNotes` sends one
gold chat line, `✦ Loot: Rough Ruby x3, Steel Longsword`, for pickups that matter: weapons, armor, shields, items of
rare/epic rarity and item tag `#kingdom_core:notable_loot` (gems, geodes, silver/deepsteel, gear alloys, Moonfang,
Noble's Signet, Golem Crystal, Blood Vial, diamonds, golden apples, ender pearls, Twilight Forest trophies). Pickups
within one second are grouped; names are hoverable. Covers ground pickups, the loot pouch and boss loot. Junk stays quiet.

## Loot that skipped the pouch (2026-12-18)

Person: "Look how crowded my inventory gets from normal gameplay, fix it with our systems." The screenshot had pouch
loot (string, bones, leather, hides, blood) and five single healing potions in the bag. Causes and fixes:

- Loot the game hands over without a pick-up went straight to the bag: shared party/raid/event loot (`SharedLoot.give`),
  boss loot (`BossLoot`), world event rewards, the Daily Chest, rare boss items, Wild Cache overflow, kingdom station
  output. All of them now call `Pouch.give`: pouch items to the pouch, the rest to the bag. **New hand-outs use `Pouch.give` too.**
- Potions took a slot each. `qol/PotionStacks`: drinkable, splash and lingering potions stack to 16 (Draft); the empty
  bottle goes to the pouch (glass bottles are in `#kingdom_core:pouch`, Apothecary recipes take them from there).
- Archers shoot free arrows, so plain arrows only filled slots: `Pouch.spareArrows` sends an Archer's plain arrows to
  the pouch (pick-up, hand-outs, Stash) and raid supplies give Archers none. Other classes are unchanged.
