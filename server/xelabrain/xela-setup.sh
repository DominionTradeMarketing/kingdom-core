#!/usr/bin/env bash
# Installs or updates Xela, the Discord helper (tools/xela). setup.sh runs it on every deploy; safe to repeat.
#   bash xela-setup.sh [SERVER_DIR]
# Turn Xela off for good:  touch ~/kingdom-core-server/xela.off && systemctl --user disable --now xela-helper
set -uo pipefail

SERVER_DIR="${1:-$HOME/kingdom-core-server}"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd "$HERE/../.." && pwd)"
VENV="$SERVER_DIR/xela-venv"
REQ="$REPO_DIR/tools/xela/requirements.txt"
UNIT_DIR="$HOME/.config/systemd/user"
log() { echo "[xela] $*"; }

if [ -n "${CI:-}" ]; then log "skipped in CI."; exit 0; fi
if [ -f "$SERVER_DIR/xela.off" ]; then log "off ($SERVER_DIR/xela.off exists)."; exit 0; fi
if ! grep -q '"botToken": *"[^"]' "$SERVER_DIR/config/kingdom_core-discord.json" 2>/dev/null; then
  log "no Discord botToken yet in config/kingdom_core-discord.json; Xela stays off."
  exit 0
fi

# cron runs without the user's session bus; systemctl --user needs it.
export XDG_RUNTIME_DIR="${XDG_RUNTIME_DIR:-/run/user/$(id -u)}"
export DBUS_SESSION_BUS_ADDRESS="${DBUS_SESSION_BUS_ADDRESS:-unix:path=$XDG_RUNTIME_DIR/bus}"

changed=0
if [ ! -x "$VENV/bin/python" ]; then
  python3 -m venv "$VENV" || { log "ERROR: python3 -m venv failed"; exit 1; }
fi
want="$(sha256sum "$REQ" | cut -c1-16)"
if [ "$(cat "$VENV/.req" 2>/dev/null)" != "$want" ]; then
  "$VENV/bin/pip" install -q --upgrade -r "$REQ" || { log "ERROR: pip install failed"; exit 1; }
  echo "$want" > "$VENV/.req"
  changed=1
fi

mkdir -p "$UNIT_DIR"
unit="$(sed -e "s#@SERVER_DIR@#$SERVER_DIR#g" -e "s#@REPO_DIR@#$REPO_DIR#g" "$HERE/xela-helper.service")"
if [ "$(cat "$UNIT_DIR/xela-helper.service" 2>/dev/null)" != "$unit" ]; then
  printf '%s\n' "$unit" > "$UNIT_DIR/xela-helper.service"
  systemctl --user daemon-reload
  changed=1
fi
systemctl --user enable -q xela-helper 2>/dev/null
if ! systemctl --user is-active -q xela-helper; then
  systemctl --user start xela-helper && log "started (journalctl --user -u xela-helper -f)."
elif [ "$changed" = 1 ]; then
  systemctl --user restart xela-helper && log "restarted with new settings."
else
  log "running. (It reloads its notes and code by itself after each update.)"
fi
