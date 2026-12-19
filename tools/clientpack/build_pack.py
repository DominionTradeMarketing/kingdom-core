#!/usr/bin/env python3
"""Builds the Kingdom Core client pack for friends. Runs in GitHub Actions.

Makes two files in dist/:
  KingdomCore-<version>.mrpack     one-click import in Prism Launcher (or the Modrinth App, ATLauncher)
  KingdomCore-client-files.zip     the same mods/shaders/server entry, to unzip into a game
                                   folder of the normal Minecraft launcher

Usage: python3 tools/clientpack/build_pack.py <kingdom_core jar> <version>
Mod versions are pinned in pack.json (they must match the server).
"""
import hashlib
import io
import json
import os
import struct
import sys
import urllib.request
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
UA = {"User-Agent": "xelaton/kingdom-core clientpack (github.com/xelaton/kingdom-core)"}


def get(url):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.read()


def modrinth_file(slug, filename, game, loaders):
    """Finds the exact pinned file on Modrinth and returns (file dict, version dict)."""
    q = "game_versions=" + urllib.request.quote(json.dumps([game]))
    versions = json.loads(get(f"https://api.modrinth.com/v2/project/{slug}/version?{q}"))
    for v in versions:
        for f in v["files"]:
            if f["filename"] == filename:
                return f, v
    # Fall back to every version (some shader packs don't tag game versions).
    versions = json.loads(get(f"https://api.modrinth.com/v2/project/{slug}/version"))
    for v in versions:
        for f in v["files"]:
            if f["filename"] == filename:
                return f, v
    sys.exit(f"ERROR: {filename} not found on Modrinth project {slug}")


# ---- tiny NBT writer for servers.dat -----------------------------------------
def nbt_str(s):
    b = s.encode("utf-8")
    return struct.pack(">H", len(b)) + b


def servers_dat(name, ip):
    entry = (
        b"\x08" + nbt_str("name") + nbt_str(name)
        + b"\x08" + nbt_str("ip") + nbt_str(ip)
        + b"\x01" + nbt_str("acceptTextures") + b"\x01"  # accept the server's texture pack
        + b"\x00"
    )
    servers = b"\x09" + nbt_str("servers") + b"\x0a" + struct.pack(">i", 1) + entry
    return b"\x0a" + nbt_str("") + servers + b"\x00"


def check_shader_settings(files_dir, shader):
    """The pack's shader settings (files/shaderpacks/<shader pack>.txt, docs/lighting.md) are read by Iris only when
    the file is named after the shader pack in pack.json: a shader update must rename the file too."""
    folder = os.path.join(files_dir, "shaderpacks")
    have = sorted(os.listdir(folder)) if os.path.isdir(folder) else []
    want = [shader + ".txt"] if shader else []
    if have != want:
        sys.exit(f"tools/clientpack/files/shaderpacks has {have}, but the pack's shader needs exactly {want}")


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    jar_path, version = sys.argv[1], sys.argv[2]
    cfg = json.load(open(os.path.join(HERE, "pack.json")))
    game, neo = cfg["minecraft"], cfg["neoforge"]
    address = open(os.path.join(HERE, cfg["server"]["address_file"])).read().strip()

    index = {
        "formatVersion": 1,
        "game": "minecraft",
        "versionId": version,
        "name": cfg["name"],
        "summary": "Kingdom Core client: NeoForge " + neo + " with every mod the server needs.",
        "files": [],
        "dependencies": {"minecraft": game, "neoforge": neo},
    }
    loose = {}  # path -> bytes, for the plain zip

    for m in cfg["modrinth"]:
        f, v = modrinth_file(m["slug"], m["file"], game, ["neoforge"])
        path = f"{m['path']}/{f['filename']}"
        data = get(f["url"])
        if hashlib.sha1(data).hexdigest() != f["hashes"]["sha1"]:
            sys.exit(f"ERROR: checksum mismatch for {path}")
        print(f"  {path}  ({m['slug']} {v['version_number']})")
        index["files"].append({
            "path": path,
            "hashes": {"sha1": f["hashes"]["sha1"], "sha512": f["hashes"]["sha512"]},
            "env": {"client": "optional" if m.get("optional") else "required", "server": "unsupported"},
            "downloads": [f["url"]],
            "fileSize": f["size"],
        })
        loose[path] = data

    overrides = {}
    for d in cfg["direct"]:
        print(f"  {d['path']}  (direct)")
        overrides[d["path"]] = get(d["url"])
    kc_name = "mods/" + os.path.basename(jar_path)
    overrides[kc_name] = open(jar_path, "rb").read()
    print(f"  {kc_name}  (this build)")
    overrides["servers.dat"] = servers_dat(cfg["server"]["name"], address)
    shader = next((m["file"] for m in cfg["modrinth"] if m["path"] == "shaderpacks"), None)
    if shader:
        overrides["config/iris.properties"] = (
            "enableShaders=true\nshaderPack=" + shader + "\n").encode()
    files_dir = os.path.join(HERE, "files")
    check_shader_settings(files_dir, shader)
    for root, _, names in os.walk(files_dir):
        for name in names:
            full = os.path.join(root, name)
            overrides[os.path.relpath(full, files_dir).replace(os.sep, "/")] = open(full, "rb").read()
    print(f"  servers.dat -> {cfg['server']['name']} at {address}")

    os.makedirs("dist", exist_ok=True)
    mrpack = f"dist/KingdomCore-{version}.mrpack"
    with zipfile.ZipFile(mrpack, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("modrinth.index.json", json.dumps(index, indent=2))
        for path, data in overrides.items():
            z.writestr("overrides/" + path, data)

    readme = open(os.path.join(HERE, "README-client-files.txt")).read().replace("{NEOFORGE}", neo)
    with zipfile.ZipFile("dist/KingdomCore-client-files.zip", "w", zipfile.ZIP_DEFLATED) as z:
        for path, data in {**loose, **overrides}.items():
            z.writestr(path, data)
        z.writestr("READ ME.txt", readme)

    for p in (mrpack, "dist/KingdomCore-client-files.zip"):
        print(f"Built {p} ({os.path.getsize(p) // 1024} KB)")


if __name__ == "__main__":
    main()
