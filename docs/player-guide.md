# Kingdom Core player guide

Short, player-facing basics. Xela (the Discord helper, `tools/xela`) reads this file, plus the game's own data
(bestiary, quests, dungeons, classes, gear, mounts, shops, rules), the default keys and the class notes in the
code. Keep each section true to the game: when you change something players do, update the section here too.
Each `## ` heading becomes one page in Xela's notes.

## How to join the server

- Windows, normal Minecraft Launcher, about 5 minutes, once: open the Minecraft Launcher once and sign in, then close it.
- Download **Install Kingdom Core.bat** (type `/join` or `!join` in the Discord channel for the link) and double-click it. If Windows says "Windows protected your PC", click More info, then Run anyway.
- Wait for "All set!". It adds NeoForge, the mods, a Kingdom Core launcher profile and a desktop shortcut.
- Always start the game from the **Kingdom Core desktop shortcut**. It updates your mods to match the server, then opens the launcher. Pick the Kingdom Core profile, Play, then Multiplayer: the server is already listed.
- Server address: `cried-welch.tun.ply.gg`
- Mac or Linux: use Prism Launcher and import the Prism pack (the `/join` message has the link).
- The server has a whitelist. Not whitelisted yet? Post your Minecraft name in the Discord channel.

## Problems joining or after an update

- "Channel missing", "mismatched mod" or a version error: close Minecraft completely and start again from the Kingdom Core desktop shortcut. It fetches the right mods.
- Don't launch the plain "NeoForge" profile; it has no Kingdom Core mods.
- The server updates itself often. If the game says your client is out of date, restart from the shortcut.
- Can't connect at all: the server may be off. Check with `!status` in Discord.

## Is the server on? Starting it

- The server is not on all the time. Type `!status` in the Discord channel to see if it's up.
- `!start` in the Discord channel starts it (only for people the owner allowed). It takes a minute or two to be ready.
- `/online` or `!online` in Discord lists who is playing right now.
- When the server updates, it restarts by itself with a one-minute warning in chat if players are on.

## Asking Xela

- Xela is the server's helper. Ask her about the game in Discord with `/ask`, `!ask your question`, or by mentioning the bot.
- Reply to her answer to ask a follow-up.
- She only knows what's in the game's data and this guide. If she isn't sure, check the ` menu or the guide (H) in game.

## Your first hour

- A "Getting started" box on the right of your screen always shows your next step with an arrow, and each step pays coins.
- The steps: pick a class at the Class Master, learn your first skill there (free, use it with Z), hunt 5 monsters outside the town walls, take a bounty from the Bounty Master in the market, ask the Tavern Keeper for the story quest, then scout the Naga's gate (look, don't go in yet). Scouting unlocks fast travel to the gate.
- Your first class is free. Switching class later costs coins at the Class Master.
- Press ` (the key under Esc) for the Kingdom menu: quests, skills, pouch, bestiary, town, map, travel, mounts, party, kingdom and the guide are all there.
- Press H for the in-game guide.

## Coins and money

- Coins are the server's money. You earn them from monster kills, bounties (Bounty Master, repeatable), quests and the story (Tavern Keeper), the King's royal bounties for beaten bosses, boss dungeons, and by selling to the Market Trader or ores and gems to the Jeweler.
- You spend them on class switches, skills (Class Master), gear (Blacksmith, Market Trader), potions (Alchemist), fast travel, mounts (Stablemaster) and your clan's kingdom.
- Coins you carry can be lost when you die (see the Bank rules). Coins in the bank (Banker, in the market house) are always safe and earn a little interest each day.

## Storing your things

- **Pouch** (menu > Pouch): loot and materials go in by themselves when you pick them up. No size limit.
- **Vault** (menu > Character > Vault, Alt+V, the Vault button under your inventory, or /vault): your own storage for gear and anything else, anywhere out of combat. Search, filter (weapons, armor, tools) and sort by tier, rarity or name. Hover or click an item to compare it with what you wear: green numbers are better, red worse. Right-click puts it on, Shift-click takes it out. "Store gear" moves the spare gear in your bag (not your hotbar) in one go. It starts with 45 slots; buy 45 more at a time with coins, up to 180. Nothing in it is lost when you die.
- **Clan storage** (Vault > Clan storage, or the Kingdom Book): your clan's shared materials, from anywhere, no chests. Click items in your inventory or pouch to put them in; "Deposit materials" puts in every kingdom material you carry. Any clan member can take things out, and the log shows who put in or took what. The Storehouse sets how much of each item it holds; upgrade it for more space.

## Health, food and dying

- There is no hunger. Food heals you instead; you can't eat at full health.
- Out of combat (about 10 seconds without being hit) your health refills by itself, except while poisoned, withering or burning, and not inside dungeon runs.
- When you die you can lose some of the coins you carry. Low-level players are safe. Banked coins are never lost.

## Getting stronger

- You gain XP and levels from kills, bosses, quests, bounties, events and finding new places. Levels raise your damage, speed and hearts on their own; there are no points to spend.
- New skills are bought at the Class Master (K opens your skills). Abilities go on Z, X, C and V.
- Better gear comes from the Blacksmith and from bosses. Beating bosses in order opens the next tier.
- Boss dungeons go in this order: Naga, Lich, Minoshroom, Hydra, Knight Phantoms, Ur-Ghast, Alpha Yeti, Snow Queen. The Dungeon Scout points the way, and each gate unlocks fast travel once you find it.

## Getting around

- Alt+M opens the fast travel map. Trips back to town are free; other trips cost a few coins.
- `/hub` takes you to town. `/sethome` and `/home` for your own home point.
- `/tpa <player>` asks to teleport to a friend, `/tpahere <player>` asks them to come to you.
- Mounts: buy or earn one at the Stablemaster, then whistle for it with Alt+R. Ctrl+R opens the Mount Journal.

## Playing with friends

- O opens your party. Party members near a kill share its XP and coins, and kills count for everyone's quests.
- Clans and clan kingdoms start at the Clan Registrar in town. A clan needs to beat the Naga before it can found a kingdom.
- I opens the Kingdom Book (blueprints) once your clan has a kingdom.
