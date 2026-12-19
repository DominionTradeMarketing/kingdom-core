# Kingdom Core UI design system (approved 2026-12-18)

One look and one way of moving around for every screen and HUD piece. Applies to every thread that draws UI.
References: Xbox Accessibility Guidelines 101 (text size) and 102 (contrast); WoW gossip + vendor windows;
FFXIV select menus; Skyrim dialogue (Tab = back one level); Wynncraft / Hypixel SkyBlock (labelled menus).

## What is wrong now (from the 2026-12-18 play test screenshots)
- Text drawn at 0.75x / 0.8x (shop, dialog small print, HUD, mate markers). A pixel font scaled by a fraction smears.
- At GUI scale 2 the 8 px font is 16 screen px tall at 1080p, under the 18 px minimum (XAG 101).
- 14 unlabelled icon tabs across the top of the menu. Nobody can tell what they are.
- Three different looks: dark panel, parchment book, vanilla stone buttons, plus a wooden board.
- Text cut or covered: skill names cut ("Whirlwin"), tooltips over buttons, book text running under buttons.
- Low-contrast colours: vanilla blue (3.6:1), dark grey (2.5:1), "locked" grey (3.4:1).
- No way back. NPC > shop > Esc closes everything; every Esc label is different ("Bow and leave", "Let's go").
- Info rows look like buttons; repeated info (quest name shown 3 times, coins shown twice on the HUD).

## Type
- One font size. Bigger titles only through `HudStyle.crispScale(...)`.
- Every font pixel must land on a whole number of screen pixels, 2 or more (text scale x GUI scale). 0.75x at
  GUI scale 2 is 1.5 px and smears; 0.8x always smears. Never `pose().scale` text by a plain fraction.
- Minimum for screens: 3 screen px per font px (24 px letters at 1080p). While a Kingdom screen is open, GUI
  scale 1-2 is raised to 3 if the window fits (client/Nav), otherwise the biggest scale that fits.
- Paragraph line height 12 GUI px (font is 9). Rows hold 1 line, 2 at most.
- Max 48 characters a line in paragraphs (panel text column at most ~240 GUI px).
- Sentence case. Capitals only for 1-2 word labels. Left-aligned (footer key hints may centre).
- Max 3 lines of story text before the objectives. Long lore goes in the Journal.

## Colour (each colour means one thing; contrast on the panel fill 0x16141A)
| Use | Colour | Contrast |
|---|---|---|
| Body text | F0ECE4 | 15.5 |
| Secondary text | BDB5A8 | 9.0 |
| Disabled / hint (never for needed info) | 8A8378 | 4.9 |
| Selected, titles, coins | FFD84A | 13.2 |
| Can do / owned / better | 8FE08F | 11.5 |
| Can't afford / danger / worse | FF7A6A | 7.2 |
| Where to go (places, distances) | 8CC8FF | 10.3 |
| Item rarity | rarity colours, names only | |
Banned on dark panels: vanilla blue 5555FF, dark grey 555555, dark green, dark red. Text needs 4.5:1, disabled 3:1.

## Panels and spacing
- One panel: dark iron fill (96% opaque), bronze trim, gold studs (HudStyle.plate). No parchment, no vanilla buttons.
- Header bar (22 px): icon, title (gold), subtitle (secondary). Footer bar (16 px): key hints as keycaps.
- 4 px grid. Padding 8, row gap 2-3, section gap 10. Rows 16-20 px with a 16 px icon.
- Selected row: dark gold fill + 2 px gold bar on the left. Hover = same, lighter.
- Buttons: our own (gold primary, dark secondary). One primary button per screen.
- Info that is not clickable is plain text or a tag, never a row that looks like a button.
- Details go in a side pane, not in hover tooltips. Tooltips never cover what they describe.
- Panel max 436x246 GUI px (fits 480x270, GUI scale 4 at 1080p); dialogs 280 wide.

## Navigation
- Every screen: header with breadcrumb ("Blacksmith > Buy gear") and a "< Back" button when it was opened
  from another screen. Backspace or mouse back = back one level. Esc = close everything. Same words everywhere.
- NPC = hub (WoW gossip / FFXIV): greeting (max 2 lines), then options with a type: shop, quest (!), service, talk.
  Number keys 1-9 pick. Shops, quests and services open as children and Back returns to the NPC.
- Shops: Buy / Sell / Buyback tabs in one window (WoW, Skyrim). Filters on one line.
- Kingdom menu: 6 labelled groups (Journey, Quests, Character, World, Journal, Kingdom), icon + word.
  Sub-pages as text tabs under the group. Tab / Shift+Tab move between groups.
- The screen remembers the selected row and scroll when you come back.

## HUD
- Quest tracker: one goal, one Where line (blue), progress. No coins, no class, no daily line (those live elsewhere).
- Coins only in the coin chip. Reward pop-ups use the banner (RewardToasts), not chat.
- World-space labels are drawn as HUD art (shader safe), 1x font, never scaled by a fraction.
- Minimal markers: small pip, text only when aimed near (mates PR 148 style).

## CI readability check (client/Readability)
The boot check's layout client and every play test screen draw each screen for real at GUI scale 2, 3 and 4
(1920x1080), record every string drawn and check the pixels. It fails on:
- text whose font pixels aren't whole screen pixels, or under 2 screen px;
- text contrast under 4.5:1 against what is really behind it (3:1 for `HudStyle.DISABLED` hints);
- two strings drawn over each other; text running under (not inside) a button.
Text leaving its panel is reported. Pictures: `layout-shots/` (boot check artifact) and `screenshots/ui-*@Nx.png`
(play test, pushed to the playtest-results branch). Screens join the strict list (`Readability.strict`) as they are
rebuilt; until then their problems are reported as notes.

## Code
- `HudStyle`: colours, `screenPanel`, `headerBar`, `footerBar`, `keyHints`, `keycap`, `button`, `row`, `tag`,
  `breadcrumb`, `crispScale`.
- `Nav`: Back stack, breadcrumb trail, Backspace / mouse back, `Nav.leaving(screen)` before a choice that opens
  another screen from the server, `Nav.backButton(x, y)` for the header, minimum GUI scale 3 for our screens.

## HUD size and titles (added 2026-12-18)

- **The HUD is drawn at 2 screen pixels per font pixel at 1080p** (3 at 1440p, 4 at 4K), even when the player's GUI
  scale is Auto (4 at 1080p). That is letters about 16 px tall, the size of WoW's and FFXIV's HUD text, so the tracker,
  chat, bars and titles stay a thin frame round the world. A smaller GUI scale the player picked is kept. Our screens
  still open at scale 3 or more; vanilla screens use the player's scale. Code: `Nav.wantedScale`.
- **Titles** ("Hall cleared", "Wave 2", "Raid!") are a small banner near the top (2x text, subtitle 1x, thin strip),
  gone within about two seconds, never giant letters across the middle of a fight. Code: `TitleBanner`.
- **The bottom cluster and the Tab player list are one step bigger** than the rest of the HUD: 3 screen pixels per font
  pixel at 1080p (1.5x). That covers the hotbar, health and level bars, coin and counter chips, skill slots, held item
  name, mount bars and the player list rows. They are what a player reads mid-fight, and at 2 px they were too small
  (person, 2026-12-18). Always a whole number of screen pixels, never more than the player's own GUI scale. Code:
  `Nav.bottomScale`, `Nav.pushBottom`, `Nav.pushTop`.
- **The held item's name sits above the chips**, not across them (vanilla's spot is where the counter and coin chips
  are). Chat lifts above that line too.
- **Riding keeps our HUD.** Health, level bar, chips and skill slots stay; vanilla's hearts, armor, mount icons and jump
  meter never come back. The mount gets one row above the chips: "Mount" health on the left and "Wings" (flying
  mounts) or "Jump" charge (the others) on the right. Code: `VitalsHud.mountRow`.

## Clan crests (added 2026-12-18)

A clan's crest (picked in the Kingdom Book) is shown small wherever the clan or its members appear: before the name on
name tags and in the player list (a 9 px glyph in the `kingdom_core:icons` font), on the corner of the face in party
frames (10 px), in the header of a player's profile (22 px), in the Kingdom Book header, and as the kingdom's icon on
the minimap and world map. Code: `client/Crest`; the HUD sync sends `crests` and `clanCrests`.

## Crafting NPC screens (added 2026-12-18)
- Asked by the person on the Blacksmith: "Why is this all at the bottom?", "This is hidden", "remake the blacksmith menu to be better". The old screen was one long dialog list: ten tiers first, the pieces you can upgrade last, the rest behind "More".
- An NPC with several jobs gets `client/WorkbenchScreen` instead of a dialog, after the tabbed crafting windows of other RPGs (Diablo 4 blacksmith, WoW crafting): header with coins, one progress strip (a pip per tier), a tab per job, the tab's choices as a list on the left, the chosen one's details and one big button on the right.
- Rules: the first tab is the thing players come for and opens on the first row that is ready; a number on the tab says how many are ready; nothing is behind "More"; every need shows have / need in green or red and where it comes from; keys 1-9 pick a tab, Up/Down a row, Enter presses the button.
- The Blacksmith (`npc/BlacksmithMenu`): Upgrade, Alloys, Reforge, Extras (amulet, Silver Edge), Salvage, Shop. Rows that other systems add with `ClientSync.Dialog` are converted as they are, so those systems need no change. Without a class he is still the short dialog that sends you to the Class Master.
- The play test opens it as a Warrior and runs the layout and readability checks on the Upgrade, Alloys and Extras tabs.

## Menus stay open after an action (added 2026-12-19)
- Person: "I hate how a menu closes everytime you do an action". A dialog button that does something (buy, equip, claim, deposit, upgrade) keeps the menu open and the server shows it again with the new state (`network/StayOpen`, sent as `/kingdom ui stay <command>`). Scroll position is kept.
- Buttons that take you somewhere or end the talk still close it: track, travel, whistle, dungeon, teleports, hub/home, leave.
- The reply that used to land in hidden chat ("Bought ...", "You need 40 coins") shows in the menu footer for a few seconds (`client/Notice`).
- New menus: refresh in place after an action; never close unless the action moves the player or opens another screen.
