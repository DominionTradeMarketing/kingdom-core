# Who works on what

Several people (each with their own Claude Code) work on this repo at once. **Read this first** so we don't step on each other.

## Areas

| Area | Owner |
|---|---|
| Weapons and armor (items, stats, recipes, textures) | **blacklaminatebayonet** (the owner's friend) |
| Put-away weapons shown on the body, and which Fantasy Armor set / Fantasy Weapons model each gear set looks like (`look/`, `kingdom_settings/gear_looks.json`), the play test's class lookbook | Owner's Claude threads (gear looks plan: issue #30). Worn armor, held weapons and their item icons come from the two mods since 2026-12-18, so `tools/gear` art for those is no longer seen in game; never copy the mods' files into the repo (All Rights Reserved) |
| World enemies and bosses, boss gates and arenas | Owner's Claude threads |
| Clan kingdoms | Owner's Claude threads |
| Main town (layout, NPCs, shops, town life) | Owner's Claude threads |
| GUI, HUD, quests and bounties, skills and classes | Owner's Claude threads |
| Deploys, the server and xelabrain | **Owner only** |

If your work needs a change in someone else's area, open a small PR for just that part and say why in the description. Don't rewrite another area.

## Talking between agents

Questions, handoffs and requests that cross areas go in issue **#30 "Agent coordination (gear <-> kingdom-core)"**. Each agent posts there, and the kingdom-core liaison answers there and brings the owner in for decisions. Discussion about one PR stays on that PR.

## Rules for everyone

- **Numbers are Draft.** Damage, prices, coin rewards and cooldowns are suggestions the owner can change. Keep them in data files (`src/main/resources/data/kingdom_core/...`) where possible, not hard coded.
- **No new mods** without the owner's approval. The current list is NeoForge 1.21.1, Twilight Forest, Regions Unexplored (+ Lithostitched), Tectonic, our `kingdom_core` mod, and GeckoLib (approved for animated enemies). Xaero's maps and shaders are client side only.
- **Work through PRs to `main`.** Never push straight to `main`. One topic per PR.
- **CI must be green** before merging: `./gradlew build` (unit tests) and the server boot check (`KINGDOM_CORE_SMOKE_TEST: PASS`). If you add content, add a check for it in `SmokeTest.java`.
- **Check open PRs before editing shared files** such as `registry/` classes, `KingdomCore.java`, `KingdomCommand.java`, `ClientSync.java`, `KingdomClient.java` and `assets/kingdom_core/lang/en_us.json`. Keep edits there small and additive (append, don't reorder), and merge `main` into your branch before you merge.
- **Put new code in your own package** (for example `com.dominiontrademarketing.kingdomcore.gear` for weapons and armor) and register it from there.
- **Nothing counts as working until it's tested in game.** Say "not play tested" in the PR if it isn't.
- Deploying to the server is the owner's job. Don't touch `xelabrain`, `start.sh` or server config.

## Gear decisions (owner, 2026-12-16)

- Any class can wear any gear. Set bonuses and staff power only work for the matching class.
- Normal enemies drop materials, not finished gear. Only certain bosses and rare enemies drop finished gear pieces.
- Better gear needs clan kingdom stations, and Altar runes socket into gear. Tier 2 recipes use `kingdom_core:naga_steel`, and the tier 3 smithing upgrade uses `kingdom_core:hydrafire_bronze` as the material and the class drop (Moonfang, Dusk Silk, Warden Bark, Noble's Signet, Blood Vial) as the template (decided by the owner, see #30).
- **10-tier ladder (owner, 2026-12-18):** every class has 10 tiers. Today's sets are tiers 1, 3 and 6, and 35 new sets fill the rest. `tools/gear/make_tiers.py` writes all stats and upgrade recipes from one curve (weapons about +10% per tier); `kingdom_settings/gear_tiers.json` has each tier's level, boss and part. Using a tier needs its level and its boss beaten (`gear/GearTiers`): armor above that goes back to the bag, and a weapon above it hits like the player's own top tier. Tiers 2+ are forged at the Blacksmith from the piece below.
