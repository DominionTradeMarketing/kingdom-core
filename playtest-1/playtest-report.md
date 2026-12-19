# Kingdom Core agent play test

## PASS — Join the server

- accepted the server texture pack prompt
- server ready: {"ready":true,"allGates":true,"center":[0,64,0],"spawn":[0,64,130],"npcs":{"alchemist":[-98,64,36],"king":[0,80,-121],"dungeon_scout":[-109,64,-105],"gate_guard":[5,64,137],"stablemaster":[22,78,-113],"banker":[-20,64,3],"class_master":[82,64,-100],"clan_registrar":[106,64,-15],"market_trader":[-16,64,3],"blacksmith":[43,64,46],"tavern":[-88,64,76],"jeweler":[-12,64,3],"quest_board":[19,64,37]},"gates":{"oathbreaker":[599,64,3987,"minecraft:overworld"],"storm_wyrm":[-2086,102,-2983,"minecraft:overworld"],"rootmother":[-2298,64,2233,"minecraft:overworld"],"lich":[47,64,-610,"minecraft:overworld"],"hydra":[-493,70,1222,"minecraft:overworld"],"minoshroom":[-985,112,126,"minecraft:overworld"],"alpha_yeti":[2,125,-2455,"minecraft:overworld"],"snow_queen":[242,72,-2462,"minecraft:overworld"],"ur_ghast":[1689,142,-266,"minecraft:overworld"],"drowned_bishop":[1720,65,2107,"minecraft:overworld"],"pale_choir":[2825,71,-2650,"minecraft:overworld"],"forge_titan":[2954,64,473,"minecraft:overworld"],"naga":[-250,69,-296,"minecraft:overworld"],"knight_phantom":[-980,64,-938,"minecraft:overworld"]},"views":{"west-gate":[-137,67,25,-148,66,22],"east-gate":[136,67,21,145,66,18],"north-wall-outside":[-90,75,-147,-58,61,-162],"wall-tower":[-54,75,-147,-73,77,-147],"castle-entrance":[0,78,-94,0,81,-104],"throne-room":[0,78,-106,0,81,-122],"keep-stairs":[-6,78,-107,-11,82,-115],"fountain":[9,64,27,0,65,18],"market-square":[12,64,30,-12,67,6],"market-hall":[-16,64,13,-16,67,2],"bounty-board":[15,64,31,14,66,38],"orchard":[-66,69,-17,-88,65,-23],"herb-garden":[-83,69,57,-64,64,39],"tavern-garden":[-130,67,52,-121,64,66],"training-yard":[82,69,16,98,64,33],"workshop":[65,67,59,62,65,43],"house-yard":[-23,68,124,-19,64,121],"pen":[107,64,87,107,64,77],"well":[71,66,90,65,65,84]},"wild":[900,150,0]}
- health bar: 1148 red of 1215 pixels (bottom scale 1.5)
- joined as Dev at -4, 64, 130, client mods: sodium, xaerominimap, xaeroworldmap, twilightforest, geckolib, regions_unexplored, lithostitched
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

## PASS — Player levels: XP, level up, HUD bar, Level screen

- screenshot `03-level-up.png`
- screenshot `04-level-screen.png`

<details><summary>chat (6)</summary>

    Level set to 1 (no rewards given for skipped levels).
    Unlocked Battle-Tested: A rolled weapon for your class (Uncommon or better)
    Reward: Searing Iron Sword of the Fallen King
    +900 XP, 4 level(s) up. Level 5.
    ⚒ Tier 2 gear unlocked: Steel! The Blacksmith can upgrade your tier 1 pieces to it. [[How]]
    Level set to 1 (no rewards given for skipped levels).

</details>

## PASS — Classes and skills (Class Master)

- warrior: learned 11/11 skills
- readability (not yet strict): ui-skills-warrior @scale 2 (960x540): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-warrior @scale 2 (960x540): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-warrior @scale 2 (960x540): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-warrior @scale 3 (640x360): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-warrior @scale 3 (640x360): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-warrior @scale 3 (640x360): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-warrior @scale 4 (480x270): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-warrior @scale 4 (480x270): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-warrior @scale 4 (480x270): text 'IV' has contrast 3.0:1 (needs 4.5)
- warrior: skill animations played 4 for 4 casts
- warrior: skill keys that fired: [Charge, Cleave, War Cry, Ground Slam]
- assassin: learned 11/11 skills
- readability (not yet strict): ui-skills-assassin @scale 2 (960x540): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-assassin @scale 2 (960x540): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-assassin @scale 2 (960x540): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-assassin @scale 3 (640x360): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-assassin @scale 3 (640x360): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-assassin @scale 3 (640x360): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-assassin @scale 4 (480x270): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-assassin @scale 4 (480x270): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-assassin @scale 4 (480x270): text 'IV' has contrast 3.0:1 (needs 4.5)
- assassin: skill keys that fired: [Backstab, Shadow Step, Smoke Bomb, Poison Blade]
- archer: learned 11/11 skills
- readability (not yet strict): ui-skills-archer @scale 2 (960x540): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-archer @scale 2 (960x540): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-archer @scale 2 (960x540): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-archer @scale 3 (640x360): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-archer @scale 3 (640x360): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-archer @scale 3 (640x360): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-archer @scale 4 (480x270): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-archer @scale 4 (480x270): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-archer @scale 4 (480x270): text 'IV' has contrast 3.0:1 (needs 4.5)
- archer: skill animations played 4 for 3 casts
- archer: skill keys that fired: [Triple Shot, Roll, Snare Arrow, Explosive Arrow]
- bastion: learned 11/11 skills
- readability (not yet strict): ui-skills-bastion @scale 2 (960x540): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-bastion @scale 2 (960x540): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-bastion @scale 2 (960x540): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-bastion @scale 3 (640x360): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-bastion @scale 3 (640x360): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-bastion @scale 3 (640x360): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-bastion @scale 4 (480x270): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-bastion @scale 4 (480x270): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-bastion @scale 4 (480x270): text 'IV' has contrast 3.0:1 (needs 4.5)
- bastion: skill keys that fired: [Taunt, Shield Wall, Shield Bash], didn't: [Guardian Link]
- mage: learned 11/11 skills
- readability (not yet strict): ui-skills-mage @scale 2 (960x540): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-mage @scale 2 (960x540): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-mage @scale 2 (960x540): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-mage @scale 3 (640x360): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-mage @scale 3 (640x360): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-mage @scale 3 (640x360): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-mage @scale 4 (480x270): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-mage @scale 4 (480x270): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-mage @scale 4 (480x270): text 'IV' has contrast 3.0:1 (needs 4.5)
- mage: skill animations played 3 for 2 casts
- mage: skill keys that fired: [Fireball, Frost Nova, Blink], didn't: [Chain Lightning]
- werewolf: learned 11/11 skills
- readability (not yet strict): ui-skills-werewolf @scale 2 (960x540): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-werewolf @scale 2 (960x540): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-werewolf @scale 2 (960x540): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-werewolf @scale 3 (640x360): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-werewolf @scale 3 (640x360): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-werewolf @scale 3 (640x360): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-werewolf @scale 4 (480x270): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-werewolf @scale 4 (480x270): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-werewolf @scale 4 (480x270): text 'IV' has contrast 3.0:1 (needs 4.5)
- werewolf: skill keys that fired: [Charge, Cleave, Ground Slam], didn't: [Feral Leap]
- berserker: learned 11/11 skills
- readability (not yet strict): ui-skills-berserker @scale 2 (960x540): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-berserker @scale 2 (960x540): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-berserker @scale 2 (960x540): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-berserker @scale 3 (640x360): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-berserker @scale 3 (640x360): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-berserker @scale 3 (640x360): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-berserker @scale 4 (480x270): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-berserker @scale 4 (480x270): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-berserker @scale 4 (480x270): text 'IV' has contrast 3.0:1 (needs 4.5)
- berserker: skill keys that fired: [Charge, Cleave, War Cry], didn't: [Reckless Swing]
- vampire: learned 11/11 skills
- readability (not yet strict): ui-skills-vampire @scale 2 (960x540): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-vampire @scale 2 (960x540): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-vampire @scale 2 (960x540): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-vampire @scale 3 (640x360): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-vampire @scale 3 (640x360): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-vampire @scale 3 (640x360): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-vampire @scale 4 (480x270): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-vampire @scale 4 (480x270): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-vampire @scale 4 (480x270): text 'IV' has contrast 3.0:1 (needs 4.5)
- vampire: skill keys that fired: [Backstab, Shadow Step, Blood Bite, Bat Swarm]
- hexblade: learned 11/11 skills
- readability (not yet strict): ui-skills-hexblade @scale 2 (960x540): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-hexblade @scale 2 (960x540): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-hexblade @scale 2 (960x540): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-hexblade @scale 3 (640x360): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-hexblade @scale 3 (640x360): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-hexblade @scale 3 (640x360): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-hexblade @scale 4 (480x270): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-hexblade @scale 4 (480x270): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-hexblade @scale 4 (480x270): text 'IV' has contrast 3.0:1 (needs 4.5)
- hexblade: skill keys that fired: [Backstab, Shadow Step, Poison Blade, Curse Brand]
- witch: learned 11/11 skills
- readability (not yet strict): ui-skills-witch @scale 2 (960x540): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-witch @scale 2 (960x540): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-witch @scale 2 (960x540): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-witch @scale 3 (640x360): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-witch @scale 3 (640x360): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-witch @scale 3 (640x360): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-witch @scale 4 (480x270): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-witch @scale 4 (480x270): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-witch @scale 4 (480x270): text 'IV' has contrast 3.0:1 (needs 4.5)
- witch: skill keys that fired: [Frost Nova, Witch Bolt, Blink], didn't: [Toad Curse]
- necromancer: learned 11/11 skills
- readability (not yet strict): ui-skills-necromancer @scale 2 (960x540): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-necromancer @scale 2 (960x540): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-necromancer @scale 2 (960x540): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-necromancer @scale 3 (640x360): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-necromancer @scale 3 (640x360): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-necromancer @scale 3 (640x360): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-necromancer @scale 4 (480x270): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-necromancer @scale 4 (480x270): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-necromancer @scale 4 (480x270): text 'IV' has contrast 3.0:1 (needs 4.5)
- necromancer: skill keys that fired: [Frost Nova, Soul Bolt, Chain Lightning, Grave Hounds]
- beastmaster: learned 11/11 skills
- readability (not yet strict): ui-skills-beastmaster @scale 2 (960x540): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-beastmaster @scale 2 (960x540): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-beastmaster @scale 2 (960x540): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-beastmaster @scale 3 (640x360): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-beastmaster @scale 3 (640x360): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-beastmaster @scale 3 (640x360): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-beastmaster @scale 4 (480x270): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-beastmaster @scale 4 (480x270): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-beastmaster @scale 4 (480x270): text 'IV' has contrast 3.0:1 (needs 4.5)
- beastmaster: skill keys that fired: [Triple Shot, Roll, Snare Arrow], didn't: [Hawk Strike]
- spirit_hunter: learned 11/11 skills
- readability (not yet strict): ui-skills-spirit_hunter @scale 2 (960x540): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-spirit_hunter @scale 2 (960x540): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-spirit_hunter @scale 2 (960x540): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-spirit_hunter @scale 3 (640x360): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-spirit_hunter @scale 3 (640x360): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-spirit_hunter @scale 3 (640x360): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-spirit_hunter @scale 4 (480x270): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-spirit_hunter @scale 4 (480x270): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-spirit_hunter @scale 4 (480x270): text 'IV' has contrast 3.0:1 (needs 4.5)
- spirit_hunter: skill keys that fired: [Triple Shot, Roll, Wisp Snare], didn't: [Spirit Arrow]
- paladin: learned 11/11 skills
- readability (not yet strict): ui-skills-paladin @scale 2 (960x540): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-paladin @scale 2 (960x540): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-paladin @scale 2 (960x540): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-paladin @scale 3 (640x360): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-paladin @scale 3 (640x360): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-paladin @scale 3 (640x360): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-paladin @scale 4 (480x270): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-paladin @scale 4 (480x270): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-paladin @scale 4 (480x270): text 'IV' has contrast 3.0:1 (needs 4.5)
- paladin: skill keys that fired: [Taunt, Shield Wall, Smite, Shield Bash]
- grave_knight: learned 11/11 skills
- readability (not yet strict): ui-skills-grave_knight @scale 2 (960x540): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-grave_knight @scale 2 (960x540): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-grave_knight @scale 2 (960x540): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-grave_knight @scale 3 (640x360): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-grave_knight @scale 3 (640x360): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-grave_knight @scale 3 (640x360): text 'IV' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-grave_knight @scale 4 (480x270): text 'II' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-grave_knight @scale 4 (480x270): text 'III' has contrast 3.0:1 (needs 4.5)
- readability (not yet strict): ui-skills-grave_knight @scale 4 (480x270): text 'IV' has contrast 3.0:1 (needs 4.5)
- grave_knight: skill keys that fired: [Taunt, Shield Wall, Grave Strike], didn't: [Guardian Link]
- screenshot `05-class-master.png`
- screenshot `06-skills-warrior.png`
- screenshot `07-skill-anim-warrior-1.png`
- screenshot `08-cast-warrior.png`
- screenshot `09-skill-anim-warrior-3.png`
- screenshot `10-skill-anim-warrior-4.png`
- screenshot `11-hud-cooldowns-warrior.png`
- screenshot `12-skills-assassin.png`
- screenshot `13-cast-assassin.png`
- screenshot `14-hud-cooldowns-assassin.png`
- screenshot `15-skills-archer.png`
- screenshot `16-skill-anim-archer-1.png`
- screenshot `17-cast-archer.png`
- screenshot `18-skill-anim-archer-3.png`
- screenshot `19-skill-anim-archer-4.png`
- screenshot `20-hud-cooldowns-archer.png`
- screenshot `21-skills-bastion.png`
- screenshot `22-cast-bastion.png`
- screenshot `23-hud-cooldowns-bastion.png`
- screenshot `24-skills-mage.png`
- screenshot `25-skill-anim-mage-1.png`
- screenshot `26-cast-mage.png`
- screenshot `27-skill-anim-mage-3.png`
- screenshot `28-skill-anim-mage-4.png`
- screenshot `29-hud-cooldowns-mage.png`
- screenshot `30-skills-werewolf.png`
- screenshot `31-cast-werewolf.png`
- screenshot `32-hud-cooldowns-werewolf.png`
- screenshot `33-skills-berserker.png`
- screenshot `34-cast-berserker.png`
- screenshot `35-hud-cooldowns-berserker.png`
- screenshot `36-skills-vampire.png`
- screenshot `37-cast-vampire.png`
- screenshot `38-hud-cooldowns-vampire.png`
- screenshot `39-skills-hexblade.png`
- screenshot `40-cast-hexblade.png`
- screenshot `41-hud-cooldowns-hexblade.png`
- screenshot `42-skills-witch.png`
- screenshot `43-cast-witch.png`
- screenshot `44-hud-cooldowns-witch.png`
- screenshot `45-skills-necromancer.png`
- screenshot `46-cast-necromancer.png`
- screenshot `47-hud-cooldowns-necromancer.png`
- screenshot `48-skills-beastmaster.png`
- screenshot `49-cast-beastmaster.png`
- screenshot `50-hud-cooldowns-beastmaster.png`
- screenshot `51-skills-spirit_hunter.png`
- screenshot `52-cast-spirit_hunter.png`
- screenshot `53-hud-cooldowns-spirit_hunter.png`
- screenshot `54-skills-paladin.png`
- screenshot `55-cast-paladin.png`
- screenshot `56-hud-cooldowns-paladin.png`
- screenshot `57-skills-grave_knight.png`
- screenshot `58-cast-grave_knight.png`
- screenshot `59-hud-cooldowns-grave_knight.png`

<details><summary>chat (384)</summary>

    Teleported Lv 1 [Wanderer] Dev to 84.500000, 64.000000, -99.500000
    Entering The Shallows. Tunnels near the surface: goblins and spiders.
    Class Master: "Every hero starts somewhere. Pick your path."
    Teleported Lv 1 [Wanderer] Dev to 84.500000, 64.000000, -99.500000
    Class Master: "Sharpen your steel! The dungeon shows no mercy."
    Get stronger: the Blacksmith has your Warrior gear. [Show the way]
    You are now a Warrior. Your starter weapon is in your bag.
    Level set to 30 (no rewards given for skipped levels).
    Learned Charge! (free)
    New costume: Valemark Veteran. [Open Wardrobe]
    ★ New title: Adventurer (Reach level 10) [Wear it]
    ★ New title: Veteran (Reach level 25) [Wear it]
    Learned Cleave! (-25 coins)
    Learned War Cry! (-100 coins)
    Learned Ground Slam! (-100 coins)
    Learned Toughness! (-100 coins)
    New paths: the Warrior has spin-off classes you can earn: Werewolf and Berserker. The Class Master (/classmaster) shows what each one needs.
    Learned Rage! (-400 coins)
    Learned Whirlwind! (-400 coins)
    Learned Bloodlust! (-400 coins)
    Learned Earthshatter! (-1000 coins)
    Learned Last Stand! (-1000 coins)
    Learned Weapon Master! (-1000 coins)
    Level set to 1 (no rewards given for skipped levels).
    Charge is on key Z.
    Cleave is on key X.
    War Cry is on key C.
    Ground Slam is on key V.
    Summoned new Husk
    Charge!
    Cleave!
    War Cry!
    Ground Slam!
    Killed Husk
    Teleported Lv 1 [Wanderer] Dev to 84.500000, 64.000000, -99.500000
    Class Master: "Every hero starts somewhere. Pick your path."
    Get stronger: the Blacksmith has your Assassin gear. [Show the way]
    You are now an Assassin. (-100 coins) Your starter weapon is in your bag.
    Level set to 30 (no rewards given for skipped levels).
    Learned Backstab! (free)
    Learned Shadow Step! (-25 coins)
    Learned Smoke Bomb! (-100 coins)
    Learned Poison Blade! (-100 coins)
    Learned Light Feet! (-100 coins)
    Learned Execute! (-400 coins)
    Learned Fan of Knives! (-400 coins)
    Learned Evasion! (-400 coins)
    Learned Death Mark! (-1000 coins)
    Learned Vanish! (-1000 coins)
    Learned Assassin's Focus! (-1000 coins)
    Level set to 1 (no rewards given for skipped levels).
    Backstab is on key Z.
    Shadow Step is on key X.
    Smoke Bomb is on key C.
    Poison Blade is on key V.
    Summoned new Husk
    Backstab!
    Shadow Step!
    Smoke Bomb!
    Poison Blade!
    Killed Husk
    Teleported Lv 1 [Wanderer] Dev to 84.500000, 64.000000, -99.500000
    Class Master: "Sharpen your steel! The dungeon shows no mercy."
    Get stronger: the Blacksmith has your Archer gear. [Show the way]
    You are now an Archer. (-100 coins) Your starter weapon is in your bag.
    Level set to 30 (no rewards given for skipped levels).
    Learned Triple Shot! (free)
    Learned Roll! (-25 coins)
    Learned Snare Arrow! (-100 coins)
    Learned Explosive Arrow! (-100 coins)
    Learned Eagle Eye! (-100 coins)
    Learned Arrow Rain! (-400 coins)
    Learned Piercing Shot! (-400 coins)
    Learned Ricochet! (-400 coins)
    Learned Barrage! (-1000 coins)
    Learned Wind Step! (-1000 coins)
    Learned Hunter's Instinct! (-1000 coins)
    Level set to 1 (no rewards given for skipped levels).
    Triple Shot is on key Z.
    Roll is on key X.
    Snare Arrow is on key C.
    Explosive Arrow is on key V.
    Summoned new Husk
    Triple Shot!
    Lv 1 [Wanderer] Dev has made the advancement [Take Aim]
    Roll!
    Snare Arrow!
    Explosive Arrow!
    Killed Husk
    Teleported Lv 1 [Wanderer] Dev to 84.500000, 64.000000, -99.500000
    Class Master: "Sharpen your steel! The dungeon shows no mercy."
    Get stronger: the Blacksmith has your Bastion gear. [Show the way]
    You are now a Bastion. (-100 coins) Your starter weapon is in your bag.
    Level set to 30 (no rewards given for skipped levels).
    Learned Taunt! (free)
    Learned Shield Wall! (-25 coins)
    Learned Guardian Link! (-100 coins)
    Learned Shield Bash! (-100 coins)
    Learned Fortitude! (-100 coins)
    Learned Holy Ground! (-400 coins)
    Learned Rallying Banner! (-400 coins)
    Learned Thorns! (-400 coins)
    Learned Divine Shield! (-1000 coins)
    Learned Bulwark! (-1000 coins)
    Learned Blessed Vigor! (-1000 coins)
    Level set to 1 (no rewards given for skipped levels).
    Taunt is on key Z.
    Shield Wall is on key X.
    Guardian Link is on key C.
    Shield Bash is on key V.
    Summoned new Husk
    Taunt!
    Shield Wall!
    No ally nearby to link
    Shield Bash!
    Lv 1 [Wanderer] Dev has made the advancement [Monster Hunter]
    Killed Husk
    Teleported Lv 1 [Wanderer] Dev to 84.500000, 64.000000, -99.500000
    Class Master: "Sharpen your steel! The dungeon shows no mercy."
    Get stronger: the Blacksmith has your Mage gear. [Show the way]
    You are now a Mage. (-100 coins) Your starter weapon is in your bag.
    Level set to 30 (no rewards given for skipped levels).
    Learned Fireball! (free)
    Learned Frost Nova! (-25 coins)
    Learned Blink! (-100 coins)
    Learned Chain Lightning! (-100 coins)
    Learned Mana Flow! (-100 coins)
    Learned Meteor! (-400 coins)
    Learned Arcane Barrier! (-400 coins)
    Learned Ignite! (-400 coins)
    Learned Blizzard! (-1000 coins)
    Learned Frostbite! (-1000 coins)
    Learned Arcane Mastery! (-1000 coins)
    Level set to 1 (no rewards given for skipped levels).
    Fireball is on key Z.
    Frost Nova is on key X.
    Blink is on key C.
    Chain Lightning is on key V.
    Summoned new Husk
    Fireball!
    Frost Nova!
    Blink!
    No target
    Killed Husk
    Teleported Lv 1 [Wanderer] Dev to 84.500000, 64.000000, -99.500000
    Class Master: "Every hero starts somewhere. Pick your path."
    New class unlocked: Werewolf! Moonblood: You master the curse. Press Y to become the wolf any time, day or night, and again to turn back; the full moon never forces you. Class skills work as a wolf, and your claws hit like the best melee weapon you carry, plus 3, and make enemies bleed. Pick it at the Class Master. Skills you know as a Warrior carry over.
    Dev unlocked the Werewolf class!
    Werewolf unlocked.
    Get stronger: the Blacksmith has your Warrior gear. [Show the way]
    You are now a Werewolf. (-100 coins)
    Level set to 30 (no rewards given for skipped levels).
    Learned Feral Leap! (-25 coins)
    Learned Howl! (-100 coins)
    Learned Rend! (-400 coins)
    Learned Pack Hunter! (-400 coins)
    Learned Blood Moon! (-1000 coins)
    Level set to 1 (no rewards given for skipped levels).
    Charge is on key Z.
    Cleave is on key X.
    Feral Leap is on key C.
    Ground Slam is on key V.
    Summoned new Husk
    Charge!
    Cleave!
    No target
    Ground Slam!
    Killed Husk
    Teleported Lv 1 [Wanderer] Dev to 84.500000, 64.000000, -99.500000
    Class Master: "Every hero starts somewhere. Pick your path."
    New class unlocked: Berserker! Blood Frenzy: The lower your health, the harder you hit: up to +40% damage at 10% health or less. Pick it at the Class Master. Skills you know as a Warrior carry over.
    Dev unlocked the Berserker class!
    Berserker unlocked.
    Get stronger: the Blacksmith has your Warrior gear. [Show the way]
    You are now a Berserker.
    Level set to 30 (no rewards given for skipped levels).
    Learned Reckless Swing! (-25 coins)
    Learned Bloodrush! (-100 coins)
    Learned Unstoppable! (-400 coins)
    Learned Rampage! (-400 coins)
    Learned Undying Rage! (-1000 coins)
    Level set to 1 (no rewards given for skipped levels).
    Charge is on key Z.
    Cleave is on key X.
    Reckless Swing is on key C.
    War Cry is on key V.
    Summoned new Husk
    Charge!
    Cleave!
    No target
    War Cry!
    Killed Husk
    Teleported Lv 1 [Wanderer] Dev to 84.500000, 64.000000, -99.500000
    Class Master: "Sharpen your steel! The dungeon shows no mercy."
    New class unlocked: Vampire! Nightblood: You master the curse. Your melee and skill hits heal you for a fifth of their damage, the sun never burns you, food heals you in full, and Y is a bat dash by day or night. Blood vials still heal you. Pick it at the Class Master. Skills you know as a Assassin carry over.
    Dev unlocked the Vampire class!
    Vampire unlocked.
    Get stronger: the Blacksmith has your Assassin gear. [Show the way]
    You are now a Vampire. (-100 coins)
    Level set to 30 (no rewards given for skipped levels).
    Learned Blood Bite! (-25 coins)
    Learned Bat Swarm! (-100 coins)
    Learned Mist Form! (-400 coins)
    Learned Blood Thirst! (-400 coins)
    Learned Crimson Feast! (-1000 coins)
    Level set to 1 (no rewards given for skipped levels).
    Backstab is on key Z.
    Shadow Step is on key X.
    Blood Bite is on key C.
    Bat Swarm is on key V.
    Summoned new Husk
    Backstab!
    Shadow Step!
    Blood Bite!
    Bat Swarm!
    Killed Husk
    Teleported Lv 1 [Wanderer] Dev to 84.500000, 64.000000, -99.500000
    Class Master: "Every hero starts somewhere. Pick your path."
    New class unlocked: Hexblade! Hex: Every skill that hits an enemy puts a Hex on it for 8s. Hexed enemies take 15% more damage from you and hit you 15% weaker. Pick it at the Class Master. Skills you know as a Assassin carry over.
    Dev unlocked the Hexblade class!
    Hexblade unlocked.
    Get stronger: the Blacksmith has your Assassin gear. [Show the way]
    You are now a Hexblade.
    Level set to 30 (no rewards given for skipped levels).
    Learned Curse Brand! (-100 coins)
    Learned Soul Rend! (-400 coins)
    Learned Dark Pact! (-400 coins)
    Learned Malediction! (-1000 coins)
    Learned Cursed Edge! (-1000 coins)
    Level set to 1 (no rewards given for skipped levels).
    You can't change skills in combat or in a dungeon.
    Shadow Step is on key X.
    Poison Blade is on key C.
    Curse Brand is on key V.
    Summoned new Husk
    Backstab!
    Shadow Step!
    Poison Blade!
    Curse Brand!
    Killed Husk
    Teleported Lv 1 [Wanderer] Dev to 84.500000, 64.000000, -99.500000
    Class Master: "Sharpen your steel! The dungeon shows no mercy."
    New class unlocked: Witch! Affliction: Every skill that hits an enemy poisons it for 4s (the undead wither instead). Your skills deal 5% more damage for each bad effect on the target, up to 25%. Pick it at the Class Master. Skills you know as a Mage carry over.
    Dev unlocked the Witch class!
    Witch unlocked.
    Get stronger: the Blacksmith has your Mage gear. [Show the way]
    You are now a Witch. (-100 coins)
    Level set to 30 (no rewards given for skipped levels).
    Learned Witch Bolt! (-25 coins)
    Learned Toad Curse! (-100 coins)
    Learned Bubbling Cauldron! (-400 coins)
    Learned Contagion! (-400 coins)
    Learned Witching Hour! (-1000 coins)
    Level set to 1 (no rewards given for skipped levels).
    Frost Nova is on key Z.
    Witch Bolt is on key X.
    Blink is on key C.
    Toad Curse is on key V.
    Summoned new Husk
    Frost Nova!
    Witch Bolt!
    Blink!
    No target
    Killed Husk
    Teleported Lv 1 [Wanderer] Dev to 84.500000, 64.000000, -99.500000
    Class Master: "Every hero starts somewhere. Pick your path."
    New class unlocked: Necromancer! Soul Harvest: Each enemy you kill leaves you a soul (up to 5, they fade after 30s without a kill). Every soul adds 4% to your skill damage, and some skills spend them. Pick it at the Class Master. Skills you know as a Mage carry over.
    Dev unlocked the Necromancer class!
    Necromancer unlocked.
    Get stronger: the Blacksmith has your Mage gear. [Show the way]
    You are now a Necromancer.
    Level set to 30 (no rewards given for skipped levels).
    Learned Soul Bolt! (-25 coins)
    Learned Grave Hounds! (-100 coins)
    Learned Bone Prison! (-400 coins)
    Learned Death's Bargain! (-400 coins)
    Learned Soul Storm! (-1000 coins)
    Level set to 1 (no rewards given for skipped levels).
    Frost Nova is on key Z.
    Soul Bolt is on key X.
    Chain Lightning is on key C.
    Grave Hounds is on key V.
    Summoned new Husk
    Frost Nova!
    Soul Bolt!
    Chain Lightning!
    Grave Hounds!
    Killed Husk
    Teleported Lv 1 [Wanderer] Dev to 84.500000, 64.000000, -99.500000
    Class Master: "Sharpen your steel! The dungeon shows no mercy."
    New class unlocked: Beastmaster! Wild Bond: Your beasts hunt whatever you hit, and while one of them is out you take 15% less damage. Pick it at the Class Master. Skills you know as a Archer carry over.
    Dev unlocked the Beastmaster class!
    Beastmaster unlocked.
    Get stronger: the Blacksmith has your Archer gear. [Show the way]
    You are now a Beastmaster. (-100 coins)
    Level set to 30 (no rewards given for skipped levels).
    Learned Hawk Strike! (-25 coins)
    Learned Wolf Pack! (-100 coins)
    Learned Bear Roar! (-400 coins)
    Learned Pack Tactics! (-400 coins)
    Learned Stampede! (-1000 coins)
    Level set to 1 (no rewards given for skipped levels).
    Triple Shot is on key Z.
    Roll is on key X.
    Hawk Strike is on key C.
    Snare Arrow is on key V.
    Summoned new Husk
    Triple Shot!
    Roll!
    No target
    Snare Arrow!
    Killed Husk
    Teleported Lv 1 [Wanderer] Dev to 84.500000, 64.000000, -99.500000
    Class Master: "Sharpen your steel! The dungeon shows no mercy."
    New class unlocked: Spirit Hunter! Spirit Step: Roll turns you into a spirit for 2s: nothing can hurt you and enemies lose track of you. Your next arrow hit within 5s deals 30% more damage. Pick it at the Class Master. Skills you know as a Archer carry over.
    Dev unlocked the Spirit Hunter class!
    Spirit Hunter unlocked.
    Get stronger: the Blacksmith has your Archer gear. [Show the way]
    You are now a Spirit Hunter.
    Level set to 30 (no rewards given for skipped levels).
    Learned Spirit Arrow! (-100 coins)
    Learned Wisp Snare! (-100 coins)
    Learned Soul Tracker! (-400 coins)
    Learned Stag Charge! (-1000 coins)
    Learned Wild Hunt! (-1000 coins)
    Level set to 1 (no rewards given for skipped levels).
    Triple Shot is on key Z.
    Roll is on key X.
    Spirit Arrow is on key C.
    Wisp Snare is on key V.
    Summoned new Husk
    Triple Shot!
    Roll!
    No target
    Wisp Snare!
    Killed Husk
    Teleported Lv 1 [Wanderer] Dev to 84.500000, 64.000000, -99.500000
    Class Master: "Every hero starts somewhere. Pick your path."
    New class unlocked: Paladin! Oath of Light: Your hits heal you, and the most hurt ally within 8 blocks, for 15% of the damage. The undead take 20% more damage from you. Pick it at the Class Master. Skills you know as a Bastion carry over.
    Dev unlocked the Paladin class!
    Paladin unlocked.
    Get stronger: the Blacksmith has your Bastion gear. [Show the way]
    You are now a Paladin. (-100 coins)
    Level set to 30 (no rewards given for skipped levels).
    Learned Smite! (-25 coins)
    Learned Lay on Hands! (-100 coins)
    Learned Aura of Devotion! (-400 coins)
    Learned Hammer of Justice! (-400 coins)
    Learned Avenging Wrath! (-1000 coins)
    Level set to 1 (no rewards given for skipped levels).
    Taunt is on key Z.
    Shield Wall is on key X.
    Smite is on key C.
    Shield Bash is on key V.
    Summoned new Husk
    Taunt!
    Shield Wall!
    Smite!
    Shield Bash!
    Killed Husk
    Teleported Lv 1 [Wanderer] Dev to 84.500000, 64.000000, -99.500000
    Class Master: "Sharpen your steel! The dungeon shows no mercy."
    New class unlocked: Grave Knight! Soul Armor: Every enemy you hit gives you a stack of Soul Armor for 6s, up to 5. Each stack takes 4% off the damage you take. Pick it at the Class Master. Skills you know as a Bastion carry over.
    Dev unlocked the Grave Knight class!
    Grave Knight unlocked.
    Get stronger: the Blacksmith has your Bastion gear. [Show the way]
    You are now a Grave Knight.
    Level set to 30 (no rewards given for skipped levels).
    Learned Grave Strike! (-25 coins)
    Learned Chains of the Dead! (-100 coins)
    Learned Death Shroud! (-400 coins)
    Learned Dread Presence! (-400 coins)
    Learned Unholy Ground! (-1000 coins)
    Level set to 1 (no rewards given for skipped levels).
    Taunt is on key Z.
    Shield Wall is on key X.
    Grave Strike is on key C.
    Guardian Link is on key V.
    Summoned new Husk
    Taunt!
    Shield Wall!
    Grave Strike!
    No ally nearby to link
    Killed Husk

</details>

## PASS — Party

- Party with one real player only: inviting needs a second client. The boot check covers parties with two fake players. Chat: 
- screenshot `60-party-chat.png`

## PASS — Loot pouch, item magnet, loot beams, death grave, daily contracts, world events, titles

- readability (not yet strict): ui-daily contracts @scale 2 (960x540): text '40c' has contrast 3.3:1 (needs 4.5)
- readability (not yet strict): ui-daily contracts @scale 3 (640x360): text '40c' has contrast 3.3:1 (needs 4.5)
- readability (not yet strict): ui-daily contracts @scale 4 (480x270): text '40c' has contrast 3.3:1 (needs 4.5)
- readability (not yet strict): ui-daily contracts with the world events toggle @scale 2 (960x540): text '40c' has contrast 3.3:1 (needs 4.5)
- readability (not yet strict): ui-daily contracts with the world events toggle @scale 3 (640x360): text '40c' has contrast 3.3:1 (needs 4.5)
- readability (not yet strict): ui-daily contracts with the world events toggle @scale 4 (480x270): text '40c' has contrast 3.3:1 (needs 4.5)
- screenshot `61-loot-pouch.png`
- screenshot `62-vault.png`
- screenshot `63-pouch-with-inventory.png`
- screenshot `64-pouch-search.png`
- screenshot `65-pouch-search-empty.png`
- screenshot `66-inventory-pouch-button.png`
- screenshot `67-loot-beam.png`
- screenshot `68-grave-compass-hud.png`
- screenshot `69-grave.png`
- screenshot `70-grave-opened.png`
- screenshot `71-daily-contracts.png`
- screenshot `72-world-event.png`
- screenshot `73-titles-and-collections.png`
- screenshot `74-profile.png`

<details><summary>chat (39)</summary>

    Removed 71 item(s) from player Lv 1 [Wanderer] Dev
    No entity was found
    Summoned new Bone
    No items were found on player Dev
    Gave 1 [Iron Sword] to Lv 1 [Wanderer] Dev
    Your pouch has none of that.
    No items were found on player Dev
    Lv 1 [Wanderer] Dev has made the advancement [Stone Age]
    Gave 40 [Cobblestone] to Lv 1 [Wanderer] Dev
    Lv 1 [Wanderer] Dev has made the advancement [Isn't It Iron Pick]
    Gave 1 [Iron Pickaxe] to Lv 1 [Wanderer] Dev
    Gave 12 [Oak Planks] to Lv 1 [Wanderer] Dev
    Removed 14 item(s) from player Lv 1 [Wanderer] Dev
    Summoned new Diamond Sword
    Killed Diamond Sword
    Gave 20 [Torch] to Lv 1 [Wanderer] Dev
    Gave 16 [Oak Log] to Lv 1 [Wanderer] Dev
    Replaced slot ring for Lv 1 [Wanderer] Dev with [Ruby Ring]
    Replaced slot necklace for Lv 1 [Wanderer] Dev with [Valor Amulet]
    Replaced slot charm for Lv 1 [Wanderer] Dev with [Miser's Charm]
    Lv 1 [Wanderer] Dev was killed
    Killed Lv 1 [Wanderer] Dev
    Tip: You fell, but nothing is lost: your things wait in your grave (the HUD points there). Carried coins can drop, so bank them. [[Find the Banker]]
    Your items are in a grave at 84 64 -100. Follow the arrow.
    Back under the open sky.
    Applied effect Resistance to Lv 1 [Wanderer] Dev
    Applied effect Saturation to Lv 1 [Wanderer] Dev
    Applied effect Regeneration to Lv 1 [Wanderer] Dev
    All slots have been cleared for Lv 1 [Wanderer] Dev
    Teleported Lv 1 [Wanderer] Dev to 87.000000, 64.000000, -102.000000
    Entering The Shallows. Tunnels near the surface: goblins and spiders.
    You got your things back (2 stacks).
    World events on. About every 40 minutes something happens out in the wilds near someone who has them on. Turn them off any time with /kingdom events off.
    ⚔ World event: Bandit Ambush. Bandits are raiding the road, 80 blocks north. Join in for coins and loot.
    Started Bandit Ambush at 87, 74, -182.
    The Bandit Ambush is over. Nobody's left to fight it.
    Stopped Bandit Ambush.
    World events off. Event enemies will leave you alone.
    Removed 36 item(s) from player Lv 1 [Wanderer] Dev

</details>

## PASS — Held weapons

- tooltip hollowhorn: Thundering Hollowhorn | ▲ Upgrade: +112% damage per second vs your Fierce Fletcher Shortbow |  Damage per second: 35.1  ▲ +18.5 |  Arrow damage: 7.2-11.9  ▲ +1.3 |  Homing ghost arrows: 2 x 4  ▲ +8 |  Full draw: 0.5s |  Crit chance: 9.2%  ▲ +9.2% |  Life steal: 6.9%  ▲ +6.9% |  Shock chance: 17.7%  ▲ +17.7% | ◇ Empty gem socket (the Jeweler sets gems) | ◇ Empty gem socket (the Jeweler sets gems) | Epic weapon | Shock: 18% chance per hit to arc to 2 nearby foes | Unbreakable
- tooltip greenwood_longbow: Sturdy Greenwood Longbow | ▼ Weaker: -3% damage per second vs your Fierce Fletcher Shortbow |  Damage per second: 16  ▼ -0.5 |  Arrow damage: 6-10  ▼ -0.3 |  Full draw: 0.5s |  Numbers are what it does for you now (your tier 1 cap) | ◇ Empty gem socket (the Jeweler sets gems) | Archer gear · Tier 3 of 10 | ✖ Needs Lv 10 and the Naga beaten (hits like your tier 1 until then) | Next tier, forged by the Blacksmith: |  Wolf Pelt + Lichbound Silver = Lichbound Bow | Common weapon | Unbreakable
- tooltip fletcher_shortbow: Fierce Fletcher Shortbow | ✔ Your current bow |  Damage per second: 16.6 |  Arrow damage: 6.2-10.4 |  Full draw: 0.5s | ◇ Empty gem socket (the Jeweler sets gems) | Archer gear · Tier 1 of 10 | Next tier, forged by the Blacksmith: |  Leather + Iron Ingot = Steel Bow | Common weapon | Unbreakable
- tooltip trollhewn_cleaver: Darting Trollhewn Cleaver | ▲ Upgrade: +15% damage per second vs your Sturdy Levy Longsword |  Damage per second: 11.2  ▲ +1.5 |  Damage per hit: 6.5  ▲ +0.4 |  Attacks per second: 1.7  ▲ +0.1 |  Numbers are what it does for you now (your tier 1 cap) | ◇ Empty gem socket (the Jeweler sets gems) | Warrior gear · Tier 3 of 10 | ✖ Needs Lv 10 and the Naga beaten (hits like your tier 1 until then) | Next tier, forged by the Blacksmith: |  Wolf Pelt + Lichbound Silver = Lichbound Longsword |  3.25 Attack Range | Uncommon weapon | Unbreakable
- tooltip levy_helmet: Levy Helm | ▼ Weaker: -33% defense rating vs your Gatekeeper Greathelm |  Defense rating: 2  ▼ -1 |  Armor: 2  ▼ -1 | ◇ Empty gem socket (the Jeweler sets gems) | Warrior gear · Tier 1 of 10 | Full set (0/4), Warrior only: |  Kills heal 1 heart | Next tier, forged by the Blacksmith: |  Leather + Iron Ingot = Steel Helm | Unbreakable
- screenshot `75-held-levy_longsword.png`
- screenshot `76-held-levy_longsword-third-person.png`
- screenshot `77-held-alley_knife.png`
- screenshot `78-held-gatekeeper_hammer.png`
- screenshot `79-held-hedge_wand.png`
- screenshot `80-held-fletcher_shortbow.png`
- screenshot `81-held-fletcher_shortbow-drawn.png`
- screenshot `82-held-fletcher_shortbow-third-person.png`
- screenshot `83-held-trollhewn_cleaver.png`
- screenshot `84-held-mirefang_dagger.png`
- screenshot `85-held-shaleguard_maul.png`
- screenshot `86-held-gloomspun_staff.png`
- screenshot `87-held-greenwood_longbow.png`
- screenshot `88-held-greenwood_longbow-drawn.png`
- screenshot `89-held-kingsward_longsword.png`
- screenshot `90-held-duskwoven_dagger.png`
- screenshot `91-held-dawnwall_warhammer.png`
- screenshot `92-held-dawnwall_warhammer-third-person.png`
- screenshot `93-held-emberveil_staff.png`
- screenshot `94-held-emberveil_staff-third-person.png`
- screenshot `95-held-starfall_warbow.png`
- screenshot `96-held-starfall_warbow-drawn.png`
- screenshot `97-gear-tooltip-hollowhorn.png`
- screenshot `98-gear-tooltip-greenwood-longbow.png`
- screenshot `99-gear-tooltip-fletcher-shortbow.png`
- screenshot `100-gear-tooltip-trollhewn-cleaver.png`
- screenshot `101-gear-tooltip-levy-helmet.png`
- screenshot `102-wardrobe.png`
- screenshot `103-wardrobe-preview.png`
- screenshot `104-wardrobe-wearing.png`
- screenshot `105-look-warrior-t1-back.png`
- screenshot `106-look-warrior-t1-front.png`
- screenshot `107-look-warrior-t2-back.png`
- screenshot `108-look-warrior-t2-front.png`
- screenshot `109-look-warrior-t4-back.png`
- screenshot `110-look-warrior-t4-front.png`
- screenshot `111-look-warrior-t6-back.png`
- screenshot `112-look-warrior-t6-front.png`
- screenshot `113-look-warrior-t8-back.png`
- screenshot `114-look-warrior-t8-front.png`
- screenshot `115-look-warrior-t10-back.png`
- screenshot `116-look-warrior-t10-front.png`
- screenshot `117-look-archer-t1-back.png`
- screenshot `118-look-archer-t1-front.png`
- screenshot `119-look-archer-t2-back.png`
- screenshot `120-look-archer-t2-front.png`
- screenshot `121-look-archer-t4-back.png`
- screenshot `122-look-archer-t4-front.png`
- screenshot `123-look-archer-t6-back.png`
- screenshot `124-look-archer-t6-front.png`
- screenshot `125-look-archer-t8-back.png`
- screenshot `126-look-archer-t8-front.png`
- screenshot `127-look-archer-t10-back.png`
- screenshot `128-look-archer-t10-front.png`
- screenshot `129-look-mage-t1-back.png`
- screenshot `130-look-mage-t1-front.png`
- screenshot `131-look-mage-t2-back.png`
- screenshot `132-look-mage-t2-front.png`
- screenshot `133-look-mage-t4-back.png`
- screenshot `134-look-mage-t4-front.png`
- screenshot `135-look-mage-t6-back.png`
- screenshot `136-look-mage-t6-front.png`
- screenshot `137-look-mage-t8-back.png`
- screenshot `138-look-mage-t8-front.png`
- screenshot `139-look-mage-t10-back.png`
- screenshot `140-look-mage-t10-front.png`
- screenshot `141-look-assassin-t1-back.png`
- screenshot `142-look-assassin-t1-front.png`
- screenshot `143-look-assassin-t2-back.png`
- screenshot `144-look-assassin-t2-front.png`
- screenshot `145-look-assassin-t4-back.png`
- screenshot `146-look-assassin-t4-front.png`
- screenshot `147-look-assassin-t6-back.png`
- screenshot `148-look-assassin-t6-front.png`
- screenshot `149-look-assassin-t8-back.png`
- screenshot `150-look-assassin-t8-front.png`
- screenshot `151-look-assassin-t10-back.png`
- screenshot `152-look-assassin-t10-front.png`
- screenshot `153-look-bastion-t1-back.png`
- screenshot `154-look-bastion-t1-front.png`
- screenshot `155-look-bastion-t2-back.png`
- screenshot `156-look-bastion-t2-front.png`
- screenshot `157-look-bastion-t4-back.png`
- screenshot `158-look-bastion-t4-front.png`
- screenshot `159-look-bastion-t6-back.png`
- screenshot `160-look-bastion-t6-front.png`
- screenshot `161-look-bastion-t8-back.png`
- screenshot `162-look-bastion-t8-front.png`
- screenshot `163-look-bastion-t10-back.png`
- screenshot `164-look-bastion-t10-front.png`
- screenshot `165-costume-crimson_duelist.png`
- screenshot `166-costume-midnight_stalker.png`
- screenshot `167-costume-emerald_ranger.png`
- screenshot `168-costume-witch_hunter.png`
- screenshot `169-costume-frostwarden.png`
- screenshot `170-costume-royal_guard.png`
- screenshot `171-costume-sunpriest.png`
- screenshot `172-costume-horned_reaper.png`
- screenshot `173-costume-serpent_knight.png`
- screenshot `174-costume-gravelord.png`
- screenshot `175-costume-labyrinth_brute.png`
- screenshot `176-costume-hydrascale.png`
- screenshot `177-costume-phantom_knight.png`
- screenshot `178-costume-cinder_seer.png`
- screenshot `179-costume-frostfang.png`
- screenshot `180-costume-winter_monarch.png`
- screenshot `181-costume-veteran.png`
- screenshot `182-costume-champion.png`
- screenshot `183-costume-hollow_crown.png`
- screenshot `184-costume-tollbridge_brute.png`
- screenshot `185-costume-gloomweaver.png`
- screenshot `186-costume-crimson_court.png`
- screenshot `187-costume-moonhowl_stalker.png`
- screenshot `188-costume-stagcrown_warden.png`
- screenshot `189-costume-ilvraes_grace.png`
- screenshot `190-costume-cinderwing_regalia.png`
- screenshot `191-costume-realm_champion.png`
- screenshot `192-costume-beastmaster.png`
- screenshot `193-costume-hero_of_the_wilds.png`
- screenshot `194-costume-bounty_hunter.png`
- screenshot `195-costume-wayfarer.png`
- screenshot `196-costume-loremaster.png`
- screenshot `197-costume-deep_delver.png`
- screenshot `198-costume-guild_regular.png`
- screenshot `199-costume-warband_captain.png`
- screenshot `200-costume-cavalier.png`
- screenshot `201-costume-kingsguard.png`
- screenshot `202-costume-siegebreaker.png`
- screenshot `203-costume-siegebreaker-no-armor.png`
- screenshot `204-armor-hidden.png`

<details><summary>chat (65)</summary>

    No items were found on player Dev
    Set the time to 6000
    No items were found on player Dev
    Gave 1 [Levy Longsword] to Lv 1 [Wanderer] Dev
    Removed 1 item(s) from player Lv 1 [Wanderer] Dev
    Gave 1 [Alley Knife] to Lv 1 [Wanderer] Dev
    Removed 1 item(s) from player Lv 1 [Wanderer] Dev
    Gave 1 [Gatekeeper Hammer] to Lv 1 [Wanderer] Dev
    Removed 1 item(s) from player Lv 1 [Wanderer] Dev
    Gave 1 [Hedge Wand] to Lv 1 [Wanderer] Dev
    Removed 1 item(s) from player Lv 1 [Wanderer] Dev
    Gave 1 [Fletcher Shortbow] to Lv 1 [Wanderer] Dev
    Gave 4 [Arrow] to Lv 1 [Wanderer] Dev
    Removed 4 item(s) from player Lv 1 [Wanderer] Dev
    Gave 1 [Trollhewn Cleaver] to Lv 1 [Wanderer] Dev
    Removed 1 item(s) from player Lv 1 [Wanderer] Dev
    Gave 1 [Mirefang Fang] to Lv 1 [Wanderer] Dev
    Removed 1 item(s) from player Lv 1 [Wanderer] Dev
    Gave 1 [Shaleguard Maul] to Lv 1 [Wanderer] Dev
    Removed 1 item(s) from player Lv 1 [Wanderer] Dev
    Gave 1 [Gloomspun Staff] to Lv 1 [Wanderer] Dev
    Removed 1 item(s) from player Lv 1 [Wanderer] Dev
    Gave 1 [Greenwood Longbow] to Lv 1 [Wanderer] Dev
    Gave 4 [Arrow] to Lv 1 [Wanderer] Dev
    Removed 4 item(s) from player Lv 1 [Wanderer] Dev
    Gave 1 [Kingsward Longsword] to Lv 1 [Wanderer] Dev
    Removed 1 item(s) from player Lv 1 [Wanderer] Dev
    Gave 1 [Duskwoven Stiletto] to Lv 1 [Wanderer] Dev
    Removed 1 item(s) from player Lv 1 [Wanderer] Dev
    Gave 1 [Dawnwall Warhammer] to Lv 1 [Wanderer] Dev
    Removed 1 item(s) from player Lv 1 [Wanderer] Dev
    Gave 1 [Emberveil Staff] to Lv 1 [Wanderer] Dev
    Removed 1 item(s) from player Lv 1 [Wanderer] Dev
    Gave 1 [Starfall Warbow] to Lv 1 [Wanderer] Dev
    Gave 4 [Arrow] to Lv 1 [Wanderer] Dev
    Removed 4 item(s) from player Lv 1 [Wanderer] Dev
    Class set to Archer.
    No items were found on player Dev
    Gave 1 [Fletcher Shortbow] to Lv 1 [Wanderer] Dev
    Gave 1 [Levy Longsword] to Lv 1 [Wanderer] Dev
    Gave 1 [Hollowhorn] to Lv 1 [Wanderer] Dev
    Gave 1 [Greenwood Longbow] to Lv 1 [Wanderer] Dev
    Gave 1 [Trollhewn Cleaver] to Lv 1 [Wanderer] Dev
    Gave 1 [Levy Helm] to Lv 1 [Wanderer] Dev
    Replaced a slot on Lv 1 [Wanderer] Dev with [Gatekeeper Greathelm]
    Removed 7 item(s) from player Lv 1 [Wanderer] Dev
    Class set to Grave Knight.
    Dev now has Crimson Duelist.
    Helmet: hidden. It still protects you.
    Helmet: showing.
    You're wearing Crimson Duelist. Your stats stay the same.
    You're showing your own armor.
    No items were found on player Dev
    Set own game mode to Creative Mode
    Set the time to 6000
    Successfully filled 81 block(s)
    Teleported Lv 1 [Wanderer] Dev to 87.000000, 200.000000, -102.000000
    Back under the open sky.
    No items were found on player Dev
    Gamerule sendCommandFeedback is now set to: true
    Removed 4 item(s) from player Lv 1 [Wanderer] Dev
    Successfully filled 81 block(s)
    Teleported Lv 1 [Wanderer] Dev to 87.000000, 64.000000, -102.000000
    Entering The Shallows. Tunnels near the surface: goblins and spiders.
    Set own game mode to Survival Mode

</details>

## PASS — Combat: Better Combat swings, dodge, damage numbers, heavy attack

- dodge key held: down=true key=key.keyboard.left.alt
- dodge top speed 1.02 blocks/tick, taps sent 1, on ground true, riding false
- dodge glide: 4.69 blocks, speeds [1.39, 1.12, 0.85, 0.61, 0.37, 0.16]
- archer speed while drawing 0.076 blocks/tick over 13 ticks
- archer shots from holding the button 45 ticks: 5
- aim-help dummy health 952.1402
- quick-shot tap: dummy 952.1402 -> 942.56824
- mage bolts: target 980.1149, beside it 996.3845
- shoulder cam: 3.27 blocks from the eyes, 0.84 to the right; crosshair at 418,292 of 960x540 (76 frames), on enemy true, aim hits ENTITY
- dummy center on screen 421,311: 19 GUI px from the crosshair
- wall behind: camera 1.92 blocks from the eyes (pitch 0.0), in Block{minecraft:air}, line of sight MISS
- first person strafe tilt: 2.03 degrees at most, view bobbing true, strafed 7.28 blocks
- screenshot `205-combat-damage-number.png`
- screenshot `206-combat-heavy-hit.png`
- screenshot `207-combat-archer-fast-draw.png`
- screenshot `208-combat-archer-aim-help.png`
- screenshot `209-combat-mage-arcane-burst.png`
- screenshot `210-camera-before-vanilla-f5.png`
- screenshot `211-camera-third-person-shoulder.png`
- screenshot `212-camera-third-person-hit.png`
- screenshot `213-camera-left-shoulder.png`
- screenshot `214-camera-wall-behind.png`
- screenshot `215-camera-first-person-strafe.png`

<details><summary>chat (41)</summary>

    No items were found on player Dev
    Set the time to 6000
    Successfully filled 289 block(s)
    No blocks were filled
    Teleported Lv 1 [Wanderer] Dev to 87.000000, 181.000000, -102.000000
    Back under the open sky.
    Gave 1 [Levy Longsword] to Lv 1 [Wanderer] Dev
    Summoned new Husk
    Killed Husk
    Class set to Archer.
    Removed 1 item(s) from player Lv 1 [Wanderer] Dev
    Gave 1 [Fletcher Shortbow] to Lv 1 [Wanderer] Dev
    Teleported Lv 1 [Wanderer] Dev to 87.000000, 181.000000, -102.000000
    Teleported Lv 1 [Wanderer] Dev to 87.000000, 181.000000, -102.000000
    Summoned new Husk
    Killed Husk
    Killed 3 entities
    Class set to Mage.
    Removed 1 item(s) from player Lv 1 [Wanderer] Dev
    Gave 1 [Hedge Wand] to Lv 1 [Wanderer] Dev
    Teleported Lv 1 [Wanderer] Dev to 87.000000, 181.000000, -102.000000
    Summoned new Husk
    Summoned new Husk
    Killed Husk
    Killed Husk
    ★ New title: Wanderer (Kill your first 10 monsters) [Wear it]
    Class set to Grave Knight.
    Removed 1 item(s) from player Lv 1 [Wanderer] Dev
    Gave 1 [Levy Longsword] to Lv 1 [Wanderer] Dev
    Teleported Lv 1 [Wanderer] Dev to 87.000000, 181.000000, -102.000000
    Summoned new Husk
    Camera: left shoulder
    Camera: centered
    Camera: right shoulder
    Successfully filled 42 block(s)
    Teleported Lv 1 [Wanderer] Dev to 87.000000, 181.000000, -102.000000
    Successfully filled 42 block(s)
    Killed Husk
    Removed 1 item(s) from player Lv 1 [Wanderer] Dev
    Teleported Lv 1 [Wanderer] Dev to 87.000000, 64.000000, -102.000000
    Entering The Shallows. Tunnels near the surface: goblins and spiders.

</details>

## PASS — Naga gate and arena

- dungeon floor: items on the floor 0, bows in bag 0 -> 1
- dungeon floor: loose items and orbs left after the sweep 0
- dungeon floor: arrows left 0
- hall 1 enemies in view: 4
- Naga in view: 1
- Naga kite test: dazed 0 of 401 ticks seen, 4 hops away, spat at: true
- emeralds kept after the wipe: 3
- Hydra boss bar up during the fight: true
- Hydra still dying: true, boss bar up: false
- screenshot `216-naga-gate.png`
- screenshot `217-naga-gate-sealed.png`
- screenshot `218-naga-halls-entry.png`
- screenshot `219-naga-halls-hall1.png`
- screenshot `220-naga-halls-wave2.png`
- screenshot `221-naga-arena-lobby.png`
- screenshot `222-naga-arena-fight.png`
- screenshot `223-dungeon-wipe-home.png`
- screenshot `224-hydra-arena-fight.png`
- screenshot `225-hydra-win-loot-window.png`

<details><summary>chat (104)</summary>

    Teleported Lv 1 [Wanderer] Dev to -249.500000, 69.000000, -292.500000
    The Naga's gate is sealed until you finish its story. Next is "Venom Tracks" (Naga story 1/4). [Start the quest] [Open Journey]
    Entering naga boss gate (protected)
    Fast travel unlocked: Naga Gate. [Open map]
    Back under the open sky.
    Leaving town. Tier 1 lands: pests and petty thieves.  (Lv 1+)
    The Naga's gate is sealed until you finish its story. Next is "Venom Tracks" (Naga story 1/4). [Start the quest] [Open Journey]
    Dev: every boss story's lead-up is done. They can fight any boss now.
    📜 Naga story 4/4: Slay the Naga Queen has begun. You're as ready as anyone will ever be. Find the Naga's gate and end this. Take friends if you have any.
    📜 Twilight Lich story 3/3: Slay the Twilight Lich has begun. You're ready. Follow the arrow to the gate. The whispers name a Lich in his tower. Break his shield orbs, then strike. Bring friends.
    📜 Minoshroom story 3/3: Slay the Minoshroom has begun. You're ready. Follow the arrow to the gate. The maze has a master: the Minoshroom. Its charge hits hard, so step aside and strike its back. Bring friends.
    📜 Hydra story 3/3: Slay the Hydra has begun. You're ready. Follow the arrow to the gate. Three heads, one heart. Hit the heads when they drop to the ground. Fire resistance helps. Bring friends.
    📜 Knight Phantoms story 3/3: Slay the Knight Phantoms has begun. You're ready. Follow the arrow to the gate. The Knight Phantoms wait in their stronghold. They come in turns; fight one at a time. Bring friends.
    📜 Ur-Ghast story 3/3: Slay the Ur-Ghast has begun. You're ready. Follow the arrow to the gate. The Ur-Ghast floats in its tower's heart. Shut its traps with the levers, then shoot it down. Bring friends.
    📜 Alpha Yeti story 3/3: Slay the Alpha Yeti has begun. You're ready. Follow the arrow to the gate. The Alpha Yeti throws ice and slams the ground. Keep moving and hit it when it's dazed. Bring friends.
    📜 Snow Queen story 3/3: Slay the Snow Queen has begun. You're ready. Follow the arrow to the gate. The Snow Queen. Break her ice shields, then strike. End the winter and the realm calls you king. Bring friends.
    📜 Drowned Bishop story 3/3: Slay the Drowned Bishop has begun. You're ready. Follow the arrow to the sunken cathedral. Jump his bell's wave, stay close so his anchor can't haul you in, and strike when the bell cracks. Bring friends.
    📜 Forge Titan story 3/3: Slay the Forge Titan has begun. You're ready. Follow the arrow to the molten foundry. Break Kharzul's shoulder plates, get behind him for the back plate, and stay out of the red lanes. Bring friends.
    📜 Rootmother story 3/3: Slay the Rootmother has begun. You're ready. Follow the arrow to the blighted grove. Step out of the purple rings, cut down her thornlings before they feed her, and stay close so her vines can't drag you. Bring friends.
    📜 Storm Wyrm story 3/3: Slay the Storm Wyrm has begun. You're ready. Follow the arrow to the thunder peak. Step out of the blue rings, sidestep its dives, and when it calls the storm, get in close. Bring friends.
    📜 Pale Choir story 3/3: Slay the Pale Choir has begun. You're ready. Follow the arrow to the hall of echoes. Stand in the pale ring when it sings a chord, keep moving from the echoes, and when it rises, silence all three voices. Bring friends.
    📜 Oathbreaker story 3/3: Slay the Oathbreaker has begun. You're ready. Follow the arrow to the black citadel. Dodge or block the last hit of his combo to stagger him, step aside from his lunge, and keep out of the red lanes when his steed comes. Bring friends.
    Heads up: the Naga is meant for Lv 10 (you're Lv 1). Bring friends, or level up first.
    Fight through 5 rooms to reach the Naga.
    This run: Thorn Gate > Root Cellar > Archers' Gallery > Serpent Pit > Warden's Hall.
    Enemies come in waves, from any side. Each gate opens when its room is clear. Clearing a room heals everyone, and if you fall you come back at the room you're on.
    Private challenge started.
    New costume: Guild Regular. [Open Wardrobe]
    Unable to apply this effect (target is either immune to effects, or has something stronger)
    Summoned new Skeleton
    Summoned new Arrow
    Killed Skeleton
    Summoned new Rotten Flesh
    Summoned new Experience Orb
    Woke room 1: Thorn Gate.
    Downed wave 1 of Thorn Gate.
    Supplies from Serpent Pit are in your bag: a healing potion and food, and arrows.
    Supplies from Warden's Hall are in your bag: a healing potion and food, and arrows.
    Every room is clear. Walk into the arena when your party is ready: the Naga wakes as soon as someone steps in, and everyone else is pulled in with you.
    Skipped every room. Into the arena.
    The Naga fights at Lv 10.
    The way back closes. Defeat the Naga!
    Naga: when it rattles, a red lane shows its charge. Get out of the way and it crashes, dazed: strike then. A red-eyed charge can't be stopped, just move.
    Teleported Lv 1 [Wanderer] Dev to 503.000000, 64.000000, 549.100000
    The Naga spits at anyone who keeps away. Get close, make its charge miss, then strike.
    Teleported Lv 1 [Wanderer] Dev to 531.000000, 64.000000, 549.100000
    Teleported Lv 1 [Wanderer] Dev to 503.000000, 64.000000, 549.100000
    Teleported Lv 1 [Wanderer] Dev to 531.000000, 64.000000, 549.100000
    Applied effect Instant Health to Lv 1 [Wanderer] Dev
    Teleported Lv 1 [Wanderer] Dev to 517.000000, 64.000000, 549.100000
    Gave 3 [Emerald] to Lv 1 [Wanderer] Dev
    Everyone is down, so the Naga run is over. You keep all your items and everything you picked up.
    Lv 1 [Wanderer] Dev was killed while fighting Naga
    Killed Lv 1 [Wanderer] Dev
    You fell in the dungeon and were sent back. Your items are safe.
    The Naga's lair. [Enter: Public] [Enter: Private]
    Entering naga boss gate (protected)
    Leaving town. Tier 1 lands: pests and petty thieves.  (Lv 1+)
    Removed 3 item(s) from player Lv 1 [Wanderer] Dev
    Applied effect Resistance to Lv 1 [Wanderer] Dev
    Teleported Lv 1 [Wanderer] Dev to -492.500000, 70.000000, 1222.500000
    The Hydra's fire swamp. [Enter: Public] [Enter: Private]
    Entering hydra boss gate (protected)
    Fast travel unlocked: Hydra Gate. [Open map]
    Tier 3 lands: real threats. Bring gear and a plan.  (Lv 20+)
    Heads up: the Hydra is meant for Lv 25 (you're Lv 2). Bring friends, or level up first.
    Fight through 5 rooms to reach the Hydra.
    This run: Ash Bog > Witch's Mire > Scale Hall > Molten Pit > Scorched Hall.
    Enemies come in waves, from any side. Each gate opens when its room is clear. Clearing a room heals everyone, and if you fall you come back at the room you're on.
    Private challenge started.
    Supplies from Molten Pit are in your bag: a healing potion and food, and arrows.
    Supplies from Scorched Hall are in your bag: a healing potion and food, and arrows.
    Every room is clear. Walk into the arena when your party is ready: the Hydra wakes as soon as someone steps in, and everyone else is pulled in with you.
    Skipped every room. Into the arena.
    The Hydra fights at Lv 25.
    The way back closes. Defeat the Hydra!
    Boss loot: 7 items added to your bag and pouch.
    Lv 4 [Wanderer] Dev has reached the goal [Hydra Slayer]
    New clear: Hydra! Unlocked:
    • Tier 6 gear (Hydrafire) at the Blacksmith, from Lv 25
    • Moss Owl can join you (Tavern quest)
    • Vanguard can join you (Tavern quest)
    • Clan kingdom can grow to Keep
    • The Knight Phantoms's gate shows on your map
    • New bounty at the Bounty Master: Desert Run
    • New costume in your Wardrobe: Hydrascale
    • Clan Guards can go on the Fire Swamp expedition
    [[Open Journey]]
    The Hydra has been defeated by Dev!
    Loot window: 45s. Your loot went straight into your bag (each of you rolled your own). [Leave now]
    Killed Hydra
    New costume: Hydrascale. [Open Wardrobe]
    Returning in 45s
    ✦ Loot: [Hydra Trophy]
    Returning in 44s
    Returning in 43s
    Welcome back to town.
    ★ New title: Hydra Hunter (Beat the Hydra) [Wear it]
    Clear taken away.
    Fast travel point forgotten.
    Teleported Lv 4 [Wanderer] Dev to -249.500000, 69.000000, -292.500000
    The Naga's lair. [Enter: Public] [Enter: Private]
    Entering naga boss gate (protected)
    Leaving town. Tier 1 lands: pests and petty thieves.  (Lv 1+)

</details>

## PASS — Fast travel (Xaero's map button, town and Naga gate)

- fast travel key: ALT + M
- Xaero map key: gui.xaero_open_map
- map screen: xaero.map.gui.GuiMap
- map buttons: Map Switching Options | Cave Mode | (unset)§r Toggle dimension (hold shift to reverse) | Hop to specified coordinates | Camera is not attached to your character | ]§r Open settings | Open waypoint mini-menu | (unset) Rendering waypoints | Open tracked player menu | (unset) Minimap entity radar is displayed (requires Xaero's Minimap) | The chunk claim feature requires the Open Parties and Claims mod! | Export the map as a PNG file | Controls 
 
 Click and drag to scroll the map. 
 Scroll the mouse wheel to zoom in and out (CTRL for precise). 
 Right-click the map for some useful shortcuts. 
 Hold right-click and drag the mouse to select an area for an action (e.g claiming). 
 Some UI buttons have additional key bindings displayed in their tooltip. 
 
 Right-click a map element (e.g. waypoint) for options. 
 B§r to create a new waypoint. 
 +§r to create a quick temporary waypoint. 
 (unset)§r to switch the waypoint set. 
 (unset)§r to toggle rendering all waypoint sets. 
 (unset)§r to open the full waypoint menu. 
 
 Click here to edit the key bindings. | (unset) Zoom out 
 (or mouse wheel) | (unset) Zoom in 
 (or mouse wheel) | Fast Travel | Map key
- after travelling to town: at 0, 64, 130, chat: Travelling to Town in 3s. Don't move. / Travelling in 2... / Travelling in 1... / You arrive at Town. / Entering the town (protected) / Back in the safe lands around town.
- after travelling to gate_naga: at -242, 85, -287, chat: Travelling to Naga Gate in 3s (5 coins). Don't move. / Travelling in 2... / Travelling in 1... / You arrive at Naga Gate. (-5 coins) / Entering naga boss gate (protected) / Leaving town. Tier 1 lands: pests and petty thieves.  (Lv 1+)
- screenshot `226-xaero-map-fast-travel-button.png`
- screenshot `227-fast-travel-map.png`
- screenshot `228-fast-travel-arrived-town.png`
- screenshot `229-fast-travel-map-gate.png`
- screenshot `230-fast-travel-arrived-naga.png`

<details><summary>chat (14)</summary>

    Travelling to Town in 3s. Don't move.
    Travelling in 2...
    Travelling in 1...
    You arrive at Town.
    Entering the town (protected)
    Back in the safe lands around town.
    Fast travel cooldown cleared.
    Travelling to Naga Gate in 3s (5 coins). Don't move.
    Travelling in 2...
    Travelling in 1...
    You arrive at Naga Gate. (-5 coins)
    Entering naga boss gate (protected)
    Leaving town. Tier 1 lands: pests and petty thieves.  (Lv 1+)
    Fast travel cooldown cleared.

</details>

## PASS — Party and clan mates: outline, head markers, map faces; enemies on the minimap

- mates: 3, outlined 2, head markers 3 (1 at the screen edge); minimap mates 2, minimap enemies 1 (1 left off for height)
- player list name: Lv 4 [Wanderer] Dev
- target plate: 'Road Bandit', under the crosshair: Road Bandit, target: Road Bandit at 906, 150, -12, look -153.43512/2.6459324
- plate at 446,206 size 69x23 (100%) on 960x540, shaders: no Iris
- enemies outlined: 2 of 2 near
- red pixels around the bandit: outline on 1232, off 115 (shaders: no Iris)
- facing Rowan: head markers 3, at the edge 2, with a name 1
- Xaero map key: gui.xaero_open_map
- map screen: xaero.map.gui.GuiMap
- mates on the world map: 2
- screenshot `231-mates-first-person.png`
- screenshot `232-enemy-name-plate.png`
- screenshot `233-mates-far-marker.png`
- screenshot `234-mates-world-map.png`

<details><summary>chat (19)</summary>

    Teleported Lv 4 [Wanderer] Dev to 900.500000, 150.000000, 0.500000
    Marked 9 chunks in Overworld from [55, -2] to [57, 0] to be force loaded
    Successfully filled 1032 block(s)
    Successfully filled 2200 block(s)
    Wild lands
    Tier 2 lands: trolls, elves and ambushes.  (Lv 10+)
    Successfully filled 20 block(s)
    Summoned new Armor Stand
    Summoned new Armor Stand
    Made-up mate Ash added.
    Made-up mate Freya added.
    Made-up mate Rowan added.
    Summoned new Road Bandit
    Summoned new Road Bandit
    Teleported Lv 4 [Wanderer] Dev to 900.500000, 150.000000, 0.500000
    Made-up mates cleared.
    Killed 4 entities
    Successfully filled 20 block(s)
    Unmarked 9 chunks in Overworld from [55, -2] to [57, 0] for force loading

</details>

## PASS — Finish


## Skipped (this change doesn't touch them; main and the nightly run test every section)

- Town, HUD and building names
- Map: landmark names on Xaero's minimap and world map
- Town NPCs: dialogs, shops, unbreakable rolled weapon
- Mounts: Stablemaster, whistle, ride, Mount Journal
- Key screens (J quest log, N bestiary, K skills, O party, H guide, I kingdom book)
- Kingdom menu: one key, a tab for every screen, buttons in the inventory
- World enemies
- Rare bosses
- Clan: Heart, Keep, Steward and raid
- Caves: marked cave entrances you can walk down
- Wild sites: natural ruins and camps, guards, your own share, the journal
- World ambience: fireflies, falling leaves, pollen, birds
- Watchtowers: a tower on a hilltop, the view from the top, ringing the bell
- Wild roads: the road on from a town road's end
- Lighting: how bright the town, the night, the wilds and an unlit cave room look

