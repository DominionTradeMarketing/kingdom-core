# Lessons learned (never repeat these)

Every pull request is checked against this list (see the pull request template). Each row is a mistake that
reached the person or a play test, the rule that came out of it, and what guards it now. **Auto** = a check
fails the build. **Review** = no cheap check yet: the author confirms it in the pull request.
`LessonsTest` fails the build if a file named in the Guard column is missing, so the list can't go stale.

Add a row whenever the person reports a new kind of mistake. Prefer turning a Review row into an Auto one.

## The vision bar (person, 2026-12-19 after the play test)
Every update must work toward this, not only "work":
1. **It looks cool.** Costume / Wardrobe quality is the bar. Kingdom crests style is the art reference.
2. **It feels smooth and satisfying.** Combat has weight and feedback, menus stay open, nothing is clunky.
3. **The world looks hand-built.** Roads, cave entrances, ruins and walls never look generated or ugly.
4. **Show pictures before shipping visuals.** Anything players see gets a picture (or a short clip) in the pull request.
5. **Fun and QoL first.** Not too hard, no tedious grind. Benchmark the flow against real RPGs.
6. **It fits the rest.** It feeds and is fed by the other systems (journey), and no class or spin-off is left out.

## Mistakes and guards

| # | Mistake that happened | Rule now | Guard |
|---|---|---|---|
| 1 | Windows jutting out of walls, beside doors, in corners | Windows sit flush in a straight wall, away from doors and corners, in every generator | Auto: `tools/town/town.py` (check_windows), `src/test/java/com/dominiontrademarketing/kingdomcore/lessons/WildWindowsTest.java` |
| 2 | Floating blocks and dark ground in town | No floating blocks, lit ground | Auto: `tools/town/town.py` (check_floating, check_light) |
| 3 | Shrunken, cut or overlapping text in menus | One UI style, readable at GUI scale 2 to 4 (`docs/ui-design-system.md`) | Auto: `src/main/java/com/dominiontrademarketing/kingdomcore/client/Readability.java`, `src/main/java/com/dominiontrademarketing/kingdomcore/client/LayoutTest.java` |
| 4 | Menus closed after every button | A menu stays open after an action and shows the new state; only travel/leave closes it | Review (PR 265 adds `network/StayOpen`: route new dialog actions through it) |
| 5 | Health bar vanished after the HUD was scaled | HUD changes are checked in the real client picture | Auto: `src/main/java/com/dominiontrademarketing/kingdomcore/client/PlaytestClient.java` (hud-after-join bar pixels, PR 263) |
| 6 | A needed drop (Gloom Gel) could not be found | Every needed drop is findable and reliable | Review until PR 239's findability boot check is on main |
| 7 | Drops with no use cluttered inventories | Every new drop needs a use (`docs/lean-loot.md`) | Review |
| 8 | A class was missed by an update | No class or spin-off is ignored; each has strengths and a weakness | Auto: `src/test/java/com/dominiontrademarketing/kingdomcore/rules/ClassStatsTest.java`; Review: name each class in the PR |
| 9 | Cut content came back (diamond/netherite gear, enchanting, Nether/End, TF boss gear) | Cuts stay cut (`docs/vanilla-cuts.md`) | Auto: `src/main/java/com/dominiontrademarketing/kingdomcore/qol/VanillaCuts.java` (selfTest) |
| 10 | Ravines, ugly and far too many cave entrances, roads filling cave stairwells | Generated world features look hand-built and don't damage each other | Auto: `src/main/java/com/dominiontrademarketing/kingdomcore/world/RavineFill.java` (walkable check); Review: pictures of new world features |
| 11 | Caves pitch black, game too dark | Every place a player goes is readable without shaders | Review: picture without shaders |
| 12 | Bosses trivial from range (kiting) | Every fight is tested for melee and ranged classes | Review |
| 13 | Hollow Stag fight looked and felt awful | Every boss fight gets a picture/clip and a feel check before shipping | Review |
| 14 | Gear showed no stats; couldn't tell if a drop was better | Every item a player can wear or wield shows its stats and a compare | Review |
| 15 | Archer and Mage combat felt clunky | Combat changes are checked for feel (wind-up, impact, sound, effect) in game | Review |
| 16 | Things called "working" before an in-game test | Never call it working until built and tested in game; no merging red | Auto: CI play test (`docs/ci.md`) |
| 17 | Bosses reachable out of story order | Boss fights sealed until their story quest is done | Auto: `src/test/java/com/dominiontrademarketing/kingdomcore/rules/StoryLockTest.java` |
| 18 | A mod added without asking | Ask the person before adding any mod | Review |
