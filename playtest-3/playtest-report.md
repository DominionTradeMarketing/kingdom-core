# Kingdom Core agent play test

## PASS — Join the server

- accepted the server texture pack prompt
- server ready: {"ready":true,"allGates":true,"center":[0,64,0],"spawn":[0,64,130],"npcs":{"alchemist":[-98,64,36],"king":[0,80,-121],"dungeon_scout":[-109,64,-105],"gate_guard":[5,64,137],"stablemaster":[22,78,-113],"banker":[-20,64,3],"class_master":[82,64,-100],"clan_registrar":[106,64,-15],"market_trader":[-16,64,3],"blacksmith":[43,64,46],"tavern":[-88,64,76],"jeweler":[-12,64,3],"quest_board":[19,64,37]},"gates":{"oathbreaker":[599,64,3987,"minecraft:overworld"],"storm_wyrm":[-2086,102,-2983,"minecraft:overworld"],"rootmother":[-2298,64,2233,"minecraft:overworld"],"lich":[47,64,-610,"minecraft:overworld"],"hydra":[-493,70,1222,"minecraft:overworld"],"minoshroom":[-985,112,126,"minecraft:overworld"],"alpha_yeti":[2,125,-2455,"minecraft:overworld"],"snow_queen":[242,72,-2462,"minecraft:overworld"],"ur_ghast":[1689,142,-266,"minecraft:overworld"],"drowned_bishop":[1720,65,2107,"minecraft:overworld"],"pale_choir":[2825,71,-2650,"minecraft:overworld"],"forge_titan":[2954,64,473,"minecraft:overworld"],"naga":[-250,69,-296,"minecraft:overworld"],"knight_phantom":[-980,64,-938,"minecraft:overworld"]},"views":{"west-gate":[-137,67,25,-148,66,22],"east-gate":[136,67,21,145,66,18],"north-wall-outside":[-90,75,-147,-58,61,-162],"wall-tower":[-54,75,-147,-73,77,-147],"castle-entrance":[0,78,-94,0,81,-104],"throne-room":[0,78,-106,0,81,-122],"keep-stairs":[-6,78,-107,-11,82,-115],"fountain":[9,64,27,0,65,18],"market-square":[12,64,30,-12,67,6],"market-hall":[-16,64,13,-16,67,2],"bounty-board":[15,64,31,14,66,38],"orchard":[-66,69,-17,-88,65,-23],"herb-garden":[-83,69,57,-64,64,39],"tavern-garden":[-130,67,52,-121,64,66],"training-yard":[82,69,16,98,64,33],"workshop":[65,67,59,62,65,43],"house-yard":[-23,68,124,-19,64,121],"pen":[107,64,87,107,64,77],"well":[71,66,90,65,65,84]},"wild":[900,150,0]}
- health bar: 1148 red of 1215 pixels (bottom scale 1.5)
- joined as Dev at -10, 64, 125, client mods: sodium, xaerominimap, xaeroworldmap, twilightforest, geckolib, regions_unexplored, lithostitched
- screenshot `01-first-join-guide.png`
- screenshot `02-hud-after-join.png`

<details><summary>chat (1)</summary>

    Welcome! 32 bread is in your bag for the road.

</details>

## PASS — Setup (admin commands)


<details><summary>chat (8)</summary>

    Gamerule doDaylightCycle is now set to: false
    Set the time to 6000
    Gamerule doWeatherCycle is now set to: false
    Set the weather to clear
    Gamerule doMobSpawning is now set to: false
    Applied effect Resistance to Lv 1 [Wanderer] Dev
    Applied effect Saturation to Lv 1 [Wanderer] Dev
    Applied effect Regeneration to Lv 1 [Wanderer] Dev

</details>

## PASS — Wild sites: natural ruins and camps, guards, your own share, the journal

- bog_hovel: none generated near spawn (Looking for the nearest bog_hovel... / No bog_hovel within 1600 blocks (it only generates in its own biomes).)
- desert_ruin: none generated near spawn (Looking for the nearest desert_ruin... / No desert_ruin within 1600 blocks (it only generates in its own biomes).)
- frozen_outpost: none generated near spawn (Looking for the nearest frozen_outpost... / No frozen_outpost within 1600 blocks (it only generates in its own biomes).)
- screenshot `03-wild-bandit_camp.png`
- screenshot `04-wild-ruined_watchtower.png`
- screenshot `05-wild-wayside_shrine.png`
- screenshot `06-wild-travelers_camp.png`
- screenshot `07-wild-fallen_keep.png`
- screenshot `08-wild-barrow.png`
- screenshot `09-wild-hunters_lodge.png`
- screenshot `10-wild-guards.png`
- screenshot `11-wild-cache-share.png`
- screenshot `12-journal.png`

<details><summary>chat (53)</summary>

    Set the time to 6000
    No entity was found
    Looking for the nearest bandit_camp...
    WILD_SITE bandit_camp cache 52 67 -289 view 52 67 -277 tier 0
    Wild lands
    No entity was found
    Looking for the nearest ruined_watchtower...
    WILD_SITE ruined_watchtower cache 441 71 44 view 441 70 56 tier 1
    Leaving town. Tier 1 lands: pests and petty thieves.  (Lv 1+)
    No entity was found
    Looking for the nearest wayside_shrine...
    ⚔ Ruined Watchtower: guards! Beat them to open the cache.
    Tunnel Goblin stole 4 coins. Kill it to get them back.
    WILD_SITE wayside_shrine cache -251 72 27 view -251 70 39 tier 0
    Back in the safe lands around town.
    Killed 3 entities
    Looking for the nearest travelers_camp...
    WILD_SITE travelers_camp cache -506 63 -174 view -506 63 -162 tier 1
    Leaving town. Tier 1 lands: pests and petty thieves.  (Lv 1+)
    No entity was found
    Looking for the nearest fallen_keep...
    WILD_SITE fallen_keep cache -823 78 -437 view -823 78 -425 tier 2
    Tier 2 lands: trolls, elves and ambushes.  (Lv 10+)
    No entity was found
    Looking for the nearest barrow...
    ⚔ Fallen Keep: guards! Beat them to open the cache.
    Entering The Shallows. Tunnels near the surface: goblins and spiders.  Tier 2 (Lv 10+)
    Back under the open sky.
    WILD_SITE barrow cache 215 67 168 view 215 68 180 tier 0
    Back in the safe lands around town.
    Killed 3 entities
    Looking for the nearest hunters_lodge...
    WILD_SITE hunters_lodge cache 213 67 -172 view 213 76 -160 tier 0
    No entity was found
    Looking for the nearest bog_hovel...
    No bog_hovel within 1600 blocks (it only generates in its own biomes).
    Looking for the nearest desert_ruin...
    No desert_ruin within 1600 blocks (it only generates in its own biomes).
    Looking for the nearest frozen_outpost...
    No frozen_outpost within 1600 blocks (it only generates in its own biomes).
    Looking for the nearest bandit_camp...
    WILD_SITE bandit_camp cache 340 68 -257 view 340 66 -245 tier 1
    Leaving town. Tier 1 lands: pests and petty thieves.  (Lv 1+)
    ⚔ Bandit Camp: guards! Beat them to open the cache.
    Reset the bandit_camp cache at 340, 68, -257.
    ⚔ Bandit Camp: guards! Beat them to open the cache.
    bandit_camp at 340, 68, -257, tier 1, found by 1, looted by 0, guards alive 3
    Teleported Lv 2 [Wanderer] Dev to 338.500000, 68.000000, -256.500000
    Beat the guards first (3 left).
    Killed 3 entities
    Bandit Camp is clear. Open the cache!
    📜 New journal page: A Bandit's Ledger  [Read]
    No entity was found

</details>

## PASS — World ambience: fireflies, falling leaves, pollen, birds

- ambience: 56 fireflies, 820 leaves, 994 motes, 0 mist, 6 birds
- screenshot `13-ambience-night-fireflies.png`
- screenshot `14-ambience-day-leaves.png`

<details><summary>chat (15)</summary>

    Set own game mode to Spectator Mode
    Spread 1 player(s) around 420.5, 60.5 with an average distance of 0.00 blocks apart
    Set own game mode to Survival Mode
    Ruined Watchtower is clear. Open the cache!
    Placed "minecraft:fancy_oak" at 424, 70, 65
    Placed "minecraft:fancy_oak" at 415, 70, 64
    Placed "minecraft:fancy_oak" at 422, 70, 56
    Placed "minecraft:fancy_oak" at 417, 70, 58
    Placed "minecraft:fancy_oak" at 427, 70, 61
    Changed the block at 413, 69, 68
    No entity was found
    Set the weather to clear
    Set the time to 18000
    Set the time to 6000
    Set the time to 6000

</details>

## PASS — Watchtowers: a tower on a hilltop, the view from the top, ringing the bell

- bell at 744, 189, -696 is Block{minecraft:bell}[attachment=floor,facing=west,powered=false], player 2.0 blocks away at y 189.0, striking its west side
- watchtower: Ravenhold Watch at 744, 189, -696
- screenshot `15-tower-from-the-hill.png`
- screenshot `16-tower-dusk-signal-fire.png`
- screenshot `17-tower-view-from-the-top.png`
- screenshot `18-tower-hud-explore-line.png`
- screenshot `19-tower-survey-done.png`

<details><summary>chat (16)</summary>

    Set the time to 6000
    Set the weather to clear
    Finding the nearest hilltop and loading its land...
    Loading the land at Ravenhold Watch (744 -696): 0 of 49 chunks
    Loading the land at Ravenhold Watch (744 -696): 0 of 49 chunks
    Loading the land at Ravenhold Watch (744 -696): 9 of 49 chunks
    Loading the land at Ravenhold Watch (744 -696): 12 of 49 chunks
    Loading the land at Ravenhold Watch (744 -696): 25 of 49 chunks
    TOWER Ravenhold Watch bell 744 189 -696
    Tier 3 lands: real threats. Bring gear and a plan.  (Lv 20+)
    Set the time to 13000
    Set the time to 6000
    TOWER_TOP Ravenhold Watch
    Ravenhold Watch: climb it and ring the bell to survey the land
    Surveyed Ravenhold Watch. Marking what you can see...
    Ravenhold Watch: 2 new places marked on your map. Fast travel here is unlocked. [Open map]

</details>

## PASS — Wild roads: the road on from a town road's end

- standing on Dirt / Dirt Path at 0, 91, 302
- screenshot `20-road-start.png`
- screenshot `21-road-dusk-lanterns.png`
- screenshot `22-road-overview.png`
- screenshot `23-road-bridge.png`
- screenshot `24-road-bridge-night.png`
- screenshot `25-road-tower-steps.png`

<details><summary>chat (41)</summary>

    Set the time to 6000
    Set the weather to clear
    Teleported Lv 3 [Wanderer] Dev to 0.500000, 104.000000, 430.500000
    Tier 1 lands: nearly home.  (Lv 1+)
    Planning the roads and loading the land...
    Still planning the roads (28 roads so far, 1 places to go, 28547 heights read)...
    Still planning the roads (28 roads so far, 1 places to go, 28547 heights read)...
    Still planning the roads (28 roads so far, 1 places to go, 28547 heights read)...
    Still planning the roads (28 roads so far, 1 places to go, 28547 heights read)...
    Still planning the roads (28 roads so far, 1 places to go, 28547 heights read)...
    Still planning the roads (28 roads so far, 1 places to go, 28547 heights read)...
    Still planning the roads (28 roads so far, 1 places to go, 28547 heights read)...
    Still planning the roads (28 roads so far, 1 places to go, 28547 heights read)...
    Still planning the roads (28 roads so far, 1 places to go, 28547 heights read)...
    Still planning the roads (28 roads so far, 1 places to go, 28547 heights read)...
    Still planning the roads (28 roads so far, 1 places to go, 28547 heights read)...
    ROAD Town to Ashfall Tower, 1019 blocks, start 0 92 302, paved 144 of 144 cells, blocked 0, biggest step 1.0, jumps 2, half steps and stairs 72, deepest cut 4, pillars 0 (route found in 8384 steps; stretch 1 built (144 blocks); stretch 2 built (144 blocks); stretch 3 built (144 blocks))
    Set the time to 13000
    Set the time to 6000
    Set own game mode to Spectator Mode
    Teleported Lv 3 [Wanderer] Dev to 0.090517, 103.381776, 296.769059
    Back in the safe lands around town.
    Teleported Lv 3 [Wanderer] Dev to 0.090517, 103.381776, 296.769059
    Teleported Lv 3 [Wanderer] Dev to 0.500000, 91.940000, 302.500000
    Set own game mode to Survival Mode
    Leaving town. Tier 1 lands: pests and petty thieves.  (Lv 1+)
    Set the time to 6000
    BRIDGE demo at 11 87 314: 10 cells over a dug pool, deck y 87, water y 85
    Set own game mode to Spectator Mode
    Set the time to 13000
    Set the time to 6000
    Set own game mode to Survival Mode
    Loading the far end of the road and its tower...
    Loading the road's far end at Ashfall Tower: 6 of 28 chunks (0 ready)
    Loading the road's far end at Ashfall Tower: 21 of 28 chunks (0 ready)
    REACH Ashfall Tower: walkable from the road to the door, 68 blocks, biggest step 1.0 (door 680 223 902; {7:3=built (144 blocks), 7:22=built, 7:21=built, 7:0=built (144 blocks), 7:1=built (144 blocks), 7:2=built (144 blocks)})
    Set own game mode to Spectator Mode
    Tier 3 lands: real threats. Bring gear and a plan.  (Lv 20+)
    Ashfall Tower: climb it and ring the bell to survey the land
    Teleported Lv 3 [Wanderer] Dev to 0.500000, 91.940000, 302.500000
    Set own game mode to Survival Mode

</details>

## PASS — Lighting: how bright the town, the night, the wilds and an unlit cave room look

- shaders: off (plain Minecraft light)
- town-noon: brightness 88 of 255, 0% of the ground nearly black (at Minecraft's 50% brightness: 88)
- town-midnight: brightness 82 of 255, 1% of the ground nearly black (at Minecraft's 50% brightness: 67)
- wilds-midnight: brightness 46 of 255, 5% of the ground nearly black (at Minecraft's 50% brightness: 32)
- open-ground-midnight: brightness 34 of 255, 9% of the ground nearly black (at Minecraft's 50% brightness: 23)
- cave-room-unlit: brightness 27 of 255, 14% of the ground nearly black (at Minecraft's 50% brightness: 18)
- cave-room-held-torch: brightness 35 of 255, 17% of the ground nearly black (at Minecraft's 50% brightness: 24)
- cave-room-one-torch: brightness 57 of 255, 5% of the ground nearly black (at Minecraft's 50% brightness: 44)
- screenshot `26-light-town-noon-at-50.png`
- screenshot `27-light-town-noon.png`
- screenshot `28-light-town-midnight-at-50.png`
- screenshot `29-light-town-midnight.png`
- screenshot `30-light-wilds-midnight-at-50.png`
- screenshot `31-light-wilds-midnight.png`
- screenshot `32-light-open-ground-midnight-at-50.png`
- screenshot `33-light-open-ground-midnight.png`
- screenshot `34-light-cave-room-unlit-at-50.png`
- screenshot `35-light-cave-room-unlit.png`
- screenshot `36-light-cave-room-held-torch-at-50.png`
- screenshot `37-light-cave-room-held-torch.png`
- screenshot `38-light-cave-room-one-torch-at-50.png`
- screenshot `39-light-cave-room-one-torch.png`
- screenshot `40-ore-wall.png`

<details><summary>chat (71)</summary>

    Lv 3 [Wanderer] Dev is not riding any vehicle
    Set the weather to clear
    Tier 1 lands: nearly home.  (Lv 1+)
    Set the time to 6000
    Teleported Lv 3 [Wanderer] Dev to 0.500000, 66.000000, 0.500000
    Entering the town (protected)
    Back in the safe lands around town.
    Set the time to 18000
    Spread 1 player(s) around 0.5, 220.5 with an average distance of 0.00 blocks apart
    Wild lands
    Teleported Lv 3 [Wanderer] Dev to -0.500000, 105.000000, 220.500000
    Set own game mode to Spectator Mode
    Teleported Lv 3 [Wanderer] Dev to 0.500000, 185.000000, 4.500000
    Entering the town (protected)
    Successfully filled 625 block(s)
    Successfully filled 100 block(s)
    Set own game mode to Survival Mode
    Teleported Lv 3 [Wanderer] Dev to 0.500000, 185.000000, 6.500000
    Set the time to 6000
    Set own game mode to Spectator Mode
    Teleported Lv 3 [Wanderer] Dev to 0.500000, 185.000000, 4.500000
    Successfully filled 725 block(s)
    Successfully filled 578 block(s)
    Successfully filled 121 block(s)
    Successfully filled 55 block(s)
    Successfully filled 2 block(s)
    Changed the block at 2, 185, -4
    Set own game mode to Survival Mode
    Teleported Lv 3 [Wanderer] Dev to 0.500000, 185.000000, 4.500000
    Replaced a slot on Lv 3 [Wanderer] Dev with [Torch]
    Replaced a slot on Lv 3 [Wanderer] Dev with [Air]
    Changed the block at 4, 185, 0
    Changed the block at -4, 185, -6
    Changed the block at -4, 186, -6
    Changed the block at -4, 187, -6
    Changed the block at -4, 188, -6
    Changed the block at -3, 185, -6
    Changed the block at -3, 186, -6
    Changed the block at -3, 187, -6
    Changed the block at -3, 188, -6
    Changed the block at -2, 185, -6
    Changed the block at -2, 186, -6
    Changed the block at -2, 187, -6
    Changed the block at -2, 188, -6
    Changed the block at -1, 185, -6
    Changed the block at -1, 186, -6
    Changed the block at -1, 187, -6
    Changed the block at -1, 188, -6
    Changed the block at 0, 185, -6
    Changed the block at 0, 186, -6
    Changed the block at 0, 187, -6
    Changed the block at 0, 188, -6
    Changed the block at 1, 185, -6
    Changed the block at 1, 186, -6
    Changed the block at 1, 187, -6
    Changed the block at 1, 188, -6
    Changed the block at 2, 185, -6
    Changed the block at 2, 186, -6
    Changed the block at 2, 187, -6
    Changed the block at 2, 188, -6
    Changed the block at 3, 185, -6
    Changed the block at 3, 186, -6
    Changed the block at 3, 187, -6
    Changed the block at 3, 188, -6
    Successfully filled 2 block(s)
    Successfully filled 4 block(s)
    Changed the block at -2, 185, -3
    Changed the block at 2, 185, -3
    Teleported Lv 3 [Wanderer] Dev to 0.500000, 185.000000, 0.500000
    Teleported Lv 3 [Wanderer] Dev to 0.500000, 64.000000, 130.500000
    Successfully filled 581 block(s)

</details>

## PASS — Finish


## Skipped (this change doesn't touch them; main and the nightly run test every section)

- Town, HUD and building names
- Map: landmark names on Xaero's minimap and world map
- Town NPCs: dialogs, shops, unbreakable rolled weapon
- Mounts: Stablemaster, whistle, ride, Mount Journal
- Key screens (J quest log, N bestiary, K skills, O party, H guide, I kingdom book)
- Kingdom menu: one key, a tab for every screen, buttons in the inventory
- Player levels: XP, level up, HUD bar, Level screen
- Classes and skills (Class Master)
- Party
- Loot pouch, item magnet, loot beams, death grave, daily contracts, world events, titles
- Held weapons
- Combat: Better Combat swings, dodge, damage numbers, heavy attack
- Naga gate and arena
- Fast travel (Xaero's map button, town and Naga gate)
- Party and clan mates: outline, head markers, map faces; enemies on the minimap
- World enemies
- Rare bosses
- Clan: Heart, Keep, Steward and raid
- Caves: marked cave entrances you can walk down

