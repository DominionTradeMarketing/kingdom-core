# Lighting: being able to see

Asked 2026-12-18: "the lighting can be a little off, its hard to actually see things. Compare it to other modpacks."

## What made it hard to see
- The pack turned on Complementary Reimagined with its stock settings and left Minecraft's Brightness at 50%.
- Complementary reads the Brightness slider: an unlit cave gets `0.0056 + brightness * 0.043` light, and night and rain
  light scale with it too. At 50% an unlit room is close to black.
- Stock Complementary shadows are deep: the shaded side of a building is far darker than the sunny side.

## What other packs do (their shipped files, 2026-12-18)
| Pack | Brightness | Shaders | Light from a held torch |
| --- | --- | --- | --- |
| Better MC 5 (NeoForge 1.21.1) | Bright | off until the player picks one | Sodium Dynamic Lights |
| Medieval MC 5 (NeoForge 1.21.1) | 50% | Complementary + Euphoria, exposure and dark tones raised | Sodium Dynamic Lights |
| Antique Runes (NeoForge 1.21.1) | Bright | off by default, 6 packs offered | LambDynamicLights |
| Fantasy++ (Fabric 1.20.1) | default | BSL | LambDynamicLights, plus a full-bright pack |
| ElderGuard (Fabric 1.21.1) | 50% | Rethinking Voxels (coloured light from every lamp) | Dynamic Lights |

Every one of them either starts brighter than Minecraft's default, tunes its shader, or both, and every one lights the
ground around a held torch.

## What Kingdom Core does
- **Starts on Bright.** `client/Brightness` raises the slider to Bright once per game folder (marker
  `config/kingdom_core/brightness-v1`). A player who lowers it afterwards keeps their choice.
- **Shader settings in the pack:** `tools/clientpack/files/shaderpacks/<shader pack>.txt`. Iris reads it because it is
  named after the shader pack, so `build_pack.check_shader_settings` fails the pack build if the names drift apart.
  The file is only written when the player has none, so someone who tunes their own shader keeps it.
  - `CAVE_LIGHTING`: light where there is no sky (caves, closed rooms).
  - `AMBIENT_MULT`: light in shadows by day.
  - `LIGHT_COLOR_MULTS` + `LIGHT_NIGHT_I`: moonlight.
- **Never fully black without shaders:** `mixin/client/LightTextureMixin` keeps Minecraft's own light table at or above
  `Brightness.FLOOR` (0.03; the Nether has 0.1; 0.07 made an unlit room brighter than a held torch did). An unlit cave room measured 11 of 255 before it. Shader packs ignore
  that table; the shader settings above are their floor.
- **A held torch lights the ground:** LambDynamicLights in the client pack (approved 2026-12-18). With shaders on,
  Complementary's own handheld light does the same.
- **Measured in the play test:** the `lighting` section takes pictures of the town at noon and midnight, the wilds at
  midnight and a closed stone room unlit, with a torch in the hand and with a torch on the floor, HUD hidden, and measures how bright the ground half of
  each is. The checked night picture is a grass field and wall built for the test (the same every run); the wilds
  picture is at a random spot and is only reported. A place under its floor (`LIGHT_MIN_*` in `PlaytestClient`) fails the run. Each place is also measured at
  50% brightness, so the report shows what the default buys.
- **With shaders:** run Build by hand with `playtest_shaders` ticked (and `playtest_each` = `lighting` for only this
  section). Results and pictures go to the `playtest-results-shaders` branch.

## Changing how bright it is
Change the numbers in the settings file, run the shader play test, and look at the pictures and the brightness lines
in the report. Players who already have a settings file keep theirs: tell them to delete
`shaderpacks/<shader pack>.txt` in their game folder (or use Shader Packs, Shader Pack Settings in game).

## Ores

- A friend couldn't tell the ores apart (2026-12-19). Cause: all eight of our ores were the same scatter of small dots in another colour, and several colours sit close to one of Minecraft's (silver, moonstone and diamond; ruby and redstone; sapphire and lapis; jade and emerald; topaz and gold).
- Now each ore has its own shape too, the way Minecraft redrew its own ores in 1.17 so colour-blind players can read them. The shapes are drawn in `tools/mining/make_mining.py` (`ORE_SHAPES`, block colours in `ORE_COLOURS`); it refuses to write two ores that are close in both shape and colour, and the unit test `OreLooksTest` checks the shipped textures the same way.
- The Lighting play test builds every ore (ours and Minecraft's, stone and deepslate) on a wall by torch light: picture `ore-wall`.
- Minecraft's own ores are drawn by the server's texture pack (Excalibur). Its coal ore is faint; the mod can't change a texture the server pack supplies.
