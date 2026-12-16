#!/usr/bin/env bash
# Kingdom Core world backup for xelabrain.
#
# Makes a compressed copy of the world (and the server's player, whitelist and
# config files) in ~/kingdom-core-server-backups. Safe to run while people play:
# if the server is running in tmux session "kingdom", it pauses auto-saving,
# flushes the world to disk, copies it, then turns auto-saving back on.
#
#   bash backup.sh            # make a backup now
#   bash backup.sh --list     # show backups
#
# setup.sh installs a cron job that runs this every 6 hours.
# Keeps every backup from the last 2 days, then one a day for 14 days.
# Change these in ~/kingdom-core-server/backup.conf.
#
# To restore: see "Restore a backup" in SETUP.md.

set -uo pipefail

SERVER_DIR="${SERVER_DIR:-$HOME/kingdom-core-server}"
BACKUP_DIR="$HOME/kingdom-core-server-backups"
TMUX_SESSION="kingdom"
KEEP_ALL_DAYS=2        # keep every backup this new
KEEP_DAILY_DAYS=14     # then keep one per day up to this old
MIN_FREE_GB=20         # skip the backup if the disk has less free space than this
[ -f "$SERVER_DIR/backup.conf" ] && . "$SERVER_DIR/backup.conf"

log() { echo "[backup] $(date '+%F %T') $*"; }

if [ "${1:-}" = "--list" ]; then
  ls -lh "$BACKUP_DIR"/kingdom-*.tar.* 2>/dev/null || echo "No backups yet in $BACKUP_DIR"
  exit 0
fi

cd "$SERVER_DIR" || { log "ERROR: $SERVER_DIR not found."; exit 1; }
LEVEL="$(sed -n 's/^level-name=//p' server.properties 2>/dev/null)"
LEVEL="${LEVEL:-world}"
[ -d "$LEVEL" ] || { log "ERROR: world folder $SERVER_DIR/$LEVEL not found."; exit 1; }

mkdir -p "$BACKUP_DIR"
FREE_GB=$(df -P -BG "$BACKUP_DIR" | awk 'NR==2 {gsub("G","",$4); print $4}')
if [ "${FREE_GB:-0}" -lt "$MIN_FREE_GB" ]; then
  log "ERROR: only ${FREE_GB} GB free on disk. Skipping backup."
  exit 1
fi

# Only one backup at a time.
exec 9>"$BACKUP_DIR/.lock"
flock -n 9 || { log "Another backup is running. Skipping."; exit 0; }

# ---- Pause saving if the server is running ----------------------------------
RUNNING=0
if command -v tmux >/dev/null 2>&1 && tmux has-session -t "$TMUX_SESSION" 2>/dev/null \
   && pgrep -f "neoforge.*nogui" >/dev/null 2>&1; then
  RUNNING=1
fi

say() { tmux send-keys -t "$TMUX_SESSION" "$1" Enter; }

resume_saving() {
  if [ "$RUNNING" = "1" ]; then
    say "save-on"
    RUNNING=0
  fi
}
trap resume_saving EXIT INT TERM HUP

if [ "$RUNNING" = "1" ]; then
  LOGFILE="$SERVER_DIR/logs/latest.log"
  BEFORE=$(wc -l < "$LOGFILE" 2>/dev/null || echo 0)
  log "Server is running: pausing auto-save and flushing the world."
  say "save-off"
  say "save-all flush"
  # Wait up to 2 minutes for "Saved the game".
  for _ in $(seq 1 120); do
    if tail -n +"$((BEFORE + 1))" "$LOGFILE" 2>/dev/null | grep -q "Saved the game"; then
      break
    fi
    sleep 1
  done
  sleep 2
else
  log "Server is not running: copying the world as it is."
fi

# ---- Make the archive -------------------------------------------------------
STAMP="$(date '+%Y-%m-%d_%H-%M')"
if command -v zstd >/dev/null 2>&1; then
  OUT="$BACKUP_DIR/kingdom-$STAMP.tar.zst"
  COMPRESS=(--use-compress-program "zstd -T2 -3 -q")
else
  OUT="$BACKUP_DIR/kingdom-$STAMP.tar.gz"
  COMPRESS=(-z)
fi
EXTRAS=()
for f in server.properties whitelist.json ops.json banned-players.json banned-ips.json config; do
  [ -e "$f" ] && EXTRAS+=("$f")
done

log "Writing $OUT ..."
# nice + ionice so players don't feel it.
if nice -n 15 ionice -c3 tar "${COMPRESS[@]}" -cf "$OUT.part" "$LEVEL" "${EXTRAS[@]}" 2>"$BACKUP_DIR/.tar-errors"; then
  mv "$OUT.part" "$OUT"
  log "Done: $(du -h "$OUT" | cut -f1)"
else
  # tar exits 1 when a file changed while reading; the archive is still usable.
  if [ -s "$OUT.part" ] && ! grep -qv "file changed as we read it" "$BACKUP_DIR/.tar-errors"; then
    mv "$OUT.part" "$OUT"
    log "Done (some files changed while copying): $(du -h "$OUT" | cut -f1)"
  else
    rm -f "$OUT.part"
    log "ERROR: backup failed:"
    cat "$BACKUP_DIR/.tar-errors"
    exit 1
  fi
fi

resume_saving

# ---- Remove old backups -----------------------------------------------------
# Keep everything from the last KEEP_ALL_DAYS days, then the newest one of each
# day up to KEEP_DAILY_DAYS, and delete the rest. Never deletes the newest backup.
NOW=$(date +%s)
declare -A SEEN_DAY
NEWEST="$(ls -1t "$BACKUP_DIR"/kingdom-*.tar.* 2>/dev/null | head -1)"
while IFS= read -r f; do
  [ "$f" = "$NEWEST" ] && continue
  AGE_DAYS=$(( (NOW - $(stat -c %Y "$f")) / 86400 ))
  DAY="$(basename "$f" | cut -c9-18)"
  if [ "$AGE_DAYS" -lt "$KEEP_ALL_DAYS" ]; then
    SEEN_DAY[$DAY]=1
    continue
  fi
  if [ "$AGE_DAYS" -lt "$KEEP_DAILY_DAYS" ] && [ -z "${SEEN_DAY[$DAY]:-}" ]; then
    SEEN_DAY[$DAY]=1
    continue
  fi
  log "Removing old backup $(basename "$f")"
  rm -f "$f"
done < <(ls -1t "$BACKUP_DIR"/kingdom-*.tar.* 2>/dev/null)

log "Backups kept: $(ls -1 "$BACKUP_DIR"/kingdom-*.tar.* 2>/dev/null | wc -l), using $(du -sh "$BACKUP_DIR" | cut -f1)."
