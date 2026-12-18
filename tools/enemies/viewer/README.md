# Geo viewer (quick look at a GeckoLib model without starting Minecraft)

Renders `geo/entity/<name>.geo.json` + texture + an animation pose the way Blockbench/GeckoLib place them
(x mirrored, rotations [-x, -y, z], order ZYX), with Minecraft-like flat lighting. Checked against in-game
screenshots of the troll and harpy (2026-12-18). Use the in-game play test (`playtest_each=enemies`) for the final look.

```
cd tools/enemies/viewer && npm install
node render.js ../../../src/main/resources/assets/kingdom_core mossback_troll /tmp/troll.png walk 0.4 30 12
node render.js <assets> --batch jobs.json   # [{"name","out","anim","time","yaw","pitch","w","h","glow"}]  glow: true = see-through full-bright (GlowGeoRenderer mobs); night: true = dark scene, <name>_glowmask.png shown as emissive
```
Uses the pre-installed Playwright Chromium.
