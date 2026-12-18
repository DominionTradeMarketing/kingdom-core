# Town generator

The town is generated in code, not hand-built.

- `town.py` builds the ~300x300 town and writes 36 structure tiles (50x50) plus `town.json`
  (tile offsets, NPC spots, spawn) into `src/main/resources/data/kingdom_core/structure/town/`.
- `render.py` draws preview pictures (top-down map, view from the south, close-ups) without Minecraft.

```bash
python3 tools/town/town.py                                   # regenerate the tiles
python3 tools/town/render.py previews/ src/main/resources/data/kingdom_core/structure/town/town.json   # also updates the in-game town map picture
```

Needs Python 3 with numpy and Pillow. Same seed, same town.

In game (operator): stand on flat ground where the market square should go and run
`/kingdom admin town place`, then click the confirm button. It clears a 300x300 area centered on you,
fills any dip underneath, places the tiles over a minute or two, sets world spawn at the main gate
and puts the Tavern Keeper and Class Master in their buildings. Other NPC spots are in `town.json` for when those NPCs exist.

From the server console (or by an operator anywhere): `/kingdom admin town placeat <x> <z>` centers the
town on x z in the overworld, sitting on the ground found at that spot. No confirm step, so double-check
the coordinates.

To update one part of a town that is already placed (after changing it here), without touching the rest:
`/kingdom admin town redo <part>` (console too). Parts are town.json `regions`: `market` (the whole market square)
and `fountain`. It clears that part, places it again from the tiles, puts the names, signs and bounty board
posters back up and moves any townsfolk out of new walls or water.

## Outskirts (roads, signposts, farmstead, lumber camp, quarry yard)

`town.json` `outskirts` holds three roads out of the south, west and east gates to 150 blocks past the walls
(`roads`, `road_ends` where the wild roads carry on), `signposts`, and three `places` with their own templates
(`town/outskirts_<name>.nbt`, written by `build_outskirts`). The game lays them over the real land as the last
step of every town build (`town/OutskirtsBuilder.java`): a smoothed 3-wide dirt path with edging in the land's
own look, plank bridges with rails over water, lantern posts every `lamp_every` blocks, each place on a levelled
pad (nudged if the spot is wet or rough) and protected like the town, and signposts listing the town and boss
gates that lie each way. Re-lay them on a placed town with `/kingdom admin town outskirts` (console too).
`check_outskirts` fails the generator if a place sits on a road or too close to the walls.

## Windows

`check_windows` fails the generator if any glass pane is beside a door, at a corner or where another wall meets
it, or not flush in a straight wall. `fix_windows` fills stray panes with the wall around them.
