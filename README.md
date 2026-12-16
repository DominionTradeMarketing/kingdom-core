# Kingdom Core

The one custom mod for the Kingdom Core server: a fantasy RPG server for about 6 friends, built on Twilight Forest.

- **Minecraft** 1.21.1, **NeoForge** 21.1.268 (Twilight Forest needs 21.1.209 or newer), **Java** 21
- **Mod id:** `kingdom_core`
- Built from the official NeoForge 1.21.1 ModDevGradle template (see `TEMPLATE_LICENSE.txt`)

## Building

GitHub Actions builds the mod on every push. Open the run under the **Actions** tab and download the `kingdom_core-jar` artifact.

The same run also boots a dedicated server with Kingdom Core and Twilight Forest and checks that both loaded and the Twilight Forest dimension exists. That is a boot check, not a play test.

Locally (needs Java 21):

```
./gradlew build                 # jar in build/libs/
./gradlew runClient             # dev client with Twilight Forest
./gradlew runServer             # dev server with Twilight Forest (accept the EULA in run/eula.txt first)
./gradlew runSmokeTestServer    # boots, checks, shuts down (accept the EULA in run-smoke/eula.txt first)
```

## Test server setup

The server and every player need the same mods.

1. Install the **NeoForge 21.1.268** server (installer from https://projects.neoforged.net/neoforged/neoforge).
2. Put these in the server's `mods/` folder:
   - `kingdom_core-<version>.jar` from the Actions artifact
   - `twilightforest-1.21.1-4.8.3344-universal.jar` (CurseForge or Modrinth)
   - `regions-unexplored-0.6-neoforge-21.1.jar` and `lithostitched-1.8.1-neoforge-21.1.jar` (Modrinth): fantasy world generation
   - `tectonic-3.0.12-neoforge-1.21.1.jar` (Modrinth, server only): terrain shape
3. Start the server once, accept the EULA in `eula.txt`, start again.
4. Players install NeoForge 21.1.268 client with the same jars, except Tectonic (server only).

## Land protection and clan kingdoms

- **Protected zones** (nobody can build, break, open chests, use buckets or fire, or hurt townsfolk and animals; explosions don't break blocks):
  the town (saved when it is placed), 32 blocks around world spawn, 16 blocks around every boss gate, the whole dungeon dimension
  (players can still open the boss loot chest there), plus any zone an admin adds.
- **Claims**: the only way to claim land is a clan's **Kingdom Heart**. Its land is a square of chunks around the Heart
  (3 x 3 at Camp, growing to 13 x 13 at Crown). Only clan members can change it. Hearts must be at least 64 blocks
  (at full Crown size) from every protected zone and 16 from other kingdoms, and a member must have beaten the Naga.
- Players: `/kingdom land`, `/kingdom clan`, `/kingdom clan create <name>`, `invite <player>`, `join <clan>`, `leave`,
  `kick <name>`, `disband confirm`, `heart` (plant where you stand), `heart pickup confirm`, `list`.
- Admins: `/kingdom admin protect` (list), `protect town <x> <z>` (town centered on x z, same as `town placeat`),
  `protect add <name> <x1> <z1> <x2> <z2>`, `protect add <name> radius <blocks>`, `protect remove <name>`,
  `protect here`, `protect bypass` (toggle editing protected land), `clan settier <clan> <0-5>` (testing).

## Home server (xelabrain)

Start script and one-time setup guide: [`server/xelabrain/SETUP.md`](server/xelabrain/SETUP.md).

## Versions

Twilight Forest's version is set in `gradle.properties` (`twilightforest_version`). Regions Unexplored and Lithostitched are `regions_unexplored_version` and `lithostitched_version`. Keep the server's and players' jars on the same versions.
