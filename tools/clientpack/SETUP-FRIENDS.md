# Join Kingdom Core (for friends)

About 10 minutes, once. You need a Minecraft Java account.

## 1. Get on the network (Tailscale)

1. Accept the Tailscale invite link you were sent (make a free account if asked).
2. Install Tailscale from https://tailscale.com/download and sign in with that same account.
   Leave it running.

## 2. Install the game with one file (Prism Launcher)

1. Install **Prism Launcher**: https://prismlauncher.org/download
2. Open it, go to **Accounts** (top right), **Add Microsoft**, sign in with your Minecraft account.
3. Drag the **`KingdomCore-….mrpack`** file you were sent onto the Prism window
   (or **Add Instance**, **Import**, pick the file). Click **OK**.
   Prism installs Minecraft 1.21.1, NeoForge, every mod and the shaders by itself.
   If it asks about optional files: keep **Iris** and **Complementary** for shaders,
   or untick them on a slow PC.
4. Give the game more memory: right-click the instance, **Edit**, **Settings**,
   tick **Memory**, set **Maximum memory** to **6144** MB (4096 on an 8 GB PC).
5. Double-click the instance to play.

## 3. Join

**Multiplayer**, then **Kingdom Core** is already in the list. Click **Join**.
Say **Yes** to the texture pack.

Not on the whitelist yet? Send your Minecraft name to the server owner.

## When the server updates

You'll get a new `.mrpack`. Drag it onto Prism again (it makes a new instance; you can delete the old one).

## Problems

- **"Can't connect"**: check Tailscale is running and signed in.
- **"Mod mismatch" / missing mods**: you're on an old pack. Import the newest one.
- **Low FPS**: Options, Video Settings, Shader Packs, pick **OFF**.
