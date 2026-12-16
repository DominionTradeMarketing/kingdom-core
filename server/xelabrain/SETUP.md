# Hosting Kingdom Core on xelabrain

One-time setup for the home server (Ubuntu 26.04, Ryzen 5 7640HS, 22 GB RAM, on Wi-Fi).
Every command runs on xelabrain over SSH: `ssh funny@192.168.4.129`.

**How it works:** `start.sh` turns Xela off (unloads the LM Studio model, about 7.5 GB),
runs the server with a 6 GB heap, and turns Xela back on when the server stops,
even after a crash or Ctrl+C. GitHub runners, Tailscale and the rest stay on.

## 1. Install Java 21 and tmux

```bash
sudo apt update
sudo apt install -y openjdk-21-jre-headless tmux
/usr/lib/jvm/java-21-openjdk-amd64/bin/java -version   # should say 21
```

If Ubuntu 26.04 has no `openjdk-21` package, install Temurin 21 from https://adoptium.net
and put `JAVA=/path/to/java` in `~/kingdom-core-server/start.conf`.

## 2. Install the server

```bash
git clone https://github.com/DominionTradeMarketing/kingdom-core.git ~/kingdom-core
bash ~/kingdom-core/server/xelabrain/setup.sh
```

This creates `~/kingdom-core-server` with the NeoForge 21.1.268 server, Twilight Forest
4.8.3344, Regions Unexplored 0.6 with its library Lithostitched 1.8.1, Tectonic 3.0.12 (server only), `start.sh`, an accepted EULA and starter `server.properties`
(whitelist on, view distance 8 to save CPU).

## 3. Add the Kingdom Core jar

If the GitHub CLI on xelabrain is signed in (`gh auth status`), step 2 already did this.
Otherwise, on your Windows PC:

1. Open the latest green **Build** run on `main` under the repo's **Actions** tab.
2. Download the `kingdom_core-jar` artifact and unzip it.
3. Copy the jar across (PowerShell, in the unzipped folder):

```powershell
scp kingdom_core-*.jar funny@192.168.4.129:~/kingdom-core-server/mods/
```

`~/kingdom-core-server/mods/` should then hold exactly five jars: `kingdom_core-…`, `twilightforest-…`,
`regions-unexplored-…`, `lithostitched-…` and `tectonic-…`.

## 4. Start, stop, check

```bash
tmux new -s kingdom ~/kingdom-core-server/start.sh   # start (detach: Ctrl+B then D)
tmux attach -t kingdom                               # back to the console
tmux send-keys -t kingdom stop Enter                 # clean stop from outside
lms ps                                               # check Xela came back after a stop
```

Always stop with `stop` so the world saves. First start takes a few minutes while the world generates.

In the console, add friends and yourself as admin:

```
whitelist add <name>
op <your name>
```

## 5. Let friends connect

- **On your home Wi-Fi:** connect to `192.168.4.129`.
- **From outside (recommended): Tailscale.** It already runs on xelabrain. Share the machine
  from the Tailscale admin console (Machines, xelabrain, Share) with each friend. They install
  Tailscale, accept the invite, and connect to xelabrain's `100.x.y.z` address
  (`tailscale ip -4` on xelabrain shows it). No router port forwarding needed.
- **Firewall:** if `sudo ufw status` says active, allow the game port on Tailscale and LAN only:

```bash
sudo ufw allow in on tailscale0 to any port 25565 proto tcp
sudo ufw allow from 192.168.4.0/24 to any port 25565 proto tcp
```

Every player needs the NeoForge 21.1.268 client with kingdom_core, twilightforest,
regions-unexplored and lithostitched (Regions Unexplored adds new blocks). Tectonic is server only.

## 6. Keep the laptop awake

Check it never sleeps, even with the lid closed:

```bash
sudo mkdir -p /etc/systemd/logind.conf.d
printf '[Login]\nHandleLidSwitch=ignore\nHandleLidSwitchExternalPower=ignore\nIdleAction=ignore\n' \
  | sudo tee /etc/systemd/logind.conf.d/kingdom-awake.conf
sudo systemctl mask sleep.target suspend.target hibernate.target hybrid-sleep.target
sudo systemctl restart systemd-logind
```

Keep it plugged in. Wi-Fi works; a cable is better if lag shows up.

## 7. Better looks (optional, per player)

- **Texture pack:** setup.sh sets `resource-pack=` in server.properties to Excalibur, so the game offers it when you join. Click **Yes**.
- **Shaders (client only, NeoForge 1.21.1):** put these in the client `mods` folder, from Modrinth:
  - [Sodium](https://modrinth.com/mod/sodium) (NeoForge build for 1.21.1)
  - [Iris](https://modrinth.com/mod/iris) (NeoForge build for 1.21.1)
  - Then put [Complementary Shaders - Reimagined](https://modrinth.com/shader/complementary-reimagined) (the .zip) in `shaderpacks`, and pick it under Options > Video Settings > Shader Packs.
- Players on weak PCs can skip shaders; the texture pack alone is light.

## Settings

Create `~/kingdom-core-server/start.conf` to change defaults, for example:

```bash
HEAP=8G          # more RAM for the server (Xela is off while it runs)
XELA_RELOAD=0    # leave Xela off after the server stops
```

## Updating the mod

Run `git -C ~/kingdom-core pull && bash ~/kingdom-core/server/xelabrain/setup.sh` (or repeat step 3), then restart the server.
Players must update to the same jar.
