# Kingdom Core: rules for every change

Fantasy RPG server for about 6 friends. NeoForge 1.21.1, Java 21, Twilight Forest + this mod.

**Before you start and before you open a pull request, read [docs/lessons.md](docs/lessons.md).** It holds the
person's vision bar and every past mistake. A change that repeats one is not done.

## The vision bar (short)
- **Looks cool** (Wardrobe/costume quality), **feels smooth** (combat weight, menus stay open), and the
  **world looks hand-built** (never generated-ugly roads, entrances or ruins).
- **Show pictures before shipping anything players see** (put them in the pull request).
- Fun and QoL first, not too hard, no grind. It must fit the other systems, and no class or spin-off is left out.

## Standing rules
- Ask the person before adding any mod. Never call anything working until it is built and tested in game.
- Every needed drop findable and reliable; every new drop has a use.
- Cut and staying cut: Twilight Forest boss gear, vanilla diamond/netherite gear, enchanting, Nether and End.
- Keep `docs/player-guide.md` current when players would notice the change.
- Ship by adding the `ready` label once checks are green (`docs/ci.md`). Workflow changes are merged by hand.

## When the person reports a new kind of mistake
Add a row to `docs/lessons.md` in the same pull request as the fix, and add a cheap automated check when you can
(a unit test under `src/test`, a boot self-test, or a play test assertion).
