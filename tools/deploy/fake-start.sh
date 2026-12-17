#!/usr/bin/env bash
# CI stand-in for server/xelabrain/start.sh: answers the console commands deploy.sh sends, like the real server.
cd "$(dirname "$0")"
: > logs/latest.log
echo "[Server thread/INFO] Done (1.0s)!" >> logs/latest.log
while read -r line; do
  echo "[Server thread/INFO] cmd: $line" >> logs/latest.log
  case "$line" in
    list) echo "[Server thread/INFO] There are 0 of a max of 8 players online:" >> logs/latest.log ;;
    stop) exit 0 ;;
    "kingdom admin town placeat"*) echo "[Server thread/INFO] Town build finished at x" >> logs/latest.log ;;
  esac
done
