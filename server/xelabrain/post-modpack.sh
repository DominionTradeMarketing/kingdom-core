#!/usr/bin/env bash
# Posts the "how to get the modpack" message to the server's Discord channel, with the
# one-time Prism Launcher import file attached. Uses the webhook already saved in
# ~/kingdom-core-server/config/kingdom_core-discord.json (never stored in the repo).
#
#   bash post-modpack.sh
#
# Pin the message in Discord afterwards (webhooks can't pin).

set -euo pipefail
SERVER_DIR="${SERVER_DIR:-$HOME/kingdom-core-server}"
CONF="$SERVER_DIR/config/kingdom_core-discord.json"
ZIP_URL="https://github.com/DominionTradeMarketing/kingdom-core/raw/pack/KingdomCore-Prism.zip"
ADDRESS="cried-welch.tun.ply.gg"

WEBHOOK="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("webhookUrl",""))' "$CONF")"
[ -n "$WEBHOOK" ] || { echo "No webhookUrl in $CONF" >&2; exit 1; }

TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
curl -fsSL -o "$TMP/KingdomCore-Prism.zip" "$ZIP_URL"

read -r -d '' TEXT <<MSG || true
**:crossed_swords: How to join Kingdom Core**
One-time setup, about 10 minutes. After that the game updates itself every time you press Play.

**1.** Install **Prism Launcher**: <https://prismlauncher.org/download> and sign in with your Microsoft (Minecraft) account under **Accounts**.
**2.** In Prism click **Add Instance**, then **Import**, and paste this link (or download the attached file and pick it):
\`$ZIP_URL\`
**3.** Double-click **Kingdom Core**. The first start downloads all the mods. Keep **Iris** and **Complementary** ticked for shaders, or untick them on a slow PC.
**4.** In game: **Multiplayer**, then **Kingdom Core** is already listed (\`$ADDRESS\`). Say **Yes** to the texture pack.

Not whitelisted yet? Post your Minecraft name here.
MSG

python3 - "$TEXT" > "$TMP/payload.json" <<'PY'
import json, sys
print(json.dumps({"username": "Kingdom Core", "content": sys.argv[1], "allowed_mentions": {"parse": []}}))
PY
curl -fsS -F "payload_json=<$TMP/payload.json" -F "files[0]=@$TMP/KingdomCore-Prism.zip" "$WEBHOOK?wait=true" \
  | python3 -c 'import json,sys; d=json.load(sys.stdin); print("Posted message", d["id"], "in channel", d["channel_id"])'
