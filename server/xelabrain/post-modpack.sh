#!/usr/bin/env bash
# Posts the "how to get the modpack" message to the server's Discord channel, with the
# Windows installer for the normal Minecraft Launcher attached. Uses the webhook already saved in
# ~/kingdom-core-server/config/kingdom_core-discord.json (never stored in the repo).
#
#   bash post-modpack.sh
#
# Pin the message in Discord afterwards (webhooks can't pin).

set -euo pipefail
SERVER_DIR="${SERVER_DIR:-$HOME/kingdom-core-server}"
CONF="$SERVER_DIR/config/kingdom_core-discord.json"
BAT_URL="https://github.com/DominionTradeMarketing/kingdom-core/raw/pack/Install%20Kingdom%20Core.bat"
PRISM_URL="https://github.com/DominionTradeMarketing/kingdom-core/raw/pack/KingdomCore-Prism.zip"
ADDRESS="cried-welch.tun.ply.gg"

WEBHOOK="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("webhookUrl",""))' "$CONF")"
[ -n "$WEBHOOK" ] || { echo "No webhookUrl in $CONF" >&2; exit 1; }

TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
curl -fsSL -o "$TMP/Install Kingdom Core.bat" "$BAT_URL"

read -r -d '' TEXT <<MSG || true
**:crossed_swords: How to join Kingdom Core** (normal Minecraft Launcher, about 5 minutes, once)

**1.** Open the Minecraft Launcher once and sign in, then **close it**.
**2.** Download **Install Kingdom Core.bat** below and double-click it. If Windows says "Windows protected your PC", click **More info**, then **Run anyway**.
**3.** Wait for **All set!** It adds NeoForge, the mods, a **Kingdom Core** launcher profile and a desktop shortcut. Your normal worlds aren't touched.
**4.** Click **Play** in the launcher. In game: **Multiplayer**, then **Kingdom Core** is already listed.

**Every time after:** start with the **Kingdom Core** desktop shortcut. It updates the mods to match the server, then opens the launcher.
Mac or Linux: use Prism Launcher and import <$PRISM_URL>
Not whitelisted yet? Post your Minecraft name here.
MSG

python3 - "$TEXT" > "$TMP/payload.json" <<'PY'
import json, sys
print(json.dumps({"username": "Kingdom Core", "content": sys.argv[1], "allowed_mentions": {"parse": []}}))
PY
curl -fsS -F "payload_json=<$TMP/payload.json" -F "files[0]=@$TMP/Install Kingdom Core.bat" "$WEBHOOK?wait=true" \
  | python3 -c 'import json,sys; d=json.load(sys.stdin); print("Posted message", d["id"], "in channel", d["channel_id"])'
