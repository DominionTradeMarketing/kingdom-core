#!/usr/bin/env bash
# Kingdom Core server start script for xelabrain.
#
# 1. Turns Xela off (unloads the LM Studio model) to free about 7.5 GB of RAM.
# 2. Runs the NeoForge server with a fixed heap (6 GB by default).
# 3. When the server stops, for any reason (normal stop, Ctrl+C, crash),
#    loads Xela's model again.
#
# Run it inside tmux so the server keeps going after you close SSH:
#   tmux new -s kingdom ~/kingdom-core-server/start.sh
# Settings can be changed in ~/kingdom-core-server/start.conf (see below).

set -uo pipefail

SERVER_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SERVER_DIR"

# ---- Settings (override any of these in start.conf) -------------------------
NEOFORGE_VERSION="21.1.268"
HEAP="6G"                         # -Xms and -Xmx. 6G is enough for ~6 players.
MIN_FREE_GB=7                     # warn if less RAM than this is free at start
XELA_MODEL="openai/gpt-oss-20b"   # used only if the loaded model can't be read
XELA_CONTEXT=16384                # Xela's context length (matches what it ran with)
XELA_RELOAD=1                     # set to 0 to leave Xela off after the server stops
XELA_HELPER_MODEL="qwen3.5-9b,qwen3.5-4b"  # the Discord helper's own models (tools/xela); never mistaken for Xela
JAVA=""                           # path to Java 21; found automatically if empty
# -----------------------------------------------------------------------------
[ -f "$SERVER_DIR/start.conf" ] && . "$SERVER_DIR/start.conf"

log() { echo "[kingdom] $(date '+%H:%M:%S') $*"; }

# ---- Find tools -------------------------------------------------------------
if [ -z "$JAVA" ]; then
  if [ -x /usr/lib/jvm/java-21-openjdk-amd64/bin/java ]; then
    JAVA=/usr/lib/jvm/java-21-openjdk-amd64/bin/java
  else
    JAVA=java
  fi
fi
if ! "$JAVA" -version 2>&1 | grep -q 'version "21'; then
  log "ERROR: Java 21 not found (tried: $JAVA). See SETUP.md step 1."
  exit 1
fi

LMS=""
if command -v lms >/dev/null 2>&1; then
  LMS="$(command -v lms)"
elif [ -x "$HOME/.lmstudio/bin/lms" ]; then
  LMS="$HOME/.lmstudio/bin/lms"
fi

ARGS_FILE="libraries/net/neoforged/neoforge/${NEOFORGE_VERSION}/unix_args.txt"
if [ ! -f "$ARGS_FILE" ]; then
  log "ERROR: NeoForge ${NEOFORGE_VERSION} server not installed in $SERVER_DIR. Run setup.sh first."
  exit 1
fi

# ---- Turn Xela off ----------------------------------------------------------
RELOAD_MODEL=""
if [ -n "$LMS" ]; then
  # Remember which model is loaded so the same one comes back afterwards.
  RELOAD_MODEL="$("$LMS" ps --json 2>/dev/null | python3 -c '
import json, sys
try:
    data = json.load(sys.stdin)
except Exception:
    sys.exit(0)
if isinstance(data, dict):
    data = data.get("models") or data.get("data") or []
helper = sys.argv[1] if len(sys.argv) > 1 else ""  # comma-separated
for m in data if isinstance(data, list) else []:
    key = m.get("modelKey") or m.get("path") or m.get("identifier")
    kind = str(m.get("type", "")).lower()
    # Not the embedding model, and not the small model the Discord helper loads for itself (tools/xela).
    if not key or "embed" in kind or "embed" in key.lower() or any(h and h in (key, m.get("identifier")) for h in helper.split(",")):
        continue
    print(key)
    break
' "$XELA_HELPER_MODEL" 2>/dev/null)"
  [ -z "$RELOAD_MODEL" ] && RELOAD_MODEL="$XELA_MODEL"
  log "Turning Xela off (lms unload --all)..."
  "$LMS" unload --all || log "WARNING: lms unload failed. Xela may still be using RAM."
else
  log "WARNING: lms (LM Studio CLI) not found. Xela was not turned off."
fi

# autodeploy.sh sets this flag just before it stops the server for an update, so Xela isn't loaded
# only to be unloaded again a few seconds later. A fresh start clears it.
rm -f "$SERVER_DIR/.restarting"
reload_xela() {
  trap - EXIT INT TERM HUP
  if [ -f "$SERVER_DIR/.restarting" ]; then
    rm -f "$SERVER_DIR/.restarting"
    log "Server stopped for an update; it starts again in a moment, so Xela stays off."
  elif [ -n "$LMS" ] && [ "$XELA_RELOAD" = "1" ]; then
    log "Server stopped. Turning Xela back on ($RELOAD_MODEL)..."
    "$LMS" load "$RELOAD_MODEL" --context-length "$XELA_CONTEXT" -y \
      || log "WARNING: could not reload Xela. Run: $LMS load $RELOAD_MODEL"
  fi
}
# Runs on normal exit, Ctrl+C, kill, SSH hang-up and crash alike.
trap reload_xela EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP

# ---- Memory check -----------------------------------------------------------
sleep 2
FREE_GB=$(awk '/MemAvailable/ {printf "%d", $2/1024/1024}' /proc/meminfo)
log "RAM available now: ${FREE_GB} GB. Server heap: ${HEAP}."
if [ "$FREE_GB" -lt "$MIN_FREE_GB" ]; then
  log "WARNING: less than ${MIN_FREE_GB} GB free. The server may lag or swap."
fi

# ---- Run the server ---------------------------------------------------------
# Aikar's G1 flags: steady garbage collection for Minecraft servers.
# (G1RSetUpdatingPauseIntervalPercent is left out: Java 21 no longer accepts it.)
JVM_FLAGS=(
  "-Xms${HEAP}" "-Xmx${HEAP}"
  -XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200
  -XX:+UnlockExperimentalVMOptions -XX:+DisableExplicitGC -XX:+AlwaysPreTouch
  -XX:G1NewSizePercent=30 -XX:G1MaxNewSizePercent=40 -XX:G1HeapRegionSize=8M
  -XX:G1ReservePercent=20 -XX:G1HeapWastePercent=5 -XX:G1MixedGCCountTarget=4
  -XX:InitiatingHeapOccupancyPercent=15 -XX:G1MixedGCLiveThresholdPercent=90
  -XX:SurvivorRatio=32
  -XX:+PerfDisableSharedMem -XX:MaxTenuringThreshold=1
)

log "Starting Kingdom Core (NeoForge ${NEOFORGE_VERSION}). Type 'stop' to shut down cleanly."
"$JAVA" "${JVM_FLAGS[@]}" "@${ARGS_FILE}" nogui "$@"
STATUS=$?
log "Server exited with code ${STATUS}."
exit "$STATUS"
