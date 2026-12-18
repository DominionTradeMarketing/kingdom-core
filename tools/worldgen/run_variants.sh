#!/usr/bin/env bash
# Biome map job (CI): for each setting in tools/worldgen/variants.json, starts the real server (installed by
# server/xelabrain/setup.sh) on a fresh world with the same seed, writes the biome maps (BiomeMap.java) and stops.
#
#   bash tools/worldgen/run_variants.sh <server dir> <out dir> [seed] [x,z center]
#
# The first run (default settings) also saves the config files the world-gen mods wrote, under <out>/configs/.
set -euo pipefail

SERVER="$(cd "$1" && pwd)"
OUT="$(mkdir -p "$2" && cd "$2" && pwd)"
SEED="${3:-kingdom-core-ci}"
CENTER="${4:-}"   # x,z of the map center (blank = town or spawn)
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
VARIANTS="$HERE/variants.json"

cd "$SERVER"
set_prop() { if grep -q "^$1=" server.properties; then sed -i "s|^$1=.*|$1=$2|" server.properties; else echo "$1=$2" >> server.properties; fi; }
set_prop level-seed "$SEED"
set_prop online-mode false
set_prop max-tick-time -1
set_prop view-distance 4

run_server() { # label
  rm -rf world
  local heights=true   # ground heights: town site finder (live) and terrain pictures (relief.py, every setting)
  java -Xms2G -Xmx4G -Djava.awt.headless=true -Dkingdom_core.biomemap="$OUT/$1" -Dkingdom_core.biomemap.center="$CENTER" -Dkingdom_core.biomemap.heights=$heights -Dkingdom_core.biomemap.holes=${HOLES:-true} \
    @libraries/net/neoforged/neoforge/21.1.268/unix_args.txt nogui > "$OUT/$1.log" 2>&1 < /dev/null || true
  grep "KINGDOM_CORE_BIOMEMAP" "$OUT/$1.log" || true
  grep -q "KINGDOM_CORE_BIOMEMAP: PASS" "$OUT/$1.log" || { tail -80 "$OUT/$1.log"; echo "::error::Biome map failed for $1"; exit 1; }
}

# 'run' in variants.json (optional) limits the job to those settings, e.g. to fit the 60 min limit
# (each setting takes ~13 min on a hosted runner). Without 'default' in it, the live server config is the base.
RUN="$(python3 -c "import json,sys; v=json.load(open(sys.argv[1])); print(' '.join(v.get('run') or v['variants']))" "$VARIANTS")"
mkdir -p "$OUT/configs"
if [[ " $RUN " == *" default "* ]]; then
  # Defaults first, with no world-gen config files, so the mods write their own defaults.
  rm -f config/tectonic.json
  rm -rf config/regions_unexplored*
  touch "$OUT/.before"
  HOLES=true run_server default
  find config -maxdepth 2 -newer "$OUT/.before" -type f | sort | tee "$OUT/configs/written.txt"
  cp config/tectonic.json "$OUT/configs/" 2>/dev/null || echo "::warning::Tectonic wrote no config/tectonic.json"
  cp -r config/regions_unexplored* "$OUT/configs/" 2>/dev/null || true
  cp config/tectonic.json "$OUT/configs/tectonic.default.json" 2>/dev/null || true
else
  # The live config is the defaults plus the live setting's changes, so the other settings merge onto it the same way.
  cp "$HERE/../../server/xelabrain/config/tectonic.json" "$OUT/configs/tectonic.default.json"
fi
FULL="$(python3 -c "import json,sys; print('yes' if not json.load(open(sys.argv[1])).get('run') else 'no')" "$VARIANTS")"

for label in $RUN; do
  [ "$label" = default ] && continue
  cp "$OUT/configs/tectonic.default.json" config/tectonic.json
  python3 "$HERE/apply_variant.py" "$VARIANTS" "$label" config/tectonic.json
  HOLES=$([ "$FULL" = yes ] && echo true || echo false) run_server "$label"
  # The setting must have taken: a different setting has to give a different map.
  if [ -f "$OUT/default/wide.bin" ] && cmp -s "$OUT/default/wide.bin" "$OUT/$label/wide.bin"; then
    echo "::error::$label gave the same map as default, so its config wasn't read"; exit 1
  fi
done
cp "$OUT/configs/tectonic.default.json" config/tectonic.json

# The server's own config (server/xelabrain/config/tectonic.json) must be the 'live' setting.
live="$(python3 -c "import json,sys; print(json.load(open(sys.argv[1]))['live'])" "$VARIANTS")"
cp "$OUT/configs/tectonic.default.json" "$OUT/configs/tectonic.$live.json"
python3 "$HERE/apply_variant.py" "$VARIANTS" "$live" "$OUT/configs/tectonic.$live.json" > /dev/null
python3 - "$OUT/configs/tectonic.$live.json" "$HERE/../../server/xelabrain/config/tectonic.json" <<'PY'
import json, sys
a, b = (json.load(open(p)) for p in sys.argv[1:3])
if a != b:
    sys.exit("::error::server/xelabrain/config/tectonic.json is not the 'live' setting in tools/worldgen/variants.json")
print("server config matches the live setting")
PY
