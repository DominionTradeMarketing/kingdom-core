# How changes get tested and shipped

**Short version for threads and helpers:** open a pull request, wait for its checks to go green, then
add the label **`ready`**. The batch merge tests every ready pull request together and merges them.
Merge by hand only if the pull request changes `.github/workflows/` (those can't be batched).

## Pull request checks (Build workflow)
- Quick jar build first, then side by side: boot check (+ screen layout + backups), town check, agent play
  test, Windows install.
- **Targeted play test:** a pull request runs only the play test sections its change touches
  (`tools/playtest/sections.json`, picked by `tools/playtest/select_sections.py`). Changes to
  `PlaytestClient.java` pick sections line by line. Shared code (network, saved data, build files,
  workflows, the play test harness) runs every section. The job summary says what was picked and why.
  Try the rules: `python3 tools/playtest/select_sections.py --files <paths>`.
- A newer push to the same pull request cancels the older run.
- The boot check may take 45 minutes before it is stopped (it needs about 15).
- **Files `sections.json` doesn't list** (usually ones a change just added) get the sections of the files that
  name them, followed through other unlisted files. Every section still runs when that can't be told safely:
  the file registers itself with the game (`@EventBusSubscriber`, `@SubscribeEvent`, a mixin), nothing names
  it, or a file that runs in every section names it. Listing a new file in `sections.json` is still best.
- **Every-section runs are split in 4** (`shards` in `sections.json`), run side by side: about 16 minutes
  a group (server start included) instead of 25 for the old last group. A new play test section needs a key in `PlaytestClient.SECTION_KEYS`, its files in
  `sections.json`, and a place in `shards` (otherwise it joins the last group).
- The Windows install test runs on a pull request only when it changes `tools/clientpack/`,
  `server/xelabrain/setup.sh` or workflows; main, batches and the nightly run always run it.

## Batch merge (`batch-merge.yml`: when any Build finishes, and every 5 minutes)
1. Takes open, non-draft pull requests labeled `ready` whose own checks are green.
2. Merges them on top of main in the `batch` branch. A conflicting one is left out, labeled
   `batch-failed`, and gets a comment.
3. Runs the **full** Build on `batch` (every play test section).
4. Green and main unchanged: merges them in the same order and starts Build on main, which reuses the
   batch's tested jar (identical code), so the server updates a few minutes later.
5. Red: the batch is only failed for what it broke (`tools/ci/batch_test.py`, the way Chromium's commit queue
   does it). The failed jobs are **retried once** on the same code, and at the same time the failed play test
   groups run **on main without the batch** (Build input `playtest_group`, a "main check": nothing deploys).
   - **Passes on the retry:** the test is flaky. The batch merges, and an issue `Flaky play test: <key>`
     (label `flaky-test`) is opened or gets a comment. Fix flaky tests: each case costs about 15 minutes.
   - **Fails on main too:** main is red, the batch didn't do it. An issue `Red on main: <key>` (label
     `red-on-main`) is opened. While it is open, a play test that finished and failed **only** in that section
     passes with a warning (every run, pull requests too), so other updates keep shipping. The section still
     runs every time, and the first batch where it passes closes the issue. A red-on-main issue means a bug or
     a broken test is live: fix it first. Never open or label one by hand (only the workflow's own count).
   - **Still red, green on main:** step 6.
6. Blame: it works out which pull requests touch what failed (the failed play test sections, through
   `sections.json`; a failed build, boot check or Windows test makes every one a suspect).
   - **One suspect:** only it gets `batch-failed` and a comment. Fix, then remove the label.
   - **Several:** the others stay ready, half the suspects wait with `batch-later`, and the next batch
     starts right away with the rest, until one is left. `batch-later` clears itself; never add it by hand.
   - A cancelled batch labels nothing.

## Main, deploy, nightly
- **Town check** (every town block, the town on real terrain: about 5 minutes) is its own job beside the boot
  check (`kingdom_core.smokeTest.town=only`; the boot check runs with `false`). It runs on a pull request only
  when its play test sections include `town` or `wild`; main, batches and nightly always run it.
- **Screen layout check** lays out each different saved screen once (identical dialogs are skipped and counted
  as `repeats skipped`) and writes its pictures on background threads.
- **Saved test world:** the play test reuses a world with the town and every boss gate already built
  (`actions/cache`, key = hash of the town, gate, NPC, world-gen and data files). A change to any of those
  builds a fresh one and saves it. A cache saved by a pull request or the `batch` branch is only visible to that
  branch, so after every merge main builds the world for the new code once (`seed-test-world`, beside the deploy)
  and saves it from main, where every pull request that doesn't change those files can read it.
- Build on main reuses a fully tested jar when main's code is exactly what a pull request or batch
  tested (same git tree); otherwise it runs everything.
- A green main Build publishes the client pack (its `deploy` job starts `publish-pack.yml`); xelabrain's `autodeploy.sh`
  puts it on the server within 2 minutes (see `server/xelabrain/SETUP.md`).
- After each deploy the server posts the merged pull request titles to Discord `#updates` as patch notes
  (`server/xelabrain/post-update-notes.py`). Titles starting with CI, play test, boot check, docs or build are left out.
  Write every other title for players: what changed for them, in plain words.
- Nightly at 2 AM Eastern: a full Build of main, every section.
- **Play test with shaders** (how most players see the game): run Build by hand with `playtest_shaders` ticked. It adds
  Iris, Complementary and the pack's shader settings to the play test client and publishes to `playtest-results-shaders`
  (see `docs/lighting.md`).
- Check that play test sections don't depend on each other: run Build by hand with
  `playtest_each` = `all` (or a few keys). Every section passed on its own on 2026-12-17 (fast travel
  brings the Naga gate section with it: it needs the gate visited first).
