#!/usr/bin/env python3
"""Builds the auto-updating Kingdom Core client pack (packwiz). Runs in GitHub Actions.

Friends import KingdomCore-Prism.zip into Prism Launcher once. Every time they press Play,
Prism runs packwiz-installer, which compares their mods with the pack published on the
`pack` branch and downloads only what changed. The pack is published for the commit the
server runs (workflow "Publish client pack"), so friends always match the server.

Usage: python3 build_packwiz.py <pack.json> <kingdom_core jar> <commit sha> <out dir>

Twilight Forest and GeckoLib are not copied into the pack: the installer fetches them
from their official download sites. Only our own mod jar is stored on the branch.
"""
import hashlib
import json
import os
import sys
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import build_pack  # noqa: E402  (shared helpers: get, modrinth_file, servers_dat)

REPO = "xelaton/kingdom-core"
BRANCH = "pack"
PACK_URL = f"https://raw.githubusercontent.com/{REPO}/{BRANCH}/pack.toml"
BOOTSTRAP_URL = "https://github.com/packwiz/packwiz-installer-bootstrap/releases/latest/download/packwiz-installer-bootstrap.jar"

NICE_NAMES = {
    "regions-unexplored": "Regions Unexplored",
    "lithostitched": "Lithostitched",
    "sodium": "Sodium",
    "iris": "Iris Shaders",
    "xaeros-minimap": "Xaero's Minimap",
    "xaeros-world-map": "Xaero's World Map",
    "ambientsounds": "AmbientSounds",
    "creativecore": "CreativeCore",
    "complementary-reimagined": "Complementary Shaders - Reimagined",
    "twilightforest": "The Twilight Forest",
    "geckolib": "GeckoLib",
    "curios": "Curios API",
    "lambdynamiclights": "LambDynamicLights",
    "fantasy_armor": "Fantasy Armor",
    "fantasy_weapons": "Fantasy Weapons",
}
OPTION_TEXT = {
    "iris": "Shaders support. Untick on a slow PC.",
    "complementary-reimagined": "The shader look (needs Iris). Untick on a slow PC.",
}


def toml_str(s):
    return json.dumps(s)  # a JSON string is a valid TOML basic string


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def main():
    if len(sys.argv) != 5:
        sys.exit(__doc__)
    cfg_path, jar_path, sha, out = sys.argv[1:]
    cfg = json.load(open(cfg_path))
    address = cfg["server"].get("address") or open(
        os.path.join(os.path.dirname(cfg_path), cfg["server"]["address_file"])).read().strip()
    short = sha[:7]
    os.makedirs(out, exist_ok=True)
    index = []  # (path, hash, metafile, preserve)

    def write(path, data, metafile=False, preserve=False):
        full = os.path.join(out, path)
        os.makedirs(os.path.dirname(full) or out, exist_ok=True)
        with open(full, "wb") as f:
            f.write(data)
        index.append((path, sha256(data), metafile, preserve))

    def metafile(slug, filename, url, hash_format, hash_value, folder, optional=False):
        lines = [
            f"name = {toml_str(NICE_NAMES.get(slug, slug))}",
            f"filename = {toml_str(filename)}",
            'side = "client"',
            "",
            "[download]",
            f"url = {toml_str(url)}",
            f'hash-format = "{hash_format}"',
            f'hash = "{hash_value}"',
        ]
        if optional:
            lines += ["", "[option]", "optional = true", "default = true",
                      f"description = {toml_str(OPTION_TEXT.get(slug, 'Optional'))}"]
        write(f"{folder}/{slug}.pw.toml", ("\n".join(lines) + "\n").encode(), metafile=True)

    # Mods from Modrinth (exact pinned files).
    for m in cfg["modrinth"]:
        f, v = build_pack.modrinth_file(m["slug"], m["file"], cfg["minecraft"], ["neoforge"])
        metafile(m["slug"], f["filename"], f["url"], "sha512", f["hashes"]["sha512"],
                 m["path"], m.get("optional", False))
        print(f"  {m['path']}/{f['filename']}")

    # Mods from their own sites (Twilight Forest, GeckoLib): link, don't copy.
    for d in cfg["direct"]:
        data = build_pack.get(d["url"])
        folder, filename = d["path"].rsplit("/", 1)
        slug = filename.split("-")[0]
        metafile(slug, filename, d["url"], "sha256", sha256(data), folder)
        print(f"  {d['path']}  (linked)")

    # Our own mod, the server entry and the default shader choice.
    with open(jar_path, "rb") as f:
        write("mods/" + os.path.basename(jar_path), f.read())
    write("servers.dat", build_pack.servers_dat(cfg["server"]["name"], address))
    shader = next((m["file"] for m in cfg["modrinth"] if m["path"] == "shaderpacks"), None)
    if shader:
        write("config/iris.properties", f"enableShaders=true\nshaderPack={shader}\n".encode(), preserve=True)
    print(f"  mods/{os.path.basename(jar_path)}, servers.dat -> {address}")

    # Default settings (tidy map radar and so on). Only written once: a player's own changes stay.
    files_dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), "files")
    build_pack.check_shader_settings(files_dir, shader)
    for root, _, names in os.walk(files_dir):
        for name in sorted(names):
            full = os.path.join(root, name)
            rel = os.path.relpath(full, files_dir).replace(os.sep, "/")
            with open(full, "rb") as f:
                write(rel, f.read(), preserve=True)
            print(f"  {rel}  (default setting)")

    # index.toml and pack.toml
    idx = ['hash-format = "sha256"', ""]
    for path, h, meta, keep in sorted(index):
        idx += ["[[files]]", f"file = {toml_str(path)}", f'hash = "{h}"']
        if meta:
            idx.append("metafile = true")
        if keep:
            idx.append("preserve = true")
        idx.append("")
    idx_bytes = "\n".join(idx).encode()
    with open(os.path.join(out, "index.toml"), "wb") as f:
        f.write(idx_bytes)
    pack = "\n".join([
        f"name = {toml_str(cfg['name'])}",
        f'version = "{short}"',
        'pack-format = "packwiz:1.1.0"',
        "",
        "[index]",
        'file = "index.toml"',
        'hash-format = "sha256"',
        f'hash = "{sha256(idx_bytes)}"',
        "",
        "[versions]",
        f'minecraft = "{cfg["minecraft"]}"',
        f'neoforge = "{cfg["neoforge"]}"',
        "",
    ])
    with open(os.path.join(out, "pack.toml"), "w") as f:
        f.write(pack)

    # The one-time Prism Launcher instance: Minecraft + NeoForge, 6 GB RAM, and the
    # pre-launch updater that pulls the pack above on every start.
    mmc_pack = {
        "formatVersion": 1,
        "components": [
            {"uid": "net.minecraft", "version": cfg["minecraft"], "important": True},
            {"uid": "net.neoforged", "version": cfg["neoforge"]},
        ],
    }
    instance_cfg = "\n".join([
        "InstanceType=OneSix",
        f"name={cfg['name']}",
        "OverrideCommands=true",
        f'PreLaunchCommand="$INST_JAVA" -jar packwiz-installer-bootstrap.jar {PACK_URL}',
        "OverrideMemory=true",
        "MinMemAlloc=2048",
        "MaxMemAlloc=6144",
        "",
    ])
    with zipfile.ZipFile(os.path.join(out, "KingdomCore-Prism.zip"), "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("instance.cfg", instance_cfg)
        z.writestr("mmc-pack.json", json.dumps(mmc_pack, indent=2))
        z.writestr(".minecraft/packwiz-installer-bootstrap.jar", build_pack.get(BOOTSTRAP_URL))

    with open(os.path.join(out, "README.md"), "w") as f:
        f.write(f"# Kingdom Core client pack\n\nMatches the server at commit `{short}`.\n\n"
                "Install guide: [SETUP-FRIENDS.md](https://github.com/" + REPO +
                "/blob/main/tools/clientpack/SETUP-FRIENDS.md)\n\n"
                "Made by the **Publish client pack** workflow. Don't edit this branch by hand.\n")
    print(f"Pack for {short} written to {out}")


if __name__ == "__main__":
    main()
