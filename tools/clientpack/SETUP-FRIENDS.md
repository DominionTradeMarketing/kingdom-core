# Join Kingdom Core (for friends)

Uses the **normal Minecraft Launcher**. About 5 minutes, once. After that the game updates
itself to match the server every time you start it from the desktop shortcut.

## Windows

1. Have the normal **Minecraft Launcher** installed (minecraft.net), and open it once and sign in.
   Then **close it**.
2. Download **`Install Kingdom Core.bat`** (from the Discord channel, or
   [here](https://github.com/DominionTradeMarketing/kingdom-core/raw/pack/Install%20Kingdom%20Core.bat))
   and double-click it.
   - If Windows says "Windows protected your PC", click **More info**, then **Run anyway**.
     It's a small script that sets everything up ([what it does](windows/install.ps1)).
3. Wait for **"All set!"** (a few minutes the first time). It installs NeoForge, all the mods,
   a **Kingdom Core** profile in the Minecraft Launcher, and a **Kingdom Core** shortcut on your desktop.
   It never touches your normal Minecraft worlds or other modpacks; Kingdom Core gets its own folder.
4. The Minecraft Launcher opens with **Kingdom Core** picked next to **Play**. Click **Play**.
5. In game: **Multiplayer**, then **Kingdom Core** is already in the list. Click **Join**.
   Say **Yes** to the texture pack.

**Every time after that:** start the game with the **Kingdom Core** shortcut on your desktop.
It checks for updates to match the server (a few seconds), then opens the launcher.

Not on the whitelist yet? Send your Minecraft name to the server owner.

## Mac or Linux

Use Prism Launcher: install it from https://prismlauncher.org/download, sign in under **Accounts**,
then **Add Instance**, **Import**, and paste
`https://github.com/DominionTradeMarketing/kingdom-core/raw/pack/KingdomCore-Prism.zip`.
It updates itself every time you press Play.

## Problems

- **"Mod mismatch" or can't join after an update**: close the game and start it again from the
  **Kingdom Core** desktop shortcut (not the launcher directly).
- **The Kingdom Core profile is missing in the launcher**: run `Install Kingdom Core.bat` again
  with the launcher closed.
- **Low FPS**: Options, Video Settings, Shader Packs, pick **OFF**.
