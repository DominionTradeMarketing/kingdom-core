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

## Home server (xelabrain)

Start script and one-time setup guide: [`server/xelabrain/SETUP.md`](server/xelabrain/SETUP.md).

## Versions

Twilight Forest's version is set in `gradle.properties` (`twilightforest_version`). Regions Unexplored and Lithostitched are `regions_unexplored_version` and `lithostitched_version`. Keep the server's and players' jars on the same versions.
