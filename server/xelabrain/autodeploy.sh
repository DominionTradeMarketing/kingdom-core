#!/usr/bin/env bash
# Kingdom Core auto-deploy for xelabrain. setup.sh runs it from cron every 2 minutes.
#
# When a change lands on main and passes every check, GitHub publishes the client pack to the
# `pack` branch (publish-pack.yml), with the commit in server-commit.txt. This script sees the new
# commit, downloads the mod jar from the pack (checksum checked), updates the repo clone and
# setup.sh's mods/config, and restarts the server on it:
#   - nobody online: restarts right away
#   - players online: 1 minute chat countdown, then restarts (back in about 2 minutes)
# If the new version doesn't start, it goes back to the old one and won't retry that commit.
#
#   bash autodeploy.sh           # check once (what cron does)
#   bash autodeploy.sh --status  # what's deployed, what's published, paused or not
#   touch ~/kingdom-core-server/autodeploy.off   # pause (rm it to resume)
# Log: ~/kingdom-core-server/logs/autodeploy.log

set -uo pipefail
export PATH="/usr/local/bin:/usr/bin:/bin:$HOME/.local/bin:$PATH"

SERVER_DIR="${SERVER_DIR:-$HOME/kingdom-core-server}"
REPO_DIR="${REPO_DIR:-$HOME/kingdom-core}"
GITHUB_REPO="xelaton/kingdom-core"
SESSION="kingdom"
WARN_SECONDS=60
START_TIMEOUT=600
TOWN_X=-3960          # town centre, as in "kingdom admin town placeat X Z"
TOWN_Z=-1688
PLACE_TOWN=changed    # re-place the town after a deploy: changed (only when town files changed), always, never
TOWN_PATHS="src/main/resources/data/kingdom_core/structure/town src/main/java/com/dominiontrademarketing/kingdomcore/town"
UPDATE_NOTES=on       # post what changed to Discord #updates after a deploy: on, off
UPDATES_CHANNEL_ID="" # empty = #updates (the default in post-update-notes.py)
[ -f "$SERVER_DIR/autodeploy.conf" ] && . "$SERVER_DIR/autodeploy.conf"

STATE="$SERVER_DIR/autodeploy"
mkdir -p "$STATE" "$SERVER_DIR/logs"
log() { echo "[autodeploy] $(date '+%F %T') $*" | tee -a "$SERVER_DIR/logs/autodeploy.log"; }

# setup.sh replaces this file during a deploy, so run from a copy (bash reads scripts as it goes)
if [ -z "${AUTODEPLOY_COPY:-}" ]; then
  cp "${BASH_SOURCE[0]}" "$STATE/running.sh"
  AUTODEPLOY_COPY=1 SERVER_DIR="$SERVER_DIR" REPO_DIR="$REPO_DIR" exec bash "$STATE/running.sh" "$@"
fi

exec 9>"$STATE/lock"
flock -n 9 || exit 0   # a deploy is already running

pack_head() { git ls-remote "https://github.com/$GITHUB_REPO.git" refs/heads/pack 2>/dev/null | cut -f1; }
# files are read at the pack commit itself, so GitHub's raw cache can't serve an old copy
raw() { curl -fsSL --retry 3 "${PACK_BASE:-https://raw.githubusercontent.com/$GITHUB_REPO/$PACK_SHA}/$1"; }
running() { tmux has-session -t "$SESSION" 2>/dev/null; }
send() { tmux send-keys -t "$SESSION" "$1" Enter; }
say() { send "tellraw @a {\"text\":\"[Update] $1\",\"color\":\"gold\"}"; }
current_jar() { ls "$SERVER_DIR"/mods/kingdom_core-*.jar 2>/dev/null | grep -v -- '-sources' | head -1; }

PACK_SHA="${PACK_SHA:-$(pack_head)}"
[ -n "$PACK_SHA" ] || { log "Couldn't reach GitHub; trying again next time."; exit 0; }
WANT="$(raw server-commit.txt 2>/dev/null | tr -d '[:space:]')"
HAVE="$(cat "$STATE/deployed-commit.txt" 2>/dev/null || true)"
FAILED="$(cat "$STATE/failed-commit.txt" 2>/dev/null || true)"

if [ "${1:-}" = "--status" ]; then
  echo "Deployed:  ${HAVE:-unknown}"
  echo "Published: ${WANT:-none (pack has no server-commit.txt yet)}"
  [ -n "$FAILED" ] && echo "Failed, not retried: $FAILED"
  [ -f "$SERVER_DIR/autodeploy.off" ] && echo "PAUSED (rm $SERVER_DIR/autodeploy.off to resume)"
  running && echo "Server: running" || echo "Server: not running"
  exit 0
fi

[ -f "$SERVER_DIR/autodeploy.off" ] && exit 0
[ -n "$WANT" ] || exit 0                       # pack from before auto-deploy existed
[ "$WANT" = "$HAVE" ] && exit 0
[ "$WANT" = "$FAILED" ] && exit 0

# ---- Download the jar the pack lists and check its checksum ----------------------------------
NEW="$STATE/new" && rm -rf "$NEW" && mkdir -p "$NEW"
raw index.toml > "$NEW/index.toml" || { log "Couldn't download the pack index; trying again next time."; exit 0; }
read -r JAR_PATH JAR_HASH < <(python3 - "$NEW/index.toml" <<'PY'
import sys, tomllib
idx = tomllib.load(open(sys.argv[1], "rb"))
assert idx.get("hash-format", "sha256") == "sha256"
for f in idx["files"]:
    name = f["file"].rsplit("/", 1)[-1]
    if name.startswith("kingdom_core-") and name.endswith(".jar") and not f.get("metafile"):
        print(f["file"], f["hash"]); break
PY
)
[ -n "${JAR_PATH:-}" ] || { log "The pack for ${WANT:0:7} has no kingdom_core jar; skipping it."; echo "$WANT" > "$STATE/failed-commit.txt"; exit 1; }
JAR_NAME="$(basename "$JAR_PATH")"
raw "$JAR_PATH" > "$NEW/$JAR_NAME" || { log "Couldn't download $JAR_NAME; trying again next time."; exit 0; }
GOT="$(sha256sum "$NEW/$JAR_NAME" | cut -d' ' -f1)"
[ "$GOT" = "$JAR_HASH" ] || { log "Checksum mismatch for $JAR_NAME (got $GOT); trying again next time."; exit 0; }

# First run on a server that already has this exact jar: just remember it.
OLD_JAR="$(current_jar)"
if [ -z "$HAVE" ] && [ -n "$OLD_JAR" ] && [ "$(sha256sum "$OLD_JAR" | cut -d' ' -f1)" = "$JAR_HASH" ]; then
  echo "$WANT" > "$STATE/deployed-commit.txt"
  log "Server already runs ${WANT:0:7}; auto-deploy is now watching for updates."
  exit 0
fi

log "Update found: ${HAVE:0:7} -> ${WANT:0:7}"

# ---- Repo clone at the new commit (setup.sh, start.sh, configs come from it) ------------------
if ! git -C "$REPO_DIR" fetch -q origin main \
   || ! git -C "$REPO_DIR" cat-file -e "$WANT^{commit}" 2>/dev/null; then
  log "Couldn't fetch ${WANT:0:7} into $REPO_DIR; trying again next time."; exit 0
fi
if [ -n "$(git -C "$REPO_DIR" status --porcelain --untracked-files=no)" ]; then
  log "ERROR: $REPO_DIR has local edits, so it can't move to ${WANT:0:7}. Commit or discard them (git -C $REPO_DIR stash)."
  exit 1
fi

# ---- Warn players, then stop -----------------------------------------------------------------
WAS_RUNNING=0
if running; then
  WAS_RUNNING=1
  LOG="$SERVER_DIR/logs/latest.log"; BEFORE=$(wc -l < "$LOG" 2>/dev/null || echo 0)
  send "list"; sleep 2
  ONLINE=$(tail -n +"$((BEFORE + 1))" "$LOG" 2>/dev/null | grep -oE 'There are [0-9]+ of' | tail -1 | grep -oE '[0-9]+' || echo 0)
  if [ "${ONLINE:-0}" -gt 0 ]; then
    log "$ONLINE player(s) online: ${WARN_SECONDS}s countdown."
    say "The server restarts in ${WARN_SECONDS} seconds for an update. Back in about 2 minutes!"
    say "To get the update: close Minecraft, then start it again from the Kingdom Core desktop shortcut."
    left=$WARN_SECONDS
    for at in 30 10 5; do
      [ "$left" -gt "$at" ] || continue
      sleep $((left - at)); left=$at
      say "Restarting in ${at} seconds... Afterwards, restart Minecraft from the Kingdom Core shortcut."
    done
    sleep "$left"
  fi
  touch "$SERVER_DIR/.restarting"            # start.sh: don't reload Xela, the server comes right back
  send "stop"
  for _ in $(seq 1 120); do running || break; sleep 1; done
  if running; then log "ERROR: the server didn't stop in 2 minutes; leaving it alone."; rm -f "$SERVER_DIR/.restarting"; exit 1; fi
fi

# ---- Install ---------------------------------------------------------------------------------
deploy_files() { # commit jar
  git -C "$REPO_DIR" checkout -q -B main "$1" && git -C "$REPO_DIR" branch -q -u origin/main main 2>/dev/null
  ${SETUP_CMD:-bash "$REPO_DIR/server/xelabrain/setup.sh"} "$SERVER_DIR" >> "$SERVER_DIR/logs/autodeploy.log" 2>&1 \
    || log "WARNING: setup.sh reported a problem (see above)."
  rm -f "$SERVER_DIR"/mods/kingdom_core-*.jar
  cp "$2" "$SERVER_DIR/mods/"
}
start_and_wait() {
  local since; since=$(date +%s)
  # 9>&-: the server must not inherit the lock, or every later check would think a deploy is running
  tmux new-session -d -s "$SESSION" "$SERVER_DIR/start.sh" 9>&-
  for _ in $(seq 1 $((START_TIMEOUT / 5))); do
    sleep 5
    running || return 1
    if [ "$(stat -c %Y "$SERVER_DIR/logs/latest.log" 2>/dev/null || echo 0)" -ge "$since" ] \
       && grep -q 'Done (' "$SERVER_DIR/logs/latest.log"; then return 0; fi
  done
  return 1
}

rm -rf "$STATE/prev" && mkdir -p "$STATE/prev"
[ -n "$OLD_JAR" ] && cp "$OLD_JAR" "$STATE/prev/"
OLD_COMMIT="$(git -C "$REPO_DIR" rev-parse HEAD)"

deploy_files "$WANT" "$NEW/$JAR_NAME"
if [ "$WAS_RUNNING" = 0 ]; then
  rm -f "$SERVER_DIR/.restarting"
  echo "$WANT" > "$STATE/deployed-commit.txt"
  log "Installed ${WANT:0:7}. The server was off, so it was left off."
  exit 0
fi

if start_and_wait; then
  echo "$WANT" > "$STATE/deployed-commit.txt"
  log "Deployed ${WANT:0:7}; the server is up."
  # tell Discord #updates what changed (never holds up or fails the deploy)
  if [ "$UPDATE_NOTES" = on ]; then
    # shellcheck disable=SC2086
    SERVER_DIR="$SERVER_DIR" REPO_DIR="$REPO_DIR" UPDATES_CHANNEL_ID="$UPDATES_CHANNEL_ID" \
      timeout 120 ${NOTES_CMD:-python3 "$REPO_DIR/server/xelabrain/post-update-notes.py"} "$OLD_COMMIT" "$WANT" \
      >> "$SERVER_DIR/logs/autodeploy.log" 2>&1 9>&- || log "WARNING: couldn't post the update notes to Discord (see above)."
  fi
  # town fixes only show up once the town is placed again; NPCs that are missing get added back
  # shellcheck disable=SC2086
  if [ "$PLACE_TOWN" = always ] || { [ "$PLACE_TOWN" = changed ] \
       && ! git -C "$REPO_DIR" diff --quiet "$OLD_COMMIT" "$WANT" -- $TOWN_PATHS 2>/dev/null; }; then
    log "Town files changed: re-placing the town at $TOWN_X $TOWN_Z."
    send "kingdom admin town placeat $TOWN_X $TOWN_Z"
    for _ in $(seq 1 600); do grep -q 'Town build finished' "$SERVER_DIR/logs/latest.log" && break; sleep 1; done
    grep -q 'Town build finished' "$SERVER_DIR/logs/latest.log" && log "Town re-placed." \
      || log "WARNING: the town build didn't report finished within 10 minutes."
  fi
  send "kingdom admin town npcs"
  exit 0
fi

# ---- The new version didn't start: go back ---------------------------------------------------
log "ERROR: ${WANT:0:7} didn't start. Going back to ${OLD_COMMIT:0:7}. Server log kept as logs/failed-${WANT:0:7}.log"
cp "$SERVER_DIR/logs/latest.log" "$SERVER_DIR/logs/failed-${WANT:0:7}.log" 2>/dev/null
if running; then touch "$SERVER_DIR/.restarting"; send "stop"; for _ in $(seq 1 120); do running || break; sleep 1; done; fi
running && tmux kill-session -t "$SESSION"
echo "$WANT" > "$STATE/failed-commit.txt"
PREV_JAR="$(ls "$STATE"/prev/*.jar 2>/dev/null | head -1)"
if [ -n "$PREV_JAR" ]; then deploy_files "$OLD_COMMIT" "$PREV_JAR"; fi
if start_and_wait; then log "Back on ${OLD_COMMIT:0:7}; the server is up."; else log "ERROR: the old version didn't start either. Needs a look."; fi
exit 1
