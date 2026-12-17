#!/usr/bin/env bash
# One-command deploy of Kingdom Core on xelabrain (about 2 minutes, no build needed).
#
# The `pack` branch always holds the newest build that passed every CI check (Build + agent play test),
# published by the "Publish client pack" workflow. Friends' launchers update from it, and so does the server:
#
#   bash deploy.sh                 # deploy what the pack branch holds now (warns players first)
#   bash deploy.sh --check         # only say whether an update is waiting
#   bash deploy.sh --auto          # for cron: deploy only when the pack is newer than the server
#   bash deploy.sh --install-cron  # check every 2 minutes and deploy by itself (see AUTO_DEPLOY below)
#   bash deploy.sh --remove-cron   # stop deploying by itself
#
# Steps: fetch the jar from the pack branch and check its SHA-256 against the pack index, warn players in
# chat (skipped when nobody is online), stop the server, swap the jar (old one kept as *.prev), start it in
# tmux "kingdom", re-place the town, add missing NPCs, and report any ERROR lines.
# Settings can be changed in ~/kingdom-core-server/deploy.conf.

set -euo pipefail

SERVER_DIR="${SERVER_DIR:-$HOME/kingdom-core-server}"
# ---- Settings (override in deploy.conf) --------------------------------------
PACK_RAW="https://raw.githubusercontent.com/DominionTradeMarketing/kingdom-core/pack"
TMUX_SESSION="kingdom"
WARN_SECONDS=60        # chat warning before a restart when players are online
TOWN_X=-3960           # town centre for "kingdom admin town placeat"
TOWN_Z=-1688
PLACE_TOWN=1           # re-place the town after a deploy (picks up town fixes)
AUTO_DEPLOY=1          # with --auto: 1 = deploy (warns players first), empty = only when nobody is online
# -----------------------------------------------------------------------------
[ -f "$SERVER_DIR/deploy.conf" ] && . "$SERVER_DIR/deploy.conf"

MODE="${1:-}"
STATE="$SERVER_DIR/deployed-pack-version"
LOG="$SERVER_DIR/logs/latest.log"
log() { echo "[deploy] $(date '+%H:%M:%S') $*"; }
say() { tmux send-keys -t "$TMUX_SESSION" "$1" Enter; }

case "$MODE" in
  --install-cron)
    SELF="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/deploy.sh"
    cp "$SELF" "$SERVER_DIR/deploy.sh"
    LINE="*/2 * * * * flock -n /tmp/kingdom-deploy.lock bash $SERVER_DIR/deploy.sh --auto >> $SERVER_DIR/logs/deploy.log 2>&1"
    ( crontab -l 2>/dev/null | grep -v 'deploy.sh --auto'; echo "$LINE" ) | crontab -
    log "Auto-deploy on: every 2 minutes ($SERVER_DIR/logs/deploy.log)."
    exit 0 ;;
  --remove-cron)
    ( crontab -l 2>/dev/null | grep -v 'deploy.sh --auto' ) | crontab -
    log "Auto-deploy off."
    exit 0 ;;
esac

# ---- What's published? ------------------------------------------------------
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
curl -fsS "$PACK_RAW/pack.toml" -o "$TMP/pack.toml"
curl -fsS "$PACK_RAW/index.toml" -o "$TMP/index.toml"
VERSION="$(sed -n 's/^version = "\(.*\)"/\1/p' "$TMP/pack.toml")"
read -r JAR_PATH JAR_SHA < <(python3 - "$TMP/index.toml" <<'PY'
import re, sys
text = open(sys.argv[1]).read()
for block in text.split("[[files]]"):
    f = re.search(r'file\s*=\s*"([^"]+)"', block)
    h = re.search(r'hash\s*=\s*"([0-9a-f]+)"', block)
    if f and h and re.match(r"mods/kingdom_core-[^/]*\.jar$", f.group(1)):
        print(f.group(1), h.group(1))
        break
PY
)
[ -n "${VERSION:-}" ] && [ -n "${JAR_PATH:-}" ] || { log "ERROR: couldn't read the pack branch."; exit 1; }
CURRENT="$(cat "$STATE" 2>/dev/null || true)"

if [ "$MODE" = "--check" ]; then
  if [ "$VERSION" = "$CURRENT" ]; then log "Up to date ($VERSION)."; else log "Update waiting: $CURRENT -> $VERSION."; fi
  exit 0
fi
if [ "$MODE" = "--auto" ] && [ "$VERSION" = "$CURRENT" ]; then exit 0; fi

# ---- Fetch and check the jar ------------------------------------------------
log "Fetching $JAR_PATH for $VERSION..."
curl -fsS "$PACK_RAW/$JAR_PATH" -o "$TMP/new.jar"
GOT="$(sha256sum "$TMP/new.jar" | cut -d' ' -f1)"
[ "$GOT" = "$JAR_SHA" ] || { log "ERROR: jar checksum mismatch ($GOT, expected $JAR_SHA)."; exit 1; }
INSTALLED="$(ls "$SERVER_DIR"/mods/kingdom_core-*.jar 2>/dev/null | head -1 || true)"
if [ -n "$INSTALLED" ] && [ "$(sha256sum "$INSTALLED" | cut -d' ' -f1)" = "$GOT" ]; then
  log "Server already runs this jar ($VERSION)."
  echo "$VERSION" > "$STATE"
  exit 0
fi

# ---- Players online? ----------------------------------------------------------
ONLINE=0
if tmux has-session -t "$TMUX_SESSION" 2>/dev/null && [ -f "$LOG" ]; then
  say "list"
  sleep 2
  ONLINE="$(grep -o 'There are [0-9]* of a max' "$LOG" | tail -1 | grep -o '[0-9]*' | head -1 || echo 0)"
fi
if [ "$MODE" = "--auto" ] && [ "${ONLINE:-0}" -gt 0 ] && [ "$AUTO_DEPLOY" != "1" ]; then
  log "Update $VERSION waiting: $ONLINE player(s) online, AUTO_DEPLOY only deploys when the server is empty."
  exit 0
fi

# ---- Warn, stop, swap, start ---------------------------------------------------
if tmux has-session -t "$TMUX_SESSION" 2>/dev/null; then
  if [ "${ONLINE:-0}" -gt 0 ]; then
    log "$ONLINE player(s) online: warning them ${WARN_SECONDS}s ahead."
    say "say Server update ($VERSION) in ${WARN_SECONDS} seconds. Back in about 2 minutes. Restart your game after to get it."
    if [ "$WARN_SECONDS" -gt 10 ]; then sleep $((WARN_SECONDS - 10)); say "say Restarting in 10 seconds..."; sleep 10; else sleep "$WARN_SECONDS"; fi
  fi
  log "Stopping the server..."
  say "stop"
  for _ in $(seq 1 120); do tmux has-session -t "$TMUX_SESSION" 2>/dev/null || break; sleep 1; done
  if tmux has-session -t "$TMUX_SESSION" 2>/dev/null; then log "ERROR: server didn't stop in 2 minutes. Nothing changed."; exit 1; fi
fi
for old in "$SERVER_DIR"/mods/kingdom_core-*.jar; do [ -f "$old" ] && mv "$old" "$old.prev"; done
cp "$TMP/new.jar" "$SERVER_DIR/mods/$(basename "$JAR_PATH")"
log "Starting the server..."
START_MARK="$(date +%s)"
tmux new-session -d -s "$TMUX_SESSION" "$SERVER_DIR/start.sh"
for _ in $(seq 1 300); do
  if [ -f "$LOG" ] && [ "$(stat -c %Y "$LOG")" -ge "$START_MARK" ] && grep -q 'Done (' "$LOG"; then break; fi
  sleep 1
done
grep -q 'Done (' "$LOG" || { log "ERROR: server didn't finish starting in 5 minutes. See $LOG."; exit 1; }
log "Server is up."

# ---- Town and NPCs -------------------------------------------------------------
if [ "$PLACE_TOWN" = "1" ]; then
  say "kingdom admin town placeat $TOWN_X $TOWN_Z"
  for _ in $(seq 1 600); do grep -q 'Town build finished' "$LOG" && break; sleep 1; done
  grep -q 'Town build finished' "$LOG" && log "Town re-placed." || log "WARNING: town build didn't report finished in 10 minutes."
fi
say "kingdom admin town npcs"
sleep 3
echo "$VERSION" > "$STATE"
ERRORS="$(grep -c '/ERROR\]' "$LOG" || true)"
log "Deployed $VERSION. ERROR lines in the log: ${ERRORS:-0}."
[ "${ERRORS:-0}" = "0" ] || grep '/ERROR\]' "$LOG" | tail -5
