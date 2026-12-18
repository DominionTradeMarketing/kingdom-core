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
