#!/usr/bin/env bash
# One-time install of the Kingdom Core server on xelabrain.
# Safe to run again: it skips what is already done and updates the mod jars.
#
#   bash setup.sh            # installs into ~/kingdom-core-server
#   bash setup.sh /some/dir  # installs somewhere else
#
# Needs Java 21 first (see SETUP.md step 1). Does not use sudo.

set -euo pipefail

NEOFORGE_VERSION="21.1.268"
TF_VERSION="4.8.3344"
RU_VERSION="0.6-neoforge-21.1"
LITHO_VERSION="1.8.1-neoforge-21.1"
TECTONIC_VERSION="bI5cwLwn"   # Tectonic 3.0.12 (Modrinth version id)
REPO="DominionTradeMarketing/kingdom-core"
SERVER_DIR="${1:-$HOME/kingdom-core-server}"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

log() { echo "[setup] $*"; }

JAVA=java
[ -x /usr/lib/jvm/java-21-openjdk-amd64/bin/java ] && JAVA=/usr/lib/jvm/java-21-openjdk-amd64/bin/java
if ! "$JAVA" -version 2>&1 | grep -q 'version "21'; then
  echo "Java 21 is not installed. Run: sudo apt install -y openjdk-21-jre-headless" >&2
  exit 1
fi

mkdir -p "$SERVER_DIR/mods"
cd "$SERVER_DIR"

# 1. NeoForge server
if [ ! -f "libraries/net/neoforged/neoforge/${NEOFORGE_VERSION}/unix_args.txt" ]; then
  log "Installing NeoForge ${NEOFORGE_VERSION} server..."
  curl -fL -o neoforge-installer.jar \
    "https://maven.neoforged.net/releases/net/neoforged/neoforge/${NEOFORGE_VERSION}/neoforge-${NEOFORGE_VERSION}-installer.jar"
  "$JAVA" -jar neoforge-installer.jar --installServer
  rm -f neoforge-installer.jar neoforge-installer.jar.log
else
  log "NeoForge ${NEOFORGE_VERSION} already installed."
fi

# 2. Twilight Forest (same jar and version the CI boot check uses)
TF_JAR="mods/twilightforest-${TF_VERSION}-universal.jar"
if [ ! -f "$TF_JAR" ]; then
  log "Downloading Twilight Forest ${TF_VERSION}..."
  rm -f mods/twilightforest-*.jar
  curl -fL -o "$TF_JAR" \
    "https://maven.tamaized.com/releases/team-twilight/twilightforest/${TF_VERSION}/twilightforest-${TF_VERSION}-universal.jar"
else
  log "Twilight Forest ${TF_VERSION} already present."
fi

# 2b. Regions Unexplored + Lithostitched (same versions as gradle.properties / CI)
MODRINTH="https://api.modrinth.com/maven/maven/modrinth"
get_modrinth() { # slug version
  local jar="mods/$1-$2.jar"
  if [ ! -f "$jar" ]; then
    log "Downloading $1 $2..."
    rm -f "mods/$1-"*.jar
    curl -fL -o "$jar" "$MODRINTH/$1/$2/$1-$2.jar"
  else
    log "$1 $2 already present."
  fi
}
get_modrinth regions-unexplored "$RU_VERSION"
get_modrinth lithostitched "$LITHO_VERSION"
get_modrinth tectonic "$TECTONIC_VERSION"

# 3. Kingdom Core jar: latest green build of main, via the GitHub CLI if it is signed in
if command -v gh >/dev/null 2>&1 && gh auth status >/dev/null 2>&1; then
  RUN_ID="$(gh run list -R "$REPO" -b main -w Build -s success -L 1 --json databaseId -q '.[0].databaseId')"
  if [ -n "$RUN_ID" ]; then
    log "Downloading kingdom_core jar from build run ${RUN_ID}..."
    TMP="$(mktemp -d)"
    gh run download "$RUN_ID" -R "$REPO" -n kingdom_core-jar -D "$TMP"
    rm -f mods/kingdom_core-*.jar
    find "$TMP" -name 'kingdom_core-*.jar' ! -name '*-sources.jar' -exec cp {} mods/ \;
    rm -rf "$TMP"
  fi
fi
if ! ls mods/kingdom_core-*.jar >/dev/null 2>&1; then
  log "NOTE: no kingdom_core jar in $SERVER_DIR/mods yet. Copy it in (see SETUP.md step 3)."
fi

# 4. Start script, EULA, starter settings
cp "$HERE/start.sh" "$SERVER_DIR/start.sh"
chmod +x "$SERVER_DIR/start.sh"
[ -f eula.txt ] || { log "Accepting the Minecraft EULA (https://aka.ms/MinecraftEULA)."; echo "eula=true" > eula.txt; }
if [ ! -f server.properties ]; then
  cat > server.properties <<'PROPS'
motd=Kingdom Core
max-players=8
view-distance=8
simulation-distance=6
difficulty=normal
white-list=true
enforce-whitelist=true
PROPS
fi

log "Done. Mods installed:"
ls -1 mods/
log "Start the server with:  tmux new -s kingdom $SERVER_DIR/start.sh"
