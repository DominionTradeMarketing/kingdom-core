#!/usr/bin/env python3
"""Build Xela's knowledge pack from the repo, so her Discord answers come from real game data.

Everything here is read from files the game itself uses, so the pack can't drift from the game:
  - data/kingdom_core/kingdom_*/*.json   bestiary, quests, dungeons, classes, gear, mounts, shops, settings ...
  - Java KeyMapping definitions + en_us.json   default keys (the Controls page)
  - NpcManager.Role                       who stands in town and what they do
  - docs/player-guide.md                  hand-written basics (joining, the server, where to start)
  - config/kingdom_core-player-commands.txt   optional: the commands a normal player can use, written by the
                                          mod on every server start (pass it with --commands)

Usage: build_kb.py [--repo PATH] [--commands FILE] [--out kb.json]
The output is a JSON list of chunks: {"id", "title", "kind", "text"}.
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import items  # noqa: E402

DATA = "src/main/resources/data/kingdom_core"
LANG = "src/main/resources/assets/kingdom_core/lang/en_us.json"
JAVA = "src/main/java/com/dominiontrademarketing/kingdomcore"
GUIDE = "docs/player-guide.md"

# Folders: (label for titles, keys to leave out because they are art, layout or engine detail).
FOLDERS = {
    "kingdom_bestiary": ("Bestiary", {"icon", "order", "entity"}),
    "kingdom_quests": ("Quest", set()),
    "kingdom_dungeons": ("Boss dungeon", {"theme", "gate_biome", "advancement", "arena_radius", "boss"}),
    "kingdom_classes": ("Class", {"icon", "order", "id"}),
    "kingdom_gear": ("Gear set", {"sound", "enchantability"}),
    "kingdom_mounts": ("Mount", {"icon", "order", "model", "coats_texture"}),
    "kingdom_shops": ("Shop", set()),
    "kingdom_companions": ("Companion", {"skin"}),
    "kingdom_chronicles": ("Kingdom chronicle", set()),
    "kingdom_recipes": ("Recipes", set()),
    "kingdom_themes": ("Kingdom theme", {"icon", "roof", "roles"}),
    "kingdom_modules": ("Kingdom building", {"snap", "order", "levels", "size"}),
    "kingdom_settings": ("Rules", set()),
}
# Never useful in an answer, wherever they appear.
DROP_ALWAYS = {"icon", "texture", "skin", "model", "palette", "layers", "_expeditions_map"}
MAX_CHUNK = 2400
SNAKE = re.compile(r"^[a-z][a-z0-9]*(_[a-z0-9]+)*$")
COMPASS = ["north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"]  # characters; longer pages are split


def humanize_key(k: str) -> str:
    k = k.lstrip("_")
    return {"about": "about", "comment": "notes", "note": "notes"}.get(k, k.replace("_", " "))


class Names:
    """Turns ids like 'twilightforest:torchberries' or 'kingdom_core:bog_crone' into names players see."""

    ID = re.compile(r"^([a-z0-9_.-]+):([a-z0-9_/.-]+)$")

    def __init__(self, lang: dict[str, str]):
        self.lang = lang

    def __call__(self, s: str) -> str:
        m = self.ID.match(s)
        if not m:
            return s
        ns, path = m.groups()
        if path.startswith("textures/"):
            return ""
        for kind in ("item", "block", "entity", "effect"):
            v = self.lang.get(f"{kind}.{ns}.{path}")
            if v:
                return v
        return path.split("/")[-1].replace("_", " ").title()


def render(value, names: Names, indent: int = 0, drop: set[str] = frozenset(), keep_comment: bool = False) -> list[str]:
    """Readable, YAML-like lines. Lists of plain values join on one line."""
    pad = "  " * indent
    out: list[str] = []
    if isinstance(value, dict):
        for k, v in value.items():
            if k in drop or k in DROP_ALWAYS:
                continue
            if k == "_comment" and not keep_comment:
                continue
            key = names(k) if Names.ID.match(k) else humanize_key(k)
            if isinstance(v, (dict, list)) and v and not _flat_list(v):
                # a map of id -> number reads best as "Name x3, Name x1"
                if isinstance(v, dict) and all(isinstance(x, (int, float)) for x in v.values()) and \
                        all(Names.ID.match(str(x)) for x in v):
                    out.append(f"{pad}{key}: " + ", ".join(f"{names(x)} x{n}" for x, n in v.items()))
                    continue
                out.append(f"{pad}{key}:")
                out.extend(render(v, names, indent + 1, drop, keep_comment))
            else:
                text = _scalar(v, names)
                if isinstance(v, (int, float)) and not isinstance(v, bool):
                    if "percent" in k:
                        text += "%"
                    elif k == "cooldown" or k.endswith("_seconds"):
                        text += " seconds"  # skill cooldowns are seconds (Skills: cooldownSeconds)
                    elif k.endswith("_minutes"):
                        text += " minutes"
                if text != "":
                    out.append(f"{pad}{key}: {text}")
    elif isinstance(value, list):
        for v in value:
            if isinstance(v, dict):
                sub = render(v, names, indent + 1, drop, keep_comment)
                if sub:
                    out.append(f"{pad}- " + sub[0].strip())
                    out.extend(sub[1:])
            else:
                out.append(f"{pad}- {_scalar(v, names)}")
    else:
        out.append(pad + _scalar(value, names))
    return out


def _flat_list(v) -> bool:
    return isinstance(v, list) and all(not isinstance(x, (dict, list)) for x in v)


def _scalar(v, names: Names) -> str:
    if isinstance(v, bool):
        return "yes" if v else "no"
    if isinstance(v, list):
        return ", ".join(_scalar(x, names) for x in v)
    if isinstance(v, (dict,)):
        return ""
    if isinstance(v, str):
        if SNAKE.match(v):  # plain ids like "tavern" or "lich" -> "Tavern", "Lich"
            return v.replace("_", " ").title()
        return names(v)
    return str(v)


def split(title: str, kind: str, cid: str, lines: list[str]) -> list[dict]:
    """One chunk per page, split on line boundaries when it is long; every part keeps the title."""
    chunks, cur, n = [], [], 0
    for line in lines:
        if cur and n + len(line) > MAX_CHUNK:
            chunks.append(cur)
            cur, n = [], 0
        cur.append(line)
        n += len(line) + 1
    if cur:
        chunks.append(cur)
    out = []
    for i, part in enumerate(chunks):
        t = title if len(chunks) == 1 else f"{title} (part {i + 1})"
        out.append({"id": cid if len(chunks) == 1 else f"{cid}#{i + 1}", "title": t, "kind": kind,
                    "text": "\n".join(part)})
    return out


# ---------------------------------------------------------------- sources

def data_chunks(repo: Path, names: Names) -> list[dict]:
    out = []
    for folder, (label, drop) in FOLDERS.items():
        for f in sorted((repo / DATA / folder).rglob("*.json")):
            try:
                j = json.loads(f.read_text(encoding="utf-8"))
            except (OSError, ValueError) as e:
                print(f"skip {f}: {e}", file=sys.stderr)
                continue
            if not isinstance(j, dict):
                continue
            stem = f.stem
            name = j.get("name") or j.get("title") or stem.replace("_", " ").title()
            if folder == "kingdom_settings":
                name = stem.replace("_", " ").title()
            if folder == "kingdom_recipes":
                name = f"{stem.replace('_', ' ').title()} recipes"
            if folder == "kingdom_modules":
                j = {k: v for k, v in j.items() if k in ("name", "about", "kind", "tier", "theme_only", "theme_names", "costs")}
            if folder == "kingdom_dungeons" and "gate_bearing" in j:
                j = dict(j)
                bearing = float(j.pop("gate_bearing"))
                j["gate_direction_from_town"] = (f"{COMPASS[round(bearing / 45) % 8]}, about "
                                                 f"{j.pop('gate_distance', '?')} blocks")
            lines = render(j, names, drop=drop, keep_comment=folder == "kingdom_settings")
            out += split(f"{label}: {name}", folder.removeprefix("kingdom_"), f"{folder}/{stem}", lines)
    return out


KEY_RE = re.compile(r'new\s+KeyMapping\(\s*"(key\.kingdom_core\.[a-z0-9_]+)"(.*?)\)\s*[;,)]', re.S)
GLFW_NAMES = {"GRAVE_ACCENT": "` (the key under Esc)", "LEFT_ALT": "Left Alt", "LEFT_SHIFT": "Left Shift",
              "LEFT_CONTROL": "Left Ctrl", "TAB": "Tab", "SPACE": "Space"}


def controls_chunk(repo: Path, lang: dict[str, str]) -> list[dict]:
    rows = []
    for f in sorted((repo / JAVA).rglob("*.java")):
        src = f.read_text(encoding="utf-8", errors="replace")
        for m in KEY_RE.finditer(src):
            key_id, rest = m.group(1), m.group(2)
            k = re.search(r"GLFW\.GLFW_KEY_([A-Z0-9_]+)", rest)
            if not k:
                continue
            key = GLFW_NAMES.get(k.group(1), k.group(1).replace("_", " ").title())
            mod = re.search(r"KeyModifier\.(ALT|CONTROL|SHIFT)", rest)
            if mod:
                key = {"ALT": "Alt", "CONTROL": "Ctrl", "SHIFT": "Shift"}[mod.group(1)] + "+" + key
            what = lang.get(key_id, key_id.split(".")[-1].replace("_", " "))
            rows.append(f"- {key}: {what}")
    if not rows:
        return []
    rows = sorted(set(rows), key=lambda r: r.lower())
    text = ("Default keys for Kingdom Core (players can change them in Options > Controls > Key Binds, "
            "category Kingdom Core). These are the real keys; trust this list over any other mention of a key.\n"
            + "\n".join(rows)
            + "\nAbility 1 to 4 are the four skill slots. Which skill sits on which slot is the player's own choice "
              "(set on the skills screen), so never say a named skill is on a certain key. "
              "Keys open screens or do actions; you talk to an NPC by right-clicking them, not with a key.")
    return [{"id": "controls", "title": "Controls and hotkeys", "kind": "controls", "text": text}]


ROLE_RE = re.compile(r'^\s*([A-Z_]+)\("([^"]+)",\s*"([^"]+)"', re.M)


def npc_chunk(repo: Path) -> list[dict]:
    f = repo / JAVA / "npc" / "NpcManager.java"
    if not f.exists():
        return []
    rows = [f"- {title}: {job}" for _, title, job in ROLE_RE.findall(f.read_text(encoding="utf-8"))]
    if not rows:
        return []
    return [{"id": "npcs", "title": "Town NPCs (who does what)", "kind": "npcs",
             "text": "People in the main town and what to see them for (right-click to talk):\n" + "\n".join(rows)}]


# Packages whose class comments describe how a game system works for players. Rendering, networking, data
# plumbing and test classes are left out.
SYSTEM_PACKAGES = ("bestiary", "boss", "combat", "companion", "curse", "dungeon", "economy", "gear", "item", "kingdom",
                   "land", "level", "mining", "mount", "npc", "party", "qol", "quest", "rules", "shop", "skills",
                   "town", "travel", "update", "wild", "enemy")
DOC_RE = re.compile(r"/\*\*(.*?)\*/\s*(?:@\w+(?:\([^)]*\))?\s*)*(?:public\s+)?(?:final\s+|abstract\s+)*"
                    r"(?:class|record|enum|interface)\s+(\w+)", re.S)


def javadoc_text(raw: str) -> str:
    text = "\n".join(re.sub(r"^\s*\* ?", "", l) for l in raw.strip().splitlines())
    text = re.sub(r"\{@(?:link|linkplain|code)\s+(?:[\w.]*#)?([^}\s]+)[^}]*\}", r"\1", text)
    text = re.sub(r"\{@literal\s+([^}]*)\}", r"\1", text)
    text = re.sub(r"<li>", "- ", text)
    text = re.sub(r"</?\w+[^>]*>", "", text)
    text = re.sub(r"^@\w+.*$", "", text, flags=re.M)
    return re.sub(r"\n{3,}", "\n\n", text).strip()


def system_chunks(repo: Path) -> list[dict]:
    out = []
    root = repo / JAVA
    for pkg in SYSTEM_PACKAGES:
        for f in sorted((root / pkg).glob("*.java")):
            m = DOC_RE.search(f.read_text(encoding="utf-8", errors="replace"))
            # Config readers and engine parts explain file formats, not play; they confuse answers.
            if f.stem.endswith(("SelfTest", "Builder", "Renderer", "Model", "Payloads", "Test", "Definition",
                                "Settings", "Layout", "Shape", "Entry", "Record", "Records", "Recipe", "Data",
                                "Commands", "Entity", "Theme", "Costs", "Tiers")):
                continue
            if not m or m.group(2) != f.stem:
                continue
            src = f.read_text(encoding="utf-8", errors="replace")
            text = javadoc_text(m.group(1))
            # the notes on the class's parts (rules, limits, numbers) that are long enough to say something
            extra = []
            for d in re.finditer(r"/\*\*(.*?)\*/", src[m.end():], re.S):
                t = javadoc_text(d.group(1)).replace("\n", " ")
                if len(t) >= 90 and "KINGDOM_CORE" not in t and "@param" not in d.group(1)[:20]:
                    extra.append("- " + t)
            if len(text) < 160 and not extra:
                continue
            if extra:
                text += "\nMore detail:\n" + "\n".join(dict.fromkeys(extra))
            words_ = re.sub(r"(?<=[a-z])(?=[A-Z])", " ", f.stem)
            out += split(f"How it works: {words_} ({pkg})", "system", f"system/{pkg}/{f.stem}", text.splitlines())
    return out


# ---------------------------------------------------------------- screens and messages (from the code's own text)

def _split_args(src: str, start: int) -> tuple[list[str], int]:
    """Top-level arguments of the call whose '(' is at src[start]; returns (args, index after ')')."""
    depth, i, n = 0, start, len(src)
    args, cur, quote = [], [], ""
    while i < n:
        ch = src[i]
        if quote:
            cur.append(ch)
            if ch == "\\":
                i += 1
                if i < n:
                    cur.append(src[i])
            elif ch == quote:
                quote = ""
        elif ch in "\"'":
            quote = ch
            cur.append(ch)
        elif ch in "([{":
            depth += 1
            if depth > 1:
                cur.append(ch)
        elif ch in ")]}":
            depth -= 1
            if depth == 0:
                args.append("".join(cur).strip())
                return [a for a in args if a], i + 1
            cur.append(ch)
        elif ch == "," and depth == 1:
            args.append("".join(cur).strip())
            cur = []
        else:
            cur.append(ch)
        i += 1
    return [], n


LIT = re.compile(r'"((?:[^"\\]|\\.)*)"')


def _text(arg: str) -> str:
    """The readable text of a Java string expression: literals kept, computed parts become '…'."""
    lits = [m for m in LIT.finditer(arg)]
    if not lits:
        return ""
    out, pos = [], 0
    for m in lits:
        between = arg[pos:m.start()].strip(" +()")
        if between and pos > 0 or (pos == 0 and arg[:m.start()].strip(" +(")):
            out.append("…")
        out.append(m.group(1))
        pos = m.end()
    if arg[pos:].strip(" +)"):
        out.append("…")
    t = "".join(out).replace('\\"', '"').replace("\\n", " ").replace("\\u00a7", "")
    t = re.sub(r"§.", "", t)
    t = re.sub(r"(…\s*)+", "… ", t)
    return re.sub(r"\s+", " ", t).strip()


DIALOG_NEW = re.compile(r"new\s+(?:ClientSync\.)?Dialog\(")
DIALOG_CALL = re.compile(r"\b(\w+)\.(subtitle|greet|section|action|locked|info|line|chip|after)\(")
METHOD_END = re.compile(r"^    \}", re.M)


def screen_chunks(repo: Path) -> list[dict]:
    """One page per in-game dialog screen: its title, sections and every button with what it says.
    This is what players literally see, so answers can name the real buttons."""
    out, seen = [], {}
    npc = repo / JAVA / "npc" / "NpcManager.java"
    roles = {k: t for k, t, _ in ROLE_RE.findall(npc.read_text(encoding="utf-8"))} if npc.exists() else {}
    for f in sorted((repo / JAVA).rglob("*.java")):
        if "Test" in f.stem or f.stem.startswith("Playtest"):
            continue
        src = f.read_text(encoding="utf-8", errors="replace")
        for m in DIALOG_NEW.finditer(src):
            args, after = _split_args(src, m.end() - 1)
            title = _text(args[0]).strip("… ") if args else ""
            who = ""
            if len(title) < 3 and args:
                # the title is computed: an NPC's name (Role.X.title()), or the screen is named by its method
                r = re.search(r"Role\.([A-Z_]+)\.title", args[0])
                if not r and "ROLE.title" in args[0]:
                    r = re.search(r"ROLE\s*=\s*(?:NpcManager\.)?Role\.([A-Z_]+)", src)
                method = re.findall(r"\b(\w+)\s*\([^;{}]*\)\s*(?:throws [\w., ]+)?\{", src[:m.start()])
                method = [x for x in method if x not in ("if", "for", "while", "switch", "catch", "else", "try")]
                method = re.sub(r"(?<=[a-z])(?=[A-Z])", " ", method[-1]).lower() if method else ""
                if r and r.group(1) in roles:
                    title = f"{roles[r.group(1)]} ({method})" if method not in ("", "open", "talk") else roles[r.group(1)]
                    who = f"You get it by talking to the {roles[r.group(1)]} in town. "
                else:
                    title = f"{re.sub(r'(?<=[a-z])(?=[A-Z])', ' ', f.stem)} ({method})"
            if len(title) < 3:
                continue
            end = METHOD_END.search(src, after)
            body = src[after:end.start() if end else len(src)]
            lines = []
            for c in DIALOG_CALL.finditer(body):
                a, _ = _split_args(body, c.end() - 1)
                kind = c.group(2)
                t = [_text(x) for x in a]
                if kind in ("subtitle", "greet", "line", "after") and t and t[0]:
                    lines.append(t[0])
                elif kind == "section" and t and t[0]:
                    lines.append(f"Section \"{t[0]}\":")
                elif kind == "chip" and t and t[0]:
                    lines.append(f"(shows: {t[0]})")
                elif kind in ("action", "locked", "info") and len(t) >= 2 and (t[1] or (len(t) > 2 and t[2])):
                    label, detail = t[1], (t[2] if len(t) > 2 else "")
                    cmd = t[3] if kind == "action" and len(t) > 3 and t[3] else ""
                    what = {"action": "Button", "locked": "Locked row (not available yet)", "info": "Row"}[kind]
                    if label:
                        row = f"- {what} \"{label}\"" + (f": {detail}" if detail else "")
                    else:  # the label is each entry's own name (a title, a mount, a gem...)
                        row = f"- One {what.lower()} for each entry, named after it: {detail}"
                    if cmd and not cmd.startswith("…"):
                        row += f" (same as typing /{cmd})"
                    lines.append(row)
            lines = list(dict.fromkeys(l for l in lines if len(l) > 2))
            if len(lines) < 2:
                continue
            n = seen.get(title, 0)
            seen[title] = n + 1
            cid = "screen/" + re.sub(r"[^a-z0-9]+", "-", title.lower()).strip("-") + (f"-{n + 1}" if n else "")
            head = who + f"The \"{title}\" screen in game ({re.sub(r'(?<=[a-z])(?=[A-Z])', ' ', f.stem)}). What it shows, top to bottom:"
            out += split(f"Screen: {title}", "screen", cid, [head] + lines)
    return out


MSG_CALL = re.compile(r"\b(?:Chat\.(?:info|error|npc)|Toasts\.show|Component\.literal|displayClientMessage)\(")


def message_chunks(repo: Path) -> list[dict]:
    """What the game tells players in chat, per system: these lines state the real rules and limits
    ("You can't whistle in a fight")."""
    out = []
    root = repo / JAVA
    for pkg in SYSTEM_PACKAGES + ("command",):
        for f in sorted((root / pkg).glob("*.java")):
            if f.stem.endswith(("SelfTest", "Test")):
                continue
            src = f.read_text(encoding="utf-8", errors="replace")
            msgs = []
            for m in MSG_CALL.finditer(src):
                args, _ = _split_args(src, m.end() - 1)
                t = _text(args[0]) if args else ""
                if len(t) >= 24 and t.count(" ") >= 3 and not t.startswith(("KINGDOM_CORE", "…")):
                    msgs.append("- " + t)
            msgs = list(dict.fromkeys(msgs))
            if len(msgs) < 2:
                continue
            words_ = re.sub(r"(?<=[a-z])(?=[A-Z])", " ", f.stem)
            head = f"Messages the game shows players about {words_.lower()} ({pkg}). They state the real rules:"
            out += split(f"In-game messages: {words_} ({pkg})", "messages", f"messages/{pkg}/{f.stem}", [head] + msgs)
    return out


TAB_RE = re.compile(r'^\s*[A-Z_]+\((?:Group\.([A-Z_]+),\s*)?"([^"]+)",\s*"[^"]*",\s*"([^"]*)"\)', re.M)
GROUP_RE = re.compile(r'^\s*([A-Z_]+)\("([^"]+)",\s*"[^"]*"\)[,;]', re.M)


def menu_chunk(repo: Path, lang: dict[str, str]) -> list[dict]:
    f = repo / JAVA / "client" / "KingdomMenu.java"
    if not f.exists():
        return []
    src = f.read_text(encoding="utf-8")
    group_names = dict(GROUP_RE.findall(src))
    rows = []
    for group, label, key in TAB_RE.findall(src):
        notes = []
        if group_names.get(group) and group_names[group] != label:
            notes.append(f"under {group_names[group]}")
        if key and lang.get(key):
            notes.append(f"old shortcut: {lang[key]}")
        rows.append(f"- {label}" + (f" ({', '.join(notes)})" if notes else ""))
    if not rows:
        return []
    groups = list(group_names.values()) or re.findall(r'new Group\("([^"]+)"', src)
    text = ("The Kingdom menu holds every screen. Open it with the ` key (the key under Esc); press it again to close. "
            "Tabs run along the top (a group with several screens shows them in a second row); click one to switch screen. These are ALL the tabs; nothing else has a tab of "
            "its own (shops, the bank, mining and companions are reached through an NPC, a key or a chat command)."
            "\nTabs:\n" + "\n".join(rows))
    if groups:
        text += "\nTab groups: " + ", ".join(dict.fromkeys(groups))
    return [{"id": "menu", "title": "The Kingdom menu (all screens and tabs)", "kind": "menu", "text": text}]


def guide_chunks(repo: Path) -> list[dict]:
    f = repo / GUIDE
    if not f.exists():
        return []
    out = []
    title, lines = None, []

    def flush():
        if title and any(l.strip() for l in lines):
            slug = re.sub(r"[^a-z0-9]+", "-", title.lower()).strip("-")
            out.extend(split(f"Guide: {title}", "guide", f"guide/{slug}", [l for l in lines]))

    for line in f.read_text(encoding="utf-8").splitlines():
        if line.startswith("## "):
            flush()
            title, lines = line[3:].strip(), []
        elif title is not None and not line.startswith("<!--"):
            lines.append(line)
    flush()
    return out


def commands_chunk(path: Path | None) -> list[dict]:
    if not path or not path.exists():
        return []
    rows = [l.strip() for l in path.read_text(encoding="utf-8").splitlines() if l.strip()]
    if not rows:
        return []
    return split("Chat commands players can use", "commands", "commands",
                 ["Commands any player can type in chat (from the live server):"] + rows)


def overview_chunks(repo: Path) -> list[dict]:
    """One-line-per-entry lists, for questions about "which ones" (which mounts fly, boss order)."""
    out = []
    rows = []
    for f in sorted((repo / DATA / "kingdom_mounts").glob("*.json")):
        j = json.loads(f.read_text(encoding="utf-8"))
        fly = f" FLIES ({j['flight_seconds']} seconds of climbing, then glides)" if j.get("flight_seconds") else ""
        how = j.get("how") or (f"buy from the Stablemaster for {j['price']} coins" if j.get("price") else j.get("source", ""))
        rows.append(f"- {j.get('name', f.stem)}:{fly} how to get: {how}")
    if rows:
        out.append({"id": "overview/mounts", "title": "All mounts: which fly and how to get each", "kind": "overview",
                    "text": "Every mount (flying ones say FLIES; the rest walk or run):\n" + "\n".join(rows)})
    rows = []
    for f in (repo / DATA / "kingdom_dungeons").glob("*.json"):
        j = json.loads(f.read_text(encoding="utf-8"))
        req = j.get("requires") or ""
        rows.append((j.get("tier", 0), f"- Tier {j.get('tier')}: {j.get('name', f.stem)}"
                     + (f" (after beating the {req.replace('_', ' ').title()})" if req else " (the first boss)")))
    if rows:
        out.append({"id": "overview/bosses", "title": "Boss order: all boss dungeons", "kind": "overview",
                    "text": "Boss dungeons in the order they open:\n" + "\n".join(r for _, r in sorted(rows))})
    return out


def build(repo: Path, commands: Path | None = None) -> list[dict]:
    lang_path = repo / LANG
    lang = json.loads(lang_path.read_text(encoding="utf-8")) if lang_path.exists() else {}
    names = Names(lang)
    chunks = guide_chunks(repo) + controls_chunk(repo, lang) + menu_chunk(repo, lang) + npc_chunk(repo) \
        + commands_chunk(commands) + screen_chunks(repo) + message_chunks(repo) \
        + overview_chunks(repo) + items.item_chunks(repo, lang, names) + data_chunks(repo, names) + system_chunks(repo)
    seen = set()
    for c in chunks:
        assert c["id"] not in seen, c["id"]
        seen.add(c["id"])
    return chunks


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--repo", default=str(Path(__file__).resolve().parents[2]))
    ap.add_argument("--commands", default=None)
    ap.add_argument("--out", default="-")
    a = ap.parse_args()
    chunks = build(Path(a.repo), Path(a.commands) if a.commands else None)
    text = json.dumps(chunks, ensure_ascii=False, indent=1)
    if a.out == "-":
        print(text)
    else:
        Path(a.out).write_text(text, encoding="utf-8")
        print(f"{len(chunks)} chunks, {sum(len(c['text']) for c in chunks)} chars -> {a.out}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
